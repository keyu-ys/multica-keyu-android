package com.mtk.keyu

import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全局克制风格约定（新增界面一律沿用，勿手写行）：
 * - 每一行都有图标：统一 [ROW_ICON] 尺寸、同一列对齐，后接 [ROW_GAP]；
 * - 只放短标签，不加解释性小字；危险操作图标与文字同用 Brand.Danger。
 */
val ROW_ICON = 18.dp
val ROW_GAP = 12.dp

/**
 * 内容区横向手势优先锁：
 * 当手指落在可横向滑动/交互的内容区（宽表格、宽代码块、内联 HTML/Mermaid、横向图片条等）时，
 * 优先由内容区消费左右滑动并吞掉横向溢出，禁止外层侧边抽屉与顶栏分页抢占手势，同时保留纵向列表滚动。
 */
class HorizontalGestureGuard {
    var activeCount by mutableIntStateOf(0)
        private set
    val locked: Boolean get() = activeCount > 0

    fun acquire() { activeCount++ }
    fun release() { if (activeCount > 0) activeCount-- }
}

val LocalHorizontalGuard = compositionLocalOf<HorizontalGestureGuard?> { null }

/**
 * 声明当前区域在 [enabled] 为 true 时享有横向手势优先权：
 * 1. 吞掉子级横向滚动到边缘后的剩余横向位移/惯性（不影响纵向滚动），避免冒泡触发抽屉或切 Tab；
 * 2. 在手指按下期间锁定 [LocalHorizontalGuard]，阻止外层抽屉与横向翻页提前介入。
 */
fun Modifier.claimHorizontalGestures(enabled: Boolean = true): Modifier = composed {
    val guard = LocalHorizontalGuard.current
    val active by rememberUpdatedState(enabled)
    val absorber = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (active && available.x != 0f) Offset(available.x, 0f) else Offset.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                if (active && available.x != 0f) Velocity(available.x, 0f) else Velocity.Zero
        }
    }
    this
        .nestedScroll(absorber)
        .pointerInput(guard) {
            if (guard == null) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!active) return@awaitEachGesture
                var held = true
                guard.acquire()
                try {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val change = ev.changes.firstOrNull { it.id == down.id }
                        if (change == null || change.changedToUpIgnoreConsumed() || !change.pressed) break
                    }
                } finally {
                    if (held) {
                        held = false
                        guard.release()
                    }
                }
            }
        }
}

/** 底部操作卡的一行：图标 + 短标签。 */
@Composable
fun ActionRow(
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable (tint: Color) -> Unit,
) {
    val tint = if (danger) Brand.DangerText else Brand.Ink
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Brand.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(ROW_ICON), contentAlignment = Alignment.Center) { icon(tint) }
        Spacer(Modifier.width(ROW_GAP))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tint)
    }
}

/** 全站统一底部抽屉头部：16sp SemiBold 主标题 + 可选 12sp Muted 副标题 + 右侧圆底关闭钮或自定义操作。 */
@Composable
fun SheetHeaderBar(
    title: String,
    subtitle: String = "",
    onClose: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = BrandType.CaptionNum,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        if (onClose != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(30.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Brand.Surface)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** 底部操作卡：统一主标题 + 对象副标题 + 若干 [ActionRow]，行距统一。 */
@Composable
fun ActionSheetBody(
    title: String,
    heading: String = "操作选项",
    onClose: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SheetHeaderBar(
            title = heading,
            subtitle = title,
            onClose = onClose
        )
        Spacer(Modifier.height(2.dp))
        content()
    }
}

/** 设置类卡片里的行首图标位：固定尺寸方框居中，保证各行文字起点一致。 */
@Composable
fun RowLead(icon: @Composable () -> Unit) {
    Box(Modifier.size(ROW_ICON), contentAlignment = Alignment.Center) { icon() }
    Spacer(Modifier.width(ROW_GAP))
}

/**
 * 白底全屏 Dialog 内调用：把状态栏/导航栏图标切成深色，并按需清零系统默认 dimAmount，避免与自定义遮罩叠成双层死黑。
 */
@Composable
fun LightDialogSystemBars(clearDim: Boolean = true) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@SideEffect
        if (clearDim) {
            window.setDimAmount(0f)
        }
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }
}

/**
 * 暗顶幕浮层展开期间临时将状态栏文字/图标切为浅色（白色），收起或销毁时自动恢复深色图标，防止顶部黑幕压住黑字状态栏。
 */
@Composable
fun DarkStatusBarOverlayEffect(active: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, active) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        if (active) {
            controller?.isAppearanceLightStatusBars = false
        }
        onDispose {
            if (active) {
                controller?.isAppearanceLightStatusBars = true
            }
        }
    }
}

/**
 * 通用长内容折叠/展开容器：
 * - 短内容零额外装饰；超长内容默认收敛至 [collapsedMaxHeight] + 同底色柔和渐隐，点一下平滑展开/收起。
 */
@Composable
fun CollapsibleContentBox(
    collapsible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    fadeColor: Color,
    collapsedMaxHeight: Dp = 190.dp,
    expandLabel: String = "展开全文",
    collapseLabel: String = "收起",
    content: @Composable () -> Unit,
) {
    if (!collapsible) {
        content()
        return
    }
    Column(Modifier.animateContentSize()) {
        Box(
            Modifier.then(
                if (!expanded) Modifier
                    .heightIn(max = collapsedMaxHeight)
                    .clipToBounds()
                    .drawWithContent {
                        drawContent()
                        val fadeH = 52.dp.toPx().coerceAtMost(size.height)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to fadeColor.copy(alpha = 0f),
                                0.68f to fadeColor.copy(alpha = 0.92f),
                                1f to fadeColor,
                                startY = size.height - fadeH,
                                endY = size.height
                            ),
                            topLeft = Offset(0f, size.height - fadeH),
                            size = Size(size.width, fadeH)
                        )
                    }
                else Modifier
            )
        ) {
            content()
        }
        Row(
            Modifier
                .padding(top = 6.dp)
                .pressOutset(6.dp, 3.dp, RoundedCornerShape(8.dp), onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                if (expanded) collapseLabel else expandLabel,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Navy
            )
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = Brand.Navy,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 防闪烁骨架屏可见性控制：
 * - 加载在 [showDelayMs] 内完成时不闪骨架屏；
 * - 一旦显示骨架屏，至少保持 [minDwellMs] 再退出，避免 1~2 帧一闪而过。
 */
@Composable
fun rememberSmoothLoadingVisible(
    rawLoading: Boolean,
    showDelayMs: Long = 120L,
    minDwellMs: Long = 240L,
): Boolean {
    var visible by remember { mutableStateOf(false) }
    var shownAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(rawLoading) {
        if (rawLoading) {
            if (!visible) {
                delay(showDelayMs)
                shownAtMs = SystemClock.uptimeMillis()
                visible = true
            }
        } else if (visible) {
            val elapsed = SystemClock.uptimeMillis() - shownAtMs
            val wait = (minDwellMs - elapsed).coerceAtLeast(0L)
            if (wait > 0L) delay(wait)
            visible = false
        }
    }
    return visible
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val NoAutoScrollBringIntoViewSpec = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * 禁止仅读区域长按选字/聚焦时触发 BringIntoView 自动回拉滚动位置：
 * 长文使用 `SelectionContainer` 包裹时，长按底部文字若不屏蔽，焦点会尝试把整块容器顶边拉回视口，造成明显跳动。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun DisableFocusAutoScroll(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoAutoScrollBringIntoViewSpec,
        content = content
    )
}
