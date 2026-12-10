package com.mtk.keyu

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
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
    var cachedOutline by remember { mutableStateOf<Outline?>(null) }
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
            val (outline, clipShapePath) = if (cachedPathSize == intSz && cachedOutline != null && cachedClipPath != null) {
                cachedOutline!! to cachedClipPath!!
            } else {
                val out = shape.createOutline(size, layoutDirection, this@drawBehind)
                val path = Path().apply {
                    when (out) {
                        is Outline.Generic -> addPath(out.path)
                        is Outline.Rounded -> addRoundRect(out.roundRect)
                        is Outline.Rectangle -> addRect(out.rect)
                    }
                }
                cachedPathSize = intSz
                cachedOutline = out
                cachedClipPath = path
                out to path
            }

            val supportsRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val hasBackdrop = supportsRenderEffect && backdrop.hasRecorded &&
                backdrop.sourceSize.width > 0 && backdrop.sourceSize.height > 0
            val isAgslActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasBackdrop

            if (hasBackdrop) {
                val blurPx = with(density) { style.blurRadiusDp.toPx() }.coerceAtLeast(1f)
                val cornerPx = (
                    (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x
                        ?: with(density) { cornerRadiusDp.toPx() }
                    ).coerceIn(0f, minOf(w, h) * 0.5f)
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
                    outline = outline,
                    style = style,
                    tone = tone,
                    hasBackdrop = hasBackdrop,
                    isAgslActive = isAgslActive,
                )
            }
        }
}

/**
 * 独立液态玻璃覆盖层（用于无底层 Backdrop 采样的浮层控件）：
 * 统一严格贴合 shape 真实圆角轮廓的柔和净白/深色玻璃质感与极细顺滑单边。
 */
fun Modifier.liquidGlassOverlay(
    shape: Shape,
    @Suppress("UNUSED_PARAMETER") cornerRadiusDp: Dp,
    tone: LiquidGlassTone = LiquidGlassTone.LIGHT,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}
    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    val clipShapePath = Path().apply {
        when (outline) {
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
                outline = outline,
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
            0.22f to color.copy(alpha = midAlpha * 0.55f),
            (1f - mid) to color.copy(alpha = midAlpha),
            (1f - f) to color.copy(alpha = 0.97f),
            1.00f to color
        )
    }
    Box(modifier.background(brush))
}

/**
 * 底部抽屉样式枚举（保留兼容调用签名，统一使用与「活跃会话」一致的贴底规整样式）。
 */
enum class LiquidGlassSheetStyle {
    FLOATING_ISLAND,
    TALL_READER,
}

