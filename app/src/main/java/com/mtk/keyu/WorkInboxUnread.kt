package com.mtk.keyu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 工作页次行三态过滤模式（方案 B）：
 * - UNREAD：纯收件箱清零队列（未读通知直达具体单/子单，含可折叠已延后提醒）
 * - RELEVANT：与我相关 5 维归属总单视图
 * - ALL：全部工作（按真实负责人折叠分组，全部 ⊇ 与我相关）
 */
enum class WorkFilterMode(val prefKey: String) {
    UNREAD("unread"),
    RELEVANT("relevant"),
    ALL("all");

    companion object {
        fun fromPrefs(prefs: android.content.SharedPreferences): WorkFilterMode {
            val raw = prefs.getString("work_filter_mode", null)
            if (raw != null) {
                entries.firstOrNull { it.prefKey == raw }?.let { return it }
            }
            return if (prefs.getBoolean("work_relevant_only", true)) RELEVANT else ALL
        }
    }
}

/**
 * 收件箱「未读」队列条目：
 * 按具体目标任务（不向上折叠到主总单）直出最新触发事件，点击 1 步直达子单现场。
 */
data class UnreadInboxEntry(
    val key: String,
    val issueId: String,
    val identifier: String,
    val title: String,
    val rootIssueId: String,
    val rootTitle: String,
    val latest: InboxItem,
    val items: List<InboxItem>,
    val actionRequired: Boolean,
    val urgent: Boolean,
    val reasonLabel: String,
)

private val UNREAD_ACTION_TYPES = setOf(
    "mentioned",
    "issue_assigned",
    "review_requested",
    "agent_blocked",
    "task_failed",
    "quick_create_failed",
    "doc_mentioned",
    "doc_comment",
    "new_comment",
    "reaction_added",
)

private val UNREAD_URGENT_TYPES = setOf(
    "agent_blocked",
    "task_failed",
    "quick_create_failed",
)

private fun unreadReasonLabel(item: InboxItem): String = when (item.type) {
    "mentioned" -> "提到了你"
    "issue_assigned" -> "派给了你"
    "review_requested" -> "请你验收"
    "agent_blocked" -> "需你处理"
    "task_failed", "quick_create_failed" -> "执行失败"
    "doc_mentioned" -> "文档提及"
    "doc_comment" -> "文档评论"
    "new_comment" -> "新评论"
    "reaction_added" -> {
        val emoji = runCatching { JSONObject(item.details).optString("emoji") }.getOrDefault("")
        if (emoji.isNotEmpty()) "回应 $emoji" else "回应了你"
    }
    "agent_completed", "task_completed", "quick_create_done" -> "已完成"
    "status_changed" -> "状态更新"
    "assignee_changed" -> "换负责人"
    "priority_changed" -> "优先级变"
    "start_date_changed", "due_date_changed" -> "日期调整"
    "issue_created" -> "新建任务"
    "unassigned" -> "取消指派"
    else -> "新动态"
}

/**
 * 从同一份工作收件箱主数据抽取「未读」收件箱队列：
 * - 严格剔除合成占位条与已静音条目；
 * - 保留具体目标子单（不向上被总单吞掉），同单多条未读按最新一条代表并携带全部未读 ID；
 * - 组内按最新时间倒序，便于逐条清零。
 */
