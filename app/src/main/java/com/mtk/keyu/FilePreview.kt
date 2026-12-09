package com.mtk.keyu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class PreviewKind { MARKDOWN, HTML, PDF, CSV, JSON, CODE_OR_TEXT, EXTERNAL }

internal fun detectPreviewKind(name: String, mime: String): PreviewKind {
    val ext = name.substringAfterLast('.', "").lowercase()
    val m = mime.lowercase()
    return when {
        ext in setOf("md", "markdown", "mdx") || m == "text/markdown" -> PreviewKind.MARKDOWN
        ext in setOf("html", "htm", "svg") || m == "text/html" || m == "image/svg+xml" -> PreviewKind.HTML
        ext == "pdf" || m == "application/pdf" -> PreviewKind.PDF
        ext in setOf("csv", "tsv") || m == "text/csv" || m == "text/tab-separated-values" -> PreviewKind.CSV
        ext == "json" || m == "application/json" -> PreviewKind.JSON
        ext in setOf(
            "txt", "log", "yaml", "yml", "toml", "xml", "ini", "conf", "cfg", "properties", "env",
            "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "dart", "go", "rs", "swift",
            "c", "cc", "cpp", "h", "hpp", "cs", "rb", "php", "sh", "bash", "zsh", "sql",
            "css", "scss", "less", "gradle", "diff", "patch", "dockerfile", "makefile", "proto"
        ) || m.startsWith("text/") || m.contains("xml") || m.contains("yaml") -> PreviewKind.CODE_OR_TEXT
        else -> PreviewKind.EXTERNAL
    }
}

internal fun fileBadgeText(name: String, kind: PreviewKind): String {
    val ext = name.substringAfterLast('.', "").uppercase().take(4)
    return when (kind) {
        PreviewKind.MARKDOWN -> "MD"
        PreviewKind.HTML -> if (ext == "SVG") "SVG" else "HTML"
        PreviewKind.PDF -> "PDF"
        PreviewKind.CSV -> if (ext == "TSV") "TSV" else "CSV"
        PreviewKind.JSON -> "JSON"
        PreviewKind.CODE_OR_TEXT -> ext.ifEmpty { "TXT" }
        PreviewKind.EXTERNAL -> ext.ifEmpty { "FILE" }
    }
}

internal fun fileBadgeColors(kind: PreviewKind): Pair<Color, Color> = when (kind) {
    PreviewKind.MARKDOWN -> Brand.LavenderSoft to Brand.Navy
    PreviewKind.HTML -> Color(0xFFFFF4E5) to Color(0xFFB26A00)
    PreviewKind.PDF -> Color(0xFFFDECEA) to Brand.Danger
    PreviewKind.CSV -> Brand.SuccessSoft to Brand.Success
    PreviewKind.JSON -> Color(0xFFEFF3FF) to Color(0xFF3355CC)
    PreviewKind.CODE_OR_TEXT -> Color(0xFFF1F3F7) to Brand.InkSoft
    PreviewKind.EXTERNAL -> Color(0xFFF1F3F7) to Brand.Muted
}

/**
 * 通用应用内文件预览器：
 * - Markdown（.md）：完整富内容渲染（标题/表格/Mermaid/HTML/代码/多图）+ 源码切换；
 * - HTML / SVG：沙箱 WebView 交互预览（支持缩放）+ 源码切换；
 * - PDF：Android 原生 PdfRenderer 逐页高清浏览；
 * - CSV / TSV：自动对齐表格预览 + 原文切换；
 * - JSON / 代码 / 日志 / 纯文本：JSON 自动美化缩进、带行号等宽阅读、自由选词与一键复制。
 */
