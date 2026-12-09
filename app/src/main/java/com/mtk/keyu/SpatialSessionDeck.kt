package com.mtk.keyu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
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
 * 精雕极简全宽卡流的预览摘要：
 * - 仅提炼 1 行干爽核心结论与真实图片/SVG 缩略图（复用 [MediaCache] 秒出）；
 * - 严禁堆砌不可操作的底部文件标签、原型标签或被截断的推荐文案。
 */
internal data class SpatialCardPreview(
    val snippet: String = "",
    val thumbUrl: String? = null,
    val thumbCount: Int = 0,
    val loaded: Boolean = false,
)

private val FEED_FENCE_RE = Regex("```[\\s\\S]*?```")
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

    val recentImgs = visible.takeLast(2).asReversed().flatMap { extractImageUrls(it) }.distinct()
    val thumbUrl = recentImgs.firstOrNull()
    val thumbCount = recentImgs.size

    var snippet = ""
    if (lastAi != null) {
        val digest = runCatching { buildReplyDigest(lastAi.content) }.getOrNull()
        if (digest != null) {
            snippet = feedBlocksToText(digest.leadInlineBlocks, 110)
                .ifEmpty { feedBlocksToText(digest.previewBlocks, 110) }
        }
        if (snippet.isEmpty()) {
            snippet = cleanFeedText(lastAi.content, 110)
        }
    }

    if (snippet.isEmpty()) {
        snippet = cleanFeedText(lastVisible.content, 110)
            .ifEmpty { if (thumbCount > 0) "发送了 $thumbCount 张图片" else if (lastVisible.atts.isNotEmpty()) "发送了附件" else "" }
    }

    return SpatialCardPreview(
        snippet = snippet,
        thumbUrl = thumbUrl,
        thumbCount = thumbCount,
        loaded = true
    )
}