internal fun buildUnreadEntries(
    items: List<InboxItem>,
    muted: Set<String> = AppState.mutedIssues.value,
): List<UnreadInboxEntry> {
    val realUnread = items.filter { !it.read && !it.archived && !it.isSynthShare() && !it.isSynthWorkspace() }
    if (realUnread.isEmpty()) return emptyList()

    return realUnread
        .groupBy { item -> item.issueId.ifEmpty { item.id } }
        .mapNotNull { (key, groupItems) ->
            val sorted = groupItems.sortedByDescending { it.createdAt }
            val latest = sorted.first()
            val issueId = latest.issueId
            val rootId = if (issueId.isNotEmpty()) WorkCache.resolveRootIssueId(issueId) else ""
            if (key in muted || (rootId.isNotEmpty() && rootId in muted)) return@mapNotNull null

            val issueRef = issueId.takeIf { it.isNotEmpty() }?.let { WorkCache.topologyRefs[it] }
            val rootRef = rootId.takeIf { it.isNotEmpty() && it != issueId }?.let { WorkCache.topologyRefs[it] }

            val ident = issueRef?.identifier?.takeIf { it.isNotBlank() }
                ?: sorted.firstNotNullOfOrNull { it.issueIdentifier.takeIf { s -> s.isNotBlank() } }
                ?: ""
            val title = issueRef?.title?.takeIf { it.isNotBlank() }
                ?: sorted.firstNotNullOfOrNull { it.title.takeIf { s -> s.isNotBlank() } }
                ?: "（无标题）"
            val rootTitle = rootRef?.title?.takeIf { it.isNotBlank() && it != title }.orEmpty()

            // 若同单同时存在紧急/需处理与普通状态更新，以最需要关注的那条作为触发原因标签
            val primaryItem = sorted.firstOrNull { it.type in UNREAD_URGENT_TYPES }
                ?: sorted.firstOrNull { it.type in UNREAD_ACTION_TYPES }
                ?: latest
            val urgent = sorted.any { it.type in UNREAD_URGENT_TYPES }
            val actionRequired = urgent || sorted.any { it.type in UNREAD_ACTION_TYPES }

            UnreadInboxEntry(
                key = key,
                issueId = issueId,
                identifier = ident,
                title = title,
                rootIssueId = rootId,
                rootTitle = rootTitle,
                latest = primaryItem,
                items = sorted,
                actionRequired = actionRequired,
                urgent = urgent,
                reasonLabel = unreadReasonLabel(primaryItem),
            )
        }
        .sortedByDescending { it.items.first().createdAt }
}

/**
 * 工作页次行三段弹簧胶囊（未读 / 与我相关 / 全部）：
 * 与 SpringDualPill 同源材质（冷雾灰轨 `#F2F3F7` + 纯白浮动弹簧滑块 + 轻机械触觉）。
 */