@Composable
fun FilePreviewDialog(api: Api, att: Att, file: File, kind: PreviewKind, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var showSource by remember(file.absolutePath) { mutableStateOf(false) }
    var textContent by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var truncated by remember(file.absolutePath) { mutableStateOf(false) }
    var loadError by remember(file.absolutePath) { mutableStateOf("") }

    val supportsToggle = kind in setOf(PreviewKind.MARKDOWN, PreviewKind.HTML, PreviewKind.CSV)
    val isTextKind = kind != PreviewKind.PDF

    LaunchedEffect(file.absolutePath, kind) {
        if (!isTextKind) return@LaunchedEffect
        io {
            val maxBytes = 1024 * 1024 // 单文件预览上限 1MB，超大文件截断防卡顿
            val len = file.length()
            val bytes = if (len > maxBytes) {
                truncated = true
                file.inputStream().use { ins ->
                    val buf = ByteArray(maxBytes)
                    var off = 0
                    while (off < maxBytes) {
                        val n = ins.read(buf, off, maxBytes - off)
                        if (n <= 0) break
                        off += n
                    }
                    buf.copyOf(off)
                }
            } else {
                file.readBytes()
            }
            val raw = bytes.toString(Charsets.UTF_8)
            if (kind == PreviewKind.JSON) {
                val t = raw.trim()
                runCatching {
                    when {
                        t.startsWith("{") -> JSONObject(t).toString(2)
                        t.startsWith("[") -> JSONArray(t).toString(2)
                        else -> raw
                    }
                }.getOrDefault(raw)
            } else raw
        }.onSuccess { textContent = it }
            .onFailure { loadError = it.message ?: "读取文件失败" }
    }

    val view = LocalView.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1400); copied = false } }
    LaunchedEffect(AppState.openIssueReq.value) {
        if (AppState.openIssueReq.value != null) onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
      Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .systemBarsPadding()
        ) {
            // 原生顶栏：← 返回玻璃岛 · 文件名 · 操作玻璃岛（全部收敛为图标）
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .shadow(2.5.dp, CircleShape, ambientColor = Color(0x121B2550), spotColor = Color(0x181B2550))
                        .liquidGlassOverlay(CircleShape, 18.dp, LiquidGlassTone.LIGHT)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        att.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (truncated) {
                        Text("仅预览前 1 MB", fontSize = 11.sp, color = Brand.Subtle, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier
                        .height(36.dp)
                        .shadow(2.5.dp, CircleShape, ambientColor = Color(0x121B2550), spotColor = Color(0x181B2550))
                        .liquidGlassOverlay(CircleShape, 18.dp, LiquidGlassTone.LIGHT)
                        .clip(CircleShape)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (supportsToggle) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable {
                                    view.tickHaptic()
                                    showSource = !showSource
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AppIcons.CodeBrackets(if (showSource) Brand.Navy else Brand.InkSoft, 17.dp)
                        }
                    }
                    if (isTextKind && textContent != null) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable {
                                    view.tickHaptic()
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText(att.name, textContent))
                                    copied = true
                                    AppState.showToast("已复制")
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (copied) AppIcons.Check(Brand.Success, 16.dp) else AppIcons.CopyDoc(Brand.InkSoft, 17.dp)
                        }
                    }
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable {
                                view.tickHaptic()
                                if (!Installer.openFile(ctx, file, att.type)) {
                                    AppState.showToast("没有可打开的应用", MicroToastIcon.INFO)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AppIcons.ShareOut(Brand.InkSoft, 18.dp)
                    }
                }
            }
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loadError.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(loadError, color = Brand.Danger, fontSize = 13.sp)
                    }
                    kind == PreviewKind.PDF -> PdfPreviewBody(file)
                    textContent == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.Lavender)
                    }
                    kind == PreviewKind.MARKDOWN && !showSource -> {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            SelectionContainer {
                                Markdown(textContent!!, api = api)
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                    kind == PreviewKind.HTML && !showSource -> {
                        val doc = remember(textContent) { wrapHtmlDocument(textContent!!) }
                        AndroidView(
                            factory = { c ->
                                WebView(c).apply {
                                    setBackgroundColor(AColor.WHITE)
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = false
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        javaScriptCanOpenWindowsAutomatically = false
                                        setSupportMultipleWindows(false)
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        setSupportZoom(true)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                            val u = request.url ?: return true
                                            val scheme = u.scheme?.lowercase().orEmpty()
                                            if ((scheme == "http" || scheme == "https" || scheme == "mailto") &&
                                                !u.host.equals("multica.local", ignoreCase = true)
                                            ) {
                                                InAppLinkRouter.open(u.toString())
                                            }
                                            return true
                                        }
                                    }
                                    loadDataWithBaseURL("https://multica.local/", doc, "text/html", "utf-8", null)
                                }
                            },
                            onRelease = { runCatching { it.destroy() } },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    kind == PreviewKind.CSV && !showSource -> {
                        CsvTablePreview(textContent!!, delimiter = if (att.name.endsWith(".tsv", true)) '\t' else ',')
                    }
                    else -> {
                        CodeOrTextPreview(textContent!!)
                    }
                }
            }
        }
        MicroToastHost()
      }
    }
}

