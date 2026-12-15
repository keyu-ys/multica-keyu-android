package com.mtk.keyu

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** 富内容里的一张图 / 一段视频：url 可以是站内附件地址（/api/attachments/<id>/download）或外链。 */
data class MediaRef(val url: String, val name: String)

private val IMAGE_EXT = Regex("\\.(png|jpe?g|gif|webp|bmp|heic|heif|avif|svg)(\\?.*)?$", RegexOption.IGNORE_CASE)
private val VIDEO_EXT = Regex("\\.(mp4|mov|m4v|webm|3gp|mkv)(\\?.*)?$", RegexOption.IGNORE_CASE)

fun looksLikeImage(nameOrUrl: String) = IMAGE_EXT.containsMatchIn(nameOrUrl.substringBefore('#'))
fun looksLikeVideo(nameOrUrl: String) = VIDEO_EXT.containsMatchIn(nameOrUrl.substringBefore('#'))
fun Att.isVideo() = type.startsWith("video/") || looksLikeVideo(name)
fun Att.toMediaRef() = MediaRef("/api/attachments/$id/download", name)

private val videoPosters = mutableMapOf<String, ImageBitmap?>()

/** 带内存+磁盘二级缓存的图片加载状态（离线可读、重启秒开）。 */
@Composable
private fun rememberMediaBitmap(api: Api, url: String, full: Boolean): Pair<ImageBitmap?, Boolean> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bmp by remember(url, full) { mutableStateOf(MediaCache.getMemoryAny(url, full)) }
    var failed by remember(url, full) { mutableStateOf(false) }
    LaunchedEffect(url, full) {
        if (MediaCache.getMemory(url, full) == null) {
            io {
                MediaCache.loadBlocking(ctx, url, full = full, maxSide = if (full) 2400 else 900) {
                    api.mediaBytes(url, preferFull = full)
                }
            }
                .onSuccess { bmp = it; failed = false }
                .onFailure { if (bmp == null) failed = true }
        }
    }
    return bmp to failed
}

/**
 * 消息里的图片组（仿 Codex / 微信）：1 张按原比例大图，2 张并排，4 张 2×2，其余 3 列九宫格，
 * 超过 9 张在最后一格显示 +N；点开进入可左右滑动、双指缩放的全屏浏览。
 */