@Composable
internal fun WorkFilterTriPill(
    selected: WorkFilterMode,
    unreadCount: Int,
    onSelect: (WorkFilterMode) -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 17.dp,
    pad: Dp = 2.5.dp,
) {
    val view = LocalView.current
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val selectedIndex = when (selected) {
        WorkFilterMode.UNREAD -> 0f
        WorkFilterMode.RELEVANT -> 1f
        WorkFilterMode.ALL -> 2f
    }
    val animIndex by animateFloatAsState(
        targetValue = selectedIndex,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 480f),
        label = "workTriFilter"
    )
    val innerCorner = (cornerRadius - pad).coerceAtLeast(10.dp)
    val trackShape = RoundedCornerShape(cornerRadius)

    SubcomposeLayout(
        modifier
            .clip(trackShape)
            .background(Color(0xFFF2F3F7))
            .padding(pad)
    ) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val p0 = subcompose("seg0") {
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (selected != WorkFilterMode.UNREAD) {
                            view.tickHaptic()
                            onSelect(WorkFilterMode.UNREAD)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 5.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "未读",
                    fontSize = 12.5.sp,
                    fontWeight = if (selected == WorkFilterMode.UNREAD) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected == WorkFilterMode.UNREAD) Brand.Ink else Brand.Muted,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(platformStyle = noFontPad),
                )
                if (unreadCount > 0) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (unreadCount > 99) "99+" else "$unreadCount",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Navy,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum"),
                    )
                }
            }
        }.first().measure(loose)

        val p1 = subcompose("seg1") {
            Text(
                "与我相关",
                fontSize = 12.5.sp,
                fontWeight = if (selected == WorkFilterMode.RELEVANT) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected == WorkFilterMode.RELEVANT) Brand.Ink else Brand.Muted,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(platformStyle = noFontPad),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (selected != WorkFilterMode.RELEVANT) {
                            view.tickHaptic()
                            onSelect(WorkFilterMode.RELEVANT)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 5.5.dp)
            )
        }.first().measure(loose)

        val p2 = subcompose("seg2") {
            Text(
                "全部",
                fontSize = 12.5.sp,
                fontWeight = if (selected == WorkFilterMode.ALL) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected == WorkFilterMode.ALL) Brand.Ink else Brand.Muted,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(platformStyle = noFontPad),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (selected != WorkFilterMode.ALL) {
                            view.tickHaptic()
                            onSelect(WorkFilterMode.ALL)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 5.5.dp)
            )
        }.first().measure(loose)

        val widths = intArrayOf(p0.width, p1.width, p2.width)
        val xs = intArrayOf(0, p0.width, p0.width + p1.width)
        val h = maxOf(p0.height, p1.height, p2.height)
        val totalW = p0.width + p1.width + p2.width

        val clamped = animIndex.coerceIn(0f, 2f)
        val lo = clamped.toInt().coerceIn(0, 1)
        val frac = (clamped - lo).coerceIn(0f, 1f)
        val thumbX = (xs[lo] + (xs[lo + 1] - xs[lo]) * frac).roundToInt()
        val thumbW = (widths[lo] + (widths[lo + 1] - widths[lo]) * frac).roundToInt().coerceAtLeast(1)

        val thumb = subcompose("thumb") {
            Box(
                Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = 1.5.dp,
                        shape = RoundedCornerShape(innerCorner),
                        ambientColor = Color(0x14000000),
                        spotColor = Color(0x22000000)
                    )
                    .clip(RoundedCornerShape(innerCorner))
                    .background(Color.White)
            )
        }.first().measure(Constraints.fixed(thumbW, h))

        layout(totalW, h) {
            thumb.placeRelative(thumbX, 0)
            p0.placeRelative(xs[0], (h - p0.height) / 2)
            p1.placeRelative(xs[1], (h - p1.height) / 2)
            p2.placeRelative(xs[2], (h - p2.height) / 2)
        }
    }
}

/**
 * 未读行左滑轻量分诊容器：
 * - 向右滑完全不消费，确保外层 HorizontalPager 1:1 跟手切回「聊天」；
 * - 向左轻滑露出「已读 / 稍后」实色操作块；继续深滑越过阈值松手直接快捷标为已读。
 */
