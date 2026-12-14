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
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File

/**
 * 常驻前台服务：实时长连接 + 网络自愈 + Doze 兜底唤醒 + 强提醒调度。
 * - Android 14+ 升级为 `remoteMessaging` 前台服务类型，突破 `dataSync` 6 小时限制；
 * - 注册 NetworkCallback 在切网/断网恢复时秒级重连 WebSocket 并补拉未读；
 * - 发现新的智能体回复或工作动态时，按前后台分流：App 内看别处弹应用内横幅，后台/锁屏发 `MessagingStyle` 强横幅通知；
 * - 若悬浮球开启且开启了气泡提醒，悬浮球同步展示完成状态与提醒气泡；
 * - 若开启「同签名应用自动更新」，安全校验通过后自动下载并拉起覆盖更新。
 */
class ReplyService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var prefs: SharedPreferences
    private lateinit var api: Api
    private val lastSeenSessionAt = mutableMapOf<String, String>()
    private var sessionsPrimed = false
    private val autoInstalled = mutableSetOf<String>()
    private val seenInbox = mutableSetOf<String>()
    private var newestInboxAt = ""
    private var inboxPrimed = false
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var inboxDirty = true

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var lastNetworkHandle: Long? = null
    @Volatile private var networkLostSeen = false

    override fun onCreate() {
        super.onCreate()
        android.util.Log.i("MFLOAT", "ReplyService onCreate")
        Notify.ensure(this)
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
        registerNetworkWatcher()
        KeepAliveScheduler.schedule(this)
        loop()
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

    internal fun onWakeSignal(forceReconnect: Boolean = false) {
        if (!::prefs.isInitialized || !::api.isInitialized || !api.loggedIn) return
        if (forceReconnect || !RealtimeClient.connected.value) {
            Api.resetConnections()
            RealtimeClient.start(prefs, force = true)
        }
        inboxDirty = true
        wake.trySend(Unit)
    }

    private fun loop() = scope.launch {
        runCatching {
            api.refresh()
            api.agents()
            val list = api.sessions()
            val runningIds = api.pendingTasks().map { it.chatSessionId }.toHashSet()
            list.forEach { lastSeenSessionAt[it.id] = it.updatedAt }
            sessionsPrimed = true
            updateUnread(list.count { it.unread && it.id !in runningIds && !AppState.isSessionMuted(prefs, it.id) })
        }.onFailure { e ->
            android.util.Log.w("MFLOAT", "ReplyService prime error: ${e.message}")
        }
        // 实时通道收到聊天/任务/收件箱事件时立刻唤醒，平时只做低频兜底轮询
        launch {
            RealtimeClient.events.collect { ev ->
                val t = ev.type
                if (t.startsWith("inbox:")) inboxDirty = true
                if (t.startsWith("chat:") || t.startsWith("task:") || t.startsWith("inbox:")) wake.trySend(Unit)
            }
        }
        var round = 0
        var lastPollMs = 0L
        var lastAgentsMs = System.currentTimeMillis()
        var lastOtaMs = 0L
        var lastInboxMs = 0L
        while (isActive) {
            if (api.loggedIn && !RealtimeClient.connected.value) RealtimeClient.start(prefs)
            val live = RealtimeClient.connected.value
            val fast = (System.currentTimeMillis() - AppState.lastSentAtMs) < 180_000L ||
                AppState.workingStatus.value != null ||
                AppState.runningTasks.isNotEmpty() ||
                AppState.bubbleRunning.value
            // 实时通道在线：30 秒兜底；不在线：沿用原来的 4 / 12 秒轮询
            val wait = if (live) 30_000L else if (fast) 4_000L else 12_000L
            val woke = withTimeoutOrNull(wait) { wake.receive() } != null
            if (woke) delay(800L) // 合并一串连发事件，只拉一次
            val gap = System.currentTimeMillis() - lastPollMs
            if (gap < 2_000L) delay(2_000L - gap)
            lastPollMs = System.currentTimeMillis()
            round++
            if (!api.loggedIn) continue
            runCatching {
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
                    runCatching { pollInbox() }
                }
                val sessions = api.sessions()
                val runningIds = api.pendingTasks().map { it.chatSessionId }.toHashSet()
                updateUnread(sessions.count { it.unread && it.id !in runningIds && !AppState.isSessionMuted(prefs, it.id) })

                if (!sessionsPrimed) {
                    sessions.forEach { lastSeenSessionAt[it.id] = it.updatedAt }
                    sessionsPrimed = true
                    return@runCatching
                }

                for (s in sessions) {
                    val prevAt = lastSeenSessionAt[s.id]
                    if (prevAt == s.updatedAt) continue
                    lastSeenSessionAt[s.id] = s.updatedAt

                    // 只要本设备观测到新的智能体回复（lastRole == "assistant"），即使网页端或其他设备已标已读，
                    // 只要本机未停留在前台查看该会话且未免打扰，仍照常触发本机通知与悬浮弹窗
                    val isNewAssistantReply = s.lastRole == "assistant" || (s.lastRole.isEmpty() && s.unread)
                    if (!isNewAssistantReply) continue

                    if ((AppState.appInForeground && AppState.foregroundSessionId == s.id) || AppState.isSessionMuted(prefs, s.id)) {
                        AppState.workingStatus.value = null
                        continue
                    }

                    val lastMsg = runCatching { api.messages(s.id).lastOrNull { it.role == "assistant" } }.getOrNull()
                    val apkAtt = lastMsg?.atts?.firstOrNull { it.name.endsWith(".apk", true) }
                    val imgCount = lastMsg?.atts?.count { it.isImage() } ?: 0
                    val agentObj = AppState.agent(s.agentId) ?: runCatching { api.agents(); AppState.agent(s.agentId) }.getOrNull()
                    val agentName = agentObj?.name?.takeIf { it.isNotBlank() } ?: "智能体"
                    val avatarUrl = agentObj?.avatarUrl.orEmpty()
                    val rawSummary = lastMsg?.content?.ifBlank { s.lastContent } ?: s.lastContent
                    val summary = Notify.cleanSummary(rawSummary, apkAtt != null, imgCount)

                    android.util.Log.i("MFLOAT", "New reply detected sid=${s.id} bubble=${AppState.bubbleRunning.value} fg=${AppState.appInForeground} unread=${s.unread}")
                    AppState.workingStatus.value = null

                    if (AppState.appInForeground && NotifPrefs.isInAppBannerEnabled(prefs)) {
                        AppState.showInAppBanner(
                            title = agentName,
                            tag = "聊天",
                            summary = summary,
                            avatarUrl = avatarUrl,
                            sessionId = s.id,
                        )
                    } else {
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
                            hasApk = apkAtt != null
                        )
                        AppState.completionNotice.value = notice
                        AppState.notifyBubble()
                        FloatPanelOverlay.showCompletion(applicationContext, notice)
                    }

                    if (apkAtt != null && prefs.getBoolean("auto_install", false) && apkAtt.id !in autoInstalled) {
                        autoInstalled.add(apkAtt.id)
                        scope.launch { tryAutoInstall(apkAtt, s.id, agentName) }
                    }
                }
            }.onFailure { e ->
                android.util.Log.w("MFLOAT", "ReplyService poll error: ${e.message}")
            }
        }
    }

    /** 收件箱：只对「与我相关」的新动态发通知与悬浮提醒；首轮只记录基线不刷屏。 */
    private suspend fun pollInbox() {
        runCatching { api.members() }
        val items = WorkCache.applyRecentReads(api.inbox())
        WorkCache.items = items
        AppState.workUnread.intValue = workUnreadOf(items)
        val myUserId = prefs.getString("user_id", "").orEmpty()
        if (!inboxPrimed) {
            items.forEach { seenInbox.add(it.id) }
            newestInboxAt = items.maxOfOrNull { it.createdAt }.orEmpty()
            inboxPrimed = true
            return
        }
        val fresh = items.filter { item ->
            item.id !in seenInbox &&
                WorkText.isRelevant(item) &&
                !(item.actorType == "member" && myUserId.isNotEmpty() && item.actorId == myUserId) &&
                (!item.read || (newestInboxAt.isNotEmpty() && item.createdAt > newestInboxAt))
        }
        items.forEach { seenInbox.add(it.id) }
        val maxAt = items.maxOfOrNull { it.createdAt }.orEmpty()
        if (maxAt > newestInboxAt) newestInboxAt = maxAt
        if (!prefs.getBoolean("work_notify", true)) return
        for (group in fresh.groupBy { it.issueId.ifEmpty { it.id } }.values) {
            val latest = group.maxBy { it.createdAt }
            if (AppState.appInForeground && AppState.foregroundIssueId == latest.issueId && latest.issueId.isNotEmpty()) continue
            if (AppState.isIssueMuted(prefs, latest.issueId.ifEmpty { latest.id })) continue
            android.util.Log.i("MFLOAT", "New work event issue=${latest.issueId} bubble=${AppState.bubbleRunning.value} fg=${AppState.appInForeground}")

            val actor = WorkText.actorName(latest.actorType, latest.actorId).ifBlank { "工作同事" }
            val avatar = WorkText.actorAvatar(latest.actorType, latest.actorId).orEmpty()
            val title = listOf(latest.issueIdentifier, latest.title).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "工作动态" }
            val bodyText = if (latest.body.isNotBlank() && latest.type in setOf("new_comment", "mentioned")) {
                Notify.cleanSummary(latest.body, false, 0)
            } else {
                WorkText.inboxVerb(latest)
            }

            if (AppState.appInForeground && NotifPrefs.isInAppBannerEnabled(prefs)) {
                AppState.showInAppBanner(
                    title = title,
                    tag = if (latest.type == "mentioned") "@我" else "工作",
                    summary = "$actor：$bodyText",
                    avatarUrl = avatar,
                    issueId = latest.issueId,
                )
            } else {
                val avatarBmp = withTimeoutOrNull(1_500L) {
                    if (avatar.isNotBlank()) AvatarLoader.load(this@ReplyService, api, avatar) else null
                }
                runCatching { Notify.work(this, latest, avatarBmp) }
            }

            // 悬浮助手运行且在后台时，工作模块的新回复/@我也同步弹出悬浮提醒卡片
            if (AppState.bubbleRunning.value && prefs.getBoolean("bubble_alert", true) && !AppState.appInForeground) {
                val summary = if (latest.body.isNotBlank() && latest.type in setOf("new_comment", "mentioned")) {
                    "${latest.title.ifEmpty { "工作动态" }} · " + Notify.cleanSummary(latest.body, false, 0)
                } else {
                    "${latest.title.ifEmpty { "工作动态" }} · ${WorkText.inboxVerb(latest)}"
                }
                val notice = AppState.CompletionNotice(
                    issueId = latest.issueId,
                    agentName = actor,
                    avatarUrl = avatar,
                    summary = summary
                )
                AppState.completionNotice.value = notice
                AppState.notifyBubble()
                FloatPanelOverlay.showCompletion(applicationContext, notice)
            }
        }
    }

    private fun updateUnread(count: Int) {
        if (AppState.unreadCount.intValue != count) {
            AppState.unreadCount.intValue = count
            AppState.notifyBubble()
        }
    }

    private suspend fun tryAutoInstall(att: Att, sessionId: String, agentName: String) {
        if (!Installer.canInstall(this)) return
        runCatching {
            val file = File(cacheDir, "apks/${att.id}.apk")
            DownloadCacheCleaner.clearOtherApksBlocking(this, keepPath = file.absolutePath)
            AppState.updateInstall(att.id) {
                it.copy(phase = AppState.InstallPhase.DOWNLOADING, progress = 0f, message = "自动下载安装包…")
            }
            if (!file.exists() || file.length() < 1024) {
                api.download(att.id, file) { p ->
                    AppState.updateInstall(att.id) { it.copy(progress = p) }
                }
            }
            AppState.updateInstall(att.id) {
                it.copy(phase = AppState.InstallPhase.VERIFYING, message = "校验包名与签名…")
            }
            val info = Installer.inspect(this, file) ?: error("不是有效的安装包")
            if (!Installer.isSafeForAutoInstall(this, file, info)) {
                AppState.updateInstall(att.id) {
                    it.copy(
                        phase = AppState.InstallPhase.IDLE,
                        pkg = info.pkg,
                        label = info.label,
                        version = info.version,
                        sizeBytes = info.sizeBytes,
                        message = "非本机已装同签名包，请手动确认安装"
                    )
                }
                return
            }
            // 在 Dispatchers.IO 提交系统安装会话，避免几百兆大包阻塞主线程
            Installer.install(this@ReplyService, file, att.id, info)
        }.onFailure { e ->
            AppState.updateInstall(att.id) {
                it.copy(phase = AppState.InstallPhase.ERROR, message = e.message ?: "自动安装失败")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("wake_poll", false) == true) {
            onWakeSignal(forceReconnect = false)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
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
                inst.onWakeSignal(forceReconnect = false)
            } else {
                runCatching { start(ctx) }
            }
        }
    }
}
