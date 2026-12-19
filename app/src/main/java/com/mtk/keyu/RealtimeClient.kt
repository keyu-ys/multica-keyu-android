package com.mtk.keyu

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class RealtimeEvent(
    val type: String,
    val issueId: String = "",
    val sessionId: String = "",
    val taskId: String = "",
    val userId: String = "",
    val workspaceId: String = "",
)

/**
 * Multica 实时事件通道（直连 /ws?workspace_slug=... + 首帧 auth 认证）：
 * - 前台自动保活与指数退避重连，收到事件即时通知聊天页、收件箱或任务页按需刷新；
 * - 若网络/代理不支持 WebSocket，静默降级为兜底轮询，不报错不打扰。
 */
object RealtimeClient {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<RealtimeEvent> = _events
    val connected = mutableStateOf(false)

    @Volatile private var ws: WebSocket? = null
    @Volatile private var activeKey: String = ""
    @Volatile private var activePrefs: SharedPreferences? = null
    @Volatile private var desiredRunning = false
    @Volatile private var retryJob: Job? = null
    @Volatile private var backoffMs = 2_000L
    /** 每建一条连接或停止时自增；回调只认当前代，旧连接迟到的 onClosed/onFailure 不得改写新连接状态。 */
    @Volatile private var generation = 0
    @Volatile private var everConnected = false

    /** @param force 从后台回来时强制重连，不信任后台期间可能已半死的连接。 */
    fun start(prefs: SharedPreferences, force: Boolean = false) {
        val api = Api(prefs)
        if (!api.loggedIn || api.server.isBlank() || api.slug.isBlank() || AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) {
            stop()
            return
        }
        activePrefs = prefs
        val key = "${api.server}|${api.slug}|${api.token}"
        desiredRunning = true
        if (!force && key == activeKey && (ws != null || retryJob?.isActive == true)) return
        stopSocketOnly()
        activeKey = key
        backoffMs = 2_000L
        connect(api.server, api.slug, api.token, key)
    }

    fun stop() {
        desiredRunning = false
        activeKey = ""
        stopSocketOnly()
    }

    private fun stopSocketOnly() {
        generation++
        retryJob?.cancel()
        retryJob = null
        ws?.close(1000, "stop")
        ws = null
        connected.value = false
    }

    private fun toWsUrl(server: String, slug: String): String {
        val base = when {
            server.startsWith("https://", true) -> "wss://" + server.removePrefix("https://")
            server.startsWith("http://", true) -> "ws://" + server.removePrefix("http://")
            else -> "wss://$server"
        }.trimEnd('/')
        val enc = URLEncoder.encode(slug, "UTF-8")
        return "$base/ws?workspace_slug=$enc"
    }

