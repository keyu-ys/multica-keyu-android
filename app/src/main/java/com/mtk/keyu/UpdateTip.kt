package com.mtk.keyu

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 消息区顶部的一行更新提示（与侧边栏下载图标并存，视觉样式保持极简克制）：
 * - 只要存在高于当前安装版本的可用更新且用户未取消该版本，就持续停留显示（不再 15 秒自动收起）；
 * - 点「×」取消后按 versionCode 持久化记录，当前版本不再出现，直到发布更高版本时再次出现；
 * - 点「更新」原地显示下载进度，下完自动校验并拉起系统安装（复用 AutoUpdater）。
 */
private const val PREF_OTA_DISMISSED_VER = "ota_dismissed_ver"

@Composable
fun UpdateTip(
    api: Api,
    prefs: SharedPreferences,
    glassBackdrop: LiquidGlassBackdropState? = null,
    glassScrollTick: (() -> Int)? = null,
    glassContentVersion: Int = 0,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ota = AppState.otaState.value
    val manifest = ota.manifest
    val curVc = remember(ctx) { AutoUpdater.currentVersionCode(ctx) }
    var dismissedVer by remember { mutableLongStateOf(prefs.getLong(PREF_OTA_DISMISSED_VER, 0L)) }
    val busy = ota.phase in setOf(AppState.OtaPhase.DOWNLOADING, AppState.OtaPhase.VERIFYING, AppState.OtaPhase.INSTALLING)
    val hasNew = manifest != null && manifest.versionCode > curVc
    val visible = hasNew && (
        busy || (ota.phase in setOf(AppState.OtaPhase.AVAILABLE, AppState.OtaPhase.ERROR) && dismissedVer != manifest.versionCode)
    )

    AnimatedVisibility(
        visible = visible && manifest != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        val m = manifest ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
                .shadow(5.dp, shape, ambientColor = Color(0x141B2550), spotColor = Color(0x1C1B2550))
                .then(
                    if (glassBackdrop != null) {
                        Modifier.liquidGlassSurface(
                            backdrop = glassBackdrop,
                            shape = shape,
                            cornerRadiusDp = 18.dp,
                            style = LiquidGlassStyle.ISLAND,
                            scrollTick = glassScrollTick,
                            contentVersion = glassContentVersion
                        )
                    } else {
                        Modifier.liquidGlassOverlay(shape, 18.dp, LiquidGlassTone.LIGHT)
                    }
                )
                .clip(shape)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Navy))
                Spacer(Modifier.width(8.dp))
                Text(
                    when (ota.phase) {
                        AppState.OtaPhase.DOWNLOADING -> "正在下载 ${verLabel(m.versionName)}…"
                        AppState.OtaPhase.VERIFYING -> "正在校验安装包…"
                        AppState.OtaPhase.INSTALLING -> "正在安装 ${verLabel(m.versionName)}…"
                        AppState.OtaPhase.ERROR -> ota.message.ifEmpty { "更新失败" } + "，点更新重试"
                        else -> "新版本 ${verLabel(m.versionName)}" + (m.notes.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                    },
                    fontSize = 12.5.sp,
                    color = if (ota.phase == AppState.OtaPhase.ERROR) Brand.Danger else Brand.InkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!busy) {
                    Text(
                        "更新",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clip(CircleShape)
                            .background(Brand.Navy)
                            .clickable {
                                scope.launch { AutoUpdater.downloadAndInstall(ctx, api, m) }
                            }
                            .padding(horizontal = 11.dp, vertical = 4.dp)
                    )
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).clickable {
                            dismissedVer = m.versionCode
                            prefs.edit().putLong(PREF_OTA_DISMISSED_VER, m.versionCode).apply()
                        },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Close, "取消", tint = Brand.Subtle, modifier = Modifier.size(15.dp)) }
                } else {
                    Spacer(Modifier.width(10.dp))
                }
            }
            if (ota.phase == AppState.OtaPhase.DOWNLOADING) {
                LinearProgressIndicator(
                    progress = { ota.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE1E6F5)
                )
            }
        }
    }
}

