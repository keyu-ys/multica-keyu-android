package com.mtk.keyu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * App 前台顶部悬浮新消息横幅（Z=30f）：
 * - 当用户留在 App 内查看其他会话或工作页时，实时到达的聊天回复 / 工作 @我从顶部轻巧滑入；
 * - 实色纯白高对比卡片 + 细单边 + 柔和投影，支持点击直跳、上滑 > 24dp 立即收起，4.5 秒自动隐退。
 */
@Composable
fun InAppNoticeBannerHost(
    onOpenSession: (String) -> Unit,
    onOpenIssue: (String) -> Unit,
) {
    val cur = AppState.inAppBanner.value
    var latest by remember { mutableStateOf<AppState.InAppBannerMsg?>(null) }
    if (cur != null) latest = cur
    val shown = cur ?: latest
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var dragOffsetPx by remember(cur?.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(cur?.id) {
        val id = cur?.id ?: return@LaunchedEffect
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        delay(4_500L)
        AppState.dismissInAppBanner(id)
    }

    Box(
        Modifier
            .fillMaxSize()
            .zIndex(30f)
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = cur != null,
            enter = slideInVertically(initialOffsetY = { -it - 48 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it - 48 }) + fadeOut()
        ) {
            if (shown != null) {
                val dismissThresholdPx = with(density) { 24.dp.toPx() }
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                        .offset { IntOffset(0, dragOffsetPx.roundToInt()) }
                        .shadow(
                            elevation = 8.dp,
                            shape = shape,
                            ambientColor = Brand.CardAmbient,
                            spotColor = Brand.CardSpot
                        )
                        .clip(shape)
                        .background(Color.White)
                        .border(0.8.dp, Color(0xFFE2E6F0), shape)
                        .pointerInput(shown.id) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetPx < -dismissThresholdPx) {
                                        AppState.dismissInAppBanner(shown.id)
                                    } else {
                                        dragOffsetPx = 0f
                                    }
                                },
                                onDragCancel = { dragOffsetPx = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    val next = (dragOffsetPx + dragAmount).coerceAtMost(0f)
                                    dragOffsetPx = next
                                    if (next < -dismissThresholdPx * 1.6f) {
                                        AppState.dismissInAppBanner(shown.id)
                                    }
                                }
                            )
                        }
                        .clickable {
                            AppState.dismissInAppBanner(shown.id)
                            when {
                                shown.sessionId.isNotEmpty() -> onOpenSession(shown.sessionId)
                                shown.issueId.isNotEmpty() -> onOpenIssue(shown.issueId)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(name = shown.title, avatarUrl = shown.avatarUrl, size = 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                shown.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                shown.tag,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Navy,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Brand.LavenderSoft)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            shown.summary,
                            fontSize = 12.sp,
                            color = Brand.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "查看",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Navy,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Brand.LavenderSoft)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
