package com.mtk.keyu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 聊天长回复「极简纸张折缝」精读体系（配合工作区「结论前置 + 待决策」输出规范，兼容任意普通 Markdown）：
 * - 命中规范（开篇结论 + `---` 分隔线 / 首节为「结论」）：顶部结论原样完整直出，绝不机械截断；下方详情收进极简纸张折缝抽屉；
 * - 未命中规范的长文（历史消息 / 野生长文）：绝不强行切碎拼假摘要，改为前约 240dp 原文自然渐隐 + 纸张折缝展开全文与切节；
 * - 待决策区：三层高包容零编造识别引擎（` ```decision ` 规范块 → 宽容显式待决策小节/加粗标题/子标题/多行选项 → 文末强信号结构化选择题），绝不凭空编造选项，绝不把普通问句或优缺点对比误判为待决策；
 * - 内联媒体、HTML/Mermaid 原型始终原样直出，不藏进抽屉。
 */

internal data class DigestOption(
    val key: String,
    val label: String,
    val recommended: Boolean,
    val replyText: String,
    val detail: String = "",
)

internal data class DigestDecision(
    val id: String,
    val question: String,
    val options: List<DigestOption>,
)

internal data class DigestSection(
    val id: String,
    val title: String,
    val blocks: List<MdBlock>,
)

internal enum class DigestLayout { PYRAMID, FREEFORM_FADE }

internal data class ReplyDigest(
    val layout: DigestLayout,
    val leadInlineBlocks: List<MdBlock>,
    val previewBlocks: List<MdBlock>,
    val hasDetail: Boolean,
    val creasePrimaryLabel: String,
    val creaseMetaLabel: String,
    val sections: List<DigestSection>,
    val decisions: List<DigestDecision>,
    val inlinePassThrough: List<MdBlock>,
    val totalChars: Int,
)

private object DigestCache {
    private val map = object : LinkedHashMap<String, ReplyDigest?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReplyDigest?>?): Boolean = size > 80
    }
    @Synchronized fun getOrPut(raw: String, compute: () -> ReplyDigest?): ReplyDigest? {
        if (map.containsKey(raw)) return map[raw]
        return compute().also { map[raw] = it }
    }
}

private val CONCLUSION_HEADING_RE = Regex("^(?:核心)?(?:结论|总结|概览|结果|要点|摘要|TL;?DR)$", RegexOption.IGNORE_CASE)

// 显式排除非决策的分析/总结型标题，避免误吞对比说明节
private val NON_DECISION_HEADING_RE = Regex(
    "(?:方案对比|优缺点|对比分析|利弊|风险(?:分析|评估|提示|点)|背景|背景说明|核心结论|结论|总结|概览|实施步骤|执行步骤|排查过程|验证结果|测试结果|改动清单|变更清单|主要改动|修改内容|涉及文件|注意事项|参考资料|待办事项|原因分析|根因)",
    RegexOption.IGNORE_CASE
)

// 宽容匹配显式待决策小节标题（覆盖中英文及常见模型变体，配合 NON_DECISION_HEADING_RE 排除非决策分析节）
private val DECISION_HEADING_RE = Regex(
    "^(?:(?:关键|下一步|后续|本次|核心|主要|当前)?(?:待决策|待拍板|待你拍板|需要你拍板|需你拍板|请你拍板|请拍板|需要拍板|待你决定|需要你决定|需你决定|请你决定|请决定|需要你决策|需你决策|请你决策|需要决策|待你确认|需要你确认|需你确认|请你确认|请确认|待确认|待定|待选择|请你选择|需要你选择|决策)(?:事项|项|点|清单|选项|问题)?|下一步(?:怎么走|怎么推进|方向|选择|确认|拍板)|pending\\s+decisions?|open\\s+decisions?|decisions?(?:\\s+needed|\\s+required)?|need\\s+your\\s+decision|action\\s+required|next\\s+step\\s+decision)$",
    RegexOption.IGNORE_CASE
)

private val LEADING_SYMBOL_RE = Regex("^[\\p{So}\\p{Sk}\\s•·📌🧭⚡❓👉🔹🔸✅☑☐🎯🔧🛠📋📝💡🚀✨⭐★]+")
private val TRAILING_COUNT_PAREN_RE = Regex("\\s*[（(]\\s*(?:共\\s*)?\\d+\\s*(?:项|个|条|题|步)?\\s*[)）]\\s*$")
private val BOLD_HEADING_LINE_RE = Regex("^\\*\\*([^*\\n]{2,36})\\*\\*[：:。]?$")
private val NUMBERED_PREFIX_RE = Regex("^([一二三四五六七八九十]+、|\\d+[.、)）]\\s*)")
private val MD_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]+\\)")
private val MD_IMG_RE = Regex("!\\[[^\\]]*]\\([^)]+\\)")
private val PROGRESS_LINE_RE = Regex("^(?:收到[，,。]?\\s*)?(?:开始|正在|先看|先核对|先查|稍候|准备开始)|正在(?:运行|执行|检查|构建|编译|查询|拉取|打包|处理|验证|安装|测试|校准)")
private val EN_PROGRESS_LINE_RE = Regex(
    "^(?:I'm |I am |Let me |Now (?:I'll |let me |running|checking|installing|building|testing|capturing|calibrating|applying|verifying|inspecting)|Next,? (?:I'll |let me )|(?:Running|Checking|Building|Rebuilding|Installing|Calibrating|Capturing|Captured|Testing|Reading|Searching|Inspecting|Waiting|Applying|Fixing|Verifying|Compiling|Deploying|Fetching|Downloading|Uploading|Launching|Opening|Tapping|Scrolling|Starting|Restarting|Switching|Cleaning|Pulling|Pushing)\\b|The\\s+.*?(?:built cleanly|installed cleanly|compiled cleanly|succeeded).*?(?:Installing|Checking|Running|Testing|Capturing|Verifying|Calibrating|now\\b))",
    RegexOption.IGNORE_CASE
)
private val TRAILING_PATH_PAREN_RE = Regex("\\s*[（(][^）)]*[/.\\\\][^）)]*[）)]\\s*$")
private val REC_TAG_RE = Regex(
    "\\s*[（(【\\[]\\s*(?:强烈|默认|优先)?(?:推荐|建议|首选)(?:方案|项|选项)?\\s*[）)】\\]]\\s*|\\s*[（(【\\[]\\s*recommended\\s*[）)】\\]]\\s*",
    RegexOption.IGNORE_CASE
)
private val REC_SPACE_SUFFIX_RE = Regex("(?:\\s*[—–-]\\s*|\\s+)(?:推荐|首选|recommended)\\s*$|\\s*[⭐★✅]\\s*推荐\\s*$", RegexOption.IGNORE_CASE)
private val REC_PREFIX_RE = Regex("^(?:[⭐★✅]\\s*)?推荐[：:]\\s*")
private val TRAILING_PAREN_RE = Regex("\\s*[（(]([^（）()]{2,})[）)]\\s*$")
private val REC_INNER_ONLY_RE = Regex(
    "^(?:[⭐★✦✅]\\s*)?(?:(?:强烈|默认|优先)?(?:推荐|建议|首选)(?:方案|项|选项)?|recommended)$",
    RegexOption.IGNORE_CASE
)
private val REC_INNER_PREFIX_RE = Regex(
    "^(?:[⭐★✦✅]\\s*)?(?:(?:强烈|默认|优先)?(?:推荐|建议|首选)(?:方案|项|选项)?|recommended)\\s*(?:[：:，,·—–-]\\s*|\\s+)(.+)$",
    RegexOption.IGNORE_CASE
)

// 识别普通段落内软换行写出的显式选项行（支持 - / * / • / A. / 1、 / ① / 方案 A（推荐）：/ 选项 1：/ [ ] 等常见模型写法）
private val INLINE_OPTION_LINE_RE = Regex(
    "^(?:[-*+•·▪▫]\\s+|\\[[ xX]]\\s+|(?:[A-Fa-f]|[1-6]|[一二三四五六])(?:\\s*[（(【\\[][^）)】\\]]{1,8}[）)】\\]])?[\\.、)）:：]\\s+|[（(](?:[A-Fa-f]|[1-6])[)）]\\s*|[①②③④⑤⑥]\\s*|(?:\\*\\*)?(?:方案|选项|路线|路径|策略|做法|方式|Option)\\s*(?:[A-Fa-f]|[1-6]|[一二三四五六])?(?:\\s*[（(【\\[][^）)】\\]]{1,8}[）)】\\]])?(?:\\*\\*)?\\s*[：:·—-])(.+)$",
    RegexOption.IGNORE_CASE
)
private val EXPLICIT_CHOICE_PREFIX_RE = Regex(
    "^(?:(?:方案|选项|路线|路径|策略|做法|方式|Option)\\s*(?:[A-Fa-f]|[1-6]|[一二三四五六])?(?:\\s*[（(【\\[][^）)】\\]]{1,8}[）)】\\]])?\\s*[：:·—\\s]|(?:[A-Fa-f]|[①②③④⑤⑥])(?:\\s*[（(【\\[][^）)】\\]]{1,8}[）)】\\]])?[\\.、)）:：·]\\s+)",
    RegexOption.IGNORE_CASE
)
private val PROS_CONS_OPT_RE = Regex("^(?:优点|缺点|优势|劣势|风险|原因|根因|结论|结果|状态|文件|路径|耗时|位置|影响|说明|备注)[：:]")
private val CHOICE_PROMPT_STRONG_RE = Regex(
    "(?:(?:你|您)(?:希望|想|更倾向|倾向|看|觉得|选|决定|打算)|请(?:你|您)?(?:拍板|确认|选择|决定|告诉)|(?:接下来|下一步|下面).*(?:怎么|如何|走哪|选哪|按哪|优先)|选哪|哪一种|哪种方式|哪条路|走哪条|还是.*[？?]|要不要.*还是|先.*还是|which\\s+option|how\\s+would\\s+you\\s+like|please\\s+(?:confirm|choose|decide))",
    RegexOption.IGNORE_CASE
)
private val CHOICE_CONTEXT_RE = Regex(
    "(?:[？?]|选择|拍板|确认|决定|决策|方案|方向|推进|处理|下一步|怎么|如何|哪|option|choose|prefer|decide|next)",
    RegexOption.IGNORE_CASE
)
private val RECOMMEND_NOTE_RE = Regex(
    "(?:建议|推荐|倾向|优先|首选).{0,16}(?:方案|选项|路线|方式|第)?\\s*([A-Fa-f1-6一二三四五六])",
    RegexOption.IGNORE_CASE
)

private fun isLeadingProgressLine(rawLine: String): Boolean {
    val s = stripMd(rawLine).trim()
    if (s.isEmpty() || s.length > 240) return false
    return PROGRESS_LINE_RE.containsMatchIn(s) || EN_PROGRESS_LINE_RE.containsMatchIn(s)
}

/** 逐行剥离开头连续的中英文工具过程播报（兼容单换行拼接在同一 Paragraph 内的多轮播报）。 */
private fun stripLeadingProgressBlocks(blocks: List<MdBlock>): List<MdBlock> {
    var i = 0
    while (i < blocks.size) {
        val b = blocks[i]
        if (b !is MdBlock.Paragraph) break
        val lines = b.text.lines()
        var li = 0
        while (li < lines.size && (lines[li].isBlank() || isLeadingProgressLine(lines[li]))) {
            li++
        }
        if (li == 0) break
        if (li < lines.size) {
            val rest = lines.subList(li, lines.size).joinToString("\n").trim()
            if (rest.isNotEmpty()) {
                return listOf(MdBlock.Paragraph(rest)) + blocks.subList(i + 1, blocks.size)
            }
        }
        i++
    }
    return if (i in 1 until blocks.size) blocks.subList(i, blocks.size) else blocks
}

/**
 * 宽容识别待决策标题（支持 Heading / 加粗行 / 带 emoji / 带数量括号 / 带 `：问题` 副标题），
 * 返回 `是否命中 to 内联问题副标题`。
 */
private fun matchDecisionHeader(raw: String): Pair<Boolean, String> {
    var cleaned = stripMd(raw)
        .trimStart('#', ' ')
        .replace(LEADING_SYMBOL_RE, "")
        .replace(NUMBERED_PREFIX_RE, "")
        .trim()
    if (cleaned.isEmpty() || cleaned.length > 56) return false to ""
    var head = cleaned
    var subtitle = ""
    val sepIdx = cleaned.indexOfAny(charArrayOf('：', ':', '—'))
    if (sepIdx in 2..18) {
        val left = cleaned.substring(0, sepIdx).trim()
        val right = cleaned.substring(sepIdx + 1).trim()
        val leftClean = left.replace(TRAILING_COUNT_PAREN_RE, "").trim()
        if (DECISION_HEADING_RE.matches(leftClean) && !NON_DECISION_HEADING_RE.containsMatchIn(leftClean)) {
            return true to right
        }
    }
    head = head.replace(TRAILING_COUNT_PAREN_RE, "").trim().trimEnd('：', ':', '？', '?', '。')
    if (head.isEmpty() || NON_DECISION_HEADING_RE.containsMatchIn(head)) return false to ""
    return DECISION_HEADING_RE.matches(head) to subtitle
}

/** 判断一个普通段落首行是否是独立的待决策标题（如 `**待决策**` 或 `**待决策**\n问题？`）。 */
private fun matchParagraphDecisionHeader(rawParagraph: String): Triple<Boolean, String, List<String>> {
    val lines = rawParagraph.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return Triple(false, "", emptyList())
    val first = lines.first()
    val plainFirst = stripMd(first)
    if (plainFirst.length > 56) return Triple(false, "", emptyList())
    val looksLikeHeaderLine = first.startsWith("**") || first.startsWith("__") || first.startsWith("#") ||
        first.endsWith("：") || first.endsWith(":") ||
        plainFirst.length <= 16
    if (!looksLikeHeaderLine) return Triple(false, "", emptyList())
    val (matched, sub) = matchDecisionHeader(first)
    return if (matched) Triple(true, sub, lines.drop(1)) else Triple(false, "", emptyList())
}

private fun isInlinePassThrough(b: MdBlock): Boolean = when (b) {
    is MdBlock.Code -> b.closed && (b.lang == "html" || b.lang == "mermaid") && b.text.isNotBlank()
    is MdBlock.RawHtml -> true
    is MdBlock.Gallery, is MdBlock.Video, is MdBlock.Audio, is MdBlock.ApkLink, is MdBlock.PgyerLink, is MdBlock.SmartLink, is MdBlock.FileCard -> true
    else -> false
}

private fun isDecisionFence(b: MdBlock): Boolean =
    b is MdBlock.Code && b.closed && b.lang.equals("decision", true) && b.text.isNotBlank()

private fun stripMd(src: String): String = src
    .replace(MD_IMG_RE, "")
    .replace(MD_LINK_RE, "$1")
    .replace(Regex("`([^`]+)`"), "$1")
    .replace(Regex("\\*\\*\\*(.+?)\\*\\*\\*"), "$1")
    .replace(Regex("\\*\\*(.+?)\\*\\*|__(.+?)__"), "$1$2")
    .replace(Regex("~~(.+?)~~"), "$1")
    .replace(Regex("<[^>]+>"), "")
    .replace(Regex("\\s+"), " ")
    .trim()

private fun blockTextLen(b: MdBlock): Int = when (b) {
    is MdBlock.Paragraph -> stripMd(b.text).length
    is MdBlock.ListItem -> stripMd(b.text).length
    is MdBlock.Heading -> stripMd(b.text).length
    is MdBlock.Quote -> b.lines.sumOf { stripMd(it).length }
    is MdBlock.Code -> if (isInlinePassThrough(b) || isDecisionFence(b)) 0 else b.text.length.coerceAtMost(320)
    is MdBlock.Table -> (b.headers.sumOf { it.length } + b.rows.sumOf { r -> r.sumOf { it.length } }).coerceAtMost(320)
    else -> 0
}

/** 仅较大表格（≥7行）或较长代码块（≥24行）才按重块降低折叠字数门槛，3~5 行紧凑对比表不轻易折叠。 */
private fun isSubstantialHeavyBlock(b: MdBlock): Boolean = when (b) {
    is MdBlock.Table -> b.rows.size >= 7
    is MdBlock.Code -> !isInlinePassThrough(b) && !isDecisionFence(b) && b.text.lines().size >= 24
    else -> false
}

private fun cleanHeadingKey(rawTitle: String): String =
    stripMd(rawTitle)
        .replace(NUMBERED_PREFIX_RE, "")
        .trim()
        .trimEnd('：', ':', '？', '?')

private fun cleanSectionTitle(rawTitle: String): String {
    var t = rawTitle.replace(NUMBERED_PREFIX_RE, "").trim().ifEmpty { rawTitle.trim() }
    val strippedPath = t.replace(TRAILING_PATH_PAREN_RE, "").trim()
    if (strippedPath.length >= 4) t = strippedPath
    return if (t.length > 22) t.take(21) + "…" else t
}

private fun shortTitleFromBlocks(blocks: List<MdBlock>, fallbackIdx: Int): String {
    val first = blocks.firstOrNull()
    if (first is MdBlock.Code) {
        val lang = (first.title ?: first.lang).trim().ifEmpty { "片段" }
        return "代码 · $lang"
    }
    if (first is MdBlock.Table) {
        val h = first.headers.map { stripMd(it) }.filter { it.isNotEmpty() }.take(2).joinToString(" / ")
        return if (h.isNotEmpty()) "表格 · $h" else "对比表格"
    }
    val rawText = when (first) {
        is MdBlock.Paragraph -> first.text
        is MdBlock.ListItem -> first.text
        is MdBlock.Quote -> first.lines.firstOrNull().orEmpty()
        else -> ""
    }
    val boldLead = Regex("^\\*\\*([^*\\n]{2,28})\\*\\*").find(rawText.trim())?.groupValues?.get(1)?.trim()
    if (!boldLead.isNullOrEmpty()) return boldLead.trimEnd('：', ':')
    val plain = stripMd(rawText)
    if (plain.isNotEmpty()) {
        val stop = plain.indexOfAny(charArrayOf('：', ':', '，', '。', '；', '（', '('))
        if (stop in 3..18) return plain.substring(0, stop).trim()
        return plain.take(15).trim() + if (plain.length > 15) "…" else ""
    }
    return "细节 $fallbackIdx"
}

/** 仅查找不在圆括号内的顶层冒号下标，防止将 `（推荐：说明）` 劈成残缺括号。 */
private fun findTopLevelColon(s: String): Int {
    var depth = 0
    for (i in s.indices) {
        when (s[i]) {
            '(', '（' -> depth++
            ')', '）' -> if (depth > 0) depth--
            ':', '：' -> if (depth == 0) return i
        }
    }
    return -1
}

private fun cleanDecisionOption(raw: String, key: String, question: String, extraDetail: String = ""): DigestOption {
    val plain = stripMd(raw).trim().trimEnd('。', '；', ';')
    var rec = REC_TAG_RE.containsMatchIn(plain) ||
        REC_SPACE_SUFFIX_RE.containsMatchIn(plain) ||
        REC_PREFIX_RE.containsMatchIn(plain)

    var working = plain
        .replace(REC_PREFIX_RE, "")
        .replace(REC_SPACE_SUFFIX_RE, "")
        .trim()

    val parenDetails = mutableListOf<String>()
    repeat(2) {
        val m = TRAILING_PAREN_RE.find(working) ?: return@repeat
        val inner = m.groupValues[1].trim()
        val before = working.substring(0, m.range.first).trim()
        val prefixMatch = REC_INNER_PREFIX_RE.matchEntire(inner)
        when {
            REC_INNER_ONLY_RE.matches(inner) -> {
                rec = true
                if (before.isNotEmpty()) working = before
            }
            prefixMatch != null -> {
                rec = true
                val innerNote = prefixMatch.groupValues[1].trim().trimEnd('。', '；', ';')
                if (before.length >= 2) {
                    working = before
                    if (innerNote.isNotEmpty()) parenDetails.add(0, innerNote)
                }
            }
            before.length >= 4 && inner.length >= 6 -> {
                working = before
                parenDetails.add(0, inner.trimEnd('。', '；', ';'))
            }
        }
    }

    val full = working
        .replace(REC_TAG_RE, " ")
        .replace(Regex("^([A-Fa-f]|[1-6])\\s*[：:]\\s*"), "$1 · ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('。', '；', ';')

    // 绝不截断选项内容；仅在顶层冒号处拆分「标题：详细说明」避免劈断括号，同时避免误切 URL
    val colonIdx = findTopLevelColon(full)
    val (baseLabel, baseDetail) = if (colonIdx in 2..26 && colonIdx < full.length - 3) {
        val head = full.substring(0, colonIdx).trim()
        val tail = full.substring(colonIdx + 1).trim()
        if (tail.startsWith("//") || head.endsWith("http") || head.endsWith("https")) full to ""
        else head to tail
    } else full to ""

    val extra = stripMd(extraDetail).trim().trimEnd('。', '；', ';')
    val mergedDetail = listOf(baseDetail, parenDetails.joinToString("；"), extra)
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString("；")
    val reply = if (mergedDetail.isNotEmpty() && !baseLabel.contains(mergedDetail)) {
        "$baseLabel（$mergedDetail）"
    } else {
        baseLabel
    }
    return DigestOption(key = key, label = baseLabel, detail = mergedDetail, recommended = rec, replyText = reply)
}

/** 解析显式 ```decision 代码块（支持 JSON 数组或 `Q: / - A` 轻量文本格式）。 */
private fun parseDecisionFence(raw: String, startIdx: Int): List<DigestDecision> {
    val trimmed = raw.trim()
    val out = mutableListOf<DigestDecision>()
    if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
        runCatching {
            val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONObject(trimmed).optJSONArray("decisions") ?: JSONArray().put(JSONObject(trimmed))
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val q = o.optString("question").ifEmpty { o.optString("q") }.trim()
                val optsArr = o.optJSONArray("options") ?: o.optJSONArray("opts") ?: continue
                val opts = (0 until optsArr.length()).mapNotNull { j ->
                    val item = optsArr.opt(j)
                    when (item) {
                        is JSONObject -> {
                            val lbl = item.optString("label").ifEmpty { item.optString("text") }.trim()
                            if (lbl.isEmpty()) null else {
                                val parsed = cleanDecisionOption(
                                    raw = lbl,
                                    key = item.optString("key").ifEmpty { "${j + 1}" },
                                    question = q,
                                    extraDetail = item.optString("detail").trim()
                                )
                                val rec = if (item.has("recommended") || item.has("rec")) {
                                    item.optBoolean("recommended", item.optBoolean("rec", parsed.recommended))
                                } else parsed.recommended
                                val customReply = item.optString("reply").trim()
                                parsed.copy(
                                    recommended = rec,
                                    replyText = customReply.ifEmpty { parsed.replyText }
                                )
                            }
                        }
                        is String -> {
                            val lbl = item.trim()
                            if (lbl.isEmpty()) null else cleanDecisionOption(lbl, "${j + 1}", q)
                        }
                        else -> null
                    }
                }
                if (opts.size >= 2) {
                    out.add(DigestDecision("fd_${startIdx + out.size}", q, opts.take(6)))
                }
            }
        }
        if (out.isNotEmpty()) return out
    }
    var curQ = ""
    val curOpts = mutableListOf<DigestOption>()
    fun flush() {
        if (curOpts.size >= 2) {
            out.add(DigestDecision("fd_${startIdx + out.size}", curQ, curOpts.take(6)))
        }
        curQ = ""; curOpts.clear()
    }
    trimmed.lines().forEach { line ->
        val t = line.trim()
        when {
            t.startsWith("Q:", true) || t.startsWith("Q：", true) || t.startsWith("问:", true) || t.startsWith("问：", true) -> {
                flush()
                curQ = t.substring(2).trim()
            }
            t.startsWith("-") || t.startsWith("*") -> {
                val lbl = t.drop(1).trim()
                if (lbl.isNotEmpty()) {
                    curOpts.add(cleanDecisionOption(lbl, "${curOpts.size + 1}", curQ))
                }
            }
        }
    }
    flush()
    return out
}

private sealed class DecToken {
    data class SubHeading(val text: String) : DecToken()
    data class Option(val indent: Int, val text: String, val rawPrefix: String = "", val isOrdered: Boolean = false) : DecToken()
    data class TextLine(val text: String) : DecToken()
    data object Break : DecToken()
}

private val ORDERED_OPT_LINE_RE = Regex("^(?:\\d+[\\.、)）]|[一二三四五六]、|[（(]\\d+[)）])\\s*")

private fun parseOptionLine(line: String): Triple<String, String, Boolean>? {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return null
    val m = INLINE_OPTION_LINE_RE.find(trimmed) ?: return null
    val body = m.groupValues[1].trim()
    if (body.isEmpty()) return null
    val strippedPlain = stripMd(trimmed)
    val keepWhole = EXPLICIT_CHOICE_PREFIX_RE.containsMatchIn(strippedPlain)
    val ordered = ORDERED_OPT_LINE_RE.containsMatchIn(strippedPlain)
    return Triple(if (keepWhole) trimmed else body, trimmed, ordered)
}

private fun tokenizeDecisionBlocks(blocks: List<MdBlock>, headerLevel: Int, extraLeadingLines: List<String> = emptyList()): List<DecToken> {
    val tokens = mutableListOf<DecToken>()
    fun appendLine(line: String) {
        val t = line.trim()
        if (t.isEmpty()) return
        val opt = parseOptionLine(t)
        if (opt != null) tokens.add(DecToken.Option(0, opt.first, opt.second, opt.third))
        else tokens.add(DecToken.TextLine(t))
    }
    extraLeadingLines.forEach(::appendLine)
    for (b in blocks) {
        when (b) {
            is MdBlock.Heading -> {
                if (b.level > headerLevel) {
                    val text = stripMd(b.text)
                    if (text.isNotEmpty()) tokens.add(DecToken.SubHeading(text))
                }
            }
            is MdBlock.Divider, is MdBlock.Table, is MdBlock.Code -> tokens.add(DecToken.Break)
            is MdBlock.ListItem -> {
                val isOrd = b.bullet != "•"
                val rawPrefix = if (isOrd) "${b.bullet} ${b.text}" else "- ${b.text}"
                tokens.add(DecToken.Option(b.indent, b.text, rawPrefix, isOrdered = isOrd))
            }
            is MdBlock.Paragraph -> {
                b.text.lines().forEach(::appendLine)
            }
            is MdBlock.Quote -> {
                b.lines.forEach(::appendLine)
            }
            else -> {}
        }
    }
    return tokens
}

private fun applyTrailingRecommendation(options: List<DigestOption>, noteText: String): List<DigestOption> {
    if (options.any { it.recommended }) return options
    val plain = stripMd(noteText)
    val m = RECOMMEND_NOTE_RE.find(plain) ?: return options
    val ref = m.groupValues[1].uppercase()
    val idxByRef = when (ref) {
        "A", "1", "一" -> 0
        "B", "2", "二" -> 1
        "C", "3", "三" -> 2
        "D", "4", "四" -> 3
        "E", "5", "五" -> 4
        "F", "6", "六" -> 5
        else -> -1
    }
    if (idxByRef !in options.indices) return options
    return options.mapIndexed { idx, opt -> if (idx == idxByRef) opt.copy(recommended = true) else opt }
}

private fun looksLikeQuestionPrompt(text: String): Boolean {
    val s = stripMd(text).trim()
    if (s.isEmpty() || s.length > 140) return false
    return s.endsWith("？") || s.endsWith("?") || s.endsWith("：") || s.endsWith(":") ||
        CHOICE_PROMPT_STRONG_RE.containsMatchIn(s)
}

/**
 * 高包容解析显式待决策小节（支持：标准段落问题 + 列表、#### 子标题分组、编号问题 + 缩进子选项、
 * 无单独问题行平铺 2~6 项、多行软换行 A./B./1、/①/方案A 选项、选项下带缩进说明段、小节内 `---` 分隔、尾行推荐建议）。
 */
private fun parseExplicitDecisionSection(
    blocks: List<MdBlock>,
    headerLevel: Int,
    inlineSubtitle: String,
    extraLeadingLines: List<String>,
    idPrefix: String,
): List<DigestDecision> {
    val tokens = tokenizeDecisionBlocks(blocks, headerLevel, extraLeadingLines)
    if (tokens.isEmpty()) return emptyList()
    val out = mutableListOf<DigestDecision>()
    var pendingQuestion = inlineSubtitle.trim()
    var i = 0

    fun countUpcomingOptions(start: Int, targetIndent: Int): Int {
        var count = 0
        var k = start
        while (k < tokens.size) {
            when (val tk = tokens[k]) {
                is DecToken.Option -> {
                    if (tk.indent == targetIndent) {
                        count++
                        k++
                    } else if (tk.indent > targetIndent && count > 0) {
                        k++
                    } else break
                }
                is DecToken.TextLine -> {
                    // 选项之间的简短续行说明（非新问题）允许继续往后看
                    if (count > 0 && !looksLikeQuestionPrompt(tk.text) && stripMd(tk.text).length <= 120 &&
                        k + 1 < tokens.size && tokens[k + 1] is DecToken.Option && (tokens[k + 1] as DecToken.Option).indent == targetIndent
                    ) {
                        k++
                    } else break
                }
                else -> break
            }
        }
        return count
    }

    while (i < tokens.size && out.size < 6) {
        when (val tk = tokens[i]) {
            is DecToken.Break -> {
                pendingQuestion = ""
                i++
            }
            is DecToken.SubHeading -> {
                pendingQuestion = tk.text.replace(NUMBERED_PREFIX_RE, "").trim()
                i++
            }
            is DecToken.TextLine -> {
                val plain = stripMd(tk.text).trim()
                if (plain.isNotEmpty()) {
                    // 紧接上一组决策之后的「推荐方案 X」尾注直接回写到上一组
                    if (out.isNotEmpty() && RECOMMEND_NOTE_RE.containsMatchIn(plain) && plain.length <= 80 &&
                        countUpcomingOptions(i + 1, 0) < 2
                    ) {
                        val last = out.removeAt(out.lastIndex)
                        out.add(last.copy(options = applyTrailingRecommendation(last.options, plain)))
                    } else {
                        pendingQuestion = plain.replace(NUMBERED_PREFIX_RE, "").trim()
                    }
                }
                i++
            }
            is DecToken.Option -> {
                // 情况 A：顶层编号/圆点问题 + 2~6 个缩进子选项
                if (tk.indent == 0 && i + 1 < tokens.size && tokens[i + 1] is DecToken.Option &&
                    (tokens[i + 1] as DecToken.Option).indent > 0
                ) {
                    val subIndent = (tokens[i + 1] as DecToken.Option).indent
                    val subCount = countUpcomingOptions(i + 1, subIndent)
                    if (subCount in 2..6) {
                        val q = stripMd(tk.text).replace(NUMBERED_PREFIX_RE, "").trim()
                        val rawOpts = mutableListOf<Pair<String, String>>()
                        var j = i + 1
                        while (j < tokens.size) {
                            val cur = tokens[j]
                            if (cur is DecToken.Option && cur.indent == subIndent) {
                                rawOpts.add(cur.text to "")
                                j++
                            } else if (cur is DecToken.Option && cur.indent > subIndent && rawOpts.isNotEmpty()) {
                                val prev = rawOpts.removeAt(rawOpts.lastIndex)
                                val extra = listOf(prev.second, stripMd(cur.text)).filter { it.isNotEmpty() }.joinToString("；")
                                rawOpts.add(prev.first to extra)
                                j++
                            } else break
                        }
                        val items = rawOpts.take(6).mapIndexed { idx, (optText, extra) ->
                            cleanDecisionOption(optText, "${idx + 1}", q, extra)
                        }
                        if (items.size >= 2) {
                            out.add(DigestDecision("${idPrefix}_${out.size}", q, items))
                            pendingQuestion = ""
                            i = j
                            continue
                        }
                    }
                }

                // 情况 A2：顶层编号问题（1. 问题？）紧跟无缩进无序选项（- 选项 A / - 选项 B）
                if (tk.indent == 0 && tk.isOrdered && looksLikeQuestionPrompt(tk.text) &&
                    i + 1 < tokens.size && tokens[i + 1] is DecToken.Option &&
                    !(tokens[i + 1] as DecToken.Option).isOrdered && (tokens[i + 1] as DecToken.Option).indent == 0
                ) {
                    pendingQuestion = stripMd(tk.text).replace(NUMBERED_PREFIX_RE, "").trim()
                    i++
                    continue
                }

                // 情况 B：连续 2~6 个平级选项（允许每项附带 1 条缩进子说明或简短续行解释）
                val optIndent = tk.indent
                val collected = mutableListOf<Pair<String, String>>()
                var usedContinuationPara = false
                var j = i
                while (j < tokens.size && collected.size < 6) {
                    val cur = tokens[j]
                    when {
                        cur is DecToken.Option && cur.indent == optIndent -> {
                            // 若在无序选项组中遇到下一道编号问题（如 `2. 下一个问题？`），立即结束当前组
                            if (collected.size >= 2 && !tk.isOrdered && cur.isOrdered && looksLikeQuestionPrompt(cur.text)) {
                                break
                            }
                            collected.add(cur.text to "")
                            j++
                        }
                        cur is DecToken.Option && cur.indent > optIndent && collected.isNotEmpty() -> {
                            val prev = collected.removeAt(collected.lastIndex)
                            val extra = listOf(prev.second, stripMd(cur.text)).filter { it.isNotEmpty() }.joinToString("；")
                            collected.add(prev.first to extra)
                            j++
                        }
                        cur is DecToken.TextLine && collected.isNotEmpty() -> {
                            val plain = stripMd(cur.text).trim()
                            val nextIsSameOpt = j + 1 < tokens.size &&
                                tokens[j + 1] is DecToken.Option &&
                                (tokens[j + 1] as DecToken.Option).indent == optIndent
                            val looksLikeNewQuestion = collected.size >= 2 && looksLikeQuestionPrompt(plain) &&
                                countUpcomingOptions(j + 1, optIndent) >= 2
                            val isTailDetailForLastOpt = !nextIsSameOpt && usedContinuationPara &&
                                !looksLikeQuestionPrompt(plain) && !RECOMMEND_NOTE_RE.containsMatchIn(plain) &&
                                plain.length <= 120 && countUpcomingOptions(j + 1, optIndent) < 2
                            if (!looksLikeNewQuestion && ((nextIsSameOpt && plain.length <= 120) || isTailDetailForLastOpt)) {
                                val prev = collected.removeAt(collected.lastIndex)
                                val extra = listOf(prev.second, plain).filter { it.isNotEmpty() }.joinToString("；")
                                collected.add(prev.first to extra)
                                usedContinuationPara = true
                                j++
                            } else break
                        }
                        else -> break
                    }
                }

                if (collected.size in 2..6) {
                    var items = collected.mapIndexed { idx, (optText, extra) ->
                        cleanDecisionOption(optText, "${idx + 1}", pendingQuestion, extra)
                    }
                    // 若紧随其后有一行「建议选方案 X」，自动挂上推荐标记并消费该行
                    if (j < tokens.size && tokens[j] is DecToken.TextLine) {
                        val notePlain = stripMd((tokens[j] as DecToken.TextLine).text)
                        if (RECOMMEND_NOTE_RE.containsMatchIn(notePlain) && notePlain.length <= 80 &&
                            countUpcomingOptions(j + 1, optIndent) < 2
                        ) {
                            items = applyTrailingRecommendation(items, notePlain)
                            j++
                        }
                    }
                    out.add(DigestDecision("${idPrefix}_${out.size}", pendingQuestion, items))
                    pendingQuestion = ""
                    i = j
                } else {
                    // 单个无子项的条目，若本身像提问，记为待配问题
                    val plain = stripMd(tk.text).trim()
                    if (looksLikeQuestionPrompt(plain)) {
                        pendingQuestion = plain.replace(NUMBERED_PREFIX_RE, "").trim()
                    }
                    i++
                }
            }
        }
    }
    return out
}

/**
 * 第 3 层（高精确文末结构化选择题兜底，零编造选项）：
 * 仅当模型未写显式 `### 待决策` 标题，但在回复最末尾实际写出了「选择性问句 + 2~6 个真实可选方案」时才命中；
 * 严格拒绝普通结论清单、优缺点对比与无选项反问句，绝不凭空编造「可以/先不用」按钮。
 */
private fun extractTailStructuredDecisions(contentBlocks: MutableList<MdBlock>): List<DigestDecision> {
    if (contentBlocks.isEmpty()) return emptyList()
    val extractedReversed = mutableListOf<DigestDecision>()
    var endIdx = contentBlocks.size
    var trailingNoteText = ""

    // 允许回复最末尾存在 1 行简短收口/推荐建议（如「我建议选方案 A」「告诉我你的选择即可」）
    if (endIdx > 1) {
        val last = contentBlocks[endIdx - 1]
        if (last is MdBlock.Paragraph && !last.text.contains('\n')) {
            val plain = stripMd(last.text)
            if (plain.length <= 72 && (RECOMMEND_NOTE_RE.containsMatchIn(plain) || CHOICE_PROMPT_STRONG_RE.containsMatchIn(plain)) &&
                parseOptionLine(plain) == null
            ) {
                trailingNoteText = plain
                endIdx--
            }
        }
    }

    var rounds = 0
    while (rounds < 3 && endIdx > 0) {
        // 向前收集末尾一组连续选项块（ListItem 或含显式选项行的 Paragraph，支持每项下带缩进说明）
        val optEnd = endIdx
        var optStart = optEnd
        // Triple(optText, rawPrefix, extraDetail) — reversed order, fixed below
        val rawOptions = mutableListOf<Triple<String, String, String>>()
        var pendingDetailForPrevOpt = ""
        var inlineLeadQuestion = ""
        var splitParaPrefixLines: List<String> = emptyList()
        var splitParaIndex = -1

        var k = optEnd - 1
        var collectedUnordered: Boolean? = null
        while (k >= 0) {
            when (val blk = contentBlocks[k]) {
                is MdBlock.ListItem -> {
                    if (blk.indent == 0) {
                        val isOrd = blk.bullet != "•"
                        // 若已收集到无序选项，向前遇到编号问题行（如 `1. 怎么推进？`），停下来交由它作为引导问题
                        if (collectedUnordered == true && isOrd && looksLikeQuestionPrompt(blk.text)) {
                            break
                        }
                        if (collectedUnordered == null) collectedUnordered = !isOrd
                        val rawPrefix = if (isOrd) "${blk.bullet} ${blk.text}" else "- ${blk.text}"
                        rawOptions.add(Triple(blk.text, rawPrefix, pendingDetailForPrevOpt))
                        pendingDetailForPrevOpt = ""
                        optStart = k
                        k--
                    } else if (blk.indent > 0 && k > 0 && contentBlocks[k - 1] is MdBlock.ListItem) {
                        // 选项下方的缩进子说明行，向前合并给它的父级选项
                        val note = stripMd(blk.text).trim()
                        pendingDetailForPrevOpt = listOf(note, pendingDetailForPrevOpt).filter { it.isNotEmpty() }.joinToString("；")
                        optStart = k
                        k--
                    } else break
                }
                is MdBlock.Paragraph -> {
                    val lines = blk.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val tailOpts = mutableListOf<Triple<String, String, String>>()
                    var li = lines.lastIndex
                    while (li >= 0) {
                        val parsed = parseOptionLine(lines[li])
                        if (parsed != null) {
                            if (collectedUnordered == true && parsed.third && looksLikeQuestionPrompt(parsed.first)) break
                            if (collectedUnordered == null) collectedUnordered = !parsed.third
                            val d = if (tailOpts.isEmpty()) pendingDetailForPrevOpt else ""
                            if (tailOpts.isEmpty()) pendingDetailForPrevOpt = ""
                            tailOpts.add(Triple(parsed.first, parsed.second, d))
                            li--
                        } else break
                    }
                    if (tailOpts.isEmpty()) {
                        // 选项下方的简短续行说明段（前一个块必须是 ListItem，且本段非提问）
                        val plain = stripMd(blk.text).trim()
                        if (lines.size == 1 && plain.length <= 120 && !looksLikeQuestionPrompt(plain) &&
                            k > 0 && contentBlocks[k - 1] is MdBlock.ListItem && (contentBlocks[k - 1] as MdBlock.ListItem).indent == 0
                        ) {
                            pendingDetailForPrevOpt = listOf(plain, pendingDetailForPrevOpt).filter { it.isNotEmpty() }.joinToString("；")
                            optStart = k
                            k--
                            continue
                        }
                        break
                    }
                    rawOptions.addAll(tailOpts)
                    if (li < 0) {
                        optStart = k
                        k--
                    } else {
                        inlineLeadQuestion = stripMd(lines[li]).trim()
                        splitParaPrefixLines = lines.subList(0, li)
                        splitParaIndex = k
                        optStart = k
                        break
                    }
                }
                else -> break
            }
        }

        rawOptions.reverse()
        if (rawOptions.size !in 2..6) break

        // 找到选项前的引导问题块
        var leadIdx = if (splitParaIndex >= 0) splitParaIndex else optStart - 1
        var leadQuestion = inlineLeadQuestion
        if (splitParaIndex < 0) {
            if (leadIdx < 0) break
            when (val lead = contentBlocks[leadIdx]) {
                is MdBlock.Heading -> leadQuestion = stripMd(lead.text).replace(NUMBERED_PREFIX_RE, "").trim()
                is MdBlock.ListItem -> {
                    if (lead.indent == 0 && lead.bullet != "•" && looksLikeQuestionPrompt(lead.text)) {
                        leadQuestion = stripMd(lead.text).replace(NUMBERED_PREFIX_RE, "").trim()
                    } else break
                }
                is MdBlock.Paragraph -> {
                    val lines = lead.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    if (lines.isEmpty()) break
                    leadQuestion = stripMd(lines.last()).replace(NUMBERED_PREFIX_RE, "").trim()
                    if (lines.size > 1) {
                        splitParaIndex = leadIdx
                        splitParaPrefixLines = lines.dropLast(1)
                    }
                }
                else -> break
            }
        }

        // ─── 严格反误判门禁 ───
        val cleanOptTexts = rawOptions.map { stripMd(it.first).trim() }
        if (cleanOptTexts.any { it.length !in 2..180 }) break
        if (NON_DECISION_HEADING_RE.containsMatchIn(leadQuestion)) break
        if (cleanOptTexts.count { PROS_CONS_OPT_RE.containsMatchIn(it) } >= 2) break

        var builtOpts = rawOptions.mapIndexed { idx, (txt, _, extra) ->
            cleanDecisionOption(txt, "${idx + 1}", leadQuestion, extra)
        }
        if (rounds == 0 && trailingNoteText.isNotEmpty()) {
            builtOpts = applyTrailingRecommendation(builtOpts, trailingNoteText)
        }

        val hasRecTag = builtOpts.any { it.recommended }
        val explicitChoiceLabelCount = rawOptions.count { (_, rawPrefix, _) ->
            EXPLICIT_CHOICE_PREFIX_RE.containsMatchIn(stripMd(rawPrefix))
        }

        val passSignalA = hasRecTag && CHOICE_CONTEXT_RE.containsMatchIn(leadQuestion)
        val passSignalB = explicitChoiceLabelCount >= 2 && CHOICE_CONTEXT_RE.containsMatchIn(leadQuestion)
        val passSignalC = CHOICE_PROMPT_STRONG_RE.containsMatchIn(leadQuestion) &&
            (leadQuestion.endsWith("？") || leadQuestion.endsWith("?") || leadQuestion.endsWith("：") || leadQuestion.endsWith(":")) &&
            cleanOptTexts.all { it.length <= 110 }

        if (!(passSignalA || passSignalB || passSignalC)) break

        extractedReversed.add(DigestDecision("tail_dec_$rounds", leadQuestion, builtOpts))

        // 从正文末尾剥离已提取的决策块（避免正文与卡片重复展示）
        val removeFrom = if (splitParaIndex >= 0) splitParaIndex + 1 else leadIdx
        val removeTo = if (rounds == 0 && trailingNoteText.isNotEmpty()) contentBlocks.size else optEnd
        if (removeFrom < removeTo) {
            contentBlocks.subList(removeFrom, removeTo).clear()
        }
        if (splitParaIndex >= 0) {
            if (splitParaPrefixLines.isNotEmpty()) {
                contentBlocks[splitParaIndex] = MdBlock.Paragraph(splitParaPrefixLines.joinToString("\n"))
                endIdx = splitParaIndex + 1
            } else {
                contentBlocks.removeAt(splitParaIndex)
                endIdx = splitParaIndex
            }
        } else {
            endIdx = leadIdx
        }
        // 清理紧贴其前的孤立分隔线
        if (endIdx > 0 && contentBlocks[endIdx - 1] is MdBlock.Divider) {
            contentBlocks.removeAt(endIdx - 1)
            endIdx--
        }
        trailingNoteText = ""
        rounds++
    }

    return extractedReversed.reversed()
}

/** 从一段 Markdown 块中抽取章节目录（用于原生底部抽屉的下划线切节页签，绝不改写正文）。 */
private fun extractSheetSections(blocks: List<MdBlock>): List<DigestSection> {
    if (blocks.isEmpty()) return emptyList()
    val rawSections = mutableListOf<Pair<String, List<MdBlock>>>()

    val headingIndices = blocks.mapIndexedNotNull { idx, b ->
        if (b is MdBlock.Heading) idx to b.level else null
    }
    if (headingIndices.isNotEmpty()) {
        val primaryLevel = headingIndices.minOf { it.second }
        val primaryStarts = headingIndices.filter { it.second == primaryLevel }.map { it.first }
        if (primaryStarts.size >= 2) {
            primaryStarts.forEachIndexed { sIdx, start ->
                val end = if (sIdx + 1 < primaryStarts.size) primaryStarts[sIdx + 1] else blocks.size
                val h = blocks[start] as MdBlock.Heading
                rawSections.add(stripMd(h.text) to blocks.subList(start, end))
            }
        }
    }

    if (rawSections.isEmpty()) {
        val boldStarts = blocks.mapIndexedNotNull { idx, b ->
            if (b is MdBlock.Paragraph && !b.text.contains('\n')) {
                BOLD_HEADING_LINE_RE.find(b.text.trim())?.let { idx to stripMd(it.groupValues[1]) }
            } else null
        }
        if (boldStarts.size >= 2) {
            boldStarts.forEachIndexed { sIdx, (start, title) ->
                val end = if (sIdx + 1 < boldStarts.size) boldStarts[sIdx + 1].first else blocks.size
                val secBlocks = blocks.subList(start + 1, end)
                if (secBlocks.isNotEmpty()) rawSections.add(title to secBlocks)
            }
        }
    }

    if (rawSections.isEmpty()) {
        // 无标题时仅把代码块与表格列为快捷直达页签
        blocks.forEachIndexed { bIdx, b ->
            if (b is MdBlock.Code || b is MdBlock.Table) {
                rawSections.add(shortTitleFromBlocks(listOf(b), bIdx + 1) to listOf(b))
            }
        }
    }

    return rawSections.mapIndexed { idx, (rawTitle, secBlocks) ->
        DigestSection(
            id = "sec_$idx",
            title = cleanSectionTitle(rawTitle),
            blocks = secBlocks,
        )
    }
}

private fun buildXrayMeta(blocks: List<MdBlock>, chars: Int): String {
    val parts = mutableListOf<String>()
    val paraCount = blocks.count { it is MdBlock.Paragraph || it is MdBlock.Quote }
    val listCount = blocks.count { it is MdBlock.ListItem }
    val codeCount = blocks.count { it is MdBlock.Code }
    val tableCount = blocks.count { it is MdBlock.Table }
    if (paraCount > 0) parts.add("$paraCount 段")
    if (listCount >= 2) parts.add("$listCount 要点")
    if (codeCount > 0) parts.add("$codeCount 代码")
    if (tableCount > 0) parts.add("$tableCount 表格")
    parts.add(approxCharsLabel(chars))
    return parts.joinToString(" · ")
}

/**
 * 将原始 Markdown 解析为精读视图：
 * 1. 优先识别工作区规范「开篇结论 + `---` 分隔线 + 详述」或「首节结论 + 详述」→ 顶部结论一字不切直出；
 * 2. 严格识别 ` ```decision ` 与 `##/### 待决策` 规范小节 → 原生待决策单选容器；
 * 3. 非规范长文（≥ 680 字）→ 原文自然渐隐预览 + 极简纸张折缝，绝不机械截断伪摘要。
 */
internal fun buildReplyDigest(raw: String): ReplyDigest? = DigestCache.getOrPut(raw) {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return@getOrPut null
    val allBlocks = MarkdownCache.get(trimmed) ?: parseMarkdown(trimmed).also { MarkdownCache.put(trimmed, it) }
    if (allBlocks.isEmpty()) return@getOrPut null

    val inlinePass = mutableListOf<MdBlock>()
    val decisions = mutableListOf<DigestDecision>()
    val workBlocks = mutableListOf<MdBlock>()

    allBlocks.forEach { b ->
        when {
            isDecisionFence(b) -> decisions.addAll(parseDecisionFence((b as MdBlock.Code).text, decisions.size))
            isInlinePassThrough(b) -> inlinePass.add(b)
            else -> workBlocks.add(b)
        }
    }

    // 1. 第 2 层：高包容剥离显式待决策小节（支持 # 标题、加粗标题、带计数/emoji/变体标题、内部 #### 子标题与 --- 分隔）
    val contentBlocks = mutableListOf<MdBlock>()
    var idx = 0
    while (idx < workBlocks.size) {
        val b = workBlocks[idx]
        var headerMatched = false
        var headerLevel = 6
        var inlineSub = ""
        var extraLeadingLines = emptyList<String>()
        var startedByParagraph = false

        when (b) {
            is MdBlock.Heading -> {
                val (ok, sub) = matchDecisionHeader(b.text)
                if (ok) {
                    headerMatched = true
                    headerLevel = b.level
                    inlineSub = sub
                }
            }
            is MdBlock.Paragraph -> {
                val (ok, sub, restLines) = matchParagraphDecisionHeader(b.text)
                if (ok) {
                    headerMatched = true
                    headerLevel = 2
                    inlineSub = sub
                    extraLeadingLines = restLines
                    startedByParagraph = true
                }
            }
            else -> {}
        }

        if (headerMatched) {
            var end = idx + 1
            while (end < workBlocks.size) {
                val nb = workBlocks[end]
                if (nb is MdBlock.Heading) {
                    if (startedByParagraph) {
                        val hPlain = stripMd(nb.text)
                        val isSubQuestion = nb.level >= 3 &&
                            !NON_DECISION_HEADING_RE.containsMatchIn(hPlain) &&
                            (looksLikeQuestionPrompt(hPlain) || NUMBERED_PREFIX_RE.containsMatchIn(hPlain))
                        if (!isSubQuestion) break
                    } else if (nb.level <= headerLevel) {
                        break
                    }
                } else if (startedByParagraph && nb is MdBlock.Paragraph && !nb.text.contains('\n')) {
                    val mBold = BOLD_HEADING_LINE_RE.find(nb.text.trim())
                    if (mBold != null && !matchDecisionHeader(mBold.groupValues[1]).first &&
                        NON_DECISION_HEADING_RE.containsMatchIn(mBold.groupValues[1])
                    ) break
                }
                end++
            }
            val parsed = parseExplicitDecisionSection(
                blocks = workBlocks.subList(idx + 1, end),
                headerLevel = headerLevel,
                inlineSubtitle = inlineSub,
                extraLeadingLines = extraLeadingLines,
                idPrefix = "dec_$idx",
            )
            if (parsed.isNotEmpty()) {
                decisions.addAll(parsed)
                // 若待决策小节紧贴在一条尾部分隔线之后，同时去掉多余分隔线避免误判金字塔折缝
                if (contentBlocks.lastOrNull() is MdBlock.Divider) {
                    contentBlocks.removeAt(contentBlocks.lastIndex)
                }
                idx = end
                continue
            }
        }
        contentBlocks.add(b)
        idx++
    }

    // 1.5 第 3 层：当模型未写显式待决策标题、但在文末明确给出「选择性问题 + 2~6 个可选方案」时精准承接（绝不编造选项）
    if (decisions.isEmpty()) {
        decisions.addAll(extractTailStructuredDecisions(contentBlocks))
    }

    // 剥离开头连续的中英文工具过程播报（支持单换行合并在同一段落内的多轮播报），避免挤爆结论识别
    val displayBlocks = stripLeadingProgressBlocks(contentBlocks)

    val totalContentChars = contentBlocks.sumOf { blockTextLen(it) }
    val contentHasHeavy = contentBlocks.any { it is MdBlock.Code || it is MdBlock.Table }
    val contentHasSubstantialHeavy = contentBlocks.any { isSubstantialHeavyBlock(it) }

    // 2. 路径 A：命中工作区「结论前置 + `---` 分隔线 + 详述」规范
    val firstDivIdx = displayBlocks.indexOfFirst { it is MdBlock.Divider }
    if (firstDivIdx > 0 && firstDivIdx < displayBlocks.lastIndex) {
        val beforeDiv = stripLeadingProgressBlocks(displayBlocks.subList(0, firstDivIdx))
        val afterDiv = displayBlocks.subList(firstDivIdx + 1, displayBlocks.size)
        val beforeChars = beforeDiv.sumOf { blockTextLen(it) }
        val afterChars = afterDiv.sumOf { blockTextLen(it) }
        val beforeHasHeavy = beforeDiv.any { it is MdBlock.Code || it is MdBlock.Table }
        val afterHasHeavy = afterDiv.any { it is MdBlock.Code || it is MdBlock.Table }

        if (beforeDiv.isNotEmpty() && !beforeHasHeavy && beforeChars in 20..620 &&
            totalContentChars >= 580 &&
            (afterChars >= 420 || (afterHasHeavy && afterChars >= 280) || afterDiv.any { isSubstantialHeavyBlock(it) })
        ) {
            return@getOrPut ReplyDigest(
                layout = DigestLayout.PYRAMID,
                leadInlineBlocks = beforeDiv,
                previewBlocks = emptyList(),
                hasDetail = true,
                creasePrimaryLabel = "展开详情",
                creaseMetaLabel = approxCharsLabel(afterChars),
                sections = emptyList(),
                decisions = decisions,
                inlinePassThrough = inlinePass,
                totalChars = totalContentChars,
            )
        }
    }

    // 3. 路径 B：首节为「核心结论 / 总结 / TL;DR」+ 其余详述节（无 `---` 亦无损承接）
    val topSections = extractSheetSections(displayBlocks)
    if (topSections.size >= 2) {
        val firstSec = topSections.first()
        val firstHeadIdx = displayBlocks.indexOf(firstSec.blocks.firstOrNull())
        val firstBody = firstSec.blocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
        val firstChars = firstBody.sumOf { blockTextLen(it) }
        val firstHasHeavy = firstBody.any { it is MdBlock.Code || it is MdBlock.Table }
        val restSections = topSections.drop(1)
        val restChars = restSections.sumOf { s -> s.blocks.sumOf { blockTextLen(it) } }
        val restHasHeavy = restSections.any { s -> s.blocks.any { it is MdBlock.Code || it is MdBlock.Table } }

        if (firstHeadIdx in 0..1 && CONCLUSION_HEADING_RE.matches(cleanHeadingKey(firstSec.title)) &&
            firstChars in 20..520 && !firstHasHeavy && totalContentChars >= 620 &&
            (restChars >= 450 || (restHasHeavy && restChars >= 300) || restSections.any { s -> s.blocks.any { isSubstantialHeavyBlock(it) } })
        ) {
            val leadBlocks = if (firstHeadIdx == 1) listOf(displayBlocks.first()) + firstSec.blocks else firstSec.blocks
            return@getOrPut ReplyDigest(
                layout = DigestLayout.PYRAMID,
                leadInlineBlocks = leadBlocks,
                previewBlocks = emptyList(),
                hasDetail = true,
                creasePrimaryLabel = "展开详情",
                creaseMetaLabel = approxCharsLabel(restChars),
                sections = emptyList(),
                decisions = decisions,
                inlinePassThrough = inlinePass,
                totalChars = totalContentChars,
            )
        }
    }

    // 4. 路径 C：非规范长文（≥ 1050 字，或含长表/长代码块）→ 原文 320dp 自然渐隐预览 + 折缝展开（跳过顶部工具过程播报）
    if (totalContentChars >= 1050 || (contentHasSubstantialHeavy && totalContentChars >= 780) || (contentHasHeavy && totalContentChars >= 880)) {
        return@getOrPut ReplyDigest(
            layout = DigestLayout.FREEFORM_FADE,
            leadInlineBlocks = emptyList(),
            previewBlocks = displayBlocks.take(6),
            hasDetail = true,
            creasePrimaryLabel = "阅读全文",
            creaseMetaLabel = approxCharsLabel(totalContentChars),
            sections = emptyList(),
            decisions = decisions,
            inlinePassThrough = inlinePass,
            totalChars = totalContentChars,
        )
    }

    // 5. 路径 D：短/中篇回复但包含显式/结构化「待决策」→ 正文完整直出（不折叠）+ 底部原生待决策容器
    if (decisions.isNotEmpty()) {
        return@getOrPut ReplyDigest(
            layout = DigestLayout.PYRAMID,
            leadInlineBlocks = displayBlocks,
            previewBlocks = emptyList(),
            hasDetail = false,
            creasePrimaryLabel = "",
            creaseMetaLabel = "",
            sections = emptyList(),
            decisions = decisions,
            inlinePassThrough = inlinePass,
            totalChars = totalContentChars,
        )
    }

    null
}

// ───────────────────────── 极简纸张折缝主视图 ─────────────────────────

internal fun approxCharsLabel(totalChars: Int): String {
    val rounded = (((totalChars + 49) / 50) * 50).coerceAtLeast(100)
    return "约 $rounded 字"
}

/**
 * 原生极简纸张折缝：两侧渐变细折线 + 中间轻文字与自绘细线展开标记（零边框、零灰框、零网页按钮感）。
 */
@Composable
internal fun PaperCreaseRow(
    primaryLabel: String,
    metaLabel: String,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    Row(
        Modifier
            .fillMaxWidth()
            .pressOutset(4.dp, 2.dp, RoundedCornerShape(8.dp)) {
                view.tickHaptic()
                onClick()
            }
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(0.75.dp)
                .background(
                    Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.32f to Color(0xFFE4E7F0),
                        1f to Color(0xFFD6DBE6)
                    )
                )
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                primaryLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.InkSoft,
                maxLines = 1,
            )
            if (metaLabel.isNotEmpty()) {
                Text(
                    "· $metaLabel",
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        color = Brand.Subtle,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }
            Canvas(Modifier.size(10.dp).padding(start = 1.dp)) {
                val stroke = 1.25.dp.toPx()
                val tint = Color(0xFF969EB0)
                val w = size.width
                val h = size.height
                // 极简右上斜箭（原生细线，非生硬符号）
                drawLine(tint, Offset(w * 0.18f, h * 0.82f), Offset(w * 0.82f, h * 0.18f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, h * 0.18f), Offset(w * 0.82f, h * 0.18f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.82f, h * 0.18f), Offset(w * 0.82f, h * 0.66f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
        Box(
            Modifier
                .weight(1f)
                .height(0.75.dp)
                .background(
                    Brush.horizontalGradient(
                        0f to Color(0xFFD6DBE6),
                        0.68f to Color(0xFFE4E7F0),
                        1f to Color.Transparent
                    )
                )
        )
    }
}

@Composable
internal fun ReplyDigestView(
    digest: ReplyDigest,
    raw: String,
    api: Api,
    atts: List<Att>,
    onFillInput: ((String) -> Unit)? = null,
) {
    val view = LocalView.current
    var sheetTabId by remember(raw) { mutableStateOf<String?>(null) }
    val picked = remember(raw) { mutableStateMapOf<String, DigestOption>() }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        if (digest.layout == DigestLayout.FREEFORM_FADE) {
            // 非规范长文：前约 320dp 原文顶边锚定自然渐隐 + 极简纸张折缝收口（绝不机械切碎假摘要或顶边裁切表格）
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clipToBounds()
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .wrapContentHeight(align = Alignment.Top, unbounded = true),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        digest.previewBlocks.forEach { b -> MdBlockView(b, api, atts) }
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(66.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0f),
                                    0.66f to Color.White.copy(alpha = 0.94f),
                                    1f to Color.White
                                )
                            )
                    )
                }
                if (digest.hasDetail) {
                    PaperCreaseRow(
                        primaryLabel = digest.creasePrimaryLabel,
                        metaLabel = digest.creaseMetaLabel,
                        onClick = { sheetTabId = DIGEST_FULL_TAB }
                    )
                }
            }
        } else {
            // 结论前置金字塔（或含待决策的短中回复）：开篇结论原样完整展示，绝不截断关键数字与对象名
            if (digest.leadInlineBlocks.isNotEmpty()) {
                SelectionContainer {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        digest.leadInlineBlocks.forEach { b -> MdBlockView(b, api, atts) }
                    }
                }
            }
            if (digest.hasDetail) {
                PaperCreaseRow(
                    primaryLabel = digest.creasePrimaryLabel,
                    metaLabel = digest.creaseMetaLabel,
                    onClick = { sheetTabId = DIGEST_FULL_TAB }
                )
            }
        }

        // 内联媒体与 HTML/Mermaid 原型保持原样直出（绝不藏进抽屉）
        if (digest.inlinePassThrough.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                digest.inlinePassThrough.forEach { b -> MdBlockView(b, api, atts) }
            }
        }

        // 待决策区：内透光液态玻璃卡（柔和焦散底光 + 通透玻璃覆盖 + 顶缘弧光 + 双层亮银折棱，零操作解释文案）
        if (digest.decisions.isNotEmpty()) {
            val trayShape = RoundedCornerShape(24.dp)
            val chosenCount = digest.decisions.count { picked.containsKey(it.id) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = trayShape,
                        ambientColor = Color(0x1A1B2550),
                        spotColor = Color(0x241B2550)
                    )
                    .liquidGlassCausticTray(trayShape, 24.dp)
                    .clip(trayShape)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 13.dp)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FourPointSpark(color = Brand.Navy, size = 11.dp)
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "待决策",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Brand.Navy,
                            )
                        }
                        if (digest.decisions.size > 1) {
                            Text(
                                "$chosenCount / ${digest.decisions.size}",
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (chosenCount == digest.decisions.size) Brand.Navy else Color(0xFF6B7387),
                                    fontFeatureSettings = "tnum",
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0xA8FFFFFF))
                                    .border(0.75.dp, Color(0xE0FFFFFF), CircleShape)
                                    .border(0.5.dp, Color(0x181B2550), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    digest.decisions.forEachIndexed { idx, d ->
                        if (idx > 0) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 11.dp)
                                    .height(1.dp)
                                    .background(
                                        Brush.horizontalGradient(
                                            0f to Color.Transparent,
                                            0.5f to Color(0xF2FFFFFF),
                                            1f to Color.Transparent
                                        )
                                    )
                            )
                        } else {
                            Spacer(Modifier.height(10.dp))
                        }
                        if (d.question.isNotBlank()) {
                            Text(
                                d.question,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF141824),
                                lineHeight = 19.5.sp,
                                modifier = Modifier.padding(horizontal = 3.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        val sideBySide = d.options.size == 2 && d.options.all { it.detail.isEmpty() && it.label.length <= 5 && !it.recommended }
                        val onPick: (DigestOption) -> Unit = { opt ->
                            val sel = picked[d.id]?.key == opt.key
                            view.tickHaptic()
                            if (sel) picked.remove(d.id) else picked[d.id] = opt
                            if (onFillInput != null) {
                                val chosen = digest.decisions.mapNotNull { dec -> picked[dec.id] }
                                val text = if (chosen.size <= 1) {
                                    chosen.firstOrNull()?.replyText.orEmpty()
                                } else {
                                    chosen.mapIndexed { i, o -> "${i + 1}. ${o.replyText}" }.joinToString("\n")
                                }
                                onFillInput(text)
                            }
                        }
                        if (sideBySide) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                d.options.forEachIndexed { optIdx, opt ->
                                    DecisionOptionCard(
                                        opt = opt,
                                        index = optIdx,
                                        selected = picked[d.id]?.key == opt.key,
                                        onClick = { onPick(opt) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                d.options.forEachIndexed { optIdx, opt ->
                                    DecisionOptionCard(
                                        opt = opt,
                                        index = optIdx,
                                        selected = picked[d.id]?.key == opt.key,
                                        onClick = { onPick(opt) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    sheetTabId?.let { activeId ->
        ReplyDigestSheet(
            digest = digest,
            raw = raw,
            initialTabId = activeId,
            api = api,
            atts = atts,
            onDismiss = { sheetTabId = null },
        )
    }
}

@Composable
private fun FourPointSpark(
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = w * 0.48f
        val k = w * 0.11f
        val star = Path().apply {
            moveTo(cx, cy - r)
            quadraticTo(cx + k, cy - k, cx + r, cy)
            quadraticTo(cx + k, cy + k, cx, cy + r)
            quadraticTo(cx - k, cy + k, cx - r, cy)
            quadraticTo(cx - k, cy - k, cx, cy - r)
            close()
        }
        drawPath(star, color)
    }
}

@Composable
private fun DecisionOptionCard(
    opt: DigestOption,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRec = opt.recommended
    val tileShape = RoundedCornerShape(16.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 620f),
        label = "decisionTileScale"
    )
    val sweep = remember { Animatable(0f) }
    var prevSelected by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        if (selected && !prevSelected) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        } else if (!selected) {
            sweep.snapTo(0f)
        }
        prevSelected = selected
    }

    val shadowElev = when {
        selected -> 8.dp
        isRec -> 4.5.dp
        else -> 3.dp
    }
    val ambientTint = when {
        selected -> Color(0x301A2347)
        isRec -> Color(0x1C2B4BE6)
        else -> Color(0x121B2550)
    }
    val spotTint = when {
        selected -> Color(0x401A2347)
        isRec -> Color(0x282B4BE6)
        else -> Color(0x1A1B2550)
    }

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = shadowElev,
                shape = tileShape,
                ambientColor = ambientTint,
                spotColor = spotTint
            )
            .liquidGlassDecisionTile(
                shape = tileShape,
                cornerRadiusDp = 16.dp,
                selected = selected,
                recommended = isRec,
                sweepProgress = { sweep.value },
            )
            .clip(tileShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 62.dp)
                .padding(horizontal = 12.dp, vertical = 10.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            // 左侧 26dp 立体陶瓷圆形微标（选中白底深勾 / 推荐冷靛星盘 / 常规 01·02 陶瓷数字）
            Box(
                Modifier
                    .size(26.dp)
                    .then(
                        when {
                            selected -> Modifier.shadow(2.dp, CircleShape, ambientColor = Color(0x28000000), spotColor = Color(0x28000000))
                            isRec -> Modifier.shadow(3.dp, CircleShape, ambientColor = Color(0x451B2550), spotColor = Color(0x451B2550))
                            else -> Modifier
                        }
                    )
                    .clip(CircleShape)
                    .then(
                        when {
                            selected -> Modifier.background(Color.White)
                            isRec -> Modifier.background(Brush.linearGradient(listOf(Color(0xFF324899), Color(0xFF1B2550))))
                            else -> Modifier
                                .background(Brush.linearGradient(listOf(Color(0xFFF3F5FA), Color(0xFFE6EAF4))))
                                .border(0.8.dp, Color(0xEBFFFFFF), CircleShape)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    selected -> AppIcons.Check(Color(0xFF1A2347), 12.dp)
                    isRec -> FourPointSpark(color = Color.White, size = 11.dp)
                    else -> Text(
                        String.format("%02d", index + 1),
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF5E6780),
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    opt.label,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected || isRec || opt.detail.isNotEmpty()) FontWeight.SemiBold else FontWeight.Medium,
                    lineHeight = 18.5.sp,
                    color = if (selected) Color.White else Color(0xFF121520),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (opt.detail.isNotEmpty()) {
                    Text(
                        opt.detail,
                        fontSize = 11.8.sp,
                        fontWeight = FontWeight.Normal,
                        lineHeight = 16.5.sp,
                        color = if (selected) Color.White.copy(alpha = 0.80f) else Color(0xFF6C7488),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isRec) {
                Text(
                    "推荐",
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else Color(0xFF263B99),
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) Color(0x2EFFFFFF) else Color(0xC2FFFFFF))
                        .border(0.75.dp, if (selected) Color(0x4DFFFFFF) else Color(0x382B4BE6), CircleShape)
                        .padding(horizontal = 7.5.dp, vertical = 3.dp)
                )
            }
        }
    }
}

private const val DIGEST_FULL_TAB = "__full__"

// ───────────────────────── 原生单手可达纯白底部全文抽屉 ─────────────────────────

@Composable
private fun ReplyDigestSheet(
    digest: ReplyDigest,
    raw: String,
    initialTabId: String,
    api: Api,
    atts: List<Att>,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val bodyScroll = rememberScrollState()

    val enterAnim = remember { Animatable(0f) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dismissing by remember { mutableStateOf(false) }
    val dismissThresholdPx = with(density) { 96.dp.toPx() }
    val maxSlidePx = with(density) { 460.dp.toPx() }

    fun dismissSmooth() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            enterAnim.animateTo(0f, tween(165))
            onDismiss()
        }
    }

    fun settleDrag(velocityY: Float) {
        if (dragOffsetPx > dismissThresholdPx || (dragOffsetPx > 12f && velocityY > 900f)) {
            view.tickHaptic()
            dismissSmooth()
        } else if (dragOffsetPx > 0f) {
            scope.launch {
                val start = dragOffsetPx
                androidx.compose.animation.core.animate(
                    initialValue = start,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
                ) { v, _ -> dragOffsetPx = v }
            }
        }
    }

    // 单手顺滑接管：正文滑到顶后继续下拉，无缝转为整个抽屉跟手下滑关闭
    val sheetNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && dragOffsetPx > 0f) {
                    val prev = dragOffsetPx
                    val next = (prev + available.y).coerceAtLeast(0f)
                    dragOffsetPx = next
                    return Offset(0f, next - prev)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && bodyScroll.value == 0) {
                    dragOffsetPx = (dragOffsetPx + available.y).coerceAtLeast(0f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetPx > 0f) {
                    settleDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dragOffsetPx > 0f) {
                    settleDrag(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(Unit) {
        enterAnim.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 460f))
    }
    LaunchedEffect(AppState.openIssueReq.value) {
        if (AppState.openIssueReq.value != null) onDismiss()
    }

    Dialog(
        onDismissRequest = { dismissSmooth() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        val ctx = LocalContext.current
        val hasWindowBlur = remember(ctx) { supportsDialogWindowBlur(ctx) }
        val dragRatio = (dragOffsetPx / maxSlidePx).coerceIn(0f, 1f)
        val blurFraction = (enterAnim.value * (1f - dragRatio)).coerceIn(0f, 1f)
        ApplyDialogWindowBlur(blurBehindDp = 9.dp, fraction = blurFraction)
        val scrimColor = if (hasWindowBlur) {
            Color(0xFF121930).copy(alpha = (0.22f * blurFraction).coerceIn(0f, 0.24f))
        } else {
            Color.Black.copy(alpha = (0.36f * blurFraction).coerceIn(0f, 0.40f))
        }
        val sheetTranslateY = ((1f - enterAnim.value) * maxSlidePx + dragOffsetPx).coerceAtLeast(0f)
        val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

        Box(
            Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissSmooth() }
                )
        ) {
            // 约 78% 屏高：顶部液态玻璃光棱帽 + 杂志留白高对比白纸芯
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .fillMaxHeight(0.78f)
                    .offset { IntOffset(0, sheetTranslateY.roundToInt()) }
                    .shadow(16.dp, sheetShape, ambientColor = Color(0x22141C3A), spotColor = Color(0x2E141C3A))
                    .liquidGlassSheetShell(sheetShape, 26.dp, tallReader = true)
                    .clip(sheetShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .nestedScroll(sheetNestedScroll)
                    .navigationBarsPadding()
            ) {
                // 极简居中拖动指示条（顶部留足呼吸气口，绝不贴脸）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
                            },
                            onDragStopped = { velocity -> settleDrag(velocity) }
                        )
                        .padding(top = 11.dp, bottom = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0x301B2550))
                    )
                }

                // 方向 A · 杂志留白精排正文阅读区（22dp 宽边距 + 1.7x 黄金行距 + 三阶炭墨 + 结论轻托 + 上下柔化渐隐）
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(bodyScroll)
                            .padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 36.dp)
                    ) {
                        SelectionContainer {
                            EditorialMarkdownBody(
                                digest = digest,
                                raw = raw.trim(),
                                api = api,
                                atts = atts,
                            )
                        }
                    }
                    if (bodyScroll.value > 0) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(16.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.White,
                                        1f to Color.White.copy(alpha = 0f)
                                    )
                                )
                        )
                    }
                    if (bodyScroll.canScrollForward) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(28.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = 0f),
                                        0.72f to Color.White.copy(alpha = 0.94f),
                                        1f to Color.White
                                    )
                                )
                        )
                    }
                }
            }
            MicroToastHost()
        }
    }
}

