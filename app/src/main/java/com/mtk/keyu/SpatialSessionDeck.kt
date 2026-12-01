package com.mtk.keyu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 空间会话卡片预览摘要（由本地缓存或静默预热实时提炼）：
 * - 直接复用 [buildReplyDigest] 提取结论前置的核心结论与待决策条数；
 * - 无结构化结论时自动清理 Markdown 噪音，呈现干爽可读的最新回复切片。
 */
internal data class SpatialCardPreview(
    val userSnippet: String = "",
    val aiLead: String = "",
    val decisionCount: Int = 0,
    val loaded: Boolean = false,
)

private val SPATIAL_FENCE_RE = Regex("```[\\s\\S]*?```")
private val SPATIAL_IMG_RE = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
private val SPATIAL_LINK_RE = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
private val SPATIAL_MD_MARKS_RE = Regex("(?m)^\\s{0,3}(?:#{1,6}\\s+|[-*+]\\s+|\\d+\\.\\s+|>\\s+)")
private val SPATIAL_INLINE_FMT_RE = Regex("[*_`~]+")
private val SPATIAL_MULTI_WS_RE = Regex("\\s+")

private fun cleanSpatialText(raw: String, maxChars: Int): String {
    val cleaned = raw
        .replace(SPATIAL_FENCE_RE, " [代码/原型] ")
        .replace(SPATIAL_IMG_RE, " [图片] ")
        .replace(SPATIAL_LINK_RE, "$1")
        .replace(SPATIAL_MD_MARKS_RE, "")
        .replace(SPATIAL_INLINE_FMT_RE, "")
        .replace(SPATIAL_MULTI_WS_RE, " ")
        .trim()
    return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars).trimEnd() + "…"
}

private fun blocksToPreviewText(blocks: List<MdBlock>, maxChars: Int = 128): String {
    val sb = StringBuilder()
    for (b in blocks) {
        val part = when (b) {
            is MdBlock.Paragraph -> cleanSpatialText(b.text, maxChars)
            is MdBlock.ListItem -> cleanSpatialText(b.text, maxChars)
            is MdBlock.Quote -> cleanSpatialText(b.lines.joinToString(" "), maxChars)
            is MdBlock.Heading -> cleanSpatialText(b.text, 60)
            else -> ""
        }
        if (part.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append(" ")
            sb.append(part)
            if (sb.length >= maxChars) break
        }
    }
    val s = sb.toString().trim()
    return if (s.length <= maxChars) s else s.take(maxChars).trimEnd() + "…"
}

internal fun extractSpatialPreview(messages: List<Msg>): SpatialCardPreview {
    if (messages.isEmpty()) return SpatialCardPreview(loaded = true)
    val visible = messages.filter { it.messageKind != "wakeup" && it.content.isNotBlank() || it.atts.isNotEmpty() }
    val lastVisible = visible.lastOrNull()
    val lastUser = visible.lastOrNull { it.role == "user" }
    val lastAi = visible.lastOrNull { it.role != "user" }
    val awaitingUserDecision = lastVisible != null && lastVisible.role != "user"

    val userSnippet = lastUser?.let { m ->
        val txt = cleanSpatialText(m.content, 48)
        txt.ifEmpty { if (m.atts.isNotEmpty()) "[图片附件]" else "" }
    }.orEmpty()

    var aiLead = ""
    var decisionCount = 0
    if (lastAi != null) {
        val digest = runCatching { buildReplyDigest(lastAi.content) }.getOrNull()
        if (digest != null) {
            if (awaitingUserDecision) {
                decisionCount = digest.decisions.sumOf { it.options.size }
            }
            aiLead = blocksToPreviewText(digest.leadInlineBlocks, 132)
                .ifEmpty { blocksToPreviewText(digest.previewBlocks, 132) }
        }
        if (aiLead.isEmpty()) {
            aiLead = cleanSpatialText(lastAi.content, 132)
                .ifEmpty { if (lastAi.atts.isNotEmpty()) "发送了 ${lastAi.atts.size} 个附件" else "" }
        }
    }
    return SpatialCardPreview(
        userSnippet = userSnippet,
        aiLead = aiLead,
        decisionCount = decisionCount,
        loaded = true
    )
}

