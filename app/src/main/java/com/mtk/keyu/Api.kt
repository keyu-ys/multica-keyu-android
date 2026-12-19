package com.mtk.keyu

import android.content.SharedPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class AuthExpired(
    message: String = "登录已失效，请重新登录",
    val kind: AccessRevocationKind = AccessRevocationKind.SESSION_EXPIRED,
) : Exception(message)

data class UserProfile(val name: String, val email: String, val avatarUrl: String)
data class AgentSkillRef(
    val id: String,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
)
data class ChatShare(
    val issueId: String,
    val identifier: String,
    val title: String,
    val status: String,
    val sessionId: String,
    val msgId: String,
    val toNames: String,
    val createdAt: String,
    val lastActivityAt: String,
)
/** 技能 / MCP 的统一展示项：description 对技能是简介，对 MCP 是传输方式。 */
data class AgentToolItem(
    val id: String,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
)
data class Agent(
    val id: String,
    val name: String,
    val desc: String = "",
    val status: String = "",
    val avatarUrl: String = "",
    val canInvoke: Boolean = false,
    val ownerId: String = "",
    val isOwner: Boolean = false,
    val runtimeId: String = "",
    val runtimeBound: Boolean = true,
    val runtimeMode: String = "",
    val model: String = "",
    val thinkingLevel: String = "",
    val serviceTier: String = "",
    val maxConcurrentTasks: Int = 6,
    val permissionMode: String = "private",
    val permissionWorkspaceWide: Boolean = false,
    val permissionMemberIds: List<String> = emptyList(),
    val instructions: String = "",
    val skills: List<AgentSkillRef> = emptyList(),
)
data class AgentRuntime(
    val id: String,
    val name: String,
    val provider: String,
    val status: String,
    val deviceInfo: String = "",
    val daemonId: String = "",
    val ownerId: String = "",
    val visibility: String = "private",
    val canUse: Boolean = true,
) {
    val isOnline: Boolean get() = status.equals("online", ignoreCase = true)
    val hostLabel: String get() = deviceInfo.substringBefore(" · ").trim()
}
data class RuntimeThinkingOption(
    val value: String,
    val label: String,
    val description: String = "",
)
data class RuntimeServiceTierOption(
    val id: String,
    val name: String,
    val description: String = "",
)
data class RuntimeModelOption(
    val id: String,
    val label: String,
    val provider: String = "",
    val isDefault: Boolean = false,
    val thinkingLevels: List<RuntimeThinkingOption> = emptyList(),
    val defaultThinkingLevel: String = "",
    val serviceTiers: List<RuntimeServiceTierOption> = emptyList(),
    val supportsExplicitStandardTier: Boolean = false,
)
data class RuntimeModelCatalog(
    val runtimeId: String,
    val status: String,
    val supported: Boolean = true,
    val models: List<RuntimeModelOption> = emptyList(),
    val error: String = "",
    val cached: Boolean = false,
)
data class RuntimeRateLimitWindow(
    val kind: String,
    val usedPercent: Double? = null,
    val windowMinutes: Long = 0L,
    val resetsAt: String = "",
    val status: String = "",
    val group: String = "",
    val label: String = "",
)
data class RuntimeRateLimitCredits(
    val hasCredits: Boolean = false,
    val unlimited: Boolean = false,
    val balance: String = "",
)
data class RuntimeRateLimitSnapshot(
    val runtimeId: String,
    val planType: String = "",
    val status: String = "",
    val windows: List<RuntimeRateLimitWindow> = emptyList(),
    val credits: RuntimeRateLimitCredits? = null,
    val observedAt: String = "",
)
data class RuntimeUsageRow(
    val runtimeId: String,
    val provider: String,
    val model: String,
    val date: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val cacheReadTokens: Long,
    val cacheWriteTokens: Long,
)
data class Session(
    val id: String,
    val agentId: String,
    val title: String,
    val updatedAt: String,
    val unread: Boolean,
    val pinned: Boolean,
    val lastRole: String = "",
    val lastContent: String = "",
)
data class QueuedTask(
    val taskId: String,
    val status: String,
    val content: String,
    val messageId: String = "",
    val createdAt: String = "",
    val messageKind: String = "",
    val attachmentCount: Int = 0,
)
data class PendingTask(
    val taskId: String,
    val status: String,
    val chatSessionId: String = "",
    val createdAt: String = "",
    val waitReason: String = "",
    val canSupplement: Boolean = false,
    val queuedTasks: List<QueuedTask> = emptyList(),
)
data class TaskMsg(
    val seq: Int,
    val type: String,
    val tool: String,
    val content: String,
    val summary: String = "",
    val target: String = "",
    val command: String = "",
    val createdAt: String = "",
)
data class CancelResult(val restoredText: String?)
data class Att(val id: String, val name: String, val type: String, val size: Long = 0L)
data class Msg(
    val id: String,
    val role: String,
    val content: String,
    val createdAt: String,
    val failed: Boolean,
    val elapsedMs: Long?,
    val atts: List<Att>,
    val taskId: String? = null,
    val messageKind: String = "message",
) {
    /** 定时/后台唤醒触发的输入占位消息（服务端隐去正文，只作为自动跟进分隔）。 */
    val isWakeupRow: Boolean
        get() = messageKind == "wakeup" ||
            (role == "user" && messageKind != "onboarding_kickoff" && content.trim().isEmpty() && atts.isEmpty())

    /** 新手引导系统触发消息，不在聊天列表里显示。 */
    val isHiddenSystemMsg: Boolean
        get() = messageKind == "onboarding_kickoff"
}
data class MsgPage(
    val messages: List<Msg>,
    val hasMore: Boolean,
    val nextCreatedAt: String? = null,
    val nextId: String? = null,
)

data class UrlProbeMeta(
    val finalUrl: String,
    val contentType: String,
    val fileName: String,
    val contentLength: Long,
)

/** 直连 Multica 服务端的极简客户端。严格以服务端 401/账号停用 403/二次核验工作区成员失效为准，网络抖动不会清掉登录态。 */
class Api(private val prefs: SharedPreferences) {
    companion object {
        /** 全应用共用一个连接池：回前台时可一次性清掉后台期间被系统/NAT 静默断开的死连接。 */
        private val sharedHttp: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()

        /** 共享连接池的短超时客户端：供消息/运行态高频同步接口使用，避免踩中僵尸连接卡死 45 秒。 */
        private val sharedFastHttp: OkHttpClient = sharedHttp.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .build()

        private val wsVerifyLock = Any()
        @Volatile private var lastWsVerifiedOkKey: String = ""
        @Volatile private var lastWsVerifiedOkAtMs: Long = 0L
        private val inFlightFastCalls = java.util.concurrent.CopyOnWriteArraySet<okhttp3.Call>()

        /** 丢弃所有空闲连接，并按需取消卡死在半路的短超时同步请求，避免回前台后继续卡死。 */
        fun resetConnections(cancelInFlight: Boolean = false) {
            if (cancelInFlight) {
                for (c in inFlightFastCalls) {
                    runCatching { c.cancel() }
                }
            }
            runCatching { sharedHttp.connectionPool.evictAll() }
        }
    }

    internal val http = sharedHttp
    private val fastHttp = sharedFastHttp
    private val json = "application/json".toMediaType()
    val server get() = prefs.getString("server", BuildConfig.DEFAULT_SERVER)!!.trim().trimEnd('/')
    val slug get() = prefs.getString("slug", BuildConfig.DEFAULT_SLUG)!!.trim()
    val token get() = prefs.getString("token", "")!!
    val loggedIn get() = token.isNotEmpty()

    fun call(path: String, method: String = "GET", body: JSONObject? = null, auth: Boolean = true): String =
        callWithClient(http, path, method, body, auth)

    private fun callFast(path: String, method: String = "GET", body: JSONObject? = null, auth: Boolean = true): String =
        callWithClient(fastHttp, path, method, body, auth)

