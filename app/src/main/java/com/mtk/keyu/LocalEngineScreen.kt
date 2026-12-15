package com.mtk.keyu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
 * - 全屏未配对态：实时读取 Wi-Fi / 开发者选项 / 无线调试前置条件，已满足自动打勾，仅推进当下待做一步；
 * - 小窗 / 分屏或自动探测到端口态：极简 6 格输码态，免手输端口，输满第 6 位自动提交；
 * - 已就绪 / 待恢复态：素纸微霜原生分组卡片。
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
    val pairingHint by LocalShellEngine.pairingHint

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
        while (status == LocalShellEngine.Status.NOT_PAIRED) {
            prereq = LocalShellEngine.readPrereqState(ctx)
            delay(1_200L)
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
        feedback = "正在配对并启动本地引擎…"
        feedbackErr = false
        scope.launch {
            val res = LocalShellEngine.pairAndStart(ctx, port, code)
            busy = false
            if (res.isSuccess) {
                LocalAdbPairingService.stop(ctx)
                manualCode = ""
                feedback = "配对成功，本地引擎已就绪"
                feedbackErr = false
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
            Text(
                if (busy) "检测中" else "检测",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Navy,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !busy) {
                        busy = true
                        scope.launch {
                            val (ok, ms) = LocalShellEngine.checkAlive(ctx)
                            busy = false
                            feedback = if (ok) "本地引擎连接正常（${ms}ms）" else "当前未运行，请完成配对或恢复"
                            feedbackErr = false
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

        when (status) {
            LocalShellEngine.Status.NOT_PAIRED -> {
                val compactPinMode = inMultiWindow || discoveredPort in 1024..65535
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
                    FullScreenChecklistBody(
                        isXiaomi = isXiaomi,
                        prereq = prereq,
                        pairingPhase = pairingPhase,
                        pairingHint = pairingHint,
                        feedback = feedback,
                        feedbackErr = feedbackErr,
                        busy = busy,
                        showManualPair = showManualPair,
                        onToggleManualPair = { showManualPair = !showManualPair },
                        portText = manualPort,
                        onPortChange = { manualPort = it },
                        code = manualCode,
                        onCodeChange = { next ->
                            manualCode = next
                            val p = manualPort.toIntOrNull() ?: 0
                            if (next.length == 6 && p in 1024..65535 && !busy) {
                                submitPairing(p, next)
                            }
                        },
                        onManualSubmit = { submitPairing(manualPort.toIntOrNull() ?: 0, manualCode) },
                        onOpenNotifStyle = { LocalShellEngine.openXiaomiNotifStyleSettings(ctx) },
                        onStartPairing = {
                            LocalAdbPairingService.start(ctx)
                            val openedDev = LocalShellEngine.openDeveloperOptionsOrAbout(ctx, preferAdjacent = false)
                            feedback = if (!openedDev) {
                                "已打开关于手机，连点版本号 7 次解锁后再返回开始"
                            } else if (isXiaomi) {
                                "已直达无线调试；点出 6 位配对码后下拉通知栏展开点「输入配对码」"
                            } else {
                                "已直达无线调试；点「使用配对码配对」后在通知栏点「输入配对码」"
                            }
                            feedbackErr = false
                        },
                    )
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
                        Text("需要 Android 11 及以上系统", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                        Spacer(Modifier.height(4.dp))
                        Text("当前系统暂不支持无线调试配对，已自动保持标准安装方式。", fontSize = 12.5.sp, color = Brand.Muted)
                    }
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
                    SettingsGroup {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RowLead { AppIcons.Bolt(Brand.Navy, ROW_ICON) }
                            Text("内置极速引擎", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Success))
                            Spacer(Modifier.width(5.dp))
                            Text("已就绪", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Brand.Navy)
                        }
                        GroupDivider()
                        EngineMetaRow("常驻通道", "脱离 Wi-Fi 与无线调试可用")
                        GroupDivider()
                        EngineMetaRow("安全边界", "127.0.0.1 回环 · 256 位随机令牌")
                        GroupDivider()
                        EngineMetaRow("开放能力", "静默装包 · 后台更新 · 崩溃日志")
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    val (ok, ms) = LocalShellEngine.checkAlive(ctx)
                                    busy = false
                                    feedback = if (ok) "本地引擎连接正常（${ms}ms）" else "守护进程已退出，可重新恢复"
                                    feedbackErr = !ok
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, Brand.Border),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("测试连通性", fontSize = 13.5.sp, color = Brand.InkSoft)
                        }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    LocalShellEngine.stopDaemon(ctx)
                                    busy = false
                                    feedback = "已停止，装包将自动回落到系统安装器"
                                    feedbackErr = false
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, Brand.Border),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Text("停止引擎", fontSize = 13.5.sp, color = Brand.InkSoft)
                        }
                    }

                    if (feedback.isNotEmpty()) {
                        Text(
                            feedback,
                            fontSize = 12.5.sp,
                            color = if (feedbackErr) Brand.Danger else Brand.Navy,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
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
                    SettingsGroup {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RowLead { AppIcons.Bolt(Brand.InkSoft, ROW_ICON) }
                            Text("已配对 · 待恢复", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "无需重新输配对码。连上 Wi-Fi 并保持「无线调试」开启，点下方按钮即可恢复。",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = Brand.Muted
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                enabled = !busy,
                                colors = ButtonDefaults.buttonColors(containerColor = Brand.Ink, contentColor = Color.White),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                                onClick = {
                                    busy = true
                                    feedback = "正在恢复本地引擎…"
                                    feedbackErr = false
                                    scope.launch {
                                        val res = LocalShellEngine.reconnectAndStartDaemon(ctx)
                                        busy = false
                                        if (res.isSuccess) {
                                            feedback = "已免密重连并启动本地引擎"
                                            feedbackErr = false
                                        } else {
                                            feedback = res.exceptionOrNull()?.message ?: "恢复失败"
                                            feedbackErr = true
                                        }
                                    }
                                }
                            ) {
                                Text("一键恢复", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { LocalShellEngine.openDeveloperOptionsOrAbout(ctx) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.8.dp, Brand.Border),
                                modifier = Modifier.height(44.dp)
                            ) {
                                Text("开无线调试", fontSize = 13.sp, color = Brand.InkSoft)
                            }
                        }
                    }

                    Text(
                        "需要换用新配对？点此重置",
                        fontSize = 12.5.sp,
                        color = Brand.Navy,
                        modifier = Modifier
                            .clickable(enabled = !busy) {
                                LocalShellEngine.resetPairingState(ctx)
                                feedback = ""
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )

                    if (feedback.isNotEmpty()) {
                        Text(
                            feedback,
                            fontSize = 12.5.sp,
                            color = if (feedbackErr) Brand.Danger else Brand.Navy,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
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
                            label = { Text("配对端口（如 37421）") },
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

/** 全屏未配对态：实时前置检查清单 + 直达系统页 + 小米通知样式快捷修复。 */
@Composable
private fun FullScreenChecklistBody(
    isXiaomi: Boolean,
    prereq: LocalShellEngine.PrereqState,
    pairingPhase: LocalShellEngine.PairingPhase,
    pairingHint: String,
    feedback: String,
    feedbackErr: Boolean,
    busy: Boolean,
    showManualPair: Boolean,
    onToggleManualPair: () -> Unit,
    portText: String,
    onPortChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    onManualSubmit: () -> Unit,
    onOpenNotifStyle: () -> Unit,
    onStartPairing: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding()
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp)
            ) {
                AppIcons.Bolt(Brand.Muted, 13.5.dp)
                Spacer(Modifier.width(5.dp))
                Text("静默装包 · 后台更新 · 崩溃日志", fontSize = 12.5.sp, color = Brand.Muted)
            }

            SettingsGroup {
                StepStatusRow(
                    step = 1,
                    done = prereq.wifiConnected,
                    current = !prereq.wifiConnected,
                    title = "连接 Wi-Fi",
                    subtitle = "配对仅需一次，完成后可关闭 Wi-Fi",
                    stateText = if (prereq.wifiConnected) "已满足" else "待连接",
                )
                GroupDivider()
                StepStatusRow(
                    step = 2,
                    done = prereq.devOptionsEnabled,
                    current = prereq.wifiConnected && !prereq.devOptionsEnabled,
                    title = "开启开发者选项",
                    subtitle = "未解锁时在关于手机连点版本号 7 次",
                    stateText = if (prereq.devOptionsEnabled) "已满足" else "待解锁",
                )
                GroupDivider()
                StepStatusRow(
                    step = 3,
                    done = prereq.wirelessDebugEnabled,
                    current = prereq.wifiConnected && prereq.devOptionsEnabled,
                    title = "开启无线调试并配对",
                    subtitle = if (isXiaomi) {
                        "开启「无线调试」与「USB 调试（安全设置）」，弹出 6 位码后下拉通知栏展开点「输入配对码」即可（也支持小窗/分屏自动填码）"
                    } else {
                        "点「使用配对码配对」后在通知栏直接输入 6 位码"
                    },
                    stateText = if (prereq.wirelessDebugEnabled) "已开启" else "待开启",
                )
            }

            val statusText = when {
                pairingPhase != LocalShellEngine.PairingPhase.IDLE ->
                    pairingHint.ifEmpty { "正在监听本机无线调试配对端口…" }
                feedback.isNotEmpty() -> feedback
                else -> ""
            }
            if (statusText.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (feedbackErr) Brand.Danger.copy(alpha = 0.08f) else Brand.LavenderSoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        statusText,
                        fontSize = 12.sp,
                        color = if (feedbackErr) Brand.Danger else Brand.Navy,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            AnimatedVisibility(visible = showManualPair) {
                SettingsGroup {
                    Text("手动输入端口与配对码", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { onPortChange(it.filter(Char::isDigit).take(5)) },
                        label = { Text("配对端口（如 37421）") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    SixDigitPinInput(
                        code = code,
                        enabled = !busy,
                        focusKey = 0,
                        onCodeChange = onCodeChange,
                        onDone = onManualSubmit,
                    )
                    Spacer(Modifier.height(12.dp))
                    val manualPortReady = (portText.toIntOrNull() ?: 0) in 1024..65535
                    Button(
                        enabled = !busy && manualPortReady && code.length == 6,
                        colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        onClick = onManualSubmit
                    ) {
                        Text(if (busy) "配对中…" else "确认配对", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
        ) {
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Brand.Ink,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    onClick = onStartPairing
                ) {
                    Text(
                        if (!prereq.devOptionsEnabled) "去开启开发者选项" else "去无线调试并开始配对",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isXiaomi) {
                        Text(
                            "切换原生通知样式",
                            fontSize = 12.5.sp,
                            color = Brand.Navy,
                            modifier = Modifier
                                .clickable { onOpenNotifStyle() }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                        Box(Modifier.width(1.dp).height(10.dp).background(Brand.Border))
                    }
                    Text(
                        if (showManualPair) "收起手动输入" else if (isXiaomi) "手动输入" else "手动输入端口与配对码",
                        fontSize = 12.5.sp,
                        color = Brand.Muted,
                        modifier = Modifier
                            .clickable { onToggleManualPair() }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StepStatusRow(
    step: Int,
    done: Boolean,
    current: Boolean,
    title: String,
    subtitle: String,
    stateText: String,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 2.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(
                    when {
                        done -> Brand.SuccessSoft
                        current -> Brand.Ink
                        else -> Brand.Surface
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(Icons.Default.Check, null, tint = Brand.Success, modifier = Modifier.size(13.dp))
            } else {
                Text(
                    step.toString(),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (current) Color.White else Brand.Muted
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    stateText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (done) Brand.Success else if (current) Brand.Navy else Brand.Muted
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = Brand.Muted
            )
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

@Composable
private fun EngineMetaRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.5.sp, color = Brand.Muted, modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Brand.InkSoft)
    }
}
