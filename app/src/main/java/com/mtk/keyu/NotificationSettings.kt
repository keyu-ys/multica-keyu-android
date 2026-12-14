package com.mtk.keyu

import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/**
 * 「通知与提醒」原生二级页：
 * 与主设置页完全同源的素纸微霜单色风格（纯白 16dp 分组卡片 + 0.6dp 细边 + 单色细线图标），
 * 集中承载提醒开关、系统触达设置项（只展示真实权限状态）与 3 秒延迟测试通知（可切回桌面或锁屏验证）。
 */
@Composable
fun NotificationSettingsScreen(
    prefs: SharedPreferences,
    control: Control,
    permTick: Int,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val appCtx = ctx.applicationContext
    val rom = remember { RomNotifHelper.detectRom() }

    var workNotify by remember { mutableStateOf(NotifPrefs.isWorkNotifyEnabled(prefs)) }
    var inAppBanner by remember { mutableStateOf(NotifPrefs.isInAppBannerEnabled(prefs)) }
    var countdown by remember { mutableIntStateOf(0) }

    val notifOk = remember(permTick) {
        ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    val channelOk = remember(permTick) { Notify.isReplyChannelReady(ctx) }
    val batteryOk = remember(permTick) {
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }

    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1_000L)
            countdown--
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFF6F7FA))) {
        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
            }
            Text(
                "通知与提醒",
                fontSize = 17.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GroupTitle("提醒")
            SettingsGroup {
                FeatureRow(
                    icon = { AppIcons.Bell(Brand.InkSoft, ROW_ICON) },
                    title = "后台消息通知",
                    checked = control.notif
                ) { control.toggleNotif(it) }
                GroupDivider()
                FeatureRow(
                    icon = { AppIcons.Layers(Brand.InkSoft, ROW_ICON) },
                    title = "工作未读提醒",
                    checked = workNotify
                ) { on ->
                    workNotify = on
                    prefs.edit().putBoolean(NotifPrefs.KEY_WORK_NOTIFY, on).apply()
                }
                GroupDivider()
                FeatureRow(
                    icon = { AppIcons.Sparkle(Brand.InkSoft, ROW_ICON) },
                    title = "应用内顶部横幅",
                    checked = inAppBanner
                ) { on ->
                    inAppBanner = on
                    prefs.edit().putBoolean(NotifPrefs.KEY_INAPP_BANNER, on).apply()
                }
            }

            GroupTitle("系统触达")
            SettingsGroup {
                SystemReachRow(
                    icon = { AppIcons.Bell(Brand.InkSoft, ROW_ICON) },
                    title = "通知权限",
                    status = if (notifOk) "已开启" else "去开启",
                    highlight = !notifOk,
                    showChevron = !notifOk,
                    onClick = { RomNotifHelper.openAppNotifSettings(ctx) }
                )
                GroupDivider()
                SystemReachRow(
                    icon = { AppIcons.Info(Brand.InkSoft, ROW_ICON) },
                    title = "横幅与铃声渠道",
                    status = if (channelOk) "去核对" else "去开启",
                    highlight = !channelOk,
                    showChevron = true,
                    onClick = { RomNotifHelper.openChannelSettings(ctx) }
                )
                GroupDivider()
                SystemReachRow(
                    icon = { AppIcons.Bolt(Brand.InkSoft, ROW_ICON) },
                    title = "电池无限制",
                    status = if (batteryOk) "已开启" else "去开启",
                    highlight = !batteryOk,
                    showChevron = !batteryOk,
                    onClick = { RomNotifHelper.openBatteryOptimization(ctx) }
                )
                GroupDivider()
                SystemReachRow(
                    icon = { AppIcons.ShieldCheck(Brand.InkSoft, ROW_ICON) },
                    title = rom.autoStartLabel,
                    status = "去设置",
                    highlight = false,
                    showChevron = true,
                    onClick = { RomNotifHelper.openAutoStartSettings(ctx) }
                )
            }

            Text(
                "${rom.displayName}：${rom.guideText}",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = Brand.Muted,
                modifier = Modifier.padding(horizontal = 6.dp)
            )

            SettingsGroup {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = countdown == 0) {
                            if (!notifOk) {
                                AppState.showToast("请先开启通知权限", MicroToastIcon.INFO, danger = true)
                                return@clickable
                            }
                            countdown = 3
                            AppState.showToast("3 秒后发送，可切回桌面或锁屏测试")
                            Handler(Looper.getMainLooper()).postDelayed({
                                Notify.sendTestAlert(appCtx)
                            }, 3_000L)
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RowLead { AppIcons.Bell(Brand.Navy, ROW_ICON) }
                    Text(
                        "3 秒后发送测试通知",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (countdown > 0) "${countdown}s…" else "发送",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (countdown > 0) Brand.Muted else Brand.Navy
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SystemReachRow(
    icon: @Composable () -> Unit,
    title: String,
    status: String,
    highlight: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressOutset(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowLead(icon)
        Text(
            title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = Brand.Ink,
            modifier = Modifier.weight(1f)
        )
        Text(
            status,
            fontSize = 13.sp,
            fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
            color = when {
                highlight -> Brand.Navy
                showChevron -> Brand.Muted
                else -> Brand.Subtle
            }
        )
        if (showChevron) {
            Spacer(Modifier.width(2.dp))
            AppIcons.ChevronRight(if (highlight) Brand.Navy else Brand.Subtle, 16.dp)
        }
    }
}

/** 首次未开启通知时的单次轻引导弹窗（实色高对比，仅展示一次，除非卸载重装）。 */
@Composable
fun NotifEnableGuideDialog(
    onDismiss: () -> Unit,
    onEnable: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .border(0.6.dp, Brand.Border, RoundedCornerShape(20.dp))
                .padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Brand.LavenderSoft),
                    contentAlignment = Alignment.Center
                ) {
                    AppIcons.Bell(Brand.Navy, 18.dp)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "开启消息通知",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "仅在聊天或工作有新未读消息时提醒，屏蔽过程进度不打扰。开启后后台与锁屏也能及时收到回复。",
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = Brand.InkSoft
            )
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brand.Surface)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "暂不开启",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.InkSoft
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brand.Navy)
                        .clickable { onEnable() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "去开启",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}
