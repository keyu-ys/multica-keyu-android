package com.mtk.keyu

import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.channels.Channel
import kotlin.math.roundToInt

/** 素纸微霜两层语义色板：素白纸面 + 炭墨黑字 + AA 达标冷石板灰，搭配冷雾冰瓷与深靛瓷釉统一全站语义层次。 */
object Brand {
    val Ink = Color(0xFF12141C)
    val InkSoft = Color(0xFF282C38)
    val Lavender = Color(0xFFB2BEE2)
    val LavenderSoft = Color(0xFFF1F3FA)
    val Navy = Color(0xFF1B2550)
    val IndigoAccent = Color(0xFF2D3F82)
    val IndigoSoft = Color(0xFF6E82BF) // 白底 3.74:1：柔和状态微点（区别于未读 Navy）
    val Muted = Color(0xFF626877)      // 白底 5.58:1 / 灰底 5.17:1：AA 达标辅助可读文字
    val Subtle = Color(0xFF868D9E)     // 白底 3.32:1 / 灰底 3.08:1：仅限占位符、装饰箭头与弱态图标
    val Surface = Color(0xFFF5F6F8)
    val SurfaceAlt = Color(0xFFF6F6F9)
    val Border = Color(0xFFECEEF4)
    val BorderStrong = Color(0xFFD0D5E2)
    val Scrim = Color(0x380C0F18)      // 全站统一单层冷墨遮罩（约 22%）
    val Success = Color(0xFF1E8E5A)
    val SuccessSoft = Color(0xFFEDF7F2)
    val SuccessText = Color(0xFF157449) // 白底 5.79:1 / 浅绿底 5.29:1
    val Danger = Color(0xFFD63B30)
    val DangerSoft = Color(0xFFFCECEB)
    val DangerText = Color(0xFFBD2D23)  // 白底 5.89:1 / 浅红底 5.15:1
    val Warning = Color(0xFFD97706)
    val WarningSoft = Color(0xFFFFFBEB)
    val WarningText = Color(0xFFA65604) // 白底 5.31:1 / 浅黄底 5.12:1

    // 精修质感与冰瓷同源语义色
    val CanvasChat = Color(0xFFFDFDFE)
    val CanvasWork = Color(0xFFF6F6F9)
    val BubbleMeStart = Color(0xFFE8EEFD)
    val BubbleMeMid = Color(0xFFF1F4FE)
    val BubbleMeEnd = Color(0xFFEAEFFD)
    val BubbleMeFade = Color(0xFFF2F3F6)
    val BubbleMeBorder = Color(0x242B4BE6)
    val BubbleMeHighlight = Color(0xDCFFFFFF)
    val BubbleMeInk = Color(0xFF151B2E)
    val BubbleMeShadowAmbient = Color(0x1212141C)
    val BubbleMeShadowSpot = Color(0x1B12141C)
    val BubbleHumanBg = Color(0xFFF3F5FA)
    val HumanBadgeBg = Color(0xFFECEFF5)
    val HumanBadgeFg = Color(0xFF555D70)
    val AgentBadgeBg = Color(0xFFEEF1FA)
    val AgentBadgeFg = Color(0xFF3A4674)
    val Hairline = Color(0x0E14182C)
    val CardAmbient = Color(0x16181E3E)
    val CardSpot = Color(0x1E181E3E)
    val AtPillBg = Color(0xFFE7EEFE)
    val AtPillFg = Color(0xFF1B2550)
    val BubbleMeBrush: Brush = Brush.linearGradient(
        0f to BubbleMeStart,
        0.58f to BubbleMeMid,
        1f to BubbleMeEnd
    )

    // 主操作圆钮深靛瓷釉色阶（与待决策已选态同源）
    val PrimaryActionStart = Color(0xFF1A2347)
    val PrimaryActionEnd = Color(0xFF2D3F82)
    val PrimaryActionBrush: Brush = Brush.linearGradient(listOf(PrimaryActionStart, PrimaryActionEnd))
    val PrimaryActionRim = Color(0x38FFFFFF)
    val PrimaryActionDisabled = Color(0xFFD4DCF0)
    val PrimaryActionAmbient = Color(0x261A2347)
    val PrimaryActionSpot = Color(0x361A2347)
}

