package com.mtk.keyu

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File

/**
 * 常驻前台服务：实时长连接 + 网络自愈 + 持久化水位线 + Doze 兜底唤醒 + 强提醒调度。
 * - Android 14+ 升级为 `remoteMessaging` 前台服务类型，突破 `dataSync` 6 小时限制；
 * - 使用 `NotifWatermark` 持久化已读基线，系统杀进程重启后仍可补发断档期间到达的新消息；
 * - 注册 NetworkCallback 在切网/断网恢复时秒级重连 WebSocket 并补拉未读；
 * - 按前后台分流：App 内看别处弹应用内横幅，后台/锁屏发强横幅系统通知；
 * - 若悬浮球开启且开启了气泡提醒，悬浮球同步展示完成状态与提醒气泡；
 * - 若开启「同签名应用自动更新」，安全校验通过后自动下载并拉起覆盖更新。
 */
class ReplyService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var prefs: SharedPreferences
    private lateinit var api: Api
    private var activeScopeKey = ""
    private val lastSeenSessionAt = mutableMapOf<String, String>()
    private var newestSessionAt = ""
    private val lastNotifiedChatMsgId = mutableMapOf<String, String>()
    private var sessionsPrimed = false
    private val seenInbox = LinkedHashSet<String>()
    private var newestInboxAt = ""
    private var inboxPrimed = false
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var inboxDirty = true

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var lastNetworkHandle: Long? = null
    @Volatile private var networkLostSeen = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        android.util.Log.i("MFLOAT", "ReplyService onCreate")
        LocalStore.init(this)
        Notify.ensure(this)
        LocalShellEngine.refreshStatusAsync(applicationContext)
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        AppState.hydrateMuted(prefs)
        api = Api(prefs)
        activeInstance = this
        AppState.notifRunning.value = true
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        startForeground(1, Notify.ongoing(this, "后台接收智能体回复"), fgType)
        wakeLock = runCatching {
            getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Multica:KeepAliveWake")
                ?.apply { setReferenceCounted(false) }
        }.getOrNull()
        if (!api.loggedIn || AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) {
            stopSelf()
            return
        }
        loadWatermarksForCurrentScope()
        registerNetworkWatcher()
        KeepAliveScheduler.schedule(this)
        loop()
    }

    private fun currentScopeKey(): String = "${api.server}|${api.slug}"

    private fun loadWatermarksForCurrentScope() {
        val sk = currentScopeKey()
        activeScopeKey = sk
        WorkCache.hydrateTopology(prefs, sk)
        lastSeenSessionAt.clear()
        lastSeenSessionAt.putAll(NotifWatermark.loadSessionTimestamps(this, sk))
        newestSessionAt = NotifWatermark.loadNewestSessionAt(this, sk)
            .ifEmpty { lastSeenSessionAt.values.maxOrNull().orEmpty() }
        lastNotifiedChatMsgId.clear()
        lastNotifiedChatMsgId.putAll(NotifWatermark.loadNotifiedMsgIds(this, sk))
        sessionsPrimed = NotifWatermark.isSessionsPrimed(this, sk)

        val (newest, ids) = NotifWatermark.loadInboxWatermark(this, sk)
        newestInboxAt = newest
        seenInbox.clear()
        seenInbox.addAll(ids)
        inboxPrimed = NotifWatermark.isInboxPrimed(this, sk)
    }

    private fun registerNetworkWatcher() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        connectivityManager = cm
        lastNetworkHandle = runCatching { cm.activeNetwork?.networkHandle }.getOrNull()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = runCatching { network.networkHandle }.getOrNull()
                val switched = networkLostSeen || (lastNetworkHandle != null && handle != lastNetworkHandle)
                lastNetworkHandle = handle
                networkLostSeen = false
                if (!switched) return
                android.util.Log.i("MFLOAT", "Network switched/restored -> reconnect & poll")
                Api.resetConnections()
                if (::prefs.isInitialized && ::api.isInitialized && api.loggedIn) {
                    RealtimeClient.start(prefs, force = true)
                    inboxDirty = true
                    wake.trySend(Unit)
                }
            }

            override fun onLost(network: Network) {
                val handle = runCatching { network.networkHandle }.getOrNull()
                if (lastNetworkHandle == null || handle == lastNetworkHandle) {
                    networkLostSeen = true
                }
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(cb); true }.getOrDefault(false)) {
            networkCallback = cb
        }
    }

    internal fun onWakeSignal(forceReconnect: Boolean = false, holdWakeLock: Boolean = false) {
        if (!::prefs.isInitialized || !::api.isInitialized || !api.loggedIn || AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) return
        if (holdWakeLock) {
            runCatching { wakeLock?.acquire(15_000L) }
        }
        if (forceReconnect || !RealtimeClient.connected.value) {
            Api.resetConnections()
            RealtimeClient.start(prefs, force = true)
        }
        inboxDirty = true
        wake.trySend(Unit)
    }

    private fun releaseWakeLockQuietly() {
        runCatching {
            val wl = wakeLock
            if (wl != null && wl.isHeld) wl.release()
        }
    }

    private fun loop() = scope.launch {
        if (!sessionsPrimed && api.loggedIn) {
            runCatching {
                api.refresh()
                api.agents()
                val list = api.sessions()
                val runningIds = api.pendingTasks().map { it.chatSessionId }.toHashSet()
                list.forEach { lastSeenSessionAt[it.id] = it.updatedAt }
                newestSessionAt = list.maxOfOrNull { it.updatedAt }.orEmpty()
                sessionsPrimed = true
                NotifWatermark.saveSessionWatermarks(
                    this@ReplyService,
                    currentScopeKey(),
                    lastSeenSessionAt,
                    newestSessionAt,
                    lastNotifiedChatMsgId,
                )
                updateUnread(list.count { it.unread && it.id !in runningIds && !AppState.isSessionMuted(prefs, it.id) })
            }.onFailure { e ->
                android.util.Log.w("MFLOAT", "ReplyService prime error: ${e.message}")
                if (e is AuthExpired || e is WorkspaceAccessRevoked) {
                    AccessRevocationManager.handleException(prefs, e)
                    stopSelf()
                    return@launch
                }
            }
        }

        // 实时通道收到聊天/任务/收件箱/评论事件或断线重连时立刻唤醒，平时做低频兜底轮询
        launch {
            RealtimeClient.events.collect { ev ->
                val t = ev.type
                if (t == "ws:reconnected" || t.startsWith("inbox:") || t.startsWith("comment:")) inboxDirty = true
                if (t == "ws:reconnected" || t.startsWith("chat:") || t.startsWith("task:") || t.startsWith("inbox:") || t.startsWith("comment:")) {
                    wake.trySend(Unit)
                }
            }
        }

        var round = 0
        var lastPollMs = 0L
        var lastAgentsMs = System.currentTimeMillis()
        var lastOtaMs = 0L
        var lastInboxMs = 0L
        var deferredUnreadStreak = 0
        while (isActive) {
            if (api.loggedIn && !RealtimeClient.connected.value) RealtimeClient.start(prefs)
            val live = RealtimeClient.connected.value
            val fast = (System.currentTimeMillis() - AppState.lastSentAtMs) < 180_000L ||
                AppState.workingStatus.value != null ||
                AppState.runningTasks.isNotEmpty() ||
                AppState.bubbleRunning.value
            // 新回复已到达但运行态接口慢半拍未清时，1.5s 快速补查（最多连查 6 次），绝不干睡 30s
            val wait = when {
                deferredUnreadStreak in 1..6 -> 1_500L
                live -> 30_000L
                fast -> 4_000L
                else -> 12_000L
            }
            val woke = withTimeoutOrNull(wait) { wake.receive() } != null
            if (woke) delay(300L) // 合并短时连发事件，同时保证秒级触达
            val gap = System.currentTimeMillis() - lastPollMs
            if (gap < 1_200L) delay(1_200L - gap)
            lastPollMs = System.currentTimeMillis()
            round++
            if (!api.loggedIn || AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) {
                releaseWakeLockQuietly()
                stopSelf()
                break
            }
            try {
                val sk = currentScopeKey()
                if (sk != activeScopeKey) {
                    loadWatermarksForCurrentScope()
                }
                val now = System.currentTimeMillis()
                if (now - lastAgentsMs >= 5 * 60_000L) { lastAgentsMs = now; api.agents() }
                if (lastOtaMs == 0L || now - lastOtaMs >= 5 * 60_000L) {
                    lastOtaMs = now
                    launch { AutoUpdater.check(this@ReplyService, api, prefs, manual = false) }
                }
                val needInbox = inboxDirty || now - lastInboxMs >= 60_000L || (!live && round % 2 == 1)
                if (needInbox) {
                    inboxDirty = false
                    lastInboxMs = now
                    runCatching { pollInbox(sk) }
                }
                val sessions = api.sessions()
                val runningIds = api.pendingTasks().map { it.chatSessionId }.toHashSet()
                updateUnread(sessions.count { it.unread && it.id !in runningIds && !AppState.isSessionMuted(prefs, it.id) })

                if (!sessionsPrimed) {
                    sessions.forEach { lastSeenSessionAt[it.id] = it.updatedAt }
                    newestSessionAt = sessions.maxOfOrNull { it.updatedAt }.orEmpty()
                    sessionsPrimed = true
                    NotifWatermark.saveSessionWatermarks(
                        this@ReplyService,
                        sk,
                        lastSeenSessionAt,
                        newestSessionAt,
                        lastNotifiedChatMsgId,
                    )
                    continue
                }

                val changed = mutableListOf<Session>()
                var watermarkChanged = false
                var sawDeferredUnread = false
                val prevNewestSessionAt = newestSessionAt
                for (s in sessions) {
                    // 正在执行中的会话属于中间进度，不推进水位线也不推送；若已有新未读回复但运行态慢半拍，标记快速补查
                    if (s.id in runningIds) {
                        if (s.unread && s.lastRole == "assistant" && lastSeenSessionAt[s.id] != s.updatedAt) {
                            sawDeferredUnread = true
                        }
                        continue
                    }
                    val prevAt = lastSeenSessionAt[s.id]
                    if (prevAt == s.updatedAt) continue
                    lastSeenSessionAt[s.id] = s.updatedAt
                    if (s.updatedAt > newestSessionAt) newestSessionAt = s.updatedAt
                    watermarkChanged = true

                    // 硬门禁：必须是未读会话（已读 / 跨端已读绝不推送）
                    if (!s.unread) continue
                    // 跳过自己刚发的消息
                    val isNewAssistantReply = s.lastRole == "assistant" || (s.lastRole.isEmpty() && s.unread)
                    if (!isNewAssistantReply) continue
                    // 已有水位线时必须严格新于上次；首次见到（含超 60 条淘汰的老会话）必须新于全局水位线
                    if (prevAt != null && s.updatedAt <= prevAt) continue
                    if (prevAt == null && prevNewestSessionAt.isNotEmpty() && s.updatedAt < prevNewestSessionAt) continue
                    changed.add(s)
                }

                val localScope = LocalStore.scopeOf(api, prefs)
                if (changed.isNotEmpty()) {
                    LocalStore.saveSessions(localScope, sessions)
                }

                // 单轮最多补发最近 3 条，防止停服后恢复刷屏
                for (s in changed.sortedByDescending { it.updatedAt }.take(3)) {
                    AppState.setSessionTask(s.id, null)
                    AppState.notifyChatSessionUpdated(s.id)
                    val inFgThisSession = AppState.appInForeground && AppState.foregroundSessionId == s.id
                    val isMuted = AppState.isSessionMuted(prefs, s.id)
                    if (inFgThisSession || isMuted) {
                        AppState.workingStatus.value = null
                        if (prefs.getBoolean("auto_install", true)) {
                            val fgMsgs = runCatching { api.messages(s.id) }.getOrDefault(emptyList())
                            val fgLatest = fgMsgs.lastOrNull { !it.isWakeupRow }
                            if (fgLatest != null && fgLatest.role == "assistant" && !fgLatest.failed) {
                                val agObj = AppState.agent(s.agentId) ?: runCatching { api.agents(); AppState.agent(s.agentId) }.getOrNull()
                                val agName = agObj?.name?.takeIf { it.isNotBlank() } ?: "智能体"
                                ApkAutoUpdater.enqueueFromNewMessage(
                                    ctx = applicationContext,
                                    api = api,
                                    msgUniqueKey = "chat:${s.id}:${fgLatest.id}",
                                    rawContent = fgLatest.content,
                                    atts = fgLatest.atts,
                                    source = ApkAutoUpdateSource.Chat(
                                        sessionId = s.id,
                                        agentId = s.agentId,
                                        senderName = agName,
                                        sessionTitle = stripMentionProtocolForDisplay(s.title),
                                        avatarUrl = agObj?.avatarUrl.orEmpty(),
                                        originalDigest = Notify.cleanSummary(
                                            cleanAssistantReplyText(
                                                fgLatest.content.ifBlank { s.lastContent },
                                                fgLatest.taskId?.let { AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it) }
                                            ),
                                            false,
                                            0
                                        ),
                                    )
                                )
                            }
                        }
                        continue
                    }

                    val allMsgs = runCatching { api.messages(s.id) }.getOrDefault(emptyList())
                    if (allMsgs.isNotEmpty()) {
                        AppState.putHotMessages(localScope, s.id, allMsgs, s.updatedAt)
                        LocalStore.upsertChatMessages(localScope, s.id, allMsgs)
                        AppState.notifyChatSessionUpdated(s.id)
                    }
                    val latestReal = allMsgs.lastOrNull { !it.isWakeupRow }
                    if (latestReal != null && latestReal.role != "assistant") continue
                    val lastMsg = allMsgs.lastOrNull { it.role == "assistant" }
                    if (lastMsg != null && lastNotifiedChatMsgId[s.id] == lastMsg.id) continue
                    if (lastMsg != null) {
                        lastNotifiedChatMsgId[s.id] = lastMsg.id
                        watermarkChanged = true
                    }

                    val apkAtt = lastMsg?.atts?.firstOrNull { it.name.endsWith(".apk", true) }
                    val imgCount = lastMsg?.atts?.count { it.isImage() } ?: 0
                    val agentObj = AppState.agent(s.agentId) ?: runCatching { api.agents(); AppState.agent(s.agentId) }.getOrNull()
                    val agentName = agentObj?.name?.takeIf { it.isNotBlank() } ?: "智能体"
                    val avatarUrl = agentObj?.avatarUrl.orEmpty()
                    val rawSummary = lastMsg?.content?.ifBlank { s.lastContent } ?: s.lastContent
                    val hasApkInMsg = apkAtt != null || containsInlineApkOrPgyer(rawSummary, lastMsg?.atts.orEmpty())
                    val cleanSummarySource = if (lastMsg?.failed != true) {
                        cleanAssistantReplyText(
                            rawSummary,
                            lastMsg?.taskId?.let { AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it) }
                        )
                    } else rawSummary
                    val summary = Notify.cleanSummary(cleanSummarySource, hasApkInMsg, imgCount)

                    android.util.Log.i("MFLOAT", "New reply detected sid=${s.id} bubble=${AppState.bubbleRunning.value} fg=${AppState.appInForeground} unread=${s.unread}")
                    AppState.workingStatus.value = null

                    if (AppState.appInForeground) {
                        if (NotifPrefs.isInAppBannerEnabled(prefs)) {
                            AppState.showInAppBanner(
                                title = agentName,
                                tag = "聊天",
                                summary = summary,
                                avatarUrl = avatarUrl,
                                sessionId = s.id,
                                agentId = s.agentId,
                            )
                        }
                    } else if (NotifPrefs.isNotifDesired(prefs)) {
                        val avatarBmp = withTimeoutOrNull(1_500L) {
                            if (avatarUrl.isNotBlank()) AvatarLoader.load(this@ReplyService, api, avatarUrl) else null
                        }
                        runCatching {
                            Notify.reply(
                                ctx = this@ReplyService,
                                sessionId = s.id,
                                agentName = agentName,
                                sessionTitle = stripMentionProtocolForDisplay(s.title),
                                summary = summary,
                                avatarBitmap = avatarBmp,
                                agentId = s.agentId,
                                cleanRawContent = if (lastMsg?.failed != true) cleanSummarySource else "",
                            )
                        }
                    }

                    // 悬浮球开启且开启了气泡提醒 → 球变翠绿 ✓ 并弹出完成提醒气泡（切到其他 App 时也能即时看到）
                    if (AppState.bubbleRunning.value && prefs.getBoolean("bubble_alert", true) && !AppState.appInForeground) {
                        val notice = AppState.CompletionNotice(
                            sessionId = s.id,
                            agentId = s.agentId,
                            agentName = agentName,
                            avatarUrl = avatarUrl,
                            summary = summary,
                            hasApk = hasApkInMsg
                        )
                        AppState.completionNotice.value = notice
                        AppState.notifyBubble()
                        FloatPanelOverlay.showCompletion(applicationContext, notice)
                    }

                    if (lastMsg != null && !lastMsg.failed && hasApkInMsg && prefs.getBoolean("auto_install", true)) {
                        ApkAutoUpdater.enqueueFromNewMessage(
                            ctx = applicationContext,
                            api = api,
                            msgUniqueKey = "chat:${s.id}:${lastMsg.id}",
                            rawContent = rawSummary,
                            atts = lastMsg.atts,
                            source = ApkAutoUpdateSource.Chat(
                                sessionId = s.id,
                                agentId = s.agentId,
                                senderName = agentName,
                                sessionTitle = stripMentionProtocolForDisplay(s.title),
                                avatarUrl = avatarUrl,
                                originalDigest = summary,
                            )
                        )
                    }
                }
                if (sawDeferredUnread) deferredUnreadStreak++ else deferredUnreadStreak = 0
                if (watermarkChanged) {
                    NotifWatermark.saveSessionWatermarks(
                        this@ReplyService,
                        sk,
                        lastSeenSessionAt,
                        newestSessionAt,
                        lastNotifiedChatMsgId,
                    )
                }
            } catch (e: AuthExpired) {
                AccessRevocationManager.handleException(prefs, e)
                stopSelf()
                break
            } catch (e: WorkspaceAccessRevoked) {
                AccessRevocationManager.handleException(prefs, e)
                stopSelf()
                break
            } catch (e: Throwable) {
                android.util.Log.w("MFLOAT", "ReplyService poll error: ${e.message}")
            } finally {
                releaseWakeLockQuietly()
            }
        }
    }

    /** 收件箱：严格仅在有新的「可推送未读消息」时发通知与悬浮提醒；已读/进度/状态变更绝不打扰。 */
    private suspend fun pollInbox(scopeKey: String) {
        WorkCache.hydrateTopology(prefs, scopeKey)
        runCatching { api.members() }
        val items = WorkCache.applyRecentReads(api.inbox())
        WorkCache.setInbox(scopeKey, items)
        AppState.workUnread.intValue = workUnreadOf(items)
        val myUserId = prefs.getString("user_id", "").orEmpty()
        if (!inboxPrimed) {
            items.forEach { seenInbox.add(it.id) }
            newestInboxAt = items.maxOfOrNull { it.createdAt }.orEmpty()
            inboxPrimed = true
            NotifWatermark.saveInboxWatermark(this, scopeKey, newestInboxAt, seenInbox)
            return
        }
        val prevNewestInboxAt = newestInboxAt
        val fresh = items.filter { item ->
            !item.read &&
                !item.archived &&
                !item.isSynthShare() &&
                !item.isSynthWorkspace() &&
                item.id !in seenInbox &&
                (prevNewestInboxAt.isEmpty() || item.createdAt >= prevNewestInboxAt) &&
                WorkText.isPushWorthy(item) &&
                !(item.actorType == "member" && myUserId.isNotEmpty() && item.actorId == myUserId)
        }
        var inboxChanged = false
        items.forEach { if (seenInbox.add(it.id)) inboxChanged = true }
        val maxAt = items.maxOfOrNull { it.createdAt }.orEmpty()
        if (maxAt > newestInboxAt) {
            newestInboxAt = maxAt
            inboxChanged = true
        }
        if (inboxChanged) {
            NotifWatermark.saveInboxWatermark(this, scopeKey, newestInboxAt, seenInbox)
        }
        val grouped = fresh.groupBy { it.issueId.ifEmpty { it.id } }.values
            .map { it.maxBy { item -> item.createdAt } }
            .sortedByDescending { it.createdAt }
            .take(3)
        val workNotifyOn = NotifPrefs.isWorkNotifyEnabled(prefs)
        for (latest in grouped) {
            val issueKey = latest.issueId.ifEmpty { latest.id }
            val rootKey = if (latest.issueId.isNotEmpty()) WorkCache.resolveRootIssueId(latest.issueId) else ""
            val isMuted = AppState.isIssueMuted(prefs, issueKey) || (rootKey.isNotEmpty() && AppState.isIssueMuted(prefs, rootKey))
            val inFgThisIssue = AppState.appInForeground && latest.issueId.isNotEmpty() && AppState.foregroundIssueId == latest.issueId

            val actor = WorkText.actorName(latest.actorType, latest.actorId).ifBlank { "工作同事" }
            val avatar = WorkText.actorAvatar(latest.actorType, latest.actorId).orEmpty()
            val title = listOf(latest.issueIdentifier, latest.title).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "工作动态" }
            val hasApkInWork = latest.body.isNotBlank() &&
                latest.type in setOf("new_comment", "mentioned") &&
                containsInlineApkOrPgyer(latest.body)
            val bodyText = if (latest.body.isNotBlank() && latest.type in setOf("new_comment", "mentioned")) {
                val cleanWorkBody = if (latest.actorType == "agent") cleanAssistantReplyText(latest.body) else latest.body
                Notify.cleanSummary(cleanWorkBody, hasApkInWork, 0)
            } else {
                WorkText.inboxVerb(latest)
            }

            if (workNotifyOn && !isMuted && !inFgThisIssue) {
                android.util.Log.i("MFLOAT", "New work event issue=${latest.issueId} bubble=${AppState.bubbleRunning.value} fg=${AppState.appInForeground}")
                if (AppState.appInForeground) {
                    if (NotifPrefs.isInAppBannerEnabled(prefs)) {
                        AppState.showInAppBanner(
                            title = title,
                            tag = if (latest.type == "mentioned") "@我" else "工作",
                            summary = "$actor：$bodyText",
                            avatarUrl = avatar,
                            issueId = latest.issueId,
                        )
                    }
                } else if (NotifPrefs.isNotifDesired(prefs)) {
                    val avatarBmp = withTimeoutOrNull(1_500L) {
                        if (avatar.isNotBlank()) AvatarLoader.load(this@ReplyService, api, avatar) else null
                    }
                    runCatching { Notify.work(this, latest, avatarBmp) }
                }

                // 悬浮助手运行且在后台时，工作模块的新回复/@我也同步弹出悬浮提醒卡片
                if (AppState.bubbleRunning.value && prefs.getBoolean("bubble_alert", true) && !AppState.appInForeground) {
                    val summary = if (latest.body.isNotBlank() && latest.type in setOf("new_comment", "mentioned")) {
                        "${latest.title.ifEmpty { "工作动态" }} · " + bodyText
                    } else {
                        "${latest.title.ifEmpty { "工作动态" }} · ${WorkText.inboxVerb(latest)}"
                    }
                    val notice = AppState.CompletionNotice(
                        issueId = latest.issueId,
                        agentName = actor,
                        avatarUrl = avatar,
                        summary = summary,
                        hasApk = hasApkInWork,
                    )
                    AppState.completionNotice.value = notice
                    AppState.notifyBubble()
                    FloatPanelOverlay.showCompletion(applicationContext, notice)
                }
            }

            // 工作新评论 / @我 包含 APK 卡片时，同样触发已装应用静默自动更新与通知原地升级
            if (hasApkInWork && prefs.getBoolean("auto_install", true)) {
                ApkAutoUpdater.enqueueFromNewMessage(
                    ctx = applicationContext,
                    api = api,
                    msgUniqueKey = "work:$issueKey:${latest.id}",
                    rawContent = latest.body,
                    atts = emptyList(),
                    source = ApkAutoUpdateSource.Work(
                        issueId = issueKey,
                        issueTitle = title,
                        senderName = actor,
                        avatarUrl = avatar,
                        originalDigest = bodyText,
                    )
                )
            }
        }
    }

    private fun updateUnread(count: Int) {
        if (AppState.unreadCount.intValue != count) {
            AppState.unreadCount.intValue = count
            AppState.notifyBubble()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("wake_poll", false) == true) {
            onWakeSignal(forceReconnect = false, holdWakeLock = true)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        releaseWakeLockQuietly()
        networkCallback?.let { cb -> runCatching { connectivityManager?.unregisterNetworkCallback(cb) } }
        networkCallback = null
        AppState.notifRunning.value = false
        if (!AppState.appInForeground) RealtimeClient.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile private var activeInstance: ReplyService? = null

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, ReplyService::class.java))
        }

        fun stop(ctx: Context) {
            KeepAliveScheduler.cancel(ctx)
            ctx.stopService(Intent(ctx, ReplyService::class.java))
        }

        fun triggerWakePoll(ctx: Context) {
            val inst = activeInstance
            if (inst != null) {
                inst.onWakeSignal(forceReconnect = false, holdWakeLock = true)
            } else {
                runCatching { start(ctx) }
            }
        }
    }
}
