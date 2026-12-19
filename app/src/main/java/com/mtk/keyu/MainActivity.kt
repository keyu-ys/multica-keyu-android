package com.mtk.keyu

import androidx.compose.runtime.saveable.rememberSaveable

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs

data class OpenSessionReq(
    val sessionId: String,
    val agentId: String = "",
    val seq: Long = SystemClock.uptimeMillis(),
)

class MainActivity : ComponentActivity() {
    private val openSession = mutableStateOf<OpenSessionReq?>(null)
    private var reauthCapture: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        LocalStore.init(this)
        LocalShellEngine.refreshStatusAsync(applicationContext)
        DownloadCacheCleaner.runOffMain { InstalledApkLedger.reconcileSelfUpdateFromCache(applicationContext) }
        AppState.inMultiWindowMode.value = isInMultiWindowMode
        val api = Api(prefs)
        val selfSnap = SelfUpdateReopenStore.consumeIfFresh(applicationContext)
        if (selfSnap != null && selfSnap.wasForeground) {
            if (selfSnap.issueId.isNotEmpty()) {
                AppState.openIssueReq.value = AppState.OpenIssueRequest(issueId = selfSnap.issueId, switchToWorkTab = true)
            } else if (selfSnap.sessionId.isNotEmpty()) {
                openSession.value = OpenSessionReq(sessionId = selfSnap.sessionId, agentId = selfSnap.agentId)
            }
            val verText = selfSnap.newVersion.trim().takeIf { it.isNotEmpty() }?.let { " v${it.trimStart('v', 'V')}" }.orEmpty()
            AppState.showToast(if (selfSnap.autoUpdated) "Multica 助手 已自动更新$verText" else "Multica 助手 已更新完成$verText")
        } else if (intent?.getBooleanExtra("from_self_update", false) == true) {
            val auto = intent?.getBooleanExtra("self_update_auto", false) == true
            val verRaw = intent?.getStringExtra("self_update_ver").orEmpty().trim()
            val verText = verRaw.takeIf { it.isNotEmpty() }?.let { " v${it.trimStart('v', 'V')}" }.orEmpty()
            AppState.showToast(if (auto) "Multica 助手 已自动更新$verText" else "Multica 助手 已更新完成$verText")
        }
        if (intent?.getBooleanExtra(LocalAdbPairingService.EXTRA_OPEN_LOCAL_ENGINE, false) == true) {
            AppState.openLocalEngineReq.intValue++
        }
        intent?.getStringExtra("open_session")?.takeIf { it.isNotEmpty() }?.let { sid ->
            openSession.value = OpenSessionReq(
                sessionId = sid,
                agentId = intent?.getStringExtra("open_agent_id").orEmpty(),
            )
        }
        intent?.getStringExtra("open_issue")?.takeIf { it.isNotEmpty() }?.let {
            AppState.openIssueReq.value = AppState.OpenIssueRequest(issueId = it, switchToWorkTab = true)
        }

        val cachedEmail = prefs.getString("email", "").orEmpty()
        if (cachedEmail.isNotEmpty() && AppState.meProfile.value == null) {
            AppState.meProfile.value = UserProfile(
                name = prefs.getString("user_name", "")!!.ifEmpty { cachedEmail.substringBefore("@") },
                email = cachedEmail,
                avatarUrl = prefs.getString("user_avatar", "").orEmpty()
            )
        }

        val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) {
                NotifPrefs.markExplicitChoice(prefs, true)
                runCatching { ReplyService.start(this) }
            } else {
                AppState.showToast("可在设置 → 通知与提醒中开启", MicroToastIcon.INFO)
            }
        }
        fun ensureDefaultNotif() {
            if (!Api(prefs).loggedIn || AccessRevocationManager.isCurrentWorkspaceBlocked(prefs) || !NotifPrefs.isNotifDesired(prefs)) return
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            if (!prefs.contains(NotifPrefs.KEY_NOTIF)) {
                prefs.edit().putBoolean(NotifPrefs.KEY_NOTIF, true).apply()
            }
            if (!AppState.notifRunning.value) {
                runCatching { ReplyService.start(this) }
            }
        }
        ensureDefaultNotif()

        val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            android.util.Log.i("MFLOAT", "capture result code=${r.resultCode} data=${r.data != null}")
            if (r.resultCode == Activity.RESULT_OK && r.data != null) {
                CaptureService.start(this, r.resultCode, r.data!!)
                BubbleService.start(this)
                prefs.edit().putBoolean("bubble", true).apply()
                // 开启悬浮助手时在前台一并拉起 ReplyService，避免后台启动受限导致收不到完成弹窗与通知
                if (api.loggedIn && !AppState.notifRunning.value) {
                    runCatching { ReplyService.start(this) }
                }
                AppState.showToast("悬浮助手已开启", MicroToastIcon.ORB)
            } else {
                AppState.showToast("需要允许屏幕捕获", MicroToastIcon.INFO, danger = true)
            }
        }
        val overlayThenCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (AndroidSettings.canDrawOverlays(this)) startCapture(capture) else {
                AppState.showToast("需要悬浮窗权限", MicroToastIcon.INFO, danger = true)
            }
        }

        val control = object : Control {
            override val notif get() = AppState.notifRunning.value
            override val bubble get() = AppState.bubbleRunning.value
            override fun toggleNotif(on: Boolean) {
                if (on) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        NotifPrefs.markExplicitChoice(prefs, true)
                        runCatching { ReplyService.start(this@MainActivity) }
                    }
                } else {
                    NotifPrefs.markExplicitChoice(prefs, false)
                    ReplyService.stop(this@MainActivity)
                }
            }

            override fun ensureDefaultNotif() {
                ensureDefaultNotif()
            }

            override fun toggleBubble(on: Boolean) {
                if (on) {
                    if (!AndroidSettings.canDrawOverlays(this@MainActivity)) {
                        overlayThenCapture.launch(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    } else {
                        startCapture(capture)
                    }
                } else {
                    prefs.edit().putBoolean("bubble", false).apply()
                    BubbleService.stop(this@MainActivity)
                    CaptureService.stop(this@MainActivity)
                }
            }

        }
        // 已下线的「上滑起飞」新手引导留下的本地记录，顺手清掉
        deleteSharedPreferences("onboarding")
        // 每次冷启动后台静默清理超过 24 小时的下载资源（APK / 文档 / 媒体 / 临时录帧）并做容量上限兜底
        DownloadCacheCleaner.pruneAsync(applicationContext)
        reauthCapture = { control.toggleBubble(true) }
        if (intent?.getBooleanExtra("request_capture", false) == true) {
            window.decorView.post { control.toggleBubble(true) }
        }

        setContent {
            BrandTheme(hostInAppLinks = true) {
                Surface(Modifier.fillMaxSize(), color = Color.White) {
                    Box(Modifier.fillMaxSize()) {
                        App(api, prefs, openSession, control)
                        InAppNoticeBannerHost(
                            onOpenSession = { sid, aid ->
                                openSession.value = OpenSessionReq(sessionId = sid, agentId = aid)
                            },
                            onOpenIssue = { iid ->
                                AppState.openIssueReq.value = AppState.OpenIssueRequest(issueId = iid, switchToWorkTab = true)
                            }
                        )
                        MicroToastHost()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AppState.appInForeground = true
        AppState.appInForegroundState.value = true
        AppState.inMultiWindowMode.value = isInMultiWindowMode
        LocalShellEngine.refreshStatusAsync(applicationContext)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        AppState.notifyBubble()
        AppState.bumpPackageChange()
        val pausedAt = AppState.lastPausedAtMs
        val bgDurationMs = if (pausedAt > 0L) System.currentTimeMillis() - pausedAt else 0L
        val fromBackground = bgDurationMs > 800L
        if (fromBackground) {
            // 退后台超过 2.5 秒即清连接池并重连实时通道；0.8s~2.5s 也发一次唤醒信号补拉，消除切换空窗
            if (bgDurationMs > 2_500L) {
                Api.resetConnections()
            }
            AppState.resumeTick.intValue++
        }
        if (Api(prefs).loggedIn && !AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) {
            RealtimeClient.start(prefs, force = !RealtimeClient.connected.value || bgDurationMs > 2_500L)
            val wantNotif = NotifPrefs.isNotifDesired(prefs) || AppState.bubbleRunning.value || prefs.getBoolean("bubble", false)
            val permOk = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (wantNotif && permOk && !AppState.notifRunning.value) {
                runCatching { ReplyService.start(this) }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        AppState.appInForeground = false
        AppState.appInForegroundState.value = false
        AppState.notifyBubble()
        AppState.lastPausedAtMs = System.currentTimeMillis()
        // 后台服务在跑时由它继续保持实时通道（用于即时提醒）；否则退后台就断开
        if (!AppState.notifRunning.value) RealtimeClient.stop()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            AutoUpdater.applyStagedSilentUpdateIfReady(applicationContext)
            IconRefresher.applyIfNeeded(applicationContext)
        }
    }

    private fun startCapture(launcher: androidx.activity.result.ActivityResultLauncher<Intent>) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+ 明确申请「整个屏幕」捕获，避免系统默认「单个应用」导致切到其他应用后仍只截到本应用
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        launcher.launch(intent)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        AppState.inMultiWindowMode.value = isInMultiWindowMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("from_self_update", false)) {
            SelfUpdateReopenStore.cancelReopenAlarms(applicationContext)
            val auto = intent.getBooleanExtra("self_update_auto", false)
            val verRaw = intent.getStringExtra("self_update_ver").orEmpty().trim()
            val verText = verRaw.takeIf { it.isNotEmpty() }?.let { " v${it.trimStart('v', 'V')}" }.orEmpty()
            AppState.showToast(if (auto) "Multica 助手 已自动更新$verText" else "Multica 助手 已更新完成$verText")
        }
        if (intent.getBooleanExtra(LocalAdbPairingService.EXTRA_OPEN_LOCAL_ENGINE, false)) {
            AppState.openLocalEngineReq.intValue++
        }
        intent.getStringExtra("open_session")?.takeIf { it.isNotEmpty() }?.let { sid ->
            openSession.value = OpenSessionReq(
                sessionId = sid,
                agentId = intent.getStringExtra("open_agent_id").orEmpty(),
            )
        }
        intent.getStringExtra("open_issue")?.takeIf { it.isNotEmpty() }?.let {
            AppState.openIssueReq.value = AppState.OpenIssueRequest(issueId = it, switchToWorkTab = true)
        }
        if (intent.getBooleanExtra("request_capture", false)) {
            window.decorView.post { reauthCapture?.invoke() }
        }
    }
}

interface Control {
    val notif: Boolean
    val bubble: Boolean
    fun toggleNotif(on: Boolean)
    fun toggleBubble(on: Boolean)
    fun ensureDefaultNotif()
}

@Composable
fun App(
    api: Api,
    prefs: android.content.SharedPreferences,
    openSession: MutableState<OpenSessionReq?>,
    control: Control
) {
    val appCtx = LocalContext.current
    var workspaceBlocked by remember { mutableStateOf(AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) }
    var availableWorkspaces by remember { mutableStateOf(AccessRevocationManager.loadAvailableWorkspaces(prefs)) }
    var screen by remember { mutableStateOf(if (api.loggedIn && !workspaceBlocked) "chat" else "settings") }
    var notice by remember { mutableStateOf(AccessRevocationManager.peekPendingNotice(prefs)) }
    var openNotifSubPage by remember { mutableStateOf(false) }
    var openLocalEngineSubPage by remember { mutableStateOf(false) }
    var showNotifGuide by remember { mutableStateOf(false) }

    val revocationEv by AppState.accessRevocation
    LaunchedEffect(revocationEv?.seq) {
        val ev = revocationEv ?: return@LaunchedEffect
        AppState.consumeAccessRevocation(ev.seq)
        notice = ev.message
        workspaceBlocked = !ev.loggedOut && AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)
        availableWorkspaces = ev.remainingWorkspaces
        openSession.value = null
        AppState.openIssueReq.value = null
        openNotifSubPage = false
        openLocalEngineSubPage = false
        screen = "settings"
    }

    LaunchedEffect(screen, api.loggedIn, workspaceBlocked) {
        if (screen == "chat" && api.loggedIn && !workspaceBlocked && !showNotifGuide) {
            delay(700L)
            if (NotifInstallGuide.needsGuide(appCtx, prefs)) {
                showNotifGuide = true
            }
        }
    }

    // 无论当前停留在设置页还是对话页，点击系统通知或悬浮提醒都立即回到对话并打开目标会话
    LaunchedEffect(openSession.value, workspaceBlocked) {
        if (openSession.value != null && api.loggedIn && !workspaceBlocked && screen != "chat") {
            screen = "chat"
        }
    }
    LaunchedEffect(AppState.openIssueReq.value, workspaceBlocked) {
        if (AppState.openIssueReq.value != null && api.loggedIn && !workspaceBlocked && screen != "chat") {
            screen = "chat"
        }
    }
    val openLocalEngineTick by AppState.openLocalEngineReq
    LaunchedEffect(openLocalEngineTick) {
        if (openLocalEngineTick > 0) {
            AppState.openLocalEngineReq.intValue = 0
            openNotifSubPage = false
            openLocalEngineSubPage = true
            screen = "settings"
        }
    }

    fun triggerAuthExpired() {
        AccessRevocationManager.revokeForAuthExpired(prefs, AuthExpired())
    }

    Box(Modifier.fillMaxSize()) {
        when (screen) {
            "chat" -> ChatHome(
                api = api,
                prefs = prefs,
                openSession = openSession,
                control = control,
                onSettings = { openNotifSubPage = false; openLocalEngineSubPage = false; screen = "settings" },
                onQuota = { screen = "quota" },
                onAuthExpired = ::triggerAuthExpired
            )
            "quota" -> {
                BackHandler { screen = "chat" }
                RuntimeQuotaScreen(
                    api = api,
                    prefs = prefs,
                    onBack = { screen = "chat" },
                    onAuthExpired = ::triggerAuthExpired
                )
            }
            else -> {
                val canReturnToChat = api.loggedIn && !workspaceBlocked
                BackHandler(canReturnToChat) { openNotifSubPage = false; openLocalEngineSubPage = false; screen = "chat" }
                Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                    SettingsScreen(
                        api = api,
                        prefs = prefs,
                        notice = notice,
                        control = control,
                        workspaceBlocked = workspaceBlocked,
                        availableWorkspaces = availableWorkspaces,
                        initialOpenNotif = openNotifSubPage,
                        initialOpenLocalEngine = openLocalEngineSubPage,
                        onConsumeLocalEngine = { openLocalEngineSubPage = false },
                        onWorkspaceUnlocked = {
                            workspaceBlocked = false
                            availableWorkspaces = emptyList()
                            notice = ""
                            openNotifSubPage = false
                            openLocalEngineSubPage = false
                            if (api.loggedIn) {
                                RealtimeClient.start(prefs, force = true)
                                control.ensureDefaultNotif()
                                screen = "chat"
                            }
                        },
                        onDone = {
                            if (api.loggedIn && !AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) {
                                workspaceBlocked = false
                                availableWorkspaces = emptyList()
                                notice = ""
                                AccessRevocationManager.clearPendingNotice(prefs)
                                openNotifSubPage = false
                                openLocalEngineSubPage = false
                                screen = "chat"
                            }
                        }
                    )
                }
            }
        }
        if (showNotifGuide) {
            NotifEnableGuideDialog(
                onDismiss = {
                    NotifInstallGuide.markShown(appCtx)
                    showNotifGuide = false
                },
                onEnable = {
                    NotifInstallGuide.markShown(appCtx)
                    showNotifGuide = false
                    control.toggleNotif(true)
                    openNotifSubPage = true
                    screen = "settings"
                }
            )
        }
    }
}

suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(block) }

fun timeLabel(iso: String): String = runCatching {
    val t = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
    val d = t.toLocalDate()
    val today = LocalDate.now()
    when {
        d == today -> "%02d:%02d".format(t.hour, t.minute)
        d == today.minusDays(1) -> "昨天"
        else -> "${d.monthValue}-${d.dayOfMonth}"
    }
}.getOrDefault("")

