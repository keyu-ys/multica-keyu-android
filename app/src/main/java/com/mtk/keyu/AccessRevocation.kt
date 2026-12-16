package com.mtk.keyu

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** 访问权撤销 / 失效类型（纯客户端对齐服务端权威状态码与实时事件）。 */
enum class AccessRevocationKind {
    SESSION_EXPIRED,
    ACCOUNT_DELETED,
    ACCOUNT_DISABLED,
    WORKSPACE_REMOVED,
}

data class WorkspaceSummary(
    val id: String,
    val slug: String,
    val name: String,
)

data class AccessRevocationEvent(
    val seq: Long,
    val kind: AccessRevocationKind,
    val lostSlug: String = "",
    val remainingWorkspaces: List<WorkspaceSummary> = emptyList(),
    val loggedOut: Boolean = true,
    val message: String,
)

/** 经服务端 `/api/workspaces` 权威核验确认当前工作区已无权访问（被移出成员或工作区已删除）。 */
class WorkspaceAccessRevoked(
    val lostSlug: String,
    val remainingWorkspaces: List<WorkspaceSummary>,
    message: String = "你已无权访问工作区「$lostSlug」",
) : Exception(message)

/**
 * 账号失效 / 被移出工作区的统一收口管理器：
 * - 所有撤权判定均以服务端权威响应（401 / 账号级 403 / 二次核验 `/api/workspaces` 成功且不含当前 slug）为准，
 *   网络抖动、5xx 或单条普通 404 绝不误清；
 * - 一旦实锤，无论前台还是后台常驻服务，立刻停止实时连接与后台轮询、关闭悬浮窗、清系统通知栏、
 *   彻底清理本地离线缓存（SQLite + 媒体/附件/思考/分享/任务拓扑/草稿/Outbox），并同步 `commit()` 落盘防进程重启闪回旧缓存；
 * - 若账号下已无任何可用工作区（常见离职场景）或账号级失效，自动退出登录；
 *   若账号下仍有其他工作区，仅精准清理失效工作区及共享媒体缓存并引导切换或退出。
 */
object AccessRevocationManager {
    private const val KEY_BLOCKED_SLUG = "access_blocked_slug"
    private const val KEY_PENDING_NOTICE = "access_pending_notice"
    private const val KEY_AVAILABLE_WORKSPACES = "access_available_workspaces"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seqGen = AtomicLong(0L)
    private val handleLock = Any()
    private val verifyLock = Any()

    @Volatile private var appCtx: Context? = null
    @Volatile private var lastHandledKey: String = ""
    @Volatile private var lastHandledAtMs: Long = 0L
    @Volatile private var lastRealtimeVerifyAtMs: Long = 0L
    @Volatile private var realtimeVerifying: Boolean = false

    fun init(ctx: Context) {
        if (appCtx == null) appCtx = ctx.applicationContext
    }

    fun isCurrentWorkspaceBlocked(prefs: SharedPreferences): Boolean {
        val blocked = prefs.getString(KEY_BLOCKED_SLUG, "").orEmpty().trim()
        if (blocked.isEmpty()) return false
        val curSlug = prefs.getString("slug", BuildConfig.DEFAULT_SLUG).orEmpty().trim()
        return curSlug.isEmpty() || curSlug.equals(blocked, ignoreCase = true)
    }

    fun blockedSlug(prefs: SharedPreferences): String =
        prefs.getString(KEY_BLOCKED_SLUG, "").orEmpty().trim()

    fun peekPendingNotice(prefs: SharedPreferences): String =
        prefs.getString(KEY_PENDING_NOTICE, "").orEmpty().trim()

    fun clearPendingNotice(prefs: SharedPreferences) {
        if (prefs.contains(KEY_PENDING_NOTICE)) {
            prefs.edit().remove(KEY_PENDING_NOTICE).apply()
        }
    }

    fun clearBlockedState(prefs: SharedPreferences) {
        prefs.edit()
            .remove(KEY_BLOCKED_SLUG)
            .remove(KEY_AVAILABLE_WORKSPACES)
            .remove(KEY_PENDING_NOTICE)
            .commit()
    }

