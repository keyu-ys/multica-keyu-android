package com.mtk.keyu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 素纸微霜 · 两段式渐进全屏详情阅读抽屉（回复精读 & 任务说明共用）：
 * - 第一档（初展 75% 轻览态）：保留 24dp 顶圆角、居中细把手与上方对话上下文，短内容扫两眼下拉即关；
 * - 无缝上推变形（75% → 100% 沉浸全屏）：在正文区或把手继续上滑时，手势 1:1 接管把抽屉平滑拉满全屏，
 *   顶圆角 24dp → 0dp 化直、状态栏避让自然撑开、把手淡出切为极简素纸顶栏（← 返回 + 标题 + 裸复制图标）；
 * - 多种单手关闭方式：任意态（75% 或 100%）均可 **向右滑动 1:1 跟手关闭**（自动避让内部宽表格/代码块横向滚动），
 *   也支持正文滑到顶继续下拉缩回/关闭、点左上角 ← 或系统返回键一键关闭。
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
        // 关闭系统默认暗幕，由下方自绘遮罩与抽屉高度/右滑进度 1:1 同步联动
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
                val dismissVertThresholdPx = with(density) { 92.dp.toPx() }
                val leftEdgeSwipePx = with(density) { 38.dp.toPx() }

                val topPx = remember(screenH) { Animatable(entryStartPx) }
                val entryAlpha = remember(screenH) { Animatable(0f) }
                val swipeX = remember(screenW) { Animatable(0f) }
                var dismissing by remember { mutableStateOf(false) }
                var wasFullBeforeDrag by remember { mutableStateOf(false) }

                LaunchedEffect(screenH) {
                    launch { entryAlpha.animateTo(1f, tween(160, easing = FastOutSlowInEasing)) }
                    topPx.animateTo(
                        targetValue = halfTopPx,
                        animationSpec = spring(dampingRatio = 0.88f, stiffness = 500f)
                    )
                }

                fun dismissDown() {
                    if (dismissing) return
                    dismissing = true
                    scope.launch {
                        launch { entryAlpha.animateTo(0f, tween(150)) }
                        topPx.animateTo(screenH, tween(175, easing = FastOutSlowInEasing))
                        onDismiss()
                    }
                }

                fun dismissRight() {
                    if (dismissing) return
                    dismissing = true
                    scope.launch {
                        launch { entryAlpha.animateTo(0f, tween(160)) }
                        swipeX.animateTo(screenW, tween(175, easing = FastOutSlowInEasing))
                        onDismiss()
                    }
                }

                fun settleVertical(velocityY: Float) {
                    if (dismissing) return
                    val cur = topPx.value
                    scope.launch {
                        when {
                            // 向上快甩或越过展开中点 → 丝滑弹到 100% 沉浸全屏
                            cur < halfTopPx && (velocityY < -620f || (velocityY <= 420f && cur < halfTopPx * 0.58f)) -> {
                                if (!wasFullBeforeDrag) view.tickHaptic()
                                wasFullBeforeDrag = true
                                topPx.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 460f))
                            }
                            // 下拉超阈值或半屏态向下快甩，或全屏猛力下拉 → 直接顺滑关闭
                            cur > halfTopPx + dismissVertThresholdPx ||
                                (cur > halfTopPx + 14f && velocityY > 820f) ||
                                velocityY > 2400f -> {
                                view.tickHaptic()
                                dismissDown()
                            }
                            // 回落至 75% 轻览态
                            else -> {
                                if (wasFullBeforeDrag && cur > 12f) view.tickHaptic()
                                wasFullBeforeDrag = false
                                topPx.animateTo(halfTopPx, spring(dampingRatio = 0.84f, stiffness = 460f))
                            }
                        }
                    }
                }

                // 1:1 嵌套滚动接管：向上滑先无缝把 75% 抽屉拉满 100% 全屏再滚正文；正文到顶继续下拉无缝缩回 75% / 关闭
                val verticalNested = remember(halfTopPx, screenH) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (source != NestedScrollSource.UserInput || swipeX.value > 1f || dismissing) {
                                return Offset.Zero
                            }
                            val cur = topPx.value
                            // 手指上推（available.y < 0）：抽屉尚未满屏时优先长高至 0f
                            if (available.y < 0f && cur > 0.5f) {
                                val next = (cur + available.y).coerceAtLeast(0f)
                                val delta = next - cur
                                scope.launch { topPx.snapTo(next) }
                                return Offset(0f, delta)
                            }
                            // 已经拉低过 75% 时，继续上下拖动完全由抽屉接管
                            if (cur > halfTopPx + 0.5f) {
                                val next = (cur + available.y).coerceIn(0f, screenH)
                                val delta = next - cur
                                scope.launch { topPx.snapTo(next) }
                                return Offset(0f, delta)
                            }
                            return Offset.Zero
                        }

                        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                            if (source != NestedScrollSource.UserInput || swipeX.value > 1f || dismissing) {
                                return Offset.Zero
                            }
                            // 正文滚到顶后继续下拉（available.y > 0）：无缝转为抽屉下滑（100% → 75% → 关闭）
                            if (available.y > 0f && bodyScroll.value == 0) {
                                val cur = topPx.value
                                val next = (cur + available.y).coerceIn(0f, screenH)
                                val delta = next - cur
                                if (delta != 0f) {
                                    scope.launch { topPx.snapTo(next) }
                                    return Offset(0f, delta)
                                }
                            }
                            return Offset.Zero
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            if (swipeX.value > 1f) return Velocity.Zero
                            val cur = topPx.value
                            // 已经处于 100% 全屏且向上轻滑/正常滚正文时完全放行给 bodyScroll
                            if (cur <= 0.5f && available.y <= 0f) return Velocity.Zero
                            if (cur > 0.5f && abs(cur - halfTopPx) > 1f) {
                                settleVertical(available.y)
                                return available
                            }
                            if (cur > halfTopPx + 0.5f) {
                                settleVertical(available.y)
                                return available
                            }
                            return Velocity.Zero
                        }

                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                            if (swipeX.value > 1f) return Velocity.Zero
                            val cur = topPx.value
                            if (cur > 0.5f && abs(cur - halfTopPx) > 1f) {
                                settleVertical(available.y)
                            } else if (cur <= 0.5f && bodyScroll.value == 0 && available.y > 1200f) {
                                settleVertical(available.y)
                            }
                            return Velocity.Zero
                        }
                    }
                }

                // 连续形变进度：expandP 0f(75%轻览) → 1f(100%全屏)
                val expandP = ((halfTopPx - topPx.value) / halfTopPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val dismissVertP = ((topPx.value - halfTopPx) / (screenH - halfTopPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
                val swipeRightP = (swipeX.value / screenW).coerceIn(0f, 1f)
                val scrimAlpha = (0.30f * entryAlpha.value * (1f - dismissVertP) * (1f - swipeRightP)).coerceIn(0f, 0.30f)

                val cornerDp = (24f * (1f - expandP)).coerceAtLeast(0f).dp
                // 四角统一半径（半屏态底边位于屏外、全屏态归零）：走硬件 Outline.setRoundRect，彻底规避 Android 10/鸿蒙非对称圆角 Path 裁切隐身 Bug
                val sheetShape = RoundedCornerShape(cornerDp)
                val halfExtraBottomDp = with(density) { halfTopPx.toDp() }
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

                // 渐进全屏阅读卡主体：恒定 fillMaxSize + 纯位移 offset(swipeX, topPx) 避免每帧重排 6000 字长文，120Hz 零卡顿
                Column(
                    Modifier
                        .fillMaxSize()
                        .offset { IntOffset(swipeX.value.roundToInt(), topPx.value.roundToInt()) }
                        .then(
                            if (swipeX.value > 1f) {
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
                                            val curX = swipeX.value
                                            if (curX > screenW * 0.22f || (curX > 24f && vx > 620f)) {
                                                view.tickHaptic()
                                                dismissRight()
                                            } else {
                                                scope.launch {
                                                    swipeX.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 520f))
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
                                                swipingRight = true
                                            }
                                        }
                                    }

                                    if (swipingRight) {
                                        change.consume()
                                        vx = delta.x * 1000f / dt
                                        val nextX = (swipeX.value + delta.x).coerceIn(0f, screenW)
                                        scope.launch { swipeX.snapTo(nextX) }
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
                    // 顶部自适应头区：75% 时为极简居中把手；上推至 100% 平滑变形为素纸极简顶栏（避让状态栏）
                    val headerTopPad = statusTopDp * expandP
                    val grabberAlpha = (1f - expandP * 2.1f).coerceIn(0f, 1f)
                    val fullBarAlpha = ((expandP - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    val headerContentH = 26.dp + 22.dp * expandP

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = headerTopPad)
                            .draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta ->
                                    if (dismissing) return@rememberDraggableState
                                    val next = (topPx.value + delta).coerceIn(0f, screenH)
                                    scope.launch { topPx.snapTo(next) }
                                },
                                onDragStopped = { vel -> settleVertical(vel) }
                            )
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(headerContentH),
                            contentAlignment = Alignment.Center
                        ) {
                            // 75% 轻览态居中细把手
                            if (grabberAlpha > 0.01f) {
                                Box(
                                    Modifier
                                        .graphicsLayer { alpha = grabberAlpha }
                                        .width(36.dp)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFD0D4E0))
                                )
                            }

                            // 100% 沉浸全屏态极简素纸顶栏（← 一步关闭 + 标题 + 裸复制图标）
                            if (fullBarAlpha > 0.01f) {
                                Row(
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { alpha = fullBarAlpha }
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = fullBarAlpha > 0.4f) {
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
                                                .clickable(enabled = fullBarAlpha > 0.4f) {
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
                            }
                        }

                        if (fullBarAlpha > 0.05f) {
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = Brand.Border.copy(alpha = fullBarAlpha)
                            )
                        }
                    }

                    // 杂志留白精排正文阅读区（上下柔化渐隐；半屏时底部补足可见区安全底距确保最末行可滑出）
                    val isSettledFull = expandP > 0.92f
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(bodyScroll)
                                .padding(
                                    start = 22.dp,
                                    end = 22.dp,
                                    top = 6.dp,
                                    bottom = if (isSettledFull) 38.dp else 38.dp + halfExtraBottomDp
                                )
                        ) {
                            Box(Modifier.fillMaxWidth()) {
                                content()
                            }
                        }
                        if (bodyScroll.value > 0) {
                            Box(
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(16.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.White,
                                            1f to Color.White.copy(alpha = 0f)
                                        )
                                    )
                            )
                        }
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
                    }
                }

                MicroToastHost()
            }
        }
    }
}
