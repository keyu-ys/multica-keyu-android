package com.mtk.keyu

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList

/** 进程内响应式运行态：统一同步服务状态、会话缓存、运行中任务、用户资料与 APK 安装进度。 */
object AppState {
    private val mainHandler = Handler(Looper.getMainLooper())
    internal fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    val notifRunning = mutableStateOf(false)
    val bubbleRunning = mutableStateOf(false)
    val inMultiWindowMode = mutableStateOf(false)
    val openLocalEngineReq = mutableIntStateOf(0)
    val accessRevocation = mutableStateOf<AccessRevocationEvent?>(null)
    val microToast = mutableStateOf<MicroToastMsg?>(null)
    private val toastSeq = java.util.concurrent.atomic.AtomicLong(1L)

    fun emitAccessRevocation(ev: AccessRevocationEvent) {
        onMain { accessRevocation.value = ev }
    }

    fun consumeAccessRevocation(seq: Long) {
        onMain {
            if (accessRevocation.value?.seq == seq) {
                accessRevocation.value = null
            }
        }
    }

    fun showToast(text: String, icon: MicroToastIcon = MicroToastIcon.CHECK, danger: Boolean = false) {
        val msg = MicroToastMsg(toastSeq.incrementAndGet(), text, icon, danger)
        onMain { microToast.value = msg }
    }

    data class InAppBannerMsg(
        val id: Long,
        val title: String,
        val tag: String,
        val summary: String,
        val avatarUrl: String = "",
        val sessionId: String = "",
        val agentId: String = "",
        val issueId: String = "",
    )

    val inAppBanner = mutableStateOf<InAppBannerMsg?>(null)
    private val bannerSeq = java.util.concurrent.atomic.AtomicLong(1L)

    fun showInAppBanner(
        title: String,
        tag: String,
        summary: String,
        avatarUrl: String = "",
        sessionId: String = "",
        agentId: String = "",
        issueId: String = "",
    ) {
        val msg = InAppBannerMsg(
            id = bannerSeq.incrementAndGet(),
            title = title,
            tag = tag,
            summary = summary,
            avatarUrl = avatarUrl,
            sessionId = sessionId,
            agentId = agentId,
            issueId = issueId,
        )
        onMain { inAppBanner.value = msg }
    }

    fun dismissInAppBanner(id: Long? = null) {
        onMain {
            val cur = inAppBanner.value
            if (id == null || cur?.id == id) {
                inAppBanner.value = null
            }
        }
    }
    val unreadCount = mutableIntStateOf(0)
    val meProfile = mutableStateOf<UserProfile?>(null)

