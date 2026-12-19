package com.mtk.keyu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class PendingDecisionItem(
    val sessionId: String,
    val agentId: String,
    val agentName: String,
    val agentAvatarUrl: String,
    val sessionTitle: String,
    val summaryText: String,
    val updatedAt: String,
    val decision: DigestDecision,
    val totalQuestionsInMsg: Int,
)

private fun extractDecisionSummary(digest: ReplyDigest, fallbackClean: String): String {
    val blocks = (digest.leadInlineBlocks + digest.previewBlocks)
    val raw = blocks.firstNotNullOfOrNull { b ->
        when (b) {
            is MdBlock.Paragraph -> b.text
            is MdBlock.Quote -> b.lines.joinToString(" ")
            is MdBlock.ListItem -> b.text
            is MdBlock.Heading -> b.text
            else -> null
        }
    } ?: fallbackClean.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    val plain = raw
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
        .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^#{1,6}\\s+"), "")
        .replace(Regex("[*_~`>]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (plain.length > 96) plain.take(96) + "…" else plain
}

/**
 * 扫描最近活跃的非运行中聊天会话，提取最新一条来自智能体且包含待决策项的会话（按列表新到旧顺序）。
 * 纯本地内存 + SQLite 扫描，零额外网络请求。
 */
internal fun collectPendingChatDecisions(
    scopeKey: String,
    sessions: List<Session>,
    runningSessionIds: Set<String>,
): List<PendingDecisionItem> {
    if (scopeKey.isBlank() || sessions.isEmpty()) return emptyList()
    val out = mutableListOf<PendingDecisionItem>()
    for (s in sessions.take(20)) {
        if (s.id in runningSessionIds) continue
        val msgs = AppState.getHotMessages(scopeKey, s.id)?.takeIf { it.isNotEmpty() }
            ?: LocalStore.loadChatMessages(scopeKey, s.id, limit = 4)
        val latestReal = msgs.lastOrNull { !it.isWakeupRow } ?: continue
        if (latestReal.role != "assistant" || latestReal.failed) continue
        val narrations = latestReal.taskId?.let {
            AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it)
        }
        val clean = cleanAssistantReplyText(latestReal.content, narrations)
        if (clean.isBlank()) continue
        val digest = buildReplyDigest(clean, alreadyCleaned = true) ?: continue
        val firstDecision = digest.decisions.firstOrNull() ?: continue
        if (firstDecision.options.isEmpty()) continue
        val agentObj = AppState.agent(s.agentId)
        out.add(
            PendingDecisionItem(
                sessionId = s.id,
                agentId = s.agentId,
                agentName = agentObj?.name?.takeIf { it.isNotBlank() } ?: "智能体",
                agentAvatarUrl = agentObj?.avatarUrl.orEmpty(),
                sessionTitle = stripMentionProtocolForDisplay(s.title).ifEmpty { "新对话" },
                summaryText = extractDecisionSummary(digest, clean),
                updatedAt = s.updatedAt,
                decision = firstDecision,
                totalQuestionsInMsg = digest.decisions.size,
            )
        )
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DecisionDeckSheet(
    api: Api,
    items: List<PendingDecisionItem>,
    onOpenSession: (sessionId: String, agentId: String) -> Unit,
    onSent: (sessionId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var currentIndex by remember(items) { mutableIntStateOf(0) }
    var sendingKey by remember(currentIndex, items) { mutableStateOf<String?>(null) }
    var errorText by remember(currentIndex, items) { mutableStateOf<String?>(null) }
    var destructiveWarnKey by remember(currentIndex, items) { mutableStateOf<String?>(null) }
    var sentCount by remember(items) { mutableIntStateOf(0) }
    var skippedCount by remember(items) { mutableIntStateOf(0) }

    val total = items.size
    val activeItem = items.getOrNull(currentIndex)
    val sending = sendingKey != null

    LiquidGlassModalSheet(
        onDismissRequest = { if (!sending) onDismiss() },
        containerColor = Color.White,
        maxHeightFraction = 0.72f,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 顶部标题行：待拍板 + 等宽进度胶囊
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "待拍板",
                    style = BrandType.SheetTitle,
                    color = Brand.Ink,
                )
                if (activeItem != null && total > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Brand.LavenderSoft)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${(currentIndex + 1).coerceAtMost(total)} / $total",
                            style = BrandType.CaptionNum.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Brand.Navy,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { if (!sending) onDismiss() },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "关闭",
                        tint = Brand.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            HorizontalDivider(color = Brand.Border, thickness = 0.6.dp)

            AnimatedContent(
                targetState = activeItem,
                transitionSpec = {
                    val enter = slideInHorizontally(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        initialOffsetX = { fullWidth -> fullWidth / 5 }
                    ) + fadeIn(tween(180))
                    val exit = slideOutHorizontally(
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        targetOffsetX = { fullWidth -> -fullWidth / 5 }
                    ) + fadeOut(tween(150))
                    enter togetherWith exit
                },
                label = "decision-deck-card",
            ) { item ->
                if (item == null) {
                    // 全部处理完成态
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Brand.LavenderSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(22.dp)) {
                                val w = size.width
                                val h = size.height
                                drawLine(
                                    color = Brand.Navy,
                                    start = Offset(w * 0.2f, h * 0.52f),
                                    end = Offset(w * 0.42f, h * 0.74f),
                                    strokeWidth = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    color = Brand.Navy,
                                    start = Offset(w * 0.42f, h * 0.74f),
                                    end = Offset(w * 0.82f, h * 0.30f),
                                    strokeWidth = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "全部待拍板已处理",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                        )
                        Spacer(Modifier.height(6.dp))
                        val detail = buildString {
                            if (sentCount > 0) append("已发出 $sentCount 项")
                            if (skippedCount > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("跳过 $skippedCount 项")
                            }
                            if (isEmpty()) append("暂无需要处理的拍板项")
                        }
                        Text(
                            text = detail,
                            style = BrandType.CaptionNum.copy(fontSize = 13.sp),
                            color = Brand.Muted,
                        )
                        Spacer(Modifier.height(22.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brand.Navy)
                                .clickable {
                                    view.tickHaptic()
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "完成",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 14.dp)
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            // Agent 身份行 + 进对话入口
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(
                                    name = item.agentName,
                                    avatarUrl = item.agentAvatarUrl,
                                    size = 30.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = item.agentName,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Brand.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.sessionTitle,
                                        fontSize = 11.5.sp,
                                        color = Brand.Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "进对话 ›",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Brand.Navy,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = !sending) {
                                            view.tickHaptic()
                                            onOpenSession(item.sessionId, item.agentId)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }

                            if (item.summaryText.isNotBlank()) {
                                Spacer(Modifier.height(12.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFF6F7FB))
                                        .border(0.6.dp, Color(0xFFE7EAF3), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = item.summaryText,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                        color = Brand.Muted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = item.decision.question,
                                fontSize = 15.sp,
                                lineHeight = 21.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Ink,
                            )
                            if (item.totalQuestionsInMsg > 1) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "该条回复共 ${item.totalQuestionsInMsg} 题，这里先拍板第 1 题",
                                    fontSize = 11.5.sp,
                                    color = Brand.Muted,
                                )
                            }

                            Spacer(Modifier.height(12.dp))
                            val questionDestructive = Notify.isDestructiveDecisionText(item.decision.question)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                item.decision.options.forEachIndexed { idx, opt ->
                                    val optId = "${idx}_${opt.key}_${opt.label}"
                                    val isSendingThis = sendingKey == optId
                                    val isRec = opt.recommended
                                    val optDestructive = questionDestructive ||
                                        Notify.isDestructiveDecisionText(opt.label) ||
                                        Notify.isDestructiveDecisionText(opt.replyText)
                                    val bgColor = when {
                                        isSendingThis -> Color(0xFFEAEFFA)
                                        isRec -> Color(0xFFF2F5FF)
                                        else -> Color.White
                                    }
                                    val borderColor = when {
                                        isRec -> Brand.Navy
                                        else -> Brand.BorderStrong
                                    }
                                    val borderWidth = if (isRec) 1.2.dp else 0.85.dp
                                    val detailText = opt.detail.trim().takeIf { it.isNotEmpty() && it != opt.label.trim() }

                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(bgColor)
                                            .border(borderWidth, borderColor, RoundedCornerShape(14.dp))
                                            .clickable(enabled = !sending) {
                                                view.tickHaptic()
                                                if (optDestructive) {
                                                    destructiveWarnKey = optId
                                                    errorText = null
                                                    return@clickable
                                                }
                                                val reply = opt.replyText.trim().ifEmpty { opt.label.trim() }
                                                if (reply.isEmpty()) return@clickable
                                                errorText = null
                                                destructiveWarnKey = null
                                                sendingKey = optId
                                                scope.launch {
                                                    val res = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            api.send(item.sessionId, reply, emptyList())
                                                            api.markRead(item.sessionId)
                                                        }
                                                    }
                                                    sendingKey = null
                                                    if (res.isSuccess) {
                                                        AppState.markSessionReadLocally(item.sessionId)
                                                        AppState.notifyChatSessionUpdated(item.sessionId)
                                                        onSent(item.sessionId)
                                                        sentCount += 1
                                                        currentIndex += 1
                                                    } else {
                                                        errorText = "发送失败，请稍后重试或进对话处理"
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = opt.label.ifBlank { opt.key },
                                                fontSize = 14.sp,
                                                lineHeight = 19.5.sp,
                                                fontWeight = if (isRec) FontWeight.SemiBold else FontWeight.Medium,
                                                color = Brand.Ink,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (isSendingThis) {
                                                Spacer(Modifier.width(8.dp))
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = Brand.Navy,
                                                )
                                            } else if (isRec) {
                                                Spacer(Modifier.width(8.dp))
                                                Box(
                                                    Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(Color(0xFFE1E8FC))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "推荐",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Brand.Navy,
                                                    )
                                                }
                                            }
                                        }
                                        if (detailText != null) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = detailText,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp,
                                                color = Brand.Muted,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (destructiveWarnKey == optId) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = "涉及高风险操作，请点右上角「进对话」确认后再发",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Brand.WarningText,
                                            )
                                        }
                                    }
                                }
                            }

                            if (!errorText.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Brand.DangerSoft)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = errorText.orEmpty(),
                                        fontSize = 12.sp,
                                        color = Brand.DangerText,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "跳过这项",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !sending) {
                                        view.tickHaptic()
                                        errorText = null
                                        destructiveWarnKey = null
                                        skippedCount += 1
                                        currentIndex += 1
                                    }
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            if (sentCount > 0) {
                                Text(
                                    text = "已发出 $sentCount 项",
                                    style = BrandType.CaptionNum.copy(fontSize = 12.sp),
                                    color = Brand.Muted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
