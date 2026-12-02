package com.mtk.keyu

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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================
// 模型大脑视觉识别系统（Model Brain Icon）
// 让用户在圆桌一眼识别每个智能体背后的底层大脑模型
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
            ModelBrainKind.SQUAD -> "小队"
            ModelBrainKind.GENERIC -> if (provider.isNotBlank()) provider.take(10) else "AI"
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

private data class BrainPalette(
    val bg: Color,
    val border: Color,
    val fg: Color,
    val accent: Color = fg,
)

private fun brainPalette(kind: ModelBrainKind): BrainPalette = when (kind) {
    ModelBrainKind.CLAUDE -> BrainPalette(Color(0xFFFFF3ED), Color(0xFFF2C8B6), Color(0xFFD97757), Color(0xFFC45B38))
    ModelBrainKind.OPENAI -> BrainPalette(Color(0xFFF3F5F9), Color(0xFFD5DCE9), Color(0xFF131824), Color(0xFF333B4D))
    ModelBrainKind.GEMINI -> BrainPalette(Color(0xFFEEF3FF), Color(0xFFC8D7FF), Color(0xFF3B66FF), Color(0xFF8157F5))
    ModelBrainKind.DEEPSEEK -> BrainPalette(Color(0xFFEDF3FF), Color(0xFFC2D6FF), Color(0xFF285AE8), Color(0xFF4F7EFF))
    ModelBrainKind.KIMI -> BrainPalette(Color(0xFFEEF1FA), Color(0xFFC9D2EE), Color(0xFF1B2550), Color(0xFF4E62B8))
    ModelBrainKind.QWEN -> BrainPalette(Color(0xFFF2EFFF), Color(0xFFD4C9FF), Color(0xFF6344E8), Color(0xFF8D72FF))
    ModelBrainKind.GLM -> BrainPalette(Color(0xFFEDF2FF), Color(0xFFC6D5FC), Color(0xFF2952D9), Color(0xFF567EF2))
    ModelBrainKind.MINIMAX -> BrainPalette(Color(0xFFFFEFF3), Color(0xFFF5C3D0), Color(0xFFD94469), Color(0xFFF06A8A))
    ModelBrainKind.SQUAD -> BrainPalette(Color(0xFFEEF1FA), Color(0xFFC9D2EE), Color(0xFF1B2550), Color(0xFF4F6EF7))
    ModelBrainKind.GENERIC -> BrainPalette(Color(0xFFF1F3FA), Color(0xFFD3DAEC), Color(0xFF1B2550), Color(0xFF5C6C99))
}

/**
 * 矢量自绘模型大脑图标：
 * 在圆桌席位角标（16~19dp）、桌心全息镜、底部传话栏复用，保证高对比与零像素模糊。
 */