/**
 * 任务源头说明 78% 杂志留白精排底部抽屉：
 * 固定源头卡高度零跳变（彻底根除 reverseLayout 列表内原地展开顶飞/抖动与 6000 字长需求淹没讨论流问题），
 * 支持正文滑到顶继续下拉无缝跟手收起。
 */
@Composable
internal fun TaskOriginDetailSheet(
    iss: IssueBrief,
    api: Api,
    atts: List<Att> = emptyList(),
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val bodyScroll = rememberScrollState()
    val desc = iss.description.trim()
    val allBlocks = remember(desc) {
        MarkdownCache.get(desc) ?: parseMarkdown(desc).also { MarkdownCache.put(desc, it) }
    }

    val curSt = iss.status.ifEmpty { "todo" }
    val dotColor = when (curSt) {
        "todo", "backlog" -> Color(0xFF9AA1B2)
        "in_progress" -> Brand.Navy
        "in_review" -> Color(0xFF3B5BFF)
        "blocked" -> Color(0xFFD97706)
        "done" -> Brand.Success
        "cancelled" -> Color(0xFFB4B9C6)
        else -> Brand.Muted
    }
    val creatorLabel = remember(iss.creatorType, iss.creatorId) {
        if (iss.creatorId.isNotEmpty()) {
            "${WorkText.actorName(iss.creatorType, iss.creatorId)} 发起"
        } else ""
    }

    val enterAnim = remember { Animatable(0f) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dismissing by remember { mutableStateOf(false) }
    val dismissThresholdPx = with(density) { 96.dp.toPx() }
    val maxSlidePx = with(density) { 460.dp.toPx() }

    fun dismissSmooth() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            enterAnim.animateTo(0f, tween(165))
            onDismiss()
        }
    }

    fun settleDrag(velocityY: Float) {
        if (dragOffsetPx > dismissThresholdPx || (dragOffsetPx > 12f && velocityY > 900f)) {
            view.tickHaptic()
            dismissSmooth()
        } else if (dragOffsetPx > 0f) {
            scope.launch {
                val start = dragOffsetPx
                androidx.compose.animation.core.animate(
                    initialValue = start,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
                ) { v, _ -> dragOffsetPx = v }
            }
        }
    }

    val sheetNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && dragOffsetPx > 0f) {
                    val prev = dragOffsetPx
                    val next = (prev + available.y).coerceAtLeast(0f)
                    dragOffsetPx = next
                    return Offset(0f, next - prev)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && bodyScroll.value == 0) {
                    dragOffsetPx = (dragOffsetPx + available.y).coerceAtLeast(0f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetPx > 0f) {
                    settleDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dragOffsetPx > 0f) {
                    settleDrag(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(Unit) {
        enterAnim.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 460f))
    }
    LaunchedEffect(AppState.openIssueReq.value) {
        if (AppState.openIssueReq.value != null) onDismiss()
    }

    Dialog(
        onDismissRequest = { dismissSmooth() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        val ctx = LocalContext.current
        val hasWindowBlur = remember(ctx) { supportsDialogWindowBlur(ctx) }
        val dragRatio = (dragOffsetPx / maxSlidePx).coerceIn(0f, 1f)
        val blurFraction = (enterAnim.value * (1f - dragRatio)).coerceIn(0f, 1f)
        ApplyDialogWindowBlur(blurBehindDp = 9.dp, fraction = blurFraction)
        val scrimColor = if (hasWindowBlur) {
            Color(0xFF121930).copy(alpha = (0.22f * blurFraction).coerceIn(0f, 0.24f))
        } else {
            Color.Black.copy(alpha = (0.36f * blurFraction).coerceIn(0f, 0.40f))
        }
        val sheetTranslateY = ((1f - enterAnim.value) * maxSlidePx + dragOffsetPx).coerceAtLeast(0f)
        val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

        Box(
            Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissSmooth() }
                )
        ) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .fillMaxHeight(0.78f)
                    .offset { IntOffset(0, sheetTranslateY.roundToInt()) }
                    .shadow(16.dp, sheetShape, ambientColor = Color(0x22141C3A), spotColor = Color(0x2E141C3A))
                    .liquidGlassSheetShell(sheetShape, 26.dp, tallReader = true)
                    .clip(sheetShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .nestedScroll(sheetNestedScroll)
                    .navigationBarsPadding()
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
                            },
                            onDragStopped = { velocity -> settleDrag(velocity) }
                        )
                        .padding(top = 11.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0x301B2550))
                    )
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(bodyScroll)
                            .padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 36.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(6.5.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (iss.isChatShare) "任务源头 · 分享内容" else "任务目标",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Navy,
                            )
                            Text(
                                " · ${WorkText.statusLabel(curSt, iss.statusName)}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (curSt == "in_review") Color(0xFF3B5BFF) else Brand.Muted,
                            )
                            Spacer(Modifier.weight(1f))
                            if (creatorLabel.isNotEmpty()) {
                                Text(
                                    creatorLabel,
                                    fontSize = 11.sp,
                                    color = Brand.Subtle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (iss.title.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                iss.title,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Brand.Ink,
                                lineHeight = 22.5.sp,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = Color(0xFFEEF0F5), thickness = 0.6.dp)
                        Spacer(Modifier.height(16.dp))
                        SelectionContainer {
                            EditorialBlockSequence(allBlocks, api, atts, compact = false)
                        }
                    }
                    if (bodyScroll.value > 0) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(16.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.White,
                                        1f to Color.White.copy(alpha = 0f)
                                    )
                                )
                        )
                    }
                    if (bodyScroll.canScrollForward) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(28.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = 0f),
                                        0.72f to Color.White.copy(alpha = 0.94f),
                                        1f to Color.White
                                    )
                                )
                        )
                    }
                }
            }
            MicroToastHost()
        }
    }
}