@Composable
internal fun SwipeUnreadTriageRow(
    canSnooze: Boolean,
    onMarkRead: () -> Unit,
    onSnooze: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val revealWidthDp = if (canSnooze) 136.dp else 74.dp
    val revealPx = with(density) { revealWidthDp.toPx() }
    val quickReadPx = with(density) { (if (canSnooze) 186.dp else 112.dp).toPx() }
    val snapThresholdPx = with(density) { 44.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxWidth()) {
        if (offsetX.value < -1f) {
            val isQuickCommit = offsetX.value <= -quickReadPx
            Row(
                Modifier
                    .matchParentSize()
                    .background(Brand.LavenderSoft),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isQuickCommit) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .padding(end = 22.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            "松手已读",
                            color = Brand.Navy,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    if (canSnooze) {
                        Box(
                            Modifier
                                .width(64.dp)
                                .fillMaxHeight()
                                .background(Color(0xFFE9ECF4))
                                .clickable {
                                    view.tickHaptic()
                                    scope.launch { offsetX.animateTo(0f, tween(150)) }
                                    onSnooze()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("稍后", color = Brand.InkSoft, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Box(
                        Modifier
                            .width(72.dp)
                            .fillMaxHeight()
                            .background(Brand.LavenderSoft)
                            .clickable {
                                view.tickHaptic()
                                scope.launch { offsetX.animateTo(0f, tween(140)) }
                                onMarkRead()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("已读", color = Brand.Navy, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(canSnooze) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalDx = 0f
                        var totalDy = 0f
                        var dragging = false
                        var abandoned = false
                        val startOffset = offsetX.value
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                if (dragging) {
                                    val cur = offsetX.value
                                    scope.launch {
                                        when {
                                            cur <= -quickReadPx -> {
                                                view.tickHaptic()
                                                offsetX.animateTo(-quickReadPx * 1.25f, tween(140))
                                                onMarkRead()
                                            }
                                            cur <= -snapThresholdPx -> {
                                                offsetX.animateTo(-revealPx, spring(dampingRatio = 0.85f, stiffness = 520f))
                                            }
                                            else -> {
                                                offsetX.animateTo(0f, tween(160))
                                            }
                                        }
                                    }
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (!dragging && !abandoned) {
                                totalDx += delta.x
                                totalDy += delta.y
                                if (abs(totalDy) > slop && abs(totalDy) > abs(totalDx)) {
                                    abandoned = true
                                } else if (totalDx > slop && startOffset >= -1f) {
                                    // 向右滑完全交给外层 HorizontalPager 切回聊天
                                    abandoned = true
                                } else if (abs(totalDx) > slop && abs(totalDx) > abs(totalDy) * 1.2f) {
                                    dragging = true
                                }
                            }
                            if (dragging) {
                                change.consume()
                                val next = (offsetX.value + delta.x).coerceIn(-quickReadPx * 1.15f, 0f)
                                scope.launch { offsetX.snapTo(next) }
                            }
                        }
                    }
                }
        ) {
            content()
        }
    }
}

/**
 * 收件箱「未读」纯白通栏行：
 * 强调「谁 + 触发原因 + 一句摘要 + 具体单号/标题」，保持冷雾冰瓷克制高对比。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun UnreadInboxRow(
    entry: UnreadInboxEntry,
    onLongPress: () -> Unit,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val item = entry.latest
    val previewVer = WorkCache.previewVersion.intValue
    val liveComment = remember(entry.issueId, previewVer) {
        entry.issueId.takeIf { it.isNotEmpty() }?.let { WorkCache.latestCommentPreview[it]?.second }
    }
    val actorName = WorkText.actorName(item.actorType, item.actorId)
    val avatarUrl = WorkText.actorAvatar(item.actorType, item.actorId)
    val bodyText = remember(item.body, liveComment?.content, item.type, item.actorType, liveComment?.actorType) {
        val rawItemBody = if (item.actorType == "agent") cleanAssistantReplyText(item.body) else item.body
        val cleaned = Notify.cleanSummary(rawItemBody, false, 0)
        when {
            cleaned.isNotBlank() -> cleaned
            liveComment != null && liveComment.content.isNotBlank() -> {
                val rawLive = if (liveComment.actorType == "agent") {
                    cleanAssistantReplyText(liveComment.content, WorkCache.getCommentPreToolNarrations(liveComment.id))
                } else liveComment.content
                Notify.cleanSummary(rawLive, false, 0)
            }
            else -> "${WorkText.inboxVerb(item)} · ${entry.title}"
        }
    }
    val extraUnreadCount = (entry.items.size - 1).coerceAtLeast(0)

    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress()
                }
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(Modifier.padding(top = 2.dp)) {
                ActorAvatar(
                    actorType = item.actorType,
                    actorId = item.actorId,
                    name = actorName,
                    avatarUrl = avatarUrl,
                    size = 34.dp
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 1.dp, y = (-1).dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(1.2.dp)
                        .clip(CircleShape)
                        .background(if (entry.urgent) Brand.Danger else Brand.Navy)
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                // 第一行：触发原因微标 + 发言人 + 右侧时间
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (entry.urgent) Color(0xFFFCECEB) else Color(0xFFE8EEFD))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            entry.reasonLabel,
                            fontSize = 10.5.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (entry.urgent) Brand.Danger else Brand.Navy,
                            maxLines = 1,
                            softWrap = false,
                            style = TextStyle(platformStyle = noFontPad)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            actorName,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = noFontPad),
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (extraUnreadCount > 0) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "+$extraUnreadCount",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Muted,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        timeLabel(entry.items.first().createdAt),
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Navy,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
                    )
                }

                Spacer(Modifier.height(5.dp))

                // 第二行：核心摘要（最多 2 行）
                Text(
                    bodyText,
                    fontSize = 14.sp,
                    lineHeight = 19.5.sp,
                    fontWeight = FontWeight.Normal,
                    color = Brand.InkSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = noFontPad)
                )

                Spacer(Modifier.height(6.dp))

                // 第三行：具体单号 + 任务标题（子单附带轻主线提示）
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (entry.identifier.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Brand.LavenderSoft)
                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                entry.identifier,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Navy,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = noFontPad)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    val sourceTitle = if (entry.rootTitle.isNotEmpty()) {
                        "${entry.title} · ${entry.rootTitle}"
                    } else {
                        entry.title
                    }
                    Text(
                        sourceTitle,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(platformStyle = noFontPad),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 61.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = Brand.Hairline
        )
    }
}

@Composable
internal fun UnreadSectionHeader(
    title: String,
    count: Int,
    trailingLabel: String? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFFFAFBFD))
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "$title · $count",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Brand.Muted,
            style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f)
        )
        if (trailingLabel != null && onTrailingClick != null) {
            Text(
                trailingLabel,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Navy,
                style = TextStyle(platformStyle = noFontPad),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onTrailingClick)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
internal fun SnoozedSectionHeader(
    count: Int,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val chevRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "snoozedChevron"
    )
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (expanded) Color(0xFFFAFBFD) else Color.White)
            .clickable(onClick = onClick)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcons.Clock(Brand.Muted, 15.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                "已延后 · $count",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.InkSoft,
                style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f)
            )
            Box(Modifier.rotate(chevRot)) {
                AppIcons.ChevronRight(Brand.Subtle, 15.dp)
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = Brand.Hairline)
    }
}

@Composable
internal fun SnoozedInboxRow(
    item: SnoozedInboxItem,
    onOpen: () -> Unit,
    onUnsnooze: () -> Unit,
) {
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val wakeLabel = remember(item.snoozedUntil) { formatSnoozeUntilLabel(item.snoozedUntil) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White)
            .clickable(onClick = onOpen)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.issueIdentifier.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Brand.LavenderSoft)
                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                item.issueIdentifier,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Navy,
                                style = TextStyle(platformStyle = noFontPad)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        item.issueTitle.ifEmpty { "（无标题）" },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(platformStyle = noFontPad),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Spacer(Modifier.height(4.dp))
                val sub = buildString {
                    append(wakeLabel)
                    if (item.updates > 0) append(" · 期间 +${item.updates} 条新动态")
                }
                Text(
                    sub,
                    fontSize = 11.5.sp,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brand.LavenderSoft)
                    .border(0.6.dp, Color(0xFFDDE3F2), RoundedCornerShape(10.dp))
                    .clickable(onClick = onUnsnooze)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    "恢复",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    style = TextStyle(platformStyle = noFontPad)
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            thickness = 0.5.dp,
            color = Brand.Hairline
        )
    }
}

@Composable
internal fun UnreadZeroEmptyState(
    hasSnoozed: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = if (hasSnoozed) 40.dp else 88.dp)
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Color(0xFFE8EEFD)),
            contentAlignment = Alignment.Center
        ) {
            AppIcons.CheckCircle(Brand.Navy, 22.dp)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "未读已清零",
            fontSize = 15.sp,
            color = Brand.Ink,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "有新的 @你、派单或任务动态时会在这里集中待办",
            fontSize = 12.sp,
            color = Brand.Subtle,
            textAlign = TextAlign.Center
        )
    }
}

private data class SnoozePreset(
    val label: String,
    val detail: String,
    val untilIso: String,
)

private fun buildSnoozePresets(): List<SnoozePreset> {
    val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val hmFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    val mdHmFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
    val now = Calendar.getInstance()
    val out = mutableListOf<SnoozePreset>()

    // 1. 3 小时后
    val plus3h = (now.clone() as Calendar).apply { add(Calendar.HOUR_OF_DAY, 3) }
    out += SnoozePreset("3 小时后", "今天 ${hmFmt.format(plus3h.time)}", isoFmt.format(plus3h.time))

    // 2. 今晚 20:00（仅在 18:30 之前显示）
    val curHour = now.get(Calendar.HOUR_OF_DAY)
    val curMin = now.get(Calendar.MINUTE)
    if (curHour < 18 || (curHour == 18 && curMin < 30)) {
        val tonight = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        out += SnoozePreset("今晚", "今天 20:00", isoFmt.format(tonight.time))
    }

    // 3. 明早 09:00
    val tomorrow = (now.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 9)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    out += SnoozePreset("明早", "明天 09:00", isoFmt.format(tomorrow.time))

    // 4. 下周一 09:00
    val nextMon = (now.clone() as Calendar).apply {
        val dow = get(Calendar.DAY_OF_WEEK)
        val delta = ((Calendar.MONDAY - dow + 7) % 7).let { if (it == 0) 7 else it }
        add(Calendar.DAY_OF_YEAR, delta)
        set(Calendar.HOUR_OF_DAY, 9)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    out += SnoozePreset("下周一", mdHmFmt.format(nextMon.time), isoFmt.format(nextMon.time))

    return out
}

internal fun formatSnoozeUntilLabel(iso: String): String {
    if (iso.isBlank()) return "稍后提醒"
    val date = parseIsoDateCompat(iso) ?: return "稍后提醒"
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { time = date }
    val hm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    return when {
        target.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            target.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) -> "今天 $hm 回到未读"
        target.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            target.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) + 1 -> "明天 $hm 回到未读"
        else -> "${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(date)} 回到未读"
    }
}

private fun parseIsoDateCompat(iso: String): Date? {
    val clean = iso.trim()
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    )
    for (p in patterns) {
        runCatching {
            val fmt = SimpleDateFormat(p, Locale.US)
            if (p.endsWith("'Z'")) fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.parse(clean)
        }
    }
    return null
}

/** 56% 贴底实色抽屉：选择延后提醒时间（Snooze）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SnoozePickerSheet(
    title: String,
    onSelect: (label: String, untilIso: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val presets = remember { buildSnoozePresets() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
        maxHeightFraction = 0.56f,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp)
        ) {
            SheetHeaderBar(
                title = "稍后提醒",
                subtitle = title.ifEmpty { "到点自动回到未读；期间被 @ 或阻塞会提前弹回" },
                onClose = onDismiss
            )
            Spacer(Modifier.height(14.dp))
            presets.forEachIndexed { idx, p ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(Brand.CanvasWork)
                        .border(0.6.dp, Brand.Border, RoundedCornerShape(13.dp))
                        .clickable { onSelect(p.label, p.untilIso) }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        p.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Ink,
                        style = TextStyle(platformStyle = noFontPad),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        p.detail,
                        fontSize = 13.sp,
                        color = Brand.Muted,
                        style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
                    )
                }
                if (idx < presets.lastIndex) Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** 未读条目长按底部操作卡：标为已读 / 稍后提醒 / 免打扰 / 归档。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnreadItemActionSheet(
    title: String,
    muted: Boolean,
    canSnooze: Boolean,
    onMarkRead: () -> Unit,
    onSnooze: () -> Unit,
    onToggleMute: () -> Unit,
    onArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        ActionSheetBody(title = title, heading = "未读处理", onClose = onDismiss) {
            ActionRow("标为已读", onClick = onMarkRead) { AppIcons.CheckCircle(it, ROW_ICON) }
            if (canSnooze) {
                ActionRow("稍后提醒", onClick = onSnooze) { AppIcons.Clock(it, ROW_ICON) }
            }
            ActionRow(if (muted) "取消免打扰" else "消息免打扰", onClick = onToggleMute) {
                if (muted) AppIcons.Bell(it, ROW_ICON) else AppIcons.BellOff(it, ROW_ICON)
            }
            ActionRow("归档", danger = true, onClick = onArchive) { AppIcons.ArchiveBox(it, ROW_ICON) }
        }
    }
}
