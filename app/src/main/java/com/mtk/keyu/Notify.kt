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
        val avatar: Bitmap?,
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
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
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
                description = "智能体回复与工作 @我 强触达提醒（支持横幅、响铃与锁屏显示）"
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

    fun openAppIntent(ctx: Context, sessionId: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (sessionId != null) i.putExtra("open_session", sessionId)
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

    /** 把 Markdown 原始回复清洗成适合系统通知栏阅读的干净摘要。 */
    fun cleanSummary(raw: String, hasApk: Boolean, imageCount: Int): String {
        val stripped = raw
            .replace(Regex("```[\\s\\S]*?```"), " [代码] ")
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

    private fun appendHistory(
        convKey: String,
        senderName: String,
        senderKey: String,
        text: String,
        avatar: Bitmap?,
    ): List<MsgLine> {
        val circle = avatar?.let { runCatching { toCircleBitmap(it) }.getOrNull() }
        val deque = conversationHistory.computeIfAbsent(convKey) { ArrayDeque(4) }
        synchronized(deque) {
            if (deque.size >= 3) deque.removeFirst()
            deque.addLast(MsgLine(senderName, senderKey, text, System.currentTimeMillis(), circle))
            return deque.toList()
        }
    }

    private fun buildMessagingNotification(
        ctx: Context,
        lines: List<MsgLine>,
        fallbackTitle: String,
        conversationTitle: String?,
        subText: String?,
        intent: PendingIntent,
    ): Notification {
        val latest = lines.last()
        val style = NotificationCompat.MessagingStyle(mePerson)
        if (!conversationTitle.isNullOrBlank() && conversationTitle != fallbackTitle) {
            style.setConversationTitle(conversationTitle)
            style.setGroupConversation(true)
        } else {
            style.setGroupConversation(false)
        }
        for (line in lines) {
            val pb = Person.Builder()
                .setName(line.senderName)
                .setKey(line.senderKey)
            if (line.avatar != null) {
                pb.setIcon(IconCompat.createWithBitmap(line.avatar))
            }
            style.addMessage(line.text, line.timeMs, pb.build())
        }
        val b = NotificationCompat.Builder(ctx, CH_REPLY_V2)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(fallbackTitle)
            .setContentText(latest.text)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setWhen(latest.timeMs)
            .setShowWhen(true)
            .setContentIntent(intent)
        if (latest.avatar != null) {
            b.setLargeIcon(latest.avatar)
        }
        if (!subText.isNullOrBlank() && subText != fallbackTitle) {
            b.setSubText(subText.take(24))
        }
        return b.build()
    }

    fun reply(
        ctx: Context,
        sessionId: String,
        agentName: String,
        sessionTitle: String,
        summary: String,
        avatarBitmap: Bitmap? = null,
    ) {
        ensure(ctx)
        val title = agentName.ifEmpty { "智能体" }
        val lines = appendHistory("s:$sessionId", title, "agent:$title", summary, avatarBitmap)
        val convTitle = sessionTitle.takeIf { it.isNotBlank() && it != title }?.take(28)
        val n = buildMessagingNotification(
            ctx = ctx,
            lines = lines,
            fallbackTitle = title,
            conversationTitle = convTitle,
            subText = convTitle,
            intent = openAppIntent(ctx, sessionId),
        )
        ctx.getSystemService(NotificationManager::class.java).notify(sessionId.hashCode(), n)
    }

    /** 工作（收件箱）提醒：同一任务叠行展示最近动态，同任务再来新消息依然强提醒。 */
    fun work(ctx: Context, item: InboxItem, avatarBitmap: Bitmap? = null) {
        ensure(ctx)
        val actor = WorkText.actorName(item.actorType, item.actorId).ifBlank { "工作同事" }
        val issueTitle = listOf(item.issueIdentifier, item.title).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "工作动态" }
        val text = if (item.body.isNotBlank() && item.type in setOf("new_comment", "mentioned")) {
            cleanSummary(item.body, false, 0)
        } else {
            WorkText.inboxVerb(item) + (item.body.takeIf { it.isNotBlank() }?.let { "：" + cleanSummary(it, false, 0) } ?: "")
        }
        val key = item.issueId.ifEmpty { item.id }
        val lines = appendHistory("i:$key", actor, "actor:${item.actorType}:${item.actorId}", text, avatarBitmap)
        val n = buildMessagingNotification(
            ctx = ctx,
            lines = lines,
            fallbackTitle = issueTitle,
            conversationTitle = issueTitle,
            subText = "工作",
            intent = if (item.issueId.isNotEmpty()) openIssueIntent(ctx, item.issueId) else openAppIntent(ctx),
        )
        ctx.getSystemService(NotificationManager::class.java).notify(("issue:$key").hashCode(), n)
    }

    /** 在体检抽屉发送一条测试强提醒，用来实地验证横幅、响铃与震动是否畅通。 */
    fun sendTestAlert(ctx: Context): Boolean {
        ensure(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        val now = System.currentTimeMillis()
        val line = MsgLine(
            senderName = "Multica 通知体检",
            senderKey = "test_check",
            text = "收到这条横幅并伴有响铃或震动，说明强提醒通道已通畅",
            timeMs = now,
            avatar = null,
        )
        val n = buildMessagingNotification(
            ctx = ctx,
            lines = listOf(line),
            fallbackTitle = "Multica 通知体检",
            conversationTitle = null,
            subText = "强提醒测试",
            intent = openAppIntent(ctx),
        )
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
}