@Composable
fun MediaGallery(api: Api, items: List<MediaRef>, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    var viewerStart by remember(items) { mutableStateOf<Int?>(null) }
    val shape = RoundedCornerShape(10.dp)
    if (items.size == 1) {
        GalleryCell(api, items[0], Modifier.widthIn(max = 260.dp).heightIn(min = 60.dp, max = 340.dp), shape, single = true) { viewerStart = 0 }
    } else {
        val cols = when (items.size) { 2, 4 -> 2; else -> 3 }
        val cell: Dp = if (cols == 2) 128.dp else 88.dp
        val shown = items.take(9)
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.chunked(cols).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEachIndexed { c, ref ->
                        val idx = r * cols + c
                        Box {
                            GalleryCell(api, ref, Modifier.size(cell), shape, single = false) { viewerStart = idx }
                            if (idx == 8 && items.size > 9) {
                                Box(
                                    Modifier.matchParentSize().clip(shape).background(Color(0x88000000)),
                                    contentAlignment = Alignment.Center
                                ) { Text("+${items.size - 9}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
        }
    }
    viewerStart?.let { start ->
        GalleryViewer(api, items, start) { viewerStart = null }
    }
}

@Composable
private fun GalleryCell(api: Api, ref: MediaRef, modifier: Modifier, shape: RoundedCornerShape, single: Boolean, onClick: () -> Unit) {
    val (bmp, failed) = rememberMediaBitmap(api, ref.url, full = false)
    when {
        bmp != null -> Image(
            bmp, ref.name,
            modifier
                .then(if (single) Modifier.aspectRatio((bmp.width.toFloat() / bmp.height.coerceAtLeast(1)).coerceIn(0.4f, 3f), matchHeightConstraintsFirst = false) else Modifier)
                .clip(shape)
                .border(0.6.dp, Brand.Border, shape)
                .clickable(onClick = onClick),
            contentScale = if (single) ContentScale.Fit else ContentScale.Crop
        )
        failed -> Box(
            (if (single) Modifier.size(180.dp, 110.dp) else modifier).clip(shape).background(Brand.Surface).border(0.6.dp, Brand.Border, shape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Text("图片加载失败", fontSize = 11.5.sp, color = Brand.Muted) }
        else -> Box(
            (if (single) Modifier.size(180.dp, 120.dp) else modifier).clip(shape).background(Brand.Surface),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Brand.Lavender) }
    }
}

private data class ExportedImage(
    val bytes: ByteArray,
    val mime: String,
    val fileName: String,
)

/** 提取可保存/分享的标准图片字节（SVG 自动高分辨率光栅化为 PNG，保证相册与微信等第三方 App 正常识别）。 */
private fun prepareExportImage(ctx: Context, api: Api, ref: MediaRef): ExportedImage {
    val raw = MediaCache.loadRawBytes(ctx, ref.url, full = true) {
        api.mediaBytes(ref.url, preferFull = true)
    }
    val baseName = ref.name.substringAfterLast('/').substringBefore('?')
        .replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_")
        .ifBlank { "multica_${System.currentTimeMillis()}" }

    if (MediaCache.looksLikeSvg(raw) || baseName.endsWith(".svg", ignoreCase = true)) {
        val bmp = MediaCache.decodeBitmapOrSvg(raw, 1440) ?: error("无法渲染 SVG 图片")
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val stem = baseName.replace(Regex("\\.svg$", RegexOption.IGNORE_CASE), "")
        return ExportedImage(baos.toByteArray(), "image/png", "$stem.png")
    }

    val (mime, ext) = when {
        raw.size >= 8 && raw[0] == 0x89.toByte() && raw[1] == 0x50.toByte() -> "image/png" to "png"
        raw.size >= 6 && raw[0] == 0x47.toByte() && raw[1] == 0x49.toByte() -> "image/gif" to "gif"
        raw.size >= 12 && raw[0] == 0x52.toByte() && raw[8] == 0x57.toByte() -> "image/webp" to "webp"
        else -> "image/jpeg" to "jpg"
    }
    val finalName = if (baseName.contains('.')) baseName else "$baseName.$ext"
    return ExportedImage(raw, mime, finalName)
}

/** 保存图片到系统相册 Pictures/Multica（minSdk 29+ 走 MediaStore 无需额外存储权限）。 */
private fun saveImageToGallery(ctx: Context, api: Api, ref: MediaRef) {
    val exp = prepareExportImage(ctx, api, ref)
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, exp.fileName)
        put(MediaStore.Images.Media.MIME_TYPE, exp.mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Multica")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("无法写入系统相册")
    try {
        resolver.openOutputStream(uri)?.use { it.write(exp.bytes) } ?: error("相册写入流打开失败")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    } catch (e: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
    }
}

/** 导出原图到 FileProvider 并唤起系统分享面板，支持微信/飞书/邮件等任意软件接收图片。 */
private fun shareImageToOtherApps(ctx: Context, api: Api, ref: MediaRef): Intent {
    val exp = prepareExportImage(ctx, api, ref)
    val dir = File(ctx.cacheDir, "files/share").apply { mkdirs() }
    val outFile = File(dir, exp.fileName)
    outFile.writeBytes(exp.bytes)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", outFile)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = exp.mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(exp.fileName, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, "分享图片").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

private data class ExportedVideo(
    val file: File,
    val mime: String,
    val fileName: String,
)

private fun videoMimeAndExt(nameOrUrl: String): Pair<String, String> =
    when (nameOrUrl.substringBefore('#').substringBefore('?').substringAfterLast('.', "").lowercase()) {
        "mov" -> "video/quicktime" to "mov"
        "webm" -> "video/webm" to "webm"
        "3gp" -> "video/3gpp" to "3gp"
        "mkv" -> "video/x-matroska" to "mkv"
        "m4v" -> "video/mp4" to "m4v"
        else -> "video/mp4" to "mp4"
    }

private fun shortUrlHash(url: String): String = runCatching {
    MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray())
        .take(8)
        .joinToString("") { "%02x".format(it) }
}.getOrElse { url.hashCode().toUInt().toString(16) }

private fun pruneVideoShareCache(root: File, keepDir: File) {
    val dirs = root.listFiles()
        ?.filter { it.isDirectory && it.name != keepDir.name }
        ?.sortedBy { it.lastModified() }
        ?: return
    val sizeOf: (File) -> Long = { dir ->
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
    var count = dirs.size
    var totalBytes = dirs.sumOf(sizeOf)
    val maxBytes = 200L * 1024L * 1024L
    for (dir in dirs) {
        if (count <= 8 && totalBytes <= maxBytes) break
        totalBytes -= sizeOf(dir)
        count--
        runCatching { dir.deleteRecursively() }
    }
}

/** 准备本地可读的原始视频文件（流式下载 + 同源复用，避免大视频 OOM）。 */
private fun prepareLocalVideoFile(
    ctx: Context,
    api: Api,
    ref: MediaRef,
    onCall: ((okhttp3.Call) -> Unit)? = null,
    onProgress: (Float) -> Unit = {},
): ExportedVideo {
    val baseName = ref.name.substringAfterLast('/').substringBefore('#').substringBefore('?')
        .replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_")
        .ifBlank { "multica_video_${System.currentTimeMillis()}" }
    val (mime, ext) = videoMimeAndExt(if (looksLikeVideo(ref.name)) ref.name else ref.url)
    val finalName = if (looksLikeVideo(baseName)) baseName else "$baseName.$ext"

    val shareRoot = File(ctx.cacheDir, "files/video_share").apply { mkdirs() }
    val subDir = File(shareRoot, shortUrlHash(ref.url)).apply { mkdirs() }
    val outFile = File(subDir, finalName)

    if (ref.url.startsWith("file://", ignoreCase = true)) {
        val srcPath = Uri.parse(ref.url).path ?: error("本地视频路径无效")
        val src = File(srcPath)
        if (!src.exists() || src.length() <= 0L) error("本地视频文件不存在")
        val filesRoot = File(ctx.cacheDir, "files").canonicalPath
        if (src.canonicalPath.startsWith(filesRoot)) {
            onProgress(1f)
            return ExportedVideo(src, mime, finalName)
        }
        if (!outFile.exists() || outFile.length() != src.length()) {
            src.inputStream().use { input ->
                outFile.outputStream().use { out -> input.copyTo(out, 1 shl 17) }
            }
        }
        onProgress(1f)
        return ExportedVideo(outFile, mime, finalName)
    }

    if (outFile.exists() && outFile.length() > 0L) {
        subDir.setLastModified(System.currentTimeMillis())
        onProgress(1f)
        return ExportedVideo(outFile, mime, finalName)
    }

    pruneVideoShareCache(shareRoot, subDir)
    api.downloadUrl(ref.url, outFile, emptyMap(), onCall = onCall, onProgress = onProgress)
    if (!outFile.exists() || outFile.length() <= 0L) error("视频下载失败")
    subDir.setLastModified(System.currentTimeMillis())
    return ExportedVideo(outFile, mime, finalName)
}

/** 流式保存视频到系统相册 Movies/Multica（minSdk 29+ 走 MediaStore 无需额外存储权限）。 */
private fun saveVideoToGallery(
    ctx: Context,
    api: Api,
    ref: MediaRef,
    onCall: ((okhttp3.Call) -> Unit)? = null,
    onProgress: (Float) -> Unit = {},
) {
    val exp = prepareLocalVideoFile(ctx, api, ref, onCall = onCall, onProgress = onProgress)
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, exp.fileName)
        put(MediaStore.Video.Media.MIME_TYPE, exp.mime)
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Multica")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("无法写入系统相册")
    try {
        exp.file.inputStream().use { input ->
            resolver.openOutputStream(uri)?.use { out -> input.copyTo(out, 1 shl 17) }
                ?: error("相册写入流打开失败")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    } catch (e: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
    }
}

/** 导出原视频到 FileProvider 并唤起系统分享面板，支持微信/飞书/邮件等任意软件接收视频。 */
private fun shareVideoToOtherApps(
    ctx: Context,
    api: Api,
    ref: MediaRef,
    onCall: ((okhttp3.Call) -> Unit)? = null,
    onProgress: (Float) -> Unit = {},
): Intent {
    val exp = prepareLocalVideoFile(ctx, api, ref, onCall = onCall, onProgress = onProgress)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", exp.file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = exp.mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(exp.fileName, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, "分享视频").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** 全屏图片浏览：左右滑动切换、双指缩放、双击放大/还原、单击退出，底栏支持保存相册与分享到其他软件。 */
@Composable
fun GalleryViewer(api: Api, items: List<MediaRef>, start: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = start.coerceIn(0, items.lastIndex)) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var savedDone by remember(pager.currentPage) { mutableStateOf(false) }
    var viewerToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewerToast) {
        if (viewerToast != null) {
            delay(1800L)
            viewerToast = null
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF08090C))) {
            HorizontalPager(state = pager, userScrollEnabled = !zoomed, modifier = Modifier.fillMaxSize()) { page ->
                ZoomPage(api, items[page], onZoomChange = { if (page == pager.currentPage) zoomed = it }, onTap = onDismiss)
            }

            // 顶栏：页码、文件名与关闭按钮（三段深渐变保护幕 + 轻文字阴影，确保浅色/纯白截图上文件名依然清晰锐利）
            Row(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.00f to Color(0xE00A0C12),
                            0.68f to Color(0x9A0A0C12),
                            1.00f to Color(0x000A0C12)
                        )
                    )
                    .statusBarsPadding().padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val textShadow = androidx.compose.ui.graphics.Shadow(
                    color = Color(0xB8000000),
                    offset = androidx.compose.ui.geometry.Offset(0f, 1.5f),
                    blurRadius = 4f
                )
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    if (items.size > 1) {
                        Text(
                            "${pager.currentPage + 1} / ${items.size}",
                            style = androidx.compose.ui.text.TextStyle(
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                                shadow = textShadow
                            )
                        )
                    }
                    Text(
                        items[pager.currentPage].name,
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            shadow = textShadow
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0xD91A1D24))) {
                    Icon(Icons.Default.Close, "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            // 全屏浏览内置微胶囊提示（Dialog 窗口独立于主页面，避免主页面 Toast 被遮挡）
            AnimatedVisibility(
                visible = viewerToast != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 86.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xEB1C2028))
                        .border(0.7.dp, Color(0x2EFFFFFF), RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        viewerToast.orEmpty(),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // 底栏操作：居中高对比实色双钮（图标 + 2 字短标签，单手大拇指直达）
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xC4000000))))
                    .navigationBarsPadding()
                    .padding(top = 24.dp, bottom = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                val curRef = items[pager.currentPage]
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GalleryActionPill(
                        label = if (savedDone) "已存" else "保存",
                        busy = saving,
                        onClick = {
                            if (saving) return@GalleryActionPill
                            view.tickHaptic()
                            saving = true
                            scope.launch {
                                io { saveImageToGallery(ctx, api, curRef) }
                                    .onSuccess {
                                        savedDone = true
                                        viewerToast = "已保存到相册"
                                    }
                                    .onFailure { e ->
                                        viewerToast = "保存失败：${e.message?.take(24) ?: "请重试"}"
                                    }
                                saving = false
                            }
                        }
                    ) {
                        if (savedDone) {
                            AppIcons.Check(Brand.Lavender, 16.dp)
                        } else {
                            AppIcons.Download(Color.White, 17.dp)
                        }
                    }

                    GalleryActionPill(
                        label = "分享",
                        busy = sharing,
                        onClick = {
                            if (sharing) return@GalleryActionPill
                            view.tickHaptic()
                            sharing = true
                            scope.launch {
                                io { shareImageToOtherApps(ctx, api, curRef) }
                                    .onSuccess { chooser ->
                                        runCatching { ctx.startActivity(chooser) }
                                            .onFailure { viewerToast = "无法打开系统分享" }
                                    }
                                    .onFailure { e ->
                                        viewerToast = "分享失败：${e.message?.take(24) ?: "请重试"}"
                                    }
                                sharing = false
                            }
                        }
                    ) {
                        AppIcons.ShareOut(Color.White, 17.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryActionPill(
    label: String,
    busy: Boolean,
    enabled: Boolean = !busy,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Row(
        Modifier
            .height(42.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xEB1D212A))
            .border(0.75.dp, Color(0x30FFFFFF), RoundedCornerShape(999.dp))
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 1.8.dp,
                color = Color.White
            )
        } else {
            icon()
        }
        Text(
            label,
            color = Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ZoomPage(api: Api, ref: MediaRef, onZoomChange: (Boolean) -> Unit, onTap: () -> Unit) {
    val (bmp, failed) = rememberMediaBitmap(api, ref.url, full = true)
    var scale by remember(ref.url) { mutableFloatStateOf(1f) }
    var offset by remember(ref.url) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale > 1.01f) { onZoomChange(scale > 1.01f) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(ref.url) {
                detectTapGestures(
                    onDoubleTap = { if (scale > 1.2f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                    onTap = { if (scale <= 1.05f) onTap() }
                )
            }
            .pointerInput(ref.url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        val multi = ev.changes.count { it.pressed } > 1
                        if (multi || scale > 1.01f) {
                            scale = (scale * ev.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (scale > 1.01f) offset + ev.calculatePan() else Offset.Zero
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            bmp != null -> Image(
                bmp, ref.name,
                Modifier.fillMaxSize().padding(8.dp).graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                },
                contentScale = ContentScale.Fit
            )
            failed -> Text("图片加载失败", color = Color(0xFFBFC5D2), fontSize = 13.sp)
            else -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.2.dp, color = Color.White)
        }
    }
}

/** 视频卡片：首帧封面 + 播放键 + 时长，点开全屏播放（系统播放器内核，支持拖动进度）。 */
@Composable
fun VideoCard(api: Api, ref: MediaRef, modifier: Modifier = Modifier) {
    var poster by remember(ref.url) { mutableStateOf(videoPosters[ref.url]) }
    var duration by remember(ref.url) { mutableStateOf("") }
    var playing by remember(ref.url) { mutableStateOf(false) }
    LaunchedEffect(ref.url) {
        if (!videoPosters.containsKey(ref.url)) {
            io {
                val (u, h) = api.resolveMedia(ref.url)
                val r = MediaMetadataRetriever()
                try {
                    if (u.startsWith("file://", true)) r.setDataSource(Uri.parse(u).path)
                    else r.setDataSource(u, h)
                    val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val frame = r.getFrameAtTime(0)?.let { bm ->
                        val scale = 720f / maxOf(bm.width, bm.height).coerceAtLeast(1)
                        (if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(bm, (bm.width * scale).toInt(), (bm.height * scale).toInt(), true) else bm).asImageBitmap()
                    }
                    frame to ms
                } finally { runCatching { r.release() } }
            }.onSuccess { (f, ms) ->
                videoPosters[ref.url] = f; poster = f
                if (ms > 0) duration = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
            }.onFailure { videoPosters[ref.url] = null }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    val ratio = poster?.let { (it.width.toFloat() / it.height.coerceAtLeast(1)).coerceIn(0.56f, 1.9f) } ?: (16f / 9f)
    Box(
        modifier
            .then(if (ratio < 1f) Modifier.height(240.dp).aspectRatio(ratio, matchHeightConstraintsFirst = true) else Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(ratio))
            .clip(shape)
            .background(Color(0xFF15171C))
            .clickable { playing = true }
    ) {
        poster?.let { Image(it, ref.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(
            Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape).background(Color(0x99000000)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.PlayArrow, "播放", tint = Color.White, modifier = Modifier.size(30.dp)) }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x66000000)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(ref.name, color = Color.White, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (duration.isNotEmpty()) Text(duration, color = Color.White, fontSize = 11.5.sp)
        }
    }
    if (playing) VideoPlayerDialog(api, ref) { playing = false }
}

private fun formatVideoTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/** 全屏视频播放：自绘极简进度与播控，底栏与图片查看器一致支持保存相册与分享到其他软件。 */
@Composable
fun VideoPlayerDialog(api: Api, ref: MediaRef, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var source by remember(ref.url) { mutableStateOf<Pair<String, Map<String, String>>?>(null) }
    var ready by remember(ref.url) { mutableStateOf(false) }
    var isPlaying by remember(ref.url) { mutableStateOf(false) }
    var durationMs by remember(ref.url) { mutableIntStateOf(0) }
    var positionMs by remember(ref.url) { mutableIntStateOf(0) }
    var scrubbing by remember(ref.url) { mutableStateOf(false) }
    var controlsVisible by remember(ref.url) { mutableStateOf(true) }
    var error by remember(ref.url) { mutableStateOf<String?>(null) }
    var videoViewRef by remember(ref.url) { mutableStateOf<VideoView?>(null) }

    var saving by remember(ref.url) { mutableStateOf(false) }
    var sharing by remember(ref.url) { mutableStateOf(false) }
    var savedDone by remember(ref.url) { mutableStateOf(false) }
    var downloadPct by remember(ref.url) { mutableIntStateOf(-1) }
    var activeCall by remember(ref.url) { mutableStateOf<okhttp3.Call?>(null) }
    var viewerToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ref.url) {
        io { api.resolveMedia(ref.url) }
            .onSuccess { source = it }
            .onFailure { error = "视频地址获取失败" }
    }
    LaunchedEffect(viewerToast) {
        if (viewerToast != null) {
            delay(1800L)
            viewerToast = null
        }
    }
    LaunchedEffect(ready, isPlaying, scrubbing) {
        while (ready && isPlaying && !scrubbing) {
            videoViewRef?.let { v ->
                runCatching {
                    val cur = v.currentPosition.coerceAtLeast(0)
                    positionMs = if (durationMs > 0) cur.coerceAtMost(durationMs) else cur
                }
            }
            delay(200L)
        }
    }
    DisposableEffect(ref.url) {
        onDispose {
            runCatching { activeCall?.cancel() }
            activeCall = null
        }
    }

    fun togglePlayPause() {
        val vv = videoViewRef ?: return
        view.tickHaptic()
        if (isPlaying) {
            runCatching { vv.pause() }
            isPlaying = false
            controlsVisible = true
        } else {
            if (durationMs > 0 && positionMs >= durationMs - 200) {
                runCatching { vv.seekTo(0) }
                positionMs = 0
            }
            runCatching { vv.start() }
            isPlaying = true
        }
    }

    val showChrome = controlsVisible || !isPlaying || saving || sharing || error != null

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF08090C))) {
            source?.let { (u, h) ->
                AndroidView(
                    factory = { c ->
                        val container = FrameLayout(c)
                        val vv = VideoView(c).apply {
                            setOnPreparedListener { mp ->
                                ready = true
                                durationMs = mp.duration.coerceAtLeast(0)
                                mp.isLooping = false
                                start()
                                isPlaying = true
                            }
                            setOnCompletionListener {
                                isPlaying = false
                                if (durationMs > 0) positionMs = durationMs
                                controlsVisible = true
                            }
                            setOnErrorListener { _, _, _ ->
                                isPlaying = false
                                error = "视频无法播放"
                                true
                            }
                            if (u.startsWith("file://", true)) setVideoPath(Uri.parse(u).path)
                            else setVideoURI(Uri.parse(u), h)
                        }
                        videoViewRef = vv
                        container.addView(
                            vv,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                Gravity.CENTER
                            )
                        )
                        container
                    },
                    onRelease = { container ->
                        val vv = (0 until container.childCount).firstNotNullOfOrNull { container.getChildAt(it) as? VideoView }
                        runCatching { vv?.stopPlayback() }
                        videoViewRef = null
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 单击画面切换控件显隐，不与自定义滑块或底部双钮冲突
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { controlsVisible = !controlsVisible }
            )

            if (!ready && error == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 2.4.dp, color = Color.White)
            }
            error?.let {
                Text(it, color = Color(0xFFBFC5D2), fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
            }
            if (ready && !isPlaying && error == null) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(Color(0xB3000000))
                        .border(0.8.dp, Color(0x38FFFFFF), CircleShape)
                        .clickable { togglePlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PlayArrow, "播放", tint = Color.White, modifier = Modifier.size(34.dp))
                }
            }

            // 顶栏：文件名与实色底关闭钮（与全屏图片浏览一致）
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color(0x00000000))))
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        ref.name,
                        color = Color(0xFFD5DAE6),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0xD91A1D24))
                    ) {
                        Icon(Icons.Default.Close, "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // 微胶囊反馈提示（位于播控与双钮上方）
            AnimatedVisibility(
                visible = viewerToast != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 148.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xEB1C2028))
                        .border(0.7.dp, Color(0x2EFFFFFF), RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        viewerToast.orEmpty(),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // 底栏：播放进度条 + 居中「保存 / 分享」实色双钮（视频异常无法播放时仍可保存/分享原始文件）
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xD6000000))))
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (ready && durationMs > 0) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xD91D212A))
                                    .border(0.7.dp, Color(0x2EFFFFFF), CircleShape)
                                    .clickable { togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isPlaying) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Box(Modifier.width(3.dp).height(11.dp).clip(RoundedCornerShape(1.5.dp)).background(Color.White))
                                        Box(Modifier.width(3.dp).height(11.dp).clip(RoundedCornerShape(1.5.dp)).background(Color.White))
                                    }
                                } else {
                                    Icon(Icons.Default.PlayArrow, "播放", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                            Text(
                                formatVideoTime(positionMs),
                                color = Color(0xFFD5DAE6),
                                fontSize = 11.5.sp,
                                modifier = Modifier.widthIn(min = 34.dp)
                            )
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                                onValueChange = { next ->
                                    scrubbing = true
                                    positionMs = next.toInt()
                                },
                                onValueChangeFinished = {
                                    runCatching { videoViewRef?.seekTo(positionMs) }
                                    scrubbing = false
                                },
                                valueRange = 0f..durationMs.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color(0x4DFFFFFF)
                                ),
                                modifier = Modifier.weight(1f).height(26.dp)
                            )
                            Text(
                                formatVideoTime(durationMs),
                                color = Color(0xFFD5DAE6),
                                fontSize = 11.5.sp,
                                modifier = Modifier.widthIn(min = 34.dp)
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val busyAny = saving || sharing
                        val saveLabel = when {
                            saving && downloadPct in 1..99 -> "保存 $downloadPct%"
                            saving -> "保存中"
                            savedDone -> "已存"
                            else -> "保存"
                        }
                        GalleryActionPill(
                            label = saveLabel,
                            busy = saving,
                            enabled = !busyAny,
                            onClick = {
                                if (busyAny) return@GalleryActionPill
                                view.tickHaptic()
                                saving = true
                                downloadPct = -1
                                scope.launch {
                                    io {
                                        saveVideoToGallery(
                                            ctx = ctx,
                                            api = api,
                                            ref = ref,
                                            onCall = { activeCall = it },
                                            onProgress = { p -> if (p >= 0f) downloadPct = (p * 100f).toInt().coerceIn(0, 100) }
                                        )
                                    }
                                        .onSuccess {
                                            savedDone = true
                                            viewerToast = "已保存到相册"
                                        }
                                        .onFailure { e ->
                                            if (e !is java.io.InterruptedIOException) {
                                                viewerToast = "保存失败：${e.message?.take(24) ?: "请重试"}"
                                            }
                                        }
                                    activeCall = null
                                    downloadPct = -1
                                    saving = false
                                }
                            }
                        ) {
                            if (savedDone) {
                                AppIcons.Check(Brand.Lavender, 16.dp)
                            } else {
                                AppIcons.Download(Color.White, 17.dp)
                            }
                        }

                        val shareLabel = when {
                            sharing && downloadPct in 1..99 -> "分享 $downloadPct%"
                            sharing -> "准备中"
                            else -> "分享"
                        }
                        GalleryActionPill(
                            label = shareLabel,
                            busy = sharing,
                            enabled = !busyAny,
                            onClick = {
                                if (busyAny) return@GalleryActionPill
                                view.tickHaptic()
                                sharing = true
                                downloadPct = -1
                                scope.launch {
                                    io {
                                        shareVideoToOtherApps(
                                            ctx = ctx,
                                            api = api,
                                            ref = ref,
                                            onCall = { activeCall = it },
                                            onProgress = { p -> if (p >= 0f) downloadPct = (p * 100f).toInt().coerceIn(0, 100) }
                                        )
                                    }
                                        .onSuccess { chooser ->
                                            runCatching { videoViewRef?.pause() }
                                            isPlaying = false
                                            runCatching { ctx.startActivity(chooser) }
                                                .onFailure { viewerToast = "无法打开系统分享" }
                                        }
                                        .onFailure { e ->
                                            if (e !is java.io.InterruptedIOException) {
                                                viewerToast = "分享失败：${e.message?.take(24) ?: "请重试"}"
                                            }
                                        }
                                    activeCall = null
                                    downloadPct = -1
                                    sharing = false
                                }
                            }
                        ) {
                            AppIcons.ShareOut(Color.White, 17.dp)
                        }
                    }
                }
            }
        }
    }
}
