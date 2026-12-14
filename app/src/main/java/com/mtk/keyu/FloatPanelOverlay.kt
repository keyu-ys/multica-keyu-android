package com.mtk.keyu

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 极客极简悬浮交互体系：
 * 1. showHub：紧致深色玻璃控制面板（真实智能体头像 + 续聊/新会话目标直显 + 一键停止 + 切换智能体/会话）
 * 2. showSendSheet：纯净白色底部确认 Sheet（发前一键切换智能体、续聊已有会话或新建会话 + 缩略图 + 极简开关）
 * 3. showCompletion：完成后悬浮提醒卡片
 * 4. showBanner：顶部灵动岛风格暗色状态条
 */
object FloatPanelOverlay {
    private var view: View? = null
    private var owner: OverlayLifecycleOwner? = null
    private var bannerView: View? = null
    private var bannerOwner: OverlayLifecycleOwner? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun showHub(
        ctx: Context,
        anchorRight: Boolean,
        anchorYRatio: Float,
        onCapture: () -> Unit,
        onRecordFrames: () -> Unit,
        onStopBubble: () -> Unit
    ) {
        mainHandler.post {
            showInternal(ctx, hideBall = true) { close ->
                FloatHubContent(
                    anchorRight = anchorRight,
                    anchorYRatio = anchorYRatio,
                    onClose = close,
                    onCapture = { close(); onCapture() },
                    onRecordFrames = { close(); onRecordFrames() },
                    onWriteNote = { close(); AnnotateOverlay.show(ctx.applicationContext, null) },
                    onOpenSendSheet = {
                        close()
                        showSendSheet(ctx, onOpenHubAfterCancel = {
                            showHub(ctx, anchorRight, anchorYRatio, onCapture, onRecordFrames, onStopBubble)
                        })
                    },
                    onOpenApp = { sid ->
                        openMainApp(ctx, sessionId = sid)
                        mainHandler.postDelayed({ close() }, 120)
                    },
                    onStopBubble = { close(); onStopBubble() }
                )
            }
        }
    }

    fun showSendSheet(ctx: Context, onOpenHubAfterCancel: (() -> Unit)? = null) {
        mainHandler.post {
            showInternal(ctx, hideBall = true) { close ->
                SendConfirmSheet(
                    onClose = {
                        close()
                        onOpenHubAfterCancel?.invoke()
                    },
                    onSent = { title, subtitle ->
                        close()
                        showBanner(ctx, title, subtitle)
                    }
                )
            }
        }
    }

    fun showCompletion(ctx: Context, notice: AppState.CompletionNotice) {
        mainHandler.post {
            showInternal(ctx, hideBall = false) { close ->
                CompletionBubbleOverlay(
                    notice = notice,
                    onLater = {
                        AppState.completionNotice.value = null
                        AppState.notifyBubble()
                        close()
                    },
                    onInspect = {
                        AppState.completionNotice.value = null
                        AppState.notifyBubble()
                        if (notice.installedPkg != null && Installer.launchApp(ctx, notice.installedPkg)) {
                            close()
                        } else if (notice.issueId.isNotEmpty()) {
                            openMainApp(ctx, sessionId = null, issueId = notice.issueId)
                            mainHandler.postDelayed({ close() }, 120)
                        } else {
                            openMainApp(ctx, sessionId = notice.sessionId.ifEmpty { null })
                            mainHandler.postDelayed({ close() }, 120)
                        }
                    }
                )
            }
        }
    }

    @SuppressLint("InflateParams")
    fun showBanner(ctx: Context, title: String, subtitle: String) {
        mainHandler.post {
            val wm = ctx.getSystemService(WindowManager::class.java)
            dismissBanner(wm)
            val lo = OverlayLifecycleOwner().also { bannerOwner = it; it.onCreate() }
            val compose = androidx.compose.ui.platform.ComposeView(ctx).apply {
                setViewTreeLifecycleOwner(lo)
                setViewTreeViewModelStoreOwner(lo)
                setViewTreeSavedStateRegistryOwner(lo)
                setContent {
                    BrandTheme {
                        TopStatusBanner(title = title, subtitle = subtitle) { dismissBanner(wm) }
                    }
                }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            }
            runCatching {
                wm.addView(compose, lp)
                bannerView = compose
                lo.onResume()
            }
        }
    }

    private fun dismissBanner(wm: WindowManager) {
        bannerView?.let { runCatching { wm.removeView(it) } }
        bannerView = null
        bannerOwner?.onDestroy()
        bannerOwner = null
    }

    @SuppressLint("InflateParams")
    private fun showInternal(ctx: Context, hideBall: Boolean, content: @Composable (close: () -> Unit) -> Unit) {
        val wm = ctx.getSystemService(WindowManager::class.java)
        dismiss(wm)
        if (hideBall) AppState.overlayVisible = true

        val lo = OverlayLifecycleOwner().also { owner = it; it.onCreate() }
        val container = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss(wm)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setViewTreeLifecycleOwner(lo)
            setViewTreeViewModelStoreOwner(lo)
            setViewTreeSavedStateRegistryOwner(lo)
        }
        val compose = androidx.compose.ui.platform.ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(lo)
            setViewTreeViewModelStoreOwner(lo)
            setViewTreeSavedStateRegistryOwner(lo)
            setContent { BrandTheme { content { dismiss(wm) } } }
        }
        container.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        @Suppress("DEPRECATION")
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            applySystemBlurBehind(ctx, 24)
        }
        runCatching {
            wm.addView(container, lp)
            view = container
            lo.onResume()
            android.util.Log.i("MFLOAT", "FloatPanelOverlay added ok hideBall=$hideBall")
        }.onFailure { e ->
            android.util.Log.e("MFLOAT", "FloatPanelOverlay addView failed: ${e.message}", e)
            lo.onDestroy()
            if (AppState.overlayVisible) AppState.overlayVisible = false
        }
    }

    fun dismiss(wm: WindowManager) {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        owner?.onDestroy()
        owner = null
        if (AppState.overlayVisible) AppState.overlayVisible = false
    }

    private fun WindowManager.LayoutParams.applySystemBlurBehind(ctx: Context, radiusDp: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wm = ctx.getSystemService(WindowManager::class.java)
            if (wm?.isCrossWindowBlurEnabled == true) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = (radiusDp * ctx.resources.displayMetrics.density).toInt()
            }
        }
    }

    fun dismissAll(ctx: Context) {
        val wm = ctx.getSystemService(WindowManager::class.java)
        dismiss(wm)
        dismissBanner(wm)
    }

    private fun openMainApp(ctx: Context, sessionId: String? = null, issueId: String? = null) {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (!issueId.isNullOrEmpty()) i.putExtra("open_issue", issueId)
        else if (!sessionId.isNullOrEmpty()) i.putExtra("open_session", sessionId)
        val started = runCatching { ctx.startActivity(i) }.isSuccess
        if (!started) {
            if (!issueId.isNullOrEmpty()) runCatching { Notify.openIssueIntent(ctx, issueId).send() }
            else runCatching { Notify.openAppIntent(ctx, sessionId).send() }
        }
    }
}

