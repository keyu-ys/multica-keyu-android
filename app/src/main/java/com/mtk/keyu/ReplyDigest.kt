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
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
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
 * - 待决策区：严格识别 ` ```decision ` 或 `##/### 待决策` 规范小节（绝不把优缺点对比误拆成按钮），兼顾极克制的文末单句确认兜底；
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
// 严格匹配规范待决策标题，避免把「方案对比 / 附取舍 / 优缺点」等普通内容节误吞为待决策按钮
private val STRICT_DECISION_HEADING_RE = Regex(
    "^(?:待决策|需要你拍板|待拍板|待你决定|需要你确认|待确认事项?)$"
)
// 文末独立单句确认兜底（仅保守匹配明确是非问句，避免长文分析段误触发）
private val TAIL_CONFIRM_RE = Regex(
    "(?:合适吗|行不行|可以吗|要不要|需要我|要我|是否|直接.*吗|发\\s*OTA.*吗|推送.*吗)[？?]?"
)
private val BOLD_HEADING_LINE_RE = Regex("^\\*\\*([^*\\n]{2,36})\\*\\*[：:。]?$")
private val NUMBERED_PREFIX_RE = Regex("^([一二三四五六七八九十]+、|\\d+[.、)）]\\s*)")
private val MD_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]+\\)")
private val MD_IMG_RE = Regex("!\\[[^\\]]*]\\([^)]+\\)")
private val PROGRESS_LINE_RE = Regex("^(?:收到[，,。]?\\s*)?(?:开始|正在|先看|先核对|先查|稍候|准备开始)|正在(?:运行|执行|检查|构建|编译|查询|拉取|打包|处理|验证)")
private val TRAILING_PATH_PAREN_RE = Regex("\\s*[（(][^）)]*[/.\\\\][^）)]*[）)]\\s*$")
private val REC_TAG_RE = Regex("\\s*[（(【\\[]\\s*推荐\\s*[）)】\\]]\\s*")
private val REC_SPACE_SUFFIX_RE = Regex("\\s+推荐$")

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