private val EDITORIAL_BODY_INK = Color(0xFF2E3440)
private val EDITORIAL_BULLET_DOT = Color(0xFFA3ACBE)

/**
 * 杂志留白精排渲染器：
 * - 若命中「结论前置 + `---` + 详述」，顶部结论用极轻浅灰圆角块（无左竖线）温柔托起，下面拉出清晰呼吸线再展详情；
 * - 严格按块类型控制节拍：列表紧排、段落舒展、大标题前拉大呼吸空隙，告别挤成一坨。
 */
@Composable
private fun EditorialMarkdownBody(
    digest: ReplyDigest,
    raw: String,
    api: Api,
    atts: List<Att>,
) {
    val allBlocks = remember(raw) {
        MarkdownCache.get(raw) ?: parseMarkdown(raw).also { MarkdownCache.put(raw, it) }
    }
    val (leadBlocks, bodyBlocks) = remember(allBlocks, digest) {
        if (digest.layout == DigestLayout.PYRAMID && digest.hasDetail && digest.leadInlineBlocks.isNotEmpty()) {
            val divIdx = allBlocks.indexOfFirst { it is MdBlock.Divider }
            if (divIdx in 1 until allBlocks.lastIndex) {
                allBlocks.subList(0, divIdx) to allBlocks.subList(divIdx + 1, allBlocks.size)
            } else {
                val leadCount = digest.leadInlineBlocks.size
                if (leadCount in 1 until allBlocks.size) {
                    allBlocks.subList(0, leadCount) to allBlocks.subList(leadCount, allBlocks.size)
                } else emptyList<MdBlock>() to allBlocks
            }
        } else {
            emptyList<MdBlock>() to allBlocks
        }
    }

    Column(Modifier.fillMaxWidth()) {
        if (leadBlocks.isNotEmpty()) {
            val hasConclusionHead = (leadBlocks.firstOrNull() as? MdBlock.Heading)?.let {
                CONCLUSION_HEADING_RE.matches(cleanHeadingKey(it.text))
            } == true
            val leadShape = RoundedCornerShape(14.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(leadShape)
                    .background(Color(0xFFF6F7FA))
                    .padding(horizontal = 15.dp, vertical = 13.dp)
            ) {
                if (!hasConclusionHead) {
                    Text(
                        "核心结论",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF8A92A3),
                        letterSpacing = 0.4.sp,
                    )
                    Spacer(Modifier.height(7.dp))
                }
                EditorialBlockSequence(leadBlocks, api, atts, compact = true)
            }
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Color(0xFFEEF0F5), thickness = 0.6.dp)
            Spacer(Modifier.height(16.dp))
        }
        EditorialBlockSequence(bodyBlocks, api, atts, compact = false)
    }
}

