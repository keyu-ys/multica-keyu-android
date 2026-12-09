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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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

            val clipShapePath = Path().apply {
                when (val outline = shape.createOutline(size, layoutDirection, this@drawBehind)) {
                    is Outline.Generic -> addPath(outline.path)
                    is Outline.Rounded -> addRoundRect(outline.roundRect)
                    is Outline.Rectangle -> addRect(outline.rect)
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
): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawBehind
    val clipShapePath = Path().apply {
        when (val outline = shape.createOutline(size, layoutDirection, this@drawBehind)) {
            is Outline.Generic -> addPath(outline.path)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Rectangle -> addRect(outline.rect)
        }
    }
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
