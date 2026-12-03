package com.mtk.keyu

import androidx.activity.compose.BackHandler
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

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
                .shadow(2.dp, CircleShape, ambientColor = Color(0x221B2550), spotColor = Color(0x2A1B2550))
                .clip(CircleShape)
                .background(ringBorderColor)
                .padding(1.3.dp)
                .clip(CircleShape)
                .background(brainTintSurface(kind)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(brainDrawableRes(kind)),
                contentDescription = kind.name,
                modifier = Modifier.fillMaxSize().padding(1.8.dp)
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
// 跨单传话暂存桥（当在全局脉络对另一个子任务点「传话」时，切入目标子单并自动填入 @对象 唤起键盘）
// ============================================================

internal object MissionWhisperBridge {
    private val pending = ConcurrentHashMap<String, MentionTarget>()

    fun stash(issueId: String, target: MentionTarget) {
        if (issueId.isNotEmpty() && target.id.isNotEmpty()) {
            pending[issueId] = target
        }
    }

    fun consume(issueId: String): MentionTarget? =
        if (issueId.isEmpty()) null else pending.remove(issueId)
}

// ============================================================
// 双列并发泳道 + 联动焦点镜 领域模型与全树拉取引擎
// ============================================================

private val OpticalCobalt = Color(0xFF3B5BFF)
private val OpticalCobaltSoft = Color(0xFFEEF2FF)

private val FLOW_MENTION_RE = Regex("\\[([^\\]]+)]\\(mention://(agent|squad|member|all)/([0-9a-fA-F-]+|all)\\)")
private val FLOW_MD_IMG_RE = Regex("!(?:file)?\\[[^\\]]*]\\([^)]*\\)")
private val FLOW_FENCE_RE = Regex("```[\\s\\S]*?```")
private val FLOW_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val FLOW_HEADING_RE = Regex("(?m)^\\s*#{1,6}\\s+")
private val FLOW_LIST_RE = Regex("(?m)^\\s*(?:[-*+]\\s+|\\d+\\.\\s+)")
private val FLOW_QUOTE_RE = Regex("(?m)^\\s*>+\\s*")
private val FLOW_INLINE_RE = Regex("[*_~`]")
private val FLOW_HR_RE = Regex("(?m)^\\s*---+\\s*$")

enum class NodeReportState {
    REPORTED_DONE,   // 已完成并向安排者交差汇报
    REPORTED_REVIEW, // 已汇报结论，等待上级/人类验收拍板
    WORKING,         // 正在并发执行或推演中
    PENDING,         // 排队等待前置阶段接棒
}

data class MissionThreadMsg(
    val id: String,
    val entryId: String?,
    val actorName: String,
    val avatarUrl: String?,
    val isHuman: Boolean,
    val brainKind: ModelBrainKind,
    val timeText: String,
    val text: String,
    val isDispatch: Boolean = false,
    val isReportBack: Boolean = false,
)

data class MissionFlowNode(
    val key: String,
    val issueId: String,
    val identifier: String,
    val shortTitle: String,
    val fullTitle: String,
    val stage: Int?,
    val actorType: String,
    val actorId: String,
    val actorName: String,
    val shortActorName: String,
    val avatarUrl: String?,
    val isHuman: Boolean,
    val canWhisper: Boolean,
    val brainKind: ModelBrainKind,
    val brainLabel: String,
    val reportState: NodeReportState,
    val arrangedByName: String,
    val dispatchAsk: String,
    val midProcess: String,
    val reportConclusion: String,
    val anchorEntryId: String?,
    val isCurrentIssue: Boolean,
    val subNodes: List<MissionFlowNode> = emptyList(),
    val thread: List<MissionThreadMsg> = emptyList(),
)

data class MissionSwimlane(
    val id: String,
    val label: String,
    /** 泳道内的串行节点（单元素即独立并行支线；多元素即 S1->S2->S3 串行闯关，节点内部可挂 subNodes 二级并发）。 */
    val steps: List<MissionFlowNode>,
) {
    val tailState: NodeReportState
        get() = when {
            steps.any { it.reportState == NodeReportState.WORKING || it.subNodes.any { s -> s.reportState == NodeReportState.WORKING } } ->
                NodeReportState.WORKING
            steps.all { it.reportState == NodeReportState.REPORTED_DONE } ->
                NodeReportState.REPORTED_DONE
            steps.any { it.reportState == NodeReportState.REPORTED_REVIEW } ->
                NodeReportState.REPORTED_REVIEW
            else -> steps.lastOrNull()?.reportState ?: NodeReportState.PENDING
        }
}

private data class MissionGraphSnapshot(
    val originNode: MissionFlowNode,
    val lanes: List<MissionSwimlane>,
    val reportedCount: Int,
    val totalBranchCount: Int,
    val gateSummary: String,
    val gateFocusKey: String,
    val allNodesByKey: Map<String, MissionFlowNode>,
)

private data class RawTreeUnit(
    val brief: IssueBrief,
    val timeline: List<TimelineEntry>,
    val activeTasks: List<PendingTask>,
    val children: List<RawTreeUnit> = emptyList(),
)

private val missionTreeCache = ConcurrentHashMap<String, RawTreeUnit>()

private fun deriveShortActor(raw: String): String {
    val clean = raw.trim()
    if (clean.length <= 5) return clean
    val segs = clean.split('-', '_', '·', '/').map { it.trim() }.filter { it.isNotEmpty() }
    if (segs.size >= 2) {
        val last = segs.last()
        if (last.equals("studio", ignoreCase = true) && segs.size >= 2) {
            val prev = segs[segs.size - 2]
            if (prev.length in 2..7) return prev
        }
        if (last.length in 2..6) return last
        return last.take(5)
    }
    return clean.take(5)
}

private fun deriveCompactTaskTitle(title: String, fallback: String, maxChars: Int = 8): String {
    val t = title.trim()
    if (t.isEmpty()) return fallback
    val colonIdx = t.indexOfFirst { it == '：' || it == ':' }
    if (colonIdx in 2..14) {
        var head = t.substring(0, colonIdx)
            .replace(Regex("（[^）]*）|\\([^)]*\\)"), "")
            .trim()
        if (head.length > maxChars && head.endsWith("开发")) {
            head = head.removeSuffix("开发")
        }
        if (head.length in 2..maxChars) return head
        if (head.length > maxChars) return head.take(maxChars - 1) + "…"
    }
    var stripped = t
        .replace(Regex("^v?\\d+(?:\\.\\d+)+[-\\s]*"), "")
        .replace(Regex("（[^）]*）|\\([^)]*\\)"), "")
        .trim()
        .ifEmpty { t }
    if (stripped.length > maxChars && stripped.endsWith("开发")) {
        stripped = stripped.removeSuffix("开发")
    }
    return if (stripped.length <= maxChars) stripped else stripped.take(maxChars - 1) + "…"
}

private fun cleanProse(raw: String, maxChars: Int = 120): String {
    val lead = raw.split(FLOW_HR_RE).firstOrNull()?.takeIf { it.isNotBlank() } ?: raw
    val cleaned = lead
        .replace(FLOW_MENTION_RE) { "@${it.groupValues[1].removePrefix("@")}" }
        .replace(FLOW_MD_IMG_RE, "")
        .replace(FLOW_FENCE_RE, " [代码] ")
        .replace(FLOW_LINK_RE, "$1")
        .replace(FLOW_HEADING_RE, "")
        .replace(FLOW_QUOTE_RE, "")
        .replace(FLOW_LIST_RE, " · ")
        .replace(FLOW_INLINE_RE, "")
        .replace(Regex("^(?:核心结论|结论|审查结论)\\s*[-：:]?\\s*"), "")
        .replace(Regex("\\s*\\n+\\s*"), " ")
        .replace(Regex("(?:\\s*·\\s*)+"), " · ")
        .replace(Regex("^\\s*·\\s*"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (cleaned.isEmpty()) return ""
    return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "…"
}

private fun fmtHm(iso: String): String {
    if (iso.length < 16) return ""
    return runCatching {
        val inst = java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.systemDefault())
        String.format("%02d:%02d", inst.hour, inst.minute)
    }.getOrDefault("")
}

private suspend fun fetchFullMissionTree(
    api: Api,
    currentIssueId: String,
    localIssue: IssueBrief?,
    localTimeline: List<TimelineEntry>,
    localActive: List<PendingTask>,
): RawTreeUnit? = withContext(Dispatchers.IO) {
    runCatching {
        if (AppState.allRuntimes().isEmpty()) {
            runCatching { api.runtimes() }
        }
        val startBrief = localIssue ?: api.issue(currentIssueId)
        var rootBrief = startBrief
        var depth = 0
        while (rootBrief.parentIssueId.isNotEmpty() && depth++ < 3) {
            val p = runCatching { api.issue(rootBrief.parentIssueId) }.getOrNull() ?: break
            rootBrief = p
        }

        val rootTlDef = async {
            if (rootBrief.id == currentIssueId && localTimeline.isNotEmpty()) localTimeline
            else runCatching { api.timeline(rootBrief.id) }.getOrDefault(emptyList())
        }
        val rootActDef = async {
            if (rootBrief.id == currentIssueId) localActive
            else runCatching { api.activeIssueTasks(rootBrief.id) }.getOrDefault(emptyList())
        }
        val l1Kids = runCatching { api.childIssues(rootBrief.id) }.getOrDefault(emptyList())

        val l1Units = coroutineScope {
            l1Kids.take(8).map { c1 ->
                async {
                    val c1Brief = if (c1.id == currentIssueId && localIssue != null) localIssue else runCatching { api.issue(c1.id) }.getOrNull()
                        ?: IssueBrief(
                            id = c1.id, identifier = c1.identifier, title = c1.title, description = "",
                            status = c1.status, statusName = "", assigneeType = c1.assigneeType, assigneeId = c1.assigneeId,
                            parentIssueId = rootBrief.id, stage = c1.stage
                        )
                    val c1Tl = if (c1.id == currentIssueId && localTimeline.isNotEmpty()) localTimeline
                    else runCatching { api.timeline(c1.id) }.getOrDefault(emptyList())
                    val c1Act = if (c1.id == currentIssueId) localActive
                    else runCatching { api.activeIssueTasks(c1.id) }.getOrDefault(emptyList())

                    val l2Kids = runCatching { api.childIssues(c1.id) }.getOrDefault(emptyList())
                    val l2Units = l2Kids.take(6).map { c2 ->
                        async {
                            val c2Brief = if (c2.id == currentIssueId && localIssue != null) localIssue else runCatching { api.issue(c2.id) }.getOrNull()
                                ?: IssueBrief(
                                    id = c2.id, identifier = c2.identifier, title = c2.title, description = "",
                                    status = c2.status, statusName = "", assigneeType = c2.assigneeType, assigneeId = c2.assigneeId,
                                    parentIssueId = c1.id, stage = c2.stage
                                )
                            val c2Tl = if (c2.id == currentIssueId && localTimeline.isNotEmpty()) localTimeline
                            else runCatching { api.timeline(c2.id) }.getOrDefault(emptyList())
                            val c2Act = if (c2.id == currentIssueId) localActive
                            else runCatching { api.activeIssueTasks(c2.id) }.getOrDefault(emptyList())
                            RawTreeUnit(c2Brief, c2Tl, c2Act)
                        }
                    }.awaitAll()

                    RawTreeUnit(c1Brief, c1Tl, c1Act, l2Units)
                }
            }.awaitAll()
        }

        RawTreeUnit(
            brief = rootBrief,
            timeline = rootTlDef.await(),
            activeTasks = rootActDef.await(),
            children = l1Units
        ).also { tree ->
            missionTreeCache[rootBrief.id] = tree
            missionTreeCache[currentIssueId] = tree
        }
    }.getOrNull()
}

private fun resolveActorVisuals(
    actorType: String,
    actorId: String,
    fallbackName: String = "",
    fallbackAvatar: String = "",
): Triple<String, String?, Pair<ModelBrainKind, String>> {
    val name = WorkText.actorName(actorType, actorId, fallbackName)
    val avatar = WorkText.actorAvatar(actorType, actorId, fallbackAvatar)
    val isHuman = actorType == "member"
    val agent = when (actorType) {
        "agent" -> AppState.agent(actorId)
        "squad" -> AppState.squad(actorId)?.leaderId?.takeIf { it.isNotEmpty() }?.let { AppState.agent(it) }
        else -> null
    }
    val runtime = agent?.runtimeId?.takeIf { it.isNotEmpty() }?.let { AppState.runtime(it) }
    val model = agent?.model.orEmpty()
    val provider = runtime?.provider.orEmpty()
    val kind = if (isHuman) ModelBrainKind.GENERIC else resolveModelBrain(model, provider, isSquad = actorType == "squad")
    val label = if (isHuman) "" else modelBrainShortLabel(model, provider, isSquad = actorType == "squad")
    return Triple(name, avatar, kind to label)
}

private fun isMeaningfulDialogueComment(e: TimelineEntry): Boolean =
    !e.deleted &&
        e.kind == "comment" &&
        e.actorType != "system" &&
        !e.content.trimStart().startsWith("These mentions did not start")

private fun unitToFlowNode(
    unit: RawTreeUnit,
    currentIssueId: String,
    liveMsgsByTask: Map<String, List<TaskMsg>>,
    parentArrangerName: String,
    isOrigin: Boolean = false,
): MissionFlowNode {
    val b = unit.brief
    val validComments = unit.timeline.filter(::isMeaningfulDialogueComment)
    val createdAct = unit.timeline.firstOrNull { it.action == "created" }

    // 判定本节点主责执行角色
    val primaryType: String
    val primaryId: String
    if (b.assigneeId.isNotEmpty()) {
        primaryType = b.assigneeType
        primaryId = b.assigneeId
    } else {
        val lastAgentCmt = validComments.lastOrNull { it.actorType == "agent" } ?: validComments.lastOrNull()
        primaryType = lastAgentCmt?.actorType ?: b.creatorType.ifEmpty { "member" }
        primaryId = lastAgentCmt?.actorId ?: b.creatorId
    }
    val (actorName, avatarUrl, brainPair) = resolveActorVisuals(primaryType, primaryId)
    val isHuman = primaryType == "member"
    val canWhisper = when (primaryType) {
        "agent" -> AppState.canInvokeAgent(primaryId)
        "squad" -> AppState.squad(primaryId)?.let { s -> s.leaderId.isEmpty() || AppState.canInvokeAgent(s.leaderId) } == true
        else -> false
    }

    // 谁安排的
    val creatorName = when {
        b.creatorId.isNotEmpty() -> WorkText.actorName(b.creatorType, b.creatorId)
        createdAct != null && createdAct.actorId.isNotEmpty() -> WorkText.actorName(createdAct.actorType, createdAct.actorId, createdAct.actorName)
        parentArrangerName.isNotEmpty() -> parentArrangerName
        else -> "发起人"
    }

    // 递归构建二级并发子任务（一人安排多人）
    val subFlowNodes = unit.children.map { sub ->
        unitToFlowNode(
            unit = sub,
            currentIssueId = currentIssueId,
            liveMsgsByTask = liveMsgsByTask,
            parentArrangerName = actorName,
            isOrigin = false
        )
    }

    // 状态与汇报判定
    val isRunning = unit.activeTasks.isNotEmpty()
    val reportState = when {
        isRunning -> NodeReportState.WORKING
        b.status == "done" -> NodeReportState.REPORTED_DONE
        b.status == "in_review" -> NodeReportState.REPORTED_REVIEW
        b.status == "in_progress" -> {
            val hasExecReply = validComments.any { it.actorId == primaryId }
            if (hasExecReply) NodeReportState.REPORTED_REVIEW else NodeReportState.WORKING
        }
        else -> NodeReportState.PENDING
    }

    // 1. 派单来由
    val descClean = cleanProse(b.description, 95).ifEmpty { b.title }
    val stageNote = if (b.stage != null) "（Stage ${b.stage}）" else ""
    val dispatchAsk = if (isOrigin) {
        descClean
    } else {
        "由 ${deriveShortActor(creatorName)} 安排$stageNote · $descClean"
    }

    // 2. 中间过程
    val midProcess = when {
        subFlowNodes.isNotEmpty() -> {
            val doneSubs = subFlowNodes.count { it.reportState == NodeReportState.REPORTED_DONE || it.reportState == NodeReportState.REPORTED_REVIEW }
            "向下拆解并安排了 ${subFlowNodes.size} 路协同（${subFlowNodes.joinToString("、") { it.shortTitle }}），已收齐 $doneSubs/${subFlowNodes.size} 份汇报。"
        }
        isRunning -> {
            val t = unit.activeTasks.first()
            val msgs = if (b.id == currentIssueId) liveMsgsByTask[t.taskId].orEmpty() else emptyList()
            liveStepHeadline(extractThinkingDigest(t, msgs)).ifEmpty { "正在工作区执行分析与验证…" }
        }
        validComments.size >= 3 -> {
            val midCmt = validComments[validComments.size / 2]
            val midWho = deriveShortActor(WorkText.actorName(midCmt.actorType, midCmt.actorId, midCmt.actorName))
            "历经 ${validComments.size} 轮交锋 · 中途 $midWho：${cleanProse(midCmt.content, 68)}"
        }
        validComments.size == 2 -> {
            val firstCmt = validComments.first()
            cleanProse(firstCmt.content, 82)
        }
        else -> "当前状态：${WorkText.statusLabel(b.status, b.statusName)}"
    }

    // 3. 汇报回执
    val lastReportComment = validComments.lastOrNull { it.actorId == primaryId } ?: validComments.lastOrNull()
    val reportConclusion = when {
        lastReportComment != null && (reportState == NodeReportState.REPORTED_DONE || reportState == NodeReportState.REPORTED_REVIEW) -> {
            val toWhom = if (isOrigin) "全局汇总" else "向 ${deriveShortActor(creatorName)} 汇报"
            "$toWhom：${cleanProse(lastReportComment.content, 108)}"
        }
        isRunning -> "正在持续推进中，完成后将自动向上汇报结论。"
        lastReportComment != null -> cleanProse(lastReportComment.content, 104)
        else -> "等待前置环节交棒后启动执行。"
    }

    // 二级「点进去看细节」完整脉络对话流
    val threadList = mutableListOf<MissionThreadMsg>()
    if (b.description.isNotBlank()) {
        val (_, cAvatar, cBrain) = resolveActorVisuals(b.creatorType, b.creatorId)
        threadList += MissionThreadMsg(
            id = "desc:${b.id}",
            entryId = createdAct?.id,
            actorName = creatorName,
            avatarUrl = cAvatar,
            isHuman = b.creatorType == "member",
            brainKind = cBrain.first,
            timeText = fmtHm(createdAct?.createdAt.orEmpty()),
            text = cleanProse(b.description, 220),
            isDispatch = true,
        )
    }
    validComments.takeLast(12).forEachIndexed { idx, c ->
        val (cName, cAva, cBr) = resolveActorVisuals(c.actorType, c.actorId, c.actorName, c.actorAvatar)
        val isLast = idx == validComments.takeLast(12).lastIndex &&
            (reportState == NodeReportState.REPORTED_DONE || reportState == NodeReportState.REPORTED_REVIEW)
        threadList += MissionThreadMsg(
            id = "cmt:${c.id}",
            entryId = c.id,
            actorName = cName,
            avatarUrl = cAva,
            isHuman = c.actorType == "member",
            brainKind = cBr.first,
            timeText = fmtHm(c.createdAt),
            text = cleanProse(c.content, 240).ifEmpty { "提交了产物附件" },
            isReportBack = isLast,
        )
    }

    val prefix = if (!isOrigin && b.stage != null) "S${b.stage} " else ""
    val maxTitleChars = if (!isOrigin && b.stage != null) 7 else 8
    val shortTitle = prefix + deriveCompactTaskTitle(b.title, b.identifier.ifEmpty { actorName }, maxChars = maxTitleChars)

    return MissionFlowNode(
        key = "issue:${b.id}",
        issueId = b.id,
        identifier = b.identifier,
        shortTitle = shortTitle,
        fullTitle = b.title,
        stage = b.stage,
        actorType = primaryType,
        actorId = primaryId,
        actorName = actorName,
        shortActorName = deriveShortActor(actorName),
        avatarUrl = avatarUrl,
        isHuman = isHuman,
        canWhisper = canWhisper,
        brainKind = brainPair.first,
        brainLabel = brainPair.second,
        reportState = reportState,
        arrangedByName = creatorName,
        dispatchAsk = dispatchAsk,
        midProcess = midProcess,
        reportConclusion = reportConclusion,
        anchorEntryId = lastReportComment?.id,
        isCurrentIssue = b.id == currentIssueId,
        subNodes = subFlowNodes,
        thread = threadList,
    )
}

/**
 * 识别「同级挂单但实为某子分支负责人派发」的协同子任务：
 * 例如分支 A 的执行 Agent 在跟进中新建了子工单 B（creatorId == A.assigneeId），即便 B 的 parent 指向根任务，
 * 在脉络图上也归入 A 的二级分派（一人安排多人），真实还原谁派发给谁、谁向谁回报。
 */
private fun regroupDelegatedSiblings(root: RawTreeUnit): List<RawTreeUnit> {
    val rawKids = root.children
    if (rawKids.size < 2) return rawKids

    val delegatedByHostId = LinkedHashMap<String, MutableList<RawTreeUnit>>()
    val consumedIds = HashSet<String>()

    for (cand in rawKids) {
        val cb = cand.brief
        if (cb.stage != null || cand.children.isNotEmpty()) continue
        if (cb.creatorType != "agent" || cb.creatorId.isEmpty()) continue
        if (cb.creatorId == root.brief.creatorId || cb.creatorId == root.brief.assigneeId) continue

        val host = rawKids.firstOrNull { h ->
            h.brief.id != cb.id &&
                h.brief.id !in consumedIds &&
                h.brief.assigneeType == "agent" &&
                h.brief.assigneeId == cb.creatorId &&
                cb.assigneeId != h.brief.assigneeId
        }
        if (host != null) {
            consumedIds += cb.id
            delegatedByHostId.getOrPut(host.brief.id) { mutableListOf() }.add(cand)
        }
    }

    if (consumedIds.isEmpty()) return rawKids
    return rawKids.filter { it.brief.id !in consumedIds }.map { u ->
        val extra = delegatedByHostId[u.brief.id]
        if (extra.isNullOrEmpty()) u else u.copy(children = u.children + extra)
    }
}

/**
 * 构建完整双列/多轨并发泳道快照：
 * 1. 若存在父子任务树：自动将串行 Stage 归为一条串行闯关泳道，其余并行子单归为并行泳道（内嵌各自二级子单）；
 * 2. 若当前是无子任务的单工单多 AI 协作：按参与发言的智能体/角色提炼并排职责泳道，确保任何任务打开都有清晰全局结构。
 */
private fun buildMissionGraph(
    tree: RawTreeUnit,
    currentIssueId: String,
    liveMsgsByTask: Map<String, List<TaskMsg>>,
): MissionGraphSnapshot {
    val originNode = unitToFlowNode(
        unit = tree.copy(children = emptyList()),
        currentIssueId = currentIssueId,
        liveMsgsByTask = liveMsgsByTask,
        parentArrangerName = "",
        isOrigin = true,
    )

    val allMap = LinkedHashMap<String, MissionFlowNode>()
    allMap[originNode.key] = originNode
    fun register(n: MissionFlowNode) {
        allMap[n.key] = n
        n.subNodes.forEach { register(it) }
    }

    val lanes = mutableListOf<MissionSwimlane>()

    if (tree.children.isNotEmpty()) {
        val organizedChildren = regroupDelegatedSiblings(tree)
        val childNodes = organizedChildren.map {
            unitToFlowNode(it, currentIssueId, liveMsgsByTask, originNode.actorName, isOrigin = false)
        }
        childNodes.forEach { register(it) }

        val staged = childNodes.filter { it.stage != null }.sortedBy { it.stage }
        val unstaged = childNodes.filter { it.stage == null }

        // 特例：只有 1 个直接子任务，且该子任务自己往下分派了多个二级子任务 -> 展开成双列让并发一目了然
        if (staged.isEmpty() && unstaged.size == 1 && unstaged.first().subNodes.size >= 2) {
            val lead = unstaged.first()
            lead.subNodes.forEachIndexed { i, sub ->
                lanes += MissionSwimlane(
                    id = "sublane_$i",
                    label = sub.shortTitle,
                    steps = listOf(sub)
                )
            }
        } else {
            if (staged.isNotEmpty()) {
                lanes += MissionSwimlane(
                    id = "lane_staged",
                    label = "阶段流水线",
                    steps = staged
                )
            }
            unstaged.forEachIndexed { idx, node ->
                lanes += MissionSwimlane(
                    id = "lane_par_$idx",
                    label = node.shortTitle,
                    steps = listOf(node)
                )
            }
        }
    } else {
        // 单工单多角色协作：从时间线提炼各参与 AI/成员的领命与汇报轨迹
        val validCmts = tree.timeline.filter(::isMeaningfulDialogueComment)
        val distinctActors = LinkedHashMap<String, MutableList<TimelineEntry>>()
        validCmts.forEach { c ->
            if (c.actorId.isNotEmpty()) {
                distinctActors.getOrPut("${c.actorType}:${c.actorId}") { mutableListOf() }.add(c)
            }
        }
        val aiEntries = distinctActors.entries.filter { it.key.startsWith("agent:") || it.key.startsWith("squad:") }
        val targetEntries = aiEntries.ifEmpty { distinctActors.entries.toList() }.take(4)

        targetEntries.forEachIndexed { idx, (actorKey, cmts) ->
            val parts = actorKey.split(':')
            val aType = parts[0]
            val aId = parts.getOrElse(1) { "" }
            val firstC = cmts.first()
            val lastC = cmts.last()
            val (aName, aAva, br) = resolveActorVisuals(aType, aId, firstC.actorName, firstC.actorAvatar)
            val isActWorking = tree.activeTasks.any { it.chatSessionId == aId }
            val st = when {
                isActWorking -> NodeReportState.WORKING
                tree.brief.status == "done" -> NodeReportState.REPORTED_DONE
                else -> NodeReportState.REPORTED_REVIEW
            }
            val roleThread = cmts.takeLast(8).mapIndexed { cIdx, c ->
                MissionThreadMsg(
                    id = "rc:${c.id}",
                    entryId = c.id,
                    actorName = aName,
                    avatarUrl = aAva,
                    isHuman = aType == "member",
                    brainKind = br.first,
                    timeText = fmtHm(c.createdAt),
                    text = cleanProse(c.content, 220),
                    isReportBack = cIdx == cmts.takeLast(8).lastIndex
                )
            }
            val roleNode = MissionFlowNode(
                key = "role:$actorKey",
                issueId = tree.brief.id,
                identifier = tree.brief.identifier,
                shortTitle = deriveShortActor(aName),
                fullTitle = "${tree.brief.title} · $aName",
                stage = null,
                actorType = aType,
                actorId = aId,
                actorName = aName,
                shortActorName = deriveShortActor(aName),
                avatarUrl = aAva,
                isHuman = aType == "member",
                canWhisper = aType == "agent" && AppState.canInvokeAgent(aId),
                brainKind = br.first,
                brainLabel = br.second,
                reportState = st,
                arrangedByName = originNode.arrangedByName,
                dispatchAsk = cleanProse(tree.brief.description.ifEmpty { tree.brief.title }, 90),
                midProcess = if (cmts.size > 1) "在本任务内进行了 ${cmts.size} 次响应推进" else "参与本任务协作响应",
                reportConclusion = cleanProse(lastC.content, 110),
                anchorEntryId = lastC.id,
                isCurrentIssue = true,
                thread = roleThread,
            )
            register(roleNode)
            lanes += MissionSwimlane(id = "role_lane_$idx", label = roleNode.shortTitle, steps = listOf(roleNode))
        }
    }

    if (lanes.isEmpty()) {
        lanes += MissionSwimlane(id = "origin_only", label = originNode.shortTitle, steps = listOf(originNode))
    }

    // 统计全部叶子/阶段节点的汇报完成度
    val leafNodes = allMap.values.filter { it.key != originNode.key }
        .ifEmpty { listOf(originNode) }
    val reportedCnt = leafNodes.count {
        it.reportState == NodeReportState.REPORTED_DONE || it.reportState == NodeReportState.REPORTED_REVIEW
    }
    val totalCnt = leafNodes.size.coerceAtLeast(1)

    val workingNode = leafNodes.firstOrNull { it.reportState == NodeReportState.WORKING }
    val reviewNode = leafNodes.firstOrNull { it.reportState == NodeReportState.REPORTED_REVIEW }
    val gateFocus = workingNode ?: reviewNode ?: originNode

    val gateSummary = when {
        workingNode != null -> "正在推进 · ${workingNode.shortActorName} 执行中"
        reviewNode != null -> "待收口拍板 · ${reviewNode.shortActorName} 已汇报"
        leafNodes.all { it.reportState == NodeReportState.REPORTED_DONE } -> "全部支线已汇报闭环"
        else -> "全局进度 $reportedCnt / $totalCnt 已汇报"
    }

    return MissionGraphSnapshot(
        originNode = originNode,
        lanes = lanes,
        reportedCount = reportedCnt,
        totalBranchCount = totalCnt,
        gateSummary = gateSummary,
        gateFocusKey = gateFocus.key,
        allNodesByKey = allMap,
    )
}

// ============================================================
// 主视图：上半屏双列并发泳道 + 下半屏联动焦点镜 + 二级滑入子单抽屉
// ============================================================

@Composable
internal fun WorkRoundtableOverlay(
    visible: Boolean,
    api: Api,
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
    onWhisperSeat: (target: MentionTarget) -> Unit,
) {
    val agentsVer = AppState.agentsVersion.intValue
    val runtimesVer = AppState.runtimesVersion.intValue
    val squadsVer = AppState.squadsVersion.intValue

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) +
            slideInVertically(spring(dampingRatio = 0.86f, stiffness = 380f)) { it / 10 } +
            scaleIn(spring(dampingRatio = 0.86f, stiffness = 380f), initialScale = 0.96f),
        exit = fadeOut(tween(160)) +
            slideOutVertically(tween(160)) { it / 12 } +
            scaleOut(tween(160), targetScale = 0.97f),
        modifier = Modifier.fillMaxSize().zIndex(20f)
    ) {
        val view = LocalView.current
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()

        // 1. 先用本机已有缓存秒出初版结构，同时后台并发拉齐完整 2 层父子孙任务树
        val fallbackLocalTree = remember(issue, issueId, entries, activeTasks, children, originChain, rootChildren) {
            val rootB = originChain.firstOrNull() ?: issue ?: IssueBrief(
                id = issueId, identifier = identifierHint, title = titleHint, description = "",
                status = "in_progress", statusName = "", assigneeType = "", assigneeId = ""
            )
            val sourceKids = if (originChain.isNotEmpty() && rootChildren.isNotEmpty()) rootChildren else children
            val kidUnits = sourceKids.map { c ->
                val isCur = c.id == issueId
                RawTreeUnit(
                    brief = if (isCur && issue != null) issue else IssueBrief(
                        id = c.id, identifier = c.identifier, title = c.title, description = "",
                        status = c.status, statusName = "", assigneeType = c.assigneeType, assigneeId = c.assigneeId,
                        parentIssueId = rootB.id, stage = c.stage
                    ),
                    timeline = if (isCur) entries else emptyList(),
                    activeTasks = if (isCur) activeTasks else activeChildTasks.filter { it.first.id == c.id }.map { it.second }
                )
            }
            RawTreeUnit(
                brief = rootB,
                timeline = if (rootB.id == issueId) entries else emptyList(),
                activeTasks = if (rootB.id == issueId) activeTasks else emptyList(),
                children = kidUnits
            )
        }

        var loadedTree by remember(issueId) {
            mutableStateOf(missionTreeCache[issueId] ?: fallbackLocalTree)
        }
        var syncingTree by remember(issueId) { mutableStateOf(missionTreeCache[issueId] == null) }

        LaunchedEffect(issueId, visible) {
            if (!visible) return@LaunchedEffect
            syncingTree = true
            val full = fetchFullMissionTree(api, issueId, issue, entries, activeTasks)
            if (full != null) {
                loadedTree = full
            }
            syncingTree = false
        }

        val graph = remember(loadedTree, issueId, liveMsgsByTask, agentsVer, runtimesVer, squadsVer) {
            buildMissionGraph(loadedTree, issueId, liveMsgsByTask)
        }

        // 默认选中：优先当前打开的子分支，其次当前需要关注的停球点
        var selectedKey by remember(issueId) {
            val curMatch = graph.allNodesByKey.values.firstOrNull { it.isCurrentIssue && it.key != graph.originNode.key }
            mutableStateOf(curMatch?.key ?: graph.gateFocusKey)
        }
        LaunchedEffect(graph.allNodesByKey.keys) {
            if (selectedKey !in graph.allNodesByKey) {
                val curMatch = graph.allNodesByKey.values.firstOrNull { it.isCurrentIssue && it.key != graph.originNode.key }
                selectedKey = curMatch?.key ?: graph.gateFocusKey
            }
        }
        val selectedNode = graph.allNodesByKey[selectedKey] ?: graph.originNode

        // 二级「点进去看细节」子单完整对话抽屉状态
        var deepDiveNodeKey by remember(issueId) { mutableStateOf<String?>(null) }
        val deepNode = deepDiveNodeKey?.let { graph.allNodesByKey[it] }

        BackHandler(enabled = deepNode != null) {
            deepDiveNodeKey = null
        }

        // 顶部手势顺滑下拉关闭
        val sheetOffsetY = remember { Animatable(0f) }
        val dismissThresholdPx = with(density) { 92.dp.toPx() }
        val dragFraction = (sheetOffsetY.value / (dismissThresholdPx * 3.2f)).coerceIn(0f, 1f)

        val inf = rememberInfiniteTransition(label = "flow_pulse")
        val pulsePhase by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "pulse"
        )
        val spinAngle by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
            label = "spin"
        )

        fun triggerWhisperFor(node: MissionFlowNode) {
            view.tickHaptic(strong = true)
            val target = MentionTarget(node.actorType, node.actorId, node.actorName, node.avatarUrl)
            onDismiss()
            if (node.issueId == issueId || node.issueId.isEmpty()) {
                if (!node.isHuman) onWhisperSeat(target)
            } else {
                if (!node.isHuman) {
                    MissionWhisperBridge.stash(node.issueId, target)
                }
                onSwitchIssue(node.issueId, node.fullTitle, node.identifier)
            }
        }

        fun diveIntoRealIssue(node: MissionFlowNode, entryId: String? = node.anchorEntryId) {
            view.tickHaptic()
            onDismiss()
            if (node.issueId == issueId || node.issueId.isEmpty()) {
                onDiveToEntry(entryId)
            } else {
                onSwitchIssue(node.issueId, node.fullTitle, node.identifier)
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0E121B).copy(alpha = (0.36f * (1f - dragFraction)).coerceIn(0f, 0.36f)))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = sheetOffsetY.value
                        val sc = 1f - dragFraction * 0.045f
                        scaleX = sc
                        scaleY = sc
                        if (sheetOffsetY.value > 2f) {
                            shape = RoundedCornerShape(topStart = 28.dp.toPx(), topEnd = 28.dp.toPx())
                            clip = true
                        }
                    }
                    .background(Color.White)
                    .systemBarsPadding()
            ) {
                Column(Modifier.fillMaxSize()) {
                    // ---- 1. 顶部下拉把手 + 唯一开端工作目标锚点（支持点击切回查看源头说明） ----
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
                                            onDismiss()
                                        } else {
                                            scope.launch { sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 460f)) }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch { sheetOffsetY.animateTo(0f, spring()) }
                                    }
                                )
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                view.tickHaptic()
                                selectedKey = graph.originNode.key
                            }
                            .padding(start = 20.dp, end = 16.dp, top = 7.dp, bottom = 10.dp)
                    ) {
                        Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .width(34.dp)
                                    .height(3.8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFDCE1EE))
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (selectedKey == graph.originNode.key) OpticalCobalt else Brand.Navy)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                buildString {
                                    append("开端目标")
                                    if (graph.originNode.identifier.isNotEmpty()) {
                                        append(" · ")
                                        append(graph.originNode.identifier)
                                    }
                                    if (graph.lanes.size > 1) {
                                        append(" · ${graph.lanes.size} 路并发")
                                    }
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selectedKey == graph.originNode.key) OpticalCobalt else Brand.Muted,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            Spacer(Modifier.weight(1f))
                            if (syncingTree) {
                                Canvas(Modifier.size(11.dp)) {
                                    rotate(spinAngle) {
                                        drawArc(
                                            color = OpticalCobalt,
                                            startAngle = 0f,
                                            sweepAngle = 240f,
                                            useCenter = false,
                                            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                "${graph.reportedCount}/${graph.totalBranchCount} 已汇报",
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Navy,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    fontFeatureSettings = "tnum"
                                )
                            )
                            Spacer(Modifier.width(12.dp))
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "收起",
                                tint = Brand.Muted,
                                modifier = Modifier
                                    .pressOutset(8.dp, 8.dp, CircleShape, onClick = onDismiss)
                                    .size(19.dp)
                            )
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            graph.originNode.fullTitle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }

                    HorizontalDivider(color = Color(0xFFEDF0F7), thickness = 0.6.dp)

                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val maxRunwayH = maxHeight * 0.55f
                        Column(Modifier.fillMaxSize()) {
                            // ---- 2. 上半屏：自适应高度双列并发泳道全景图（紧凑任务零留白，长链路顺滑内滚） ----
                            DualLaneRunwaySection(
                                graph = graph,
                                selectedKey = selectedKey,
                                pulsePhase = pulsePhase,
                                spinAngle = spinAngle,
                                onSelectNode = { key ->
                                    if (selectedKey != key) {
                                        view.tickHaptic()
                                        selectedKey = key
                                    } else {
                                        // 已选中节点再次轻点 -> 直接「点进去看细节」打开子单交锋抽屉！
                                        view.tickHaptic(strong = true)
                                        deepDiveNodeKey = key
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = maxRunwayH)
                            )

                            HorizontalDivider(color = Color(0xFFE8ECF5), thickness = 0.8.dp)

                            // ---- 3. 下半屏：联动因果焦点镜（「点过去」即刻展示派单→过程→汇报，「点进去」滑入子单对话） ----
                            CausalityFocusLensSection(
                                node = selectedNode,
                                onOpenDeepThread = {
                                    view.tickHaptic()
                                    deepDiveNodeKey = selectedNode.key
                                },
                                onJumpToIssue = { diveIntoRealIssue(selectedNode) },
                                onTriggerWhisper = { triggerWhisperFor(selectedNode) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }

                // ---- 4. 二级「点进去看细节」子任务完整交锋滑入页（支持右滑/返回键秒退回全局图） ----
                AnimatedVisibility(
                    visible = deepNode != null,
                    enter = slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 400f)) { it } + fadeIn(tween(150)),
                    exit = slideOutHorizontally(tween(190, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(140)),
                    modifier = Modifier.fillMaxSize().zIndex(10f)
                ) {
                    val targetNode = deepNode ?: return@AnimatedVisibility
                    DeepSubThreadSheet(
                        node = targetNode,
                        isSameIssue = targetNode.issueId == issueId,
                        onBackToMap = {
                            view.tickHaptic()
                            deepDiveNodeKey = null
                        },
                        onOpenRealIssue = { entryId ->
                            diveIntoRealIssue(targetNode, entryId ?: targetNode.anchorEntryId)
                        },
                        onWhisperHere = {
                            triggerWhisperFor(targetNode)
                        }
                    )
                }
            }
        }
    }
}

