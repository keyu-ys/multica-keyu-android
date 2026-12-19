package com.mtk.keyu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 通知栏「按推荐继续」直拍板广播接收器：
 * 用户在系统通知栏直接点击推荐项按钮后，后台静默发出回复并原地更新通知确认态，无需拉起 App。
 */
class QuickDecisionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_APPROVE_RECOMMENDED) return
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty().trim()
        val agentId = intent.getStringExtra(EXTRA_AGENT_ID).orEmpty().trim()
        val agentName = intent.getStringExtra(EXTRA_AGENT_NAME).orEmpty().trim().ifEmpty { "智能体" }
        val replyText = intent.getStringExtra(EXTRA_REPLY_TEXT).orEmpty().trim()
        val optionLabel = intent.getStringExtra(EXTRA_OPTION_LABEL).orEmpty().trim()
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, sessionId.hashCode())
        if (sessionId.isEmpty() || replyText.isEmpty()) return

        val appCtx = context.applicationContext
        val displayLabel = optionLabel.ifEmpty { replyText }.take(36)
        Notify.updateQuickDecisionStatus(
            ctx = appCtx,
            notifId = notifId,
            sessionId = sessionId,
            agentId = agentId,
            agentName = agentName,
            statusText = "正在发送：$displayLabel",
            autoTimeoutMs = 0L,
        )

        val pending = goAsync()
        Thread({
            try {
                val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
                val api = Api(prefs)
                if (api.token.isBlank()) {
                    Notify.updateQuickDecisionStatus(
                        ctx = appCtx,
                        notifId = notifId,
                        sessionId = sessionId,
                        agentId = agentId,
                        agentName = agentName,
                        statusText = "登录已过期，点开会话重新登录后发送",
                        autoTimeoutMs = 0L,
                    )
                    return@Thread
                }
                val result = runCatching {
                    api.send(sessionId, replyText, emptyList())
                    api.markRead(sessionId)
                }
                if (result.isSuccess) {
                    AppState.markSessionReadLocally(sessionId)
                    AppState.notifyChatSessionUpdated(sessionId)
                    val doneLabel = optionLabel.ifEmpty { replyText }.take(40)
                    Notify.updateQuickDecisionStatus(
                        ctx = appCtx,
                        notifId = notifId,
                        sessionId = sessionId,
                        agentId = agentId,
                        agentName = agentName,
                        statusText = "已按推荐发送：$doneLabel",
                        autoTimeoutMs = 4_500L,
                    )
                    Notify.clearSessionHistory(sessionId)
                } else {
                    android.util.Log.w("MFLOAT", "QuickDecision send failed sid=$sessionId err=${result.exceptionOrNull()?.message}")
                    Notify.updateQuickDecisionStatus(
                        ctx = appCtx,
                        notifId = notifId,
                        sessionId = sessionId,
                        agentId = agentId,
                        agentName = agentName,
                        statusText = "发送失败，点开会话查看或重试",
                        autoTimeoutMs = 0L,
                    )
                }
            } finally {
                pending.finish()
            }
        }, "quick-decision").start()
    }

    companion object {
        const val ACTION_APPROVE_RECOMMENDED = "com.mtk.keyu.action.APPROVE_RECOMMENDED"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_AGENT_ID = "agent_id"
        const val EXTRA_AGENT_NAME = "agent_name"
        const val EXTRA_REPLY_TEXT = "reply_text"
        const val EXTRA_OPTION_LABEL = "option_label"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
