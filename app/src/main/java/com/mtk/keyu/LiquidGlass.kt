package com.mtk.keyu

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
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
 * 液态玻璃材质预设：针对 App 内部悬浮输入大胶囊、居中回到底部圆钮与通栏顶栏分别校准折射、模糊与光学棱边参数。
 */
enum class LiquidGlassStyle(
    val blurRadiusDp: Dp,
    val refractStrengthDp: Dp,
    val rimWidthDp: Dp,
    val satBoost: Float,
) {
    CAPSULE(blurRadiusDp = 22.dp, refractStrengthDp = 11.dp, rimWidthDp = 13.dp, satBoost = 1.45f),
    ORB(blurRadiusDp = 18.dp, refractStrengthDp = 9.dp, rimWidthDp = 11.dp, satBoost = 1.50f),
    TOP_BAR(blurRadiusDp = 24.dp, refractStrengthDp = 7.dp, rimWidthDp = 10.dp, satBoost = 1.38f),
}

@Stable
class LiquidGlassBackdropState(val layer: GraphicsLayer) {
    var sourceOffsetInRoot by mutableStateOf(Offset.Zero)
    var sourceSize by mutableStateOf(IntSize.Zero)
    @Volatile
    var hasRecorded: Boolean = false
}

@Composable
fun rememberLiquidGlassBackdrop(): LiquidGlassBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassBackdropState(layer) }
}

/**
 * 标记底层可滚动内容容器作为液态玻璃采样源：
 * 必须挂载在玻璃悬浮件的底层兄弟容器上（不可包裹玻璃件本身），且容器内部应具备不透明底色。
 */
fun Modifier.liquidGlassBackdropSource(state: LiquidGlassBackdropState): Modifier =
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
                    this@drawWithContent.drawContent()
                }
                state.hasRecorded = true
                drawLayer(state.layer)
            } else {
                drawContent()
            }
        }

/**
 * 原生真·液态玻璃容器修饰符：
 * - Android 13+（API 33+）：AGSL RuntimeShader 边缘凸透镜物理折射 + RGB 微色散 + 实时滚动穿透模糊 + 饱和度提亮
 * - Android 12（API 31–32）：GPU RenderEffect 实时穿透模糊 + 色彩饱和度提亮 + 45° 对角光学棱边
 * - Android 10–11（API 29–30）：高通透瓷白透光底 + 45° 对角光学棱边与微倒角高光
 */
