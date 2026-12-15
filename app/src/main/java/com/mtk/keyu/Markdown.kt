package com.mtk.keyu

import androidx.compose.ui.graphics.graphicsLayer
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

// ───────────────────────── 解析 ─────────────────────────

internal sealed class MdBlock {
    data class Code(val lang: String, val title: String?, val text: String, val closed: Boolean) : MdBlock()
    data class Table(val aligns: List<TextAlign>, val headers: List<String>, val rows: List<List<String>>, val source: String) : MdBlock()
    data class Quote(val lines: List<String>) : MdBlock()
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class ListItem(val indent: Int, val bullet: String, val text: String, val checked: Boolean? = null) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class Gallery(val items: List<MediaRef>) : MdBlock()
    data class Video(val ref: MediaRef) : MdBlock()
    data class Audio(val ref: MediaRef) : MdBlock()
    data class ApkLink(val label: String, val url: String) : MdBlock()
    data class PgyerLink(val label: String, val url: String) : MdBlock()
    data class InlineApkProbe(val label: String, val url: String) : MdBlock()
    data class SmartLink(val label: String, val url: String) : MdBlock()
    data class FileCard(val name: String, val url: String) : MdBlock()
    data class RawHtml(val html: String) : MdBlock()
    data object Divider : MdBlock()
}

private val FILE_CARD_LINE = Regex("^!file\\[((?:\\\\.|[^\\]\\\\])*)]\\(([^)\\s]+)\\)$")
private val IMG_TOKEN = Regex("!\\[([^\\]]*)]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)")
private val HTML_IMG = Regex("<img\\b[^>]*\\bsrc=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)
private val HTML_VIDEO = Regex("<video\\b[^>]*?(?:\\bsrc=[\"']([^\"']+)[\"'])?[^>]*>(?:.*?<source\\b[^>]*\\bsrc=[\"']([^\"']+)[\"'])?", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val LINK_LINE = Regex("^\\[([^\\]]+)]\\(([^)\\s]+)\\)$")
private val BARE_URL_LINE = Regex("^<?(https?://\\S+?)>?$")
private val DELIM_CELL = Regex("^:?-{1,}:?$")
private val RAW_HTML_START = Regex("^<(div|table|details|section|article|svg|figure|iframe|canvas|style|form|center)\\b", RegexOption.IGNORE_CASE)

private fun nameFromUrl(url: String) = url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/').ifEmpty { "附件" }

/** 按 GFM 规则拆一行表格：去掉首尾竖线，`\|` 和行内代码里的竖线不算分隔。 */
private fun splitRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
    val cells = mutableListOf<String>()
    val cur = StringBuilder()
    var inCode = false
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        when {
            ch == '\\' && i + 1 < s.length && s[i + 1] == '|' -> { cur.append('|'); i++ }
            ch == '`' -> { inCode = !inCode; cur.append(ch) }
            ch == '|' && !inCode -> { cells.add(cur.toString().trim()); cur.clear() }
            else -> cur.append(ch)
        }
        i++
    }
    cells.add(cur.toString().trim())
    return cells
}

private fun isDelimRow(line: String): Boolean {
    if (!line.contains('-')) return false
    val cells = splitRow(line)
    return cells.isNotEmpty() && cells.all { DELIM_CELL.matches(it.replace(" ", "")) } && (line.contains('|') || cells.size > 1)
}