@Composable
private fun EditorialBlockSequence(
    blocks: List<MdBlock>,
    api: Api,
    atts: List<Att>,
    compact: Boolean,
) {
    Column(Modifier.fillMaxWidth()) {
        blocks.forEachIndexed { idx, block ->
            val prev = if (idx > 0) blocks[idx - 1] else null
            if (prev != null) {
                val gap = when {
                    block is MdBlock.Heading -> if (prev is MdBlock.Divider) 12.dp else 20.dp
                    block is MdBlock.Divider -> 14.dp
                    prev is MdBlock.Divider -> 14.dp
                    prev is MdBlock.Heading -> 8.dp
                    prev is MdBlock.ListItem && block is MdBlock.ListItem -> if (compact) 6.dp else 7.dp
                    prev is MdBlock.ListItem || block is MdBlock.ListItem -> if (compact) 9.dp else 12.dp
                    block is MdBlock.Code || block is MdBlock.Table || prev is MdBlock.Code || prev is MdBlock.Table -> 13.dp
                    else -> if (compact) 9.dp else 12.dp
                }
                Spacer(Modifier.height(gap))
            }
            EditorialBlockView(block, api, atts, compact)
        }
    }
}

@Composable
private fun EditorialBlockView(block: MdBlock, api: Api, atts: List<Att>, compact: Boolean) {
    val bodySize = if (compact) 13.5.sp else 14.sp
    val bodyLine = if (compact) 22.5.sp else 24.sp
    when (block) {
        is MdBlock.Heading -> Text(
            inline(block.text),
            fontWeight = FontWeight.Bold,
            color = Brand.Ink,
            fontSize = when (block.level) {
                1 -> 16.5.sp
                2 -> 15.5.sp
                else -> 14.5.sp
            },
            lineHeight = 22.5.sp,
        )
        is MdBlock.Paragraph -> {
            val pgyerUrls = remember(block.text) { extractPgyerUrlsInText(block.text) }
            if (pgyerUrls.isEmpty()) {
                Text(
                    inline(block.text),
                    fontSize = bodySize,
                    lineHeight = bodyLine,
                    color = EDITORIAL_BODY_INK,
                )
            } else {
                Column {
                    Text(
                        inline(block.text),
                        fontSize = bodySize,
                        lineHeight = bodyLine,
                        color = EDITORIAL_BODY_INK,
                    )
                    pgyerUrls.forEach { pUrl -> PgyerApkCard(api = api, url = pUrl) }
                }
            }
        }
        is MdBlock.ListItem -> {
            val pgyerUrls = remember(block.text) { extractPgyerUrlsInText(block.text) }
            Column(Modifier.fillMaxWidth().padding(start = (block.indent * 15).dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    when (block.checked) {
                        null -> if (block.bullet == "•") {
                            Box(
                                Modifier
                                    .padding(top = if (compact) 9.dp else 10.dp, end = 9.dp, start = 2.dp)
                                    .size(if (block.indent > 0) 3.5.dp else 4.dp)
                                    .clip(CircleShape)
                                    .background(EDITORIAL_BULLET_DOT)
                            )
                        } else {
                            Text(
                                "${block.bullet} ",
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    lineHeight = bodyLine,
                                    color = Color(0xFF7A8294),
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                modifier = Modifier.padding(end = 3.dp)
                            )
                        }
                        else -> Box(
                            Modifier
                                .padding(top = 4.dp, end = 8.dp)
                                .size(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (block.checked) Brand.Navy else Color.White)
                                .border(1.2.dp, if (block.checked) Brand.Navy else Brand.Subtle, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (block.checked) AppIcons.Check(Color.White, 9.dp)
                        }
                    }
                    Text(
                        inline(block.text),
                        fontSize = bodySize,
                        lineHeight = bodyLine,
                        color = if (block.checked == true) Brand.Muted else EDITORIAL_BODY_INK,
                        textDecoration = if (block.checked == true) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f)
                    )
                }
                pgyerUrls.forEach { pUrl -> PgyerApkCard(api = api, url = pUrl) }
            }
        }
        is MdBlock.Quote -> Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFF6F7FA))
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            block.lines.forEach { ql ->
                Text(inline(ql), color = Color(0xFF4C5364), fontSize = 13.5.sp, lineHeight = 22.sp)
            }
        }
        is MdBlock.Divider -> HorizontalDivider(color = Color(0xFFEEF0F5), thickness = 0.6.dp)
        else -> MdBlockView(block, api, atts)
    }
}
