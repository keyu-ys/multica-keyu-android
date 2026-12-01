package com.mtk.keyu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject

/**
 * 聊天长回复 B1 + B3 精读体系（纯客户端实现，不改动服务端）：
 * - 短回复与纯原型回复原样直出，不套多余壳子；
 * - 结构化长回复（B1）：首段结论 + 最多 3 条轻盈扫读要点 + 紧凑章节胶囊行 + 待决策勾选卡（有才显示）；
 * - 无标题野生长文（B3）：原文渐隐预览 + 内容透视条，不硬造假标题；
 * - 点击任意胶囊或透视条弹出纯白高对比底部抽屉，支持横向切换章节与「完整原文」，保留代码块复制、表格、链接与媒体渲染；
 * - 支持显式 ```decision 约定块，同时对常规 Markdown 里的待决策小节与文末提问做启发式识别。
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
    val boldLead = Regex("^\\*\\*([^*\\n]{2,20})\\*\\*").find(rawText.trim())?.groupValues?.get(1)?.trim()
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
    // 短回复（或者仅由短导语 + HTML/Mermaid 原型组成）直接原样直出
    if (explicitDecisions.isEmpty() && proseChars < 340 && workBlocks.size < 7) return@getOrPut null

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

    // 路径 3：无标题野生长文 → 退化为 B3（原文渐隐预览 + 内容透视条 + 抽屉精读，绝不硬造假标题）
    var isFreeformB3 = false
    if (rawSections.isEmpty() && proseChars >= 380) {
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

    // 决策抽取：显式 decision 块优先，其次匹配末尾决策小节，再次保守匹配文末问句
    val decisions = mutableListOf<DigestDecision>()
    decisions.addAll(explicitDecisions)
    val finalSections = mutableListOf<DigestSection>()

    rawSections.forEachIndexed { idx, (rawTitle, secBlocks) ->
        val cleanTitle = cleanSectionTitle(rawTitle)
        val isDecisionSec = !isFreeformB3 && decisions.isEmpty() && idx >= rawSections.lastIndex - 1 && DECISION_HEADING_RE.containsMatchIn(rawTitle)
        if (isDecisionSec) {
            val extracted = extractDecisionsFromSection(secBlocks, "sec_$idx")
            if (extracted.isNotEmpty()) {
                decisions.addAll(extracted)
                return@forEachIndexed // 已提升为底部决策卡，不在导读列表里重复占行（仍在「完整原文」中可看）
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

    // 最终门槛校验：结构化需至少 2 节（或 1 节 + 决策）；无标题长文需达到 B3 字数门槛
    val qualified = if (isFreeformB3) {
        proseChars >= 380
    } else {
        (finalSections.size >= 2 && proseChars >= 340) ||
            (finalSections.isNotEmpty() && decisions.isNotEmpty() && proseChars >= 240) ||
            explicitDecisions.isNotEmpty()
    }
    if (!qualified) return@getOrPut null

    val leadMarkdown = pickLeadMarkdown(leadBlocks)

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
        previewBlocks = if (isFreeformB3) workBlocks.take(3) else emptyList(),
        xrayMeta = xrayMeta,
        sections = finalSections,
        decisions = decisions,
        inlinePassThrough = inlinePass,
        totalChars = proseChars,
    )
}

// ───────────────────────── B2 聊天主视图 ─────────────────────────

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

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (digest.layout == DigestLayout.FREEFORM_B3) {
            // 无标题野生长文自动退化为 B3：零改写原文渐隐预览 + 内容透视条 → 抽屉精读
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 152.dp)
                        .clipToBounds()
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        digest.previewBlocks.forEach { b -> MdBlockView(b, api, atts) }
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(58.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0f),
                                    0.66f to Color.White.copy(alpha = 0.94f),
                                    1f to Color.White
                                )
                            )
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF4F5F9))
                        .border(0.5.dp, Color(0xFFE8EBF2), RoundedCornerShape(10.dp))
                        .clickable {
                            view.tickHaptic()
                            sheetTabId = DIGEST_FULL_TAB
                        }
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        digest.xrayMeta,
                        fontSize = 12.sp,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "阅读全文",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Navy,
                    )
                    Spacer(Modifier.width(2.dp))
                    AppIcons.ChevronRight(Brand.Navy, 12.dp)
                }
            }
        } else {
            // 1. 首段结论（保留行内加粗、代码、可点链接）
            if (digest.leadMarkdown.isNotEmpty()) {
                SelectionContainer {
                    Text(
                        inline(digest.leadMarkdown),
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        color = Brand.Ink,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 2. B1 精致扫读要点（无外框，细圆点 + 克制色阶分层，最多 3 条）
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
                                    .background(Color(0xFFA2AAB9))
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

            // 3. B1 单行精致目录芯片条（横向顺滑滚动，不出现孤立换行胶囊；点击直开抽屉精读）
            if (digest.sections.isNotEmpty()) {
                val shown = digest.sections.take(6)
                val hasMore = digest.sections.size > shown.size
                val chipShape = RoundedCornerShape(9.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .claimHorizontalGestures()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    shown.forEach { sec ->
                        val shortLabel = if (sec.title.length > 12) sec.title.take(11) + "…" else sec.title
                        Row(
                            Modifier
                                .clip(chipShape)
                                .background(Color(0xFFF3F4F8))
                                .border(0.5.dp, Color(0xFFE7EAF1), chipShape)
                                .clickable {
                                    view.tickHaptic()
                                    sheetTabId = sec.id
                                }
                                .padding(horizontal = 9.dp, vertical = 5.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                shortLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.InkSoft,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (sec.tag == "代码" || sec.tag == "表格" || sec.tag.endsWith("代码")) {
                                Text(
                                    sec.tag,
                                    fontSize = 10.sp,
                                    color = Brand.Subtle,
                                    maxLines = 1,
                                )
                            }
                            AppIcons.ChevronRight(Color(0xFFA3AAB9), 11.dp)
                        }
                    }
                    Row(
                        Modifier
                            .clip(chipShape)
                            .background(Color(0xFFEDF1FA))
                            .clickable {
                                view.tickHaptic()
                                sheetTabId = DIGEST_FULL_TAB
                            }
                            .padding(horizontal = 9.dp, vertical = 5.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            if (hasMore) "全部 ${digest.sections.size} 节" else "全文",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy,
                            maxLines = 1,
                        )
                        AppIcons.ChevronRight(Brand.Navy, 11.dp)
                    }
                }
            }
        }

        // 3. 原生直出内联媒体/HTML原型（绝不藏进抽屉）
        if (digest.inlinePassThrough.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                digest.inlinePassThrough.forEach { b -> MdBlockView(b, api, atts) }
            }
        }

        // 4. 待决策勾选卡（克制浅灰底 + 极细描边，仅当检测到待决策项时出现）
        if (digest.decisions.isNotEmpty()) {
            val cardShape = RoundedCornerShape(14.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(Color(0xFFF8F9FC))
                    .border(0.6.dp, Color(0xFFE4E7F0), cardShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("待决策", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Brand.InkSoft)
                        Text("· ${digest.decisions.size}", fontSize = 11.5.sp, color = Brand.Subtle)
                    }
                    if (onFillInput != null) {
                        Text("点选回填", fontSize = 11.sp, color = Brand.Subtle)
                    }
                }

                digest.decisions.forEachIndexed { idx, d ->
                    if (idx > 0) {
                        HorizontalDivider(
                            color = Color(0xFFEAECEF),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        d.question,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        lineHeight = 19.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        d.options.forEach { opt ->
                            val sel = picked[d.id]?.key == opt.key
                            val optShape = RoundedCornerShape(9.dp)
                            Row(
                                Modifier
                                    .clip(optShape)
                                    .background(if (sel) Brand.Ink else Color.White)
                                    .border(
                                        width = 0.6.dp,
                                        color = if (sel) Brand.Ink else Color(0xFFDFE3EC),
                                        shape = optShape
                                    )
                                    .clickable {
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
                                    .padding(horizontal = 9.dp, vertical = 5.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    opt.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (sel) Color.White else Brand.InkSoft,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (opt.recommended && !opt.label.contains("推荐")) {
                                    Text(
                                        "推荐",
                                        fontSize = 10.sp,
                                        color = if (sel) Color(0xD9FFFFFF) else Brand.Navy,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (sel) Color(0x28FFFFFF) else Color(0xFFEDF1FA))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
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

private const val DIGEST_FULL_TAB = "__full__"

// ───────────────────────── 纯白实色底部精读抽屉 ─────────────────────────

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
    var activeTab by remember(initialTabId) { mutableStateOf(initialTabId) }
    val tabs = remember(digest) {
        if (digest.layout == DigestLayout.FREEFORM_B3) {
            listOf(DIGEST_FULL_TAB to "完整原文") + digest.sections.map { it.id to it.title }
        } else {
            digest.sections.map { it.id to it.title } + (DIGEST_FULL_TAB to "完整原文")
        }
    }
    val tabRowState = rememberLazyListState()
    val bodyScroll = rememberScrollState()

    LaunchedEffect(activeTab) {
        bodyScroll.scrollTo(0)
        val idx = tabs.indexOfFirst { it.first == activeTab }
        if (idx >= 0) tabRowState.animateScrollToItem(idx)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x66000000))
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.84f)
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color.White)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .navigationBarsPadding()
            ) {
                // 顶栏把手 + 关闭按钮
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 2.dp, start = 16.dp, end = 8.dp)
                ) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE1E4EC))
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.CenterEnd).size(30.dp)
                    ) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Subtle, modifier = Modifier.size(18.dp))
                    }
                }

                // 横向章节切换芯片
                LazyRow(
                    state = tabRowState,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    items(tabs, key = { it.first }) { (id, label) ->
                        val sel = id == activeTab
                        val tabShape = RoundedCornerShape(9.dp)
                        Text(
                            label,
                            fontSize = 12.5.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (sel) Color.White else Brand.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 172.dp)
                                .clip(tabShape)
                                .background(if (sel) Brand.Ink else Color(0xFFF3F4F8))
                                .clickable {
                                    view.tickHaptic()
                                    activeTab = id
                                }
                                .padding(horizontal = 11.dp, vertical = 5.5.dp)
                        )
                    }
                }

                HorizontalDivider(color = Color(0xFFECEEF3), thickness = 0.5.dp)

                // 正文阅读区：完全复用原生 Markdown 块渲染器
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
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
                                    // 若该节首块本身不是标题（例如无标题兜底分块），补展示一行节标题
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
                    Spacer(Modifier.height(14.dp))
                }
            }
            MicroToastHost()
        }
    }
}
