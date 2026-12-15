package com.mtk.keyu

import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater

// ============================================================
// 1. 已安装/已自动更新持久化账本 + 本机 PackageManager 实时校验与真实图标
// ============================================================

data class InstalledApkRecord(
    val installKey: String,
    val pkg: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val prevVersionName: String,
    val sizeBytes: Long,
    val autoUpdated: Boolean,
    val pendingSelfCommit: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class ResolvedApkCardState(
    val isInstalled: Boolean,
    val autoUpdated: Boolean,
    val isSelfApp: Boolean,
    val appPkg: String,
    val appLabel: String,
    val versionSummary: String,
    val sizeBytes: Long,
    val appIcon: ImageBitmap?,
)

data class SelfUpdateReopenSnapshot(
    val wasForeground: Boolean,
    val sessionId: String,
    val agentId: String,
    val sessionTitle: String,
    val issueId: String,
    val issueTitle: String,
    val senderName: String,
    val originalDigest: String,
    val autoUpdated: Boolean,
    val newVersion: String,
    val prevVersion: String,
    val atMs: Long,
)

/**
 * 覆盖安装应用自身（`com.mtk.keyu`）前的同步落盘快照：
 * - 自身更新会被系统强杀进程，必须在发起安装前用 `commit()` 同步落盘；
 * - 若装前处于前台，则在 `ACTION_MY_PACKAGE_REPLACED` / `LocalShellDaemon` 回调后自动拉回原会话/任务页；
 * - 若装前处于后台且属于自动更新，则绝不乱弹前台，而是在后台原地升级原推送通知为「已自动更新」。
 */
object SelfUpdateReopenStore {
    private const val PREF_NAME = "self_update_reopen"
    private const val REQ_REOPEN_PRIMARY = 77021
    private const val REQ_REOPEN_BACKUP = 77022

    private fun buildReopenBroadcastIntent(
        appCtx: Context,
        reqCode: Int,
    ): PendingIntent {
        val i = Intent(appCtx, SelfUpdateReopenReceiver::class.java)
            .setAction("com.mtk.keyu.SELF_UPDATE_REOPEN")
        return PendingIntent.getBroadcast(
            appCtx,
            reqCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun cancelReopenAlarms(ctx: Context) {
        val appCtx = ctx.applicationContext
        val am = appCtx.getSystemService(AlarmManager::class.java) ?: return
        for (code in intArrayOf(REQ_REOPEN_PRIMARY, REQ_REOPEN_BACKUP)) {
            runCatching {
                val i = Intent(appCtx, SelfUpdateReopenReceiver::class.java)
                    .setAction("com.mtk.keyu.SELF_UPDATE_REOPEN")
                val pi = PendingIntent.getBroadcast(
                    appCtx,
                    code,
                    i,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )
                if (pi != null) {
                    am.cancel(pi)
                    pi.cancel()
                }
            }
        }
    }

    fun launchReopenActivity(appCtx: Context, snap: SelfUpdateReopenSnapshot?) {
        val reopen = Intent(appCtx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("from_self_update", true)
            .putExtra("self_update_auto", snap?.autoUpdated == true)
            .putExtra("self_update_ver", snap?.newVersion.orEmpty())
        if (!snap?.issueId.isNullOrEmpty()) {
            reopen.putExtra("open_issue", snap!!.issueId)
        } else if (!snap?.sessionId.isNullOrEmpty()) {
            reopen.putExtra("open_session", snap!!.sessionId)
            if (snap.agentId.isNotEmpty()) reopen.putExtra("open_agent_id", snap.agentId)
        }

        // 国产 ROM（HarmonyOS / HyperOS）仅在当前进程拥有活跃悬浮窗实例时放行后台拉起 Activity；
        // 若用户已授予悬浮窗权限，短暂挂载 1x1 零透明无焦点窗口即可合规通过系统前台窗口校验并在 550ms 后自动销毁。
        if (Settings.canDrawOverlays(appCtx)) {
            val mainHandler = Handler(Looper.getMainLooper())
            mainHandler.post {
                val wm = appCtx.getSystemService(WindowManager::class.java)
                var bridgeView: View? = null
                try {
                    if (wm != null) {
                        val lp = WindowManager.LayoutParams(
                            1,
                            1,
                            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                            PixelFormat.TRANSLUCENT,
                        ).apply {
                            gravity = Gravity.TOP or Gravity.START
                            x = 0
                            y = 0
                        }
                        val v = View(appCtx).apply { alpha = 0.01f }
                        wm.addView(v, lp)
                        bridgeView = v
                    }
                    mainHandler.postDelayed({
                        runCatching { appCtx.startActivity(reopen) }
                    }, 45L)
                } catch (_: Throwable) {
                    runCatching { appCtx.startActivity(reopen) }
                } finally {
                    val toRemove = bridgeView
                    if (toRemove != null && wm != null) {
                        mainHandler.postDelayed({
                            runCatching { wm.removeViewImmediate(toRemove) }
                        }, 600L)
                    }
                }
            }
        } else {
            runCatching { appCtx.startActivity(reopen) }
        }
    }

    fun recordBeforeSelfInstallSync(
        ctx: Context,
        wasForeground: Boolean,
        sessionId: String = "",
        agentId: String = "",
        sessionTitle: String = "",
        issueId: String = "",
        issueTitle: String = "",
        senderName: String = "",
        originalDigest: String = "",
        autoUpdated: Boolean = false,
        newVersion: String = "",
        prevVersion: String = "",
    ) {
        val appCtx = ctx.applicationContext
        val o = JSONObject()
            .put("fg", wasForeground)
            .put("sid", sessionId)
            .put("aid", agentId)
            .put("stitle", sessionTitle)
            .put("iid", issueId)
            .put("ititle", issueTitle)
            .put("sender", senderName)
            .put("digest", originalDigest)
            .put("auto", autoUpdated)
            .put("ver", newVersion)
            .put("prev", prevVersion)
            .put("at", System.currentTimeMillis())
        appCtx
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("snap", o.toString())
            .commit()

        cancelReopenAlarms(appCtx)
        runCatching {
            val am = appCtx.getSystemService(AlarmManager::class.java)
            if (am != null) {
                val base = SystemClock.elapsedRealtime()
                val pi1 = buildReopenBroadcastIntent(appCtx, REQ_REOPEN_PRIMARY)
                val pi2 = buildReopenBroadcastIntent(appCtx, REQ_REOPEN_BACKUP)
                am.setWindow(AlarmManager.ELAPSED_REALTIME_WAKEUP, base + 2_400L, 900L, pi1)
                am.setWindow(AlarmManager.ELAPSED_REALTIME_WAKEUP, base + 5_500L, 1_200L, pi2)
            }
        }
    }

    fun clearSync(ctx: Context) {
        val appCtx = ctx.applicationContext
        cancelReopenAlarms(appCtx)
        appCtx
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("snap")
            .commit()
    }

    @Synchronized
    fun consumeIfFresh(ctx: Context, maxAgeMs: Long = 75_000L): SelfUpdateReopenSnapshot? {
        val appCtx = ctx.applicationContext
        cancelReopenAlarms(appCtx)
        val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("snap", null) ?: return null
        prefs.edit().remove("snap").commit()
        return runCatching {
            val o = JSONObject(raw)
            val at = o.optLong("at", 0L)
            if (at <= 0L || System.currentTimeMillis() - at > maxAgeMs) return null
            SelfUpdateReopenSnapshot(
                wasForeground = o.optBoolean("fg", false),
                sessionId = o.optString("sid"),
                agentId = o.optString("aid"),
                sessionTitle = o.optString("stitle"),
                issueId = o.optString("iid"),
                issueTitle = o.optString("ititle"),
                senderName = o.optString("sender"),
                originalDigest = o.optString("digest"),
                autoUpdated = o.optBoolean("auto", false),
                newVersion = o.optString("ver"),
                prevVersion = o.optString("prev"),
                atMs = at,
            )
        }.getOrNull()
    }
}

class SelfUpdateReopenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!Api(prefs).loggedIn) return
        if (NotifPrefs.isNotifDesired(prefs) || prefs.getBoolean("bubble", false)) {
            runCatching { ReplyService.start(appCtx) }
            KeepAliveScheduler.schedule(appCtx)
        }
        val (_, recentCardApk) = runCatching { InstalledApkLedger.reconcileSelfUpdateFromCache(appCtx) }.getOrDefault(false to false)
        val snap = SelfUpdateReopenStore.consumeIfFresh(appCtx)
        when {
            snap != null && snap.wasForeground -> {
                SelfUpdateReopenStore.launchReopenActivity(appCtx, snap)
            }
            snap != null && !snap.wasForeground && snap.autoUpdated && NotifPrefs.isNotifDesired(prefs) -> {
                val appLabel = InstalledApkLedger.getInstalledAppLabel(appCtx, appCtx.packageName).ifEmpty { "Multica 助手" }
                val appIcon = InstalledApkLedger.loadAppIconBitmap(appCtx, appCtx.packageName, roundedForNotif = true)
                if (snap.issueId.isNotEmpty()) {
                    Notify.upgradeToAppAutoUpdated(
                        ctx = appCtx,
                        appLabel = appLabel,
                        pkg = appCtx.packageName,
                        newVersion = snap.newVersion,
                        prevVersion = snap.prevVersion,
                        senderName = snap.senderName,
                        originalDigest = snap.originalDigest,
                        appIconBitmap = appIcon,
                        issueId = snap.issueId,
                        issueTitle = snap.issueTitle,
                    )
                } else if (snap.sessionId.isNotEmpty()) {
                    Notify.upgradeToAppAutoUpdated(
                        ctx = appCtx,
                        appLabel = appLabel,
                        pkg = appCtx.packageName,
                        newVersion = snap.newVersion,
                        prevVersion = snap.prevVersion,
                        senderName = snap.senderName,
                        originalDigest = snap.originalDigest,
                        appIconBitmap = appIcon,
                        sessionId = snap.sessionId,
                        agentId = snap.agentId,
                        sessionTitle = snap.sessionTitle,
                    )
                }
            }
            snap == null && recentCardApk && !AppState.appInForeground -> {
                SelfUpdateReopenStore.launchReopenActivity(appCtx, null)
            }
        }
    }
}

object InstalledApkLedger {
    private const val PREF_NAME = "apk_install_ledger"
    private const val KEY_JSON = "records_v1"
    private const val MAX_ENTRIES = 200

    private val lock = Any()
    @Volatile private var hydrated = false
    @Volatile private var cacheReconciled = false
    private val map = LinkedHashMap<String, InstalledApkRecord>()
    private val iconCache = LruCache<String, ImageBitmap>(48)

    private fun ensureHydrated(ctx: Context) {
        if (hydrated) return
        synchronized(lock) {
            if (hydrated) return
            val raw = ctx.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, null)
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val root = JSONObject(raw)
                    val keys = root.keys()
                    val loaded = mutableListOf<InstalledApkRecord>()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val o = root.optJSONObject(k) ?: continue
                        val pkg = o.optString("pkg")
                        if (pkg.isEmpty()) continue
                        loaded.add(
                            InstalledApkRecord(
                                installKey = k,
                                pkg = pkg,
                                label = o.optString("label"),
                                versionName = o.optString("ver"),
                                versionCode = o.optLong("code", 0L),
                                prevVersionName = o.optString("prev"),
                                sizeBytes = o.optLong("size", 0L),
                                autoUpdated = o.optBoolean("auto", false),
                                pendingSelfCommit = o.optBoolean("pendingSelf", false),
                                updatedAtMs = o.optLong("at", 0L),
                            )
                        )
                    }
                    loaded.sortBy { it.updatedAtMs }
                    loaded.takeLast(MAX_ENTRIES).forEach { map[it.installKey] = it }
                }
            }
            hydrated = true
        }
    }

    private fun persistLocked(ctx: Context, syncCommit: Boolean = false) {
        val trim = map.values.sortedBy { it.updatedAtMs }.takeLast(MAX_ENTRIES)
        map.clear()
        val root = JSONObject()
        for (r in trim) {
            map[r.installKey] = r
            root.put(
                r.installKey,
                JSONObject()
                    .put("pkg", r.pkg)
                    .put("label", r.label)
                    .put("ver", r.versionName)
                    .put("code", r.versionCode)
                    .put("prev", r.prevVersionName)
                    .put("size", r.sizeBytes)
                    .put("auto", r.autoUpdated)
                    .put("pendingSelf", r.pendingSelfCommit)
                    .put("at", r.updatedAtMs)
            )
        }
        val editor = ctx.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, root.toString())
        if (syncCommit) editor.commit() else editor.apply()
    }

    /**
     * 自更新进程被系统强杀后的兜底对账：
     * 扫描 `cacheDir/apks/` 目录中残留在磁盘上（未及执行装后删缓存）的自身安装包，
     * 若其修改时间与系统 `PackageInfo.lastUpdateTime` 吻合，立即自动补齐该卡片的「已安装」账本并清理残留缓存。
     * 返回：`是否补齐了记录` to `该缓存包是否在最近 30 秒内刚被触发安装`。
     */
    fun reconcileSelfUpdateFromCache(ctx: Context): Pair<Boolean, Boolean> {
        val appCtx = ctx.applicationContext
        ensureHydrated(appCtx)
        val selfPi = getInstalledInfo(appCtx, appCtx.packageName) ?: return false to false
        val selfUpdateMs = selfPi.lastUpdateTime
        val dir = File(appCtx.cacheDir, "apks")
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }.orEmpty()
        if (files.isEmpty()) {
            cacheReconciled = true
            return false to false
        }
        var recordedAny = false
        var veryRecent = false
        val now = System.currentTimeMillis()
        for (f in files) {
            val fMod = f.lastModified()
            if (kotlin.math.abs(selfUpdateMs - fMod) > 240_000L && now - fMod > 240_000L) continue
            val info = Installer.inspect(appCtx, f) ?: continue
            if (info.pkg != appCtx.packageName) continue
            if (info.code > 0L && selfPi.longVersionCode < info.code) continue
            val key = f.nameWithoutExtension
            if (key.isEmpty()) continue
            if (now - fMod <= 30_000L || now - selfUpdateMs <= 30_000L) {
                veryRecent = true
            }
            synchronized(lock) {
                val existing = map[key]
                map[key] = InstalledApkRecord(
                    installKey = key,
                    pkg = info.pkg,
                    label = info.label,
                    versionName = info.version,
                    versionCode = info.code,
                    prevVersionName = existing?.prevVersionName.orEmpty(),
                    sizeBytes = info.sizeBytes,
                    autoUpdated = existing?.autoUpdated ?: false,
                    pendingSelfCommit = false,
                    updatedAtMs = maxOf(selfUpdateMs, now),
                )
                persistLocked(appCtx, syncCommit = true)
            }
            runCatching { f.delete() }
            recordedAny = true
        }
        cacheReconciled = true
        if (recordedAny) AppState.bumpPackageChange()
        return recordedAny to veryRecent
    }

    fun clearPending(ctx: Context, installKey: String) {
        if (installKey.isEmpty()) return
        val appCtx = ctx.applicationContext
        ensureHydrated(appCtx)
        var removed = false
        synchronized(lock) {
            val cur = map[installKey]
            if (cur != null && cur.pendingSelfCommit) {
                map.remove(installKey)
                persistLocked(appCtx, syncCommit = true)
                removed = true
            }
        }
        if (removed) AppState.bumpPackageChange()
    }

    fun get(ctx: Context, installKey: String): InstalledApkRecord? {
        if (installKey.isEmpty()) return null
        ensureHydrated(ctx)
        if (!cacheReconciled) {
            runCatching { reconcileSelfUpdateFromCache(ctx) }
        }
        return synchronized(lock) { map[installKey] }
    }

    fun recordInstalled(
        ctx: Context,
        installKey: String,
        pkg: String,
        label: String,
        versionName: String,
        versionCode: Long,
        prevVersionName: String,
        sizeBytes: Long,
        autoUpdated: Boolean,
        pendingSelfCommit: Boolean = false,
        syncCommit: Boolean = false,
    ) {
        if (installKey.isEmpty() || pkg.isEmpty()) return
        val appCtx = ctx.applicationContext
        ensureHydrated(appCtx)
        synchronized(iconCache) { iconCache.remove(pkg) }
        synchronized(lock) {
            val existing = map[installKey]
            val keepPrev = prevVersionName.ifEmpty { existing?.prevVersionName.orEmpty() }
            val keepAuto = autoUpdated || (existing?.autoUpdated == true && existing.versionCode == versionCode)
            map[installKey] = InstalledApkRecord(
                installKey = installKey,
                pkg = pkg,
                label = label,
                versionName = versionName,
                versionCode = versionCode,
                prevVersionName = keepPrev,
                sizeBytes = sizeBytes,
                autoUpdated = keepAuto,
                pendingSelfCommit = pendingSelfCommit,
                updatedAtMs = System.currentTimeMillis(),
            )
            persistLocked(appCtx, syncCommit = syncCommit || pendingSelfCommit || pkg == appCtx.packageName)
        }
        if (!pendingSelfCommit) {
            AppState.updateInstall(installKey) {
                it.copy(
                    phase = AppState.InstallPhase.INSTALLED,
                    pkg = pkg,
                    label = label.ifEmpty { it.label },
                    version = versionName.ifEmpty { it.version },
                    versionCode = if (versionCode > 0L) versionCode else it.versionCode,
                    prevVersion = prevVersionName.ifEmpty { it.prevVersion },
                    sizeBytes = if (sizeBytes > 0L) sizeBytes else it.sizeBytes,
                    autoUpdating = false,
                    autoUpdated = autoUpdated || it.autoUpdated,
                    notInstalledSkip = false,
                    confirmIntent = null,
                    message = "",
                )
            }
        }
        AppState.bumpPackageChange()
    }

    fun getInstalledInfo(ctx: Context, pkg: String): PackageInfo? {
        if (pkg.isBlank()) return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(pkg, 0)
            }
        }.getOrNull()
    }

    fun getInstalledVersionName(ctx: Context, pkg: String): String =
        getInstalledInfo(ctx, pkg)?.versionName.orEmpty()

    fun getInstalledAppLabel(ctx: Context, pkg: String): String {
        val pi = getInstalledInfo(ctx, pkg) ?: return ""
        val ai = pi.applicationInfo ?: return ""
        return runCatching { ctx.packageManager.getApplicationLabel(ai).toString() }.getOrDefault("")
    }

    fun loadAppIconBitmap(ctx: Context, pkg: String, roundedForNotif: Boolean = false): Bitmap? {
        if (pkg.isBlank()) return null
        return runCatching {
            val d: Drawable = ctx.packageManager.getApplicationIcon(pkg)
            val size = 128
            val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(raw)
            d.setBounds(0, 0, size, size)
            d.draw(c)
            if (!roundedForNotif) return@runCatching raw
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val oc = Canvas(out)
            val path = Path().apply {
                addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 28f, 28f, Path.Direction.CW)
            }
            oc.clipPath(path)
            oc.drawBitmap(raw, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
            out
        }.getOrNull()
    }

    fun loadAppIconImageBitmap(ctx: Context, pkg: String): ImageBitmap? {
        if (pkg.isBlank()) return null
        synchronized(iconCache) {
            iconCache.get(pkg)?.let { return it }
        }
        val bmp = loadAppIconBitmap(ctx, pkg, roundedForNotif = false)?.asImageBitmap() ?: return null
        synchronized(iconCache) {
            iconCache.put(pkg, bmp)
        }
        return bmp
    }

    fun formatVersionSummary(prevVerRaw: String, newVerRaw: String): String {
        val prev = prevVerRaw.trim().takeIf { it.isNotEmpty() }?.let { "v${it.trimStart('v', 'V')}" }
        val cur = newVerRaw.trim().takeIf { it.isNotEmpty() }?.let { "v${it.trimStart('v', 'V')}" }
        return when {
            prev != null && cur != null && prev != cur -> "$prev → $cur"
            cur != null -> cur
            prev != null -> prev
            else -> ""
        }
    }

    fun resolveCardState(
        ctx: Context,
        installKey: String,
        st: AppState.InstallStatus,
        fallbackSize: Long = 0L,
    ): ResolvedApkCardState {
        val activeBusy = st.phase == AppState.InstallPhase.DOWNLOADING ||
            st.phase == AppState.InstallPhase.VERIFYING ||
            st.phase == AppState.InstallPhase.INSTALLING ||
            st.phase == AppState.InstallPhase.AWAITING_CONFIRM
        val rec = get(ctx, installKey)
        val candidatePkg = st.pkg.ifEmpty { rec?.pkg.orEmpty() }
        val installedPi = if (candidatePkg.isNotEmpty()) getInstalledInfo(ctx, candidatePkg) else null

        if (!activeBusy && installedPi != null) {
            val targetCode = when {
                st.versionCode > 0L -> st.versionCode
                rec != null && rec.versionCode > 0L -> rec.versionCode
                else -> 0L
            }
            val pendingSelfBlocked = rec?.pendingSelfCommit == true && (
                (targetCode > 0L && installedPi.longVersionCode < targetCode) ||
                    installedPi.lastUpdateTime < rec.updatedAtMs - 500L
                )
            val matchesRecordedInstall = !pendingSelfBlocked &&
                (st.phase == AppState.InstallPhase.INSTALLED || rec != null) &&
                (targetCode <= 0L || installedPi.longVersionCode >= targetCode)
            if (matchesRecordedInstall) {
                if (rec?.pendingSelfCommit == true) {
                    synchronized(lock) {
                        map[installKey]?.let { cur ->
                            if (cur.pendingSelfCommit) {
                                map[installKey] = cur.copy(pendingSelfCommit = false)
                                persistLocked(ctx.applicationContext, syncCommit = false)
                            }
                        }
                    }
                }
                val liveLabel = installedPi.applicationInfo?.let {
                    runCatching { ctx.packageManager.getApplicationLabel(it).toString() }.getOrNull()
                }.orEmpty()
                val label = liveLabel.ifEmpty { st.label.ifEmpty { rec?.label.orEmpty() } }
                val verName = st.version.ifEmpty { rec?.versionName.orEmpty() }.ifEmpty { installedPi.versionName.orEmpty() }
                val prevVer = st.prevVersion.ifEmpty { rec?.prevVersionName.orEmpty() }
                val auto = st.autoUpdated || (rec?.autoUpdated == true)
                val sz = when {
                    st.sizeBytes > 0L -> st.sizeBytes
                    (rec?.sizeBytes ?: 0L) > 0L -> rec!!.sizeBytes
                    else -> fallbackSize
                }
                return ResolvedApkCardState(
                    isInstalled = true,
                    autoUpdated = auto,
                    isSelfApp = candidatePkg == ctx.packageName,
                    appPkg = candidatePkg,
                    appLabel = label,
                    versionSummary = formatVersionSummary(prevVer, verName),
                    sizeBytes = sz,
                    appIcon = loadAppIconImageBitmap(ctx, candidatePkg),
                )
            }
        }

        val liveIcon = if (installedPi != null && candidatePkg.isNotEmpty()) {
            loadAppIconImageBitmap(ctx, candidatePkg)
        } else null
        return ResolvedApkCardState(
            isInstalled = false,
            autoUpdated = false,
            isSelfApp = candidatePkg == ctx.packageName,
            appPkg = candidatePkg,
            appLabel = st.label,
            versionSummary = formatVersionSummary(st.prevVersion, st.version),
            sizeBytes = if (st.sizeBytes > 0L) st.sizeBytes else fallbackSize,
            appIcon = liveIcon,
        )
    }
}