/**
 * 全站 9 档整数基准字号 + 3 档有效字重（Normal / Medium / SemiBold）+ 等宽数字（tnum）排版规范。
 * 保持系统原生无衬线渲染（零包体积增量），统一跨页面视觉节奏。
 */
object BrandType {
    val Display = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val PageTitle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val SheetTitle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val BodyReading = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal)
    val ListTitle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val ListTitleStrong = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val BodyCompact = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal)
    val BodyCompactNum = BodyCompact.copy(fontFeatureSettings = "tnum")
    val Caption = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
    val CaptionMedium = Caption.copy(fontWeight = FontWeight.Medium)
    val CaptionNum = Caption.copy(fontFeatureSettings = "tnum")
    val MicroBadge = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
    val TinyCode = TextStyle(
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = FontFamily.Monospace,
    )
    val InlineCode = TextStyle(
        fontSize = 13.sp,
        fontFamily = FontFamily.Monospace,
    )
}

fun TextStyle.tnum(): TextStyle = copy(fontFeatureSettings = "tnum")

val BrandTypography = Typography(
    headlineSmall = BrandType.Display,
    titleLarge = BrandType.PageTitle,
    titleMedium = BrandType.SheetTitle,
    titleSmall = BrandType.ListTitle,
    bodyLarge = BrandType.BodyReading,
    bodyMedium = BrandType.ListTitle.copy(fontWeight = FontWeight.Normal),
    bodySmall = BrandType.BodyCompact,
    labelLarge = BrandType.ListTitle,
    labelMedium = BrandType.CaptionMedium,
    labelSmall = BrandType.MicroBadge,
)

/** 清晰高对比的文本选中样式：冷靛浅底 + 深靛水滴手柄，与全站素纸微霜体系一致。 */
private val BrandSelectionColors = TextSelectionColors(
    handleColor = Brand.Navy,
    backgroundColor = Brand.Navy.copy(alpha = 0.22f)
)

@Composable
fun BrandTheme(hostInAppLinks: Boolean = false, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = Brand.Navy,
        onPrimary = Color.White,
        secondary = Brand.Navy,
        secondaryContainer = Brand.LavenderSoft,
        onSecondaryContainer = Brand.Navy,
        surface = Color.White,
        background = Color.White,
        surfaceVariant = Brand.Surface,
        outline = Brand.Border,
        error = Brand.Danger,
    ),
    typography = BrandTypography,
) {
    val toolbarProvider = remember { OpaqueTextContextMenuProvider() }
    var anchorCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val alreadyHosting = LocalInAppLinkHostActive.current
    val shouldMountLinkHost = hostInAppLinks && !alreadyHosting

    CompositionLocalProvider(
        LocalTextSelectionColors provides BrandSelectionColors,
        LocalTextContextMenuToolbarProvider provides toolbarProvider,
        LocalUriHandler provides InAppUriHandler,
        LocalInAppLinkHostActive provides (alreadyHosting || shouldMountLinkHost)
    ) {
        Box(
            Modifier.onGloballyPositioned { anchorCoords = it },
            propagateMinConstraints = true
        ) {
            content()
            if (shouldMountLinkHost) {
                InAppLinkHost()
            }
            val active = toolbarProvider.activeSession
            val coords = anchorCoords
            if (active != null && coords != null && coords.isAttached) {
                OpaqueTextContextMenuPopup(
                    session = active,
                    dataProvider = active.dataProvider,
                    anchorLayoutCoordinates = { anchorCoords }
                )
            }
        }
    }
}

/**
 * 接管 Compose 1.9 文本选区浮条：挂起直至用户点击菜单项或选区消失，替代系统半透明毛玻璃浮窗。
 */