/**
 * 全站统一底部弹出抽屉（回归「活跃会话」规整贴底风格，高度默认控制在半屏左右 56%，单手拇指易触达）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidGlassModalSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    @Suppress("UNUSED_PARAMETER") style: LiquidGlassSheetStyle = LiquidGlassSheetStyle.FLOATING_ISLAND,
    showDragHandle: Boolean = true,
    containerColor: Color = Color.White,
    maxHeightFraction: Float? = 0.56f,
    content: @Composable ColumnScope.() -> Unit,
) {
    val screenH = LocalConfiguration.current.screenHeightDp
    val sheetShape = remember { RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = containerColor,
        tonalElevation = 0.dp,
        scrimColor = Color(0x3D0C0D10),
        shape = sheetShape,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (maxHeightFraction != null) {
                        Modifier.heightIn(max = (screenH * maxHeightFraction).dp)
                    } else Modifier
                )
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
        ) {
            if (showDragHandle) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp, bottom = 8.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD0D4E0))
                )
            }
            content()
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
    @Suppress("UNUSED_PARAMETER") cornerRadiusDp: Dp = 24.dp,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    val clipShapePath = Path().apply {
        when (outline) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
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
        0.00f to Color(0xCCFFFFFF),
        0.52f to Color(0xB4EEF4FF),
        1.00f to Color(0xD4F6F9FF),
        start = Offset.Zero,
        end = Offset(w, h)
    )
    val arcHeight = 20.dp.toPx().coerceAtMost(h * 0.3f)
    val arcBrush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.72f),
        1f to Color.Transparent,
        startY = 0f,
        endY = arcHeight
    )
    val outerStroke = 0.7.dp.toPx()
    val outerPath = outlineStrokePath(outline, outerStroke * 0.5f)
    val rimWidth = 0.85.dp.toPx()
    val rimPath = outlineStrokePath(outline, outerStroke + rimWidth * 0.5f)
    val rimBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = 0.68f),
        0.45f to Color.Transparent,
        1.00f to Color.Transparent,
        startY = 0f,
        endY = h
    )

    onDrawBehind {
        clipPath(clipShapePath) {
            drawRect(color = Color(0xFFF6F8FE))
            drawCircle(brush = topLeftBrush, radius = topLeftRadius, center = topLeftCenter)
            drawCircle(brush = botRightBrush, radius = botRightRadius, center = botRightCenter)
            drawRect(brush = tintBrush)
            drawRect(brush = arcBrush, size = Size(w, arcHeight))
            drawPath(path = outerPath, color = Color(0x161B2550), style = Stroke(width = outerStroke))
            drawPath(path = rimPath, brush = rimBrush, style = Stroke(width = rimWidth))
        }
    }
}

/**
 * 待决策选项片专用液态玻璃修饰符（drawWithCache 缓存静态边线/底刷 + lambda 绘制期读取扫光进度零重组）：
 * - 常规/推荐态：半透冷白玻璃叠在焦散托盘上，单层细边顺滑贴合轮廓；
 * - 选中态：深海靛充能液态玻璃 + 单层轻边 + 选中瞬间 45° 斜向高光扫过动效。
 */
