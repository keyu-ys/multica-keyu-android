package com.mtk.keyu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 柔雾立体全宽卡流的富内容预览摘要：
 * - 核心结论直出 2 行，不断碎；
 * - 有图片/SVG 时自动提取首张缩略图与张数，复用 [MediaCache] 秒出；
 * - 有待决策推荐项或文件/交互原型时提炼轻量微标，避免满屏干枯文字。
 */
internal data class SpatialCardPreview(
    val snippet: String = "",
    val decisionTag: String = "",
    val artifactTag: String = "",
    val thumbUrl: String? = null,
    val thumbCount: Int = 0,
    val loaded: Boolean = false,
)

private val FEED_FENCE_RE = Regex("```[\\s\\S]*?```")
private val FEED_HTML_FENCE_RE = Regex("```(?:html|mermaid)\\b", RegexOption.IGNORE_CASE)
private val FEED_MD_IMG_RE = Regex("!\\[[^\\]]*]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)")
private val FEED_HTML_IMG_RE = Regex("<img\\b[^>]*\\bsrc=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)
private val FEED_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val FEED_MD_MARKS_RE = Regex("(?m)^\\s{0,3}(?:#{1,6}\\s+|[-*+]\\s+|\\d+\\.\\s+|>\\s+)")
private val FEED_INLINE_FMT_RE = Regex("(?:\\*\\*|__|~~|`|(?<!\\w)\\*(?=\\S)|(?<=\\S)\\*(?!\\w))")
private val FEED_MULTI_WS_RE = Regex("\\s+")

private fun cleanFeedText(raw: String, maxChars: Int): String {
    val cleaned = raw
        .replace(FEED_FENCE_RE, " ")
        .replace(FEED_MD_IMG_RE, " ")
        .replace(FEED_HTML_IMG_RE, " ")
        .replace(FEED_LINK_RE, "$1")
        .replace(FEED_MD_MARKS_RE, "")
        .replace(FEED_INLINE_FMT_RE, "")
        .replace(FEED_MULTI_WS_RE, " ")
        .trim()
    return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars).trimEnd() + "…"
}

private fun feedBlocksToText(blocks: List<MdBlock>, maxChars: Int = 110): String {
    val sb = StringBuilder()
    for (b in blocks) {
        val isHeading = b is MdBlock.Heading
        val part = when (b) {
            is MdBlock.Paragraph -> cleanFeedText(b.text, maxChars)
            is MdBlock.ListItem -> cleanFeedText(b.text, maxChars)
            is MdBlock.Quote -> cleanFeedText(b.lines.joinToString(" "), maxChars)
            is MdBlock.Heading -> cleanFeedText(b.text, 48)
            else -> ""
        }
        if (part.isNotEmpty()) {
            if (sb.isNotEmpty()) {
                val tail = sb.last()
                if (tail != '：' && tail != ':' && tail != '。' && tail != ' ') sb.append(" ")
            }
            sb.append(part)
            if (isHeading && !part.endsWith("：") && !part.endsWith(":")) sb.append("：")
            if (sb.length >= maxChars) break
        }
    }
    val s = sb.toString().trim()
    return if (s.length <= maxChars) s else s.take(maxChars).trimEnd() + "…"
}

private fun extractImageUrls(msg: Msg): List<String> {
    val out = ArrayList<String>(4)
    msg.atts.filter { it.isImage() }.forEach { out.add(it.toMediaRef().url) }
    if (msg.content.isNotEmpty()) {
        FEED_MD_IMG_RE.findAll(msg.content).forEach { m ->
            val u = m.groupValues[1].trim()
            if (u.isNotEmpty() && u !in out) out.add(u)
        }
        FEED_HTML_IMG_RE.findAll(msg.content).forEach { m ->
            val u = m.groupValues[1].trim()
            if (u.isNotEmpty() && u !in out) out.add(u)
        }
    }
    return out
}