// ============================================================
// 2. 三类 APK 卡片共用的素纸微霜原生图标框与状态微胶囊
// ============================================================

val ApkInstalledCardBg = Color(0xFFF7F9FE)
val ApkInstalledCardBorder = Color(0xFFD5DDF2)

@Composable
fun ApkCardIconBox(
    appIcon: ImageBitmap?,
    fallbackIcon: ImageBitmap? = null,
    isInstalled: Boolean,
    contentDescription: String = "",
) {
    val displayBmp = appIcon ?: fallbackIcon
    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFFEEF1F8))
                .border(0.5.dp, Color(0x12141822), RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (displayBmp != null) {
                Image(
                    bitmap = displayBmp,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(36.dp)
                )
            } else {
                AppIcons.PackageBox(Brand.Navy, 17.dp)
            }
        }
        if (isInstalled) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(13.5.dp)
                    .clip(CircleShape)
                    .background(Brand.Success)
                    .border(1.6.dp, ApkInstalledCardBg, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AppIcons.Check(Color.White, 8.dp)
            }
        }
    }
}

@Composable
fun ApkCardStatusPill(text: String, muted: Boolean = false) {
    val bg = if (muted) Color(0xFFEFF1F6) else Brand.AtPillBg
    val fg = if (muted) Color(0xFF555D70) else Brand.Navy
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = if (muted) FontWeight.Medium else FontWeight.SemiBold,
        color = fg,
        maxLines = 1,
        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 6.5.dp, vertical = 2.dp)
    )
}