// ---------------- 极客纯净主界面 ----------------
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatHome(
    api: Api,
    prefs: android.content.SharedPreferences,
    openSession: MutableState<OpenSessionReq?>,
    control: Control,
    onSettings: () -> Unit,
    onQuota: () -> Unit = {},
    onAuthExpired: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val rootView = LocalView.current
    val inputFocus = remember { FocusRequester() }
    val imeVisible = WindowInsets.isImeVisible

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }

    fun focusAndShowKeyboard() {
        runCatching { inputFocus.requestFocus() }
        keyboard?.show()
        rootView.post { keyboard?.show() }
    }

    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }

    // 同步预热本地 SQLite 缓存：冷启动 0ms 呈现上次的智能体、会话、当前聊天与工作未读
    val initHydrated = remember(scopeKey) {
        val cachedAgents = LocalStore.loadAgents(scopeKey)
        if (cachedAgents.isNotEmpty() && AppState.allAgents().isEmpty()) {
            AppState.updateAgents(cachedAgents)
        }
        val cachedMembers = LocalStore.loadMembers(scopeKey)
        if (cachedMembers.isNotEmpty() && AppState.members.isEmpty()) {
            AppState.updateMembers(cachedMembers)
        }
        val cachedSessions = LocalStore.loadSessions(scopeKey)
        if (cachedSessions.isNotEmpty() && AppState.sessions.isEmpty()) {
            val activeCached = AppState.updateSessions(cachedSessions)
            AppState.recomputeUnreadCount(activeCached)
        }
        WorkCache.hydrateTopology(prefs, scopeKey)
        val cachedInbox = WorkCache.getInbox(scopeKey)
        if (cachedInbox.isNotEmpty()) {
            AppState.workUnread.intValue = workUnreadOf(cachedInbox)
        }
        cachedAgents
    }

    var agents by remember { mutableStateOf(AppState.allAgents().ifEmpty { initHydrated }) }
    var runtimes by remember { mutableStateOf(AppState.allRuntimes()) }
    val sessions = AppState.sessions
    // 方案 1 底部生长浮层（75% + 最新沉底，保留原有侧边栏不变，底端专属微条防误触唤起）
    var spaceOpen by remember { mutableStateOf(false) }
    val spaceProgress = remember { Animatable(0f) }
    var spaceDragging by remember { mutableStateOf(false) }
    var lastChatScrollEndMs by remember { mutableLongStateOf(0L) }

    fun openSpaceDeck() {
        if (sessions.isEmpty()) return
        dismissKeyboard()
        spaceOpen = true
        spaceDragging = false
        scope.launch {
            spaceProgress.animateTo(
                1f,
                spring(dampingRatio = 0.84f, stiffness = 420f)
            )
        }
    }

    fun closeSpaceDeck() {
        spaceOpen = false
        spaceDragging = false
        scope.launch {
            spaceProgress.animateTo(
                0f,
                tween(durationMillis = 180, easing = FastOutSlowInEasing)
            )
        }
    }

    var agentId by remember { mutableStateOf(prefs.getString("agent", "")!!) }
    var sessionId by remember { mutableStateOf(prefs.getString("current_session", "")!!) }
    var msgs by remember {
        val initialSid = prefs.getString("current_session", "")!!
        val initialMsgs = if (initialSid.isNotEmpty()) {
            AppState.getHotMessages(scopeKey, initialSid) ?: LocalStore.loadChatMessages(scopeKey, initialSid, 80)
        } else emptyList()
        mutableStateOf(initialMsgs)
    }
    var hasMoreOlder by remember(sessionId) { mutableStateOf(false) }
    var loadingOlder by remember(sessionId) { mutableStateOf(false) }
    var nextOlderCreatedAt by remember(sessionId) { mutableStateOf<String?>(null) }
    var nextOlderId by remember(sessionId) { mutableStateOf<String?>(null) }
    var wsChatTick by remember { mutableIntStateOf(0) }
    var chatLoadedKey by remember { mutableStateOf("") }
    var pendingLocalMsg by remember(sessionId) { mutableStateOf<Msg?>(null) }
    var pendingLocalQueued by remember(sessionId) { mutableStateOf<String?>(null) }
    var loadingSession by remember { mutableStateOf(sessionId.isNotEmpty() && msgs.isEmpty()) }
    // 方案 2 过渡幕布：切进未读/运行中/缓存落后会话时用极简骨架过渡，待最新消息贴底定位完成后一次性淡出
    var sessionCurtain by remember { mutableStateOf(false) }
    // 已完成两帧测量并锁死最底端像素的会话 ID；切换会话瞬间先置空隐藏正文（0ms），彻底消灭首帧旧滚动位闪现与顶→底跳动
    var listSettledForSession by remember { mutableStateOf("") }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var lastChatSyncStartOrReviveMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lastLocalSendAtMs by remember { mutableLongStateOf(0L) }
    var lastLocalSendSid by remember { mutableStateOf("") }
    var hasNewBelow by remember(sessionId) { mutableStateOf(false) }
    var input by remember {
        val initialSid = prefs.getString("current_session", "")!!
        mutableStateOf(LocalStore.loadDraft(scopeKey, "chat:$initialSid"))
    }
    var images by remember { mutableStateOf(listOf<Uri>()) }
    var inputTfv by remember { mutableStateOf(TextFieldValue("")) }
    var chatPickedMentions by remember(sessionId) { mutableStateOf(mapOf<String, MentionTarget>()) }
    var showChatMentionPicker by remember(sessionId) { mutableStateOf(false) }
    var dismissedChatAtInput by remember(sessionId) { mutableStateOf<String?>(null) }
    var showPhotoSheet by remember { mutableStateOf(false) }
    var quoteText by remember { mutableStateOf<String?>(null) }
    var msgMenu by remember { mutableStateOf<Msg?>(null) }
    var status by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var pendingTaskId by remember { mutableStateOf<String?>(null) }
    var pendingTask by remember { mutableStateOf<PendingTask?>(null) }
    var liveTaskMsgs by remember { mutableStateOf(listOf<TaskMsg>()) }
    var liveTaskId by remember { mutableStateOf("") }
    var lastLiveEventLocalMs by remember { mutableLongStateOf(0L) }
    var waiting by remember { mutableStateOf(false) }
    var showAgentSheet by remember { mutableStateOf(false) }
    var settingsAgentId by remember { mutableStateOf<String?>(null) }
    var reopenAgentSheetAfterSettings by remember { mutableStateOf(false) }
    var shareCollabReq by remember { mutableStateOf<Pair<Boolean, Msg?>?>(null) }
    // 本会话里我发起的分享：本地缓存首帧即画，后台再与服务端对齐（跨设备一致）
    var chatShares by remember(sessionId) { mutableStateOf(LocalStore.loadChatShares(sessionId)) }
    LaunchedEffect(sessionId, reloadTrigger) {
        if (sessionId.isEmpty()) return@LaunchedEffect
        val sid = sessionId
        io { api.myChatShares(sid) }.onSuccess { fresh ->
            if (sid == sessionId) {
                val sorted = fresh.sortedBy { it.createdAt }
                if (sorted != chatShares) chatShares = sorted
                io { LocalStore.saveChatShares(sid, sorted) }
            }
        }
    }
    var menuSession by remember { mutableStateOf<Session?>(null) }
    var pendingDecisions by remember { mutableStateOf<List<PendingDecisionItem>>(emptyList()) }
    var decisionDeckOpen by remember { mutableStateOf(false) }
    var decisionDeckSnapshot by remember { mutableStateOf<List<PendingDecisionItem>>(emptyList()) }
    val mutedSessions = AppState.mutedSessions.value
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(scopeKey) {
        AppState.hydrateMuted(prefs)
        AppState.hydrateWorkspaceIssuePrefix(prefs, scopeKey)
    }
    // 顶部「聊天 | 工作」切换（HorizontalPager 驱动，支持跟手左右滑动与平滑过渡动画）
    var tab by rememberSaveable { mutableStateOf("chat") }
    val pagerState = rememberPagerState(initialPage = if (tab == "work") 1 else 0, pageCount = { 2 })
    LaunchedEffect(pagerState.settledPage) {
        val next = if (pagerState.settledPage == 1) "work" else "chat"
        if (tab != next) {
            dismissKeyboard()
            tab = next
        }
    }
    LaunchedEffect(tab) {
        val target = if (tab == "work") 1 else 0
        if (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f) {
            pagerState.animateScrollToPage(
                page = target,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            )
        }
    }
    var workFilterMode by remember { mutableStateOf(WorkFilterMode.fromPrefs(prefs)) }
    var workRefreshKey by remember { mutableIntStateOf(0) }
    var issueStack by remember { mutableStateOf(listOf<Triple<String, String, String>>()) }
    val openIssue = issueStack.lastOrNull()
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (msgs.isNotEmpty()) msgs.size else 0
    )

    var userScrolledAt by remember { mutableLongStateOf(0L) }
    val chatScrollDensity = LocalDensity.current
    val chatAtBottomPx = remember(chatScrollDensity) { with(chatScrollDensity) { 48.dp.roundToPx() } }
    val chatShowJumpPx = remember(chatScrollDensity) { with(chatScrollDensity) { 140.dp.roundToPx() } }
    val isAtBottom by remember(chatAtBottomPx) {
        derivedStateOf {
            if (!listState.canScrollForward) return@derivedStateOf true
            val info = listState.layoutInfo
            if (info.totalItemsCount <= 1) return@derivedStateOf true
            val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            val visibleBottom = info.viewportEndOffset - info.afterContentPadding
            last.index >= info.totalItemsCount - 1 &&
                ((last.offset + last.size) - visibleBottom).coerceAtLeast(0) <= chatAtBottomPx
        }
    }
    val showJumpBottom by remember(chatShowJumpPx) {
        derivedStateOf {
            if (!listState.canScrollForward) return@derivedStateOf false
            val info = listState.layoutInfo
            if (info.totalItemsCount <= 1) return@derivedStateOf false
            val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf false
            val visibleBottom = info.viewportEndOffset - info.afterContentPadding
            last.index < info.totalItemsCount - 1 ||
                ((last.offset + last.size) - visibleBottom).coerceAtLeast(0) > chatShowJumpPx
        }
    }

    suspend fun scrollToBottom(animate: Boolean = false) {
        val lastIdx = maxOf(listState.layoutInfo.totalItemsCount - 1, msgs.size).coerceAtLeast(0)
        try {
            if (animate) listState.animateScrollToItem(lastIdx, scrollOffset = 100_000)
            else listState.scrollToItem(lastIdx, scrollOffset = 100_000)
        } catch (ce: CancellationException) {
            if (!currentCoroutineContext().isActive) throw ce
        }
    }

    /** 连续两帧无动画贴底：首帧把尾项带入视口触发真实测量，次帧按最终高度锁死最底端像素。 */
    suspend fun settleToBottomTwice() {
        withFrameNanos { }
        scrollToBottom(animate = false)
        withFrameNanos { }
        scrollToBottom(animate = false)
    }

    // 冷启动或命中新鲜本地缓存切会话时：先在 0 透明态完成两帧贴底测量，再平滑显现，彻底杜绝闪跳
    LaunchedEffect(sessionId, sessionCurtain, msgs.isNotEmpty(), waiting, loadingSession) {
        if (sessionId.isEmpty()) {
            listSettledForSession = ""
            return@LaunchedEffect
        }
        if (!sessionCurtain && listSettledForSession != sessionId) {
            if (msgs.isNotEmpty() || waiting) {
                settleToBottomTwice()
                listSettledForSession = sessionId
            } else if (!loadingSession) {
                listSettledForSession = sessionId
            }
        }
    }
    // 打开会话后 1.5 秒内，图片加载、过程状态出现等让内容显著变高（>24px）时再轻柔贴底，
    // 避免微调抖动引起整屏跳动；用户一旦手动滑动就不再干预
    LaunchedEffect(sessionId) {
        if (sessionId.isEmpty()) return@LaunchedEffect
        val openedAt = System.currentTimeMillis()
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            val visibleBottom = info.viewportEndOffset - info.afterContentPadding
            val overflow = listState.canScrollForward && last != null && (
                last.index < info.totalItemsCount - 1 ||
                    (last.offset + last.size) > visibleBottom + 24
                )
            Triple(info.totalItemsCount, last?.index ?: -1, overflow)
        }.collect { (_, _, overflow) ->
            val now = System.currentTimeMillis()
            if (now - openedAt > 1500L) return@collect
            if (userScrolledAt >= openedAt) return@collect
            if (listSettledForSession != sessionId || sessionCurtain) return@collect
            if (overflow && !isAtBottom) {
                delay(60L)
                if (listSettledForSession == sessionId && !sessionCurtain && userScrolledAt < openedAt && !isAtBottom) {
                    scrollToBottom(animate = false)
                }
            }
        }
    }

    // 列表滚动时自动收起键盘（标准移动端聊天交互）
    val dismissOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && abs(available.y) > 4f) {
                    dismissKeyboard()
                    userScrolledAt = System.currentTimeMillis()
                }
                return Offset.Zero
            }
        }
    }

    // 拉开侧边栏时收起键盘
    LaunchedEffect(drawer.targetValue) {
        if (drawer.targetValue == DrawerValue.Open) dismissKeyboard()
    }

    // 滑到底部时清除「有新消息」提示
    LaunchedEffect(isAtBottom) {
        if (isAtBottom) hasNewBelow = false
    }

    // 弹起键盘时若原本停留在底部，保持最新消息紧贴键盘上方可见
    var wasAtBottomBeforeIme by remember { mutableStateOf(true) }
    LaunchedEffect(isAtBottom, imeVisible) {
        if (!imeVisible) wasAtBottomBeforeIme = isAtBottom
    }
    LaunchedEffect(imeVisible) {
        if (imeVisible && wasAtBottomBeforeIme && (msgs.isNotEmpty() || waiting)) {
            delay(80)
            scrollToBottom(animate = false)
        }
    }

    val appInFg = AppState.appInForegroundState.value
    val chatActuallyVisible = appInFg && tab == "chat" && openIssue == null &&
        !drawer.isOpen && drawer.targetValue != DrawerValue.Open && !spaceOpen
    LaunchedEffect(sessionId, chatActuallyVisible) {
        AppState.foregroundSessionId = if (chatActuallyVisible) sessionId.ifEmpty { null } else null
    }
    DisposableEffect(Unit) { onDispose { AppState.foregroundSessionId = null } }

    // 回到前台且真正看到当前聊天会话时（未被侧栏/活跃浮层遮挡），自动清除提醒并标记已读
    LaunchedEffect(chatActuallyVisible, sessionId) {
        if (chatActuallyVisible && sessionId.isNotEmpty()) {
            val curNotice = AppState.completionNotice.value
            if (curNotice != null && curNotice.sessionId == sessionId) {
                AppState.completionNotice.value = null
                AppState.notifyBubble()
            }
            Notify.clearConversation(ctx, sessionId = sessionId)
            val curMeta = sessions.firstOrNull { it.id == sessionId }
            val wasUnread = curMeta?.unread == true
            AppState.markSessionReadLocally(sessionId)
            if (wasUnread || curMeta == null) {
                io { api.markRead(sessionId) }
            }
        }
    }

    fun fail(e: Throwable) {
        if (e is AuthExpired) {
            AccessRevocationManager.handleException(prefs, e)
            onAuthExpired()
        } else if (e is WorkspaceAccessRevoked) {
            AccessRevocationManager.handleException(prefs, e)
        } else {
            val isNet = e is java.io.IOException ||
                e.message?.contains("Unable to resolve host", true) == true ||
                e.message?.contains("Failed to connect", true) == true ||
                e.message?.contains("timeout", true) == true
            status = if (isNet && msgs.isNotEmpty()) "离线 · 显示已缓存内容" else (e.message ?: "请求失败")
        }
    }

    // 自动防抖保存当前会话草稿，切会话或杀进程不丢字
    LaunchedEffect(sessionId, input) {
        delay(350)
        io { LocalStore.saveDraft(scopeKey, "chat:$sessionId", input) }
    }

    /** 将当前聊天页重置为当前智能体的新会话空白态（用于当前会话已被归档/失效时无缝回退）。 */
    fun resetCurrentSessionToNewChat(preserveDraft: Boolean = false) {
        if (pendingTaskId != null || waiting) AppState.workingStatus.value = null
        sessionId = ""
        msgs = emptyList()
        if (!preserveDraft) {
            images = emptyList()
            quoteText = null
            input = LocalStore.loadDraft(scopeKey, "chat:")
        }
        hasMoreOlder = false
        loadingOlder = false
        nextOlderCreatedAt = null
        nextOlderId = null
        pendingLocalMsg = null
        pendingLocalQueued = null
        loadingSession = false
        sessionCurtain = false
        listSettledForSession = ""
        sending = false
        stopping = false
        pendingTaskId = null
        pendingTask = null
        liveTaskMsgs = emptyList()
        liveTaskId = ""
        waiting = false
        lastLocalSendAtMs = 0L
        lastLocalSendSid = ""
        hasNewBelow = false
        status = ""
        prefs.edit().putString("current_session", "").apply()
        AppState.notifyBubble()
    }

    /** 服务端刷新活跃会话列表后，清理过期 last_session_*，若当前打开的会话已被归档则退回新会话。 */
    suspend fun reconcileActiveSession(activeList: List<Session>) {
        AppState.pruneStaleRememberedSessions(prefs, activeList)
        val curSid = sessionId
        if (curSid.isEmpty()) return
        if (activeList.any { it.id == curSid } || AppState.isRecentlyCreatedSession(curSid)) return
        val stillActive = io { api.isSessionActive(curSid) }.getOrNull()
        if (stillActive == false && sessionId == curSid) {
            AppState.markSessionArchivedLocally(prefs, curSid, agentId)
            resetCurrentSessionToNewChat(preserveDraft = input.isNotBlank() || images.isNotEmpty())
        }
    }

    // 监听 WebSocket 实时事件与断线重连：聊天消息/任务完成即时刷新会话列表与运行态，无需等轮询
    LaunchedEffect(sessionId) {
        RealtimeClient.events.collect { ev ->
            // chat:session_read 只是已读回执（含本机自己 markRead 的回声），绝不触发重新拉取防死循环
            val isReconnect = ev.type == "ws:reconnected"
            val hitChat = isReconnect ||
                (ev.type.startsWith("chat:") && ev.type != "chat:session_read") ||
                ev.type.startsWith("task:")
            if (hitChat && (ev.sessionId.isEmpty() || ev.sessionId == sessionId)) {
                wsChatTick++
            }
            if (isReconnect || ev.type.startsWith("chat:session") || ev.type == "chat:done" ||
                ev.type == "task:completed" || ev.type == "task:failed" || ev.type == "task:cancelled"
            ) {
                launch {
                    runCatching {
                        val sRes = async(Dispatchers.IO) { runCatching { api.sessions() } }
                        val pJob = launch(Dispatchers.IO) { api.pendingTasks() }
                        sRes.await().onSuccess { list ->
                            LocalStore.saveSessions(scopeKey, list)
                            AppState.recomputeUnreadCount(list)
                            reconcileActiveSession(list)
                        }
                        pJob.join()
                    }
                }
            }
        }
    }

    fun mergeChatMessages(existing: List<Msg>, incoming: List<Msg>): List<Msg> {
        if (existing.isEmpty()) return incoming
        if (incoming.isEmpty()) return existing
        val byId = LinkedHashMap<String, Msg>(existing.size + incoming.size)
        existing.forEach { byId[it.id] = it }
        incoming.forEach { byId[it.id] = it }
        return byId.values.sortedWith(compareBy<Msg> { it.createdAt }.thenBy { it.id })
    }

    fun loadOlderMessages() {
        val sid = sessionId
        if (sid.isEmpty() || loadingOlder || !hasMoreOlder) return
        val beforeAt = nextOlderCreatedAt ?: msgs.firstOrNull()?.createdAt ?: return
        val beforeId = nextOlderId ?: msgs.firstOrNull()?.id ?: return
        loadingOlder = true
        scope.launch {
            try {
                io { api.messagesPage(sid, limit = 35, beforeCreatedAt = beforeAt, beforeId = beforeId) }
                    .onSuccess { page ->
                        if (sid == sessionId) {
                            val beforeSize = msgs.size
                            val merged = mergeChatMessages(page.messages, msgs)
                            val added = (merged.size - beforeSize).coerceAtLeast(0)
                            msgs = merged
                            hasMoreOlder = page.hasMore
                            nextOlderCreatedAt = page.nextCreatedAt
                            nextOlderId = page.nextId
                            io { LocalStore.upsertChatMessages(scopeKey, sid, page.messages) }
                            if (added > 0) {
                                try {
                                    listState.scrollToItem(listState.firstVisibleItemIndex + added, listState.firstVisibleItemScrollOffset)
                                } catch (ce: CancellationException) {
                                    if (!currentCoroutineContext().isActive) throw ce
                                }
                            }
                        }
                    }
            } finally {
                loadingOlder = false
            }
        }
    }

    // 滑到聊天顶部自动按游标加载更早历史消息
    LaunchedEffect(listState, sessionId, hasMoreOlder, loadingOlder) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.isScrollInProgress }
            .collect { (firstIdx, scrolling) ->
                if (hasMoreOlder && !loadingOlder && firstIdx == 0 && scrolling && msgs.size >= 10) {
                    loadOlderMessages()
                }
            }
    }

    fun openSessionById(sid: String, aid: String) {
        dismissKeyboard()
        val sameSession = sid.isNotEmpty() && sid == sessionId
        val prevSid = sessionId
        val prevInput = input
        scope.launch { io { LocalStore.saveDraft(scopeKey, "chat:$prevSid", prevInput) } }
        sessionId = sid
        agentId = aid
        if (!sameSession) {
            if (pendingTaskId != null || waiting) AppState.workingStatus.value = null
            val targetSession = sessions.firstOrNull { it.id == sid }
            val hotCached = if (sid.isNotEmpty()) AppState.getHotMessages(scopeKey, sid) else null
            val cached = hotCached ?: if (sid.isNotEmpty()) LocalStore.loadChatMessages(scopeKey, sid, 80) else emptyList()
            val targetIsUnread = targetSession?.unread == true
            val targetIsRunning = AppState.runningTasks.containsKey(sid)
            val alreadyPrefetched = sid.isNotEmpty() && (
                (targetSession != null && targetSession.updatedAt.isNotEmpty() &&
                    AppState.isSessionPrefetchedAt(scopeKey, sid, targetSession.updatedAt)) ||
                (targetSession == null && hotCached != null)
            )
            val cachedTailMs = parseIsoMs(cached.lastOrNull()?.createdAt)
            val sessionUpdMs = parseIsoMs(targetSession?.updatedAt)
            // 未读、跨端缓存落后或正在运行（需拉取实时思考节点）的会话均启用骨架幕布，其余在纯白遮罩下两帧贴底后淡入
            val cacheLooksStale = cached.isEmpty() ||
                (sessionUpdMs > 0L && (cachedTailMs == 0L || sessionUpdMs > cachedTailMs + 3_000L))
            val needCurtain = sid.isNotEmpty() && ((!alreadyPrefetched && (targetIsUnread || cacheLooksStale)) || targetIsRunning)
            listSettledForSession = ""
            msgs = cached
            input = LocalStore.loadDraft(scopeKey, "chat:$sid")
            inputTfv = TextFieldValue(input, TextRange(input.length))
            images = emptyList()
            quoteText = null
            hasMoreOlder = false
            loadingOlder = false
            nextOlderCreatedAt = null
            nextOlderId = null
            pendingLocalMsg = null
            pendingLocalQueued = null
            loadingSession = sid.isNotEmpty() && cached.isEmpty()
            sessionCurtain = needCurtain
            sending = false
            stopping = false
            pendingTaskId = AppState.runningTasks[sid]
            pendingTask = null
            liveTaskMsgs = emptyList()
            liveTaskId = ""
            waiting = pendingTaskId != null
            lastLocalSendAtMs = 0L
            lastLocalSendSid = ""
            hasNewBelow = false
        }
        status = ""
        lastChatSyncStartOrReviveMs = SystemClock.elapsedRealtime()
        reloadTrigger++
        AppState.markSessionReadLocally(sid)
        AppState.rememberAgentSession(prefs, aid, sid)
        AppState.notifyBubble()
        tab = "chat"
        if (spaceOpen || spaceProgress.value > 0.01f) closeSpaceDeck()
        scope.launch { drawer.close() }
    }

    fun newChat() {
        dismissKeyboard()
        val prevSid = sessionId
        val prevInput = input
        if (pendingTaskId != null || waiting) AppState.workingStatus.value = null
        if (prevSid.isNotEmpty()) {
            scope.launch { io { LocalStore.saveDraft(scopeKey, "chat:$prevSid", prevInput) } }
            val draft = LocalStore.loadDraft(scopeKey, "chat:")
            input = draft
            inputTfv = TextFieldValue(draft, TextRange(draft.length))
            images = emptyList()
            quoteText = null
        }
        sessionId = ""
        msgs = emptyList()
        hasMoreOlder = false
        loadingOlder = false
        nextOlderCreatedAt = null
        nextOlderId = null
        pendingLocalMsg = null
        pendingLocalQueued = null
        loadingSession = false
        sessionCurtain = false
        listSettledForSession = ""
        sending = false
        stopping = false
        pendingTaskId = null
        pendingTask = null
        liveTaskMsgs = emptyList()
        liveTaskId = ""
        waiting = false
        lastLocalSendAtMs = 0L
        lastLocalSendSid = ""
        hasNewBelow = false
        status = ""
        prefs.edit().putString("current_session", "").apply()
        AppState.notifyBubble()
        tab = "chat"
        if (spaceOpen || spaceProgress.value > 0.01f) closeSpaceDeck()
        scope.launch { drawer.close() }
    }

    /** 左上角切换智能体直接进入该智能体的新会话空白态（不带入历史会话；切历史会话由侧边栏与底部上拉承载）。 */
    fun switchAgent(targetAgentId: String) {
        if (targetAgentId.isEmpty() || targetAgentId == agentId) return
        dismissKeyboard()
        val prevSid = sessionId
        val prevInput = input
        if (pendingTaskId != null || waiting) AppState.workingStatus.value = null
        if (prevSid.isNotEmpty()) {
            // 从已有会话切到新智能体：保留原会话草稿，切入新会话草稿并清掉旧会话的引用与待发图片
            scope.launch { io { LocalStore.saveDraft(scopeKey, "chat:$prevSid", prevInput) } }
            val draft = LocalStore.loadDraft(scopeKey, "chat:")
            input = draft
            inputTfv = TextFieldValue(draft, TextRange(draft.length))
            images = emptyList()
            quoteText = null
            chatPickedMentions = emptyMap()
            showChatMentionPicker = false
            dismissedChatAtInput = null
        } else {
            // 本身就在新会话态：切换智能体时无损保留尚未发送的输入草稿、图片与 @ 提及
            quoteText = null
        }
        agentId = targetAgentId
        sessionId = ""
        msgs = emptyList()
        hasMoreOlder = false
        loadingOlder = false
        nextOlderCreatedAt = null
        nextOlderId = null
        pendingLocalMsg = null
        pendingLocalQueued = null
        loadingSession = false
        sessionCurtain = false
        listSettledForSession = ""
        sending = false
        stopping = false
        pendingTaskId = null
        pendingTask = null
        liveTaskMsgs = emptyList()
        liveTaskId = ""
        waiting = false
        lastLocalSendAtMs = 0L
        lastLocalSendSid = ""
        hasNewBelow = false
        status = ""
        prefs.edit()
            .putString("agent", targetAgentId)
            .putString("current_session", "")
            .apply()
        AppState.notifyBubble()
        tab = "chat"
        if (spaceOpen || spaceProgress.value > 0.01f) closeSpaceDeck()
        scope.launch { drawer.close() }
    }

    fun stopCurrentTask() {
        val sid = sessionId
        val tid = pendingTaskId ?: AppState.runningTasks[sid]
        if (stopping) return
        stopping = true
        status = ""
        scope.launch {
            try {
                io {
                    val resolvedTid = tid ?: api.pendingTask(sid)?.taskId
                    if (resolvedTid.isNullOrEmpty()) error("当前没有进行中的任务")
                    api.cancelTask(resolvedTid)
                }.onSuccess { res ->
                    pendingTaskId = null
                    pendingTask = null
                    liveTaskMsgs = emptyList()
                    liveTaskId = ""
                    waiting = false
                    lastLocalSendAtMs = 0L
                    lastLocalSendSid = ""
                    AppState.setSessionTask(sid, null)
                    AppState.workingStatus.value = null
                    if (!res.restoredText.isNullOrBlank() && input.isBlank()) {
                        input = res.restoredText
                    }
                    AppState.showToast("已停止")
                    if (sid.isNotEmpty()) {
                        io { api.messages(sid) }.onSuccess { msgs = it }
                    }
                }.onFailure { e ->
                    status = e.message ?: "停止失败"
                }
            } finally {
                stopping = false
            }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        images = (images + uris).distinct().take(6)
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) images = (images + u).distinct().take(6)
        cameraUri = null
    }
    fun launchCamera() {
        runCatching {
            val dir = java.io.File(ctx.cacheDir, "files").apply { mkdirs() }
            val f = java.io.File(dir, "camera_${System.currentTimeMillis()}.jpg")
            val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            cameraUri = u
            takePhoto.launch(u)
        }.onFailure { AppState.showToast("无法打开相机", MicroToastIcon.INFO) }
    }

    LaunchedEffect(openSession.value) {
        val ev = openSession.value
        if (ev != null) {
            val sid = ev.sessionId
            val localHit = AppState.sessions.firstOrNull { it.id == sid }
            val hintAgent = localHit?.agentId?.takeIf { it.isNotEmpty() } ?: ev.agentId.takeIf { it.isNotEmpty() } ?: ""
            if (localHit != null || hintAgent.isNotEmpty()) {
                openSessionById(sid, hintAgent)
                if (localHit == null) {
                    launch {
                        val meta = io { api.getSessionMeta(sid) }.getOrNull()
                        if (meta != null && !meta.active && sessionId == sid) {
                            val aid = meta.agentId.ifEmpty { hintAgent }
                            AppState.markSessionArchivedLocally(prefs, sid, aid)
                            openSessionById(AppState.preferredSessionForAgent(prefs, aid), aid)
                        }
                    }
                }
            } else {
                val meta = io { api.getSessionMeta(sid) }.getOrNull()
                val aid = meta?.agentId?.takeIf { it.isNotEmpty() } ?: agentId
                if (meta != null && !meta.active) {
                    AppState.markSessionArchivedLocally(prefs, sid, aid)
                    openSessionById(AppState.preferredSessionForAgent(prefs, aid), aid)
                } else {
                    openSessionById(sid, aid)
                }
            }
            openSession.value = null
        }
    }

    // 展开智能体切换面板时静默刷新运行环境状态，确保在线圆点准确
    LaunchedEffect(showAgentSheet) {
        if (!showAgentSheet) return@LaunchedEffect
        io { api.runtimes() }.onSuccess { rts -> runtimes = rts }
    }

    LaunchedEffect(Unit) {
        RealtimeClient.start(prefs)
        io {
            api.refresh()
            runCatching { api.meProfile() }
            val a = api.agents()
            val s = api.sessions()
            LocalStore.saveAgents(scopeKey, a)
            LocalStore.saveSessions(scopeKey, s)
            api.pendingTasks()
            a to s
        }.onSuccess { (a, s) ->
            agents = a
            AppState.recomputeUnreadCount(s)
            reconcileActiveSession(s)
            launch {
                io { api.runtimes() }.onSuccess { rts -> runtimes = rts }
            }
            // 冷启动静默预加载工作区成员、任务前缀与小队，让聊天页 @提及与任务号识别首帧即完备
            launch {
                io { api.members(force = true) }.onSuccess { m ->
                    if (m.isNotEmpty()) io { LocalStore.saveMembers(scopeKey, m) }
                }
                if (AppState.workspaceIssuePrefix.value.isEmpty()) {
                    io { api.syncWorkspaceIssuePrefix() }
                }
            }
            launch {
                io { api.squads() }
            }
            if (agentId.isEmpty() || a.none { it.id == agentId && it.canInvoke }) {
                if (sessionId.isEmpty()) showAgentSheet = true
            } else if (sessionId.isEmpty() && !prefs.contains("current_session")) {
                // 仅旧版本首次升级（未写入过 current_session 键）时同步最近活跃会话；用户主动进入的新会话空白态保持原样
                val recent = AppState.preferredSessionForAgent(prefs, agentId)
                if (recent.isNotEmpty()) {
                    val cached = LocalStore.loadChatMessages(scopeKey, recent, 80)
                    sessionId = recent
                    msgs = cached
                    loadingSession = cached.isEmpty()
                    AppState.rememberAgentSession(prefs, agentId, recent)
                }
            }
            launch { AutoUpdater.check(ctx, api, prefs, manual = false) }
            // 静默并发预取未读会话及最近活跃会话（写入进程热缓存 + SQLite），点开秒出
            launch {
                val targets = (s.filter { it.unread } + s.filterNot { it.unread })
                    .distinctBy { it.id }
                    .filter { it.id != sessionId && !AppState.isSessionPrefetchedAt(scopeKey, it.id, it.updatedAt) }
                    .take(4)
                targets.forEach { target ->
                    launch {
                        io { api.messagesPage(target.id, limit = 30) }.onSuccess { page ->
                            if (page.messages.isNotEmpty()) {
                                AppState.putHotMessages(scopeKey, target.id, page.messages, target.updatedAt)
                                io { LocalStore.upsertChatMessages(scopeKey, target.id, page.messages) }
                            } else if (target.updatedAt.isNotEmpty()) {
                                AppState.markSessionPrefetched(scopeKey, target.id, target.updatedAt)
                            }
                        }
                    }
                }
            }
        }.onFailure(::fail)
    }

    // 侧边栏或空间卡片流打开时实时轮询所有会话与正在输入状态，同时静默预热未读会话最新消息（只读缓存、绝不标已读）
    val sessionSwitcherOpen = drawer.isOpen || spaceOpen
    LaunchedEffect(sessionSwitcherOpen) {
        fun prefetchUnreadSessions(list: List<Session>) {
            val targets = list.filter { s ->
                s.unread && s.id != sessionId && s.updatedAt.isNotEmpty() &&
                    !AppState.runningTasks.containsKey(s.id) &&
                    !AppState.isSessionPrefetchedAt(scopeKey, s.id, s.updatedAt)
            }.take(4)
            targets.forEach { target ->
                launch {
                    io { api.messagesPage(target.id, limit = 35) }.onSuccess { page ->
                        if (page.messages.isNotEmpty()) {
                            AppState.putHotMessages(scopeKey, target.id, page.messages, target.updatedAt)
                            io { LocalStore.upsertChatMessages(scopeKey, target.id, page.messages) }
                        } else {
                            AppState.markSessionPrefetched(scopeKey, target.id, target.updatedAt)
                        }
                    }
                }
            }
        }
        if (sessionSwitcherOpen) {
            if (drawer.isOpen) launch { AutoUpdater.check(ctx, api, prefs, manual = false) }
            prefetchUnreadSessions(sessions)
        }
        while (sessionSwitcherOpen) {
            val res = io {
                val s = api.sessions()
                LocalStore.saveSessions(scopeKey, s)
                api.pendingTasks()
                s
            }
            res.onSuccess { list ->
                AppState.recomputeUnreadCount(list)
                reconcileActiveSession(list)
                prefetchUnreadSessions(list)
            }.onFailure { e ->
                // 抽屉后台轮询不覆写聊天页顶部错误提示，仅透传鉴权/撤权异常
                if (e is AuthExpired || e is WorkspaceAccessRevoked) fail(e)
            }
            AppState.foregroundPause(3000)
        }
    }

    // 方案 2 过渡幕布安全超时：极端弱网下若本地已有旧缓存，最多等待 4.5 秒后自动淡出，不卡死界面
    LaunchedEffect(sessionCurtain, sessionId) {
        if (sessionCurtain) {
            delay(4_500L)
            if (msgs.isNotEmpty()) {
                settleToBottomTwice()
                listSettledForSession = sessionId
                sessionCurtain = false
            }
        }
    }

    // 从后台回来：同时刷新会话列表、运行态与未读角标（后台期间可能已结束任务或漏了事件）
    val resumeTick = AppState.resumeTick.intValue
    LaunchedEffect(resumeTick) {
        if (resumeTick == 0) return@LaunchedEffect
        val sDef = async(Dispatchers.IO) { runCatching { api.sessions() } }
        val pJob = launch(Dispatchers.IO) { api.pendingTasks() }
        sDef.await().onSuccess { list ->
            LocalStore.saveSessions(scopeKey, list)
            AppState.recomputeUnreadCount(list)
            reconcileActiveSession(list)
        }
        pJob.join()
    }

    // 判断 pendingTask 是否已被最新消息列表中的助手回复实质完结（除精准匹配 taskId 外，兼容未回填 task_id 及残留已覆盖排队项）
    fun isPendingAlreadyPersisted(p: PendingTask?, list: List<Msg>): Boolean {
        if (p == null) return false
        if (list.any { it.role == "assistant" && !it.isWakeupRow && it.taskId == p.taskId }) return true
        val lastReal = list.lastOrNull { !it.isWakeupRow } ?: return false
        if (lastReal.role != "assistant" || !lastReal.taskId.isNullOrEmpty()) return false
        val pMs = parseIsoMs(p.createdAt)
        val mMs = parseIsoMs(lastReal.createdAt)
        if (pMs <= 0L || mMs < pMs + 500L) return false
        return p.queuedTasks.all { q ->
            val qMs = parseIsoMs(q.createdAt)
            qMs in 1L..mMs
        }
    }

    // 当前会话消息（并发首屏、拆解阻塞、不因 WS/resume 取消正常首屏请求，带存活状态与自愈看门狗）
    val chatSyncWake = remember { Channel<Unit>(Channel.CONFLATED) }
    val loadingThinkingIds = remember { java.util.Collections.synchronizedSet(HashSet<String>()) }
    val attemptedPreToolIds = remember { java.util.Collections.synchronizedSet(HashSet<String>()) }
    var chatSyncInFlightAtMs by remember { mutableLongStateOf(0L) }
    var chatSyncLoopAlive by remember { mutableStateOf(false) }
    var chatSyncLastBeatMs by remember { mutableLongStateOf(0L) }

    fun wakeOrReviveChatSync(forceIfStaleMs: Long = 4_000L) {
        if (sessionId.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        val inFlightAt = chatSyncInFlightAtMs
        val stuckInFlight = inFlightAt > 0L && (now - inFlightAt) > forceIfStaleMs
        val inStartupHandoff = !chatSyncLoopAlive && (now - lastChatSyncStartOrReviveMs) < 900L
        if (stuckInFlight || (!chatSyncLoopAlive && !inStartupHandoff)) {
            android.util.Log.w("MFLOAT", "ChatSync revive sid=$sessionId alive=$chatSyncLoopAlive stuckInFlight=$stuckInFlight")
            if (stuckInFlight) Api.resetConnections(cancelInFlight = true)
            lastChatSyncStartOrReviveMs = now
            reloadTrigger++
        } else {
            chatSyncWake.trySend(Unit)
        }
    }

    LaunchedEffect(wsChatTick) { if (wsChatTick > 0) wakeOrReviveChatSync() }
    LaunchedEffect(resumeTick) { if (resumeTick > 0) wakeOrReviveChatSync() }
    var prevAppInFg by remember { mutableStateOf(appInFg) }
    LaunchedEffect(appInFg) {
        if (!prevAppInFg && appInFg) {
            wakeOrReviveChatSync()
        }
        prevAppInFg = appInFg
    }
    val onChatTabNow = tab == "chat" && openIssue == null
    var prevOnChatTab by remember { mutableStateOf(onChatTabNow) }
    LaunchedEffect(onChatTabNow) {
        if (!prevOnChatTab && onChatTabNow) {
            wakeOrReviveChatSync()
        }
        prevOnChatTab = onChatTabNow
    }
    LaunchedEffect(sessionId) {
        if (sessionId.isEmpty()) return@LaunchedEffect
        AppState.chatSessionSignal.collect { evSid ->
            if (evSid == sessionId) {
                wakeOrReviveChatSync()
            }
        }
    }
    LaunchedEffect(sessionId, waiting, appInFg) {
        if (sessionId.isEmpty() || !waiting || !appInFg) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            val now = SystemClock.elapsedRealtime()
            val inFlightAt = chatSyncInFlightAtMs
            val lastBeat = chatSyncLastBeatMs
            val stuckInFlight = inFlightAt > 0L && (now - inFlightAt) > 16_000L
            val silentDead = !chatSyncLoopAlive || (inFlightAt == 0L && lastBeat > 0L && (now - lastBeat) > 10_000L)
            if (stuckInFlight || silentDead) {
                android.util.Log.w("MFLOAT", "ChatSync watchdog revive sid=$sessionId alive=$chatSyncLoopAlive stuckInFlight=$stuckInFlight")
                Api.resetConnections(cancelInFlight = true)
                lastChatSyncStartOrReviveMs = now
                reloadTrigger++
            }
        }
    }

    LaunchedEffect(sessionId, reloadTrigger) {
        // 仅「打开/切换会话、手动重载」算首次加载并强制贴底；实时事件（wsChatTick）只唤醒当前循环，
        // 绝不取消正在进行的首屏请求，也不把正在往上翻看历史的用户拽回底部
        val loadKey = "$sessionId#$reloadTrigger"
        var firstLoad = loadKey != chatLoadedKey
        var lastVisibleTailId = msgs.lastOrNull()?.id.orEmpty()
        var syncFailStreak = 0
        lastChatSyncStartOrReviveMs = SystemClock.elapsedRealtime()
        chatSyncLoopAlive = true
        try {
        while (sessionId.isNotEmpty()) {
            chatSyncWake.tryReceive()
            val activeSid = sessionId
            val fetchStartMs = SystemClock.elapsedRealtime()
            chatSyncInFlightAtMs = fetchStartMs
            chatSyncLastBeatMs = fetchStartMs
            val msgDeferred = async(Dispatchers.IO) { runCatching { api.messagesPage(activeSid, limit = 35) } }
            val pendingDeferred = async(Dispatchers.IO) { runCatching { api.pendingTask(activeSid) } }
            val pageRes = withTimeoutOrNull(20_000L) { msgDeferred.await() } ?: run {
                msgDeferred.cancel()
                pendingDeferred.cancel()
                Api.resetConnections(cancelInFlight = true)
                Result.failure(java.net.SocketTimeoutException("同步超时"))
            }
            if (pageRes.isFailure) {
                pendingDeferred.cancel()
                syncFailStreak++
                val e = pageRes.exceptionOrNull() ?: IllegalStateException("加载失败")
                loadingSession = false
                if (activeSid == sessionId) {
                    listSettledForSession = activeSid
                    sessionCurtain = false
                }
                fail(e)
            } else if (activeSid != sessionId) {
                pendingDeferred.cancel()
                break
            } else {
                syncFailStreak = 0
                val page = pageRes.getOrThrow()
                val wasBottom = isAtBottom
                val prevCount = msgs.size
                val hadPrevMsgs = msgs.isNotEmpty()
                val prevLiveCount = liveTaskMsgs.size
                val prevQueuedIds = pendingTask?.queuedTasks?.mapNotNull { it.messageId.takeIf { id -> id.isNotEmpty() } }?.toSet().orEmpty()

                // 绝不在新消息上屏前阻塞等待 pendingDeferred，仅当它已返回时顺手取用
                val fastPending = if (pendingDeferred.isCompleted) {
                    pendingDeferred.await().getOrNull()
                } else {
                    null
                }
                val fastQueuedIds = fastPending?.queuedTasks?.mapNotNull { it.messageId.takeIf { id -> id.isNotEmpty() } }?.toSet().orEmpty()

                // 增量合并：保留用户已翻页加载的更早历史，最新页消息写入热缓存并异步落盘
                val merged = mergeChatMessages(msgs, page.messages)
                val msgsChanged = merged != msgs
                if (nextOlderCreatedAt == null && page.hasMore) {
                    hasMoreOlder = true
                    nextOlderCreatedAt = page.nextCreatedAt
                    nextOlderId = page.nextId
                } else if (msgs.isEmpty()) {
                    hasMoreOlder = page.hasMore
                    nextOlderCreatedAt = page.nextCreatedAt
                    nextOlderId = page.nextId
                }

                val sessUpd = sessions.firstOrNull { it.id == activeSid }?.updatedAt.orEmpty()
                val tailIso = merged.lastOrNull { !it.isWakeupRow }?.createdAt.orEmpty()
                val hotStamp = if (tailIso > sessUpd) tailIso else sessUpd
                if (merged != msgs) {
                    msgs = merged
                    AppState.putHotMessages(scopeKey, activeSid, merged, hotStamp)
                    launch(Dispatchers.IO) { runCatching { LocalStore.upsertChatMessages(scopeKey, activeSid, page.messages) } }
                } else if (page.messages.isNotEmpty()) {
                    AppState.putHotMessages(scopeKey, activeSid, merged, hotStamp)
                }
                if (pendingLocalMsg != null && merged.any { it.role == "user" && it.content.trim() == pendingLocalMsg?.content?.trim() }) {
                    pendingLocalMsg = null
                }
                loadingSession = false

                if (fastPending != null) {
                    val persistedPending = isPendingAlreadyPersisted(fastPending, merged)
                    val activeFast = if (persistedPending) null else fastPending
                    pendingTask = activeFast
                    pendingTaskId = activeFast?.taskId
                    AppState.setSessionTask(activeSid, activeFast?.taskId)
                    val inSendGrace = lastLocalSendSid == activeSid && (System.currentTimeMillis() - lastLocalSendAtMs) < 6_000L
                    waiting = activeFast != null || (inSendGrace && merged.lastOrNull()?.role == "user" && !stopping)
                }

                // 关键优化：首屏仅等最新消息就绪，立刻两帧贴底并撤掉骨架幕布（零 220ms 人为硬等）
                val hadCurtain = sessionCurtain
                if (firstLoad) {
                    val skipRedundantSettle = !hadCurtain && listSettledForSession == activeSid && hadPrevMsgs && !msgsChanged
                    if (!skipRedundantSettle && (merged.isNotEmpty() || waiting)) {
                        withTimeoutOrNull(1_200) { settleToBottomTwice() }
                    }
                    hasNewBelow = false
                    listSettledForSession = activeSid
                    sessionCurtain = false
                    android.util.Log.i("MFLOAT", "ChatOpen sid=$activeSid curtain=$hadCurtain msgs=${merged.size} costMs=${SystemClock.elapsedRealtime() - fetchStartMs}")
                    sessions.firstOrNull { it.id == activeSid }?.updatedAt?.takeIf { it.isNotEmpty() }?.let {
                        AppState.markSessionPrefetched(scopeKey, activeSid, it)
                    }
                }

                // 幕布撤掉后再收尾运行态、思考过程与已读回执，加限时兜底绝不卡死同步循环
                val p = fastPending ?: withTimeoutOrNull(14_000L) { pendingDeferred.await().getOrNull() }
                if (p == null && pendingDeferred.isActive) pendingDeferred.cancel()
                if (activeSid != sessionId) break
                val nextQueuedIds = p?.queuedTasks?.mapNotNull { it.messageId.takeIf { id -> id.isNotEmpty() } }?.toSet().orEmpty()
                val nextVisible = if (nextQueuedIds.isEmpty()) merged else merged.filterNot { it.id in nextQueuedIds }
                val nextTailId = nextVisible.lastOrNull()?.id.orEmpty()
                val newVisibleArrived = nextTailId.isNotEmpty() && nextTailId != lastVisibleTailId
                val promotedFromQueue = prevQueuedIds.any { it !in nextQueuedIds }

                val persistedPending = isPendingAlreadyPersisted(p, merged)
                val activePending = if (persistedPending) null else p
                pendingTask = activePending
                pendingTaskId = activePending?.taskId
                AppState.setSessionTask(activeSid, activePending?.taskId)
                val inSendGrace = lastLocalSendSid == activeSid && (System.currentTimeMillis() - lastLocalSendAtMs) < 6_000L
                waiting = activePending != null || (inSendGrace && merged.lastOrNull()?.role == "user" && !stopping)

                if (activePending != null) {
                    if (activePending.taskId != liveTaskId) {
                        liveTaskId = activePending.taskId
                        liveTaskMsgs = emptyList()
                        lastLiveEventLocalMs = 0L
                    }
                    val prevLiveSize = liveTaskMsgs.size
                    val sinceSeq = liveTaskMsgs.lastOrNull()?.seq ?: 0
                    val delta = withTimeoutOrNull(12_000L) {
                        io { api.taskMessages(activePending.taskId, sinceSeq) }.getOrNull()
                    }.orEmpty()
                    if (delta.isNotEmpty() && activeSid == sessionId) {
                        val mergedLive = (liveTaskMsgs + delta)
                            .associateBy { it.seq }
                            .values
                            .sortedBy { it.seq }
                        if (mergedLive.size > prevLiveSize) {
                            val nowLocal = System.currentTimeMillis()
                            lastLiveEventLocalMs = if (prevLiveSize == 0) {
                                val srvMs = mergedLive.asReversed().firstNotNullOfOrNull { parseEpochMs(it.createdAt) }
                                if (srvMs != null && srvMs in (nowLocal - 10 * 60_000L)..nowLocal) srvMs else nowLocal
                            } else {
                                nowLocal
                            }
                        }
                        liveTaskMsgs = mergedLive
                        val extracted = extractThinkingNodes(mergedLive)
                        if (extracted.isNotEmpty()) {
                            AppState.thinkingNodes[activePending.taskId] = extracted
                        }
                    }
                } else {
                    if (liveTaskId.isNotEmpty()) {
                        val doneId = liveTaskId
                        val doneSnapshot = liveTaskMsgs
                        AppState.thinkingNodes[doneId]?.let { n -> launch(Dispatchers.IO) { runCatching { LocalStore.saveThinking(doneId, n) } } }
                        liveTaskId = ""
                        liveTaskMsgs = emptyList()
                        lastLiveEventLocalMs = 0L
                        // 结单时始终补拉一次尾段 taskMessages（防止后台命令唤醒后的最后一段旁白未落入运行中快照）
                        if (loadingThinkingIds.add(doneId)) {
                            launch {
                                try {
                                    runCatching {
                                        val since = doneSnapshot.lastOrNull()?.seq ?: 0
                                        val tail = io { api.taskMessages(doneId, since) }.getOrNull().orEmpty()
                                        val complete = (doneSnapshot + tail).associateBy { it.seq }.values.sortedBy { it.seq }
                                        if (complete.isNotEmpty()) {
                                            val nodes = extractThinkingNodes(complete)
                                            if (nodes.isNotEmpty()) {
                                                AppState.thinkingNodes[doneId] = nodes
                                                io { LocalStore.saveThinking(doneId, nodes) }
                                            }
                                            val narrs = extractPreToolNarrations(complete)
                                            AppState.preToolNarrations[doneId] = narrs
                                            io { LocalStore.savePreToolNarrations(doneId, narrs) }
                                            val spd = extractSettledTokPerSec(complete)
                                            AppState.thinkingSpeeds[doneId] = spd ?: 0
                                            io { LocalStore.saveThinkingSpeed(doneId, spd) }
                                            val elapsedForBd = merged.lastOrNull { it.taskId == doneId }?.elapsedMs
                                                ?: parseEpochMs(complete.firstOrNull()?.createdAt)?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
                                            val bd = extractTaskTimingBreakdown(complete, elapsedForBd)
                                            if (bd != null) {
                                                AppState.thinkingBreakdowns[doneId] = bd
                                                io { LocalStore.saveThinkingBreakdown(doneId, bd) }
                                                val ag = AppState.agent(agentId)
                                                if (ag != null && ag.model.isNotBlank()) {
                                                    val prov = AppState.runtime(ag.runtimeId)?.provider.orEmpty()
                                                    io {
                                                        LocalStore.recordModelPerfSample(
                                                            LocalStore.ModelPerfSample(
                                                                taskId = doneId,
                                                                provider = prov,
                                                                model = ag.model,
                                                                tokPerSec = bd.tokPerSec ?: 0,
                                                                thinkMs = bd.thinkMs,
                                                                totalMs = bd.totalMs,
                                                                recordedAtMs = System.currentTimeMillis(),
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    loadingThinkingIds.remove(doneId)
                                }
                            }
                        }
                    }
                    if (!waiting) AppState.workingStatus.value = null
                }

                // 无论当前会话是否有新任务正在运行，都为最近已完成的历史回复补齐思考过程与前置旁白对照记录
                val runningTaskIdNow = activePending?.taskId
                val latestAssistant = merged.lastOrNull {
                    it.role == "assistant" && !it.taskId.isNullOrEmpty() && it.taskId != runningTaskIdNow
                }
                val latestTid = latestAssistant?.taskId
                val needLatestThinking = latestTid != null &&
                    latestTid !in AppState.thinkingNodes &&
                    (latestAssistant.elapsedMs ?: 0L) >= 3000L &&
                    latestTid !in attemptedPreToolIds
                val needLatestSpeed = latestTid != null &&
                    latestTid !in AppState.thinkingSpeeds &&
                    (latestAssistant.elapsedMs ?: 0L) >= 1500L &&
                    latestTid !in attemptedPreToolIds
                val needLatestBreakdown = latestTid != null &&
                    latestTid !in AppState.thinkingBreakdowns &&
                    (latestAssistant.elapsedMs ?: 0L) >= 2500L &&
                    latestTid !in attemptedPreToolIds
                val backfillTargets = merged.asReversed()
                    .filter {
                        it.role == "assistant" && !it.failed &&
                            !it.taskId.isNullOrEmpty() && it.taskId != runningTaskIdNow &&
                            it.content.isNotBlank()
                    }
                    .take(8)
                    .filter { msgItem ->
                        val tid = msgItem.taskId!!
                        val needPre = tid !in AppState.preToolNarrations &&
                            tid !in attemptedPreToolIds &&
                            ((msgItem.elapsedMs ?: 0L) >= 1500L || msgItem.elapsedMs == null || looksLikeLeadingProgress(msgItem.content))
                        needPre || (tid == latestTid && (needLatestThinking || needLatestSpeed || needLatestBreakdown))
                    }
                    .mapNotNull { msgItem ->
                        val tid = msgItem.taskId!!
                        if (loadingThinkingIds.add(tid)) msgItem to tid else null
                    }
                if (backfillTargets.isNotEmpty()) {
                    launch {
                        try {
                            runCatching {
                                for ((msgItem, tid) in backfillTargets) {
                                    if (activeSid != sessionId) break
                                    val diskNodes = if (tid == latestTid && tid !in AppState.thinkingNodes) {
                                        io { LocalStore.loadThinking(tid) }.getOrNull()
                                    } else null
                                    if (diskNodes != null) {
                                        AppState.thinkingNodes[tid] = diskNodes
                                    }
                                    if (tid !in AppState.thinkingSpeeds) {
                                        io { LocalStore.loadThinkingSpeed(tid) }.getOrNull()?.let {
                                            AppState.thinkingSpeeds[tid] = it
                                        }
                                    }
                                    if (tid !in AppState.thinkingBreakdowns) {
                                        io { LocalStore.loadThinkingBreakdown(tid) }.getOrNull()?.let {
                                            AppState.thinkingBreakdowns[tid] = it
                                        }
                                    }
                                    val diskNarrs = io { LocalStore.loadPreToolNarrations(tid) }.getOrNull()
                                    if (diskNarrs != null) {
                                        AppState.preToolNarrations[tid] = diskNarrs
                                    }
                                    val stillNeedThinking = tid == latestTid &&
                                        tid !in AppState.thinkingNodes &&
                                        (msgItem.elapsedMs ?: 0L) >= 3000L
                                    val stillNeedSpeed = tid == latestTid &&
                                        tid !in AppState.thinkingSpeeds &&
                                        (msgItem.elapsedMs ?: 0L) >= 1500L
                                    val stillNeedBreakdown = tid == latestTid &&
                                        tid !in AppState.thinkingBreakdowns &&
                                        (msgItem.elapsedMs ?: 0L) >= 2500L
                                    val stillNeedPre = tid !in AppState.preToolNarrations
                                    if (stillNeedThinking || stillNeedPre || stillNeedSpeed || stillNeedBreakdown) {
                                        val historyTaskMsgs = io { api.taskMessages(tid) }.getOrNull()
                                        if (historyTaskMsgs != null) {
                                            if (historyTaskMsgs.isNotEmpty()) {
                                                if (tid == latestTid) {
                                                    val extracted = extractThinkingNodes(historyTaskMsgs)
                                                    if (extracted.isNotEmpty()) {
                                                        AppState.thinkingNodes[tid] = extracted
                                                        io { LocalStore.saveThinking(tid, extracted) }
                                                    }
                                                }
                                                val narrs = extractPreToolNarrations(historyTaskMsgs)
                                                AppState.preToolNarrations[tid] = narrs
                                                io { LocalStore.savePreToolNarrations(tid, narrs) }
                                                val spd = extractSettledTokPerSec(historyTaskMsgs)
                                                AppState.thinkingSpeeds[tid] = spd ?: 0
                                                io { LocalStore.saveThinkingSpeed(tid, spd) }
                                                val bd = extractTaskTimingBreakdown(historyTaskMsgs, msgItem.elapsedMs)
                                                if (bd != null) {
                                                    AppState.thinkingBreakdowns[tid] = bd
                                                    io { LocalStore.saveThinkingBreakdown(tid, bd) }
                                                    val ag = AppState.agent(agentId)
                                                    if (ag != null && ag.model.isNotBlank()) {
                                                        val prov = AppState.runtime(ag.runtimeId)?.provider.orEmpty()
                                                        val recAt = parseEpochMs(msgItem.createdAt) ?: System.currentTimeMillis()
                                                        io {
                                                            LocalStore.recordModelPerfSample(
                                                                LocalStore.ModelPerfSample(
                                                                    taskId = tid,
                                                                    provider = prov,
                                                                    model = ag.model,
                                                                    tokPerSec = bd.tokPerSec ?: 0,
                                                                    thinkMs = bd.thinkMs,
                                                                    totalMs = bd.totalMs,
                                                                    recordedAtMs = recAt,
                                                                )
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                attemptedPreToolIds.add(tid)
                                            }
                                        }
                                    }
                                }
                            }
                        } finally {
                            backfillTargets.forEach { (_, tid) -> loadingThinkingIds.remove(tid) }
                        }
                    }
                }

                val liveGrew = liveTaskMsgs.size > prevLiveCount
                val viewingThisChat = AppState.appInForeground && tab == "chat" && openIssue == null &&
                    !drawer.isOpen && drawer.targetValue != DrawerValue.Open && !spaceOpen
                if (viewingThisChat && merged.isNotEmpty()) {
                    AppState.markSessionReadLocally(activeSid)
                    // 切入新会话时 L798 已发 markRead；仅在停留当前会话新消息到达或同会话重载增补时发，消除重复请求
                    val needMarkRead = (!firstLoad && (merged.size != prevCount || newVisibleArrived)) ||
                        (firstLoad && prevCount > 0 && (merged.size != prevCount || newVisibleArrived))
                    if (needMarkRead) {
                        launch { runCatching { io { api.markRead(activeSid) } } }
                    }
                }
                // 前台停留或刚收到新回复（≤15秒内）时，若包含 APK 卡片则即时交由幂等自动更新引擎静默更新已装应用
                val tailAssistant = nextVisible.lastOrNull { !it.isWakeupRow }
                if (tailAssistant != null && tailAssistant.role == "assistant" && !tailAssistant.failed && activePending == null) {
                    val freshEnough = if (!firstLoad) newVisibleArrived else runCatching {
                        val ms = java.time.OffsetDateTime.parse(tailAssistant.createdAt).toInstant().toEpochMilli()
                        System.currentTimeMillis() - ms in -30_000L..18_000L
                    }.getOrDefault(false)
                    if (freshEnough) {
                        runCatching {
                            val sessMeta = sessions.firstOrNull { it.id == activeSid }
                            val agObj = sessMeta?.agentId?.let { AppState.agent(it) }
                            val agName = agObj?.name?.takeIf { it.isNotBlank() } ?: "智能体"
                            ApkAutoUpdater.enqueueFromNewMessage(
                                ctx = ctx,
                                api = api,
                                msgUniqueKey = "chat:$activeSid:${tailAssistant.id}",
                                rawContent = tailAssistant.content,
                                atts = tailAssistant.atts,
                                source = ApkAutoUpdateSource.Chat(
                                    sessionId = activeSid,
                                    agentId = sessMeta?.agentId.orEmpty(),
                                    senderName = agName,
                                    sessionTitle = stripMentionProtocolForDisplay(sessMeta?.title.orEmpty()),
                                    avatarUrl = agObj?.avatarUrl.orEmpty(),
                                    originalDigest = Notify.cleanSummary(
                                        cleanAssistantReplyText(
                                            tailAssistant.content,
                                            tailAssistant.taskId?.let { AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it) }
                                        ),
                                        false,
                                        0
                                    ),
                                )
                            )
                        }
                    }
                }
                if (!firstLoad) {
                    if ((newVisibleArrived || promotedFromQueue || liveGrew) && wasBottom) {
                        hasNewBelow = false
                        scope.launch {
                            if (sessionId == activeSid) {
                                delay(45)
                                withTimeoutOrNull(1_200) { scrollToBottom(animate = true) }
                            }
                        }
                    } else if (newVisibleArrived && !wasBottom) {
                        hasNewBelow = true
                    }
                } else if ((liveGrew || fastQueuedIds.isNotEmpty() || (activePending != null && fastPending == null)) && isAtBottom) {
                    scope.launch {
                        if (sessionId == activeSid) {
                            withTimeoutOrNull(600) { scrollToBottom(animate = false) }
                        }
                    }
                }
                lastVisibleTailId = nextTailId
                firstLoad = false
                chatLoadedKey = loadKey
                status = ""
            }
            chatSyncInFlightAtMs = 0L
            chatSyncLastBeatMs = SystemClock.elapsedRealtime()
            val nextDelay = when {
                syncFailStreak >= 2 -> (1400L * syncFailStreak).coerceAtMost(5_000L)
                waiting -> 1400L
                RealtimeClient.connected.value -> 25_000L
                else -> 8000L
            }
            coroutineScope {
                val done = CompletableDeferred<Unit>()
                val pauseJob = launch {
                    AppState.foregroundPause(nextDelay)
                    done.complete(Unit)
                }
                val wakeJob = launch {
                    chatSyncWake.receive()
                    if (!AppState.appInForegroundState.value) {
                        snapshotFlow { AppState.appInForegroundState.value }.first { it }
                    }
                    done.complete(Unit)
                }
                done.await()
                pauseJob.cancel()
                wakeJob.cancel()
            }
        }
        } finally {
            chatSyncLoopAlive = false
            chatSyncInFlightAtMs = 0L
        }
    }

    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(spaceOpen && !drawer.isOpen) { closeSpaceDeck() }
    BackHandler(tab == "work" && openIssue == null && !drawer.isOpen && !spaceOpen) { tab = "chat" }

    // 打开任务：系统通知切去工作页；聊天/正文内点击任务号则保留原 Tab，返回直回原聊天位置
    LaunchedEffect(AppState.openIssueReq.value) {
        val req = AppState.openIssueReq.value ?: return@LaunchedEffect
        if (spaceOpen || spaceProgress.value > 0.01f) closeSpaceDeck()
        scope.launch { drawer.close() }
        if (req.switchToWorkTab) {
            tab = "work"
            issueStack = listOf(Triple(req.issueId, req.titleHint, req.identifierHint))
        } else if (issueStack.isNotEmpty() && issueStack.last().first != req.issueId) {
            issueStack = issueStack + Triple(req.issueId, req.titleHint, req.identifierHint)
        } else {
            issueStack = listOf(Triple(req.issueId, req.titleHint, req.identifierHint))
        }
        AppState.openIssueReq.value = null
    }

    // 不在工作页时也低频刷新「工作」角标并同步缓存，WebSocket 收到收件箱事件时即时更新
    var bgInboxTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        RealtimeClient.events.collect { ev ->
            if ((ev.type == "ws:reconnected" || ev.type.startsWith("inbox:") || ev.type.startsWith("reaction:") || ev.type.startsWith("issue_reaction:")) &&
                tab != "work" && openIssue == null
            ) {
                bgInboxTick++
            }
        }
    }
    LaunchedEffect(bgInboxTick, resumeTick) {
        while (true) {
            if (tab != "work" && openIssue == null) {
                io { api.inbox() }.onSuccess { raw ->
                    val list = WorkCache.applyRecentReads(raw)
                    WorkCache.setInbox(scopeKey, list)
                    AppState.workUnread.intValue = workUnreadOf(list)
                }
            }
            AppState.foregroundPause(if (RealtimeClient.connected.value) 35_000L else 20_000L)
        }
    }

    val currentAgent = agents.firstOrNull { it.id == agentId }
    val agentName = currentAgent?.name ?: "选择智能体"
    val unreadSessions = sessions.count {
        it.unread && it.id != sessionId && it.id !in mutedSessions && !AppState.runningTasks.containsKey(it.id)
    }
    val me = AppState.meProfile.value
    val userName = me?.name?.ifEmpty { prefs.getString("email", "")!!.substringBefore("@") } ?: prefs.getString("email", "")!!.substringBefore("@")
    val userAvatar = me?.avatarUrl ?: prefs.getString("user_avatar", "").orEmpty()

    val horizontalGuard = remember { HorizontalGestureGuard() }

    CompositionLocalProvider(LocalHorizontalGuard provides horizontalGuard) {
    ModalNavigationDrawer(
        drawerState = drawer,
        // 关键修复：只要侧边栏已打开、正在打开或正在关闭动画中，无论当前在「聊天」还是「工作」页都必须启用手势与蒙层点击收起；
        // 抽屉关闭时：仅在「聊天」页、非分页滑动中、且手指未落在表格/代码块/HTML 等可横向滑动内容区时才响应抽屉手势。
        gesturesEnabled = (
            drawer.currentValue != DrawerValue.Closed ||
                drawer.targetValue != DrawerValue.Closed ||
                drawer.isAnimationRunning ||
                (pagerState.currentPage == 0 && !pagerState.isScrollInProgress && openIssue == null && !horizontalGuard.locked && !spaceOpen && !spaceDragging && spaceProgress.value < 0.02f)
            ),
        scrimColor = Color(0x24000000),
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier
                    .width(292.dp)
                    .shadow(
                        elevation = 20.dp,
                        shape = RectangleShape,
                        clip = false,
                        ambientColor = Color(0x30000000),
                        spotColor = Color(0x45000000)
                    ),
                drawerShape = RectangleShape,
                drawerContainerColor = Color(0xFFFAFAFC),
                drawerTonalElevation = 0.dp
            ) {
                Column(Modifier.fillMaxHeight().systemBarsPadding()) {
                    // 极简品牌头（新建对话只保留主界面右上角那一个；右侧轻量「额度」入口）
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(painterResource(R.drawable.logo), "Multica", Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
                        Spacer(Modifier.width(10.dp))
                        Text("Multica", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                        val quotaLow = remember(drawer.targetValue, AppState.runtimesVersion.intValue) {
                            QuotaPrefs.hasLowCachedQuota(prefs, scopeKey)
                        }
                        val qView = LocalView.current
                        Row(
                            Modifier
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEEF1F8))
                                .border(0.7.dp, Color(0xFFDCE2F2), CircleShape)
                                .clickable {
                                    qView.tickHaptic()
                                    scope.launch { drawer.close() }
                                    onQuota()
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            androidx.compose.foundation.Canvas(Modifier.size(11.dp)) {
                                val r = size.minDimension / 2f
                                drawCircle(
                                    color = Brand.Navy,
                                    radius = r - 0.8.dp.toPx(),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
                                )
                                drawArc(
                                    color = Brand.Navy,
                                    startAngle = -90f,
                                    sweepAngle = 210f,
                                    useCenter = true,
                                    topLeft = androidx.compose.ui.geometry.Offset(2.2.dp.toPx(), 2.2.dp.toPx()),
                                    size = androidx.compose.ui.geometry.Size(size.width - 4.4.dp.toPx(), size.height - 4.4.dp.toPx())
                                )
                            }
                            Text("额度", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Brand.Navy)
                            if (quotaLow) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Danger))
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    val drawerOpeningOrOpen = drawer.isOpen || drawer.targetValue == DrawerValue.Open
                    LaunchedEffect(drawerOpeningOrOpen, sessions.size, AppState.runningTasks.size, sessions.firstOrNull()?.updatedAt) {
                        if (drawerOpeningOrOpen) {
                            val snapSessions = sessions.toList()
                            val runningIds = AppState.runningTasks.keys.toSet()
                            val found = withContext(Dispatchers.IO) {
                                runCatching { collectPendingChatDecisions(scopeKey, snapSessions, runningIds) }
                                    .getOrDefault(emptyList())
                            }
                            pendingDecisions = found
                        }
                    }

                    if (pendingDecisions.isNotEmpty()) {
                        val deckView = LocalView.current
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFF2F5FF))
                                .border(0.75.dp, Color(0xFFD8E1F8), RoundedCornerShape(10.dp))
                                .clickable {
                                    deckView.tickHaptic()
                                    decisionDeckSnapshot = pendingDecisions
                                    decisionDeckOpen = true
                                    scope.launch { drawer.close() }
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Navy))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "待拍板 · ${pendingDecisions.size}",
                                style = BrandType.CaptionNum.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Brand.Navy,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "连刷 ›",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.IndigoAccent,
                            )
                        }
                    }

                    val drawerListState = rememberLazyListState()
                    val drawerTopSessionId = sessions.firstOrNull()?.id.orEmpty()
                    LaunchedEffect(drawer.isOpen) {
                        if (drawer.isOpen) {
                            try {
                                drawerListState.scrollToItem(0)
                            } catch (ce: CancellationException) {
                                if (!currentCoroutineContext().isActive) throw ce
                            }
                        }
                    }
                    // 抽屉打开期间若有新会话/新回复顶到首位且用户停留在顶部，自动跟顶防锚点拽偏藏住最新消息
                    LaunchedEffect(drawer.isOpen, drawerTopSessionId) {
                        if (drawer.isOpen && drawerTopSessionId.isNotEmpty() &&
                            drawerListState.firstVisibleItemIndex <= 1 && !drawerListState.isScrollInProgress
                        ) {
                            try {
                                drawerListState.scrollToItem(0)
                            } catch (ce: CancellationException) {
                                if (!currentCoroutineContext().isActive) throw ce
                            }
                        }
                    }

                    LazyColumn(state = drawerListState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                        items(sessions, key = { it.id }) { s ->
                            val aObj = agents.firstOrNull { it.id == s.agentId }
                            val name = aObj?.name ?: ""
                            val sel = s.id == sessionId
                            val isTyping = AppState.runningTasks.containsKey(s.id) || (sel && (waiting || sending))
                            val isMuted = s.id in mutedSessions
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) Brand.LavenderSoft else Color.Transparent)
                                    .combinedClickable(
                                        onClick = { openSessionById(s.id, s.agentId) },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            menuSession = s
                                        }
                                    )
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AgentAvatar(
                                    agent = aObj,
                                    fallbackName = name.ifEmpty { "M" },
                                    size = 34.dp,
                                    badgeSurfaceColor = if (sel) Brand.LavenderSoft else Color.White
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            stripMentionProtocolForDisplay(s.title).ifEmpty { "新对话" },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 14.sp,
                                            color = if (sel) Brand.Navy else Brand.Ink,
                                            fontWeight = if ((s.unread && !isTyping) || sel) FontWeight.SemiBold else FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isMuted) {
                                            Spacer(Modifier.width(6.dp))
                                            AppIcons.BellOff(Brand.Subtle, 12.5.dp)
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            timeLabel(s.updatedAt),
                                            style = BrandType.CaptionNum,
                                            color = Brand.Muted
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            name,
                                            fontSize = 12.sp,
                                            color = Brand.Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isTyping) {
                                            Spacer(Modifier.width(8.dp))
                                            MiniIndigoSpinner(12.dp)
                                        } else if (s.unread) {
                                            Spacer(Modifier.width(8.dp))
                                            Box(
                                                Modifier
                                                    .size(7.dp)
                                                    .background(if (isMuted) Color(0xFFC2C7D2) else Brand.Navy, CircleShape)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Brand.Border, thickness = 0.6.dp)

                    val ota = AppState.otaState.value
                    val hasUpdate = ota.manifest != null && ota.phase in setOf(
                        AppState.OtaPhase.AVAILABLE,
                        AppState.OtaPhase.ERROR
                    )
                    val otaBusy = ota.phase in setOf(
                        AppState.OtaPhase.CHECKING,
                        AppState.OtaPhase.DOWNLOADING,
                        AppState.OtaPhase.VERIFYING,
                        AppState.OtaPhase.INSTALLING
                    )

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { scope.launch { drawer.close() }; onSettings() }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(name = userName, avatarUrl = userAvatar, size = 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    userName,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Brand.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (ota.phase == AppState.OtaPhase.DOWNLOADING && ota.manifest != null) {
                                    Text(
                                        "更新 ${verLabel(ota.manifest.versionName)} " +
                                            if (ota.progress >= 0f) "${(ota.progress * 100).toInt()}%" else "…",
                                        fontSize = 11.sp,
                                        color = Brand.Navy,
                                        maxLines = 1
                                    )
                                } else if (ota.phase == AppState.OtaPhase.VERIFYING || ota.phase == AppState.OtaPhase.INSTALLING) {
                                    Text(
                                        ota.message.ifEmpty { "正在安装…" },
                                        fontSize = 11.sp,
                                        color = Brand.Navy,
                                        maxLines = 1
                                    )
                                } else if (ota.phase == AppState.OtaPhase.READY_SILENT) {
                                    Text(
                                        "新版已就绪 · 下次启动生效",
                                        fontSize = 11.sp,
                                        color = Brand.Subtle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (!hasUpdate && AppState.otaCheckStale.value) {
                                    Text(
                                        "暂时无法检查更新",
                                        fontSize = 11.sp,
                                        color = Brand.Subtle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        // 悬浮助手（截屏 / 录屏）唯一入口：点一下开、再点一下关；开启后留在 App 内外都可用，不再关联退出应用
                        val orbOn = AppState.bubbleRunning.value
                        val orbView = LocalView.current
                        Row(
                            Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (orbOn) Brand.Navy else Color(0xFFEFF1F5))
                                .clickable {
                                    orbView.tickHaptic()
                                    if (orbOn) {
                                        control.toggleBubble(false)
                                        AppState.showToast("悬浮助手已关闭", MicroToastIcon.ORB)
                                    } else {
                                        scope.launch { drawer.close() }
                                        control.toggleBubble(true)
                                    }
                                }
                                .padding(start = 9.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppIcons.FloatOrb(if (orbOn) Brand.Lavender else Brand.InkSoft, filledCenter = orbOn, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("悬浮", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (orbOn) Color.White else Brand.InkSoft)
                        }

                        // 与「悬浮」胶囊统一 34dp 等高与全圆语言，拉开 10dp 安全间距防止误触
                        Spacer(Modifier.width(10.dp))

                        Box(Modifier.size(34.dp)) {
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .clip(CircleShape)
                                    .background(if (hasUpdate) Brand.LavenderSoft else Color(0xFFEFF1F5))
                                    .then(
                                        if (hasUpdate) Modifier.border(0.8.dp, Color(0xFFD0DCFA), CircleShape) else Modifier
                                    )
                                    .clickable(enabled = !otaBusy) {
                                        orbView.tickHaptic()
                                        scope.launch {
                                            val manifest = ota.manifest
                                            if (hasUpdate) {
                                                AutoUpdater.downloadAndInstall(ctx, api, manifest)
                                            } else if (ota.phase == AppState.OtaPhase.READY_SILENT && manifest != null) {
                                                AutoUpdater.downloadAndInstall(ctx, api, manifest)
                                            } else {
                                                val msg = AutoUpdater.check(ctx, api, prefs, manual = true)
                                                if (AppState.otaState.value.phase != AppState.OtaPhase.AVAILABLE) {
                                                    AppState.showToast(msg, MicroToastIcon.INFO)
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    ota.phase == AppState.OtaPhase.DOWNLOADING && ota.progress >= 0f -> {
                                        CircularProgressIndicator(
                                            progress = { ota.progress },
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 1.8.dp,
                                            color = Brand.Navy,
                                            trackColor = Brand.Border
                                        )
                                    }
                                    otaBusy -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 1.8.dp,
                                            color = Brand.Navy
                                        )
                                    }
                                    else -> {
                                        AppIcons.Download(
                                            tint = if (hasUpdate) Brand.Navy else Brand.InkSoft,
                                            size = 16.5.dp
                                        )
                                    }
                                }
                            }
                            if (hasUpdate || AppState.otaCheckStale.value) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 1.dp, y = (-1).dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .padding(1.2.dp)
                                        .clip(CircleShape)
                                        .background(if (hasUpdate) Brand.Navy else Brand.Subtle)
                                )
                            }
                        }
                    }
                }
            }
        }
    ) {
        val mainDensity = LocalDensity.current
        val sp = spaceProgress.value.coerceIn(0f, 1f)
        LaunchedEffect(listState.isScrollInProgress) {
            if (!listState.isScrollInProgress) {
                lastChatScrollEndMs = SystemClock.uptimeMillis()
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(if (sp > 0.004f || spaceOpen) Color(0xFF141720) else Color.White)
        ) {
            val chatBackdrop = rememberLiquidGlassBackdrop()
            val workInboxListState = rememberLazyListState()
            var mainTopBarPx by remember { mutableIntStateOf(with(mainDensity) { 88.dp.roundToPx() }) }
            val mainTopBarDp = with(mainDensity) { mainTopBarPx.toDp() }
            val chatGlassTick = { listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset }
            val chatGlassVer = msgs.size * 31 + (liveTaskMsgs.lastOrNull()?.content?.length ?: 0) +
                (if (waiting) 7 else 0) + (if (pendingLocalMsg != null) 13 else 0)

            // 原聊天页保持在底层，底部浮层升起时优雅微缩退后、上方露出 25% 景深（点任意处即收起）
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .graphicsLayer {
                        if (sp > 0.003f || spaceDragging) {
                            val sc = 1f - sp * 0.075f
                            scaleX = sc
                            scaleY = sc
                            translationY = with(mainDensity) { (sp * 10f).dp.toPx() }
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                            shape = RoundedCornerShape((sp * 24f).dp)
                            clip = true
                        }
                    }
                    .background(Color.White)
            ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = !horizontalGuard.locked,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(horizontalGuard) {
                        // 在 Final 阶段监听：仅当子级可横向滚动内容（表格/代码块/HTML/文本选区等）未消费且未锁定横向手势时，
                        // 在「聊天」页从左向右滑才顺滑唤出左侧会话边栏；避免滑表格或切页时误弹侧边抽屉。
                        val openPx = 56.dp.toPx()
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                            val startedOnChat = pagerState.currentPage == 0 &&
                                abs(pagerState.currentPageOffsetFraction) < 0.02f &&
                                drawer.currentValue == DrawerValue.Closed &&
                                openIssue == null &&
                                !horizontalGuard.locked
                            var opened = false
                            var aborted = false
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Final)
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (horizontalGuard.locked) {
                                    aborted = true
                                }
                                if (startedOnChat && !opened && !aborted) {
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (dx < -slop) {
                                        aborted = true
                                    } else if (dx > openPx && dx > abs(dy) * 1.45f) {
                                        opened = true
                                        dismissKeyboard()
                                        scope.launch { drawer.open() }
                                    }
                                }
                                if (change.changedToUpIgnoreConsumed()) break
                            }
                        }
                    }
            ) { page ->
            if (page == 1) {
                Box(Modifier.fillMaxSize()) {
                    WorkInbox(
                        api = api,
                        filterMode = workFilterMode,
                        onFilterModeChange = { next ->
                            workFilterMode = next
                            prefs.edit().putString("work_filter_mode", next.prefKey).apply()
                        },
                        refreshKey = workRefreshKey,
                        onOpen = { g ->
                            val openId = g.rootIssueId.ifEmpty { g.latest.issueId }
                            if (openId.isNotEmpty()) {
                                issueStack = listOf(
                                    Triple(
                                        openId,
                                        g.rootTitle.ifEmpty { g.latest.title },
                                        g.rootIdentifier.ifEmpty { g.latest.issueIdentifier }
                                    )
                                )
                            } else {
                                AppState.showToast("该动态请在电脑端查看", MicroToastIcon.INFO)
                            }
                        },
                        onOpenDirect = { issueId, title, identifier ->
                            if (issueId.isNotEmpty()) {
                                issueStack = listOf(Triple(issueId, title, identifier))
                            } else {
                                AppState.showToast("该动态请在电脑端查看", MicroToastIcon.INFO)
                            }
                        },
                        onAuthExpired = onAuthExpired,
                        topOverlayPadding = mainTopBarDp,
                        listState = workInboxListState,
                    )
                }
            } else {
            val chatDensity = LocalDensity.current
            var chatTopBarPx by remember { mutableIntStateOf(with(chatDensity) { 44.dp.roundToPx() }) }
            var chatComposerDockPx by remember { mutableIntStateOf(with(chatDensity) { 86.dp.roundToPx() }) }
            var chatQueueBarPx by remember { mutableIntStateOf(0) }
            val chatTopBarDp = with(chatDensity) { chatTopBarPx.toDp() }
            val chatBottomBarDp = with(chatDensity) { (chatComposerDockPx + chatQueueBarPx).toDp() }

            val queuedMsgIds = remember(pendingTask) {
                pendingTask?.queuedTasks?.mapNotNull { it.messageId.takeIf { id -> id.isNotEmpty() } }?.toSet().orEmpty()
            }
            val visibleMsgs = remember(msgs, queuedMsgIds, pendingLocalMsg) {
                val base = msgs.filterNot { it.isHiddenSystemMsg || (queuedMsgIds.isNotEmpty() && it.id in queuedMsgIds) }
                val local = pendingLocalMsg
                if (local != null) base + local else base
            }
            val headerOffset = if (hasMoreOlder || loadingOlder) 1 else 0
            val chatChapters = remember(visibleMsgs, agentName, currentAgent?.avatarUrl, userName, userAvatar) {
                buildChatChapters(
                    msgs = visibleMsgs,
                    agentName = agentName,
                    agentAvatarUrl = currentAgent?.avatarUrl,
                    userName = userName,
                    userAvatarUrl = userAvatar,
                )
            }
            val currentChatChapterIdx by remember(chatChapters, headerOffset) {
                derivedStateOf {
                    if (chatChapters.isEmpty()) 0
                    else {
                        val topMsgIdx = (listState.firstVisibleItemIndex - headerOffset).coerceAtLeast(0)
                        val hit = chatChapters.indexOfLast { it.targetIndex <= topMsgIdx }
                        if (hit >= 0) hit else 0
                    }
                }
            }
            var flashMsgId by remember(sessionId) { mutableStateOf<String?>(null) }
            LaunchedEffect(flashMsgId) {
                if (flashMsgId != null) {
                    delay(1200L)
                    flashMsgId = null
                }
            }
            val chatListSettled = sessionId.isEmpty() || listSettledForSession == sessionId
            val chatListReady = chatListSettled && !sessionCurtain
            val showBackToBottom = chatListReady && (showJumpBottom || (hasNewBelow && !isAtBottom)) && (msgs.isNotEmpty() || waiting)
            val botView = LocalView.current

            Box(Modifier.fillMaxSize().background(Brand.CanvasChat)) {
            // Layer 0：底层通栏滚动内容（内部铺实色画布底，杜绝普通文字区域透明度为 0 引起的锐字穿透重影）
            Box(
                Modifier
                    .fillMaxSize()
                    .liquidGlassBackdropSource(chatBackdrop, Brand.CanvasChat)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            var moved = false
                            var upTime = 0L
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    moved = true
                                }
                                if (change.changedToUpIgnoreConsumed()) {
                                    upTime = change.uptimeMillis
                                    break
                                }
                            }
                            if (!moved && upTime > 0L && (upTime - down.uptimeMillis) < 280L) {
                                dismissKeyboard()
                            }
                        }
                    }
            ) {
                if (loadingSession && msgs.isEmpty() && pendingLocalMsg == null) {
                    val showFallbackSkeleton = rememberSmoothLoadingVisible(
                        rawLoading = loadingSession && msgs.isEmpty() && pendingLocalMsg == null && !sessionCurtain
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showFallbackSkeleton,
                        enter = fadeIn(tween(120)),
                        exit = fadeOut(tween(150)),
                        modifier = Modifier.fillMaxSize().padding(top = mainTopBarDp + chatTopBarDp, bottom = chatBottomBarDp)
                    ) {
                        ChatSyncSkeleton()
                    }
                } else if (msgs.isEmpty() && pendingLocalMsg == null && !waiting) {
                    if (sessionId.isEmpty() || (listSettledForSession == sessionId && !sessionCurtain)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(top = mainTopBarDp + chatTopBarDp, bottom = chatBottomBarDp)
                                .drawBehind {
                                    drawRect(
                                        brush = Brush.radialGradient(
                                            colors = listOf(Color(0x26FCE2D6), Color(0x18DCE2FC), Color.Transparent),
                                            center = Offset(size.width * 0.48f, size.height * 0.44f),
                                            radius = size.minDimension * 0.65f
                                        )
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                Modifier.padding(horizontal = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                BuddyMascot3D(size = 94.dp)
                                Spacer(Modifier.height(6.dp))
                                Text("有什么可以帮你？", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                            }
                        }
                    }
                } else {
                    val chatListAlpha by animateFloatAsState(
                        targetValue = if (chatListSettled) 1f else 0f,
                        animationSpec = tween(durationMillis = if (chatListSettled && !sessionCurtain) 140 else 0),
                        label = "chatListAlpha"
                    )
                    DisableFocusAutoScroll {
                        LazyColumn(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = if (!chatListSettled) 0f else chatListAlpha }
                                .nestedScroll(dismissOnScroll),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = mainTopBarDp + chatTopBarDp + 8.dp, bottom = chatBottomBarDp + 16.dp)
                        ) {
                        if (hasMoreOlder || loadingOlder) {
                            item(key = "load_older_chat") {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = !loadingOlder) { loadOlderMessages() }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (loadingOlder) {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.8.dp, color = Brand.Lavender)
                                    } else {
                                        Text("加载更早历史消息", fontSize = 12.sp, color = Brand.Navy)
                                    }
                                }
                            }
                        }
                        val lastAssistantId = visibleMsgs.lastOrNull { it.role != "user" && !it.isWakeupRow }?.id
                        items(visibleMsgs, key = { it.id }) { m ->
                            val isFlash = flashMsgId == m.id
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isFlash) Modifier
                                            .background(Color(0x141B2550), RoundedCornerShape(14.dp))
                                            .border(1.1.dp, Color(0x441B2550), RoundedCornerShape(14.dp))
                                            .padding(4.dp)
                                        else Modifier
                                    )
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    MessageRow(
                                        api = api,
                                        m = m,
                                        isLatestAssistant = m.id == lastAssistantId,
                                        modelName = currentAgent?.model.orEmpty(),
                                        onShare = if (m.role != "user" && !m.isWakeupRow) { { dismissKeyboard(); shareCollabReq = true to m } } else null,
                                        onLongPress = if (m.role == "user" && !m.isWakeupRow) { { dismissKeyboard(); msgMenu = m } } else null,
                                        smartDigest = AppState.smartDigestEnabled.value,
                                        onFillInput = if (m.role != "user" && !m.isWakeupRow) {
                                            { text ->
                                                input = text
                                                inputTfv = TextFieldValue(text, TextRange(text.length))
                                            }
                                        } else null
                                    )
                                    chatShares.filter { it.msgId == m.id }.forEach { sh ->
                                        Spacer(Modifier.height(8.dp))
                                        ShareTraceCard(sh) {
                                            tab = "work"
                                            issueStack = listOf(Triple(sh.issueId, sh.title, sh.identifier))
                                        }
                                    }
                                }
                            }
                        }
                        if (waiting) {
                            item(key = "thinking") {
                                val digest = remember(pendingTask, liveTaskMsgs, lastLiveEventLocalMs, liveTaskId) {
                                    extractThinkingDigest(
                                        pending = pendingTask,
                                        rawMessages = liveTaskMsgs,
                                        lastEventLocalMs = lastLiveEventLocalMs.takeIf { it > 0L && pendingTask?.taskId == liveTaskId }
                                    )
                                }
                                LiveThinkingBlock(
                                    pendingTask = pendingTask,
                                    digest = digest
                                )
                            }
                        }
                        // 底部锚点：保证长回复/流式回复始终可准确滚动到最底端
                        item(key = "bottom_anchor") { Spacer(Modifier.height(1.dp)) }
                        }
                    }
                }

                // 方案 2：带未读会话首帧直接以纯白极简流光骨架承接，待最新消息贴底就绪后 150ms 柔和淡出
                androidx.compose.animation.AnimatedVisibility(
                    visible = sessionCurtain,
                    enter = EnterTransition.None,
                    exit = fadeOut(tween(150)),
                    modifier = Modifier.matchParentSize().padding(top = mainTopBarDp + chatTopBarDp, bottom = chatBottomBarDp)
                ) {
                    ChatSyncSkeleton()
                }
            }

            // 右侧目录细条（Layer 0 之上的兄弟节点，避免与顶/底液态玻璃栏重叠）
            if (!(loadingSession && msgs.isEmpty() && pendingLocalMsg == null) && !(msgs.isEmpty() && pendingLocalMsg == null && !waiting)) {
                val chatCanScroll by remember {
                    derivedStateOf {
                        listState.canScrollForward || listState.canScrollBackward
                    }
                }
                val chatBezelSettled by remember {
                    derivedStateOf {
                        pagerState.currentPage == 0 &&
                            !pagerState.isScrollInProgress &&
                            abs(pagerState.currentPageOffsetFraction) < 0.004f &&
                            drawer.targetValue != DrawerValue.Open &&
                            drawer.currentValue != DrawerValue.Open &&
                            !spaceOpen
                    }
                }
                Box(Modifier.fillMaxSize().padding(top = mainTopBarDp + chatTopBarDp, bottom = chatBottomBarDp)) {
                    TimelineRadarOverlay(
                        chapters = chatChapters,
                        currentChapterIndex = currentChatChapterIdx,
                        canScroll = chatListReady && chatCanScroll,
                        isScrolling = listState.isScrollInProgress,
                        bezelSettled = chatBezelSettled,
                        onHorizontalSwipeLeft = {
                            dismissKeyboard()
                            scope.launch { pagerState.animateScrollToPage(1) }
                        },
                        onJump = { chap ->
                            dismissKeyboard()
                            userScrolledAt = System.currentTimeMillis()
                            flashMsgId = chap.id
                            scope.launch {
                                listState.animateScrollToItem((headerOffset + chap.targetIndex).coerceAtLeast(0))
                            }
                        }
                    )
                }
            }

            // Layer 1：顶部智能体行（去圆框去分块，融入统一整洁柔幕，液态玻璃聚焦底部操作区）
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = mainTopBarDp)
                    .onSizeChanged { chatTopBarPx = it.height }
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0.00f to Brand.CanvasChat,
                                0.78f to Brand.CanvasChat.copy(alpha = 0.96f),
                                1.00f to Color.Transparent
                            )
                        )
                        .padding(start = 14.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        Modifier
                            .weight(1f, fill = false)
                            .height(32.dp)
                            .clip(CircleShape)
                            .clickable { dismissKeyboard(); showAgentSheet = true }
                            .padding(start = 2.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AgentAvatar(
                            agent = currentAgent,
                            fallbackName = currentAgent?.name ?: "M",
                            size = 22.dp,
                            badgeSurfaceColor = Brand.CanvasChat
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            agentName,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Ink,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Default.KeyboardArrowDown, null, tint = Brand.Subtle, modifier = Modifier.size(16.dp))
                    }
                    if (currentAgent != null) {
                        Spacer(Modifier.width(8.dp))
                        val curRt = runtimes.firstOrNull { it.id == currentAgent.runtimeId }
                        AgentSettingsIconButton(
                            agent = currentAgent,
                            runtime = curRt,
                            naked = true,
                            onClick = {
                                dismissKeyboard()
                                reopenAgentSheetAfterSettings = false
                                settingsAgentId = currentAgent.id
                            }
                        )
                    }
                }
                // 更新提示：一行 tips，按周期触发、会自动收起（与侧边栏下载图标并存）
                UpdateTip(
                    api = api,
                    prefs = prefs,
                    glassBackdrop = chatBackdrop,
                    glassScrollTick = chatGlassTick,
                    glassContentVersion = chatGlassVer,
                )
            }

            // ScrollEdgeEffect 柔和边界渐隐：导航栏区域纯画布封底 + 56dp 柔和渐隐缓冲层防文字重影与下缝切半字
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brand.CanvasChat)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            )
            val chatBottomFadeDp = (chatBottomBarDp + 26.dp).coerceAtLeast(88.dp)
            LiquidGlassScrollEdgeFade(
                color = Brand.CanvasChat,
                topEdge = false,
                height = chatBottomFadeDp,
                solidEdgeFraction = 0.42f,
                midAlpha = 0.78f,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .height(chatBottomFadeDp)
            )

            // Layer 2：底部悬浮液态玻璃区（透明露底，导航栏与软键盘 inset 合并，杜绝双边距与跳动）
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            ) {
                // 居中液态玻璃「回到底部」圆钮（位于 bottomBarHeightPx 测量之外，显隐时不抖动列表边距）
                androidx.compose.animation.AnimatedVisibility(
                    visible = showBackToBottom,
                    enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 480f)) { it / 2 },
                    exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp)
                ) {
                    Row(
                        Modifier
                            .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 480f))
                            .height(36.dp)
                            .shadow(
                                elevation = if (hasNewBelow) 5.dp else 4.dp,
                                shape = RoundedCornerShape(18.dp),
                                clip = false,
                                ambientColor = Color(0x141B2550),
                                spotColor = Color(0x1E1B2550)
                            )
                            .liquidGlassSurface(
                                backdrop = chatBackdrop,
                                shape = RoundedCornerShape(18.dp),
                                cornerRadiusDp = 18.dp,
                                style = LiquidGlassStyle.ORB,
                                scrollTick = chatGlassTick,
                                contentVersion = chatGlassVer,
                                tone = if (hasNewBelow) LiquidGlassTone.NAVY_ACCENT else LiquidGlassTone.LIGHT
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                botView.tickHaptic()
                                hasNewBelow = false
                                scope.launch { scrollToBottom(animate = true) }
                            }
                            .padding(horizontal = if (hasNewBelow) 13.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            "回到底部",
                            tint = if (hasNewBelow) Color.White else Brand.Ink,
                            modifier = Modifier.size(if (hasNewBelow) 16.dp else 20.dp)
                        )
                        if (hasNewBelow) {
                            Text("有新消息", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                Column(
                    Modifier.fillMaxWidth()
                ) {
                if (status.isNotEmpty()) {
                    Text(
                        status,
                        color = if (status.startsWith("离线")) Brand.Muted else Brand.Danger,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                    )
                }

                // Codex 风格排队栏：紧贴输入框上方，展示排队中的消息，支持点击展开、一键「引导」或移除
                val serverQueuedTasks = pendingTask?.queuedTasks.orEmpty()
                val queuedTasks = remember(serverQueuedTasks, pendingLocalQueued) {
                    val localText = pendingLocalQueued
                    if (localText != null && serverQueuedTasks.none { it.content.trim() == localText.trim() }) {
                        serverQueuedTasks + QueuedTask(taskId = "local_queued", status = "queued", content = localText)
                    } else serverQueuedTasks
                }
                var busyQueueAction by remember { mutableStateOf<String?>(null) }
                val canSteerQueued = pendingTask?.status in setOf("running", "dispatched", "waiting_local_directory")
                val msgsById = remember(msgs) { msgs.associateBy { it.id } }

                AnimatedVisibility(
                    visible = queuedTasks.isNotEmpty(),
                    modifier = Modifier.onSizeChanged { chatQueueBarPx = it.height }
                ) {
                    ChatQueueBar(
                        tasks = queuedTasks,
                        msgsById = msgsById,
                        canSteer = canSteerQueued,
                        busyKey = busyQueueAction,
                        glassBackdrop = chatBackdrop,
                        glassScrollTick = chatGlassTick,
                        glassContentVersion = chatGlassVer,
                        onSteer = { qTaskId ->
                            if (qTaskId == "local_queued" || busyQueueAction != null || sessionId.isEmpty()) return@ChatQueueBar
                            busyQueueAction = "steer:$qTaskId"
                            status = ""
                            scope.launch {
                                try {
                                    io { api.steerQueuedTask(sessionId, qTaskId) }
                                        .onSuccess {
                                            liveTaskMsgs = emptyList()
                                            liveTaskId = ""
                                            io { api.messages(sessionId) to api.pendingTask(sessionId) }.onSuccess { (m, p) ->
                                                val mergedM = mergeChatMessages(msgs, m)
                                                msgs = mergedM
                                                val activeP = if (isPendingAlreadyPersisted(p, mergedM)) null else p
                                                pendingTask = activeP
                                                pendingTaskId = activeP?.taskId
                                                AppState.setSessionTask(sessionId, activeP?.taskId)
                                                waiting = activeP != null
                                                chatSyncWake.trySend(Unit)
                                            }
                                        }
                                        .onFailure { e -> status = e.message ?: "引导失败" }
                                } finally {
                                    busyQueueAction = null
                                }
                            }
                        },
                        onRemove = { qTaskId ->
                            if (qTaskId == "local_queued" || busyQueueAction != null || sessionId.isEmpty()) return@ChatQueueBar
                            busyQueueAction = "remove:$qTaskId"
                            status = ""
                            scope.launch {
                                try {
                                    io { api.removeQueuedTask(sessionId, qTaskId) }
                                        .onSuccess {
                                            io { api.messages(sessionId) to api.pendingTask(sessionId) }.onSuccess { (m, p) ->
                                                val mergedM = mergeChatMessages(msgs, m)
                                                msgs = mergedM
                                                val activeP = if (isPendingAlreadyPersisted(p, mergedM)) null else p
                                                pendingTask = activeP
                                                pendingTaskId = activeP?.taskId
                                                AppState.setSessionTask(sessionId, activeP?.taskId)
                                                waiting = activeP != null
                                                chatSyncWake.trySend(Unit)
                                            }
                                        }
                                        .onFailure { e -> status = e.message ?: "移除失败" }
                                } finally {
                                    busyQueueAction = null
                                }
                            }
                        }
                    )
                }

                // 老会话缓存过期轻提醒：长对话 + 静默超 45 分钟 + 空草稿时淡出，一键同智能体开新会话，输入即隐去
                val dismissedStaleSids = remember { mutableStateMapOf<String, Boolean>() }
                val staleHintInfo = remember(
                    sessionId,
                    msgs,
                    waiting,
                    loadingSession,
                    queuedTasks.size,
                    input,
                    images.size,
                    dismissedStaleSids[sessionId],
                ) {
                    if (sessionId.isEmpty() || waiting || loadingSession || queuedTasks.isNotEmpty() ||
                        input.isNotBlank() || images.isNotEmpty() || dismissedStaleSids[sessionId] == true
                    ) {
                        null
                    } else {
                        val turns = msgs.count { it.role == "user" }
                        val lastTs = msgs.lastOrNull()?.createdAt?.let { parseEpochMs(it) }
                        if ((turns < 16 && msgs.size < 30) || lastTs == null) {
                            null
                        } else {
                            val idleMin = (System.currentTimeMillis() - lastTs) / 60_000L
                            if (idleMin < 45L) null
                            else {
                                val idleLabel = when {
                                    idleMin < 60L -> "${idleMin} 分钟"
                                    idleMin < 120L -> "超 1 小时"
                                    idleMin < 1440L -> "${idleMin / 60L} 小时"
                                    else -> "${idleMin / 1440L} 天"
                                }
                                turns to idleLabel
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = staleHintInfo != null,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(140)),
                ) {
                    val info = staleHintInfo ?: return@AnimatedVisibility
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .background(Color(0xFFF5F7FB), RoundedCornerShape(12.dp))
                            .border(0.75.dp, Brand.Border, RoundedCornerShape(12.dp))
                            .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "已聊 ${info.first} 轮且间隔 ${info.second}，缓存可能已过期",
                            fontSize = 11.5.sp,
                            color = Brand.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "新开",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .clickable {
                                    dismissedStaleSids[sessionId] = true
                                    resetCurrentSessionToNewChat(preserveDraft = false)
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭提醒",
                            tint = Brand.Subtle,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable { dismissedStaleSids[sessionId] = true }
                                .padding(4.dp),
                        )
                    }
                }

                // 底部输入胶囊 + 专属微条统一热区：
                // 1) claimHorizontalGestures 彻底禁止外层分页（聊天/工作）与左侧抽屉抢占底栏区域的斜向上拇指弧线；
                // 2) 仅在软键盘收起且非多行长草稿编辑态时，明确向上滑 ≥14dp 即跟手升起 72% 浮层（不影响轻点打字与按钮）。
                val canChatCurrentAgent = currentAgent?.canInvoke == true
                val hasDraft = input.isNotBlank() || images.isNotEmpty()
                val showStopBtn = waiting && !hasDraft && !sending
                val canSend = !sending && agentId.isNotEmpty() && canChatCurrentAgent && hasDraft
                val agentPermissionDenied = agentId.isNotEmpty() && currentAgent != null && !canChatCurrentAgent

                // 聊天页 @提及候选：智能体（其他智能体优先，当前会话智能体置底标「当前」）、人员（排除自己）、小队
                val agentsVer = AppState.agentsVersion.intValue
                val squadsVer = AppState.squadsVersion.intValue
                val membersVer = AppState.membersVersion.intValue
                val myUserId = remember(me?.email) { prefs.getString("user_id", "").orEmpty() }
                val recentAgentOrder = remember(sessions.size) { sessions.map { it.agentId }.distinct() }
                val chatMentionAgents = remember(agents, agentId, agentsVer, membersVer, recentAgentOrder) {
                    agents.filter { it.canInvoke }
                        .sortedWith(
                            compareByDescending<Agent> { it.isOwner }
                                .thenBy { it.id == agentId }
                                .thenBy { val idx = recentAgentOrder.indexOf(it.id); if (idx >= 0) idx else Int.MAX_VALUE }
                                .thenBy { it.name.lowercase() }
                        )
                        .map { a ->
                            val isOff = !a.runtimeBound || a.status.equals("offline", ignoreCase = true)
                            val ownerName = if (!a.isOwner) AppState.members[a.ownerId]?.name?.trim().orEmpty() else ""
                            MentionTarget(
                                type = "agent",
                                id = a.id,
                                name = a.name,
                                avatarUrl = a.avatarUrl,
                                offline = isOff,
                                subLabel = agentModelSummary(a),
                                isCurrent = a.id == agentId,
                                isMine = a.isOwner,
                                ownerLabel = ownerName,
                            )
                        }
                }
                val chatMentionSquads = remember(squadsVer, agentsVer) {
                    AppState.invocableSquads().map { s ->
                        MentionTarget("squad", s.id, s.name, s.avatarUrl)
                    }
                }
                val chatMentionMembers = remember(membersVer, myUserId) {
                    AppState.members.values
                        .filter { it.userId.isNotEmpty() && it.userId != myUserId }
                        .sortedWith { a, b -> AppState.compareDisplayNames(a.name, b.name) }
                        .map { m -> MentionTarget("member", m.userId, m.name, m.avatarUrl) }
                }
                val allKnownChatTargets = remember(agents, agentsVer, squadsVer, membersVer) {
                    val map = LinkedHashMap<String, MentionTarget>()
                    agents.forEach { a ->
                        val isOff = !a.runtimeBound || a.status.equals("offline", ignoreCase = true)
                        map["agent:${a.id}"] = MentionTarget("agent", a.id, a.name, a.avatarUrl, offline = isOff)
                    }
                    AppState.allSquads().forEach { s ->
                        map.putIfAbsent("squad:${s.id}", MentionTarget("squad", s.id, s.name, s.avatarUrl))
                    }
                    AppState.members.values.forEach { m ->
                        map.putIfAbsent("member:${m.userId}", MentionTarget("member", m.userId, m.name, m.avatarUrl))
                    }
                    map.values.toList()
                }
                val knownChatTargetNames = remember(allKnownChatTargets, chatPickedMentions) {
                    (chatPickedMentions.keys + allKnownChatTargets.map { it.name })
                        .distinct()
                        .sortedByDescending { it.length }
                }
                val chatFieldValue = if (inputTfv.text == input) inputTfv else TextFieldValue(input, TextRange(input.length))
                val chatCursorPos = chatFieldValue.selection.start.coerceIn(0, chatFieldValue.text.length)
                val rawChatAtQuery = remember(chatFieldValue.text, chatCursorPos, knownChatTargetNames) {
                    trailingAtQuery(chatFieldValue.text.substring(0, chatCursorPos), knownChatTargetNames)
                }
                val chatAtQuery = if (dismissedChatAtInput == input) null else rawChatAtQuery
                val chatMentionPanelOpen = !agentPermissionDenied && (showChatMentionPicker || chatAtQuery != null)
                val chatMentionVisual = remember(knownChatTargetNames) {
                    MentionHighlightTransformation(knownChatTargetNames)
                }

                fun insertChatMention(target: MentionTarget) {
                    val curText = chatFieldValue.text
                    val start = chatFieldValue.selection.start.coerceIn(0, curText.length)
                    val end = chatFieldValue.selection.end.coerceIn(start, curText.length)
                    val before = curText.substring(0, start)
                    val after = curText.substring(end)
                    val q = trailingAtQuery(before, knownChatTargetNames)
                    val inserted = "@${target.name} "
                    val (newBefore, newText) = if (q != null) {
                        val cut = before.lastIndexOf('@').coerceAtLeast(0)
                        val prefix = before.substring(0, cut) + inserted
                        prefix to (prefix + after)
                    } else {
                        val sep = if (before.isNotEmpty() && !before.endsWith(" ") && !before.endsWith("\n")) " " else ""
                        val prefix = before + sep + inserted
                        prefix to (prefix + after)
                    }
                    input = newText
                    inputTfv = TextFieldValue(newText, TextRange(newBefore.length))
                    chatPickedMentions = chatPickedMentions + (target.name to target)
                    showChatMentionPicker = false
                    dismissedChatAtInput = null
                    focusAndShowKeyboard()
                }

                LaunchedEffect(chatMentionPanelOpen) {
                    if (chatMentionPanelOpen) {
                        io { api.members() }.onSuccess { m ->
                            if (m.isNotEmpty()) io { LocalStore.saveMembers(scopeKey, m) }
                        }
                    }
                }

                // 聊天页 @ 提及面板（与工作页共用统一轻分组紧凑列表）
                AnimatedVisibility(visible = chatMentionPanelOpen) {
                    UnifiedMentionPickerPanel(
                        query = chatAtQuery.orEmpty(),
                        agents = chatMentionAgents,
                        squads = chatMentionSquads,
                        members = chatMentionMembers,
                        includeAll = false,
                        glassBackdrop = chatBackdrop,
                        glassScrollTick = chatGlassTick,
                        glassContentVersion = chatGlassVer,
                        onPick = { insertChatMention(it) },
                        onClose = {
                            showChatMentionPicker = false
                            dismissedChatAtInput = input
                        }
                    )
                }

                val pullView = LocalView.current
                val latestImeVisible by rememberUpdatedState(imeVisible)
                val latestSessionsForPull by rememberUpdatedState(sessions)
                val latestInputForPull by rememberUpdatedState(input)
                val latestSpaceOpen by rememberUpdatedState(spaceOpen)
                val latestChatMentionOpen by rememberUpdatedState(chatMentionPanelOpen)

                Column(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { chatComposerDockPx = it.height }
                        .pointerInput(tab, openIssue) {
                            val capsuleLockY = 26.dp.toPx()
                            val handleLockY = 12.dp.toPx()
                            val pullRangePx = 180.dp.toPx()
                            val triggerPx = 44.dp.toPx()
                            val handleOnlyZonePx = 30.dp.toPx()

                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                if (latestImeVisible || latestChatMentionOpen || tab != "chat" || openIssue != null || drawer.isOpen || latestSpaceOpen || latestSessionsForPull.isEmpty()) {
                                    return@awaitEachGesture
                                }
                                // 聊天列表刚滚动停下的 200ms 内不响应，避免惯性扫底误触
                                if (listState.isScrollInProgress || SystemClock.uptimeMillis() - lastChatScrollEndMs < 200L) {
                                    return@awaitEachGesture
                                }
                                val onHandle = down.position.y >= size.height - handleOnlyZonePx
                                val curText = latestInputForPull
                                val multiLineDraft = curText.length >= 48 || curText.count { it == '\n' } >= 2
                                if (multiLineDraft && !onHandle) {
                                    return@awaitEachGesture
                                }
                                // 输入胶囊区采用更高阈值（26dp），严禁轻点或自然拇指微抖误拦截打字；底部微条保持 12dp 灵敏拉起
                                val lockY = if (onHandle) handleLockY else capsuleLockY

                                val tracker = VelocityTracker()
                                tracker.addPosition(down.uptimeMillis, down.position)
                                var totalDx = 0f
                                var totalDy = 0f
                                var locked = false
                                var guardHeld = false
                                var thresholdTicked = false

                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) {
                                            if (locked) {
                                                ch.consume()
                                                val vy = tracker.calculateVelocity().y
                                                spaceDragging = false
                                                if (totalDy <= -triggerPx || vy < -600f) {
                                                    pullView.tickHaptic(strong = true)
                                                    openSpaceDeck()
                                                } else {
                                                    closeSpaceDeck()
                                                }
                                            }
                                            break
                                        }
                                        val delta = ch.positionChange()
                                        if (delta != Offset.Zero) {
                                            tracker.addPosition(ch.uptimeMillis, ch.position)
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (!locked) {
                                                // 仅确认明显向上拖拽后才锁定横向保护与接管手势，轻点绝不触发 HorizontalPager/Drawer 重组
                                                val ratio = if (onHandle) 0.90f else 1.25f
                                                if (totalDy <= -lockY && abs(totalDy) >= abs(totalDx) * ratio) {
                                                    locked = true
                                                    spaceDragging = true
                                                    horizontalGuard.acquire()
                                                    guardHeld = true
                                                } else if (totalDy > 14.dp.toPx() || abs(totalDx) > 36.dp.toPx()) {
                                                    break
                                                }
                                            }
                                            if (locked) {
                                                ch.consume()
                                                val prog = ((-totalDy - lockY).coerceAtLeast(0f) / pullRangePx).coerceIn(0f, 0.90f)
                                                scope.launch { spaceProgress.snapTo(prog) }
                                                if (totalDy <= -triggerPx && !thresholdTicked) {
                                                    thresholdTicked = true
                                                    pullView.tickHaptic()
                                                } else if (totalDy > -triggerPx + 10.dp.toPx()) {
                                                    thresholdTicked = false
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    if (guardHeld) horizontalGuard.release()
                                    if (locked && spaceDragging) {
                                        spaceDragging = false
                                        if (!spaceOpen) closeSpaceDeck()
                                    }
                                }
                            }
                        }
                ) {
                UnifiedComposerCapsule(
                    value = chatFieldValue,
                    onValueChange = { next ->
                        inputTfv = next
                        input = next.text
                        if (dismissedChatAtInput != null && dismissedChatAtInput != next.text) {
                            dismissedChatAtInput = null
                        }
                    },
                    placeholder = "发消息…",
                    focusRequester = inputFocus,
                    onFocusAndShowKeyboard = { focusAndShowKeyboard() },
                    visualTransformation = chatMentionVisual,
                    enabled = !agentPermissionDenied,
                    disabledHint = "暂无权限与该智能体对话",
                    quoteLabel = quoteText,
                    onClearQuote = { quoteText = null },
                    images = images,
                    onRemoveImage = { uri -> images = images - uri },
                    onPlusClick = {
                        dismissKeyboard()
                        if (images.size >= 6) AppState.showToast("最多 6 张", MicroToastIcon.INFO) else showPhotoSheet = true
                    },
                    showAtButton = true,
                    atActive = chatMentionPanelOpen,
                    onAtClick = {
                        if (chatMentionPanelOpen) {
                            showChatMentionPicker = false
                            dismissedChatAtInput = input
                        } else {
                            dismissKeyboard()
                            dismissedChatAtInput = null
                            showChatMentionPicker = true
                        }
                    },
                    showStopInActionSlot = showStopBtn,
                    stopping = stopping,
                    onStopClick = { stopCurrentTask() },
                    canSend = canSend,
                    sending = sending,
                    onSendClick = {
                        val quoted = quoteText
                        val typed = input.trim()
                        val pickedSnap = chatPickedMentions
                        val resolvedTyped = resolveMentionsForProtocol(
                            rawText = typed,
                            picked = pickedSnap,
                            knownTargets = allKnownChatTargets,
                            allowAll = false
                        )
                        // 引用回复：以 Markdown 引用块带上被引用的原话，智能体和网页端都能看懂
                        val text = if (quoted != null && resolvedTyped.isNotEmpty()) {
                            quoted.trim().lines().joinToString("\n") { "> $it" } + "\n\n" + resolvedTyped
                        } else resolvedTyped
                        // 新会话首条标题清洗 mention:// 协议串，保持侧边栏标题干净可读
                        val sessionTitleHint = stripMentionProtocolForDisplay(typed).ifEmpty { "截图意见" }.take(24)
                        val imgs = images
                        val wasWaiting = waiting
                        val outgoingText = text.ifEmpty { "（见图片）" }
                        input = ""
                        inputTfv = TextFieldValue("")
                        images = emptyList()
                        quoteText = null
                        chatPickedMentions = emptyMap()
                        showChatMentionPicker = false
                        dismissedChatAtInput = null
                        sending = true
                        status = ""
                        lastLocalSendAtMs = System.currentTimeMillis()
                        lastLocalSendSid = sessionId
                        if (!wasWaiting) {
                            pendingLocalMsg = Msg(
                                id = "local_${System.currentTimeMillis()}",
                                role = "user",
                                content = outgoingText,
                                createdAt = "",
                                failed = false,
                                elapsedMs = null,
                                atts = emptyList()
                            )
                            waiting = true
                        } else {
                            pendingLocalQueued = outgoingText
                        }
                        val targetAgentId = agentId
                        val startSid = sessionId
                        // 滚动放独立协程，绝不因列表滚动被用户或实时同步打断（CancellationException）导致 sending 卡死转圈
                        scope.launch { runCatching { delay(25); scrollToBottom(animate = true) } }
                        scope.launch {
                            try {
                                val sendRes = io {
                                    var sid = startSid
                                    var created = sid.isEmpty()
                                    if (!created && AppState.sessionsSynced && !AppState.isSessionActiveLocally(sid, targetAgentId)) {
                                        if (api.isSessionActive(sid) == false) {
                                            AppState.markSessionArchivedLocally(prefs, sid, targetAgentId)
                                            sid = ""
                                            created = true
                                        }
                                    }
                                    if (created) sid = api.createSession(targetAgentId, sessionTitleHint)
                                    fun uploadAndSend(targetSid: String) {
                                        val ids = imgs.mapIndexed { i, u ->
                                            val name = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                                if (c.moveToFirst()) c.getString(0) else null
                                            } ?: "image_$i.jpg"
                                            val mime = ctx.contentResolver.getType(u) ?: "image/jpeg"
                                            api.upload(targetSid, name, mime, ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() })
                                        }
                                        api.send(targetSid, outgoingText, ids, steer = false)
                                    }
                                    try {
                                        uploadAndSend(sid)
                                    } catch (e: Throwable) {
                                        // 若发送瞬间原会话刚在其它端被归档（400/404），自动建新会话并重发
                                        if (!created && api.isArchivedOrInvalidSessionError(e) && api.isSessionActive(sid) == false) {
                                            AppState.markSessionArchivedLocally(prefs, sid, targetAgentId)
                                            sid = api.createSession(targetAgentId, sessionTitleHint)
                                            created = true
                                            uploadAndSend(sid)
                                        } else {
                                            throw e
                                        }
                                    }
                                    LocalStore.saveDraft(scopeKey, "chat:$sid", "")
                                    LocalStore.saveDraft(scopeKey, "chat:", "")
                                    sid to created
                                }
                                // 发送请求完成后立即释放按钮，允许进行中继续连续插入排队消息
                                sending = false
                                sendRes.onSuccess { (sid, created) ->
                                    AppState.markSessionReadLocally(sid)
                                    launch { io { api.markRead(sid) } }
                                    if (created) {
                                        launch { io { api.sessions() } }
                                    }
                                    // 若发送期间用户已切去别的智能体或会话，不抢回前台焦点
                                    if (agentId != targetAgentId || sessionId != startSid) return@onSuccess
                                    lastLocalSendAtMs = System.currentTimeMillis()
                                    lastLocalSendSid = sid
                                    waiting = true
                                    AppState.rememberAgentSession(prefs, targetAgentId, sid)
                                    if (sid != sessionId) {
                                        pendingLocalMsg = null
                                        pendingLocalQueued = null
                                        if (created) {
                                            msgs = emptyList()
                                            hasMoreOlder = false
                                            nextOlderCreatedAt = null
                                            nextOlderId = null
                                            pendingTask = null
                                            pendingTaskId = null
                                            liveTaskMsgs = emptyList()
                                            liveTaskId = ""
                                        }
                                        sessionId = sid
                                    } else {
                                        coroutineScope {
                                            val mDef = async(Dispatchers.IO) { runCatching { api.messages(sid) } }
                                            val pDef = async(Dispatchers.IO) { runCatching { api.pendingTask(sid) } }
                                            val m = mDef.await().getOrNull()
                                            val p = pDef.await().getOrNull()
                                            if (m != null && sessionId == sid) {
                                                pendingLocalMsg = null
                                                pendingLocalQueued = null
                                                val mergedM = mergeChatMessages(msgs, m)
                                                msgs = mergedM
                                                val sessUpd = sessions.firstOrNull { it.id == sid }?.updatedAt.orEmpty()
                                                val tailIso = mergedM.lastOrNull { !it.isWakeupRow }?.createdAt.orEmpty()
                                                AppState.putHotMessages(scopeKey, sid, mergedM, if (tailIso > sessUpd) tailIso else sessUpd)
                                                launch(Dispatchers.IO) { LocalStore.upsertChatMessages(scopeKey, sid, m) }
                                                val activeP = if (isPendingAlreadyPersisted(p, mergedM)) null else p
                                                pendingTask = activeP
                                                pendingTaskId = activeP?.taskId
                                                AppState.setSessionTask(sid, activeP?.taskId)
                                                val inGrace = lastLocalSendSid == sid && (System.currentTimeMillis() - lastLocalSendAtMs) < 6_000L
                                                waiting = activeP != null || (inGrace && mergedM.lastOrNull()?.role == "user" && !stopping)
                                            }
                                        }
                                        // 立即唤醒主同步循环，切入 1.4s 快轮询，绝不困在发消息前的 25s 空闲休眠里
                                        chatSyncWake.trySend(Unit)
                                        launch { runCatching { delay(45); scrollToBottom(animate = true) } }
                                    }
                                }.onFailure { e ->
                                    if (agentId != targetAgentId || sessionId != startSid) {
                                        fail(e)
                                        return@onFailure
                                    }
                                    pendingLocalMsg = null
                                    pendingLocalQueued = null
                                    if (!wasWaiting) waiting = false
                                    if (input.isEmpty()) input = typed
                                    if (chatPickedMentions.isEmpty()) chatPickedMentions = pickedSnap
                                    if (quoteText == null) quoteText = quoted
                                    if (images.isEmpty()) images = imgs
                                    fail(e)
                                }
                            } finally {
                                sending = false
                            }
                        }
                    },
                    bottomPadding = if (!imeVisible && sessions.isNotEmpty()) 2.dp else 8.dp,
                    glassBackdrop = chatBackdrop,
                    glassScrollTick = chatGlassTick,
                    glassContentVersion = chatGlassVer
                )
                if (!imeVisible && sessions.isNotEmpty()) {
                    ComposerPullHandle(dragging = spaceDragging) {
                        pullView.tickHaptic()
                        openSpaceDeck()
                    }
                }
                }
                }
            }
            }
            }
            }

            // 主顶栏：彻底去圆框回归裸图标与纯净柔幕，与次行无缝融为整体
            run {
                val activeEdgeColor = if (pagerState.currentPage == 1) Color.White else Brand.CanvasChat
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(activeEdgeColor)
                        .onSizeChanged { mainTopBarPx = it.height }
                        .statusBarsPadding()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { dismissKeyboard() }
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                ) {
                        Box(Modifier.align(Alignment.CenterStart)) {
                            IconButton(onClick = { dismissKeyboard(); scope.launch { drawer.open() } }) {
                                AppIcons.MenuLines(Brand.Ink, 21.dp)
                            }
                            if (unreadSessions > 0) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 11.dp, end = 10.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Brand.Navy)
                                )
                            }
                        }

                        Box(Modifier.align(Alignment.Center)) {
                            val topView = LocalView.current
                            val pagerProgress = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
                            SpringDualPill(
                                progress = pagerProgress,
                                cornerRadius = 19.dp,
                                pad = 3.dp,
                                left = {
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                dismissKeyboard()
                                                if (tab != "chat") {
                                                    topView.tickHaptic()
                                                    tab = "chat"
                                                }
                                            }
                                            .padding(horizontal = 18.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "聊天",
                                            maxLines = 1,
                                            softWrap = false,
                                            fontSize = 14.sp,
                                            fontWeight = if (tab == "chat") FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (tab == "chat") Brand.Ink else Brand.Muted
                                        )
                                        if (tab != "chat" && unreadSessions > 0) {
                                            Spacer(Modifier.width(4.dp))
                                            Box(Modifier.size(6.dp).background(Brand.Navy, CircleShape))
                                        }
                                    }
                                },
                                right = {
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                dismissKeyboard()
                                                if (tab == "work") workRefreshKey++
                                                else {
                                                    topView.tickHaptic()
                                                    tab = "work"
                                                }
                                            }
                                            .padding(horizontal = 18.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "工作",
                                            maxLines = 1,
                                            softWrap = false,
                                            fontSize = 14.sp,
                                            fontWeight = if (tab == "work") FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (tab == "work") Brand.Ink else Brand.Muted
                                        )
                                        val wu = AppState.workUnread.intValue
                                        if (wu > 0) {
                                            Spacer(Modifier.width(5.dp))
                                            CountBadge(wu, bg = Brand.Navy)
                                        }
                                    }
                                }
                            )
                        }

                        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                            if (tab == "work") {
                                if (AppState.workUnread.intValue > 0 || WorkCache.rawUnreadCount.intValue > 0) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            io { api.markAllInboxRead() }.onSuccess {
                                                val next = WorkCache.items.map { it.copy(read = true) }
                                                WorkCache.setInbox(scopeKey, next)
                                                AppState.workUnread.intValue = 0
                                                workRefreshKey++
                                                AppState.showToast("已全部标为已读")
                                            }
                                        }
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Text("全部已读", fontSize = 12.5.sp, color = Brand.Navy, maxLines = 1, softWrap = false)
                                    }
                                }
                            } else {
                                IconButton(onClick = { newChat() }) {
                                    AppIcons.NewChat(Brand.Ink, 20.dp)
                                }
                            }
                        }
                }
            }
            }

            // 方案 1 底部生长 75% 浮层（zIndex 在原聊天之上，升起时原聊天微微缩小退在上方 25%）
            if (spaceOpen || sp > 0.005f) {
                Box(Modifier.fillMaxSize().zIndex(2f)) {
                    val effectiveRunningTasks = if ((waiting || sending) && sessionId.isNotEmpty() && !AppState.runningTasks.containsKey(sessionId)) {
                        AppState.runningTasks + (sessionId to (pendingTaskId ?: "live"))
                    } else {
                        AppState.runningTasks
                    }
                    SpatialSessionDeckOverlay(
                        api = api,
                        sessions = sessions,
                        agents = agents,
                        currentSessionId = sessionId,
                        scopeKey = scopeKey,
                        spaceProgress = sp,
                        isInteractive = spaceOpen && !drawer.isOpen,
                        mutedSessions = mutedSessions,
                        runningTasks = effectiveRunningTasks,
                        onSelectSession = { s -> openSessionById(s.id, s.agentId) },
                        onDismiss = { closeSpaceDeck() },
                        onOpenClassicDrawer = { scope.launch { drawer.open() } },
                        onMarkReadOnly = { s ->
                            AppState.markSessionReadLocally(s.id)
                            scope.launch { io { api.markRead(s.id) } }
                            AppState.showToast("已标为已读")
                        },
                        onPrefetchSession = { s ->
                            io { api.messagesPage(s.id, limit = 30) }.getOrNull()?.let { page ->
                                if (page.messages.isNotEmpty()) {
                                    AppState.putHotMessages(scopeKey, s.id, page.messages, s.updatedAt)
                                    io { LocalStore.upsertChatMessages(scopeKey, s.id, page.messages) }
                                } else if (s.updatedAt.isNotEmpty()) {
                                    AppState.markSessionPrefetched(scopeKey, s.id, s.updatedAt)
                                }
                                page.messages
                            }
                        }
                    )
                }
            }
        }
    }
    }

    if (decisionDeckOpen && decisionDeckSnapshot.isNotEmpty()) {
        DecisionDeckSheet(
            api = api,
            items = decisionDeckSnapshot,
            onOpenSession = { sid, aid ->
                decisionDeckOpen = false
                openSessionById(sid, aid)
            },
            onSent = { sid ->
                pendingDecisions = pendingDecisions.filterNot { it.sessionId == sid }
            },
            onDismiss = {
                decisionDeckOpen = false
            },
        )
    }

    menuSession?.let { s ->
        val isMuted = s.id in mutedSessions
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var renaming by remember(s.id) { mutableStateOf(false) }
        var renameSaving by remember(s.id) { mutableStateOf(false) }
        var renameValue by remember(s.id) { mutableStateOf(TextFieldValue("")) }
        val renameFocus = remember(s.id) { FocusRequester() }
        LiquidGlassModalSheet(
            onDismissRequest = { if (!renameSaving) menuSession = null },
            sheetState = sheetState,
            style = LiquidGlassSheetStyle.FLOATING_ISLAND,
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) {
                Text(
                    if (renaming) "重命名会话" else stripMentionProtocolForDisplay(s.title).ifEmpty { "新对话" },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                if (renaming) {
                    val trimmed = renameValue.text.trim()
                    val canSave = trimmed.isNotEmpty() && trimmed != s.title && !renameSaving
                    val doSave: () -> Unit = save@{
                        if (!canSave) return@save
                        renameSaving = true
                        val target = s
                        scope.launch {
                            io { api.renameSession(target.id, trimmed) }
                                .onSuccess {
                                    val next = AppState.renameSessionLocally(target.id, trimmed)
                                    io { LocalStore.saveSessions(scopeKey, next) }
                                    renameSaving = false
                                    menuSession = null
                                    AppState.showToast("已重命名")
                                }
                                .onFailure { e ->
                                    renameSaving = false
                                    if (e is AuthExpired) onAuthExpired()
                                    else /* 操作卡仍开着，用系统提示避免被遮罩压暗 */ Toast.makeText(ctx, "重命名失败：${e.message?.take(40) ?: "请重试"}", Toast.LENGTH_SHORT).show()
                                }
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.4.dp, Brand.Ink, RoundedCornerShape(12.dp))
                            .padding(start = 14.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = renameValue,
                            onValueChange = { v ->
                                if (v.text.codePointCount(0, v.text.length) <= 200) renameValue = v
                            },
                            singleLine = true,
                            enabled = !renameSaving,
                            textStyle = TextStyle(fontSize = 15.5.sp, color = Brand.Ink),
                            cursorBrush = SolidColor(Brand.Ink),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { doSave() }),
                            modifier = Modifier.weight(1f).focusRequester(renameFocus)
                        )
                        if (renameValue.text.isNotEmpty() && !renameSaving) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .pressOutset(4.dp, 4.dp, CircleShape) { renameValue = TextFieldValue("") }
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFC9CCD3)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Close, "清空", tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                    val renameLen = renameValue.text.codePointCount(0, renameValue.text.length)
                    if (renameLen >= 180) {
                        Text(
                            "$renameLen / 200",
                            fontSize = 11.sp,
                            color = Brand.Subtle,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brand.Surface)
                                .clickable(enabled = !renameSaving) { renaming = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("取消", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Brand.InkSoft)
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (canSave || renameSaving) Brand.Navy else Brand.PrimaryActionDisabled)
                                .clickable(enabled = canSave) { doSave() },
                            contentAlignment = Alignment.Center
                        ) {
                            if (renameSaving) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text("保存", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                        }
                    }
                    LaunchedEffect(Unit) {
                        delay(120)
                        runCatching { renameFocus.requestFocus() }
                    }
                } else {
                ActionRow("重命名", onClick = {
                    val cur = s.title
                    renameValue = TextFieldValue(cur, selection = TextRange(0, cur.length))
                    renaming = true
                }) { AppIcons.Pencil(it, ROW_ICON) }
                Spacer(Modifier.height(8.dp))
                ActionRow(if (isMuted) "取消免打扰" else "消息免打扰", onClick = {
                    val nowMuted = AppState.toggleSessionMuted(prefs, s.id)
                    AppState.showToast(
                        if (nowMuted) "已开启免打扰" else "已取消免打扰",
                        if (nowMuted) MicroToastIcon.MUTE else MicroToastIcon.UNMUTE
                    )
                    menuSession = null
                }) { if (isMuted) AppIcons.Bell(it, ROW_ICON) else AppIcons.BellOff(it, ROW_ICON) }
                Spacer(Modifier.height(8.dp))
                ActionRow("归档", danger = true, onClick = {
                            val target = s
                            menuSession = null
                            val remaining = AppState.markSessionArchivedLocally(prefs, target.id, target.agentId)
                            if (target.id == sessionId) {
                                if (pendingTaskId != null || waiting) AppState.workingStatus.value = null
                                sessionId = ""
                                msgs = emptyList()
                                images = emptyList()
                                input = LocalStore.loadDraft(scopeKey, "chat:")
                                hasMoreOlder = false
                                loadingOlder = false
                                nextOlderCreatedAt = null
                                nextOlderId = null
                                pendingLocalMsg = null
                                pendingLocalQueued = null
                                loadingSession = false
                                sessionCurtain = false
                                pendingTaskId = null
                                pendingTask = null
                                liveTaskMsgs = emptyList()
                                liveTaskId = ""
                                waiting = false
                                hasNewBelow = false
                                status = ""
                            }
                            scope.launch {
                                io { LocalStore.saveSessions(scopeKey, remaining) }
                                io { api.archiveSession(target.id, true) }
                                    .onSuccess {
                                        AppState.showToast("已归档", MicroToastIcon.ARCHIVE)
                                    }
                                    .onFailure { e ->
                                        AppState.clearSessionArchiveGuard(target.id)
                                        io {
                                            val fresh = api.sessions()
                                            LocalStore.saveSessions(scopeKey, fresh)
                                        }
                                        if (e is AuthExpired) onAuthExpired()
                                        else /* 操作卡仍开着，用系统提示避免被遮罩压暗 */ Toast.makeText(ctx, "归档失败：${e.message?.take(40) ?: "请重试"}", Toast.LENGTH_SHORT).show()
                                    }
                            }
                }) { AppIcons.ArchiveBox(it, ROW_ICON) }
                }
            }
        }
    }

    msgMenu?.let { mm ->
        val menuText = stripMentionProtocolForDisplay(
            mm.content.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
        ).trim().let { if (it == "（见图片）") "" else it }
        val menuState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        LiquidGlassModalSheet(
            onDismissRequest = { msgMenu = null },
            sheetState = menuState,
            style = LiquidGlassSheetStyle.FLOATING_ISLAND,
        ) {
            ActionSheetBody(title = menuText.replace('\n', ' ').ifEmpty { "图片消息" }, heading = "消息操作", onClose = { msgMenu = null }) {
                if (menuText.isNotEmpty()) {
                    ActionRow("复制", onClick = {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("msg", menuText))
                        msgMenu = null
                        AppState.showToast("已复制")
                    }) { AppIcons.CopyDoc(it, ROW_ICON) }
                    ActionRow("重新编辑", onClick = {
                        val knownTargets = buildList {
                            agents.forEach { add(MentionTarget("agent", it.id, it.name, it.avatarUrl)) }
                            AppState.allSquads().forEach { add(MentionTarget("squad", it.id, it.name, it.avatarUrl)) }
                            AppState.members.values.forEach { add(MentionTarget("member", it.userId, it.name, it.avatarUrl)) }
                        }
                        chatPickedMentions = extractPickedMentionsFromProtocol(mm.content, knownTargets)
                        input = menuText
                        inputTfv = TextFieldValue(menuText, TextRange(menuText.length))
                        msgMenu = null
                        scope.launch { delay(250); focusAndShowKeyboard() }
                    }) { AppIcons.Pencil(it, ROW_ICON) }
                    ActionRow("引用回复", onClick = {
                        quoteText = menuText
                        msgMenu = null
                        scope.launch { delay(250); focusAndShowKeyboard() }
                    }) { AppIcons.ReplyArrow(it, ROW_ICON) }
                }
                ActionRow("分享", onClick = {
                    msgMenu = null
                    shareCollabReq = true to mm
                }) { AppIcons.ShareOut(it, ROW_ICON) }
            }
        }
    }

    if (showPhotoSheet) {
        PhotoQuickSheet(
            maxCount = (6 - images.size).coerceAtLeast(0),
            onDone = { picked ->
                if (picked.isNotEmpty()) images = (images + picked).distinct().take(6)
                showPhotoSheet = false
            },
            onCamera = { launchCamera() },
            onAlbum = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        )
    }

    shareCollabReq?.let { (singleOnly, focusMsg) ->
        val curTitle = sessions.firstOrNull { it.id == sessionId }?.title.orEmpty()
        ShareCollabSheet(
            api = api,
            prefs = prefs,
            defaultTitle = curTitle.ifEmpty {
                val seedContent = if (focusMsg != null) {
                    if (focusMsg.role != "user" && !focusMsg.failed) {
                        cleanAssistantReplyText(
                            focusMsg.content,
                            focusMsg.taskId?.let { AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it) }
                        )
                    } else focusMsg.content
                } else {
                    msgs.firstOrNull { it.role == "user" }?.content ?: "共创讨论"
                }
                seedContent.replace(Regex("[#*`>\\n]"), " ").trim().take(28).ifEmpty { "共创讨论" }
            },
            agentName = agentName,
            allMsgs = msgs,
            focusMsg = focusMsg,
            initialSingleOnly = singleOnly,
            onDismiss = { shareCollabReq = null },
            sessionId = sessionId,
            onShared = { sh ->
                val sid = sessionId
                val next = (chatShares.filterNot { it.issueId == sh.issueId } + sh).sortedBy { it.createdAt }
                chatShares = next
                scope.launch { io { LocalStore.saveChatShares(sid, next) } }
                workRefreshKey++
            },
            onOpenCreatedIssue = { iss ->
                shareCollabReq = null
                tab = "work"
                issueStack = listOf(Triple(iss.id, iss.title, iss.identifier))
                workRefreshKey++
            }
        )
    }

    openIssue?.let { (id, t, ident) ->
        IssueScreen(
            api = api,
            issueId = id,
            titleHint = t,
            identifierHint = ident,
            onBack = {
                issueStack = issueStack.dropLast(1)
                if (issueStack.isEmpty()) workRefreshKey++
            },
            onOpenChild = { cid, ctitle, cident ->
                if (cid.isNotEmpty() && cid != id) {
                    issueStack = issueStack + Triple(cid, ctitle, cident)
                }
            },
            onSwitchIssue = { sid, stitle, sident ->
                if (sid.isNotEmpty() && sid != id) {
                    issueStack = listOf(Triple(sid, stitle, sident))
                }
            },
            onAuthExpired = onAuthExpired
        )
    }

    // 底部智能体选择器：默认展示「我的」，可切换「别人分享」，点击直接开启该智能体的新会话空白态，行尾直达基础设置
    if (showAgentSheet) {
        var agentQuery by remember { mutableStateOf("") }
        val invocableAgents = remember(agents) { agents.filter { it.canInvoke } }
        val mineCount = remember(invocableAgents) { invocableAgents.count { it.isOwner } }
        val sharedCount = remember(invocableAgents) { invocableAgents.count { !it.isOwner } }
        var ownerTab by remember { mutableStateOf(if (mineCount > 0 || sharedCount == 0) "mine" else "shared") }
        LaunchedEffect(mineCount, sharedCount) {
            if (ownerTab == "mine" && mineCount == 0 && sharedCount > 0) ownerTab = "shared"
            else if (ownerTab == "shared" && sharedCount == 0) ownerTab = "mine"
        }
        val recentOrder = remember(sessions.size) { sessions.map { it.agentId }.distinct() }
        val membersVer = AppState.membersVersion.intValue
        val isSearchingAgents = agentQuery.trim().isNotEmpty()
        val sortedAgents = remember(invocableAgents, agentId, recentOrder, agentQuery, ownerTab, membersVer) {
            val q = agentQuery.trim()
            invocableAgents
                .filter {
                    if (q.isNotEmpty()) {
                        val ownerName = AppState.members[it.ownerId]?.name.orEmpty()
                        it.name.contains(q, ignoreCase = true) ||
                            it.desc.contains(q, ignoreCase = true) ||
                            it.model.contains(q, ignoreCase = true) ||
                            ownerName.contains(q, ignoreCase = true)
                    } else {
                        if (ownerTab == "shared") !it.isOwner else it.isOwner
                    }
                }
                .sortedWith(
                    compareByDescending<Agent> { if (q.isNotEmpty()) it.isOwner else false }
                        .thenByDescending { it.id == agentId }
                        .thenBy { val idx = recentOrder.indexOf(it.id); if (idx >= 0) idx else Int.MAX_VALUE }
                        .thenBy { it.name.lowercase() }
                )
        }
        val pickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        LiquidGlassModalSheet(
            onDismissRequest = { showAgentSheet = false },
            sheetState = pickerSheetState,
            style = LiquidGlassSheetStyle.FLOATING_ISLAND,
            maxHeightFraction = 0.65f,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("选择智能体", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                    Text(
                        if (isSearchingAgents) "匹配 ${sortedAgents.size} 个" else "共 ${invocableAgents.size} 个可用",
                        style = BrandType.CaptionNum,
                        color = Brand.Muted
                    )
                }
                Spacer(Modifier.height(10.dp))

                if (sharedCount > 0) {
                    SpringSegmentedTrack(
                        items = listOf("mine" to "我的 ($mineCount)", "shared" to "别人分享 ($sharedCount)"),
                        selectedKey = ownerTab,
                        enabled = true,
                        onSelect = { ownerTab = it }
                    )
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcons.Search(Brand.Subtle, 15.dp)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (agentQuery.isEmpty()) {
                            Text(
                                if (sharedCount > 0) "搜索智能体或模型（自动搜全部）" else "搜索智能体或模型",
                                color = Brand.Subtle,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = agentQuery,
                            onValueChange = { agentQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Brand.Ink, fontSize = 14.sp),
                            cursorBrush = SolidColor(Brand.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (agentQuery.isNotEmpty()) {
                        Icon(Icons.Default.Close, "清空", tint = Brand.Subtle, modifier = Modifier.pressOutset(5.dp, 5.dp, CircleShape) { agentQuery = "" }.size(16.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (sortedAgents.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when {
                                isSearchingAgents -> "没有匹配的智能体"
                                ownerTab == "mine" && sharedCount > 0 -> "你还没有自有智能体，可切换到「别人分享」"
                                else -> "暂无可用智能体"
                            },
                            fontSize = 13.sp,
                            color = Brand.Subtle
                        )
                    }
                } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(sortedAgents, key = { it.id }) { a ->
                        val sel = a.id == agentId
                        val rt = runtimes.firstOrNull { it.id == a.runtimeId }
                        val rtDot = when {
                            !a.runtimeBound || a.runtimeId.isEmpty() -> Brand.Danger
                            rt == null -> Brand.Subtle
                            rt.isOnline -> Brand.Success
                            else -> Color(0xFFD97706)
                        }
                        val ownerName = if (!a.isOwner) AppState.members[a.ownerId]?.name?.trim().orEmpty() else ""
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (sel) Brand.LavenderSoft else Color.Transparent)
                                .clickable {
                                    showAgentSheet = false
                                    switchAgent(a.id)
                                }
                                .padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AgentAvatar(
                                agent = a,
                                fallbackName = a.name,
                                size = 38.dp,
                                badgeSurfaceColor = if (sel) Brand.LavenderSoft else Color.White
                            )
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        a.name,
                                        fontSize = 15.sp,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (sel) Brand.Navy else Brand.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (!a.isOwner) {
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            if (ownerName.isNotEmpty()) "$ownerName 共享" else "共享",
                                            fontSize = 10.sp,
                                            color = Brand.Muted,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (sel) Color.White else Brand.Surface)
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    } else if (isSearchingAgents && sharedCount > 0) {
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            "我的",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Brand.Navy,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (sel) Color.White else Brand.LavenderSoft)
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(rtDot))
                                    Spacer(Modifier.width(5.dp))
                                    val modelBrief = agentModelSummary(a)
                                    val descBrief = a.desc.trim()
                                    Text(
                                        if (descBrief.isNotEmpty()) "$modelBrief · $descBrief" else modelBrief,
                                        fontSize = 12.sp,
                                        color = Brand.Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (sel) {
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) Color.White else Brand.Surface)
                                    .border(0.6.dp, Brand.Border, RoundedCornerShape(10.dp))
                                    .clickable {
                                        reopenAgentSheetAfterSettings = true
                                        showAgentSheet = false
                                        settingsAgentId = a.id
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                AppIcons.Sliders(
                                    tint = if (a.isOwner) Brand.Muted else Brand.Subtle,
                                    size = 15.dp
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }

    settingsAgentId?.let { targetId ->
        val targetAgent = agents.firstOrNull { it.id == targetId } ?: AppState.agent(targetId)
        if (targetAgent != null) {
            AgentSettingsSheet(
                api = api,
                agent = targetAgent,
                runtimes = runtimes,
                onDismiss = {
                    settingsAgentId = null
                    if (reopenAgentSheetAfterSettings) {
                        reopenAgentSheetAfterSettings = false
                        showAgentSheet = true
                    }
                },
                onSaved = { updated ->
                    val nextList = agents.map { if (it.id == updated.id) updated else it }
                    agents = nextList
                    scope.launch { io { LocalStore.saveAgents(scopeKey, nextList) } }
                    settingsAgentId = null
                },
                onRuntimesRefreshed = { fresh -> runtimes = fresh },
                onAgentPatched = { patched ->
                    val nextList = agents.map { if (it.id == patched.id) patched else it }
                    agents = nextList
                    scope.launch { io { LocalStore.saveAgents(scopeKey, nextList) } }
                },
                onAuthExpired = onAuthExpired
            )
        } else {
            settingsAgentId = null
        }
    }
}

private fun summarizeQueuedAttachments(atts: List<Att>): String {
    if (atts.isEmpty()) return ""
    val imgCount = atts.count { it.isImage() }
    val vidCount = atts.count { it.isVideo() }
    val fileCount = atts.size - imgCount - vidCount
    return when {
        imgCount == atts.size -> if (imgCount == 1) "[图片]" else "[图片] $imgCount 张"
        vidCount == atts.size -> if (vidCount == 1) "[视频] ${atts[0].name.trim()}".trim() else "[视频] $vidCount 个"
        atts.size == 1 -> atts[0].name.trim().takeIf { it.isNotEmpty() }?.let { "[文件] $it" } ?: "[附件]"
        else -> {
            val parts = buildList {
                if (imgCount > 0) add("${imgCount}张图片")
                if (vidCount > 0) add("${vidCount}个视频")
                if (fileCount > 0) add("${fileCount}个文件")
            }
            if (parts.isNotEmpty()) "[${parts.joinToString("、")}]" else "[附件] ${atts.size} 项"
        }
    }
}

@Composable
private fun ChatQueueBar(
    tasks: List<QueuedTask>,
    msgsById: Map<String, Msg> = emptyMap(),
    canSteer: Boolean,
    busyKey: String?,
    glassBackdrop: LiquidGlassBackdropState? = null,
    glassScrollTick: (() -> Int)? = null,
    glassContentVersion: Int = 0,
    onSteer: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val barShape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 2.dp)
            .then(
                if (glassBackdrop != null) {
                    Modifier
                        .shadow(4.dp, barShape, clip = false, ambientColor = Color(0x141B2550), spotColor = Color(0x1C1B2550))
                        .liquidGlassSurface(
                            backdrop = glassBackdrop,
                            shape = barShape,
                            cornerRadiusDp = 16.dp,
                            style = LiquidGlassStyle.SHEET_BAR,
                            scrollTick = glassScrollTick,
                            contentVersion = glassContentVersion
                        )
                        .clip(barShape)
                } else {
                    Modifier
                        .clip(barShape)
                        .background(Brand.SurfaceAlt)
                        .border(0.7.dp, Brand.Border, barShape)
                }
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "待执行队列 (${tasks.size})",
            fontSize = 11.sp,
            color = Brand.Subtle,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 4.dp, top = 1.dp, bottom = 1.dp)
        )
        tasks.forEach { task ->
            val steerKey = "steer:${task.taskId}"
            val removeKey = "remove:${task.taskId}"
            val isBusy = busyKey != null
            var expanded by remember(task.taskId) { mutableStateOf(false) }
            val linkedMsg = task.messageId.takeIf { it.isNotEmpty() }?.let { msgsById[it] }
            val resolvedContent = task.content.trim().ifEmpty { linkedMsg?.content?.trim().orEmpty() }
            val linkedAtts = linkedMsg?.atts.orEmpty()
            val isWakeup = task.messageKind.equals("wakeup", ignoreCase = true) ||
                linkedMsg?.isWakeupRow == true ||
                (resolvedContent.isEmpty() && linkedAtts.isEmpty() && task.attachmentCount == 0 && task.taskId != "local_queued")
            val timeStr = timeLabel(task.createdAt.ifEmpty { linkedMsg?.createdAt.orEmpty() })
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .border(0.5.dp, Brand.Border, RoundedCornerShape(10.dp))
                    .then(if (!isWakeup && resolvedContent.isNotEmpty()) Modifier.clickable { expanded = !expanded } else Modifier)
                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(5.dp).background(if (isWakeup) Brand.Navy else Brand.Lavender, CircleShape))
                Spacer(Modifier.width(8.dp))
                if (isWakeup) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Brand.LavenderSoft)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "自动跟进",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Navy,
                                maxLines = 1
                            )
                        }
                        Text(
                            if (timeStr.isNotEmpty()) "后台唤醒 · $timeStr" else "后台唤醒待执行",
                            fontSize = 12.5.sp,
                            color = Brand.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    val issuePrefix = AppState.workspaceIssuePrefix.value
                    val attSummary = remember(linkedAtts, task.attachmentCount) {
                        summarizeQueuedAttachments(linkedAtts).ifEmpty {
                            if (task.attachmentCount > 0) "[附件] ${task.attachmentCount} 项" else "排队消息"
                        }
                    }
                    val queueDisplay = remember(resolvedContent, attSummary, issuePrefix) {
                        if (resolvedContent.isEmpty()) androidx.compose.ui.text.AnnotatedString(attSummary)
                        else buildMentionStyledText(resolvedContent, issuePrefix)
                    }
                    PillText(
                        queueDisplay,
                        fontSize = 13.sp,
                        color = Brand.InkSoft,
                        maxLines = if (expanded) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (!isWakeup) {
                    // 直接引导按钮（类似 Codex Steer）
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (canSteer && !isBusy) Brand.LavenderSoft else Brand.Surface)
                            .clickable(enabled = canSteer && !isBusy) { onSteer(task.taskId) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (busyKey == steerKey) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp, color = Brand.Navy)
                        } else {
                            Text(
                                "引导",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (canSteer && !isBusy) Brand.Navy else Brand.Subtle
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isBusy) { onRemove(task.taskId) },
                    contentAlignment = Alignment.Center
                ) {
                    if (busyKey == removeKey) {
                        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp, color = Brand.Muted)
                    } else {
                        Icon(Icons.Default.Close, "移除排队", tint = Brand.Subtle, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun PickedImageThumb(uri: Uri, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    var previewOpen by remember(uri) { mutableStateOf(false) }
    val displayName = remember(uri) {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull().orEmpty().ifEmpty { "图片预览" }
    }
    val thumb = remember(uri) {
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeStream(ins, null, opts)?.asImageBitmap()
            }
        }.getOrNull()
    }
    Box(Modifier.size(62.dp)) {
        if (thumb != null) {
            Image(
                thumb, displayName,
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .border(0.7.dp, Brand.Border, RoundedCornerShape(12.dp))
                    .clickable { previewOpen = true },
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brand.Surface)
                    .clickable { previewOpen = true }
            )
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(Color(0xCC0A0A0A))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, "移除", tint = Color.White, modifier = Modifier.size(11.dp))
        }
    }
    if (previewOpen) {
        LocalImagePreviewDialog(uri = uri, title = displayName, fallback = thumb, onDismiss = { previewOpen = false })
    }
}