    private fun callWithClient(
        client: OkHttpClient,
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        auth: Boolean = true
    ): String {
        val b = Request.Builder().url(server + path)
        if (auth) b.header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug)
        when {
            body != null -> b.method(method, body.toString().toRequestBody(json))
            method != "GET" -> b.method(method, "{}".toRequestBody(json))
        }
        return exec(b.build(), client)
    }

    private fun parseErrorBody(text: String): Pair<String, String> {
        val obj = runCatching { JSONObject(text) }.getOrNull()
        val msg = obj?.optString("error").orEmpty().trim()
        val code = obj?.optString("code").orEmpty().trim()
        return msg to code
    }

    private fun buildAuthExpiredOrNull(httpCode: Int, text: String): AuthExpired? {
        val (msg, code) = parseErrorBody(text)
        return when {
            httpCode == 401 && code.equals("account_deleted", ignoreCase = true) ->
                AuthExpired("当前账号已注销，本地离线缓存已清理", AccessRevocationKind.ACCOUNT_DELETED)
            httpCode == 401 ->
                AuthExpired("登录已失效，本地离线缓存已清理，请重新登录", AccessRevocationKind.SESSION_EXPIRED)
            httpCode == 403 && (
                code.equals("access_not_allowed", ignoreCase = true) ||
                    msg.equals("account disabled", ignoreCase = true)
                ) ->
                AuthExpired("当前账号已停用或无权访问，本地离线缓存已清理", AccessRevocationKind.ACCOUNT_DISABLED)
            else -> null
        }
    }

    private fun exec(req: Request, client: OkHttpClient = http): String {
        val call = client.newCall(req)
        val trackedFast = client === fastHttp
        if (trackedFast) inFlightFastCalls.add(call)
        return try {
            call.execute().use { r ->
                val text = r.body?.string().orEmpty()
                val hasAuth = req.header("Authorization") != null
                if (hasAuth) {
                    buildAuthExpiredOrNull(r.code, text)?.let { ex ->
                        AccessRevocationManager.handleException(prefs, ex)
                        throw ex
                    }
                    if (r.code == 404) {
                        val reqSlug = req.header("X-Workspace-Slug").orEmpty().trim()
                        val (msg, _) = parseErrorBody(text)
                        if (reqSlug.isNotEmpty() &&
                            req.url.encodedPath != "/api/workspaces" &&
                            msg.equals("workspace not found", ignoreCase = true)
                        ) {
                            verifyWorkspaceAccess(expectedSlug = reqSlug, force = false)
                        }
                    }
                }
                if (!r.isSuccessful) {
                    val (msg, _) = parseErrorBody(text)
                    error("HTTP ${r.code} ${msg.ifEmpty { text.take(160) }}")
                }
                text
            }
        } finally {
            if (trackedFast) inFlightFastCalls.remove(call)
        }
    }

    private fun parseWorkspaceSummaries(raw: String): List<WorkspaceSummary>? {
        val trimmed = raw.trimStart()
        val arr = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).optJSONArray("workspaces") }.getOrNull()
            else -> null
        } ?: return null
        return (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val s = o.optString("slug").trim()
            if (s.isEmpty()) null
            else WorkspaceSummary(
                id = o.optString("id").trim(),
                slug = s,
                name = o.optString("name").trim().ifEmpty { s },
            )
        }
    }

    /** 拉取当前账号有权限访问的全部工作区摘要（走标准鉴权，不附带 X-Workspace-Slug）。 */
    fun listWorkspaces(): List<WorkspaceSummary> {
        val raw = call("/api/workspaces")
        return parseWorkspaceSummaries(raw).orEmpty()
    }

    /**
     * 权威核验当前账号是否仍属于 `expectedSlug` 工作区：
     * - 仅当服务端 `GET /api/workspaces` 明确返回 200 且合法工作区列表中不含 `expectedSlug` 时，
     *   才判定已失去访问权限并触发清理；网络超时、5xx 或格式异常绝不误清。
     */
    fun verifyWorkspaceAccess(expectedSlug: String = slug, force: Boolean = false): Boolean {
        val reqServer = server
        val reqToken = token
        val reqSlug = expectedSlug.trim()
        if (reqServer.isEmpty() || reqToken.isEmpty() || reqSlug.isEmpty()) return true
        // 若用户刚在设置里改了 slug，放弃旧请求的核验，避免误杀新配置
        if (!slug.equals(reqSlug, ignoreCase = true)) return true

        val okKey = "$reqServer|$reqSlug|${reqToken.takeLast(12)}"
        if (!force) {
            synchronized(wsVerifyLock) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastWsVerifiedOkKey == okKey && now - lastWsVerifiedOkAtMs < 3_000L) {
                    return true
                }
            }
        }

        val req = Request.Builder()
            .url("$reqServer/api/workspaces")
            .header("Authorization", "Bearer $reqToken")
            .build()
        val outcome = runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                r.code to text
            }
        }.getOrNull() ?: return true

        val (code, text) = outcome
        buildAuthExpiredOrNull(code, text)?.let { ex ->
            if (token == reqToken) {
                AccessRevocationManager.handleException(prefs, ex)
                throw ex
            }
            return true
        }
        if (code != 200) return true
        val list = parseWorkspaceSummaries(text) ?: return true

        // 二次确认配置未在核验期间被用户切走
        if (server != reqServer || token != reqToken || !slug.equals(reqSlug, ignoreCase = true)) {
            return true
        }
        if (list.any { it.slug.equals(reqSlug, ignoreCase = true) }) {
            synchronized(wsVerifyLock) {
                lastWsVerifiedOkKey = okKey
                lastWsVerifiedOkAtMs = android.os.SystemClock.elapsedRealtime()
            }
            return true
        }

        val ex = WorkspaceAccessRevoked(lostSlug = reqSlug, remainingWorkspaces = list)
        AccessRevocationManager.handleException(prefs, ex)
        throw ex
    }

    /** 权威核验当前账号凭证是否仍有效（用于 WebSocket 收到账号级拒绝信号后的二次确认）。 */
    fun verifyAccountAlive(): Boolean {
        val reqServer = server
        val reqToken = token
        if (reqServer.isEmpty() || reqToken.isEmpty()) return false
        val req = Request.Builder()
            .url("$reqServer/api/me")
            .header("Authorization", "Bearer $reqToken")
            .build()
        val outcome = runCatching {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                r.code to text
            }
        }.getOrNull() ?: return true
        val (code, text) = outcome
        buildAuthExpiredOrNull(code, text)?.let { ex ->
            if (token == reqToken) {
                AccessRevocationManager.handleException(prefs, ex)
                throw ex
            }
        }
        return code in 200..299
    }

    fun sendCode(email: String) { call("/auth/send-code", "POST", JSONObject().put("email", email), auth = false) }
    fun verify(email: String, code: String) {
        val t = JSONObject(call("/auth/verify-code", "POST", JSONObject().put("email", email).put("code", code), auth = false)).optString("token")
        require(t.isNotEmpty()) { "服务器没有返回登录凭证" }
        prefs.edit().putString("token", t).putString("email", email).commit()
        AccessRevocationManager.clearBlockedState(prefs)
        if (slug.isEmpty()) ensureDefaultWorkspaceSlug()
    }

    /** 未预设工作区时，登录后自动拉取账号下第一个工作区并写入本地，做到官方云端开箱即登。 */
    fun ensureDefaultWorkspaceSlug() {
        runCatching {
            val firstSlug = listWorkspaces().firstOrNull()?.slug.orEmpty()
            if (firstSlug.isNotEmpty()) {
                prefs.edit().putString("slug", firstSlug).commit()
            }
        }
    }

    fun refresh() {
        try {
            JSONObject(call("/api/auth/refresh", "POST")).optString("token").takeIf { it.isNotEmpty() }
                ?.let { prefs.edit().putString("token", it).apply() }
        } catch (e: AuthExpired) {
            throw e
        } catch (_: Throwable) {
            // 兼容旧版未实现 refresh 的服务端与瞬时网络抖动
        }
    }

    fun meProfile(): UserProfile {
        val o = JSONObject(call("/api/me"))
        val name = o.optString("name").ifEmpty { o.optString("email").substringBefore("@") }
        val email = o.optString("email").ifEmpty { prefs.getString("email", "")!! }
        val avatar = if (o.isNull("avatar_url")) "" else o.optString("avatar_url")
        val uid = o.optString("id")
        if (uid.isNotEmpty()) AppState.myUserId = uid
        prefs.edit()
            .putString("user_id", uid)
            .putString("user_name", name)
            .putString("email", email)
            .putString("user_avatar", avatar)
            .apply()
        return UserProfile(name, email, avatar).also { AppState.setMeProfile(it) }
    }

    fun me(): String = meProfile().name

    /**
     * 对齐 Multica 服务端 MUL-3963 调用权限规则（permission_mode + invocation_targets）：
     * - owner_id == 当前用户：始终允许
     * - permission_mode == "private"：仅 owner 允许
     * - permission_mode == "public_to"：target_type == "workspace" 或 (target_type == "member" && target_id == 当前用户)
     */
    private fun canCurrentUserInvoke(o: JSONObject, myUserId: String): Boolean {
        if (myUserId.isEmpty()) return false
        val ownerId = if (o.isNull("owner_id")) "" else o.optString("owner_id").trim()
        if (ownerId.isNotEmpty() && ownerId == myUserId) return true
        val permMode = if (o.isNull("permission_mode")) "" else o.optString("permission_mode").trim()
        if (permMode == "private") return false
        val targets = o.optJSONArray("invocation_targets")
        if (targets != null) {
            for (i in 0 until targets.length()) {
                val t = targets.optJSONObject(i) ?: continue
                val tt = t.optString("target_type").trim()
                val tid = t.optString("target_id").trim()
                if (tt == "workspace") return true
                if (tt == "member" && tid == myUserId) return true
            }
        }
        if (permMode.isEmpty() && o.optString("visibility").trim() == "workspace") return true
        return false
    }

    private fun parseAgent(o: JSONObject, myId: String): Agent {
        val desc = o.str("description")
            .ifEmpty { o.str("role") }
            .replace(Regex("\\s+"), " ")
            .trim()
        val avatar = o.str("avatar_url")
        val invocable = canCurrentUserInvoke(o, myId)
        val ownerId = o.str("owner_id").trim()
        val isOwner = myId.isNotEmpty() && ownerId == myId
        val permMode = o.str("permission_mode").trim().ifEmpty {
            if (o.str("visibility").trim() == "workspace") "public_to" else "private"
        }
        val targets = o.optJSONArray("invocation_targets")
        var wsWide = false
        val permMemberIds = mutableListOf<String>()
        if (targets != null) {
            for (i in 0 until targets.length()) {
                val t = targets.optJSONObject(i) ?: continue
                val tt = t.str("target_type").trim()
                if (tt == "workspace") {
                    wsWide = true
                } else if (tt == "member") {
                    val tid = t.str("target_id").trim()
                    if (tid.isNotEmpty()) permMemberIds += tid
                }
            }
        }
        if (permMode == "public_to" && (targets == null || targets.length() == 0) && o.str("visibility").trim() == "workspace") {
            wsWide = true
        }
        val skillsArr = o.optJSONArray("skills")
        val skills = if (skillsArr != null) {
            (0 until skillsArr.length()).mapNotNull { idx ->
                val s = skillsArr.optJSONObject(idx) ?: return@mapNotNull null
                val name = s.str("name").trim()
                if (name.isEmpty()) null else AgentSkillRef(
                    id = s.str("id"),
                    name = name,
                    description = s.str("description").trim(),
                    enabled = s.optBoolean("enabled", true)
                )
            }
        } else emptyList()
        val rtId = o.str("runtime_id").trim()
        val rtBound = if (o.has("runtime_bound")) o.optBoolean("runtime_bound", rtId.isNotEmpty()) else rtId.isNotEmpty()
        return Agent(
            id = o.str("id").trim(),
            name = o.str("name"),
            desc = desc,
            status = o.str("status"),
            avatarUrl = avatar,
            canInvoke = invocable,
            ownerId = ownerId,
            isOwner = isOwner,
            runtimeId = rtId,
            runtimeBound = rtBound,
            runtimeMode = o.str("runtime_mode"),
            model = o.str("model").trim(),
            thinkingLevel = o.str("thinking_level").trim(),
            serviceTier = o.str("service_tier").trim(),
            maxConcurrentTasks = o.optInt("max_concurrent_tasks", 6).coerceIn(1, 50),
            permissionMode = permMode,
            permissionWorkspaceWide = wsWide,
            permissionMemberIds = permMemberIds.distinct(),
            instructions = o.str("instructions"),
            skills = skills,
        )
    }

    private fun ensureMyUserId(): String {
        var myId = prefs.getString("user_id", "").orEmpty().trim()
        if (myId.isEmpty()) {
            runCatching { meProfile() }
            myId = prefs.getString("user_id", "").orEmpty().trim()
        }
        if (myId.isNotEmpty() && AppState.myUserId != myId) AppState.myUserId = myId
        return myId
    }

    @Volatile private var lastAgentsFetchAt: Long = 0L
    @Volatile private var lastAgentsFetchScope: String = ""
    @Volatile private var lastArchivedFetchAt: Long = 0L
    @Volatile private var lastArchivedFetchScope: String = ""
    @Volatile private var lastSquadsFetchAt: Long = 0L
    @Volatile private var lastSquadsFetchScope: String = ""

    fun agents(force: Boolean = true): List<Agent> {
        val scope = "$server|$slug"
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = AppState.allAgents()
        if (!force && lastAgentsFetchScope == scope && lastAgentsFetchAt > 0L && (now - lastAgentsFetchAt) < 60_000L && cached.isNotEmpty()) {
            return cached
        }
        val myId = ensureMyUserId()
        val raw = call("/api/agents")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("agents") ?: JSONArray()
        val archived = HashMap<String, Triple<String, String, String>>()
        val active = mutableListOf<Agent>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val isArch = !o.isNull("archived_at") && o.optString("archived_at").isNotEmpty()
            if (isArch) {
                val id = o.str("id").trim()
                val name = o.str("name").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    archived[id] = Triple(name, o.str("avatar_url"), o.str("owner_id").trim())
                }
            } else {
                val parsed = parseAgent(o, myId)
                if (parsed.id.isNotEmpty()) active += parsed
            }
        }
        if (archived.isNotEmpty()) AppState.updateArchivedAgents(archived)
        lastAgentsFetchAt = now
        lastAgentsFetchScope = scope
        return active.also { AppState.updateAgents(it) }
    }

    /** 拉取含已归档在内的智能体名称/头像/所属人映射，防止历史/总单发起者退化或丢失归属。 */
    fun archivedAgents(force: Boolean = true): Map<String, Triple<String, String, String>> = runCatching {
        val scope = "$server|$slug"
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && lastArchivedFetchScope == scope && lastArchivedFetchAt > 0L && (now - lastArchivedFetchAt) < 60_000L && AppState.hasArchivedAgents()) {
            return@runCatching emptyMap()
        }
        val raw = call("/api/agents?include_archived=true")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("agents") ?: JSONArray()
        val map = HashMap<String, Triple<String, String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("id").trim()
            val name = o.str("name").trim()
            if (id.isNotEmpty() && name.isNotEmpty()) {
                map[id] = Triple(name, o.str("avatar_url"), o.str("owner_id").trim())
            }
        }
        if (map.isNotEmpty()) {
            AppState.updateArchivedAgents(map)
            lastArchivedFetchAt = now
            lastArchivedFetchScope = scope
        }
        map
    }.getOrDefault(emptyMap())

    fun runtimes(): List<AgentRuntime> {
        val myId = ensureMyUserId()
        val raw = call("/api/runtimes")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("runtimes") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = o.str("id").trim()
            if (id.isEmpty()) return@mapNotNull null
            val customName = o.str("custom_name").trim()
            val name = customName.ifEmpty { o.str("name").trim() }
            val ownerId = o.str("owner_id").trim()
            val vis = o.str("visibility").trim().ifEmpty { "private" }
            val shared = o.optJSONArray("shared_with")
            var sharedToMe = false
            if (shared != null && myId.isNotEmpty()) {
                for (i in 0 until shared.length()) {
                    val item = shared.opt(i)
                    val sid = when (item) {
                        is String -> item.trim()
                        is JSONObject -> item.optString("user_id").ifEmpty { item.optString("id") }.trim()
                        else -> ""
                    }
                    if (sid == myId) {
                        sharedToMe = true
                        break
                    }
                }
            }
            val canUse = myId.isNotEmpty() && (ownerId == myId || vis == "workspace" || sharedToMe)
            AgentRuntime(
                id = id,
                name = name.ifEmpty { o.str("provider") },
                provider = o.str("provider").trim(),
                status = o.str("status").trim(),
                deviceInfo = o.str("device_info").trim(),
                daemonId = o.str("daemon_id").trim(),
                ownerId = ownerId,
                visibility = vis,
                canUse = canUse,
            )
        }.also { AppState.updateRuntimes(it) }
    }

    private fun parseModelCatalog(runtimeId: String, o: JSONObject): RuntimeModelCatalog {
        val modelsArr = o.optJSONArray("models")
        val models = if (modelsArr != null) {
            (0 until modelsArr.length()).mapNotNull { idx ->
                val m = modelsArr.optJSONObject(idx) ?: return@mapNotNull null
                val mid = m.str("id").trim()
                if (mid.isEmpty()) return@mapNotNull null
                val tObj = m.optJSONObject("thinking")
                val levelsArr = tObj?.optJSONArray("supported_levels")
                val levels = if (levelsArr != null) {
                    (0 until levelsArr.length()).mapNotNull { li ->
                        val lo = levelsArr.optJSONObject(li) ?: return@mapNotNull null
                        val v = lo.str("value").trim()
                        if (v.isEmpty()) null else RuntimeThinkingOption(
                            value = v,
                            label = lo.str("label").trim().ifEmpty { v },
                            description = lo.str("description").trim()
                        )
                    }
                } else emptyList()
                val tiersArr = m.optJSONArray("service_tiers")
                val tiers = if (tiersArr != null) {
                    (0 until tiersArr.length()).mapNotNull { ti ->
                        val to = tiersArr.optJSONObject(ti) ?: return@mapNotNull null
                        val tid = to.str("id").trim()
                        if (tid.isEmpty()) null else RuntimeServiceTierOption(
                            id = tid,
                            name = to.str("name").trim().ifEmpty { tid },
                            description = to.str("description").trim()
                        )
                    }
                } else emptyList()
                RuntimeModelOption(
                    id = mid,
                    label = m.str("label").trim().ifEmpty { mid },
                    provider = m.str("provider").trim(),
                    isDefault = m.optBoolean("default", false),
                    thinkingLevels = levels,
                    defaultThinkingLevel = tObj?.str("default_level")?.trim().orEmpty(),
                    serviceTiers = tiers,
                    supportsExplicitStandardTier = m.optBoolean("supports_explicit_standard_service_tier", false),
                )
            }
        } else emptyList()
        return RuntimeModelCatalog(
            runtimeId = o.str("runtime_id").ifEmpty { runtimeId },
            status = o.str("status").ifEmpty { "failed" },
            supported = o.optBoolean("supported", true),
            models = models,
            error = o.str("error").trim(),
            cached = o.optBoolean("cached", false),
        )
    }

    /** 拉取运行环境可用模型目录（按工作区隔离 + 5 分钟 TTL；未命中或过期时自动探测 daemon）。 */
    fun runtimeModels(runtimeId: String, force: Boolean = false): RuntimeModelCatalog {
        val cacheKey = "$server|$slug|$runtimeId"
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force) {
            val cached = AppState.runtimeModelsCache[cacheKey]
            val cachedAt = AppState.runtimeModelsCacheAt[cacheKey] ?: 0L
            if (cached != null && cachedAt > 0L && (now - cachedAt) < 300_000L) {
                return cached
            }
        }
        val q = if (force) "?force=true" else ""
        var obj = JSONObject(call("/api/runtimes/$runtimeId/models$q", "POST"))
        var catalog = parseModelCatalog(runtimeId, obj)
        val reqId = obj.str("id").trim()
        var attempts = 0
        while ((catalog.status == "pending" || catalog.status == "running") && reqId.isNotEmpty() && attempts < 22) {
            Thread.sleep(450L)
            obj = JSONObject(call("/api/runtimes/$runtimeId/models/$reqId", "GET"))
            catalog = parseModelCatalog(runtimeId, obj)
            attempts++
        }
        if (catalog.status == "completed") {
            AppState.runtimeModelsCache[cacheKey] = catalog
            AppState.runtimeModelsCacheAt[cacheKey] = android.os.SystemClock.elapsedRealtime()
        }
        return catalog
    }

    fun runtimeRateLimits(runtimeId: String): RuntimeRateLimitSnapshot? {
        val raw = call("/api/runtimes/$runtimeId/rate-limits")
        val root = JSONObject(raw)
        val rl = root.optJSONObject("rate_limits") ?: return null
        val windowsArr = rl.optJSONArray("windows")
        val windows = if (windowsArr != null) {
            (0 until windowsArr.length()).mapNotNull { idx ->
                val w = windowsArr.optJSONObject(idx) ?: return@mapNotNull null
                val kind = w.str("kind").trim()
                if (kind.isEmpty()) return@mapNotNull null
                val usedPct = if (w.has("used_percent") && !w.isNull("used_percent")) {
                    w.optDouble("used_percent").takeIf { it.isFinite() }
                } else null
                RuntimeRateLimitWindow(
                    kind = kind,
                    usedPercent = usedPct,
                    windowMinutes = w.optLong("window_minutes", 0L),
                    resetsAt = w.str("resets_at").trim(),
                    status = w.str("status").trim(),
                    group = w.str("group").trim(),
                    label = w.str("label").trim(),
                )
            }
        } else emptyList()
        val creditsObj = rl.optJSONObject("credits")
        val credits = if (creditsObj != null) {
            RuntimeRateLimitCredits(
                hasCredits = creditsObj.optBoolean("has_credits", false),
                unlimited = creditsObj.optBoolean("unlimited", false),
                balance = creditsObj.str("balance").trim(),
            )
        } else null
        val snap = RuntimeRateLimitSnapshot(
            runtimeId = runtimeId,
            planType = rl.str("plan_type").trim(),
            status = rl.str("status").trim(),
            windows = windows,
            credits = credits,
            observedAt = rl.str("observed_at").trim(),
        )
        AppState.runtimeRateLimitsCache[runtimeId] = snap
        return snap
    }

    /** 拉取单个运行端近 N 天按天按模型汇总的真实用量（含缓存命中/未命中/写入），供「速度与缓存」账本使用。 */
    fun runtimeUsage(runtimeId: String, days: Int = 7): List<RuntimeUsageRow> = runCatching {
        val raw = callFast("/api/runtimes/$runtimeId/usage?days=${days.coerceIn(1, 30)}")
        val trimmed = raw.trimStart()
        val arr = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val o = JSONObject(trimmed)
            o.optJSONArray("usage") ?: o.optJSONArray("items") ?: JSONArray()
        }
        (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            val model = r.str("model").trim()
            if (model.isEmpty()) return@mapNotNull null
            RuntimeUsageRow(
                runtimeId = r.str("runtime_id").ifEmpty { runtimeId },
                provider = r.str("provider").trim(),
                model = model,
                date = r.str("date").trim(),
                inputTokens = r.optLong("input_tokens", 0L).coerceAtLeast(0L),
                outputTokens = r.optLong("output_tokens", 0L).coerceAtLeast(0L),
                cacheReadTokens = r.optLong("cache_read_tokens", 0L).coerceAtLeast(0L),
                cacheWriteTokens = r.optLong("cache_write_tokens", 0L).coerceAtLeast(0L),
            )
        }
    }.getOrDefault(emptyList())

    /** 更新智能体轻量基础配置：仅提交发生改动的字段，不触碰 MCP / 环境变量等桌面端重配置。 */
    fun updateAgent(
        agentId: String,
        runtimeId: String? = null,
        model: String? = null,
        thinkingLevel: String? = null,
        serviceTier: String? = null,
        maxConcurrentTasks: Int? = null,
        permissionMode: String? = null,
        permissionMemberIds: List<String>? = null,
    ): Agent {
        val body = JSONObject()
        if (runtimeId != null) body.put("runtime_id", runtimeId)
        if (model != null) body.put("model", model)
        if (thinkingLevel != null) body.put("thinking_level", thinkingLevel)
        if (serviceTier != null) body.put("service_tier", serviceTier)
        if (maxConcurrentTasks != null) body.put("max_concurrent_tasks", maxConcurrentTasks.coerceIn(1, 50))
        when (permissionMode) {
            "private" -> {
                body.put("permission_mode", "private")
                body.put("invocation_targets", JSONArray())
            }
            "workspace" -> {
                body.put("permission_mode", "public_to")
                body.put("invocation_targets", JSONArray().put(JSONObject().put("target_type", "workspace")))
            }
            "members" -> {
                body.put("permission_mode", "public_to")
                val arr = JSONArray()
                permissionMemberIds.orEmpty()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .forEach { uid ->
                        arr.put(JSONObject().put("target_type", "member").put("target_id", uid))
                    }
                body.put("invocation_targets", arr)
            }
        }
        val myId = ensureMyUserId()
        val updated = parseAgent(JSONObject(call("/api/agents/$agentId", "PUT", body)), myId)
        AppState.upsertAgent(updated)
        return updated
    }

    private fun isSessionJsonActive(o: JSONObject): Boolean {
        if (o.optBoolean("archived", false)) return false
        val archivedAt = if (o.isNull("archived_at")) "" else o.optString("archived_at").trim()
        if (archivedAt.isNotEmpty()) return false
        val st = if (o.isNull("status")) "" else o.optString("status").trim()
        if (st.isNotEmpty() && !st.equals("active", ignoreCase = true)) return false
        return true
    }

    fun createSession(agentId: String, title: String): String {
        val id = JSONObject(call("/api/chat/sessions", "POST", JSONObject().put("agent_id", agentId).put("title", title))).getString("id")
        AppState.markSessionCreatedLocally(id, agentId, title)
        return id
    }

    fun sessions(): List<Session> {
        val raw = callFast("/api/chat/sessions?status=active")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("sessions") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            val it = arr.optJSONObject(idx) ?: return@mapNotNull null
            if (!isSessionJsonActive(it)) return@mapNotNull null
            val sid = it.str("id").trim()
            if (sid.isEmpty()) return@mapNotNull null
            val last = it.optJSONObject("last_message")
            val lastRole = last?.str("role").orEmpty()
            val lastContent = last?.str("content").orEmpty()
            Session(
                id = sid,
                agentId = it.str("agent_id"),
                title = it.str("title"),
                updatedAt = last?.str("created_at")?.takeIf { s -> s.isNotEmpty() } ?: it.str("updated_at"),
                unread = it.optBoolean("has_unread") && !(lastRole == "user" && lastContent.isNotEmpty()),
                pinned = it.optBoolean("pinned"),
                lastRole = lastRole,
                lastContent = lastContent,
            )
        }.sortedWith(compareByDescending<Session> { it.pinned }.thenByDescending { it.updatedAt })
            .let { AppState.updateSessions(it, fromServer = true) }
    }

    data class SessionMeta(val agentId: String, val active: Boolean)

    /** 查询单个会话的归属智能体与活跃状态（仅返回明确归档/失效为 false，网络抖动抛异常由调用方忽略）。 */
    fun getSessionMeta(sessionId: String): SessionMeta {
        val o = JSONObject(call("/api/chat/sessions/$sessionId"))
        return SessionMeta(
            agentId = o.optString("agent_id"),
            active = isSessionJsonActive(o)
        )
    }

    /** 校验会话是否仍可发送对话：true 活跃，false 已归档或不存在，null 表示网络异常无法判断。 */
    fun isSessionActive(sessionId: String): Boolean? {
        if (sessionId.isEmpty()) return false
        return try {
            getSessionMeta(sessionId).active
        } catch (e: AuthExpired) {
            throw e
        } catch (e: WorkspaceAccessRevoked) {
            throw e
        } catch (e: Throwable) {
            if (isArchivedOrInvalidSessionError(e)) false else null
        }
    }

    fun isArchivedOrInvalidSessionError(e: Throwable): Boolean {
        val m = e.message.orEmpty()
        return m.startsWith("HTTP 400") || m.startsWith("HTTP 404") || m.startsWith("HTTP 410") ||
            m.contains("archived", ignoreCase = true)
    }

    fun getSessionAgentId(sessionId: String): String = getSessionMeta(sessionId).agentId

    fun markRead(sessionId: String) { runCatching { call("/api/chat/sessions/$sessionId/read", "POST") } }

    fun renameSession(sessionId: String, title: String) {
        call("/api/chat/sessions/$sessionId", "PATCH", JSONObject().put("title", title))
    }

    fun archiveSession(sessionId: String, archived: Boolean = true) {
        call("/api/chat/sessions/$sessionId/archive", "PATCH", JSONObject().put("archived", archived))
    }

    fun messagesPage(
        sessionId: String,
        limit: Int = 35,
        beforeCreatedAt: String? = null,
        beforeId: String? = null,
    ): MsgPage {
        val q = buildString {
            append("?limit=").append(limit.coerceIn(1, 100))
            if (!beforeCreatedAt.isNullOrBlank() && !beforeId.isNullOrBlank()) {
                append("&before_created_at=").append(java.net.URLEncoder.encode(beforeCreatedAt, "UTF-8"))
                append("&before_id=").append(java.net.URLEncoder.encode(beforeId, "UTF-8"))
            }
        }
        val raw = callFast("/api/chat/sessions/$sessionId/messages/page$q")
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("messages") ?: JSONArray()
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }.map { m ->
            val a = m.optJSONArray("attachments") ?: JSONArray()
            Msg(
                m.getString("id"),
                m.optString("role"),
                m.optString("content"),
                m.optString("created_at"),
                !m.isNull("failure_reason") && m.optString("failure_reason").isNotEmpty(),
                if (m.isNull("elapsed_ms")) null else m.optLong("elapsed_ms"),
                (0 until a.length()).map { a.getJSONObject(it) }.map {
                    Att(it.getString("id"), it.optString("filename"), it.optString("content_type"), it.optLong("size_bytes", 0L))
                },
                if (m.isNull("task_id")) null else m.optString("task_id").takeIf { it.isNotEmpty() },
                m.optString("message_kind", "message").ifEmpty { "message" }
            )
        }.sortedWith(compareBy<Msg> { it.createdAt }.thenBy { it.id })
        val cur = obj.optJSONObject("next_cursor")
        return MsgPage(
            messages = list,
            hasMore = obj.optBoolean("has_more", false),
            nextCreatedAt = cur?.optString("created_at")?.takeIf { it.isNotEmpty() },
            nextId = cur?.optString("id")?.takeIf { it.isNotEmpty() },
        )
    }

    fun messages(sessionId: String): List<Msg> = messagesPage(sessionId, 50).messages

    /** 发送聊天消息：默认按排队模式（steer = false，类似 Codex）；仅显式传 steer = true 时直接穿插引导。 */
    fun send(sessionId: String, text: String, attachmentIds: List<String>, steer: Boolean = false) {
        val body = JSONObject().put("content", text).put("steer", steer)
        if (attachmentIds.isNotEmpty()) body.put("attachment_ids", JSONArray(attachmentIds))
        call("/api/chat/sessions/$sessionId/messages", "POST", body)
        AppState.lastSentAtMs = System.currentTimeMillis()
    }

    fun upload(sessionId: String, name: String, mime: String, bytes: ByteArray): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", name, bytes.toRequestBody(mime.toMediaType()))
            .addFormDataPart("chat_session_id", sessionId).build()
        val req = Request.Builder().url("$server/api/upload-file").post(form)
            .header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug).build()
        return JSONObject(exec(req)).getString("id")
    }

    fun avatarBytes(url: String): ByteArray {
        val fullUrl = when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            url.startsWith("/") -> server + url
            else -> "$server/$url"
        }
        val b = Request.Builder().url(fullUrl)
        if (isOwnServer(fullUrl)) {
            b.header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug)
        }
        return http.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body?.bytes()?.takeIf { it.isNotEmpty() } ?: error("空头像")
        }
    }

    fun attachmentBytes(id: String, preferFull: Boolean = false): ByteArray {
        val paths = if (preferFull) listOf("/api/attachments/$id/download", "/api/attachments/$id/thumbnail")
        else listOf("/api/attachments/$id/thumbnail", "/api/attachments/$id/download")
        for (path in paths) {
            val req = Request.Builder().url(server + path)
                .header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug).build()
            val bytes = http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            if (bytes != null && bytes.isNotEmpty()) return bytes
        }
        error("附件取不到")
    }

    fun download(id: String, dest: File, onProgress: (Float) -> Unit) {
        downloadUrl("$server/api/attachments/$id/download", dest, emptyMap(), onProgress = onProgress)
    }

    /** 通用流式下载：支持固定发布目录绝对 URL 或站内相对路径；仅对同源 Multica 服务器附带登录头。 */
    fun downloadUrl(rawUrl: String, dest: File, onProgress: (Float) -> Unit) {
        downloadUrl(rawUrl, dest, emptyMap(), onProgress = onProgress)
    }

    /** 支持附加 Cookie / User-Agent、实时字节进度与可中断 Call 的流式下载（适合几百兆大 APK / 大视频）。 */
    fun downloadUrl(
        rawUrl: String,
        dest: File,
        extraHeaders: Map<String, String>,
        onBytes: ((readBytes: Long, totalBytes: Long) -> Unit)? = null,
        onCall: ((okhttp3.Call) -> Unit)? = null,
        onProgress: (Float) -> Unit
    ) {
        val fullUrl = resolveUrl(rawUrl)
        val b = Request.Builder().url(fullUrl)
        if (isOwnServer(fullUrl) && token.isNotEmpty()) {
            b.header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug)
        }
        extraHeaders.forEach { (k, v) -> if (v.isNotBlank()) b.header(k, v) }
        val call = http.newCall(b.build())
        onCall?.invoke(call)
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                val body = r.body ?: error("空响应")
                val total = body.contentLength()
                dest.parentFile?.mkdirs()
                val usable = dest.parentFile?.usableSpace ?: Long.MAX_VALUE
                if (total > 0L && usable < total + 64L * 1024L * 1024L) {
                    error("手机剩余空间不足（需约 ${Installer.formatSize(total)}）")
                }
                val part = File(dest.parentFile, dest.name + ".part")
                try {
                    body.byteStream().use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(1 shl 17) // 128 KB 缓冲，提升百兆大包写入速度
                            var read = 0L
                            var lastReportMs = 0L
                            var n: Int
                            while (input.read(buf).also { n = it } >= 0) {
                                if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                                    throw java.io.InterruptedIOException("已取消下载")
                                }
                                out.write(buf, 0, n)
                                read += n
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= 120L || (total > 0 && read >= total)) {
                                    lastReportMs = now
                                    onBytes?.invoke(read, total)
                                    onProgress(if (total > 0) (read.toFloat() / total).coerceIn(0f, 1f) else -1f)
                                }
                            }
                        }
                    }
                    if (call.isCanceled()) throw java.io.InterruptedIOException("已取消下载")
                    if (dest.exists()) dest.delete()
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    onBytes?.invoke(dest.length(), if (total > 0) total else dest.length())
                    onProgress(1f)
                } catch (e: Throwable) {
                    runCatching { part.delete() }
                    if (call.isCanceled()) throw java.io.InterruptedIOException("已取消下载")
                    throw e
                }
            }
        } catch (e: Throwable) {
            if (call.isCanceled()) throw java.io.InterruptedIOException("已取消下载")
            throw e
        }
    }

    /**
     * 轻量探测链接的最终地址、Content-Type 与 Content-Disposition 文件名：
     * 优先发 HEAD；遇到不支持 HEAD 的下载接口（405/501/403）自动降级为 Range: bytes=0-0，
     * 不会把整个大文件下载下来，超时受 [timeoutMs] 严格限制。
     */
    fun probeUrl(rawUrl: String, timeoutMs: Long = 2200L): UrlProbeMeta? {
        val full = resolveUrl(rawUrl)
        if (!full.startsWith("http://", true) && !full.startsWith("https://", true)) return null
        val client = http.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()

        fun buildReq(head: Boolean): Request {
            val b = Request.Builder().url(full)
            if (isOwnServer(full) && token.isNotEmpty()) {
                b.header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug)
            }
            if (head) b.head() else b.get().header("Range", "bytes=0-0")
            return b.build()
        }

        fun parseMeta(r: okhttp3.Response): UrlProbeMeta {
            val ct = r.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            val cd = r.header("Content-Disposition").orEmpty()
            val fname = parseDispositionFileName(cd)
            val cl = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: r.header("Content-Length")?.toLongOrNull()
                ?: -1L
            return UrlProbeMeta(
                finalUrl = r.request.url.toString(),
                contentType = ct,
                fileName = fname,
                contentLength = cl
            )
        }

        return runCatching {
            client.newCall(buildReq(head = true)).execute().use { r ->
                if (r.isSuccessful) return@runCatching parseMeta(r)
                if (r.code !in setOf(405, 501, 403, 400)) return@runCatching null
            }
            client.newCall(buildReq(head = false)).execute().use { r ->
                if (r.isSuccessful || r.code == 206) parseMeta(r) else null
            }
        }.getOrNull()
    }

    private fun parseDispositionFileName(cd: String): String {
        if (cd.isBlank()) return ""
        Regex("filename\\*\\s*=\\s*(?:UTF-8''|utf-8'')([^;\\s]+)").find(cd)?.groupValues?.get(1)?.let { encoded ->
            return runCatching { java.net.URLDecoder.decode(encoded.trim('"', '\''), "UTF-8") }.getOrDefault(encoded)
        }
        Regex("filename\\s*=\\s*\"([^\"]+)\"").find(cd)?.groupValues?.get(1)?.let { return it.trim() }
        Regex("filename\\s*=\\s*([^;\\s]+)").find(cd)?.groupValues?.get(1)?.let { return it.trim('"', '\'') }
        return ""
    }

    /** 富内容里的媒体字节：站内附件走带登录态的缩略图/原图，外链直接拉取（同源才附带登录头）。 */
    fun mediaBytes(rawUrl: String, preferFull: Boolean = false): ByteArray {
        attachmentIdOf(rawUrl)?.let { return attachmentBytes(it, preferFull) }
        val full = resolveUrl(rawUrl)
        val b = Request.Builder().url(full)
        if (isOwnServer(full) && token.isNotEmpty()) b.header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug)
        return http.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body?.bytes()?.takeIf { it.isNotEmpty() } ?: error("空内容")
        }
    }

    /** 视频播放地址：站内附件先跟随服务端 302 拿到签名直链（播放器无需登录头），拿不到则带登录头直连。 */
    fun resolveMedia(rawUrl: String): Pair<String, Map<String, String>> {
        val full = resolveUrl(rawUrl)
        if (full.startsWith("file://", true) || !isOwnServer(full)) return full to emptyMap()
        val headers = mapOf("Authorization" to "Bearer $token", "X-Workspace-Slug" to slug)
        runCatching {
            val noFollow = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
            val req = Request.Builder().url(full).header("Range", "bytes=0-0").apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            noFollow.newCall(req).execute().use { r ->
                if (r.isRedirect) r.header("Location")?.let { loc -> return resolveUrl(loc) to emptyMap() }
            }
        }
        return full to headers
    }

    /**
     * 是否发往当前 Multica 服务器：协议、域名、端口三者都一致才算。
     * 只有这种地址才附带登录凭证，防止 `https://服务器域名.别的网站.com/...` 这类前缀相同的外链拿走 token。
     */
    fun isOwnServer(url: String): Boolean {
        val a = url.trim().toHttpUrlOrNull() ?: return false
        val b = server.toHttpUrlOrNull() ?: return false
        return a.scheme == b.scheme && a.host.equals(b.host, ignoreCase = true) && a.port == b.port
    }

    fun attachmentIdOf(rawUrl: String): String? =
        Regex("/api/attachments/([0-9a-fA-F-]{36})/(?:download|thumbnail)").find(rawUrl)?.groupValues?.get(1)

    fun resolveUrl(rawUrl: String): String {
        val u = rawUrl.trim()
        return when {
            u.startsWith("file://", true) || u.startsWith("http://", true) || u.startsWith("https://", true) -> u
            u.startsWith("/") -> server + u
            else -> "$server/$u"
        }
    }

    private fun isActiveTaskStatus(status: String): Boolean {
        val s = status.trim().lowercase()
        if (s.isEmpty()) return false
        return s in setOf("running", "dispatched", "queued", "waiting_local_directory", "pending", "enqueued", "starting", "deferred")
    }

    /** 批量拉取工作区内所有正在运行/排队的聊天任务，驱动侧边栏与悬浮面板的「正在输入…」状态。 */
    fun pendingTasks(): List<PendingTask> = runCatching {
        val startedAtMs = android.os.SystemClock.uptimeMillis()
        val raw = callFast("/api/chat/pending-tasks")
        val arr = JSONObject(raw).optJSONArray("tasks") ?: JSONArray()
        (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o ->
            val tid = o.optString("task_id")
            val sid = o.optString("chat_session_id")
            val st = o.optString("status")
            if (tid.isEmpty() || sid.isEmpty() || !isActiveTaskStatus(st)) null else PendingTask(tid, st, sid)
        }.also { AppState.updateRunningTasks(it, fetchStartedAtMs = startedAtMs) }
    }.getOrDefault(emptyList())

    /** 拉取单个会话当前正在运行/排队的任务（含 queued_tasks 排队队列、created_at，供思考进度与排队栏使用）。 */
    fun pendingTask(sessionId: String): PendingTask? = runCatching {
        val o = JSONObject(callFast("/api/chat/sessions/$sessionId/pending-task"))
        val tid = o.optString("task_id").ifEmpty { o.optJSONObject("task")?.optString("id").orEmpty() }
        val st = o.optString("status").ifEmpty { o.optJSONObject("task")?.optString("status").orEmpty() }
        if (tid.isEmpty() || !isActiveTaskStatus(st)) null else {
            val qArr = o.optJSONArray("queued_tasks") ?: JSONArray()
            val queued = (0 until qArr.length()).map { qArr.getJSONObject(it) }.mapNotNull { q ->
                val qid = q.str("task_id").ifEmpty { q.str("id") }
                val qst = q.str("status")
                if (qid.isEmpty() || !isActiveTaskStatus(qst)) null else QueuedTask(
                    taskId = qid,
                    status = qst,
                    content = q.str("content").ifEmpty { q.str("message") },
                    messageId = q.str("message_id"),
                    createdAt = q.str("created_at"),
                    messageKind = firstNonBlank(q, "message_kind", "kind", "trigger_type", "source"),
                    attachmentCount = q.optJSONArray("attachments")?.length()
                        ?: q.optJSONArray("attachment_ids")?.length()
                        ?: q.optInt("attachment_count", 0)
                )
            }
            PendingTask(
                taskId = tid,
                status = st,
                chatSessionId = sessionId,
                createdAt = o.optString("created_at").ifEmpty { o.optJSONObject("task")?.optString("created_at").orEmpty() },
                waitReason = o.optString("wait_reason"),
                canSupplement = o.optBoolean("can_supplement", false),
                queuedTasks = queued
            )
        }
    }.getOrNull()

    /** 增量拉取任务思考与执行过程事件（提取真实思考内容与精炼目标摘要，不留底层大块日志）。 */
    fun taskMessages(taskId: String, sinceSeq: Int = 0): List<TaskMsg> {
        val q = if (sinceSeq > 0) "?since=$sinceSeq" else ""
        val raw = callFast("/api/tasks/$taskId/messages$q")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("messages") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { m ->
            val inp = m.optJSONObject("input")
            val summary = firstNonBlank(inp, "toolSummary", "description", "subject", "Role", "role", "subagent_type").take(64)
            val rawPath = firstNonBlank(inp, "file_path", "path", "Path", "TargetFile", "AbsolutePath", "DirectoryPath", "SearchPath")
            val patchText = firstNonBlank(inp, "patch", "input")
            val queryText = firstNonBlank(inp, "query", "Query", "pattern", "Pattern", "url", "Url")
            val target = when {
                rawPath.isNotEmpty() -> shortBaseName(rawPath)
                patchText.contains("*** Update File:") || patchText.contains("*** Add File:") -> extractPatchBaseNames(patchText)
                queryText.isNotEmpty() -> queryText.take(40)
                else -> ""
            }
            val cmd = firstNonBlank(inp, "command", "cmd", "CommandLine").take(160)
            TaskMsg(
                seq = m.optInt("seq", 0),
                type = m.optString("type"),
                tool = m.optString("tool"),
                content = m.optString("content"),
                summary = summary,
                target = target,
                command = cmd,
                createdAt = m.optString("created_at")
            )
        }
    }

    private fun firstNonBlank(obj: JSONObject?, vararg keys: String): String {
        if (obj == null) return ""
        for (k in keys) {
            if (!obj.isNull(k)) {
                val v = obj.opt(k)
                if (v is String && v.isNotBlank()) return v.trim()
            }
        }
        return ""
    }

    private fun shortBaseName(path: String): String {
        val clean = path.trim().trimEnd('/', '\\')
        if (clean.isEmpty()) return ""
        return clean.substringAfterLast('/').substringAfterLast('\\')
    }

    private fun extractPatchBaseNames(patch: String): String {
        val names = linkedSetOf<String>()
        for (line in patch.lineSequence()) {
            val trimmed = line.trim()
            val prefix = when {
                trimmed.startsWith("*** Update File:") -> "*** Update File:"
                trimmed.startsWith("*** Add File:") -> "*** Add File:"
                trimmed.startsWith("*** Delete File:") -> "*** Delete File:"
                else -> null
            } ?: continue
            val name = shortBaseName(trimmed.removePrefix(prefix))
            if (name.isNotEmpty()) names.add(name)
        }
        return names.take(3).joinToString("、")
    }

    /** 立即停止/取消指定任务，并支持在后端允许时还原刚取消的用户草稿。 */
    fun cancelTask(taskId: String): CancelResult {
        val raw = call("/api/tasks/$taskId/cancel", "POST")
        val o = runCatching { JSONObject(raw) }.getOrNull()
        val cm = o?.optJSONObject("cancelled_chat_message")
        val restored = if (cm != null && cm.optBoolean("restore_to_input", false)) {
            cm.optString("content").takeIf { it.isNotBlank() }
        } else null
        return CancelResult(restored)
    }

    /** 将排队中的某条消息置顶并直接引导执行（优先排到队头 + 停止当前运行中的任务，与网页端一致）。 */
    fun steerQueuedTask(sessionId: String, taskId: String) {
        val raw = call("/api/chat/sessions/$sessionId/queued-tasks/$taskId/prioritize", "POST")
        val activeId = runCatching { JSONObject(raw).optString("active_task_id") }.getOrDefault("")
        if (activeId.isNotEmpty()) {
            cancelTask(activeId)
        }
    }

    /**
     * 解析安卓端最新版本（版本号 + 下载地址），只读下载站固定访问地址 [OTA_SITE_URL]（构建时由 local.properties 的 multica.otaSiteUrl 注入，留空则不检查更新），
     * 不依赖任何 Multica 任务或服务端配置：短链跳转到当前实际地址，读取页面内嵌的版本信息，
     * 安装包地址按实际地址拼接，站点存储位置变了也不会 404。
     */
    fun fetchOtaManifest(): OtaManifest? = fetchOtaFromSite()

    /** 下载站固定访问地址（页面内嵌 id="ota" 的版本 JSON）；未配置时整个自动更新关闭。 */
    private val OTA_SITE_URL = BuildConfig.OTA_SITE_URL.trim()
    val otaConfigured: Boolean get() = OTA_SITE_URL.isNotEmpty()

    private fun fetchOtaFromSite(): OtaManifest? {
        if (!otaConfigured) return null
        // 手动跟随短链跳转，拿到当前实际页面地址；最终页面带时间戳绕过 CDN 缓存
        val noRedirect = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
        var pageUrl = OTA_SITE_URL
        repeat(5) {
            val loc = noRedirect.newCall(Request.Builder().url(pageUrl).build()).execute().use { r ->
                if (r.isRedirect) r.header("Location") else null
            } ?: return@repeat
            pageUrl = pageUrl.toHttpUrl().resolve(loc)?.toString() ?: return null
        }
        val sep = if (pageUrl.contains("?")) "&" else "?"
        val html = exec(Request.Builder().url("$pageUrl${sep}t=${System.currentTimeMillis()}").build())
        val json = Regex("<script[^>]*id=\"ota\"[^>]*>([\\s\\S]*?)</script>").find(html)?.groupValues?.get(1)
            ?: return null
        val o = JSONObject(json.trim())
        val raw = o.optString("url").trim()
        if (raw.isNotEmpty() && !raw.startsWith("http", true)) {
            o.put("url", pageUrl.toHttpUrl().resolve(raw)?.toString().orEmpty())
        }
        return parseOtaJson(o)
    }

    private fun parseOtaJson(o: JSONObject): OtaManifest? {
        val vc = o.optLong("version_code", 0L)
        if (vc <= 0L) return null
        val attId = o.optString("attachment_id").trim()
        val rawUrl = o.optString("url").trim().ifEmpty { o.optString("apk_url").trim() }
        val resolvedUrl = when {
            rawUrl.isNotEmpty() -> resolveUrl(rawUrl)
            attId.isNotEmpty() -> "$server/api/attachments/$attId/download"
            else -> ""
        }
        return OtaManifest(
            pkg = o.optString("pkg", "com.mtk.keyu").trim(),
            versionCode = vc,
            versionName = o.optString("version_name").trim().ifEmpty { vc.toString() },
            downloadUrl = resolvedUrl,
            attachmentId = attId,
            sha256 = o.optString("sha256").trim(),
            sizeBytes = o.optLong("size_bytes", 0L),
            notes = o.optString("notes").trim(),
        )
    }

    /** 从排队队列中移除某条尚未开始的消息。 */
    fun removeQueuedTask(sessionId: String, taskId: String) {
        call("/api/tasks/$taskId/cancel?expected_status=queued&chat_session_id=$sessionId&queue_action=remove", "POST")
    }

    // ---------------- 工作（收件箱 + 任务对话） ----------------

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

    fun inbox(): List<InboxItem> {
        val raw = callFast("/api/inbox")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("items") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = o.str("id").trim()
            if (id.isEmpty()) return@mapNotNull null
            InboxItem(
                id = id,
                type = o.str("type"),
                issueId = o.str("issue_id"),
                issueIdentifier = o.str("issue_identifier"),
                title = o.str("title"),
                body = o.str("body"),
                read = o.optBoolean("read"),
                archived = o.optBoolean("archived"),
                createdAt = o.str("created_at"),
                issueStatus = o.str("issue_status"),
                actorType = o.str("actor_type"),
                actorId = o.str("actor_id"),
                details = o.optJSONObject("details")?.toString().orEmpty()
            )
        }.filter { !it.archived }.sortedByDescending { it.createdAt }
    }

    /** 拉取工作区内「进行中」状态的任务 ID 及父子关系（按 100 条分片自动翻页）。 */
    fun inProgressIssues(): List<InProgressRef> = parseIssueRefsPaged("status=in_progress")

    /** 按单一状态分页拉取工作区未完结任务摘要（最高 300 条）。 */
    fun issuesByStatus(status: String, maxPages: Int = 3): List<InProgressRef> =
        parseIssueRefsPaged("status=$status", maxPages)

    /** 拉取工作区按创建时间倒序的近期任务拓扑摘要（含父任务 ID 与状态），用于补齐近期完结/取消单。 */
    fun recentIssueRefs(limit: Int = 100): List<InProgressRef> =
        parseIssueRefs("/api/issues?sort=created_at&direction=desc&limit=${limit.coerceIn(1, 100)}")

    private fun parseIssueRefsPaged(queryPrefix: String, maxPages: Int = 3): List<InProgressRef> = runCatching {
        val out = LinkedHashMap<String, InProgressRef>()
        var offset = 0
        var pageIdx = 0
        while (pageIdx++ < maxPages) {
            val sep = if (queryPrefix.isEmpty()) "" else "&"
            val raw = call("/api/issues?$queryPrefix${sep}limit=100&offset=$offset")
            val trimmed = raw.trimStart()
            val arr: JSONArray
            var hasMore: Boolean? = null
            if (trimmed.startsWith("[")) {
                arr = JSONArray(raw)
            } else {
                val obj = JSONObject(raw)
                arr = obj.optJSONArray("issues") ?: JSONArray()
                if (obj.has("has_more") && !obj.isNull("has_more")) {
                    hasMore = obj.optBoolean("has_more", false)
                }
            }
            val parsed = parseIssueRefArray(arr)
            parsed.forEach { out[it.id] = it }
            if (hasMore == false || parsed.size < 100) break
            offset += parsed.size
        }
        out.values.toList()
    }.getOrDefault(emptyList())

    private fun parseIssueRefArray(arr: JSONArray): List<InProgressRef> =
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = o.optString("id").trim()
            if (id.isEmpty()) null else InProgressRef(
                id = id,
                parentId = o.str("parent_issue_id").trim(),
                identifier = o.str("identifier").trim(),
                title = o.str("title").trim(),
                status = o.str("status").ifEmpty { "in_progress" },
                assigneeType = o.str("assignee_type").trim(),
                assigneeId = o.str("assignee_id").trim(),
                updatedAt = o.str("last_activity_at").ifEmpty { o.str("updated_at") }.ifEmpty { o.str("created_at") },
                creatorType = o.str("creator_type").trim(),
                creatorId = o.str("creator_id").trim(),
                requesterId = o.str("requester_id").trim(),
            )
        }

    private fun parseIssueRefs(path: String): List<InProgressRef> = runCatching {
        val raw = call(path)
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("issues") ?: JSONArray()
        parseIssueRefArray(arr)
    }.getOrDefault(emptyList())

    fun markInboxRead(id: String) { call("/api/inbox/$id/read", "POST") }

    /**
     * 标记某任务关联的所有收件箱通知已读：
     * 优先对具体通知 ID 调用官方已验证的 POST /api/inbox/{id}/read（单条已读即可连带清空同任务全部未读），
     * 同时兜底尝试 /api/inbox/issues/{issueId}/read，确保进入详情返回列表后未读数彻底清零不回弹。
     */
    fun markIssueInboxRead(issueId: String, itemIds: Collection<String> = emptyList()) {
        val ids = itemIds.filter { it.isNotBlank() }.distinct()
        var anyOk = false
        for (id in ids) {
            if (runCatching { markInboxRead(id) }.isSuccess) {
                anyOk = true
            }
        }
        if (!anyOk && issueId.isNotBlank()) {
            val fallbackIds = runCatching {
                inbox().filter { !it.read && it.issueId == issueId }.map { it.id }
            }.getOrDefault(emptyList())
            for (id in fallbackIds) {
                if (runCatching { markInboxRead(id) }.isSuccess) anyOk = true
            }
        }
        if (issueId.isNotBlank()) {
            runCatching { call("/api/inbox/issues/$issueId/read", "POST") }
        }
    }

    fun markAllInboxRead() { call("/api/inbox/mark-all-read", "POST") }
    fun markInboxUnread(id: String) { call("/api/inbox/$id/unread", "POST") }
    fun archiveInbox(id: String) { call("/api/inbox/$id/archive", "POST") }
    fun snoozeInbox(id: String, untilIso: String) {
        call("/api/inbox/$id/snooze", "POST", JSONObject().put("until", untilIso))
    }
    fun unsnoozeInbox(id: String, markRead: Boolean = false) {
        call("/api/inbox/$id/unsnooze", "POST", JSONObject().put("read", markRead))
    }
    fun snoozedInbox(): List<SnoozedInboxItem> {
        val raw = call("/api/inbox/snoozed")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("items") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val issueId = o.str("issue_id")
            val itemId = o.str("item_id")
            if (issueId.isEmpty() && itemId.isEmpty()) null else SnoozedInboxItem(
                issueId = issueId,
                issueIdentifier = o.str("issue_identifier"),
                issueTitle = o.str("issue_title"),
                issueStatus = o.str("issue_status"),
                itemId = itemId,
                snoozedUntil = o.str("snoozed_until"),
                snoozedAt = o.str("snoozed_at"),
                updates = o.optInt("updates", 0),
            )
        }
    }

    private fun webBaseUrl(): String =
        if (server.equals("https://api.multica.ai", ignoreCase = true)) "https://multica.ai" else server

    fun issueWebUrl(identifierOrId: String): String = "${webBaseUrl()}/$slug/issues/$identifierOrId"

    fun commentWebUrl(identifierOrId: String, commentId: String): String =
        "${webBaseUrl()}/$slug/issues/$identifierOrId#comment-$commentId"

    fun createIssue(
        title: String,
        description: String,
        status: String = "todo",
        allowDuplicate: Boolean = true,
    ): IssueBrief {
        val body = JSONObject()
            .put("title", title.trim())
            .put("description", description)
            .put("status", status)
            .put("allow_duplicate", allowDuplicate)
        val o = JSONObject(call("/api/issues", "POST", body))
        return IssueBrief(
            id = o.getString("id"),
            identifier = o.str("identifier"),
            title = o.str("title"),
            description = o.str("description"),
            status = o.str("status"),
            statusName = o.str("status_name"),
            assigneeType = o.str("assignee_type"),
            assigneeId = o.str("assignee_id")
        )
    }

    private fun parseReactions(arr: JSONArray?): List<Reaction> {
        if (arr == null || arr.length() == 0) return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { r ->
            val emoji = r.str("emoji")
            if (emoji.isEmpty()) null else Reaction(
                id = r.str("id"),
                actorType = r.str("actor_type"),
                actorId = r.str("actor_id"),
                emoji = emoji
            )
        }
    }

    private fun parseIssueBrief(o: JSONObject): IssueBrief = IssueBrief(
        id = o.str("id").trim(),
        identifier = o.str("identifier"),
        title = o.str("title"),
        description = o.str("description"),
        status = o.str("status"),
        statusName = o.str("status_name"),
        assigneeType = o.str("assignee_type"),
        assigneeId = o.str("assignee_id"),
        reactions = parseReactions(o.optJSONArray("reactions")),
        isChatShare = o.optJSONObject("metadata")?.optString("share_kind") == "chat" ||
            (o.str("description").startsWith("由 **") && o.str("description").contains("的对话分享")),
        parentIssueId = o.str("parent_issue_id").trim(),
        creatorType = o.str("creator_type").trim(),
        creatorId = o.str("creator_id").trim(),
        stage = if (o.isNull("stage")) null else o.optInt("stage"),
        updatedAt = o.str("last_activity_at").ifEmpty { o.str("updated_at") }.ifEmpty { o.str("created_at") },
        requesterId = o.str("requester_id").trim(),
    )

    fun issue(id: String): IssueBrief = parseIssueBrief(JSONObject(call("/api/issues/$id")))

    /**
     * 按任务编号（如 `TASK-123`）或 UUID 解析任务详情：
     * 优先直查 `/api/issues/{ref}`，若服务端仅接受 UUID 则自动回退按编号检索匹配。
     */
    fun resolveIssueByIdentifier(identifierOrId: String): IssueBrief? {
        val ref = identifierOrId.trim()
        if (ref.isEmpty()) return null
        runCatching { issue(ref) }.getOrNull()?.let { return it }
        val encoded = java.net.URLEncoder.encode(ref, "UTF-8")
        val candidates = runCatching {
            val raw = call("/api/issues?search=$encoded&limit=20")
            val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("issues") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                if (o.str("identifier").equals(ref, ignoreCase = true)) parseIssueBrief(o) else null
            }
        }.getOrDefault(emptyList())
        return candidates.firstOrNull()
    }

    /**
     * 修改任务状态（与官方 CLI `multica issue status <id> <status> [--no-start]` 对齐）。
     * 重新打开已完结任务或父单连带批量结清子单时传 [suppressRun] = true，避免误触发智能体空跑。
     */
    fun updateIssueStatus(
        issueId: String,
        status: String,
        suppressRun: Boolean = false,
    ): IssueBrief {
        val body = JSONObject().put("status", status)
        if (suppressRun) body.put("suppress_run", true)
        val raw = try {
            call("/api/issues/$issueId", "PUT", body)
        } catch (e: Throwable) {
            if (e.message?.contains("HTTP 405") == true) call("/api/issues/$issueId", "PATCH", body) else throw e
        }
        return if (raw.trimStart().startsWith("{")) {
            runCatching { parseIssueBrief(JSONObject(raw)) }.getOrElse { issue(issueId) }
        } else {
            issue(issueId)
        }
    }

    private fun parseCommentEntry(o: JSONObject): TimelineEntry {
        val a = o.optJSONArray("attachments") ?: JSONArray()
        val actorType = o.str("author_type").ifEmpty { o.str("actor_type") }
        val actorId = o.str("author_id").ifEmpty { o.str("actor_id") }
        val actorName = o.str("author_name").ifEmpty { o.str("actor_name") }
        val actorAvatar = o.str("author_avatar_url").ifEmpty { o.str("actor_avatar_url") }
        return TimelineEntry(
            id = o.str("id").trim(),
            kind = "comment",
            actorType = actorType,
            actorId = actorId,
            actorName = actorName,
            actorAvatar = actorAvatar,
            createdAt = o.str("created_at"),
            action = o.str("type"),
            details = "",
            content = o.str("content"),
            parentId = o.str("parent_id"),
            deleted = o.str("deleted_at").isNotEmpty(),
            atts = (0 until a.length()).mapNotNull { idx ->
                val ao = a.optJSONObject(idx) ?: return@mapNotNull null
                val aid = ao.optString("id")
                if (aid.isEmpty()) null else Att(aid, ao.optString("filename"), ao.optString("content_type"), ao.optLong("size_bytes", 0L))
            },
            reactions = parseReactions(o.optJSONArray("reactions"))
        )
    }

    /** 拉取任务评论列表（支持 recent 线程数与 full 展开已解决线程，作为超长 timeline 截断及列表最新动态补全源）。 */
    fun issueComments(issueId: String, recentThreads: Int? = null): List<TimelineEntry> {
        val query = if (recentThreads != null) "?recent=$recentThreads&full=true" else "?full=true"
        val raw = runCatching { call("/api/issues/$issueId/comments$query") }
            .getOrElse { call("/api/issues/$issueId/comments") }
        val arr = if (raw.trimStart().startsWith("[")) {
            JSONArray(raw)
        } else {
            val obj = JSONObject(raw)
            obj.optJSONArray("comments") ?: obj.optJSONArray("items") ?: JSONArray()
        }
        return (0 until arr.length()).mapNotNull { idx ->
            arr.optJSONObject(idx)?.let(::parseCommentEntry)
        }.sortedBy { it.createdAt }
    }

    /** 轻量获取单条任务的最新一条有效评论（用于工作列表预览纠偏）。 */
    fun latestIssueComment(issueId: String): TimelineEntry? {
        if (issueId.isEmpty()) return null
        val list = runCatching { issueComments(issueId, recentThreads = 1) }
            .getOrDefault(emptyList())
        return list.filter {
            !it.deleted &&
                it.actorType != "system" &&
                it.action != "system" &&
                (it.content.isNotBlank() || it.atts.isNotEmpty())
        }.maxByOrNull { it.createdAt }
    }

    fun timeline(issueId: String): List<TimelineEntry> {
        val raw = callFast("/api/issues/$issueId/timeline")
        val trimmed = raw.trimStart()
        val arr: JSONArray
        var truncated = false
        if (trimmed.startsWith("[")) {
            arr = JSONArray(raw)
        } else {
            val obj = JSONObject(raw)
            arr = obj.optJSONArray("entries") ?: obj.optJSONArray("timeline") ?: JSONArray()
            val truncKinds = obj.optJSONArray("truncated_kinds")
            truncated = obj.optBoolean("truncated", false) || (truncKinds != null && truncKinds.length() > 0)
        }
        val entries = (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val eid = o.str("id").trim()
            if (eid.isEmpty()) return@mapNotNull null
            val a = o.optJSONArray("attachments") ?: JSONArray()
            TimelineEntry(
                id = eid,
                kind = o.str("type"),
                actorType = o.str("actor_type"),
                actorId = o.str("actor_id"),
                actorName = o.str("actor_name"),
                actorAvatar = o.str("actor_avatar_url"),
                createdAt = o.str("created_at"),
                action = o.str("action"),
                details = o.optJSONObject("details")?.toString().orEmpty(),
                content = o.str("content"),
                parentId = o.str("parent_id"),
                deleted = o.str("deleted_at").isNotEmpty(),
                atts = (0 until a.length()).mapNotNull { ai ->
                    val ao = a.optJSONObject(ai) ?: return@mapNotNull null
                    val aid = ao.str("id").trim()
                    if (aid.isEmpty()) null else Att(aid, ao.str("filename"), ao.str("content_type"), ao.optLong("size_bytes", 0L))
                },
                reactions = parseReactions(o.optJSONArray("reactions"))
            )
        }
        val merged = if (truncated) {
            val extra = runCatching { issueComments(issueId) }.getOrDefault(emptyList())
            if (extra.isEmpty()) entries else {
                val seen = entries.map { it.id }.toHashSet()
                entries + extra.filter { it.id !in seen }
            }
        } else {
            entries
        }
        return merged.sortedBy { it.createdAt }
    }

    fun addCommentReaction(commentId: String, emoji: String) {
        call("/api/comments/$commentId/reactions", "POST", JSONObject().put("emoji", emoji))
    }

    fun removeCommentReaction(commentId: String, emoji: String) {
        call("/api/comments/$commentId/reactions", "DELETE", JSONObject().put("emoji", emoji))
    }

    fun addIssueReaction(issueId: String, emoji: String) {
        call("/api/issues/$issueId/reactions", "POST", JSONObject().put("emoji", emoji))
    }

    fun removeIssueReaction(issueId: String, emoji: String) {
        call("/api/issues/$issueId/reactions", "DELETE", JSONObject().put("emoji", emoji))
    }

    /** 严格拉取任务运行态（网络异常时抛错而非静默吞成空列表，便于调用方区分瞬断与真实结束）。 */
    fun activeIssueTasksStrict(issueId: String): List<PendingTask> {
        val raw = callFast("/api/issues/$issueId/active-task").trim()
        val list = mutableListOf<JSONObject>()
        if (raw.startsWith("[")) {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(list::add)
        } else if (raw.startsWith("{")) {
            val o = JSONObject(raw)
            o.optJSONArray("tasks")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(list::add)
            }
            o.optJSONObject("task")?.let(list::add)
            if (list.isEmpty() && (o.optString("id").isNotEmpty() || o.optString("task_id").isNotEmpty())) {
                list.add(o)
            }
        }
        val rank = mapOf("running" to 0, "dispatched" to 1, "queued" to 2, "waiting_local_directory" to 3)
        return list.mapNotNull {
            val st = it.optString("status")
            val r = rank[st] ?: return@mapNotNull null
            val tid = it.optString("id").ifEmpty { it.optString("task_id") }
            if (tid.isEmpty()) null else r to PendingTask(
                taskId = tid,
                status = st,
                createdAt = it.str("started_at").ifEmpty { it.str("created_at") },
                canSupplement = st == "running",
                chatSessionId = it.str("agent_id") // 复用字段：任务页里存 agent_id
            )
        }.sortedBy { it.first }
            .map { it.second }
            .distinctBy { it.taskId }
    }

    /** 当前任务上所有正在跑/排队的智能体任务（按 running > dispatched > queued > waiting_local_directory 排序，支持多智能体并行）。 */
    fun activeIssueTasks(issueId: String): List<PendingTask> =
        runCatching { activeIssueTasksStrict(issueId) }.getOrDefault(emptyList())

    /** 当前任务上优先级最高的运行中/排队智能体任务。 */
    fun activeIssueTask(issueId: String): PendingTask? = activeIssueTasks(issueId).firstOrNull()

    fun comment(
        issueId: String,
        text: String,
        attachmentIds: List<String>,
        steer: Boolean,
        parentId: String? = null,
        suppressAgentIds: List<String> = emptyList(),
    ): CommentPostResult {
        val body = JSONObject().put("content", text)
        if (steer) body.put("steer", true)
        if (!parentId.isNullOrEmpty()) body.put("parent_id", parentId)
        if (attachmentIds.isNotEmpty()) body.put("attachment_ids", JSONArray(attachmentIds))
        if (suppressAgentIds.isNotEmpty()) body.put("suppress_agent_ids", JSONArray(suppressAgentIds))
        val raw = call("/api/issues/$issueId/comments", "POST", body)
        return runCatching {
            val o = JSONObject(raw)
            CommentPostResult(
                commentId = o.str("id"),
                triggerOutcomes = parseTriggerOutcomes(o.optJSONArray("trigger_outcomes"))
            )
        }.getOrDefault(CommentPostResult())
    }

    /** 预览发送该评论后会由服务端触发哪些智能体，以及哪些显式 @ 会被拦截（与桌面/网页端完全同源）。 */
    fun previewCommentTriggers(
        issueId: String,
        content: String,
        parentId: String? = null,
    ): CommentTriggerPreview {
        val body = JSONObject().put("content", content)
        if (!parentId.isNullOrEmpty()) body.put("parent_id", parentId)
        val raw = call("/api/issues/$issueId/comments/trigger-preview", "POST", body)
        val o = JSONObject(raw)
        val agentsArr = o.optJSONArray("agents") ?: JSONArray()
        val agents = (0 until agentsArr.length()).mapNotNull { idx ->
            val a = agentsArr.optJSONObject(idx) ?: return@mapNotNull null
            val id = a.str("id").trim()
            if (id.isEmpty()) null else CommentTriggerAgent(
                id = id,
                name = a.str("name").ifEmpty { AppState.agentName(id) ?: "智能体" },
                avatarUrl = a.str("avatar_url"),
                source = a.str("source"),
            )
        }
        return CommentTriggerPreview(
            agents = agents,
            blocked = parseTriggerOutcomes(o.optJSONArray("blocked")),
        )
    }

    private fun parseTriggerOutcomes(arr: JSONArray?): List<CommentTriggerOutcome> {
        if (arr == null || arr.length() == 0) return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val tid = o.str("target_id").trim()
            if (tid.isEmpty()) null else CommentTriggerOutcome(
                targetType = o.str("target_type"),
                targetId = tid,
                status = o.str("status"),
                reasonCode = o.str("reason_code"),
            )
        }
    }

    /** 拉取工作区小队列表（过滤已归档，支持 60s TTL 防频繁重复拉取），供任务页 @小队 与小队负责人展示。 */
    fun squads(force: Boolean = true): List<Squad> {
        val scope = "$server|$slug"
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = AppState.allSquads()
        if (!force && lastSquadsFetchScope == scope && lastSquadsFetchAt > 0L && (now - lastSquadsFetchAt) < 60_000L && cached.isNotEmpty()) {
            return cached
        }
        val raw = call("/api/squads")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("squads") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            if (!o.isNull("archived_at") && o.optString("archived_at").isNotEmpty()) return@mapNotNull null
            val id = o.str("id").trim()
            val name = o.str("name").trim()
            if (id.isEmpty() || name.isEmpty()) null else Squad(
                id = id,
                name = name,
                description = o.str("description").trim(),
                avatarUrl = o.str("avatar_url"),
                leaderId = o.str("leader_id").trim(),
            )
        }.also {
            AppState.updateSquads(it)
            lastSquadsFetchAt = now
            lastSquadsFetchScope = scope
        }
    }

    fun childIssues(issueId: String): List<ChildIssueBrief> = runCatching {
        val raw = call("/api/issues/$issueId/children")
        val arr = when {
            raw.trimStart().startsWith("[") -> JSONArray(raw)
            else -> {
                val obj = JSONObject(raw)
                obj.optJSONArray("issues") ?: obj.optJSONArray("children") ?: JSONArray()
            }
        }
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val cid = o.str("id").trim()
            if (cid.isEmpty()) null else ChildIssueBrief(
                id = cid,
                identifier = o.str("identifier"),
                title = o.str("title"),
                status = o.str("status"),
                assigneeType = o.str("assignee_type"),
                assigneeId = o.str("assignee_id"),
                stage = if (o.isNull("stage")) null else o.optInt("stage"),
            )
        }
    }.getOrDefault(emptyList())

    fun uploadForIssue(issueId: String, name: String, mime: String, bytes: ByteArray): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", name, bytes.toRequestBody(mime.toMediaType()))
            .addFormDataPart("issue_id", issueId).build()
        val req = Request.Builder().url("$server/api/upload-file").post(form)
            .header("Authorization", "Bearer $token").header("X-Workspace-Slug", slug).build()
        return JSONObject(exec(req)).getString("id")
    }

    // ---------------- 聊天分享留痕（群聊式） ----------------

    fun setIssueMeta(issueId: String, key: String, value: String) {
        call("/api/issues/$issueId/metadata/$key", "PUT", JSONObject().put("value", value))
    }

    /** 分享建出的工作打上来源标记，聊天卡片与「我发起」列表据此跨设备还原。 */
    fun tagChatShare(issueId: String, sessionId: String, msgId: String, toNames: String) {
        setIssueMeta(issueId, "share_kind", "chat")
        if (sessionId.isNotEmpty()) setIssueMeta(issueId, "share_session", sessionId)
        if (msgId.isNotEmpty()) setIssueMeta(issueId, "share_msg", msgId)
        if (toNames.isNotEmpty()) setIssueMeta(issueId, "share_to", toNames)
    }

    /** 我从聊天发起的分享；传 sessionId 时只取该会话的。 */
    fun myChatShares(sessionId: String? = null, limit: Int = 50): List<ChatShare> {
        val myUserId = ensureMyUserId()
        if (myUserId.isEmpty()) return emptyList()
        val meta = JSONObject().apply {
            if (sessionId != null) put("share_session", sessionId) else put("share_kind", "chat")
        }.toString()
        val raw = call(
            "/api/issues?creator_id=$myUserId&limit=$limit&metadata=" +
                java.net.URLEncoder.encode(meta, "UTF-8")
        )
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("issues") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); if (id.isEmpty()) return@mapNotNull null
            val m = o.optJSONObject("metadata") ?: JSONObject()
            ChatShare(
                issueId = id,
                identifier = o.str("identifier"),
                title = o.str("title"),
                status = o.str("status"),
                sessionId = m.optString("share_session"),
                msgId = m.optString("share_msg"),
                toNames = m.optString("share_to"),
                createdAt = o.str("created_at"),
                lastActivityAt = o.str("last_activity_at").ifEmpty { o.str("updated_at") },
            )
        }
    }

    // ---------------- 智能体技能 / MCP 选用 ----------------

    @Volatile private var cachedWorkspaceId: Pair<String, String>? = null

    /** 当前工作区对象（按 slug 匹配，同时静默同步 `issue_prefix` 到全局状态与本地缓存）。 */
    private fun fetchCurrentWorkspaceObj(): JSONObject? {
        val reqSlug = slug
        val wsRaw = call("/api/workspaces")
        val trimmed = wsRaw.trimStart()
        val wsArr = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).optJSONArray("workspaces") }.getOrNull()
            else -> null
        } ?: return null
        val ws = (0 until wsArr.length()).mapNotNull { wsArr.optJSONObject(it) }
            .firstOrNull { it.optString("slug").trim().equals(reqSlug, ignoreCase = true) }
        if (ws != null) {
            val prefix = ws.optString("issue_prefix").trim().uppercase()
            if (prefix.isNotEmpty()) {
                AppState.setWorkspaceIssuePrefix(prefs, "$server|$reqSlug", prefix)
            }
            return ws
        }
        // `/api/workspaces` 合法返回却不含当前 slug：二次确认未切配置后立即触发撤权清理
        if (reqSlug.isNotEmpty() && slug.equals(reqSlug, ignoreCase = true)) {
            val remaining = parseWorkspaceSummaries(wsRaw).orEmpty()
            val ex = WorkspaceAccessRevoked(lostSlug = reqSlug, remainingWorkspaces = remaining)
            AccessRevocationManager.handleException(prefs, ex)
            throw ex
        }
        return null
    }

    /** 主动同步当前工作区 `issue_prefix`（供冷启动快速生效）。 */
    fun syncWorkspaceIssuePrefix(): String {
        val ws = runCatching { fetchCurrentWorkspaceObj() }.getOrNull() ?: return AppState.workspaceIssuePrefix.value
        val prefix = ws.optString("issue_prefix").trim().uppercase()
        if (prefix.isNotEmpty()) AppState.setWorkspaceIssuePrefix(prefs, "$server|$slug", prefix)
        return prefix
    }

    /** 当前工作区 id（按 slug 匹配，进程内缓存）。 */
    fun workspaceId(): String {
        cachedWorkspaceId?.let { (s, id) -> if (s == "$server|$slug") return id }
        val ws = fetchCurrentWorkspaceObj()
        val id = ws?.optString("id").orEmpty()
        require(id.isNotEmpty()) { "找不到当前工作区" }
        cachedWorkspaceId = "$server|$slug" to id
        return id
    }

    private fun parseToolList(raw: String, descKey: String): List<AgentToolItem> {
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); val name = o.optString("name")
            if (id.isEmpty() || name.isEmpty()) null
            else AgentToolItem(id, name, o.str(descKey), if (o.has("enabled")) o.optBoolean("enabled", true) else true)
        }
    }

    fun workspaceSkills(): List<AgentToolItem> = parseToolList(call("/api/skills"), "description")
    fun agentSkills(agentId: String): List<AgentToolItem> = parseToolList(call("/api/agents/$agentId/skills"), "description")
    fun addAgentSkill(agentId: String, skillId: String) {
        call("/api/agents/$agentId/skills/add", "POST", JSONObject().put("skill_ids", JSONArray().put(skillId)))
    }
    fun removeAgentSkill(agentId: String, skillId: String) { call("/api/agents/$agentId/skills/$skillId", "DELETE") }

    fun workspaceMcpServers(): List<AgentToolItem> = parseToolList(call("/api/workspaces/${workspaceId()}/mcp-servers"), "transport")
    fun agentMcpServers(agentId: String): List<AgentToolItem> = parseToolList(call("/api/agents/$agentId/mcp-servers"), "transport")
    fun addAgentMcp(agentId: String, serverId: String) {
        call("/api/agents/$agentId/mcp-servers", "POST", JSONObject().put("server_id", serverId))
    }
    fun removeAgentMcp(agentId: String, serverId: String) { call("/api/agents/$agentId/mcp-servers/$serverId", "DELETE") }

    @Volatile private var lastMembersFetchAt: Long = 0L
    @Volatile private var lastMembersFetchScope: String = ""

    /** 工作区成员（用于 @提及、分享、负责人分组与收件箱头像/姓名）；冷启动/过期自动从服务端同步，支持按需强刷。 */
    fun members(force: Boolean = false): Map<String, Member> {
        val scope = "$server|$slug"
        val now = android.os.SystemClock.elapsedRealtime()
        val freshEnough = !force &&
            lastMembersFetchScope == scope &&
            lastMembersFetchAt > 0L &&
            (now - lastMembersFetchAt) < 60_000L &&
            AppState.members.isNotEmpty()
        if (freshEnough) return AppState.members
        val wsId = runCatching { workspaceId() }.getOrNull().orEmpty()
        if (wsId.isEmpty()) return AppState.members
        val raw = call("/api/workspaces/$wsId/members")
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("members") ?: JSONArray()
        val map = LinkedHashMap<String, Member>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uid = o.str("user_id").trim()
            if (uid.isEmpty()) continue
            val name = o.str("name").trim().ifEmpty { o.str("email").trim().substringBefore("@") }
            map[uid] = Member(uid, name, o.str("avatar_url"))
        }
        if (map.isNotEmpty()) {
            AppState.updateMembers(map)
            lastMembersFetchAt = now
            lastMembersFetchScope = scope
        }
        return if (map.isNotEmpty()) map else AppState.members
    }
}

