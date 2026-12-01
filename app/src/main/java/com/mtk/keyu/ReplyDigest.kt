package com.mtk.keyu

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 聊天长回复「极简纸张折缝」精读体系（纯客户端实现，不改动服务端）：
 * - 短回复与纯原型回复原样直出，不套多余壳子；
 * - 结构化长回复：首段结论 + 最多 3 条极简扫读要点 + 渐变水平纸张折缝（「展开 N 节详情 · 约 X 字」）；
 * - 无标题野生长文：前约 148dp 原文自然渐隐 + 同款渐变纸张折缝（「阅读全文 · N 段 · 约 X 字」）；
 * - 点击折缝平滑滑出原生纯白底部抽屉（支持顶部手势下拉关闭 + 原生下划线切节页签 + 滚动顶边柔化）；
 * - 支持显式 ```decision 约定块与常规决策小节/文末提问的克制回填交互。
 */

internal data class DigestOption(
    val key: String,
    val label: String,
    val recommended: Boolean,
    val replyText: String,
)

internal data class DigestDecision(
    val id: String,
    val question: String,
    val options: List<DigestOption>,
)

internal data class DigestSection(
    val id: String,
    val title: String,
    val tag: String,
    val summary: String,
    val blocks: List<MdBlock>,
)

internal enum class DigestLayout { STRUCTURED_B1, FREEFORM_B3 }

internal data class ReplyDigest(
    val layout: DigestLayout,
    val leadMarkdown: String,
    val leadInlineBlocks: List<MdBlock>,
    val previewBlocks: List<MdBlock>,
    val xrayMeta: String,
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

private val CONCLUSION_HEADING_RE = Regex("^(?:核心)?(?:结论|总结|概览|结果|要点|摘要|TL;?DR)", RegexOption.IGNORE_CASE)
private val DECISION_HEADING_RE = Regex(
    "待决策|待确认|需确认|需要你确认|请你确认|取舍|拍板|二选一|先对齐|确认.*(?:点|项|偏好|取舍|细节|方向|方案)|请.*选择|你选"
)
private val TAIL_QUESTION_CUE_RE = Regex(
    "是否|要不要|需要我|要我|确认|拍板|优先|哪个|哪种|哪条|还是|先做|方案|发\\s*OTA|推.*远端|吗[？?]|呢[？?]"
)
private val BOLD_HEADING_LINE_RE = Regex("^\\*\\*([^*\\n]{2,36})\\*\\*[：:。]?$")
private val NUMBERED_PREFIX_RE = Regex("^([一二三四五六七八九十]+、|\\d+[.、)）]\\s*)")
private val MD_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]+\\)")
private val MD_IMG_RE = Regex("!\\[[^\\]]*]\\([^)]+\\)")
private val URL_RE = Regex("https?://\\S+")
private val OPT_SPLIT_RE = Regex("(?:^|[；;\\n])\\s*(?:方案\\s*|选项\\s*)?([A-D]|[1-4])(?:\\s*[（(][^）)]{1,10}[）)])?\\s*[：:.、)\\s]+([^；;\\n]+)")

private fun isInlinePassThrough(b: MdBlock): Boolean = when (b) {
    is MdBlock.Code -> b.closed && (b.lang == "html" || b.lang == "mermaid") && b.text.isNotBlank()
    is MdBlock.RawHtml -> true
    is MdBlock.Gallery, is MdBlock.Video, is MdBlock.FileCard -> true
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

private fun blockRawSummary(b: MdBlock): String = when (b) {
    is MdBlock.Paragraph -> stripMd(b.text)
    is MdBlock.ListItem -> stripMd(b.text)
    is MdBlock.Quote -> b.lines.joinToString(" ") { stripMd(it) }
    is MdBlock.Code -> b.text.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    is MdBlock.Table -> b.headers.filter { it.isNotBlank() }.take(4).joinToString(" · ")
    is MdBlock.Heading -> stripMd(b.text)
    else -> ""
}

private fun cleanClause(text: String, maxChars: Int = 56): String {
    val s = text.trim()
    if (s.length <= maxChars) return s
    val cut = s.indexOfAny(charArrayOf('。', '！', '？', '\n'))
    if (cut in 10..maxChars) return s.substring(0, cut + 1)
    return s.take(maxChars).trimEnd('，', '、', '；', ':', '：', ' ') + "…"
}

private val PROGRESS_LINE_RE = Regex("^(?:收到[，,。]?\\s*)?(?:开始|正在|先看|先核对|先查|稍候|准备开始)|正在(?:运行|执行|检查|构建|编译|查询|拉取|打包|处理|验证)")
private val TRAILING_PATH_PAREN_RE = Regex("\\s*[（(][^）)]*[/.\\\\][^）)]*[）)]\\s*$")

private fun cleanSectionTitle(rawTitle: String): String {
    var t = rawTitle.replace(NUMBERED_PREFIX_RE, "").trim().ifEmpty { rawTitle.trim() }
    val strippedPath = t.replace(TRAILING_PATH_PAREN_RE, "").trim()
    if (strippedPath.length >= 4) t = strippedPath
    return if (t.length > 22) t.take(21) + "…" else t
}

private val REDUNDANT_SUB_PREFIX_RE = Regex("^(?:问题|说明|详情|现状|结论|原因|处理|方案|要点)[：:]\\s*")

private fun sectionSummary(blocks: List<MdBlock>, title: String = ""): String {
    val candidates = blocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
    val cleanTitle = title.trim().trimEnd('…', '：', ':')
    for (idx in candidates.indices) {
        var raw = blockRawSummary(candidates[idx])
        if (raw.isEmpty()) continue
        // 去掉与导读标题重复的前缀（例如「分支与提交：5.6.0...」只保留「5.6.0...」）
        if (idx == 0 && cleanTitle.length >= 2 && raw.startsWith(cleanTitle)) {
            raw = raw.removePrefix(cleanTitle).trimStart('：', ':', ' ', '-', '—', '·')
        }
        // 去掉与标题语义重复的子标签前缀（例如标题含「问题」，摘要又以「问题：」开头）
        if (idx == 0) {
            val m = REDUNDANT_SUB_PREFIX_RE.find(raw)
            if (m != null) {
                val cue = m.value.trimEnd('：', ':', ' ')
                if (cleanTitle.contains(cue) || cleanTitle.contains('：') || cleanTitle.contains(':')) {
                    raw = raw.substring(m.range.last + 1).trim()
                }
            }
        }
        // 若当前块仅为「xxx：」引出语，优先拼接下一条实质子要点
        if (raw.isEmpty() || (raw.endsWith("：") || raw.endsWith(":")) && idx + 1 < candidates.size) {
            val nextRaw = candidates.drop(idx + 1).firstNotNullOfOrNull { blockRawSummary(it).takeIf { s -> s.isNotEmpty() } }
            if (!nextRaw.isNullOrEmpty()) {
                val combined = if (raw.isEmpty()) nextRaw else "$raw $nextRaw"
                return cleanClause(combined, 54)
            }
        }
        if (raw.isNotEmpty()) return cleanClause(raw, 54)
    }
    return "点击查看详情"
}

/** 从开篇段落中跳过「收到/正在运行…」这类过程播报，优先保留真正结论句。 */
private fun pickLeadMarkdown(leadBlocks: List<MdBlock>): String {
    val lines = leadBlocks
        .filterIsInstance<MdBlock.Paragraph>()
        .flatMap { it.text.lines() }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (lines.isEmpty()) return ""
    val nonProgress = lines.filterNot { PROGRESS_LINE_RE.containsMatchIn(stripMd(it)) }
    val chosen = if (nonProgress.isNotEmpty()) nonProgress else lines
    return chosen.take(2).joinToString("\n")
}

private fun sectionTag(blocks: List<MdBlock>): String {
    val body = blocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
    val codeCount = body.count { it is MdBlock.Code && !isInlinePassThrough(it) }
    val tableCount = body.count { it is MdBlock.Table }
    val listCount = body.count { it is MdBlock.ListItem }
    val hasUrl = body.any {
        (it is MdBlock.Paragraph && URL_RE.containsMatchIn(it.text)) ||
            (it is MdBlock.ListItem && URL_RE.containsMatchIn(it.text))
    }
    return when {
        tableCount > 0 -> "表格"
        codeCount > 0 -> if (codeCount > 1) "${codeCount} 代码" else "代码"
        hasUrl && listCount <= 3 -> "含链接"
        listCount >= 2 -> "${listCount} 要点"
        else -> {
            val paraCount = body.count { it is MdBlock.Paragraph || it is MdBlock.Quote }.coerceAtLeast(1)
            "${paraCount} 段"
        }
    }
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
                            if (lbl.isEmpty()) null else DigestOption(
                                key = item.optString("key").ifEmpty { "${j + 1}" },
                                label = lbl,
                                recommended = item.optBoolean("recommended", item.optBoolean("rec", lbl.contains("推荐"))),
                                replyText = item.optString("reply").ifEmpty { if (q.isNotEmpty()) "${q.trimEnd('？', '?', '：', ':')}选 $lbl" else lbl }
                            )
                        }
                        is String -> {
                            val lbl = item.trim()
                            if (lbl.isEmpty()) null else DigestOption(
                                key = "${j + 1}",
                                label = lbl,
                                recommended = lbl.contains("推荐"),
                                replyText = if (q.isNotEmpty()) "${q.trimEnd('？', '?', '：', ':')}选 $lbl" else lbl
                            )
                        }
                        else -> null
                    }
                }
                if (q.isNotEmpty() && opts.size >= 2) {
                    out.add(DigestDecision("fd_${startIdx + out.size}", q, opts.take(4)))
                }
            }
        }
        if (out.isNotEmpty()) return out
    }
    // 兼容极简行格式：Q: 问题 / - 选项1 / - 选项2
    var curQ = ""
    val curOpts = mutableListOf<DigestOption>()
    fun flush() {
        if (curQ.isNotEmpty() && curOpts.size >= 2) {
            out.add(DigestDecision("fd_${startIdx + out.size}", curQ, curOpts.take(4)))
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
                val lbl = stripMd(t.drop(1).trim())
                if (lbl.isNotEmpty()) {
                    curOpts.add(
                        DigestOption(
                            key = "${curOpts.size + 1}",
                            label = lbl.take(22),
                            recommended = lbl.contains("推荐"),
                            replyText = if (curQ.isNotEmpty()) "${curQ.trimEnd('？', '?', '：', ':')}选 $lbl" else lbl
                        )
                    )
                }
            }
        }
    }
    flush()
    return out
}

/** 从一段决策小节中启发式抽取待决策项（保守策略，尽量零误判）。 */
private fun extractDecisionsFromSection(blocks: List<MdBlock>, idPrefix: String): List<DigestDecision> {
    val body = blocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
    val out = mutableListOf<DigestDecision>()

    var i = 0
    while (i < body.size) {
        val b = body[i]
        if (b is MdBlock.ListItem && b.indent == 0) {
            val subItems = mutableListOf<MdBlock.ListItem>()
            var j = i + 1
            while (j < body.size && body[j] is MdBlock.ListItem && (body[j] as MdBlock.ListItem).indent > 0) {
                subItems.add(body[j] as MdBlock.ListItem)
                j++
            }
            val parsed = parseDecisionItem(stripMd(b.text), subItems.map { stripMd(it.text) }, "${idPrefix}_${out.size}")
            if (parsed != null) out.add(parsed)
            i = j
        } else if (b is MdBlock.Paragraph) {
            val plain = stripMd(b.text)
            val parsed = parseDecisionItem(plain, emptyList(), "${idPrefix}_${out.size}")
            if (parsed != null) out.add(parsed)
            i++
        } else {
            i++
        }
    }
    return out.take(4)
}

private fun parseDecisionItem(head: String, subs: List<String>, id: String): DigestDecision? {
    if (head.isEmpty()) return null
    val colonIdx = head.indexOfAny(charArrayOf('：', ':'))
    val qTitle = if (colonIdx in 2..28) head.substring(0, colonIdx).trim() else cleanClause(head, 30)
    val rest = if (colonIdx in 2..28) head.substring(colonIdx + 1).trim() else head

    // 1. 子列表直接给出 A/B 或 方案1/2 选项
    if (subs.size in 2..4) {
        val opts = subs.mapIndexed { idx, s ->
            val rec = s.contains("推荐")
            val short = cleanOptionLabel(s)
            DigestOption("${idx + 1}", short, rec, "${qTitle.trimEnd('？', '?', '：', ':')}：$short")
        }
        return DigestDecision(id, qTitle, opts)
    }

    // 2. 行内列出 A ...；B ... 或 方案 A ...；方案 B ...
    val inlineMatches = OPT_SPLIT_RE.findAll(rest).toList()
    if (inlineMatches.size in 2..4) {
        val opts = inlineMatches.map { m ->
            val key = m.groupValues[1]
            val desc = m.groupValues[2].trim()
            val fullRaw = m.value.trimStart('；', ';', ' ')
            val rec = fullRaw.contains("推荐") || desc.contains("推荐")
            val shortDesc = cleanOptionLabel(desc)
            val label = "$key $shortDesc".trim()
            DigestOption(key, label, rec, "${qTitle.trimEnd('？', '?', '：', ':')}选 $label")
        }
        return DigestDecision(id, qTitle, opts)
    }

    // 3. 「X 还是 Y」句式
    parseOrChoiceQuestion(head, id)?.let { return it }

    // 4. 明确问句（以 ？ 结尾）给出「采用 / 暂不」
    if ((head.endsWith("？") || head.endsWith("?")) && TAIL_QUESTION_CUE_RE.containsMatchIn(head)) {
        return DigestDecision(
            id = id,
            question = cleanClause(head, 42),
            options = listOf(
                DigestOption("yes", "确认采用", true, "${qTitle.trimEnd('？', '?')}：确认采用"),
                DigestOption("no", "暂不处理", false, "${qTitle.trimEnd('？', '?')}：先不用")
            )
        )
    }
    return null
}

private fun parseOrChoiceQuestion(text: String, id: String): DigestDecision? {
    val clean = stripMd(text)
    if (!clean.contains("还是")) return null
    val m = Regex("(?:倾向|选|采用|使用|偏好|做|要|先解决的是|看下|更喜欢)?\\s*[「\"“]?([^，。；？！?\\n「」\"“”]{2,22})[」\"”]?\\s*还是\\s*[「\"“]?([^，。；？！?\\n「」\"“”]{2,22})[」\"”]?").find(clean)
        ?: return null
    val a = m.groupValues[1].trim().trimStart('用', '走', '选', '是')
    val b = m.groupValues[2].trim().trimEnd('呢', '呀', '吗', '好')
    if (a.length < 2 || b.length < 2) return null
    val q = cleanClause(clean, 44)
    return DigestDecision(
        id = id,
        question = q,
        options = listOf(
            DigestOption("A", a.take(18), a.contains("推荐"), "选「$a」"),
            DigestOption("B", b.take(18), b.contains("推荐"), "选「$b」")
        )
    )
}

private fun cleanOptionLabel(raw: String): String {
    var s = raw
        .replace(Regex("[（(]推荐[）)]"), "")
        .replace(Regex("^([A-D]|[1-4])\\s*[：:]\\s*"), "$1 ")
        .trim()
    val stop = s.indexOfAny(charArrayOf('，', '。', '；', '—', '（', '('))
    if (stop in 2..18) s = s.substring(0, stop).trim()
    return if (s.length > 18) s.take(17) + "…" else s
}

/** 对末尾独立提问段做保守抽取（例如无标题长文最后一句问是否排期/发版）。 */
private fun extractTailDecision(blocks: List<MdBlock>, idPrefix: String): DigestDecision? {
    val lastPara = blocks.lastOrNull { it is MdBlock.Paragraph } as? MdBlock.Paragraph ?: return null
    val plain = stripMd(lastPara.text)
    if (plain.length > 120) return null
    if (!plain.contains('？') && !plain.contains('?')) return null
    if (!TAIL_QUESTION_CUE_RE.containsMatchIn(plain)) return null
    parseOrChoiceQuestion(plain, "${idPrefix}_tail")?.let { return it }
    if (Regex("要不要|是否|需要我|要我|吗[？?]|顺手").containsMatchIn(plain)) {
        val q = cleanClause(plain, 46)
        return DigestDecision(
            id = "${idPrefix}_tail",
            question = q,
            options = listOf(
                DigestOption("yes", "可以，按建议处理", true, "可以，按建议处理"),
                DigestOption("no", "先不用，稍后再看", false, "先不用，稍后再看")
            )
        )
    }
    return null
}

/**
 * 将原始 Markdown 解析为 B2 精读结构；
 * 若回复较短或无需结构化，返回 null，交由原生 [Markdown] 直接全文展示。
 */
internal fun buildReplyDigest(raw: String): ReplyDigest? = DigestCache.getOrPut(raw) {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return@getOrPut null
    val allBlocks = MarkdownCache.get(trimmed) ?: parseMarkdown(trimmed).also { MarkdownCache.put(trimmed, it) }
    if (allBlocks.isEmpty()) return@getOrPut null

    val inlinePass = mutableListOf<MdBlock>()
    val explicitDecisions = mutableListOf<DigestDecision>()
    val workBlocks = mutableListOf<MdBlock>()

    allBlocks.forEach { b ->
        when {
            isDecisionFence(b) -> explicitDecisions.addAll(parseDecisionFence((b as MdBlock.Code).text, explicitDecisions.size))
            isInlinePassThrough(b) -> inlinePass.add(b)
            else -> workBlocks.add(b)
        }
    }

    val proseChars = workBlocks.sumOf { blockTextLen(it) }
    val hasHeavyBlock = workBlocks.any { it is MdBlock.Code || it is MdBlock.Table }
    // 短/中等回复（不到一屏）直接原样直出，不强行精简
    if (explicitDecisions.isEmpty() && !hasHeavyBlock && proseChars < 500) return@getOrPut null

    val leadBlocks = mutableListOf<MdBlock>()
    val rawSections = mutableListOf<Pair<String, List<MdBlock>>>()

    // 路径 1：按 Markdown 标题切节（支持 H1/H2/H3，也识别独立加粗行小标题）
    val headingIndices = workBlocks.mapIndexedNotNull { idx, b ->
        if (b is MdBlock.Heading) idx to b.level else null
    }
    if (headingIndices.size >= 2) {
        val primaryLevel = headingIndices.minOf { it.second }
        val primaryStarts = headingIndices.filter { it.second == primaryLevel }.map { it.first }
        if (primaryStarts.size >= 2) {
            leadBlocks.addAll(workBlocks.subList(0, primaryStarts.first()))
            primaryStarts.forEachIndexed { sIdx, start ->
                val end = if (sIdx + 1 < primaryStarts.size) primaryStarts[sIdx + 1] else workBlocks.size
                val h = workBlocks[start] as MdBlock.Heading
                val secBlocks = workBlocks.subList(start, end)
                rawSections.add(stripMd(h.text) to secBlocks)
            }
        }
    }

    // 路径 1.5：无 # 标题但有独立加粗小标题（如 **一、xxx** / **1. xxx**）
    if (rawSections.isEmpty()) {
        val boldStarts = workBlocks.mapIndexedNotNull { idx, b ->
            if (b is MdBlock.Paragraph && !b.text.contains('\n')) {
                BOLD_HEADING_LINE_RE.find(b.text.trim())?.let { idx to stripMd(it.groupValues[1]) }
            } else null
        }
        if (boldStarts.size >= 2) {
            leadBlocks.addAll(workBlocks.subList(0, boldStarts.first().first))
            boldStarts.forEachIndexed { sIdx, (start, title) ->
                val end = if (sIdx + 1 < boldStarts.size) boldStarts[sIdx + 1].first else workBlocks.size
                val secBlocks = workBlocks.subList(start + 1, end)
                if (secBlocks.isNotEmpty()) rawSections.add(title to secBlocks)
            }
        }
    }

    // 路径 2：无标题但有多条顶层要点（如 1. **xxx**：... + 缩进子项）
    if (rawSections.isEmpty()) {
        val topListStarts = workBlocks.mapIndexedNotNull { idx, b ->
            if (b is MdBlock.ListItem && b.indent == 0 && (b.bullet[0].isDigit() || b.text.trimStart().startsWith("**"))) idx else null
        }
        if (topListStarts.size >= 3) {
            leadBlocks.addAll(workBlocks.subList(0, topListStarts.first()))
            topListStarts.forEachIndexed { sIdx, start ->
                val end = if (sIdx + 1 < topListStarts.size) topListStarts[sIdx + 1] else workBlocks.size
                val secBlocks = workBlocks.subList(start, end)
                val title = shortTitleFromBlocks(secBlocks, sIdx + 1)
                rawSections.add(title to secBlocks)
            }
        }
    }

    // 路径 3：无标题野生长文 → 退化为 B3（原文渐隐预览 + 同款纸张折缝，绝不硬造假标题）
    var isFreeformB3 = false
    if (rawSections.isEmpty() && (proseChars >= 680 || (hasHeavyBlock && proseChars >= 520))) {
        isFreeformB3 = true
        // 抽屉里仍可按代码块/表格提供直达切页，正文则默认在「完整原文」查看
        workBlocks.forEachIndexed { bIdx, b ->
            when (b) {
                is MdBlock.Code -> rawSections.add(shortTitleFromBlocks(listOf(b), bIdx + 1) to listOf(b))
                is MdBlock.Table -> rawSections.add(shortTitleFromBlocks(listOf(b), bIdx + 1) to listOf(b))
                else -> Unit
            }
        }
    }

    // 开篇若有简明列表（例如「先给结论：」+ 几条结论要点），整块直出不丢列表，绝不留光秃秃的「先给结论：」
    val leadInlineBlocks = mutableListOf<MdBlock>()
    val leadHasList = leadBlocks.any { it is MdBlock.ListItem }
    val leadCleanBlocks = leadBlocks.filterNot { it is MdBlock.Divider || (it is MdBlock.Paragraph && PROGRESS_LINE_RE.containsMatchIn(stripMd(it.text))) }
    val leadCleanChars = leadCleanBlocks.sumOf { blockTextLen(it) }
    val leadNoHeavy = leadCleanBlocks.none { it is MdBlock.Code || it is MdBlock.Table }
    val useLeadBlocksInline = leadHasList && leadCleanBlocks.isNotEmpty() && leadNoHeavy
    if (useLeadBlocksInline) {
        if (leadCleanChars <= 460) {
            leadInlineBlocks.addAll(leadCleanBlocks.take(7))
        } else {
            // 结论列表偏长时保留开篇句 + 顶层结论要点（跳过二级展开子项），避免留空标题
            leadInlineBlocks.addAll(
                leadCleanBlocks.filter { it !is MdBlock.ListItem || it.indent == 0 }.take(5)
            )
        }
    }

    // 首节若本身是简明「结论 / 总结 / 概览」且不含大代码/表格，直接完整展现在主界面，不把它截成半截预览
    val effectiveRawSections = if (!isFreeformB3 && rawSections.size >= 2) {
        val (firstTitle, firstBlocks) = rawSections.first()
        val firstBody = firstBlocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
        val firstChars = firstBody.sumOf { blockTextLen(it) }
        val firstHasHeavy = firstBody.any { it is MdBlock.Code || it is MdBlock.Table }
        val cleanFirst = firstTitle.replace(NUMBERED_PREFIX_RE, "").trim()
        if (CONCLUSION_HEADING_RE.containsMatchIn(cleanFirst) && firstChars in 1..280 && !firstHasHeavy) {
            leadInlineBlocks.addAll(firstBlocks)
            rawSections.drop(1)
        } else rawSections
    } else rawSections

    // 决策抽取：显式 decision 块优先，其次匹配末尾决策小节，再次保守匹配文末问句
    val decisions = mutableListOf<DigestDecision>()
    decisions.addAll(explicitDecisions)
    val finalSections = mutableListOf<DigestSection>()

    effectiveRawSections.forEachIndexed { idx, (rawTitle, secBlocks) ->
        val cleanTitle = cleanSectionTitle(rawTitle)
        val isDecisionSec = !isFreeformB3 && decisions.isEmpty() && idx >= effectiveRawSections.lastIndex - 1 && DECISION_HEADING_RE.containsMatchIn(rawTitle)
        if (isDecisionSec) {
            val extracted = extractDecisionsFromSection(secBlocks, "sec_$idx")
            if (extracted.isNotEmpty()) {
                decisions.addAll(extracted)
                return@forEachIndexed // 已提升为底部待决策区，不重复占行（仍在「完整原文」中可看）
            }
        }
        finalSections.add(
            DigestSection(
                id = "sec_$idx",
                title = cleanTitle,
                tag = sectionTag(secBlocks),
                summary = sectionSummary(secBlocks, cleanTitle),
                blocks = secBlocks,
            )
        )
    }

    if (decisions.isEmpty()) {
        extractTailDecision(workBlocks, "tail")?.let { decisions.add(it) }
    }

    // 最终门槛校验：只折真正超一屏的长篇大论，中等篇幅直接完整展示
    val qualified = if (isFreeformB3) {
        proseChars >= 680 || (hasHeavyBlock && proseChars >= 520)
    } else {
        (finalSections.size >= 2 && (proseChars >= 620 || (finalSections.size >= 4 && proseChars >= 500) || (hasHeavyBlock && proseChars >= 480))) ||
            (finalSections.isNotEmpty() && leadInlineBlocks.isNotEmpty() && proseChars >= 620) ||
            (finalSections.isNotEmpty() && decisions.isNotEmpty() && proseChars >= 520) ||
            explicitDecisions.isNotEmpty()
    }
    if (!qualified) return@getOrPut null

    val leadMarkdown = if (useLeadBlocksInline) "" else pickLeadMarkdown(leadBlocks)

    val xrayMeta = buildString {
        val parts = mutableListOf<String>()
        val paraCount = workBlocks.count { it is MdBlock.Paragraph || it is MdBlock.Quote }
        val listCount = workBlocks.count { it is MdBlock.ListItem }
        val codeCount = workBlocks.count { it is MdBlock.Code }
        val tableCount = workBlocks.count { it is MdBlock.Table }
        if (paraCount > 0) parts.add("$paraCount 段")
        if (listCount >= 2) parts.add("$listCount 要点")
        if (codeCount > 0) parts.add("$codeCount 代码")
        if (tableCount > 0) parts.add("$tableCount 表格")
        parts.add("约 ${((proseChars + 49) / 50) * 50} 字")
        append(parts.joinToString(" · "))
    }

    ReplyDigest(
        layout = if (isFreeformB3) DigestLayout.FREEFORM_B3 else DigestLayout.STRUCTURED_B1,
        leadMarkdown = leadMarkdown,
        leadInlineBlocks = leadInlineBlocks,
        previewBlocks = if (isFreeformB3) workBlocks.take(5) else emptyList(),
        xrayMeta = xrayMeta,
        sections = finalSections,
        decisions = decisions,
        inlinePassThrough = inlinePass,
        totalChars = proseChars,
    )
}

// ───────────────────────── 极简纸张折缝主视图 ─────────────────────────

private fun approxCharsLabel(totalChars: Int): String {
    val rounded = (((totalChars + 49) / 50) * 50).coerceAtLeast(100)
    return "约 $rounded 字"
}

/**
 * 原生极简纸张折缝：两侧渐变细折线 + 中间轻文字与自绘细线展开标记（零边框、零灰框、零网页按钮感）。
 */
@Composable
private fun PaperCreaseRow(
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

@OptIn(ExperimentalLayoutApi::class)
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
        if (digest.layout == DigestLayout.FREEFORM_B3) {
            // 无标题野生长文：前约 220dp 原文自然渐隐 + 同款极简纸张折缝收口
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clipToBounds()
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        digest.previewBlocks.forEach { b -> MdBlockView(b, api, atts) }
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(62.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0f),
                                    0.66f to Color.White.copy(alpha = 0.94f),
                                    1f to Color.White
                                )
                            )
                    )
                }
                PaperCreaseRow(
                    primaryLabel = "阅读全文",
                    metaLabel = digest.xrayMeta,
                    onClick = { sheetTabId = DIGEST_FULL_TAB }
                )
            }
        } else {
            // 1. 首段导语 + 直出「结论」节（不截断关键结论）
            if (digest.leadMarkdown.isNotEmpty()) {
                SelectionContainer {
                    Text(
                        inline(digest.leadMarkdown),
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        color = Brand.Ink,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (digest.leadInlineBlocks.isNotEmpty()) {
                SelectionContainer {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        digest.leadInlineBlocks.forEach { b -> MdBlockView(b, api, atts) }
                    }
                }
            }

            // 2. 极简扫读要点（无外框，融入纯白正文流，最多 3 条）
            val scanItems = digest.sections.filter { it.summary.isNotEmpty() && it.summary != "点击查看详情" }.take(3)
            if (scanItems.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 1.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    scanItems.forEach { sec ->
                        val bulletText = remember(sec.title, sec.summary) {
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Brand.Ink)) {
                                    append(sec.title)
                                }
                                withStyle(SpanStyle(color = Brand.Subtle)) {
                                    append("  ·  ")
                                }
                                withStyle(SpanStyle(color = Brand.Muted)) {
                                    append(sec.summary)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier
                                    .padding(top = 8.dp, end = 8.dp)
                                    .size(3.5.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFA6AEBD))
                            )
                            Text(
                                bulletText,
                                fontSize = 13.5.sp,
                                lineHeight = 20.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 3. 极简纸张折缝：无胶囊、无灰框，点击直接弹出原生抽屉切节或读全文
            if (digest.sections.isNotEmpty()) {
                PaperCreaseRow(
                    primaryLabel = "展开 ${digest.sections.size} 节详情",
                    metaLabel = approxCharsLabel(digest.totalChars),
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

        // 待决策区：极简浅灰容器 + 选项左侧单选圆环/勾选视觉暗示（不写任何操作解释文案）
        if (digest.decisions.isNotEmpty()) {
            val boxShape = RoundedCornerShape(14.dp)
            val chosenCount = digest.decisions.count { picked.containsKey(it.id) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clip(boxShape)
                    .background(Color(0xFFF5F6FA))
                    .border(0.5.dp, Color(0xFFEAEDF3), boxShape)
                    .padding(horizontal = 13.dp, vertical = 11.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "待决策",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Muted,
                    )
                    if (digest.decisions.size > 1) {
                        Text(
                            "$chosenCount/${digest.decisions.size}",
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (chosenCount == digest.decisions.size) Brand.Ink else Brand.Subtle,
                                fontFeatureSettings = "tnum",
                            )
                        )
                    }
                }

                digest.decisions.forEachIndexed { idx, d ->
                    if (idx > 0) {
                        HorizontalDivider(
                            color = Color(0xFFE9ECF2),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(vertical = 9.dp)
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        d.question,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        lineHeight = 19.5.sp
                    )
                    Spacer(Modifier.height(9.dp))
                    val sideBySide = d.options.size == 2 && d.options.all { it.label.length <= 6 && !it.recommended }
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
                            d.options.forEach { opt ->
                                DecisionOptionCard(
                                    opt = opt,
                                    selected = picked[d.id]?.key == opt.key,
                                    onClick = { onPick(opt) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            d.options.forEach { opt ->
                                DecisionOptionCard(
                                    opt = opt,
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
private fun DecisionOptionCard(
    opt: DigestOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRec = opt.recommended
    val accentBlue = Color(0xFF2453DB)
    val optShape = RoundedCornerShape(11.dp)
    val bgColor by animateColorAsState(
        when {
            selected -> Brand.Ink
            else -> Color.White
        },
        animationSpec = tween(150),
        label = "optBg"
    )
    val borderColor by animateColorAsState(
        when {
            selected -> Brand.Ink
            isRec -> Color(0xFFBCD0FA)
            else -> Color(0xFFE6E9F0)
        },
        animationSpec = tween(150),
        label = "optBorder"
    )
    val recTint = remember {
        Brush.horizontalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF6F9FF)))
    }
    Row(
        modifier
            .then(
                if (isRec && !selected) Modifier.shadow(
                    elevation = 2.5.dp,
                    shape = optShape,
                    ambientColor = Color(0x1E2453DB),
                    spotColor = Color(0x282453DB)
                ) else Modifier
            )
            .clip(optShape)
            .then(
                if (isRec && !selected) Modifier.background(recTint) else Modifier.background(bgColor)
            )
            .border(if (isRec && !selected) 0.9.dp else 0.6.dp, borderColor, optShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // 左侧单选圆环 / 实心勾选态：用原生表单视觉语言直接表达可选与选中，无需文字说明
        Box(
            Modifier
                .size(15.dp)
                .clip(CircleShape)
                .background(if (selected) Color.White else Color.Transparent)
                .border(
                    width = if (selected) 0.dp else if (isRec) 1.5.dp else 1.3.dp,
                    color = when {
                        selected -> Color.Transparent
                        isRec -> accentBlue
                        else -> Color(0xFFC4CAD7)
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                AppIcons.Check(Brand.Ink, 10.dp)
            }
        }
        Text(
            opt.label,
            fontSize = 13.sp,
            fontWeight = if (selected || isRec) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color.White else if (isRec) Brand.Ink else Brand.InkSoft,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
        if (isRec && !opt.label.contains("推荐")) {
            val badgeShape = RoundedCornerShape(999.dp)
            Row(
                Modifier
                    .clip(badgeShape)
                    .background(if (selected) Color(0x24FFFFFF) else Color(0xFFEAF0FF))
                    .border(
                        0.5.dp,
                        if (selected) Color(0x33FFFFFF) else Color(0xFFD0DEFF),
                        badgeShape
                    )
                    .padding(horizontal = 7.dp, vertical = 2.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp)
            ) {
                Canvas(Modifier.size(8.5.dp)) {
                    val w = size.width; val h = size.height
                    val cx = w / 2f; val cy = h / 2f
                    val r = w * 0.48f; val k = w * 0.11f
                    val star = Path().apply {
                        moveTo(cx, cy - r)
                        quadraticTo(cx + k, cy - k, cx + r, cy)
                        quadraticTo(cx + k, cy + k, cx, cy + r)
                        quadraticTo(cx - k, cy + k, cx - r, cy)
                        quadraticTo(cx - k, cy - k, cx, cy - r)
                        close()
                    }
                    drawPath(star, if (selected) Color.White else accentBlue)
                }
                Text(
                    "推荐",
                    fontSize = 10.5.sp,
                    color = if (selected) Color.White else accentBlue,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private const val DIGEST_FULL_TAB = "__full__"

// ───────────────────────── 原生可下拉纯白底部精读抽屉 ─────────────────────────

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

    var activeTab by remember(initialTabId) { mutableStateOf(initialTabId) }
    val tabs = remember(digest) {
        listOf(DIGEST_FULL_TAB to "完整原文") + digest.sections.map { it.id to it.title }
    }
    val tabRowState = rememberLazyListState()
    val bodyScroll = rememberScrollState()

    val enterAnim = remember { Animatable(0f) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dismissing by remember { mutableStateOf(false) }
    val dismissThresholdPx = with(density) { 108.dp.toPx() }
    val maxSlidePx = with(density) { 520.dp.toPx() }

    fun dismissSmooth() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            enterAnim.animateTo(0f, tween(170))
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        enterAnim.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 460f))
    }

    LaunchedEffect(activeTab) {
        bodyScroll.scrollTo(0)
        val idx = tabs.indexOfFirst { it.first == activeTab }
        if (idx >= 0) tabRowState.animateScrollToItem(idx)
    }

    Dialog(
        onDismissRequest = { dismissSmooth() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        val dragRatio = (dragOffsetPx / maxSlidePx).coerceIn(0f, 1f)
        val scrimAlpha = (0.38f * enterAnim.value * (1f - dragRatio)).coerceIn(0f, 0.42f)
        val sheetTranslateY = ((1f - enterAnim.value) * maxSlidePx + dragOffsetPx).coerceAtLeast(0f)

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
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
                    .fillMaxHeight(0.86f)
                    .offset { IntOffset(0, sheetTranslateY.roundToInt()) }
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color.White)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .navigationBarsPadding()
            ) {
                // 顶部原生拖拽关闭区：把手 + 下划线页签一体跟手下滑
                Column(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
                            },
                            onDragStopped = { velocity ->
                                if (dragOffsetPx > dismissThresholdPx || velocity > 1100f) {
                                    view.tickHaptic()
                                    dismissSmooth()
                                } else {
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
                        )
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 9.dp, bottom = 2.dp, start = 18.dp, end = 8.dp)
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .width(34.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFDFE2EA))
                        )
                        IconButton(
                            onClick = { dismissSmooth() },
                            modifier = Modifier.align(Alignment.CenterEnd).size(30.dp)
                        ) {
                            Icon(Icons.Default.Close, "关闭", tint = Brand.Subtle, modifier = Modifier.size(18.dp))
                        }
                    }

                    // 顶部导航：多节时用原生下划线页签（无灰胶囊）；单页时用静默标题行
                    if (tabs.size <= 1) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("完整原文", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                            Text(
                                approxCharsLabel(digest.totalChars),
                                style = TextStyle(fontSize = 12.sp, color = Brand.Subtle, fontFeatureSettings = "tnum")
                            )
                        }
                    } else {
                        LazyRow(
                            state = tabRowState,
                            contentPadding = PaddingValues(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(tabs, key = { it.first }) { (id, label) ->
                                val sel = id == activeTab
                                val shortTab = if (label.length > 14) label.take(13) + "…" else label
                                Column(
                                    Modifier
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            view.tickHaptic()
                                            activeTab = id
                                        }
                                        .padding(top = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        shortTab,
                                        fontSize = 13.5.sp,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (sel) Brand.Ink else Brand.Muted,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.height(7.dp))
                                    Box(
                                        Modifier
                                            .width(if (sel) 22.dp else 0.dp)
                                            .height(2.dp)
                                            .clip(CircleShape)
                                            .background(if (sel) Brand.Ink else Color.Transparent)
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = Color(0xFFECEEF3), thickness = 0.5.dp)
                }

                // 正文阅读区 + 滚动顶边 12dp 柔和淡出遮罩
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(bodyScroll)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectionContainer {
                            if (activeTab == DIGEST_FULL_TAB) {
                                Markdown(raw.trim(), api = api, atts = atts, reveal = false)
                            } else {
                                val sec = digest.sections.firstOrNull { it.id == activeTab } ?: digest.sections.firstOrNull()
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (sec != null) {
                                        if (sec.blocks.firstOrNull() !is MdBlock.Heading) {
                                            Text(
                                                sec.title,
                                                fontSize = 16.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Brand.Ink,
                                                lineHeight = 23.sp,
                                            )
                                        }
                                        sec.blocks.forEach { b -> MdBlockView(b, api, atts) }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    if (bodyScroll.value > 0) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(14.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.White,
                                        1f to Color.White.copy(alpha = 0f)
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