/** 一行若只由媒体/文件/下载链接组成，转为对应原生块；否则 null。 */
private fun mediaOnlyLine(t: String): List<MdBlock>? {
    FILE_CARD_LINE.find(t)?.let { m ->
        val name = m.groupValues[1].replace(Regex("\\\\(.)"), "$1")
        val url = m.groupValues[2]
        return listOf(
            when {
                looksLikeImage(name) || looksLikeImage(url) -> MdBlock.Gallery(listOf(MediaRef(url, name)))
                looksLikeVideo(name) || looksLikeVideo(url) -> MdBlock.Video(MediaRef(url, name))
                looksLikeAudio(name) || looksLikeAudio(url) -> MdBlock.Audio(MediaRef(url, name))
                looksLikeApk(name) || looksLikeApk(url) -> MdBlock.ApkLink(name, url)
                else -> MdBlock.FileCard(name, url)
            }
        )
    }
    if (t.startsWith("![")) {
        val tokens = IMG_TOKEN.findAll(t).toList()
        if (tokens.isNotEmpty() && IMG_TOKEN.replace(t, "").isBlank()) {
            return tokens.map { m ->
                val url = m.groupValues[2]
                val name = m.groupValues[1].ifBlank { nameFromUrl(url) }
                if (looksLikeVideo(url)) MdBlock.Video(MediaRef(url, name)) else MdBlock.Gallery(listOf(MediaRef(url, name)))
            }
        }
    }
    if (t.startsWith("<img", true)) {
        val tokens = HTML_IMG.findAll(t).toList()
        if (tokens.isNotEmpty() && HTML_IMG.replace(t, "").replace(Regex("</?(p|br|div|center)\\s*/?>", RegexOption.IGNORE_CASE), "").isBlank()) {
            return tokens.map { MdBlock.Gallery(listOf(MediaRef(it.groupValues[1], nameFromUrl(it.groupValues[1])))) }
        }
    }
    if (t.startsWith("<video", true)) {
        HTML_VIDEO.find(t)?.let { m ->
            val src = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (src.isNotEmpty()) return listOf(MdBlock.Video(MediaRef(src, nameFromUrl(src))))
        }
    }
    LINK_LINE.find(t)?.let { m ->
        val label = cleanInlineLinkLabel(m.groupValues[1])
        val url = m.groupValues[2].trim()
        val canHandle = (isWebUrl(url) && !url.startsWith("mailto:", true)) || url.startsWith("/api/attachments/", true)
        if (canHandle) {
            when {
                looksLikeApkLink(label, url) -> return listOf(MdBlock.ApkLink(label, url))
                isPgyerAppUrl(url) -> return listOf(MdBlock.PgyerLink(label, url))
                looksLikeVideo(url) -> return listOf(MdBlock.Video(MediaRef(url, label)))
                looksLikeImage(url) -> return listOf(MdBlock.Gallery(listOf(MediaRef(url, label))))
                looksLikeAudio(url) -> return listOf(MdBlock.Audio(MediaRef(url, label)))
                looksLikeBinaryPreviewFileUrl(url) || looksLikeDownloadFile(url) ->
                    return listOf(MdBlock.FileCard(label.ifBlank { nameFromUrl(url) }, url))
                looksLikeAmbiguousTextFileUrl(url) || shouldAutoProbeStandaloneLink(label, url) ->
                    return listOf(MdBlock.SmartLink(label, url))
            }
        }
    }
    BARE_URL_LINE.find(t)?.let { m ->
        val url = m.groupValues[1].trim()
        when {
            looksLikeApk(url) -> return listOf(MdBlock.ApkLink(nameFromUrl(url), url))
            isPgyerAppUrl(url) -> return listOf(MdBlock.PgyerLink(nameFromUrl(url), url))
            looksLikeVideo(url) -> return listOf(MdBlock.Video(MediaRef(url, nameFromUrl(url))))
            looksLikeImage(url) -> return listOf(MdBlock.Gallery(listOf(MediaRef(url, nameFromUrl(url)))))
            looksLikeAudio(url) -> return listOf(MdBlock.Audio(MediaRef(url, nameFromUrl(url))))
            looksLikeBinaryPreviewFileUrl(url) || looksLikeDownloadFile(url) ->
                return listOf(MdBlock.FileCard(nameFromUrl(url), url))
            looksLikeAmbiguousTextFileUrl(url) || shouldAutoProbeStandaloneLink("", url) ->
                return listOf(MdBlock.SmartLink(url, url))
        }
    }
    return null
}

internal fun parseMarkdown(raw: String): List<MdBlock> {
    val lines = raw.replace("\r", "").lines()
    val out = mutableListOf<MdBlock>()
    fun addMedia(b: MdBlock) {
        val last = out.lastOrNull()
        if (b is MdBlock.Gallery && last is MdBlock.Gallery) out[out.lastIndex] = MdBlock.Gallery(last.items + b.items)
        else out.add(b)
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        val fence = Regex("^(`{3,}|~{3,})\\s*([^\\s`]*)\\s*(.*)$").find(trimmed)
        when {
            fence != null -> {
                val marker = fence.groupValues[1]
                val lang = fence.groupValues[2].lowercase()
                val title = Regex("title=[\"']([^\"']*)[\"']").find(fence.groupValues[3])?.groupValues?.get(1)
                val buf = mutableListOf<String>()
                i++
                var closed = false
                while (i < lines.size) {
                    val t = lines[i].trim()
                    if (t.startsWith(marker.take(3)) && t.trimStart(marker[0]).isBlank() && t.length >= marker.length) { closed = true; i++; break }
                    buf.add(lines[i]); i++
                }
                out.add(MdBlock.Code(lang, title, buf.joinToString("\n"), closed))
            }
            trimmed.isEmpty() -> i++
            // 表格：表头行 + 分隔行（GFM），或者老格式的纯竖线行
            trimmed.contains('|') && i + 1 < lines.size && isDelimRow(lines[i + 1]) -> {
                val src = mutableListOf(lines[i], lines[i + 1])
                val headers = splitRow(trimmed)
                val aligns = splitRow(lines[i + 1]).map { c ->
                    val cc = c.replace(" ", "")
                    when {
                        cc.startsWith(":") && cc.endsWith(":") -> TextAlign.Center
                        cc.endsWith(":") -> TextAlign.End
                        else -> TextAlign.Start
                    }
                }
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    src.add(lines[i]); rows.add(splitRow(lines[i])); i++
                }
                out.add(MdBlock.Table(aligns, headers, rows, src.joinToString("\n")))
            }
            trimmed.startsWith("|") && trimmed.count { it == '|' } >= 2 -> {
                val src = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith("|")) { src.add(lines[i].trim()); i++ }
                val parsed = src.filterNot { isDelimRow(it) }.map { splitRow(it) }
                if (parsed.isNotEmpty()) out.add(MdBlock.Table(emptyList(), parsed.first(), parsed.drop(1), src.joinToString("\n")))
            }
            trimmed.startsWith(">") -> {
                val qLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    qLines.add(lines[i].trim().removePrefix(">").removePrefix(" ").trimStart('>').trim()); i++
                }
                out.add(MdBlock.Quote(qLines))
            }
            trimmed.matches(Regex("^(-\\s*){3,}$|^(\\*\\s*){3,}$|^(_\\s*){3,}$")) -> { out.add(MdBlock.Divider); i++ }
            trimmed.matches(Regex("^#{1,6}\\s+.*")) -> {
                val level = trimmed.takeWhile { it == '#' }.length
                out.add(MdBlock.Heading(level, trimmed.drop(level).trim().trimEnd('#').trim())); i++
            }
            Regex("^([-*+]|\\d+[.)])\\s+.*").matches(trimmed) -> {
                val indent = (line.length - line.trimStart().length) / 2
                val m = Regex("^([-*+]|\\d+[.)])\\s+(.*)").find(trimmed)!!
                val marker = m.groupValues[1]
                var text = m.groupValues[2]
                var checked: Boolean? = null
                Regex("^\\[([ xX])]\\s+(.*)").find(text)?.let { t -> checked = t.groupValues[1] != " "; text = t.groupValues[2] }
                val bullet = if (marker[0].isDigit()) marker.replace(')', '.') else "•"
                val media = mediaOnlyLine(text.trim())
                if (media != null) media.forEach { addMedia(it) }
                else out.add(MdBlock.ListItem(indent.coerceAtMost(4), bullet, text, checked))
                i++
            }
            RAW_HTML_START.containsMatchIn(trimmed) -> {
                val buf = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank()) { buf.add(lines[i]); i++ }
                out.add(MdBlock.RawHtml(buf.joinToString("\n")))
            }
            else -> {
                val media = mediaOnlyLine(trimmed)
                if (media != null) {
                    media.forEach { addMedia(it) }
                    i++
                } else {
                    // 段落：连续非空行合并（软换行保留成换行，和聊天里的书写习惯一致）
                    val buf = mutableListOf(trimmed)
                    i++
                    while (i < lines.size) {
                        val t = lines[i].trim()
                        if (t.isEmpty() || t.startsWith("```") || t.startsWith("~~~") || t.startsWith(">") || Regex("^#{1,6}\\s").containsMatchIn(t) ||
                            t.matches(Regex("^(-\\s*){3,}$|^(\\*\\s*){3,}$|^(_\\s*){3,}$")) ||
                            t.startsWith("|") || Regex("^([-*+]|\\d+[.)])\\s+").containsMatchIn(t) || mediaOnlyLine(t) != null ||
                            RAW_HTML_START.containsMatchIn(t) || (t.contains('|') && i + 1 < lines.size && isDelimRow(lines[i + 1]))
                        ) break
                        buf.add(t); i++
                    }
                    out.add(MdBlock.Paragraph(buf.joinToString("\n")))
                }
            }
        }
    }
    return out
}