// ============================================================
// 3. 轻量 HTTP Range 远程 APK 包名预检（未装应用免跑几百兆空流量）
// ============================================================

data class RemoteApkManifestInfo(
    val pkg: String,
    val versionCode: Long,
    val versionName: String,
    val totalBytes: Long,
)

object ApkRemotePrecheck {
    private const val EOCD_SIG = 0x06054b50
    private const val CD_SIG = 0x02014b50
    private const val LFH_SIG = 0x04034b50

    fun peek(api: Api, rawUrl: String, extraHeaders: Map<String, String> = emptyMap()): RemoteApkManifestInfo? = runCatching {
        val full = api.resolveUrl(rawUrl)
        if (!full.startsWith("http://", true) && !full.startsWith("https://", true)) return null
        val client = api.http.newBuilder()
            .connectTimeout(4000, TimeUnit.MILLISECONDS)
            .readTimeout(5000, TimeUnit.MILLISECONDS)
            .build()

        fun rangeReq(start: Long, endInclusive: Long): Request {
            val b = Request.Builder().url(full)
            if (api.isOwnServer(full) && api.token.isNotEmpty()) {
                b.header("Authorization", "Bearer ${api.token}")
                    .header("X-Workspace-Slug", api.slug)
            }
            extraHeaders.forEach { (k, v) -> b.header(k, v) }
            b.header("Range", "bytes=$start-$endInclusive")
            return b.build()
        }

        // 1. Range 0-0 拿总长度并确认服务端支持 206 Range（绝不拉整包）
        val (resolvedUrl, totalBytes) = client.newCall(rangeReq(0L, 0L)).execute().use { r ->
            if (r.code != 206) return null
            val total = r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: return null
            if (total < 1024L) return null
            r.request.url.toString() to total
        }

        fun rangeBytesFromResolved(start: Long, endInclusive: Long): ByteArray? {
            val b = Request.Builder().url(resolvedUrl)
            if (api.isOwnServer(resolvedUrl) && api.token.isNotEmpty()) {
                b.header("Authorization", "Bearer ${api.token}")
                    .header("X-Workspace-Slug", api.slug)
            }
            extraHeaders.forEach { (k, v) -> b.header(k, v) }
            b.header("Range", "bytes=$start-$endInclusive")
            return client.newCall(b.build()).execute().use { r ->
                if (r.code != 206) null else r.body?.bytes()
            }
        }

        // 2. 拉末尾 64 KB 找 ZIP EOCD
        val tailSize = minOf(65536L, totalBytes)
        val tailStart = totalBytes - tailSize
        val tail = rangeBytesFromResolved(tailStart, totalBytes - 1L) ?: return null
        val tailBuf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        var eocdPos = -1
        for (p in tail.size - 22 downTo 0) {
            if (tailBuf.getInt(p) == EOCD_SIG) {
                eocdPos = p
                break
            }
        }
        if (eocdPos < 0) return null
        val cdSize = tailBuf.getInt(eocdPos + 12).toLong() and 0xFFFFFFFFL
        val cdOffset = tailBuf.getInt(eocdPos + 16).toLong() and 0xFFFFFFFFL
        if (cdSize <= 0L || cdSize > 2L * 1024L * 1024L || cdOffset < 0L || cdOffset + cdSize > totalBytes) return null

        val cdBytes = if (cdOffset >= tailStart && cdOffset + cdSize <= totalBytes) {
            val rel = (cdOffset - tailStart).toInt()
            tail.copyOfRange(rel, (rel + cdSize.toInt()).coerceAtMost(tail.size))
        } else {
            rangeBytesFromResolved(cdOffset, cdOffset + cdSize - 1L) ?: return null
        }

        // 3. 在 Central Directory 中定位 AndroidManifest.xml
        val cdBuf = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        var manifestMethod = -1
        var manifestCompSize = 0L
        var manifestUncompSize = 0L
        var manifestLocalOffset = -1L
        while (pos + 46 <= cdBytes.size) {
            if (cdBuf.getInt(pos) != CD_SIG) break
            val method = cdBuf.getShort(pos + 10).toInt() and 0xFFFF
            val compSize = cdBuf.getInt(pos + 20).toLong() and 0xFFFFFFFFL
            val uncompSize = cdBuf.getInt(pos + 24).toLong() and 0xFFFFFFFFL
            val nameLen = cdBuf.getShort(pos + 28).toInt() and 0xFFFF
            val extraLen = cdBuf.getShort(pos + 30).toInt() and 0xFFFF
            val commentLen = cdBuf.getShort(pos + 32).toInt() and 0xFFFF
            val localOff = cdBuf.getInt(pos + 42).toLong() and 0xFFFFFFFFL
            if (pos + 46 + nameLen > cdBytes.size) break
            val entryName = String(cdBytes, pos + 46, nameLen, Charsets.UTF_8)
            if (entryName == "AndroidManifest.xml") {
                manifestMethod = method
                manifestCompSize = compSize
                manifestUncompSize = uncompSize
                manifestLocalOffset = localOff
                break
            }
            pos += 46 + nameLen + extraLen + commentLen
        }
        if (manifestLocalOffset < 0L || manifestCompSize <= 0L || manifestCompSize > 512 * 1024L || manifestUncompSize > 4 * 1024 * 1024L) {
            return null
        }

        // 4. 拉取 AndroidManifest.xml 数据块并解压解析二进制 AXML
        val fetchEnd = minOf(totalBytes - 1L, manifestLocalOffset + 30L + 256L + manifestCompSize)
        val lfhChunk = rangeBytesFromResolved(manifestLocalOffset, fetchEnd) ?: return null
        val lfhBuf = ByteBuffer.wrap(lfhChunk).order(ByteOrder.LITTLE_ENDIAN)
        if (lfhChunk.size < 30 || lfhBuf.getInt(0) != LFH_SIG) return null
        val lfhNameLen = lfhBuf.getShort(26).toInt() and 0xFFFF
        val lfhExtraLen = lfhBuf.getShort(28).toInt() and 0xFFFF
        val dataStart = 30 + lfhNameLen + lfhExtraLen
        val dataEnd = dataStart + manifestCompSize.toInt()
        val rawEntryBytes = if (dataEnd <= lfhChunk.size) {
            lfhChunk.copyOfRange(dataStart, dataEnd)
        } else {
            rangeBytesFromResolved(manifestLocalOffset + dataStart, manifestLocalOffset + dataEnd - 1L) ?: return null
        }

        val axmlBytes = when (manifestMethod) {
            0 -> rawEntryBytes
            8 -> inflateRawDeflate(rawEntryBytes, manifestUncompSize.toInt().coerceIn(256, 4 * 1024 * 1024))
            else -> return null
        }
        parseAxmlManifest(axmlBytes, totalBytes)
    }.onFailure { e ->
        android.util.Log.w("MFLOAT", "ApkRemotePrecheck failed: ${e.javaClass.simpleName}: ${e.message}")
    }.getOrNull()

