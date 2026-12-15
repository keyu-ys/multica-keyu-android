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
 * App 前台顶部轻量新消息横幅（Z=30f）：
 * - 极简素纸纯白高对比卡片（14dp 圆角 + 0.65dp 边框 + 柔影），整卡点击直跳，不放冗余按钮；
 * - 上滑 > 20dp 立即收起，4 秒自动隐退。
 */
@Composable
fun InAppNoticeBannerHost(
    onOpenSession: (String, String) -> Unit,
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
        delay(4_000L)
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
            enter = slideInVertically(initialOffsetY = { -it - 40 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it - 40 }) + fadeOut()
        ) {
            if (shown != null) {
                val dismissThresholdPx = with(density) { 20.dp.toPx() }
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                        .offset { IntOffset(0, dragOffsetPx.roundToInt()) }
                        .shadow(
                            elevation = 6.dp,
                            shape = shape,
                            ambientColor = Brand.CardAmbient,
                            spotColor = Brand.CardSpot
                        )
                        .clip(shape)
                        .background(Color.White)
                        .border(0.65.dp, Brand.Border, shape)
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
                                    if (next < -dismissThresholdPx * 1.5f) {
                                        AppState.dismissInAppBanner(shown.id)
                                    }
                                }
                            )
                        }
                        .clickable {
                            AppState.dismissInAppBanner(shown.id)
                            when {
                                shown.sessionId.isNotEmpty() -> onOpenSession(shown.sessionId, shown.agentId)
                                shown.issueId.isNotEmpty() -> onOpenIssue(shown.issueId)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(name = shown.title, avatarUrl = shown.avatarUrl, size = 34.dp)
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
                            if (shown.tag == "@我" || shown.tag == "工作") {
                                Text(
                                    shown.tag,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.AgentBadgeFg,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Brand.AgentBadgeBg)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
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
                }
            }
        }
    }
}
