package com.mtk.keyu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「免确认装包与日志」原生二级页：
 * - 与「通知与提醒」保持完全一致的素纸微霜原生分组列表（纯白 16dp 圆角组 + 单色细线图标 + 极轻灰分割线）；
 * - 小窗 / 分屏或自动发现配对端口时切换为极简 6 格数字框，输满第 6 位自动完成配对。
 */
@Composable
fun LocalEngineScreen(
    permTick: Int,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val rom = remember { RomNotifHelper.detectRom() }
    val isXiaomi = rom == RomKind.XIAOMI

    val engineVer = LocalShellEngine.statusVersion.intValue
    val status = remember(permTick, engineVer) { LocalShellEngine.status(ctx) }
    val pairingPhase by LocalShellEngine.pairingPhase
    val discoveredPort by LocalShellEngine.pairingPort
    val autoReconnectWatching by LocalShellEngine.autoReconnectWatching

    val inMultiWindow = AppState.inMultiWindowMode.value ||
        (ctx as? android.app.Activity)?.isInMultiWindowMode == true

    var prereq by remember { mutableStateOf(LocalShellEngine.readPrereqState(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var feedbackErr by remember { mutableStateOf(false) }
    var showManualPair by remember { mutableStateOf(false) }
    var manualPort by remember { mutableStateOf("") }
    var manualCode by remember { mutableStateOf("") }
    var editPortExpanded by remember { mutableStateOf(false) }
    var autoTriedThisVisit by remember { mutableStateOf(false) }

    LaunchedEffect(discoveredPort) {
        if (discoveredPort in 1024..65535) {
            manualPort = discoveredPort.toString()
            editPortExpanded = false
        }
    }

    LaunchedEffect(permTick, engineVer, pairingPhase, discoveredPort) {
        prereq = LocalShellEngine.readPrereqState(ctx)
    }

    LaunchedEffect(status) {
        feedback = ""
        feedbackErr = false
        autoTriedThisVisit = false
        while (status == LocalShellEngine.Status.NOT_PAIRED || status == LocalShellEngine.Status.PAIRED_STOPPED) {
            prereq = LocalShellEngine.readPrereqState(ctx)
            delay(1_200L)
        }
    }

    LaunchedEffect(status, prereq.wifiConnected, prereq.wirelessDebugEnabled, autoReconnectWatching) {
        if (
            status == LocalShellEngine.Status.PAIRED_STOPPED &&
            prereq.wifiConnected &&
            prereq.wirelessDebugEnabled &&
            !autoReconnectWatching &&
            !busy &&
            !autoTriedThisVisit
        ) {
            autoTriedThisVisit = true
            busy = true
            feedback = ""
            feedbackErr = false
            val res = LocalShellEngine.reconnectAndStartDaemon(ctx)
            busy = false
            if (res.isSuccess) {
                LocalAdbPairingService.stop(ctx)
                AppState.showToast("已自动恢复免确认装包")
            } else {
                feedback = res.exceptionOrNull()?.message ?: "恢复失败，请确认无线调试已开启"
                feedbackErr = true
            }
        }
    }

    LaunchedEffect(inMultiWindow, status, prereq.wifiConnected, prereq.devOptionsEnabled) {
        if (
            inMultiWindow &&
            status == LocalShellEngine.Status.NOT_PAIRED &&
            prereq.wifiConnected &&
            prereq.devOptionsEnabled &&
            pairingPhase == LocalShellEngine.PairingPhase.IDLE
        ) {
            LocalAdbPairingService.start(ctx)
        }
    }

    LaunchedEffect(permTick) {
        LocalShellEngine.checkAlive(ctx)
    }

    fun submitPairing(port: Int, code: String) {
        if (busy) return
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        busy = true
        feedback = ""
        feedbackErr = false
        scope.launch {
            val res = LocalShellEngine.pairAndStart(ctx, port, code)
            busy = false
            if (res.isSuccess) {
                LocalAdbPairingService.stop(ctx)
                manualCode = ""
                showManualPair = false
                AppState.showToast("免确认装包已就绪")
            } else {
                manualCode = ""
                feedback = res.exceptionOrNull()?.message ?: "配对失败，请核对 6 位配对码"
                feedbackErr = true
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFF6F7FA))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                focusManager.clearFocus(force = true)
                keyboard?.hide()
            }
    ) {
        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
            }
            Text(
                "免确认装包与日志",
                fontSize = if (inMultiWindow) 15.sp else 17.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

        when (status) {
            LocalShellEngine.Status.NOT_PAIRED -> {
                val compactPinMode = inMultiWindow
                LaunchedEffect(compactPinMode) {
                    if (compactPinMode) {
                        feedback = ""
                        feedbackErr = false
                    }
                }
                val activePort = manualPort.toIntOrNull()?.takeIf { it in 1024..65535 }
                    ?: discoveredPort.takeIf { it in 1024..65535 }
                    ?: 0

                if (compactPinMode) {
                    CompactPinPairingBody(
                        discoveredPort = discoveredPort,
                        activePort = activePort,
                        portText = manualPort,
                        onPortChange = { manualPort = it },
                        editPortExpanded = editPortExpanded,
                        onToggleEditPort = { editPortExpanded = !editPortExpanded },
                        code = manualCode,
                        onCodeChange = { next ->
                            manualCode = next
                            if (next.length == 6 && activePort in 1024..65535 && !busy) {
                                submitPairing(activePort, next)
                            }
                        },
                        busy = busy,
                        feedback = feedback,
                        feedbackErr = feedbackErr,
                        inMultiWindow = inMultiWindow,
                        onOpenWirelessDebug = {
                            LocalAdbPairingService.start(ctx)
                            LocalShellEngine.openDeveloperOptionsOrAbout(ctx, preferAdjacent = true)
                        },
                        onSubmit = { submitPairing(activePort, manualCode) },
                    )
                } else {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .imePadding()
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GroupTitle("准备")
                        SettingsGroup {
                            EngineActionRow(
                                icon = { AppIcons.ServerLink(Brand.InkSoft, ROW_ICON) },
                                title = "连接 Wi-Fi",
                                status = if (prereq.wifiConnected) "已连接" else "去连接",
                                highlight = !prereq.wifiConnected,
                                showChevron = !prereq.wifiConnected,
                                onClick = if (prereq.wifiConnected) null else {
                                    { LocalShellEngine.openWifiSettings(ctx) }
                                }
                            )
                            GroupDivider()
                            EngineActionRow(
                                icon = { AppIcons.ShieldCheck(Brand.InkSoft, ROW_ICON) },
                                title = "开发者选项",
                                status = if (prereq.devOptionsEnabled) "已开启" else "去开启",
                                highlight = !prereq.devOptionsEnabled,
                                showChevron = !prereq.devOptionsEnabled,
                                onClick = if (prereq.devOptionsEnabled) null else {
                                    { LocalShellEngine.openDeveloperOptionsOrAbout(ctx) }
                                }
                            )
                            GroupDivider()
                            EngineActionRow(
                                icon = { AppIcons.Bolt(Brand.InkSoft, ROW_ICON) },
                                title = "无线调试",
                                status = if (prereq.wirelessDebugEnabled) "已开启" else "去开启",
                                highlight = !prereq.wirelessDebugEnabled,
                                showChevron = !prereq.wirelessDebugEnabled,
                                onClick = {
                                    if (prereq.devOptionsEnabled) LocalAdbPairingService.start(ctx)
                                    val opened = LocalShellEngine.openDeveloperOptionsOrAbout(ctx)
                                    if (!opened) {
                                        AppState.showToast("连点版本号 7 次解锁开发者选项", MicroToastIcon.INFO)
                                    }
                                }
                            )
                        }

                        GroupTitle("配对")
                        SettingsGroup {
                            EngineActionRow(
                                icon = { AppIcons.Bolt(Brand.Navy, ROW_ICON) },
                                title = if (!prereq.devOptionsEnabled) "前往开启开发者选项" else "前往无线调试配对",
                                status = if (pairingPhase == LocalShellEngine.PairingPhase.SEARCHING) "监听中" else "开始",
                                highlight = true,
                                showChevron = true,
                                onClick = {
                                    LocalAdbPairingService.start(ctx)
                                    val opened = LocalShellEngine.openDeveloperOptionsOrAbout(ctx, preferAdjacent = false)
                                    if (!opened) {
                                        AppState.showToast("连点版本号 7 次解锁开发者选项", MicroToastIcon.INFO)
                                    }
                                }
                            )
                            GroupDivider()
                            EngineActionRow(
                                icon = { AppIcons.Pencil(Brand.InkSoft, ROW_ICON) },
                                title = "手动输入端口与配对码",
                                status = if (showManualPair) "收起" else "展开",
                                highlight = false,
                                showChevron = false,
                                onClick = { showManualPair = !showManualPair }
                            )
                            AnimatedVisibility(visible = showManualPair) {
                                val manualPortInt = manualPort.toIntOrNull() ?: 0
                                val manualPortReady = manualPortInt in 1024..65535
                                Column(
                                    Modifier.padding(top = 12.dp, bottom = 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = manualPort,
                                        onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                                        label = { Text("配对端口（如 41493）") },
                                        singleLine = true,
                                        enabled = !busy,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(11.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    SixDigitPinInput(
                                        code = manualCode,
                                        enabled = !busy,
                                        focusKey = 0,
                                        onCodeChange = { next ->
                                            manualCode = next
                                            if (next.length == 6 && manualPortReady && !busy) {
                                                submitPairing(manualPortInt, next)
                                            }
                                        },
                                        onDone = { submitPairing(manualPortInt, manualCode) },
                                    )
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            if (busy) "正在配对…" else "输满 6 位自动完成",
                                            fontSize = 12.sp,
                                            color = Brand.Muted,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val canTap = !busy && manualPortReady && manualCode.length == 6
                                        Text(
                                            if (busy) "配对中…" else "确认配对",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (canTap) Brand.Navy else Brand.Subtle,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = canTap) { submitPairing(manualPortInt, manualCode) }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            if (isXiaomi) {
                                "小米：配对仅需一次，完成后可关闭 Wi-Fi 与无线调试。在「无线调试」点出 6 位配对码后，下拉通知栏展开点「输入配对码」即可（需同时开启「USB 调试（安全设置）」）。"
                            } else {
                                "配对仅需一次，完成后可关闭 Wi-Fi 与无线调试。在「无线调试」点出 6 位配对码后，在通知栏点「输入配对码」即可。"
                            },
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = Brand.Muted,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )

                        if (
                            isXiaomi &&
                            (pairingPhase == LocalShellEngine.PairingPhase.SEARCHING ||
                                pairingPhase == LocalShellEngine.PairingPhase.PORT_FOUND)
                        ) {
                            Text(
                                "通知栏未见输入框？去切换原生通知样式",
                                fontSize = 12.sp,
                                color = Brand.Navy,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { LocalShellEngine.openXiaomiNotifStyleSettings(ctx) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        if (feedbackErr && feedback.isNotEmpty()) {
                            Text(
                                feedback,
                                fontSize = 12.sp,
                                color = Brand.Danger,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            LocalShellEngine.Status.UNSUPPORTED -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingsGroup {
                        EngineActionRow(
                            icon = { AppIcons.Info(Brand.InkSoft, ROW_ICON) },
                            title = "需要 Android 11 及以上系统",
                            status = "暂不支持",
                            highlight = false,
                            showChevron = false,
                            onClick = null
                        )
                    }
                    Text(
                        "当前系统版本暂不支持本机无线调试配对，已自动保持标准安装方式。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = Brand.Muted,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }

            LocalShellEngine.Status.READY -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GroupTitle("状态")
                    SettingsGroup {
                        EngineActionRow(
                            icon = { AppIcons.Bolt(Brand.Navy, ROW_ICON) },
                            title = "本地服务",
                            status = "已就绪",
                            highlight = true,
                            showChevron = false,
                            leadingDot = true,
                            onClick = null
                        )
                        GroupDivider()
                        EngineActionRow(
                            icon = { AppIcons.PackageBox(Brand.InkSoft, ROW_ICON) },
                            title = "静默装包与后台更新",
                            status = "已启用",
                            highlight = false,
                            showChevron = false,
                            onClick = null
                        )
                        GroupDivider()
                        EngineActionRow(
                            icon = { AppIcons.DocLines(Brand.InkSoft, ROW_ICON) },
                            title = "按需抓取崩溃日志",
                            status = "已启用",
                            highlight = false,
                            showChevron = false,
                            onClick = null
                        )
                    }

                    GroupTitle("管理")
                    SettingsGroup {
                        EngineActionRow(
                            icon = { AppIcons.CheckCircle(Brand.InkSoft, ROW_ICON) },
                            title = "测试连通性",
                            status = if (busy) "检测中…" else "检测",
                            highlight = !busy,
                            showChevron = false,
                            onClick = if (busy) null else {
                                {
                                    busy = true
                                    scope.launch {
                                        val (ok, ms) = LocalShellEngine.checkAlive(ctx)
                                        busy = false
                                        AppState.showToast(
                                            if (ok) "连接正常（${ms}ms）" else "服务未运行，可重新恢复",
                                            if (ok) MicroToastIcon.CHECK else MicroToastIcon.INFO,
                                            danger = !ok
                                        )
                                    }
                                }
                            }
                        )
                        GroupDivider()
                        EngineActionRow(
                            icon = { AppIcons.LogOut(Brand.Danger, ROW_ICON) },
                            title = "停止服务",
                            status = "停止",
                            highlight = false,
                            showChevron = false,
                            danger = true,
                            onClick = if (busy) null else {
                                {
                                    busy = true
                                    scope.launch {
                                        LocalShellEngine.stopDaemon(ctx)
                                        busy = false
                                        AppState.showToast("已停止，装包将回落系统安装器", MicroToastIcon.INFO)
                                    }
                                }
                            }
                        )
                    }

                    Text(
                        "已脱离 Wi-Fi 与无线调试独立运行；手机重启后需开启一次无线调试即可免密恢复。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = Brand.Muted,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    Spacer(Modifier.height(16.dp))
                }
            }

            LocalShellEngine.Status.PAIRED_STOPPED -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GroupTitle("状态")
                    SettingsGroup {
                        EngineActionRow(
                            icon = { AppIcons.Bolt(Brand.InkSoft, ROW_ICON) },
                            title = "本地服务",
                            status = when {
                                busy -> "恢复中…"
                                autoReconnectWatching -> "监听中"
                                else -> "待恢复"
                            },
                            highlight = autoReconnectWatching,
                            showChevron = false,
                            onClick = null
                        )
                        GroupDivider()
                        when {
                            !prereq.wifiConnected -> {
                                EngineActionRow(
                                    icon = { AppIcons.ServerLink(Brand.Navy, ROW_ICON) },
                                    title = "连接 Wi-Fi 后恢复",
                                    status = "去连接",
                                    highlight = true,
                                    showChevron = true,
                                    onClick = { LocalShellEngine.openWifiSettings(ctx) }
                                )
                            }
                            !prereq.wirelessDebugEnabled -> {
                                EngineActionRow(
                                    icon = { AppIcons.Bolt(Brand.Navy, ROW_ICON) },
                                    title = "开启无线调试并自动恢复",
                                    status = if (autoReconnectWatching) "去开启 · 监听中" else "去开启",
                                    highlight = true,
                                    showChevron = true,
                                    onClick = {
                                        feedback = ""
                                        feedbackErr = false
                                        LocalAdbPairingService.startAutoReconnect(ctx)
                                        LocalShellEngine.openDeveloperOptionsOrAbout(ctx)
                                    }
                                )
                            }
                            else -> {
                                EngineActionRow(
                                    icon = { AppIcons.Bolt(Brand.Navy, ROW_ICON) },
                                    title = "免密一键恢复",
                                    status = if (busy) "恢复中…" else "恢复",
                                    highlight = !busy,
                                    showChevron = !busy,
                                    onClick = if (busy) null else {
                                        {
                                            busy = true
                                            feedback = ""
                                            feedbackErr = false
                                            scope.launch {
                                                val res = LocalShellEngine.reconnectAndStartDaemon(ctx)
                                                busy = false
                                                if (res.isSuccess) {
                                                    LocalAdbPairingService.stop(ctx)
                                                    AppState.showToast("已免密恢复本地服务")
                                                } else {
                                                    feedback = res.exceptionOrNull()?.message ?: "恢复失败，请确认无线调试已开启"
                                                    feedbackErr = true
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    GroupTitle("其他")
                    SettingsGroup {
                        EngineActionRow(
                            icon = { AppIcons.Plug(Brand.InkSoft, ROW_ICON) },
                            title = "重新配对",
                            status = "重置",
                            highlight = false,
                            showChevron = false,
                            onClick = if (busy) null else {
                                {
                                    LocalAdbPairingService.stop(ctx)
                                    LocalShellEngine.resetPairingState(ctx)
                                    feedback = ""
                                    feedbackErr = false
                                    AppState.showToast("已重置配对记录", MicroToastIcon.INFO)
                                }
                            }
                        )
                    }

                    Text(
                        "无需重输配对码。打开「无线调试」后后台自动免密恢复，之后系统自动关闭无线调试也不影响。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = Brand.Muted,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    if (feedbackErr && feedback.isNotEmpty()) {
                        Text(
                            feedback,
                            fontSize = 12.sp,
                            color = Brand.Danger,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

/** 与通知与提醒页 `SystemReachRow` 同源的原生单行设置项。 */
@Composable
private fun EngineActionRow(
    icon: @Composable () -> Unit,
    title: String,
    status: String,
    highlight: Boolean,
    showChevron: Boolean,
    leadingDot: Boolean = false,
    danger: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val mod = if (onClick != null) {
        Modifier.fillMaxWidth().pressOutset(onClick = onClick).padding(vertical = 2.dp)
    } else {
        Modifier.fillMaxWidth().padding(vertical = 2.dp)
    }
    Row(mod, verticalAlignment = Alignment.CenterVertically) {
        RowLead(icon)
        Text(
            title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (danger) Brand.Danger else Brand.Ink,
            modifier = Modifier.weight(1f)
        )
        if (leadingDot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Success))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            status,
            fontSize = 13.sp,
            fontWeight = if (highlight || danger) FontWeight.Medium else FontWeight.Normal,
            color = when {
                danger -> Brand.Danger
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

/** 极简小窗 / 分屏 / 自动发现端口时的 6 格自动提交输码态。 */
@Composable
private fun CompactPinPairingBody(
    discoveredPort: Int,
    activePort: Int,
    portText: String,
    onPortChange: (String) -> Unit,
    editPortExpanded: Boolean,
    onToggleEditPort: () -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    busy: Boolean,
    feedback: String,
    feedbackErr: Boolean,
    inMultiWindow: Boolean,
    onOpenWirelessDebug: () -> Unit,
    onSubmit: () -> Unit,
) {
    val portReady = discoveredPort in 1024..65535
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding()
    ) {
        val narrow = maxWidth < 260.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (narrow) 8.dp else 16.dp, vertical = if (narrow) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .border(0.6.dp, Brand.Border, RoundedCornerShape(16.dp))
                    .padding(horizontal = if (narrow) 10.dp else 15.dp, vertical = if (narrow) 12.dp else 13.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (portReady) Brand.Success else Brand.Navy)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            portReady && narrow -> "端口 :$discoveredPort"
                            portReady -> "端口 :$discoveredPort 已自动识别"
                            narrow -> "等待配对码…"
                            else -> "等待配对码窗口…"
                        },
                        fontSize = if (narrow) 12.5.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (portReady) (if (editPortExpanded) "收起" else "修改") else "去无线调试",
                        fontSize = if (narrow) 11.5.sp else 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Navy,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                if (portReady) onToggleEditPort() else onOpenWirelessDebug()
                            }
                            .padding(horizontal = 5.dp, vertical = 3.dp)
                    )
                }

                AnimatedVisibility(visible = editPortExpanded || !portReady) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { onPortChange(it.filter(Char::isDigit).take(5)) },
                            label = { Text("配对端口（如 41493）") },
                            singleLine = true,
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(if (narrow) 10.dp else 14.dp))
                SixDigitPinInput(
                    code = code,
                    enabled = !busy,
                    focusKey = (discoveredPort shl 1) + (if (inMultiWindow) 1 else 0),
                    onCodeChange = onCodeChange,
                    onDone = onSubmit,
                )

                Spacer(Modifier.height(if (narrow) 8.dp else 10.dp))
                val hintText = when {
                    busy -> "正在配对并启动本地引擎…"
                    feedback.isNotEmpty() -> feedback
                    activePort in 1024..65535 -> "免手输端口 · 输满 6 位自动完成配对"
                    else -> "对照系统弹窗填好端口与 6 位数字"
                }
                Text(
                    hintText,
                    fontSize = if (narrow) 11.sp else 12.sp,
                    color = if (feedbackErr) Brand.Danger else if (activePort in 1024..65535) Brand.Navy else Brand.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                if (activePort !in 1024..65535) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !busy && activePort in 1024..65535 && code.length == 6,
                        colors = ButtonDefaults.buttonColors(containerColor = Brand.Ink, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        onClick = onSubmit
                    ) {
                        Text(if (busy) "配对中…" else "确认配对", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** 6 格数字验证码输入框：单色细边框，输满第 6 位自动提交。 */
@Composable
private fun SixDigitPinInput(
    code: String,
    enabled: Boolean,
    focusKey: Int,
    onCodeChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(focusKey) {
        if (focusKey > 0) {
            delay(140L)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 240.dp
        val gap = if (narrow) 4.dp else 8.dp
        val cellHeight = if (narrow) 38.dp else 48.dp
        val cellRadius = RoundedCornerShape(if (narrow) 8.dp else 11.dp)
        val digitSize = if (narrow) 16.sp else 20.sp

        BasicTextField(
            value = code,
            onValueChange = { raw ->
                val digits = raw.filter(Char::isDigit).take(6)
                onCodeChange(digits)
            },
            enabled = enabled,
            singleLine = true,
            cursorBrush = SolidColor(Color.Transparent),
            textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused },
            decorationBox = {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    repeat(6) { idx ->
                        val ch = code.getOrNull(idx)?.toString().orEmpty()
                        val isCursor = focused && idx == code.length.coerceAtMost(5)
                        val borderColor = when {
                            isCursor -> Brand.Ink
                            ch.isNotEmpty() -> Brand.Navy
                            else -> Brand.Border
                        }
                        val borderWidth = if (isCursor || ch.isNotEmpty()) 1.4.dp else 0.8.dp
                        Box(
                            Modifier
                                .weight(1f)
                                .height(cellHeight)
                                .clip(cellRadius)
                                .background(if (ch.isNotEmpty()) Color.White else Brand.Surface)
                                .border(borderWidth, borderColor, cellRadius),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ch,
                                fontSize = digitSize,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = Brand.Ink
                            )
                        }
                    }
                }
            }
        )
    }
}
