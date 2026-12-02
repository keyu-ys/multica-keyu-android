package com.mtk.keyu

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================
// 模型大脑视觉识别系统（原生高精度 VectorDrawable 美术资源）
// ============================================================

enum class ModelBrainKind {
    CLAUDE,
    OPENAI,
    GEMINI,
    DEEPSEEK,
    KIMI,
    QWEN,
    GLM,
    MINIMAX,
    SQUAD,
    GENERIC,
}

fun resolveModelBrain(model: String, provider: String = "", isSquad: Boolean = false): ModelBrainKind {
    if (isSquad && model.isBlank() && provider.isBlank()) return ModelBrainKind.SQUAD
    val m = model.trim().lowercase()
    val p = provider.trim().lowercase()
    return when {
        m.contains("claude") || m.contains("sonnet") || m.contains("opus") || m.contains("haiku") || m.contains("fable") || m.contains("anthropic") -> ModelBrainKind.CLAUDE
        m.contains("gpt") || m.contains("codex") || m.contains("openai") || Regex("(^|[/-])o[134]([.-]|$)").containsMatchIn(m) -> ModelBrainKind.OPENAI
        m.contains("gemini") || m.contains("google") -> ModelBrainKind.GEMINI
        m.contains("deepseek") -> ModelBrainKind.DEEPSEEK
        m.contains("kimi") || m.contains("moonshot") || Regex("(^|[/-])k[23](\\.|$|-)").containsMatchIn(m) -> ModelBrainKind.KIMI
        m.contains("qwen") || m.contains("qwq") -> ModelBrainKind.QWEN
        m.contains("glm") || m.contains("zhipu") -> ModelBrainKind.GLM
        m.contains("minimax") || m.contains("abab") -> ModelBrainKind.MINIMAX
        p.contains("claude") -> ModelBrainKind.CLAUDE
        p.contains("codex") || p.contains("openai") -> ModelBrainKind.OPENAI
        p.contains("antigravity") || p.contains("gemini") -> ModelBrainKind.GEMINI
        p.contains("kimi") -> ModelBrainKind.KIMI
        p.contains("qwen") -> ModelBrainKind.QWEN
        p.contains("deepseek") -> ModelBrainKind.DEEPSEEK
        isSquad -> ModelBrainKind.SQUAD
        else -> ModelBrainKind.GENERIC
    }
}

fun modelBrainShortLabel(model: String, provider: String = "", isSquad: Boolean = false): String {
    val clean = model.trim().substringAfterLast('/')
    val kind = resolveModelBrain(model, provider, isSquad)
    if (clean.isEmpty()) {
        return when (kind) {
            ModelBrainKind.CLAUDE -> "Claude"
            ModelBrainKind.OPENAI -> "OpenAI"
            ModelBrainKind.GEMINI -> "Gemini"
            ModelBrainKind.DEEPSEEK -> "DeepSeek"
            ModelBrainKind.KIMI -> "Kimi"
            ModelBrainKind.QWEN -> "Qwen"
            ModelBrainKind.GLM -> "GLM"
            ModelBrainKind.MINIMAX -> "MiniMax"
            ModelBrainKind.SQUAD -> "Squad"
            ModelBrainKind.GENERIC -> if (provider.isNotBlank()) provider.take(10) else ""
        }
    }
    val lower = clean.lowercase()
    return when {
        lower.startsWith("claude-") -> {
            val rest = clean.removePrefix("claude-").removePrefix("Claude-")
            val parts = rest.split('-').filter { it.isNotBlank() }
            if (parts.size >= 3 && parts[1].all { it.isDigit() } && parts[2].all { it.isDigit() }) {
                "${parts[0].replaceFirstChar { it.uppercase() }} ${parts[1]}.${parts[2]}"
            } else {
                parts.take(2).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            }
        }
        lower.startsWith("gpt-") -> {
            val parts = clean.split('-').filter { it.isNotBlank() }
            if (parts.size >= 2) "GPT-${parts[1]}" else clean.uppercase()
        }
        lower.startsWith("gemini-") -> {
            val parts = clean.split('-').filter { it.isNotBlank() }
            if (parts.size >= 2) "Gemini ${parts[1]}" else "Gemini"
        }
        lower.startsWith("deepseek-") -> {
            val parts = clean.split('-').filter { it.isNotBlank() }
            if (parts.size >= 2) "DeepSeek ${parts[1]}" else "DeepSeek"
        }
        lower.startsWith("k2") || lower.startsWith("k3") || lower.contains("kimi") -> {
            "Kimi ${clean.substringBefore('-').uppercase()}"
        }
        else -> shortModelName(clean).take(14)
    }
}

@DrawableRes
private fun brainDrawableRes(kind: ModelBrainKind): Int = when (kind) {
    ModelBrainKind.CLAUDE -> R.drawable.ic_brain_claude
    ModelBrainKind.OPENAI -> R.drawable.ic_brain_openai
    ModelBrainKind.GEMINI -> R.drawable.ic_brain_gemini
    ModelBrainKind.DEEPSEEK -> R.drawable.ic_brain_deepseek
    ModelBrainKind.KIMI -> R.drawable.ic_brain_kimi
    ModelBrainKind.QWEN -> R.drawable.ic_brain_qwen
    ModelBrainKind.GLM -> R.drawable.ic_brain_glm
    ModelBrainKind.MINIMAX -> R.drawable.ic_brain_minimax
    ModelBrainKind.SQUAD -> R.drawable.ic_brain_squad
    ModelBrainKind.GENERIC -> R.drawable.ic_brain_generic
}

private fun brainTintSurface(kind: ModelBrainKind): Color = when (kind) {
    ModelBrainKind.CLAUDE -> Color(0xFFFFF5F0)
    ModelBrainKind.OPENAI -> Color(0xFFF5F7FA)
    ModelBrainKind.GEMINI -> Color(0xFFF1F4FF)
    ModelBrainKind.DEEPSEEK -> Color(0xFFEEF4FF)
    ModelBrainKind.KIMI -> Color(0xFFF0F2FA)
    ModelBrainKind.QWEN -> Color(0xFFF4F1FF)
    ModelBrainKind.GLM -> Color(0xFFEEF3FF)
    ModelBrainKind.MINIMAX -> Color(0xFFFFF1F5)
    ModelBrainKind.SQUAD -> Color(0xFFF0F2FA)
    ModelBrainKind.GENERIC -> Color(0xFFF2F4FA)
}

/**
 * 原生高精度模型大脑徽章：加载 `res/drawable/ic_brain_*.xml` 矢量美术资源，
 * 支持白瓷浮雕外圈（席位角标）与无框行内模式（阅读区标题行）。
 */
@Composable
fun ModelBrainIcon(
    kind: ModelBrainKind,
    size: Dp = 16.dp,
    withCeramicRing: Boolean = false,
    ringBorderColor: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    if (withCeramicRing) {
        Box(
            modifier = modifier
                .size(size)
                .shadow(2.5.dp, CircleShape, ambientColor = Color(0x221B2550), spotColor = Color(0x2C1B2550))
                .clip(CircleShape)
                .background(ringBorderColor)
                .padding(1.5.dp)
                .clip(CircleShape)
                .background(brainTintSurface(kind)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(brainDrawableRes(kind)),
                contentDescription = kind.name,
                modifier = Modifier.fillMaxSize().padding(2.1.dp)
            )
        }
    } else {
        Image(
            painter = painterResource(brainDrawableRes(kind)),
            contentDescription = kind.name,
            modifier = modifier.size(size)
        )
    }
}

// ============================================================
// 领域模型与高信噪比数据提炼（去噪、去机械词、提炼可读正文）
// ============================================================

private val RT_MENTION_RE = Regex("\\[([^\\]]+)]\\(mention://(agent|squad|member|all)/([0-9a-fA-F-]+|all)\\)")
private val RT_MD_IMG_RE = Regex("!(?:file)?\\[[^\\]]*]\\([^)]*\\)")
private val RT_FENCE_RE = Regex("```[\\s\\S]*?```")
private val RT_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val RT_HEADING_RE = Regex("(?m)^\\s*#{1,6}\\s+")
private val RT_LIST_BULLET_RE = Regex("(?m)^\\s*(?:[-*+]\\s+|\\d+\\.\\s+)")
private val RT_QUOTE_RE = Regex("(?m)^\\s*>+\\s*")
private val RT_INLINE_MARK_RE = Regex("[*_~`]")
private val RT_HR_RE = Regex("(?m)^\\s*---+\\s*$")

private val OpticalCobalt = Color(0xFF3B5BFF)
private val OpticalCobaltGlow = Color(0xFF6B85FF)

data class RoundtableSeat(
    val key: String,
    val type: String,
    val id: String,
    val name: String,
    val shortRoleName: String,
    val avatarUrl: String?,
    val isHuman: Boolean,
    val isMe: Boolean,
    val isCreator: Boolean,
    val isWorking: Boolean,
    val isDone: Boolean,
    val canWhisper: Boolean,
    val brainKind: ModelBrainKind,
    val brainLabel: String,
    val angleDeg: Float,
)

data class RoundtableHop(
    val id: String,
    val entryId: String?,
    val speakerKey: String,
    val speakerName: String,
    val toKey: String?,
    val toShortName: String,
    val summary: String,
    val timeText: String,
    val weight: Float, // 0.35f..1.0f 映射底部表冠波形高度
    val isLive: Boolean = false,
)

data class MissionRibbonNode(
    val id: String,
    val identifier: String,
    val cleanLabel: String,
    val fullTitle: String,
    val status: String,
    val stage: Int?,
    val isOrigin: Boolean,
    val isCurrent: Boolean,
    val isRunning: Boolean,
)

private data class RoundtableSnapshot(
    val seats: List<RoundtableSeat>,
    val hops: List<RoundtableHop>,
    val ribbon: List<MissionRibbonNode>,
)