private enum class HubPage { MAIN, PICK_AGENT, PICK_SESSION }

// ==================== 1. 极简深色玻璃悬浮控制小面板 ====================
@Composable
private fun FloatHubContent(
    anchorRight: Boolean,
    anchorYRatio: Float,
    onClose: () -> Unit,
    onCapture: () -> Unit,
    onRecordFrames: () -> Unit,
    onWriteNote: () -> Unit,
    onOpenSendSheet: () -> Unit,
    onOpenApp: (sessionId: String?) -> Unit,
    onStopBubble: () -> Unit
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val api = remember { Api(prefs) }
    val scope = rememberCoroutineScope()

    var visible by remember { mutableStateOf(false) }
    var agentId by remember { mutableStateOf(prefs.getString("agent", "")!!) }
    var sessionId by remember { mutableStateOf(prefs.getString("current_session", "")!!) }
    var agents by remember { mutableStateOf(AppState.invocableAgents()) }
    var page by remember { mutableStateOf(if (agentId.isEmpty() || !AppState.canInvokeAgent(agentId)) HubPage.PICK_AGENT else HubPage.MAIN) }
    var stopping by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
        if (api.loggedIn) {
            io {
                if (agents.isEmpty()) api.agents()
                val s = api.sessions()
                api.pendingTasks()
                s
            }.onSuccess { activeList ->
                AppState.pruneStaleRememberedSessions(prefs, activeList)
                agents = AppState.invocableAgents()
                if (agentId.isNotEmpty() && !AppState.canInvokeAgent(agentId)) {
                    page = HubPage.PICK_AGENT
                }
                if (agentId.isNotEmpty()) {
                    val curValid = sessionId.isNotEmpty() && AppState.isSessionActiveLocally(sessionId, agentId)
                    if (!curValid) {
                        val pref = AppState.preferredSessionForAgent(prefs, agentId)
                        sessionId = pref
                        AppState.rememberAgentSession(prefs, agentId, pref)
                    }
                }
            }
        }
    }

    val currentAgent = agents.firstOrNull { it.id == agentId }
    val agentSessions = AppState.sessions.filter { it.agentId == agentId }
    val currentSession = agentSessions.firstOrNull { it.id == sessionId }
    val runningTaskId = if (sessionId.isNotEmpty()) AppState.runningTasks[sessionId] else null
    val queued = Outbox.items.size
    val unread = AppState.unreadCount.intValue

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0x30000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() }
    ) {
        val topPad = ((maxHeight.value * anchorYRatio) - 104f).coerceIn(72f, (maxHeight.value - 330f).coerceAtLeast(80f)).dp
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.90f),
            exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.93f),
            modifier = Modifier
                .align(if (anchorRight) Alignment.TopEnd else Alignment.TopStart)
                .padding(top = topPad, start = 16.dp, end = 16.dp)
        ) {
            val panelShape = RoundedCornerShape(24.dp)
            Column(
                Modifier
                    .width(276.dp)
                    .shadow(20.dp, panelShape, clip = false, ambientColor = Color(0x45000000), spotColor = Color(0x55000000))
                    .liquidGlassOverlay(panelShape, 24.dp, LiquidGlassTone.DARK)
                    .clip(panelShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(13.dp)
            ) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(110)) },
                    label = "hubPage"
                ) { curPage ->
                    when (curPage) {
                        HubPage.PICK_AGENT -> {
                            Column {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    if (agentId.isNotEmpty()) {
                                        IconButton(onClick = { page = HubPage.MAIN }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White, modifier = Modifier.size(17.dp))
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text("选择智能体", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(10.dp))
                                val recentOrder = AppState.sessions.map { it.agentId }.distinct()
                                val mineCount = remember(agents) { agents.count { it.isOwner } }
                                val sharedCount = remember(agents) { agents.count { !it.isOwner } }
                                var hubOwnerTab by remember { mutableStateOf(if (mineCount > 0 || sharedCount == 0) "mine" else "shared") }
                                LaunchedEffect(mineCount, sharedCount) {
                                    if (hubOwnerTab == "mine" && mineCount == 0 && sharedCount > 0) hubOwnerTab = "shared"
                                    else if (hubOwnerTab == "shared" && sharedCount == 0) hubOwnerTab = "mine"
                                }
                                if (sharedCount > 0) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF13161E))
                                            .padding(3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        listOf("mine" to "我的 $mineCount", "shared" to "共享 $sharedCount").forEach { (k, label) ->
                                            val active = hubOwnerTab == k
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (active) Color(0xFF282E3D) else Color.Transparent)
                                                    .clickable { hubOwnerTab = k }
                                                    .padding(vertical = 5.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    label,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (active) Color.White else Color(0xFF8C93A6)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                                val sorted = remember(agents, agentId, recentOrder.size, hubOwnerTab, sharedCount) {
                                    agents
                                        .filter { if (sharedCount == 0) true else if (hubOwnerTab == "shared") !it.isOwner else it.isOwner }
                                        .sortedWith(
                                            compareByDescending<Agent> { it.id == agentId }
                                                .thenBy { val idx = recentOrder.indexOf(it.id); if (idx >= 0) idx else Int.MAX_VALUE }
                                                .thenBy { it.name.lowercase() }
                                        )
                                }
                                LazyColumn(Modifier.heightIn(max = 226.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(sorted, key = { it.id }) { a ->
                                        val sel = a.id == agentId
                                        val latest = AppState.sessions.firstOrNull { it.agentId == a.id }
                                        val ownerName = if (!a.isOwner) AppState.members[a.ownerId]?.name?.trim().orEmpty() else ""
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(13.dp))
                                                .background(if (sel) Color(0xFF232733) else Color(0xFF1A1D25))
                                                .border(
                                                    width = if (sel) 0.9.dp else 0.5.dp,
                                                    color = if (sel) Color(0x70B2BEE2) else Color(0x14FFFFFF),
                                                    shape = RoundedCornerShape(13.dp)
                                                )
                                                .clickable {
                                                    if (a.id != agentId) {
                                                        agentId = a.id
                                                        val pref = AppState.preferredSessionForAgent(prefs, a.id)
                                                        sessionId = pref
                                                        AppState.rememberAgentSession(prefs, a.id, pref)
                                                        AppState.notifyBubble()
                                                    }
                                                    page = HubPage.MAIN
                                                }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AgentAvatar(a, fallbackName = a.name, size = 32.dp, darkSurface = true)
                                            Spacer(Modifier.width(9.dp))
                                            Column(Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        a.name,
                                                        color = Color.White,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (!a.isOwner) {
                                                        Spacer(Modifier.width(5.dp))
                                                        Text(
                                                            if (ownerName.isNotEmpty()) "$ownerName 共享" else "共享",
                                                            fontSize = 9.5.sp,
                                                            color = Color(0xFFA0A8BC),
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(Color(0xFF252A36))
                                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                if (latest != null) {
                                                    Text("续聊 · ${stripMentionProtocolForDisplay(latest.title).ifEmpty { "最近会话" }}", color = Color(0xFF7F8696), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            if (sel) Icon(Icons.Default.Check, null, tint = Brand.Lavender, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }

                        HubPage.PICK_SESSION -> {
                            Column {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { page = HubPage.MAIN }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White, modifier = Modifier.size(17.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("发到哪个会话", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(10.dp))
                                LazyColumn(Modifier.heightIn(max = 246.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item(key = "new_session") {
                                        val isNew = sessionId.isEmpty()
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (isNew) Color(0xFF232733) else Color(0xFF1A1D25))
                                                .border(
                                                    width = if (isNew) 0.9.dp else 0.5.dp,
                                                    color = if (isNew) Color(0x70B2BEE2) else Color(0x14FFFFFF),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable {
                                                    sessionId = ""
                                                    prefs.edit().putString("current_session", "").apply()
                                                    page = HubPage.MAIN
                                                }
                                                .padding(horizontal = 11.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Add, null, tint = Brand.Lavender, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("新建会话", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                            if (isNew) Icon(Icons.Default.Check, null, tint = Brand.Lavender, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    items(agentSessions, key = { it.id }) { s ->
                                        val sel = s.id == sessionId
                                        val typing = AppState.runningTasks.containsKey(s.id)
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (sel) Color(0xFF232733) else Color(0xFF1A1D25))
                                                .border(
                                                    width = if (sel) 0.9.dp else 0.5.dp,
                                                    color = if (sel) Color(0x70B2BEE2) else Color(0x14FFFFFF),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable {
                                                    sessionId = s.id
                                                    AppState.rememberAgentSession(prefs, agentId, s.id)
                                                    page = HubPage.MAIN
                                                }
                                                .padding(horizontal = 11.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(stripMentionProtocolForDisplay(s.title).ifEmpty { "最近会话" }, color = Color.White, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(2.dp))
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(timeLabel(s.updatedAt), color = Color(0xFF7F8696), fontSize = 11.sp)
                                                    if (typing) {
                                                        Text(" · ", color = Color(0xFF7F8696), fontSize = 11.sp)
                                                        MiniIndigoSpinner(9.dp)
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("正在输入…", color = Brand.Lavender, fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                            if (sel) Icon(Icons.Default.Check, null, tint = Brand.Lavender, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }
                        }

                        HubPage.MAIN -> {
                            Column {
                                // 顶行：真实头像 + 智能体名 + 切换智能体
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .pressOutset(6.dp, 4.dp, RoundedCornerShape(12.dp)) { page = HubPage.PICK_AGENT }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AgentAvatar(currentAgent, fallbackName = currentAgent?.name ?: "M", size = 32.dp, darkSurface = true)
                                        Spacer(Modifier.width(9.dp))
                                        Text(
                                            currentAgent?.name ?: "选择智能体",
                                            color = Color.White,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Icon(Icons.Default.KeyboardArrowDown, null, tint = Color(0xFF8C94A6), modifier = Modifier.size(16.dp))
                                    }
                                }

                                Spacer(Modifier.height(8.dp))

                                // 会话续聊条（点一下直接切已有会话或新建会话；若正在输入可直接一键停止）
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF1B1E27))
                                        .clickable { page = HubPage.PICK_SESSION }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (runningTaskId != null) {
                                        MiniIndigoSpinner(11.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            currentSession?.title?.ifEmpty { "正在输入…" } ?: "正在输入…",
                                            color = Brand.Lavender,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (stopping) "…" else "停止",
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(Color(0xFF313644))
                                                .clickable(enabled = !stopping) {
                                                    stopping = true
                                                    scope.launch {
                                                        io { api.cancelTask(runningTaskId) }.onSuccess {
                                                            AppState.setSessionTask(sessionId, null)
                                                            Toast.makeText(ctx, "已停止", Toast.LENGTH_SHORT).show()
                                                        }.onFailure {
                                                            Toast.makeText(ctx, it.message ?: "停止失败", Toast.LENGTH_SHORT).show()
                                                        }
                                                        stopping = false
                                                    }
                                                }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    } else {
                                        Text(
                                            if (currentSession != null) "续聊 · ${currentSession.title.ifEmpty { "最近会话" }}" else "新建会话",
                                            color = Color(0xFFB5BCCB),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("切换", color = Color(0xFF7D8599), fontSize = 11.5.sp)
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                // 四宫格极简按钮（仅图标 + 2字短标签，不加副标题说明）
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HubActionTile(
                                        label = "截屏",
                                        highlighted = false,
                                        badge = 0,
                                        modifier = Modifier.weight(1f),
                                        icon = { AppIcons.ScreenshotMark(Color.White, 20.dp) },
                                        onClick = onCapture
                                    )
                                    HubActionTile(
                                        label = "录帧",
                                        highlighted = false,
                                        badge = 0,
                                        modifier = Modifier.weight(1f),
                                        icon = { AppIcons.RecordFrames(Color.White, 20.dp) },
                                        onClick = onRecordFrames
                                    )
                                    HubActionTile(
                                        label = "速记",
                                        highlighted = false,
                                        badge = 0,
                                        modifier = Modifier.weight(1f),
                                        icon = { AppIcons.NotePen(Color.White, 20.dp) },
                                        onClick = onWriteNote
                                    )
                                    HubActionTile(
                                        label = "发送",
                                        highlighted = queued > 0,
                                        badge = queued,
                                        modifier = Modifier.weight(1f),
                                        icon = { AppIcons.PaperPlane(if (queued > 0) Brand.Ink else Color.White, 19.dp) },
                                        onClick = { if (queued > 0) onOpenSendSheet() else onWriteNote() }
                                    )
                                }

                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider(color = Color(0x16FFFFFF), thickness = 0.6.dp)
                                Spacer(Modifier.height(7.dp))

                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val totalUnread = unread + AppState.workUnread.intValue
                                    // 已经在 App 里时不需要「打开 Multica」
                                    if (!AppState.appInForeground) Row(
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF232734))
                                            .clickable { onOpenApp(sessionId.ifEmpty { null }) }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("打开 Multica", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        if (totalUnread > 0) {
                                            Text(
                                                if (totalUnread > 99) "99+" else "$totalUnread",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .background(Brand.Navy)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    else Spacer(Modifier.width(1.dp))
                                    Text(
                                        "关闭悬浮",
                                        color = Color(0xFF7B8293),
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(onClick = onStopBubble)
                                            .padding(horizontal = 6.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubActionTile(
    label: String,
    highlighted: Boolean,
    badge: Int,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (highlighted) Color.White else Color(0xFF20232D))
                .border(0.6.dp, if (highlighted) Color.White else Color(0x1AFFFFFF), RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 13.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            icon()
            Text(
                label,
                color = if (highlighted) Brand.Ink else Color(0xFFE6E9F0),
                fontSize = 12.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
        }
        if (badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .size(19.dp)
                    .clip(CircleShape)
                    .background(Brand.Navy)
                    .border(1.5.dp, Color(0xFF13151B), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("$badge", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ==================== 2. 纯白底部打包确认 Sheet（支持聊天 / 工作双目标、子单直达、触发预览与快捷 @） ====================
@Composable
private fun SendConfirmSheet(
    onClose: () -> Unit,
    onSent: (title: String, subtitle: String) -> Unit
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val api = remember { Api(prefs) }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }
    val scope = rememberCoroutineScope()

    var visible by remember { mutableStateOf(false) }
    var channel by remember { mutableStateOf(FloatTargetStore.initialChannel(prefs)) }
    var agentId by remember { mutableStateOf(prefs.getString("agent", "")!!) }
    var agents by remember { mutableStateOf(AppState.invocableAgents()) }
    var targetSessionId by remember {
        val cur = prefs.getString("current_session", "")!!
        val initial = if (cur.isNotEmpty() && AppState.isSessionActiveLocally(cur, agentId)) {
            cur
        } else {
            AppState.preferredSessionForAgent(prefs, agentId)
        }
        mutableStateOf(initial)
    }
    var targetIssueId by remember { mutableStateOf(FloatTargetStore.initialIssueId(prefs)) }
    var workGroups by remember { mutableStateOf(buildFloatWorkGroups(prefs, scopeKey)) }
    var workDataTick by remember { mutableIntStateOf(0) }

    var pickingAgent by remember { mutableStateOf(false) }
    var pickingSession by remember { mutableStateOf(false) }
    var pickingIssue by remember { mutableStateOf(false) }

    var extraMentions by remember { mutableStateOf<List<FloatMentionItem>>(emptyList()) }
    var suppressedAgentIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var triggerPreview by remember { mutableStateOf(CommentTriggerPreview()) }
    var loadingPreview by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
        if (api.loggedIn) {
            io {
                if (agents.isEmpty()) api.agents()
                api.sessions()
            }.onSuccess { activeList ->
                AppState.pruneStaleRememberedSessions(prefs, activeList)
                agents = AppState.invocableAgents()
                if (agentId.isNotEmpty() && !AppState.canInvokeAgent(agentId)) {
                    agentId = agents.firstOrNull()?.id.orEmpty()
                    targetSessionId = if (agentId.isNotEmpty()) AppState.preferredSessionForAgent(prefs, agentId) else ""
                } else if (agentId.isNotEmpty()) {
                    val curValid = targetSessionId.isNotEmpty() && AppState.isSessionActiveLocally(targetSessionId, agentId)
                    if (!curValid) {
                        targetSessionId = AppState.preferredSessionForAgent(prefs, agentId)
                    }
                }
            }
            refreshFloatWorkData(api, prefs, scopeKey, targetIssueId)
            val refreshed = buildFloatWorkGroups(prefs, scopeKey)
            workGroups = refreshed
            if (targetIssueId.isEmpty() || !floatGroupsContainIssue(refreshed, targetIssueId)) {
                val first = refreshed.firstOrNull()
                targetIssueId = first?.rootId.orEmpty()
                if (first != null) {
                    FloatTargetStore.rememberIssue(prefs, first.rootId, first.rootTitle, first.rootTitle)
                }
            }
            workDataTick++
        }
    }

    val navBottomDp = remember {
        val resId = ctx.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val px = if (resId > 0) ctx.resources.getDimensionPixelSize(resId) else 0
        with(density) { px.toDp() }.coerceAtMost(28.dp)
    }

    val topoVer = WorkCache.topologyVersion.intValue
    val agentsVer = AppState.agentsVersion.intValue
    val squadsVer = AppState.squadsVersion.intValue
    val myUserId = remember { prefs.getString("user_id", "").orEmpty() }

    val agent = agents.firstOrNull { it.id == agentId } ?: AppState.agent(agentId)
    val agentName = agent?.name ?: "选择智能体"
    val agentSessions = AppState.sessions.filter { it.agentId == agentId }
    val selectedSession = agentSessions.firstOrNull { it.id == targetSessionId }
    val recentAgentOrder = AppState.sessions.map { it.agentId }.distinct()
    val sortedAgents = remember(agents, agentId, recentAgentOrder.size) {
        agents.sortedWith(
            compareByDescending<Agent> { it.id == agentId }
                .thenBy { val idx = recentAgentOrder.indexOf(it.id); if (idx >= 0) idx else Int.MAX_VALUE }
                .thenBy { it.name.lowercase() }
        )
    }
    val workSelection = remember(targetIssueId, workGroups, topoVer, workDataTick) {
        resolveFloatWorkSelection(prefs, scopeKey, targetIssueId, workGroups)
    }
    val mentionCandidates = remember(workSelection, agentsVer, squadsVer, AppState.members.size, myUserId) {
        buildFloatMentionCandidates(workSelection, myUserId)
    }

    val items = Outbox.items
    val itemsSnapshot = items.toList()
    val workPreviewContent = remember(itemsSnapshot, extraMentions, agentsVer, squadsVer, AppState.members.size) {
        buildFloatWorkCommentText(itemsSnapshot, extraMentions)
    }

    LaunchedEffect(targetIssueId) {
        suppressedAgentIds = emptySet()
        extraMentions = emptyList()
        triggerPreview = CommentTriggerPreview()
    }

    LaunchedEffect(channel, targetIssueId, workPreviewContent) {
        if (channel != FloatChannel.WORK || targetIssueId.isEmpty() || !api.loggedIn) {
            loadingPreview = false
            return@LaunchedEffect
        }
        loadingPreview = true
        delay(160L)
        val res = io { api.previewCommentTriggers(targetIssueId, workPreviewContent, null) }.getOrNull()
        if (res != null) {
            triggerPreview = res
        }
        loadingPreview = false
    }

    var bubbleAlert by remember { mutableStateOf(prefs.getBoolean("bubble_alert", true)) }
    val ctxSnapshots = items.mapNotNull { it.screenContext }
    val latestCtx = ctxSnapshots.lastOrNull()
    val targetPkg = latestCtx?.pkg.orEmpty().ifEmpty { ScreenContextService.lastExternalPkg }
    val shizukuVer = ShizukuHelper.statusVersion.intValue
    val shizukuReady = remember(shizukuVer) { ShizukuHelper.isReady() }
    var attachScreenCtx by remember(latestCtx?.capturedAtMs) { mutableStateOf(latestCtx != null) }
    var attachCrashLog by remember { mutableStateOf(false) }
    var previewCtxOpen by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sentDone by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var previewShot by remember { mutableStateOf<Pair<java.io.File, String>?>(null) }

    val channelProgress by animateFloatAsState(
        targetValue = if (channel == FloatChannel.WORK) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "floatChannelPill"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x55000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (!sending) onClose()
            }
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(160)) { it / 2 } + fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color.White)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = navBottomDp + 16.dp)
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFFDFE2E9))
                )
                Spacer(Modifier.height(12.dp))

                // 顶栏：二态弹簧胶囊（聊天 | 工作）+ 关闭
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SpringDualPill(
                        progress = channelProgress,
                        cornerRadius = 18.dp,
                        pad = 3.dp,
                        left = {
                            Box(
                                Modifier
                                    .clickable(
                                        enabled = !sending,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (channel != FloatChannel.CHAT) {
                                            channel = FloatChannel.CHAT
                                            pickingIssue = false
                                            errorMsg = ""
                                            FloatTargetStore.rememberChannel(prefs, FloatChannel.CHAT)
                                        }
                                    }
                                    .padding(horizontal = 18.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "聊天",
                                    fontSize = 13.5.sp,
                                    fontWeight = if (channel == FloatChannel.CHAT) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (channel == FloatChannel.CHAT) Brand.Ink else Brand.Muted
                                )
                            }
                        },
                        right = {
                            Box(
                                Modifier
                                    .clickable(
                                        enabled = !sending,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (channel != FloatChannel.WORK) {
                                            channel = FloatChannel.WORK
                                            pickingAgent = false
                                            pickingSession = false
                                            errorMsg = ""
                                            FloatTargetStore.rememberChannel(prefs, FloatChannel.WORK)
                                            if ((targetIssueId.isEmpty() || !floatGroupsContainIssue(workGroups, targetIssueId)) && workGroups.isNotEmpty()) {
                                                val first = workGroups.first()
                                                targetIssueId = first.rootId
                                                FloatTargetStore.rememberIssue(prefs, first.rootId, first.rootTitle, first.rootTitle)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 18.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "工作",
                                    fontSize = 13.5.sp,
                                    fontWeight = if (channel == FloatChannel.WORK) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (channel == FloatChannel.WORK) Brand.Ink else Brand.Muted
                                )
                            }
                        }
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { if (!sending) onClose() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(19.dp))
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (channel == FloatChannel.CHAT) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .pressOutset(6.dp, 4.dp, RoundedCornerShape(12.dp)) {
                                if (!sending) {
                                    pickingAgent = !pickingAgent
                                    if (pickingAgent) pickingSession = false
                                }
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AgentAvatar(agent, fallbackName = agentName, size = 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            agentName,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Default.KeyboardArrowDown, "切换智能体", tint = Brand.Muted, modifier = Modifier.size(19.dp))
                    }

                    AnimatedVisibility(visible = pickingAgent) {
                        val mineAgents = remember(sortedAgents) { sortedAgents.filter { it.isOwner } }
                        val sharedAgents = remember(sortedAgents) { sortedAgents.filter { !it.isOwner } }
                        var sheetAgentTab by remember(pickingAgent) {
                            mutableStateOf(if (mineAgents.isNotEmpty() || sharedAgents.isEmpty()) "mine" else "shared")
                        }
                        val shownAgents = remember(mineAgents, sharedAgents, sheetAgentTab) {
                            if (sharedAgents.isEmpty()) mineAgents
                            else if (sheetAgentTab == "shared") sharedAgents else mineAgents
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brand.SurfaceAlt)
                                .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                                .padding(6.dp)
                        ) {
                            if (sharedAgents.isNotEmpty()) {
                                SpringSegmentedTrack(
                                    items = listOf("mine" to "我的 (${mineAgents.size})", "shared" to "别人分享 (${sharedAgents.size})"),
                                    selectedKey = sheetAgentTab,
                                    enabled = true,
                                    onSelect = { sheetAgentTab = it }
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            LazyColumn(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (shownAgents.isEmpty()) {
                                    item(key = "sheet_agent_empty") {
                                        Text(
                                            if (sheetAgentTab == "mine" && sharedAgents.isNotEmpty()) "暂无自有智能体，可切换「别人分享」" else "暂无可用智能体",
                                            fontSize = 13.sp,
                                            color = Brand.Muted,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                        )
                                    }
                                } else {
                                    items(shownAgents, key = { it.id }) { a ->
                                        val sel = a.id == agentId
                                        val ownerName = if (!a.isOwner) AppState.members[a.ownerId]?.name?.trim().orEmpty() else ""
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(if (sel) Brand.LavenderSoft else Color.Transparent)
                                                .clickable {
                                                    if (a.id != agentId) {
                                                        agentId = a.id
                                                        targetSessionId = AppState.preferredSessionForAgent(prefs, a.id)
                                                        errorMsg = ""
                                                    }
                                                    pickingAgent = false
                                                }
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AgentAvatar(a, fallbackName = a.name, size = 26.dp, badgeSurfaceColor = if (sel) Brand.LavenderSoft else Brand.SurfaceAlt)
                                            Spacer(Modifier.width(9.dp))
                                            Text(
                                                a.name,
                                                fontSize = 13.5.sp,
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (sel) Brand.Navy else Brand.Ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (!a.isOwner) {
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    if (ownerName.isNotEmpty()) "$ownerName 共享" else "共享",
                                                    fontSize = 10.5.sp,
                                                    color = Brand.Subtle
                                                )
                                            }
                                            if (sel) {
                                                Spacer(Modifier.width(6.dp))
                                                Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(9.dp))

                    // 极简目标会话选择条：直观看到「续聊哪条」还是「新建会话」，一点展开切换
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brand.SurfaceAlt)
                            .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                            .clickable(enabled = !sending) {
                                pickingSession = !pickingSession
                                if (pickingSession) pickingAgent = false
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (selectedSession != null) "续聊" else "新会话",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Brand.LavenderSoft)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            selectedSession?.title?.ifEmpty { "最近会话" } ?: "发送后自动新建对话",
                            fontSize = 13.5.sp,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.KeyboardArrowDown, null, tint = Brand.Muted, modifier = Modifier.size(18.dp))
                    }

                    AnimatedVisibility(visible = pickingSession) {
                        LazyColumn(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .heightIn(max = 170.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brand.SurfaceAlt)
                                .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            item(key = "sheet_new") {
                                val isNew = targetSessionId.isEmpty()
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (isNew) Brand.LavenderSoft else Color.Transparent)
                                        .clickable {
                                            targetSessionId = ""
                                            pickingSession = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Add, null, tint = Brand.Navy, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("新建会话", fontSize = 13.5.sp, color = Brand.Ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    if (isNew) Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(15.dp))
                                }
                            }
                            items(agentSessions.take(8), key = { it.id }) { s ->
                                val sel = s.id == targetSessionId
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (sel) Brand.LavenderSoft else Color.Transparent)
                                        .clickable {
                                            targetSessionId = s.id
                                            pickingSession = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        stripMentionProtocolForDisplay(s.title).ifEmpty { "最近会话" },
                                        fontSize = 13.5.sp,
                                        color = if (sel) Brand.Navy else Brand.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(timeLabel(s.updatedAt), fontSize = 11.5.sp, color = Brand.Subtle)
                                    if (sel) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // 工作模式：指定已有工作任务（含多分支总单/子单）+ 触发预览 + 快捷 @对象（无新增任务）
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brand.SurfaceAlt)
                            .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                            .clickable(enabled = !sending) { pickingIssue = !pickingIssue }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (workSelection?.isCurrentForeground == true) "当前任务" else "工作",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Brand.LavenderSoft)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                workSelection?.rootTitle ?: "选择工作任务",
                                fontSize = 13.5.sp,
                                fontWeight = if (workSelection != null) FontWeight.Medium else FontWeight.Normal,
                                color = if (workSelection != null) Brand.Ink else Brand.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (workSelection != null && workSelection.subLabel.isNotEmpty()) {
                                Text(
                                    workSelection.subLabel,
                                    fontSize = 11.5.sp,
                                    color = Brand.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(Icons.Default.KeyboardArrowDown, null, tint = Brand.Muted, modifier = Modifier.size(18.dp))
                    }

                    AnimatedVisibility(visible = pickingIssue) {
                        FloatWorkPickerLight(
                            groups = workGroups,
                            selectedIssueId = targetIssueId,
                            onSelect = { id, title, rootTitle ->
                                targetIssueId = id
                                errorMsg = ""
                                pickingIssue = false
                                FloatTargetStore.rememberChannel(prefs, FloatChannel.WORK)
                                FloatTargetStore.rememberIssue(prefs, id, title, rootTitle)
                            }
                        )
                    }

                    if (targetIssueId.isNotEmpty()) {
                        FloatWorkTriggerSection(
                            triggerPreview = triggerPreview,
                            loadingPreview = loadingPreview,
                            suppressedAgentIds = suppressedAgentIds,
                            extraMentions = extraMentions,
                            candidates = mentionCandidates,
                            enabled = !sending,
                            onSuppressAgent = { aid -> suppressedAgentIds = suppressedAgentIds + aid },
                            onRestoreSuppressed = { suppressedAgentIds = emptySet() },
                            onToggleMention = { item ->
                                extraMentions = if (extraMentions.any { it.key == item.key }) {
                                    extraMentions.filterNot { it.key == item.key }
                                } else {
                                    extraMentions + item
                                }
                                if (item.type == "agent") {
                                    suppressedAgentIds = suppressedAgentIds - item.id
                                }
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(items, key = { _, it -> it.id }) { idx, item ->
                        val thumb = remember(item.shot?.absolutePath) {
                            item.shot?.takeIf { it.exists() }?.let {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                BitmapFactory.decodeFile(it.absolutePath, opts)?.asImageBitmap()
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brand.SurfaceAlt)
                                .border(0.6.dp, Brand.Border, RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (thumb != null) {
                                Image(
                                    thumb, null,
                                    Modifier
                                        .size(46.dp, 64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(0.5.dp, Brand.Border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            item.shot?.takeIf { it.exists() }?.let { f ->
                                                previewShot = f to item.note.ifEmpty { "标注截图 ${idx + 1}" }
                                            }
                                        },
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(Modifier.width(11.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.note.ifEmpty { if (thumb != null) "标注截图 ${idx + 1}" else "文字意见 ${idx + 1}" },
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    color = Brand.Ink,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                enabled = !sending,
                                onClick = { Outbox.remove(item.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, "移除", tint = Brand.Subtle, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                if (latestCtx != null || (shizukuReady && targetPkg.isNotEmpty())) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        if (latestCtx != null) {
                            ContextToggleChip(
                                label = if (latestCtx.text.isNotBlank()) "附页面上下文 · ${latestCtx.text.length} 字" else "附页面标识",
                                checked = attachScreenCtx,
                                enabled = !sending,
                                onClick = { attachScreenCtx = !attachScreenCtx }
                            )
                        }
                        if (shizukuReady && targetPkg.isNotEmpty()) {
                            ContextToggleChip(
                                label = "附崩溃日志（近 2 分钟）",
                                checked = attachCrashLog,
                                enabled = !sending,
                                onClick = { attachCrashLog = !attachCrashLog }
                            )
                        }
                        if (latestCtx != null) {
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .border(0.8.dp, Brand.Border, CircleShape)
                                    .background(Color.White)
                                    .clickable(enabled = !sending) { previewCtxOpen = !previewCtxOpen }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (previewCtxOpen) "收起预览" else "预览",
                                    fontSize = 12.sp,
                                    color = Brand.InkSoft
                                )
                            }
                        }
                    }
                    if (previewCtxOpen && latestCtx != null) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brand.SurfaceAlt)
                                .border(0.6.dp, Brand.Border, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                listOf(latestCtx.pkg, latestCtx.activity).filter { it.isNotBlank() }.joinToString(" / "),
                                fontSize = 11.sp,
                                color = Brand.Navy,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (latestCtx.text.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    latestCtx.text,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    color = Brand.InkSoft,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Brand.Border, thickness = 0.6.dp)
                Spacer(Modifier.height(6.dp))

                SheetSwitchRow("完成后气泡提醒", bubbleAlert) { on ->
                    bubbleAlert = on
                    prefs.edit().putBoolean("bubble_alert", on).apply()
                }

                if (errorMsg.isNotEmpty()) {
                    Text(errorMsg, color = Brand.Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }

                Spacer(Modifier.height(12.dp))

                val canSendNow = !sending && !sentDone && items.isNotEmpty() &&
                    (channel == FloatChannel.CHAT || targetIssueId.isNotEmpty())
                val btnBg by animateColorAsState(
                    targetValue = when {
                        sentDone -> Brand.Navy
                        !canSendNow && !sending -> Color(0xFFD7DAE2)
                        else -> Brand.Ink
                    },
                    animationSpec = tween(200),
                    label = "sendBtnBg"
                )
                Button(
                    enabled = canSendNow,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = btnBg,
                        contentColor = Color.White,
                        disabledContainerColor = btnBg,
                        disabledContentColor = Color.White
                    ),
                    shape = RoundedCornerShape(15.dp),
                    onClick = {
                        pickingAgent = false
                        pickingSession = false
                        pickingIssue = false
                        errorMsg = ""
                        val snapshot = items.toList()

                        if (channel == FloatChannel.WORK) {
                            if (targetIssueId.isEmpty()) {
                                errorMsg = "请先选择工作任务"
                                return@Button
                            }
                            val sendIssueId = targetIssueId
                            val sendSel = workSelection
                            val sendMentions = extraMentions.toList()
                            val sendSuppress = suppressedAgentIds.toSet()
                            val wantCtx = if (attachScreenCtx && latestCtx != null) latestCtx.formatForAgent() else ""
                            val wantCrashPkg = if (attachCrashLog && shizukuReady && targetPkg.isNotEmpty()) targetPkg else ""
                            sending = true
                            scope.launch {
                                val r = runCatching {
                                    val logFiles = if (wantCrashPkg.isNotEmpty()) {
                                        val dump = withContext(Dispatchers.IO) { ShizukuHelper.dumpCrashLogs(ctx, wantCrashPkg, 120) }
                                        if (dump.isNotBlank()) {
                                            listOf("crash_${wantCrashPkg.substringAfterLast('.')}.txt" to dump)
                                        } else emptyList()
                                    } else emptyList()
                                    sendOutboxToWork(
                                        api = api,
                                        prefs = prefs,
                                        targetIssueId = sendIssueId,
                                        selection = sendSel,
                                        snapshot = snapshot,
                                        extraMentions = sendMentions,
                                        suppressedAgentIds = sendSuppress,
                                        extraContextText = wantCtx,
                                        extraTextFiles = logFiles,
                                    )
                                }
                                sending = false
                                r.onSuccess {
                                    if (bubbleAlert && !AppState.notifRunning.value) {
                                        runCatching { ReplyService.start(ctx) }
                                    }
                                    AppState.notifyBubble()
                                    sentDone = true
                                    Outbox.clear()
                                    delay(600)
                                    val label = sendSel?.title?.takeIf { it.isNotBlank() } ?: "工作任务"
                                    val onlyNote = sendSuppress.isNotEmpty() && sendMentions.isEmpty()
                                    onSent(
                                        if (onlyNote) "已留痕至工作" else "已发至工作",
                                        label.take(18)
                                    )
                                }.onFailure {
                                    errorMsg = if (it is AuthExpired) "登录已失效" else "发送失败：${it.message}"
                                }
                            }
                            return@Button
                        }

                        if (agentId.isEmpty()) { errorMsg = "请先选择智能体"; return@Button }
                        if (agent?.canInvoke != true) { errorMsg = "你暂无权限与该智能体对话，请先切换智能体"; return@Button }
                        sending = true
                        val sendAgentId = agentId
                        val sendAgentName = agentName
                        val sendTargetSid = targetSessionId
                        val wantCtx = if (attachScreenCtx && latestCtx != null) latestCtx.formatForAgent() else ""
                        val wantCrashPkg = if (attachCrashLog && shizukuReady && targetPkg.isNotEmpty()) targetPkg else ""
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                runCatching {
                                    var sid = sendTargetSid
                                    val firstNote = snapshot.firstOrNull { it.note.isNotEmpty() }?.note.orEmpty()
                                    val hasCollage = snapshot.any { it.shot?.name?.startsWith("collage_") == true }
                                    val titleHint = firstNote.ifEmpty { if (hasCollage) "录帧反馈" else "截图意见" }.take(24)
                                    var created = sid.isEmpty()
                                    if (!created && AppState.sessionsSynced && !AppState.isSessionActiveLocally(sid, sendAgentId)) {
                                        if (api.isSessionActive(sid) == false) {
                                            AppState.markSessionArchivedLocally(prefs, sid, sendAgentId)
                                            sid = ""
                                            created = true
                                        }
                                    }
                                    if (created) {
                                        sid = api.createSession(sendAgentId, titleHint)
                                    }
                                    val crashDump = if (wantCrashPkg.isNotEmpty()) ShizukuHelper.dumpCrashLogs(ctx, wantCrashPkg, 120) else ""
                                    fun uploadAndSendFloat(targetSid: String) {
                                        val notes = StringBuilder()
                                        val ids = mutableListOf<String>()
                                        snapshot.forEachIndexed { i, it ->
                                            it.shot?.takeIf { f -> f.exists() }?.let { f ->
                                                val mime = if (f.name.endsWith(".jpg", true) || f.name.endsWith(".jpeg", true)) "image/jpeg" else "image/png"
                                                ids.add(api.upload(targetSid, f.name, mime, f.readBytes()))
                                            }
                                            if (it.note.isNotEmpty()) {
                                                if (notes.isNotEmpty()) notes.append("\n")
                                                notes.append(if (snapshot.size > 1) "${i + 1}. ${it.note}" else it.note)
                                            }
                                        }
                                        if (crashDump.isNotBlank()) {
                                            val logName = "crash_${wantCrashPkg.substringAfterLast('.')}.txt"
                                            ids.add(api.upload(targetSid, logName, "text/plain", crashDump.toByteArray(Charsets.UTF_8)))
                                        }
                                        if (wantCtx.isNotBlank()) {
                                            if (notes.isNotEmpty()) notes.append("\n\n")
                                            notes.append(wantCtx)
                                        }
                                        api.send(targetSid, notes.toString().ifEmpty { if (hasCollage) "（见连续操作录帧拼图）" else "（见截图）" }, ids)
                                    }
                                    try {
                                        uploadAndSendFloat(sid)
                                    } catch (e: Throwable) {
                                        if (!created && api.isArchivedOrInvalidSessionError(e) && api.isSessionActive(sid) == false) {
                                            AppState.markSessionArchivedLocally(prefs, sid, sendAgentId)
                                            sid = api.createSession(sendAgentId, titleHint)
                                            created = true
                                            uploadAndSendFloat(sid)
                                        } else {
                                            throw e
                                        }
                                    }
                                    AppState.rememberAgentSession(prefs, sendAgentId, sid)
                                    FloatTargetStore.rememberChannel(prefs, FloatChannel.CHAT)
                                    api.pendingTasks()
                                }
                            }
                            sending = false
                            r.onSuccess {
                                if (bubbleAlert && !AppState.notifRunning.value) {
                                    runCatching { ReplyService.start(ctx) }
                                }
                                AppState.workingStatus.value = "$sendAgentName 处理中"
                                AppState.notifyBubble()
                                sentDone = true
                                Outbox.clear()
                                delay(600)
                                onSent("$sendAgentName 已接手", "已发送 ${snapshot.size} 条")
                            }.onFailure {
                                errorMsg = if (it is AuthExpired) "登录已失效" else "发送失败：${it.message}"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    when {
                        sentDone -> {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("已发送", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        sending -> {
                            CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("发送中…", fontSize = 15.sp)
                        }
                        channel == FloatChannel.WORK -> {
                            Text(
                                if (items.size > 1) "发到该工作 (${items.size})" else "发到该工作",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        else -> {
                            Text(if (items.size > 1) "发送 ${items.size} 条" else "发送", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        previewShot?.let { (file, title) ->
            LocalFileImageOverlay(file = file, title = title, onDismiss = { previewShot = null })
        }
    }
}

@Composable
private fun ContextToggleChip(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (checked) Brand.LavenderSoft else Color.White)
            .border(0.8.dp, if (checked) Color(0xFFCFD8F0) else Brand.Border, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(if (checked) Brand.Navy else Color.Transparent)
                .border(1.2.dp, if (checked) Brand.Navy else Brand.Subtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(9.dp))
            }
        }
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
            color = if (checked) Brand.Navy else Brand.InkSoft
        )
    }
}

@Composable
private fun SheetSwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 14.sp, color = Brand.InkSoft, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Brand.Ink,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD8DCE4),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

// ==================== 3. 完成后白色悬浮气泡 ====================
@Composable
private fun CompletionBubbleOverlay(
    notice: AppState.CompletionNotice,
    onLater: () -> Unit,
    onInspect: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x26000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onLater() },
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(170)) + scaleIn(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium), initialScale = 0.88f),
            exit = fadeOut(tween(120))
        ) {
            val bubbleShape = RoundedCornerShape(24.dp)
            Column(
                Modifier
                    .width(296.dp)
                    .shadow(18.dp, bubbleShape, clip = false, ambientColor = Color(0x261B2550), spotColor = Color(0x321B2550))
                    .liquidGlassOverlay(bubbleShape, 24.dp, LiquidGlassTone.LIGHT)
                    .clip(bubbleShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(notice.agentName, notice.avatarUrl, size = 30.dp, showOnlineDot = true)
                    Spacer(Modifier.width(9.dp))
                    Text(
                        if (notice.installedPkg != null) "${notice.agentName} 已更新" else notice.agentName,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    notice.summary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = Brand.InkSoft,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brand.SurfaceAlt)
                        .padding(11.dp)
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onLater,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) { Text("稍后", color = Brand.InkSoft, fontSize = 13.5.sp) }
                    Button(
                        onClick = onInspect,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) { Text(if (notice.installedPkg != null) "打开" else "查看", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

// ==================== 4. 顶部灵动岛风格暗色状态条 ====================
@Composable
private fun TopStatusBanner(title: String, subtitle: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val statusTopDp = remember {
        val resId = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        val px = if (resId > 0) ctx.resources.getDimensionPixelSize(resId) else 0
        with(density) { px.toDp() }.coerceAtLeast(28.dp)
    }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        visible = true
        delay(2400)
        visible = false
        delay(200)
        onDone()
    }

    Box(Modifier.fillMaxWidth().padding(top = statusTopDp + 8.dp, start = 20.dp, end = 20.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(200)) { -it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(160)) { -it } + fadeOut(tween(140))
        ) {
            val bannerShape = RoundedCornerShape(999.dp)
            Row(
                Modifier
                    .shadow(14.dp, bannerShape, clip = false, ambientColor = Color(0x38000000), spotColor = Color(0x48000000))
                    .liquidGlassOverlay(bannerShape, 24.dp, LiquidGlassTone.DARK)
                    .clip(bannerShape)
                    .padding(horizontal = 15.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).background(Brand.Lavender, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        subtitle,
                        color = Color(0xFF9AA2B4),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 128.dp)
                    )
                }
            }
        }
    }
}
