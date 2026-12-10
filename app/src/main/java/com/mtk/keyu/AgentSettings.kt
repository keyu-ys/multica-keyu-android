package com.mtk.keyu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val AmberDot = Color(0xFFD97706)
private val AmberSoft = Color(0xFFFFF7ED)
private val AmberBorder = Color(0xFFFAD8B4)
private val AmberInk = Color(0xFF9A4D00)
private val SheetCanvas = Color(0xFFF6F7FA)

/** 顶部模型胶囊精炼文案：去掉冗余前缀，紧凑呈现模型 + 思考深度/极速档位。 */
fun agentModelSummary(agent: Agent?): String {
    if (agent == null) return "设置"
    val shortModel = shortModelName(agent.model)
    val parts = mutableListOf(shortModel)
    if (agent.thinkingLevel.isNotBlank()) {
        parts.add(shortThinkingBadge(agent.thinkingLevel))
    }
    if (agent.serviceTier.equals("priority", ignoreCase = true)) {
        parts.add("Fast")
    }
    return parts.joinToString(" · ")
}

fun shortModelName(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return "默认模型"
    val afterSlash = clean.substringAfterLast('/')
    return afterSlash
        .removePrefix("gemini-4-")
        .removePrefix("gemini-3-")
        .removePrefix("claude-")
        .ifEmpty { afterSlash }
}

private fun shortThinkingBadge(level: String): String = when (level.lowercase()) {
    "off" -> "关"
    "minimal" -> "极简"
    "low" -> "低"
    "medium" -> "中"
    "high" -> "高"
    "xhigh" -> "超高"
    "max" -> "Max"
    "ultra" -> "Ultra"
    else -> level
}

private fun thinkingLabelCn(level: String, fallback: String = ""): String = when (level.lowercase()) {
    "" -> "默认"
    "off" -> "关闭"
    "minimal" -> "极简"
    "low" -> "低"
    "medium" -> "中"
    "high" -> "高"
    "xhigh" -> "超高"
    "max" -> "Max"
    "ultra" -> "Ultra"
    else -> fallback.ifEmpty { level }
}

private fun serviceTierLabelCn(tierId: String, fallback: String = ""): String = when (tierId.lowercase()) {
    "" -> "跟随本地"
    "default" -> "标准"
    "priority" -> "极速 Fast"
    else -> fallback.ifEmpty { tierId }
}

private fun providerDisplayName(provider: String): String = when (provider.lowercase()) {
    "antigravity" -> "Antigravity"
    "codex" -> "Codex"
    "claude" -> "Claude Code"
    "cursor" -> "Cursor"
    "opencode" -> "OpenCode"
    "openclaw" -> "OpenClaw"
    "pi" -> "Pi"
    "kimi" -> "Kimi"
    "qwenpaw" -> "QwenPaw"
    "qoder", "qoder_cloud" -> "Qoder"
    "copilot" -> "Copilot"
    "hermes" -> "Hermes"
    else -> provider.ifEmpty { "Runtime" }
}

private fun providerShortTabLabel(provider: String): String = when (provider.lowercase()) {
    "antigravity" -> "Antigravity"
    "codex" -> "Codex"
    "claude" -> "Claude"
    "cursor" -> "Cursor"
    "opencode" -> "OpenCode"
    "openclaw" -> "OpenClaw"
    "pi" -> "Pi"
    "kimi" -> "Kimi"
    "qwenpaw" -> "QwenPaw"
    "qoder", "qoder_cloud" -> "Qoder"
    "copilot" -> "Copilot"
    "hermes" -> "Hermes"
    else -> provider.ifEmpty { "默认" }
}

private fun fallbackThinkingOptions(provider: String): List<RuntimeThinkingOption> = when (provider.lowercase()) {
    "claude" -> listOf("low", "medium", "high", "xhigh", "max").map { RuntimeThinkingOption(it, thinkingLabelCn(it)) }
    "codex" -> listOf("low", "medium", "high", "xhigh", "max").map { RuntimeThinkingOption(it, thinkingLabelCn(it)) }
    "pi" -> listOf("off", "minimal", "low", "medium", "high", "xhigh", "max").map { RuntimeThinkingOption(it, thinkingLabelCn(it)) }
    else -> emptyList()
}

private fun fallbackServiceTierOptions(provider: String): List<RuntimeServiceTierOption> = when (provider.lowercase()) {
    "codex" -> listOf(
        RuntimeServiceTierOption("default", "标准"),
        RuntimeServiceTierOption("priority", "极速 Fast")
    )
    else -> emptyList()
}