    private fun connect(server: String, slug: String, token: String, key: String) {
        if (!desiredRunning || activeKey != key) return
        val gen = ++generation
        val req = Request.Builder()
            .url(toWsUrl(server, slug))
            .header("Origin", server)
            .build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != generation || activeKey != key) { webSocket.close(1000, "stale"); return }
                val authFrame = JSONObject()
                    .put("type", "auth")
                    .put("payload", JSONObject().put("token", token))
                    .toString()
                webSocket.send(authFrame)
                connected.value = true
                backoffMs = 2_000L
                if (everConnected) {
                    // 断线重连成功后主动发出补拉信号，防止重连空窗期丢掉 chat:done / task:completed
                    _events.tryEmit(RealtimeEvent("ws:reconnected"))
                } else {
                    everConnected = true
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != generation || activeKey != key) return
                runCatching {
                    val o = JSONObject(text)
                    val type = o.optString("type")
                    val errText = o.optString("error").trim()
                    val errCode = o.optString("code").trim()
                    if (type.isEmpty()) {
                        // 首帧认证拒绝帧（由服务端 Hub 直接写回并随后断连）
                        if (errText.isNotEmpty() || errCode.isNotEmpty()) {
                            val prefsRef = activePrefs
                            if (prefsRef != null) {
                                when {
                                    errText.contains("not a member", ignoreCase = true) ||
                                        errText.contains("workspace not found", ignoreCase = true) ->
                                        AccessRevocationManager.verifyWorkspaceFromRealtime(prefsRef, slug, "ws_auth_error:$errText")
                                    errCode.equals("account_deleted", ignoreCase = true) ||
                                        errCode.equals("access_not_allowed", ignoreCase = true) ||
                                        errText.equals("account disabled", ignoreCase = true) ||
                                        errText.equals("invalid token", ignoreCase = true) ->
                                        AccessRevocationManager.verifyAccountFromRealtime(prefsRef, "ws_auth_error:${errCode.ifEmpty { errText }}")
                                }
                            }
                        }
                        return
                    }
                    if (type == "pong" || type == "auth_ok" || type == "auth_ack") return
                    val p = o.optJSONObject("payload")
                    val userId = p?.optString("user_id").orEmpty().trim()
                    val workspaceId = p?.optString("workspace_id").orEmpty().trim()
                    val prefsRef = activePrefs
                    if (prefsRef != null) {
                        when (type) {
                            "member:removed" -> {
                                val myUid = AppState.myUserId.ifEmpty { prefsRef.getString("user_id", "").orEmpty().trim() }
                                if (userId.isEmpty() || myUid.isEmpty() || userId == myUid) {
                                    AccessRevocationManager.verifyWorkspaceFromRealtime(prefsRef, slug, "ws_member_removed")
                                }
                            }
                            "workspace:deleted" -> {
                                AccessRevocationManager.verifyWorkspaceFromRealtime(prefsRef, slug, "ws_workspace_deleted")
                            }
                            "account:deleted" -> {
                                val myUid = AppState.myUserId.ifEmpty { prefsRef.getString("user_id", "").orEmpty().trim() }
                                if (userId.isEmpty() || myUid.isEmpty() || userId == myUid) {
                                    AccessRevocationManager.verifyAccountFromRealtime(prefsRef, "ws_account_deleted")
                                }
                            }
                        }
                    }
                    val issueId = p?.optString("issue_id").orEmpty()
                        .ifEmpty { p?.optJSONObject("issue")?.optString("id").orEmpty() }
                        .ifEmpty { p?.optJSONObject("comment")?.optString("issue_id").orEmpty() }
                        .ifEmpty { p?.optJSONObject("item")?.optString("issue_id").orEmpty() }
                        .ifEmpty { p?.optJSONObject("task")?.optString("issue_id").orEmpty() }
                    val sessionId = p?.optString("chat_session_id").orEmpty()
                        .ifEmpty { p?.optString("session_id").orEmpty() }
                        .ifEmpty { p?.optJSONObject("session")?.optString("id").orEmpty() }
                        .ifEmpty { p?.optJSONObject("message")?.optString("chat_session_id").orEmpty() }
                        .ifEmpty { p?.optJSONObject("task")?.optString("chat_session_id").orEmpty() }
                    val taskId = p?.optString("task_id").orEmpty()
                        .ifEmpty { p?.optJSONObject("task")?.optString("id").orEmpty() }
                    _events.tryEmit(RealtimeEvent(type, issueId, sessionId, taskId, userId, workspaceId))
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onDead(gen, server, slug, token, key)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val httpCode = response?.code ?: 0
                val prefsRef = activePrefs
                if (prefsRef != null) {
                    when (httpCode) {
                        404 -> AccessRevocationManager.verifyWorkspaceFromRealtime(prefsRef, slug, "ws_handshake_404")
                        401 -> AccessRevocationManager.verifyAccountFromRealtime(prefsRef, "ws_handshake_401")
                        403 -> AccessRevocationManager.verifyWorkspaceFromRealtime(prefsRef, slug, "ws_handshake_403")
                    }
                }
                onDead(gen, server, slug, token, key)
            }
        })
    }

    private fun onDead(gen: Int, server: String, slug: String, token: String, key: String) {
        if (gen != generation) return // 已被新连接取代或已主动停止
        ws = null
        connected.value = false
        scheduleReconnect(server, slug, token, key)
    }

    private fun scheduleReconnect(server: String, slug: String, token: String, key: String) {
        if (!desiredRunning || activeKey != key) return
        retryJob?.cancel()
        val wait = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
        val genAtSchedule = generation
        retryJob = scope.launch {
            delay(wait)
            if (desiredRunning && activeKey == key && generation == genAtSchedule) {
                connect(server, slug, token, key)
            }
        }
    }
}
