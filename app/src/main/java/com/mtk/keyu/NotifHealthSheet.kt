package com.mtk.keyu

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 通知达标体检底部抽屉（实色纯白 24dp 顶圆角，对齐全站标准抽屉）：
 * - 实时检测系统通知总开关、高优消息渠道（reply_v2）、忽略电池优化三项硬指标；
 * - 自动识别手机品牌并直跳自启动/后台启动管理页，附一键「发送一条测试强提醒」。
 */
@Composable
fun NotifHealthSheetDialog(
    permTick: Int,
    prefs: SharedPreferences,
    onVisitedAutoStart: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val rom = remember { RomNotifHelper.detectRom() }

    val notifOk = remember(permTick) {
        ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    val channelOk = remember(permTick) { Notify.isReplyChannelReady(ctx) }
    val batteryOk = remember(permTick) {
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }
    var autoStartVisited by remember(permTick) {
        mutableStateOf(prefs.getBoolean(NotifPrefs.KEY_AUTOSTART_VISITED, false))
    }

    val sysReadyCount = listOf(notifOk, channelOk, batteryOk).count { it }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x3D0C0D10))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 580.dp)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color.White)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD0D4E0))
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "通知达标体检",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "系统权限已达标 $sysReadyCount / 3 项 · ${rom.displayName}",
                            fontSize = 12.sp,
                            color = Brand.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(2.dp))

                HealthCheckItem(
                    title = "系统通知总开关",
                    desc = "允许应用在桌面、通知栏与锁屏界面展示新消息",
                    ready = notifOk,
                    readyLabel = "已开启",
                    pendingLabel = "去开启",
                    onClick = { RomNotifHelper.openAppNotifSettings(ctx) }
                )

                HealthCheckItem(
                    title = "重要消息横幅与响铃",
                    desc = "确认「重要消息提醒」渠道开启横幅弹窗、锁屏显示与响铃",
                    ready = channelOk,
                    readyLabel = "已达标",
                    pendingLabel = "去开启",
                    onClick = { RomNotifHelper.openChannelSettings(ctx) }
                )

                HealthCheckItem(
                    title = "忽略电池优化",
                    desc = "防止息屏休眠后系统冻结后台长连接与及时唤醒",
                    ready = batteryOk,
                    readyLabel = "已豁免",
                    pendingLabel = "去设置",
                    onClick = { RomNotifHelper.openBatteryOptimization(ctx) }
                )

                HealthCheckItem(
                    title = rom.autoStartLabel,
                    desc = rom.guideText,
                    ready = autoStartVisited,
                    readyLabel = "已核对",
                    pendingLabel = "去设置",
                    onClick = {
                        prefs.edit().putBoolean(NotifPrefs.KEY_AUTOSTART_VISITED, true).apply()
                        autoStartVisited = true
                        onVisitedAutoStart()
                        RomNotifHelper.openAutoStartSettings(ctx)
                    }
                )

                Spacer(Modifier.height(4.dp))

                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    shape = RoundedCornerShape(13.dp),
                    onClick = {
                        if (Notify.sendTestAlert(ctx)) {
                            AppState.showToast("已发送测试强提醒，请留意顶部横幅与响铃")
                        } else {
                            AppState.showToast("请先开启系统通知总开关", MicroToastIcon.INFO, danger = true)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("发送一条测试强提醒", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HealthCheckItem(
    title: String,
    desc: String,
    ready: Boolean,
    readyLabel: String,
    pendingLabel: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF6F7FA))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (ready) Brand.Success else Brand.Navy)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 11.5.sp, color = Brand.Muted, lineHeight = 16.sp)
        }
        Text(
            if (ready) readyLabel else pendingLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (ready) Brand.Success else Color.White,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (ready) Color.White else Brand.Navy)
                .then(
                    if (ready) Modifier.border(0.7.dp, Color(0xFFD5E8DD), CircleShape) else Modifier
                )
                .padding(horizontal = 11.dp, vertical = 5.dp)
        )
    }
}
