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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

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
        val compact = size <= 11.5.dp
        val ringPad = if (compact) 1.dp else 1.3.dp
        val innerPad = if (compact) 1.2.dp else 1.8.dp
        val elev = if (compact) 1.dp else 2.dp
        Box(
            modifier = modifier
                .size(size)
                .shadow(elev, CircleShape, ambientColor = Color(0x221B2550), spotColor = Color(0x2A1B2550))
                .clip(CircleShape)
                .background(ringBorderColor)
                .padding(ringPad)
                .clip(CircleShape)
                .background(brainTintSurface(kind)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(brainDrawableRes(kind)),
                contentDescription = kind.name,
                modifier = Modifier.fillMaxSize().padding(innerPad)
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
// 跨单传话桥 & 真子单「← 脉络」无缝返回记忆桥
// ============================================================

internal object MissionWhisperBridge {
    private val focusOnlyPending = ConcurrentHashMap<String, Boolean>()

    fun armFocusOnly(issueId: String) {
        if (issueId.isNotEmpty()) focusOnlyPending[issueId] = true
    }

    fun consumeFocusOnly(issueId: String): Boolean =
        issueId.isNotEmpty() && focusOnlyPending.remove(issueId) == true
}

internal data class ReturnToFlowSpec(
    val focusNodeKey: String,
    val fromDirectRootMode: Boolean = false,
    val unreadIssueIds: Set<String> = emptySet(),
)

internal object MissionReturnBridge {
    private val pendingByIssue = ConcurrentHashMap<String, ReturnToFlowSpec>()

    fun arm(
        targetIssueId: String,
        focusNodeKey: String,
        fromDirectRootMode: Boolean = false,
        unreadIssueIds: Set<String> = emptySet(),
    ) {
        if (targetIssueId.isNotEmpty() && focusNodeKey.isNotEmpty()) {
            pendingByIssue[targetIssueId] = ReturnToFlowSpec(
                focusNodeKey = focusNodeKey,
                fromDirectRootMode = fromDirectRootMode,
                unreadIssueIds = unreadIssueIds,
            )
        }
    }

    fun consume(issueId: String): ReturnToFlowSpec? =
        if (issueId.isEmpty()) null else pendingByIssue.remove(issueId)
}

internal data class DirectFlowLaunchSpec(
    val rootIssueId: String,
    val focusIssueId: String? = null,
    val unreadIssueIds: Set<String> = emptySet(),
)

internal object MissionDirectFlowBridge {
    private val pending = ConcurrentHashMap<String, DirectFlowLaunchSpec>()

    fun arm(spec: DirectFlowLaunchSpec) {
        if (spec.rootIssueId.isNotEmpty()) {
            pending[spec.rootIssueId] = spec
        }
    }

    fun consume(issueId: String): DirectFlowLaunchSpec? =
        if (issueId.isEmpty()) null else pending.remove(issueId)
}

// ============================================================
// 双列并发泳道 + 一体子协同托舱 + 联动焦点镜 领域模型与引擎
// ============================================================

private val OpticalCobalt = Color(0xFF283A78)
private val OpticalCobaltSoft = Color(0xFFEEF1FA)

private val FLOW_MENTION_RE = Regex("\\[([^\\]]+)]\\(mention://(agent|squad|member|all)/([0-9a-fA-F-]+|all)\\)")
private val FLOW_MD_IMG_RE = Regex("!(?:file)?\\[[^\\]]*]\\([^)]*\\)")
private val FLOW_FENCE_RE = Regex("```[\\s\\S]*?```")
private val FLOW_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val FLOW_HEADING_RE = Regex("(?m)^\\s*#{1,6}\\s+")
private val FLOW_LIST_RE = Regex("(?m)^\\s*(?:[-*+]\\s+|\\d+\\.\\s+)")
private val FLOW_QUOTE_RE = Regex("(?m)^\\s*>+\\s*")
private val FLOW_INLINE_RE = Regex("[*_~`]")
private val FLOW_HR_RE = Regex("(?m)^\\s*---+\\s*$")

private val MILESTONE_KEYWORDS = listOf(
    "修复", "根因", "原因", "提交", "复测", "通过", "异常", "卡点", "阻断", "灰度", "部署", "完成", "问题", "排查"
)

enum class NodeReportState {
    REPORTED_DONE,   // 已完成并向安排者交差汇报
    REPORTED_REVIEW, // 已汇报结论，等待上级/人类验收拍板
    WORKING,         // 正在并发执行或推演中
    PENDING,         // 排队等待前置阶段接棒
}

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
    val initiatorName: String = actorName,
    val initiatorAvatarUrl: String? = avatarUrl,
    val initiatorIsHuman: Boolean = isHuman,
    val initiatorBrainKind: ModelBrainKind = brainKind,
    val reportState: NodeReportState,
    val rawStatus: String = "",
    val hasOpenSubIssues: Boolean = false,
    val originMetaText: String = "",
    val routeFrom: String,
    val routeTo: String,
    val processChips: List<String>,
    val dispatchAsk: String,
    val midProcess: String,
    val reportConclusion: String,
    val dialogueCount: Int,
    val anchorEntryId: String?,
    val isCurrentIssue: Boolean,
    val subNodes: List<MissionFlowNode> = emptyList(),
    val latestActivityAt: String = "",
    val latestCommentPreview: String = "",
    val workingActorName: String = "",
    val isQueued: Boolean = false,
)

data class MissionSwimlane(
    val id: String,
    val label: String,
    val steps: List<MissionFlowNode>,
) {
    val tailState: NodeReportState
        get() = when {
            steps.any { it.reportState == NodeReportState.WORKING || it.subNodes.any { s -> s.reportState == NodeReportState.WORKING } } ->
                NodeReportState.WORKING
            steps.any { it.reportState == NodeReportState.REPORTED_REVIEW || it.subNodes.any { s -> s.reportState == NodeReportState.REPORTED_REVIEW } } ->
                NodeReportState.REPORTED_REVIEW
            steps.all { it.reportState == NodeReportState.REPORTED_DONE && it.subNodes.all { s -> s.reportState == NodeReportState.REPORTED_DONE } } ->
                NodeReportState.REPORTED_DONE
            else -> steps.lastOrNull()?.reportState ?: NodeReportState.PENDING
        }
}

private data class MissionGraphSnapshot(
    val originNode: MissionFlowNode,
    val lanes: List<MissionSwimlane>,
    val topStatText: String,
    val bottomSummaryText: String,
    val allSettledDone: Boolean,
    val actionableKeys: List<String>,
    val orderedStripNodes: List<MissionFlowNode>,
    val allNodesByKey: Map<String, MissionFlowNode>,
)

private data class RawTreeUnit(
    val brief: IssueBrief,
    val timeline: List<TimelineEntry>,
    val activeTasks: List<PendingTask>,
    val children: List<RawTreeUnit> = emptyList(),
)

private val missionTreeCache = ConcurrentHashMap<String, RawTreeUnit>()
internal val missionTreeVersion = mutableIntStateOf(0)

private fun updateUnitStatusRecursive(unit: RawTreeUnit, targetId: String, newStatus: String): RawTreeUnit {
    val updatedKids = unit.children.map { updateUnitStatusRecursive(it, targetId, newStatus) }
    return if (unit.brief.id == targetId) {
        unit.copy(
            brief = unit.brief.copy(status = newStatus, statusName = ""),
            activeTasks = if (newStatus == "done" || newStatus == "cancelled") emptyList() else unit.activeTasks,
            children = updatedKids,
        )
    } else if (updatedKids != unit.children) {
        unit.copy(children = updatedKids)
    } else {
        unit
    }
}

internal fun mutateCachedMissionStatus(targetIds: Collection<String>, newStatus: String) {
    if (targetIds.isEmpty()) return
    val idSet = targetIds.toSet()
    var touched = false
    for ((k, tree) in missionTreeCache.entries) {
        var next = tree
        for (tid in idSet) {
            next = updateUnitStatusRecursive(next, tid, newStatus)
        }
        if (next != tree) {
            missionTreeCache[k] = next
            touched = true
        }
    }
    if (touched) {
        missionTreeVersion.intValue++
    }
}

private fun flattenTreeChildrenBriefs(tree: RawTreeUnit): List<ChildIssueBrief> {
    val out = ArrayList<ChildIssueBrief>()
    val seen = HashSet<String>()
    fun collect(units: List<RawTreeUnit>) {
        for (u in units) {
            if (u.brief.id.isNotEmpty() && seen.add(u.brief.id)) {
                out += ChildIssueBrief(
                    id = u.brief.id,
                    identifier = u.brief.identifier,
                    title = u.brief.title,
                    status = u.brief.status,
                    assigneeType = u.brief.assigneeType,
                    assigneeId = u.brief.assigneeId,
                    stage = u.brief.stage,
                )
            }
            if (u.children.isNotEmpty()) collect(u.children)
        }
    }
    collect(tree.children)
    return out
}

private fun deriveShortActor(raw: String): String {
    val clean = raw.replace(Regex("[（(][^）)]*[）)]"), "").trim().ifEmpty { raw.trim() }
    if (clean.length <= 6) return clean
    val segs = clean.split('-', '_', '·', '/').map { it.trim() }.filter { it.isNotEmpty() }
    val picked = if (segs.size >= 2) {
        val last = segs.last()
        if (last.equals("studio", ignoreCase = true)) segs[segs.size - 2] else last
    } else clean
    if (picked.length <= 7) return picked
    var cut = 6
    while (cut < picked.length && cut < 10 &&
        picked[cut - 1].isLetterOrDigit() && picked[cut - 1].code < 128 &&
        picked[cut].isLetterOrDigit() && picked[cut].code < 128
    ) {
        cut++
    }
    return picked.take(cut).trimEnd(' ', '-', '_', '·', '（', '(', '：', ':').ifEmpty { picked.take(6) }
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

private fun cleanProse(raw: String, maxChars: Int = 220): String {
    val lead = raw.split(FLOW_HR_RE).firstOrNull()?.takeIf { it.isNotBlank() } ?: raw
    val cleaned = lead
        .replace(FLOW_MENTION_RE) { "@${it.groupValues[1].removePrefix("@")}" }
        .replace(FLOW_MD_IMG_RE, "")
        .replace(FLOW_FENCE_RE, " [代码] ")
        .replace(FLOW_LINK_RE, "$1")
        .replace("\\\\", "")
        .replace(Regex("\\\\([*_~`#\\[\\]()>+-])"), "$1")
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

private fun stripMentionsForSubstantiveCheck(text: String): String =
    text.replace(Regex("@[\\w\\u4e00-\\u9fa5.-]+"), "").replace(Regex("[\\s,，。！!？?：:·]+"), "").trim()

/**
 * 智能提纯过程关键句：自动跳过「收到 / 你来继续 / 纯 @提及」等短口水话，
 * 优先抽取包含修复、根因、复测、卡点、提交等实质进展的中途关键记录。
 */
private fun pickSubstantiveMidSummary(
    comments: List<TimelineEntry>,
    excludeEntryId: String? = null,
    maxChars: Int = 180,
): String? {
    val midCandidates = comments.filter { it.id != excludeEntryId }
    if (midCandidates.isEmpty()) return null
    var bestEntry: TimelineEntry? = null
    var bestCleaned = ""
    var bestScore = -1

    for (c in midCandidates) {
        val prose = cleanProse(c.content, maxChars)
        val bare = stripMentionsForSubstantiveCheck(prose)
        if (bare.length < 14) continue
        var score = bare.length.coerceAtMost(96) / 6
        if (c.actorType == "agent") score += 14
        val kwHits = MILESTONE_KEYWORDS.count { kw -> prose.contains(kw) }
        score += kwHits * 12
        if (c.atts.isNotEmpty()) score += 8
        if (score >= bestScore) {
            bestScore = score
            bestEntry = c
            bestCleaned = prose
        }
    }

    val chosen = bestEntry ?: return null
    val who = deriveShortActor(WorkText.actorName(chosen.actorType, chosen.actorId, chosen.actorName))
    val body = bestCleaned.replace(Regex("^@[\\w\\u4e00-\\u9fa5.-]+\\s*"), "")
    return "中途 $who：$body"
}

private fun patchIssueInTree(
    unit: RawTreeUnit,
    targetId: String,
    brief: IssueBrief?,
    timeline: List<TimelineEntry>,
    active: List<PendingTask>,
): RawTreeUnit {
    val updatedKids = unit.children.map { patchIssueInTree(it, targetId, brief, timeline, active) }
    return if (unit.brief.id == targetId) {
        unit.copy(
            brief = brief ?: unit.brief,
            timeline = if (timeline.isNotEmpty() || unit.timeline.isEmpty()) timeline else unit.timeline,
            activeTasks = active,
            children = updatedKids,
        )
    } else if (updatedKids != unit.children) {
        unit.copy(children = updatedKids)
    } else {
        unit
    }
}

private fun collectTreeIssueIds(unit: RawTreeUnit): Set<String> {
    val out = HashSet<String>()
    fun walk(u: RawTreeUnit) {
        if (u.brief.id.isNotEmpty()) out += u.brief.id
        u.children.forEach(::walk)
    }
    walk(unit)
    return out
}

private suspend fun fetchFullMissionTree(
    api: Api,
    scopeKey: String,
    currentIssueId: String,
    localIssue: IssueBrief?,
    localTimeline: List<TimelineEntry>,
    localActive: List<PendingTask>,
    forceRefresh: Boolean = true,
): RawTreeUnit? = withContext(Dispatchers.IO) {
    runCatching {
        if (AppState.allRuntimes().isEmpty()) {
            runCatching { api.runtimes() }
        }
        if (!AppState.hasArchivedAgents()) {
            runCatching { api.archivedAgents() }
        }
        val startBrief = if (forceRefresh || localIssue == null) {
            runCatching { api.issue(currentIssueId) }.getOrNull() ?: localIssue ?: api.issue(currentIssueId)
        } else {
            localIssue
        }
        var rootBrief = startBrief
        var depth = 0
        while (rootBrief.parentIssueId.isNotEmpty() && depth++ < 3) {
            val p = runCatching { api.issue(rootBrief.parentIssueId) }.getOrNull() ?: break
            rootBrief = p
        }

        val rootTlDef = async {
            if (!forceRefresh && rootBrief.id == currentIssueId && localTimeline.isNotEmpty()) localTimeline
            else runCatching { api.timeline(rootBrief.id) }.getOrElse {
                if (rootBrief.id == currentIssueId) localTimeline else emptyList()
            }
        }
        val rootActDef = async {
            if (!forceRefresh && rootBrief.id == currentIssueId) localActive
            else runCatching { api.activeIssueTasks(rootBrief.id) }.getOrElse {
                if (rootBrief.id == currentIssueId) localActive else emptyList()
            }
        }
        val l1Kids = runCatching { api.childIssues(rootBrief.id) }.getOrDefault(emptyList())

        val l1Units = coroutineScope {
            l1Kids.take(30).map { c1 ->
                async {
                    val c1Brief = if (!forceRefresh && c1.id == currentIssueId && localIssue != null) localIssue
                    else runCatching { api.issue(c1.id) }.getOrNull()
                        ?: (if (c1.id == currentIssueId) localIssue else null)
                        ?: IssueBrief(
                            id = c1.id, identifier = c1.identifier, title = c1.title, description = "",
                            status = c1.status, statusName = "", assigneeType = c1.assigneeType, assigneeId = c1.assigneeId,
                            parentIssueId = rootBrief.id, stage = c1.stage
                        )
                    val c1Tl = if (!forceRefresh && c1.id == currentIssueId && localTimeline.isNotEmpty()) localTimeline
                    else runCatching { api.timeline(c1.id) }.getOrElse {
                        if (c1.id == currentIssueId) localTimeline else emptyList()
                    }
                    val c1Act = if (!forceRefresh && c1.id == currentIssueId) localActive
                    else runCatching { api.activeIssueTasks(c1.id) }.getOrElse {
                        if (c1.id == currentIssueId) localActive else emptyList()
                    }

                    val l2Kids = runCatching { api.childIssues(c1.id) }.getOrDefault(emptyList())
                    val l2Units = l2Kids.take(20).map { c2 ->
                        async {
                            val c2Brief = if (!forceRefresh && c2.id == currentIssueId && localIssue != null) localIssue
                            else runCatching { api.issue(c2.id) }.getOrNull()
                                ?: (if (c2.id == currentIssueId) localIssue else null)
                                ?: IssueBrief(
                                    id = c2.id, identifier = c2.identifier, title = c2.title, description = "",
                                    status = c2.status, statusName = "", assigneeType = c2.assigneeType, assigneeId = c2.assigneeId,
                                    parentIssueId = c1.id, stage = c2.stage
                                )
                            val c2Tl = if (!forceRefresh && c2.id == currentIssueId && localTimeline.isNotEmpty()) localTimeline
                            else runCatching { api.timeline(c2.id) }.getOrElse {
                                if (c2.id == currentIssueId) localTimeline else emptyList()
                            }
                            val c2Act = if (!forceRefresh && c2.id == currentIssueId) localActive
                            else runCatching { api.activeIssueTasks(c2.id) }.getOrElse {
                                if (c2.id == currentIssueId) localActive else emptyList()
                            }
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
            // 为全家族每个节点建立索引，并回写最新主信息与时间线至二级缓存，确保返回原单或列表即时同步
            missionTreeCache[rootBrief.id] = tree
            missionTreeCache[currentIssueId] = tree
            fun syncUnitToCache(u: RawTreeUnit) {
                if (scopeKey.isNotEmpty() && u.brief.id.isNotEmpty()) {
                    WorkCache.setIssue(scopeKey, u.brief)
                    if (u.timeline.isNotEmpty()) {
                        WorkCache.setTimeline(scopeKey, u.brief.id, u.timeline)
                        WorkCache.recordTimelinePreview(u.brief.id, u.timeline)
                    }
                }
                missionTreeCache[u.brief.id] = tree
                u.children.forEach(::syncUnitToCache)
            }
            syncUnitToCache(tree)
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
    isSubDelegated: Boolean = false,
    isOrigin: Boolean = false,
): MissionFlowNode {
    val b = unit.brief
    val validComments = unit.timeline.filter(::isMeaningfulDialogueComment)
    val createdAct = unit.timeline.firstOrNull { it.action == "created" }

    val primaryType: String
    val primaryId: String
    val lastAgentOrSquadCmt = validComments.lastOrNull { it.actorType == "agent" || it.actorType == "squad" }
    val isHumanSelfAssignedWithAgent = !isOrigin &&
        b.assigneeType == "member" &&
        b.assigneeId.isNotEmpty() &&
        (b.creatorId.isEmpty() || b.creatorId == b.assigneeId) &&
        lastAgentOrSquadCmt != null
    if (isHumanSelfAssignedWithAgent) {
        // 真人自建自挂单但在评论里 @ 智能体实际执行：执行节点角色归属该实际执行智能体，避免出现「自己派发 -> 自己汇报」并吞掉智能体结论
        val execCmt = lastAgentOrSquadCmt!!
        primaryType = execCmt.actorType
        primaryId = execCmt.actorId
    } else if (b.assigneeId.isNotEmpty()) {
        primaryType = b.assigneeType
        primaryId = b.assigneeId
    } else {
        val lastAgentCmt = lastAgentOrSquadCmt ?: validComments.lastOrNull()
        primaryType = lastAgentCmt?.actorType ?: b.creatorType.ifEmpty { "member" }
        primaryId = lastAgentCmt?.actorId ?: b.creatorId
    }
    val (actorName, avatarUrl, brainPair) = resolveActorVisuals(primaryType, primaryId)
    val shortActor = deriveShortActor(actorName)
    val isHuman = primaryType == "member"
    val canWhisper = when (primaryType) {
        "agent" -> AppState.canInvokeAgent(primaryId)
        "squad" -> AppState.squad(primaryId)?.let { s -> s.leaderId.isEmpty() || AppState.canInvokeAgent(s.leaderId) } == true
        else -> false
    }

    val initType = when {
        b.creatorId.isNotEmpty() -> b.creatorType.ifEmpty { "member" }
        createdAct != null && createdAct.actorId.isNotEmpty() -> createdAct.actorType.ifEmpty { "member" }
        else -> primaryType
    }
    val initId = when {
        b.creatorId.isNotEmpty() -> b.creatorId
        createdAct != null && createdAct.actorId.isNotEmpty() -> createdAct.actorId
        else -> primaryId
    }
    val (initNameResolved, initAvaResolved, initBrainPair) = if (initId.isNotEmpty()) {
        resolveActorVisuals(initType, initId, createdAct?.actorName.orEmpty(), createdAct?.actorAvatar.orEmpty())
    } else {
        Triple(actorName, avatarUrl, brainPair)
    }
    val creatorName = when {
        isSubDelegated && parentArrangerName.isNotEmpty() -> parentArrangerName
        initNameResolved.isNotEmpty() -> initNameResolved
        parentArrangerName.isNotEmpty() -> parentArrangerName
        else -> "发起人"
    }
    val shortArranger = deriveShortActor(creatorName)

    val subFlowNodes = unit.children.map { sub ->
        unitToFlowNode(
            unit = sub,
            currentIssueId = currentIssueId,
            liveMsgsByTask = liveMsgsByTask,
            parentArrangerName = actorName,
            isSubDelegated = true,
            isOrigin = false
        )
    }

    val isRunning = unit.activeTasks.isNotEmpty()
    val reportState = when {
        b.status == "done" || b.status == "cancelled" -> NodeReportState.REPORTED_DONE
        isRunning -> NodeReportState.WORKING
        b.status == "in_review" -> NodeReportState.REPORTED_REVIEW
        b.status == "in_progress" -> {
            val hasExecReply = validComments.any { it.actorId == primaryId }
            if (hasExecReply) NodeReportState.REPORTED_REVIEW else NodeReportState.WORKING
        }
        else -> NodeReportState.PENDING
    }

    // 清晰单行上下游归属（不夹带工单编号等管理碎字，管理信息统一收归右上角「⋯」任务信息抽屉）
    val originMeta = if (shortArranger.isNotEmpty() && shortArranger != shortActor) {
        "$shortArranger 发起 · $shortActor 统筹"
    } else {
        "$shortActor 统筹"
    }
    val routeFrom: String
    val routeTo: String
    when {
        isOrigin -> {
            routeFrom = "$shortArranger 发起"
            routeTo = "$shortActor 统筹收口"
        }
        isSubDelegated -> {
            routeFrom = "$shortArranger 分派"
            routeTo = "$shortActor 汇报"
        }
        b.stage != null -> {
            routeFrom = "S${b.stage} · $shortArranger"
            routeTo = "$shortActor 汇报"
        }
        else -> {
            routeFrom = "$shortArranger 派发"
            routeTo = "$shortActor 汇报"
        }
    }

    // 1. 派单实质要求（去掉重复套话，保留高密度实质背景）
    val dispatchAsk = cleanProse(b.description, 220).ifEmpty { b.title }

    // 2. 过程高信息量标签 + 去口水话关键进展
    val chips = mutableListOf<String>()
    if (subFlowNodes.isNotEmpty()) {
        val reportedSubs = subFlowNodes.count { it.reportState == NodeReportState.REPORTED_DONE || it.reportState == NodeReportState.REPORTED_REVIEW }
        chips += "下派 ${subFlowNodes.size} 人"
        chips += "已收齐 $reportedSubs/${subFlowNodes.size} 回报"
    } else if (validComments.isNotEmpty()) {
        chips += "${validComments.size} 轮交锋"
    }
    val attCount = unit.timeline.sumOf { it.atts.size }
    if (attCount > 0) {
        chips += "附 $attCount 图/文件"
    }
    val lastReportComment = validComments.lastOrNull()
    if (lastReportComment?.content?.contains("待决策") == true) {
        chips += "含待决策"
    }

    val substantiveMid = pickSubstantiveMidSummary(
        comments = validComments,
        excludeEntryId = lastReportComment?.id,
        maxChars = 190
    )
    val midProcess = when {
        isRunning -> {
            val t = unit.activeTasks.first()
            val msgs = if (b.id == currentIssueId) liveMsgsByTask[t.taskId].orEmpty() else emptyList()
            liveStepHeadline(extractThinkingDigest(t, msgs)).ifEmpty { "正在工作区执行分析与验证…" }
        }
        subFlowNodes.isNotEmpty() && substantiveMid != null -> {
            "分派 ${subFlowNodes.joinToString("、") { it.shortTitle }} 协同推进 · $substantiveMid"
        }
        subFlowNodes.isNotEmpty() -> {
            val subSummary = subFlowNodes.joinToString("；") { "${it.shortTitle}（${it.shortActorName}）" }
            "拆解协同：$subSummary"
        }
        substantiveMid != null -> substantiveMid
        validComments.size >= 2 -> cleanProse(validComments.first().content, 160)
        else -> "当前环节状态：${WorkText.statusLabel(b.status, b.statusName)}"
    }

    // 3. 汇报结论：永远对齐真实最新一条有效回复；若最后发言非本节点主负责人，显式冠名避免张冠李戴
    val lastReporterShort = lastReportComment?.let {
        deriveShortActor(WorkText.actorName(it.actorType, it.actorId, it.actorName))
    }.orEmpty()
    val lastReportCleaned = lastReportComment?.let { cleanProse(it.content, 250) }.orEmpty()
    val reportLine = when {
        lastReportComment == null -> ""
        lastReportCleaned.isEmpty() && lastReportComment.atts.isNotEmpty() -> "[图片/文件]"
        lastReportComment.actorId != primaryId && lastReporterShort.isNotEmpty() -> "$lastReporterShort：$lastReportCleaned"
        else -> lastReportCleaned
    }
    val reportConclusion = when {
        lastReportComment != null && (reportState == NodeReportState.REPORTED_DONE || reportState == NodeReportState.REPORTED_REVIEW) ->
            reportLine
        isRunning -> "正在推进当前环节，完成后自动向上提交汇报结论。"
        lastReportComment != null -> reportLine
        else -> "排队等待前置阶段交棒后启动。"
    }
    val latestCommentTime = validComments.lastOrNull()?.createdAt.orEmpty()
    val latestActivityAt = maxOf(b.updatedAt, latestCommentTime)
    val latestCommentPreview = if (lastReportComment != null && lastReportCleaned.isNotEmpty()) {
        if (lastReporterShort.isNotEmpty()) "$lastReporterShort：$lastReportCleaned" else lastReportCleaned
    } else ""

    val prefix = if (!isOrigin && b.stage != null) "S${b.stage} " else ""
    val maxTitleChars = if (!isOrigin && b.stage != null) 7 else 8
    val shortTitle = prefix + deriveCompactTaskTitle(b.title, b.identifier.ifEmpty { actorName }, maxChars = maxTitleChars)
    val runningTask = unit.activeTasks.firstOrNull()
    val workingRawName = runningTask?.chatSessionId?.takeIf { it.isNotEmpty() }?.let { AppState.agentName(it) }.orEmpty()
    val workingActorName = when {
        workingRawName.isNotEmpty() -> deriveShortActor(workingRawName)
        isRunning -> shortActor
        else -> ""
    }
    val isQueued = runningTask?.status == "queued" || runningTask?.status == "waiting_local_directory"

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
        shortActorName = shortActor,
        avatarUrl = avatarUrl,
        isHuman = isHuman,
        canWhisper = canWhisper,
        brainKind = brainPair.first,
        brainLabel = brainPair.second,
        initiatorName = initNameResolved.ifEmpty { actorName },
        initiatorAvatarUrl = initAvaResolved,
        initiatorIsHuman = initType == "member",
        initiatorBrainKind = initBrainPair.first,
        reportState = reportState,
        rawStatus = b.status,
        hasOpenSubIssues = unit.children.any {
            it.brief.status !in setOf("done", "cancelled") ||
                it.children.any { sub -> sub.brief.status !in setOf("done", "cancelled") }
        },
        originMetaText = originMeta,
        routeFrom = routeFrom,
        routeTo = routeTo,
        processChips = chips.take(3),
        dispatchAsk = dispatchAsk,
        midProcess = midProcess,
        reportConclusion = reportConclusion,
        dialogueCount = validComments.size,
        anchorEntryId = lastReportComment?.id,
        isCurrentIssue = b.id == currentIssueId,
        subNodes = subFlowNodes,
        latestActivityAt = latestActivityAt,
        latestCommentPreview = latestCommentPreview,
        workingActorName = workingActorName,
        isQueued = isQueued,
    )
}

/**
 * 识别「同级挂单但实为某子分支负责人派发」的协同子任务，自动归入该负责人的二级托舱。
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

private fun buildMissionGraph(
    tree: RawTreeUnit,
    currentIssueId: String,
    liveMsgsByTask: Map<String, List<TaskMsg>>,
): MissionGraphSnapshot {
    val baseOrigin = unitToFlowNode(
        unit = tree.copy(children = emptyList()),
        currentIssueId = currentIssueId,
        liveMsgsByTask = liveMsgsByTask,
        parentArrangerName = "",
        isOrigin = true,
    )

    val allMap = LinkedHashMap<String, MissionFlowNode>()
    val stripList = mutableListOf<MissionFlowNode>()
    val lanes = mutableListOf<MissionSwimlane>()

    fun register(n: MissionFlowNode, addToStrip: Boolean = true) {
        allMap[n.key] = n
        if (addToStrip) stripList += n
        n.subNodes.forEach { register(it, addToStrip = true) }
    }

    if (tree.children.isNotEmpty()) {
        val organizedChildren = regroupDelegatedSiblings(tree)
        val childNodes = organizedChildren.map {
            unitToFlowNode(it, currentIssueId, liveMsgsByTask, baseOrigin.actorName, isOrigin = false)
        }

        val staged = childNodes.filter { it.stage != null }.sortedBy { it.stage }
        val unstaged = childNodes.filter { it.stage == null }

        if (staged.isEmpty() && unstaged.size == 1 && unstaged.first().subNodes.size >= 2) {
            val lead = unstaged.first()
            register(lead, addToStrip = true)
            lead.subNodes.forEachIndexed { i, sub ->
                lanes += MissionSwimlane(id = "sublane_$i", label = sub.shortTitle, steps = listOf(sub))
            }
        } else {
            if (staged.isNotEmpty()) {
                staged.forEach { register(it) }
                lanes += MissionSwimlane(id = "lane_staged", label = "阶段流水线", steps = staged)
            }
            unstaged.forEachIndexed { idx, node ->
                register(node)
                lanes += MissionSwimlane(id = "lane_par_$idx", label = node.shortTitle, steps = listOf(node))
            }
        }
    } else {
        val validCmts = tree.timeline.filter(::isMeaningfulDialogueComment)
        val distinctActors = LinkedHashMap<String, MutableList<TimelineEntry>>()
        validCmts.forEach { c ->
            if (c.actorId.isNotEmpty()) {
                distinctActors.getOrPut("${c.actorType}:${c.actorId}") { mutableListOf() }.add(c)
            }
        }

        // 单任务脉络补齐：即使尚无子任务或评论（如新建待办单），也清晰呈现「开端目标(发起人) ➔ 负责推进/协同角色」泳道
        val candidateActorKeys = LinkedHashSet<String>()
        if (tree.brief.assigneeId.isNotEmpty() && tree.brief.assigneeType in setOf("agent", "squad", "member")) {
            candidateActorKeys += "${tree.brief.assigneeType}:${tree.brief.assigneeId}"
        }
        distinctActors.keys
            .filter { it.startsWith("agent:") || it.startsWith("squad:") }
            .forEach { candidateActorKeys += it }
        FLOW_MENTION_RE.findAll(tree.brief.description).forEach { m ->
            val mType = m.groupValues[2].lowercase()
            val mId = m.groupValues[3]
            if (mType in setOf("agent", "squad", "member") && mId.isNotEmpty() && mId != "all") {
                val creatorKey = "${tree.brief.creatorType}:${tree.brief.creatorId}"
                val candKey = "$mType:$mId"
                if (candKey != creatorKey || candidateActorKeys.isEmpty()) {
                    candidateActorKeys += candKey
                }
            }
        }
        if (candidateActorKeys.isEmpty()) {
            val creatorKey = "${tree.brief.creatorType}:${tree.brief.creatorId}"
            val nonCreatorCmts = distinctActors.keys.filter { it != creatorKey }
            (nonCreatorCmts.ifEmpty { distinctActors.keys.toList() }).forEach { candidateActorKeys += it }
        }
        val targetKeys = candidateActorKeys.toList().take(4)

        targetKeys.forEachIndexed { idx, actorKey ->
            val parts = actorKey.split(':')
            val aType = parts[0]
            val aId = parts.getOrElse(1) { "" }
            val cmts = distinctActors[actorKey].orEmpty()
            val firstC = cmts.firstOrNull()
            val lastC = cmts.lastOrNull()
            val (aName, aAva, br) = resolveActorVisuals(aType, aId, firstC?.actorName.orEmpty(), firstC?.actorAvatar.orEmpty())
            val sActor = deriveShortActor(aName)
            val isPrimaryAssignee = aType == tree.brief.assigneeType && aId == tree.brief.assigneeId
            val isActWorking = tree.activeTasks.any { it.chatSessionId == aId } ||
                (isPrimaryAssignee && tree.activeTasks.isNotEmpty())
            val st = when {
                tree.brief.status == "done" || tree.brief.status == "cancelled" -> NodeReportState.REPORTED_DONE
                isActWorking -> NodeReportState.WORKING
                tree.brief.status == "in_review" -> NodeReportState.REPORTED_REVIEW
                tree.brief.status == "in_progress" -> if (cmts.isNotEmpty()) NodeReportState.REPORTED_REVIEW else NodeReportState.WORKING
                else -> NodeReportState.PENDING
            }
            val attCnt = cmts.sumOf { it.atts.size }
            val statusLabel = WorkText.statusLabel(tree.brief.status, tree.brief.statusName)
            val roleChips = buildList {
                if (cmts.isNotEmpty()) add("${cmts.size} 次发言") else add(statusLabel)
                if (attCnt > 0) add("附 $attCnt 图/文件")
            }
            val nodeShortTitle = if (targetKeys.size == 1 && isPrimaryAssignee) "负责推进" else sActor
            val shortInit = deriveShortActor(baseOrigin.initiatorName)
            val roleNode = MissionFlowNode(
                key = "role:$actorKey",
                issueId = tree.brief.id,
                identifier = tree.brief.identifier,
                shortTitle = nodeShortTitle,
                fullTitle = "${tree.brief.title} · $aName",
                stage = null,
                actorType = aType,
                actorId = aId,
                actorName = aName,
                shortActorName = sActor,
                avatarUrl = aAva,
                isHuman = aType == "member",
                canWhisper = aType == "agent" && AppState.canInvokeAgent(aId),
                brainKind = br.first,
                brainLabel = br.second,
                reportState = st,
                rawStatus = tree.brief.status,
                routeFrom = if (shortInit.isNotEmpty() && shortInit != sActor) "$shortInit 派发" else "本单目标",
                routeTo = if (cmts.isNotEmpty()) "$sActor 响应汇报" else "$sActor 承接推进",
                processChips = roleChips,
                dispatchAsk = cleanProse(tree.brief.description.ifEmpty { tree.brief.title }, 200),
                midProcess = when {
                    cmts.isNotEmpty() -> pickSubstantiveMidSummary(cmts, excludeEntryId = lastC?.id, maxChars = 170) ?: "参与本任务分析与方案响应"
                    isActWorking -> "正在工作区执行分析与验证…"
                    else -> "当前环节状态：$statusLabel"
                },
                reportConclusion = when {
                    lastC != null -> cleanProse(lastC.content, 240)
                    tree.brief.status == "done" -> "该任务已完成结单。"
                    tree.brief.status == "cancelled" -> "该任务已取消。"
                    else -> "等待 $sActor 推进并提交结论。"
                },
                dialogueCount = cmts.size,
                anchorEntryId = lastC?.id,
                isCurrentIssue = true,
            )
            register(roleNode)
            lanes += MissionSwimlane(id = "role_lane_$idx", label = roleNode.shortTitle, steps = listOf(roleNode))
        }
    }

    val branchNodes = allMap.values.toList()
    val doneCnt = branchNodes.count { it.reportState == NodeReportState.REPORTED_DONE }
    val reviewCnt = branchNodes.count { it.reportState == NodeReportState.REPORTED_REVIEW }
    val branchWorkingCnt = branchNodes.count { it.reportState == NodeReportState.WORKING }
    val rootWorking = baseOrigin.reportState == NodeReportState.WORKING
    val workingCnt = branchWorkingCnt + if (rootWorking) 1 else 0
    val totalCnt = branchNodes.size.coerceAtLeast(1)

    val enrichedOrigin = if (tree.children.isNotEmpty() && branchNodes.isNotEmpty()) {
        baseOrigin.copy(
            shortTitle = "开端目标",
            routeTo = if (lanes.size >= 2) "拆解 ${lanes.size} 路并发共 $totalCnt 支线" else "拆解 $totalCnt 支线推进",
            processChips = buildList {
                if (rootWorking) {
                    val runWho = baseOrigin.workingActorName.ifEmpty { baseOrigin.shortActorName }
                    add("$runWho · ${if (baseOrigin.isQueued) "排队中" else "执行中"}")
                }
                if (lanes.size >= 2) add("${lanes.size} 路并发")
                if (doneCnt > 0) add("$doneCnt 已完结")
                if (reviewCnt > 0) add("$reviewCnt 待拍板")
                if (branchWorkingCnt > 0) add("$branchWorkingCnt 支线执行中")
            }.take(3)
        )
    } else baseOrigin.copy(
        shortTitle = "开端目标",
        processChips = if (rootWorking) {
            val runWho = baseOrigin.workingActorName.ifEmpty { baseOrigin.shortActorName }
            (listOf("$runWho · ${if (baseOrigin.isQueued) "排队中" else "执行中"}") + baseOrigin.processChips).distinct().take(3)
        } else baseOrigin.processChips
    )

    val finalMap = LinkedHashMap<String, MissionFlowNode>()
    finalMap[enrichedOrigin.key] = enrichedOrigin
    finalMap.putAll(allMap)

    if (lanes.isEmpty()) {
        lanes += MissionSwimlane(id = "origin_only", label = enrichedOrigin.shortTitle, steps = listOf(enrichedOrigin))
    }
    val fullStripNodes = buildList {
        add(enrichedOrigin)
        stripList.filter { it.key != enrichedOrigin.key }.forEach { add(it) }
    }

    val topStatText = when {
        branchNodes.isEmpty() -> if (rootWorking) "执行中" else WorkText.statusLabel(tree.brief.status, tree.brief.statusName)
        workingCnt > 0 && reviewCnt > 0 -> "${workingCnt}执行 · ${reviewCnt}待验"
        workingCnt > 0 -> "${workingCnt}执行 · ${doneCnt}/${totalCnt}完结"
        reviewCnt > 0 -> "${doneCnt}完结 · ${reviewCnt}待验"
        else -> "${doneCnt}/${totalCnt} 已完结"
    }

    // 全部需要关注/拍板的节点（总单执行中 + 支线执行中优先，其次待验收），供底部收口轮切器一键巡检
    val actionableNodes = (
        (if (rootWorking) listOf(enrichedOrigin) else emptyList()) +
            branchNodes.filter { it.reportState == NodeReportState.WORKING } +
            branchNodes.filter { it.reportState == NodeReportState.REPORTED_REVIEW }
        ).distinctBy { it.key }

    val rootClosed = tree.brief.status == "done" || tree.brief.status == "cancelled"
    val allSettledDone = !rootWorking && if (tree.children.isNotEmpty()) {
        branchNodes.isNotEmpty() && doneCnt == branchNodes.size
    } else {
        rootClosed
    }
    val statusText = WorkText.statusLabel(tree.brief.status, tree.brief.statusName)
    val bottomSummaryText = when {
        rootWorking -> {
            val runWho = enrichedOrigin.workingActorName.ifEmpty { enrichedOrigin.shortActorName }
            "${if (enrichedOrigin.isQueued) "排队中" else "总单执行中"} · $runWho"
        }
        allSettledDone -> if (tree.children.isNotEmpty()) "全部支线已完结收口" else "当前任务已完结收口"
        tree.children.isNotEmpty() && doneCnt > 0 -> "推进中 · 已完结 $doneCnt/${branchNodes.size}"
        branchNodes.size == 1 -> "$statusText · 等待 ${branchNodes.first().shortActorName} 推进"
        else -> "当前状态 · $statusText"
    }

    return MissionGraphSnapshot(
        originNode = enrichedOrigin,
        lanes = lanes,
        topStatText = topStatText,
        bottomSummaryText = bottomSummaryText,
        allSettledDone = allSettledDone,
        actionableKeys = actionableNodes.map { it.key },
        orderedStripNodes = fullStripNodes,
        allNodesByKey = finalMap,
    )
}

// ============================================================
// 主视图：顶部总目标胶囊 + 自上而下双列并发泳道（一体子协同托舱）
//       + 两档弹性分割条 + 联动因果焦点镜（直通真子单并带「← 脉络」返回记忆）
// ============================================================

private fun pickSmartDefaultKey(
    graph: MissionGraphSnapshot,
    currentIssueId: String,
    directRootMode: Boolean,
): String {
    if (!directRootMode) {
        graph.allNodesByKey.values.firstOrNull { it.isCurrentIssue && it.key != graph.originNode.key }?.let { return it.key }
    }
    val origin = graph.originNode
    val maxChildAt = graph.allNodesByKey.values
        .filter { it.key != origin.key }
        .maxOfOrNull { it.latestActivityAt }
        .orEmpty()
    if (origin.rawStatus !in setOf("done", "cancelled") &&
        origin.dialogueCount > 0 &&
        origin.latestActivityAt.isNotEmpty() &&
        origin.latestActivityAt > maxChildAt
    ) {
        return origin.key
    }
    return graph.actionableKeys.firstOrNull() ?: origin.key
}

@Composable
internal fun WorkRoundtableOverlay(
    visible: Boolean,
    api: Api,
    scopeKey: String = "",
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
    directRootMode: Boolean = false,
    unreadIssueIds: Set<String> = emptySet(),
    initialFocusKey: String? = null,
    onConsumedInitialFocus: () -> Unit = {},
    onClearUnreadIssue: (String) -> Unit = {},
    onArmSameIssueReturn: (focusKey: String) -> Unit = {},
    onOpenTaskInfoDrawer: (rootBrief: IssueBrief, rootTimeline: List<TimelineEntry>, rootChildren: List<ChildIssueBrief>, autoCascade: Boolean) -> Unit = { _, _, _, _ -> },
    onQuickCloseNodeIssue: (targetIssueId: String) -> Unit = {},
    onExitDirectRoot: () -> Unit = {},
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
        enter = if (directRootMode) {
            fadeIn(tween(90))
        } else {
            fadeIn(tween(200)) +
                slideInVertically(spring(dampingRatio = 0.86f, stiffness = 380f)) { it / 10 } +
                scaleIn(spring(dampingRatio = 0.86f, stiffness = 380f), initialScale = 0.96f)
        },
        exit = fadeOut(tween(150)) +
            slideOutVertically(tween(150)) { it / 12 } +
            scaleOut(tween(150), targetScale = 0.97f),
        modifier = Modifier.fillMaxSize().zIndex(20f)
    ) {
        val view = LocalView.current
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()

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
        val treeVer = missionTreeVersion.intValue
        LaunchedEffect(treeVer, issueId) {
            missionTreeCache[issueId]?.let { cached ->
                if (cached != loadedTree) loadedTree = cached
            }
        }
        LaunchedEffect(fallbackLocalTree, issueId) {
            if (missionTreeCache[issueId] == null && fallbackLocalTree != loadedTree) {
                loadedTree = fallbackLocalTree
            }
        }
        LaunchedEffect(visible, issue, entries, activeTasks) {
            if (!visible) return@LaunchedEffect
            val patched = patchIssueInTree(loadedTree, issueId, issue, entries, activeTasks)
            if (patched != loadedTree) {
                loadedTree = patched
                missionTreeCache[issueId] = patched
                missionTreeCache[patched.brief.id] = patched
            }
        }

        val graph = remember(loadedTree, issueId, liveMsgsByTask, agentsVer, runtimesVer, squadsVer) {
            buildMissionGraph(loadedTree, issueId, liveMsgsByTask)
        }

        // 唯一焦点选中状态（优先承接从真子单「← 脉络」带回的焦点，其次智能比较主单/子单真实活跃时间）
        var userPickedNode by remember(issueId) { mutableStateOf(!initialFocusKey.isNullOrEmpty()) }
        var selectedKey by remember(issueId) {
            val defaultNode = initialFocusKey?.takeIf { it.isNotEmpty() }
                ?: pickSmartDefaultKey(graph, issueId, directRootMode)
            mutableStateOf(defaultNode)
        }

        val treeRefreshSignal = remember(issueId) {
            MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        }
        val watchedTreeIds = remember(loadedTree, issueId) { collectTreeIssueIds(loadedTree) + issueId }
        val latestWatchedTreeIds by rememberUpdatedState(watchedTreeIds)

        LaunchedEffect(issueId, visible) {
            if (!visible) return@LaunchedEffect
            RealtimeClient.events.collect { ev ->
                if (ev.type == "task:message" || ev.type == "task:progress" || ev.type == "task:usage") return@collect
                if (ev.issueId.isEmpty() || ev.issueId in latestWatchedTreeIds) {
                    treeRefreshSignal.tryEmit(Unit)
                }
            }
        }

        LaunchedEffect(issueId, visible, AppState.resumeTick.intValue) {
            if (!visible) return@LaunchedEffect
            var firstRound = true
            while (true) {
                syncingTree = firstRound && missionTreeCache[issueId] == null
                val full = fetchFullMissionTree(api, scopeKey, issueId, issue, entries, activeTasks, forceRefresh = true)
                syncingTree = false
                if (full != null) {
                    loadedTree = full
                    if (firstRound && !userPickedNode && initialFocusKey.isNullOrEmpty()) {
                        selectedKey = pickSmartDefaultKey(
                            buildMissionGraph(full, issueId, liveMsgsByTask),
                            issueId,
                            directRootMode
                        )
                    }
                }
                firstRound = false
                val gNow = buildMissionGraph(loadedTree, issueId, liveMsgsByTask)
                val anyWorking = gNow.originNode.reportState == NodeReportState.WORKING ||
                    gNow.allNodesByKey.values.any { it.reportState == NodeReportState.WORKING }
                val delayMs = when {
                    anyWorking -> if (RealtimeClient.connected.value) 12_000L else 6_000L
                    RealtimeClient.connected.value -> 25_000L
                    else -> 10_000L
                }
                if (awaitSignalOrForegroundPause(treeRefreshSignal, delayMs)) {
                    delay(300L)
                }
            }
        }

        LaunchedEffect(initialFocusKey, graph.allNodesByKey.keys) {
            if (!initialFocusKey.isNullOrEmpty() && initialFocusKey in graph.allNodesByKey) {
                selectedKey = initialFocusKey
                userPickedNode = true
                onConsumedInitialFocus()
            } else if (selectedKey !in graph.allNodesByKey) {
                selectedKey = pickSmartDefaultKey(graph, issueId, directRootMode)
            }
        }
        val selectedNode = graph.allNodesByKey[selectedKey] ?: graph.originNode

        // 待拍板/进行中轮切游标（与当前选中节点自动联动同步）
        var actionCursor by remember(issueId) { mutableIntStateOf(0) }
        LaunchedEffect(selectedKey, graph.actionableKeys) {
            val idx = graph.actionableKeys.indexOf(selectedKey)
            if (idx >= 0) actionCursor = idx
            else if (actionCursor >= graph.actionableKeys.size) actionCursor = 0
        }

        // 两档高度模式：false = 全景泳道态（默认），true = 焦点镜展开精读态
        var expandedReading by remember(issueId) { mutableStateOf(false) }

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

        // 进入真实子单/总单现场（同时挂好「← 脉络」返回锚点，看完原图一划返回秒回脉络原位）
        fun enterRealIssue(node: MissionFlowNode) {
            view.tickHaptic(strong = true)
            val targetId = node.issueId.ifEmpty { issueId }
            val nextUnread = unreadIssueIds - targetId
            onClearUnreadIssue(targetId)
            onDismiss()
            if (targetId == issueId) {
                onArmSameIssueReturn(node.key)
                onDiveToEntry(node.anchorEntryId)
            } else {
                MissionReturnBridge.arm(
                    targetIssueId = targetId,
                    focusNodeKey = node.key,
                    fromDirectRootMode = directRootMode,
                    unreadIssueIds = nextUnread,
                )
                onSwitchIssue(targetId, node.fullTitle, node.identifier)
            }
        }

        fun triggerWhisperFor(node: MissionFlowNode) {
            view.tickHaptic(strong = true)
            val target = MentionTarget(node.actorType, node.actorId, node.actorName, node.avatarUrl)
            val targetId = node.issueId.ifEmpty { issueId }
            val nextUnread = unreadIssueIds - targetId
            onClearUnreadIssue(targetId)
            onDismiss()
            if (targetId == issueId) {
                onArmSameIssueReturn(node.key)
                onWhisperSeat(target)
            } else {
                MissionReturnBridge.arm(
                    targetIssueId = targetId,
                    focusNodeKey = node.key,
                    fromDirectRootMode = directRootMode,
                    unreadIssueIds = nextUnread,
                )
                MissionWhisperBridge.armFocusOnly(targetId)
                onSwitchIssue(targetId, node.fullTitle, node.identifier)
            }
        }

        val closeOrBackToList = {
            if (directRootMode) onExitDirectRoot() else onDismiss()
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
                    // ---- 1. 极简原生单行顶栏：返回 + 总单标题 + 右上角「⋯」（彻底清除编号/执行等碎字，相关任务信息全部收归右上角抽屉） ----
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (!directRootMode) {
                                    Modifier.pointerInput(Unit) {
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
                                } else Modifier
                            )
                            .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = closeOrBackToList) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Brand.Ink)
                        }
                        Text(
                            graph.originNode.fullTitle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (syncingTree) {
                            Spacer(Modifier.width(6.dp))
                            MiniIndigoSpinner(12.dp)
                        }
                        Spacer(Modifier.width(4.dp))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .clickable {
                                    view.tickHaptic()
                                    val childBriefs = flattenTreeChildrenBriefs(loadedTree)
                                    onOpenTaskInfoDrawer(loadedTree.brief, loadedTree.timeline, childBriefs, false)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "⋯",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Brand.InkSoft,
                            )
                        }
                    }

                    HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val maxRunwayH = maxHeight * 0.60f
                        Column(Modifier.fillMaxSize()) {
                            // ---- 2. 上半屏：全景双列泳道 ↔ 精读紧凑单行条 ----
                            AnimatedContent(
                                targetState = expandedReading,
                                transitionSpec = {
                                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                                },
                                label = "runway_mode"
                            ) { isCompact ->
                                if (isCompact) {
                                    CompactBranchStrip(
                                        nodes = graph.orderedStripNodes,
                                        selectedKey = selectedKey,
                                        unreadIssueIds = unreadIssueIds,
                                        spinAngle = spinAngle,
                                        onTapNode = { key ->
                                            userPickedNode = true
                                            if (selectedKey != key) {
                                                view.tickHaptic()
                                                selectedKey = key
                                                graph.allNodesByKey[key]?.issueId?.let(onClearUnreadIssue)
                                            } else {
                                                graph.allNodesByKey[key]?.let { enterRealIssue(it) }
                                            }
                                        }
                                    )
                                } else {
                                    DualLaneRunwaySection(
                                        graph = graph,
                                        selectedKey = selectedKey,
                                        directRootMode = directRootMode,
                                        unreadIssueIds = unreadIssueIds,
                                        actionCursor = actionCursor,
                                        pulsePhase = pulsePhase,
                                        spinAngle = spinAngle,
                                        onTapNode = { key ->
                                            userPickedNode = true
                                            if (selectedKey != key) {
                                                view.tickHaptic()
                                                selectedKey = key
                                                graph.allNodesByKey[key]?.issueId?.let(onClearUnreadIssue)
                                            } else {
                                                graph.allNodesByKey[key]?.let { enterRealIssue(it) }
                                            }
                                        },
                                        onCycleActionable = {
                                            userPickedNode = true
                                            val actKeys = graph.actionableKeys
                                            when {
                                                actKeys.size >= 2 -> {
                                                    view.tickHaptic()
                                                    val nextIdx = if (selectedKey in actKeys) {
                                                        (actKeys.indexOf(selectedKey) + 1) % actKeys.size
                                                    } else 0
                                                    actionCursor = nextIdx
                                                    selectedKey = actKeys[nextIdx]
                                                }
                                                actKeys.size == 1 -> {
                                                    val onlyKey = actKeys.first()
                                                    if (selectedKey != onlyKey) {
                                                        view.tickHaptic()
                                                        selectedKey = onlyKey
                                                    } else {
                                                        graph.allNodesByKey[onlyKey]?.let { enterRealIssue(it) }
                                                    }
                                                }
                                                else -> {
                                                    view.tickHaptic()
                                                    selectedKey = graph.originNode.key
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = maxRunwayH)
                                    )
                                }
                            }

                            // ---- 3. 中间两档弹性分割把手（支持轻点切换 + 上下拉动切换全景/精读） ----
                            SplitModeHandleBar(
                                expandedReading = expandedReading,
                                onToggle = { target ->
                                    view.tickHaptic()
                                    expandedReading = target
                                }
                            )

                            // ---- 4. 下半屏：联动因果焦点镜（去口水话精读 + 顺手结单 + 一键进真子单带返回脉络记忆） ----
                            val isRootBackedSelected = selectedNode.key == graph.originNode.key || selectedNode.key.startsWith("role:")
                            val canQuickCloseSelected = (selectedNode.key.startsWith("issue:") || selectedNode.key.startsWith("role:")) &&
                                selectedNode.issueId.isNotEmpty() &&
                                selectedNode.rawStatus !in setOf("done", "cancelled", "") &&
                                if (isRootBackedSelected) {
                                    selectedNode.rawStatus != "in_progress" && selectedNode.reportState != NodeReportState.WORKING
                                } else {
                                    selectedNode.reportState != NodeReportState.WORKING
                                }
                            CausalityFocusLensSection(
                                node = selectedNode,
                                isOriginNode = selectedNode.key == graph.originNode.key,
                                directRootMode = directRootMode,
                                expandedReading = expandedReading,
                                canQuickClose = canQuickCloseSelected,
                                onQuickClose = {
                                    view.tickHaptic(strong = true)
                                    val isOriginSel = selectedNode.key == graph.originNode.key || selectedNode.issueId == loadedTree.brief.id
                                    val allKids = flattenTreeChildrenBriefs(loadedTree)
                                    val hasOpenKids = allKids.any { it.status != "done" && it.status != "cancelled" }
                                    if (isOriginSel && hasOpenKids) {
                                        onOpenTaskInfoDrawer(loadedTree.brief, loadedTree.timeline, allKids, true)
                                    } else {
                                        val nextActionKey = graph.actionableKeys.firstOrNull { it != selectedNode.key }
                                        loadedTree = updateUnitStatusRecursive(loadedTree, selectedNode.issueId, "done")
                                        mutateCachedMissionStatus(listOf(selectedNode.issueId), "done")
                                        onQuickCloseNodeIssue(selectedNode.issueId)
                                        if (nextActionKey != null) {
                                            scope.launch {
                                                kotlinx.coroutines.delay(220L)
                                                if (nextActionKey in graph.allNodesByKey) {
                                                    selectedKey = nextActionKey
                                                }
                                            }
                                        }
                                    }
                                },
                                onEnterRealIssue = { enterRealIssue(selectedNode) },
                                onTriggerWhisper = { triggerWhisperFor(selectedNode) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================
// 中间两档弹性分割条（全景态 ↔ 展开精读态）
// ============================================================

@Composable
private fun SplitModeHandleBar(
    expandedReading: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val triggerPx = with(density) { 18.dp.toPx() }
    var dragAcc by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxWidth().background(Color.White)) {
        HorizontalDivider(color = Color(0xFFE6EAF4), thickness = 0.7.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(expandedReading) {
                    detectVerticalDragGestures(
                        onDragStart = { dragAcc = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            dragAcc += dragAmount
                            change.consume()
                            if (!expandedReading && dragAcc < -triggerPx) {
                                dragAcc = 0f
                                onToggle(true)
                            } else if (expandedReading && dragAcc > triggerPx) {
                                dragAcc = 0f
                                onToggle(false)
                            }
                        }
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    onToggle(!expandedReading)
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(26.dp)
                    .height(3.4.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFCFD6E6))
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (expandedReading) "展开全景泳道" else "展开精读",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Subtle,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }
        HorizontalDivider(color = Color(0xFFF1F3F9), thickness = 0.5.dp)
    }
}

@Composable
private fun CompactBranchStrip(
    nodes: List<MissionFlowNode>,
    selectedKey: String,
    unreadIssueIds: Set<String>,
    spinAngle: Float,
    onTapNode: (String) -> Unit,
) {
    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(selectedKey, nodes.size) {
        val selIdx = nodes.indexOfFirst { it.key == selectedKey }
        if (selIdx >= 0) {
            val targetPx = with(density) { (selIdx * 124).dp.roundToPx() }
            runCatching { hScroll.animateScrollTo((targetPx - 80).coerceAtLeast(0)) }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFFF6F8FD))
            .claimHorizontalGestures(enabled = hScroll.maxValue > 0)
            .horizontalScroll(hScroll)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        nodes.forEachIndexed { idx, n ->
            val sel = n.key == selectedKey
            val isOriginPill = idx == 0 && n.shortTitle == "开端目标"
            val pillAvaName = if (isOriginPill) n.initiatorName else n.actorName
            val pillAvaUrl = if (isOriginPill) n.initiatorAvatarUrl else n.avatarUrl
            val pillIsHuman = if (isOriginPill) n.initiatorIsHuman else n.isHuman
            val pillBrain = if (isOriginPill) n.initiatorBrainKind else n.brainKind
            val pillWho = if (isOriginPill) deriveShortActor(n.initiatorName) else n.shortActorName
            Row(
                Modifier
                    .shadow(
                        elevation = if (sel) 4.dp else 1.dp,
                        shape = RoundedCornerShape(11.dp),
                        ambientColor = if (sel) OpticalCobalt.copy(alpha = 0.22f) else Color(0x101B2550)
                    )
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color.White)
                    .border(
                        width = if (sel) 1.5.dp else 0.8.dp,
                        color = if (sel) OpticalCobalt else Color(0xFFE1E6F2),
                        shape = RoundedCornerShape(11.dp)
                    )
                    .clickable { onTapNode(n.key) }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Avatar(
                    name = pillAvaName,
                    avatarUrl = pillAvaUrl,
                    size = 18.dp,
                    brainKind = if (pillIsHuman) null else pillBrain
                )
                Text(
                    "${n.shortTitle} · $pillWho",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (sel) OpticalCobalt else Brand.Ink,
                    maxLines = 1,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (n.reportState == NodeReportState.WORKING) {
                    Canvas(Modifier.size(8.dp)) {
                        rotate(spinAngle) {
                            drawArc(
                                color = OpticalCobalt,
                                startAngle = 0f,
                                sweepAngle = 250f,
                                useCenter = false,
                                style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }
                }
                if (n.issueId in unreadIssueIds) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Navy))
                } else if (sel && n.reportState != NodeReportState.WORKING) {
                    AppIcons.ChevronRight(OpticalCobalt, 11.dp)
                }
            }
        }
    }
}

// ============================================================
// 上半屏组件：双列均衡泳道 + 一体式子协同托舱 + 底部待拍板轮切台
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
    directRootMode: Boolean,
    unreadIssueIds: Set<String>,
    actionCursor: Int,
    pulsePhase: Float,
    spinAngle: Float,
    onTapNode: (String) -> Unit,
    onCycleActionable: () -> Unit,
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
                .padding(horizontal = 13.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val lanes = graph.lanes
            val hasDistinctBranches = !(lanes.size == 1 && lanes.first().steps.size == 1 && lanes.first().steps.first().key == graph.originNode.key)
            val (leftCol, rightCol) = remember(lanes) { partitionIntoTwoColumns(lanes) }
            val isDual = rightCol.isNotEmpty()
            val colStates = remember(leftCol, rightCol) {
                if (isDual) listOf(aggregateColumnState(leftCol), aggregateColumnState(rightCol))
                else listOf(aggregateColumnState(leftCol))
            }

            // 1. 树冠「开端目标首卡」：一眼先看清最初定的目标要求（2 行精炼摘要），向下自然分流出并发执行过程
            OriginGoalCrownCard(
                origin = graph.originNode,
                isSelected = selectedKey == graph.originNode.key,
                hasUnread = graph.originNode.issueId in unreadIssueIds,
                onClick = { onTapNode(graph.originNode.key) }
            )

            if (hasDistinctBranches) {
                if (isDual) {
                    FluidForkOrMergeCanvas(
                        laneStates = colStates,
                        isFork = true,
                        pulsePhase = pulsePhase,
                        gapDp = 9.dp,
                        strokeWidthDp = 1.8.dp,
                        showParticles = true,
                        modifier = Modifier.fillMaxWidth().height(14.dp)
                    )
                } else {
                    VerticalPinLine(solid = true, height = 8.dp)
                }

                if (!isDual) {
                    Column(
                        Modifier.fillMaxWidth(0.84f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        leftCol.forEach { lane ->
                            SwimlaneColumnContent(
                                lane = lane,
                                selectedKey = selectedKey,
                                directRootMode = directRootMode,
                                unreadIssueIds = unreadIssueIds,
                                spinAngle = spinAngle,
                                onTapNode = onTapNode
                            )
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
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
                                        directRootMode = directRootMode,
                                        unreadIssueIds = unreadIssueIds,
                                        spinAngle = spinAngle,
                                        onTapNode = onTapNode
                                    )
                                }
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

                if (isDual) {
                    FluidForkOrMergeCanvas(
                        laneStates = colStates,
                        isFork = false,
                        pulsePhase = pulsePhase,
                        gapDp = 9.dp,
                        strokeWidthDp = 1.8.dp,
                        showParticles = true,
                        modifier = Modifier.fillMaxWidth().height(16.dp)
                    )
                } else {
                    val closed = colStates.firstOrNull() == NodeReportState.REPORTED_DONE ||
                        colStates.firstOrNull() == NodeReportState.REPORTED_REVIEW
                    VerticalPinLine(solid = closed, height = 10.dp)
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }

            // 底部收口台：纯白克制底（绝不常驻亮蓝框抢选中焦点），支持多卡点一键轮切巡检！
            val actKeys = graph.actionableKeys
            val safeIdx = if (actKeys.isEmpty()) 0 else actionCursor.coerceIn(0, actKeys.lastIndex)
            val curActNode = actKeys.getOrNull(safeIdx)?.let { graph.allNodesByKey[it] }
            val hasActionable = curActNode != null

            Row(
                Modifier
                    .shadow(
                        elevation = 3.5.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color(0x141B2550),
                        spotColor = Color(0x1C1B2550)
                    )
                    .liquidGlassOverlay(CircleShape, 18.dp, LiquidGlassTone.LIGHT)
                    .clip(CircleShape)
                    .clickable(onClick = onCycleActionable)
                    .padding(
                        start = 11.dp,
                        end = if (actKeys.size >= 2) 6.dp else 12.dp,
                        top = 5.dp,
                        bottom = 5.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (curActNode != null && curActNode.reportState == NodeReportState.WORKING) {
                    MiniIndigoSpinner(10.5.dp)
                } else {
                    Box(Modifier.size(11.dp), contentAlignment = Alignment.Center) {
                        if (hasActionable) {
                            Box(
                                Modifier
                                    .size((6.5f + pulsePhase * 4.5f).dp)
                                    .clip(CircleShape)
                                    .background(OpticalCobalt.copy(alpha = (1f - pulsePhase) * 0.32f))
                            )
                        }
                        Box(
                            Modifier
                                .size(5.5.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        hasActionable -> OpticalCobalt
                                        graph.allSettledDone -> Brand.Navy
                                        else -> Color(0xFF9AA1B2)
                                    }
                                )
                        )
                    }
                }
                Text(
                    when {
                        curActNode != null && curActNode.reportState == NodeReportState.WORKING -> {
                            val runWho = curActNode.workingActorName.ifEmpty { curActNode.shortActorName }
                            val verb = if (curActNode.isQueued) "排队中" else if (curActNode.key == graph.originNode.key) "总单执行中" else "执行中"
                            "$verb · $runWho"
                        }
                        curActNode != null ->
                            "待你拍板 · ${curActNode.shortActorName}"
                        else -> graph.bottomSummaryText
                    },
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasActionable || graph.allSettledDone) Brand.Navy else Brand.InkSoft,
                    maxLines = 1,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (actKeys.size >= 2) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(OpticalCobaltSoft)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "${safeIdx + 1}/${actKeys.size} 轮切 ↻",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = OpticalCobalt,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OriginGoalCrownCard(
    origin: MissionFlowNode,
    isSelected: Boolean,
    hasUnread: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.01f else 1f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 460f),
        label = "origin_crown_scale"
    )
    val shape = RoundedCornerShape(14.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (isSelected) 7.dp else 2.dp,
                shape = shape,
                ambientColor = if (isSelected) OpticalCobalt.copy(alpha = 0.22f) else Color(0x121B2550),
                spotColor = if (isSelected) OpticalCobalt.copy(alpha = 0.26f) else Color(0x181B2550)
            )
            .clip(shape)
            .background(Color.White)
            .border(
                width = if (isSelected) 1.6.dp else 0.85.dp,
                color = if (isSelected) OpticalCobalt else Color(0xFFDCE3F2),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.5.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(23.dp)) {
                Avatar(origin.initiatorName, origin.initiatorAvatarUrl, size = 21.dp)
                if (!origin.initiatorIsHuman) {
                    ModelBrainIcon(
                        kind = origin.initiatorBrainKind,
                        size = 10.5.dp,
                        withCeramicRing = true,
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }
            Spacer(Modifier.width(7.dp))
            Text(
                "开端目标",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            if (origin.originMetaText.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    origin.originMetaText,
                    fontSize = 10.5.sp,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (hasUnread) {
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Navy))
            }
            if (origin.dialogueCount > 0) {
                Spacer(Modifier.width(5.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Color(0xFFEEF2FF))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        "${origin.dialogueCount} 条讨论",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Navy,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false), fontFeatureSettings = "tnum")
                    )
                }
            }
            Spacer(Modifier.width(5.dp))
            if (isSelected) {
                Text(
                    "进入总单",
                    fontSize = 10.8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpticalCobalt,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                Spacer(Modifier.width(1.dp))
                AppIcons.ChevronRight(OpticalCobalt, 12.dp)
            } else {
                AppIcons.ChevronRight(Brand.Subtle, 12.dp)
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            origin.dispatchAsk,
            fontSize = 12.3.sp,
            lineHeight = 17.6.sp,
            color = Brand.InkSoft,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (origin.reportState == NodeReportState.WORKING) {
            Spacer(Modifier.height(5.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFF1F4FE))
                    .padding(horizontal = 8.dp, vertical = 4.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniIndigoSpinner(10.5.dp)
                Spacer(Modifier.width(6.dp))
                val runWho = origin.workingActorName.ifEmpty { origin.shortActorName }
                val verb = if (origin.isQueued) "排队待处理" else "正在处理"
                Text(
                    "$runWho · $verb",
                    fontSize = 11.2.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Navy,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier.weight(1f)
                )
            }
        } else if (origin.latestCommentPreview.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "最新：${origin.latestCommentPreview}",
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Navy,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FluidForkOrMergeCanvas(
    laneStates: List<NodeReportState>,
    isFork: Boolean,
    pulsePhase: Float,
    gapDp: Dp = 9.dp,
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
                st == NodeReportState.WORKING -> if (isFork) OpticalCobalt else OpticalCobalt.copy(alpha = 0.55f)
                !closedOrActive -> Color(0xFFD5DCEB)
                !isFork && st == NodeReportState.REPORTED_REVIEW -> OpticalCobalt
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
private fun VerticalPinLine(solid: Boolean, height: Dp = 7.dp) {
    Canvas(Modifier.width(4.dp).height(height)) {
        drawLine(
            color = if (solid) Brand.Navy else Color(0xFFD6DDEC),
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
    directRootMode: Boolean,
    unreadIssueIds: Set<String>,
    spinAngle: Float,
    onTapNode: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        lane.steps.forEachIndexed { idx, step ->
            if (idx > 0) {
                val prevDone = lane.steps[idx - 1].reportState == NodeReportState.REPORTED_DONE ||
                    lane.steps[idx - 1].reportState == NodeReportState.REPORTED_REVIEW
                VerticalPinLine(solid = prevDone, height = 7.dp)
            }

            if (step.subNodes.isEmpty()) {
                PorcelainSwimlanePod(
                    node = step,
                    isSelected = step.key == selectedKey,
                    showCurrentTag = !directRootMode && step.isCurrentIssue,
                    hasUnread = step.issueId in unreadIssueIds,
                    spinAngle = spinAngle,
                    onClick = { onTapNode(step.key) }
                )
            } else {
                GroupDelegationCabin(
                    leader = step,
                    selectedKey = selectedKey,
                    directRootMode = directRootMode,
                    unreadIssueIds = unreadIssueIds,
                    spinAngle = spinAngle,
                    onTapNode = onTapNode
                )
            }
        }
    }
}

@Composable
private fun GroupDelegationCabin(
    leader: MissionFlowNode,
    selectedKey: String,
    directRootMode: Boolean,
    unreadIssueIds: Set<String>,
    spinAngle: Float,
    onTapNode: (String) -> Unit,
) {
    val cabinShape = RoundedCornerShape(15.dp)
    val anySubPendingReview = leader.subNodes.any { it.reportState == NodeReportState.REPORTED_REVIEW || it.reportState == NodeReportState.WORKING }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(cabinShape)
            .background(Color(0xFFECF0FA))
            .border(0.8.dp, Color(0xFFD4DEEF), cabinShape)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PorcelainSwimlanePod(
            node = leader,
            isSelected = leader.key == selectedKey,
            showCurrentTag = !directRootMode && leader.isCurrentIssue,
            hasUnread = leader.issueId in unreadIssueIds,
            spinAngle = spinAngle,
            onClick = { onTapNode(leader.key) }
        )

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "↓ ${leader.shortActorName} 分派",
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Muted,
                maxLines = 1,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (leader.subNodes.size >= 2) "↩ 均向 ${leader.shortActorName} 汇报" else "↩ 向 ${leader.shortActorName} 汇报",
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (anySubPendingReview) OpticalCobalt else Brand.Navy,
                maxLines = 1,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }

        if (leader.subNodes.size == 1) {
            val sub = leader.subNodes.first()
            SubBranchSinglePod(
                node = sub,
                isSelected = sub.key == selectedKey,
                showCurrentTag = !directRootMode && sub.isCurrentIssue,
                hasUnread = sub.issueId in unreadIssueIds,
                spinAngle = spinAngle,
                onClick = { onTapNode(sub.key) }
            )
        } else {
            val pairs = leader.subNodes.chunked(2)
            pairs.forEachIndexed { pIdx, rowItems ->
                if (pIdx > 0) Spacer(Modifier.height(4.5.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.5.dp)
                ) {
                    rowItems.forEach { sub ->
                        SubBranchMiniPod(
                            node = sub,
                            isSelected = sub.key == selectedKey,
                            hasUnread = sub.issueId in unreadIssueIds,
                            spinAngle = spinAngle,
                            onClick = { onTapNode(sub.key) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PorcelainSwimlanePod(
    node: MissionFlowNode,
    isSelected: Boolean,
    showCurrentTag: Boolean,
    hasUnread: Boolean,
    spinAngle: Float,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.015f else 1f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 460f),
        label = "pod_scale"
    )
    val shape = RoundedCornerShape(12.5.dp)

    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (isSelected) 7.dp else 1.8.dp,
                shape = shape,
                ambientColor = if (isSelected) OpticalCobalt.copy(alpha = 0.24f) else Color(0x121B2550),
                spotColor = if (isSelected) OpticalCobalt.copy(alpha = 0.28f) else Color(0x181B2550)
            )
            .clip(shape)
            .background(Color.White)
            .border(
                // 焦点唯一律：仅当前选中卡片亮起冷靛边框，非选中卡片统一清透浅灰边
                width = if (isSelected) 1.6.dp else 0.8.dp,
                color = if (isSelected) OpticalCobalt else Color(0xFFE2E7F3),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.5.dp, vertical = 7.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp)) {
            Avatar(node.actorName, node.avatarUrl, size = 26.dp)
            if (!node.isHuman) {
                ModelBrainIcon(
                    kind = node.brainKind,
                    size = 12.dp,
                    withCeramicRing = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
        Spacer(Modifier.width(6.5.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    node.shortTitle,
                    fontSize = 11.8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (hasUnread) {
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Navy))
                } else if (showCurrentTag) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFFEEF1F7))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            "当前",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Muted,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.5.dp))
            NodeMicroStatusRow(node = node, spinAngle = spinAngle, compact = false)
        }
        if (isSelected) {
            Spacer(Modifier.width(3.dp))
            AppIcons.ChevronRight(OpticalCobalt, 12.5.dp)
        }
    }
}

@Composable
private fun SubBranchSinglePod(
    node: MissionFlowNode,
    isSelected: Boolean,
    showCurrentTag: Boolean,
    hasUnread: Boolean,
    spinAngle: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.5.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (isSelected) 6.dp else 1.2.dp,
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
            .padding(horizontal = 7.5.dp, vertical = 6.dp),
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    node.shortTitle,
                    fontSize = 10.8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (hasUnread) {
                    Spacer(Modifier.width(3.dp))
                    Box(Modifier.size(5.5.dp).clip(CircleShape).background(Brand.Navy))
                } else if (showCurrentTag) {
                    Spacer(Modifier.width(3.dp))
                    Text("当前", fontSize = 8.sp, color = Brand.Muted)
                }
            }
            Spacer(Modifier.height(1.5.dp))
            NodeMicroStatusRow(node = node, spinAngle = spinAngle, compact = true)
        }
        if (isSelected) {
            AppIcons.ChevronRight(OpticalCobalt, 11.5.dp)
        }
    }
}

@Composable
private fun SubBranchMiniPod(
    node: MissionFlowNode,
    isSelected: Boolean,
    hasUnread: Boolean,
    spinAngle: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (isSelected) 5.5.dp else 1.2.dp,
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
            .padding(horizontal = 4.dp, vertical = 5.5.dp)
    ) {
        if (hasUnread) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(5.5.dp)
                    .clip(CircleShape)
                    .background(Brand.Navy)
            )
        } else if (isSelected) {
            Box(Modifier.align(Alignment.TopEnd)) {
                AppIcons.ChevronRight(OpticalCobalt, 10.5.dp)
            }
        }
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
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
            Spacer(Modifier.height(2.5.dp))
            Text(
                node.shortTitle,
                fontSize = 9.8.sp,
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

/**
 * 统一「人 · 事」副行语法：每张卡片均显式露出角色短名，不再出现只见任务不见人的断层。
 */
@Composable
private fun NodeMicroStatusRow(
    node: MissionFlowNode,
    spinAngle: Float,
    compact: Boolean = false,
) {
    val fontSize = if (compact) 8.8.sp else 9.8.sp
    val who = node.shortActorName
    val subCnt = node.subNodes.size

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        when (node.reportState) {
            NodeReportState.WORKING -> {
                val runWho = node.workingActorName.ifEmpty { who }
                Canvas(Modifier.size(if (compact) 7.5.dp else 8.5.dp)) {
                    rotate(spinAngle) {
                        drawArc(
                            color = OpticalCobalt,
                            startAngle = 0f,
                            sweepAngle = 250f,
                            useCenter = false,
                            style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
                Text(
                    if (compact) "$runWho 执行" else if (subCnt > 0) "$runWho · 派${subCnt}人推进" else "$runWho · ${if (node.isQueued) "排队中" else "执行中"}",
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    color = OpticalCobalt,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            NodeReportState.REPORTED_REVIEW -> {
                Text(
                    if (compact) "$who ↩ 待验" else if (subCnt > 0) "$who · 派${subCnt}人 · 待验" else "$who · ↩ 待验",
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    color = OpticalCobalt,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            NodeReportState.REPORTED_DONE -> {
                Text(
                    if (compact) "$who ↩ 已报" else if (subCnt > 0) "$who · 派${subCnt}人 · 已报" else "$who · ↩ 已汇报",
                    fontSize = fontSize,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            NodeReportState.PENDING -> {
                Text(
                    if (compact) "$who 待命" else "$who · 待接棒",
                    fontSize = fontSize,
                    color = Brand.Subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}

// ============================================================
// 下半屏组件：联动因果焦点镜（清晰上下游流向 + 去口水话筹码 + 直达真子单）
// ============================================================

@Composable
private fun CausalityFocusLensSection(
    node: MissionFlowNode,
    isOriginNode: Boolean,
    directRootMode: Boolean,
    expandedReading: Boolean,
    canQuickClose: Boolean = false,
    onQuickClose: () -> Unit = {},
    onEnterRealIssue: () -> Unit,
    onTriggerWhisper: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color.White)
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 12.dp)
    ) {
        AnimatedContent(
            targetState = node.key,
            transitionSpec = {
                (fadeIn(tween(165)) + slideInVertically(tween(185, easing = FastOutSlowInEasing)) { it / 14 }) togetherWith
                    fadeOut(tween(105))
            },
            modifier = Modifier.weight(1f),
            label = "focus_lens"
        ) { _ ->
            Column(Modifier.fillMaxSize()) {
                // 标题栏：角色头像 + 姓名/模型大脑 + 单行派发➔汇报关系 + 右侧「进入子单 ›」
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(
                        name = node.actorName,
                        avatarUrl = node.avatarUrl,
                        size = 30.dp,
                        brainKind = if (node.isHuman) null else node.brainKind
                    )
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
                            if (node.reportState == NodeReportState.WORKING) {
                                Spacer(Modifier.width(6.dp))
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Color(0xFFEEF2FF))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    MiniIndigoSpinner(9.dp)
                                    val runWho = node.workingActorName.ifEmpty { node.shortActorName }
                                    Text(
                                        if (node.isQueued) "$runWho 排队" else "$runWho 执行中",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Brand.Navy,
                                        maxLines = 1,
                                        softWrap = false,
                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                    )
                                }
                            } else if (!node.isHuman && node.brainLabel.isNotEmpty()) {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                node.routeFrom,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Muted,
                                maxLines = 1,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            Text(
                                " ➔ ",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = OpticalCobalt,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            Text(
                                node.routeTo,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.InkSoft,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    if (canQuickClose) {
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(OpticalCobaltSoft)
                                .border(0.75.dp, OpticalCobalt.copy(alpha = 0.26f), CircleShape)
                                .clickable(onClick = onQuickClose)
                                .padding(horizontal = 8.5.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            AppIcons.Check(OpticalCobalt, 11.5.dp)
                            Text(
                                "结单",
                                fontSize = 11.2.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = OpticalCobalt,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                        Spacer(Modifier.width(5.dp))
                    }
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(OpticalCobaltSoft)
                            .clickable(onClick = onEnterRealIssue)
                            .padding(start = 10.dp, end = 7.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            when {
                                !directRootMode && node.isCurrentIssue -> "定位原单"
                                isOriginNode -> if (node.dialogueCount > 0) "进入总单 (${node.dialogueCount})" else "进入总单"
                                node.dialogueCount > 0 -> "进入子单 (${node.dialogueCount})"
                                else -> "进入子单"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = OpticalCobalt,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                        AppIcons.ChevronRight(OpticalCobalt, 13.dp)
                    }
                }

                Spacer(Modifier.height(9.dp))

                val rowMaxLines = if (expandedReading) 12 else 3
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onEnterRealIssue
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CausalityRow(
                        label = if (isOriginNode) "目标" else "派单",
                        content = node.dispatchAsk,
                        maxLines = rowMaxLines
                    )
                    CausalityRow(
                        label = "过程",
                        content = node.midProcess,
                        chips = node.processChips,
                        maxLines = rowMaxLines
                    )
                    CausalityRow(
                        label = "汇报",
                        content = node.reportConclusion,
                        highlight = node.reportState == NodeReportState.REPORTED_REVIEW || node.reportState == NodeReportState.REPORTED_DONE,
                        maxLines = rowMaxLines
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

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
    chips: List<String> = emptyList(),
    highlight: Boolean = false,
    maxLines: Int = 3,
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
        Column(Modifier.weight(1f)) {
            if (chips.isNotEmpty()) {
                Row(
                    Modifier.padding(bottom = 3.5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    chips.forEach { chip ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFFF2F5FC))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                chip,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Navy,
                                maxLines = 1,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    }
                }
            }
            Text(
                content,
                fontSize = 13.4.sp,
                lineHeight = 19.2.sp,
                fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
                color = if (highlight) Brand.Ink else Brand.InkSoft,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FocusWhisperCapsule(
    node: MissionFlowNode,
    onTrigger: () -> Unit,
) {
    val promptText = if (!node.isHuman && node.canWhisper) "给 ${node.shortActorName} 留言…" else "去现场发言…"
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFFF3F5FA))
            .clickable(onClick = onTrigger)
            .padding(start = 15.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            promptText,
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
