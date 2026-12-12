package com.mtk.keyu

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File

/**
 * 常驻前台服务：智能自适应轮询会话。
 * - 发现新的未读智能体回复时，推送干净的系统通知（前台正浏览该会话时免打扰）；
 * - 若悬浮球开启且开启了气泡提醒，悬浮球变身翠绿 ✓ 并弹出视频同款白色完成提醒气泡；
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

    override fun onCreate() {
        super.onCreate()
        android.util.Log.i("MFLOAT", "ReplyService onCreate")
        Notify.ensure(this)
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        AppState.hydrateMuted(prefs)
        api = Api(prefs)
        AppState.notifRunning.value = true
        startForeground(1, Notify.ongoing(this, "后台接收智能体回复"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        loop()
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
                    val agentName = AppState.agentName(s.agentId)
                        ?: runCatching { api.agents(); AppState.agentName(s.agentId) }.getOrNull()
                        ?: "智能体"
                    val rawSummary = lastMsg?.content?.ifBlank { s.lastContent } ?: s.lastContent
                    val summary = Notify.cleanSummary(rawSummary, apkAtt != null, imgCount)

                    android.util.Log.i("MFLOAT", "New reply detected sid=${s.id} bubble=${AppState.bubbleRunning.value} fg=${AppState.appInForeground} unread=${s.unread}")
                    AppState.workingStatus.value = null
                    runCatching { Notify.reply(this@ReplyService, s.id, agentName, stripMentionProtocolForDisplay(s.title), summary) }

                    // 悬浮球开启且开启了气泡提醒 → 球变翠绿 ✓ 并弹出完成提醒气泡（切到其他 App 时也能即时看到）
                    if (AppState.bubbleRunning.value && prefs.getBoolean("bubble_alert", true) && !AppState.appInForeground) {
                        val agentObj = AppState.agent(s.agentId)
                        val notice = AppState.CompletionNotice(
                            sessionId = s.id,
                            agentId = s.agentId,
                            agentName = agentName,
                            avatarUrl = agentObj?.avatarUrl.orEmpty(),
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
    private fun pollInbox() {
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
        fresh.groupBy { it.issueId.ifEmpty { it.id } }.values.forEach { group ->
            val latest = group.maxBy { it.createdAt }
            if (AppState.appInForeground && AppState.foregroundIssueId == latest.issueId && latest.issueId.isNotEmpty()) return@forEach
            if (AppState.isIssueMuted(prefs, latest.issueId.ifEmpty { latest.id })) return@forEach
            android.util.Log.i("MFLOAT", "New work event issue=${latest.issueId} bubble=${AppState.bubbleRunning.value} fg=${AppState.appInForeground}")
            runCatching { Notify.work(this, latest) }

            // 悬浮助手运行且在后台时，工作模块的新回复/@我也同步弹出悬浮提醒卡片
            if (AppState.bubbleRunning.value && prefs.getBoolean("bubble_alert", true) && !AppState.appInForeground) {
                val actor = WorkText.actorName(latest.actorType, latest.actorId)
                val avatar = WorkText.actorAvatar(latest.actorType, latest.actorId).orEmpty()
                val title = latest.title.ifEmpty { "工作动态" }
                val summary = if (latest.body.isNotBlank() && latest.type in setOf("new_comment", "mentioned")) {
                    "$title · " + Notify.cleanSummary(latest.body, false, 0)
                } else {
                    "$title · ${WorkText.inboxVerb(latest)}"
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        AppState.notifRunning.value = false
        if (!AppState.appInForeground) RealtimeClient.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) { ctx.startForegroundService(Intent(ctx, ReplyService::class.java)) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, ReplyService::class.java)) }
    }
}
