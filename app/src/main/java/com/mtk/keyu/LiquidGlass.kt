package com.mtk.keyu

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect

/**
 * 液态玻璃色调变体：浅晶亮底 / 深邃墨透 / 深靛提示态。
 */
enum class LiquidGlassTone {
    LIGHT,
    DARK,
    NAVY_ACCENT,
}

/**
 * 液态玻璃材质预设：采用「边缘高饱和透镜折射 + 中心防重影柔光提升」双区光学参数。
 */
enum class LiquidGlassStyle(
    val blurRadiusDp: Dp,
    val refractStrengthDp: Dp,
    val rimWidthDp: Dp,
    val satBoost: Float,
    val centerLift: Float,
) {
    CAPSULE(blurRadiusDp = 17.dp, refractStrengthDp = 20.dp, rimWidthDp = 14.dp, satBoost = 1.56f, centerLift = 0.48f),
    ORB(blurRadiusDp = 14.dp, refractStrengthDp = 16.dp, rimWidthDp = 12.dp, satBoost = 1.60f, centerLift = 0.34f),
    ISLAND(blurRadiusDp = 16.dp, refractStrengthDp = 16.dp, rimWidthDp = 12.dp, satBoost = 1.54f, centerLift = 0.46f),
    SHEET_BAR(blurRadiusDp = 17.dp, refractStrengthDp = 13.dp, rimWidthDp = 12.dp, satBoost = 1.46f, centerLift = 0.54f),
}

@Stable
class LiquidGlassBackdropState(val layer: GraphicsLayer) {
    var sourceOffsetInRoot by mutableStateOf(Offset.Zero)
    var sourceSize by mutableStateOf(IntSize.Zero)
    var hasRecorded by mutableStateOf(false)
}

@Composable
fun rememberLiquidGlassBackdrop(): LiquidGlassBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassBackdropState(layer) }
}

/**
 * 标记底层可滚动内容容器作为液态玻璃采样源：
 * 会在离屏图层内部先铺一层 100% 不透明 [backgroundColor]，保证白底普通文字经过模糊后不会出现 alpha=0 锐字穿透重影。
 */
fun Modifier.liquidGlassBackdropSource(
    state: LiquidGlassBackdropState,
    backgroundColor: Color = Color.White,
): Modifier =
    this
        .onGloballyPositioned { coords ->
            state.sourceOffsetInRoot = coords.positionInRoot()
            state.sourceSize = coords.size
        }
        .drawWithContent {
            val w = size.width.toInt()
            val h = size.height.toInt()
            if (w > 0 && h > 0) {
                state.layer.record(size = IntSize(w, h)) {
                    drawRect(color = backgroundColor)
                    this@drawWithContent.drawContent()
                }
                if (!state.hasRecorded) {
                    state.hasRecorded = true
                }
                drawLayer(state.layer)
            } else {
                drawRect(color = backgroundColor)
                drawContent()
            }
        }

/**
 * 原生真·液态玻璃容器修饰符：
 * - Android 13+（API 33+）：Opaque Backdrop 模糊 + AGSL 双区透镜折射（边缘凸透镜弯折与 RGB 微色散 + 中心防重影柔光提升）
 * - Android 12（API 31–32）：Opaque Backdrop GPU RenderEffect 穿透模糊 + 色彩饱和度提亮 + 中心抗重影高透雾层
 * - Android 10–11（API 29–30）：高对比透瓷基质 + 45° 双层光学棱边
 */
