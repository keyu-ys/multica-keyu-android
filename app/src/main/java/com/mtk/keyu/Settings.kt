package com.mtk.keyu

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 极客纯净分组设置页：单色细线图标、零花哨底盒、真实用户头像、文字极度克制。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    api: Api,
    prefs: android.content.SharedPreferences,
    notice: String,
    control: Control,
    workspaceBlocked: Boolean = false,
    availableWorkspaces: List<WorkspaceSummary> = emptyList(),
    initialOpenNotif: Boolean = false,
    initialOpenLocalEngine: Boolean = false,
    onConsumeLocalEngine: () -> Unit = {},
    onWorkspaceUnlocked: () -> Unit = {},
    onDone: () -> Unit
) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
    val appVersion = remember { AutoUpdater.currentVersionName(ctx) }
    val otaState = AppState.otaState.value

    var server by remember { mutableStateOf(api.server) }
    var slug by remember { mutableStateOf(api.slug) }
    var email by remember { mutableStateOf(prefs.getString("email", "")!!) }
    var code by remember { mutableStateOf("") }
    var loggedIn by remember { mutableStateOf(api.loggedIn) }
    var result by remember { mutableStateOf(notice) }
    var resultError by remember {
        mutableStateOf(
            notice.contains("失效") || notice.contains("移出") || notice.contains("无权") ||
                notice.contains("停用") || notice.contains("注销")
        )
    }
    var busy by remember { mutableStateOf(false) }
    var cooldown by remember { mutableIntStateOf(0) }
    var showServerConfig by remember { mutableStateOf(workspaceBlocked) }

    LaunchedEffect(notice, workspaceBlocked, api.loggedIn) {
        loggedIn = api.loggedIn
        server = api.server
        slug = api.slug
        if (notice.isNotEmpty()) {
            result = notice
            resultError = notice.contains("失效") || notice.contains("移出") || notice.contains("无权") ||
                notice.contains("停用") || notice.contains("注销")
        }
        if (workspaceBlocked) {
            showServerConfig = true
        }
    }
    var autoInstall by remember { mutableStateOf(prefs.getBoolean("auto_install", true)) }
    var bubbleAlert by remember { mutableStateOf(prefs.getBoolean("bubble_alert", true)) }
    var showNotifPage by remember(initialOpenNotif) { mutableStateOf(initialOpenNotif) }
    var showLocalEnginePage by remember { mutableStateOf(initialOpenLocalEngine) }
    LaunchedEffect(initialOpenLocalEngine) {
        if (initialOpenLocalEngine) {
            showLocalEnginePage = true
            onConsumeLocalEngine()
        }
    }
    val feishuInstalled = remember(ctx) { findInstalledFeishuPackage(ctx) != null }
    var feishuOpenInApp by remember { mutableStateOf(prefs.getBoolean(PREF_FEISHU_OPEN_IN_APP, false)) }
    val smartDigest by AppState.smartDigestEnabled

    var permTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) permTick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val overlayOk = remember(permTick) { AndroidSettings.canDrawOverlays(ctx) }
    val notifOk = remember(permTick) { ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
    val channelOk = remember(permTick) { Notify.isReplyChannelReady(ctx) }
    val installOk = remember(permTick) { Installer.canInstall(ctx) }
    val batteryOk = remember(permTick) { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
    val engineVer = LocalShellEngine.statusVersion.intValue
    val engineStatus = remember(permTick, engineVer) { LocalShellEngine.status(ctx) }

    LaunchedEffect(cooldown) { if (cooldown > 0) { delay(1000); cooldown-- } }

    val me = AppState.meProfile.value
    val userName = me?.name?.ifEmpty { email.substringBefore("@") } ?: email.substringBefore("@")
    val userAvatar = me?.avatarUrl ?: prefs.getString("user_avatar", "").orEmpty()

    fun saveServer() = prefs.edit().putString("server", server).putString("slug", slug).putString("email", email).commit()
    fun runTask(label: String, onOk: (() -> Unit)? = null, block: () -> String) {
        busy = true; result = label; resultError = false
        scope.launch {
            io(block).onSuccess {
                result = it; resultError = false
                onOk?.invoke()
            }
                .onFailure {
                    if (it is AuthExpired || it is WorkspaceAccessRevoked) {
                        AccessRevocationManager.handleException(prefs, it)
                        loggedIn = api.loggedIn
                    }
                    result = it.message ?: "请求失败"; resultError = true
                }
            busy = false
        }
    }

    if (!loggedIn) {
        // 极简纯净独立登录页：纯白画布、自定义等高输入框、零错位对齐、低干扰服务器折叠项
        var emailFocused by remember { mutableStateOf(false) }
        var codeFocused by remember { mutableStateOf(false) }
        val emailValid = email.contains("@") && email.substringAfter("@").contains(".")
        val canSendCode = !busy && cooldown == 0 && emailValid
        val canLogin = !busy && code.isNotEmpty() && emailValid

        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { dismissKeyboard() }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(76.dp))

            Image(
                painterResource(R.drawable.logo),
                contentDescription = "Multica",
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .border(0.6.dp, Brand.Border, RoundedCornerShape(15.dp))
            )
            Spacer(Modifier.height(14.dp))
            Text("Multica", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
            Spacer(Modifier.height(4.dp))
            Text("使用工作邮箱验证码登录", fontSize = 13.sp, color = Brand.Muted)

            Spacer(Modifier.height(34.dp))

            // 邮箱输入框（精确 50dp 等高，无 Material 浮动标签错位）
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (emailFocused) Color.White else Brand.Surface)
                    .border(
                        width = if (emailFocused) 1.2.dp else 0.8.dp,
                        color = if (emailFocused) Brand.Ink else Brand.Border,
                        shape = RoundedCornerShape(13.dp)
                    )
                    .padding(horizontal = 15.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (email.isEmpty()) {
                    Text("工作邮箱", fontSize = 15.sp, color = Brand.Subtle)
                }
                BasicTextField(
                    value = email,
                    onValueChange = { email = it.trim() },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    textStyle = TextStyle(fontSize = 15.sp, color = Brand.Ink),
                    cursorBrush = SolidColor(Brand.Ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { emailFocused = it.isFocused }
                )
            }

            Spacer(Modifier.height(12.dp))

            // 验证码 + 获取验证码 一体化 50dp 行（上下边缘与基线完全像素级对齐）
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (codeFocused) Color.White else Brand.Surface)
                    .border(
                        width = if (codeFocused) 1.2.dp else 0.8.dp,
                        color = if (codeFocused) Brand.Ink else Brand.Border,
                        shape = RoundedCornerShape(13.dp)
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 15.dp, end = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (code.isEmpty()) {
                        Text("验证码", fontSize = 15.sp, color = Brand.Subtle)
                    }
                    BasicTextField(
                        value = code,
                        onValueChange = { code = it.trim() },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(fontSize = 15.sp, color = Brand.Ink),
                        cursorBrush = SolidColor(Brand.Ink),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { codeFocused = it.isFocused }
                    )
                }
                Box(Modifier.width(0.8.dp).height(20.dp).background(Brand.Border))
                Box(
                    Modifier
                        .widthIn(min = 104.dp)
                        .fillMaxHeight()
                        .clickable(enabled = canSendCode) {
                            saveServer()
                            cooldown = 60
                            runTask("发送中…") { api.sendCode(email); "验证码已发送，请查收邮箱" }
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (cooldown > 0) "${cooldown}s 后重试" else "获取验证码",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = when {
                            cooldown > 0 -> Brand.Subtle
                            canSendCode -> Brand.Navy
                            else -> Brand.Subtle
                        },
                        maxLines = 1
                    )
                }
            }

            // 紧贴表单的内联状态提示（成功/错误清晰反馈）
            if (result.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    result,
                    fontSize = 12.5.sp,
                    color = when {
                        resultError -> Brand.DangerText
                        result.contains("已发送") || result.contains("已保存") -> Brand.Navy
                        else -> Brand.Muted
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                )
                Spacer(Modifier.height(12.dp))
            } else {
                Spacer(Modifier.height(20.dp))
            }

            // 主登录按钮（与输入框严格等宽等高 50dp）
            Button(
                enabled = canLogin,
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Brand.Navy,
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFFE7E9EF),
                    disabledContentColor = Brand.Subtle
                ),
                onClick = {
                    saveServer()
                    busy = true; result = "登录中…"; resultError = false
                    scope.launch {
                        io { api.verify(email, code); api.meProfile() }
                            .onSuccess {
                                slug = api.slug
                                AccessRevocationManager.clearBlockedState(prefs)
                                loggedIn = true
                                result = ""
                                control.ensureDefaultNotif()
                                onDone()
                            }
                            .onFailure { result = it.message ?: "登录失败"; resultError = true }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                if (busy && result == "登录中…") {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(22.dp))

            // 低干扰服务器配置入口（居中单行，点击再展开）
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showServerConfig = !showServerConfig }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AppIcons.ServerLink(Brand.Subtle, 14.dp)
                val hostDisplay = server.removePrefix("https://").removePrefix("http://").ifEmpty { "未配置服务器" }
                Text(
                    if (slug.isNotEmpty()) "$hostDisplay · $slug" else hostDisplay,
                    fontSize = 12.5.sp,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (showServerConfig) "收起" else "修改",
                    fontSize = 12.5.sp,
                    color = Brand.Navy,
                    fontWeight = FontWeight.Medium
                )
            }

            AnimatedVisibility(visible = showServerConfig) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brand.SurfaceAlt)
                        .border(0.7.dp, Brand.Border, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CompactFlatField(label = "服务器地址", value = server, onChange = { server = it.trim() })
                    CompactFlatField(label = "工作区", value = slug, onChange = { slug = it.trim() })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(
                            onClick = { saveServer(); showServerConfig = false; result = "服务器配置已保存"; resultError = false },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                            modifier = Modifier.height(36.dp)
                        ) { Text("保存", fontSize = 13.5.sp) }
                    }
                }
            }

            Spacer(Modifier.height(32.dp))
        }
        return
    }

    if (showNotifPage) {
        BackHandler { showNotifPage = false }
        NotificationSettingsScreen(
            prefs = prefs,
            control = control,
            permTick = permTick,
            onBack = { showNotifPage = false }
        )
        return
    }

    if (showLocalEnginePage) {
        BackHandler { showLocalEnginePage = false }
        LocalEngineScreen(
            permTick = permTick,
            onBack = { showLocalEnginePage = false }
        )
        return
    }

    Column(Modifier.fillMaxSize().background(Brand.CanvasWork)) {
        // 极简顶栏
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).background(Color.White).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!workspaceBlocked) {
                IconButton(onClick = { saveServer(); onDone() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Text(
                "设置",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                when {
                    otaState.manifest != null && otaState.phase == AppState.OtaPhase.AVAILABLE ->
                        "更新 ${verLabel(otaState.manifest.versionName)}"
                    otaState.manifest != null && otaState.phase == AppState.OtaPhase.READY_SILENT ->
                        "已就绪 · 下次生效"
                    else -> verLabel(appVersion)
                },
                style = BrandType.CaptionNum,
                color = if (otaState.manifest != null && otaState.phase in setOf(AppState.OtaPhase.AVAILABLE, AppState.OtaPhase.READY_SILENT)) Brand.Navy else Brand.Muted,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !busy) {
                        scope.launch {
                            val m = otaState.manifest
                            if (m != null && otaState.phase in setOf(AppState.OtaPhase.AVAILABLE, AppState.OtaPhase.READY_SILENT, AppState.OtaPhase.ERROR)) {
                                AutoUpdater.downloadAndInstall(ctx, api, m)
                            } else {
                                result = AutoUpdater.check(ctx, api, prefs, manual = true)
                                resultError = false
                            }
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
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
            if (workspaceBlocked) {
                val blockedName = AccessRevocationManager.blockedSlug(prefs).ifEmpty { slug }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brand.DangerSoft)
                        .border(0.6.dp, Brand.Danger.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (blockedName.isNotEmpty()) "已无权访问工作区「$blockedName」" else "已无权访问当前工作区",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.DangerText,
                        )
                        Text(
                            if (availableWorkspaces.isNotEmpty()) {
                                "该工作区本地离线缓存已清理。可直接切换到以下可用工作区，或在下方退出登录。"
                            } else {
                                "该工作区本地离线缓存已清理。请在下方切换至其他可用工作区，或退出登录。"
                            },
                            fontSize = 12.5.sp,
                            color = Brand.DangerText,
                            lineHeight = 18.sp,
                        )
                    }
                    if (availableWorkspaces.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            availableWorkspaces.forEach { ws ->
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .border(0.6.dp, Brand.Danger.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                                        .clickable(enabled = !busy) {
                                            slug = ws.slug
                                            saveServer()
                                            AccessRevocationManager.clearBlockedState(prefs)
                                            showServerConfig = false
                                            result = ""
                                            resultError = false
                                            onWorkspaceUnlocked()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        if (ws.name != ws.slug) "切换至 ${ws.name}" else "切换至 ${ws.slug}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Brand.Navy,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            run {
                // 个人账号行（真实头像 + 姓名 + 邮箱 + 极简检测）
                SettingsGroup {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(name = userName, avatarUrl = userAvatar, size = 46.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(userName, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                            Spacer(Modifier.height(1.dp))
                            Text(email, fontSize = 12.5.sp, color = Brand.Muted)
                        }
                        Text(
                            if (busy) "检查中" else "检查连接",
                            fontSize = 12.5.sp,
                            color = Brand.Navy,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brand.LavenderSoft)
                                .clickable(enabled = !busy) {
                                    saveServer()
                                    runTask(
                                        label = "检查连接…",
                                        onOk = {
                                            if (workspaceBlocked) {
                                                AccessRevocationManager.clearBlockedState(prefs)
                                                onWorkspaceUnlocked()
                                            }
                                        }
                                    ) {
                                        api.refresh()
                                        val p = api.meProfile()
                                        "已连接 · ${p.name} · ${api.agents().count { it.canInvoke }} 个可用智能体"
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // 悬浮与提醒（单色细线图标 + 极简单行）
                GroupTitle("功能")
                SettingsGroup {
                    val notifNeedsConfig = !notifOk || !channelOk || !batteryOk
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .pressOutset { showNotifPage = true }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RowLead { AppIcons.Bell(Brand.InkSoft, ROW_ICON) }
                        Text(
                            "通知与提醒",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Ink,
                            modifier = Modifier.weight(1f)
                        )
                        val statusText = when {
                            !control.notif -> "已关闭"
                            notifNeedsConfig -> "待配置"
                            else -> "已开启"
                        }
                        Text(
                            statusText,
                            fontSize = 13.sp,
                            fontWeight = if (control.notif && notifNeedsConfig) FontWeight.Medium else FontWeight.Normal,
                            color = if (control.notif && notifNeedsConfig) Brand.Navy else Brand.Muted
                        )
                        Spacer(Modifier.width(2.dp))
                        AppIcons.ChevronRight(if (control.notif && notifNeedsConfig) Brand.Navy else Brand.Subtle, 16.dp)
                    }
                    GroupDivider()
                    FeatureRow(
                        icon = { AppIcons.BubbleChat(Brand.InkSoft, ROW_ICON) },
                        title = "完成气泡",
                        checked = bubbleAlert
                    ) { on ->
                        bubbleAlert = on
                        prefs.edit().putBoolean("bubble_alert", on).apply()
                    }
                    GroupDivider()
                    FeatureRow(
                        icon = { AppIcons.DocLines(Brand.InkSoft, ROW_ICON) },
                        title = "长回复精读",
                        checked = smartDigest
                    ) { on ->
                        AppState.setSmartDigest(prefs, on)
                    }
                    GroupDivider()
                    FeatureRow(
                        icon = { AppIcons.PackageBox(Brand.InkSoft, ROW_ICON) },
                        title = "自动更新安装包",
                        checked = autoInstall
                    ) { on ->
                        autoInstall = on
                        prefs.edit().putBoolean("auto_install", on).apply()
                        if (on && LocalShellEngine.isSupported() && !LocalShellEngine.isReadyCached()) {
                            AppState.showToast("启用下方「免确认装包与日志」后即可收到新包自动静默更新", MicroToastIcon.INFO)
                        }
                    }
                    if (LocalShellEngine.isSupported()) {
                        GroupDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .pressOutset { showLocalEnginePage = true }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RowLead { AppIcons.Bolt(Brand.InkSoft, ROW_ICON) }
                            Text(
                                "免确认装包与日志",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Ink,
                                modifier = Modifier.weight(1f)
                            )
                            val stLabel = when (engineStatus) {
                                LocalShellEngine.Status.READY -> "已就绪"
                                LocalShellEngine.Status.PAIRED_STOPPED -> "待恢复"
                                else -> "未启用"
                            }
                            if (engineStatus == LocalShellEngine.Status.READY) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(Brand.Success)
                                )
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(
                                stLabel,
                                fontSize = 13.sp,
                                fontWeight = if (engineStatus != LocalShellEngine.Status.NOT_PAIRED) FontWeight.Medium else FontWeight.Normal,
                                color = if (engineStatus != LocalShellEngine.Status.NOT_PAIRED) Brand.Navy else Brand.Muted
                            )
                            Spacer(Modifier.width(2.dp))
                            AppIcons.ChevronRight(Brand.Subtle, 16.dp)
                        }
                    }
                    if (feishuInstalled || feishuOpenInApp) {
                        GroupDivider()
                        FeatureRow(
                            icon = { AppIcons.LinkChain(Brand.InkSoft, ROW_ICON) },
                            title = "飞书链接默认直跳飞书",
                            checked = feishuOpenInApp
                        ) { on ->
                            feishuOpenInApp = on
                            prefs.edit().putBoolean(PREF_FEISHU_OPEN_IN_APP, on).apply()
                        }
                    }
                }

                // 系统权限（极简纯单行列表，仅保留非通知类系统权限）
                GroupTitle("权限")
                SettingsGroup {
                    PermLine(
                        icon = { AppIcons.FloatOrb(Brand.InkSoft, filledCenter = false, size = ROW_ICON) },
                        title = "悬浮窗",
                        granted = overlayOk
                    ) {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                    }
                    GroupDivider()
                    PermLine(
                        icon = { AppIcons.ShieldCheck(Brand.InkSoft, ROW_ICON) },
                        title = "安装应用",
                        granted = installOk
                    ) { Installer.openInstallPermissionSettings(ctx) }
                }
            }

            // 服务器（单行折叠）
            GroupTitle("服务器")
            SettingsGroup {
                Row(
                    Modifier.fillMaxWidth().pressOutset { showServerConfig = !showServerConfig },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RowLead { AppIcons.ServerLink(Brand.InkSoft, ROW_ICON) }
                    Text(
                        "${server.removePrefix("https://").removePrefix("http://")} · $slug",
                        fontSize = 14.sp,
                        color = Brand.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    Text(if (showServerConfig) "收起" else "修改", fontSize = 13.sp, color = Brand.Muted)
                }
                AnimatedVisibility(visible = showServerConfig) {
                    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = server,
                            onValueChange = { server = it.trim() },
                            label = { Text("服务器地址") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = slug,
                            onValueChange = { slug = it.trim() },
                            label = { Text("工作区") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (availableWorkspaces.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("可用工作区（点击切换）", fontSize = 12.sp, color = Brand.Muted, fontWeight = FontWeight.Medium)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    availableWorkspaces.forEach { ws ->
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Brand.LavenderSoft)
                                                .border(0.6.dp, Brand.BorderStrong, RoundedCornerShape(10.dp))
                                                .clickable(enabled = !busy) {
                                                    slug = ws.slug
                                                    saveServer()
                                                    AccessRevocationManager.clearBlockedState(prefs)
                                                    showServerConfig = false
                                                    result = ""
                                                    resultError = false
                                                    onWorkspaceUnlocked()
                                                }
                                                .padding(horizontal = 12.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                if (ws.name != ws.slug) "${ws.name} · ${ws.slug}" else ws.slug,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Brand.Navy,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = {
                                val prevBlocked = AccessRevocationManager.blockedSlug(prefs)
                                saveServer()
                                val switched = slug.isNotEmpty() && !slug.equals(prevBlocked, ignoreCase = true)
                                if (workspaceBlocked && switched) {
                                    AccessRevocationManager.clearBlockedState(prefs)
                                    showServerConfig = false
                                    result = ""
                                    resultError = false
                                    onWorkspaceUnlocked()
                                } else {
                                    showServerConfig = false
                                    result = "已保存"
                                    resultError = false
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.align(Alignment.End)
                        ) { Text("保存") }
                    }
                }
            }

            // 存储与缓存（展示本地数据库 + 媒体缓存占用，支持一键清理）
            if (loggedIn) {
                var cacheBytes by remember { mutableLongStateOf(0L) }
                LaunchedEffect(workspaceBlocked, notice) {
                    io { LocalStore.totalCacheBytes(ctx) }.onSuccess { cacheBytes = it }
                }
                GroupTitle("存储")
                SettingsGroup {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RowLead { AppIcons.Database(Brand.InkSoft, ROW_ICON) }
                        Text("本地缓存", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
                        Text(
                            LocalStore.formatBytes(cacheBytes),
                            style = BrandType.BodyCompactNum,
                            color = Brand.Muted
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "清理",
                            fontSize = 13.sp,
                            color = Brand.Navy,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brand.LavenderSoft)
                                .clickable(enabled = !busy) {
                                    runTask("正在清理…") {
                                        LocalStore.clearAll(ctx)
                                        cacheBytes = LocalStore.totalCacheBytes(ctx)
                                        "本地缓存已清理"
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (result.isNotEmpty() && !workspaceBlocked) {
                Text(
                    result,
                    fontSize = 12.sp,
                    color = if (resultError) Brand.DangerText else Brand.Muted,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }

            if (loggedIn) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .border(0.6.dp, Brand.Border, RoundedCornerShape(16.dp))
                        .clickable(enabled = !busy) {
                            AccessRevocationManager.performManualLogout(ctx, prefs)
                            control.toggleBubble(false)
                            loggedIn = false; code = ""; result = ""; resultError = false
                        }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcons.LogOut(Brand.DangerText, ROW_ICON)
                        Spacer(Modifier.width(8.dp))
                        Text("退出登录", fontSize = 14.sp, color = Brand.DangerText, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CompactFlatField(label: String, value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 12.sp, color = Brand.Muted, fontWeight = FontWeight.Medium)
        Box(
            Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(0.7.dp, Brand.Border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = Brand.Ink),
                cursorBrush = SolidColor(Brand.Ink),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun GroupTitle(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = Brand.Muted,
        modifier = Modifier.padding(start = 6.dp, top = 2.dp)
    )
}

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(0.6.dp, Brand.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 15.dp, vertical = 13.dp),
        content = content
    )
}

@Composable
internal fun GroupDivider() {
    HorizontalDivider(color = Brand.Border, thickness = 0.5.dp, modifier = Modifier.padding(start = ROW_ICON + ROW_GAP, top = 13.dp, bottom = 13.dp))
}

@Composable
internal fun FeatureRow(
    icon: @Composable () -> Unit,
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RowLead(icon)
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f).padding(end = 10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Brand.Navy,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Brand.BorderStrong,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun PermLine(
    icon: @Composable () -> Unit,
    title: String,
    granted: Boolean,
    onFix: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().pressOutset(enabled = !granted, onClick = onFix).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowLead(icon)
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
        if (granted) {
            Text("已开启", fontSize = 13.sp, color = Brand.Muted)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("去开启", fontSize = 13.sp, color = Brand.Navy, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(2.dp))
                AppIcons.ChevronRight(Brand.Navy, 16.dp)
            }
        }
    }
}