@Composable
fun ModelBrainIcon(
    kind: ModelBrainKind,
    size: Dp = 16.dp,
    withCeramicRing: Boolean = false,
    ringBorderColor: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val pal = remember(kind) { brainPalette(kind) }
    val boxMod = if (withCeramicRing) {
        modifier
            .size(size)
            .shadow(2.dp, CircleShape, ambientColor = Color(0x201B2550), spotColor = Color(0x281B2550))
            .clip(CircleShape)
            .background(ringBorderColor)
            .padding(1.4.dp)
            .clip(CircleShape)
            .background(pal.bg)
            .border(0.6.dp, pal.border, CircleShape)
    } else {
        modifier
            .size(size)
            .clip(CircleShape)
            .background(pal.bg)
            .border(0.6.dp, pal.border, CircleShape)
    }
    Box(boxMod, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(if (withCeramicRing) 2.2.dp else 2.5.dp)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = min(w, h) * 0.46f

            when (kind) {
                ModelBrainKind.CLAUDE -> {
                    // Anthropic / Claude 经典多射线太阳芒星
                    val rays = 8
                    val strokeW = (r * 0.28f).coerceAtLeast(1.1f)
                    for (i in 0 until rays) {
                        val deg = i * (360f / rays) - 90f
                        val rad = deg * (PI / 180.0)
                        val inner = r * 0.24f
                        val outer = if (i % 2 == 0) r * 1.02f else r * 0.84f
                        drawLine(
                            color = pal.fg,
                            start = Offset(cx + (cos(rad) * inner).toFloat(), cy + (sin(rad) * inner).toFloat()),
                            end = Offset(cx + (cos(rad) * outer).toFloat(), cy + (sin(rad) * outer).toFloat()),
                            strokeWidth = strokeW,
                            cap = StrokeCap.Round
                        )
                    }
                    drawCircle(pal.fg, radius = r * 0.23f, center = Offset(cx, cy))
                }
                ModelBrainKind.OPENAI -> {
                    // OpenAI 六瓣交织几何花环
                    val petals = 6
                    val strokeW = (r * 0.20f).coerceAtLeast(1.0f)
                    val petalR = r * 0.44f
                    val orbit = r * 0.40f
                    for (i in 0 until petals) {
                        val rad = (i * 60f - 90f) * (PI / 180.0)
                        val px = cx + (cos(rad) * orbit).toFloat()
                        val py = cy + (sin(rad) * orbit).toFloat()
                        drawCircle(
                            color = pal.fg,
                            radius = petalR,
                            center = Offset(px, py),
                            style = Stroke(width = strokeW)
                        )
                    }
                    drawCircle(pal.bg, radius = r * 0.26f, center = Offset(cx, cy))
                }
                ModelBrainKind.GEMINI -> {
                    // Gemini 四角光学星芒（渐变蓝紫）
                    val path = Path().apply {
                        moveTo(cx, cy - r * 1.05f)
                        quadraticTo(cx, cy, cx + r * 1.05f, cy)
                        quadraticTo(cx, cy, cx, cy + r * 1.05f)
                        quadraticTo(cx, cy, cx - r * 1.05f, cy)
                        quadraticTo(cx, cy, cx, cy - r * 1.05f)
                        close()
                    }
                    drawPath(
                        path = path,
                        brush = Brush.linearGradient(
                            colors = listOf(pal.fg, pal.accent),
                            start = Offset(cx - r, cy - r),
                            end = Offset(cx + r, cy + r)
                        )
                    )
                }
                ModelBrainKind.DEEPSEEK -> {
                    // DeepSeek 灵动鲸尾双波纹
                    val strokeW = (r * 0.26f).coerceAtLeast(1.1f)
                    val p1 = Path().apply {
                        moveTo(cx - r * 0.85f, cy + r * 0.10f)
                        cubicTo(cx - r * 0.35f, cy - r * 0.85f, cx + r * 0.35f, cy + r * 0.65f, cx + r * 0.85f, cy - r * 0.35f)
                    }
                    val p2 = Path().apply {
                        moveTo(cx - r * 0.60f, cy + r * 0.60f)
                        quadraticTo(cx + r * 0.05f, cy + r * 0.20f, cx + r * 0.72f, cy + r * 0.45f)
                    }
                    drawPath(p1, color = pal.fg, style = Stroke(width = strokeW, cap = StrokeCap.Round))
                    drawPath(p2, color = pal.accent, style = Stroke(width = strokeW * 0.85f, cap = StrokeCap.Round))
                }
                ModelBrainKind.KIMI -> {
                    // Kimi / Moonshot 弯月 + 星点
                    val moon = Path().apply {
                        moveTo(cx + r * 0.15f, cy - r * 0.90f)
                        cubicTo(cx - r * 0.95f, cy - r * 0.80f, cx - r * 0.95f, cy + r * 0.80f, cx + r * 0.25f, cy + r * 0.88f)
                        cubicTo(cx - r * 0.32f, cy + r * 0.42f, cx - r * 0.32f, cy - r * 0.42f, cx + r * 0.15f, cy - r * 0.90f)
                        close()
                    }
                    drawPath(moon, color = pal.fg)
                    drawCircle(pal.accent, radius = r * 0.24f, center = Offset(cx + r * 0.56f, cy - r * 0.36f))
                }
                ModelBrainKind.QWEN -> {
                    // Qwen 六角棱镜星晶
                    val path = Path()
                    val pts = 6
                    for (i in 0 until pts * 2) {
                        val rad = (i * 30f - 90f) * (PI / 180.0)
                        val dist = if (i % 2 == 0) r * 0.98f else r * 0.45f
                        val x = cx + (cos(rad) * dist).toFloat()
                        val y = cy + (sin(rad) * dist).toFloat()
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(
                        path = path,
                        brush = Brush.linearGradient(listOf(pal.fg, pal.accent))
                    )
                }
                ModelBrainKind.GLM -> {
                    // GLM 智谱轨道环 + 核心
                    val strokeW = (r * 0.24f).coerceAtLeast(1.1f)
                    drawCircle(pal.fg, radius = r * 0.78f, center = Offset(cx, cy), style = Stroke(width = strokeW))
                    drawLine(
                        color = pal.accent,
                        start = Offset(cx - r * 0.42f, cy + r * 0.35f),
                        end = Offset(cx + r * 0.42f, cy - r * 0.35f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawCircle(pal.fg, radius = r * 0.22f, center = Offset(cx, cy))
                }
                ModelBrainKind.MINIMAX -> {
                    // MiniMax 三段声波脉冲柱
                    val barW = (r * 0.26f).coerceAtLeast(1.2f)
                    val heights = floatArrayOf(0.55f, 0.96f, 0.65f)
                    val xs = floatArrayOf(cx - r * 0.56f, cx, cx + r * 0.56f)
                    for (i in 0..2) {
                        drawLine(
                            color = if (i == 1) pal.fg else pal.accent,
                            start = Offset(xs[i], cy - r * heights[i] * 0.72f),
                            end = Offset(xs[i], cy + r * heights[i] * 0.72f),
                            strokeWidth = barW,
                            cap = StrokeCap.Round
                        )
                    }
                }
                ModelBrainKind.SQUAD -> {
                    // 小队三星阵
                    val dotR = (r * 0.26f).coerceAtLeast(1.2f)
                    val pTop = Offset(cx, cy - r * 0.54f)
                    val pL = Offset(cx - r * 0.54f, cy + r * 0.42f)
                    val pR = Offset(cx + r * 0.54f, cy + r * 0.42f)
                    drawLine(pal.accent.copy(alpha = 0.55f), pTop, pL, strokeWidth = 1.1f)
                    drawLine(pal.accent.copy(alpha = 0.55f), pTop, pR, strokeWidth = 1.1f)
                    drawLine(pal.accent.copy(alpha = 0.55f), pL, pR, strokeWidth = 1.1f)
                    drawCircle(pal.fg, dotR, pTop)
                    drawCircle(pal.fg, dotR, pL)
                    drawCircle(pal.fg, dotR, pR)
                }
                ModelBrainKind.GENERIC -> {
                    // 通用神经罗盘节点
                    val strokeW = (r * 0.22f).coerceAtLeast(1.0f)
                    drawCircle(pal.fg, radius = r * 0.46f, center = Offset(cx, cy), style = Stroke(width = strokeW))
                    for (i in 0 until 4) {
                        val rad = (i * 90f) * (PI / 180.0)
                        drawLine(
                            color = pal.fg,
                            start = Offset(cx + (cos(rad) * r * 0.50f).toFloat(), cy + (sin(rad) * r * 0.50f).toFloat()),
                            end = Offset(cx + (cos(rad) * r * 0.96f).toFloat(), cy + (sin(rad) * r * 0.96f).toFloat()),
                            strokeWidth = strokeW,
                            cap = StrokeCap.Round
                        )
                    }
                    drawCircle(pal.accent, radius = r * 0.20f, center = Offset(cx, cy))
                }
            }
        }
    }
}

// ============================================================
// 圆桌指挥室领域模型（100% 映射真实参与者、任务线与接力记录）
// ============================================================

private val RT_MENTION_RE = Regex("\\[([^\\]]+)]\\(mention://(agent|squad|member|all)/([0-9a-fA-F-]+|all)\\)")

private val OpticalCobalt = Color(0xFF3B5BFF)
private val OpticalCobaltSoft = Color(0xFFEDF1FF)
private val OpticalCobaltGlow = Color(0xFF637CFF)

data class RoundtableSeat(
    val key: String, // "member:<id>" / "agent:<id>" / "squad:<id>"
    val type: String,
    val id: String,
    val name: String,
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
    val kicker: String,
    val actionTitle: String,
    val summary: String,
    val chip: String,
    val timeText: String,
    val isLive: Boolean = false,
)

data class MissionRibbonNode(
    val id: String,
    val identifier: String,
    val title: String,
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

private fun rtFoldName(name: String, maxLen: Int = 7): String {
    val clean = name.trim()
    if (clean.length <= maxLen) return clean
    return clean.take(maxLen - 1) + "…"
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

    // 1. 聚合席位候选：主指挥席（创建人或「我」）锁定在 12 点位，其余按 活跃运行 → 负责人 → 子任务负责 → 最近发言 排序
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

    // 锚点人类席位：优先真实创建人（或发起首条评论的人类），再补当前用户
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

    // 运行中的智能体最高优，确保正在持棒的 AI 必然在席
    activeAgentIds.forEach { aid -> addRaw("agent", aid, priority = 1) }

    // 当前任务负责人
    issue?.let {
        if (it.assigneeId.isNotEmpty()) addRaw(it.assigneeType, it.assigneeId, priority = 2)
    }

    // 评论与活动参与者（最近活跃优先）
    entries.asReversed().forEachIndexed { idx, e ->
        if (!e.deleted && e.actorId.isNotEmpty() && e.actorType in setOf("agent", "squad", "member")) {
            addRaw(e.actorType, e.actorId, e.actorName, e.actorAvatar, priority = 10 + idx)
        }
    }

    // 子任务负责人补充
    (children + rootChildren).forEachIndexed { idx, c ->
        if (c.assigneeId.isNotEmpty()) addRaw(c.assigneeType, c.assigneeId, priority = 100 + idx)
    }

    // 兜底：若尚无人类指挥席，放入「我」作为 12 点位指挥官
    if (seatMap.values.none { it.type == "member" } && myId.isNotEmpty()) {
        addRaw("member", myId, fallbackName = myName, priority = 0, isCreator = false)
    }

    // 选出最多 8 个席位，保证圆周排布宽松精致绝不重叠
    val orderedRaw = seatMap.values
        .sortedWith(compareBy<RawSeat> { if (it.type == "member" && (it.isCreator || it.id == myId)) 0 else 1 }.thenBy { it.priority })
        .take(8)

    val seatCount = orderedRaw.size.coerceAtLeast(1)
    val seats = orderedRaw.mapIndexed { idx, raw ->
        // 12 点钟为 -90°，顺时针均分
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

    // 2. 构建真实时间线接力棒（RoundtableHop）
    val hops = mutableListOf<RoundtableHop>()
    val byId = entries.associateBy { it.id }

    entries.filter { !it.deleted }.forEach { e ->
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
            val targetName = targetKey?.let { tk -> seats.firstOrNull { it.key == tk }?.name }
            val hasImg = e.atts.any { it.type.startsWith("image/", true) }
            val preview = cleanRadarPreview(e.content, e.atts.size, hasImg)
            val actionTitle = when {
                e.actorType == "member" && targetName != null -> "指派 · @${rtFoldName(targetName, 6)}"
                e.actorType == "member" -> "发起指令"
                targetName != null -> "交棒 · @${rtFoldName(targetName, 6)}"
                e.atts.isNotEmpty() -> "交付产物"
                else -> "汇报进展"
            }
            val chip = when {
                e.atts.size > 1 -> "${e.atts.size} 个产物"
                e.atts.size == 1 -> e.atts.first().name.take(14).ifEmpty { "附件产物" }
                e.reactions.isNotEmpty() -> e.reactions.take(2).joinToString(" ") { it.emoji }
                else -> ""
            }
            hops += RoundtableHop(
                id = "c:${e.id}",
                entryId = e.id,
                speakerKey = speakerKey,
                speakerName = speakerName,
                toKey = targetKey,
                kicker = "",
                actionTitle = actionTitle,
                summary = preview,
                chip = chip,
                timeText = rtShortTime(e.createdAt),
            )
        } else if (e.action in setOf("created", "assignee_changed", "status_changed", "task_completed", "squad_handoff")) {
            val summary = WorkText.activityText(e)
            val toType = rtDetail(e.details, "to_type")
            val toId = rtDetail(e.details, "to_id")
            val toKey = if (toType.isNotEmpty() && toId.isNotEmpty()) "$toType:$toId".takeIf { it in seatKeys } else null
            val actionTitle = when (e.action) {
                "created" -> "创建任务源头"
                "assignee_changed" -> "接力派单"
                "status_changed" -> "推进阶段"
                "task_completed" -> "阶段交付"
                else -> "协作同步"
            }
            hops += RoundtableHop(
                id = "a:${e.id}",
                entryId = e.id,
                speakerKey = speakerKey,
                speakerName = speakerName,
                toKey = toKey,
                kicker = "",
                actionTitle = actionTitle,
                summary = summary,
                chip = "",
                timeText = rtShortTime(e.createdAt),
            )
        }
    }

    // 压缩连续冗余系统动态，保留有价值的接力节点（最近 24 棒，保证拨转手感流畅精准）
    val compactHops = if (hops.size > 24) {
        val first = hops.first()
        val tail = hops.takeLast(23)
        if (tail.first().id == first.id) tail else listOf(first) + tail
    } else {
        hops
    }.toMutableList()

    // 若当前有活跃执行中的智能体，在末尾追加「实时持棒」活态节点
    activeTasks.forEach { task ->
        val aid = task.chatSessionId.ifEmpty { issue?.assigneeId.orEmpty() }
        val key = "agent:$aid".takeIf { it in seatKeys } ?: fallbackSeatKey
        val name = WorkText.actorName("agent", aid)
        val liveMsgs = liveMsgsByTask[task.taskId].orEmpty()
        val digest = extractThinkingDigest(task, liveMsgs)
        val headline = liveStepHeadline(digest).ifEmpty {
            when (task.status) {
                "queued" -> "排队待命，准备接棒处理…"
                "dispatched" -> "已领受指令，正在启动工作环境…"
                else -> "正在深度推演并执行任务…"
            }
        }
        compactHops += RoundtableHop(
            id = "live:${task.taskId}",
            entryId = null,
            speakerKey = key,
            speakerName = name,
            toKey = null,
            kicker = "LIVE · 实时持棒",
            actionTitle = if (task.status == "queued") "排队待命" else "正在执行",
            summary = headline,
            chip = WorkText.statusLabel(issue?.status.orEmpty().ifEmpty { "in_progress" }),
            timeText = "此刻",
            isLive = true,
        )
    }

    // 兜底：空白新任务也给出一张清晰源头卡，桌心永不留白
    if (compactHops.isEmpty()) {
        val descPreview = cleanRadarPreview(issue?.description.orEmpty().ifEmpty { issue?.title ?: titleHint })
        compactHops += RoundtableHop(
            id = "overview:$issueId",
            entryId = null,
            speakerKey = fallbackSeatKey,
            speakerName = seats.firstOrNull()?.name ?: "任务发起",
            toKey = null,
            kicker = "任务源头",
            actionTitle = WorkText.statusLabel(issue?.status.orEmpty(), issue?.statusName.orEmpty()).ifEmpty { "待启动" },
            summary = descPreview,
            chip = issue?.identifier?.ifEmpty { identifierHint }.orEmpty(),
            timeText = "",
        )
    }

    // 统一生成紧凑编号 kicker（确保在圆桌桌心圆镜顶部弧线内 100% 不裁切）
    val totalSteps = compactHops.size
    val numberedHops = compactHops.mapIndexed { idx, h ->
        if (h.isLive) h.copy(kicker = "LIVE")
        else h.copy(kicker = String.format("%02d/%02d", idx + 1, totalSteps))
    }

    // 3. 构建顶部「源头 → 阶段任务线」带
    val runningChildIds = activeChildTasks.map { it.first.id }.toSet()
    val ribbon = mutableListOf<MissionRibbonNode>()
    val seenNodeIds = HashSet<String>()

    if (originChain.isNotEmpty()) {
        // originChain 按 [真源头, ..., 直接父任务] 顺序排列
        originChain.forEachIndexed { idx, anc ->
            if (seenNodeIds.add(anc.id)) {
                ribbon += MissionRibbonNode(
                    id = anc.id,
                    identifier = anc.identifier,
                    title = anc.title,
                    status = anc.status,
                    stage = anc.stage,
                    isOrigin = idx == 0,
                    isCurrent = anc.id == issueId,
                    isRunning = anc.status == "in_progress" && anc.id in WorkCache.activeTasks,
                )
            }
        }
    } else if (seenNodeIds.add(issueId)) {
        // 本身就是主任务源头
        ribbon += MissionRibbonNode(
            id = issueId,
            identifier = issue?.identifier?.ifEmpty { identifierHint }.orEmpty(),
            title = issue?.title?.ifEmpty { titleHint } ?: titleHint,
            status = issue?.status.orEmpty(),
            stage = issue?.stage,
            isOrigin = true,
            isCurrent = true,
            isRunning = activeTasks.isNotEmpty(),
        )
    }

    // 追加同级/子任务线（按 stage 排序，未标 stage 排后）
    val branchItems = (if (originChain.isNotEmpty() && rootChildren.isNotEmpty()) rootChildren else children)
        .sortedWith(compareBy<ChildIssueBrief> { it.stage ?: Int.MAX_VALUE }.thenBy { it.identifier })
    branchItems.forEach { c ->
        if (seenNodeIds.add(c.id)) {
            ribbon += MissionRibbonNode(
                id = c.id,
                identifier = c.identifier,
                title = c.title,
                status = c.status,
                stage = c.stage,
                isOrigin = false,
                isCurrent = c.id == issueId,
                isRunning = c.id in runningChildIds || (c.id == issueId && activeTasks.isNotEmpty()) || c.id in WorkCache.activeTasks,
            )
        }
    }
    // 如果当前是孙任务未出现在 rootChildren，补在末尾确保当前任务永远可见
    if (seenNodeIds.add(issueId)) {
        ribbon += MissionRibbonNode(
            id = issueId,
            identifier = issue?.identifier?.ifEmpty { identifierHint }.orEmpty(),
            title = issue?.title?.ifEmpty { titleHint } ?: titleHint,
            status = issue?.status.orEmpty(),
            stage = issue?.stage,
            isOrigin = false,
            isCurrent = true,
            isRunning = activeTasks.isNotEmpty(),
        )
    }

    return RoundtableSnapshot(seats = seats, hops = numberedHops, ribbon = ribbon)
}

// ============================================================
// 全屏光学圆桌指挥室（精雕版 A）
// Z-layer = 20f，与右侧抽屉 (10f) 与活跃工作浮层 (20f) 互斥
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
        enter = fadeIn(tween(200)) + scaleIn(spring(dampingRatio = 0.86f, stiffness = 420f), initialScale = 0.96f),
        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.97f),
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
        val scope = rememberCoroutineScope()

        var hopIndex by remember(issueId, visible) { mutableIntStateOf(snap.hops.lastIndex.coerceAtLeast(0)) }
        if (hopIndex > snap.hops.lastIndex) hopIndex = snap.hops.lastIndex.coerceAtLeast(0)
        var autoCruise by remember(issueId, visible) { mutableStateOf(false) }

        // 手动点选某位席位预览（即使对方暂未发言也可查看大脑信息并定向传话）
        var manualFocusSeatKey by remember(issueId, visible) { mutableStateOf<String?>(null) }

        // 传话光束状态：源席位角度 -> 目标席位角度，触发 320ms 沿圆环光束脉冲后切回输入栏
        var beamActive by remember { mutableStateOf(false) }
        var beamFromDeg by remember { mutableFloatStateOf(-90f) }
        var beamToDeg by remember { mutableFloatStateOf(90f) }
        var beamTargetKey by remember { mutableStateOf<String?>(null) }
        val beamProgress = remember { Animatable(0f) }

        val currentHop = snap.hops.getOrNull(hopIndex) ?: snap.hops.first()
        val activeSeatKey = manualFocusSeatKey ?: currentHop.speakerKey
        val activeSeat = snap.seats.firstOrNull { it.key == activeSeatKey } ?: snap.seats.firstOrNull()

        // 底部默认传话目标：优先当前聚焦 AI → 任务中第一个可调用 AI → 任意 AI
        val whisperCandidates = remember(snap.seats) { snap.seats.filter { !it.isHuman && it.canWhisper }.ifEmpty { snap.seats.filter { !it.isHuman } } }
        var whisperSeatKey by remember(issueId, visible) { mutableStateOf<String?>(null) }
        LaunchedEffect(activeSeatKey, whisperCandidates) {
            val focused = snap.seats.firstOrNull { it.key == activeSeatKey }
            if (focused != null && !focused.isHuman && focused.canWhisper) {
                whisperSeatKey = focused.key
            } else if (whisperSeatKey == null || whisperCandidates.none { it.key == whisperSeatKey }) {
                whisperSeatKey = whisperCandidates.firstOrNull()?.key
            }
        }
        val whisperTarget = whisperCandidates.firstOrNull { it.key == whisperSeatKey } ?: whisperCandidates.firstOrNull()

        // 自动巡航回放
        LaunchedEffect(autoCruise, snap.hops.size) {
            if (!autoCruise || snap.hops.size <= 1) return@LaunchedEffect
            while (autoCruise) {
                delay(2400L)
                manualFocusSeatKey = null
                hopIndex = if (hopIndex >= snap.hops.lastIndex) 0 else hopIndex + 1
            }
        }

        // 最短弧角平滑插值（避免跨 360° 倒甩）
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
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f),
            label = "roundtable_angle"
        )

        // 持续光学呼吸与旋转微动效
        val inf = rememberInfiniteTransition(label = "rt_optics")
        val wavePhase by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "wave"
        )
        val spinAngle by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
            label = "spin"
        )
        val breathe by inf.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breathe"
        )

        val anyLive = activeTasks.isNotEmpty() || activeChildTasks.isNotEmpty()

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFFF6F8FD)),
                        radius = 1600f
                    )
                )
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .systemBarsPadding()
        ) {
            Column(Modifier.fillMaxSize()) {
                // ---- 1. 顶部极简指挥栏 ----
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 光学态脉动圆点（纯冷靛色，绝不用绿）
                    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        if (anyLive) {
                            Box(
                                Modifier
                                    .size((10f + wavePhase * 6f).dp)
                                    .clip(CircleShape)
                                    .background(OpticalCobalt.copy(alpha = (1f - wavePhase) * 0.35f))
                            )
                        }
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (anyLive) OpticalCobalt else Brand.Navy)
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                "圆桌指挥室",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (anyLive) OpticalCobalt else Brand.Navy,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                            val idTag = issue?.identifier?.ifEmpty { identifierHint }.orEmpty()
                            if (idTag.isNotEmpty()) {
                                Text(
                                    idTag,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Brand.Subtle,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                            if (anyLive) {
                                Text(
                                    "· 运行中",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = OpticalCobalt,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                        }
                        Spacer(Modifier.height(1.dp))
                        Text(
                            issue?.title?.ifEmpty { titleHint } ?: titleHint,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (snap.hops.size > 1) {
                        Row(
                            Modifier
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(if (autoCruise) Brand.Navy else Color(0xFFF1F3F9))
                                .border(0.7.dp, if (autoCruise) Brand.Navy else Color(0xFFE0E4F0), CircleShape)
                                .clickable {
                                    view.tickHaptic()
                                    autoCruise = !autoCruise
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Canvas(Modifier.size(11.dp)) {
                                val fg = if (autoCruise) Color.White else Brand.Navy
                                if (autoCruise) {
                                    val barW = size.width * 0.26f
                                    drawRoundRect(
                                        color = fg,
                                        topLeft = Offset(size.width * 0.16f, size.height * 0.12f),
                                        size = Size(barW, size.height * 0.76f),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f, 1.5f)
                                    )
                                    drawRoundRect(
                                        color = fg,
                                        topLeft = Offset(size.width * 0.58f, size.height * 0.12f),
                                        size = Size(barW, size.height * 0.76f),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f, 1.5f)
                                    )
                                } else {
                                    val tri = Path().apply {
                                        moveTo(size.width * 0.22f, size.height * 0.12f)
                                        lineTo(size.width * 0.88f, size.height * 0.50f)
                                        lineTo(size.width * 0.22f, size.height * 0.88f)
                                        close()
                                    }
                                    drawPath(tri, color = fg)
                                }
                            }
                            Text(
                                if (autoCruise) "暂停" else "巡航",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (autoCruise) Color.White else Brand.Navy,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF1F3F9))
                            .border(0.7.dp, Color(0xFFE0E4F0), CircleShape)
                            .clickable {
                                autoCruise = false
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "关闭圆桌", tint = Brand.InkSoft, modifier = Modifier.size(16.dp))
                    }
                }

                // ---- 2. 顶部源头与任务线带（Origin → Stage Ribbon） ----
                MissionLineRibbon(
                    nodes = snap.ribbon,
                    spinAngle = spinAngle,
                    onPickNode = { node ->
                        if (!node.isCurrent) {
                            view.tickHaptic()
                            autoCruise = false
                            onDismiss()
                            onSwitchIssue(node.id, node.title, node.identifier)
                        }
                    }
                )

                // ---- 2b. 极简大脑阵列微遥测条（一眼看清参会模型大脑阵容与接力规模） ----
                val distinctBrains = remember(snap.seats) {
                    snap.seats.filter { !it.isHuman }.map { it.brainKind }.distinct().take(5)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(Color(0xFFF3F5FB))
                            .border(0.6.dp, Color(0xFFE3E7F3), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (distinctBrains.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy((-3).dp), verticalAlignment = Alignment.CenterVertically) {
                                distinctBrains.forEach { bk ->
                                    ModelBrainIcon(kind = bk, size = 15.dp, withCeramicRing = true, ringBorderColor = Color(0xFFF3F5FB))
                                }
                            }
                        }
                        Text(
                            "${snap.seats.size} 位席位 · ${snap.hops.size} 棒接力",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Muted,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                }

                // ---- 3. 中央全屏光学圆桌舞台（支持手指拨转圆环回放） ----
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                ) {
                    val density = LocalDensity.current
                    val wPx = with(density) { maxWidth.toPx() }
                    val hPx = with(density) { maxHeight.toPx() }
                    val arenaMinPx = min(wPx, hPx)
                    val cx = wPx / 2f
                    val cy = hPx / 2f

                    // 精密比例计算：外圈席位名牌向外径向排布，内圆舞台完全通透零遮挡
                    val seatPodDp = 46.dp
                    val seatPodPx = with(density) { seatPodDp.toPx() }
                    val maxSafeSeatR = (arenaMinPx * 0.5f - with(density) { 35.dp.toPx() }).coerceAtLeast(with(density) { 100.dp.toPx() })
                    val seatRadiusPx = (arenaMinPx * 0.402f).coerceIn(with(density) { 108.dp.toPx() }, maxSafeSeatR)
                    val rimRadiusPx = seatRadiusPx - with(density) { 8.dp.toPx() }
                    val lensDiamPx = (rimRadiusPx * 1.16f).coerceIn(with(density) { 154.dp.toPx() }, with(density) { 182.dp.toPx() })
                    val lensDiamDp = with(density) { lensDiamPx.toDp() }

                    val latestHopsSize by rememberUpdatedState(snap.hops.size)
                    val latestHopIndex by rememberUpdatedState(hopIndex)

                    // 光学圆桌 60fps Canvas + 手指拨转圆环手势
                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(issueId, wPx, hPx) {
                                val minRingR = lensDiamPx * 0.44f
                                val maxRingR = seatRadiusPx + with(density) { 48.dp.toPx() }
                                val stepDeg = 24f
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val dx0 = down.position.x - cx
                                    val dy0 = down.position.y - cy
                                    val dist0 = kotlin.math.hypot(dx0.toDouble(), dy0.toDouble()).toFloat()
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
                                        val dDeg = dRad * (180f / PI.toFloat())
                                        accumDeg += dDeg
                                        if (!draggingDial && abs(accumDeg) > 6f) {
                                            draggingDial = true
                                            autoCruise = false
                                            manualFocusSeatKey = null
                                        }
                                        if (draggingDial) {
                                            ch.consume()
                                            while (accumDeg >= stepDeg) {
                                                accumDeg -= stepDeg
                                                val next = (latestHopIndex + 1).coerceAtMost(latestHopsSize - 1)
                                                if (next != hopIndex) {
                                                    hopIndex = next
                                                    view.tickHaptic()
                                                }
                                            }
                                            while (accumDeg <= -stepDeg) {
                                                accumDeg += stepDeg
                                                val next = (latestHopIndex - 1).coerceAtLeast(0)
                                                if (next != hopIndex) {
                                                    hopIndex = next
                                                    view.tickHaptic()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                    ) {
                        val center = Offset(cx, cy)

                        // (a) 柔和纯白陶瓷桌面浮雕光盘
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFFFFFFF), Color(0xFFF3F6FD), Color(0x00F3F6FD)),
                                center = center,
                                radius = rimRadiusPx + 24.dp.toPx()
                            ),
                            radius = rimRadiusPx + 24.dp.toPx(),
                            center = center
                        )

                        // (b) 精密外轨环 + 内光学细环
                        drawCircle(
                            color = Color(0xFFDDE3F2),
                            radius = rimRadiusPx,
                            center = center,
                            style = Stroke(width = 1.1.dp.toPx())
                        )
                        drawCircle(
                            color = Color(0xFFEAEEF8),
                            radius = rimRadiusPx - 14.dp.toPx(),
                            center = center,
                            style = Stroke(width = 0.7.dp.toPx())
                        )

                        // (c) 60 刻度精密光学标尺（靠近当前持棒角度自动点亮冷靛光晕）
                        val activeMod = ((smoothAngleDeg % 360f) + 360f) % 360f
                        for (i in 0 until 60) {
                            val deg = i * 6f
                            val rad = deg * (PI / 180.0)
                            var angDist = abs(((deg - activeMod + 540f) % 360f) - 180f)
                            val glow = (1f - (angDist / 38f)).coerceIn(0f, 1f)
                            val major = i % 5 == 0
                            val tickLen = if (major) 6.dp.toPx() else 3.2.dp.toPx()
                            val rOuter = rimRadiusPx - 2.dp.toPx()
                            val rInner = rOuter - tickLen
                            val c = if (glow > 0.05f) {
                                OpticalCobalt.copy(alpha = 0.25f + glow * 0.72f)
                            } else {
                                if (major) Color(0xFFC5CFE4) else Color(0xFFDEE4F2)
                            }
                            drawLine(
                                color = c,
                                start = Offset(cx + (cos(rad) * rInner).toFloat(), cy + (sin(rad) * rInner).toFloat()),
                                end = Offset(cx + (cos(rad) * rOuter).toFloat(), cy + (sin(rad) * rOuter).toFloat()),
                                strokeWidth = (if (major) 1.3.dp else 0.9.dp).toPx(),
                                cap = StrokeCap.Round
                            )
                        }

                        // (d) 体积聚光锥（Spotlight Cone：从持棒席位向桌心平滑投射柔和冷靛光扇）
                        val coneHalfDeg = 22f
                        val startRad = (smoothAngleDeg - coneHalfDeg) * (PI / 180.0)
                        val endRad = (smoothAngleDeg + coneHalfDeg) * (PI / 180.0)
                        val coneOuterR = seatRadiusPx - 6.dp.toPx()
                        val coneInnerR = lensDiamPx * 0.48f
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
                                    OpticalCobalt.copy(alpha = 0.22f),
                                    OpticalCobaltGlow.copy(alpha = 0.08f),
                                    Color.Transparent
                                ),
                                center = activeRimPt,
                                radius = coneOuterR - coneInnerR + 36.dp.toPx()
                            )
                        )

                        // (e) 圆周沿轨接力棒流光尾迹 + 光学亮珠（绝不画跨桌交叉乱线）
                        val arcTopLeft = Offset(cx - rimRadiusPx, cy - rimRadiusPx)
                        val arcSize = Size(rimRadiusPx * 2f, rimRadiusPx * 2f)
                        drawArc(
                            color = OpticalCobalt.copy(alpha = 0.16f),
                            startAngle = smoothAngleDeg - 38f,
                            sweepAngle = 38f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = OpticalCobalt.copy(alpha = 0.55f),
                            startAngle = smoothAngleDeg - 16f,
                            sweepAngle = 16f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                        val batonCenter = Offset(
                            cx + (cos(activeRad) * rimRadiusPx).toFloat(),
                            cy + (sin(activeRad) * rimRadiusPx).toFloat()
                        )
                        drawCircle(OpticalCobalt.copy(alpha = 0.24f), radius = 8.dp.toPx(), center = batonCenter)
                        drawCircle(OpticalCobalt, radius = 4.2.dp.toPx(), center = batonCenter)
                        drawCircle(Color.White, radius = 2.0.dp.toPx(), center = batonCenter)

                        // (f) 活跃/发言席位的柔和声波涟漪
                        val speakerPt = Offset(
                            cx + (cos(activeRad) * seatRadiusPx).toFloat(),
                            cy + (sin(activeRad) * seatRadiusPx).toFloat()
                        )
                        val rippleR = seatPodPx * 0.54f + wavePhase * 18.dp.toPx()
                        drawCircle(
                            color = OpticalCobalt.copy(alpha = (1f - wavePhase) * 0.34f),
                            radius = rippleR,
                            center = speakerPt,
                            style = Stroke(width = 1.4.dp.toPx())
                        )

                        // (g) 隔空传话光束（点击底部「传话」时，一道高能冷靛光弧从 12 点位沿圆轨直达目标 AI）
                        if (beamActive) {
                            val p = beamProgress.value.coerceIn(0f, 1f)
                            var span = ((beamToDeg - beamFromDeg + 540f) % 360f) - 180f
                            if (abs(span) < 1f) span = 180f
                            val curDeg = beamFromDeg + span * p
                            val tailSpan = span * min(p, 0.32f)
                            drawArc(
                                color = OpticalCobalt.copy(alpha = (1f - p * 0.35f) * 0.85f),
                                startAngle = curDeg - tailSpan,
                                sweepAngle = tailSpan,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round)
                            )
                            val bRad = curDeg * (PI / 180.0)
                            val bPt = Offset(cx + (cos(bRad) * rimRadiusPx).toFloat(), cy + (sin(bRad) * rimRadiusPx).toFloat())
                            drawCircle(OpticalCobalt.copy(alpha = 0.35f), radius = 11.dp.toPx(), center = bPt)
                            drawCircle(Color.White, radius = 4.dp.toPx(), center = bPt)
                        }

                        // (h) 桌心全息镜外沿柔和运行旋转微光弧
                        if (anyLive || currentHop.isLive) {
                            val lensR = lensDiamPx * 0.5f + 4.dp.toPx()
                            rotate(degrees = spinAngle, pivot = center) {
                                drawArc(
                                    brush = Brush.sweepGradient(
                                        0.0f to Color.Transparent,
                                        0.55f to Color.Transparent,
                                        0.86f to OpticalCobalt.copy(alpha = 0.65f),
                                        1.0f to Color.Transparent,
                                        center = center
                                    ),
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = Offset(cx - lensR, cy - lensR),
                                    size = Size(lensR * 2f, lensR * 2f),
                                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                        }
                    }

                    // ---- 桌心全息结论镜（Center Optical Lens） ----
                    CenterOpticalLens(
                        diameter = lensDiamDp,
                        hop = currentHop,
                        seat = activeSeat,
                        isManualSeatPreview = manualFocusSeatKey != null,
                        onDive = {
                            view.tickHaptic()
                            autoCruise = false
                            onDismiss()
                            onDiveToEntry(currentHop.entryId)
                        },
                        modifier = Modifier.align(Alignment.Center)
                    )

                    // ---- 围坐拟人席位（真实头像 + 模型大脑角标 + 径向外置名牌） ----
                    val seatBoxWidthPx = with(density) { 86.dp.toPx() }
                    val podHalfPx = with(density) { (seatPodDp + 6.dp).toPx() / 2f }
                    val labelAboveExtraPx = with(density) { 21.dp.toPx() }

                    snap.seats.forEach { seat ->
                        val rad = seat.angleDeg * (PI / 180.0)
                        val sx = cx + (cos(rad) * seatRadiusPx).toFloat()
                        val sy = cy + (sin(rad) * seatRadiusPx).toFloat()
                        val isActive = seat.key == activeSeatKey
                        val isBeamTarget = beamActive && seat.key == beamTargetKey
                        // 上半圈席位（10/12/2 点位）名牌外置在头像上方，彻底让出桌心光学舞台
                        val labelAbove = sin(rad) < -0.22
                        val podCenterY = if (labelAbove) labelAboveExtraPx + podHalfPx else podHalfPx

                        RoundtableSeatNode(
                            seat = seat,
                            podSize = seatPodDp,
                            labelAbove = labelAbove,
                            isActive = isActive,
                            isPinged = isBeamTarget,
                            spinAngle = spinAngle,
                            breathe = breathe,
                            onClick = {
                                view.tickHaptic()
                                autoCruise = false
                                val latestIdx = snap.hops.indexOfLast { it.speakerKey == seat.key }
                                if (latestIdx >= 0) {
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
                                .width(86.dp)
                                .offset {
                                    IntOffset(
                                        x = (sx - seatBoxWidthPx / 2f).roundToInt(),
                                        y = (sy - podCenterY).roundToInt()
                                    )
                                }
                        )
                    }
                }

                // ---- 4. 底部精密刻度导航条 + 隔空传话台 ----
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (snap.hops.size > 1) {
                        RoundtableStepDialBar(
                            total = snap.hops.size,
                            current = hopIndex,
                            onSelect = { idx ->
                                view.tickHaptic()
                                autoCruise = false
                                manualFocusSeatKey = null
                                hopIndex = idx
                            }
                        )
                    }

                    DirectWhisperBar(
                        target = whisperTarget,
                        canCycle = whisperCandidates.size > 1,
                        sendingBeam = beamActive,
                        onCycleTarget = {
                            if (whisperCandidates.size > 1) {
                                view.tickHaptic()
                                val curIdx = whisperCandidates.indexOfFirst { it.key == whisperTarget?.key }.coerceAtLeast(0)
                                val next = whisperCandidates[(curIdx + 1) % whisperCandidates.size]
                                whisperSeatKey = next.key
                                val nextHopIdx = snap.hops.indexOfLast { it.speakerKey == next.key }
                                if (nextHopIdx >= 0) {
                                    manualFocusSeatKey = null
                                    hopIndex = nextHopIdx
                                } else {
                                    manualFocusSeatKey = next.key
                                }
                            }
                        },
                        onTriggerWhisper = {
                            if (beamActive) return@DirectWhisperBar
                            view.tickHaptic()
                            autoCruise = false
                            val target = whisperTarget
                            if (target == null) {
                                onDismiss()
                                return@DirectWhisperBar
                            }
                            val originSeat = snap.seats.firstOrNull { it.isMe || it.isHuman } ?: snap.seats.firstOrNull()
                            beamFromDeg = originSeat?.angleDeg ?: -90f
                            beamToDeg = target.angleDeg
                            beamTargetKey = target.key
                            beamActive = true
                            scope.launch {
                                beamProgress.snapTo(0f)
                                beamProgress.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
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
// 顶部：源头任务 & 阶段任务线带
// ============================================================

@Composable
private fun MissionLineRibbon(
    nodes: List<MissionRibbonNode>,
    spinAngle: Float,
    onPickNode: (MissionRibbonNode) -> Unit,
) {
    if (nodes.isEmpty()) return
    val scroll = rememberScrollState()
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        nodes.forEachIndexed { idx, node ->
            if (idx > 0) {
                Text(
                    "›",
                    fontSize = 13.sp,
                    color = Brand.Lavender,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
            val bg = when {
                node.isCurrent -> Brand.Navy
                node.isOrigin -> Color(0xFFEEF2FC)
                else -> Color.White
            }
            val borderCol = when {
                node.isCurrent -> Brand.Navy
                node.isRunning -> OpticalCobalt.copy(alpha = 0.45f)
                node.isOrigin -> Color(0xFFD0DAF6)
                else -> Color(0xFFE2E6F1)
            }
            val fg = if (node.isCurrent) Color.White else Brand.InkSoft
            Row(
                Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .border(0.8.dp, borderCol, RoundedCornerShape(14.dp))
                    .clickable(enabled = !node.isCurrent) { onPickNode(node) }
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when {
                    node.isOrigin -> {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (node.isCurrent) Color(0x2EFFFFFF) else OpticalCobalt.copy(alpha = 0.12f))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                "源头",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (node.isCurrent) Color.White else OpticalCobalt,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    }
                    node.isRunning -> {
                        Canvas(Modifier.size(10.dp)) {
                            rotate(spinAngle) {
                                drawArc(
                                    color = if (node.isCurrent) Color.White else OpticalCobalt,
                                    startAngle = 0f,
                                    sweepAngle = 240f,
                                    useCenter = false,
                                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                        }
                    }
                    node.stage != null -> {
                        Text(
                            "S${node.stage}",
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = if (node.isCurrent) Brand.Lavender else Brand.Muted,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                    node.status == "done" -> {
                        Text(
                            "✓",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (node.isCurrent) Color.White else Brand.Navy,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                }
                val label = node.identifier.ifEmpty { rtFoldName(node.title, 7) }
                Text(
                    label,
                    fontSize = 11.sp,
                    fontWeight = if (node.isCurrent || node.isOrigin) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (nodes.size <= 3 && node.identifier.isNotEmpty() && node.title.isNotEmpty()) {
                    Text(
                        rtFoldName(node.title, 9),
                        fontSize = 10.5.sp,
                        color = if (node.isCurrent) Color(0xCCFFFFFF) else Brand.Muted,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }
        }
    }
}

// ============================================================
// 围坐拟人席位：真实头像 + 模型大脑角标 + 运行呼吸环 + 名牌
// ============================================================

@Composable
private fun RoundtableSeatNode(
    seat: RoundtableSeat,
    podSize: Dp,
    labelAbove: Boolean,
    isActive: Boolean,
    isPinged: Boolean,
    spinAngle: Float,
    breathe: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = when {
            isPinged -> 1.18f
            isActive -> 1.10f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 420f),
        label = "seat_scale"
    )
    val workingScale = if (seat.isWorking && !isPinged) breathe else 1f

    val nameTag: @Composable () -> Unit = {
        Box(
            Modifier
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (isActive) Brand.Navy else Color(0xF5FFFFFF))
                .border(
                    width = 0.6.dp,
                    color = if (isActive) Brand.Navy else Color(0xFFE1E5F0),
                    shape = RoundedCornerShape(9.dp)
                )
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                rtFoldName(seat.name, 6),
                fontSize = 10.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isActive) Color.White else Brand.InkSoft,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }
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
            nameTag()
            Spacer(Modifier.height(3.dp))
        }
        Box(
            Modifier.size(podSize + 6.dp),
            contentAlignment = Alignment.Center
        ) {
            // 运行中旋转冷靛微光环
            if (seat.isWorking) {
                Canvas(Modifier.fillMaxSize()) {
                    val strokeW = 2.2.dp.toPx()
                    rotate(spinAngle) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.30f to Brand.Lavender.copy(alpha = 0.55f),
                                0.85f to OpticalCobalt,
                                1.0f to Color.Transparent
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                }
            }

            // 陶瓷头像座
            Box(
                Modifier
                    .size(podSize)
                    .shadow(
                        elevation = if (isActive) 8.dp else 3.dp,
                        shape = CircleShape,
                        ambientColor = if (isActive) OpticalCobalt.copy(alpha = 0.30f) else Color(0x181B2550),
                        spotColor = if (isActive) OpticalCobalt.copy(alpha = 0.35f) else Color(0x201B2550)
                    )
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(
                        width = if (isActive) 2.dp else 1.2.dp,
                        color = if (isActive) OpticalCobalt else Color(0xFFE3E7F2),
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

            // 右下角：AI 席位挂专属「模型大脑 Icon」角标；人类指挥席挂极简「我/源」角标
            if (!seat.isHuman) {
                ModelBrainIcon(
                    kind = seat.brainKind,
                    size = 19.dp,
                    withCeramicRing = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            } else if (seat.isMe || seat.isCreator) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(Brand.Navy),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (seat.isCreator) "源" else "我",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }

            // 右上角：运行脉动微点或完成微勾（绝不用绿）
            if (seat.isWorking) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(1.8.dp)
                        .clip(CircleShape)
                        .background(OpticalCobalt)
                )
            } else if (seat.isDone) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(Brand.Navy),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "✓",
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }
        }

        if (!labelAbove) {
            Spacer(Modifier.height(3.dp))
            nameTag()
        }
    }
}

// ============================================================
// 桌心全息结论镜（Center Optical Lens）
// ============================================================

@Composable
private fun CenterOpticalLens(
    diameter: Dp,
    hop: RoundtableHop,
    seat: RoundtableSeat?,
    isManualSeatPreview: Boolean,
    onDive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(diameter)
            .shadow(
                elevation = 14.dp,
                shape = CircleShape,
                ambientColor = Color(0x1C1B2550),
                spotColor = Color(0x243B5BFF)
            )
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFFAFBFD))
                )
            )
            .border(1.1.dp, Color(0xFFDCE3F6), CircleShape)
            .clickable(onClick = onDive)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = Triple(hop.id, seat?.key, isManualSeatPreview),
            transitionSpec = {
                fadeIn(tween(170)) togetherWith fadeOut(tween(110))
            },
            label = "lens_content"
        ) { (_, _, manualPreview) ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                // 顶标：紧凑棒次 + 时间（完全落在圆形内切安全区）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        if (manualPreview && seat != null) {
                            if (seat.isHuman) "主指挥席" else "待命席位"
                        } else hop.kicker,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = if (hop.isLive) OpticalCobalt else Brand.Muted,
                        maxLines = 1,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                    if (!manualPreview && hop.timeText.isNotEmpty()) {
                        Text(
                            "· ${hop.timeText}",
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Brand.Subtle,
                            maxLines = 1,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                }

                Spacer(Modifier.height(3.dp))

                // 发言者名称
                Text(
                    if (manualPreview && seat != null) rtFoldName(seat.name, 9) else rtFoldName(hop.speakerName, 9),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )

                if (seat != null && !seat.isHuman && seat.brainLabel.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(Color(0xFFF3F5FB))
                            .border(0.6.dp, Color(0xFFE0E5F4), CircleShape)
                            .padding(start = 3.dp, end = 6.dp, top = 1.5.dp, bottom = 1.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ModelBrainIcon(kind = seat.brainKind, size = 12.5.dp)
                        Text(
                            seat.brainLabel,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.InkSoft,
                            maxLines = 1,
                            softWrap = false,
                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                } else if (!manualPreview && hop.actionTitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.5.dp))
                    Text(
                        hop.actionTitle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = OpticalCobalt,
                        maxLines = 1,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }

                Spacer(Modifier.height(5.dp))

                // 核心结论 2 行摘要，保证上下永远完整不裁切
                val bodyText = if (manualPreview && seat != null) {
                    if (seat.isWorking) "正在执行任务，可下方传话"
                    else if (seat.isHuman) "任务发起与决策主位"
                    else "待命中，可在下方 @TA 传话"
                } else {
                    hop.summary
                }
                Text(
                    bodyText,
                    fontSize = 11.sp,
                    lineHeight = 14.5.sp,
                    color = Brand.InkSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = diameter - 32.dp)
                )

                Spacer(Modifier.height(6.dp))

                // 潜入现场轻按钮（固定完整呈现）
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(OpticalCobaltSoft)
                        .padding(horizontal = 9.dp, vertical = 3.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        if (!manualPreview && hop.entryId != null) "潜入现场 →" else "查看实时 →",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OpticalCobalt,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }
        }
    }
}

// ============================================================
// 底部精密步进刻度条（Step Dial Bar）
// ============================================================

@Composable
private fun RoundtableStepDialBar(
    total: Int,
    current: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            String.format("%02d/%02d", current + 1, total),
            fontSize = 10.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = Brand.Navy,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
        // 可点选光学步进刻度条
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val maxDots = min(total, 16)
            for (slot in 0 until maxDots) {
                val mappedIdx = if (total <= maxDots) slot else ((slot.toFloat() / (maxDots - 1)) * (total - 1)).roundToInt()
                val isCurrent = if (total <= maxDots) slot == current else {
                    val curSlot = ((current.toFloat() / (total - 1).coerceAtLeast(1)) * (maxDots - 1)).roundToInt()
                    slot == curSlot
                }
                val isPast = mappedIdx < current
                Box(
                    Modifier
                        .height(18.dp)
                        .width(if (isCurrent) 20.dp else 8.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(mappedIdx) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(if (isCurrent) 5.dp else 4.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isCurrent -> OpticalCobalt
                                    isPast -> Brand.Navy.copy(alpha = 0.40f)
                                    else -> Color(0xFFD9DFEE)
                                }
                            )
                    )
                }
            }
        }
        Text(
            "拨转圆环",
            fontSize = 10.sp,
            color = Brand.Subtle,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
    }
}

// ============================================================
// 底部隔空传话台（Direct Whisper Console）
// ============================================================

@Composable
private fun DirectWhisperBar(
    target: RoundtableSeat?,
    canCycle: Boolean,
    sendingBeam: Boolean,
    onCycleTarget: () -> Unit,
    onTriggerWhisper: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .shadow(6.dp, RoundedCornerShape(25.dp), ambientColor = Color(0x161B2550), spotColor = Color(0x1E1B2550))
            .clip(RoundedCornerShape(25.dp))
            .background(Color.White)
            .border(0.9.dp, Color(0xFFDDE3F2), RoundedCornerShape(25.dp))
            .padding(start = 7.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (target != null) {
            // 左侧可切换的目标 AI + 大脑图标胶囊
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Color(0xFFF3F5FB))
                    .border(0.7.dp, Color(0xFFE0E5F4), CircleShape)
                    .clickable(enabled = canCycle) { onCycleTarget() }
                    .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box {
                    Avatar(target.name, target.avatarUrl, size = 24.dp)
                    ModelBrainIcon(
                        kind = target.brainKind,
                        size = 13.dp,
                        withCeramicRing = true,
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
                Text(
                    "@${rtFoldName(target.name, 6)}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Navy,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
                if (canCycle) {
                    Text(
                        "▾",
                        fontSize = 10.sp,
                        color = Brand.Subtle,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }
            Spacer(Modifier.width(9.dp))
            Text(
                if (target.brainLabel.isNotEmpty()) "传话给 ${target.brainLabel}…" else "隔空传话，直接唤醒…",
                fontSize = 12.sp,
                color = Brand.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTriggerWhisper
                    )
            )
        } else {
            Spacer(Modifier.width(10.dp))
            Text(
                "返回任务输入栏发言…",
                fontSize = 12.5.sp,
                color = Brand.Muted,
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTriggerWhisper
                    )
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(if (sendingBeam) OpticalCobalt else Brand.Navy)
                .clickable(enabled = !sendingBeam, onClick = onTriggerWhisper)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (target != null) "传话" else "发言",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }
    }
}