fun Modifier.liquidGlassSurface(
    backdrop: LiquidGlassBackdropState,
    shape: Shape,
    cornerRadiusDp: Dp,
    style: LiquidGlassStyle,
    scrollTick: (() -> Int)? = null,
    contentVersion: Int = 0,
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
            // 在 draw 阶段建立与列表滚动及内容变化的零重组快照订阅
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

            if (hasBackdrop) {
                val blurPx = with(density) { style.blurRadiusDp.toPx() }.coerceAtLeast(1f)
                val cornerPx = with(density) { cornerRadiusDp.toPx() }.coerceIn(0f, minOf(w, h) * 0.5f)
                val refractPx = with(density) { style.refractStrengthDp.toPx() }
                val rimPx = with(density) { style.rimWidthDp.toPx() }
                val nextKey = GlassEffectKey(w.toInt(), h.toInt(), style, cornerPx, blurPx, refractPx, rimPx)
                if (cachedKey != nextKey) {
                    cachedKey = nextKey
                    cachedEffect = buildGlassRenderEffect(nextKey)
                }

                val dx = myOffsetInRoot.x - backdrop.sourceOffsetInRoot.x
                val dy = myOffsetInRoot.y - backdrop.sourceOffsetInRoot.y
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

                // 1. 透白微渐变玻璃基质
                val baseBrush = when {
                    hasBackdrop && style == LiquidGlassStyle.CAPSULE -> Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.62f), Color(0xFFF3F6FE).copy(alpha = 0.48f)),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                    !hasBackdrop && style == LiquidGlassStyle.CAPSULE -> Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.94f), Color(0xFFF5F7FD).copy(alpha = 0.90f)),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                    hasBackdrop && style == LiquidGlassStyle.ORB -> Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.66f), Color(0xFFF1F5FF).copy(alpha = 0.46f)),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                    !hasBackdrop && style == LiquidGlassStyle.ORB -> Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.95f), Color(0xFFF3F6FD).copy(alpha = 0.92f)),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                    hasBackdrop -> Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.84f), Color(0xFFF7F9FE).copy(alpha = 0.70f))
                    )
                    else -> Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.96f), Color(0xFFF8FAFE).copy(alpha = 0.93f))
                    )
                }
                drawRect(brush = baseBrush)

                // 2. 顶部极轻镜面反光（仅 CAPSULE / ORB）
                if (style != LiquidGlassStyle.TOP_BAR) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = if (hasBackdrop) 0.34f else 0.45f),
                            0.42f to Color.White.copy(alpha = 0.04f),
                            1f to Color.Transparent
                        )
                    )
                }

                // 3. 光学高光棱边
                if (style == LiquidGlassStyle.TOP_BAR) {
                    val hairline = 0.6.dp.toPx()
                    drawLine(
                        color = Color.White.copy(alpha = 0.72f),
                        start = Offset(0f, h - hairline * 1.6f),
                        end = Offset(w, h - hairline * 1.6f),
                        strokeWidth = hairline
                    )
                    drawLine(
                        color = Color(0x181B2550),
                        start = Offset(0f, h - hairline * 0.5f),
                        end = Offset(w, h - hairline * 0.5f),
                        strokeWidth = hairline
                    )
                } else {
                    val rimWidth = 1.2.dp.toPx()
                    val rPx = with(density) { cornerRadiusDp.toPx() }.coerceIn(0f, minOf(w, h) * 0.5f)
                    val rimPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                rect = Rect(rimWidth * 0.5f, rimWidth * 0.5f, w - rimWidth * 0.5f, h - rimWidth * 0.5f),
                                cornerRadius = CornerRadius((rPx - rimWidth * 0.5f).coerceAtLeast(0f))
                            )
                        )
                    }
                    // 45° 对角亮银/冷靛光学棱边：左上与右下高亮、中段柔隐
                    val rimBrush = Brush.linearGradient(
                        0.00f to Color.White.copy(alpha = 0.96f),
                        0.26f to Color(0xFFA9B9E8).copy(alpha = 0.44f),
                        0.50f to Color(0xFFDCE2F2).copy(alpha = 0.20f),
                        0.76f to Color(0xFFA2B4E6).copy(alpha = 0.40f),
                        1.00f to Color.White.copy(alpha = 0.86f),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                    drawPath(path = rimPath, brush = rimBrush, style = Stroke(width = rimWidth))

                    // 内倒角微白光棱（贴顶边增强通透玻璃厚度）
                    val insetPad = 1.6.dp.toPx()
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.2f to Color.White.copy(alpha = 0.85f),
                            0.8f to Color.White.copy(alpha = 0.85f),
                            1f to Color.Transparent
                        ),
                        start = Offset(rPx.coerceAtMost(w * 0.35f), insetPad),
                        end = Offset((w - rPx).coerceAtLeast(w * 0.65f), insetPad),
                        strokeWidth = 0.8.dp.toPx()
                    )
                }
            }
        }
}

private data class GlassEffectKey(
    val width: Int,
    val height: Int,
    val style: LiquidGlassStyle,
    val cornerPx: Float,
    val blurPx: Float,
    val refractPx: Float,
    val rimPx: Float,
)

private fun buildGlassRenderEffect(key: GlassEffectKey): ComposeRenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val blur = RenderEffect.createBlurEffect(key.blurPx, key.blurPx, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && key.style != LiquidGlassStyle.TOP_BAR) {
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

    // 边缘透镜折射：仅在边缘 uRimWidth 区间弯曲光线，中心区域 edgeT == 1 零畸变保字锐利
    float lensFactor = pow(1.0 - edgeT, 1.85);
    float2 disp = grad * (lensFactor * uRefract);

    // 轻微 RGB 光学色散（边缘处隐约折射出彩边）
    float dispScale = 1.0;
    float rCh = content.eval(clamp(fragCoord - disp * (1.14 * dispScale), float2(0.0), uSize - 1.0)).r;
    half4 gSample = content.eval(clamp(fragCoord - disp * dispScale, float2(0.0), uSize - 1.0));
    float bCh = content.eval(clamp(fragCoord - disp * (0.86 * dispScale), float2(0.0), uSize - 1.0)).b;
    float3 rgb = float3(rCh, float(gSample.g), bCh);

    // 鲜艳度微提亮，穿透彩卡更润泽
    float luma = dot(rgb, float3(0.299, 0.587, 0.114));
    rgb = clamp(mix(float3(luma), rgb, uSatBoost), 0.0, 1.0);

    // 45° 对角菲涅尔边棱光泽
    float diag = clamp((-grad.x - grad.y) * 0.5, 0.0, 1.0) * 0.9 + clamp((grad.x + grad.y) * 0.5, 0.0, 1.0) * 0.55;
    float fresnel = pow(1.0 - edgeT, 2.2) * diag * 0.24;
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
        }
        val refract = RenderEffect.createRuntimeShaderEffect(shader, "content")
        RenderEffect.createChainEffect(refract, blur).asComposeRenderEffect()
    }.getOrNull()