    private fun inflateRawDeflate(comp: ByteArray, expectedLen: Int): ByteArray {
        val inflater = Inflater(true)
        try {
            inflater.setInput(comp)
            val bos = ByteArrayOutputStream(expectedLen)
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    bos.write(buf, 0, n)
                    if (bos.size() > 4 * 1024 * 1024) error("AXML too large")
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            return bos.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private fun parseAxmlManifest(axml: ByteArray, totalBytes: Long): RemoteApkManifestInfo? {
        if (axml.size < 16) return null
        val bb = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN)
        val xmlType = bb.getShort(0).toInt() and 0xFFFF
        val xmlHeaderSize = bb.getShort(2).toInt() and 0xFFFF
        if (xmlType != 0x0003 || xmlHeaderSize < 8) return null

        var strings: List<String> = emptyList()
        var pos = xmlHeaderSize
        while (pos + 8 <= axml.size) {
            val cType = bb.getShort(pos).toInt() and 0xFFFF
            val cHead = bb.getShort(pos + 2).toInt() and 0xFFFF
            val cSize = bb.getInt(pos + 4)
            if (cSize <= 0 || pos + cSize > axml.size) break

            if (cType == 0x0001 && cHead >= 28) {
                val strCount = bb.getInt(pos + 8)
                val flags = bb.getInt(pos + 16)
                val stringsStart = bb.getInt(pos + 20)
                val isUtf8 = (flags and (1 shl 8)) != 0
                val pool = ArrayList<String>(strCount.coerceIn(0, 65536))
                val offsetsBase = pos + cHead
                val dataBase = pos + stringsStart
                for (i in 0 until strCount.coerceAtMost(65536)) {
                    if (offsetsBase + (i + 1) * 4 > pos + cSize) break
                    val strOff = bb.getInt(offsetsBase + i * 4)
                    var cur = dataBase + strOff
                    if (cur < 0 || cur >= pos + cSize) {
                        pool.add("")
                        continue
                    }
                    if (isUtf8) {
                        val b0 = axml[cur].toInt() and 0xFF
                        cur += if ((b0 and 0x80) != 0) 2 else 1
                        if (cur >= pos + cSize) { pool.add(""); continue }
                        val l0 = axml[cur].toInt() and 0xFF
                        val byteLen = if ((l0 and 0x80) != 0) {
                            if (cur + 1 >= pos + cSize) { pool.add(""); continue }
                            val l1 = axml[cur + 1].toInt() and 0xFF
                            cur += 2
                            ((l0 and 0x7F) shl 8) or l1
                        } else {
                            cur += 1
                            l0
                        }
                        if (byteLen < 0 || cur + byteLen > pos + cSize) { pool.add(""); continue }
                        pool.add(String(axml, cur, byteLen, Charsets.UTF_8))
                    } else {
                        if (cur + 2 > pos + cSize) { pool.add(""); continue }
                        val u0 = bb.getShort(cur).toInt() and 0xFFFF
                        val charLen = if ((u0 and 0x8000) != 0) {
                            if (cur + 4 > pos + cSize) { pool.add(""); continue }
                            val u1 = bb.getShort(cur + 2).toInt() and 0xFFFF
                            cur += 4
                            ((u0 and 0x7FFF) shl 16) or u1
                        } else {
                            cur += 2
                            u0
                        }
                        val byteLen = charLen * 2
                        if (byteLen < 0 || cur + byteLen > pos + cSize) { pool.add(""); continue }
                        pool.add(String(axml, cur, byteLen, Charsets.UTF_16LE))
                    }
                }
                strings = pool
            } else if (cType == 0x0102 && cHead >= 16 && strings.isNotEmpty()) {
                val ext = pos + cHead
                if (ext + 20 <= pos + cSize) {
                    val elemNameIdx = bb.getInt(ext + 4)
                    val elemName = strings.getOrNull(elemNameIdx).orEmpty()
                    if (elemName == "manifest") {
                        val attrStart = bb.getShort(ext + 8).toInt() and 0xFFFF
                        val attrSize = bb.getShort(ext + 10).toInt() and 0xFFFF
                        val attrCount = bb.getShort(ext + 12).toInt() and 0xFFFF
                        var pkg = ""
                        var verName = ""
                        var verCodeLow = 0L
                        var verCodeHigh = 0L
                        if (attrSize >= 20) {
                            for (k in 0 until attrCount) {
                                val a = ext + attrStart + k * attrSize
                                if (a + 20 > pos + cSize) break
                                val aName = strings.getOrNull(bb.getInt(a + 4)).orEmpty()
                                val rawIdx = bb.getInt(a + 8)
                                val dType = axml[a + 15].toInt() and 0xFF
                                val dVal = bb.getInt(a + 16)
                                when (aName) {
                                    "package" -> {
                                        val idx = if (rawIdx >= 0) rawIdx else dVal
                                        pkg = strings.getOrNull(idx).orEmpty()
                                    }
                                    "versionName" -> {
                                        val idx = if (rawIdx >= 0) rawIdx else if (dType == 0x03) dVal else -1
                                        if (idx >= 0) verName = strings.getOrNull(idx).orEmpty()
                                    }
                                    "versionCode" -> {
                                        if (dType == 0x10 || dType == 0x11) verCodeLow = dVal.toLong() and 0xFFFFFFFFL
                                    }
                                    "versionCodeMajor" -> {
                                        if (dType == 0x10 || dType == 0x11) verCodeHigh = dVal.toLong() and 0xFFFFFFFFL
                                    }
                                }
                            }
                        }
                        if (pkg.isNotBlank()) {
                            return RemoteApkManifestInfo(
                                pkg = pkg,
                                versionCode = (verCodeHigh shl 32) or verCodeLow,
                                versionName = verName,
                                totalBytes = totalBytes,
                            )
                        }
                    }
                }
            }
            pos += cSize
        }
        return null
    }
}

// ============================================================
// 4. 收到新 APK 卡片自动静默覆盖更新引擎（严格只更新本机已装同签名包，绝不从 0 新装）
// ============================================================

sealed class ApkAutoUpdateSource {
    abstract val senderName: String
    abstract val originalDigest: String