// ───────────────────────── 渲染 ─────────────────────────

private val sharedApiLock = Any()
@Volatile private var sharedApi: Api? = null

@Composable
private fun rememberFallbackApi(): Api {
    val ctx = LocalContext.current.applicationContext
    return remember {
        sharedApi ?: synchronized(sharedApiLock) {
            sharedApi ?: Api(ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)).also { sharedApi = it }
        }
    }
}

/**
 * 消息富内容渲染（对齐 Multica 网页端 + Codex 移动端）：标题、列表/任务清单、引用、代码块（复制）、
 * 对齐表格（左右滑动/全屏/复制）、图片组（九宫格 + 全屏滑动浏览）、视频卡片、文件卡片、
 * ```html 网页预览与 ```mermaid 流程图（仅在代码块闭合后升级，流式输出时不闪）。
 */
@Composable
fun Markdown(
    text: String,
    modifier: Modifier = Modifier,
    api: Api? = null,
    atts: List<Att> = emptyList(),
    reveal: Boolean = false,
) {
    val realApi = api ?: rememberFallbackApi()
    val blocks = remember(text) {
        MarkdownCache.get(text) ?: parseMarkdown(text).also { MarkdownCache.put(text, it) }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEachIndexed { i, block ->
            if (reveal) RevealBlock(i) { MdBlockView(block, realApi, atts) }
            else MdBlockView(block, realApi, atts)
        }
    }
}

/** 新回复按块依次淡入并轻微上移：每块间隔 90ms，第 6 块之后同时出现，整条 0.6 秒内出完。 */
@Composable
private fun RevealBlock(index: Int, content: @Composable () -> Unit) {
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(90L * index.coerceAtMost(5))
        progress.animateTo(1f, androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * with(density) { 6.dp.toPx() }
    }) { content() }
}

internal val LocalSuppressInlineApkCards = compositionLocalOf { false }

internal sealed class InlineApkTarget {
    abstract val dedupKey: String
    data class DirectApk(val label: String, val url: String, override val dedupKey: String) : InlineApkTarget()
    data class Pgyer(val label: String, val url: String, override val dedupKey: String) : InlineApkTarget()
    data class ProbeCandidate(val label: String, val url: String, override val dedupKey: String) : InlineApkTarget()
}

private val INLINE_CODE_SPAN_RE = Regex("`[^`]*`")
private val MULTICA_ATT_PATH_RE = Regex("/api/attachments/([0-9a-fA-F-]{36})/(?:download|thumbnail)")
private val INLINE_LINK_OR_URL_RE = Regex(
    "!file\\[((?:\\\\.|[^\\]\\\\])*)]\\(\\s*<?([^)\\s>]+)>?\\)" +
        "|(?<!!)\\[((?:\\\\.|\\[[^\\]]*]|[^\\[\\]])+)]\\(\\s*<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\s*\\)" +
        "|(?<![\\w(\\[<\"'=])(https?://[^\\s<>()\\[\\]\"'，。、；（）【】《》：“”！？]+)"
)

internal fun cleanInlineLinkLabel(raw: String): String =
    raw.trim()
        .removeSurrounding("***")
        .removeSurrounding("**")
        .removeSurrounding("__")
        .removeSurrounding("*")
        .removeSurrounding("`")
        .replace(Regex("\\\\([\\[\\]()])"), "$1")
        .trim()