fun Modifier.liquidGlassSurface(
    backdrop: LiquidGlassBackdropState,
    shape: Shape,
    cornerRadiusDp: Dp,
    style: LiquidGlassStyle,
    scrollTick: (() -> Int)? = null,
    contentVersion: Int = 0,
    tone: LiquidGlassTone = LiquidGlassTone.LIGHT,
    enabled: Boolean = true,
): Modifier = composed {
    val density = LocalDensity.current
    val glassLayer = rememberGraphicsLayer()
    var myOffsetInRoot by remember { mutableStateOf(Offset.Zero) }
    var cachedKey by remember { mutableStateOf<GlassEffectKey?>(null) }
    var cachedEffect by remember { mutableStateOf<ComposeRenderEffect?>(null) }
    var cachedPathSize by remember { mutableStateOf(IntSize.Zero) }
    var cachedClipPath by remember { mutableStateOf<Path?>(null) }

    this
        .onGloballyPositioned { coords ->
            myOffsetInRoot = coords.positionInRoot()
        }
        .drawBehind {
            if (!enabled) return@drawBehind
            // 在 draw 阶段读取滚动位移与内容版本，保持 60/120fps 同步且不触发 Compose 重组
            scrollTick?.invoke()
            @Suppress("UNUSED_EXPRESSION")
            contentVersion

            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@drawBehind

            val intSz = IntSize(w.toInt(), h.toInt())
            val clipShapePath = if (cachedPathSize == intSz && cachedClipPath != null) {
                cachedClipPath!!
            } else {
                Path().apply {
                    when (val outline = shape.createOutline(size, layoutDirection, this@drawBehind)) {
                        is Outline.Generic -> addPath(outline.path)
                        is Outline.Rounded -> addRoundRect(outline.roundRect)
                        is Outline.Rectangle -> addRect(outline.rect)
                    }
                }.also {
                    cachedPathSize = intSz
                    cachedClipPath = it
                }
            }

            val supportsRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val hasBackdrop = supportsRenderEffect && backdrop.hasRecorded &&
                backdrop.sourceSize.width > 0 && backdrop.sourceSize.height > 0
            val isAgslActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasBackdrop

            if (hasBackdrop) {
                val blurPx = with(density) { style.blurRadiusDp.toPx() }.coerceAtLeast(1f)
                val cornerPx = with(density) { cornerRadiusDp.toPx() }.coerceIn(0f, minOf(w, h) * 0.5f)
                val refractPx = with(density) { style.refractStrengthDp.toPx() }
                val rimPx = with(density) { style.rimWidthDp.toPx() }
                val nextKey = GlassEffectKey(w.toInt(), h.toInt(), style, tone, cornerPx, blurPx, refractPx, rimPx)
                if (cachedKey != nextKey) {
                    cachedKey = nextKey
                    cachedEffect = buildGlassRenderEffect(nextKey)
                }

                val dx = myOffsetInRoot.x - backdrop.sourceOffsetInRoot.x
                val dy = myOffsetInRoot.y - backdrop.sourceOffsetInRoot.y
                glassLayer.clip = true
                glassLayer.renderEffect = cachedEffect
                glassLayer.record(size = IntSize(w.toInt(), h.toInt())) {
                    translate(left = -dx, top = -dy) {
                        drawLayer(backdrop.layer)
                    }
                }
            }

            clipPath(clipShapePath) {
                if (hasBackdrop) {
                    drawLayer(glassLayer)
                }

                drawCrystalTintAndRim(
                    w = w,
                    h = h,
                    cornerRadiusDp = cornerRadiusDp,
                    style = style,
                    tone = tone,
                    hasBackdrop = hasBackdrop,
                    isAgslActive = isAgslActive,
                )
            }
        }
}

/**
 * 独立液态玻璃覆盖层（用于无底层 Backdrop 采样的浮层控件：轻提示、预览页顶栏、暗夜看图控件、全局脉络底栏、充能舱迷你架等），
 * 统一外细冷框 + 内 45° 亮银高光倒角 + 顶部微镜面质感。
 */