/**
 * 底部生长浮层（72% 可控高度）+ 正向精排列表：
 * - 上方 28% 露出微微缩小退后的原聊天页，点任意处、下拉把手或列表到顶继续下拉均可顺滑收起；
 * - 高度可控在 72%，首屏最上方的「进行中」与最新未读天然落在单手舒适区，无需反直觉倒序；
 * - 严格沿用「精雕 · 克制纯白」三态配色（纯中性纸雾底 `#F3F4F7`、未读/进行中纯白浮起配唯一信号、已读柔白无影退让）；
 * - 未读卡向右轻滑快捷标为已读；原侧边栏保持不变（顶部「全部 ›」直达）。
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
    // 排序优先级：1) 已完成未读（最先处理）→ 2) 运行中 → 3) 已读历史，组内均保持最新在前
    val orderedSessions = remember(sessions, runningTasks.keys.toSet()) {
        val top = sessions.take(24)
        val completedUnread = top.filter { it.unread && !runningTasks.containsKey(it.id) }
        val running = top.filter { runningTasks.containsKey(it.id) }
        val rest = top.filter { !it.unread && !runningTasks.containsKey(it.id) }
        completedUnread + running + rest
    }
    if (orderedSessions.isEmpty()) return

    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val listState = rememberLazyListState()

    val previews = remember { mutableStateMapOf<String, SpatialCardPreview>() }
    val prefetchedStamps = remember { mutableStateMapOf<String, String>() }

    // 浮层向下拖拽收起位移（支持顶部把手 + 列表到顶无缝下拉）
    var sheetHeightPx by remember { mutableFloatStateOf(1600f) }
    val handleDragY = remember { Animatable(0f) }
    val handleDismissPx = with(density) { 82.dp.toPx() }
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val listPullToDismiss = remember(handleDismissPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (handleDragY.value > 0f && available.y < 0f) {
                    val consumed = maxOf(available.y, -handleDragY.value)
                    scope.launch { handleDragY.snapTo((handleDragY.value + consumed).coerceAtLeast(0f)) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (atTop) {
                        scope.launch { handleDragY.snapTo((handleDragY.value + available.y).coerceAtLeast(0f)) }
                        return Offset(0f, available.y)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (handleDragY.value > 0f) {
                    if (handleDragY.value >= handleDismissPx || available.y > 900f) {
                        view.tickHaptic()
                        latestOnDismiss()
                    } else {
                        handleDragY.animateTo(0f, spring(dampingRatio = 0.80f, stiffness = 460f))
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(isInteractive) {
        if (isInteractive) {
            handleDragY.snapTo(0f)
            listState.scrollToItem(0)
        }
    }

    // 毫秒级先读本地 SQLite 缓存填充全页卡片摘要与缩略图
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

    // 并发静默预热最底端前 6 条未读、进行中或本地尚无缓存的会话（只读缓存、绝不标已读）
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

    val p = spaceProgress.coerceIn(0f, 1f)
    val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val dragRatio = (handleDragY.value / sheetHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val scrimAlpha = (p * (1f - dragRatio) * 0.24f).coerceIn(0f, 0.24f)

    Box(Modifier.fillMaxSize()) {
        // 上方 25% 微微退后的原聊天遮罩区：轻点任意处瞬间丝滑收起浮层
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0C0D10).copy(alpha = scrimAlpha))
                .then(
                    if (isInteractive) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            view.tickHaptic()
                            latestOnDismiss()
                        }
                    } else Modifier
                )
        )

        // 底部生长 72% 纸雾浮层（高度可控，顶部第一条卡即落在单手舒适区）
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.72f)
                .onSizeChanged { if (it.height > 0) sheetHeightPx = it.height.toFloat() }
                .graphicsLayer {
                    translationY = (1f - p) * sheetHeightPx + handleDragY.value
                }
                .shadow(
                    elevation = 22.dp,
                    shape = sheetShape,
                    ambientColor = Color(0x2A0C0F18),
                    spotColor = Color(0x360C0F18)
                )
                .clip(sheetShape)
                .background(Brand.CanvasWork)
                .drawWithContent {
                    drawContent()
                    val rPx = 26.dp.toPx()
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.18f to Color.White.copy(alpha = 0.96f),
                            0.82f to Color.White.copy(alpha = 0.96f),
                            1f to Color.Transparent
                        ),
                        start = Offset(rPx, 1.dp.toPx()),
                        end = Offset((size.width - rPx).coerceAtLeast(rPx), 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .then(
                    if (isInteractive) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                    } else Modifier
                )
        ) {
            val deckBackdrop = rememberLiquidGlassBackdrop()
            val deckDensity = LocalDensity.current
            var deckHeaderPx by remember { mutableIntStateOf(with(deckDensity) { 64.dp.roundToPx() }) }
            val deckHeaderDp = with(deckDensity) { deckHeaderPx.toDp() }
            val deckTick = { listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset }
            val deckVer = orderedSessions.size * 17 + runningTasks.size * 7
            Box(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // 底层会话列表（真实不透明背景采样源）
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlassBackdropSource(deckBackdrop, Brand.CanvasWork)
                        .nestedScroll(listPullToDismiss),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = deckHeaderDp + 4.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    itemsIndexed(orderedSessions, key = { _, it -> it.id }) { idx, s ->
                        val agent = agents.firstOrNull { it.id == s.agentId }
                        val isRunning = runningTasks.containsKey(s.id)
                        val isMuted = s.id in mutedSessions
                        val isCurrent = s.id == currentSessionId
                        val preview = previews[s.id] ?: SpatialCardPreview()

                        // 滚入视口但本地缓存为空的会话按需只读补拉，消灭空卡片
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
                            phaseOffset = (idx % 4) * 0.24f,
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

                // 顶部悬浮把手与「全部 ›」液态玻璃岛
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .onSizeChanged { deckHeaderPx = it.height }
                        .background(
                            Brush.verticalGradient(
                                0.00f to Brand.CanvasWork,
                                0.65f to Brand.CanvasWork.copy(alpha = 0.88f),
                                1.00f to Color.Transparent
                            )
                        )
                        .pointerInput(isInteractive) {
                            if (!isInteractive) return@pointerInput
                            detectVerticalDragGestures(
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    val next = (handleDragY.value + dragAmount).coerceAtLeast(0f)
                                    scope.launch { handleDragY.snapTo(next) }
                                },
                                onDragEnd = {
                                    if (handleDragY.value >= handleDismissPx) {
                                        view.tickHaptic()
                                        latestOnDismiss()
                                    } else {
                                        scope.launch {
                                            handleDragY.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.80f, stiffness = 460f)
                                            )
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        handleDragY.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.80f, stiffness = 460f)
                                        )
                                    }
                                }
                            )
                        }
                        .padding(top = 8.dp, bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFFCFD4DF))
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "活跃会话",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            letterSpacing = (-0.2).sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "全部 ›",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    view.tickHaptic()
                                    onOpenClassicDrawer()
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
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
    phaseOffset: Float,
    isMuted: Boolean,
    isCurrent: Boolean,
    onOpen: () -> Unit,
    onMarkRead: () -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val shape = RoundedCornerShape(15.dp)
    val dragX = remember(session.id) { Animatable(0f) }
    val thresholdPx = with(density) { 68.dp.toPx() }
    val maxDragPx = with(density) { 116.dp.toPx() }
    val latestUnread by rememberUpdatedState(session.unread)
    val latestOnMarkRead by rememberUpdatedState(onMarkRead)

    // 运行态：上边框从左到右轻度冷靛流光（多卡自动错峰，安静克制，彻底去除绿色「生成中」）
    val topGlintPhase = if (isRunning) {
        val tr = rememberInfiniteTransition(label = "topBorderGlint")
        val raw by tr.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "gPhase"
        )
        (raw + phaseOffset) % 1f
    } else 0f

    val isUnread = session.unread && !isRunning
    val isProminent = isRunning || isUnread

    // 全部卡片统一纯白清晰（不做已读灰化弱化），与左侧边栏保持一致的自然已读/未读字重与圆点区分
    val cardBg = Color.White
    val borderColor = if (isProminent) Color(0x201B2550) else Brand.Hairline
    val borderWidth = 0.5.dp
    val shadowElev = if (isProminent) 4.dp else 1.5.dp
    val ambientTint = if (isProminent) Color(0x1C1B2550) else Brand.CardAmbient
    val spotTint = if (isProminent) Color(0x221B2550) else Brand.CardSpot

    val unreadDotColor = if (isMuted) Color(0xFFA8AEBC) else Brand.Navy
    val unreadHaloColor = if (isMuted) Color(0x26A8AEBC) else Brand.Lavender.copy(alpha = 0.42f)
    val unreadTimeColor = if (isMuted) Brand.Muted else Brand.Navy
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
        // 底层：未读卡右滑露出的品牌淡紫冷靛「标为已读」底板
        if (dragX.value > 2f) {
            val ready = dragX.value >= thresholdPx
            val bgAlpha = (dragX.value / thresholdPx).coerceIn(0f, 1f)
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .background(Brand.LavenderSoft.copy(alpha = bgAlpha))
                    .padding(start = 18.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (ready) "✓ 松手标为已读" else "→ 右滑标已读",
                    fontSize = 12.5.sp,
                    fontWeight = if (ready) FontWeight.SemiBold else FontWeight.Medium,
                    color = Brand.Navy.copy(alpha = if (ready) 1f else 0.65f)
                )
            }
        }

        // 前景：克制纯白全宽卡（运行中仅以上边框从左到右轻度冷靛流光表达，零多余状态词）
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = dragX.value }
                .then(
                    if (shadowElev > 0.dp) {
                        Modifier.shadow(
                            elevation = shadowElev,
                            shape = shape,
                            ambientColor = ambientTint,
                            spotColor = spotTint
                        )
                    } else Modifier
                )
                .clip(shape)
                .background(cardBg)
                .border(borderWidth, borderColor, shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpen
                )
        ) {
            // 运行中专属：上边框从左到右轻度冷靛流光（伴随极柔顶部微光晕，自然融进圆角顶棱）
            if (isRunning) {
                TopBorderIndigoGlint(
                    phase = topGlintPhase,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(6.dp)
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 38dp 圆形头像 + 陶瓷模型标识微章（垂直居中，消灭底部空洞）
                AgentAvatar(agent = agent, fallbackName = agentName, size = 38.dp, badgeSurfaceColor = Color.White)

                Spacer(Modifier.width(10.5.dp))

                Column(Modifier.weight(1f)) {
                    // 第 1 行：会话标题 + 可选「当前」微标 + 右上角时间/未读点
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stripMentionProtocolForDisplay(session.title).ifEmpty { "新对话" },
                            fontSize = 14.5.sp,
                            fontWeight = if (isProminent) FontWeight.SemiBold else FontWeight.Medium,
                            color = Brand.Ink,
                            letterSpacing = (-0.15).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                            modifier = Modifier.weight(1f)
                        )
                        if (isCurrent) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "当前",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Navy,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Brand.LavenderSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        }
                        Spacer(Modifier.width(7.dp))
                        if (isUnread) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .size(11.dp)
                                            .background(unreadHaloColor, CircleShape)
                                    )
                                    Box(
                                        Modifier
                                            .size(6.5.dp)
                                            .background(unreadDotColor, CircleShape)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    timeLabel(session.updatedAt),
                                    style = TextStyle(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = unreadTimeColor,
                                        fontFeatureSettings = "tnum",
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    )
                                )
                            }
                        } else {
                            Text(
                                timeLabel(session.updatedAt),
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    color = if (isRunning) Color(0xFF7B8396) else Brand.Subtle,
                                    fontFeatureSettings = "tnum",
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    // 第 2 行：智能体名与严格单行摘要/运行态合流
                    val displaySnippet = when {
                        preview.snippet.isNotEmpty() -> preview.snippet
                        isRunning -> ""
                        !preview.loaded -> "正在同步摘要…"
                        else -> "暂无对话内容"
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            agentName,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF848B99),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                            modifier = Modifier.widthIn(max = 110.dp)
                        )
                        if (isRunning) {
                            Spacer(Modifier.width(6.dp))
                            MiniIndigoSpinner(10.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "正在输入…",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF2B4BE6),
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            if (displaySnippet.isNotEmpty()) {
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    displaySnippet,
                                    fontSize = 12.sp,
                                    color = Color(0xFF8C93A2),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "·",
                                fontSize = 11.5.sp,
                                color = Color(0xFFC2C7D4),
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                displaySnippet,
                                fontSize = 12.5.sp,
                                color = if (isProminent) Brand.InkSoft else Color(0xFF555C6B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (!preview.thumbUrl.isNullOrEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    FeedMediaThumbnail(
                        api = api,
                        url = preview.thumbUrl,
                        count = preview.thumbCount
                    )
                }
            }
        }
    }
}

/** 卡片右侧 38dp 圆角实景缩略图（与左侧头像及双行文本等高，复用 MediaCache 内存+磁盘缓存，支持普通图片与 SVG）。 */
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

    val shape = RoundedCornerShape(9.dp)
    Box(
        Modifier
            .size(38.dp)
            .clip(shape)
            .background(Color(0xFFF0F2F6))
            .border(0.5.dp, Color(0x140C0D10), shape),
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
                    .padding(2.dp)
                    .clip(RoundedCornerShape(3.5.dp))
                    .background(Color(0x960C0D10))
                    .padding(horizontal = 3.5.dp, vertical = 0.5.dp)
            ) {
                Text(
                    "$count 图",
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    lineHeight = 10.sp
                )
            }
        }
    }
}