/**
 * 从段落、列表项、引用块或表格单元格文本中按出现顺序提取去重后的行内 APK / 蒲公英安装目标：
 * - 自动忽略反引号行内代码（避免文档示例误挂安装包卡片）；
 * - 兼容 Markdown 链接、HTML `<a>` 标签、`!file[...]`、站内 `/api/attachments/...`、裸 URL 及网关下载候选链接。
 */
internal fun extractInlineApkTargets(rawText: String, atts: List<Att> = emptyList()): List<InlineApkTarget> {
    if (rawText.isBlank()) return emptyList()
    val fastMayHaveLink = rawText.contains("http://", ignoreCase = true) ||
        rawText.contains("https://", ignoreCase = true) ||
        rawText.contains("/api/attachments/", ignoreCase = true) ||
        rawText.contains("<a ", ignoreCase = true)
    if (!fastMayHaveLink) return emptyList()

    val normalized = normalizeInlineHtml(INLINE_CODE_SPAN_RE.replace(rawText, " "))
    val seen = LinkedHashSet<String>()
    val out = mutableListOf<InlineApkTarget>()

    INLINE_LINK_OR_URL_RE.findAll(normalized).forEach { m ->
        val rawLabel: String
        val rawUrl: String
        when {
            m.groups[2] != null -> {
                rawLabel = m.groupValues[1]
                rawUrl = m.groupValues[2]
            }
            m.groups[4] != null -> {
                rawLabel = m.groupValues[3]
                rawUrl = m.groupValues[4]
            }
            else -> {
                rawLabel = ""
                rawUrl = m.groupValues[5].trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '）', '。', '，', '；')
            }
        }
        val label = cleanInlineLinkLabel(rawLabel)
        val url = rawUrl.trim()
        if (url.isEmpty()) return@forEach

        val attId = MULTICA_ATT_PATH_RE.find(url)?.groupValues?.get(1)
        if (attId != null) {
            val att = atts.firstOrNull { it.id == attId }
            val isApkAtt = att?.name?.endsWith(".apk", ignoreCase = true) ?: looksLikeApkLink(label, url)
            if (isApkAtt) {
                val key = "att:${attId.lowercase()}"
                if (seen.add(key)) {
                    out.add(InlineApkTarget.DirectApk(label.ifBlank { att?.name ?: nameFromUrl(url) }, url, key))
                }
            }
            return@forEach
        }

        val shortcut = extractPgyerShortcut(url)?.lowercase()
        if (shortcut != null) {
            val key = "pgyer:$shortcut"
            if (seen.add(key)) {
                out.add(InlineApkTarget.Pgyer(label, url, key))
            }
            return@forEach
        }

        if ((url.startsWith("http://", true) || url.startsWith("https://", true)) && looksLikeApkLink(label, url)) {
            val key = "apk:$url"
            if (seen.add(key)) {
                out.add(InlineApkTarget.DirectApk(label, url, key))
            }
            return@forEach
        }

        if (label.isNotEmpty() && shouldProbeInlineApkCandidate(label, url)) {
            val key = "probe:$url"
            if (seen.add(key)) {
                out.add(InlineApkTarget.ProbeCandidate(label, url, key))
            }
        }
    }
    return out
}

internal fun extractBlockInlineApkTargets(block: MdBlock, atts: List<Att> = emptyList()): List<InlineApkTarget> =
    when (block) {
        is MdBlock.Paragraph -> extractInlineApkTargets(block.text, atts)
        is MdBlock.ListItem -> extractInlineApkTargets(block.text, atts)
        is MdBlock.Quote -> extractInlineApkTargets(block.lines.joinToString("\n"), atts)
        is MdBlock.Table -> extractInlineApkTargets(block.rows.flatten().joinToString("\n"), atts)
        else -> emptyList()
    }

internal fun containsInlineApkOrPgyer(rawText: String, atts: List<Att> = emptyList()): Boolean =
    extractInlineApkTargets(rawText, atts).any { it is InlineApkTarget.DirectApk || it is InlineApkTarget.Pgyer }

@Composable
internal fun InlineApkTargetCards(targets: List<InlineApkTarget>, api: Api, atts: List<Att>) {
    if (targets.isEmpty() || LocalSuppressInlineApkCards.current) return
    targets.forEach { t ->
        when (t) {
            is InlineApkTarget.DirectApk -> {
                val id = api.attachmentIdOf(t.url)
                if (id != null) {
                    val att = atts.firstOrNull { it.id == id }
                        ?: Att(id, t.label.ifBlank { nameFromUrl(t.url) }, "application/vnd.android.package-archive", 0L)
                    ApkCard(api, att)
                } else {
                    UrlApkCard(api = api, url = t.url, label = t.label)
                }
            }
            is InlineApkTarget.Pgyer -> PgyerApkCard(api = api, url = t.url, label = t.label)
            is InlineApkTarget.ProbeCandidate -> InlineProbedApkCard(api = api, url = t.url, label = t.label)
        }
    }
}