/**
 * 空间实景会话卡片流（方案 C 极致原生版）：
 * - 底部上拉跟手缩小进入，保持原侧边栏不变；
 * - 3D 轻透视弧线排列（焦点卡纯白前倾浮起，邻卡缩放倾角退让，带速度惯性与机械刻度震动）；
 * - 运行中卡片带翠绿柔光呼吸晕与微流光进度条；
 * - 未读卡片向上轻推即可就地标为已读（蓝点光晕消散），无需点进会话；
 * - 底端「书脊波浪头像条」支持拇指贴底左右摸滑，波浪放大并急速翻卡；
 * - 焦点卡与邻卡自动静默预热消息（只读缓存、不标已读），点卡无缝放大进入零闪跳。
 */
@Composable
internal fun SpatialSessionDeckOverlay(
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
    val visibleSessions = remember(sessions) { sessions.take(12) }
    if (visibleSessions.isEmpty()) return

    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val initialIdx = remember(currentSessionId, visibleSessions) {
        visibleSessions.indexOfFirst { it.id == currentSessionId }.coerceAtLeast(0)
    }

    val deckOffset = remember { Animatable(initialIdx.toFloat()) }
    var focusDragY by remember { mutableFloatStateOf(0f) }
    var lastTickIdx by remember { mutableIntStateOf(initialIdx) }
    var readThresholdHapticFired by remember { mutableStateOf(false) }

    // 每次重新进入空间时，对齐到当前会话
    LaunchedEffect(isInteractive, currentSessionId) {
        if (isInteractive) {
            val idx = visibleSessions.indexOfFirst { it.id == currentSessionId }.coerceAtLeast(0)
            deckOffset.snapTo(idx.toFloat())
            lastTickIdx = idx
            focusDragY = 0f
        }
    }

    // 卡片摘要缓存：先读本地 SQLite 毫秒出图，再对焦点及相邻卡静默拉新
    val previews = remember { mutableStateMapOf<String, SpatialCardPreview>() }
    val prefetchedStamps = remember { mutableStateMapOf<String, String>() }
    // 刚通过上推标为已读的会话 ID（驱动蓝点星光消散瞬态动画）
    val poppingReadIds = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(visibleSessions, spaceProgress > 0.05f) {
        if (spaceProgress <= 0.05f) return@LaunchedEffect
        val targets = visibleSessions.take(8)
        withContext(Dispatchers.IO) {
            targets.forEach { s ->
                val cached = LocalStore.loadChatMessages(scopeKey, s.id, 8)
                val pv = extractSpatialPreview(cached)
                withContext(Dispatchers.Main) {
                    if (previews[s.id] != pv) previews[s.id] = pv
                }
            }
        }
    }

    val focusedIdx = deckOffset.value.roundToInt().coerceIn(0, visibleSessions.lastIndex)

    // 焦点与左右相邻 1 张卡自动静默预热（只读更新缓存与卡面摘要，绝不标已读）
    LaunchedEffect(isInteractive, focusedIdx, visibleSessions) {
        if (!isInteractive) return@LaunchedEffect
        val indices = listOf(focusedIdx, focusedIdx + 1, focusedIdx - 1)
            .filter { it in visibleSessions.indices }
            .distinct()
        indices.forEach { idx ->
            val s = visibleSessions[idx]
            val stamp = s.updatedAt.ifEmpty { "v1" }
            if (prefetchedStamps[s.id] == stamp && previews[s.id]?.loaded == true) return@forEach
            launch {
                val fresh = runCatching { onPrefetchSession(s) }.getOrNull()
                if (!fresh.isNullOrEmpty()) {
                    previews[s.id] = extractSpatialPreview(fresh)
                    prefetchedStamps[s.id] = stamp
                } else if (previews[s.id] == null) {
                    val cached = withContext(Dispatchers.IO) { LocalStore.loadChatMessages(scopeKey, s.id, 8) }
                    previews[s.id] = extractSpatialPreview(cached)
                }
            }
        }
    }

    val unreadCount = visibleSessions.count { it.unread && it.id !in mutedSessions }
    val runningCount = visibleSessions.count { runningTasks.containsKey(it.id) }

    val latestSessions by rememberUpdatedState(visibleSessions)
    val latestOnSelect by rememberUpdatedState(onSelectSession)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnMarkRead by rememberUpdatedState(onMarkReadOnly)

    val stageAlpha = ((spaceProgress - 0.04f) / 0.72f).coerceIn(0f, 1f)
    val stageScale = 0.94f + 0.06f * stageAlpha

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF),
                        Color(0xFFF4F6FB),
                        Color(0xFFECF0F7)
                    )
                )
            )
            .graphicsLayer {
                alpha = stageAlpha
                scaleX = stageScale
                scaleY = stageScale
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 顶部极简空间头（不抢主视觉，右上角保留进入原有完整侧栏的入口）
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "活跃会话",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Brand.Ink,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(Modifier.height(2.dp))
                    val sub = buildString {
                        if (unreadCount > 0) append("$unreadCount 条未读")
                        if (runningCount > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("$runningCount 个运行中")
                        }
                        if (isEmpty()) append("共 ${visibleSessions.size} 个近期会话")
                    }
                    Text(sub, fontSize = 12.sp, color = Brand.Muted)
                }

                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White)
                        .border(0.8.dp, Color(0xFFE0E4EE), RoundedCornerShape(999.dp))
                        .clickable {
                            view.tickHaptic()
                            onOpenClassicDrawer()
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    Text(
                        "全部历史",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.InkSoft
                    )
                }
            }

            // 中下区：3D 空间透视卡片轨道（自然落在单手大拇指舒适区）
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(isInteractive) {
                        if (!isInteractive) return@pointerInput
                        val slop = viewConfiguration.touchSlop
                        val spacingPx = (size.width * 0.68f).coerceIn(210.dp.toPx(), 272.dp.toPx())
                        val markReadPx = 56.dp.toPx()
                        val dismissDownPx = 64.dp.toPx()

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var totalDx = 0f
                            var totalDy = 0f
                            var axis = 0 // 0=未锁, 1=水平切卡, 2=垂直推卡
                            val baseOffset = deckOffset.value
                            readThresholdHapticFired = false

                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    if (axis != 0) ch.consume()
                                    // 抬手落位
                                    val curList = latestSessions
                                    val maxIdx = (curList.size - 1).coerceAtLeast(0)
                                    val curFocus = deckOffset.value.roundToInt().coerceIn(0, maxIdx)

                                    when (axis) {
                                        1 -> {
                                            val vx = tracker.calculateVelocity().x
                                            val flingShift = when {
                                                vx < -420f -> 0.52f
                                                vx > 420f -> -0.52f
                                                totalDx < -40.dp.toPx() -> 0.35f
                                                totalDx > 40.dp.toPx() -> -0.35f
                                                else -> 0f
                                            }
                                            val target = (deckOffset.value + flingShift)
                                                .roundToInt()
                                                .coerceIn(0, maxIdx)
                                            scope.launch {
                                                deckOffset.animateTo(
                                                    target.toFloat(),
                                                    spring(
                                                        dampingRatio = 0.80f,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    )
                                                )
                                            }
                                        }
                                        2 -> {
                                            val s = curList.getOrNull(curFocus)
                                            if (focusDragY <= -markReadPx && s != null && s.unread) {
                                                view.tickHaptic(strong = true)
                                                poppingReadIds[s.id] = true
                                                latestOnMarkRead(s)
                                                scope.launch {
                                                    val anim = Animatable(focusDragY)
                                                    anim.animateTo(
                                                        0f,
                                                        spring(dampingRatio = 0.68f, stiffness = 460f)
                                                    ) { focusDragY = value }
                                                    kotlinx.coroutines.delay(220)
                                                    poppingReadIds.remove(s.id)
                                                }
                                            } else if (focusDragY >= dismissDownPx) {
                                                view.tickHaptic()
                                                focusDragY = 0f
                                                latestOnDismiss()
                                            } else {
                                                scope.launch {
                                                    val anim = Animatable(focusDragY)
                                                    anim.animateTo(
                                                        0f,
                                                        spring(dampingRatio = 0.75f, stiffness = 480f)
                                                    ) { focusDragY = value }
                                                }
                                            }
                                        }
                                    }
                                    break
                                }

                                val delta = ch.positionChange()
                                if (delta != Offset.Zero) {
                                    tracker.addPosition(ch.uptimeMillis, ch.position)
                                    totalDx += delta.x
                                    totalDy += delta.y

                                    if (axis == 0 && (abs(totalDx) > slop || abs(totalDy) > slop)) {
                                        axis = if (abs(totalDx) >= abs(totalDy)) 1 else 2
                                    }

                                    if (axis == 1) {
                                        ch.consume()
                                        val maxIdx = (latestSessions.size - 1).coerceAtLeast(0).toFloat()
                                        val raw = baseOffset - totalDx / spacingPx
                                        val damped = when {
                                            raw < 0f -> raw * 0.30f
                                            raw > maxIdx -> maxIdx + (raw - maxIdx) * 0.30f
                                            else -> raw
                                        }
                                        scope.launch { deckOffset.snapTo(damped) }
                                        val nearest = damped.roundToInt().coerceIn(0, maxIdx.toInt())
                                        if (nearest != lastTickIdx) {
                                            lastTickIdx = nearest
                                            view.tickHaptic()
                                        }
                                    } else if (axis == 2) {
                                        ch.consume()
                                        val nextY = if (totalDy < 0f) {
                                            (totalDy * 0.72f).coerceAtLeast(-116.dp.toPx())
                                        } else {
                                            (totalDy * 0.58f).coerceAtMost(96.dp.toPx())
                                        }
                                        focusDragY = nextY
                                        val s = latestSessions.getOrNull(
                                            deckOffset.value.roundToInt().coerceIn(0, latestSessions.lastIndex)
                                        )
                                        if (s?.unread == true && nextY <= -markReadPx && !readThresholdHapticFired) {
                                            readThresholdHapticFired = true
                                            view.tickHaptic()
                                        } else if (nextY > -markReadPx + 10.dp.toPx()) {
                                            readThresholdHapticFired = false
                                        }
                                    }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                val cardW = (maxWidth * 0.78f).coerceIn(264.dp, 316.dp)
                val cardH = (maxHeight * 0.84f).coerceIn(320.dp, 444.dp)
                val spacingPx = with(density) { (cardW * 0.86f).toPx() }
                val markReadPx = with(density) { 56.dp.toPx() }
                val cameraDist = 14f * density.density

                visibleSessions.forEachIndexed { idx, s ->
                    val diff = idx - deckOffset.value
                    val absD = abs(diff)
                    if (absD > 2.2f) return@forEachIndexed

                    val isFocus = idx == focusedIdx
                    val agent = agents.firstOrNull { it.id == s.agentId }
                    val isTyping = runningTasks.containsKey(s.id)
                    val isMuted = s.id in mutedSessions
                    val preview = previews[s.id] ?: SpatialCardPreview()

                    val scale = (1f - absD * 0.115f).coerceAtLeast(0.81f)
                    val rotY = (-diff * 8.5f).coerceIn(-16f, 16f)
                    val tx = diff * spacingPx
                    val ty = with(density) { (absD * 14f).dp.toPx() } + if (isFocus) focusDragY else 0f
                    val cardAlpha = (1f - absD * 0.34f).coerceIn(0.26f, 1f)
                    val showReadStamp = isFocus && s.unread && focusDragY <= -markReadPx

                    Box(
                        Modifier
                            .padding(bottom = 18.dp)
                            .zIndex(60f - absD * 12f)
                            .width(cardW)
                            .height(cardH)
                            .graphicsLayer {
                                translationX = tx
                                translationY = ty
                                scaleX = scale
                                scaleY = scale
                                rotationY = rotY
                                cameraDistance = cameraDist
                                alpha = cardAlpha
                                transformOrigin = TransformOrigin.Center
                            }
                    ) {
                        SpatialSessionCard(
                            session = s,
                            agent = agent,
                            preview = preview,
                            isFocus = isFocus,
                            isTyping = isTyping,
                            isMuted = isMuted,
                            isPoppingRead = poppingReadIds[s.id] == true,
                            showReadStamp = showReadStamp,
                            onClick = {
                                if (isFocus) {
                                    view.tickHaptic()
                                    latestOnSelect(s)
                                } else {
                                    view.tickHaptic()
                                    scope.launch {
                                        deckOffset.animateTo(
                                            idx.toFloat(),
                                            spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // 底端书脊波浪头像条（单手贴底一抹，波浪放大并急速翻卡）
            SpatialWaveAvatarDock(
                sessions = visibleSessions,
                agents = agents,
                focusedIdx = focusedIdx,
                mutedSessions = mutedSessions,
                runningTasks = runningTasks,
                onScrubTo = { targetIdx ->
                    if (targetIdx != lastTickIdx) {
                        lastTickIdx = targetIdx
                        view.tickHaptic()
                    }
                    scope.launch {
                        deckOffset.animateTo(
                            targetIdx.toFloat(),
                            spring(dampingRatio = 0.82f, stiffness = 520f)
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun SpatialSessionCard(
    session: Session,
    agent: Agent?,
    preview: SpatialCardPreview,
    isFocus: Boolean,
    isTyping: Boolean,
    isMuted: Boolean,
    isPoppingRead: Boolean,
    showReadStamp: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    val agentName = agent?.name.orEmpty().ifEmpty { "Multica" }

    // 惊喜 ①：运行中卡片的翠绿柔光呼吸光晕
    val breathTransition = rememberInfiniteTransition(label = "cardBreath")
    val breathPhase by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathPhase"
    )
    val shimmerPhase by breathTransition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(1450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerPhase"
    )

    val borderColor = when {
        isTyping -> Brand.Success.copy(alpha = 0.22f + breathPhase * 0.28f)
        isFocus -> Color(0xFFD5DCF0)
        else -> Brand.Border
    }
    val borderWidth = if (isTyping) (1.2f + breathPhase * 0.9f).dp else if (isFocus) 1.1.dp else 0.8.dp
    val shadowElev = when {
        isTyping && isFocus -> (16f + breathPhase * 6f).dp
        isFocus -> 16.dp
        else -> 6.dp
    }
    val spotTint = when {
        isTyping -> Color(0x3D1E8E5A)
        isFocus -> Color(0x281B2550)
        else -> Color(0x180C0D10)
    }

    Box(
        Modifier
            .fillMaxSize()
            .shadow(
                elevation = shadowElev,
                shape = shape,
                ambientColor = spotTint,
                spotColor = spotTint
            )
            .clip(shape)
            .background(Color.White)
            .border(borderWidth, borderColor, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        Column(Modifier.fillMaxSize()) {
            // 卡片顶部：头像 + 标题 + 智能体名与时间 + 未读/运行态圆点
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(name = agentName, avatarUrl = agent?.avatarUrl, size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        session.title.ifEmpty { "新对话" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Brand.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "$agentName · ${timeLabel(session.updatedAt)}",
                        fontSize = 11.5.sp,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                when {
                    isTyping -> {
                        Box(
                            Modifier
                                .size(8.dp)
                                .graphicsLayer {
                                    val s = 0.82f + breathPhase * 0.36f
                                    scaleX = s
                                    scaleY = s
                                    alpha = 0.65f + breathPhase * 0.35f
                                }
                                .background(Brand.Success, CircleShape)
                        )
                    }
                    session.unread || isPoppingRead -> {
                        Box(
                            Modifier
                                .size(9.dp)
                                .graphicsLayer {
                                    if (isPoppingRead) {
                                        scaleX = 1.9f
                                        scaleY = 1.9f
                                        alpha = 0f
                                    }
                                }
                                .background(
                                    if (isMuted) Color(0xFFC2C7D2) else Brand.Navy,
                                    CircleShape
                                )
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0xFFF1F3F8), thickness = 0.7.dp)

            // 卡片中部：真实对话切片 + 核心结论柔灰块
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (preview.userSnippet.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Box(
                            Modifier
                                .widthIn(max = 220.dp)
                                .clip(
                                    RoundedCornerShape(
                                        topStart = 14.dp,
                                        topEnd = 14.dp,
                                        bottomStart = 14.dp,
                                        bottomEnd = 4.dp
                                    )
                                )
                                .background(Brand.LavenderSoft)
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        ) {
                            Text(
                                preview.userSnippet,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = Brand.InkSoft,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 核心结论 / 实时推进区块
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(15.dp))
                        .background(Color(0xFFF6F7FA))
                        .padding(horizontal = 13.dp, vertical = 11.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (isTyping) "● 正在推进" else "✦ 最新结论",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isTyping) Brand.Success else Brand.Navy
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    val bodyText = when {
                        preview.aiLead.isNotEmpty() -> preview.aiLead
                        isTyping -> "智能体正在整理回复，片刻即达…"
                        !preview.loaded -> "正在同步最新内容…"
                        else -> "暂无回复记录，点击进入继续对话"
                    }
                    Text(
                        bodyText,
                        fontSize = 13.5.sp,
                        lineHeight = 21.sp,
                        color = if (preview.aiLead.isNotEmpty()) Brand.Ink else Brand.Muted,
                        maxLines = if (preview.decisionCount > 0) 4 else 6,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isTyping) {
                        Spacer(Modifier.height(10.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFE4F2EB))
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

                if (preview.decisionCount > 0) {
                    Spacer(Modifier.weight(1f, fill = false))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brand.LavenderSoft)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "待决策 · ${preview.decisionCount} 项",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy
                        )
                        Text(
                            "点卡直达 →",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Navy.copy(alpha = 0.72f)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0xFFF3F5F9), thickness = 0.7.dp)

            // 卡片底栏：极简状态与单手手势提示
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    when {
                        isTyping -> "后台生成中"
                        session.unread -> "未读消息"
                        else -> "已读"
                    },
                    fontSize = 11.5.sp,
                    color = if (isTyping) Brand.Success else Brand.Subtle,
                    fontWeight = if (isTyping) FontWeight.Medium else FontWeight.Normal
                )
                Text(
                    if (session.unread) "↑ 上推标已读" else "点按进入",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (session.unread) Brand.Navy.copy(alpha = 0.78f) else Brand.Subtle
                )
            }
        }

        // 惊喜 ②：上推达到阈值时居中浮出的实色确认徽章
        AnimatedVisibility(
            visible = showReadStamp,
            enter = fadeIn(tween(130)) + scaleIn(initialScale = 0.86f, animationSpec = tween(140)),
            exit = fadeOut(tween(110)) + scaleOut(targetScale = 0.88f, animationSpec = tween(110)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                Modifier
                    .shadow(10.dp, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brand.Navy)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    "✓ 松手标为已读",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}

/**
 * 惊喜 ③：底端书脊波浪头像条
 * 大拇指贴底左右摸滑时，指尖附近头像如微缩 Dock 般柔顺放大浮起，上方大卡片实时跟手速翻。
 */
@Composable
private fun SpatialWaveAvatarDock(
    sessions: List<Session>,
    agents: List<Agent>,
    focusedIdx: Int,
    mutedSessions: Set<String>,
    runningTasks: Map<String, String>,
    onScrubTo: (Int) -> Unit,
) {
    // 最多显示 7 个头像窗口，会话更多时以当前焦点为圆心滑动展示，绝不拥挤
    val maxVisible = 7
    val windowStart = remember(focusedIdx, sessions.size) {
        if (sessions.size <= maxVisible) 0
        else (focusedIdx - maxVisible / 2).coerceIn(0, sessions.size - maxVisible)
    }
    val windowEnd = (windowStart + maxVisible).coerceAtMost(sessions.size)
    val dockItems = remember(sessions, windowStart, windowEnd) {
        (windowStart until windowEnd).map { it to sessions[it] }
    }

    val centersX = remember { mutableStateMapOf<Int, Float>() }
    var scrubX by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    val waveRadiusPx = with(density) { 68.dp.toPx() }
    val latestDockItems by rememberUpdatedState(dockItems)
    val latestOnScrubTo by rememberUpdatedState(onScrubTo)

    val focusedSession = sessions.getOrNull(focusedIdx)
    val focusedAgent = focusedSession?.let { s -> agents.firstOrNull { it.id == s.agentId } }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 胶囊背景独立在底层绘制，头像行不裁切，波浪放大浮起时可优雅探出胶囊上沿，彻底消除顶边切平
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .matchParentSize()
                    .shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(999.dp),
                        ambientColor = Color(0x1E1B2550),
                        spotColor = Color(0x241B2550)
                    )
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White)
                    .border(0.8.dp, Color(0xFFE0E5F0), RoundedCornerShape(999.dp))
            )
            Row(
                Modifier
                    .pointerInput(Unit) {
                        fun pickNearest(x: Float) {
                            val items = latestDockItems
                            if (items.isEmpty()) return
                            var bestGlobalIdx = items.first().first
                            var bestDist = Float.MAX_VALUE
                            items.forEach { (globalIdx, _) ->
                                val cx = centersX[globalIdx] ?: return@forEach
                                val d = abs(x - cx)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestGlobalIdx = globalIdx
                                }
                            }
                            latestOnScrubTo(bestGlobalIdx)
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            scrubX = down.position.x
                            pickNearest(down.position.x)
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    scrubX = null
                                    break
                                }
                                if (ch.positionChange() != Offset.Zero) {
                                    ch.consume()
                                    scrubX = ch.position.x
                                    pickNearest(ch.position.x)
                                }
                            }
                        }
                    }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
            dockItems.forEach { (globalIdx, s) ->
                val a = agents.firstOrNull { it.id == s.agentId }
                val aName = a?.name.orEmpty().ifEmpty { "M" }
                val isSelected = globalIdx == focusedIdx
                val isTyping = runningTasks.containsKey(s.id)
                val isMuted = s.id in mutedSessions

                val cx = centersX[globalIdx]
                val waveBoost = if (scrubX != null && cx != null) {
                    (1f - abs(scrubX!! - cx) / waveRadiusPx).coerceIn(0f, 1f)
                } else 0f

                val targetScale = when {
                    scrubX != null -> 1f + waveBoost * 0.34f
                    isSelected -> 1.18f
                    else -> 0.94f
                }
                val targetLiftDp = when {
                    scrubX != null -> -waveBoost * 10f
                    isSelected -> -3.5f
                    else -> 0f
                }

                val animScale by animateFloatAsState(
                    targetValue = targetScale,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
                    label = "dockScale"
                )
                val animLiftDp by animateFloatAsState(
                    targetValue = targetLiftDp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
                    label = "dockLift"
                )

                Box(
                    Modifier
                        .size(34.dp)
                        .onGloballyPositioned { coords ->
                            centersX[globalIdx] = coords.positionInParent().x + coords.size.width / 2f
                        }
                        .graphicsLayer {
                            scaleX = animScale
                            scaleY = animScale
                            translationY = with(density) { animLiftDp.dp.toPx() }
                        }
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(
                                if (isSelected) {
                                    Modifier.border(1.6.dp, Brand.Navy, CircleShape)
                                } else Modifier
                            )
                            .padding(if (isSelected) 1.5.dp else 0.dp)
                    ) {
                        Avatar(name = aName, avatarUrl = a?.avatarUrl, size = 34.dp)
                    }
                    if (isTyping) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .padding(1.5.dp)
                                .background(Brand.Success, CircleShape)
                        )
                    } else if (s.unread) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .padding(1.5.dp)
                                .background(if (isMuted) Color(0xFFC2C7D2) else Brand.Navy, CircleShape)
                        )
                    }
                }
            }
        }
        }

        Spacer(Modifier.height(7.dp))
        Text(
            text = focusedSession?.let { s ->
                val aName = focusedAgent?.name.orEmpty()
                val title = s.title.ifEmpty { "新对话" }
                if (aName.isNotEmpty()) "$aName · $title" else title
            }.orEmpty(),
            fontSize = 11.5.sp,
            color = Brand.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}