/** 运行态专属：上边框从左到右轻度品牌冷靛流光（全应用聊天/工作卡片统一复用，彻底替代绿色状态）。 */
@Composable
internal fun TopBorderIndigoGlint(
    phase: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val beamW = w * 0.44f
        val activeT = (phase / 0.78f).coerceIn(0f, 1f)
        val eased = FastOutSlowInEasing.transform(activeT)
        val edgeFade = when {
            phase > 0.78f -> 0f
            activeT < 0.12f -> activeT / 0.12f
            activeT > 0.88f -> (1f - activeT) / 0.12f
            else -> 1f
        }
        if (edgeFade > 0.01f) {
            val startX = -beamW + (w + beamW) * eased
            val endX = startX + beamW
            val glowLayers = arrayOf(
                2.4.dp.toPx() to 0.13f,
                4.0.dp.toPx() to 0.055f,
                5.6.dp.toPx() to 0.02f
            )
            for ((gy, ga) in glowLayers) {
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Brand.Lavender.copy(alpha = ga * edgeFade),
                            Brand.Navy.copy(alpha = ga * 1.05f * edgeFade),
                            Brand.Lavender.copy(alpha = ga * 0.85f * edgeFade),
                            Color.Transparent
                        ),
                        startX = startX,
                        endX = endX
                    ),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 1.8.dp.toPx()
                )
            }
            val lineY = 0.9.dp.toPx()
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Brand.Lavender.copy(alpha = 0.55f * edgeFade),
                        Brand.Navy.copy(alpha = 0.78f * edgeFade),
                        Color(0xFF8F9FCC).copy(alpha = 0.52f * edgeFade),
                        Color.Transparent
                    ),
                    startX = startX,
                    endX = endX
                ),
                start = Offset(0f, lineY),
                end = Offset(w, lineY),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
internal fun AnimatedTopBorderIndigoGlint(
    phaseOffset: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val tr = rememberInfiniteTransition(label = "cardTopGlint")
    val raw by tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gPhase"
    )
    TopBorderIndigoGlint(phase = (raw + phaseOffset) % 1f, modifier = modifier)
}