@Composable
internal fun MdBlockView(block: MdBlock, api: Api, atts: List<Att>) {
    when (block) {
        is MdBlock.Code -> when {
            block.closed && (block.lang == "html" || block.lang == "mermaid") && block.text.isNotBlank() ->
                RichFenceCard(block.lang, block.text, block.title)
            else -> CodeBlock(block)
        }
        is MdBlock.RawHtml -> RichFenceCard("html", block.html, null)
        is MdBlock.Table -> {
            val inlineApks = remember(block.rows, atts) { extractBlockInlineApkTargets(block, atts) }
            if (inlineApks.isEmpty()) {
                MdTable(block)
            } else {
                Column {
                    MdTable(block)
                    InlineApkTargetCards(inlineApks, api, atts)
                }
            }
        }
        is MdBlock.Gallery -> MediaGallery(api, block.items)
        is MdBlock.Video -> VideoCard(api, block.ref)
        is MdBlock.Audio -> AudioCard(api, block.ref.url, block.ref.name)
        is MdBlock.ApkLink -> {
            val id = api.attachmentIdOf(block.url)
            if (id != null) {
                val att = atts.firstOrNull { it.id == id } ?: Att(id, block.label.ifBlank { nameFromUrl(block.url) }, "application/vnd.android.package-archive", 0L)
                ApkCard(api, att)
            } else {
                UrlApkCard(api, block.url, block.label)
            }
        }
        is MdBlock.PgyerLink -> PgyerApkCard(api = api, url = block.url, label = block.label)
        is MdBlock.InlineApkProbe -> InlineProbedApkCard(api = api, url = block.url, label = block.label)
        is MdBlock.SmartLink -> SmartLinkBlock(api, block.url, block.label)
        is MdBlock.FileCard -> {
            val id = api.attachmentIdOf(block.url)
            if (id != null) {
                val att = atts.firstOrNull { it.id == id } ?: Att(id, block.name, "", 0L)
                if (att.name.endsWith(".apk", true)) ApkCard(api, att) else FileAttachmentCard(api, att)
            } else {
                if (looksLikeApk(block.name) || looksLikeApk(block.url)) UrlApkCard(api, block.url, block.name)
                else UrlFileCard(api, block.url, block.name)
            }
        }
        is MdBlock.Quote -> {
            val inlineApks = remember(block.lines, atts) { extractBlockInlineApkTargets(block, atts) }
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF6F7FA))
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Box(
                        Modifier
                            .width(2.5.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(Brand.Navy.copy(alpha = 0.28f))
                    )
                    Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        block.lines.forEach { ql -> PillText(inline(ql), color = Color(0xFF4C5364), fontSize = 14.5.sp, lineHeight = 21.sp) }
                    }
                }
                InlineApkTargetCards(inlineApks, api, atts)
            }
        }
        is MdBlock.Heading -> PillText(
            inline(block.text), fontWeight = FontWeight.Bold, color = Brand.Ink,
            fontSize = when (block.level) { 1 -> 19.sp; 2 -> 17.sp; else -> 15.5.sp },
            lineHeight = 24.sp, modifier = Modifier.padding(top = 6.dp)
        )
        is MdBlock.ListItem -> {
            val inlineApks = remember(block.text, atts) { extractInlineApkTargets(block.text, atts) }
            Column(Modifier.padding(start = (block.indent * 16).dp)) {
                Row {
                    when (block.checked) {
                        null -> Text(
                            if (block.bullet == "•" && block.indent > 0) "◦ " else "${block.bullet} ",
                            fontSize = 15.sp, lineHeight = 23.sp, color = Brand.Navy, fontWeight = FontWeight.SemiBold
                        )
                        else -> Box(
                            Modifier.padding(top = 4.dp, end = 8.dp).size(15.dp).clip(RoundedCornerShape(4.dp))
                                .background(if (block.checked) Brand.Navy else Color.White)
                                .border(1.2.dp, if (block.checked) Brand.Navy else Brand.Subtle, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.Center
                        ) { if (block.checked) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(11.dp)) }
                    }
                    PillText(
                        inline(block.text), fontSize = 15.sp, lineHeight = 23.sp,
                        color = if (block.checked == true) Brand.Muted else Brand.InkSoft,
                        textDecoration = if (block.checked == true) TextDecoration.LineThrough else null
                    )
                }
                InlineApkTargetCards(inlineApks, api, atts)
            }
        }
        is MdBlock.Divider -> HorizontalDivider(color = Brand.Border, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))
        is MdBlock.Paragraph -> {
            val inlineApks = remember(block.text, atts) { extractInlineApkTargets(block.text, atts) }
            if (inlineApks.isEmpty()) {
                PillText(inline(block.text), fontSize = 15.sp, lineHeight = 23.sp, color = Brand.InkSoft)
            } else {
                Column {
                    PillText(inline(block.text), fontSize = 15.sp, lineHeight = 23.sp, color = Brand.InkSoft)
                    InlineApkTargetCards(inlineApks, api, atts)
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var codeCopied by remember(block.text) { mutableStateOf(false) }
    LaunchedEffect(codeCopied) { if (codeCopied) { delay(1400); codeCopied = false } }
    val langLabel = (block.title ?: block.lang).trim().takeUnless { it.equals("code", true) || it.equals("text", true) || it.equals("txt", true) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF6F7FA))
            .border(0.6.dp, Color(0x0E141822), RoundedCornerShape(14.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                langLabel.orEmpty(),
                fontSize = 11.sp,
                color = Brand.Subtle,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val tint = if (codeCopied) Brand.Navy else Color(0xFF8E96A8)
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (codeCopied) Brand.LavenderSoft else Color.Transparent)
                    .clickable {
                        view.tickHaptic()
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", block.text))
                        codeCopied = true
                        AppState.showToast("已复制")
                    },
                contentAlignment = Alignment.Center
            ) {
                if (codeCopied) AppIcons.Check(tint, 14.dp) else AppIcons.CopyDoc(tint, 14.5.dp)
            }
        }
        val codeHScroll = rememberScrollState()
        Text(
            block.text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            color = Brand.InkSoft,
            modifier = Modifier
                .fillMaxWidth()
                .claimHorizontalGestures(enabled = codeHScroll.maxValue > 0)
                .horizontalScroll(codeHScroll)
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)
        )
    }
}