/**
 * 智能提炼圆周外侧短名：
 * 针对多段命名（如 `team-需求评审`、`team-代码审查`、`dev-peter-studio`），
 * 自动提取最具辨识度的角色尾词（如 `需求评审`、`代码审查`、`BUILD`、`peter`），告别千篇一律的前缀省略号。
 */
private fun deriveShortSeatLabel(rawName: String): String {
    val clean = rawName.trim()
    if (clean.length <= 5) return clean
    val segments = clean.split('-', '_', '·', '/').map { it.trim() }.filter { it.isNotEmpty() }
    if (segments.size >= 2) {
        val last = segments.last()
        if (last.equals("studio", ignoreCase = true) && segments.size >= 2) {
            val prev = segments[segments.size - 2]
            if (prev.length in 2..8) return prev
        }
        if (last.length in 2..6) return last
        if (last.length > 6) return last.take(5)
    }
    return clean.take(5)
}

/**
 * 提炼顶部任务线节点的人类可读短标题：
 * 优先提取冒号前的职责角色（如 `服务端开发`、`真机验收`、`代码审查`），不再只堆叠纯任务编号。
 */
private fun deriveMissionStageLabel(title: String, identifier: String, isOrigin: Boolean): String {
    val t = title.trim()
    if (t.isEmpty()) return identifier
    if (!isOrigin) {
        val colonIdx = t.indexOfFirst { it == '：' || it == ':' }
        if (colonIdx in 2..11) {
            val rolePart = t.substring(0, colonIdx)
                .replace(Regex("（[^）]*）|\\([^)]*\\)"), "")
                .trim()
            if (rolePart.length in 2..9) return rolePart
        }
    }
    // 去掉开头的版本号噪声，保留核心主题词
    val stripped = t.replace(Regex("^v?\\d+(?:\\.\\d+)+\\s*"), "").trim().ifEmpty { t }
    return if (stripped.length <= 8) stripped else stripped.take(7) + "…"
}

/**
 * 为下方全宽无框精读区清洗出自然舒展的段落（保留完整句意与要点分隔，去除 Markdown 符号噪声）。
 */
