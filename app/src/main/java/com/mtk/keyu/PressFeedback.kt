package com.mtk.keyu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/**
 * 贴边内容的按压反馈：按下时的高亮底向四周外扩 [h] / [v]，并用圆角包住整行，
 * 避免高亮直角紧贴图标与文字边缘、看起来像「错位阴影」。
 *
 * 只外扩绘制与按压区域，不改变自身占位尺寸，原有对齐与间距保持不变；
 * 父容器需在四周至少留出 [h] / [v] 的内边距，否则外扩部分会被父容器裁切。
 */
fun Modifier.pressOutset(
    h: Dp = 8.dp,
    v: Dp = 6.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = this
    .layout { measurable, constraints ->
        val hp = h.roundToPx()
        val vp = v.roundToPx()
        val placeable = measurable.measure(constraints.offset(2 * hp, 2 * vp))
        val w = (placeable.width - 2 * hp).coerceIn(constraints.minWidth, constraints.maxWidth)
        val ht = (placeable.height - 2 * vp).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(w, ht) { placeable.place(-hp, -vp) }
    }
    .clip(shape)
    .clickable(enabled = enabled, onClick = onClick)
    .padding(horizontal = h, vertical = v)