fun Modifier.liquidGlassDecisionTile(
    shape: Shape,
    @Suppress("UNUSED_PARAMETER") cornerRadiusDp: Dp = 16.dp,
    selected: Boolean,
    recommended: Boolean,
    sweepProgress: () -> Float = { 0f },
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    val clipShapePath = Path().apply {
        when (outline) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
    val bgBrush = when {
        selected -> Brush.linearGradient(
            0.00f to Color(0xF51A254E),
            0.60f to Color(0xF02B4088),
            1.00f to Color(0xF5223574),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        recommended -> Brush.linearGradient(
            0.00f to Color(0xEAFFFFFF),
            1.00f to Color(0xCCEDF3FF),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        else -> Brush.linearGradient(
            0.00f to Color(0xE2FFFFFF),
            1.00f to Color(0xC2FFFFFF),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    val strokeW = 0.75.dp.toPx()
    val borderPath = outlineStrokePath(outline, strokeW * 0.5f)
    val borderBrush = when {
        selected -> Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.22f),
            0.5f to Color.White.copy(alpha = 0.08f),
            1f to Color.White.copy(alpha = 0.14f),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        recommended -> Brush.linearGradient(
            0f to Color(0x324068E8),
            0.5f to Color(0x204068E8),
            1f to Color(0x324068E8),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        else -> Brush.linearGradient(
            0f to Color(0x141B2550),
            1f to Color(0x141B2550),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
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
        }
    }
}

/**
 * 128×128 全局单例高密度中性磨砂玻璃微粒贴图（仅分配一次，零帧开销）：
 * 用无色偏的极细白/灰双向漫散射微粒，在 400+ ppi 真机屏上还原真实的喷砂磨砂玻璃触感。
 */
private val frostedGlassGrainBrush: ShaderBrush by lazy {
    val size = 128
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val pixels = IntArray(size * size)
    var seed = 0x5A17C93Du.toInt()
    for (i in pixels.indices) {
        // 连续两次 LCG 混合避免行列条纹，生成柔和均匀的各向同性磨砂微粒
        seed = seed * 1664525 + 1013904223
        val v1 = (seed ushr 24) and 0xFF
        seed = seed * 1664525 + 1013904223
        val v2 = (seed ushr 24) and 0xFF
        val v = (v1 + v2) ushr 1
        pixels[i] = when {
            v > 152 -> android.graphics.Color.argb(((v - 152) * 26 / 103).coerceIn(6, 28), 255, 255, 255)
            v < 104 -> android.graphics.Color.argb(((104 - v) * 18 / 104).coerceIn(4, 18), 20, 24, 34)
            else -> 0
        }
    }
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/**
 * 物理材质感 · 中性磨砂玻璃我方气泡：
 * - 靠「材质与厚度」而非「换色/蓝渐变」与纯白画布分层：表面采用均匀、无色偏的中性雾白底；
 * - 叠加 128×128 高密度喷砂微粒层 + 均匀漫反射柔雾光，消除平涂塑料感；
 * - 切面厚度三件套（全由 shape.createOutline() 派生无硬线）：
 *   1) 外周极细中性雾灰玻璃切边；
 *   2) 上半弧柔和纯白倒角反光；
 *   3) 底部极轻内厚暗带，呼应底部真液态磨砂胶囊的物理玻璃质感。
 */
fun Modifier.liquidGlassUserBubble(shape: Shape): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    val clipShapePath = Path().apply {
        when (outline) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }

    // 均匀无色偏中性磨砂玻璃底（极克制的垂直自然顶光衰减，杜绝蓝色对角渐变色块）
    val baseBrush = Brush.verticalGradient(
        0.00f to Color(0xFFF6F7F9),
        0.55f to Color(0xFFF3F4F7),
        1.00f to Color(0xFFEFF1F5),
        startY = 0f,
        endY = h
    )
    // 顶部柔和漫反射雾光（模拟自然天光均匀打在磨砂面上的微亮感）
    val topMistHeight = 18.dp.toPx().coerceAtMost(h * 0.45f)
    val topMistBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = 0.76f),
        1.00f to Color.Transparent,
        startY = 0f,
        endY = topMistHeight
    )
    // 底部极轻内厚漫反射阴影带（营造 1.5mm 磨砂片物理厚度）
    val botDepthHeight = 9.dp.toPx().coerceAtMost(h * 0.28f)
    val botDepthBrush = Brush.verticalGradient(
        0.00f to Color.Transparent,
        1.00f to Color(0x0A141822),
        startY = (h - botDepthHeight).coerceAtLeast(0f),
        endY = h
    )

    // 外周极细中性玻璃切边
    val outerStroke = 0.7.dp.toPx()
    val outerPath = outlineStrokePath(outline, outerStroke * 0.5f)
    val outerBrush = Brush.verticalGradient(
        0.00f to Color(0x16141822),
        0.60f to Color(0x1C141822),
        1.00f to Color(0x26141822),
        startY = 0f,
        endY = h
    )
    // 内侧上半弧纯白倒角反光（顺滑贴合圆角，无顶边硬线）
    val bevelWidth = 1.05.dp.toPx()
    val bevelPath = outlineStrokePath(outline, outerStroke + bevelWidth * 0.5f)
    val bevelBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = 0.96f),
        0.42f to Color.White.copy(alpha = 0.28f),
        0.78f to Color.Transparent,
        1.00f to Color.Transparent,
        startY = 0f,
        endY = h
    )

    onDrawBehind {
        clipPath(clipShapePath) {
            drawRect(brush = baseBrush)
            drawRect(brush = topMistBrush, size = Size(w, topMistHeight))
            drawRect(brush = frostedGlassGrainBrush)
            drawRect(
                brush = botDepthBrush,
                topLeft = Offset(0f, (h - botDepthHeight).coerceAtLeast(0f)),
                size = Size(w, botDepthHeight)
            )
            drawPath(path = outerPath, brush = outerBrush, style = Stroke(width = outerStroke))
            drawPath(path = bevelPath, brush = bevelBrush, style = Stroke(width = bevelWidth))
        }
    }
}

/**
 * 素纸微霜 · 同源轻微霜整卡（用于待决策单卡清单）：
 * - 比我方喷砂气泡轻一档的同源中性微霜材质（#FAFAFC → #F7F8FA → #F4F5F8 + 0.5x 极细喷砂微粒）；
 * - 统一 20dp 圆角 + 上半弧纯白倒角反光 + 极轻底厚暗带，消除 2D 线框表格与 3D 磨砂气泡的材质互斥，
 *   形成「薄微霜单卡 → 中喷砂气泡 → 厚液态底栏」的连续物理厚度阶梯。
 */
fun Modifier.liquidGlassDecisionSheet(shape: Shape): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind {}

    val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
    val clipShapePath = Path().apply {
        when (outline) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }

    val baseBrush = Brush.verticalGradient(
        0.00f to Color(0xFFFAFAFC),
        0.55f to Color(0xFFF7F8FA),
        1.00f to Color(0xFFF3F4F8),
        startY = 0f,
        endY = h
    )
    val topMistHeight = 20.dp.toPx().coerceAtMost(h * 0.32f)
    val topMistBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = 0.80f),
        1.00f to Color.Transparent,
        startY = 0f,
        endY = topMistHeight
    )
    val botDepthHeight = 10.dp.toPx().coerceAtMost(h * 0.18f)
    val botDepthBrush = Brush.verticalGradient(
        0.00f to Color.Transparent,
        1.00f to Color(0x07141822),
        startY = (h - botDepthHeight).coerceAtLeast(0f),
        endY = h
    )

    val outerStroke = 0.7.dp.toPx()
    val outerPath = outlineStrokePath(outline, outerStroke * 0.5f)
    val outerBrush = Brush.verticalGradient(
        0.00f to Color(0x13141822),
        0.60f to Color(0x17141822),
        1.00f to Color(0x20141822),
        startY = 0f,
        endY = h
    )
    val bevelWidth = 1.0.dp.toPx()
    val bevelPath = outlineStrokePath(outline, outerStroke + bevelWidth * 0.5f)
    val bevelBrush = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = 0.94f),
        0.35f to Color.White.copy(alpha = 0.22f),
        0.70f to Color.Transparent,
        1.00f to Color.Transparent,
        startY = 0f,
        endY = h
    )

    onDrawBehind {
        clipPath(clipShapePath) {
            drawRect(brush = baseBrush)
            drawRect(brush = topMistBrush, size = Size(w, topMistHeight))
            drawRect(brush = frostedGlassGrainBrush, alpha = 0.52f)
            drawRect(
                brush = botDepthBrush,
                topLeft = Offset(0f, (h - botDepthHeight).coerceAtLeast(0f)),
                size = Size(w, botDepthHeight)
            )
            drawPath(path = outerPath, brush = outerBrush, style = Stroke(width = outerStroke))
            drawPath(path = bevelPath, brush = bevelBrush, style = Stroke(width = bevelWidth))
        }
    }
}