/** 聊天页第二行右侧极简设置入口：不展示模型文字，正常在线态零多余角标，仅在运行环境离线/未绑定时给极轻小圆点提示。 */
@Composable
fun AgentSettingsIconButton(
    agent: Agent,
    runtime: AgentRuntime?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glassBackdrop: LiquidGlassBackdropState? = null,
    glassScrollTick: (() -> Int)? = null,
    glassContentVersion: Int = 0,
    naked: Boolean = false,
) {
    val warnDot = when {
        !agent.runtimeBound || agent.runtimeId.isEmpty() -> Brand.Danger
        runtime != null && !runtime.isOnline -> AmberDot
        else -> null
    }
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(if (naked) 34.dp else 32.dp)
            .then(
                when {
                    naked -> Modifier.clip(shape)
                    glassBackdrop != null -> Modifier
                        .shadow(3.5.dp, shape, clip = false, ambientColor = Color(0x121B2550), spotColor = Color(0x181B2550))
                        .liquidGlassSurface(
                            backdrop = glassBackdrop,
                            shape = shape,
                            cornerRadiusDp = 16.dp,
                            style = LiquidGlassStyle.ORB,
                            scrollTick = glassScrollTick,
                            contentVersion = glassContentVersion
                        )
                        .clip(shape)
                    else -> Modifier
                        .shadow(
                            elevation = 2.dp,
                            shape = shape,
                            ambientColor = Brand.CardAmbient,
                            spotColor = Brand.CardSpot
                        )
                        .clip(shape)
                        .background(Color.White)
                        .border(0.5.dp, Color(0x10181E3E), shape)
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        AppIcons.Sliders(
            tint = when {
                naked -> if (agent.isOwner) Brand.InkSoft else Brand.Muted
                glassBackdrop != null -> if (agent.isOwner) Brand.InkSoft else Brand.Muted
                agent.isOwner -> Brand.Muted
                else -> Brand.Subtle
            },
            size = if (naked) 17.dp else 15.dp
        )
        if (warnDot != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(warnDot)
            )
        }
    }
}