fun Modifier.liquidGlassOverlay(
    shape: Shape,
    cornerRadiusDp: Dp,
    tone: LiquidGlassTone = LiquidGlassTone.LIGHT,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}
    val clipShapePath = Path().apply {
        when (val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
    onDrawBehind {
        clipPath(clipShapePath) {
            drawCrystalTintAndRim(
                w = w,
                h = h,
                cornerRadiusDp = cornerRadiusDp,
                style = LiquidGlassStyle.ISLAND,
                tone = tone,
                hasBackdrop = false,
                isAgslActive = false,
            )
        }
    }
}

/**
 * ScrollEdgeEffect 柔和边界渐隐层：
 * 用于主顶栏、工作筛选栏与底部输入大胶囊下方，预先柔化高速滚入高反差文字、同时彻底封死底部间隙防切半字露底。
 */
@Composable
fun LiquidGlassScrollEdgeFade(
    color: Color,
    topEdge: Boolean,
    height: Dp,
    solidEdgeFraction: Float = 0.42f,
    midAlpha: Float = 0.48f,
    modifier: Modifier = Modifier,
) {
    val f = solidEdgeFraction.coerceIn(0.05f, 0.90f)
    val mid = (f + (1f - f) * 0.46f).coerceIn(f + 0.02f, 0.96f)
    val brush = if (topEdge) {
        Brush.verticalGradient(
            0.00f to color,
            f to color.copy(alpha = 0.95f),
            mid to color.copy(alpha = midAlpha),
            1.00f to Color.Transparent
        )
    } else {
        Brush.verticalGradient(
            0.00f to Color.Transparent,
            (1f - mid) to color.copy(alpha = midAlpha),
            (1f - f) to color.copy(alpha = 0.98f),
            1.00f to color
        )
    }
    Box(modifier.background(brush))
}

/**
 * 探测当前系统与窗口策略是否支持跨窗景深模糊（Android 12+ 且未被省电/系统开关禁用）。
 */
fun supportsDialogWindowBlur(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val wm = ctx.getSystemService(WindowManager::class.java)
    return wm?.isCrossWindowBlurEnabled != false
}

/**
 * 为 Dialog / ModalBottomSheet 窗口开启底层系统景深模糊（FLAG_BLUR_BEHIND），
 * 同时清零窗口自带黑色 dimAmount，避免与 Compose 轻冷靛遮罩叠加发黑；
 * 支持 [fraction] 动态量化更新（用于抽屉下拉跟手渐隐，仅在整数像素变化时写 window 属性）。
 */
@Composable
fun ApplyDialogWindowBlur(blurBehindDp: Dp = 13.dp, fraction: Float = 1f) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val maxBlurPx = with(density) { blurBehindDp.toPx() }.coerceAtLeast(1f)
    val targetPx = (maxBlurPx * fraction.coerceIn(0f, 1f)).roundToInt().coerceAtLeast(0)
    var lastAppliedPx by remember(view) { mutableIntStateOf(-1) }

    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null && supportsDialogWindowBlur(ctx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setDimAmount(0f)
                val attrs = window.attributes
                attrs.blurBehindRadius = targetPx
                window.attributes = attrs
                lastAppliedPx = targetPx
            }
        }
        onDispose {
            if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    val attrs = window.attributes
                    attrs.blurBehindRadius = 0
                    window.attributes = attrs
                }
            }
        }
    }

    LaunchedEffect(view, targetPx) {
        if (lastAppliedPx == targetPx) return@LaunchedEffect
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null && supportsDialogWindowBlur(ctx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val attrs = window.attributes
                attrs.blurBehindRadius = targetPx
                window.attributes = attrs
                lastAppliedPx = targetPx
            }
        }
    }
}

/**
 * 统一液态玻璃底部 Sheet 材质外壳（drawWithCache 缓存几何路径与画刷，零每帧分配）：
 * - [tallReader] = false：四面悬空浮岛（86%~91% 冷白晶透 + 顶部高光带 + 45° 亮银冰靛双折棱）
 * - [tallReader] = true：长阅读/表单玻璃顶帽（顶部通透微晶 + 阅读区 96%~98% 高对比极简白纸芯，确保 HyperOS / 鸿蒙久读不糊字）
 */
