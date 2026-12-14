package com.mtk.keyu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 极简克制单色线性图标集：统一 1.65dp 圆头描边，纯极客原生质感。 */
object AppIcons {
    @Composable
    fun MenuLines(tint: Color = Brand.Ink, size: Dp = 21.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.75.dp.toPx()
            val y1 = this.size.height * 0.35f
            val y2 = this.size.height * 0.65f
            drawLine(tint, Offset(this.size.width * 0.14f, y1), Offset(this.size.width * 0.86f, y1), sw, StrokeCap.Round)
            drawLine(tint, Offset(this.size.width * 0.14f, y2), Offset(this.size.width * 0.62f, y2), sw, StrokeCap.Round)
        }
    }

    /** 右侧任务信息栏：圆角边框 + 右侧分栏竖线（替代文本「⋯」，彻底避免与长标题省略号撞车）。 */
    @Composable
    fun PanelRight(tint: Color = Brand.InkSoft, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width
            val h = this.size.height
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.14f, h * 0.18f),
                size = Size(w * 0.72f, h * 0.64f),
                cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                style = Stroke(sw)
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.62f, h * 0.18f),
                end = Offset(w * 0.62f, h * 0.82f),
                strokeWidth = sw,
                cap = StrokeCap.Round
            )
        }
    }

    /** 思考深度：半圆仪表 + 指针。 */
    @Composable
    fun Gauge(tint: Color = Brand.Muted, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawArc(
                tint, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(w * 0.12f, h * 0.22f), size = Size(w * 0.76f, w * 0.76f),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
            drawLine(tint, Offset(w * 0.5f, h * 0.6f), Offset(w * 0.7f, h * 0.38f), sw, StrokeCap.Round)
            drawCircle(tint, radius = sw * 0.9f, center = Offset(w * 0.5f, h * 0.6f))
        }
    }

    /** 并发：叠放的两层。 */
    @Composable
    fun Layers(tint: Color = Brand.Muted, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val top = Path().apply {
                moveTo(w * 0.5f, h * 0.16f); lineTo(w * 0.86f, h * 0.36f)
                lineTo(w * 0.5f, h * 0.56f); lineTo(w * 0.14f, h * 0.36f); close()
            }
            drawPath(top, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val bottom = Path().apply {
                moveTo(w * 0.14f, h * 0.58f); lineTo(w * 0.5f, h * 0.78f); lineTo(w * 0.86f, h * 0.58f)
            }
            drawPath(bottom, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** 简介：圆内 i。 */
    @Composable
    fun Info(tint: Color = Brand.Muted, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(sw))
            drawLine(tint, Offset(w * 0.5f, h * 0.46f), Offset(w * 0.5f, h * 0.68f), sw, StrokeCap.Round)
            drawCircle(tint, radius = sw * 0.75f, center = Offset(w * 0.5f, h * 0.33f))
        }
    }

    /** 系统提示词 / 文档：圆角纸页 + 三行短文。 */
    @Composable
    fun DocLines(tint: Color = Brand.InkSoft, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawRoundRect(
                tint,
                Offset(w * 0.18f, h * 0.14f),
                Size(w * 0.64f, h * 0.72f),
                CornerRadius(w * 0.11f, w * 0.11f),
                Stroke(sw)
            )
            drawLine(tint, Offset(w * 0.32f, h * 0.35f), Offset(w * 0.68f, h * 0.35f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.32f, h * 0.51f), Offset(w * 0.68f, h * 0.51f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.32f, h * 0.67f), Offset(w * 0.54f, h * 0.67f), sw, StrokeCap.Round)
        }
    }

    /** 存储 / 缓存：极简圆柱体。 */
    @Composable
    fun Database(tint: Color = Brand.InkSoft, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawOval(tint, Offset(w * 0.18f, h * 0.16f), Size(w * 0.64f, h * 0.22f), style = Stroke(sw))
            drawLine(tint, Offset(w * 0.18f, h * 0.27f), Offset(w * 0.18f, h * 0.73f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.82f, h * 0.27f), Offset(w * 0.82f, h * 0.73f), sw, StrokeCap.Round)
            drawArc(
                tint, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(w * 0.18f, h * 0.40f), size = Size(w * 0.64f, h * 0.22f),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
            drawArc(
                tint, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(w * 0.18f, h * 0.62f), size = Size(w * 0.64f, h * 0.22f),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
    }

    /** 退出登录：门框 + 向右箭头。 */
    @Composable
    fun LogOut(tint: Color = Brand.Danger, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val frame = Path().apply {
                moveTo(w * 0.46f, h * 0.18f)
                lineTo(w * 0.26f, h * 0.18f)
                quadraticTo(w * 0.16f, h * 0.18f, w * 0.16f, h * 0.28f)
                lineTo(w * 0.16f, h * 0.72f)
                quadraticTo(w * 0.16f, h * 0.82f, w * 0.26f, h * 0.82f)
                lineTo(w * 0.46f, h * 0.82f)
            }
            drawPath(frame, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.42f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), sw, StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(w * 0.67f, h * 0.33f)
                lineTo(w * 0.84f, h * 0.50f)
                lineTo(w * 0.67f, h * 0.67f)
            }
            drawPath(arrow, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** 标为已读：圆内对勾。 */
    @Composable
    fun CheckCircle(tint: Color = Brand.Ink, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawCircle(tint, radius = w * 0.39f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(sw))
            val p = Path().apply {
                moveTo(w * 0.33f, h * 0.51f); lineTo(w * 0.45f, h * 0.63f); lineTo(w * 0.68f, h * 0.39f)
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** @ 提及。 */
    @Composable
    fun At(tint: Color = Brand.Ink, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(sw))
            drawArc(
                tint, startAngle = 20f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(w * 0.14f, h * 0.14f), size = Size(w * 0.72f, h * 0.72f),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
            drawLine(tint, Offset(w * 0.65f, h * 0.38f), Offset(w * 0.65f, h * 0.58f), sw, StrokeCap.Round)
            drawArc(
                tint, startAngle = 180f, sweepAngle = -150f, useCenter = false,
                topLeft = Offset(w * 0.65f, h * 0.44f), size = Size(w * 0.21f, h * 0.24f),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
    }

    /** 技能：四角星光。 */
    @Composable
    fun Sparkle(tint: Color = Brand.Muted, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.55.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val cx = w * 0.44f; val cy = h * 0.52f; val r = w * 0.34f; val k = w * 0.07f
            val p = Path().apply {
                moveTo(cx, cy - r)
                quadraticTo(cx + k, cy - k, cx + r, cy)
                quadraticTo(cx + k, cy + k, cx, cy + r)
                quadraticTo(cx - k, cy + k, cx - r, cy)
                quadraticTo(cx - k, cy - k, cx, cy - r)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val sx = w * 0.8f; val sy = h * 0.2f; val sr = w * 0.1f
            drawLine(tint, Offset(sx - sr, sy), Offset(sx + sr, sy), sw, StrokeCap.Round)
            drawLine(tint, Offset(sx, sy - sr), Offset(sx, sy + sr), sw, StrokeCap.Round)
        }
    }

    /** MCP：插头。 */
    @Composable
    fun Plug(tint: Color = Brand.Muted, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.55.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawLine(tint, Offset(w * 0.38f, h * 0.1f), Offset(w * 0.38f, h * 0.3f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.62f, h * 0.1f), Offset(w * 0.62f, h * 0.3f), sw, StrokeCap.Round)
            val body = Path().apply {
                moveTo(w * 0.24f, h * 0.3f)
                lineTo(w * 0.76f, h * 0.3f)
                lineTo(w * 0.76f, h * 0.48f)
                quadraticTo(w * 0.76f, h * 0.68f, w * 0.5f, h * 0.68f)
                quadraticTo(w * 0.24f, h * 0.68f, w * 0.24f, h * 0.48f)
                close()
            }
            drawPath(body, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.5f, h * 0.68f), Offset(w * 0.5f, h * 0.9f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Check(tint: Color = Brand.Ink, size: Dp = 14.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.9.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.16f, h * 0.52f)
                lineTo(w * 0.41f, h * 0.76f)
                lineTo(w * 0.86f, h * 0.27f)
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Pencil(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.64f, h * 0.2f)
                lineTo(w * 0.8f, h * 0.36f)
                lineTo(w * 0.36f, h * 0.8f)
                lineTo(w * 0.17f, h * 0.83f)
                lineTo(w * 0.2f, h * 0.64f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.55f, h * 0.29f), Offset(w * 0.71f, h * 0.45f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun NewChat(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.54f, h * 0.18f)
                lineTo(w * 0.25f, h * 0.18f)
                quadraticTo(w * 0.15f, h * 0.18f, w * 0.15f, h * 0.28f)
                lineTo(w * 0.15f, h * 0.75f)
                quadraticTo(w * 0.15f, h * 0.85f, w * 0.25f, h * 0.85f)
                lineTo(w * 0.72f, h * 0.85f)
                quadraticTo(w * 0.82f, h * 0.85f, w * 0.82f, h * 0.75f)
                lineTo(w * 0.82f, h * 0.46f)
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.45f, h * 0.55f), Offset(w * 0.84f, h * 0.16f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Sliders(tint: Color = Brand.Muted, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            // 随尺寸等比微调线宽，改为极简两道水平滑杆，小尺寸（13~15dp）保持通透精致不发黑糊团
            val sw = (size.value * 0.082f).coerceIn(1.1f, 1.55f).dp.toPx()
            val w = this.size.width; val h = this.size.height
            val r = w * 0.135f
            val gap = sw * 0.55f
            fun row(yRatio: Float, knobRatio: Float) {
                val y = h * yRatio
                val kx = w * knobRatio
                val leftEnd = (kx - r - gap).coerceAtLeast(w * 0.14f)
                val rightStart = (kx + r + gap).coerceAtMost(w * 0.86f)
                if (leftEnd > w * 0.14f) {
                    drawLine(tint, Offset(w * 0.14f, y), Offset(leftEnd, y), sw, StrokeCap.Round)
                }
                if (rightStart < w * 0.86f) {
                    drawLine(tint, Offset(rightStart, y), Offset(w * 0.86f, y), sw, StrokeCap.Round)
                }
                drawCircle(tint, r, Offset(kx, y), style = Stroke(sw))
            }
            row(0.33f, 0.64f)
            row(0.67f, 0.36f)
        }
    }

    @Composable
    fun FloatOrb(tint: Color = Brand.Ink, filledCenter: Boolean = true, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawCircle(tint, w * 0.36f, Offset(w * 0.5f, h * 0.5f), style = Stroke(sw))
            if (filledCenter) {
                drawCircle(tint, w * 0.14f, Offset(w * 0.5f, h * 0.5f))
            } else {
                drawCircle(tint, w * 0.11f, Offset(w * 0.5f, h * 0.5f), style = Stroke(sw * 0.85f))
            }
        }
    }

    @Composable
    fun Bell(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.25f, h * 0.68f)
                lineTo(w * 0.25f, h * 0.44f)
                cubicTo(w * 0.25f, h * 0.22f, w * 0.75f, h * 0.22f, w * 0.75f, h * 0.44f)
                lineTo(w * 0.75f, h * 0.68f)
                lineTo(w * 0.83f, h * 0.75f)
                lineTo(w * 0.17f, h * 0.75f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.43f, h * 0.86f), Offset(w * 0.57f, h * 0.86f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun BellOff(tint: Color = Brand.Subtle, size: Dp = 15.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.55.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.25f, h * 0.68f)
                lineTo(w * 0.25f, h * 0.44f)
                cubicTo(w * 0.25f, h * 0.22f, w * 0.75f, h * 0.22f, w * 0.75f, h * 0.44f)
                lineTo(w * 0.75f, h * 0.68f)
                lineTo(w * 0.83f, h * 0.75f)
                lineTo(w * 0.17f, h * 0.75f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.43f, h * 0.86f), Offset(w * 0.57f, h * 0.86f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.84f, h * 0.84f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Clock(tint: Color = Brand.InkSoft, size: Dp = 18.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val r = minOf(w, h) * 0.38f
            val c = Offset(w * 0.5f, h * 0.5f)
            drawCircle(tint, radius = r, center = c, style = Stroke(sw))
            drawLine(tint, c, Offset(c.x, c.y - r * 0.54f), sw, StrokeCap.Round)
            drawLine(tint, c, Offset(c.x + r * 0.42f, c.y + r * 0.24f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun PackageBox(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.5f, h * 0.15f)
                lineTo(w * 0.83f, h * 0.32f)
                lineTo(w * 0.83f, h * 0.68f)
                lineTo(w * 0.5f, h * 0.85f)
                lineTo(w * 0.17f, h * 0.68f)
                lineTo(w * 0.17f, h * 0.32f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.17f, h * 0.32f), Offset(w * 0.5f, h * 0.50f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.83f, h * 0.32f), Offset(w * 0.5f, h * 0.50f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.5f, h * 0.50f), Offset(w * 0.5f, h * 0.85f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun BubbleChat(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.24f, h * 0.74f)
                lineTo(w * 0.17f, h * 0.84f)
                lineTo(w * 0.35f, h * 0.76f)
                lineTo(w * 0.74f, h * 0.76f)
                quadraticTo(w * 0.84f, h * 0.76f, w * 0.84f, h * 0.65f)
                lineTo(w * 0.84f, h * 0.29f)
                quadraticTo(w * 0.84f, h * 0.18f, w * 0.74f, h * 0.18f)
                lineTo(w * 0.26f, h * 0.18f)
                quadraticTo(w * 0.16f, h * 0.18f, w * 0.16f, h * 0.29f)
                lineTo(w * 0.16f, h * 0.65f)
                quadraticTo(w * 0.16f, h * 0.74f, w * 0.24f, h * 0.74f)
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ShieldCheck(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.5f, h * 0.15f)
                lineTo(w * 0.81f, h * 0.26f)
                lineTo(w * 0.81f, h * 0.52f)
                cubicTo(w * 0.81f, h * 0.71f, w * 0.66f, h * 0.81f, w * 0.5f, h * 0.87f)
                cubicTo(w * 0.34f, h * 0.81f, w * 0.19f, h * 0.71f, w * 0.19f, h * 0.52f)
                lineTo(w * 0.19f, h * 0.26f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Bolt(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.56f, h * 0.15f)
                lineTo(w * 0.25f, h * 0.54f)
                lineTo(w * 0.49f, h * 0.54f)
                lineTo(w * 0.44f, h * 0.85f)
                lineTo(w * 0.75f, h * 0.46f)
                lineTo(w * 0.51f, h * 0.46f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ServerLink(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawRoundRect(tint, Offset(w * 0.16f, h * 0.21f), Size(w * 0.68f, h * 0.23f), CornerRadius(6f, 6f), Stroke(sw))
            drawRoundRect(tint, Offset(w * 0.16f, h * 0.56f), Size(w * 0.68f, h * 0.23f), CornerRadius(6f, 6f), Stroke(sw))
            drawCircle(tint, sw * 0.65f, Offset(w * 0.30f, h * 0.325f))
            drawCircle(tint, sw * 0.65f, Offset(w * 0.30f, h * 0.675f))
        }
    }

    @Composable
    fun Search(tint: Color = Brand.Muted, size: Dp = 16.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawCircle(tint, w * 0.29f, Offset(w * 0.44f, h * 0.44f), style = Stroke(sw))
            drawLine(tint, Offset(w * 0.66f, h * 0.66f), Offset(w * 0.85f, h * 0.85f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun ScreenshotMark(tint: Color = Color.White, size: Dp = 21.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.7.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawLine(tint, Offset(w * 0.18f, h * 0.36f), Offset(w * 0.18f, h * 0.18f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.18f, h * 0.18f), Offset(w * 0.36f, h * 0.18f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.64f, h * 0.18f), Offset(w * 0.82f, h * 0.18f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.82f, h * 0.18f), Offset(w * 0.82f, h * 0.36f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.18f, h * 0.64f), Offset(w * 0.18f, h * 0.82f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.18f, h * 0.82f), Offset(w * 0.36f, h * 0.82f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.64f, h * 0.82f), Offset(w * 0.82f, h * 0.82f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.82f, h * 0.82f), Offset(w * 0.82f, h * 0.64f), sw, StrokeCap.Round)
            drawCircle(tint, w * 0.12f, Offset(w * 0.5f, h * 0.5f), style = Stroke(sw))
        }
    }

    @Composable
    fun RecordFrames(tint: Color = Color.White, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            // 外层连帧画框（2x2 连续分镜网格 + 右上角红点录制标识）
            drawRoundRect(
                tint,
                Offset(w * 0.15f, h * 0.18f),
                Size(w * 0.70f, h * 0.64f),
                CornerRadius(w * 0.12f, w * 0.12f),
                Stroke(sw)
            )
            drawLine(tint, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.82f), sw * 0.85f)
            drawLine(tint, Offset(w * 0.15f, h * 0.50f), Offset(w * 0.85f, h * 0.50f), sw * 0.85f)
            // 右上角录制红点
            drawCircle(Color(0xFFEF4444), w * 0.11f, Offset(w * 0.83f, h * 0.21f))
        }
    }

    @Composable
    fun NotePen(tint: Color = Color.White, size: Dp = 21.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.7.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawRoundRect(tint, Offset(w * 0.34f, h * 0.15f), Size(w * 0.32f, h * 0.43f), CornerRadius(w * 0.16f, w * 0.16f), Stroke(sw))
            val arc = Path().apply {
                moveTo(w * 0.22f, h * 0.48f)
                cubicTo(w * 0.22f, h * 0.74f, w * 0.78f, h * 0.74f, w * 0.78f, h * 0.48f)
            }
            drawPath(arc, tint, style = Stroke(sw, cap = StrokeCap.Round))
            drawLine(tint, Offset(w * 0.5f, h * 0.70f), Offset(w * 0.5f, h * 0.85f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.36f, h * 0.85f), Offset(w * 0.64f, h * 0.85f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun PaperPlane(tint: Color = Color.White, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.7.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.84f, h * 0.18f)
                lineTo(w * 0.16f, h * 0.46f)
                lineTo(w * 0.46f, h * 0.56f)
                lineTo(w * 0.56f, h * 0.84f)
                close()
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.46f, h * 0.56f), Offset(w * 0.82f, h * 0.20f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Download(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            // 竖轴 + 向下箭头
            drawLine(tint, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.64f), sw, StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(w * 0.30f, h * 0.46f)
                lineTo(w * 0.50f, h * 0.66f)
                lineTo(w * 0.70f, h * 0.46f)
            }
            drawPath(arrow, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // 极简底部托盘
            val tray = Path().apply {
                moveTo(w * 0.18f, h * 0.72f)
                lineTo(w * 0.18f, h * 0.78f)
                quadraticTo(w * 0.18f, h * 0.84f, w * 0.25f, h * 0.84f)
                lineTo(w * 0.75f, h * 0.84f)
                quadraticTo(w * 0.82f, h * 0.84f, w * 0.82f, h * 0.78f)
                lineTo(w * 0.82f, h * 0.72f)
            }
            drawPath(tray, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ChevronRight(tint: Color = Brand.Subtle, size: Dp = 17.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.38f, h * 0.24f)
                lineTo(w * 0.64f, h * 0.50f)
                lineTo(w * 0.38f, h * 0.76f)
            }
            drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ReplyArrow(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val arrow = Path().apply {
                moveTo(w * 0.40f, h * 0.22f)
                lineTo(w * 0.18f, h * 0.44f)
                lineTo(w * 0.40f, h * 0.66f)
            }
            drawPath(arrow, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val curve = Path().apply {
                moveTo(w * 0.20f, h * 0.44f)
                lineTo(w * 0.56f, h * 0.44f)
                cubicTo(w * 0.74f, h * 0.44f, w * 0.84f, h * 0.56f, w * 0.84f, h * 0.78f)
            }
            drawPath(curve, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun CopyDoc(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawRoundRect(tint, Offset(w * 0.34f, h * 0.16f), Size(w * 0.50f, h * 0.56f), CornerRadius(w * 0.10f, w * 0.10f), Stroke(sw))
            val back = Path().apply {
                moveTo(w * 0.34f, h * 0.32f)
                lineTo(w * 0.24f, h * 0.32f)
                quadraticTo(w * 0.16f, h * 0.32f, w * 0.16f, h * 0.40f)
                lineTo(w * 0.16f, h * 0.76f)
                quadraticTo(w * 0.16f, h * 0.84f, w * 0.24f, h * 0.84f)
                lineTo(w * 0.58f, h * 0.84f)
                quadraticTo(w * 0.66f, h * 0.84f, w * 0.66f, h * 0.76f)
                lineTo(w * 0.66f, h * 0.72f)
            }
            drawPath(back, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ShareOut(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawLine(tint, Offset(w * 0.50f, h * 0.62f), Offset(w * 0.50f, h * 0.16f), sw, StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(w * 0.31f, h * 0.34f)
                lineTo(w * 0.50f, h * 0.15f)
                lineTo(w * 0.69f, h * 0.34f)
            }
            drawPath(arrow, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val tray = Path().apply {
                moveTo(w * 0.20f, h * 0.50f)
                lineTo(w * 0.20f, h * 0.76f)
                quadraticTo(w * 0.20f, h * 0.84f, w * 0.28f, h * 0.84f)
                lineTo(w * 0.72f, h * 0.84f)
                quadraticTo(w * 0.80f, h * 0.84f, w * 0.80f, h * 0.76f)
                lineTo(w * 0.80f, h * 0.50f)
            }
            drawPath(tray, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun LinkChain(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val left = Path().apply {
                moveTo(w * 0.44f, h * 0.66f)
                lineTo(w * 0.34f, h * 0.76f)
                cubicTo(w * 0.23f, h * 0.86f, w * 0.09f, h * 0.72f, w * 0.20f, h * 0.61f)
                lineTo(w * 0.34f, h * 0.47f)
                cubicTo(w * 0.41f, h * 0.40f, w * 0.51f, h * 0.42f, w * 0.55f, h * 0.48f)
            }
            val right = Path().apply {
                moveTo(w * 0.56f, h * 0.34f)
                lineTo(w * 0.66f, h * 0.24f)
                cubicTo(w * 0.77f, h * 0.14f, w * 0.91f, h * 0.28f, w * 0.80f, h * 0.39f)
                lineTo(w * 0.66f, h * 0.53f)
                cubicTo(w * 0.59f, h * 0.60f, w * 0.49f, h * 0.58f, w * 0.45f, h * 0.52f)
            }
            drawPath(left, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(right, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun TextSelect(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.65.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawLine(tint, Offset(w * 0.22f, h * 0.28f), Offset(w * 0.78f, h * 0.28f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.68f, h * 0.50f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.22f, h * 0.72f), Offset(w * 0.50f, h * 0.72f), sw, StrokeCap.Round)
            // 右下角光标符号
            drawLine(tint, Offset(w * 0.76f, h * 0.58f), Offset(w * 0.76f, h * 0.84f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.68f, h * 0.58f), Offset(w * 0.84f, h * 0.58f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.68f, h * 0.84f), Offset(w * 0.84f, h * 0.84f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun ArchiveBox(tint: Color = Brand.InkSoft, size: Dp = 19.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            // 顶部盒盖
            drawRoundRect(
                tint,
                Offset(w * 0.14f, h * 0.18f),
                Size(w * 0.72f, h * 0.20f),
                CornerRadius(w * 0.06f, w * 0.06f),
                Stroke(sw)
            )
            // 下方盒身
            val body = Path().apply {
                moveTo(w * 0.20f, h * 0.38f)
                lineTo(w * 0.20f, h * 0.76f)
                quadraticTo(w * 0.20f, h * 0.84f, w * 0.28f, h * 0.84f)
                lineTo(w * 0.72f, h * 0.84f)
                quadraticTo(w * 0.80f, h * 0.84f, w * 0.80f, h * 0.76f)
                lineTo(w * 0.80f, h * 0.38f)
            }
            drawPath(body, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // 盒身拉手横线
            drawLine(tint, Offset(w * 0.40f, h * 0.56f), Offset(w * 0.60f, h * 0.56f), sw, StrokeCap.Round)
        }
    }

    /** 全屏扩展：右上与左下双向箭头。 */
    @Composable
    fun Expand(tint: Color = Brand.InkSoft, size: Dp = 16.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val tr = Path().apply {
                moveTo(w * 0.58f, h * 0.18f); lineTo(w * 0.82f, h * 0.18f); lineTo(w * 0.82f, h * 0.42f)
            }
            drawPath(tr, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.54f, h * 0.46f), Offset(w * 0.80f, h * 0.20f), sw, StrokeCap.Round)
            val bl = Path().apply {
                moveTo(w * 0.42f, h * 0.82f); lineTo(w * 0.18f, h * 0.82f); lineTo(w * 0.18f, h * 0.58f)
            }
            drawPath(bl, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.46f, h * 0.54f), Offset(w * 0.20f, h * 0.80f), sw, StrokeCap.Round)
        }
    }

    /** 源码切换：< > 双尖括号。 */
    @Composable
    fun CodeBrackets(tint: Color = Brand.InkSoft, size: Dp = 17.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val left = Path().apply {
                moveTo(w * 0.38f, h * 0.26f); lineTo(w * 0.16f, h * 0.50f); lineTo(w * 0.38f, h * 0.74f)
            }
            val right = Path().apply {
                moveTo(w * 0.62f, h * 0.26f); lineTo(w * 0.84f, h * 0.50f); lineTo(w * 0.62f, h * 0.74f)
            }
            drawPath(left, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(right, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** 拍照：机身 + 镜头。 */
    @Composable
    fun Camera(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val body = Path().apply {
                moveTo(w * 0.14f, h * 0.34f); lineTo(w * 0.32f, h * 0.34f); lineTo(w * 0.40f, h * 0.22f)
                lineTo(w * 0.60f, h * 0.22f); lineTo(w * 0.68f, h * 0.34f); lineTo(w * 0.86f, h * 0.34f)
                lineTo(w * 0.86f, h * 0.80f); lineTo(w * 0.14f, h * 0.80f); close()
            }
            drawPath(body, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(tint, w * 0.14f, Offset(w * 0.50f, h * 0.56f), style = Stroke(sw))
        }
    }

    /** 相册：画框 + 山 + 太阳。 */
    @Composable
    fun ImageFrame(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            drawRoundRect(tint, Offset(w * 0.16f, h * 0.20f), androidx.compose.ui.geometry.Size(w * 0.68f, h * 0.60f),
                androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = Stroke(sw))
            drawCircle(tint, w * 0.06f, Offset(w * 0.37f, h * 0.38f), style = Stroke(sw))
            val hill = Path().apply {
                moveTo(w * 0.20f, h * 0.74f); lineTo(w * 0.42f, h * 0.53f); lineTo(w * 0.56f, h * 0.66f)
                lineTo(w * 0.66f, h * 0.57f); lineTo(w * 0.81f, h * 0.71f)
            }
            drawPath(hill, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    /** 选择更多照片：画框角 + 加号。 */
    @Composable
    fun ImagePlus(tint: Color = Brand.Ink, size: Dp = 20.dp) {
        Canvas(Modifier.size(size)) {
            val sw = 1.6.dp.toPx()
            val w = this.size.width; val h = this.size.height
            val frame = Path().apply {
                moveTo(w * 0.60f, h * 0.20f); lineTo(w * 0.24f, h * 0.20f)
                quadraticTo(w * 0.16f, h * 0.20f, w * 0.16f, h * 0.28f)
                lineTo(w * 0.16f, h * 0.72f); quadraticTo(w * 0.16f, h * 0.80f, w * 0.24f, h * 0.80f)
                lineTo(w * 0.76f, h * 0.80f); quadraticTo(w * 0.84f, h * 0.80f, w * 0.84f, h * 0.72f)
                lineTo(w * 0.84f, h * 0.52f)
            }
            drawPath(frame, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(w * 0.76f, h * 0.12f), Offset(w * 0.76f, h * 0.36f), sw, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.64f, h * 0.24f), Offset(w * 0.88f, h * 0.24f), sw, StrokeCap.Round)
        }
    }
}