internal fun extractSpatialPreview(messages: List<Msg>): SpatialCardPreview {
    if (messages.isEmpty()) return SpatialCardPreview(loaded = true)
    val visible = messages.filter { !it.isWakeupRow && !it.isHiddenSystemMsg && (it.content.isNotBlank() || it.atts.isNotEmpty()) }
    if (visible.isEmpty()) return SpatialCardPreview(loaded = true)

    val lastVisible = visible.last()
    val lastAi = visible.lastOrNull { it.role != "user" }
    val awaitingDecision = lastVisible.role != "user"

    // 从最近两条消息里拾取真实图片/SVG 缩略图（有图出图，告别干枯文字）
    val recentImgs = visible.takeLast(2).asReversed().flatMap { extractImageUrls(it) }.distinct()
    val thumbUrl = recentImgs.firstOrNull()
    val thumbCount = recentImgs.size

    var snippet = ""
    var decisionTag = ""
    var artifactTag = ""

    if (lastAi != null) {
        val digest = runCatching { buildReplyDigest(lastAi.content) }.getOrNull()
        if (digest != null) {
            snippet = feedBlocksToText(digest.leadInlineBlocks, 110)
                .ifEmpty { feedBlocksToText(digest.previewBlocks, 110) }
            if (awaitingDecision && digest.decisions.isNotEmpty()) {
                val firstDec = digest.decisions.first()
                val rec = firstDec.options.firstOrNull { it.recommended }
                decisionTag = if (rec != null) {
                    "✦ 推荐：${rec.label}"
                } else {
                    val count = digest.decisions.sumOf { it.options.size }
                    "待决策 · $count 项"
                }
            }
        }
        if (snippet.isEmpty()) {
            snippet = cleanFeedText(lastAi.content, 110)
        }
        val fileAtt = lastAi.atts.firstOrNull { !it.isImage() }
        artifactTag = when {
            fileAtt != null -> fileAtt.name
            FEED_HTML_FENCE_RE.containsMatchIn(lastAi.content) -> "交互原型"
            else -> ""
        }
    }

    if (snippet.isEmpty()) {
        snippet = cleanFeedText(lastVisible.content, 110)
            .ifEmpty { if (thumbCount > 0) "发送了 $thumbCount 张图片" else if (lastVisible.atts.isNotEmpty()) "发送了附件" else "" }
    }

    return SpatialCardPreview(
        snippet = snippet,
        decisionTag = decisionTag,
        artifactTag = artifactTag,
        thumbUrl = thumbUrl,
        thumbCount = thumbCount,
        loaded = true
    )
}

/**
 * 视觉版 A · 柔雾立体全宽信息流（底部上拉进入，保留原侧边栏不变）：
 * - 极浅冷雾底托起独立纯白大圆角卡片，一屏稳看 4.5～5 条，中文简介舒展不断行；
 * - 顶部零冗余统计文字与分组废话，仅保留极简标题与「全部历史」入口；
 * - 进行中会话自动置顶（柔绿玉石顶晕 + 38dp 大头像呼吸光环 + 流光进度条）；
 * - 三态视觉分层（进行中 / 未读浮起 / 已读静谧退让）+ 右侧真实缩略图与微标签；
 * - 未读卡支持向右轻滑快捷标为已读；列表滚到顶继续下拉丝滑回到当前聊天。
 */