@Composable
fun MessageRow(
    api: Api,
    m: Msg,
    isLatestAssistant: Boolean = true,
    modelName: String = "",
    onShare: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    smartDigest: Boolean = false,
    onFillInput: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    if (m.isWakeupRow) {
        val t = remember(m.createdAt) { timeLabel(m.createdAt) }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HorizontalDivider(Modifier.weight(1f), thickness = 0.6.dp, color = Brand.Border)
            Text(
                text = if (t.isNotEmpty()) "自动跟进 · $t" else "自动跟进",
                style = BrandType.CaptionNum,
                color = Brand.Muted,
                maxLines = 1
            )
            HorizontalDivider(Modifier.weight(1f), thickness = 0.6.dp, color = Brand.Border)
        }
        return
    }
    if (m.role == "user") {
        val bubbleView = LocalView.current
        val bubbleShape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                Modifier
                    .widthIn(max = 304.dp)
                    .shadow(
                        elevation = 4.5.dp,
                        shape = bubbleShape,
                        clip = false,
                        ambientColor = Brand.BubbleMeShadowAmbient,
                        spotColor = Brand.BubbleMeShadowSpot
                    )
                    .liquidGlassUserBubble(bubbleShape)
                    .clip(bubbleShape)
                    .then(
                        // 长按自己的消息：弹出 App 自己的操作菜单（复制 / 重新编辑 / 引用 / 分享），不再落到系统选字
                        if (onLongPress != null) Modifier.combinedClickable(
                            onClick = {},
                            onLongClick = { bubbleView.tickHaptic(strong = true); onLongPress() }
                        ) else Modifier
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                val text = m.content.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "").trim()
                val displayText = remember(text) { stripMentionProtocolForDisplay(text) }
                val issuePrefix = AppState.workspaceIssuePrefix.value
                val styledText = remember(text, issuePrefix) { buildMentionStyledText(text, issuePrefix) }
                if (displayText.isNotEmpty() && displayText != "（见图片）") {
                    val isLongUser = displayText.length > 420 || displayText.count { it == '\n' } > 12
                    var userExpanded by remember(m.id) { mutableStateOf(false) }
                    CollapsibleContentBox(
                        collapsible = isLongUser,
                        expanded = userExpanded,
                        onToggle = { userExpanded = !userExpanded },
                        fadeColor = Brand.BubbleMeFade,
                        collapsedMaxHeight = 220.dp
                    ) {
                        if (onLongPress != null) {
                            PillText(styledText, fontSize = 15.sp, lineHeight = 22.5.sp, color = Brand.BubbleMeInk)
                        } else {
                            SelectionContainer {
                                PillText(styledText, fontSize = 15.sp, lineHeight = 22.5.sp, color = Brand.BubbleMeInk)
                            }
                        }
                    }
                }
                val hasText = displayText.isNotEmpty() && displayText != "（见图片）"
                val userInlineApks = remember(text, m.atts) { extractInlineApkTargets(text, m.atts) }
                if (userInlineApks.isNotEmpty()) {
                    InlineApkTargetCards(userInlineApks, api, m.atts)
                }
                val userRefAtts = remember(m.id, m.content) {
                    Regex("/api/attachments/([0-9a-fA-F-]{36})/").findAll(m.content).map { it.groupValues[1] }.toSet()
                }
                val imgs = m.atts.filter { it.isImage() }
                if (imgs.isNotEmpty()) {
                    Box(Modifier.padding(top = if (hasText) 8.dp else 0.dp)) { MediaGallery(api, imgs.map { it.toMediaRef() }) }
                }
                m.atts.filterNot { it.isImage() || it.id in userRefAtts }.forEach { a ->
                    Box(Modifier.padding(top = 8.dp)) {
                        when {
                            a.isVideo() -> VideoCard(api, a.toMediaRef())
                            a.name.endsWith(".apk", true) -> ApkCard(api, a)
                            else -> FileAttachmentCard(api, a)
                        }
                    }
                }
            }
        }
    } else {
        var copied by remember(m.id) { mutableStateOf(false) }
        LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }

        Column(Modifier.fillMaxWidth()) {
            val cachedNodes = remember(m.taskId) { m.taskId?.let { LocalStore.loadThinking(it) } }
            val nodes = m.taskId?.let { AppState.thinkingNodes[it] } ?: cachedNodes.orEmpty()
            val cachedNarrations = remember(m.taskId) { m.taskId?.let { LocalStore.loadPreToolNarrations(it) } }
            val preToolNarrations = m.taskId?.let { AppState.preToolNarrations[it] } ?: cachedNarrations
            val displayContent = remember(m.id, m.content, m.failed, preToolNarrations) {
                if (!m.failed && m.content.isNotBlank()) {
                    cleanAssistantReplyText(m.content, preToolNarrations)
                } else {
                    m.content.trim()
                }
            }
            val cachedSpeed = remember(m.taskId) { m.taskId?.let { LocalStore.loadThinkingSpeed(it) } }
            val settledTokPerSec = (m.taskId?.let { AppState.thinkingSpeeds[it] } ?: cachedSpeed)?.takeIf { it > 0 }
            val cachedBreakdown = remember(m.taskId) { m.taskId?.let { LocalStore.loadThinkingBreakdown(it) } }
            val breakdown = m.taskId?.let { AppState.thinkingBreakdowns[it] } ?: cachedBreakdown
            val baselineThinkMs = remember(modelName, breakdown) {
                if (modelName.isNotBlank() && breakdown != null) LocalStore.medianThinkMsForModel(modelName) else null
            }
            if (nodes.isNotEmpty() || settledTokPerSec != null || breakdown != null) {
                SettledThinkingSummary(
                    nodes = nodes,
                    elapsedMs = m.elapsedMs,
                    tokPerSec = settledTokPerSec,
                    breakdown = breakdown,
                    baselineThinkMs = baselineThinkMs,
                )
            }
            if (m.failed) {
                Text("处理失败", color = Brand.Danger, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 4.dp))
            }
            // 正文里 !file / ![](附件) 引用到的附件就地渲染，其余附件按 图片组 → 视频 → 安装包/文件 追加在后面
            val referenced = remember(m.id, displayContent) {
                Regex("/api/attachments/([0-9a-fA-F-]{36})/").findAll(displayContent).map { it.groupValues[1] }.toSet()
            }
            val cleaned = remember(displayContent) {
                displayContent.replace(Regex("!(?:file)?\\[[^\\]]*]\\(/api/attachments/[^)]*\\)"), "").trim()
            }
            val digest = remember(m.id, displayContent, smartDigest, m.failed) {
                if (smartDigest && !m.failed && displayContent.isNotBlank()) {
                    buildReplyDigest(displayContent, alreadyCleaned = true)
                } else null
            }
            if (displayContent.isNotBlank() || m.atts.isEmpty()) {
                if (digest != null) {
                    ReplyDigestView(
                        digest = digest,
                        raw = displayContent,
                        api = api,
                        atts = m.atts,
                        onFillInput = onFillInput,
                        stableKey = m.id,
                        taskId = m.taskId,
                    )
                } else {
                    val reveal = remember(m.id) { AppState.shouldReveal(m.id, m.createdAt) }
                    SelectionContainer {
                        Markdown(displayContent.ifEmpty { "（无文字回复）" }, api = api, atts = m.atts, reveal = reveal)
                    }
                }
            }
            val rest = m.atts.filterNot { it.id in referenced }
            val restImgs = rest.filter { it.isImage() }
            if (restImgs.isNotEmpty()) {
                Box(Modifier.padding(top = 8.dp)) { MediaGallery(api, restImgs.map { it.toMediaRef() }) }
            }
            rest.filterNot { it.isImage() }.forEach { a ->
                when {
                    a.isVideo() -> Box(Modifier.padding(top = 8.dp)) { VideoCard(api, a.toMediaRef()) }
                    a.name.endsWith(".apk", true) -> ApkCard(api, a)
                    else -> FileAttachmentCard(api, a)
                }
            }

            if (cleaned.isNotEmpty()) {
                val msgView = LocalView.current
                val barAlpha = if (isLatestAssistant || copied) 1f else 0.42f
                val iconRestTint = Color(0xFF8E96A8)
                val copyTint = if (copied) Brand.Navy else iconRestTint
                Row(
                    Modifier
                        .padding(top = 6.dp)
                        .graphicsLayer { alpha = barAlpha },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (copied) Brand.LavenderSoft else Color.Transparent)
                            .clickable {
                                msgView.tickHaptic()
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("reply", stripMentionProtocolForDisplay(cleaned)))
                                copied = true
                                AppState.showToast("已复制")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (copied) AppIcons.Check(copyTint, 15.dp) else AppIcons.CopyDoc(copyTint, 15.dp)
                    }
                    if (onShare != null) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = {
                                    msgView.tickHaptic()
                                    onShare()
                                }),
                            contentAlignment = Alignment.Center
                        ) {
                            AppIcons.ShareOut(iconRestTint, 15.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FileAttachmentCard(api: Api, att: Att) {
    if (att.type.startsWith("audio/", true) || looksLikeAudio(att.name)) {
        AudioCard(api = api, url = "/api/attachments/${att.id}/download", name = att.name)
        return
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = remember(att.name, att.type) { detectPreviewKind(att.name, att.type) }
    val canPreview = kind != PreviewKind.EXTERNAL
    var downloading by remember(att.id) { mutableStateOf(false) }
    var progress by remember(att.id) { mutableFloatStateOf(0f) }
    var previewFile by remember(att.id) { mutableStateOf<File?>(null) }
    var actionFile by remember(att.id) { mutableStateOf<File?>(null) }

    Column(
        Modifier
            .padding(top = 8.dp)
            .widthIn(max = 310.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF6F7FA))
            .border(0.65.dp, Color(0x0F141822), RoundedCornerShape(14.dp))
            .clickable(enabled = !downloading) {
                downloading = true
                scope.launch {
                    val f = File(ctx.cacheDir, "files/${att.id}_${att.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
                    val ok = if (f.exists() && f.length() > 0) {
                        runCatching { f.setLastModified(System.currentTimeMillis()) }
                        Result.success(f)
                    } else io {
                        api.download(att.id, f) { p -> progress = p }
                        DownloadCacheCleaner.trimQuotaIfNeeded(ctx.applicationContext)
                        f
                    }
                    downloading = false
                    ok.onSuccess { downloaded ->
                        if (canPreview) {
                            previewFile = downloaded
                        } else {
                            actionFile = downloaded
                        }
                    }.onFailure {
                        AppState.showToast("下载失败：${it.message}", MicroToastIcon.INFO, danger = true)
                    }
                }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (badgeBg, badgeFg) = fileBadgeColors(kind)
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(badgeBg)
                    .border(0.6.dp, Color(0x12141822), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                val badgeTxt = fileBadgeText(att.name, kind)
                Text(
                    badgeTxt,
                    fontSize = 10.sp,
                    letterSpacing = if (badgeTxt.length >= 4) (-0.4).sp else 0.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeFg,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(att.name, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sizeStr = Installer.formatSize(att.size)
                val actionHint = if (canPreview) "预览" else "打开"
                val sub = when {
                    downloading -> "下载中…"
                    sizeStr.isNotEmpty() -> "$sizeStr · $actionHint"
                    else -> actionHint
                }
                Text(sub, fontSize = 11.5.sp, color = Brand.Muted, maxLines = 1)
            }
            Spacer(Modifier.width(6.dp))
            AppIcons.ChevronRight(Brand.Subtle, 15.dp)
        }
        if (downloading && progress >= 0f) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                color = Brand.Navy,
                trackColor = Color(0xFFE4E7F0)
            )
        }
    }

    previewFile?.let { f ->
        FilePreviewDialog(api = api, att = att, file = f, kind = kind, onDismiss = { previewFile = null })
    }

    actionFile?.let { f ->
        FileActionSheetDialog(file = f, displayName = att.name, mime = att.type, onDismiss = { actionFile = null })
    }
}

@Composable
fun ApkCard(api: Api, att: Att) {
    val ctx = LocalContext.current
    val st = AppState.installs[att.id] ?: AppState.InstallStatus(sizeBytes = att.size)
    val pkgTick = AppState.packageChangeTick.intValue
    val apkUrl = remember(api.server, att.id) { "${api.server}/api/attachments/${att.id}/download" }
    val resolved = remember(att.id, st, pkgTick, att.size) {
        InstalledApkLedger.resolveCardState(ctx, att.id, st, att.size)
    }
    val effectivePhase = if (resolved.isInstalled) AppState.InstallPhase.INSTALLED else st.phase
    val displayTitle = remember(resolved.isInstalled, resolved.appLabel, st.label, att.name) {
        when {
            resolved.isInstalled && resolved.appLabel.isNotEmpty() -> resolved.appLabel
            st.label.isNotEmpty() -> st.label
            else -> att.name
        }
    }
    val meta = remember(resolved.versionSummary, resolved.sizeBytes, resolved.isInstalled, st.notInstalledSkip, st.version, st.sizeBytes, att.size) {
        buildList {
            if (resolved.versionSummary.isNotEmpty()) add(resolved.versionSummary)
            else if (st.version.isNotEmpty()) add(verLabel(st.version))
            val sz = Installer.formatSize(if (resolved.sizeBytes > 0) resolved.sizeBytes else att.size)
            if (sz.isNotEmpty()) add(sz)
            if (st.notInstalledSkip && !resolved.isInstalled) add("仅已装应用支持自动更新")
            if (isEmpty()) add("APK")
        }.joinToString(" · ")
    }
    var showActions by remember(att.id) { mutableStateOf(false) }

    fun triggerPrimaryInstall() {
        when {
            resolved.isInstalled || st.phase == AppState.InstallPhase.INSTALLED -> {
                val targetPkg = resolved.appPkg.ifEmpty { st.pkg }
                if (targetPkg.isEmpty() || !Installer.launchApp(ctx, targetPkg)) AppState.showToast("已安装")
            }
            st.phase == AppState.InstallPhase.AWAITING_CONFIRM -> {
                if (!Installer.launchPendingConfirm(ctx, st.confirmIntent)) {
                    ApkDownloadManager.start(ctx, api, att.id, apkUrl)
                }
            }
            st.phase == AppState.InstallPhase.IDLE || st.phase == AppState.InstallPhase.ERROR -> {
                ApkDownloadManager.start(ctx, api, att.id, apkUrl)
            }
        }
    }

    val cardBg = if (resolved.isInstalled) ApkInstalledCardBg else Color.White
    val cardBorderColor = if (resolved.isInstalled) ApkInstalledCardBorder else Color(0xFFEAECEF)
    val cardBorderWidth = if (resolved.isInstalled) 0.8.dp else 0.7.dp

    Column(
        Modifier
            .padding(top = 8.dp)
            .widthIn(max = 316.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(cardBorderWidth, cardBorderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showActions = true }
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ApkCardIconBox(
                    appIcon = resolved.appIcon,
                    isInstalled = resolved.isInstalled,
                    contentDescription = displayTitle,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            displayTitle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val pillLabel = when {
                            resolved.isInstalled && resolved.autoUpdated -> "已自动更新"
                            resolved.isInstalled -> "已安装"
                            st.autoUpdating && (st.phase == AppState.InstallPhase.DOWNLOADING || st.phase == AppState.InstallPhase.VERIFYING || st.phase == AppState.InstallPhase.INSTALLING) -> "自动更新中"
                            st.notInstalledSkip -> "本机未装"
                            else -> null
                        }
                        if (pillLabel != null) {
                            Spacer(Modifier.width(6.dp))
                            ApkCardStatusPill(
                                text = pillLabel,
                                muted = st.notInstalledSkip && !resolved.isInstalled,
                            )
                        }
                    }
                    Text(meta, fontSize = 11.5.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            when (effectivePhase) {
                AppState.InstallPhase.DOWNLOADING -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        if (st.progress >= 0) "${(st.progress * 100).toInt()}%" else "…",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Navy,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "取消下载",
                        tint = Brand.Subtle,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable { ApkDownloadManager.cancel(ctx, att.id) }
                            .padding(1.dp)
                    )
                }
                AppState.InstallPhase.VERIFYING -> Text("校验中", fontSize = 12.sp, color = Brand.Muted)
                AppState.InstallPhase.AWAITING_CONFIRM -> Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerPrimaryInstall() },
                    modifier = Modifier.height(29.dp)
                ) { Text("去确认", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                AppState.InstallPhase.INSTALLING -> MiniIndigoSpinner(15.dp)
                AppState.InstallPhase.INSTALLED -> OutlinedButton(
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Brand.Navy),
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, Brand.Navy),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerPrimaryInstall() },
                    modifier = Modifier.height(29.dp)
                ) { Text(if (resolved.isSelfApp) "已生效" else "打开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Brand.Navy) }
                AppState.InstallPhase.IDLE, AppState.InstallPhase.ERROR -> Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerPrimaryInstall() },
                    modifier = Modifier.height(29.dp)
                ) { Text(if (st.phase == AppState.InstallPhase.ERROR) "重试" else "安装", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        if (effectivePhase == AppState.InstallPhase.DOWNLOADING) {
            if (st.progress >= 0f) {
                LinearProgressIndicator(
                    progress = { st.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            }
        }
        if (st.message.isNotEmpty() && !resolved.isInstalled) {
            Text(
                st.message,
                fontSize = 11.5.sp,
                color = if (st.phase == AppState.InstallPhase.ERROR) Brand.Danger else Brand.Muted,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }

    if (showActions) {
        ApkActionSheetDialog(
            api = api,
            title = displayTitle,
            metaLine = meta,
            cacheKeyHint = "att_${att.id}",
            installCacheKeyHint = att.id,
            installPhase = effectivePhase,
            iconBitmap = resolved.appIcon,
            copyableUrl = null,
            onPrimaryInstallAction = { triggerPrimaryInstall() },
            resolveDownload = {
                ApkDownloadSourceResult.Ready(
                    cacheKey = "att_${att.id}",
                    url = apkUrl,
                    fileName = Installer.sanitizeApkFileName(att.name, displayTitle.ifBlank { "app" }),
                    installCacheKey = att.id,
                )
            },
            onDismiss = { showActions = false },
        )
    }
}


/** 聊天里的分享留痕卡片：轻平贴纸，点击进入对应工作（群聊）。 */
@Composable
private fun ShareTraceCard(sh: ChatShare, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF6F7FA))
            .border(0.65.dp, Color(0x0F141822), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFFEEF1F8)),
            contentAlignment = Alignment.Center
        ) {
            AppIcons.ShareOut(Brand.Navy, 15.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (sh.toNames.isNotEmpty()) "已分享给 ${sh.toNames}" else "已分享到工作区",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(sh.title, WorkText.statusLabel(sh.status).takeIf { sh.status.isNotEmpty() && sh.status != "todo" })
                    .filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "点开进入讨论" },
                fontSize = 11.5.sp,
                color = Brand.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(6.dp))
        AppIcons.ChevronRight(Brand.Subtle, 15.dp)
    }
}

private fun parseIsoMs(iso: String?): Long {
    if (iso.isNullOrBlank()) return 0L
    return runCatching { java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrDefault(0L)
}

/**
 * 切进带未读会话或冷加载时的极简流光骨架（方案 2）：
 * 纯白底 + 克制水平微流光占位，避免先甩过期旧缓存再硬切跳屏；最新消息贴底后一次性柔和淡出。
 */
@Composable
internal fun ChatSyncSkeleton() {
    val transition = rememberInfiniteTransition(label = "chatSyncSkel")
    val shimmerX by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerX"
    )
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(horizontal = 18.dp, vertical = 18.dp)
    ) {
        val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx().coerceAtLeast(1f) }
        val brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFFF0F2F7), Color(0xFFF8F9FC), Color(0xFFF0F2F7)),
            startX = (shimmerX - 0.5f) * widthPx,
            endX = (shimmerX + 0.5f) * widthPx
        )
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom)
        ) {
            // 右侧用户提问气泡骨架
            Box(
                Modifier
                    .align(Alignment.End)
                    .fillMaxWidth(0.52f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(brush)
            )
            // 左侧 AI 结论与正文骨架
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth(0.32f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(brush))
                Box(Modifier.fillMaxWidth(0.94f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(brush))
                Box(Modifier.fillMaxWidth(0.86f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(brush))
                Box(Modifier.fillMaxWidth(0.64f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(brush))
            }
            // 底部轻量卡片骨架
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFF7F8FB))
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(Modifier.fillMaxWidth(0.28f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(brush))
                Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(brush))
            }
        }
    }
}