private fun cleanClause(text: String, maxChars: Int = 56): String {
    val s = text.trim()
    if (s.length <= maxChars) return s
    val cut = s.indexOfAny(charArrayOf('。', '！', '？', '\n'))
    if (cut in 10..maxChars) return s.substring(0, cut + 1)
    return s.take(maxChars).trimEnd('，', '、', '；', ':', '：', ' ') + "…"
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

private fun cleanDecisionOption(raw: String, key: String, question: String): DigestOption {
    val plain = stripMd(raw)
    val rec = REC_TAG_RE.containsMatchIn(plain) || REC_SPACE_SUFFIX_RE.containsMatchIn(plain)
    val full = plain
        .replace(REC_TAG_RE, " ")
        .replace(REC_SPACE_SUFFIX_RE, "")
        .replace(Regex("^([A-D]|[1-4])\\s*[：:]\\s*"), "$1 · ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('。', '；', ';')
    // 绝不截断选项内容；若存在简明「标题：详细说明」结构，拆成主副两层排版方便扫读且完整展示
    val colonIdx = full.indexOfAny(charArrayOf('：', ':'))
    val (label, detail) = if (colonIdx in 2..20 && colonIdx < full.length - 4) {
        val head = full.substring(0, colonIdx).trim()
        val tail = full.substring(colonIdx + 1).trim()
        // 避免误切 URL 或路径（如 https:// 或 file:line）
        if (tail.startsWith("//") || head.endsWith("http") || head.endsWith("https")) full to ""
        else head to tail
    } else full to ""
    // 回填时只填干净的选项内容，不再把问题标题（如「下一步怎么处理：」）拼到正文前面
    return DigestOption(key = key, label = label, detail = detail, recommended = rec, replyText = full)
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
                                val rec = item.optBoolean("recommended", item.optBoolean("rec", REC_TAG_RE.containsMatchIn(lbl)))
                                val cleanLbl = lbl.replace(REC_TAG_RE, "").trim()
                                DigestOption(
                                    key = item.optString("key").ifEmpty { "${j + 1}" },
                                    label = cleanLbl,
                                    recommended = rec,
                                    replyText = item.optString("reply").ifEmpty { cleanLbl }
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
                    out.add(DigestDecision("fd_${startIdx + out.size}", q, opts.take(4)))
                }
            }
        }
        if (out.isNotEmpty()) return out
    }
    var curQ = ""
    val curOpts = mutableListOf<DigestOption>()
    fun flush() {
        if (curOpts.size >= 2) {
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

/**
 * 严格解析 `## 待决策` / `### 待决策` 规范小节：
 * 支持：
 * 1) 问题段落 + 2~4 个列表选项（支持多组问题连续出现）
 * 2) 编号问题列表项 + 缩进子列表选项
 * 3) 直接在「待决策」标题下列出 2~4 个互斥选项（无单独问题行）
 */
private fun parseExplicitDecisionSection(blocks: List<MdBlock>, idPrefix: String): List<DigestDecision> {
    val body = blocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
    val out = mutableListOf<DigestDecision>()
    var i = 0
    while (i < body.size) {
        when (val b = body[i]) {
            is MdBlock.Paragraph -> {
                val q = stripMd(b.text)
                val opts = mutableListOf<MdBlock.ListItem>()
                var j = i + 1
                while (j < body.size && body[j] is MdBlock.ListItem) {
                    val li = body[j] as MdBlock.ListItem
                    if (li.indent == 0) opts.add(li)
                    j++
                }
                if (opts.size in 2..4) {
                    val items = opts.mapIndexed { idx, li -> cleanDecisionOption(li.text, "${idx + 1}", q) }
                    out.add(DigestDecision("${idPrefix}_${out.size}", q, items))
                    i = j
                } else {
                    i++
                }
            }
            is MdBlock.ListItem -> {
                if (b.indent == 0) {
                    // 情况 A：顶层编号问题 + 缩进子选项
                    val subOpts = mutableListOf<MdBlock.ListItem>()
                    var j = i + 1
                    while (j < body.size && body[j] is MdBlock.ListItem && (body[j] as MdBlock.ListItem).indent > 0) {
                        subOpts.add(body[j] as MdBlock.ListItem)
                        j++
                    }
                    if (subOpts.size in 2..4) {
                        val q = stripMd(b.text)
                        val items = subOpts.mapIndexed { idx, li -> cleanDecisionOption(li.text, "${idx + 1}", q) }
                        out.add(DigestDecision("${idPrefix}_${out.size}", q, items))
                        i = j
                    } else {
                        // 情况 B：直接在「待决策」标题下放 2~4 个平级互斥选项
                        val flatOpts = mutableListOf(b)
                        var k = i + 1
                        while (k < body.size && body[k] is MdBlock.ListItem && (body[k] as MdBlock.ListItem).indent == 0) {
                            flatOpts.add(body[k] as MdBlock.ListItem)
                            k++
                        }
                        if (flatOpts.size in 2..4) {
                            val items = flatOpts.mapIndexed { idx, li -> cleanDecisionOption(li.text, "${idx + 1}", "") }
                            out.add(DigestDecision("${idPrefix}_${out.size}", "", items))
                            i = k
                        } else {
                            i++
                        }
                    }
                } else {
                    i++
                }
            }
            else -> i++
        }
    }
    return out.take(4)
}

/** 仅对末尾极简独立是非确认句做保守兜底（兼容历史无规范消息，绝不吞内容节）。 */
private fun extractConservativeTailConfirm(blocks: List<MdBlock>, idPrefix: String): DigestDecision? {
    val lastPara = blocks.lastOrNull() as? MdBlock.Paragraph ?: return null
    val plain = stripMd(lastPara.text)
    if (plain.length !in 6..88) return null
    if (!plain.contains('？') && !plain.contains('?')) return null
    if (!TAIL_CONFIRM_RE.containsMatchIn(plain)) return null
    val q = cleanClause(plain, 52)
    return DigestDecision(
        id = "${idPrefix}_tail",
        question = q,
        options = listOf(
            DigestOption("yes", "可以，按建议处理", true, "可以，按建议处理"),
            DigestOption("no", "先不用，稍后再看", false, "先不用，稍后再看")
        )
    )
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

    // 1. 严格剥离显式 `## 待决策` / `### 待决策` 规范小节（绝不吞掉普通内容节）
    val contentBlocks = mutableListOf<MdBlock>()
    var idx = 0
    while (idx < workBlocks.size) {
        val b = workBlocks[idx]
        if (b is MdBlock.Heading && STRICT_DECISION_HEADING_RE.matches(cleanHeadingKey(b.text))) {
            var end = idx + 1
            while (end < workBlocks.size) {
                val nb = workBlocks[end]
                if ((nb is MdBlock.Heading && nb.level <= b.level) || nb is MdBlock.Divider) break
                end++
            }
            val parsed = parseExplicitDecisionSection(workBlocks.subList(idx, end), "dec_$idx")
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

    val totalContentChars = contentBlocks.sumOf { blockTextLen(it) }
    val contentHasHeavy = contentBlocks.any { it is MdBlock.Code || it is MdBlock.Table }

    // 2. 路径 A：命中工作区「结论前置 + `---` 分隔线 + 详述」规范
    val firstDivIdx = contentBlocks.indexOfFirst { it is MdBlock.Divider }
    if (firstDivIdx > 0 && firstDivIdx < contentBlocks.lastIndex) {
        val beforeDiv = contentBlocks.subList(0, firstDivIdx)
            .filterNot { it is MdBlock.Paragraph && PROGRESS_LINE_RE.containsMatchIn(stripMd(it.text)) }
        val afterDiv = contentBlocks.subList(firstDivIdx + 1, contentBlocks.size)
        val beforeChars = beforeDiv.sumOf { blockTextLen(it) }
        val afterChars = afterDiv.sumOf { blockTextLen(it) }
        val beforeHasHeavy = beforeDiv.any { it is MdBlock.Code || it is MdBlock.Table }
        val afterHasHeavy = afterDiv.any { it is MdBlock.Code || it is MdBlock.Table }

        if (beforeDiv.isNotEmpty() && !beforeHasHeavy && beforeChars in 20..620 && (afterChars >= 220 || afterHasHeavy)) {
            if (decisions.isEmpty()) {
                extractConservativeTailConfirm(afterDiv, "tail")?.let { decisions.add(it) }
            }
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
    val topSections = extractSheetSections(contentBlocks)
    if (topSections.size >= 2) {
        val firstSec = topSections.first()
        val firstHeadIdx = contentBlocks.indexOf(firstSec.blocks.firstOrNull())
        val firstBody = firstSec.blocks.filterNot { it is MdBlock.Heading || it is MdBlock.Divider }
        val firstChars = firstBody.sumOf { blockTextLen(it) }
        val firstHasHeavy = firstBody.any { it is MdBlock.Code || it is MdBlock.Table }
        val restSections = topSections.drop(1)
        val restChars = restSections.sumOf { s -> s.blocks.sumOf { blockTextLen(it) } }
        val restHasHeavy = restSections.any { s -> s.blocks.any { it is MdBlock.Code || it is MdBlock.Table } }

        if (firstHeadIdx in 0..1 && CONCLUSION_HEADING_RE.matches(cleanHeadingKey(firstSec.title)) &&
            firstChars in 20..520 && !firstHasHeavy && (restChars >= 260 || restHasHeavy)
        ) {
            val leadBlocks = if (firstHeadIdx == 1) listOf(contentBlocks.first()) + firstSec.blocks else firstSec.blocks
            if (decisions.isEmpty()) {
                extractConservativeTailConfirm(contentBlocks, "tail")?.let { decisions.add(it) }
            }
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

    // 4. 路径 C：非规范长文（历史消息 / 野生长文）→ 原文 240dp 自然渐隐预览 + 折缝展开（绝不机械切碎假摘要）
    if (totalContentChars >= 680 || (contentHasHeavy && totalContentChars >= 520)) {
        if (decisions.isEmpty()) {
            extractConservativeTailConfirm(contentBlocks, "tail")?.let { decisions.add(it) }
        }
        return@getOrPut ReplyDigest(
            layout = DigestLayout.FREEFORM_FADE,
            leadInlineBlocks = emptyList(),
            previewBlocks = contentBlocks.take(6),
            hasDetail = true,
            creasePrimaryLabel = "阅读全文",
            creaseMetaLabel = approxCharsLabel(totalContentChars),
            sections = emptyList(),
            decisions = decisions,
            inlinePassThrough = inlinePass,
            totalChars = totalContentChars,
        )
    }

    // 5. 路径 D：短/中篇回复但包含显式「待决策」规范块 → 正文完整直出（不折叠）+ 底部原生待决策容器
    if (decisions.isNotEmpty()) {
        return@getOrPut ReplyDigest(
            layout = DigestLayout.PYRAMID,
            leadInlineBlocks = contentBlocks,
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
            // 非规范长文：前约 240dp 原文自然渐隐 + 极简纸张折缝收口（绝不机械切碎假摘要）
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .clipToBounds()
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    if (d.question.isNotBlank()) {
                        Text(
                            d.question,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            lineHeight = 19.5.sp
                        )
                        Spacer(Modifier.height(9.dp))
                    }
                    val sideBySide = d.options.size == 2 && d.options.all { it.detail.isEmpty() && it.label.length <= 6 && !it.recommended }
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
    val showRecBadge = isRec
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceIn(1f, 1.35f)
    val titleWeight = if (selected || isRec || opt.detail.isNotEmpty()) FontWeight.SemiBold else FontWeight.Medium
    val titleStyle = remember(titleWeight) {
        TextStyle(fontSize = 13.sp, fontWeight = titleWeight, lineHeight = 19.sp)
    }
    val textMeasurer = rememberTextMeasurer()
    BoxWithConstraints(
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
    ) {
        // 精确实测首行文字右缘：仅当首行会触及右上角标区域时才下让顶距；短/中行保持上下完全等距居中
        val line1HitsBadge = if (showRecBadge) {
            val availWidthPx = with(density) { (maxWidth - 24.dp - 15.dp - 9.dp).roundToPx() }.coerceAtLeast(1)
            val badgeSafePx = with(density) { (58.dp * fontScale).roundToPx() }
            remember(opt.label, availWidthPx, badgeSafePx, titleStyle) {
                val res = textMeasurer.measure(
                    text = opt.label,
                    style = titleStyle,
                    constraints = Constraints(maxWidth = availWidthPx)
                )
                res.lineCount > 0 && res.getLineRight(0) > (availWidthPx - badgeSafePx)
            }
        } else false
        val contentTopPad = if (line1HitsBadge) 18.dp * fontScale else 11.dp
        val contentBottomPad = if (line1HitsBadge) 12.dp else 11.dp

        if (showRecBadge) {
            // 方案 2：右上角内嵌切角贴边标，随卡片外圆角无缝咬合，不占正文宽度，适配任意屏宽与字数
            CornerRecommendedTag(
                selected = selected,
                accentBlue = accentBlue,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = contentTopPad, bottom = contentBottomPad),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // 左侧单选圆环 / 实心勾选态：精确对齐首行文字光学中心（单行/多行一致）
            Box(
                Modifier
                    .padding(top = 2.dp)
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
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    opt.label,
                    style = titleStyle,
                    color = if (selected) Color.White else if (isRec || opt.detail.isNotEmpty()) Brand.Ink else Brand.InkSoft,
                )
                if (opt.detail.isNotEmpty()) {
                    Text(
                        opt.detail,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = if (selected) Color.White.copy(alpha = 0.84f) else Brand.Muted,
                        lineHeight = 17.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CornerRecommendedTag(
    selected: Boolean,
    accentBlue: Color,
    modifier: Modifier = Modifier,
) {
    val tagBg by animateColorAsState(
        if (selected) Color(0x26FFFFFF) else Color(0xFFE6EEFF),
        animationSpec = tween(150),
        label = "recTagBg"
    )
    Row(
        modifier
            .clip(RoundedCornerShape(bottomStart = 9.dp))
            .background(tagBg)
            .padding(start = 8.dp, end = 9.dp, top = 2.5.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Canvas(Modifier.size(8.dp)) {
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
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = if (selected) Color.White else accentBlue,
            fontWeight = FontWeight.SemiBold,
        )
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
        val dragRatio = (dragOffsetPx / maxSlidePx).coerceIn(0f, 1f)
        val scrimAlpha = (0.36f * enterAnim.value * (1f - dragRatio)).coerceIn(0f, 0.40f)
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
            // 约 78% 屏高：顶部留足单手可点遮罩区，无顶部菜单与章节分类，直接杂志留白精排全文阅读
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.78f)
                    .offset { IntOffset(0, sheetTranslateY.roundToInt()) }
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color.White)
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
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDCE0E9))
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
        val dragRatio = (dragOffsetPx / maxSlidePx).coerceIn(0f, 1f)
        val scrimAlpha = (0.36f * enterAnim.value * (1f - dragRatio)).coerceIn(0f, 0.40f)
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
                    .fillMaxHeight(0.78f)
                    .offset { IntOffset(0, sheetTranslateY.roundToInt()) }
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color.White)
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
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDCE0E9))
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