// ============================================================
// 上半屏组件：双列/多列并发分合泳道全景画布
// ============================================================

private fun partitionIntoTwoColumns(lanes: List<MissionSwimlane>): Pair<List<MissionSwimlane>, List<MissionSwimlane>> {
    if (lanes.size <= 1) return lanes to emptyList()
    val left = mutableListOf<MissionSwimlane>()
    val right = mutableListOf<MissionSwimlane>()
    var leftW = 0
    var rightW = 0

    fun estimateWeight(lane: MissionSwimlane): Int =
        lane.steps.sumOf { s -> 2 + if (s.subNodes.isEmpty()) 0 else 2 * ((s.subNodes.size + 1) / 2) }.coerceAtLeast(2)

    lanes.forEachIndexed { idx, lane ->
        val w = estimateWeight(lane)
        when {
            idx == 0 -> {
                left += lane
                leftW += w
            }
            idx == 1 -> {
                right += lane
                rightW += w
            }
            leftW <= rightW -> {
                left += lane
                leftW += w
            }
            else -> {
                right += lane
                rightW += w
            }
        }
    }
    return left to right
}

private fun aggregateColumnState(colLanes: List<MissionSwimlane>): NodeReportState = when {
    colLanes.any { it.tailState == NodeReportState.WORKING } -> NodeReportState.WORKING
    colLanes.any { it.tailState == NodeReportState.REPORTED_REVIEW } -> NodeReportState.REPORTED_REVIEW
    colLanes.all { it.tailState == NodeReportState.REPORTED_DONE } -> NodeReportState.REPORTED_DONE
    else -> colLanes.lastOrNull()?.tailState ?: NodeReportState.PENDING
}