data class InboxItem(
    val id: String, val type: String, val issueId: String, val issueIdentifier: String,
    val title: String, val body: String, val read: Boolean, val archived: Boolean,
    val createdAt: String, val issueStatus: String, val actorType: String, val actorId: String,
    val details: String,
)
data class SnoozedInboxItem(
    val issueId: String,
    val issueIdentifier: String,
    val issueTitle: String,
    val issueStatus: String,
    val itemId: String,
    val snoozedUntil: String,
    val snoozedAt: String,
    val updates: Int = 0,
)
data class Reaction(
    val id: String,
    val actorType: String,
    val actorId: String,
    val emoji: String,
)
data class IssueBrief(
    val id: String, val identifier: String, val title: String, val description: String,
    val status: String, val statusName: String, val assigneeType: String, val assigneeId: String,
    val reactions: List<Reaction> = emptyList(),
    /** 由聊天分享建出（metadata.share_kind=chat，或旧版分享的固定开头）。 */
    val isChatShare: Boolean = false,
    /** 父任务 ID（用于追溯主任务源头与完整任务线）。 */
    val parentIssueId: String = "",
    val creatorType: String = "",
    val creatorId: String = "",
    val stage: Int? = null,
    val updatedAt: String = "",
    val requesterId: String = "",
)
data class TimelineEntry(
    val id: String, val kind: String, val actorType: String, val actorId: String,
    val actorName: String, val actorAvatar: String, val createdAt: String,
    val action: String, val details: String, val content: String, val parentId: String,
    val deleted: Boolean, val atts: List<Att>,
    val reactions: List<Reaction> = emptyList(),
)
data class ChildIssueBrief(
    val id: String, val identifier: String, val title: String,
    val status: String, val assigneeType: String, val assigneeId: String,
    val stage: Int? = null,
)
data class InProgressRef(
    val id: String,
    val parentId: String,
    val identifier: String = "",
    val title: String = "",
    val status: String = "in_progress",
    val assigneeType: String = "",
    val assigneeId: String = "",
    val updatedAt: String = "",
    val creatorType: String = "",
    val creatorId: String = "",
    val requesterId: String = "",
)
data class Member(val userId: String, val name: String, val avatarUrl: String)
data class Squad(
    val id: String,
    val name: String,
    val description: String = "",
    val avatarUrl: String = "",
    val leaderId: String = "",
)
data class CommentTriggerAgent(
    val id: String,
    val name: String,
    val avatarUrl: String = "",
    val source: String = "",
)
data class CommentTriggerOutcome(
    val targetType: String,
    val targetId: String,
    val status: String,
    val reasonCode: String,
)
data class CommentTriggerPreview(
    val agents: List<CommentTriggerAgent> = emptyList(),
    val blocked: List<CommentTriggerOutcome> = emptyList(),
)
data class CommentPostResult(
    val commentId: String = "",
    val triggerOutcomes: List<CommentTriggerOutcome> = emptyList(),
)