fun Modifier.liquidGlassSheetShell(
    shape: Shape,
    cornerRadiusDp: Dp = 26.dp,
    tallReader: Boolean = false,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val clipShapePath = Path().apply {
        when (val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
    val rPx = cornerRadiusDp.toPx().coerceIn(0f, minOf(w, h) * 0.5f)
    val bottomR = if (tallReader) 0f else rPx

    val bodyBrush = if (tallReader) {
        Brush.verticalGradient(
            0.00f to Color(0xEBFFFFFF),
            0.14f to Color(0xF5FCFDFF),
            1.00f to Color(0xFAFFFFFF)
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color(0xE8FFFFFF), Color(0xDCF4F8FF)),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    val topGlowBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = if (tallReader) 0.44f else 0.50f),
        0.28f to Color.White.copy(alpha = 0.04f),
        1.00f to Color.Transparent
    )

    val outerStroke = 0.75.dp.toPx()
    val outerBottom = if (tallReader) h + outerStroke * 2f else (h - outerStroke * 0.5f).coerceAtLeast(outerStroke * 0.5f)
    val outerPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(outerStroke * 0.5f, outerStroke * 0.5f, w - outerStroke * 0.5f, outerBottom),
                topLeft = CornerRadius((rPx - outerStroke * 0.5f).coerceAtLeast(0f)),
                topRight = CornerRadius((rPx - outerStroke * 0.5f).coerceAtLeast(0f)),
                bottomRight = CornerRadius((bottomR - outerStroke * 0.5f).coerceAtLeast(0f)),
                bottomLeft = CornerRadius((bottomR - outerStroke * 0.5f).coerceAtLeast(0f)),
            )
        )
    }

    val rimWidth = 1.25.dp.toPx()
    val rimInset = outerStroke + rimWidth * 0.5f
    val rimBottom = if (tallReader) h + rimWidth * 2f else (h - rimInset).coerceAtLeast(rimInset)
    val rimPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(rimInset, rimInset, (w - rimInset).coerceAtLeast(rimInset), rimBottom),
                topLeft = CornerRadius((rPx - rimInset).coerceAtLeast(0f)),
                topRight = CornerRadius((rPx - rimInset).coerceAtLeast(0f)),
                bottomRight = CornerRadius((bottomR - rimInset).coerceAtLeast(0f)),
                bottomLeft = CornerRadius((bottomR - rimInset).coerceAtLeast(0f)),
            )
        )
    }
    val rimBrush = Brush.linearGradient(
        0.00f to Color.White.copy(alpha = 0.98f),
        0.25f to Color(0xFFB3C3F0).copy(alpha = 0.44f),
        0.52f to Color(0xFFE8EEFA).copy(alpha = 0.22f),
        0.78f to Color(0xFFAABCEB).copy(alpha = 0.36f),
        1.00f to Color.White.copy(alpha = 0.94f),
        start = Offset.Zero,
        end = Offset(w, if (tallReader) rPx * 3f else h)
    )
    val insetPad = 1.6.dp.toPx()
    val topLineBrush = Brush.horizontalGradient(
        0f to Color.Transparent,
        0.2f to Color.White.copy(alpha = 0.96f),
        0.8f to Color.White.copy(alpha = 0.96f),
        1f to Color.Transparent
    )
    val topLineStroke = 0.85.dp.toPx()

    onDrawBehind {
        clipPath(clipShapePath) {
            drawRect(brush = bodyBrush)
            drawRect(brush = topGlowBrush)
            drawPath(path = outerPath, color = Color(0x1E1B2550), style = Stroke(width = outerStroke))
            drawPath(path = rimPath, brush = rimBrush, style = Stroke(width = rimWidth))
            drawLine(
                brush = topLineBrush,
                start = Offset(rPx.coerceAtMost(w * 0.35f), insetPad),
                end = Offset((w - rPx).coerceAtLeast(w * 0.65f), insetPad),
                strokeWidth = topLineStroke
            )
        }
    }
}

/**
 * 底部玻璃 Sheet 形态：
 * - [FLOATING_ISLAND]：操作菜单、智能体切换、相册快选、目录雷达、机器关注等轻交互浮岛（四面悬空留呼吸边距）
 * - [TALL_READER]：精读抽屉、智能体设置、协作新建等长阅读/表单面板（玻璃顶帽 + 高对比阅读芯）
 */
enum class LiquidGlassSheetStyle {
    FLOATING_ISLAND,
    TALL_READER,
}

/**
 * 全站统一液态玻璃底部弹出面板：
 * 底层启用 Android 12+ 景深模糊，上层承载悬空玻璃浮岛或玻璃顶帽高对比阅读面板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidGlassModalSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    style: LiquidGlassSheetStyle = LiquidGlassSheetStyle.FLOATING_ISLAND,
    showDragHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ctx = LocalContext.current
    val hasWindowBlur = remember(ctx) { supportsDialogWindowBlur(ctx) }
    val sheetShape = remember(style) {
        if (style == LiquidGlassSheetStyle.FLOATING_ISLAND) {
            RoundedCornerShape(26.dp)
        } else {
            RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        scrimColor = if (hasWindowBlur) Color(0x28121930) else Color(0x4A000000),
        shape = RectangleShape,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        ApplyDialogWindowBlur(
            blurBehindDp = if (style == LiquidGlassSheetStyle.FLOATING_ISLAND) 13.dp else 9.dp
        )
        if (style == LiquidGlassSheetStyle.FLOATING_ISLAND) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = 16.dp,
                            shape = sheetShape,
                            ambientColor = Color(0x24141C3A),
                            spotColor = Color(0x30141C3A)
                        )
                        .liquidGlassSheetShell(sheetShape, 26.dp, tallReader = false)
                        .clip(sheetShape)
                ) {
                    if (showDragHandle) {
                        Box(
                            Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = 10.dp, bottom = 6.dp)
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color(0x301B2550))
                        )
                    }
                    content()
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = 16.dp,
                            shape = sheetShape,
                            ambientColor = Color(0x22141C3A),
                            spotColor = Color(0x2E141C3A)
                        )
                        .liquidGlassSheetShell(sheetShape, 26.dp, tallReader = true)
                        .clip(sheetShape)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                ) {
                    if (showDragHandle) {
                        Box(
                            Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = 10.dp, bottom = 6.dp)
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color(0x301B2550))
                        )
                    }
                    content()
                }
            }
        }
    }
}

/**
 * 待决策卡片专用「内透光液态玻璃托盘」（drawWithCache 缓存路径与画刷）：
 * 由于待决策嵌在纯白消息流内无底层文字可穿透，通过内部冷靛/冰蓝柔和焦散底光 + 通透冷白玻璃覆盖 + 顶缘弧形柔光 + 45° 双层折棱，
 * 让静态画布中也能呈现清晰一眼可辨的液态玻璃体积感。
 */