@Composable
private fun DualLaneRunwaySection(
    graph: MissionGraphSnapshot,
    selectedKey: String,
    pulsePhase: Float,
    spinAngle: Float,
    onSelectNode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vScroll = rememberScrollState()
    val canFadeTop = vScroll.value > 6
    val canFadeBot = vScroll.value < vScroll.maxValue - 6

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    0.0f to Color(0xFFFAFBFD),
                    1.0f to Color(0xFFF3F6FC)
                )
            )
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fadeH = 16.dp.toPx()
                if (canFadeTop) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black),
                            startY = 0f,
                            endY = fadeH
                        ),
                        size = Size(size.width, fadeH),
                        blendMode = BlendMode.DstIn
                    )
                }
                if (canFadeBot) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black, Color.Transparent),
                            startY = size.height - fadeH,
                            endY = size.height
                        ),
                        topLeft = Offset(0f, size.height - fadeH),
                        size = Size(size.width, fadeH),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(vScroll)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val lanes = graph.lanes
            val (leftCol, rightCol) = remember(lanes) { partitionIntoTwoColumns(lanes) }
            val isDual = rightCol.isNotEmpty()
            val colStates = remember(leftCol, rightCol) {
                if (isDual) listOf(aggregateColumnState(leftCol), aggregateColumnState(rightCol))
                else listOf(aggregateColumnState(leftCol))
            }

            // 1. 顶部开端分流流体管线（严格与下方左/右双列中心 100% 像素对齐）
            if (isDual) {
                FluidForkOrMergeCanvas(
                    laneStates = colStates,
                    isFork = true,
                    pulsePhase = pulsePhase,
                    gapDp = 10.dp,
                    strokeWidthDp = 1.8.dp,
                    showParticles = true,
                    modifier = Modifier.fillMaxWidth().height(18.dp)
                )
            } else {
                VerticalPinLine(solid = true, height = 10.dp)
            }

            // 2. 并行泳道主体：竖屏永远一屏尽览全部分支（双列均衡排布，零横向隐藏溢出）
            if (!isDual) {
                Column(
                    Modifier.fillMaxWidth(0.84f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    leftCol.forEach { lane ->
                        SwimlaneColumnContent(
                            lane = lane,
                            selectedKey = selectedKey,
                            pulsePhase = pulsePhase,
                            spinAngle = spinAngle,
                            onSelectNode = onSelectNode
                        )
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    listOf(leftCol to colStates[0], rightCol to colStates[1]).forEach { (colLanes, colSt) ->
                        Column(
                            Modifier.weight(1f).fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            colLanes.forEachIndexed { idx, lane ->
                                if (idx > 0) Spacer(Modifier.height(8.dp))
                                SwimlaneColumnContent(
                                    lane = lane,
                                    selectedKey = selectedKey,
                                    pulsePhase = pulsePhase,
                                    spinAngle = spinAngle,
                                    onSelectNode = onSelectNode
                                )
                            }
                            // 自动补齐较短一列底部的垂直汇合延长线，与底部合流管线 100% 无缝衔接
                            val closedOrActive = colSt == NodeReportState.REPORTED_DONE || colSt == NodeReportState.REPORTED_REVIEW
                            Canvas(Modifier.width(4.dp).weight(1f)) {
                                if (size.height > 1.dp.toPx()) {
                                    val stemColor = when {
                                        colSt == NodeReportState.REPORTED_REVIEW || colSt == NodeReportState.WORKING -> OpticalCobalt
                                        closedOrActive -> Brand.Navy
                                        else -> Color(0xFFD5DCEB)
                                    }
                                    drawLine(
                                        color = stemColor,
                                        start = Offset(size.width / 2f, 0f),
                                        end = Offset(size.width / 2f, size.height),
                                        strokeWidth = 1.8.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        pathEffect = if (closedOrActive || colSt == NodeReportState.WORKING) null
                                        else PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. 底部向内合流汇报管线（已汇报 = 实线汇合；未完成 = 待合拢浅轨）
            if (isDual) {
                FluidForkOrMergeCanvas(
                    laneStates = colStates,
                    isFork = false,
                    pulsePhase = pulsePhase,
                    gapDp = 10.dp,
                    strokeWidthDp = 1.8.dp,
                    showParticles = true,
                    modifier = Modifier.fillMaxWidth().height(20.dp)
                )
            } else {
                val closed = colStates.firstOrNull() == NodeReportState.REPORTED_DONE ||
                    colStates.firstOrNull() == NodeReportState.REPORTED_REVIEW
                VerticalPinLine(solid = closed, height = 12.dp)
            }

            // 4. 底部全局收口停球锚点
            val gateSelected = selectedKey == graph.gateFocusKey
            val allClosed = graph.lanes.all { it.tailState == NodeReportState.REPORTED_DONE }
            Row(
                Modifier
                    .shadow(
                        elevation = if (gateSelected) 6.dp else 2.dp,
                        shape = CircleShape,
                        ambientColor = if (allClosed) Color(0x181B2550) else OpticalCobalt.copy(alpha = 0.22f)
                    )
                    .clip(CircleShape)
                    .background(if (allClosed) Color.White else OpticalCobaltSoft)
                    .border(
                        width = if (gateSelected) 1.5.dp else 0.9.dp,
                        color = if (gateSelected || !allClosed) OpticalCobalt.copy(alpha = 0.65f) else Color(0xFFD5DCEF),
                        shape = CircleShape
                    )
                    .clickable { onSelectNode(graph.gateFocusKey) }
                    .padding(horizontal = 13.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                    if (!allClosed) {
                        Box(
                            Modifier
                                .size((7f + pulsePhase * 5f).dp)
                                .clip(CircleShape)
                                .background(OpticalCobalt.copy(alpha = (1f - pulsePhase) * 0.35f))
                        )
                    }
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (allClosed) Brand.Navy else OpticalCobalt)
                    )
                }
                Text(
                    graph.gateSummary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (allClosed) Brand.Navy else OpticalCobalt,
                    maxLines = 1,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}

@Composable
private fun FluidForkOrMergeCanvas(
    laneStates: List<NodeReportState>,
    isFork: Boolean,
    pulsePhase: Float,
    gapDp: Dp = 10.dp,
    strokeWidthDp: Dp = 1.8.dp,
    showParticles: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val count = laneStates.size.coerceAtLeast(2)
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

        val gapPx = gapDp.toPx()
        val colW = (w - gapPx * (count - 1)) / count

        for (i in 0 until count) {
            val lx = colW * i + colW / 2f + gapPx * i
            val st = laneStates[i]
            val startX = if (isFork) cx else lx
            val startY = 0f
            val endX = if (isFork) lx else cx
            val endY = h

            val path = Path().apply {
                moveTo(startX, startY)
                cubicTo(
                    startX, h * 0.56f,
                    endX, h * 0.44f,
                    endX, endY
                )
            }

            val closedOrActive = if (isFork) {
                st != NodeReportState.PENDING
            } else {
                st == NodeReportState.REPORTED_DONE || st == NodeReportState.REPORTED_REVIEW
            }

            val strokeCol = when {
                !closedOrActive -> Color(0xFFD5DCEB)
                !isFork && st == NodeReportState.REPORTED_REVIEW -> OpticalCobalt
                st == NodeReportState.WORKING -> OpticalCobalt
                else -> Brand.Navy
            }

            drawPath(
                path = path,
                color = strokeCol,
                style = Stroke(
                    width = strokeWidthDp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = if (closedOrActive) null else dashEffect
                )
            )

            if (showParticles && ((!isFork && st == NodeReportState.REPORTED_REVIEW) || (isFork && st == NodeReportState.WORKING))) {
                val t = pulsePhase.coerceIn(0f, 1f)
                val mt = 1f - t
                val px = mt * mt * mt * startX +
                    3f * mt * mt * t * startX +
                    3f * mt * t * t * endX +
                    t * t * t * endX
                val py = mt * mt * mt * startY +
                    3f * mt * mt * t * (h * 0.56f) +
                    3f * mt * t * t * (h * 0.44f) +
                    t * t * t * endY
                drawCircle(OpticalCobalt.copy(alpha = 0.28f), radius = 4.2.dp.toPx(), center = Offset(px, py))
                drawCircle(OpticalCobalt, radius = 2.1.dp.toPx(), center = Offset(px, py))
            }
        }
    }
}

@Composable
private fun VerticalPinLine(solid: Boolean, height: Dp = 8.dp, highlightCobalt: Boolean = false) {
    Canvas(Modifier.width(4.dp).height(height)) {
        drawLine(
            color = when {
                highlightCobalt -> OpticalCobalt
                solid -> Brand.Navy
                else -> Color(0xFFD6DDEC)
            },
            start = Offset(size.width / 2f, 0f),
            end = Offset(size.width / 2f, size.height),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun SwimlaneColumnContent(
    lane: MissionSwimlane,
    selectedKey: String,
    pulsePhase: Float,
    spinAngle: Float,
    onSelectNode: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        lane.steps.forEachIndexed { idx, step ->
            if (idx > 0) {
                val prevDone = lane.steps[idx - 1].reportState == NodeReportState.REPORTED_DONE ||
                    lane.steps[idx - 1].reportState == NodeReportState.REPORTED_REVIEW
                VerticalPinLine(solid = prevDone, height = 8.dp)
            }

            PorcelainSwimlanePod(
                node = step,
                isSelected = step.key == selectedKey,
                spinAngle = spinAngle,
                onClick = { onSelectNode(step.key) }
            )

            // 下挂子任务（1 人委派 1 人 = 单线紧凑缩进卡；1 人安排多人 = 二级双轨分合胶囊）
            if (step.subNodes.size == 1) {
                val sub = step.subNodes.first()
                val reported = sub.reportState == NodeReportState.REPORTED_DONE || sub.reportState == NodeReportState.REPORTED_REVIEW
                VerticalPinLine(
                    solid = sub.reportState != NodeReportState.PENDING,
                    height = 8.dp,
                    highlightCobalt = sub.reportState == NodeReportState.WORKING || sub.reportState == NodeReportState.REPORTED_REVIEW
                )
                SubBranchSinglePod(
                    node = sub,
                    isSelected = sub.key == selectedKey,
                    spinAngle = spinAngle,
                    onClick = { onSelectNode(sub.key) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                )
                if (idx < lane.steps.lastIndex) {
                    VerticalPinLine(solid = reported, height = 6.dp)
                }
            } else if (step.subNodes.size >= 2) {
                val subStates = step.subNodes.map { it.reportState }
                FluidForkOrMergeCanvas(
                    laneStates = subStates.take(2),
                    isFork = true,
                    pulsePhase = pulsePhase,
                    gapDp = 5.dp,
                    strokeWidthDp = 1.4.dp,
                    showParticles = false,
                    modifier = Modifier.fillMaxWidth().height(12.dp)
                )

                val pairs = step.subNodes.chunked(2)
                pairs.forEachIndexed { pIdx, rowItems ->
                    if (pIdx > 0) Spacer(Modifier.height(5.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        rowItems.forEach { sub ->
                            SubBranchMiniPod(
                                node = sub,
                                isSelected = sub.key == selectedKey,
                                spinAngle = spinAngle,
                                onClick = { onSelectNode(sub.key) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                FluidForkOrMergeCanvas(
                    laneStates = subStates.take(2),
                    isFork = false,
                    pulsePhase = pulsePhase,
                    gapDp = 5.dp,
                    strokeWidthDp = 1.4.dp,
                    showParticles = false,
                    modifier = Modifier.fillMaxWidth().height(12.dp)
                )
            }
        }
    }
}

@Composable
private fun PorcelainSwimlanePod(
    node: MissionFlowNode,
    isSelected: Boolean,
    spinAngle: Float,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.02f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "pod_scale"
    )
    val shape = RoundedCornerShape(13.dp)

    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (isSelected) 8.dp else 2.dp,
                shape = shape,
                ambientColor = if (isSelected) OpticalCobalt.copy(alpha = 0.25f) else Color(0x121B2550),
                spotColor = if (isSelected) OpticalCobalt.copy(alpha = 0.30f) else Color(0x1A1B2550)
            )
            .clip(shape)
            .background(Color.White)
            .border(
                width = if (isSelected) 1.6.dp else 0.8.dp,
                color = when {
                    isSelected -> OpticalCobalt
                    node.reportState == NodeReportState.REPORTED_REVIEW -> OpticalCobalt.copy(alpha = 0.38f)
                    else -> Color(0xFFE4E8F3)
                },
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(29.dp)) {
            Avatar(node.actorName, node.avatarUrl, size = 27.dp)
            if (!node.isHuman) {
                ModelBrainIcon(
                    kind = node.brainKind,
                    size = 12.5.dp,
                    withCeramicRing = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    node.shortTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (node.isCurrentIssue) {
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(4.5.dp).clip(CircleShape).background(OpticalCobalt))
                }
            }
            Spacer(Modifier.height(2.5.dp))
            NodeMicroStatusRow(node = node, spinAngle = spinAngle)
        }
    }
}

@Composable
private fun SubBranchSinglePod(
    node: MissionFlowNode,
    isSelected: Boolean,
    spinAngle: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier = modifier
            .shadow(
                elevation = if (isSelected) 6.dp else 1.5.dp,
                shape = shape,
                ambientColor = if (isSelected) OpticalCobalt.copy(alpha = 0.24f) else Color(0x101B2550)
            )
            .clip(shape)
            .background(Color.White)
            .border(
                width = if (isSelected) 1.5.dp else 0.8.dp,
                color = if (isSelected) OpticalCobalt else Color(0xFFDCE2F2),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(23.dp)) {
            Avatar(node.actorName, node.avatarUrl, size = 21.dp)
            if (!node.isHuman) {
                ModelBrainIcon(
                    kind = node.brainKind,
                    size = 10.5.dp,
                    withCeramicRing = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                node.shortTitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            Spacer(Modifier.height(1.5.dp))
            NodeMicroStatusRow(node = node, spinAngle = spinAngle, compact = true)
        }
    }
}

@Composable
private fun SubBranchMiniPod(
    node: MissionFlowNode,
    isSelected: Boolean,
    spinAngle: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.5.dp)
    Column(
        modifier = modifier
            .shadow(
                elevation = if (isSelected) 6.dp else 1.5.dp,
                shape = shape,
                ambientColor = if (isSelected) OpticalCobalt.copy(alpha = 0.24f) else Color(0x101B2550)
            )
            .clip(shape)
            .background(Color.White)
            .border(
                width = if (isSelected) 1.5.dp else 0.8.dp,
                color = if (isSelected) OpticalCobalt else Color(0xFFDCE2F2),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(24.dp)) {
            Avatar(node.actorName, node.avatarUrl, size = 22.dp)
            if (!node.isHuman) {
                ModelBrainIcon(
                    kind = node.brainKind,
                    size = 11.dp,
                    withCeramicRing = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            node.shortTitle,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = Brand.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
        Spacer(Modifier.height(1.5.dp))
        NodeMicroStatusRow(node = node, spinAngle = spinAngle, compact = true)
    }
}

@Composable
private fun NodeMicroStatusRow(
    node: MissionFlowNode,
    spinAngle: Float,
    compact: Boolean = false,
) {
    val fontSize = if (compact) 9.sp else 10.sp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        when (node.reportState) {
            NodeReportState.WORKING -> {
                Canvas(Modifier.size(if (compact) 8.dp else 9.dp)) {
                    rotate(spinAngle) {
                        drawArc(
                            color = OpticalCobalt,
                            startAngle = 0f,
                            sweepAngle = 250f,
                            useCenter = false,
                            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
                Text(
                    "执行中",
                    fontSize = fontSize,
                    fontWeight = FontWeight.Medium,
                    color = OpticalCobalt,
                    maxLines = 1,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            NodeReportState.REPORTED_DONE -> {
                Text(
                    if (compact) "↩ 已汇报" else "↩ ${node.shortActorName} · 已汇报",
                    fontSize = fontSize,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            NodeReportState.REPORTED_REVIEW -> {
                Text(
                    if (compact) "↩ 待验收" else if (node.subNodes.isNotEmpty()) "派${node.subNodes.size}人 · 待验收" else "↩ 已汇报 · 待验",
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    color = OpticalCobalt,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            NodeReportState.PENDING -> {
                Text(
                    "待接棒",
                    fontSize = fontSize,
                    color = Brand.Subtle,
                    maxLines = 1,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}

// ============================================================
// 下半屏组件：联动因果焦点镜（无框纯排版精读 + 底部直接传话）
// ============================================================

@Composable
private fun CausalityFocusLensSection(
    node: MissionFlowNode,
    onOpenDeepThread: () -> Unit,
    onJumpToIssue: () -> Unit,
    onTriggerWhisper: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color.White)
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp)
    ) {
        AnimatedContent(
            targetState = node.key,
            transitionSpec = {
                (fadeIn(tween(170)) + slideInVertically(tween(190, easing = FastOutSlowInEasing)) { it / 14 }) togetherWith
                    fadeOut(tween(110))
            },
            modifier = Modifier.weight(1f),
            label = "focus_lens"
        ) { _ ->
            Column(Modifier.fillMaxSize()) {
                // 标题栏：完整角色姓名 + 模型大脑徽章 + 子任务锚点说明 + 右侧「点进去看细节」入口
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(node.actorName, node.avatarUrl, size = 30.dp)
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                node.actorName,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            if (!node.isHuman && node.brainLabel.isNotEmpty()) {
                                Spacer(Modifier.width(6.dp))
                                ModelBrainIcon(kind = node.brainKind, size = 13.5.dp)
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    node.brainLabel,
                                    fontSize = 11.sp,
                                    color = Brand.Muted,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            buildString {
                                if (node.identifier.isNotEmpty()) {
                                    append(node.identifier)
                                    append(" · ")
                                }
                                append(node.fullTitle)
                            },
                            fontSize = 11.sp,
                            color = Brand.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(
                        Modifier
                            .pressOutset(6.dp, 5.dp, RoundedCornerShape(8.dp)) {
                                if (node.thread.isNotEmpty()) onOpenDeepThread() else onJumpToIssue()
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (node.thread.isNotEmpty()) "交锋 (${node.thread.size})" else "进入原单",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = OpticalCobalt,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                        Image(
                            painter = painterResource(R.drawable.ic_rt_dive),
                            contentDescription = "点进去看细节",
                            modifier = Modifier.size(12.5.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 三段式无框纯排版因果对账（点击正文区同样触发「点进去看细节」）
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (node.thread.isNotEmpty()) onOpenDeepThread() else onJumpToIssue()
                        },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CausalityRow(label = "派单", content = node.dispatchAsk)
                    CausalityRow(label = "过程", content = node.midProcess)
                    CausalityRow(
                        label = "汇报",
                        content = node.reportConclusion,
                        highlight = node.reportState == NodeReportState.REPORTED_REVIEW || node.reportState == NodeReportState.REPORTED_DONE
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 底部单层原生传话胶囊
        FocusWhisperCapsule(
            node = node,
            onTrigger = onTriggerWhisper
        )
    }
}

@Composable
private fun CausalityRow(
    label: String,
    content: String,
    highlight: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (highlight) OpticalCobalt else Brand.Subtle,
            modifier = Modifier.width(34.dp).padding(top = 2.dp),
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
        Text(
            content,
            fontSize = 13.5.sp,
            lineHeight = 19.5.sp,
            fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
            color = if (highlight) Brand.Ink else Brand.InkSoft,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun FocusWhisperCapsule(
    node: MissionFlowNode,
    onTrigger: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFFF3F5FA))
            .clickable(onClick = onTrigger)
            .padding(start = 12.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!node.isHuman) {
            Text(
                "@${node.shortActorName}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Navy,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            when {
                node.reportState == NodeReportState.REPORTED_REVIEW -> "已汇报待拍板，点此直接批复…"
                node.reportState == NodeReportState.WORKING -> "正在执行，点此补充指令…"
                node.isHuman -> "进入原任务讨论发言…"
                else -> "直接向 TA 追问或交代下一步…"
            },
            fontSize = 13.sp,
            color = Brand.Subtle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Brand.Ink),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.ic_rt_whisper),
                contentDescription = "传话",
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

// ============================================================
// 二级滑入页：「点进去看细节」子单完整交锋时间线（支持右滑回全局图 & 一键进入原工单）
// ============================================================

@Composable
private fun DeepSubThreadSheet(
    node: MissionFlowNode,
    isSameIssue: Boolean,
    onBackToMap: () -> Unit,
    onOpenRealIssue: (entryId: String?) -> Unit,
    onWhisperHere: () -> Unit,
) {
    var swipeX by remember { mutableFloatStateOf(0f) }
    val backThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .pointerInput(node.key) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeX = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        if (dragAmount > 0f || swipeX > 0f) {
                            swipeX = (swipeX + dragAmount).coerceAtLeast(0f)
                            change.consume()
                        }
                    },
                    onDragEnd = {
                        if (swipeX >= backThresholdPx) onBackToMap()
                        swipeX = 0f
                    }
                )
            }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onBackToMap)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回全局",
                    tint = OpticalCobalt,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    "全局脉络",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpticalCobalt,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                node.fullTitle,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(OpticalCobaltSoft)
                    .clickable { onOpenRealIssue(node.anchorEntryId) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    if (isSameIssue) "定位现场" else "打开子单",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpticalCobalt,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                Image(
                    painter = painterResource(R.drawable.ic_rt_dive),
                    contentDescription = null,
                    modifier = Modifier.size(11.dp)
                )
            }
        }

        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().background(Brand.SurfaceAlt),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(node.thread, key = { it.id }) { msg ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpenRealIssue(msg.entryId) },
                    verticalAlignment = Alignment.Top
                ) {
                    Box(Modifier.size(30.dp).padding(top = 2.dp)) {
                        Avatar(msg.actorName, msg.avatarUrl, size = 28.dp)
                        if (!msg.isHuman) {
                            ModelBrainIcon(
                                kind = msg.brainKind,
                                size = 12.dp,
                                withCeramicRing = true,
                                modifier = Modifier.align(Alignment.BottomEnd)
                            )
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (msg.isReportBack) OpticalCobaltSoft else Color.White)
                            .border(
                                width = 0.7.dp,
                                color = if (msg.isReportBack) OpticalCobalt.copy(alpha = 0.35f) else Color(0xFFE5E9F2),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    msg.actorName,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                                if (msg.isDispatch) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "派单要求",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Brand.Muted,
                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                    )
                                } else if (msg.isReportBack) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "↩ 向上汇报",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OpticalCobalt,
                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                    )
                                }
                            }
                            if (msg.timeText.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    msg.timeText,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Brand.Subtle,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            msg.text,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = Brand.InkSoft
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
        Box(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 10.dp)) {
            FocusWhisperCapsule(node = node, onTrigger = onWhisperHere)
        }
    }
}