    /** 活跃会话列表缓存（主界面、侧边栏、悬浮面板与发送确认 Sheet 共享）。 */
    val sessions = mutableStateListOf<Session>()
    private val sessionsLock = Any()
    @Volatile private var sessionsSnapshot: List<Session> = emptyList()
    /** 是否至少完成过一次服务端 `/api/chat/sessions?status=active` 同步（即使结果为空列表）。 */
    @Volatile var sessionsSynced: Boolean = false
    private val recentlyArchivedSessionAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** 刚新建的会话：15 秒内防止并发旧轮询将其误判为已归档而清掉。 */
    private val recentlyCreatedSessions = java.util.concurrent.ConcurrentHashMap<String, Pair<Session, Long>>()
    /** 刚重命名的会话：10 秒内用本地新标题覆盖并发轮询拿回的旧标题，避免标题闪回。 */
    private val recentlyRenamedSession = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    /** 刚在本地标已读的会话：12 秒防回弹窗口（记录当时已见 updatedAt，防止并发旧 sessions() 响应把红点闪回）。 */
    private val recentlyReadSessionAt = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    // 进程级会话热消息缓存（按 "$scopeKey|$sessionId" 严格隔离，LRU 上限 8 个）与共享预热版本戳
    private const val HOT_MSG_CACHE_LIMIT = 8
    private val hotMsgLock = Any()
    private val hotMsgCache = object : LinkedHashMap<String, List<Msg>>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Msg>>?): Boolean = size > HOT_MSG_CACHE_LIMIT
    }
    private val prefetchedSessionAt = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun putHotMessages(scopeKey: String, sessionId: String, msgs: List<Msg>, updatedAt: String = "") {
        if (scopeKey.isEmpty() || sessionId.isEmpty() || msgs.isEmpty()) return
        val k = "$scopeKey|$sessionId"
        synchronized(hotMsgLock) { hotMsgCache[k] = msgs }
        if (updatedAt.isNotEmpty()) prefetchedSessionAt[k] = updatedAt
    }

    fun getHotMessages(scopeKey: String, sessionId: String): List<Msg>? {
        if (scopeKey.isEmpty() || sessionId.isEmpty()) return null
        return synchronized(hotMsgLock) { hotMsgCache["$scopeKey|$sessionId"] }
    }

    fun markSessionPrefetched(scopeKey: String, sessionId: String, updatedAt: String) {
        if (scopeKey.isEmpty() || sessionId.isEmpty() || updatedAt.isEmpty()) return
        prefetchedSessionAt["$scopeKey|$sessionId"] = updatedAt
    }

    fun isSessionPrefetchedAt(scopeKey: String, sessionId: String, updatedAt: String): Boolean {
        if (scopeKey.isEmpty() || sessionId.isEmpty() || updatedAt.isEmpty()) return false
        return prefetchedSessionAt["$scopeKey|$sessionId"] == updatedAt
    }

    /** 清理易过期进程级缓存（手动清理本地缓存时联动调用，不清除登录态与成员/智能体档案）。 */
    fun clearEphemeralCaches() {
        synchronized(hotMsgLock) { hotMsgCache.clear() }
        prefetchedSessionAt.clear()
        synchronized(sessionsLock) { recentlyReadSessionAt.clear() }
        runningTaskLocalStamp.clear()
        lastAppliedPendingStartedAtMs = 0L
        onMain {
            runningTasks.clear()
            thinkingNodes.clear()
            preToolNarrations.clear()
            thinkingSpeeds.clear()
            thinkingBreakdowns.clear()
            workingStatus.value = null
            unreadCount.intValue = countUnreadSessions(sessions)
            notifyBubble()
        }
    }

    /** 正在运行/排队中的聊天会话映射：chatSessionId -> taskId。 */
    val runningTasks = mutableStateMapOf<String, String>()
    /** 进程内会话更新信号：供 ReplyService / runningTasks 收口后即时唤醒前台聊天页。 */
    private val _chatSessionSignal = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val chatSessionSignal: SharedFlow<String> = _chatSessionSignal
    fun notifyChatSessionUpdated(sessionId: String) {
        if (sessionId.isNotEmpty()) _chatSessionSignal.tryEmit(sessionId)
    }
    /** 记录局部会话运行态写入的本机单调时间戳（防止慢返回的批量快照覆写刚发出或刚结束的状态）。 */
    private val runningTaskLocalStamp = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, Long>>()
    @Volatile private var lastAppliedPendingStartedAtMs = 0L

    @Volatile var foregroundSessionId: String? = null
    @Volatile var appInForeground: Boolean = false
    val appInForegroundState = mutableStateOf(false)
    /** 每次从后台真正回到前台时 +1，各页面的同步循环以此为 key 立即重拉一次。 */
    val resumeTick = androidx.compose.runtime.mutableIntStateOf(0)
    @Volatile var lastPausedAtMs: Long = 0L

    /**
     * 页面轮询专用等待：前台时正常等 [ms]；App 退到后台就一直挂起不再请求，
     * 回到前台立即返回、马上刷新一次。后台提醒由 ReplyService 负责。
     */
    suspend fun foregroundPause(ms: Long) {
        val wentBackground = withTimeoutOrNull(ms) {
            snapshotFlow { appInForegroundState.value }.first { !it }
        } != null
        if (wentBackground || !appInForegroundState.value) {
            snapshotFlow { appInForegroundState.value }.first { it }
        }
    }
    @Volatile var lastSentAtMs: Long = 0L
    val workingStatus = mutableStateOf<String?>(null)

    // ---- 工作（收件箱）----
    /** 「与我相关」未读的任务数，用于顶部「工作」角标。 */
    val workUnread = mutableIntStateOf(0)
    /** 打开任务请求（系统通知默认切去工作页；聊天/正文内点任务编号则留在原 Tab，返回直回聊天原位）。 */
    data class OpenIssueRequest(
        val issueId: String,
        val titleHint: String = "",
        val identifierHint: String = "",
        val switchToWorkTab: Boolean = true,
        val seq: Long = android.os.SystemClock.uptimeMillis(),
    )
    val openIssueReq = mutableStateOf<OpenIssueRequest?>(null)
    /** 当前工作区任务编号前缀（如 MUL / ENG 等，从 /api/workspaces 动态同步，不硬编码）。 */
    val workspaceIssuePrefix = mutableStateOf("")
    /** 前台正在查看的任务，用于免打扰。 */
    @Volatile var foregroundIssueId: String? = null
    @Volatile var myUserId: String = ""
    val members = java.util.concurrent.ConcurrentHashMap<String, Member>()
    val membersVersion = mutableIntStateOf(0)

    fun hydrateWorkspaceIssuePrefix(prefs: SharedPreferences, scopeKey: String) {
        if (scopeKey.isEmpty()) return
        val cached = prefs.getString("ws_issue_prefix_$scopeKey", "").orEmpty().trim().uppercase()
        if (cached.isNotEmpty() && workspaceIssuePrefix.value != cached) {
            onMain { workspaceIssuePrefix.value = cached }
        }
    }

    fun setWorkspaceIssuePrefix(prefs: SharedPreferences, scopeKey: String, prefix: String) {
        val clean = prefix.trim().uppercase()
        if (clean.isEmpty() || !clean.all { it.isLetterOrDigit() }) return
        if (scopeKey.isNotEmpty()) {
            prefs.edit().putString("ws_issue_prefix_$scopeKey", clean).apply()
        }
        if (workspaceIssuePrefix.value != clean) {
            onMain { workspaceIssuePrefix.value = clean }
        }
    }

    private val zhCollator: java.text.Collator by lazy {
        java.text.Collator.getInstance(java.util.Locale.CHINA).apply {
            strength = java.text.Collator.PRIMARY
        }
    }
    fun compareDisplayNames(a: String, b: String): Int = zhCollator.compare(a.trim(), b.trim())

    fun updateMembers(map: Map<String, Member>) {
        if (map.isEmpty()) return
        members.putAll(map)
        members.keys.retainAll(map.keys)
        onMain { membersVersion.intValue++ }
    }

    // ---- 单条消息/会话免打扰（持久化在 SharedPreferences，实时生效于通知与红点角标） ----
    val mutedIssues = mutableStateOf<Set<String>>(emptySet())
    val mutedSessions = mutableStateOf<Set<String>>(emptySet())
    /** 聊天长回复「极简纸张折缝」精读开关（默认开启，可在设置页关闭）。 */
    val smartDigestEnabled = mutableStateOf(true)
    @Volatile private var mutedIssuesSnap: Set<String> = emptySet()
    @Volatile private var mutedSessionsSnap: Set<String> = emptySet()
    @Volatile private var mutedHydrated: Boolean = false

    fun hydrateMuted(prefs: SharedPreferences) {
        val iss = prefs.getStringSet("muted_issues", emptySet())?.toSet().orEmpty()
        val ses = prefs.getStringSet("muted_sessions", emptySet())?.toSet().orEmpty()
        val digestOn = prefs.getBoolean("smart_reply_digest", true)
        mutedIssuesSnap = iss
        mutedSessionsSnap = ses
        mutedHydrated = true
        onMain {
            mutedIssues.value = iss
            mutedSessions.value = ses
            smartDigestEnabled.value = digestOn
        }
    }

    fun setSmartDigest(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean("smart_reply_digest", enabled).apply()
        onMain { smartDigestEnabled.value = enabled }
    }

    fun isIssueMuted(prefs: SharedPreferences, issueId: String): Boolean {
        if (issueId.isEmpty()) return false
        if (!mutedHydrated) hydrateMuted(prefs)
        return issueId in mutedIssuesSnap
    }

    fun toggleIssueMuted(prefs: SharedPreferences, issueId: String): Boolean {
        if (issueId.isEmpty()) return false
        if (!mutedHydrated) hydrateMuted(prefs)
        val next = if (issueId in mutedIssuesSnap) mutedIssuesSnap - issueId else mutedIssuesSnap + issueId
        mutedIssuesSnap = next
        prefs.edit().putStringSet("muted_issues", HashSet(next)).apply()
        onMain {
            mutedIssues.value = next
            workUnread.intValue = workUnreadOf(WorkCache.items, next)
        }
        return issueId in next
    }

    fun isSessionMuted(prefs: SharedPreferences, sessionId: String): Boolean {
        if (sessionId.isEmpty()) return false
        if (!mutedHydrated) hydrateMuted(prefs)
        return sessionId in mutedSessionsSnap
    }

    fun toggleSessionMuted(prefs: SharedPreferences, sessionId: String): Boolean {
        if (sessionId.isEmpty()) return false
        if (!mutedHydrated) hydrateMuted(prefs)
        val next = if (sessionId in mutedSessionsSnap) mutedSessionsSnap - sessionId else mutedSessionsSnap + sessionId
        mutedSessionsSnap = next
        prefs.edit().putStringSet("muted_sessions", HashSet(next)).apply()
        onMain {
            mutedSessions.value = next
            unreadCount.intValue = countUnreadSessions(sessions, next)
            notifyBubble()
        }
        return sessionId in next
    }

    data class CompletionNotice(
        val sessionId: String = "",
        val issueId: String = "",
        val agentId: String = "",
        val agentName: String,
        val avatarUrl: String = "",
        val summary: String,
        val hasApk: Boolean = false,
        val installedPkg: String? = null,
    )
    val completionNotice = mutableStateOf<CompletionNotice?>(null)

    @Volatile var overlayVisible: Boolean = false
        set(value) { field = value; notifyBubble() }
    @Volatile var capturing: Boolean = false
        set(value) { field = value; notifyBubble() }

    /** 连续录帧状态：供悬浮红球展示计时/帧数，以及 CaptureService 屏蔽悬浮球区域差分。 */
    val recordingFrames = mutableStateOf(false)
    val recordElapsedSec = mutableIntStateOf(0)
    val recordFrameCount = mutableIntStateOf(0)
    @Volatile var bubbleBoundsNorm: FloatArray? = null

    var annotateVisible: Boolean
        get() = overlayVisible
        set(value) { overlayVisible = value }

    private val bubbleListeners = CopyOnWriteArrayList<() -> Unit>()
    fun addBubbleListener(l: () -> Unit) { bubbleListeners.add(l) }
    fun removeBubbleListener(l: () -> Unit) { bubbleListeners.remove(l) }
    fun notifyBubble() { bubbleListeners.forEach { runCatching { it() } } }

    enum class InstallPhase { IDLE, DOWNLOADING, VERIFYING, AWAITING_CONFIRM, INSTALLING, INSTALLED, ERROR }
    data class InstallStatus(
        val phase: InstallPhase = InstallPhase.IDLE,
        val progress: Float = 0f,
        val message: String = "",
        val pkg: String = "",
        val label: String = "",
        val version: String = "",
        val versionCode: Long = 0L,
        val prevVersion: String = "",
        val sizeBytes: Long = 0L,
        val autoUpdating: Boolean = false,
        val autoUpdated: Boolean = false,
        val notInstalledSkip: Boolean = false,
        val confirmIntent: android.content.Intent? = null,
    )
    val installs = mutableStateMapOf<String, InstallStatus>()
    val packageChangeTick = mutableIntStateOf(0)
    fun bumpPackageChange() {
        onMain { packageChangeTick.intValue++ }
    }
    val thinkingNodes = mutableStateMapOf<String, List<ThinkingNode>>()
    /** 任务完成后估算的连续流式输出速率（约 tok/s；0 表示已核实无达标流式段，避免重复拉取）。 */
    val thinkingSpeeds = mutableStateMapOf<String, Int>()
    /** 任务完成后拆解的 思考 / 工具 / 吐字 耗时结构（按 taskId 索引）。 */
    val thinkingBreakdowns = mutableStateMapOf<String, TaskTimingBreakdown>()
    /** 任务在最后一次工具调用前吐出的原始阶段性旁白（按 taskId 索引，供正文/精读抽屉/复制精准剥离拼接前缀）。 */
    val preToolNarrations = mutableStateMapOf<String, List<String>>()

    enum class OtaPhase { IDLE, CHECKING, AVAILABLE, READY_SILENT, DOWNLOADING, VERIFYING, INSTALLING, UP_TO_DATE, ERROR }
    data class OtaStatus(
        val phase: OtaPhase = OtaPhase.IDLE,
        val manifest: OtaManifest? = null,
        val progress: Float = 0f,
        val message: String = "",
        val dismissed: Boolean = false,
    )
    val otaState = mutableStateOf(OtaStatus())
    /** 后台连续 24 小时以上读不到下载页的版本信息：侧边栏更新图标给出淡提示。 */
    val otaCheckStale = mutableStateOf(false)
    /** 已播放过淡入的消息 id，避免滚动回来重复播放。 */
    val revealedIds: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    /** 刚到达（30 秒内）且没播放过的回复才做分段淡入。 */
    fun shouldReveal(id: String, createdAt: String?): Boolean {
        if (id in revealedIds) return false
        val ms = runCatching { java.time.OffsetDateTime.parse(createdAt).toInstant().toEpochMilli() }.getOrNull() ?: return false
        val fresh = System.currentTimeMillis() - ms < 30_000L
        revealedIds += id
        return fresh
    }

    fun updateOta(block: (OtaStatus) -> OtaStatus) {
        onMain { otaState.value = block(otaState.value) }
    }

    private fun countUnreadSessions(source: List<Session>, muted: Set<String> = mutedSessionsSnap): Int =
        source.count { it.unread && it.id !in muted && !runningTasks.containsKey(it.id) }

    fun markSessionReadLocally(sessionId: String) {
        if (sessionId.isEmpty()) return
        synchronized(sessionsLock) {
            val knownUpd = sessionsSnapshot.firstOrNull { it.id == sessionId }?.updatedAt.orEmpty()
            recentlyReadSessionAt[sessionId] = knownUpd to System.currentTimeMillis()
            sessionsSnapshot = sessionsSnapshot.map { if (it.id == sessionId) it.copy(unread = false) else it }
        }
        onMain {
            val idx = sessions.indexOfFirst { it.id == sessionId }
            if (idx >= 0 && sessions[idx].unread) {
                sessions[idx] = sessions[idx].copy(unread = false)
            }
            unreadCount.intValue = countUnreadSessions(sessions)
            notifyBubble()
        }
    }

    fun setMeProfile(profile: UserProfile) {
        onMain { meProfile.value = profile }
    }

    fun updateInstall(attId: String, block: (InstallStatus) -> InstallStatus) {
        onMain {
            val cur = installs[attId] ?: InstallStatus()
            installs[attId] = block(cur)
        }
    }

    private val agentMap = linkedMapOf<String, Agent>()
    private val archivedAgentMap = java.util.concurrent.ConcurrentHashMap<String, Triple<String, String, String>>()
    val agentsVersion = mutableIntStateOf(0)
    fun updateAgents(list: List<Agent>) {
        synchronized(agentMap) {
            agentMap.clear()
            list.forEach { agentMap[it.id] = it }
        }
        onMain { agentsVersion.intValue++ }
        notifyBubble()
    }
    fun updateArchivedAgents(map: Map<String, Triple<String, String, String>>) {
        if (map.isEmpty()) return
        var changed = false
        for ((id, info) in map) {
            if (id.isEmpty() || info.first.isEmpty()) continue
            if (archivedAgentMap[id] != info) {
                archivedAgentMap[id] = info
                changed = true
            }
        }
        if (changed) {
            onMain { agentsVersion.intValue++ }
        }
    }
    fun hasArchivedAgents(): Boolean = archivedAgentMap.isNotEmpty()
    fun upsertAgent(agent: Agent) {
        synchronized(agentMap) {
            agentMap[agent.id] = agent
        }
        onMain { agentsVersion.intValue++ }
        notifyBubble()
    }
    fun agent(id: String): Agent? = synchronized(agentMap) { agentMap[id] }
    fun agentName(id: String): String? =
        synchronized(agentMap) { agentMap[id]?.name } ?: archivedAgentMap[id]?.first
    fun agentAvatar(id: String): String? =
        synchronized(agentMap) { agentMap[id]?.avatarUrl } ?: archivedAgentMap[id]?.second
    fun agentOwnerId(id: String): String =
        synchronized(agentMap) { agentMap[id]?.ownerId }.orEmpty().ifEmpty { archivedAgentMap[id]?.third.orEmpty() }
    fun allAgents(): List<Agent> = synchronized(agentMap) { agentMap.values.toList() }
    fun invocableAgents(): List<Agent> = synchronized(agentMap) { agentMap.values.filter { it.canInvoke } }
    fun canInvokeAgent(id: String): Boolean = synchronized(agentMap) { agentMap[id]?.canInvoke == true }

    private val squadMap = linkedMapOf<String, Squad>()
    val squadsVersion = mutableIntStateOf(0)
    fun updateSquads(list: List<Squad>) {
        synchronized(squadMap) {
            squadMap.clear()
            list.forEach { squadMap[it.id] = it }
        }
        onMain { squadsVersion.intValue++ }
    }
    fun squad(id: String): Squad? = synchronized(squadMap) { squadMap[id] }
    fun squadName(id: String): String? = synchronized(squadMap) { squadMap[id]?.name }
    fun allSquads(): List<Squad> = synchronized(squadMap) { squadMap.values.toList() }
    fun invocableSquads(): List<Squad> = synchronized(squadMap) {
        squadMap.values.filter { s -> s.leaderId.isEmpty() || canInvokeAgent(s.leaderId) }
    }

    private val runtimeMap = linkedMapOf<String, AgentRuntime>()
    val runtimesVersion = mutableIntStateOf(0)
    val runtimeModelsCache = java.util.concurrent.ConcurrentHashMap<String, RuntimeModelCatalog>()
    val runtimeModelsCacheAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    val runtimeRateLimitsCache = java.util.concurrent.ConcurrentHashMap<String, RuntimeRateLimitSnapshot>()

    fun clearAccountCaches() {
        members.clear()
        synchronized(agentMap) { agentMap.clear() }
        archivedAgentMap.clear()
        synchronized(squadMap) { squadMap.clear() }
        synchronized(runtimeMap) { runtimeMap.clear() }
        runtimeModelsCache.clear()
        runtimeModelsCacheAt.clear()
        runtimeRateLimitsCache.clear()
        synchronized(sessionsLock) {
            sessionsSnapshot = emptyList()
            sessionsSynced = false
            recentlyArchivedSessionAt.clear()
            recentlyCreatedSessions.clear()
            recentlyRenamedSession.clear()
            recentlyReadSessionAt.clear()
        }
        synchronized(hotMsgLock) { hotMsgCache.clear() }
        prefetchedSessionAt.clear()
        myUserId = ""
        onMain {
            sessions.clear()
            runningTasks.clear()
            thinkingNodes.clear()
            preToolNarrations.clear()
            thinkingSpeeds.clear()
            thinkingBreakdowns.clear()
            meProfile.value = null
            workspaceIssuePrefix.value = ""
            inAppBanner.value = null
            completionNotice.value = null
            workingStatus.value = null
            openIssueReq.value = null
            unreadCount.intValue = 0
            workUnread.intValue = 0
            membersVersion.intValue++
            agentsVersion.intValue++
            squadsVersion.intValue++
            runtimesVersion.intValue++
            notifyBubble()
        }
    }
    fun updateRuntimes(list: List<AgentRuntime>) {
        synchronized(runtimeMap) {
            runtimeMap.clear()
            list.forEach { runtimeMap[it.id] = it }
        }
        onMain { runtimesVersion.intValue++ }
    }
    fun runtime(id: String): AgentRuntime? = synchronized(runtimeMap) { runtimeMap[id] }
    fun allRuntimes(): List<AgentRuntime> = synchronized(runtimeMap) { runtimeMap.values.toList() }

    fun markSessionCreatedLocally(sessionId: String, agentId: String, title: String) {
        if (sessionId.isEmpty() || agentId.isEmpty()) return
        val now = System.currentTimeMillis()
        val nowIso = java.time.Instant.ofEpochMilli(now).toString()
        val stub = Session(
            id = sessionId,
            agentId = agentId,
            title = title,
            updatedAt = nowIso,
            unread = false,
            pinned = false,
            lastRole = "",
            lastContent = ""
        )
        synchronized(sessionsLock) {
            recentlyArchivedSessionAt.remove(sessionId)
            recentlyCreatedSessions[sessionId] = stub to now
            if (sessionsSnapshot.none { it.id == sessionId }) {
                sessionsSnapshot = listOf(stub) + sessionsSnapshot
            }
        }
        onMain {
            if (sessions.none { it.id == sessionId }) {
                sessions.add(0, stub)
            }
        }
    }

    fun isRecentlyCreatedSession(sessionId: String): Boolean {
        if (sessionId.isEmpty()) return false
        val rec = recentlyCreatedSessions[sessionId] ?: return false
        val alive = (System.currentTimeMillis() - rec.second) <= 15_000L
        if (!alive) recentlyCreatedSessions.remove(sessionId)
        return alive
    }

    fun isSessionActiveLocally(sessionId: String, agentId: String = ""): Boolean {
        if (sessionId.isEmpty()) return false
        if (isRecentlyCreatedSession(sessionId)) {
            val rec = recentlyCreatedSessions[sessionId]?.first
            return agentId.isEmpty() || rec == null || rec.agentId == agentId
        }
        return synchronized(sessionsLock) {
            val source = sessionsSnapshot.ifEmpty { sessions.toList() }
            source.any { it.id == sessionId && (agentId.isEmpty() || it.agentId == agentId) }
        }
    }

    fun updateSessions(list: List<Session>, fromServer: Boolean = false): List<Session> {
        val filtered = synchronized(sessionsLock) {
            val now = System.currentTimeMillis()
            recentlyArchivedSessionAt.entries.removeIf { now - it.value > 10_000L }
            recentlyCreatedSessions.entries.removeIf { now - it.value.second > 15_000L }
            recentlyRenamedSession.entries.removeIf { now - it.value.second > 10_000L }
            recentlyReadSessionAt.entries.removeIf { now - it.value.second > 12_000L }
            val kept = if (recentlyArchivedSessionAt.isEmpty()) list else list.filterNot { recentlyArchivedSessionAt.containsKey(it.id) }
            val ids = kept.map { it.id }.toHashSet()
            val pendingCreated = recentlyCreatedSessions.values
                .map { it.first }
                .filter { it.id !in ids && !recentlyArchivedSessionAt.containsKey(it.id) }
            val merged = if (pendingCreated.isEmpty()) kept else pendingCreated + kept
            val renamed = if (recentlyRenamedSession.isEmpty()) merged else merged.map { s ->
                recentlyRenamedSession[s.id]?.let { s.copy(title = it.first) } ?: s
            }
            val out = if (recentlyReadSessionAt.isEmpty()) renamed else renamed.map { s ->
                if (!s.unread) {
                    s
                } else {
                    val rec = recentlyReadSessionAt[s.id]
                    if (rec == null) {
                        s
                    } else {
                        val knownUpd = rec.first
                        if (knownUpd.isEmpty() || s.updatedAt.isEmpty() || s.updatedAt <= knownUpd) {
                            s.copy(unread = false)
                        } else {
                            recentlyReadSessionAt.remove(s.id)
                            s
                        }
                    }
                }
            }
            sessionsSnapshot = out
            if (fromServer) sessionsSynced = true
            out
        }
        onMain {
            val safe = synchronized(sessionsLock) {
                if (recentlyArchivedSessionAt.isEmpty()) filtered else filtered.filterNot { recentlyArchivedSessionAt.containsKey(it.id) }
            }
            // 按差量同步而非全量 clear() + addAll()，消除抽屉/列表周期性刷新时的整屏闪烁
            if (sessions.size != safe.size || sessions.indices.any { sessions[it] != safe[it] }) {
                var i = 0
                while (i < safe.size) {
                    val item = safe[i]
                    if (i >= sessions.size) {
                        sessions.add(item)
                    } else if (sessions[i] != item) {
                        sessions[i] = item
                    }
                    i++
                }
                while (sessions.size > safe.size) {
                    sessions.removeAt(sessions.lastIndex)
                }
            }
        }
        return filtered
    }

    /** 按统一口径重算未读数（始终排除已开启免打扰及运行中会话，与侧边栏视觉红点完全一致）。 */
    fun recomputeUnreadCount(list: List<Session>? = null) {
        onMain {
            val source = list ?: sessions
            unreadCount.intValue = countUnreadSessions(source)
            notifyBubble()
        }
    }

    /** 乐观移出已归档会话并加 10 秒防回弹保护窗，避免并发轮询把刚归档的会话闪回列表。 */
    fun markSessionArchivedLocally(prefs: SharedPreferences, sessionId: String, agentId: String = ""): List<Session> {
        if (sessionId.isEmpty()) return sessionsSnapshot
        val next = synchronized(sessionsLock) {
            recentlyArchivedSessionAt[sessionId] = System.currentTimeMillis()
            recentlyCreatedSessions.remove(sessionId)
            val out = sessionsSnapshot.filterNot { it.id == sessionId }
            sessionsSnapshot = out
            out
        }
        synchronized(hotMsgLock) { hotMsgCache.keys.removeIf { it.endsWith("|$sessionId") } }
        prefetchedSessionAt.keys.removeIf { it.endsWith("|$sessionId") }
        val e = prefs.edit()
        if (prefs.getString("current_session", "") == sessionId) {
            e.putString("current_session", "")
        }
        if (agentId.isNotEmpty() && prefs.getString("last_session_$agentId", "") == sessionId) {
            e.remove("last_session_$agentId")
        }
        // 兜底清掉任何指向该已归档会话的 last_session_* 记忆
        prefs.all.forEach { (k, v) ->
            if (k.startsWith("last_session_") && v == sessionId) e.remove(k)
        }
        e.apply()
        onMain {
            sessions.removeAll { it.id == sessionId }
            runningTasks.remove(sessionId)
            runningTaskLocalStamp[sessionId] = null to android.os.SystemClock.uptimeMillis()
            unreadCount.intValue = countUnreadSessions(sessions)
            notifyBubble()
        }
        return next
    }

    /** 服务端同步活跃会话列表后，清除本地所有指向已归档/已失效会话的 last_session_* 记忆。 */
    fun pruneStaleRememberedSessions(prefs: SharedPreferences, activeSessions: List<Session>) {
        val activeIds = activeSessions.map { it.id }.toHashSet()
        var dirty = false
        val e = prefs.edit()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith("last_session_")) {
                val sid = v as? String ?: ""
                if (sid.isNotEmpty() && sid !in activeIds && !isRecentlyCreatedSession(sid)) {
                    e.remove(k)
                    dirty = true
                }
            }
        }
        if (dirty) e.apply()
    }

    /** 乐观更新会话标题（左侧列表即时生效），返回更新后的列表供写盘。 */
    fun renameSessionLocally(sessionId: String, title: String): List<Session> {
        val next = synchronized(sessionsLock) {
            recentlyRenamedSession[sessionId] = title to System.currentTimeMillis()
            val out = sessionsSnapshot.map { if (it.id == sessionId) it.copy(title = title) else it }
            sessionsSnapshot = out
            out
        }
        onMain {
            val idx = sessions.indexOfFirst { it.id == sessionId }
            if (idx >= 0) sessions[idx] = sessions[idx].copy(title = title)
        }
        return next
    }

    fun clearSessionArchiveGuard(sessionId: String) {
        if (sessionId.isNotEmpty()) {
            synchronized(sessionsLock) {
                recentlyArchivedSessionAt.remove(sessionId)
            }
        }
    }

    fun updateRunningTasks(list: List<PendingTask>, fetchStartedAtMs: Long = android.os.SystemClock.uptimeMillis()) {
        onMain {
            // 丢弃比上一轮更早发起的乱序批量快照
            if (fetchStartedAtMs < lastAppliedPendingStartedAtMs) return@onMain
            lastAppliedPendingStartedAtMs = fetchStartedAtMs
            val incoming = HashMap<String, String>(list.size)
            list.forEach { incoming[it.chatSessionId] = it.taskId }
            val merged = HashMap<String, String>(incoming)
            val nowUptime = android.os.SystemClock.uptimeMillis()
            // 清理超过 30s 的旧局部时间戳；对发起本轮批量请求之后刚在本机更新过的会话保留最新本地结果
            runningTaskLocalStamp.entries.removeIf { nowUptime - it.value.second > 30_000L }
            for ((sid, pair) in runningTaskLocalStamp) {
                val (localTid, stampMs) = pair
                if (stampMs > fetchStartedAtMs) {
                    if (localTid.isNullOrEmpty()) merged.remove(sid) else merged[sid] = localTid
                }
            }
            var changed = false
            val toRemove = runningTasks.keys.filter { it !in merged }
            for (k in toRemove) {
                runningTasks.remove(k)
                _chatSessionSignal.tryEmit(k)
                changed = true
            }
            for ((k, v) in merged) {
                if (runningTasks[k] != v) {
                    runningTasks[k] = v
                    changed = true
                }
            }
            if (changed) {
                unreadCount.intValue = countUnreadSessions(sessions)
                notifyBubble()
            }
        }
    }

    fun setSessionTask(sessionId: String, taskId: String?) {
        if (sessionId.isEmpty()) return
        val normalized = taskId?.takeIf { it.isNotEmpty() }
        runningTaskLocalStamp[sessionId] = normalized to android.os.SystemClock.uptimeMillis()
        onMain {
            val prev = runningTasks[sessionId]
            if (prev == normalized) return@onMain
            if (normalized == null) {
                runningTasks.remove(sessionId)
                _chatSessionSignal.tryEmit(sessionId)
            } else {
                runningTasks[sessionId] = normalized
            }
            unreadCount.intValue = countUnreadSessions(sessions)
            notifyBubble()
        }
    }

    /** 记住某个智能体最近打开/活跃的会话，切换智能体时默认平滑续聊，而不是强迫开新会话。 */
    fun rememberAgentSession(prefs: SharedPreferences, agentId: String, sessionId: String) {
        val e = prefs.edit().putString("agent", agentId).putString("current_session", sessionId)
        if (agentId.isNotEmpty() && sessionId.isNotEmpty()) {
            e.putString("last_session_$agentId", sessionId)
        }
        e.apply()
    }

    /**
     * 为指定智能体找到最合适的续聊会话：
     * - 仅复用当前活跃会话列表中的会话（绝不复用已归档或失效的 last_session 记忆）；
     * - 优先上次打开且仍活跃的会话，其次该智能体最新活跃的会话；
     * - 若该智能体没有可用活跃会话（如最近会话已归档），清除过期记忆并返回空字符串（表现为新会话）。
     */
    fun preferredSessionForAgent(prefs: SharedPreferences, agentId: String): String {
        if (agentId.isEmpty()) return ""
        val source = synchronized(sessionsLock) {
            sessionsSnapshot.ifEmpty { sessions.toList() }
        }
        val agentSessions = source.filter { it.agentId == agentId }
        val remembered = prefs.getString("last_session_$agentId", "").orEmpty()
        if (remembered.isNotEmpty()) {
            if (agentSessions.any { it.id == remembered } || isRecentlyCreatedSession(remembered)) {
                return remembered
            }
            // 只要服务端已同步或本地已有活跃会话源，未在活跃列表里的记忆即已归档/失效，清掉并退回新会话
            if (sessionsSynced || source.isNotEmpty()) {
                prefs.edit().remove("last_session_$agentId").apply()
            } else {
                // 冷启动尚未同步且无本地会话缓存时，不盲目信任可能已归档的旧 ID
                return ""
            }
        }
        return agentSessions.firstOrNull()?.id.orEmpty()
    }
}