@Composable
internal fun SpatialSessionDeckOverlay(
    api: Api,
    sessions: List<Session>,
    agents: List<Agent>,
    currentSessionId: String,
    scopeKey: String,
    spaceProgress: Float,
    isInteractive: Boolean,
    mutedSessions: Set<String>,
    runningTasks: Map<String, String>,
    onSelectSession: (Session) -> Unit,
    onDismiss: () -> Unit,
    onOpenClassicDrawer: () -> Unit,
    onMarkReadOnly: (Session) -> Unit,
    onPrefetchSession: suspend (Session) -> List<Msg>?,
) {
    // 进行中会话自动置顶，其余保持最新活跃顺序
    val orderedSessions = remember(sessions, runningTasks.keys.toSet()) {
        val top = sessions.take(24)
        val running = top.filter { runningTasks.containsKey(it.id) }
        val rest = top.filterNot { runningTasks.containsKey(it.id) }
        running + rest
    }
    if (orderedSessions.isEmpty()) return

    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val listState = rememberLazyListState()

    val previews = remember { mutableStateMapOf<String, SpatialCardPreview>() }
    val prefetchedStamps = remember { mutableStateMapOf<String, String>() }

    // 每次进入信息流重置到顶部，确保置顶的进行中与最新会话首屏直出
    LaunchedEffect(isInteractive) {
        if (isInteractive) {
            listState.scrollToItem(0)
        }
    }

    // 毫秒级先读本地 SQLite 缓存填充全页卡片简介与缩略图
    LaunchedEffect(orderedSessions, spaceProgress > 0.05f) {
        if (spaceProgress <= 0.05f) return@LaunchedEffect
        val batch = orderedSessions.take(16)
        withContext(Dispatchers.IO) {
            batch.forEach { s ->
                val cached = LocalStore.loadChatMessages(scopeKey, s.id, 10)
                val pv = extractSpatialPreview(cached)
                withContext(Dispatchers.Main) {
                    if (previews[s.id] != pv) previews[s.id] = pv
                }
            }
        }
    }

    // 打开时并发静默预热前 6 条未读、进行中或本地尚无缓存的会话（只读缓存、绝不标已读）
    LaunchedEffect(isInteractive, orderedSessions) {
        if (!isInteractive) return@LaunchedEffect
        val needFresh = orderedSessions.filter { s ->
            val stamp = s.updatedAt.ifEmpty { "v1" }
            prefetchedStamps[s.id] != stamp && (s.unread || runningTasks.containsKey(s.id) || previews[s.id]?.snippet.isNullOrEmpty())
        }.take(6)
        needFresh.forEach { s ->
            launch {
                val fresh = runCatching { onPrefetchSession(s) }.getOrNull()
                if (!fresh.isNullOrEmpty()) {
                    previews[s.id] = extractSpatialPreview(fresh)
                    prefetchedStamps[s.id] = s.updatedAt.ifEmpty { "v1" }
                }
            }
        }
    }

    // 列表滚到顶部继续下拉即可丝滑收起回到当前聊天
    var pullDownOffset by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 74.dp.toPx() }
    val maxPullDownPx = with(density) { 150.dp.toPx() }
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val pullToDismissConnection = remember(dismissThresholdPx, maxPullDownPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pullDownOffset > 0f && available.y < 0f) {
                    val consumed = maxOf(available.y, -pullDownOffset)
                    pullDownOffset = (pullDownOffset + consumed).coerceAtLeast(0f)
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (atTop) {
                        val next = (pullDownOffset + available.y * 0.56f).coerceAtMost(maxPullDownPx)
                        pullDownOffset = next
                        return Offset(0f, available.y)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullDownOffset > 0f) {
                    if (pullDownOffset >= dismissThresholdPx || available.y > 900f) {
                        view.tickHaptic()
                        pullDownOffset = 0f
                        latestOnDismiss()
                    } else {
                        val anim = Animatable(pullDownOffset)
                        anim.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 460f)) {
                            pullDownOffset = value
                        }
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val stageAlpha = ((spaceProgress - 0.04f) / 0.72f).coerceIn(0f, 1f)
    val stageScale = (0.95f + 0.05f * stageAlpha) * (1f - (pullDownOffset / maxPullDownPx) * 0.03f)

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFF6F8FC),
                        Color(0xFFEFF2F8)
                    )
                )
            )
            .graphicsLayer {
                alpha = stageAlpha
                scaleX = stageScale
                scaleY = stageScale
                translationY = pullDownOffset * 0.45f
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 极简顶栏：去掉所有冗余统计副标题与教学提示，只留标题与原侧栏入口
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "活跃会话",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Brand.Ink,
                    letterSpacing = (-0.3).sp,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White)
                        .border(0.8.dp, Color(0xFFE0E5F0), RoundedCornerShape(999.dp))
                        .clickable {
                            view.tickHaptic()
                            onOpenClassicDrawer()
                        }
                        .padding(horizontal = 13.dp, vertical = 6.dp)
                ) {
                    Text(
                        "全部历史",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.InkSoft
                    )
                }
            }

            // 全宽精排柔雾卡片信息流（一屏稳看 4.5～5 条，滑动即选、点击放大进入）
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(pullToDismissConnection),
                contentPadding = PaddingValues(start = 13.dp, end = 13.dp, top = 2.dp, bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(orderedSessions, key = { it.id }) { s ->
                    val agent = agents.firstOrNull { it.id == s.agentId }
                    val taskId = runningTasks[s.id]
                    val isRunning = taskId != null
                    val liveStep = remember(taskId) {
                        taskId?.let { tid -> LocalStore.loadThinking(tid)?.lastOrNull()?.title?.take(18) }.orEmpty()
                    }
                    val isMuted = s.id in mutedSessions
                    val isCurrent = s.id == currentSessionId
                    val preview = previews[s.id] ?: SpatialCardPreview()

                    // 滚入视口但本地缓存为空的会话按需只读补拉，消灭「暂无对话内容」空卡片
                    LaunchedEffect(isInteractive, s.id, preview.loaded, preview.snippet) {
                        val stamp = s.updatedAt.ifEmpty { "v1" }
                        if (isInteractive && preview.loaded && preview.snippet.isEmpty() && prefetchedStamps[s.id] != stamp) {
                            prefetchedStamps[s.id] = stamp
                            val fresh = runCatching { onPrefetchSession(s) }.getOrNull()
                            if (!fresh.isNullOrEmpty()) {
                                previews[s.id] = extractSpatialPreview(fresh)
                            }
                        }
                    }

                    SwipeableFeedSessionCard(
                        api = api,
                        session = s,
                        agent = agent,
                        preview = preview,
                        isRunning = isRunning,
                        liveStep = liveStep,
                        isMuted = isMuted,
                        isCurrent = isCurrent,
                        onOpen = {
                            view.tickHaptic()
                            onSelectSession(s)
                        },
                        onMarkRead = {
                            view.tickHaptic(strong = true)
                            onMarkReadOnly(s)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeableFeedSessionCard(
    api: Api,
    session: Session,
    agent: Agent?,
    preview: SpatialCardPreview,
    isRunning: Boolean,
    liveStep: String,
    isMuted: Boolean,
    isCurrent: Boolean,
    onOpen: () -> Unit,
    onMarkRead: () -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val shape = RoundedCornerShape(20.dp)
    val dragX = remember(session.id) { Animatable(0f) }
    val thresholdPx = with(density) { 70.dp.toPx() }
    val maxDragPx = with(density) { 124.dp.toPx() }
    val latestUnread by rememberUpdatedState(session.unread)
    val latestOnMarkRead by rememberUpdatedState(onMarkRead)

    // 运行中卡片的柔和呼吸动效（仅在 isRunning 时激活）
    val breathPhase = if (isRunning) {
        val tr = rememberInfiniteTransition(label = "feedRunBreath")
        tr.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bPhase"
        ).value
    } else 0f

    val shimmerPhase = if (isRunning) {
        val tr = rememberInfiniteTransition(label = "feedRunShimmer")
        tr.animateFloat(
            initialValue = -0.5f,
            targetValue = 1.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(1450, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sPhase"
        ).value
    } else 0f

    val isUnread = session.unread && !isRunning
    val borderColor = when {
        isRunning -> Brand.Success.copy(alpha = 0.24f + breathPhase * 0.24f)
        isUnread -> Color(0xFFD6DFF3)
        isCurrent -> Color(0xFFDCE2F0)
        else -> Color(0xFFEAEEF5)
    }
    val borderWidth = if (isRunning) 1.15.dp else if (isUnread) 1.dp else 0.8.dp
    val shadowElev = when {
        isRunning -> (7f + breathPhase * 4f).dp
        isUnread -> 7.dp
        else -> 2.dp
    }
    val spotTint = when {
        isRunning -> Color(0x361E8E5A)
        isUnread -> Color(0x241B2550)
        else -> Color(0x140C0D10)
    }

    val agentName = agent?.name.orEmpty().ifEmpty { "Multica" }

    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(session.id) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!latestUnread) return@awaitEachGesture
                    var totalDx = 0f
                    var totalDy = 0f
                    var locked = false
                    var ticked = false

                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            if (locked) {
                                ch.consume()
                                val reached = dragX.value >= thresholdPx
                                scope.launch {
                                    dragX.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 480f))
                                }
                                if (reached && latestUnread) {
                                    latestOnMarkRead()
                                }
                            }
                            break
                        }

                        val delta = ch.positionChange()
                        if (delta != Offset.Zero) {
                            totalDx += delta.x
                            totalDy += delta.y
                            if (!locked) {
                                if (totalDx > slop && totalDx > abs(totalDy) * 1.25f) {
                                    locked = true
                                } else if (abs(totalDy) > slop || totalDx < -slop) {
                                    break
                                }
                            }
                            if (locked) {
                                ch.consume()
                                val damped = (totalDx * 0.78f).coerceIn(0f, maxDragPx)
                                scope.launch { dragX.snapTo(damped) }
                                if (damped >= thresholdPx && !ticked) {
                                    ticked = true
                                    view.tickHaptic()
                                } else if (damped < thresholdPx - 10.dp.toPx()) {
                                    ticked = false
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // 底层：右滑未读卡时露出的冷靛柔雾「标为已读」底板
        if (dragX.value > 2f) {
            val ready = dragX.value >= thresholdPx
            val bgAlpha = (dragX.value / thresholdPx).coerceIn(0f, 1f)
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFFE4EBFA).copy(alpha = bgAlpha),
                                Color(0xFFF1F4FC).copy(alpha = bgAlpha)
                            )
                        )
                    )
                    .padding(start = 18.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (ready) "✓ 松手标为已读" else "→ 右滑标已读",
                    fontSize = 12.5.sp,
                    fontWeight = if (ready) FontWeight.Bold else FontWeight.Medium,
                    color = Brand.Navy.copy(alpha = if (ready) 1f else 0.65f)
                )
            }
        }

        // 前景：柔雾立体纯白全宽卡
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = dragX.value }
                .shadow(
                    elevation = shadowElev,
                    shape = shape,
                    ambientColor = spotTint,
                    spotColor = spotTint
                )
                .clip(shape)
                .then(
                    if (isRunning) {
                        Modifier.background(
                            Brush.verticalGradient(
                                listOf(Color(0xFFF2FBF6), Color(0xFFFFFFFF))
                            )
                        )
                    } else if (isUnread) {
                        Modifier.background(Color.White)
                    } else {
                        Modifier.background(Color.White.copy(alpha = 0.88f))
                    }
                )
                .border(borderWidth, borderColor, shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpen
                )
                .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                // 38dp 大头像 + 状态微标（进行中带翠绿呼吸光环）
                Box(
                    Modifier
                        .padding(top = 1.dp)
                        .size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isRunning) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer {
                                    val s = 1f + breathPhase * 0.08f
                                    scaleX = s
                                    scaleY = s
                                    alpha = 0.80f - breathPhase * 0.50f
                                }
                                .border(1.6.dp, Brand.Success.copy(alpha = 0.62f), CircleShape)
                        )
                    }
                    Avatar(name = agentName, avatarUrl = agent?.avatarUrl, size = 36.dp)
                    if (isRunning) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .padding(1.8.dp)
                                .background(Brand.Success, CircleShape)
                        )
                    } else if (session.unread) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .padding(1.8.dp)
                                .background(
                                    if (isMuted) Color(0xFFC2C7D2) else Brand.Navy,
                                    CircleShape
                                )
                        )
                    }
                }

                Spacer(Modifier.width(11.dp))

                Column(Modifier.weight(1f)) {
                    // 第一行：会话标题 + 右对齐时间
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            session.title.ifEmpty { "新对话" },
                            fontSize = 15.sp,
                            fontWeight = if (isRunning || isUnread) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (isRunning || isUnread) Brand.Ink else Brand.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            timeLabel(session.updatedAt),
                            fontSize = 11.5.sp,
                            color = Brand.Subtle
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    // 第二行：智能体名 + 当前标 / 进行中实时步进
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            agentName,
                            fontSize = 12.sp,
                            color = Brand.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isCurrent) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Brand.LavenderSoft)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    "当前",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Navy
                                )
                            }
                        }
                        if (isRunning) {
                            Spacer(Modifier.width(7.dp))
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .graphicsLayer {
                                        alpha = 0.45f + breathPhase * 0.55f
                                    }
                                    .background(Brand.Success, CircleShape)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                liveStep.ifEmpty { "正在生成…" },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Success,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 第三行：2 行核心结论 + 可选右侧 52dp 真实圆角缩略图
                    val displaySnippet = when {
                        preview.snippet.isNotEmpty() -> preview.snippet
                        isRunning -> "智能体正在整理回复…"
                        !preview.loaded -> "正在同步摘要…"
                        else -> "暂无对话内容"
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            displaySnippet,
                            fontSize = 13.5.sp,
                            lineHeight = 20.5.sp,
                            color = if (isRunning || isUnread) Brand.InkSoft else Brand.Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!preview.thumbUrl.isNullOrEmpty()) {
                            Spacer(Modifier.width(10.dp))
                            FeedMediaThumbnail(
                                api = api,
                                url = preview.thumbUrl,
                                count = preview.thumbCount
                            )
                        }
                    }

                    // 第四行（按需出现）：待决策推荐预览 / 附件与交互原型微标
                    if (preview.decisionTag.isNotEmpty() || preview.artifactTag.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (preview.decisionTag.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .weight(1f, fill = false)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Brand.LavenderSoft)
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        preview.decisionTag,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Brand.Navy,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (preview.artifactTag.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .weight(1f, fill = false)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFF4F5F8))
                                        .border(0.7.dp, Color(0xFFE4E8F0), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.5.dp)
                                ) {
                                    Text(
                                        preview.artifactTag,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Brand.InkSoft,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // 进行中底部柔和流光细条
                    if (isRunning) {
                        Spacer(Modifier.height(9.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFE2F2EA))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.42f)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        translationX = shimmerPhase * size.width * 2.2f
                                    }
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Color.Transparent,
                                                Brand.Success.copy(alpha = 0.78f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 卡片右侧 52dp 圆角实景缩略图（复用 MediaCache 内存+磁盘缓存，支持普通图片与 SVG）。 */
@Composable
private fun FeedMediaThumbnail(
    api: Api,
    url: String,
    count: Int,
) {
    val ctx = LocalContext.current
    var bmp by remember(url) { mutableStateOf(MediaCache.getMemoryAny(url, full = false)) }
    LaunchedEffect(url) {
        if (bmp == null) {
            io {
                MediaCache.loadBlocking(ctx, url, full = false, maxSide = 900) {
                    api.mediaBytes(url, preferFull = false)
                }
            }.onSuccess { bmp = it }
        }
    }

    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier
            .size(52.dp)
            .clip(shape)
            .background(Color(0xFFF2F4F8))
            .border(0.7.dp, Color(0x160C0D10), shape),
        contentAlignment = Alignment.Center
    ) {
        val img = bmp
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (count > 1) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xA60C0D10))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    "$count 图",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    lineHeight = 11.sp
                )
            }
        }
    }
}