private fun RoundRect.insetBy(inset: Float): RoundRect {
    val l = left + inset
    val t = top + inset
    val r = (right - inset).coerceAtLeast(l)
    val b = (bottom - inset).coerceAtLeast(t)
    val maxRx = (r - l) * 0.5f
    val maxRy = (b - t) * 0.5f
    fun CornerRadius.shrink(): CornerRadius = CornerRadius(
        x = (x - inset).coerceIn(0f, maxRx),
        y = (y - inset).coerceIn(0f, maxRy),
    )
    return RoundRect(
        left = l,
        top = t,
        right = r,
        bottom = b,
        topLeftCornerRadius = topLeftCornerRadius.shrink(),
        topRightCornerRadius = topRightCornerRadius.shrink(),
        bottomRightCornerRadius = bottomRightCornerRadius.shrink(),
        bottomLeftCornerRadius = bottomLeftCornerRadius.shrink(),
    )
}

private fun outlineStrokePath(outline: Outline, inset: Float): Path = Path().apply {
    when (outline) {
        is Outline.Rounded -> addRoundRect(outline.roundRect.insetBy(inset))
        is Outline.Rectangle -> {
            val rect = outline.rect
            val l = rect.left + inset
            val t = rect.top + inset
            val r = (rect.right - inset).coerceAtLeast(l)
            val b = (rect.bottom - inset).coerceAtLeast(t)
            addRect(Rect(l, t, r, b))
        }
        is Outline.Generic -> addPath(outline.path)
    }
}