@Composable
private fun CodeOrTextPreview(text: String) {
    val lines = remember(text) { text.lines() }
    val hScroll = rememberScrollState()
    SelectionContainer {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .background(Color(0xFFFAFAFC)),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            itemsIndexed(lines) { idx, line ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                        .padding(horizontal = 12.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        "${idx + 1}".padStart(4, ' '),
                        fontSize = 11.5.sp,
                        lineHeight = 19.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Brand.Subtle
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        line,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Brand.Ink
                    )
                }
            }
        }
    }
}

@Composable
private fun CsvTablePreview(raw: String, delimiter: Char) {
    val rows = remember(raw, delimiter) {
        parseDelimitedRows(raw, delimiter).take(500)
    }
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("空表格", fontSize = 13.sp, color = Brand.Subtle)
        }
        return
    }
    val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
    val hScroll = rememberScrollState()
    SelectionContainer {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .background(Color.White),
            contentPadding = PaddingValues(12.dp)
        ) {
            itemsIndexed(rows) { rIdx, row ->
                val isHeader = rIdx == 0
                Row(
                    Modifier
                        .horizontalScroll(hScroll)
                        .background(if (isHeader) Brand.Surface else if (rIdx % 2 == 0) Color(0xFFFAFAFC) else Color.White)
                        .border(0.4.dp, Brand.Border)
                ) {
                    for (c in 0 until colCount) {
                        val cell = row.getOrNull(c).orEmpty()
                        Text(
                            cell,
                            fontSize = 12.5.sp,
                            fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                            color = Brand.Ink,
                            modifier = Modifier
                                .widthIn(min = 84.dp, max = 220.dp)
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun parseDelimitedRows(raw: String, sep: Char): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val curRow = mutableListOf<String>()
    val curCell = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        when {
            inQuotes -> {
                if (ch == '"' && i + 1 < raw.length && raw[i + 1] == '"') {
                    curCell.append('"'); i++
                } else if (ch == '"') {
                    inQuotes = false
                } else {
                    curCell.append(ch)
                }
            }
            ch == '"' -> inQuotes = true
            ch == sep -> { curRow.add(curCell.toString().trim()); curCell.clear() }
            ch == '\r' -> {}
            ch == '\n' -> {
                curRow.add(curCell.toString().trim()); curCell.clear()
                if (curRow.any { it.isNotEmpty() }) rows.add(curRow.toList())
                curRow.clear()
            }
            else -> curCell.append(ch)
        }
        i++
    }
    if (curCell.isNotEmpty() || curRow.isNotEmpty()) {
        curRow.add(curCell.toString().trim())
        if (curRow.any { it.isNotEmpty() }) rows.add(curRow.toList())
    }
    return rows
}

@Composable
private fun PdfPreviewBody(file: File) {
    var pages by remember(file.absolutePath) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var totalPages by remember(file.absolutePath) { mutableIntStateOf(0) }
    var error by remember(file.absolutePath) { mutableStateOf("") }

    LaunchedEffect(file.absolutePath) {
        io {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount
                    totalPages = count
                    val maxRender = count.coerceAtMost(30)
                    val out = ArrayList<ImageBitmap>(maxRender)
                    for (idx in 0 until maxRender) {
                        renderer.openPage(idx).use { page ->
                            val scale = (1080f / page.width.coerceAtLeast(1)).coerceIn(1f, 2.2f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            out.add(bmp.asImageBitmap())
                        }
                    }
                    out
                }
            }
        }.onSuccess { pages = it }
            .onFailure { error = it.message ?: "PDF 渲染失败" }
    }

    when {
        error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(error, color = Brand.Danger, fontSize = 13.sp)
        }
        pages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.Lavender)
        }
        else -> LazyColumn(
            Modifier
                .fillMaxSize()
                .background(Brand.SurfaceAlt),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(pages) { idx, bmp ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(0.5.dp, Brand.Border, RoundedCornerShape(8.dp))
                ) {
                    Image(
                        bmp,
                        contentDescription = "第 ${idx + 1} 页",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "${idx + 1} / $totalPages",
                        fontSize = 10.5.sp,
                        color = Brand.Subtle,
                        modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            if (totalPages > pages.size) {
                item {
                    Text(
                        "当前已预览前 ${pages.size} 页（共 $totalPages 页），可用右上角外部应用查看全部",
                        fontSize = 11.5.sp,
                        color = Brand.Muted,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                }
            }
        }
    }
}
