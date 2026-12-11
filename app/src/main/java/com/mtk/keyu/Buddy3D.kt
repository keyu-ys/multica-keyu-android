package com.mtk.keyu

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** 轻机械触觉反馈（分段切换、复制等）。 */
fun android.view.View.tickHaptic(strong: Boolean = false) {
    val code = when {
        strong && android.os.Build.VERSION.SDK_INT >= 30 -> HapticFeedbackConstants.CONFIRM
        strong -> HapticFeedbackConstants.KEYBOARD_TAP
        android.os.Build.VERSION.SDK_INT >= 34 -> HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        else -> HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(code)
}

/**
 * 顶部精密微胶囊提示（替代系统灰 Toast）：
 * 仅在操作确认瞬间轻柔弹出，1.5s 后自动收起。
 */
enum class MicroToastIcon { CHECK, ORB, MUTE, UNMUTE, ARCHIVE, INFO }

data class MicroToastMsg(
    val id: Long,
    val text: String,
    val icon: MicroToastIcon = MicroToastIcon.CHECK,
    val danger: Boolean = false,
)

@Composable
fun MicroToastHost(modifier: Modifier = Modifier) {
    val current = AppState.microToast.value
    LaunchedEffect(current?.id) {
        if (current != null) {
            delay(1550L)
            if (AppState.microToast.value?.id == current.id) {
                AppState.microToast.value = null
            }
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 10.dp, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = current != null,
            enter = fadeIn(tween(180)) +
                slideInVertically(spring(dampingRatio = 0.78f, stiffness = 520f)) { -it / 2 } +
                scaleIn(spring(dampingRatio = 0.78f, stiffness = 520f), initialScale = 0.92f),
            exit = fadeOut(tween(160)) +
                slideOutVertically(tween(180)) { -it / 3 } +
                scaleOut(tween(160), targetScale = 0.94f)
        ) {
            val msg = current ?: return@AnimatedVisibility
            val iconTint = when {
                msg.danger -> Color(0xFFFF7B72)
                msg.icon == MicroToastIcon.CHECK -> Color.White
                else -> Brand.Lavender
            }
            Row(
                Modifier
                    .shadow(8.dp, CircleShape, clip = false, ambientColor = Color(0x240C0D10), spotColor = Color(0x300C0D10))
                    .clip(CircleShape)
                    .background(Color(0xFF181B24))
                    .border(0.6.dp, Color(0x1FFFFFFF), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                when (msg.icon) {
                    MicroToastIcon.CHECK -> AppIcons.Check(iconTint, 13.5.dp)
                    MicroToastIcon.ORB -> AppIcons.FloatOrb(iconTint, filledCenter = true, size = 14.dp)
                    MicroToastIcon.MUTE -> AppIcons.BellOff(iconTint, 14.dp)
                    MicroToastIcon.UNMUTE -> AppIcons.Bell(iconTint, 14.dp)
                    MicroToastIcon.ARCHIVE -> AppIcons.ArchiveBox(iconTint, 14.dp)
                    MicroToastIcon.INFO -> AppIcons.Info(iconTint, 14.dp)
                }
                Text(
                    msg.text,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 扁平克制的双段弹簧滑块（用于顶栏「聊天 / 工作」与工作筛选「与我相关 / 全部」）：
 * - [progress] 支持 0f..1f 连续联动（直接绑定 HorizontalPager 偏移）或离散状态平滑弹簧插值。
 */
@Composable
fun SpringDualPill(
    progress: Float,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 19.dp,
    pad: Dp = 3.dp,
    containerColor: Color = Color(0xFFF2F3F7),
    glassBackdrop: LiquidGlassBackdropState? = null,
    glassScrollTick: (() -> Int)? = null,
    glassContentVersion: Int = 0,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    val p = progress.coerceIn(0f, 1f)
    val innerCorner = (cornerRadius - pad).coerceAtLeast(10.dp)
    val trackShape = RoundedCornerShape(cornerRadius)
    SubcomposeLayout(
        modifier
            .then(
                if (glassBackdrop != null) {
                    Modifier
                        .shadow(3.5.dp, trackShape, clip = false, ambientColor = Color(0x121B2550), spotColor = Color(0x181B2550))
                        .liquidGlassSurface(
                            backdrop = glassBackdrop,
                            shape = trackShape,
                            cornerRadiusDp = cornerRadius,
                            style = LiquidGlassStyle.ISLAND,
                            scrollTick = glassScrollTick,
                            contentVersion = glassContentVersion
                        )
                        .clip(trackShape)
                } else {
                    Modifier
                        .clip(trackShape)
                        .background(containerColor)
                }
            )
            .padding(pad)
    ) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leftPlaceable = subcompose("left", left).first().measure(loose)
        val rightPlaceable = subcompose("right", right).first().measure(loose)
        val h = maxOf(leftPlaceable.height, rightPlaceable.height)
        val totalW = leftPlaceable.width + rightPlaceable.width
        val thumbW = (leftPlaceable.width + (rightPlaceable.width - leftPlaceable.width) * p).roundToInt().coerceAtLeast(1)
        val thumbX = (leftPlaceable.width * p).roundToInt()

        val thumbPlaceable = subcompose("thumb") {
            Box(
                Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = if (glassBackdrop != null) 2.dp else 1.5.dp,
                        shape = RoundedCornerShape(innerCorner),
                        ambientColor = Color(0x14000000),
                        spotColor = Color(0x22000000)
                    )
                    .clip(RoundedCornerShape(innerCorner))
                    .background(if (glassBackdrop != null) Color.White.copy(alpha = 0.94f) else Color.White)
            )
        }.first().measure(Constraints.fixed(thumbW, h))

        layout(totalW, h) {
            thumbPlaceable.placeRelative(thumbX, 0)
            leftPlaceable.placeRelative(0, (h - leftPlaceable.height) / 2)
            rightPlaceable.placeRelative(leftPlaceable.width, (h - rightPlaceable.height) / 2)
        }
    }
}

/**
 * 等宽多段弹簧滑块（用于智能体设置页 服务商 / 思考深度 / 响应速度 / 调用权限）：
 * 纯白扁平质感，选中白块随弹簧阻尼丝滑滑动并给一记轻机械触觉。
 */
@Composable
fun SpringSegmentedTrack(
    items: List<Pair<String, String>>,
    selectedKey: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    if (items.isEmpty()) return
    val view = LocalView.current
    val compact = items.size >= 6
    val selIndex = items.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0)
    val animIndex by animateFloatAsState(
        targetValue = selIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "segThumb"
    )

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0xFFF1F2F6))
            .padding(3.dp)
    ) {
        val count = items.size
        val gap = 2.dp
        val itemW = (maxWidth - gap * (count - 1)) / count
        val offsetX = (itemW + gap) * animIndex

        Box(
            Modifier
                .offset(x = offsetX)
                .width(itemW)
                .height(33.dp)
                .shadow(
                    elevation = 1.5.dp,
                    shape = RoundedCornerShape(8.5.dp),
                    ambientColor = Color(0x16000000),
                    spotColor = Color(0x24000000)
                )
                .clip(RoundedCornerShape(8.5.dp))
                .background(Color.White)
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (key, label) ->
                val on = key == selectedKey
                Box(
                    Modifier
                        .weight(1f)
                        .height(33.dp)
                        .clip(RoundedCornerShape(8.5.dp))
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!on) {
                                view.tickHaptic()
                                onSelect(key)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        fontSize = if (compact) 11.5.sp else 12.5.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            on -> Brand.Ink
                            enabled -> Brand.Muted
                            else -> Brand.Subtle
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

data class TrackSegmentItem(
    val key: String,
    val label: String,
    val dotColor: Color? = null,
)

/**
 * 自适应可横向滑动的弹簧分段轨道（用于运行环境服务商、思考深度等项数与字长变化大的场景）：
 * - 项数少、总宽未超容器时：按内容自然宽度比例撑满轨道，均衡不空荡；
 * - 项数多或名称较长时：每项保持完整自然宽度、绝不截断成省略号，支持丝滑横向滑动并自动居中选中项，
 *   左右溢出边缘以同轨道冷雾色柔和渐隐提示可滑；滑动期间自动锁定外层抽屉横滑手势。
 */
@Composable
fun ScrollableSpringTrack(
    items: List<TrackSegmentItem>,
    selectedKey: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onHorizontalDragLock: (Boolean) -> Unit = {},
) {
    if (items.isEmpty()) return
    val view = LocalView.current
    val density = LocalDensity.current
    val hScroll = rememberScrollState()
    val selIndex = items.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    val trackBg = Color(0xFFF1F2F6)
    val itemHeight = 33.dp
    val gapDp = 2.dp

    var selectedBounds by remember(items) { mutableStateOf<Pair<Float, Float>?>(null) }
    var viewportPx by remember { mutableIntStateOf(0) }
    val thumbX = remember { Animatable(0f) }
    val thumbW = remember { Animatable(0f) }
    var snapped by remember(items) { mutableStateOf(false) }

    LaunchedEffect(selectedBounds) {
        val b = selectedBounds ?: return@LaunchedEffect
        val (tx, tw) = b
        if (!snapped) {
            thumbX.snapTo(tx)
            thumbW.snapTo(tw)
            snapped = true
        } else {
            launch { thumbX.animateTo(tx, spring(dampingRatio = 0.82f, stiffness = 480f)) }
            launch { thumbW.animateTo(tw, spring(dampingRatio = 0.82f, stiffness = 480f)) }
        }
        if (viewportPx > 0 && hScroll.maxValue > 0) {
            val target = (tx + tw / 2f - viewportPx / 2f).roundToInt().coerceIn(0, hScroll.maxValue)
            hScroll.animateScrollTo(target)
        }
    }

    DisposableEffect(Unit) {
        onDispose { onHorizontalDragLock(false) }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(trackBg)
            .padding(3.dp)
            .pointerInput(hScroll) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val scrollable = hScroll.maxValue > 0
                    if (scrollable) onHorizontalDragLock(true)
                    try {
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                        } while (ev.changes.any { it.pressed })
                    } finally {
                        if (scrollable) onHorizontalDragLock(false)
                    }
                }
            }
    ) {
        val availPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        if (viewportPx != availPx) viewportPx = availPx
        val heightPx = with(density) { itemHeight.roundToPx() }
        val gapPx = with(density) { gapDp.roundToPx() }

        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(hScroll)
            ) {
                SubcomposeLayout { _ ->
                    val count = items.size
                    // 1) 测量每一项的自然宽度（单行绝不截断）
                    val naturalWidths = IntArray(count)
                    items.forEachIndexed { idx, item ->
                        val m = subcompose("probe_$idx") {
                            SegmentItemContent(item = item, selected = idx == selIndex, enabled = enabled)
                        }.first()
                        naturalWidths[idx] = m.measure(Constraints(minHeight = heightPx, maxHeight = heightPx)).width
                    }

                    val totalGaps = gapPx * (count - 1).coerceAtLeast(0)
                    val naturalTotal = naturalWidths.sum() + totalGaps
                    val finalWidths = IntArray(count)
                    if (naturalTotal < availPx && count > 0) {
                        val extra = availPx - naturalTotal
                        val baseAdd = extra / count
                        val rem = extra % count
                        for (i in 0 until count) {
                            finalWidths[i] = naturalWidths[i] + baseAdd + if (i < rem) 1 else 0
                        }
                    } else {
                        for (i in 0 until count) finalWidths[i] = naturalWidths[i]
                    }

                    val xs = IntArray(count)
                    var curX = 0
                    for (i in 0 until count) {
                        xs[i] = curX
                        curX += finalWidths[i] + gapPx
                    }
                    val totalW = (if (count > 0) xs[count - 1] + finalWidths[count - 1] else availPx).coerceAtLeast(availPx)

                    val selX = xs[selIndex].toFloat()
                    val selW = finalWidths[selIndex].toFloat()
                    val nextBounds = selX to selW
                    if (selectedBounds != nextBounds) selectedBounds = nextBounds

                    val drawW = (if (snapped) thumbW.value else selW).roundToInt().coerceAtLeast(1)
                    val drawX = (if (snapped) thumbX.value else selX).roundToInt()

                    val thumbPlaceable = subcompose("thumb") {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .shadow(
                                    elevation = 1.5.dp,
                                    shape = RoundedCornerShape(8.5.dp),
                                    ambientColor = Color(0x16000000),
                                    spotColor = Color(0x24000000)
                                )
                                .clip(RoundedCornerShape(8.5.dp))
                                .background(Color.White)
                        )
                    }.first().measure(Constraints.fixed(drawW, heightPx))

                    val itemPlaceables = items.mapIndexed { idx, item ->
                        val on = idx == selIndex
                        subcompose("item_$idx") {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.5.dp))
                                    .clickable(
                                        enabled = enabled,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (!on) {
                                            view.tickHaptic()
                                            onSelect(item.key)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                SegmentItemContent(item = item, selected = on, enabled = enabled)
                            }
                        }.first().measure(Constraints.fixed(finalWidths[idx], heightPx))
                    }

                    layout(totalW, heightPx) {
                        thumbPlaceable.placeRelative(drawX, 0)
                        itemPlaceables.forEachIndexed { idx, p ->
                            p.placeRelative(xs[idx], 0)
                        }
                    }
                }
            }

            // 左右溢出柔和渐隐，提示可横向滑动
            if (hScroll.canScrollBackward) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(24.dp)
                        .height(itemHeight)
                        .background(
                            Brush.horizontalGradient(
                                0f to trackBg,
                                0.45f to trackBg.copy(alpha = 0.85f),
                                1f to Color.Transparent
                            )
                        )
                )
            }
            if (hScroll.canScrollForward) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(24.dp)
                        .height(itemHeight)
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                0.55f to trackBg.copy(alpha = 0.85f),
                                1f to trackBg
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun SegmentItemContent(
    item: TrackSegmentItem,
    selected: Boolean,
    enabled: Boolean,
) {
    Row(
        Modifier.padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (item.dotColor != null) {
            Box(
                Modifier
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(item.dotColor)
            )
        }
        Text(
            item.label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                selected -> Brand.Ink
                enabled -> Brand.Muted
                else -> Brand.Subtle
            },
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * 空态 3D 软萌小星灵：
 * - 白瓷淡紫柔光球体 + 顶光高光 + 悬浮阴影 + 头顶 3D 淡靛小珠 + 自然眨眼；
 * - 戳一下触发 Q 弹果冻压扁回弹、弯弯笑眼与小星芒轻闪。
 */
@Composable
fun BuddyMascot3D(
    modifier: Modifier = Modifier,
    size: Dp = 94.dp,
) {
    val view = LocalView.current
    var happy by remember { mutableStateOf(false) }
    var pokeTick by remember { mutableIntStateOf(0) }
    var blink by remember { mutableStateOf(false) }

    val scaleX = remember { Animatable(1f) }
    val scaleY = remember { Animatable(1f) }
    val sparkAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(3600L)
            if (!happy) {
                blink = true
                delay(120L)
                blink = false
            }
        }
    }

    LaunchedEffect(pokeTick) {
        if (pokeTick == 0) return@LaunchedEffect
        happy = true
        scaleX.animateTo(1.16f, tween(95, easing = FastOutSlowInEasing))
        scaleY.snapTo(0.82f)
        sparkAlpha.snapTo(1f)
        scaleX.animateTo(0.95f, spring(dampingRatio = 0.55f, stiffness = 560f))
        scaleY.animateTo(1.06f, spring(dampingRatio = 0.55f, stiffness = 560f))
        scaleX.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 420f))
        scaleY.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 420f))
        delay(820L)
        sparkAlpha.animateTo(0f, tween(240))
        happy = false
    }

    val inf = rememberInfiniteTransition(label = "buddyBob")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing)),
        label = "bobPhase"
    )
    val bobY = sin(phase) * 5.5f
    val shadowScale = 1f - (sin(phase) * 0.08f)

    Box(
        modifier = modifier
            .size(size + 30.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                view.tickHaptic(strong = true)
                pokeTick++
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w * 0.5f
            val cy = h * 0.50f + bobY.dp.toPx()
            val r = size.toPx() * 0.45f

            // 1. 底部柔和悬浮阴影
            val shW = r * 1.48f * shadowScale
            val shH = r * 0.30f * shadowScale
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x2E1B2550), Color(0x0B1B2550), Color.Transparent),
                    center = Offset(cx, h * 0.87f),
                    radius = shW * 0.55f
                ),
                topLeft = Offset(cx - shW * 0.5f, h * 0.87f - shH * 0.5f),
                size = Size(shW, shH)
            )

            // 2. 头顶 3D 淡靛小珠天线
            val antR = r * 0.165f
            val antY = cy - r * scaleY.value - antR * 0.85f - (if (happy) 2.5.dp.toPx() else 0f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Brand.Lavender, Brand.Navy),
                    center = Offset(cx - antR * 0.35f, antY - antR * 0.35f),
                    radius = antR * 1.55f
                ),
                radius = antR,
                center = Offset(cx, antY)
            )

            // 3. Soft-3D 瓷白淡紫球体本体
            val rx = r * scaleX.value
            val ry = r * 0.96f * scaleY.value
            val topLeft = Offset(cx - rx, cy - ry)
            val bodySize = Size(rx * 2f, ry * 2f)

            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFEEF1FA), Color(0xFFD6DDF2)),
                    center = Offset(cx - rx * 0.28f, cy - ry * 0.34f),
                    radius = rx * 1.55f
                ),
                topLeft = topLeft,
                size = bodySize
            )
            // 右下柔和淡紫环境反光
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x5A8EA0D6), Color.Transparent),
                    center = Offset(cx + rx * 0.42f, cy + ry * 0.54f),
                    radius = rx * 0.95f
                ),
                topLeft = topLeft,
                size = bodySize
            )
            // 左上柔和瓷面高光
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xEEFFFFFF), Color.Transparent),
                    center = Offset(cx - rx * 0.34f, cy - ry * 0.42f),
                    radius = rx * 0.52f
                ),
                topLeft = Offset(cx - rx * 0.64f, cy - ry * 0.70f),
                size = Size(rx * 0.72f, ry * 0.48f)
            )
            // 极细外轮廓稳住白底边界
            drawOval(
                color = Color(0x55C5CFE8),
                topLeft = topLeft,
                size = bodySize,
                style = Stroke(width = 1.dp.toPx())
            )

            // 4. 脸部表情（自然眨眼 / 戳中眯眼笑 + 淡粉腮红）
            val eyeOffset = rx * 0.31f
            val eyeY = cy + ry * 0.02f
            val blushColor = if (happy) Color(0x66F08A9E) else Color(0x3DF094A8)
            drawOval(
                color = blushColor,
                topLeft = Offset(cx - eyeOffset - rx * 0.22f, eyeY + ry * 0.14f),
                size = Size(rx * 0.24f, ry * 0.13f)
            )
            drawOval(
                color = blushColor,
                topLeft = Offset(cx + eyeOffset - rx * 0.02f, eyeY + ry * 0.14f),
                size = Size(rx * 0.24f, ry * 0.13f)
            )

            val eyeStroke = 2.4.dp.toPx()
            if (happy) {
                for (sign in listOf(-1f, 1f)) {
                    val ex = cx + sign * eyeOffset
                    val arcW = rx * 0.25f
                    drawArc(
                        color = Color(0xFF161A26),
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(ex - arcW * 0.5f, eyeY - ry * 0.05f),
                        size = Size(arcW, ry * 0.22f),
                        style = Stroke(eyeStroke, cap = StrokeCap.Round)
                    )
                }
            } else if (blink) {
                for (sign in listOf(-1f, 1f)) {
                    val ex = cx + sign * eyeOffset
                    drawLine(
                        color = Color(0xFF161A26),
                        start = Offset(ex - rx * 0.11f, eyeY + ry * 0.03f),
                        end = Offset(ex + rx * 0.11f, eyeY + ry * 0.03f),
                        strokeWidth = 2.1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            } else {
                val ew = rx * 0.19f
                val eh = ry * 0.24f
                for (sign in listOf(-1f, 1f)) {
                    val ex = cx + sign * eyeOffset
                    drawOval(
                        color = Color(0xFF141824),
                        topLeft = Offset(ex - ew * 0.5f, eyeY - eh * 0.5f),
                        size = Size(ew, eh)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = ew * 0.22f,
                        center = Offset(ex - ew * 0.16f, eyeY - eh * 0.20f)
                    )
                }
            }

            // 5. 戳中后右上飘出的极简小星芒
            val sa = sparkAlpha.value
            if (sa > 0.02f) {
                val sx = cx + rx * 0.88f
                val sy = cy - ry * 0.78f - (1f - sa) * 6.dp.toPx()
                val sr = 6.5.dp.toPx()
                val p = Path().apply {
                    moveTo(sx, sy - sr)
                    quadraticTo(sx + sr * 0.16f, sy - sr * 0.16f, sx + sr, sy)
                    quadraticTo(sx + sr * 0.16f, sy + sr * 0.16f, sx, sy + sr)
                    quadraticTo(sx - sr * 0.16f, sy + sr * 0.16f, sx - sr, sy)
                    quadraticTo(sx - sr * 0.16f, sy - sr * 0.16f, sx, sy - sr)
                    close()
                }
                drawPath(p, Brand.Navy.copy(alpha = sa))
            }
        }
    }
}