fun Modifier.liquidGlassCausticTray(
    shape: Shape = RoundedCornerShape(24.dp),
    cornerRadiusDp: Dp = 24.dp,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val clipShapePath = Path().apply {
        when (val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
    val rPx = cornerRadiusDp.toPx().coerceIn(0f, minOf(w, h) * 0.5f)
    val topLeftCenter = Offset(w * 0.14f, h * 0.08f)
    val topLeftRadius = maxOf(w, h) * 0.62f
    val topLeftBrush = Brush.radialGradient(
        0.0f to Color(0x385C84F0),
        0.45f to Color(0x149BB8FF),
        1.0f to Color.Transparent,
        center = topLeftCenter,
        radius = topLeftRadius
    )
    val botRightCenter = Offset(w * 0.88f, h * 0.92f)
    val botRightRadius = maxOf(w, h) * 0.58f
    val botRightBrush = Brush.radialGradient(
        0.0f to Color(0x2E486EE0),
        0.48f to Color(0x10B4CAFF),
        1.0f to Color.Transparent,
        center = botRightCenter,
        radius = botRightRadius
    )
    val tintBrush = Brush.linearGradient(
        0.00f to Color(0xC6FFFFFF),
        0.52f to Color(0xA8EEF4FF),
        1.00f to Color(0xCCF6F9FF),
        start = Offset.Zero,
        end = Offset(w, h)
    )
    val arcHeight = 20.dp.toPx().coerceAtMost(h * 0.3f)
    val arcBrush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.82f),
        1f to Color.Transparent,
        startY = 0f,
        endY = arcHeight
    )
    val outerStroke = 0.75.dp.toPx()
    val outerPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(outerStroke * 0.5f, outerStroke * 0.5f, w - outerStroke * 0.5f, h - outerStroke * 0.5f),
                cornerRadius = CornerRadius((rPx - outerStroke * 0.5f).coerceAtLeast(0f))
            )
        )
    }
    val rimWidth = 1.25.dp.toPx()
    val rimInset = outerStroke + rimWidth * 0.5f
    val rimPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(rimInset, rimInset, (w - rimInset).coerceAtLeast(rimInset), (h - rimInset).coerceAtLeast(rimInset)),
                cornerRadius = CornerRadius((rPx - rimInset).coerceAtLeast(0f))
            )
        )
    }
    val rimBrush = Brush.linearGradient(
        0.00f to Color.White.copy(alpha = 0.96f),
        0.28f to Color(0xFFB3C3F0).copy(alpha = 0.45f),
        0.55f to Color(0xFFE6ECFA).copy(alpha = 0.24f),
        1.00f to Color.White.copy(alpha = 0.92f),
        start = Offset.Zero,
        end = Offset(w, h)
    )
    val insetPad = 1.6.dp.toPx()
    val topLineBrush = Brush.horizontalGradient(
        0f to Color.Transparent,
        0.2f to Color.White.copy(alpha = 0.94f),
        0.8f to Color.White.copy(alpha = 0.94f),
        1f to Color.Transparent
    )
    val topLineStroke = 0.85.dp.toPx()

    onDrawBehind {
        clipPath(clipShapePath) {
            drawRect(color = Color(0xFFF6F8FE))
            drawCircle(brush = topLeftBrush, radius = topLeftRadius, center = topLeftCenter)
            drawCircle(brush = botRightBrush, radius = botRightRadius, center = botRightCenter)
            drawRect(brush = tintBrush)
            drawRect(brush = arcBrush, size = Size(w, arcHeight))
            drawPath(path = outerPath, color = Color(0x1E1B2550), style = Stroke(width = outerStroke))
            drawPath(path = rimPath, brush = rimBrush, style = Stroke(width = rimWidth))
            drawLine(
                brush = topLineBrush,
                start = Offset(rPx.coerceAtMost(w * 0.35f), insetPad),
                end = Offset((w - rPx).coerceAtLeast(w * 0.65f), insetPad),
                strokeWidth = topLineStroke
            )
        }
    }
}