/**
 * 精致原生「智能体基础设置与信息」半屏抽屉：
 * - 核心轻量调参：同机执行引擎（仅限当前机器已装服务商如 Antigravity / Claude / Codex，不跨机迁移）、
 *   模型、思考深度（按引擎/模型动态显隐）、响应速度（Codex 专属）、并发上限与调用权限；
 * - 完整信息查阅：系统提示词（默认 Markdown 预览，支持切换源码与复制全文）、简介、已绑定技能；
 * - 非本人拥有的共享智能体自动切只读态，仅查阅不误改。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AgentSettingsSheet(
    api: Api,
    agent: Agent,
    runtimes: List<AgentRuntime>,
    onDismiss: () -> Unit,
    onSaved: (Agent) -> Unit,
    onRuntimesRefreshed: (List<AgentRuntime>) -> Unit,
    onAuthExpired: () -> Unit,
    onAgentPatched: (Agent) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val canEdit = agent.isOwner

    var draftRuntimeId by remember(agent.id) { mutableStateOf(agent.runtimeId) }
    var draftModel by remember(agent.id) { mutableStateOf(agent.model) }
    var draftThinking by remember(agent.id) { mutableStateOf(agent.thinkingLevel) }
    var draftTier by remember(agent.id) { mutableStateOf(agent.serviceTier) }
    var draftConc by remember(agent.id) { mutableIntStateOf(agent.maxConcurrentTasks.coerceIn(1, 50)) }
    // null 表示保持原状（例如原为指定成员），Boolean 表示切换为 仅自己(false) / 全工作区(true)
    var draftPermWs by remember(agent.id) {
        mutableStateOf(
            when {
                agent.permissionMode == "private" -> false
                agent.permissionWorkspaceWide -> true
                else -> null
            }
        )
    }
    var permTouched by remember(agent.id) { mutableStateOf(false) }

    var modelExpanded by remember(agent.id) { mutableStateOf(false) }
    var modelQuery by remember(agent.id, draftRuntimeId) { mutableStateOf("") }
    var customModelOpen by remember(agent.id) { mutableStateOf(false) }
    var customModelText by remember(agent.id) { mutableStateOf("") }
    var providerSwitchNotice by remember(agent.id) { mutableStateOf(false) }
    var showPromptDialog by remember(agent.id) { mutableStateOf(false) }

    var catalog by remember(draftRuntimeId) {
        mutableStateOf(AppState.runtimeModelsCache[draftRuntimeId])
    }
    var loadingCatalog by remember(draftRuntimeId) { mutableStateOf(false) }
    var saving by remember(agent.id) { mutableStateOf(false) }
    var saveError by remember(agent.id) { mutableStateOf("") }

    // 打开时静默刷新运行环境列表（确保同机引擎与在线状态实时）
    LaunchedEffect(agent.id) {
        io { api.runtimes() }
            .onSuccess { onRuntimesRefreshed(it) }
            .onFailure { if (it is AuthExpired) onAuthExpired() }
    }

    // 拉取当前选中引擎的模型目录（有缓存先显示，无缓存自动探测）
    fun loadCatalog(targetRtId: String, force: Boolean) {
        if (targetRtId.isEmpty()) return
        loadingCatalog = true
        scope.launch {
            try {
                io { api.runtimeModels(targetRtId, force = force) }
                    .onSuccess { res ->
                        if (targetRtId == draftRuntimeId) catalog = res
                    }
                    .onFailure { e ->
                        if (e is AuthExpired) onAuthExpired()
                        else if (targetRtId == draftRuntimeId && catalog == null) {
                            catalog = RuntimeModelCatalog(targetRtId, status = "failed", supported = true, error = e.message ?: "加载失败")
                        }
                    }
            } finally {
                loadingCatalog = false
            }
        }
    }

    LaunchedEffect(draftRuntimeId) {
        if (draftRuntimeId.isNotEmpty() && AppState.runtimeModelsCache[draftRuntimeId] == null) {
            loadCatalog(draftRuntimeId, force = false)
        }
    }

    val originRuntime = remember(runtimes, agent.runtimeId) {
        runtimes.firstOrNull { it.id == agent.runtimeId }
    }
    val currentRuntime = remember(runtimes, draftRuntimeId) {
        runtimes.firstOrNull { it.id == draftRuntimeId }
    }
    // 严格锁定在同一台机器（同一 daemon_id，无 daemon_id 时退化为同 hostLabel）：
    // 只允许在同一台机器上切换不同服务商（如 Antigravity ↔ Claude Code ↔ Codex），绝不跨机迁移。
    val sameMachineRuntimes = remember(runtimes, originRuntime, agent.runtimeId) {
        if (originRuntime == null) emptyList()
        else {
            val anchorDaemon = originRuntime.daemonId
            val anchorHost = originRuntime.hostLabel
            runtimes
                .filter { rt ->
                    val sameMachine = when {
                        anchorDaemon.isNotEmpty() && rt.daemonId.isNotEmpty() -> rt.daemonId == anchorDaemon
                        anchorHost.isNotEmpty() && rt.hostLabel.isNotEmpty() -> rt.hostLabel.equals(anchorHost, ignoreCase = true)
                        else -> rt.id == originRuntime.id
                    }
                    sameMachine && (rt.canUse || rt.id == agent.runtimeId)
                }
                .sortedWith(
                    compareBy<AgentRuntime> {
                        when (it.provider.lowercase()) {
                            "antigravity" -> 0
                            "claude" -> 1
                            "codex" -> 2
                            "cursor" -> 3
                            else -> 4
                        }
                    }.thenBy { it.name.lowercase() }
                )
        }
    }

    val provider = currentRuntime?.provider.orEmpty()
    val catalogModels = catalog?.models.orEmpty()

    val activeModelEntry = remember(catalogModels, draftModel) {
        if (draftModel.isNotEmpty()) catalogModels.firstOrNull { it.id == draftModel }
        else catalogModels.firstOrNull { it.isDefault }
    }

    val thinkingOptions = remember(activeModelEntry, provider, draftThinking, catalog) {
        val fromModel = activeModelEntry?.thinkingLevels.orEmpty()
        val base = when {
            fromModel.isNotEmpty() -> fromModel
            catalog != null && catalog!!.status == "completed" && catalogModels.isNotEmpty() -> emptyList()
            else -> fallbackThinkingOptions(provider)
        }
        if (draftThinking.isNotEmpty() && base.none { it.value == draftThinking }) {
            base + RuntimeThinkingOption(draftThinking, thinkingLabelCn(draftThinking))
        } else base
    }

    val serviceTierOptions = remember(activeModelEntry, provider, draftTier, catalog) {
        val out = mutableListOf<RuntimeServiceTierOption>()
        if (activeModelEntry != null) {
            if (activeModelEntry.supportsExplicitStandardTier) {
                out.add(RuntimeServiceTierOption("default", "标准"))
            }
            activeModelEntry.serviceTiers.forEach { t ->
                if (out.none { it.id == t.id }) out.add(t)
            }
        } else if (catalog == null || catalog!!.status != "completed" || catalogModels.isEmpty()) {
            out.addAll(fallbackServiceTierOptions(provider))
        } else if (provider.equals("codex", ignoreCase = true)) {
            if (catalogModels.any { it.supportsExplicitStandardTier }) {
                out.add(RuntimeServiceTierOption("default", "标准"))
            }
        }
        if (draftTier.isNotEmpty() && out.none { it.id == draftTier }) {
            out.add(RuntimeServiceTierOption(draftTier, serviceTierLabelCn(draftTier)))
        }
        out
    }

    val isDirty = canEdit && (
        draftRuntimeId != agent.runtimeId ||
            draftModel != agent.model ||
            draftThinking != agent.thinkingLevel ||
            draftTier != agent.serviceTier ||
            draftConc != agent.maxConcurrentTasks ||
            (permTouched && draftPermWs != null && (
                (draftPermWs == false && agent.permissionMode != "private") ||
                    (draftPermWs == true && !(agent.permissionMode == "public_to" && agent.permissionWorkspaceWide))
                ))
        )

    fun resetDraft() {
        draftRuntimeId = agent.runtimeId
        draftModel = agent.model
        draftThinking = agent.thinkingLevel
        draftTier = agent.serviceTier
        draftConc = agent.maxConcurrentTasks.coerceIn(1, 50)
        draftPermWs = when {
            agent.permissionMode == "private" -> false
            agent.permissionWorkspaceWide -> true
            else -> null
        }
        permTouched = false
        providerSwitchNotice = false
        saveError = ""
    }

    fun selectSameMachineRuntime(target: AgentRuntime) {
        if (!canEdit || target.id == draftRuntimeId) return
        val prevProvider = currentRuntime?.provider.orEmpty()
        draftRuntimeId = target.id
        if (!prevProvider.equals(target.provider, ignoreCase = true)) {
            draftModel = ""
            draftThinking = ""
            draftTier = ""
            customModelOpen = false
            providerSwitchNotice = true
            modelExpanded = true
        }
    }

    fun applyChanges() {
        if (!canEdit || !isDirty || saving) return
        saving = true
        saveError = ""
        scope.launch {
            try {
                val rtChanged = draftRuntimeId != agent.runtimeId
                val nextRt = if (rtChanged) draftRuntimeId else null
                val nextModel = if (draftModel != agent.model || rtChanged) draftModel else null
                val nextThinking = if (draftThinking != agent.thinkingLevel || (rtChanged && agent.thinkingLevel.isNotEmpty())) draftThinking else null
                val nextTier = if (draftTier != agent.serviceTier || (rtChanged && agent.serviceTier.isNotEmpty())) draftTier else null
                val nextConc = if (draftConc != agent.maxConcurrentTasks) draftConc else null
                val nextPerm = if (permTouched && draftPermWs != null) draftPermWs else null

                io {
                    api.updateAgent(
                        agentId = agent.id,
                        runtimeId = nextRt,
                        model = nextModel,
                        thinkingLevel = nextThinking,
                        serviceTier = nextTier,
                        maxConcurrentTasks = nextConc,
                        permissionWorkspaceWide = nextPerm,
                    )
                }.onSuccess { updated ->
                    // 设置底板仍开着，用系统提示避免被遮罩压暗
                    Toast.makeText(ctx, "已保存 ${updated.name} 配置", Toast.LENGTH_SHORT).show()
                    onSaved(updated)
                }.onFailure { e ->
                    if (e is AuthExpired) {
                        onDismiss()
                        onAuthExpired()
                    } else {
                        saveError = e.message?.removePrefix("HTTP 400 ")?.removePrefix("HTTP 403 ") ?: "保存失败，请重试"
                    }
                }
            } finally {
                saving = false
            }
        }
    }

    val selectedModelLabel = remember(draftModel, catalogModels) {
        if (draftModel.isEmpty()) {
            val def = catalogModels.firstOrNull { it.isDefault }
            if (def != null) "跟随默认（${shortModelName(def.id)}）" else "跟随默认"
        } else {
            catalogModels.firstOrNull { it.id == draftModel }?.label?.ifEmpty { draftModel } ?: draftModel
        }
    }

    val view = LocalView.current
    val density = LocalDensity.current
    val enterAnim = remember { Animatable(0f) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var drawerWidthPx by remember { mutableFloatStateOf(with(density) { 332.dp.toPx() }) }
    var dismissing by remember { mutableStateOf(false) }
    var horizontalChildLocked by remember { mutableStateOf(false) }
    val dismissThresholdPx = with(density) { 64.dp.toPx() }

    fun dismissSmooth() {
        if (saving || dismissing) return
        dismissing = true
        scope.launch {
            enterAnim.animateTo(0f, tween(175))
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        enterAnim.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 460f))
    }

    Dialog(
        onDismissRequest = { dismissSmooth() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        val dragRatio = (dragOffsetPx / drawerWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val scrimAlpha = (0.34f * enterAnim.value * (1f - dragRatio)).coerceIn(0f, 0.36f)
        val translateX = ((1f - enterAnim.value) * drawerWidthPx + dragOffsetPx).coerceAtLeast(0f)

        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0C0D10).copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissSmooth() }
                )
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.82f)
                    .widthIn(max = 332.dp)
                    .onSizeChanged { if (it.width > 0) drawerWidthPx = it.width.toFloat() }
                    .offset { IntOffset(translateX.roundToInt(), 0) }
                    .shadow(20.dp, RectangleShape, clip = false, ambientColor = Color(0x280C0F18), spotColor = Color(0x360C0F18))
                    .background(SheetCanvas)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .draggable(
                        orientation = Orientation.Horizontal,
                        enabled = !horizontalChildLocked && !saving && !dismissing,
                        state = rememberDraggableState { delta ->
                            if (!horizontalChildLocked && !saving && !dismissing) {
                                dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
                            }
                        },
                        onDragStopped = { velocity ->
                            if (!saving && (dragOffsetPx > dismissThresholdPx || (dragOffsetPx > 16f && velocity > 700f))) {
                                view.tickHaptic()
                                dismissSmooth()
                            } else if (dragOffsetPx > 0f) {
                                scope.launch {
                                    val anim = Animatable(dragOffsetPx)
                                    anim.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 520f)) {
                                        dragOffsetPx = value
                                    }
                                }
                            }
                        }
                    )
            ) {
                // 纯白右侧抽屉顶栏：聚焦当前智能体
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                AgentAvatar(agent = agent, fallbackName = agent.name, size = 40.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            agent.name,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!canEdit) {
                            Spacer(Modifier.width(6.dp))
                            MicroTag("共享", Brand.Surface, Brand.Muted)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    val statusDot = when {
                        !agent.runtimeBound || draftRuntimeId.isEmpty() -> Brand.Danger
                        currentRuntime == null -> Brand.Subtle
                        currentRuntime.isOnline -> Brand.Success
                        else -> AmberDot
                    }
                    val shortRtName = currentRuntime?.let {
                        providerDisplayName(it.provider).ifEmpty { it.name }
                    }.orEmpty()
                    val statusText = when {
                        !agent.runtimeBound || draftRuntimeId.isEmpty() -> "未绑定运行环境"
                        currentRuntime == null -> "运行环境加载中"
                        currentRuntime.isOnline -> "$shortRtName · 在线"
                        else -> "$shortRtName · 离线"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.5.dp).clip(CircleShape).background(statusDot))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            statusText,
                            fontSize = 12.sp,
                            color = Brand.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Brand.Surface)
                        .clickable(enabled = !saving && !dismissing) { dismissSmooth() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(16.dp))
                }
            }
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

            // 分组卡片滚动主体
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!canEdit) {
                    NoticeBanner(
                        bg = Brand.LavenderSoft,
                        border = Color(0xFFDCE2F2),
                        tint = Brand.Navy,
                        text = "由同事维护 · 可查阅配置与系统提示词，暂不支持修改"
                    )
                } else if (currentRuntime != null && !currentRuntime.isOnline) {
                    NoticeBanner(
                        bg = AmberSoft,
                        border = AmberBorder,
                        tint = AmberInk,
                        text = "当前服务商离线，可在下方切换同机其他在线服务商或检查电脑后台服务"
                    )
                }

                if (providerSwitchNotice) {
                    NoticeBanner(
                        bg = Brand.LavenderSoft,
                        border = Color(0xFFDCE2F2),
                        tint = Brand.Navy,
                        text = "已切换到 ${providerDisplayName(provider)}，可选择具体模型或直接使用默认模型"
                    )
                }

                // ---- 分组一：引擎与模型 ----
                SheetGroupLabel("引擎与模型")
                SheetCard {
                    // 0. 同机服务商 / 引擎切换（仅展示当前机器已安装的服务商，不跨机迁移）
                    if (sameMachineRuntimes.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RowLead { AppIcons.ServerLink(Brand.InkSoft, ROW_ICON) }
                                Text("服务商", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink)
                                Spacer(Modifier.width(10.dp))
                                val host = originRuntime?.hostLabel.orEmpty()
                                Text(
                                    host,
                                    fontSize = 11.5.sp,
                                    color = Brand.Subtle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            val rtItems = remember(sameMachineRuntimes) {
                                sameMachineRuntimes.map { rt ->
                                    TrackSegmentItem(
                                        key = rt.id,
                                        label = providerShortTabLabel(rt.provider),
                                        dotColor = if (rt.isOnline) Brand.Success else AmberDot,
                                    )
                                }
                            }
                            ScrollableSpringTrack(
                                items = rtItems,
                                selectedKey = draftRuntimeId,
                                enabled = canEdit,
                                onSelect = { targetId ->
                                    sameMachineRuntimes.firstOrNull { it.id == targetId }?.let(::selectSameMachineRuntime)
                                },
                                onHorizontalDragLock = { locked -> horizontalChildLocked = locked }
                            )
                        }
                        CardDivider()
                    } else if (currentRuntime != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RowLead { AppIcons.ServerLink(Brand.InkSoft, ROW_ICON) }
                            Text("服务商", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, maxLines = 1, softWrap = false)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "${providerDisplayName(currentRuntime.provider)} · ${currentRuntime.hostLabel.ifEmpty { currentRuntime.name }}",
                                fontSize = 12.5.sp,
                                color = Brand.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        CardDivider()
                    }

                    // 1. 模型行
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .pressOutset { modelExpanded = !modelExpanded }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RowLead { AppIcons.Sliders(Brand.InkSoft, ROW_ICON) }
                        Text("模型", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, maxLines = 1, softWrap = false)
                        Spacer(Modifier.width(10.dp))
                        if (loadingCatalog && catalogModels.isEmpty()) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.6.dp, color = Brand.Navy)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            selectedModelLabel,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Navy,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            if (modelExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            null,
                            tint = Brand.Subtle,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = modelExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(Modifier.padding(top = 12.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    when {
                                        loadingCatalog -> "正在从运行环境拉取模型目录…"
                                        catalog?.supported == false -> "当前引擎由本地配置托管模型"
                                        catalogModels.isNotEmpty() -> "共 ${catalogModels.size} 个可用模型"
                                        !catalog?.error.isNullOrEmpty() -> "未获取到在线目录，可手动填写"
                                        else -> "可选模型"
                                    },
                                    fontSize = 11.5.sp,
                                    color = Brand.Muted
                                )
                                if (draftRuntimeId.isNotEmpty()) {
                                    Text(
                                        if (loadingCatalog) "刷新中" else "刷新目录",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (loadingCatalog) Brand.Subtle else Brand.Navy,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .clickable(enabled = !loadingCatalog) { loadCatalog(draftRuntimeId, force = true) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (catalogModels.size >= 8) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Brand.Surface)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppIcons.Search(Brand.Subtle, 14.dp)
                                    Spacer(Modifier.width(7.dp))
                                    Box(Modifier.weight(1f)) {
                                        if (modelQuery.isEmpty()) Text("筛选模型…", fontSize = 12.5.sp, color = Brand.Subtle)
                                        BasicTextField(
                                            value = modelQuery,
                                            onValueChange = { modelQuery = it },
                                            singleLine = true,
                                            textStyle = TextStyle(fontSize = 12.5.sp, color = Brand.Ink),
                                            cursorBrush = SolidColor(Brand.Ink),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (modelQuery.isNotEmpty()) {
                                        Icon(Icons.Default.Close, "清空", tint = Brand.Subtle, modifier = Modifier.pressOutset(5.dp, 5.dp, CircleShape) { modelQuery = "" }.size(14.dp))
                                    }
                                }
                            }

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 288.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brand.SurfaceAlt)
                                    .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                                    .verticalScroll(rememberScrollState())
                            ) {
                                val mq = modelQuery.trim()
                                if (mq.isEmpty()) {
                                    val defModel = catalogModels.firstOrNull { it.isDefault }
                                    ModelRadioRow(
                                        title = "跟随运行环境默认",
                                        subtitle = defModel?.let { "当前默认：${it.id}" } ?: "不指定模型，交由运行环境决定",
                                        selected = draftModel.isEmpty(),
                                        enabled = canEdit,
                                        badge = null,
                                        onClick = {
                                            draftModel = ""
                                            providerSwitchNotice = false
                                            modelExpanded = false
                                        }
                                    )
                                }

                                val displayModels = remember(catalogModels, draftModel, mq) {
                                    val base = if (draftModel.isNotEmpty() && catalogModels.none { it.id == draftModel }) {
                                        listOf(RuntimeModelOption(draftModel, draftModel)) + catalogModels
                                    } else catalogModels
                                    if (mq.isEmpty()) base else base.filter {
                                        it.id.contains(mq, ignoreCase = true) || it.label.contains(mq, ignoreCase = true)
                                    }
                                }
                                displayModels.forEachIndexed { idx, m ->
                                    if (mq.isEmpty() || idx > 0) {
                                        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 12.dp))
                                    }
                                    ModelRadioRow(
                                        title = m.label.ifEmpty { m.id },
                                        subtitle = if (m.label.isNotEmpty() && !m.label.equals(m.id, ignoreCase = true)) m.id else "",
                                        selected = draftModel == m.id,
                                        enabled = canEdit,
                                        badge = if (m.isDefault) "默认" else null,
                                        onClick = {
                                            draftModel = m.id
                                            providerSwitchNotice = false
                                            if (m.thinkingLevels.isNotEmpty() && draftThinking.isNotEmpty() &&
                                                m.thinkingLevels.none { it.value == draftThinking }
                                            ) {
                                                draftThinking = ""
                                            }
                                            if (m.thinkingLevels.isEmpty() && catalog?.status == "completed" && draftThinking.isNotEmpty()) {
                                                draftThinking = ""
                                            }
                                            modelExpanded = false
                                        }
                                    )
                                }

                                if (canEdit) {
                                    HorizontalDivider(color = Brand.Border, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 12.dp))
                                    if (!customModelOpen) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    customModelText = draftModel
                                                    customModelOpen = true
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("手动输入模型 ID", fontSize = 13.sp, color = Brand.Navy, fontWeight = FontWeight.Medium)
                                            AppIcons.ChevronRight(Brand.Subtle, 15.dp)
                                        }
                                    } else {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .height(36.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(Color.White)
                                                    .border(0.7.dp, Brand.Border, RoundedCornerShape(9.dp))
                                                    .padding(horizontal = 10.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                if (customModelText.isEmpty()) {
                                                    Text("输入模型 ID，留空即跟随默认", fontSize = 12.5.sp, color = Brand.Subtle)
                                                }
                                                BasicTextField(
                                                    value = customModelText,
                                                    onValueChange = { customModelText = it.trim() },
                                                    singleLine = true,
                                                    textStyle = TextStyle(fontSize = 13.sp, color = Brand.Ink, fontFamily = FontFamily.Monospace),
                                                    cursorBrush = SolidColor(Brand.Ink),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                            Text(
                                                "确定",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(Brand.Ink)
                                                    .clickable {
                                                        draftModel = customModelText.trim()
                                                        customModelOpen = false
                                                        providerSwitchNotice = false
                                                        modelExpanded = false
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. 思考深度（按引擎/模型能力动态显隐）
                    if (thinkingOptions.isNotEmpty()) {
                        CardDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RowLead { AppIcons.Gauge(Brand.InkSoft, ROW_ICON) }
                                Text("思考深度", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink)
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    if (draftThinking.isEmpty()) "跟随默认" else thinkingLabelCn(draftThinking),
                                    fontSize = 12.sp,
                                    color = Brand.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            val segItems = remember(thinkingOptions) {
                                listOf(TrackSegmentItem("", "默认")) + thinkingOptions.map {
                                    TrackSegmentItem(it.value, thinkingLabelCn(it.value, it.label))
                                }
                            }
                            ScrollableSpringTrack(
                                items = segItems,
                                selectedKey = draftThinking,
                                enabled = canEdit,
                                onSelect = { draftThinking = it },
                                onHorizontalDragLock = { locked -> horizontalChildLocked = locked }
                            )
                        }
                    }

                    // 3. 响应速度（仅 Codex 支持时显示）
                    if (serviceTierOptions.isNotEmpty()) {
                        CardDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                RowLead { AppIcons.Bolt(Brand.InkSoft, ROW_ICON) }
                                Text("响应速度", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
                            }
                            val tierItems = remember(serviceTierOptions) {
                                listOf(TrackSegmentItem("", "跟随本地")) + serviceTierOptions.map {
                                    TrackSegmentItem(it.id, serviceTierLabelCn(it.id, it.name))
                                }
                            }
                            ScrollableSpringTrack(
                                items = tierItems,
                                selectedKey = draftTier,
                                enabled = canEdit,
                                onSelect = { draftTier = it },
                                onHorizontalDragLock = { locked -> horizontalChildLocked = locked }
                            )
                        }
                    }
                }

                // ---- 分组：技能与工具（从工作区库里选用技能 / MCP，即时生效） ----
                AgentToolsSection(
                    api = api,
                    agent = agent,
                    canEdit = canEdit,
                    onAuthExpired = onAuthExpired,
                    onSkillsChanged = { list ->
                        onAgentPatched(agent.copy(skills = list.map { AgentSkillRef(it.id, it.name, it.description, it.enabled) }))
                    }
                )

                // ---- 分组二：智能体基础信息与提示词（查阅 + 轻量权限/并发） ----
                SheetGroupLabel("基础信息与提示词")
                SheetCard {
                    // 1. 系统提示词（摘要去除粗体/井号噪声；点击打开默认 Markdown 预览全文页）
                    val hasPrompt = agent.instructions.isNotBlank()
                    val promptPreview = remember(agent.instructions) {
                        agent.instructions
                            .replace(Regex("(?m)^#{1,6}\\s+"), "")
                            .replace("**", "")
                            .replace("`", "")
                            .trim()
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .pressOutset(enabled = hasPrompt) { showPromptDialog = true }
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RowLead { AppIcons.DocLines(Brand.InkSoft, ROW_ICON) }
                            Text("系统提示词", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
                            if (hasPrompt) {
                                Text("查看全文", fontSize = 12.5.sp, color = Brand.Navy, fontWeight = FontWeight.Medium)
                                AppIcons.ChevronRight(Brand.Navy, 15.dp)
                            } else {
                                Text("未配置", fontSize = 12.5.sp, color = Brand.Subtle)
                            }
                        }
                        if (hasPrompt) {
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(Brand.SurfaceAlt)
                                    .border(0.6.dp, Brand.Border, RoundedCornerShape(11.dp))
                                    .padding(horizontal = 11.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    promptPreview,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.5.sp,
                                    color = Brand.InkSoft,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 2. 简介（有值时展示）
                    if (agent.desc.isNotBlank()) {
                        CardDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RowLead { AppIcons.Info(Brand.InkSoft, ROW_ICON) }
                                Text("简介", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink)
                            }
                            SelectionContainer {
                                Text(agent.desc, fontSize = 13.5.sp, lineHeight = 19.5.sp, color = Brand.InkSoft, modifier = Modifier.padding(start = ROW_ICON + ROW_GAP))
                            }
                        }
                    }

                    // 4. 并发任务上限
                    CardDivider()
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RowLead { AppIcons.Layers(Brand.InkSoft, ROW_ICON) }
                        Text("并发上限", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
                        if (canEdit) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brand.Surface)
                                    .border(0.6.dp, Brand.Border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 4.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StepperBtn("−", enabled = draftConc > 1) { draftConc = (draftConc - 1).coerceAtLeast(1) }
                                Text(
                                    "$draftConc",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Ink,
                                    modifier = Modifier.widthIn(min = 28.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                StepperBtn("+", enabled = draftConc < 50) { draftConc = (draftConc + 1).coerceAtMost(50) }
                            }
                        } else {
                            Text("$draftConc 个", fontSize = 13.5.sp, color = Brand.Muted, fontWeight = FontWeight.Medium)
                        }
                    }

                    // 5. 调用权限
                    CardDivider()
                    if (canEdit && draftPermWs == null) {
                        // 3 态（含「指定成员」）自动折行全宽展示，避免窄抽屉挤压左侧标题
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RowLead { AppIcons.ShieldCheck(Brand.InkSoft, ROW_ICON) }
                                Text("调用权限", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
                                Text("指定成员", fontSize = 12.sp, color = Brand.Muted)
                            }
                            SegmentedTrack(
                                items = listOf("private" to "仅自己", "members" to "指定成员", "workspace" to "全工作区"),
                                selectedKey = "members",
                                enabled = true,
                                onSelect = { key ->
                                    when (key) {
                                        "private" -> { draftPermWs = false; permTouched = true }
                                        "workspace" -> { draftPermWs = true; permTouched = true }
                                    }
                                }
                            )
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RowLead { AppIcons.ShieldCheck(Brand.InkSoft, ROW_ICON) }
                            Text("调用权限", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
                            if (canEdit) {
                                val permKey = if (draftPermWs == true) "workspace" else "private"
                                Box(Modifier.width(142.dp)) {
                                    SegmentedTrack(
                                        items = listOf("private" to "仅自己", "workspace" to "全工作区"),
                                        selectedKey = permKey,
                                        enabled = true,
                                        onSelect = { key ->
                                            when (key) {
                                                "private" -> { draftPermWs = false; permTouched = true }
                                                "workspace" -> { draftPermWs = true; permTouched = true }
                                            }
                                        }
                                    )
                                }
                            } else {
                                val label = when {
                                    agent.permissionMode == "private" -> "仅拥有者"
                                    agent.permissionWorkspaceWide -> "全工作区"
                                    else -> "指定成员"
                                }
                                Text(label, fontSize = 13.5.sp, color = Brand.Muted, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(if (isDirty) 6.dp else 12.dp))
            }

            // 固定底部导航栏安全区：滚动视口始终收口在系统手势横条之上，杜绝手势条压穿「调用权限」等底部行
            if (!isDirty && saveError.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(SheetCanvas)
                        .windowInsetsBottomHeight(WindowInsets.navigationBars.union(WindowInsets.ime))
                )
            }

            // 底部高对比保存条（有改动时顺滑滑入）
            AnimatedVisibility(
                visible = isDirty || saveError.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                ) {
                    HorizontalDivider(color = Brand.Border, thickness = 0.6.dp)
                    if (saveError.isNotEmpty()) {
                        Text(
                            saveError,
                            fontSize = 12.sp,
                            color = Brand.Danger,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "仅对新消息生效",
                            fontSize = 12.sp,
                            color = Brand.Muted,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "还原",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.InkSoft,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brand.Surface)
                                .clickable(enabled = !saving) { resetDraft() }
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (saving) Color(0xFF444955) else Brand.Ink)
                                .clickable(enabled = !saving && isDirty) { applyChanges() }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (saving) {
                                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.8.dp, color = Color.White)
                            }
                            Text(
                                if (saving) "保存中…" else "应用更改",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
            }
        }
    }

    if (showPromptDialog) {
        PromptReaderDialog(
            api = api,
            agentName = agent.name,
            prompt = agent.instructions,
            onDismiss = { showPromptDialog = false }
        )
    }
}

/** 完整系统提示词只读查阅弹窗：默认 Markdown 排版预览，支持切换源码、划词复制与一键复制全文。 */
@Composable
private fun PromptReaderDialog(
    api: Api,
    agentName: String,
    prompt: String,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var showSource by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .systemBarsPadding()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("系统提示词", fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                    Text("$agentName · ${prompt.length} 字", fontSize = 12.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(Brand.Surface)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(false to "预览", true to "源码").forEach { (isSrc, label) ->
                        val on = showSource == isSrc
                        Text(
                            label,
                            fontSize = 11.5.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) Brand.Ink else Brand.Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (on) Color.White else Color.Transparent)
                                .clickable { showSource = isSrc }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (copied) "已复制" else "复制",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (copied) Color.White else Brand.Navy,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (copied) Brand.Navy else Brand.LavenderSoft)
                        .clickable {
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("instructions", prompt))
                            copied = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Brand.Surface)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(16.dp))
                }
            }
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                SelectionContainer {
                    if (showSource) {
                        Text(
                            prompt.trim(),
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Brand.InkSoft
                        )
                    } else {
                        Markdown(
                            text = prompt.trim(),
                            api = api
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
internal fun SheetGroupLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = Brand.Muted,
        modifier = Modifier.padding(start = 6.dp, top = 2.dp)
    )
}

@Composable
internal fun SheetCard(content: @Composable ColumnScope.() -> Unit) {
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
internal fun CardDivider() {
    HorizontalDivider(
        color = Brand.Border,
        thickness = 0.5.dp,
        modifier = Modifier.padding(vertical = 12.dp)
    )
}

@Composable
private fun NoticeBanner(bg: Color, border: Color, tint: Color, text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(0.6.dp, border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(text, fontSize = 12.5.sp, lineHeight = 18.sp, color = tint, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MicroTag(text: String, bg: Color, fg: Color) {
    Text(
        text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun ModelRadioRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    badge: String?,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Brand.LavenderSoft else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) Brand.Navy else Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!badge.isNullOrEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    MicroTag(badge, Color.White, Brand.Muted)
                }
            }
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    subtitle,
                    fontSize = 11.5.sp,
                    color = Brand.Subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (selected) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Brand.Ink),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        } else {
            Box(
                Modifier
                    .size(18.dp)
                    .border(1.2.dp, Color(0xFFCFD4DF), CircleShape)
            )
        }
    }
}

/** 精致 iOS/Linear 风格柔和分段条：纯白实色块随弹簧阻尼丝滑滑动并附轻机械触觉。 */
@Composable
private fun SegmentedTrack(
    items: List<Pair<String, String>>,
    selectedKey: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    SpringSegmentedTrack(
        items = items,
        selectedKey = selectedKey,
        enabled = enabled,
        onSelect = onSelect
    )
}

@Composable
private fun StepperBtn(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (enabled) Color.White else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) Brand.Ink else Brand.Subtle
        )
    }
}