private fun DrawScope.drawCrystalTintAndRim(
    w: Float,
    h: Float,
    outline: Outline,
    style: LiquidGlassStyle,
    tone: LiquidGlassTone,
    hasBackdrop: Boolean,
    isAgslActive: Boolean,
) {
    val baseBrush = when (tone) {
        LiquidGlassTone.LIGHT -> when {
            isAgslActive -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.12f), Color(0xFFF3F6FF).copy(alpha = 0.06f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            hasBackdrop && (style == LiquidGlassStyle.ISLAND || style == LiquidGlassStyle.SHEET_BAR) -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.68f), Color(0xFFF4F7FF).copy(alpha = 0.58f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            hasBackdrop -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.64f), Color(0xFFF3F6FF).copy(alpha = 0.54f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            else -> Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.97f), Color(0xFFF6F8FC).copy(alpha = 0.94f)),
                start = Offset.Zero,
                end = Offset(w, h)
            )
        }
        LiquidGlassTone.NAVY_ACCENT -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF1A254E).copy(alpha = if (hasBackdrop) 0.86f else 0.97f),
                Color(0xFF263878).copy(alpha = if (hasBackdrop) 0.82f else 0.95f)
            ),
            start = Offset.Zero,
            end = Offset(w, h)
        )
        LiquidGlassTone.DARK -> Brush.linearGradient(
            colors = listOf(
                Color(0xFF151821).copy(alpha = if (hasBackdrop) 0.84f else 0.95f),
                Color(0xFF1D2230).copy(alpha = if (hasBackdrop) 0.80f else 0.93f)
            ),
            start = Offset.Zero,
            end = Offset(w, h)
        )
    }
    drawRect(brush = baseBrush)

    val topGlowAlpha = when (tone) {
        LiquidGlassTone.LIGHT -> if (isAgslActive) 0.18f else if (hasBackdrop) 0.24f else 0.26f
        LiquidGlassTone.NAVY_ACCENT -> 0.10f
        LiquidGlassTone.DARK -> 0.08f
    }
    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.White.copy(alpha = topGlowAlpha),
            0.44f to Color.Transparent,
            1.00f to Color.Transparent
        )
    )

    when (tone) {
        LiquidGlassTone.LIGHT -> {
            val outerStroke = 0.65.dp.toPx()
            val outerPath = outlineStrokePath(outline, outerStroke * 0.5f)
            drawPath(path = outerPath, color = Color(0x161B2550), style = Stroke(width = outerStroke))
            if (hasBackdrop) {
                val shoulderStroke = 0.7.dp.toPx()
                val shoulderPath = outlineStrokePath(outline, outerStroke + shoulderStroke * 0.5f)
                val shoulderBrush = Brush.verticalGradient(
                    0.00f to Color.White.copy(alpha = 0.72f),
                    0.45f to Color.Transparent,
                    1.00f to Color.Transparent,
                    startY = 0f,
                    endY = h
                )
                drawPath(path = shoulderPath, brush = shoulderBrush, style = Stroke(width = shoulderStroke))
            }
        }
        LiquidGlassTone.NAVY_ACCENT -> {
            val strokeW = 0.75.dp.toPx()
            val strokePath = outlineStrokePath(outline, strokeW * 0.5f)
            val strokeBrush = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = 0.22f),
                0.50f to Color.White.copy(alpha = 0.07f),
                1.00f to Color.White.copy(alpha = 0.12f),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            drawPath(path = strokePath, brush = strokeBrush, style = Stroke(width = strokeW))
        }
        LiquidGlassTone.DARK -> {
            val strokeW = 0.75.dp.toPx()
            val strokePath = outlineStrokePath(outline, strokeW * 0.5f)
            val strokeBrush = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = 0.18f),
                0.50f to Color.White.copy(alpha = 0.06f),
                1.00f to Color.White.copy(alpha = 0.10f),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            drawPath(path = strokePath, brush = strokeBrush, style = Stroke(width = strokeW))
        }
    }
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