    fun loadAvailableWorkspaces(prefs: SharedPreferences): List<WorkspaceSummary> {
        val raw = prefs.getString(KEY_AVAILABLE_WORKSPACES, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val slug = o.optString("slug").trim()
                if (slug.isEmpty()) null
                else WorkspaceSummary(
                    id = o.optString("id").trim(),
                    slug = slug,
                    name = o.optString("name").trim().ifEmpty { slug },
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeWorkspaces(list: List<WorkspaceSummary>): String {
        val arr = JSONArray()
        list.forEach { ws ->
            arr.put(JSONObject().put("id", ws.id).put("slug", ws.slug).put("name", ws.name))
        }
        return arr.toString()
    }

    /** 统一拦截并处理 `AuthExpired` 与 `WorkspaceAccessRevoked`；非撤权异常返回 false。 */
    fun handleException(prefs: SharedPreferences, e: Throwable): Boolean {
        return when (e) {
            is AuthExpired -> {
                revokeForAuthExpired(prefs, e)
                true
            }
            is WorkspaceAccessRevoked -> {
                revokeForWorkspaceLost(prefs, e.lostSlug, e.remainingWorkspaces)
                true
            }
            else -> false
        }
    }

    /** 供 WebSocket 实时事件调用：收到移出/删工作区信号时，先走 `/api/workspaces` 权威核验再决定是否清盘。 */
    fun verifyWorkspaceFromRealtime(prefs: SharedPreferences, triggerSlug: String, reason: String) {
        val ctx = appCtx ?: return
        val api = Api(prefs)
        if (!api.loggedIn) return
        val targetSlug = triggerSlug.trim().ifEmpty { api.slug }
        if (targetSlug.isEmpty()) return
        synchronized(verifyLock) {
            val now = System.currentTimeMillis()
            if (realtimeVerifying || now - lastRealtimeVerifyAtMs < 1_500L) return
            realtimeVerifying = true
            lastRealtimeVerifyAtMs = now
        }
        scope.launch {
            try {
                android.util.Log.i("MFLOAT", "AccessRevocation realtime verify workspace slug=$targetSlug reason=$reason")
                api.verifyWorkspaceAccess(expectedSlug = targetSlug, force = true)
            } catch (e: AuthExpired) {
                revokeForAuthExpired(prefs, e)
            } catch (e: WorkspaceAccessRevoked) {
                revokeForWorkspaceLost(prefs, e.lostSlug, e.remainingWorkspaces)
            } catch (t: Throwable) {
                // 网络异常或 5xx 绝不误清，记录日志等待下次正常核验
                android.util.Log.w("MFLOAT", "AccessRevocation realtime workspace verify skipped: ${t.message}")
            } finally {
                synchronized(verifyLock) { realtimeVerifying = false }
            }
        }
    }

    /** 供 WebSocket 实时事件调用：收到账号删除/禁用信号时，先走 `/api/me` 权威核验再决定是否清盘。 */
    fun verifyAccountFromRealtime(prefs: SharedPreferences, reason: String) {
        if (appCtx == null) return
        val api = Api(prefs)
        if (!api.loggedIn) return
        synchronized(verifyLock) {
            val now = System.currentTimeMillis()
            if (realtimeVerifying || now - lastRealtimeVerifyAtMs < 1_500L) return
            realtimeVerifying = true
            lastRealtimeVerifyAtMs = now
        }
        scope.launch {
            try {
                android.util.Log.i("MFLOAT", "AccessRevocation realtime verify account reason=$reason")
                api.verifyAccountAlive()
            } catch (e: AuthExpired) {
                revokeForAuthExpired(prefs, e)
            } catch (t: Throwable) {
                android.util.Log.w("MFLOAT", "AccessRevocation realtime account verify skipped: ${t.message}")
            } finally {
                synchronized(verifyLock) { realtimeVerifying = false }
            }
        }
    }

    /** 账号级失效（401 / 注销 / 停用 / 白名单拒绝）：停服、全量清缓存、退回登录页。 */
    fun revokeForAuthExpired(prefs: SharedPreferences, e: AuthExpired) {
        val ctx = appCtx ?: return
        val tokenSnap = prefs.getString("token", "").orEmpty()
        val key = "auth|${e.kind}|${tokenSnap.takeLast(12)}"
        if (!claimHandleSlot(key)) return

        android.util.Log.w("MFLOAT", "AccessRevocation: auth revoked kind=${e.kind} msg=${e.message}")
        stopAllRealtimeAndBackground(ctx)
        purgeLocalBusinessData(ctx, prefs, lostScope = null, purgeAllSqlite = true)

        val msg = e.message?.takeIf { it.isNotBlank() } ?: "登录已失效，本地离线缓存已清理，请重新登录"
        clearPrefsBusinessState(
            prefs = prefs,
            purgeAllScopes = true,
            lostScope = null,
            lostServer = null,
            lostSlug = null,
            removeToken = true,
            blockedSlug = null,
            availableWorkspaces = emptyList(),
            pendingNotice = msg,
        )

        AppState.emitAccessRevocation(
            AccessRevocationEvent(
                seq = seqGen.incrementAndGet(),
                kind = e.kind,
                loggedOut = true,
                message = msg,
            )
        )
    }

    /** 工作区级撤销（移出成员 / 工作区删除）：清缓存、停服；无剩余工作区则自动退出登录，否则停留在设置页引导切换。 */
    fun revokeForWorkspaceLost(
        prefs: SharedPreferences,
        lostSlug: String,
        remaining: List<WorkspaceSummary>,
    ) {
        val ctx = appCtx ?: return
        val api = Api(prefs)
        val server = api.server
        val email = prefs.getString("email", "").orEmpty().trim().lowercase()
        val cleanLostSlug = lostSlug.trim()
        val key = "ws|$server|$cleanLostSlug|${remaining.size}|${api.token.takeLast(12)}"
        if (!claimHandleSlot(key)) return

        val lostScope = "$server|$cleanLostSlug|$email"
        val noWorkspacesLeft = remaining.isEmpty()

        android.util.Log.w(
            "MFLOAT",
            "AccessRevocation: workspace access revoked slug=$cleanLostSlug remaining=${remaining.size} logout=$noWorkspacesLeft"
        )
        stopAllRealtimeAndBackground(ctx)
        purgeLocalBusinessData(
            ctx = ctx,
            prefs = prefs,
            lostScope = lostScope,
            purgeAllSqlite = noWorkspacesLeft,
        )

        val msg = if (noWorkspacesLeft) {
            if (cleanLostSlug.isNotEmpty()) {
                "你已被移出工作区「$cleanLostSlug」，已自动退出登录并清理本地缓存"
            } else {
                "当前账号暂无可用工作区，已自动退出登录并清理本地缓存"
            }
        } else {
            if (cleanLostSlug.isNotEmpty()) {
                "你已无权访问工作区「$cleanLostSlug」，该工作区本地缓存已清理"
            } else {
                "你已无权访问当前工作区，相关本地缓存已清理"
            }
        }

        clearPrefsBusinessState(
            prefs = prefs,
            purgeAllScopes = noWorkspacesLeft,
            lostScope = lostScope,
            lostServer = server,
            lostSlug = cleanLostSlug,
            removeToken = noWorkspacesLeft,
            blockedSlug = if (noWorkspacesLeft) null else cleanLostSlug,
            availableWorkspaces = if (noWorkspacesLeft) emptyList() else remaining,
            pendingNotice = msg,
        )

        AppState.emitAccessRevocation(
            AccessRevocationEvent(
                seq = seqGen.incrementAndGet(),
                kind = AccessRevocationKind.WORKSPACE_REMOVED,
                lostSlug = cleanLostSlug,
                remainingWorkspaces = if (noWorkspacesLeft) emptyList() else remaining,
                loggedOut = noWorkspacesLeft,
                message = msg,
            )
        )
    }

    /** 主动退出登录：统一执行彻底清理，不残留聊天/工作/媒体离线数据。 */
    fun performManualLogout(ctx: Context, prefs: SharedPreferences) {
        init(ctx)
        stopAllRealtimeAndBackground(ctx)
        purgeLocalBusinessData(ctx, prefs, lostScope = null, purgeAllSqlite = true)
        clearPrefsBusinessState(
            prefs = prefs,
            purgeAllScopes = true,
            lostScope = null,
            lostServer = null,
            lostSlug = null,
            removeToken = true,
            blockedSlug = null,
            availableWorkspaces = emptyList(),
            pendingNotice = null,
        )
    }

    private fun claimHandleSlot(key: String): Boolean {
        synchronized(handleLock) {
            val now = System.currentTimeMillis()
            if (key == lastHandledKey && now - lastHandledAtMs < 2_000L) return false
            lastHandledKey = key
            lastHandledAtMs = now
            return true
        }
    }

    private fun stopAllRealtimeAndBackground(ctx: Context) {
        runCatching { RealtimeClient.stop() }
        runCatching { ReplyService.stop(ctx) }
        runCatching { BubbleService.stop(ctx) }
        runCatching { CaptureService.stop(ctx) }
        runCatching { FloatPanelOverlay.dismissAll(ctx) }
        runCatching { KeepAliveScheduler.cancel(ctx) }
    }

    private fun purgeLocalBusinessData(
        ctx: Context,
        prefs: SharedPreferences,
        lostScope: String?,
        purgeAllSqlite: Boolean,
    ) {
        LocalStore.init(ctx)
        if (purgeAllSqlite) {
            runCatching { LocalStore.clearAll(ctx) }
        } else {
            if (!lostScope.isNullOrBlank()) {
                runCatching { LocalStore.clearScope(lostScope) }
            }
            runCatching { LocalStore.clearSharedEphemeralCaches(ctx) }
        }
        runCatching { Outbox.clear() }
        runCatching { NotifWatermark.clear(ctx) }
        runCatching { Notify.clearAllBusinessNotifications(ctx) }
        runCatching { AppState.clearAccountCaches() }
        // 清理录帧临时目录与截图标注目录（不碰系统或无线调试引擎文件）
        runCatching { File(ctx.cacheDir, "shots").deleteRecursively() }
        runCatching {
            ctx.cacheDir.listFiles()?.forEach { f ->
                if (f.isDirectory && f.name.startsWith("rec_")) f.deleteRecursively()
            }
        }
        // 顺手清掉当前悬浮标记
        runCatching { prefs.edit().putBoolean("bubble", false).apply() }
    }

    private fun clearPrefsBusinessState(
        prefs: SharedPreferences,
        purgeAllScopes: Boolean,
        lostScope: String?,
        lostServer: String?,
        lostSlug: String?,
        removeToken: Boolean,
        blockedSlug: String?,
        availableWorkspaces: List<WorkspaceSummary>,
        pendingNotice: String?,
    ) {
        val e = prefs.edit()
        e.putBoolean("bubble", false)
        e.remove("current_session")
        e.remove("agent")
        e.remove("hidden_my_shares")
        e.remove("hidden_ws_issues")
        e.remove("float_target_channel")
        e.remove("float_target_issue_id")
        e.remove("float_target_issue_title")
        e.remove("float_target_issue_root_title")

        prefs.all.keys.forEach { k ->
            if (k.startsWith("last_session_")) {
                e.remove(k)
            } else if (purgeAllScopes && (k.startsWith("mission_topo_") || k.startsWith("ws_issue_prefix_"))) {
                e.remove(k)
            }
        }

        if (purgeAllScopes) {
            e.remove("muted_issues")
            e.remove("muted_sessions")
        } else {
            if (!lostScope.isNullOrBlank()) {
                e.remove("mission_topo_$lostScope")
            }
            if (!lostServer.isNullOrBlank() && !lostSlug.isNullOrBlank()) {
                e.remove("ws_issue_prefix_${lostServer}|${lostSlug}")
                e.remove("mission_topo_${lostServer}|${lostSlug}")
            }
        }

        if (removeToken) {
            e.remove("token")
            e.remove("user_id")
            e.remove("user_name")
            e.remove("user_avatar")
            e.remove(KEY_BLOCKED_SLUG)
            e.remove(KEY_AVAILABLE_WORKSPACES)
        } else if (!blockedSlug.isNullOrBlank()) {
            e.putString(KEY_BLOCKED_SLUG, blockedSlug)
            e.putString(KEY_AVAILABLE_WORKSPACES, encodeWorkspaces(availableWorkspaces))
        }

        if (pendingNotice.isNullOrBlank()) {
            e.remove(KEY_PENDING_NOTICE)
        } else {
            e.putString(KEY_PENDING_NOTICE, pendingNotice)
        }

        // 必须同步 commit，确保进程被强杀或后台重启时状态已安全落盘
        e.commit()
    }
}