private fun cleanRoundtableExcerpt(raw: String, attCount: Int = 0, hasImage: Boolean = false): String {
    // 优先取 `---` 之前的结论前置区，契合工作区「结论前置」规范
    val leadPart = raw.split(RT_HR_RE).firstOrNull()?.takeIf { it.isNotBlank() } ?: raw
    val cleaned = leadPart
        .replace(RT_MENTION_RE) { "@${it.groupValues[1].removePrefix("@")}" }
        .replace(RT_MD_IMG_RE, "")
        .replace(RT_FENCE_RE, " [代码] ")
        .replace(RT_LINK_RE, "$1")
        .replace(RT_HEADING_RE, "")
        .replace(RT_QUOTE_RE, "")
        .replace(RT_LIST_BULLET_RE, " · ")
        .replace(RT_INLINE_MARK_RE, "")
        .replace(Regex("^(?:核心结论|结论)\\s*[：:]?\\s*"), "")
        .replace(Regex("\\s*\\n+\\s*"), " ")
        .replace(Regex("(?:\\s*·\\s*)+"), " · ")
        .replace(Regex("^\\s*·\\s*"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (cleaned.isNotEmpty()) {
        return if (cleaned.length <= 136) cleaned else cleaned.take(135).trimEnd() + "…"
    }
    return when {
        hasImage && attCount > 1 -> "提交了图片等 $attCount 份视觉产物"
        hasImage -> "提交了截图产物"
        attCount > 0 -> "交付了 $attCount 份附件产物"
        else -> "同步了最新进展"
    }
}

private fun rtShortTime(iso: String): String {
    if (iso.length < 16) return ""
    return runCatching {
        val inst = java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.systemDefault())
        String.format("%02d:%02d", inst.hour, inst.minute)
    }.getOrDefault("")
}

private fun rtDetail(json: String, key: String): String =
    runCatching { JSONObject(json).optString(key) }.getOrDefault("")

private fun buildRoundtableSnapshot(
    issue: IssueBrief?,
    issueId: String,
    titleHint: String,
    identifierHint: String,
    myId: String,
    myName: String,
    entries: List<TimelineEntry>,
    activeTasks: List<PendingTask>,
    liveMsgsByTask: Map<String, List<TaskMsg>>,
    children: List<ChildIssueBrief>,
    activeChildTasks: List<Pair<ChildIssueBrief, PendingTask>>,
    originChain: List<IssueBrief>,
    rootChildren: List<ChildIssueBrief>,
): RoundtableSnapshot {
    val activeAgentIds = buildSet {
        activeTasks.forEach { if (it.chatSessionId.isNotEmpty()) add(it.chatSessionId) }
        activeChildTasks.forEach { (c, t) ->
            if (t.chatSessionId.isNotEmpty()) add(t.chatSessionId)
            if (c.assigneeType == "agent" && c.assigneeId.isNotEmpty()) add(c.assigneeId)
        }
    }
    val doneAgentIds = buildSet {
        children.filter { it.status == "done" && it.assigneeType == "agent" && it.assigneeId.isNotEmpty() }
            .forEach { add(it.assigneeId) }
        rootChildren.filter { it.status == "done" && it.assigneeType == "agent" && it.assigneeId.isNotEmpty() }
            .forEach { add(it.assigneeId) }
    }

    data class RawSeat(
        val type: String,
        val id: String,
        val name: String,
        val avatarUrl: String?,
        val priority: Int,
        val isCreator: Boolean = false,
    )
    val seatMap = LinkedHashMap<String, RawSeat>()
    fun addRaw(type: String, id: String, fallbackName: String = "", fallbackAvatar: String = "", priority: Int, isCreator: Boolean = false) {
        if (id.isEmpty() || type !in setOf("member", "agent", "squad")) return
        val key = "$type:$id"
        val existing = seatMap[key]
        if (existing != null) {
            if (priority < existing.priority || (isCreator && !existing.isCreator)) {
                seatMap[key] = existing.copy(
                    priority = min(existing.priority, priority),
                    isCreator = existing.isCreator || isCreator
                )
            }
            return
        }
        val name = WorkText.actorName(type, id, fallbackName)
        val avatar = WorkText.actorAvatar(type, id, fallbackAvatar)
        seatMap[key] = RawSeat(type, id, name, avatar, priority, isCreator)
    }

    val creatorEntry = entries.firstOrNull { it.action == "created" && it.actorId.isNotEmpty() }
    val originCreatorType = originChain.firstOrNull()?.creatorType.orEmpty().ifEmpty { issue?.creatorType.orEmpty() }
        .ifEmpty { creatorEntry?.actorType.orEmpty() }
    val originCreatorId = originChain.firstOrNull()?.creatorId.orEmpty().ifEmpty { issue?.creatorId.orEmpty() }
        .ifEmpty { creatorEntry?.actorId.orEmpty() }
    if (originCreatorType == "member" && originCreatorId.isNotEmpty()) {
        addRaw("member", originCreatorId, priority = 0, isCreator = true)
    } else if (myId.isNotEmpty() && entries.any { it.actorType == "member" && it.actorId == myId }) {
        addRaw("member", myId, fallbackName = myName, priority = 0, isCreator = originCreatorId == myId)
    }

    activeAgentIds.forEach { aid -> addRaw("agent", aid, priority = 1) }
    issue?.let { if (it.assigneeId.isNotEmpty()) addRaw(it.assigneeType, it.assigneeId, priority = 2) }
    entries.asReversed().forEachIndexed { idx, e ->
        if (!e.deleted && e.actorId.isNotEmpty() && e.actorType in setOf("agent", "squad", "member")) {
            addRaw(e.actorType, e.actorId, e.actorName, e.actorAvatar, priority = 10 + idx)
        }
    }
    (children + rootChildren).forEachIndexed { idx, c ->
        if (c.assigneeId.isNotEmpty()) addRaw(c.assigneeType, c.assigneeId, priority = 100 + idx)
    }
    if (seatMap.values.none { it.type == "member" } && myId.isNotEmpty()) {
        addRaw("member", myId, fallbackName = myName, priority = 0, isCreator = false)
    }

    val orderedRaw = seatMap.values
        .sortedWith(compareBy<RawSeat> { if (it.type == "member" && (it.isCreator || it.id == myId)) 0 else 1 }.thenBy { it.priority })
        .take(8)

    val seatCount = orderedRaw.size.coerceAtLeast(1)
    val seats = orderedRaw.mapIndexed { idx, raw ->
        val angleDeg = -90f + idx * (360f / seatCount)
        val isHuman = raw.type == "member"
        val agent = when (raw.type) {
            "agent" -> AppState.agent(raw.id)
            "squad" -> AppState.squad(raw.id)?.leaderId?.takeIf { it.isNotEmpty() }?.let { AppState.agent(it) }
            else -> null
        }
        val runtime = agent?.runtimeId?.takeIf { it.isNotEmpty() }?.let { AppState.runtime(it) }
        val model = agent?.model.orEmpty()
        val provider = runtime?.provider.orEmpty()
        val brainKind = if (isHuman) ModelBrainKind.GENERIC else resolveModelBrain(model, provider, isSquad = raw.type == "squad")
        val brainLabel = if (isHuman) "" else modelBrainShortLabel(model, provider, isSquad = raw.type == "squad")
        val working = raw.type == "agent" && raw.id in activeAgentIds
        val done = !working && raw.type == "agent" && raw.id in doneAgentIds
        val canWhisper = when (raw.type) {
            "agent" -> AppState.canInvokeAgent(raw.id)
            "squad" -> AppState.squad(raw.id)?.let { s -> s.leaderId.isEmpty() || AppState.canInvokeAgent(s.leaderId) } == true
            else -> false
        }
        RoundtableSeat(
            key = "${raw.type}:${raw.id}",
            type = raw.type,
            id = raw.id,
            name = raw.name,
            shortRoleName = deriveShortSeatLabel(raw.name),
            avatarUrl = raw.avatarUrl,
            isHuman = isHuman,
            isMe = raw.type == "member" && raw.id == myId,
            isCreator = raw.isCreator,
            isWorking = working,
            isDone = done,
            canWhisper = canWhisper,
            brainKind = brainKind,
            brainLabel = brainLabel,
            angleDeg = angleDeg,
        )
    }
    val seatKeys = seats.map { it.key }.toSet()
    val fallbackSeatKey = seats.firstOrNull()?.key.orEmpty()

    // 2. 高信噪比接力棒提炼：过滤无信息量的「完成了一次执行」「状态变更」机械日志，每一格拨动都落在有价值的真实发言或关键交棒上
    val hops = mutableListOf<RoundtableHop>()
    val byId = entries.associateBy { it.id }
    val validEntries = entries.filter { !it.deleted }
    val hasAnyComments = validEntries.any { it.kind == "comment" }

    // 源头第 1 棒：展示真实任务背景说明（而非干瘪的「xxx 创建了任务」）
    val createdAct = validEntries.firstOrNull { it.action == "created" }
    val issueDesc = issue?.description.orEmpty().trim()
    if (createdAct != null && (issueDesc.isNotEmpty() || !hasAnyComments)) {
        val spKey = "${createdAct.actorType}:${createdAct.actorId}".takeIf { it in seatKeys } ?: fallbackSeatKey
        val spName = WorkText.actorName(createdAct.actorType, createdAct.actorId, createdAct.actorName)
        val assigneeKey = issue?.let { "${it.assigneeType}:${it.assigneeId}" }?.takeIf { it in seatKeys && it != spKey }
        val assigneeShort = assigneeKey?.let { ak -> seats.firstOrNull { it.key == ak }?.shortRoleName }.orEmpty()
        val originExcerpt = cleanRoundtableExcerpt(issueDesc.ifEmpty { issue?.title ?: titleHint })
        hops += RoundtableHop(
            id = "origin:${createdAct.id}",
            entryId = createdAct.id,
            speakerKey = spKey,
            speakerName = spName,
            toKey = assigneeKey,
            toShortName = assigneeShort,
            summary = originExcerpt,
            timeText = rtShortTime(createdAct.createdAt),
            weight = 0.78f,
        )
    }

    validEntries.forEachIndexed { idx, e ->
        val speakerKey = "${e.actorType}:${e.actorId}".takeIf { it in seatKeys } ?: fallbackSeatKey
        val speakerName = WorkText.actorName(e.actorType, e.actorId, e.actorName)
        if (e.kind == "comment") {
            val mentionedKey = RT_MENTION_RE.findAll(e.content)
                .map { "${it.groupValues[2]}:${it.groupValues[3]}" }
                .firstOrNull { it in seatKeys && it != speakerKey }
            val parentKey = e.parentId.takeIf { it.isNotEmpty() }?.let { byId[it] }
                ?.let { "${it.actorType}:${it.actorId}" }
                ?.takeIf { it in seatKeys && it != speakerKey }
            val targetKey = mentionedKey ?: parentKey
            val targetShort = targetKey?.let { tk -> seats.firstOrNull { it.key == tk }?.shortRoleName }.orEmpty()
            val hasImg = e.atts.any { it.type.startsWith("image/", true) }
            val excerpt = cleanRoundtableExcerpt(e.content, e.atts.size, hasImg)
            val w = when {
                e.atts.isNotEmpty() || e.content.length > 260 -> 0.96f
                e.content.length > 80 -> 0.76f
                else -> 0.54f
            }
            hops += RoundtableHop(
                id = "c:${e.id}",
                entryId = e.id,
                speakerKey = speakerKey,
                speakerName = speakerName,
                toKey = targetKey,
                toShortName = targetShort,
                summary = excerpt,
                timeText = rtShortTime(e.createdAt),
                weight = w,
            )
        } else if (e.action in setOf("assignee_changed", "squad_handoff")) {
            val toType = rtDetail(e.details, "to_type")
            val toId = rtDetail(e.details, "to_id")
            if (toId.isNotEmpty()) {
                val toKey = "$toType:$toId".takeIf { it in seatKeys && it != speakerKey }
                // 若紧邻前后已有同一发言人的评论（评论里已 @交棒），不再重复塞一条机械指派记录
                val adjacentSameActorComment = validEntries.subList(
                    (idx - 1).coerceAtLeast(0),
                    (idx + 2).coerceAtMost(validEntries.size)
                ).any { it.kind == "comment" && it.actorId == e.actorId }
                if (!adjacentSameActorComment) {
                    val toShort = toKey?.let { tk -> seats.firstOrNull { it.key == tk }?.shortRoleName }.orEmpty()
                    hops += RoundtableHop(
                        id = "a:${e.id}",
                        entryId = e.id,
                        speakerKey = speakerKey,
                        speakerName = speakerName,
                        toKey = toKey,
                        toShortName = toShort,
                        summary = WorkText.activityText(e),
                        timeText = rtShortTime(e.createdAt),
                        weight = 0.40f,
                    )
                }
            }
        } else if (!hasAnyComments && e.action == "status_changed") {
            hops += RoundtableHop(
                id = "s:${e.id}",
                entryId = e.id,
                speakerKey = speakerKey,
                speakerName = speakerName,
                toKey = null,
                toShortName = "",
                summary = WorkText.activityText(e),
                timeText = rtShortTime(e.createdAt),
                weight = 0.38f,
            )
        }
    }

    val compactHops = if (hops.size > 24) {
        val first = hops.first()
        val tail = hops.takeLast(23)
        if (tail.first().id == first.id) tail else listOf(first) + tail
    } else {
        hops
    }.toMutableList()

    // 当前活跃运行中的智能体：实时持棒活态节点
    activeTasks.forEach { task ->
        val aid = task.chatSessionId.ifEmpty { issue?.assigneeId.orEmpty() }
        val key = "agent:$aid".takeIf { it in seatKeys } ?: fallbackSeatKey
        val name = WorkText.actorName("agent", aid)
        val liveMsgs = liveMsgsByTask[task.taskId].orEmpty()
        val digest = extractThinkingDigest(task, liveMsgs)
        val headline = liveStepHeadline(digest).ifEmpty {
            when (task.status) {
                "queued" -> "已入列待命，即将接棒推演…"
                "dispatched" -> "已唤醒工作空间，正在拉取上下文…"
                else -> "正在深度推演并处理当前任务…"
            }
        }
        compactHops += RoundtableHop(
            id = "live:${task.taskId}",
            entryId = null,
            speakerKey = key,
            speakerName = name,
            toKey = null,
            toShortName = "",
            summary = headline,
            timeText = "此刻",
            weight = 1.0f,
            isLive = true,
        )
    }

    if (compactHops.isEmpty()) {
        val descPreview = cleanRoundtableExcerpt(issue?.description.orEmpty().ifEmpty { issue?.title ?: titleHint })
        compactHops += RoundtableHop(
            id = "overview:$issueId",
            entryId = null,
            speakerKey = fallbackSeatKey,
            speakerName = seats.firstOrNull()?.name ?: "发起人",
            toKey = null,
            toShortName = "",
            summary = descPreview,
            timeText = "",
            weight = 0.72f,
        )
    }

    // 3. 构建顶部「源头 → 阶段任务线」轨道（仅当存在父子关系或多阶段时才渲染）
    val runningChildIds = activeChildTasks.map { it.first.id }.toSet()
    val ribbon = mutableListOf<MissionRibbonNode>()
    val seenNodeIds = HashSet<String>()

    if (originChain.isNotEmpty()) {
        originChain.forEachIndexed { idx, anc ->
            if (seenNodeIds.add(anc.id)) {
                ribbon += MissionRibbonNode(
                    id = anc.id,
                    identifier = anc.identifier,
                    cleanLabel = deriveMissionStageLabel(anc.title, anc.identifier, isOrigin = idx == 0),
                    fullTitle = anc.title,
                    status = anc.status,
                    stage = anc.stage,
                    isOrigin = idx == 0,
                    isCurrent = anc.id == issueId,
                    isRunning = anc.status == "in_progress" && anc.id in WorkCache.activeTasks,
                )
            }
        }
    } else if (seenNodeIds.add(issueId)) {
        val curTitle = issue?.title?.ifEmpty { titleHint } ?: titleHint
        val curId = issue?.identifier?.ifEmpty { identifierHint }.orEmpty()
        ribbon += MissionRibbonNode(
            id = issueId,
            identifier = curId,
            cleanLabel = deriveMissionStageLabel(curTitle, curId, isOrigin = true),
            fullTitle = curTitle,
            status = issue?.status.orEmpty(),
            stage = issue?.stage,
            isOrigin = true,
            isCurrent = true,
            isRunning = activeTasks.isNotEmpty(),
        )
    }

    val branchItems = (if (originChain.isNotEmpty() && rootChildren.isNotEmpty()) rootChildren else children)
        .sortedWith(compareBy<ChildIssueBrief> { it.stage ?: Int.MAX_VALUE }.thenBy { it.identifier })
    branchItems.forEach { c ->
        if (seenNodeIds.add(c.id)) {
            ribbon += MissionRibbonNode(
                id = c.id,
                identifier = c.identifier,
                cleanLabel = deriveMissionStageLabel(c.title, c.identifier, isOrigin = false),
                fullTitle = c.title,
                status = c.status,
                stage = c.stage,
                isOrigin = false,
                isCurrent = c.id == issueId,
                isRunning = c.id in runningChildIds || (c.id == issueId && activeTasks.isNotEmpty()) || c.id in WorkCache.activeTasks,
            )
        }
    }
    if (seenNodeIds.add(issueId)) {
        val curTitle = issue?.title?.ifEmpty { titleHint } ?: titleHint
        val curId = issue?.identifier?.ifEmpty { identifierHint }.orEmpty()
        ribbon += MissionRibbonNode(
            id = issueId,
            identifier = curId,
            cleanLabel = deriveMissionStageLabel(curTitle, curId, isOrigin = false),
            fullTitle = curTitle,
            status = issue?.status.orEmpty(),
            stage = issue?.stage,
            isOrigin = false,
            isCurrent = true,
            isRunning = activeTasks.isNotEmpty(),
        )
    }

    return RoundtableSnapshot(seats = seats, hops = compactHops, ribbon = ribbon)
}

// ============================================================
// 原生 3D 光学圆桌指挥室（零网页胶囊感 · 纯移动 App 器物级质感）
// ============================================================

@Composable
fun WorkRoundtableOverlay(
    visible: Boolean,
    issue: IssueBrief?,
    issueId: String,
    titleHint: String,
    identifierHint: String,
    myId: String,
    myName: String,
    entries: List<TimelineEntry>,
    activeTasks: List<PendingTask>,
    liveMsgsByTask: Map<String, List<TaskMsg>>,
    children: List<ChildIssueBrief>,
    activeChildTasks: List<Pair<ChildIssueBrief, PendingTask>>,
    originChain: List<IssueBrief>,
    rootChildren: List<ChildIssueBrief>,
    onDismiss: () -> Unit,
    onDiveToEntry: (entryId: String?) -> Unit,
    onSwitchIssue: (targetIssueId: String, title: String, identifier: String) -> Unit,
    onWhisperSeat: (seat: RoundtableSeat) -> Unit,
) {
    val agentsVer = AppState.agentsVersion.intValue
    val runtimesVer = AppState.runtimesVersion.intValue
    val squadsVer = AppState.squadsVersion.intValue

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220, easing = FastOutSlowInEasing)) +
            scaleIn(spring(dampingRatio = 0.84f, stiffness = 380f), initialScale = 0.94f),
        exit = fadeOut(tween(170)) +
            scaleOut(tween(170, easing = FastOutSlowInEasing), targetScale = 0.95f),
        modifier = Modifier.fillMaxSize().zIndex(20f)
    ) {
        val snap = remember(
            issue, issueId, entries, activeTasks, liveMsgsByTask,
            children, activeChildTasks, originChain, rootChildren,
            agentsVer, runtimesVer, squadsVer
        ) {
            buildRoundtableSnapshot(
                issue = issue,
                issueId = issueId,
                titleHint = titleHint,
                identifierHint = identifierHint,
                myId = myId,
                myName = myName,
                entries = entries,
                activeTasks = activeTasks,
                liveMsgsByTask = liveMsgsByTask,
                children = children,
                activeChildTasks = activeChildTasks,
                originChain = originChain,
                rootChildren = rootChildren,
            )
        }

        val view = LocalView.current
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()

        // 入场径向绽放编排（席位依次向外落座 + 桌心水晶核浮起）
        val bloomProgress = remember(issueId) { Animatable(0f) }
        LaunchedEffect(issueId) {
            bloomProgress.snapTo(0f)
            bloomProgress.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 320f))
        }

        // 顶部下拉关闭阻尼手势
        val sheetOffsetY = remember { Animatable(0f) }
        val dismissThresholdPx = with(density) { 96.dp.toPx() }

        var hopIndex by remember(issueId) { mutableIntStateOf(snap.hops.lastIndex.coerceAtLeast(0)) }
        if (hopIndex > snap.hops.lastIndex) hopIndex = snap.hops.lastIndex.coerceAtLeast(0)
        var stepDirection by remember { mutableIntStateOf(1) }

        var autoCruise by remember(issueId) { mutableStateOf(false) }
        val cruiseProgress = remember { Animatable(0f) }
        var manualFocusSeatKey by remember(issueId) { mutableStateOf<String?>(null) }
        var showTargetDock by remember(issueId) { mutableStateOf(false) }

        // 每次切换棒次时，驱动一道柔和的交棒流光脉冲从发言席飞向被提及席
        val handoffPulse = remember { Animatable(1f) }
        LaunchedEffect(hopIndex) {
            handoffPulse.snapTo(0f)
            handoffPulse.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        }

        // 隔空传话沿轨光束
        var beamActive by remember { mutableStateOf(false) }
        var beamFromDeg by remember { mutableFloatStateOf(-90f) }
        var beamToDeg by remember { mutableFloatStateOf(90f) }
        var beamTargetKey by remember { mutableStateOf<String?>(null) }
        val beamProgress = remember { Animatable(0f) }

        val currentHop = snap.hops.getOrNull(hopIndex) ?: snap.hops.first()
        val activeSeatKey = manualFocusSeatKey ?: currentHop.speakerKey
        val activeSeat = snap.seats.firstOrNull { it.key == activeSeatKey } ?: snap.seats.firstOrNull()
        val receiverSeat = if (manualFocusSeatKey == null && currentHop.toKey != null) {
            snap.seats.firstOrNull { it.key == currentHop.toKey }
        } else null

        // 智能锁定底部传话对象
        val whisperCandidates = remember(snap.seats) {
            snap.seats.filter { !it.isHuman && it.canWhisper }.ifEmpty { snap.seats.filter { !it.isHuman } }
        }
        var whisperSeatKey by remember(issueId) { mutableStateOf<String?>(null) }
        LaunchedEffect(activeSeatKey, whisperCandidates) {
            val focused = snap.seats.firstOrNull { it.key == activeSeatKey }
            if (focused != null && !focused.isHuman && focused.canWhisper) {
                whisperSeatKey = focused.key
            } else if (whisperSeatKey == null || whisperCandidates.none { it.key == whisperSeatKey }) {
                whisperSeatKey = whisperCandidates.firstOrNull()?.key
            }
        }
        val whisperTarget = whisperCandidates.firstOrNull { it.key == whisperSeatKey } ?: whisperCandidates.firstOrNull()

        // 自动巡航（隐藏于桌心 3D 水晶球：轻点球心即可启停，外沿进度弧直观走表）
        LaunchedEffect(autoCruise, snap.hops.size) {
            if (!autoCruise || snap.hops.size <= 1) {
                cruiseProgress.snapTo(0f)
                return@LaunchedEffect
            }
            while (autoCruise) {
                cruiseProgress.snapTo(0f)
                cruiseProgress.animateTo(1f, tween(2600, easing = LinearEasing))
                if (!autoCruise) break
                manualFocusSeatKey = null
                stepDirection = 1
                hopIndex = if (hopIndex >= snap.hops.lastIndex) 0 else hopIndex + 1
                view.tickHaptic()
            }
        }

        // 最短弧角平滑弹簧旋转
        val targetAngleDeg = activeSeat?.angleDeg ?: -90f
        var continuousAngleDeg by remember(issueId) { mutableFloatStateOf(targetAngleDeg) }
        LaunchedEffect(targetAngleDeg) {
            val curMod = ((continuousAngleDeg % 360f) + 360f) % 360f
            val tgtMod = ((targetAngleDeg % 360f) + 360f) % 360f
            var diff = tgtMod - curMod
            if (diff > 180f) diff -= 360f
            if (diff < -180f) diff += 360f
            continuousAngleDeg += diff
        }
        val smoothAngleDeg by animateFloatAsState(
            targetValue = continuousAngleDeg,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 250f),
            label = "rt_smooth_angle"
        )

        val inf = rememberInfiniteTransition(label = "rt_ambient")
        val wavePhase by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "wave"
        )
        val spinAngle by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(3800, easing = LinearEasing), RepeatMode.Restart),
            label = "spin"
        )
        val breathe by inf.animateFloat(
            initialValue = 0.965f,
            targetValue = 1.035f,
            animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breathe"
        )

        val anyLive = activeTasks.isNotEmpty() || activeChildTasks.isNotEmpty()
        val dragFraction = (sheetOffsetY.value / (dismissThresholdPx * 3.2f)).coerceIn(0f, 1f)

        fun stepToHop(nextIdx: Int) {
            val clamped = nextIdx.coerceIn(0, snap.hops.lastIndex)
            if (clamped != hopIndex || manualFocusSeatKey != null) {
                stepDirection = if (clamped >= hopIndex) 1 else -1
                manualFocusSeatKey = null
                hopIndex = clamped
                view.tickHaptic()
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0E121B).copy(alpha = (0.36f * (1f - dragFraction)).coerceIn(0f, 0.36f)))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (showTargetDock) showTargetDock = false
                }
        ) {
            // 整块纯白陶瓷空间面板（支持顶部手势顺滑下拉收起）
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = sheetOffsetY.value
                        val sc = 1f - dragFraction * 0.045f
                        scaleX = sc
                        scaleY = sc
                        val cornerR = if (sheetOffsetY.value > 2f) 28.dp.toPx() else 0f
                        if (cornerR > 0f) {
                            shape = RoundedCornerShape(topStart = cornerR, topEnd = cornerR)
                            clip = true
                        }
                    }
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xFFFFFFFF),
                            0.55f to Color(0xFFFAFBFD),
                            1.0f to Color(0xFFFFFFFF)
                        )
                    )
                    .systemBarsPadding()
            ) {
                // ---- 1. 原生感极简顶栏（含隐藏下拉关闭热区，彻底去除「圆桌指挥室 / 巡航胶囊」等多余文字框） ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onVerticalDrag = { change, dragAmount ->
                                    val next = (sheetOffsetY.value + dragAmount).coerceAtLeast(0f)
                                    if (next > 0f) change.consume()
                                    scope.launch { sheetOffsetY.snapTo(next) }
                                },
                                onDragEnd = {
                                    if (sheetOffsetY.value >= dismissThresholdPx) {
                                        view.tickHaptic()
                                        autoCruise = false
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.80f, stiffness = 460f))
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch { sheetOffsetY.animateTo(0f, spring()) }
                                }
                            )
                        }
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 7.dp, bottom = 3.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .width(34.dp)
                                .height(3.8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFDCE1EE))
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 22.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (anyLive) {
                            Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier
                                        .size((7f + wavePhase * 5f).dp)
                                        .clip(CircleShape)
                                        .background(OpticalCobalt.copy(alpha = (1f - wavePhase) * 0.35f))
                                )
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(OpticalCobalt)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            issue?.title?.ifEmpty { titleHint } ?: titleHint,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                        Spacer(Modifier.width(12.dp))
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "收起",
                            tint = Brand.Muted,
                            modifier = Modifier
                                .pressOutset(8.dp, 8.dp, CircleShape) {
                                    autoCruise = false
                                    onDismiss()
                                }
                                .size(20.dp)
                        )
                    }
                }

                // ---- 2. 源头 → 阶段连线轨道（仅多节点任务线按需显现，无外框胶囊感） ----
                if (snap.ribbon.size > 1) {
                    MissionPipelineTrack(
                        nodes = snap.ribbon,
                        spinAngle = spinAngle,
                        onPickNode = { node ->
                            if (!node.isCurrent) {
                                view.tickHaptic()
                                autoCruise = false
                                onDismiss()
                                onSwitchIssue(node.id, node.fullTitle, node.identifier)
                            }
                        }
                    )
                }

                // ---- 3. 中央 3D 光学圆桌罗盘（纯空间与光影律动，不往圆心硬塞正文段落） ----
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    val wPx = with(density) { maxWidth.toPx() }
                    val hPx = with(density) { maxHeight.toPx() }
                    val arenaMinPx = min(wPx, hPx)
                    val cx = wPx / 2f
                    val cy = hPx / 2f

                    val seatPodDp = 46.dp
                    val seatPodPx = with(density) { seatPodDp.toPx() }
                    val maxSafeSeatR = (arenaMinPx * 0.5f - with(density) { 36.dp.toPx() }).coerceAtLeast(with(density) { 98.dp.toPx() })
                    val targetSeatRadiusPx = (arenaMinPx * 0.395f).coerceIn(with(density) { 106.dp.toPx() }, maxSafeSeatR)
                    val bloom = bloomProgress.value.coerceIn(0f, 1f)
                    val rimRadiusPx = targetSeatRadiusPx - with(density) { 7.dp.toPx() }
                    // 中心收缩为精致的 104dp 3D 光学水晶球核，彻底释放圆桌内部通透视野
                    val coreDiamDp = 104.dp
                    val coreDiamPx = with(density) { coreDiamDp.toPx() }

                    val latestHopsSize by rememberUpdatedState(snap.hops.size)
                    val latestHopIndex by rememberUpdatedState(hopIndex)

                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val s = 0.88f + 0.12f * bloom
                                scaleX = s
                                scaleY = s
                                alpha = bloom
                            }
                            .pointerInput(issueId, wPx, hPx) {
                                val minRingR = coreDiamPx * 0.48f
                                val maxRingR = targetSeatRadiusPx + with(density) { 48.dp.toPx() }
                                val stepDeg = 22f
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val dx0 = down.position.x - cx
                                    val dy0 = down.position.y - cy
                                    val dist0 = hypot(dx0.toDouble(), dy0.toDouble()).toFloat()
                                    if (dist0 !in minRingR..maxRingR || latestHopsSize <= 1) return@awaitEachGesture
                                    var prevRad = atan2(dy0, dx0)
                                    var accumDeg = 0f
                                    var draggingDial = false
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) break
                                        val dx = ch.position.x - cx
                                        val dy = ch.position.y - cy
                                        val rad = atan2(dy, dx)
                                        var dRad = rad - prevRad
                                        if (dRad > PI) dRad -= (2.0 * PI).toFloat()
                                        if (dRad < -PI) dRad += (2.0 * PI).toFloat()
                                        prevRad = rad
                                        accumDeg += dRad * (180f / PI.toFloat())
                                        if (!draggingDial && abs(accumDeg) > 5.5f) {
                                            draggingDial = true
                                            autoCruise = false
                                            showTargetDock = false
                                        }
                                        if (draggingDial) {
                                            ch.consume()
                                            while (accumDeg >= stepDeg) {
                                                accumDeg -= stepDeg
                                                stepToHop(latestHopIndex + 1)
                                            }
                                            while (accumDeg <= -stepDeg) {
                                                accumDeg += stepDeg
                                                stepToHop(latestHopIndex - 1)
                                            }
                                        }
                                    }
                                }
                            }
                    ) {
                        val center = Offset(cx, cy)

                        // (a) Soft-3D 温润白瓷圆盘托底与悬浮柔影
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0x141B2550), Color(0x061B2550), Color.Transparent),
                                center = Offset(cx, cy + 8.dp.toPx()),
                                radius = rimRadiusPx + 26.dp.toPx()
                            ),
                            radius = rimRadiusPx + 26.dp.toPx(),
                            center = Offset(cx, cy + 8.dp.toPx())
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFFFFFFF), Color(0xFFF6F8FE), Color(0xFFEEF2FB)),
                                center = Offset(cx - rimRadiusPx * 0.18f, cy - rimRadiusPx * 0.22f),
                                radius = rimRadiusPx * 1.15f
                            ),
                            radius = rimRadiusPx + 2.dp.toPx(),
                            center = center
                        )
                        drawCircle(
                            color = Color(0xFFE3E8F5),
                            radius = rimRadiusPx,
                            center = center,
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawCircle(
                            color = Color(0xFFEDF1FA),
                            radius = rimRadiusPx - 16.dp.toPx(),
                            center = center,
                            style = Stroke(width = 0.7.dp.toPx())
                        )

                        // (b) 60 道表盘精密光学刻度（随持棒席位平滑点亮）
                        val activeMod = ((smoothAngleDeg % 360f) + 360f) % 360f
                        for (i in 0 until 60) {
                            val deg = i * 6f
                            val rad = deg * (PI / 180.0)
                            val angDist = abs(((deg - activeMod + 540f) % 360f) - 180f)
                            val glow = (1f - (angDist / 34f)).coerceIn(0f, 1f)
                            val major = i % 5 == 0
                            val tickLen = (if (major) 6.5.dp else 3.2.dp).toPx() + glow * 2.2.dp.toPx()
                            val rOuter = rimRadiusPx - 3.dp.toPx()
                            val rInner = rOuter - tickLen
                            val col = if (glow > 0.04f) {
                                OpticalCobalt.copy(alpha = 0.22f + glow * 0.72f)
                            } else {
                                if (major) Color(0xFFC8D1E6) else Color(0xFFE2E7F4)
                            }
                            drawLine(
                                color = col,
                                start = Offset(cx + (cos(rad) * rInner).toFloat(), cy + (sin(rad) * rInner).toFloat()),
                                end = Offset(cx + (cos(rad) * rOuter).toFloat(), cy + (sin(rad) * rOuter).toFloat()),
                                strokeWidth = (if (major) 1.3.dp else 0.85.dp).toPx(),
                                cap = StrokeCap.Round
                            )
                        }

                        // (c) 体积聚光光扇（从持棒席位柔和汇聚至 3D 水晶球核）
                        val coneHalfDeg = 21f
                        val startRad = (smoothAngleDeg - coneHalfDeg) * (PI / 180.0)
                        val endRad = (smoothAngleDeg + coneHalfDeg) * (PI / 180.0)
                        val coneOuterR = rimRadiusPx - 2.dp.toPx()
                        val coneInnerR = coreDiamPx * 0.46f
                        val conePath = Path().apply {
                            moveTo(cx + (cos(startRad) * coneInnerR).toFloat(), cy + (sin(startRad) * coneInnerR).toFloat())
                            lineTo(cx + (cos(startRad) * coneOuterR).toFloat(), cy + (sin(startRad) * coneOuterR).toFloat())
                            arcTo(
                                rect = androidx.compose.ui.geometry.Rect(
                                    cx - coneOuterR, cy - coneOuterR, cx + coneOuterR, cy + coneOuterR
                                ),
                                startAngleDegrees = smoothAngleDeg - coneHalfDeg,
                                sweepAngleDegrees = coneHalfDeg * 2f,
                                forceMoveTo = false
                            )
                            lineTo(cx + (cos(endRad) * coneInnerR).toFloat(), cy + (sin(endRad) * coneInnerR).toFloat())
                            close()
                        }
                        val activeRad = smoothAngleDeg * (PI / 180.0)
                        val activeRimPt = Offset(cx + (cos(activeRad) * coneOuterR).toFloat(), cy + (sin(activeRad) * coneOuterR).toFloat())
                        drawPath(
                            path = conePath,
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    OpticalCobalt.copy(alpha = 0.20f),
                                    OpticalCobaltGlow.copy(alpha = 0.07f),
                                    Color.Transparent
                                ),
                                center = activeRimPt,
                                radius = coneOuterR - coneInnerR + 30.dp.toPx()
                            )
                        )

                        // (d) 定向交棒流光弧：当本轮提及/回复了另一席位时，沿圆轨画出单条优雅交棒弧 + 流动光粒
                        val arcTopLeft = Offset(cx - rimRadiusPx, cy - rimRadiusPx)
                        val arcSize = Size(rimRadiusPx * 2f, rimRadiusPx * 2f)
                        if (receiverSeat != null && activeSeat != null && receiverSeat.key != activeSeat.key) {
                            val fromDeg = activeSeat.angleDeg
                            var sweep = ((receiverSeat.angleDeg - fromDeg + 540f) % 360f) - 180f
                            val hp = handoffPulse.value.coerceIn(0f, 1f)
                            drawArc(
                                color = OpticalCobalt.copy(alpha = 0.16f),
                                startAngle = fromDeg,
                                sweepAngle = sweep * hp,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                            )
                            if (hp < 0.99f) {
                                val pRad = (fromDeg + sweep * hp) * (PI / 180.0)
                                val pPt = Offset(cx + (cos(pRad) * rimRadiusPx).toFloat(), cy + (sin(pRad) * rimRadiusPx).toFloat())
                                drawCircle(OpticalCobalt.copy(alpha = 0.35f), radius = 6.dp.toPx(), center = pPt)
                                drawCircle(Color.White, radius = 2.4.dp.toPx(), center = pPt)
                            }
                        }

                        // (e) 持棒席位沿轨彗星亮珠 + 声波涟漪
                        drawArc(
                            color = OpticalCobalt.copy(alpha = 0.42f),
                            startAngle = smoothAngleDeg - 18f,
                            sweepAngle = 18f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                        val batonPt = Offset(
                            cx + (cos(activeRad) * rimRadiusPx).toFloat(),
                            cy + (sin(activeRad) * rimRadiusPx).toFloat()
                        )
                        drawCircle(OpticalCobalt.copy(alpha = 0.24f), radius = 7.5.dp.toPx(), center = batonPt)
                        drawCircle(OpticalCobalt, radius = 4.dp.toPx(), center = batonPt)
                        drawCircle(Color.White, radius = 1.9.dp.toPx(), center = batonPt)

                        val speakerPt = Offset(
                            cx + (cos(activeRad) * targetSeatRadiusPx).toFloat(),
                            cy + (sin(activeRad) * targetSeatRadiusPx).toFloat()
                        )
                        drawCircle(
                            color = OpticalCobalt.copy(alpha = (1f - wavePhase) * 0.30f),
                            radius = seatPodPx * 0.54f + wavePhase * 16.dp.toPx(),
                            center = speakerPt,
                            style = Stroke(width = 1.3.dp.toPx())
                        )

                        // (f) 隔空传话高能沿轨光束
                        if (beamActive) {
                            val p = beamProgress.value.coerceIn(0f, 1f)
                            var span = ((beamToDeg - beamFromDeg + 540f) % 360f) - 180f
                            if (abs(span) < 1f) span = 180f
                            val curDeg = beamFromDeg + span * p
                            val tailSpan = span * min(p, 0.35f)
                            drawArc(
                                color = OpticalCobalt.copy(alpha = (1f - p * 0.3f) * 0.88f),
                                startAngle = curDeg - tailSpan,
                                sweepAngle = tailSpan,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round)
                            )
                            val bRad = curDeg * (PI / 180.0)
                            val bPt = Offset(cx + (cos(bRad) * rimRadiusPx).toFloat(), cy + (sin(bRad) * rimRadiusPx).toFloat())
                            drawCircle(OpticalCobalt.copy(alpha = 0.38f), radius = 11.dp.toPx(), center = bPt)
                            drawCircle(Color.White, radius = 3.8.dp.toPx(), center = bPt)
                        }
                    }

                    // ---- 中心 Soft-3D 光学水晶球核（轻点球体即可隐藏式开启/暂停巡航回放） ----
                    OpticalCrystalCore(
                        diameter = coreDiamDp,
                        stepIndex = hopIndex + 1,
                        totalSteps = snap.hops.size,
                        isLive = currentHop.isLive || anyLive,
                        autoCruise = autoCruise,
                        cruiseProgress = cruiseProgress.value,
                        speakerAngleDeg = smoothAngleDeg,
                        wavePhase = wavePhase,
                        spinAngle = spinAngle,
                        onToggleCruise = {
                            if (snap.hops.size > 1) {
                                view.tickHaptic(strong = true)
                                autoCruise = !autoCruise
                            } else {
                                view.tickHaptic()
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .graphicsLayer {
                                val s = 0.76f + 0.24f * bloom
                                scaleX = s
                                scaleY = s
                                alpha = bloom
                            }
                    )

                    // ---- 围坐 3D 白瓷席位（径向错峰绽放 + 无框轻名牌 + 真实模型大脑徽章） ----
                    val seatBoxWidthPx = with(density) { 80.dp.toPx() }
                    val podHalfPx = with(density) { (seatPodDp + 6.dp).toPx() / 2f }
                    val labelAboveExtraPx = with(density) { 18.dp.toPx() }

                    snap.seats.forEachIndexed { idx, seat ->
                        val staggeredBloom = ((bloom * (1f + snap.seats.size * 0.08f)) - idx * 0.08f).coerceIn(0f, 1f)
                        val seatR = targetSeatRadiusPx * (0.70f + 0.30f * staggeredBloom)
                        val rad = seat.angleDeg * (PI / 180.0)
                        val sx = cx + (cos(rad) * seatR).toFloat()
                        val sy = cy + (sin(rad) * seatR).toFloat()
                        val isActive = seat.key == activeSeatKey
                        val isReceiver = receiverSeat?.key == seat.key
                        val isBeamTarget = beamActive && seat.key == beamTargetKey
                        val labelAbove = sin(rad) < -0.22
                        val podCenterY = if (labelAbove) labelAboveExtraPx + podHalfPx else podHalfPx

                        RoundtableSeatNode(
                            seat = seat,
                            podSize = seatPodDp,
                            labelAbove = labelAbove,
                            isActive = isActive,
                            isReceiver = isReceiver,
                            isPinged = isBeamTarget,
                            spinAngle = spinAngle,
                            breathe = breathe,
                            onClick = {
                                view.tickHaptic()
                                autoCruise = false
                                showTargetDock = false
                                val latestIdx = snap.hops.indexOfLast { it.speakerKey == seat.key }
                                if (latestIdx >= 0) {
                                    stepDirection = if (latestIdx >= hopIndex) 1 else -1
                                    manualFocusSeatKey = null
                                    hopIndex = latestIdx
                                } else {
                                    manualFocusSeatKey = seat.key
                                }
                                if (!seat.isHuman && seat.canWhisper) {
                                    whisperSeatKey = seat.key
                                }
                            },
                            modifier = Modifier
                                .width(80.dp)
                                .graphicsLayer { alpha = staggeredBloom }
                                .offset {
                                    IntOffset(
                                        x = (sx - seatBoxWidthPx / 2f).roundToInt(),
                                        y = (sy - podCenterY).roundToInt()
                                    )
                                }
                        )
                    }
                }

                // ---- 4. 全宽无框杂志精读区（完整人名 + 模型标识 + 舒展 3 行正文 + 左右滑动切换/点击潜入） ----
                EditorialReadingStage(
                    hop = currentHop,
                    seat = activeSeat,
                    isManualSeatPreview = manualFocusSeatKey != null,
                    stepDirection = stepDirection,
                    onSwipeStep = { delta ->
                        autoCruise = false
                        stepToHop(hopIndex + delta)
                    },
                    onDive = {
                        view.tickHaptic()
                        autoCruise = false
                        onDismiss()
                        onDiveToEntry(currentHop.entryId)
                    }
                )

                // ---- 5. 表冠式鱼眼波形刻度尺 + 按需浮现的 AI 选择坞 + 原生底栏传话胶囊 ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (snap.hops.size > 1) {
                        OpticalWaveformScrubber(
                            hops = snap.hops,
                            currentIndex = hopIndex,
                            onScrubTo = { idx ->
                                autoCruise = false
                                stepToHop(idx)
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    // 隐藏式 AI 切换浮坞（仅在点按底栏目标头像时优雅弹出）
                    AnimatedVisibility(
                        visible = showTargetDock && whisperCandidates.size > 1,
                        enter = fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 0.82f, stiffness = 460f)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(140))
                    ) {
                        Row(
                            Modifier
                                .padding(bottom = 8.dp)
                                .shadow(8.dp, CircleShape, ambientColor = Color(0x181B2550), spotColor = Color(0x221B2550))
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(0.6.dp, Color(0xFFE4E8F4), CircleShape)
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            whisperCandidates.forEach { cand ->
                                val selected = cand.key == whisperTarget?.key
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) Color(0xFFEEF2FF) else Color.Transparent)
                                        .clickable {
                                            view.tickHaptic()
                                            whisperSeatKey = cand.key
                                            showTargetDock = false
                                            val idx = snap.hops.indexOfLast { it.speakerKey == cand.key }
                                            if (idx >= 0) stepToHop(idx) else manualFocusSeatKey = cand.key
                                        }
                                        .padding(start = 3.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box {
                                        Avatar(cand.name, cand.avatarUrl, size = 26.dp)
                                        ModelBrainIcon(
                                            kind = cand.brainKind,
                                            size = 13.dp,
                                            withCeramicRing = true,
                                            modifier = Modifier.align(Alignment.BottomEnd)
                                        )
                                    }
                                    Text(
                                        cand.shortRoleName,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) Brand.Navy else Brand.InkSoft,
                                        maxLines = 1,
                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                    )
                                }
                            }
                        }
                    }

                    DirectWhisperCapsule(
                        target = whisperTarget,
                        canSwitchTarget = whisperCandidates.size > 1,
                        sendingBeam = beamActive,
                        onTapTargetAvatar = {
                            if (whisperCandidates.size > 1) {
                                view.tickHaptic()
                                showTargetDock = !showTargetDock
                            }
                        },
                        onTriggerWhisper = {
                            if (beamActive) return@DirectWhisperCapsule
                            view.tickHaptic(strong = true)
                            autoCruise = false
                            showTargetDock = false
                            val target = whisperTarget
                            if (target == null) {
                                onDismiss()
                                return@DirectWhisperCapsule
                            }
                            val originSeat = snap.seats.firstOrNull { it.isMe || it.isHuman } ?: snap.seats.firstOrNull()
                            beamFromDeg = originSeat?.angleDeg ?: -90f
                            beamToDeg = target.angleDeg
                            beamTargetKey = target.key
                            beamActive = true
                            scope.launch {
                                beamProgress.snapTo(0f)
                                beamProgress.animateTo(1f, tween(270, easing = FastOutSlowInEasing))
                                beamActive = false
                                onDismiss()
                                onWhisperSeat(target)
                            }
                        }
                    )
                }
            }
        }
    }
}

