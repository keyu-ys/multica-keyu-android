package com.mtk.keyu

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 素纸微霜 · 两段式渐进全屏详情阅读抽屉（回复精读 & 任务说明共用）：
 * - 全程同步状态更新（`mutableFloatStateOf` 直改，杜绝 120Hz 批处理触控下异步 `snapTo` 丢位移造成的发涩卡顿）；
 * - 第一档（初展 75% 轻览态）：保留 24dp 圆角与上方对话上下文；轻上滑（≥28dp 或轻快上甩）即顺滑弹至 100% 沉浸全屏；
 *   起点在 75% 态的整次上滑只完成升全屏并 100% 吸收惯性，正文稳停原位不滚飞，升满后下一滑再以原生 120Hz 自由滚正文；
 * - 任意态（75% / 100%）支持 1:1 同步右滑跟手关闭（自动避让宽表格/代码块横向滚动，左缘右滑必关），
 *   同时支持顶部下拉收起、左上角 ← 与系统返回键关闭。
 */
@Composable
internal fun ProgressiveDetailSheet(
    title: String,
    onDismiss: () -> Unit,
    onCopyAll: (() -> Unit)? = null,
    bodyScroll: ScrollState = rememberScrollState(),
    content: @Composable BoxScope.() -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val readerHGuard = remember { HorizontalGestureGuard() }

    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1400L)
            copied = false
        }
    }
    LaunchedEffect(AppState.openIssueReq.value) {
        if (AppState.openIssueReq.value != null) onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        val dlgView = LocalView.current
        androidx.compose.runtime.SideEffect {
            (dlgView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f)
        }
        val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

        CompositionLocalProvider(LocalHorizontalGuard provides readerHGuard) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val screenW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
                val screenH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
                val halfTopPx = screenH * 0.25f
                val entryStartPx = (halfTopPx + with(density) { 180.dp.toPx() }).coerceAtMost(screenH)
                val promoteUpPx = with(density) { 28.dp.toPx() }
                val demoteDownPx = with(density) { 64.dp.toPx() }
                val dismissVertThresholdPx = with(density) { 84.dp.toPx() }
                val leftEdgeSwipePx = with(density) { 38.dp.toPx() }

                // 同步可变状态：手势拖拽期间 100% 同步 1:1 更新，零异步协程丢帧/丢位移
                var topPx by remember(screenH) { mutableFloatStateOf(entryStartPx) }
                var swipeX by remember(screenW) { mutableFloatStateOf(0f) }
                var entryAlpha by remember(screenH) { mutableFloatStateOf(0f) }
                var dismissing by remember { mutableStateOf(false) }
                var settledStage by remember { mutableStateOf("half") } // "half" | "full"
                var lockBodyForThisGesture by remember { mutableStateOf(false) }
                var vertAnimJob by remember { mutableStateOf<Job?>(null) }
                var horizAnimJob by remember { mutableStateOf<Job?>(null) }

                fun cancelVertAnim() {
                    vertAnimJob?.cancel()
                    vertAnimJob = null
                }

                fun cancelHorizAnim() {
                    horizAnimJob?.cancel()
                    horizAnimJob = null
                }

                fun animateTopTo(target: Float, initialVelocity: Float = 0f, onEnd: (() -> Unit)? = null) {
                    cancelVertAnim()
                    val start = topPx
                    vertAnimJob = scope.launch {
                        animate(
                            initialValue = start,
                            targetValue = target,
                            initialVelocity = initialVelocity,
                            animationSpec = spring(dampingRatio = 0.88f, stiffness = 520f)
                        ) { v, _ -> topPx = v }
                        onEnd?.invoke()
                    }
                }

                LaunchedEffect(screenH) {
                    launch {
                        animate(0f, 1f, animationSpec = tween(150, easing = FastOutSlowInEasing)) { v, _ ->
                            entryAlpha = v
                        }
                    }
                    animateTopTo(halfTopPx)
                }

                fun dismissDown(initialVelocity: Float = 0f) {
                    if (dismissing) return
                    dismissing = true
                    cancelVertAnim()
                    val start = topPx
                    vertAnimJob = scope.launch {
                        launch {
                            animate(entryAlpha, 0f, animationSpec = tween(145)) { v, _ -> entryAlpha = v }
                        }
                        animate(
                            initialValue = start,
                            targetValue = screenH,
                            initialVelocity = initialVelocity.coerceAtLeast(0f),
                            animationSpec = tween(175, easing = FastOutSlowInEasing)
                        ) { v, _ -> topPx = v }
                        onDismiss()
                    }
                }

                fun dismissRight(initialVelocity: Float = 0f) {
                    if (dismissing) return
                    dismissing = true
                    cancelHorizAnim()
                    val start = swipeX
                    horizAnimJob = scope.launch {
                        launch {
                            animate(entryAlpha, 0f, animationSpec = tween(155)) { v, _ -> entryAlpha = v }
                        }
                        animate(
                            initialValue = start,
                            targetValue = screenW,
                            initialVelocity = initialVelocity.coerceAtLeast(0f),
                            animationSpec = tween(170, easing = FastOutSlowInEasing)
                        ) { v, _ -> swipeX = v }
                        onDismiss()
                    }
                }

                fun settleVertical(velocityY: Float) {
                    if (dismissing) return
                    val cur = topPx
                    when {
                        // 处于 75% 轻览态且手指有明显上推（≥28dp）或轻快向上甩（<-180px/s）→ 干脆弹满 100% 全屏
                        settledStage == "half" && (cur < halfTopPx - promoteUpPx || (cur < halfTopPx - 4f && velocityY < -180f)) -> {
                            view.tickHaptic()
                            settledStage = "full"
                            animateTopTo(0f, initialVelocity = velocityY.coerceIn(-1800f, 0f))
                        }
                        // 处于 100% 全屏态：只拉下来一点点（<64dp）且没快甩 → 回弹保持全屏
                        settledStage == "full" && cur < demoteDownPx && velocityY < 720f -> {
                            settledStage = "full"
                            animateTopTo(0f)
                        }
                        // 下拉越过关闭阈值，或半屏态向下快甩，或全屏态猛力下拉 → 直接关闭
                        cur > halfTopPx + dismissVertThresholdPx ||
                            (cur > halfTopPx + 14f && velocityY > 750f) ||
                            velocityY > 2100f -> {
                            view.tickHaptic()
                            dismissDown(velocityY)
                        }
                        // 其余情况稳稳停在 75% 轻览态
                        else -> {
                            if (settledStage == "full") view.tickHaptic()
                            settledStage = "half"
                            animateTopTo(halfTopPx)
                        }
                    }
                }

                // 1:1 同步嵌套滚动接管：起点在 75% 的整次上滑只完成升全屏并锁停正文；已满屏后再滑自由滚动正文
                val verticalNested = remember(halfTopPx, screenH) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (swipeX > 1f || dismissing) return Offset.Zero
                            val cur = topPx
                            // 方案 A：只要本次手势起点在 75% 轻览态，整次向上滑动（含越顶余量与残留惯性）
                            // 只负责 1:1 升至 100% 全屏，严格锁停正文 bodyScroll 不滚走
                            if (lockBodyForThisGesture && available.y < 0f) {
                                if (source == NestedScrollSource.UserInput) {
                                    cancelVertAnim()
                                    if (cur > 0f) {
                                        val next = (cur + available.y).coerceAtLeast(0f)
                                        topPx = next
                                        if (next <= 0.5f && settledStage != "full") {
                                            settledStage = "full"
                                            view.tickHaptic()
                                        }
                                    }
                                }
                                return Offset(0f, available.y)
                            }
                            if (source != NestedScrollSource.UserInput) {
                                return Offset.Zero
                            }
                            // 非半屏锁停态（如全屏微回弹途中继续上推）：先把剩余 topPx 归零，再放行正文滚动
                            if (available.y < 0f && cur > 0.5f) {
                                cancelVertAnim()
                                val next = (cur + available.y).coerceAtLeast(0f)
                                val delta = next - cur
                                topPx = next
                                if (next <= 0.5f && settledStage != "full") {
                                    settledStage = "full"
                                    view.tickHaptic()
                                }
                                return Offset(0f, delta)
                            }
                            // 已经拉低过 75% 时，继续上下拖动完全同步由抽屉接管
                            if (cur > halfTopPx + 0.5f) {
                                cancelVertAnim()
                                val next = (cur + available.y).coerceIn(0f, screenH)
                                val delta = next - cur
                                topPx = next
                                return Offset(0f, delta)
                            }
                            return Offset.Zero
                        }

                        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                            if (source != NestedScrollSource.UserInput || swipeX > 1f || dismissing) {
                                return Offset.Zero
                            }
                            // 正文滚到顶后继续下拉（available.y > 0）：同步无缝下拉（100% → 75% → 关闭）
                            if (available.y > 0f && bodyScroll.value == 0) {
                                cancelVertAnim()
                                val cur = topPx
                                val next = (cur + available.y).coerceIn(0f, screenH)
                                val delta = next - cur
                                if (delta != 0f) {
                                    topPx = next
                                    return Offset(0f, delta)
                                }
                            }
                            return Offset.Zero
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            if (swipeX > 1f || dismissing) return Velocity.Zero
                            val cur = topPx
                            // 方案 A：起点在 75% 轻览态的手势抬手时 100% 吸收惯性，正文稳停原位
                            if (lockBodyForThisGesture) {
                                if (cur <= 0.5f && available.y <= 720f) {
                                    settledStage = "full"
                                    topPx = 0f
                                } else {
                                    settleVertical(available.y)
                                }
                                return available
                            }
                            // 已处于 100% 全屏且向上滚正文：完全放行原生 120Hz 惯性滚动
                            if (cur <= 0.5f && available.y <= 0f) return Velocity.Zero
                            if (cur > 0.5f && abs(cur - halfTopPx) > 1f) {
                                settleVertical(available.y)
                                return available
                            }
                            return Velocity.Zero
                        }

                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                            val wasLocked = lockBodyForThisGesture
                            lockBodyForThisGesture = false
                            if (swipeX > 1f || dismissing || wasLocked) return Velocity.Zero
                            val cur = topPx
                            if (cur > 0.5f && abs(cur - halfTopPx) > 1f) {
                                settleVertical(available.y)
                            } else if (cur <= 0.5f && bodyScroll.value == 0 && available.y > 1000f) {
                                settleVertical(available.y)
                            }
                            return Velocity.Zero
                        }
                    }
                }

                // 连续形变进度：expandP 0f(75%轻览) → 1f(100%全屏)
                val expandP = ((halfTopPx - topPx) / halfTopPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val dismissVertP = ((topPx - halfTopPx) / (screenH - halfTopPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
                val swipeRightP = (swipeX / screenW).coerceIn(0f, 1f)
                val scrimAlpha = (0.30f * entryAlpha * (1f - dismissVertP) * (1f - swipeRightP)).coerceIn(0f, 0.30f)

                val cornerDp = (24f * (1f - expandP)).coerceAtLeast(0f).dp
                // 四角统一半径（半屏态底边位于屏外、全屏态归零）：走硬件 Outline.setRoundRect，规避 Android 10/鸿蒙非对称圆角裁切坑
                val sheetShape = RoundedCornerShape(cornerDp)
                val noFontPad = PlatformTextStyle(includeFontPadding = false)

                // 底层微暗遮罩（点击空白处关闭）
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0C0D10).copy(alpha = scrimAlpha))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { dismissDown() }
                        )
                )

                // 渐进全屏阅读卡主体：恒定 fillMaxSize + 纯位移 offset(swipeX, topPx) 零重排，120Hz 1:1 跟手
                Box(
                    Modifier
                        .fillMaxSize()
                        .offset { IntOffset(swipeX.roundToInt(), topPx.roundToInt()) }
                        .then(
                            if (swipeX > 1f) {
                                Modifier.shadow(
                                    elevation = 16.dp,
                                    shape = sheetShape,
                                    clip = false,
                                    ambientColor = Color(0x2212141C),
                                    spotColor = Color(0x2C12141C)
                                )
                            } else Modifier
                        )
                        .clip(sheetShape)
                        .background(Color.White)
                        .pointerInput(screenW) {
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                lockBodyForThisGesture = (settledStage == "half")
                                val isLeftEdge = down.position.x <= leftEdgeSwipePx
                                var totalDx = 0f
                                var totalDy = 0f
                                var swipingRight = false
                                var abandoned = false
                                var lastTs = down.uptimeMillis
                                var vx = 0f

                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.changedToUpIgnoreConsumed()) {
                                        if (swipingRight) {
                                            change.consume()
                                            val curX = swipeX
                                            if (curX > screenW * 0.22f || (curX > 24f && vx > 600f)) {
                                                view.tickHaptic()
                                                dismissRight(vx)
                                            } else {
                                                cancelHorizAnim()
                                                val startX = swipeX
                                                horizAnimJob = scope.launch {
                                                    animate(
                                                        initialValue = startX,
                                                        targetValue = 0f,
                                                        animationSpec = spring(dampingRatio = 0.84f, stiffness = 540f)
                                                    ) { v, _ -> swipeX = v }
                                                }
                                            }
                                        }
                                        break
                                    }
                                    val delta = change.positionChange()
                                    val dt = (change.uptimeMillis - lastTs).coerceAtLeast(1L)
                                    lastTs = change.uptimeMillis

                                    if (!swipingRight && !abandoned) {
                                        if (!isLeftEdge && readerHGuard.locked) {
                                            abandoned = true
                                        } else {
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (abs(totalDy) > slop && abs(totalDy) >= abs(totalDx)) {
                                                abandoned = true
                                            } else if (totalDx < -slop) {
                                                abandoned = true
                                            } else if (totalDx > slop * 1.25f && totalDx > abs(totalDy) * 1.35f) {
                                                cancelHorizAnim()
                                                swipingRight = true
                                            }
                                        }
                                    }

                                    if (swipingRight) {
                                        change.consume()
                                        vx = delta.x * 1000f / dt
                                        swipeX = (swipeX + delta.x).coerceIn(0f, screenW)
                                    }
                                }
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .nestedScroll(verticalNested)
                        .navigationBarsPadding()
                ) {
                    // 顶栏浮层渐显进度：前半段拖拽（expandP 0~0.55）保持 0 变化，绝不反推正文与手指对抗；
                    // 接近满屏时（0.55~1.0）丝滑切出素纸极简顶栏，正文以纯位移 offset 让出顶栏高度（零 6000 字重排）
                    val barRevealP = ((expandP - 0.55f) / 0.45f).coerceIn(0f, 1f)
                    val grabberAlpha = (1f - expandP * 2.4f).coerceIn(0f, 1f)
                    val fullHeaderExtraDp = (statusTopDp + 48.dp - 16.dp).coerceAtLeast(0.dp)
                    val fullHeaderExtraPx = with(density) { fullHeaderExtraDp.toPx() }
                    val contentShiftYPx = (fullHeaderExtraPx * barRevealP).roundToInt()

                    // 1. 杂志留白精排正文阅读区（padding 恒定不变，零动画帧重排；底部仅补偿全屏顶栏 offset + 32dp 呼吸留白）
                    DisableFocusAutoScroll {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .offset { IntOffset(0, contentShiftYPx) }
                                .verticalScroll(bodyScroll)
                                .padding(
                                    start = 22.dp,
                                    end = 22.dp,
                                    top = 30.dp,
                                    bottom = fullHeaderExtraDp + 32.dp
                                )
                        ) {
                            Box(Modifier.fillMaxWidth()) {
                                content()
                            }
                        }
                    }

                    // 2. 底部柔化渐隐
                    if (bodyScroll.canScrollForward) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(28.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = 0f),
                                        0.72f to Color.White.copy(alpha = 0.94f),
                                        1f to Color.White
                                    )
                                )
                        )
                    }

                    // 3. 75% 轻览态居中细把手（可直拖上下展开/收起）
                    if (grabberAlpha > 0.01f) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(28.dp)
                                .graphicsLayer { alpha = grabberAlpha }
                                .draggable(
                                    orientation = Orientation.Vertical,
                                    state = rememberDraggableState { delta ->
                                        if (dismissing) return@rememberDraggableState
                                        cancelVertAnim()
                                        topPx = (topPx + delta).coerceIn(0f, screenH)
                                    },
                                    onDragStopped = { vel -> settleVertical(vel) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFD0D4E0))
                            )
                        }
                    }

                    // 4. 100% 沉浸全屏素纸极简顶栏浮层（仅临近满屏时优雅浮现，同时支持向下拖回 75%/关闭）
                    if (barRevealP > 0.01f) {
                        Column(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .graphicsLayer { alpha = barRevealP }
                                .background(Color.White.copy(alpha = 0.98f))
                                .padding(top = statusTopDp)
                                .draggable(
                                    orientation = Orientation.Vertical,
                                    state = rememberDraggableState { delta ->
                                        if (dismissing) return@rememberDraggableState
                                        cancelVertAnim()
                                        topPx = (topPx + delta).coerceIn(0f, screenH)
                                    },
                                    onDragStopped = { vel -> settleVertical(vel) }
                                )
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = barRevealP > 0.5f) {
                                            view.tickHaptic()
                                            dismissDown()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "关闭",
                                        tint = Brand.Ink,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    title,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(platformStyle = noFontPad),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp)
                                )
                                if (onCopyAll != null) {
                                    val tint = if (copied) Brand.Navy else Color(0xFF8E96A8)
                                    Box(
                                        Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (copied) Brand.LavenderSoft else Color.Transparent)
                                            .clickable(enabled = barRevealP > 0.5f) {
                                                view.tickHaptic()
                                                onCopyAll()
                                                copied = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (copied) AppIcons.Check(tint, 15.dp) else AppIcons.CopyDoc(tint, 15.5.dp)
                                    }
                                } else {
                                    Box(Modifier.size(34.dp))
                                }
                            }
                            HorizontalDivider(thickness = 0.6.dp, color = Brand.Border)
                            if (bodyScroll.value > 0) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(12.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                0f to Color.White,
                                                1f to Color.White.copy(alpha = 0f)
                                            )
                                        )
                                )
                            }
                        }
                    }
                }

                MicroToastHost()
            }
        }
    }
}