    data class Chat(
        val sessionId: String,
        val agentId: String,
        override val senderName: String,
        val sessionTitle: String,
        val avatarUrl: String,
        override val originalDigest: String,
    ) : ApkAutoUpdateSource()

    data class Work(
        val issueId: String,
        val issueTitle: String,
        override val senderName: String,
        val avatarUrl: String,
        override val originalDigest: String,
    ) : ApkAutoUpdateSource()
}

private sealed class AutoApkCandidate {
    abstract val installKey: String
    data class Attachment(val att: Att) : AutoApkCandidate() {
        override val installKey: String get() = att.id
    }
    data class DirectUrl(val url: String, val label: String) : AutoApkCandidate() {
        override val installKey: String get() = "url_${urlStableHash(url)}"
    }
    data class Pgyer(val url: String, val shortcut: String, val label: String) : AutoApkCandidate() {
        override val installKey: String get() = "pgyer_$shortcut"
    }
    data class ProbeUrl(val url: String, val label: String) : AutoApkCandidate() {
        override val installKey: String get() = "probe_${urlStableHash(url)}"
    }
}

object ApkAutoUpdater {
    private const val PREF_SEEN = "apk_auto_update_seen"
    private const val KEY_SEEN_LIST = "seen_msg_keys_v1"
    private const val MAX_SEEN = 400

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serialMutex = Mutex()
    private val seenLock = Any()
    @Volatile private var seenHydrated = false
    private val seenMsgKeys = LinkedHashSet<String>()
    private val activeInstallKeys = ConcurrentHashMap.newKeySet<String>()