// ============================================================
// 顶部：无框连线式「源头 → 阶段」轨道（彻底告别网页胶囊堆叠）
// ============================================================

@Composable
private fun MissionPipelineTrack(
    nodes: List<MissionRibbonNode>,
    spinAngle: Float,
    onPickNode: (MissionRibbonNode) -> Unit,
) {
    val scroll = rememberScrollState()
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var currentCenterPx by remember { mutableIntStateOf(-1) }

    LaunchedEffect(currentCenterPx, viewportWidthPx, scroll.maxValue) {
        if (currentCenterPx >= 0 && viewportWidthPx > 0 && scroll.maxValue > 0) {
            val target = (currentCenterPx - viewportWidthPx / 2).coerceIn(0, scroll.maxValue)
            scroll.animateScrollTo(target)
        }
    }

    val canFadeLeft = scroll.value > 6
    val canFadeRight = scroll.value < scroll.maxValue - 6

    Row(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { viewportWidthPx = it.width }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fadeW = 24.dp.toPx()
                if (canFadeLeft) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.Black),
                            startX = 0f,
                            endX = fadeW
                        ),
                        size = Size(fadeW, size.height),
                        blendMode = BlendMode.DstIn
                    )
                }
                if (canFadeRight) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Black, Color.Transparent),
                            startX = size.width - fadeW,
                            endX = size.width
                        ),
                        topLeft = Offset(size.width - fadeW, 0f),
                        size = Size(fadeW, size.height),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
            .claimHorizontalGestures(enabled = scroll.maxValue > 0)
            .horizontalScroll(scroll)
            .padding(horizontal = 22.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        nodes.forEachIndexed { idx, node ->
            if (idx > 0) {
                // 连贯细金属导轨线，已完成阶段加深
                val passed = nodes[idx - 1].status == "done" || node.isCurrent
                Box(
                    Modifier
                        .padding(horizontal = 6.dp)
                        .width(18.dp)
                        .height(1.2.dp)
                        .background(if (passed) Brand.Navy.copy(alpha = 0.35f) else Color(0xFFE1E5F0))
                )
            }
            Row(
                Modifier
                    .then(
                        if (node.isCurrent) {
                            Modifier.onGloballyPositioned { coords ->
                                currentCenterPx = (coords.positionInParent().x + coords.size.width / 2f).roundToInt()
                            }
                        } else Modifier
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !node.isCurrent) { onPickNode(node) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // 节点几何指示器（源头双环 / 运行旋转弧 / 已完成实心点 / 待办空心环）
                Canvas(Modifier.size(12.dp)) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.38f
                    when {
                        node.isRunning -> {
                            rotate(spinAngle, pivot = c) {
                                drawArc(
                                    color = OpticalCobalt,
                                    startAngle = 0f,
                                    sweepAngle = 250f,
                                    useCenter = false,
                                    topLeft = Offset(c.x - r, c.y - r),
                                    size = Size(r * 2f, r * 2f),
                                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                            drawCircle(OpticalCobalt, radius = r * 0.42f, center = c)
                        }
                        node.isOrigin -> {
                            drawCircle(
                                color = if (node.isCurrent) OpticalCobalt else Brand.Navy.copy(alpha = 0.45f),
                                radius = r * 1.05f,
                                center = c,
                                style = Stroke(width = 1.3.dp.toPx())
                            )
                            drawCircle(
                                color = if (node.isCurrent) OpticalCobalt else Brand.Navy,
                                radius = r * 0.48f,
                                center = c
                            )
                        }
                        node.isCurrent -> {
                            drawCircle(OpticalCobalt.copy(alpha = 0.22f), radius = r * 1.15f, center = c)
                            drawCircle(Brand.Navy, radius = r * 0.72f, center = c)
                        }
                        node.status == "done" -> {
                            drawCircle(Brand.Navy.copy(alpha = 0.75f), radius = r * 0.66f, center = c)
                        }
                        else -> {
                            drawCircle(
                                color = Color(0xFFBFC7DC),
                                radius = r * 0.66f,
                                center = c,
                                style = Stroke(width = 1.3.dp.toPx())
                            )
                        }
                    }
                }
                Text(
                    node.cleanLabel,
                    fontSize = 12.sp,
                    fontWeight = if (node.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        node.isCurrent -> Brand.Ink
                        node.isOrigin -> Brand.InkSoft
                        else -> Brand.Muted
                    },
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}

// ============================================================
// 中心 Soft-3D 光学水晶球核（物理玻璃折射高光 + 隐藏式巡航触控）
// ============================================================

@Composable
private fun OpticalCrystalCore(
    diameter: Dp,
    stepIndex: Int,
    totalSteps: Int,
    isLive: Boolean,
    autoCruise: Boolean,
    cruiseProgress: Float,
    speakerAngleDeg: Float,
    wavePhase: Float,
    spinAngle: Float,
    onToggleCruise: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressTick by remember { mutableIntStateOf(0) }
    val pulseScale = remember { Animatable(1f) }
    LaunchedEffect(pressTick) {
        if (pressTick == 0) return@LaunchedEffect
        pulseScale.snapTo(0.91f)
        pulseScale.animateTo(1.04f, spring(dampingRatio = 0.52f, stiffness = 520f))
        pulseScale.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 400f))
    }

    Box(
        modifier = modifier
            .size(diameter + 16.dp)
            .graphicsLayer {
                scaleX = pulseScale.value
                scaleY = pulseScale.value
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                pressTick++
                onToggleCruise()
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = diameter.toPx() * 0.48f
            val center = Offset(cx, cy)

            // 1. 底部悬浮冷靛投影
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x241B2550), Color(0x083B5BFF), Color.Transparent),
                    center = Offset(cx, cy + r * 0.92f),
                    radius = r * 0.95f
                ),
                topLeft = Offset(cx - r * 0.78f, cy + r * 0.68f),
                size = Size(r * 1.56f, r * 0.44f)
            )

            // 2. Soft-3D 珠光水晶球主体
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFF2F5FD), Color(0xFFDCE4F9)),
                    center = Offset(cx - r * 0.28f, cy - r * 0.32f),
                    radius = r * 1.48f
                ),
                radius = r,
                center = center
            )

            // 3. 朝向当前持棒席位方向的内部焦散折射柔光（球体会真实“迎光”发亮）
            val sRad = speakerAngleDeg * (PI / 180.0)
            val causticCenter = Offset(
                cx + (cos(sRad) * r * 0.46f).toFloat(),
                cy + (sin(sRad) * r * 0.46f).toFloat()
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(OpticalCobalt.copy(alpha = 0.22f), Color.Transparent),
                    center = causticCenter,
                    radius = r * 0.88f
                ),
                radius = r,
                center = center
            )

            // 4. 左上角弧形玻璃高光反光面
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xF2FFFFFF), Color.Transparent),
                    center = Offset(cx - r * 0.32f, cy - r * 0.38f),
                    radius = r * 0.50f
                ),
                topLeft = Offset(cx - r * 0.62f, cy - r * 0.66f),
                size = Size(r * 0.74f, r * 0.46f)
            )

            // 5. 球体外沿精密玻璃轮廓与巡航/运行光轨
            drawCircle(
                color = Color(0xFFD3DCF2),
                radius = r,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            if (autoCruise) {
                val trackR = r + 3.5.dp.toPx()
                drawCircle(
                    color = Color(0xFFE5EAF6),
                    radius = trackR,
                    center = center,
                    style = Stroke(width = 1.8.dp.toPx())
                )
                drawArc(
                    color = OpticalCobalt,
                    startAngle = -90f,
                    sweepAngle = 360f * cruiseProgress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(cx - trackR, cy - trackR),
                    size = Size(trackR * 2f, trackR * 2f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            } else if (isLive) {
                val trackR = r + 3.5.dp.toPx()
                rotate(spinAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.60f to Color.Transparent,
                            0.88f to OpticalCobalt.copy(alpha = 0.65f),
                            1.0f to Color.Transparent,
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(cx - trackR, cy - trackR),
                        size = Size(trackR * 2f, trackR * 2f),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // 球心极简光学声波 + 棒次数码（不塞任何长文字）
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // 5 柱灵动光学声波律动
            Canvas(Modifier.width(28.dp).height(14.dp)) {
                val barCount = 5
                val gap = size.width / (barCount + 1)
                val activeWave = autoCruise || isLive
                for (i in 0 until barCount) {
                    val centerBias = 1f - abs(i - 2) * 0.26f
                    val dyn = if (activeWave) {
                        0.42f + 0.58f * abs(sin((wavePhase * 2.0 * PI + i * 0.85)).toFloat())
                    } else {
                        0.48f + 0.16f * abs(sin((wavePhase * PI + i * 0.65)).toFloat())
                    }
                    val bh = (size.height * centerBias * dyn).coerceAtLeast(3.dp.toPx())
                    val x = gap * (i + 1)
                    drawLine(
                        color = if (activeWave) OpticalCobalt else Brand.Navy.copy(alpha = 0.65f),
                        start = Offset(x, (size.height - bh) / 2f),
                        end = Offset(x, (size.height + bh) / 2f),
                        strokeWidth = 2.1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                if (isLive && stepIndex == totalSteps) "LIVE" else String.format("%02d / %02d", stepIndex, totalSteps),
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = if (isLive && stepIndex == totalSteps) OpticalCobalt else Brand.Navy,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    fontFeatureSettings = "tnum"
                )
            )
        }
    }
}

// ============================================================
// 围坐 3D 白瓷席位：无框轻名牌 + 真实模型大脑徽章
// ============================================================

@Composable
private fun RoundtableSeatNode(
    seat: RoundtableSeat,
    podSize: Dp,
    labelAbove: Boolean,
    isActive: Boolean,
    isReceiver: Boolean,
    isPinged: Boolean,
    spinAngle: Float,
    breathe: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = when {
            isPinged -> 1.18f
            isActive -> 1.12f
            isReceiver -> 1.04f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 400f),
        label = "seat_scale"
    )
    val workingScale = if (seat.isWorking && !isPinged) breathe else 1f

    // 彻底去掉网页味胶囊外框：直接用通透排版小字呈现高辨识度短名
    val nameCaption: @Composable () -> Unit = {
        Text(
            seat.shortRoleName,
            fontSize = if (isActive) 10.5.sp else 10.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                isActive -> Brand.Navy
                isReceiver -> OpticalCobalt
                else -> Color(0xFF8A92A4)
            },
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale * workingScale
                scaleY = scale * workingScale
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (labelAbove) {
            nameCaption()
            Spacer(Modifier.height(3.dp))
        }
        Box(
            Modifier.size(podSize + 6.dp),
            contentAlignment = Alignment.Center
        ) {
            if (seat.isWorking) {
                Canvas(Modifier.fillMaxSize()) {
                    rotate(spinAngle) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.35f to Brand.Lavender.copy(alpha = 0.55f),
                                0.88f to OpticalCobalt,
                                1.0f to Color.Transparent
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            } else if (isReceiver) {
                Box(
                    Modifier
                        .size(podSize + 4.dp)
                        .clip(CircleShape)
                        .border(1.2.dp, OpticalCobalt.copy(alpha = 0.40f), CircleShape)
                )
            }

            // Soft-3D 白瓷头像底座
            Box(
                Modifier
                    .size(podSize)
                    .shadow(
                        elevation = if (isActive) 9.dp else 3.5.dp,
                        shape = CircleShape,
                        ambientColor = if (isActive) OpticalCobalt.copy(alpha = 0.32f) else Color(0x181B2550),
                        spotColor = if (isActive) OpticalCobalt.copy(alpha = 0.38f) else Color(0x221B2550)
                    )
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(
                        width = if (isActive) 2.dp else 1.dp,
                        color = if (isActive) OpticalCobalt else Color(0xFFE6EAF4),
                        shape = CircleShape
                    )
                    .padding(3.dp),
                contentAlignment = Alignment.Center
            ) {
                Avatar(
                    name = seat.name,
                    avatarUrl = seat.avatarUrl,
                    size = podSize - 6.dp
                )
            }

            // 右下角：AI 挂高精度矢量模型大脑图标；人类指挥席挂无文字几何皇冠徽章
            if (!seat.isHuman) {
                ModelBrainIcon(
                    kind = seat.brainKind,
                    size = 18.5.dp,
                    withCeramicRing = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            } else if (seat.isMe || seat.isCreator) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(17.dp)
                        .shadow(2.dp, CircleShape, ambientColor = Color(0x221B2550))
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(Brand.Navy),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_rt_commander),
                        contentDescription = null,
                        modifier = Modifier.size(10.dp)
                    )
                }
            }
        }

        if (!labelAbove) {
            Spacer(Modifier.height(3.dp))
            nameCaption()
        }
    }
}