private class OpaqueTextContextMenuProvider : TextContextMenuProvider {
    private val mutatorMutex = MutatorMutex()
    var activeSession by mutableStateOf<ActiveSession?>(null)
        private set

    class ActiveSession(
        val dataProvider: TextContextMenuDataProvider,
        private val closeChannel: Channel<Unit> = Channel(Channel.CONFLATED)
    ) : TextContextMenuSession {
        override fun close() {
            closeChannel.trySend(Unit)
        }

        suspend fun awaitClose() {
            closeChannel.receive()
        }
    }

    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        val session = ActiveSession(dataProvider)
        mutatorMutex.mutate {
            try {
                activeSession = session
                session.awaitClose()
            } finally {
                if (activeSession === session) activeSession = null
            }
        }
    }
}

/**
 * 纯实色高对比度文字选中浮条（替代系统 ActionMode 半透明毛玻璃浮窗）：
 * - 彻底避免小米 HyperOS / 鸿蒙等系统在 Compose 画布上把「复制 / 全选」菜单渲染成半透明灰底，导致菜单字与正文叠在一起看不清；
 * - 优先贴合选区正上方弹出，顶部空间不足时自动避让水滴手柄落到选区下方；
 * - `focusable = false` 保持选区手柄可连续拖拽不中断。
 */
@Composable
private fun OpaqueTextContextMenuPopup(
    session: TextContextMenuSession,
    dataProvider: TextContextMenuDataProvider,
    anchorLayoutCoordinates: () -> LayoutCoordinates?
) {
    val items = dataProvider.data().components
        .filterIsInstance<TextContextMenuItem>()
        .filter { it.label.isNotBlank() }
    if (items.isEmpty()) return

    val density = LocalDensity.current
    val marginPx = with(density) { 12.dp.roundToPx() }
    val gapAbovePx = with(density) { 12.dp.roundToPx() }
    val gapBelowPx = with(density) { 30.dp.roundToPx() }
    val topSafePx = with(density) { 52.dp.roundToPx() }

    val positionProvider = remember(dataProvider, anchorLayoutCoordinates, marginPx, gapAbovePx, gapBelowPx, topSafePx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val coords = runCatching { anchorLayoutCoordinates() }.getOrNull()
                val sel = if (coords != null && coords.isAttached) {
                    runCatching { dataProvider.contentBounds(coords) }.getOrNull()
                } else null

                val selLeft = anchorBounds.left + (sel?.left?.roundToInt() ?: (anchorBounds.width / 2))
                val selRight = anchorBounds.left + (sel?.right?.roundToInt() ?: (anchorBounds.width / 2))
                val selTop = anchorBounds.top + (sel?.top?.roundToInt() ?: (anchorBounds.height / 2))
                val selBottom = anchorBounds.top + (sel?.bottom?.roundToInt() ?: (anchorBounds.height / 2))

                val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                val x = ((selLeft + selRight) / 2 - popupContentSize.width / 2).coerceIn(marginPx, maxX)

                val aboveY = selTop - popupContentSize.height - gapAbovePx
                val belowY = selBottom + gapBelowPx
                val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(topSafePx)
                val y = when {
                    aboveY >= topSafePx -> aboveY
                    belowY <= maxY -> belowY
                    else -> aboveY.coerceIn(topSafePx, maxY)
                }
                return IntOffset(x, y)
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = { session.close() },
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            clippingEnabled = true
        )
    ) {
        val shape = RoundedCornerShape(14.dp)
        Box(Modifier.padding(horizontal = 12.dp)) {
            Row(
                Modifier
                    .shadow(10.dp, shape, clip = false, ambientColor = Color(0x280C0E18), spotColor = Color(0x360C0E18))
                    .clip(shape)
                    .background(Color(0xFF181B24))
                    .border(0.6.dp, Color(0x1FFFFFFF), shape)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        Box(
                            Modifier
                                .width(0.8.dp)
                                .height(18.dp)
                                .background(Color(0x2EFFFFFF))
                        )
                    }
                    Text(
                        text = item.label,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { item.onClick(session) }
                            .padding(horizontal = 15.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