    private fun claimMessageOnce(ctx: Context, msgKey: String): Boolean {
        if (msgKey.isBlank()) return false
        val appCtx = ctx.applicationContext
        synchronized(seenLock) {
            if (!seenHydrated) {
                val raw = appCtx.getSharedPreferences(PREF_SEEN, Context.MODE_PRIVATE)
                    .getString(KEY_SEEN_LIST, "")
                    .orEmpty()
                if (raw.isNotEmpty()) {
                    raw.split('\n').filter { it.isNotBlank() }.takeLast(MAX_SEEN).forEach { seenMsgKeys.add(it) }
                }
                seenHydrated = true
            }
            if (!seenMsgKeys.add(msgKey)) return false
            if (seenMsgKeys.size > MAX_SEEN) {
                val keep = seenMsgKeys.toList().takeLast(MAX_SEEN)
                seenMsgKeys.clear()
                seenMsgKeys.addAll(keep)
            }
            appCtx.getSharedPreferences(PREF_SEEN, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SEEN_LIST, seenMsgKeys.joinToString("\n"))
                .apply()
            return true
        }
    }

    /**
     * 检查用户是否同时满足「自动更新安装包」开关开启 + 免确认静默装包引擎已就绪：
     * - 国产 ROM（HarmonyOS / HyperOS / ColorOS 等）下系统 PackageInstaller 即使设置 USER_ACTION_NOT_REQUIRED 仍会弹全屏确认框；
     * - 因此严格仅在内置免确认装包引擎（LocalShellEngine）已就绪时自动触发，彻底杜绝未开免确认时后台突然弹出系统安装框打断操作。
     */
    private fun isSilentAutoUpdateReady(ctx: Context): Boolean {
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("auto_install", true)) return false
        return LocalShellEngine.ensureReadyBlocking(ctx)
    }

    private fun collectCandidates(api: Api, rawContent: String, atts: List<Att>): List<AutoApkCandidate> {
        val seen = LinkedHashSet<String>()
        val list = mutableListOf<AutoApkCandidate>()

        fun addCandidate(c: AutoApkCandidate) {
            if (seen.add(c.installKey)) list.add(c)
        }

        val trimmed = rawContent.trim()
        if (trimmed.isNotEmpty()) {
            val blocks = MarkdownCache.get(trimmed) ?: parseMarkdown(trimmed).also { MarkdownCache.put(trimmed, it) }
            for (b in blocks) {
                when (b) {
                    is MdBlock.ApkLink -> {
                        val id = api.attachmentIdOf(b.url)
                        if (id != null) {
                            val att = atts.firstOrNull { it.id == id }
                                ?: Att(id, b.label.ifBlank { "安装包.apk" }, "application/vnd.android.package-archive", 0L)
                            addCandidate(AutoApkCandidate.Attachment(att))
                        } else {
                            addCandidate(AutoApkCandidate.DirectUrl(b.url, b.label))
                        }
                    }
                    is MdBlock.FileCard -> {
                        val id = api.attachmentIdOf(b.url)
                        if (id != null) {
                            val att = atts.firstOrNull { it.id == id } ?: Att(id, b.name, "", 0L)
                            if (att.name.endsWith(".apk", true)) addCandidate(AutoApkCandidate.Attachment(att))
                        } else if (looksLikeApk(b.name) || looksLikeApk(b.url)) {
                            addCandidate(AutoApkCandidate.DirectUrl(b.url, b.name))
                        }
                    }
                    is MdBlock.PgyerLink -> {
                        val sc = extractPgyerShortcut(b.url)?.lowercase()
                        if (!sc.isNullOrEmpty()) addCandidate(AutoApkCandidate.Pgyer(b.url, sc, b.label))
                    }
                    is MdBlock.InlineApkProbe, is MdBlock.SmartLink -> {
                        val u = if (b is MdBlock.InlineApkProbe) b.url else (b as MdBlock.SmartLink).url
                        val l = if (b is MdBlock.InlineApkProbe) b.label else (b as MdBlock.SmartLink).label
                        addCandidate(AutoApkCandidate.ProbeUrl(u, l))
                    }
                    else -> {
                        extractBlockInlineApkTargets(b, atts).forEach { t ->
                            when (t) {
                                is InlineApkTarget.DirectApk -> {
                                    val id = api.attachmentIdOf(t.url)
                                    if (id != null) {
                                        val att = atts.firstOrNull { it.id == id }
                                            ?: Att(id, t.label.ifBlank { "安装包.apk" }, "application/vnd.android.package-archive", 0L)
                                        addCandidate(AutoApkCandidate.Attachment(att))
                                    } else {
                                        addCandidate(AutoApkCandidate.DirectUrl(t.url, t.label))
                                    }
                                }
                                is InlineApkTarget.Pgyer -> {
                                    val sc = extractPgyerShortcut(t.url)?.lowercase()
                                    if (!sc.isNullOrEmpty()) addCandidate(AutoApkCandidate.Pgyer(t.url, sc, t.label))
                                }
                                is InlineApkTarget.ProbeCandidate -> addCandidate(AutoApkCandidate.ProbeUrl(t.url, t.label))
                            }
                        }
                    }
                }
            }
        }

        atts.filter { it.name.endsWith(".apk", ignoreCase = true) }.forEach { a ->
            addCandidate(AutoApkCandidate.Attachment(a))
        }
        return list
    }

    /**
     * 新消息（聊天新回复或工作新评论）到达时的幂等自动更新入口：
     * - 同一 msgUniqueKey 全局只消费一次（前后台双路径互不重入，翻看历史旧会话绝不触发）；
     * - Wi-Fi 与移动蜂窝网络均自动执行（仅当自动更新开关与免确认静默能力同时就绪）。
     */
    fun enqueueFromNewMessage(
        ctx: Context,
        api: Api,
        msgUniqueKey: String,
        rawContent: String,
        atts: List<Att>,
        source: ApkAutoUpdateSource,
    ) {
        val appCtx = ctx.applicationContext
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("auto_install", true)) return

        val fastHasApk = atts.any { it.name.endsWith(".apk", true) } ||
            rawContent.contains(".apk", ignoreCase = true) ||
            rawContent.contains("pgyer.com", ignoreCase = true) ||
            rawContent.contains("xcxwo.com", ignoreCase = true) ||
            rawContent.contains("/api/attachments/", ignoreCase = true) ||
            rawContent.contains("安装包") || rawContent.contains("测试包")
        if (!fastHasApk) return

        val candidates = collectCandidates(api, rawContent, atts)
        if (candidates.isEmpty()) return
        if (!claimMessageOnce(appCtx, msgUniqueKey)) return

