package com.mtk.keyu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 「免确认装包与日志」原生二级页：
 * - 未配对态采用纯净原生全白引导画布（3 屏可滑动系统示意图 + 极简排版 + 底部主按钮，零网页卡片堆砌）；
 * - 已就绪 / 待恢复态复用设置页素纸微霜原生分组卡片。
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

    val engineVer = LocalShellEngine.statusVersion.intValue
    val status = remember(permTick, engineVer) { LocalShellEngine.status(ctx) }
    val pairingPhase by LocalShellEngine.pairingPhase
    val discoveredPort by LocalShellEngine.pairingPort
    val pairingHint by LocalShellEngine.pairingHint

    var isXiaomi by remember { mutableStateOf(rom == RomKind.XIAOMI) }
    val inMultiWindow = remember(ctx) {
        (ctx as? android.app.Activity)?.isInMultiWindowMode == true
    }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var feedbackErr by remember { mutableStateOf(false) }
    var showManualPair by remember { mutableStateOf(false) }
    var manualPort by remember { mutableStateOf("") }
    var manualCode by remember { mutableStateOf("") }

    LaunchedEffect(discoveredPort) {
        if (discoveredPort in 1024..65535) {
            manualPort = discoveredPort.toString()
        }
    }

    fun submitPairing(port: Int, code: String) {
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
                feedback = "配对成功，本地引擎已就绪"
                feedbackErr = false
            } else {
                feedback = res.exceptionOrNull()?.message ?: "配对失败"
                feedbackErr = true
            }
        }
    }

    LaunchedEffect(permTick) {
        LocalShellEngine.checkAlive(ctx)
    }

    val pageBg = if (status == LocalShellEngine.Status.NOT_PAIRED) Color.White else Color(0xFFF6F7FA)

    Column(
        Modifier
            .fillMaxSize()
            .background(pageBg)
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
                fontSize = 17.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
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
                val pagerState = rememberPagerState(pageCount = { 3 })
                Column(
                    Modifier
                        .fillMaxSize()
                        .imePadding()
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.height(16.dp))

                        // 单行极简能力概括（无图标墙、无三栏方框）
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcons.Bolt(Brand.Muted, 13.5.dp)
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "静默装包 · 后台更新 · 崩溃日志",
                                fontSize = 12.5.sp,
                                color = Brand.Muted
                            )
                        }

                        // 分屏 / 小窗或已自动探测到配对端口时，置顶直显简洁输入区（免滚动零点击填 6 位码）
                        if (inMultiWindow || discoveredPort in 1024..65535) {
                            Spacer(Modifier.height(14.dp))
                            QuickPairCard(
                                port = manualPort,
                                onPortChange = { manualPort = it },
                                code = manualCode,
                                onCodeChange = { manualCode = it },
                                busy = busy,
                                discoveredPort = discoveredPort,
                                onSubmit = { submitPairing(manualPort.toIntOrNull() ?: 0, manualCode) }
                            )
                        }

                        Spacer(Modifier.height(18.dp))

                        // 三屏原生系统界面示意图（可左右滑动）
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxWidth()
                        ) { page ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(248.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color(0xFFF4F5F8))
                                    .padding(18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                when (page) {
                                    0 -> DevOptionsDiagram(isXiaomi = isXiaomi)
                                    1 -> PairingCodeDiagram()
                                    else -> NotificationReplyDiagram()
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // 居中胶囊指示器（点击可直达对应步）
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(3) { idx ->
                                val active = pagerState.currentPage == idx
                                val dotWidth by animateDpAsState(
                                    targetValue = if (active) 18.dp else 5.dp,
                                    animationSpec = tween(180),
                                    label = "guideDotW"
                                )
                                Box(
                                    Modifier
                                        .width(dotWidth)
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(if (active) Brand.Navy else Color(0xFFD6DAE4))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        }
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        val stepTitle = when (pagerState.currentPage) {
                            0 -> "开启「无线调试」"
                            1 -> "查看 6 位配对码"
                            else -> if (isXiaomi) "小窗或分屏填入配对码" else "在通知栏填入配对码"
                        }
                        val stepSub = when (pagerState.currentPage) {
                            0 -> if (isXiaomi) "同时开启「USB 调试（安全设置）」" else "未见入口时，在关于手机连点版本号 7 次"
                            1 -> "点「使用配对码配对」，保持弹窗不关闭"
                            else -> if (isXiaomi) {
                                "多任务长按本应用选「小窗 / 分屏」，同屏直接输入"
                            } else {
                                "点横幅或下拉通知「输入配对码」即可启用"
                            }
                        }
                        Text(
                            stepTitle,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            stepSub,
                            fontSize = 13.sp,
                            color = Brand.Muted,
                            textAlign = TextAlign.Center
                        )

                        if (pagerState.currentPage == 0) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "小米",
                                    fontSize = 12.sp,
                                    fontWeight = if (isXiaomi) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isXiaomi) Brand.Navy else Brand.Subtle,
                                    modifier = Modifier
                                        .clickable { isXiaomi = true }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                                Box(Modifier.width(1.dp).height(10.dp).background(Brand.Border))
                                Text(
                                    "华为及其他",
                                    fontSize = 12.sp,
                                    fontWeight = if (!isXiaomi) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (!isXiaomi) Brand.Navy else Brand.Subtle,
                                    modifier = Modifier
                                        .clickable { isXiaomi = false }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }

                        val statusText = when {
                            pairingPhase != LocalShellEngine.PairingPhase.IDLE ->
                                pairingHint.ifEmpty { "正在监听本机无线调试配对端口…" }
                            feedback.isNotEmpty() -> feedback
                            else -> ""
                        }
                        if (statusText.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (feedbackErr) Brand.Danger.copy(alpha = 0.08f) else Brand.LavenderSoft)
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    statusText,
                                    fontSize = 12.sp,
                                    color = if (feedbackErr) Brand.Danger else Brand.Navy,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        AnimatedVisibility(visible = showManualPair && !(inMultiWindow || discoveredPort in 1024..65535)) {
                            Box(Modifier.padding(top = 14.dp)) {
                                QuickPairCard(
                                    port = manualPort,
                                    onPortChange = { manualPort = it },
                                    code = manualCode,
                                    onCodeChange = { manualCode = it },
                                    busy = busy,
                                    discoveredPort = discoveredPort,
                                    onSubmit = { submitPairing(manualPort.toIntOrNull() ?: 0, manualCode) }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                    }

                    // 固定底部操作区
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = 6.dp, bottom = 14.dp),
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
                            onClick = {
                                LocalAdbPairingService.start(ctx)
                                val openedDev = LocalShellEngine.openDeveloperOptionsOrAbout(ctx)
                                feedback = if (openedDev) {
                                    if (isXiaomi) {
                                        "已直达无线调试；点出 6 位配对码后可用小窗/分屏在顶部直接填码"
                                    } else {
                                        "已直达无线调试，打开配对码后在通知栏点「输入配对码」"
                                    }
                                } else {
                                    "已打开关于手机，连点版本号 7 次解锁后再开始配对"
                                }
                                feedbackErr = false
                            }
                        ) {
                            Text("开始配对", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (!(inMultiWindow || discoveredPort in 1024..65535)) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (showManualPair) "收起手动输入" else "手动输入端口与配对码",
                                fontSize = 12.5.sp,
                                color = Brand.Muted,
                                modifier = Modifier
                                    .clickable { showManualPair = !showManualPair }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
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

/** 第 1 屏原生微缩示意图：系统「开发者选项 → 无线调试」开关。 */
@Composable
private fun DevOptionsDiagram(isXiaomi: Boolean) {
    Column(
        Modifier
            .width(248.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(0.8.dp, Brand.Border, RoundedCornerShape(16.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xFFFAFBFD))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Brand.Ink, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(7.dp))
            Text("开发者选项", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
        }
        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
        MiniSettingSwitchRow(label = "USB 调试", checked = false, highlighted = false, dimmed = true)
        MiniSettingSwitchRow(label = "无线调试", checked = true, highlighted = true, dimmed = false)
        if (isXiaomi) {
            MiniSettingSwitchRow(label = "USB 调试（安全设置）", checked = true, highlighted = true, dimmed = false)
        } else {
            MiniSettingSwitchRow(label = "默认 USB 配置", checked = false, highlighted = false, dimmed = true, showSwitch = false)
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun MiniSettingSwitchRow(
    label: String,
    checked: Boolean,
    highlighted: Boolean,
    dimmed: Boolean,
    showSwitch: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 7.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (highlighted) {
                    Modifier
                        .background(Brand.LavenderSoft)
                        .border(1.2.dp, Brand.Navy, RoundedCornerShape(10.dp))
                } else Modifier
            )
            .alpha(if (dimmed) 0.42f else 1f)
            .padding(horizontal = 9.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = Brand.Ink,
            modifier = Modifier.weight(1f)
        )
        if (showSwitch) {
            MiniSwitchThumb(on = checked)
        }
    }
}

@Composable
private fun MiniSwitchThumb(on: Boolean) {
    Box(
        Modifier
            .width(30.dp)
            .height(17.dp)
            .clip(CircleShape)
            .background(if (on) Brand.Navy else Color(0xFFD4D8E2))
            .padding(2.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(Modifier.size(13.dp).clip(CircleShape).background(Color.White))
    }
}

/** 第 2 屏原生微缩示意图：系统「使用配对码配对设备」弹窗。 */
@Composable
private fun PairingCodeDiagram() {
    Column(
        Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(0.8.dp, Brand.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("使用配对码配对设备", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Muted)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Brand.LavenderSoft)
                .padding(horizontal = 20.dp, vertical = 9.dp)
        ) {
            Text(
                "482 916",
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.sp,
                color = Brand.Navy
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "192.168.1.24 : 39421",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = Brand.Subtle
        )
    }
}

/** 第 3 屏原生微缩示意图：下拉通知栏在 Multica 助手通知中填 6 位码。 */
@Composable
private fun NotificationReplyDiagram() {
    Column(
        Modifier
            .width(248.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1A1D26))
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcons.Bolt(Color.White, 12.dp)
            Spacer(Modifier.width(5.dp))
            Text("Multica 助手", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFFB4BCD0))
        }
        Spacer(Modifier.height(6.dp))
        Text("输入 6 位无线调试配对码", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF282D3C))
                .padding(start = 11.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "482916",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 3.sp,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color(0xFF12141C), modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun QuickPairCard(
    port: String,
    onPortChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    busy: Boolean,
    discoveredPort: Int,
    onSubmit: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brand.Surface)
            .border(0.7.dp, Brand.Border, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            if (discoveredPort in 1024..65535) "已自动识别端口 :$discoveredPort，填入 6 位配对码即可"
            else "对照系统弹窗输入端口与 6 位配对码",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Brand.Navy
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = port,
                onValueChange = { onPortChange(it.filter(Char::isDigit).take(5)) },
                label = { Text("端口") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(0.38f)
            )
            OutlinedTextField(
                value = code,
                onValueChange = { onCodeChange(it.filter(Char::isDigit).take(6)) },
                label = { Text("6 位配对码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(0.62f)
            )
        }
        Button(
            enabled = !busy && (port.toIntOrNull() ?: 0) in 1024..65535 && code.length == 6,
            colors = ButtonDefaults.buttonColors(
                containerColor = Brand.Navy,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(11.dp),
            modifier = Modifier.fillMaxWidth().height(42.dp),
            onClick = onSubmit
        ) {
            Text(if (busy) "配对中…" else "确认配对", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EngineMetaRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.5.sp, color = Brand.Muted, modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Brand.InkSoft)
    }
}