// ============================================================
// 全宽无框杂志精读区（遵循 AGENTS.md 无框纯排版呼吸感，完整人名 + 舒展正文）
// ============================================================

@Composable
private fun EditorialReadingStage(
    hop: RoundtableHop,
    seat: RoundtableSeat?,
    isManualSeatPreview: Boolean,
    stepDirection: Int,
    onSwipeStep: (Int) -> Unit,
    onDive: () -> Unit,
) {
    var swipeAccum by remember { mutableFloatStateOf(0f) }
    val swipeThresholdPx = with(LocalDensity.current) { 42.dp.toPx() }

    Column(
        Modifier
            .fillMaxWidth()
            .pointerInput(hop.id, isManualSeatPreview) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeAccum = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        swipeAccum += dragAmount
                        if (abs(swipeAccum) >= swipeThresholdPx) {
                            change.consume()
                            val dir = if (swipeAccum < 0f) 1 else -1
                            swipeAccum = 0f
                            onSwipeStep(dir)
                        }
                    }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDive
            )
            .padding(horizontal = 24.dp, vertical = 6.dp)
    ) {
        AnimatedContent(
            targetState = Triple(hop.id, seat?.key, isManualSeatPreview),
            transitionSpec = {
                val dir = if (stepDirection >= 0) 1 else -1
                (fadeIn(tween(180)) + slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { dir * (it / 9) }) togetherWith
                    (fadeOut(tween(120)) + slideOutHorizontally(tween(150)) { -dir * (it / 11) })
            },
            label = "editorial_stage"
        ) { (_, _, manualPreview) ->
            Column(Modifier.fillMaxWidth()) {
                // 第一行：完整不截断发言者姓名 + 行内模型大脑图标与型号 + 提及流向 + 右侧时间与跳入图标
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (manualPreview && seat != null) seat.name else hop.speakerName,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                        if (seat != null && !seat.isHuman && seat.brainLabel.isNotEmpty()) {
                            Spacer(Modifier.width(7.dp))
                            ModelBrainIcon(kind = seat.brainKind, size = 14.dp)
                            Spacer(Modifier.width(3.5.dp))
                            Text(
                                seat.brainLabel,
                                fontSize = 11.5.sp,
                                color = Brand.Muted,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                        if (!manualPreview && hop.toShortName.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "→ @${hop.toShortName}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = OpticalCobalt,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    if (!manualPreview && hop.timeText.isNotEmpty()) {
                        Text(
                            hop.timeText,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Brand.Subtle,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                fontFeatureSettings = "tnum"
                            )
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Image(
                        painter = painterResource(R.drawable.ic_rt_dive),
                        contentDescription = "定位原文",
                        modifier = Modifier.size(13.5.dp),
                        alpha = 0.62f
                    )
                }

                Spacer(Modifier.height(6.dp))

                // 第二区：3 行舒展左对齐正文（固定最小高度防上下跳动，阅读体验接近原生杂志）
                val body = if (manualPreview && seat != null) {
                    when {
                        seat.isWorking -> "正在推演处理当前任务，可直接通过下方输入栏补充指令。"
                        seat.isHuman -> "任务发起与关键节点拍板席位。"
                        else -> "当前处于待命状态，轻点下方可直接唤醒并交代下一步。"
                    }
                } else {
                    hop.summary
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp),
                    contentAlignment = Alignment.TopStart
                ) {
                    Text(
                        body,
                        fontSize = 14.sp,
                        lineHeight = 21.5.sp,
                        color = Brand.InkSoft,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ============================================================
// 表冠式鱼眼光学波形刻度尺（零文字、连续横滑阻尼触感）
// ============================================================

@Composable
private fun OpticalWaveformScrubber(
    hops: List<RoundtableHop>,
    currentIndex: Int,
    onScrubTo: (Int) -> Unit,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val latestCount by rememberUpdatedState(hops.size)

    val animIdx by animateFloatAsState(
        targetValue = currentIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "wave_scrub"
    )

    Box(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .padding(horizontal = 24.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun mapX(x: Float): Int {
                        if (latestCount <= 1) return 0
                        val frac = (x / widthPx.toFloat()).coerceIn(0f, 1f)
                        return (frac * (latestCount - 1)).roundToInt().coerceIn(0, latestCount - 1)
                    }
                    onScrubTo(mapX(down.position.x))
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        onScrubTo(mapX(ch.position.x))
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val n = hops.size
            if (n <= 0) return@Canvas
            val maxTicks = min(n, 28)
            val usableW = size.width
            val stepX = if (maxTicks > 1) usableW / (maxTicks - 1) else 0f
            val midY = size.height / 2f

            for (slot in 0 until maxTicks) {
                val hopPos = if (n <= maxTicks) slot.toFloat() else (slot.toFloat() / (maxTicks - 1)) * (n - 1)
                val hopIdx = hopPos.roundToInt().coerceIn(0, n - 1)
                val dist = abs(hopPos - animIdx)
                // 高斯鱼眼隆起曲线：靠近当前选中棒次的刻度自然平滑拱起
                val focus = exp((-dist * dist / 1.8f).toDouble()).toFloat()
                val baseH = (4.5.dp.toPx() + hops[hopIdx].weight * 5.5.dp.toPx())
                val tickH = baseH + focus * 8.5.dp.toPx()
                val x = if (maxTicks > 1) slot * stepX else usableW / 2f
                val isCurrent = dist < 0.45f
                val col = when {
                    isCurrent -> OpticalCobalt
                    focus > 0.25f -> OpticalCobalt.copy(alpha = 0.45f + focus * 0.45f)
                    hopIdx < currentIndex -> Brand.Navy.copy(alpha = 0.34f)
                    else -> Color(0xFFD7DEEE)
                }
                drawLine(
                    color = col,
                    start = Offset(x, midY - tickH / 2f),
                    end = Offset(x, midY + tickH / 2f),
                    strokeWidth = (if (isCurrent) 2.4.dp else 1.5.dp).toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

// ============================================================
// 原生单层传话输入胶囊（去除套娃胶囊，对齐原生输入栏一体质感）
// ============================================================

@Composable
private fun DirectWhisperCapsule(
    target: RoundtableSeat?,
    canSwitchTarget: Boolean,
    sendingBeam: Boolean,
    onTapTargetAvatar: () -> Unit,
    onTriggerWhisper: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFFF3F5FA))
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (target != null) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(enabled = canSwitchTarget) { onTapTargetAvatar() },
                contentAlignment = Alignment.Center
            ) {
                Avatar(target.name, target.avatarUrl, size = 28.dp)
                ModelBrainIcon(
                    kind = target.brainKind,
                    size = 13.5.dp,
                    withCeramicRing = true,
                    ringBorderColor = Color(0xFFF3F5FA),
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
            Spacer(Modifier.width(9.dp))
            Row(
                Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTriggerWhisper
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "@${target.shortRoleName}",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Navy,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (target.isWorking) "补充指令…" else "交代下一步…",
                    fontSize = 13.5.sp,
                    color = Brand.Subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        } else {
            Spacer(Modifier.width(10.dp))
            Text(
                "输入消息…",
                fontSize = 13.5.sp,
                color = Brand.Subtle,
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTriggerWhisper
                    ),
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (sendingBeam) OpticalCobalt else Brand.Ink)
                .clickable(enabled = !sendingBeam, onClick = onTriggerWhisper),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.ic_rt_whisper),
                contentDescription = "传话",
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