        scope.launch {
            if (!isSilentAutoUpdateReady(appCtx)) {
                android.util.Log.i("MFLOAT", "ApkAutoUpdater skip msg=$msgUniqueKey: silent engine not ready")
                return@launch
            }
            serialMutex.withLock {
                for (cand in candidates) {
                    runCatching { processSingleCandidate(appCtx, api, cand, source) }
                }
            }
        }
    }

    private suspend fun processSingleCandidate(
        appCtx: Context,
        api: Api,
        cand: AutoApkCandidate,
        source: ApkAutoUpdateSource,
    ) {
        // 1. 解析真实下载 URL、installKey 与请求头
        val installKey: String
        val downloadUrl: String
        val headers: Map<String, String>
        var hintSize = 0L

        when (cand) {
            is AutoApkCandidate.Attachment -> {
                installKey = cand.att.id
                downloadUrl = "${api.server}/api/attachments/${cand.att.id}/download"
                headers = emptyMap()
                hintSize = cand.att.size
            }
            is AutoApkCandidate.DirectUrl -> {
                installKey = cand.installKey
                downloadUrl = cand.url
                headers = emptyMap()
            }
            is AutoApkCandidate.Pgyer -> {
                when (val res = PgyerResolver.resolveDirectApk(appCtx, cand.url)) {
                    is PgyerResolveResult.Ready -> {
                        installKey = if (res.buildKey.isNotEmpty()) "pgyer_${res.buildKey}" else "pgyer_url_${urlStableHash(cand.url)}"
                        downloadUrl = res.apkUrl
                        headers = res.headers
                        hintSize = res.meta.sizeBytes
                    }
                    else -> return // 需手动输未知密码或非 Android 包，静默放弃不打扰
                }
            }
            is AutoApkCandidate.ProbeUrl -> {
                val meta = LinkProbeCache.probe(api, cand.url, timeoutMs = 2500L) ?: return
                val kind = classifyUrl(meta.finalUrl.ifBlank { cand.url }, cand.label, meta.contentType, meta.fileName)
                if (kind != UrlKind.APK) return
                val resolved = meta.finalUrl.ifBlank { cand.url }
                installKey = "url_${urlStableHash(resolved)}"
                downloadUrl = resolved
                headers = emptyMap()
                hintSize = meta.contentLength.coerceAtLeast(0L)
            }
        }

        if (!activeInstallKeys.add(installKey)) return
        try {
            if (InstalledApkLedger.get(appCtx, installKey) != null) return
            if (!isSilentAutoUpdateReady(appCtx)) return

            // 2. 优先用 ~25KB HTTP Range 预读包名：手机未装该 App 直接跳过，0 浪费几百兆流量！
            val preManifest = ApkRemotePrecheck.peek(api, downloadUrl, headers)
            var knownOldVer = ""
            var knownLabel = ""
            if (preManifest != null) {
                val installedPi = InstalledApkLedger.getInstalledInfo(appCtx, preManifest.pkg)
                if (installedPi == null) {
                    // 核心红线：手机没有这个 App，严禁从 0 安装！
                    android.util.Log.i("MFLOAT", "ApkAutoUpdater skip uninstalled pkg=${preManifest.pkg} key=$installKey")
                    AppState.updateInstall(installKey) {
                        it.copy(
                            phase = AppState.InstallPhase.IDLE,
                            pkg = preManifest.pkg,
                            version = preManifest.versionName.ifEmpty { it.version },
                            versionCode = preManifest.versionCode,
                            sizeBytes = if (preManifest.totalBytes > 0L) preManifest.totalBytes else it.sizeBytes,
                            autoUpdating = false,
                            notInstalledSkip = true,
                            message = "",
                        )
                    }
                    return
                }
                knownOldVer = installedPi.versionName.orEmpty()
                knownLabel = InstalledApkLedger.getInstalledAppLabel(appCtx, preManifest.pkg)
                if (preManifest.totalBytes > 0L) hintSize = preManifest.totalBytes
            }

            // 3. 开始后台流式下载并实时驱动卡片「自动更新中」进度条（复用 ApkDownloadManager 注册以便用户可点 × 取消）
            val targetFile = File(appCtx.cacheDir, "apks/$installKey.apk")
            DownloadCacheCleaner.clearOtherApksBlocking(appCtx, keepPath = targetFile.absolutePath)

            AppState.updateInstall(installKey) {
                it.copy(
                    phase = AppState.InstallPhase.DOWNLOADING,
                    progress = 0f,
                    pkg = preManifest?.pkg.orEmpty().ifEmpty { it.pkg },
                    label = knownLabel.ifEmpty { it.label },
                    version = preManifest?.versionName.orEmpty().ifEmpty { it.version },
                    prevVersion = knownOldVer.ifEmpty { it.prevVersion },
                    sizeBytes = if (hintSize > 0L) hintSize else it.sizeBytes,
                    autoUpdating = true,
                    notInstalledSkip = false,
                    confirmIntent = null,
                    message = "检测到本机已安装，正在自动更新…",
                )
            }

            if (!targetFile.exists() || targetFile.length() < 1024L) {
                ApkDownloadManager.clearCancelled(installKey)
                api.downloadUrl(
                    rawUrl = downloadUrl,
                    dest = targetFile,
                    extraHeaders = headers,
                    onBytes = { read, total ->
                        if (ApkDownloadManager.isCancelled(installKey)) return@downloadUrl
                        val msg = if (total > 0L) {
                            "正在自动下载更新（${Installer.formatSize(read)} / ${Installer.formatSize(total)}）"
                        } else {
                            "正在自动下载更新（${Installer.formatSize(read)}）"
                        }
                        AppState.updateInstall(installKey) {
                            it.copy(
                                sizeBytes = if (total > 0L) total else it.sizeBytes,
                                message = msg,
                            )
                        }
                    },
                    onCall = { call -> ApkDownloadManager.registerExternalCall(installKey, call) },
                    onProgress = { p ->
                        if (ApkDownloadManager.isCancelled(installKey)) return@downloadUrl
                        AppState.updateInstall(installKey) { it.copy(progress = p) }
                    }
                )
                ApkDownloadManager.unregisterExternalCall(installKey)
            }
            if (ApkDownloadManager.isCancelled(installKey)) return

            // 4. 下载完成：完整校验 APK 包名、本机已安装状态与签名一致性（双重保险绝不从 0 安装）
            AppState.updateInstall(installKey) {
                it.copy(phase = AppState.InstallPhase.VERIFYING, autoUpdating = true, message = "校验已装应用与签名…")
            }
            val info = Installer.inspect(appCtx, targetFile) ?: run {
                runCatching { targetFile.delete() }
                AppState.updateInstall(installKey) {
                    it.copy(phase = AppState.InstallPhase.IDLE, autoUpdating = false, message = "")
                }
                return
            }

            val installedPi = InstalledApkLedger.getInstalledInfo(appCtx, info.pkg)
            if (installedPi == null) {
                runCatching { targetFile.delete() }
                AppState.updateInstall(installKey) {
                    it.copy(
                        phase = AppState.InstallPhase.IDLE,
                        pkg = info.pkg,
                        label = info.label,
                        version = info.version,
                        versionCode = info.code,
                        sizeBytes = info.sizeBytes,
                        autoUpdating = false,
                        notInstalledSkip = true,
                        message = "",
                    )
                }
                return
            }

            if (Installer.signatureMatchesInstalled(appCtx, targetFile, info.pkg) != true) {
                runCatching { targetFile.delete() }
                AppState.updateInstall(installKey) {
                    it.copy(
                        phase = AppState.InstallPhase.IDLE,
                        pkg = info.pkg,
                        label = info.label,
                        version = info.version,
                        versionCode = info.code,
                        sizeBytes = info.sizeBytes,
                        autoUpdating = false,
                        message = "与本机已装版本签名不一致，未自动覆盖",
                    )
                }
                return
            }

            val prevVer = installedPi.versionName.orEmpty()
            val liveAppLabel = InstalledApkLedger.getInstalledAppLabel(appCtx, info.pkg).ifEmpty { info.label }

            // 5. 执行免确认静默覆盖更新（严禁回落弹系统全屏安装框）
            if (!LocalShellEngine.ensureReadyBlocking(appCtx)) {
                AppState.updateInstall(installKey) {
                    it.copy(
                        phase = AppState.InstallPhase.IDLE,
                        pkg = info.pkg,
                        label = liveAppLabel,
                        version = info.version,
                        versionCode = info.code,
                        prevVersion = prevVer,
                        sizeBytes = info.sizeBytes,
                        autoUpdating = false,
                        message = "",
                    )
                }
                return
            }
            AppState.updateInstall(installKey) {
                it.copy(
                    phase = AppState.InstallPhase.INSTALLING,
                    pkg = info.pkg,
                    label = liveAppLabel,
                    version = info.version,
                    versionCode = info.code,
                    prevVersion = prevVer,
                    sizeBytes = info.sizeBytes,
                    autoUpdating = true,
                    message = "正在静默覆盖更新…",
                )
            }
            val isSelf = info.pkg == appCtx.packageName
            val wasFg = AppState.appInForeground
            if (isSelf) {
                InstalledApkLedger.recordInstalled(
                    ctx = appCtx,
                    installKey = installKey,
                    pkg = info.pkg,
                    label = liveAppLabel,
                    versionName = info.version,
                    versionCode = info.code,
                    prevVersionName = prevVer,
                    sizeBytes = info.sizeBytes,
                    autoUpdated = true,
                    pendingSelfCommit = true,
                    syncCommit = true,
                )
                when (source) {
                    is ApkAutoUpdateSource.Chat -> SelfUpdateReopenStore.recordBeforeSelfInstallSync(
                        ctx = appCtx,
                        wasForeground = wasFg,
                        sessionId = if (wasFg) AppState.foregroundSessionId.orEmpty().ifEmpty { source.sessionId } else source.sessionId,
                        agentId = source.agentId,
                        sessionTitle = source.sessionTitle,
                        issueId = if (wasFg) AppState.foregroundIssueId.orEmpty() else "",
                        senderName = source.senderName,
                        originalDigest = source.originalDigest,
                        autoUpdated = true,
                        newVersion = info.version,
                        prevVersion = prevVer,
                    )
                    is ApkAutoUpdateSource.Work -> SelfUpdateReopenStore.recordBeforeSelfInstallSync(
                        ctx = appCtx,
                        wasForeground = wasFg,
                        sessionId = if (wasFg) AppState.foregroundSessionId.orEmpty() else "",
                        issueId = if (wasFg) AppState.foregroundIssueId.orEmpty().ifEmpty { source.issueId } else source.issueId,
                        issueTitle = source.issueTitle,
                        senderName = source.senderName,
                        originalDigest = source.originalDigest,
                        autoUpdated = true,
                        newVersion = info.version,
                        prevVersion = prevVer,
                    )
                }
            }
            val reopenPkg = if (isSelf && wasFg) appCtx.packageName else ""
            val res = LocalShellEngine.installApk(appCtx, targetFile, reopenSelfPkg = reopenPkg)
            if (res.isSuccess) {
                android.util.Log.i("MFLOAT", "ApkAutoUpdater silent updated pkg=${info.pkg} ver=${info.version} key=$installKey")
                Installer.deleteCachedApkAsync(appCtx, installKey)
                InstalledApkLedger.recordInstalled(
                    ctx = appCtx,
                    installKey = installKey,
                    pkg = info.pkg,
                    label = liveAppLabel,
                    versionName = info.version,
                    versionCode = info.code,
                    prevVersionName = prevVer,
                    sizeBytes = info.sizeBytes,
                    autoUpdated = true,
                )
                deliverAutoUpdatedFeedback(appCtx, liveAppLabel, info.pkg, info.version, prevVer, source)
            } else {
                if (isSelf) {
                    InstalledApkLedger.clearPending(appCtx, installKey)
                    SelfUpdateReopenStore.clearSync(appCtx)
                }
                AppState.updateInstall(installKey) {
                    it.copy(
                        phase = AppState.InstallPhase.IDLE,
                        pkg = info.pkg,
                        label = liveAppLabel,
                        version = info.version,
                        versionCode = info.code,
                        prevVersion = prevVer,
                        sizeBytes = info.sizeBytes,
                        autoUpdating = false,
                        message = "免确认权限受限，可点右侧手动完成更新",
                    )
                }
            }
        } catch (e: Throwable) {
            android.util.Log.w("MFLOAT", "ApkAutoUpdater failed key=$installKey: ${e.message}")
            ApkDownloadManager.unregisterExternalCall(installKey)
            AppState.updateInstall(installKey) {
                it.copy(phase = AppState.InstallPhase.IDLE, autoUpdating = false, message = "")
            }
        } finally {
            activeInstallKeys.remove(installKey)
        }
    }

    private fun deliverAutoUpdatedFeedback(
        appCtx: Context,
        appLabel: String,
        pkg: String,
        newVer: String,
        prevVer: String,
        source: ApkAutoUpdateSource,
    ) {
        if (pkg == appCtx.packageName) return
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val cleanVer = newVer.trim().takeIf { it.isNotEmpty() }?.let { "v${it.trimStart('v', 'V')}" }
        val cleanOld = prevVer.trim().takeIf { it.isNotEmpty() }?.let { "v${it.trimStart('v', 'V')}" }
        val headline = if (cleanVer != null) "$appLabel 已自动更新至 $cleanVer" else "$appLabel 已自动更新完成"
        val transition = when {
            cleanOld != null && cleanVer != null && cleanOld != cleanVer -> "已从 $cleanOld 静默覆盖更新至 $cleanVer"
            cleanVer != null -> "已静默覆盖更新至 $cleanVer"
            else -> "已静默覆盖更新完成"
        }

        if (AppState.appInForeground) {
            val viewingSamePlace = when (source) {
                is ApkAutoUpdateSource.Chat -> AppState.foregroundSessionId == source.sessionId
                is ApkAutoUpdateSource.Work -> AppState.foregroundIssueId == source.issueId
            }
            if (viewingSamePlace) {
                AppState.showToast(headline)
            } else if (NotifPrefs.isInAppBannerEnabled(prefs)) {
                when (source) {
                    is ApkAutoUpdateSource.Chat -> AppState.showInAppBanner(
                        title = headline,
                        tag = "已更新",
                        summary = "${source.senderName}：$transition",
                        avatarUrl = source.avatarUrl,
                        sessionId = source.sessionId,
                        agentId = source.agentId,
                    )
                    is ApkAutoUpdateSource.Work -> AppState.showInAppBanner(
                        title = headline,
                        tag = "已更新",
                        summary = "${source.senderName}：$transition",
                        avatarUrl = source.avatarUrl,
                        issueId = source.issueId,
                    )
                }
            } else {
                AppState.showToast(headline)
            }
        } else {
            if (NotifPrefs.isNotifDesired(prefs)) {
                val appIcon = InstalledApkLedger.loadAppIconBitmap(appCtx, pkg, roundedForNotif = true)
                when (source) {
                    is ApkAutoUpdateSource.Chat -> {
                        if (!AppState.isSessionMuted(prefs, source.sessionId)) {
                            Notify.upgradeToAppAutoUpdated(
                                ctx = appCtx,
                                appLabel = appLabel,
                                pkg = pkg,
                                newVersion = newVer,
                                prevVersion = prevVer,
                                senderName = source.senderName,
                                originalDigest = source.originalDigest,
                                appIconBitmap = appIcon,
                                sessionId = source.sessionId,
                                agentId = source.agentId,
                                sessionTitle = source.sessionTitle,
                            )
                        }
                    }
                    is ApkAutoUpdateSource.Work -> {
                        if (NotifPrefs.isWorkNotifyEnabled(prefs) && !AppState.isIssueMuted(prefs, source.issueId)) {
                            Notify.upgradeToAppAutoUpdated(
                                ctx = appCtx,
                                appLabel = appLabel,
                                pkg = pkg,
                                newVersion = newVer,
                                prevVersion = prevVer,
                                senderName = source.senderName,
                                originalDigest = source.originalDigest,
                                appIconBitmap = appIcon,
                                issueId = source.issueId,
                                issueTitle = source.issueTitle,
                            )
                        }
                    }
                }
            }
            if (AppState.bubbleRunning.value && prefs.getBoolean("bubble_alert", true)) {
                val notice = when (source) {
                    is ApkAutoUpdateSource.Chat -> AppState.CompletionNotice(
                        sessionId = source.sessionId,
                        agentId = source.agentId,
                        agentName = appLabel,
                        avatarUrl = source.avatarUrl,
                        summary = "$transition，可直接打开验收",
                        hasApk = true,
                        installedPkg = pkg,
                    )
                    is ApkAutoUpdateSource.Work -> AppState.CompletionNotice(
                        issueId = source.issueId,
                        agentName = appLabel,
                        avatarUrl = source.avatarUrl,
                        summary = "$transition，可直接打开验收",
                        hasApk = true,
                        installedPkg = pkg,
                    )
                }
                AppState.completionNotice.value = notice
                AppState.notifyBubble()
                FloatPanelOverlay.showCompletion(appCtx, notice)
            }
        }
    }
}