/**
 * 待决策选项片专用液态玻璃修饰符（drawWithCache 缓存静态边线/底刷 + lambda 绘制期读取扫光进度零重组）：
 * - 常规/推荐态：半透冷白玻璃叠在焦散托盘上，隐约透出冷光并带亮银折棱；
 * - 选中态：深海靛充能液态玻璃 + 冰蓝折棱 + 选中瞬间 45° 斜向高光扫过动效。
 */
fun Modifier.liquidGlassDecisionTile(
    shape: Shape,
    cornerRadiusDp: Dp = 16.dp,
    selected: Boolean,
    recommended: Boolean,
    sweepProgress: () -> Float = { 0f },
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val clipShapePath = Path().apply {
        when (val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
    val rPx = cornerRadiusDp.toPx().coerceIn(0f, minOf(w, h) * 0.5f)
    val bgBrush = when {
        selected -> Brush.linearGradient(
            0.00f to Color(0xF018224A),
            0.60f to Color(0xE82E4590),
            1.00f to Color(0xF2223574),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        recommended -> Brush.linearGradient(
            0.00f to Color(0xE6FFFFFF),
            1.00f to Color(0xB8EBF2FF),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        else -> Brush.linearGradient(
            0.00f to Color(0xD8FFFFFF),
            1.00f to Color(0xA6FFFFFF),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    val strokeW = 1.dp.toPx()
    val halfS = strokeW * 0.5f
    val borderPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(halfS, halfS, (w - halfS).coerceAtLeast(halfS), (h - halfS).coerceAtLeast(halfS)),
                cornerRadius = CornerRadius((rPx - halfS).coerceAtLeast(0f))
            )
        )
    }
    val borderBrush = when {
        selected -> Brush.linearGradient(
            0f to Color(0x8CC4D6FF),
            0.5f to Color(0x389FB4FF),
            1f to Color(0x70C4D6FF),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        recommended -> Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.98f),
            0.5f to Color(0x474068E8),
            1f to Color(0x5584A0F0),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        else -> Brush.linearGradient(
            0f to Color(0xF5FFFFFF),
            0.55f to Color(0xCCF2F5FC),
            1f to Color(0x1E1B2550),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    val topAlpha = if (selected) 0.55f else 0.95f
    val topPad = 1.3.dp.toPx()
    val topLineBrush = Brush.horizontalGradient(
        0f to Color.Transparent,
        0.18f to Color.White.copy(alpha = topAlpha),
        0.82f to Color.White.copy(alpha = topAlpha),
        1f to Color.Transparent
    )
    val topLineStroke = 0.85.dp.toPx()
    val bandW = w * 0.42f

    onDrawBehind {
        val sp = sweepProgress()
        clipPath(clipShapePath) {
            drawRect(brush = bgBrush)

            // 选中瞬间 45° 液态高光扫过（仅在 draw 阶段读取进度，零重组）
            if (selected && sp > 0.001f && sp < 0.999f) {
                val bandAlpha = sin(sp.toDouble() * PI).toFloat().coerceIn(0f, 1f) * 0.28f
                val sweepX = -w * 0.35f + sp * (w * 1.70f)
                drawLine(
                    brush = Brush.linearGradient(
                        0.0f to Color.Transparent,
                        0.5f to Color.White.copy(alpha = bandAlpha),
                        1.0f to Color.Transparent,
                        start = Offset(sweepX - bandW * 0.5f, 0f),
                        end = Offset(sweepX + bandW * 0.5f, h)
                    ),
                    start = Offset(sweepX - h * 0.25f, -h * 0.2f),
                    end = Offset(sweepX + h * 0.25f, h * 1.2f),
                    strokeWidth = bandW,
                    cap = StrokeCap.Butt
                )
            }

            drawPath(path = borderPath, brush = borderBrush, style = Stroke(width = strokeW))
            drawLine(
                brush = topLineBrush,
                start = Offset(rPx.coerceAtMost(w * 0.35f), topPad),
                end = Offset((w - rPx).coerceAtLeast(w * 0.65f), topPad),
                strokeWidth = topLineStroke
            )
        }
    }
}

private fun DrawScope.drawCrystalTintAndRim(
    w: Float,
    h: Float,
    cornerRadiusDp: Dp,
    style: LiquidGlassStyle,
    tone: LiquidGlassTone,
    hasBackdrop: Boolean,
    isAgslActive: Boolean,
) {
    val baseBrush = when (tone) {
        LiquidGlassTone.LIGHT -> when {
            isAgslActive -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.10f), Color(0xFFF3F6FF).copy(alpha = 0.04f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            hasBackdrop && (style == LiquidGlassStyle.ISLAND || style == LiquidGlassStyle.SHEET_BAR) -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.66f), Color(0xFFF4F7FF).copy(alpha = 0.52f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            hasBackdrop -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.60f), Color(0xFFF3F6FF).copy(alpha = 0.48f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            else -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.93f), Color(0xFFF3F6FC).copy(alpha = 0.88f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
        }
        LiquidGlassTone.NAVY_ACCENT -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF1A254E).copy(alpha = if (hasBackdrop) 0.78f else 0.92f),
                Color(0xFF283C80).copy(alpha = if (hasBackdrop) 0.68f else 0.88f)
            ),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        LiquidGlassTone.DARK -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF12151F).copy(alpha = if (hasBackdrop) 0.78f else 0.88f),
                Color(0xFF1C2234).copy(alpha = if (hasBackdrop) 0.68f else 0.82f)
            ),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    drawRect(brush = baseBrush)

    val topGlowAlpha = when (tone) {
        LiquidGlassTone.LIGHT -> if (isAgslActive) 0.24f else if (hasBackdrop) 0.36f else 0.44f
        LiquidGlassTone.NAVY_ACCENT -> 0.22f
        LiquidGlassTone.DARK -> 0.18f
    }
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = topGlowAlpha),
            0.38f to Color.White.copy(alpha = 0.03f),
            1f to Color.Transparent
        )
    )

    val outerStroke = 0.75.dp.toPx()
    val rPx = cornerRadiusDp.toPx().coerceIn(0f, minOf(w, h) * 0.5f)
    val outerPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(outerStroke * 0.5f, outerStroke * 0.5f, w - outerStroke * 0.5f, h - outerStroke * 0.5f),
                cornerRadius = CornerRadius((rPx - outerStroke * 0.5f).coerceAtLeast(0f))
            )
        )
    }
    val outerRimColor = when (tone) {
        LiquidGlassTone.LIGHT -> Color(0x1E1B2550)
        LiquidGlassTone.NAVY_ACCENT -> Color(0x3DFFFFFF)
        LiquidGlassTone.DARK -> Color(0x34FFFFFF)
    }
    drawPath(path = outerPath, color = outerRimColor, style = Stroke(width = outerStroke))

    val rimWidth = 1.25.dp.toPx()
    val rimInset = outerStroke + rimWidth * 0.5f
    val rimPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(rimInset, rimInset, (w - rimInset).coerceAtLeast(rimInset), (h - rimInset).coerceAtLeast(rimInset)),
                cornerRadius = CornerRadius((rPx - rimInset).coerceAtLeast(0f))
            )
        )
    }
    val rimBrush = when (tone) {
        LiquidGlassTone.LIGHT -> Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.98f),
            0.24f to Color(0xFFB3C3F0).copy(alpha = 0.42f),
            0.50f to Color(0xFFE4E9F7).copy(alpha = 0.16f),
            0.76f to Color(0xFFAABCEB).copy(alpha = 0.38f),
            1.00f to Color.White.copy(alpha = 0.92f),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        LiquidGlassTone.NAVY_ACCENT -> Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.68f),
            0.30f to Color(0xFF9FB4FF).copy(alpha = 0.28f),
            0.52f to Color.White.copy(alpha = 0.12f),
            1.00f to Color.White.copy(alpha = 0.52f),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        LiquidGlassTone.DARK -> Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.54f),
            0.30f to Color(0xFFA4B4DE).copy(alpha = 0.20f),
            0.55f to Color.White.copy(alpha = 0.10f),
            1.00f to Color.White.copy(alpha = 0.40f),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    drawPath(path = rimPath, brush = rimBrush, style = Stroke(width = rimWidth))

    val insetPad = 1.6.dp.toPx()
    val bevelAlpha = when (tone) {
        LiquidGlassTone.LIGHT -> 0.90f
        LiquidGlassTone.NAVY_ACCENT -> 0.55f
        LiquidGlassTone.DARK -> 0.42f
    }
    drawLine(
        brush = Brush.horizontalGradient(
            0f to Color.Transparent,
            0.2f to Color.White.copy(alpha = bevelAlpha),
            0.8f to Color.White.copy(alpha = bevelAlpha),
            1f to Color.Transparent
        ),
        start = Offset(rPx.coerceAtMost(w * 0.35f), insetPad),
        end = Offset((w - rPx).coerceAtLeast(w * 0.65f), insetPad),
        strokeWidth = 0.85.dp.toPx()
    )
}

