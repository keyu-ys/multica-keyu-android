package com.mtk.keyu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

enum class RadarTone { NORMAL, HUMAN, ARTIFACT, ERROR, MENTION }

/**
 * 章节节点（按发问人切分的一轮对话；若整个列表缺少发问人节点则自动回退为按消息节点）。
 */
data class RadarChapter(
    val id: String,
    val targetIndex: Int,
    val author: String,
    val avatarUrl: String? = null,
    val preview: String,
    val time: String,
    val replyCount: Int = 0,
    val tone: RadarTone = RadarTone.HUMAN,
    val badge: String = "",
    val isRound: Boolean = true,
)

/** 将 Markdown / 附件标记清洗成单行紧凑预览摘要，供目录抽屉与鱼眼雷达展示。 */
fun cleanRadarPreview(raw: String, attCount: Int = 0, hasImage: Boolean = false): String {
    val cleaned = raw
        .replace(Regex("!(?:file)?\\[[^\\]]*]\\([^)]*\\)"), "")
        .replace(Regex("```[\\s\\S]*?```"), " [代码] ")
        .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^#{1,6}\\s+"), "")
        .replace(Regex("[*_~`>]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (cleaned.isNotEmpty()) return cleaned.take(72)
    return when {
        hasImage && attCount > 1 -> "[图片等 $attCount 个附件]"
        hasImage -> "[图片]"
        attCount > 0 -> "[文件×$attCount]"
        else -> "（空消息）"
    }
}

/** 按「发问人（我）」将聊天记录切分为章节；主动发起 >= 2 轮（或无人类发起时 >= 4 条）即提供导航。 */
fun buildChatChapters(
    msgs: List<Msg>,
    agentName: String,
    agentAvatarUrl: String? = null,
    userName: String = "我",
    userAvatarUrl: String? = null,
): List<RadarChapter> {
    if (msgs.isEmpty()) return emptyList()
    val rounds = mutableListOf<RadarChapter>()
    var i = 0
    while (i < msgs.size) {
        val m = msgs[i]
        if (m.role == "user" && !m.isWakeupRow) {
            var replies = 0
            var hasErr = m.failed
            var hasArt = m.atts.isNotEmpty()
            var j = i + 1
            while (j < msgs.size && !(msgs[j].role == "user" && !msgs[j].isWakeupRow)) {
                if (msgs[j].role != "user") {
                    replies++
                    if (msgs[j].failed) hasErr = true
                    if (msgs[j].atts.isNotEmpty()) hasArt = true
                }
                j++
            }
            val tone = when {
                hasErr -> RadarTone.ERROR
                hasArt -> RadarTone.ARTIFACT
                else -> RadarTone.HUMAN
            }
            val badge = when {
                hasErr -> "失败"
                hasArt -> "产物"
                replies > 0 -> "${replies}回复"
                else -> ""
            }
            rounds.add(
                RadarChapter(
                    id = m.id,
                    targetIndex = i,
                    author = userName.ifEmpty { "我" },
                    avatarUrl = userAvatarUrl,
                    preview = cleanRadarPreview(m.content, m.atts.size, m.atts.any { it.isImage() }),
                    time = timeLabel(m.createdAt),
                    replyCount = replies,
                    tone = tone,
                    badge = badge,
                    isRound = true,
                )
            )
            i = j
        } else {
            i++
        }
    }
    if (rounds.size >= 2) return rounds
    val nonWakeupCount = msgs.count { !it.isWakeupRow }
    if (nonWakeupCount < 4) return emptyList()
    return msgs.mapIndexedNotNull { idx, m ->
        if (m.isWakeupRow) return@mapIndexedNotNull null
        val isUser = m.role == "user"
        val hasArt = m.atts.isNotEmpty()
        RadarChapter(
            id = m.id,
            targetIndex = idx,
            author = if (isUser) userName.ifEmpty { "我" } else agentName.ifEmpty { "智能体" },
            avatarUrl = if (isUser) userAvatarUrl else agentAvatarUrl,
            preview = cleanRadarPreview(m.content, m.atts.size, m.atts.any { it.isImage() }),
            time = timeLabel(m.createdAt),
            tone = when {
                m.failed -> RadarTone.ERROR
                hasArt -> RadarTone.ARTIFACT
                isUser -> RadarTone.HUMAN
                else -> RadarTone.NORMAL
            },
            badge = when {
                m.failed -> "失败"
                hasArt -> "产物"
                else -> ""
            },
            isRound = false,
        )
    }
}

/** 按「发问人（人类成员）」将任务时间线切分为章节；主动发起 >= 2 轮（或无人类发起时 >= 4 条）即提供导航。 */
fun buildWorkChapters(allEntries: List<TimelineEntry>, myId: String): List<RadarChapter> {
    val commentIndices = allEntries.mapIndexedNotNull { idx, e -> if (e.kind == "comment") idx else null }
    if (commentIndices.isEmpty()) return emptyList()

    val rounds = mutableListOf<RadarChapter>()
    var cPos = 0
    while (cPos < commentIndices.size) {
        val entryIdx = commentIndices[cPos]
        val e = allEntries[entryIdx]
        if (e.actorType == "member") {
            var replies = 0
            var hasArt = e.atts.isNotEmpty()
            var hasMentionMe = false
            var nextPos = cPos + 1
            while (nextPos < commentIndices.size) {
                val ne = allEntries[commentIndices[nextPos]]
                if (ne.actorType == "member") break
                replies++
                if (ne.atts.isNotEmpty()) hasArt = true
                if (myId.isNotEmpty() && ne.content.contains("mention://member/$myId")) hasMentionMe = true
                nextPos++
            }
            val authorName = WorkText.actorName(e.actorType, e.actorId, e.actorName)
            val authorAvatar = WorkText.actorAvatar(e.actorType, e.actorId, e.actorAvatar)
            val tone = when {
                hasMentionMe -> RadarTone.MENTION
                hasArt -> RadarTone.ARTIFACT
                else -> RadarTone.HUMAN
            }
            val badge = when {
                hasMentionMe -> "@我"
                hasArt -> "产物"
                replies > 0 -> "${replies}回复"
                else -> ""
            }
            rounds.add(
                RadarChapter(
                    id = e.id,
                    targetIndex = entryIdx,
                    author = authorName,
                    avatarUrl = authorAvatar,
                    preview = cleanRadarPreview(e.content, e.atts.size, e.atts.any { it.isImage() }),
                    time = timeLabel(e.createdAt),
                    replyCount = replies,
                    tone = tone,
                    badge = badge,
                    isRound = true,
                )
            )
            cPos = nextPos
        } else {
            cPos++
        }
    }
    if (rounds.size >= 2) return rounds
    if (commentIndices.size < 4) return emptyList()
    return commentIndices.map { entryIdx ->
        val e = allEntries[entryIdx]
        val isMember = e.actorType == "member"
        val hasArt = e.atts.isNotEmpty()
        val hasMentionMe = myId.isNotEmpty() && e.content.contains("mention://member/$myId")
        val authorName = WorkText.actorName(e.actorType, e.actorId, e.actorName)
        val authorAvatar = WorkText.actorAvatar(e.actorType, e.actorId, e.actorAvatar)
        RadarChapter(
            id = e.id,
            targetIndex = entryIdx,
            author = authorName,
            avatarUrl = authorAvatar,
            preview = cleanRadarPreview(e.content, e.atts.size, e.atts.any { it.isImage() }),
            time = timeLabel(e.createdAt),
            tone = when {
                hasMentionMe -> RadarTone.MENTION
                hasArt -> RadarTone.ARTIFACT
                isMember -> RadarTone.HUMAN
                else -> RadarTone.NORMAL
            },
            badge = when {
                hasMentionMe -> "@我"
                hasArt -> "产物"
                else -> ""
            },
            isRound = false,
        )
    }
}

/** 素纸微霜单色阶语义点：取消红/绿/橘/亮蓝彩虹色，仅在真失败时保留极小朱砂红微点。 */
private fun toneColor(tone: RadarTone): Color = when (tone) {
    RadarTone.ERROR -> Brand.Danger
    RadarTone.MENTION, RadarTone.ARTIFACT -> Brand.Navy
    RadarTone.HUMAN -> Color(0xFF4C5672)
    RadarTone.NORMAL -> Color(0xFFB6BDCB)
}

private fun badgeColors(tone: RadarTone): Pair<Color, Color> = when (tone) {
    RadarTone.ERROR -> Color(0xFFFCECEB) to Brand.Danger
    else -> Color(0xFFEEF1FA) to Brand.Navy
}

/**
 * B + D 融合导航组件（聊天 / 任务详情共用）：
 * - 门控：仅当轮次足够多且页面确实超出视口需要滚动（canScroll == true）时才出现，短对话完全零打扰；
 * - 平时态：顶部无任何浮条，仅右侧中偏上位置露一根极淡细条（带 systemGestureExclusion 避开系统返回）；
 * - 轻点细条 → 底部目录抽屉：头像 + 单行摘要 + 时间，支持按产物/@我/失败筛选，点哪条立刻跳转并高亮定位；
 * - 按住细条上下拖 → D 隐形鱼眼雷达：单手快速扫览每一轮发问，左滑取消、松手精准空降。
 */
@Composable
fun BoxScope.TimelineRadarOverlay(
    chapters: List<RadarChapter>,
    currentChapterIndex: Int,
    canScroll: Boolean,
    isScrolling: Boolean,
    bezelSettled: Boolean = true,
    onHorizontalSwipeLeft: (() -> Unit)? = null,
    onJump: (RadarChapter) -> Unit,
) {
    var active by remember { mutableStateOf(false) }
    var overviewOpen by remember { mutableStateOf(false) }

    val enoughContent = chapters.isNotEmpty() && (canScroll || active || overviewOpen)
    if (!enoughContent) return

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val latestChapters by rememberUpdatedState(chapters)
    val latestOnJump by rememberUpdatedState(onJump)

    var containerW by remember { mutableIntStateOf(0) }
    var containerH by remember { mutableIntStateOf(0) }
    var cancelling by remember { mutableStateOf(false) }
    val safeCurrent = currentChapterIndex.coerceIn(0, chapters.lastIndex)
    var focusIdx by remember { mutableIntStateOf(safeCurrent) }

    val pillAlpha by animateFloatAsState(
        targetValue = when {
            active || overviewOpen -> 0f
            isScrolling -> 0.78f
            else -> 0.34f
        },
        animationSpec = tween(if (isScrolling) 120 else 420),
        label = "radarPillAlpha"
    )

    val progress = if (chapters.size > 1) {
        (safeCurrent.toFloat() / chapters.lastIndex.toFloat()).coerceIn(0f, 1f)
    } else 0.5f

    Box(
        Modifier
            .matchParentSize()
            .onSizeChanged {
                containerW = it.width
                containerH = it.height
            }
    ) {
        // 1. 鱼眼雷达展开态：轻暗遮罩 + 按发问人章节的鱼眼雷达
        AnimatedVisibility(
            visible = active,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.matchParentSize()
        ) {
            val safeItems = chapters
            val safeFocus = focusIdx.coerceIn(0, safeItems.lastIndex)
            val useWindow = safeItems.size > 18
            val windowHalf = 6
            val winStart = if (useWindow) {
                (safeFocus - windowHalf).coerceIn(0, (safeItems.size - (windowHalf * 2 + 1)).coerceAtLeast(0))
            } else 0
            val winEnd = if (useWindow) {
                (winStart + windowHalf * 2).coerceAtMost(safeItems.lastIndex)
            } else safeItems.lastIndex
            val isRoundMode = safeItems.firstOrNull()?.isRound == true

            Box(
                Modifier
                    .matchParentSize()
                    .background(Color(0xCCF6F7FA))
                    .padding(top = 12.dp, bottom = 14.dp, start = 12.dp, end = 8.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .shadow(
                            elevation = 4.dp,
                            shape = RoundedCornerShape(99.dp),
                            clip = false,
                            ambientColor = Color(0x1412141C),
                            spotColor = Color(0x1C12141C)
                        )
                        .then(
                            if (cancelling) Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color(0xFFFCECEB))
                                .border(0.7.dp, Brand.Danger.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
                            else Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color.White)
                                .border(0.7.dp, Color(0x1C1B2550), RoundedCornerShape(99.dp))
                        )
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    val label = if (isRoundMode) "第 ${safeFocus + 1}/${safeItems.size} 轮" else "${safeFocus + 1} / ${safeItems.size}"
                    Text(
                        if (cancelling) "松手取消跳转" else "$label · 左滑取消",
                        color = if (cancelling) Brand.Danger else Brand.Navy,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                if (useWindow && containerH > 0) {
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(8.dp)
                            .padding(vertical = 8.dp)
                    ) {
                        val step = (safeItems.size / 42).coerceAtLeast(1)
                        val trackH = (containerH - with(density) { 42.dp.toPx() }).coerceAtLeast(100f)
                        for (i in safeItems.indices step step) {
                            val t = safeItems[i].tone
                            val yPx = (i.toFloat() / safeItems.lastIndex.toFloat() * trackH).roundToInt()
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .offset { IntOffset(0, yPx) }
                                    .size(width = if (t == RadarTone.NORMAL) 4.dp else 7.dp, height = 2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(toneColor(t).copy(alpha = 0.9f))
                            )
                        }
                    }
                }

                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(end = if (useWindow) 12.dp else 2.dp, top = 30.dp, bottom = 8.dp)
                        .widthIn(max = 290.dp),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.End
                ) {
                    for (idx in winStart..winEnd) {
                        val item = safeItems[idx]
                        val dist = abs(idx - safeFocus)
                        val isFocus = dist == 0 && !cancelling
                        val isNear = dist in 1..2
                        val scale = when {
                            isFocus -> 1.03f
                            dist == 1 -> 0.95f
                            dist == 2 -> 0.89f
                            else -> 0.83f
                        }
                        val rowAlpha = when {
                            cancelling -> if (dist == 0) 0.55f else 0.30f
                            isFocus -> 1f
                            dist == 1 -> 0.96f
                            dist == 2 -> 0.88f
                            else -> 0.72f
                        }
                        val prefix = if (item.isRound) "R${idx + 1}" else "#${idx + 1}"
                        Row(
                            Modifier
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                    alpha = rowAlpha
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (isFocus) {
                                val (bBg, bFg) = badgeColors(item.tone)
                                val focusShape = RoundedCornerShape(14.dp)
                                Column(
                                    Modifier
                                        .widthIn(min = 196.dp, max = 268.dp)
                                        .shadow(
                                            elevation = 8.dp,
                                            shape = focusShape,
                                            clip = false,
                                            ambientColor = Color(0x1612141C),
                                            spotColor = Color(0x2212141C)
                                        )
                                        .clip(focusShape)
                                        .background(
                                            Brush.verticalGradient(listOf(Color.White, Color(0xFFF6F7FA))),
                                            focusShape
                                        )
                                        .border(0.85.dp, Color(0x241B2550), focusShape)
                                        .padding(horizontal = 11.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Avatar(name = item.author.ifEmpty { "M" }, avatarUrl = item.avatarUrl, size = 18.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            item.author.ifEmpty { "消息" },
                                            color = Brand.Ink,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (item.badge.isNotEmpty()) {
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                item.badge,
                                                color = bFg,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .background(bBg)
                                                    .padding(horizontal = 5.5.dp, vertical = 1.dp)
                                            )
                                        }
                                        if (item.time.isNotEmpty()) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                item.time,
                                                color = Brand.Subtle,
                                                fontSize = 10.sp,
                                                style = TextStyle(fontFeatureSettings = "tnum")
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(3.5.dp))
                                    Text(
                                        item.preview,
                                        color = Brand.InkSoft,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Row(
                                    Modifier
                                        .widthIn(max = if (isNear) 236.dp else 198.dp)
                                        .shadow(
                                            elevation = 2.dp,
                                            shape = RoundedCornerShape(9.dp),
                                            clip = false,
                                            ambientColor = Color(0x0E12141C),
                                            spotColor = Color(0x1412141C)
                                        )
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Color.White)
                                        .border(0.6.dp, Color(0x18141822), RoundedCornerShape(9.dp))
                                        .padding(horizontal = 8.5.dp, vertical = if (isNear) 4.dp else 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "$prefix ${item.author}：${item.preview}",
                                        color = Brand.Muted,
                                        fontSize = if (isNear) 10.5.sp else 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .size(if (isFocus) 9.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(if (isFocus && item.tone != RadarTone.ERROR) Brand.Navy else toneColor(item.tone))
                                    .then(
                                        if (isFocus) Modifier.border(1.8.dp, Color.White, CircleShape)
                                        else Modifier
                                    )
                            )
                        }
                    }
                }
            }
        }

        // 2. 原生底部半屏目录抽屉（轻点右侧细条弹出：头像 + 单行摘要 + 时间，支持下滑关闭）
        if (overviewOpen) {
            RadarChaptersSheet(
                chapters = chapters,
                currentChapterIndex = safeCurrent,
                onPick = { chap ->
                    overviewOpen = false
                    latestOnJump(chap)
                },
                onDismiss = { overviewOpen = false }
            )
        }

        // 3. 平时态：右侧中偏上位置的极简细条（热区常驻避免瞬时卸载打断手势，视觉细条按 bezelSettled 0ms 瞬隐）
        val handleHeightPx = with(density) { 140.dp.toPx() }
        // 停靠范围控制在容器上中区（10% ~ 34%），精准落在视觉舒适带、不沉底挡消息
        val minTopPx = (containerH * 0.10f).coerceAtLeast(with(density) { 16.dp.toPx() })
        val maxTopPx = (containerH * 0.34f - handleHeightPx * 0.45f).coerceAtLeast(minTopPx)
        val handleTopPx = (minTopPx + (maxTopPx - minTopPx) * progress).roundToInt()

        val latestHandleTopPx by rememberUpdatedState(handleTopPx)
        val latestBezelSettled by rememberUpdatedState(bezelSettled)
        val latestOverviewOpen by rememberUpdatedState(overviewOpen)
        val latestOnHorizontalSwipeLeft by rememberUpdatedState(onHorizontalSwipeLeft)
        val showVisualPill = !overviewOpen && !active && bezelSettled

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, handleTopPx) }
                .width(38.dp)
                .height(140.dp)
                .systemGestureExclusion()
                .pointerInput(Unit) {
                    val cancelThresholdFactor = 0.42f
                    val verticalDragPx = with(density) { 10.dp.toPx() }
                    val yieldLeftPx = with(density) { 20.dp.toPx() }
                    val maxTapDriftPx = with(density) { 24.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val curList = latestChapters
                        if (!latestBezelSettled || latestOverviewOpen || curList.isEmpty() || containerH <= 0) {
                            return@awaitEachGesture
                        }
                        down.consume()
                        val downWallMs = System.currentTimeMillis()
                        var dragged = false
                        var radarShown = false
                        cancelling = false

                        fun indexForLocalY(localY: Float): Int {
                            val globalY = (latestHandleTopPx + localY)
                            val padTop = with(density) { 38.dp.toPx() }
                            val padBottom = with(density) { 24.dp.toPx() }
                            val span = (containerH - padTop - padBottom).coerceAtLeast(1f)
                            val rel = ((globalY - padTop) / span).coerceIn(0f, 1f)
                            return (rel * curList.lastIndex).roundToInt().coerceIn(0, curList.lastIndex)
                        }

                        var lastIdx = indexForLocalY(down.position.y)
                        focusIdx = lastIdx

                        while (true) {
                            val elapsed = System.currentTimeMillis() - downWallMs
                            val ev = if (!radarShown) {
                                if (elapsed >= 160L) {
                                    radarShown = true
                                    active = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    awaitPointerEvent(PointerEventPass.Initial)
                                } else {
                                    val remain = (160L - elapsed).coerceAtLeast(1L)
                                    withTimeoutOrNull(remain) {
                                        awaitPointerEvent(PointerEventPass.Initial)
                                    }
                                }
                            } else {
                                awaitPointerEvent(PointerEventPass.Initial)
                            }
                            if (ev == null) {
                                // 原地按住满 160ms，立即弹出鱼眼雷达
                                radarShown = true
                                active = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                continue
                            }
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            val moveDist = (change.position - down.position).getDistance()
                            change.consume()

                            if (!radarShown) {
                                // 仅在聊天页且明显向左快滑时让行并主动切换至「工作」Tab
                                val swipeLeft = latestOnHorizontalSwipeLeft
                                if (swipeLeft != null && dx < -yieldLeftPx && abs(dx) > abs(dy) * 1.4f) {
                                    swipeLeft()
                                    break
                                }
                                // 明确纵向拖动立即进入鱼眼雷达（普通右缘指腹轻微横向滚压不误断、不误入）
                                if (abs(dy) > verticalDragPx && abs(dy) >= abs(dx)) {
                                    dragged = true
                                    radarShown = true
                                    active = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }

                            if (radarShown) {
                                val draggedLeft = down.position.x - change.position.x
                                val isCancel = containerW > 0 && draggedLeft > containerW * cancelThresholdFactor
                                if (isCancel != cancelling) {
                                    cancelling = isCancel
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                if (!isCancel) {
                                    val nextIdx = indexForLocalY(change.position.y)
                                    if (nextIdx != lastIdx) {
                                        lastIdx = nextIdx
                                        focusIdx = nextIdx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }

                            if (change.changedToUpIgnoreConsumed()) {
                                val isQuickTap = !dragged && !radarShown && moveDist <= maxTapDriftPx
                                val shouldJump = radarShown && !cancelling
                                active = false
                                cancelling = false
                                if (isQuickTap) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    overviewOpen = true
                                } else if (shouldJump) {
                                    latestOnJump(curList[lastIdx])
                                }
                                break
                            }
                        }
                        active = false
                        cancelling = false
                    }
                },
            contentAlignment = Alignment.CenterEnd
        ) {
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .width(3.dp)
                    .height(42.dp)
                    .graphicsLayer { alpha = if (showVisualPill) pillAlpha else 0f }
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (isScrolling) Brand.Navy else Color(0xFF98A0B0))
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RadarChaptersSheet(
    chapters: List<RadarChapter>,
    currentChapterIndex: Int,
    onPick: (RadarChapter) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filter by remember { mutableStateOf("all") }
    val hasArtifact = remember(chapters) { chapters.any { it.tone == RadarTone.ARTIFACT } }
    val hasMention = remember(chapters) { chapters.any { it.tone == RadarTone.MENTION } }
    val hasError = remember(chapters) { chapters.any { it.tone == RadarTone.ERROR } }

    val filterItems = remember(hasArtifact, hasMention, hasError) {
        buildList {
            add("all" to "全部")
            if (hasArtifact) add("art" to "含产物")
            if (hasMention) add("mention" to "@我")
            if (hasError) add("err" to "失败")
        }
    }

    val filtered = remember(chapters, filter) {
        chapters.mapIndexed { idx, c -> idx to c }.filter { (_, c) ->
            when (filter) {
                "art" -> c.tone == RadarTone.ARTIFACT
                "mention" -> c.tone == RadarTone.MENTION
                "err" -> c.tone == RadarTone.ERROR
                else -> true
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        val pos = filtered.indexOfFirst { it.first == currentChapterIndex }
        if (pos > 0) listState.scrollToItem((pos - 2).coerceAtLeast(0))
    }

    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
        maxHeightFraction = 0.56f,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp)
        ) {
            if (filterItems.size >= 2) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SpringSegmentedTrack(
                        items = filterItems,
                        selectedKey = filter,
                        enabled = true,
                        onSelect = { filter = it }
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
            ) {
                itemsIndexed(filtered, key = { _, pair -> pair.second.id }) { idx, (origIdx, chap) ->
                    val isCurrent = origIdx == currentChapterIndex
                    val showSemanticTag = chap.badge.isNotEmpty() &&
                        (chap.tone == RadarTone.ARTIFACT || chap.tone == RadarTone.MENTION || chap.tone == RadarTone.ERROR)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isCurrent) Brand.LavenderSoft else Color.Transparent)
                            .clickable {
                                view.tickHaptic()
                                onPick(chap)
                            }
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(name = chap.author.ifEmpty { "M" }, avatarUrl = chap.avatarUrl, size = 26.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            chap.preview,
                            fontSize = 14.sp,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCurrent) Brand.Navy else Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (showSemanticTag) {
                            val (tBg, tFg) = badgeColors(chap.tone)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                chap.badge,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tFg,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(tBg)
                                    .padding(horizontal = 6.dp, vertical = 1.5.dp)
                            )
                        }
                        if (chap.time.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                chap.time,
                                style = TextStyle(fontSize = 11.5.sp, color = Brand.Subtle, fontFeatureSettings = "tnum")
                            )
                        }
                    }
                    if (idx < filtered.lastIndex && !isCurrent) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 46.dp, end = 10.dp)
                                .height(0.5.dp)
                                .background(Brand.Border)
                        )
                    }
                }
            }
        }
    }
}