// ───────────────────────── 表格 ─────────────────────────

private class TableGeo { var colX = IntArray(0); var rowY = IntArray(0) }

/** 表格卡片：所有行共用同一套列宽（按全表最宽内容测量，单列上限可设），窄表铺满气泡宽度，宽表左右滑动。 */
@Composable
private fun MdTable(t: MdBlock.Table) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var full by remember(t.source) { mutableStateOf(false) }
    var copied by remember(t.source) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    val shape = RoundedCornerShape(14.dp)
    val colCount = maxOf(t.headers.size, t.rows.maxOfOrNull { it.size } ?: 0)

    Box(Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .border(0.7.dp, Color(0xFFEAECEF), shape)
        ) {
            val avail = maxWidth
            val tableHScroll = rememberScrollState()
            Box(
                Modifier
                    .claimHorizontalGestures(enabled = tableHScroll.maxValue > 0)
                    .horizontalScroll(tableHScroll)
            ) {
                // 宽表把最后一列加宽，给全屏按钮让位；底色与分隔线随列一起延伸到边缘
                TableGrid(t, maxCell = 220.dp, minTotal = avail, overflowTrailing = 40.dp)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(7.dp)
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xF2FFFFFF))
                .border(0.6.dp, Brand.Border, RoundedCornerShape(8.dp))
                .clickable {
                    view.tickHaptic()
                    full = true
                },
            contentAlignment = Alignment.Center
        ) {
            AppIcons.Expand(Brand.InkSoft, 14.dp)
        }
    }
    if (full) {
        Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            LightDialogSystemBars()
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().background(Color.White)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { full = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
                        }
                        Text(
                            "表格",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${t.rows.size} × $colCount",
                            style = TextStyle(fontSize = 12.sp, color = Brand.Subtle, fontFeatureSettings = "tnum")
                        )
                        Spacer(Modifier.width(8.dp))
                        val copyTint = if (copied) Brand.Navy else Brand.Ink
                        IconButton(
                            onClick = {
                                view.tickHaptic()
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("table", t.source))
                                copied = true
                                AppState.showToast("已复制表格")
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            if (copied) AppIcons.Check(copyTint, 16.dp) else AppIcons.CopyDoc(copyTint, 18.dp)
                        }
                    }
                    HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp)) {
                        val avail = maxWidth
                        Box(Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                            Box(Modifier.clip(shape).border(0.8.dp, Brand.Border, shape)) { TableGrid(t, maxCell = 340.dp, minTotal = avail - 2.dp) }
                        }
                    }
                }
                MicroToastHost()
            }
        }
    }
}

@Composable
private fun TableGrid(t: MdBlock.Table, maxCell: Dp, minTotal: Dp, overflowTrailing: Dp = 0.dp) {
    val colCount = maxOf(t.headers.size, t.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    val all = remember(t) { listOf(t.headers) + t.rows }
    val geo = remember(t) { TableGeo() }
    Layout(
        content = {
            all.forEachIndexed { r, row ->
                for (c in 0 until colCount) {
                    PillText(
                        inline(row.getOrElse(c) { "" }),
                        fontSize = 13.sp, lineHeight = 19.sp,
                        fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (r == 0) Brand.Navy else Brand.InkSoft,
                        textAlign = t.aligns.getOrElse(c) { TextAlign.Start },
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                    )
                }
            }
        },
        modifier = Modifier.drawBehind {
            if (geo.rowY.size < 2) return@drawBehind
            val w = size.width
            drawRect(Brand.LavenderSoft, Offset(0f, 0f), Size(w, geo.rowY[1].toFloat()))
            for (r in 1 until geo.rowY.size - 1) {
                val top = geo.rowY[r].toFloat()
                val h = (geo.rowY[r + 1] - geo.rowY[r]).toFloat()
                if (r % 2 == 0) drawRect(Brand.SurfaceAlt, Offset(0f, top), Size(w, h))
                drawLine(Brand.Border, Offset(0f, top), Offset(w, top), strokeWidth = 1.dp.toPx())
            }
            for (c in 1 until geo.colX.size - 1) {
                val x = geo.colX[c].toFloat()
                drawLine(Color(0xFFEFF1F5), Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.7.dp.toPx())
            }
        }
    ) { measurables, _ ->
        val minW = 64.dp.roundToPx()
        val maxW = maxCell.roundToPx()
        val colW = IntArray(colCount) { minW }
        measurables.forEachIndexed { i, m ->
            val c = i % colCount
            colW[c] = maxOf(colW[c], minOf(m.maxIntrinsicWidth(Constraints.Infinity), maxW))
        }
        val target = minTotal.roundToPx()
        val sum = colW.sum()
        if (sum < target) {
            val extra = target - sum
            for (c in 0 until colCount) colW[c] += extra / colCount + if (c < extra % colCount) 1 else 0
        } else if (sum > target) {
            colW[colCount - 1] += overflowTrailing.roundToPx()
        }
        val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(colW[i % colCount])) }
        val rowsN = placeables.size / colCount
        val rowY = IntArray(rowsN + 1)
        for (r in 0 until rowsN) {
            var h = 0
            for (c in 0 until colCount) h = maxOf(h, placeables[r * colCount + c].height)
            rowY[r + 1] = rowY[r] + h
        }
        val colX = IntArray(colCount + 1)
        for (c in 0 until colCount) colX[c + 1] = colX[c] + colW[c]
        geo.colX = colX; geo.rowY = rowY
        layout(colX[colCount], rowY[rowsN]) {
            placeables.forEachIndexed { i, p -> p.place(colX[i % colCount], rowY[i / colCount]) }
        }
    }
}

