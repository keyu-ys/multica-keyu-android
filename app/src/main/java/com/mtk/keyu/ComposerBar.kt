package com.mtk.keyu

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 聊天页与任务详情页共用的 26dp 一体化悬浮输入胶囊。
 * 保持与外层底栏上拉呼出 72% 浮层及整块输入区点击唤起键盘的一致契约。
 */
@Composable
fun UnifiedComposerCapsule(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    onFocusAndShowKeyboard: () -> Unit,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    enabled: Boolean = true,
    disabledHint: String = "",
    quoteLabel: String? = null,
    onClearQuote: (() -> Unit)? = null,
    images: List<Uri> = emptyList(),
    onRemoveImage: (Uri) -> Unit = {},
    onPlusClick: () -> Unit,
    showAtButton: Boolean = true,
    atActive: Boolean = false,
    onAtClick: () -> Unit,
    showStopInActionSlot: Boolean = false,
    stopping: Boolean = false,
    onStopClick: () -> Unit = {},
    canSend: Boolean,
    sending: Boolean,
    onSendClick: () -> Unit,
    bottomPadding: Dp = 8.dp,
    glassBackdrop: LiquidGlassBackdropState? = null,
    glassScrollTick: (() -> Int)? = null,
    glassContentVersion: Int = 0,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottomPadding)
            .then(
                if (glassBackdrop != null) {
                    Modifier
                        .shadow(4.dp, RoundedCornerShape(26.dp), clip = false, ambientColor = Color(0x141B2550), spotColor = Color(0x1C1B2550))
                        .liquidGlassSurface(
                            backdrop = glassBackdrop,
                            shape = RoundedCornerShape(26.dp),
                            cornerRadiusDp = 26.dp,
                            style = LiquidGlassStyle.CAPSULE,
                            scrollTick = glassScrollTick,
                            contentVersion = glassContentVersion
                        )
                } else {
                    Modifier
                        .shadow(3.5.dp, RoundedCornerShape(26.dp), ambientColor = Brand.CardAmbient, spotColor = Brand.CardSpot)
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color.White)
                        .border(0.6.dp, Color(0x1A1B2550), RoundedCornerShape(26.dp))
                }
            )
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onFocusAndShowKeyboard()
            }
            .padding(horizontal = 6.dp, vertical = 5.dp)
    ) {
        AnimatedVisibility(visible = !quoteLabel.isNullOrEmpty()) {
            val q = quoteLabel.orEmpty()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 3.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFF4F6FC))
                    .padding(start = 9.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcons.ReplyArrow(Brand.Navy, 13.5.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    q.replace('\n', ' '),
                    fontSize = 12.sp,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 6.dp)
                )
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onClearQuote?.invoke() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, "取消引用", tint = Brand.Subtle, modifier = Modifier.size(14.dp))
                }
            }
        }

        AnimatedVisibility(visible = images.isNotEmpty()) {
            LazyRow(
                Modifier
                    .fillMaxWidth()
                    .claimHorizontalGestures(enabled = true)
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(images, key = { it.toString() }) { uri ->
                    PickedImageThumb(uri) { onRemoveImage(uri) }
                }
            }
        }

        Row(verticalAlignment = Alignment.Bottom) {
            IconButton(
                enabled = enabled,
                onClick = onPlusClick
            ) {
                Icon(Icons.Default.Add, "图片", tint = if (!enabled) Brand.Subtle else Brand.InkSoft)
            }

            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(
                        enabled = enabled,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        onFocusAndShowKeyboard()
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (!enabled) {
                    Text(
                        disabledHint,
                        color = Brand.Subtle,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    if (value.text.isEmpty()) {
                        Text(
                            placeholder,
                            color = if (glassBackdrop != null) Color(0xFF8C93A4) else Brand.Subtle,
                            fontSize = 15.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        textStyle = TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp, color = Brand.Ink),
                        cursorBrush = SolidColor(Brand.Navy),
                        visualTransformation = visualTransformation,
                        maxLines = 6
                    )
                }
            }

            if (enabled && showAtButton) {
                Box(
                    Modifier
                        .padding(bottom = 8.dp, end = 2.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .then(
                            when {
                                atActive -> Modifier.background(Brand.Navy)
                                glassBackdrop != null -> Modifier
                                    .background(Color.White.copy(alpha = 0.56f))
                                    .border(0.6.dp, Color(0x181B2550), CircleShape)
                                else -> Modifier.background(Brand.AtPillBg)
                            }
                        )
                        .clickable(onClick = onAtClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "@",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (atActive) Color.White else Brand.AtPillFg,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }

            if (showStopInActionSlot) {
                IconButton(enabled = !stopping, onClick = onStopClick) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .shadow(
                                elevation = 3.dp,
                                shape = CircleShape,
                                ambientColor = Brand.PrimaryActionAmbient,
                                spotColor = Brand.PrimaryActionSpot
                            )
                            .clip(CircleShape)
                            .background(Brand.PrimaryActionBrush)
                            .border(0.75.dp, Brand.PrimaryActionRim, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (stopping) {
                            CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.5.dp)).background(Color.White))
                        }
                    }
                }
            } else {
                IconButton(enabled = canSend, onClick = onSendClick) {
                    Box(
                        if (canSend) {
                            Modifier
                                .size(34.dp)
                                .shadow(
                                    elevation = 3.dp,
                                    shape = CircleShape,
                                    ambientColor = Brand.PrimaryActionAmbient,
                                    spotColor = Brand.PrimaryActionSpot
                                )
                                .clip(CircleShape)
                                .background(Brand.PrimaryActionBrush)
                                .border(0.75.dp, Brand.PrimaryActionRim, CircleShape)
                        } else {
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Brand.PrimaryActionDisabled)
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        if (sending) {
                            CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(Icons.Default.KeyboardArrowUp, "发送", tint = Color.White, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 底部极简上拉微条（键盘收起时显现，轻点或上拉呼出 72% 活跃浮层）。 */
@Composable
fun ComposerPullHandle(
    dragging: Boolean,
    onClick: () -> Unit
) {
    val handleW by animateDpAsState(
        targetValue = if (dragging) 54.dp else 40.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "composerPullHandleW"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(top = 5.dp, bottom = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .width(handleW)
                .height(3.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (dragging) Brand.Ink.copy(alpha = 0.55f) else Color(0xFFCFD4DF))
        )
    }
}
