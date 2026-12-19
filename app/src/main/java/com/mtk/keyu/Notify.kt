package com.mtk.keyu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import java.util.concurrent.ConcurrentHashMap

object Notify {
    const val CH_SERVICE = "service"       // 常驻低打扰前台服务通知
    const val CH_REPLY = "reply"           // 历史渠道 ID（启动时清理避免重复）
    const val CH_REPLY_V2 = "reply_v2"     // 强触达消息渠道（横幅 + 响铃 + 震动 + 锁屏公开）
    const val CH_INSTALL = "install"       // 安装包安装完成提醒

    private data class MsgLine(
        val senderName: String,
        val senderKey: String,
        val text: String,
        val timeMs: Long,
        val avatar: Bitmap,
    )

    private val conversationHistory = ConcurrentHashMap<String, ArrayDeque<MsgLine>>()
    private val mePerson = Person.Builder().setName("我").setKey("me").build()

    fun ensure(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "后台保活与悬浮球", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
                description = "保持悬浮助手和后台回复监听正常运行"
            }
        )
        runCatching {
            if (nm.getNotificationChannel(CH_REPLY) != null) {
                nm.deleteNotificationChannel(CH_REPLY)
            }
        }
        val ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        nm.createNotificationChannel(
            NotificationChannel(CH_REPLY_V2, "重要消息提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 180L, 100L, 180L)
                enableLights(true)
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(ringUri, audioAttrs)
                description = "聊天与工作新未读消息提醒（支持横幅、响铃与锁屏显示）"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_INSTALL, "安装包状态", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "安装包下载与安装完成提醒"
            }
        )
    }

    /** 检测系统通知总开关与 `reply_v2` 重要消息渠道是否仍保持高优横幅级别。 */
    fun isReplyChannelReady(ctx: Context): Boolean {
        ensure(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        val ch = nm.getNotificationChannel(CH_REPLY_V2) ?: return false
        return ch.importance >= NotificationManager.IMPORTANCE_HIGH
    }

    fun openAppIntent(ctx: Context, sessionId: String? = null, agentId: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (sessionId != null) i.putExtra("open_session", sessionId)
        if (!agentId.isNullOrEmpty()) i.putExtra("open_agent_id", agentId)
        return PendingIntent.getActivity(
            ctx,
            sessionId?.hashCode() ?: 0,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun openIssueIntent(ctx: Context, issueId: String): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("open_issue", issueId)
        return PendingIntent.getActivity(
            ctx,
            ("issue:$issueId").hashCode(),
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun ongoing(ctx: Context, text: String): Notification =
        Notification.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Multica 助手")
            .setContentText(text)
            .setContentIntent(openAppIntent(ctx))
            .setOngoing(true)
            .build()

    private val DESTRUCTIVE_DECISION_RE = Regex(
        "(?:删除|清空|销毁|卸载|强制推送|重置仓库|回滚数据库|丢弃改动|force\\s*push|reset\\s*--hard|drop\\s+table|rm\\s+-rf)",
        RegexOption.IGNORE_CASE
    )

    data class QuickDecisionAction(
        val label: String,
        val replyText: String,
    )

    internal fun isDestructiveDecisionText(text: String): Boolean =
        text.isNotBlank() && DESTRUCTIVE_DECISION_RE.containsMatchIn(text)

    /**
     * 仅在「恰好 1 道待决策题 + 恰好 1 个推荐选项 + 不含高风险破坏词」时提供通知栏一键「按推荐继续」。
     */
    internal fun extractSingleRecommendedDecision(cleanRaw: String): QuickDecisionAction? {
        if (cleanRaw.isBlank()) return null
        val digest = buildReplyDigest(cleanRaw, alreadyCleaned = true) ?: return null
        if (digest.decisions.size != 1) return null
        val decision = digest.decisions.first()
        if (isDestructiveDecisionText(decision.question)) return null
        val recommended = decision.options.filter { it.recommended }
        if (recommended.size != 1) return null
        val opt = recommended.first()
        val reply = opt.replyText.trim()
        if (reply.isEmpty()) return null
        if (isDestructiveDecisionText(opt.label) || isDestructiveDecisionText(reply)) return null
        return QuickDecisionAction(
            label = opt.label.trim().ifEmpty { opt.key.ifEmpty { reply } },
            replyText = reply,
        )
    }

    /** 清理指定会话的内存叠行历史（如通知栏直拍板发出后，避免下一条新回复叠出旧摘要）。 */
    fun clearSessionHistory(sessionId: String) {
        if (sessionId.isNotEmpty()) {
            conversationHistory.remove("s:$sessionId")
        }
    }

    /** 原地静默更新通知栏直拍板发送状态（不震动、不响铃、不拉起 App，并保留原智能体圆形头像）。 */
    fun updateQuickDecisionStatus(
        ctx: Context,
        notifId: Int,
        sessionId: String,
        agentId: String,
        agentName: String,
        statusText: String,
        autoTimeoutMs: Long = 0L,
    ) {
        ensure(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val title = agentName.ifBlank { "智能体" }
        val cachedAvatar = conversationHistory["s:$sessionId"]?.let { deque ->
            synchronized(deque) { deque.lastOrNull()?.avatar }
        } ?: renderInitialAvatar(title)
        val b = NotificationCompat.Builder(ctx, CH_REPLY_V2)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(statusText)
            .setLargeIcon(cachedAvatar)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(openAppIntent(ctx, sessionId, agentId.takeIf { it.isNotEmpty() }))
        if (autoTimeoutMs > 0L) {
            b.setTimeoutAfter(autoTimeoutMs)
        }
        runCatching { nm.notify(notifId, b.build()) }
    }

    /** 把 Markdown 原始回复清洗成适合系统通知栏阅读的干净摘要。 */
    fun cleanSummary(raw: String, hasApk: Boolean, imageCount: Int): String {
        val stripped = raw
            .replace(Regex("```[\\s\\S]*?```"), " [代码] ")
            .replace(Regex("!file\\[[^\\]]*]\\([^)]*\\)"), "")
            .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("[*_~`>]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        val prefix = buildString {
            if (hasApk) append("[安装包] ")
            if (imageCount > 0 && stripped.isEmpty()) append("[图片×$imageCount] ")
        }
        val body = (prefix + stripped).trim().ifEmpty { "收到一条新回复，点击查看" }
        return if (body.length > 140) body.take(140) + "…" else body
    }

    /** 清理指定会话或任务的残留通知及叠行历史（用户点开查看时调用）。 */
    fun clearConversation(ctx: Context, sessionId: String? = null, issueId: String? = null) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!sessionId.isNullOrEmpty()) {
            conversationHistory.remove("s:$sessionId")
            runCatching { nm.cancel(sessionId.hashCode()) }
        }
        if (!issueId.isNullOrEmpty()) {
            conversationHistory.remove("i:$issueId")
            runCatching { nm.cancel(("issue:$issueId").hashCode()) }
        }
    }

    /** 退出登录或权限被撤销时清理所有业务通知及内存叠行历史（不误伤无线调试配对通知等系统级通道）。 */
    fun clearAllBusinessNotifications(ctx: Context) {
        conversationHistory.clear()
        runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            val businessChannels = setOf(CH_REPLY_V2, CH_REPLY, CH_INSTALL)
            nm.activeNotifications.forEach { sbn ->
                val ch = sbn.notification?.channelId.orEmpty()
                if (ch in businessChannels) {
                    nm.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }

    private fun toCircleBitmap(src: Bitmap): Bitmap {
        val size = 128
        val scaled = if (src.width == size && src.height == size) src else Bitmap.createScaledBitmap(src, size, size, true)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        canvas.drawCircle(r, r, r, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(scaled, Rect(0, 0, scaled.width, scaled.height), Rect(0, 0, size, size), paint)
        return out
    }

    /** 无网络头像时绘制深靛圆形纯白首字头像，保证通知栏与锁屏精致统一。 */
    private fun renderInitialAvatar(name: String): Bitmap {
        val size = 128
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1B2550.toInt()
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, bgPaint)
        val ch = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "M"
        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 54f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val fm = txtPaint.fontMetrics
        val baseline = size / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(ch, size / 2f, baseline, txtPaint)
        return out
    }

    private fun resolveAvatar(name: String, avatar: Bitmap?): Bitmap =
        avatar?.let { runCatching { toCircleBitmap(it) }.getOrNull() } ?: renderInitialAvatar(name)

    private fun appendHistory(
        convKey: String,
        senderName: String,
        senderKey: String,
        text: String,
        avatar: Bitmap?,
    ): List<MsgLine> {
        val circle = resolveAvatar(senderName, avatar)
        val deque = conversationHistory.computeIfAbsent(convKey) { ArrayDeque(4) }
        synchronized(deque) {
            if (deque.size >= 3) deque.removeFirst()
            deque.addLast(MsgLine(senderName, senderKey, text, System.currentTimeMillis(), circle))
            return deque.toList()
        }
    }

    private fun buildMessageNotification(
        ctx: Context,
        lines: List<MsgLine>,
        fallbackTitle: String,
        conversationTitle: String?,
        singleSubText: String?,
        intent: PendingIntent,
        extraActions: List<NotificationCompat.Action> = emptyList(),
    ): Notification {
        val latest = lines.last()
        val singleBody = if (singleSubText == "工作") "${latest.senderName}：${latest.text}" else latest.text
        val b = NotificationCompat.Builder(ctx, CH_REPLY_V2)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(fallbackTitle)
            .setContentText(singleBody)
            .setLargeIcon(latest.avatar)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setWhen(latest.timeMs)
            .setShowWhen(true)
            .setContentIntent(intent)

        if (lines.size <= 1) {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(singleBody))
            if (!singleSubText.isNullOrBlank() && singleSubText != fallbackTitle) {
                b.setSubText(singleSubText.take(20))
            }
        } else {
            val style = NotificationCompat.MessagingStyle(mePerson)
            val isGroupIssue = singleSubText == "工作"
            if (isGroupIssue && !conversationTitle.isNullOrBlank() && conversationTitle != fallbackTitle) {
                style.setConversationTitle(conversationTitle)
                style.setGroupConversation(true)
            } else {
                // 单聊智能体会话不设 groupTitle，防止系统把截断的长提问顶在智能体名字前面
                style.setGroupConversation(false)
            }
            for (line in lines) {
                val sender = Person.Builder()
                    .setName(line.senderName)
                    .setKey(line.senderKey)
                    .setIcon(IconCompat.createWithBitmap(line.avatar))
                    .build()
                style.addMessage(line.text, line.timeMs, sender)
            }
            b.setStyle(style)
        }
        extraActions.forEach { b.addAction(it) }
        return b.build()
    }

    fun reply(
        ctx: Context,
        sessionId: String,
        agentName: String,
        sessionTitle: String,
        summary: String,
        avatarBitmap: Bitmap? = null,
        agentId: String = "",
        cleanRawContent: String = "",
    ) {
        ensure(ctx)
        val title = agentName.ifEmpty { "智能体" }
        val rec = extractSingleRecommendedDecision(cleanRawContent)
        val displaySummary = if (rec != null) {
            val shortLabel = rec.label.take(36)
            if (summary.contains(shortLabel)) summary else "$summary\n推荐：$shortLabel"
        } else {
            summary
        }
        val lines = appendHistory("s:$sessionId", title, "agent:$title", displaySummary, avatarBitmap)
        val convTitle = sessionTitle.takeIf { it.isNotBlank() && it != title }?.take(24)
        val notifId = sessionId.hashCode()
        val actions = if (rec != null) {
            val actionIntent = Intent(ctx, QuickDecisionReceiver::class.java).apply {
                action = QuickDecisionReceiver.ACTION_APPROVE_RECOMMENDED
                putExtra(QuickDecisionReceiver.EXTRA_SESSION_ID, sessionId)
                putExtra(QuickDecisionReceiver.EXTRA_AGENT_ID, agentId)
                putExtra(QuickDecisionReceiver.EXTRA_AGENT_NAME, title)
                putExtra(QuickDecisionReceiver.EXTRA_REPLY_TEXT, rec.replyText)
                putExtra(QuickDecisionReceiver.EXTRA_OPTION_LABEL, rec.label)
                putExtra(QuickDecisionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val pi = PendingIntent.getBroadcast(
                ctx,
                ("quick_dec:$sessionId").hashCode(),
                actionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            listOf(
                NotificationCompat.Action.Builder(0, "按推荐继续", pi)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .build()
            )
        } else {
            emptyList()
        }
        val n = buildMessageNotification(
            ctx = ctx,
            lines = lines,
            fallbackTitle = title,
            conversationTitle = convTitle,
            singleSubText = convTitle,
            intent = openAppIntent(ctx, sessionId, agentId.takeIf { it.isNotEmpty() }),
            extraActions = actions,
        )
        ctx.getSystemService(NotificationManager::class.java).notify(notifId, n)
    }

    /** 工作（收件箱）提醒：单条用清晰 BigTextStyle，连续多条自动叠行 MessagingStyle。 */
    fun work(ctx: Context, item: InboxItem, avatarBitmap: Bitmap? = null) {
        ensure(ctx)
        val actor = WorkText.actorName(item.actorType, item.actorId).ifBlank { "工作同事" }
        val issueTitle = listOf(item.issueIdentifier, item.title).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "工作动态" }
        val bodyText = if (item.body.isNotBlank() && item.type in setOf("new_comment", "mentioned")) {
            cleanSummary(item.body, containsInlineApkOrPgyer(item.body), 0)
        } else {
            WorkText.inboxVerb(item) + (item.body.takeIf { it.isNotBlank() }?.let { "：" + cleanSummary(it, containsInlineApkOrPgyer(it), 0) } ?: "")
        }
        val key = item.issueId.ifEmpty { item.id }
        val lines = appendHistory("i:$key", actor, "actor:${item.actorType}:${item.actorId}", bodyText, avatarBitmap)
        val n = buildMessageNotification(
            ctx = ctx,
            lines = lines,
            fallbackTitle = issueTitle,
            conversationTitle = issueTitle,
            singleSubText = "工作",
            intent = if (item.issueId.isNotEmpty()) openIssueIntent(ctx, item.issueId) else openAppIntent(ctx),
        )
        ctx.getSystemService(NotificationManager::class.java).notify(("issue:$key").hashCode(), n)
    }

    /** 延迟测试强提醒：干净 BigTextStyle + 深靛首字头像，验证横幅、响铃与锁屏送达。 */
    fun sendTestAlert(ctx: Context): Boolean {
        ensure(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        val now = System.currentTimeMillis()
        val text = "测试通知已送达，横幅、响铃与锁屏提醒正常"
        val n = NotificationCompat.Builder(ctx, CH_REPLY_V2)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Multica 助手")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText("通知测试")
            .setLargeIcon(renderInitialAvatar("M"))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setWhen(now)
            .setShowWhen(true)
            .setContentIntent(openAppIntent(ctx))
            .build()
        val notifId = (now % 100_000L).toInt() + 90_000
        nm.notify(notifId, n)
        return true
    }

    fun installDone(ctx: Context, label: String, pkg: String) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = if (launch != null) {
            PendingIntent.getActivity(ctx, pkg.hashCode(), launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } else {
            openAppIntent(ctx)
        }
        val n = Notification.Builder(ctx, CH_INSTALL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("$label 已更新完成")
            .setContentText("点击直接打开 $label")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(("inst:$pkg").hashCode(), n)
    }

    /**
     * 自动更新完成时原地升级刚才发出的会话/工作通知（复用同一 notificationId，避免同一件事刷两条通知）：
     * - 标题明确展示「应用名 已自动更新至 vX.Y.Z」；
     * - 大图标优先使用本机已更新应用的真实图标；
     * - 点击通知主体仍进入对应聊天会话或工作任务查看变更说明，底部附带「直接打开」按钮一步启动新包。
     */
    fun upgradeToAppAutoUpdated(
        ctx: Context,
        appLabel: String,
        pkg: String,
        newVersion: String,
        prevVersion: String,
        senderName: String,
        originalDigest: String,
        appIconBitmap: Bitmap?,
        sessionId: String = "",
        agentId: String = "",
        sessionTitle: String = "",
        issueId: String = "",
        issueTitle: String = "",
    ) {
        ensure(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return

        val cleanNewVer = newVersion.trim().takeIf { it.isNotEmpty() }?.let { "v${it.trimStart('v', 'V')}" }
        val cleanOldVer = prevVersion.trim().takeIf { it.isNotEmpty() }?.let { "v${it.trimStart('v', 'V')}" }
        val title = if (cleanNewVer != null) "$appLabel 已自动更新至 $cleanNewVer" else "$appLabel 已自动更新完成"

        val transitionNote = when {
            cleanOldVer != null && cleanNewVer != null && cleanOldVer != cleanNewVer -> "已从 $cleanOldVer 静默更新至 $cleanNewVer"
            cleanNewVer != null -> "已静默覆盖更新至 $cleanNewVer"
            else -> "已静默覆盖更新完成"
        }
        val strippedDigest = originalDigest.removePrefix("[安装包]").trim()
        val senderPrefix = senderName.trim().takeIf { it.isNotEmpty() }?.let { "$it：" }.orEmpty()
        val bodyText = buildString {
            append(senderPrefix)
            append(transitionNote)
            if (strippedDigest.isNotEmpty()) {
                append(" · ")
                append(strippedDigest)
            }
        }.let { if (it.length > 160) it.take(160) + "…" else it }

        val isWork = issueId.isNotEmpty() && sessionId.isEmpty()
        val convKey = if (isWork) "i:$issueId" else "s:$sessionId"
        val notifId = if (isWork) ("issue:$issueId").hashCode() else sessionId.hashCode()
        val contentIntent = when {
            isWork -> openIssueIntent(ctx, issueId)
            sessionId.isNotEmpty() -> openAppIntent(ctx, sessionId, agentId.takeIf { it.isNotEmpty() })
            else -> openAppIntent(ctx)
        }
        val subLabel = when {
            isWork -> issueTitle.ifBlank { "工作 · 已自动更新" }.take(20)
            sessionTitle.isNotBlank() && sessionTitle != senderName -> sessionTitle.take(20)
            else -> "已自动更新"
        }

        // 同步更新叠行历史末尾文案，防止后续同会话新消息把旧「[安装包]」再次叠出
        conversationHistory[convKey]?.let { deque ->
            synchronized(deque) {
                val last = deque.removeLastOrNull()
                if (last != null) {
                    deque.addLast(last.copy(text = "[$appLabel $transitionNote] $strippedDigest".take(140), timeMs = System.currentTimeMillis()))
                }
            }
        }

        val largeIcon = appIconBitmap ?: renderInitialAvatar(appLabel)
        val now = System.currentTimeMillis()
        val b = NotificationCompat.Builder(ctx, CH_REPLY_V2)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setSubText(subLabel)
            .setLargeIcon(largeIcon)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setWhen(now)
            .setShowWhen(true)
            .setContentIntent(contentIntent)

        val launchIntent = ctx.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launchIntent != null) {
            val launchOpts = if (android.os.Build.VERSION.SDK_INT >= 34) {
                android.app.ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()
            } else null
            val launchPi = PendingIntent.getActivity(
                ctx,
                ("launch_auto:$pkg").hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                launchOpts,
            )
            b.addAction(0, "直接打开", launchPi)
        }

        nm.notify(notifId, b.build())
    }
}