// ───────────────────────── 行内 ─────────────────────────

private val INLINE_RE = Regex(
    "\\*\\*\\*(.+?)\\*\\*\\*" +                      // 1 粗斜体
        "|\\*\\*(.+?)\\*\\*|__(.+?)__" +              // 2,3 粗体
        "|`([^`]+)`" +                                 // 4 行内代码
        "|~~(.+?)~~" +                                 // 5 删除线
        "|!\\[([^\\]]*)]\\(([^)\\s]+)[^)]*\\)" +       // 6,7 行内图片
        "|\\[([^\\]]+)]\\(([^)\\s]+)[^)]*\\)" +        // 8,9 链接
        "|(?<![\\w*])\\*([^*\\n]+)\\*(?!\\*)" +       // 10 斜体
        "|(?<![\\w(\\[<\"'=])(https?://[^\\s<>()\\[\\]\"'，。、；（）【】《》：“”！？]+[^\\s<>()\\[\\]\"'，。、；（）【】《》：“”！？.,;:!?])" // 11 裸网址
)

/** 常见行内 HTML 标签转成 Markdown 等价写法；未知标签原样保留（避免误吞 List<String> 之类的文字）。 */
private fun normalizeInlineHtml(s: String): String {
    if (!s.contains('<')) return s
    var x = s
    x = x.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    x = x.replace(Regex("<(b|strong)>(.*?)</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "**$2**")
    x = x.replace(Regex("<(i|em)>(.*?)</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "*$2*")
    x = x.replace(Regex("<(code|kbd)>(.*?)</\\1>", RegexOption.IGNORE_CASE), "`$2`")
    x = x.replace(Regex("<(s|del|strike)>(.*?)</\\1>", RegexOption.IGNORE_CASE), "~~$2~~")
    x = x.replace(Regex("<a\\s+[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", RegexOption.IGNORE_CASE), "[$2]($1)")
    x = x.replace(Regex("</?(span|u|sup|sub|small|mark|font|p|center|ins|abbr)(\\s[^>]*)?>", RegexOption.IGNORE_CASE), "")
    x = x.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&quot;", "\"")
    return x
}

private fun isWebUrl(u: String) = u.startsWith("http://", true) || u.startsWith("https://", true) || u.startsWith("mailto:", true)

/** 直接绑定应用内路由监听：彻底绕过 Dialog / ModalBottomSheet 子窗口覆盖 LocalUriHandler 导致跳外部浏览器的问题。 */
private fun inAppUrlLink(url: String, linkStyle: SpanStyle): LinkAnnotation.Url =
    LinkAnnotation.Url(
        url = url,
        styles = TextLinkStyles(style = linkStyle),
        linkInteractionListener = LinkInteractionListener { InAppLinkRouter.open(url) }
    )

private val issueRefRegexCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()

internal fun issueIdentifierRegex(prefix: String): Regex? {
    val clean = prefix.trim().uppercase()
    if (clean.isEmpty() || !clean.all { it.isLetterOrDigit() }) return null
    return issueRefRegexCache.getOrPut(clean) {
        Regex(
            "(?<![A-Za-z0-9_/-])(${Regex.escape(clean)}-\\d{1,7})(?![A-Za-z0-9_-])",
            if (clean.length >= 2) setOf(RegexOption.IGNORE_CASE) else emptySet()
        )
    }
}

internal const val PILL_BG_TAG = "pill_bg"

internal val ISSUE_CHIP_STYLE = SpanStyle(
    color = Brand.Navy,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

/**
 * 带真正圆角胶囊底色的富文本渲染器：
 * 通过 [PILL_BG_TAG] 字符串注解在 `drawBehind` 阶段按行段精准绘制圆角胶囊，
 * 彻底消除 `SpanStyle(background = ...)` 产生的直角矩形块，同时完整保留文字选择、点击链接与自然宽度。
 */
@Composable
internal fun PillText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
) {
    val hasPills = remember(text) { text.getStringAnnotations(PILL_BG_TAG, 0, text.length).isNotEmpty() }
    if (!hasPills) {
        Text(
            text = text,
            modifier = modifier,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            textDecoration = textDecoration,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
        )
        return
    }
    var layoutResult by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = lineHeight,
        textDecoration = textDecoration,
        textAlign = textAlign,
        overflow = overflow,
        maxLines = maxLines,
        onTextLayout = { layoutResult = it },
        modifier = modifier.drawBehind {
            val lr = layoutResult ?: return@drawBehind
            val totalLen = text.length
            if (totalLen == 0) return@drawBehind
            val pills = text.getStringAnnotations(PILL_BG_TAG, 0, totalLen)
            if (pills.isEmpty()) return@drawBehind
            val vInset = 1.6.dp.toPx()
            for (ann in pills) {
                val s = ann.start.coerceIn(0, totalLen - 1)
                val e = (ann.end - 1).coerceIn(s, totalLen - 1)
                val (bgColor, radiusDp) = when (ann.item) {
                    "mention" -> Brand.AtPillBg to 7.dp
                    "issue" -> Color(0xFFEAEFFD) to 6.dp
                    "issue_bubble" -> Color(0xFFE0EAFF) to 6.dp
                    "code" -> Color(0xFFEDF0F7) to 5.dp
                    else -> Brand.AtPillBg to 6.dp
                }
                val radiusPx = radiusDp.toPx()
                val firstLine = lr.getLineForOffset(s)
                val lastLine = lr.getLineForOffset(e)
                for (line in firstLine..lastLine) {
                    if (line >= lr.lineCount) break
                    val segStart = if (line == firstLine) s else lr.getLineStart(line)
                    val segEnd = if (line == lastLine) e else (lr.getLineEnd(line, visibleEnd = true) - 1).coerceAtLeast(segStart)
                    if (segStart > segEnd || segStart >= totalLen || segEnd >= totalLen) continue
                    val bStart = lr.getBoundingBox(segStart)
                    val bEnd = lr.getBoundingBox(segEnd)
                    val left = minOf(bStart.left, bEnd.left)
                    val right = maxOf(bStart.right, bEnd.right)
                    val top = lr.getLineTop(line) + vInset
                    val bottom = (lr.getLineBottom(line) - vInset).coerceAtLeast(top + 4f)
                    if (right > left) {
                        drawRoundRect(
                            color = bgColor,
                            topLeft = Offset(left, top),
                            size = Size(right - left, bottom - top),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                    }
                }
            }
        }
    )
}

internal fun AnnotatedString.Builder.appendPlainWithIssueRefs(
    segment: String,
    issuePrefix: String,
    chipStyle: SpanStyle = ISSUE_CHIP_STYLE,
    pillKind: String = "issue",
) {
    if (segment.isEmpty()) return
    val re = issueIdentifierRegex(issuePrefix)
    if (re == null || !segment.contains('-')) {
        append(segment)
        return
    }
    var last = 0
    re.findAll(segment).forEach { m ->
        if (m.range.first > last) append(segment.substring(last, m.range.first))
        val normalized = m.groupValues[1].uppercase()
        val url = "mention://issue/$normalized"
        val startIdx = length
        withLink(
            LinkAnnotation.Clickable(
                tag = url,
                styles = TextLinkStyles(style = chipStyle),
                linkInteractionListener = LinkInteractionListener { InAppLinkRouter.open(url, normalized) }
            )
        ) {
            append("\u202F$normalized\u202F")
        }
        addStringAnnotation(PILL_BG_TAG, pillKind, startIdx, length)
        last = m.range.last + 1
    }
    if (last < segment.length) append(segment.substring(last))
}

internal fun inline(
    src: String,
    issuePrefix: String = AppState.workspaceIssuePrefix.value,
    autoIssueRefs: Boolean = true,
): AnnotatedString = buildAnnotatedString {
    val s = normalizeInlineHtml(src)
    val linkStyle = SpanStyle(color = Brand.Navy, textDecoration = TextDecoration.Underline)
    val activePrefix = if (autoIssueRefs) issuePrefix else ""
    var i = 0
    INLINE_RE.findAll(s).forEach { m ->
        appendPlainWithIssueRefs(s.substring(i, m.range.first), activePrefix)
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Italic, color = Brand.Ink)) {
                appendPlainWithIssueRefs(g[1], activePrefix)
            }
            g[2].isNotEmpty() || g[3].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Brand.Ink)) {
                append(inline(g[2].ifEmpty { g[3] }, issuePrefix = issuePrefix, autoIssueRefs = autoIssueRefs))
            }
            g[4].isNotEmpty() -> {
                val startIdx = length
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, color = Brand.Navy)) {
                    append("\u202F${g[4]}\u202F")
                }
                addStringAnnotation(PILL_BG_TAG, "code", startIdx, length)
            }
            g[5].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = Brand.Muted)) { append(g[5]) }
            g[7].isNotEmpty() -> {
                val label = "［图片${if (g[6].isNotEmpty()) "：" + g[6] else ""}］"
                if (isWebUrl(g[7])) withLink(inAppUrlLink(g[7], linkStyle)) { append(label) }
                else withStyle(SpanStyle(color = Brand.Muted)) { append(label) }
            }
            g[9].isNotEmpty() -> {
                val url = g[9].trim()
                if (url.startsWith("mention://", true)) {
                    val isIssueRef = url.startsWith("mention://issue/", true)
                    val isEntityRef = isIssueRef ||
                        url.startsWith("mention://doc/", true) ||
                        url.startsWith("mention://project/", true)
                    val label = g[8].let { if (it.startsWith("@") || isEntityRef) it else "@$it" }
                    val mentionStyle = if (isIssueRef) {
                        ISSUE_CHIP_STYLE
                    } else {
                        SpanStyle(
                            color = Brand.AtPillFg,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    val startIdx = length
                    if (isIssueRef) {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = url,
                                styles = TextLinkStyles(style = mentionStyle),
                                linkInteractionListener = LinkInteractionListener { InAppLinkRouter.open(url, label) }
                            )
                        ) { append("\u202F$label\u202F") }
                        addStringAnnotation(PILL_BG_TAG, "issue", startIdx, length)
                    } else {
                        withStyle(mentionStyle) { append("\u202F$label\u202F") }
                        addStringAnnotation(PILL_BG_TAG, "mention", startIdx, length)
                    }
                } else if (isWebUrl(url)) withLink(inAppUrlLink(url, linkStyle)) {
                    append(inline(g[8], issuePrefix = issuePrefix, autoIssueRefs = false))
                }
                else withStyle(linkStyle) { append(g[8]) }
            }
            g[10].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendPlainWithIssueRefs(g[10], activePrefix)
            }
            g[11].isNotEmpty() -> withLink(inAppUrlLink(g[11], linkStyle)) { append(g[11]) }
        }
        i = m.range.last + 1
    }
    appendPlainWithIssueRefs(s.substring(i), activePrefix)
}