private data class GlassEffectKey(
    val width: Int,
    val height: Int,
    val style: LiquidGlassStyle,
    val tone: LiquidGlassTone,
    val cornerPx: Float,
    val blurPx: Float,
    val refractPx: Float,
    val rimPx: Float,
)

private fun buildGlassRenderEffect(key: GlassEffectKey): ComposeRenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val blur = RenderEffect.createBlurEffect(key.blurPx, key.blurPx, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val agsl = createLiquidGlassAgslEffect(key, blur)
        if (agsl != null) return agsl
    }
    return createApi31GlassEffect(blur, key.style.satBoost)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun createApi31GlassEffect(blur: RenderEffect, satBoost: Float): ComposeRenderEffect {
    val cm = ColorMatrix().apply { setSaturation(satBoost) }
    val satEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm), blur)
    return satEffect.asComposeRenderEffect()
}

private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 uSize;
uniform float uCorner;
uniform float uRefract;
uniform float uRimWidth;
uniform float uSatBoost;
uniform float uCenterLift;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float2 sdfGrad(float2 p, float2 b, float r) {
    float eps = 1.0;
    float dx = sdRoundRect(p + float2(eps, 0.0), b, r) - sdRoundRect(p - float2(eps, 0.0), b, r);
    float dy = sdRoundRect(p + float2(0.0, eps), b, r) - sdRoundRect(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 0.0001 ? g / len : float2(0.0, -1.0);
}

half4 main(float2 fragCoord) {
    float2 halfSize = uSize * 0.5;
    float2 p = fragCoord - halfSize;
    float r = clamp(uCorner, 1.0, min(halfSize.x, halfSize.y) - 0.5);
    float d = sdRoundRect(p, halfSize, r);
    float edgeT = clamp(-d / max(uRimWidth, 1.0), 0.0, 1.0);
    float2 grad = sdfGrad(p, halfSize, r);

    // 边缘凸透镜 S 曲折射：仅在边缘 uRimWidth 区间显著弯折光线，中心区平滑归零保文字清晰
    float lensFactor = pow(1.0 - edgeT, 2.0);
    float2 disp = grad * (lensFactor * uRefract);

    // 边缘微色散棱镜（仅在外棱边明显）
    float rCh = content.eval(clamp(fragCoord - disp * 1.18, float2(0.0), uSize - 1.0)).r;
    half4 gSample = content.eval(clamp(fragCoord - disp, float2(0.0), uSize - 1.0));
    float bCh = content.eval(clamp(fragCoord - disp * 0.82, float2(0.0), uSize - 1.0)).b;
    float3 rgb = float3(rCh, float(gSample.g), bCh);

    // 饱和度微提亮，穿透彩卡更润泽
    float luma = dot(rgb, float3(0.299, 0.587, 0.114));
    rgb = clamp(mix(float3(luma), rgb, uSatBoost), 0.0, 1.0);

    // 双区抗重影雾升：边缘保持极低遮罩露出透镜折光与色彩，中心文字区柔和提亮防文字叠影
    float centerWeight = smoothstep(0.22, 0.94, edgeT);
    float rimMilk = step(0.01, uCenterLift) * 0.06;
    float milk = mix(rimMilk, uCenterLift, centerWeight);
    rgb = mix(rgb, float3(0.985, 0.990, 1.0), milk);

    // 45° 对角菲涅尔边棱光泽
    float diag = clamp((-grad.x - grad.y) * 0.5, 0.0, 1.0) * 0.95 + clamp((grad.x + grad.y) * 0.5, 0.0, 1.0) * 0.60;
    float fresnel = pow(1.0 - edgeT, 2.2) * diag * 0.34;
    rgb = clamp(rgb + float3(fresnel), 0.0, 1.0);

    return half4(half3(rgb), gSample.a);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLiquidGlassAgslEffect(key: GlassEffectKey, blur: RenderEffect): ComposeRenderEffect? =
    runCatching {
        val shader = RuntimeShader(LIQUID_GLASS_AGSL).apply {
            setFloatUniform("uSize", key.width.toFloat(), key.height.toFloat())
            setFloatUniform("uCorner", key.cornerPx)
            setFloatUniform("uRefract", key.refractPx)
            setFloatUniform("uRimWidth", key.rimPx)
            setFloatUniform("uSatBoost", key.style.satBoost)
            setFloatUniform("uCenterLift", if (key.tone == LiquidGlassTone.LIGHT) key.style.centerLift else 0f)
        }
        val refract = RenderEffect.createRuntimeShaderEffect(shader, "content")
        RenderEffect.createChainEffect(refract, blur).asComposeRenderEffect()
    }.getOrNull()
