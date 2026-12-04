package com.mtk.keyu

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

// ============================================================
// 1. 链接类型识别、轻量响应头探测缓存与通用工具
// ============================================================

enum class UrlKind { APK, VIDEO, IMAGE, AUDIO, PREVIEW_FILE, DOWNLOAD_FILE, WEB }

private val AUDIO_EXT_RE = Regex("\\.(mp3|m4a|aac|wav|ogg|flac|opus|amr)(\\?.*)?$", RegexOption.IGNORE_CASE)
private val APK_EXT_RE = Regex("\\.apk(\\?.*)?$", RegexOption.IGNORE_CASE)
private val DOWNLOAD_FILE_EXT_RE = Regex(
    "\\.(zip|rar|7z|tar|gz|tgz|bz2|xz|docx?|xlsx?|pptx?|ipa|hap|dmg|exe|msi|pkg|deb|rpm|bin|iso)(\\?.*)?$",
    RegexOption.IGNORE_CASE
)
private val DOWNLOAD_HINT_URL_RE = Regex("/(download|dl|artifact|artifacts|package|packages|file|files|release|apk)(/|$|\\?)", RegexOption.IGNORE_CASE)
private val DOWNLOAD_HINT_LABEL_RE = Regex("(apk|安装包|下载|正式包|测试包|构建包|附件|录像|视频|音频|录音|pdf|文档|报告)", RegexOption.IGNORE_CASE)

fun looksLikeAudio(nameOrUrl: String): Boolean = AUDIO_EXT_RE.containsMatchIn(nameOrUrl.substringBefore('#'))
fun looksLikeApk(nameOrUrl: String): Boolean = APK_EXT_RE.containsMatchIn(nameOrUrl.substringBefore('#'))
fun looksLikeDownloadFile(nameOrUrl: String): Boolean = DOWNLOAD_FILE_EXT_RE.containsMatchIn(nameOrUrl.substringBefore('#'))

fun looksLikePreviewFileUrl(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#')
    val last = clean.substringAfterLast('/')
    if (!last.contains('.')) return false
    val ext = last.substringAfterLast('.').lowercase()
    // 普通网页 .html/.htm 默认走应用内浏览器，不把普通网页误判为纯文件下载
    if (ext in setOf("html", "htm", "php", "asp", "aspx", "jsp")) return false
    return detectPreviewKind(last, "") != PreviewKind.EXTERNAL
}

/** 独行无后缀链接是否具有下载/媒体特征，值得静默做一次 HEAD 探测以尝试升级原生卡片。 */
fun shouldAutoProbeStandaloneLink(label: String, url: String): Boolean {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
    return DOWNLOAD_HINT_LABEL_RE.containsMatchIn(label) || DOWNLOAD_HINT_URL_RE.containsMatchIn(url)
}

fun classifyUrl(
    url: String,
    label: String = "",
    contentType: String = "",
    dispFileName: String = "",
    treatHtmlAsFile: Boolean = false,
): UrlKind {
    val ct = contentType.substringBefore(';').trim().lowercase()
    val nameCandidate = dispFileName.ifBlank { guessFileNameFromUrl(url) }
    return when {
        ct == "application/vnd.android.package-archive" || looksLikeApk(nameCandidate) || looksLikeApk(url) -> UrlKind.APK
        ct.startsWith("video/") || looksLikeVideo(nameCandidate) || looksLikeVideo(url) -> UrlKind.VIDEO
        ct.startsWith("image/") || looksLikeImage(nameCandidate) || looksLikeImage(url) -> UrlKind.IMAGE
        ct.startsWith("audio/") || looksLikeAudio(nameCandidate) || looksLikeAudio(url) -> UrlKind.AUDIO
        ct in setOf("text/html", "application/xhtml+xml") -> if (treatHtmlAsFile) UrlKind.PREVIEW_FILE else UrlKind.WEB
        ct == "application/pdf" || ct == "text/markdown" || ct == "text/csv" || ct == "application/json" || ct.startsWith("text/") -> UrlKind.PREVIEW_FILE
        looksLikePreviewFileUrl(nameCandidate) || looksLikePreviewFileUrl(url) -> UrlKind.PREVIEW_FILE
        looksLikeDownloadFile(nameCandidate) || looksLikeDownloadFile(url) ||
            ct == "application/octet-stream" || ct == "application/zip" ||
            ct == "application/gzip" || ct.contains("officedocument") ||
            ct == "application/msword" || ct == "application/vnd.ms-excel" ||
            ct == "application/vnd.ms-powerpoint" -> UrlKind.DOWNLOAD_FILE
        dispFileName.isNotBlank() && dispFileName.contains('.') -> {
            if (detectPreviewKind(dispFileName, ct) != PreviewKind.EXTERNAL) UrlKind.PREVIEW_FILE else UrlKind.DOWNLOAD_FILE
        }
        else -> UrlKind.WEB
    }
}

fun guessFileNameFromUrl(rawUrl: String): String {
    val clean = rawUrl.substringBefore('?').substringBefore('#').trimEnd('/')
    val seg = clean.substringAfterLast('/')
    if (seg.isBlank() || seg.equals("download", true)) return ""
    return runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
}

fun hostLabelOfUrl(rawUrl: String): String {
    val u = rawUrl.trim().toHttpUrlOrNull() ?: return ""
    val defaultPort = (u.scheme == "http" && u.port == 80) || (u.scheme == "https" && u.port == 443)
    return if (defaultPort) u.host else "${u.host}:${u.port}"
}

fun urlStableHash(url: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
    return digest.joinToString("") { "%02x".format(it) }.take(20)
}

private fun sanitizeFileName(raw: String, fallback: String = "file"): String =
    raw.substringAfterLast('/').substringBefore('?')
        .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_")
        .trim('_')
        .ifBlank { fallback }

/** URL 探测结果内存缓存（含负缓存，避免列表滑动重复打网）。 */
object LinkProbeCache {
    private val sentinelNull = UrlProbeMeta("", "", "", -1L)
    private val cache = ConcurrentHashMap<String, UrlProbeMeta>()

    fun peek(url: String): Pair<Boolean, UrlProbeMeta?> {
        val hit = cache[url] ?: return false to null
        return true to (if (hit === sentinelNull) null else hit)
    }

    suspend fun probe(api: Api, url: String, timeoutMs: Long = 2000L): UrlProbeMeta? {
        val (found, value) = peek(url)
        if (found) return value
        val fetched = withContext(Dispatchers.IO) { api.probeUrl(url, timeoutMs) }
        cache[url] = fetched ?: sentinelNull
        return fetched
    }
}

/** 识别指向当前 Multica 工作区的任务链接（`/{slug}/issues/{idOrIdent}`），用于直接应用内跳转。 */
private fun parseMulticaIssueRef(api: Api, rawUrl: String): String? {
    val u = rawUrl.trim().toHttpUrlOrNull() ?: return null
    val serverHost = api.server.toHttpUrlOrNull()?.host.orEmpty()
    val ownHost = u.host.equals(serverHost, ignoreCase = true) ||
        (serverHost.equals("api.multica.ai", ignoreCase = true) && u.host.equals("multica.ai", ignoreCase = true))
    if (!ownHost) return null
    val segs = u.pathSegments.filter { it.isNotBlank() }
    val idx = segs.indexOf("issues")
    if (idx < 0 || idx + 1 >= segs.size) return null
    if (idx > 0 && api.slug.isNotEmpty() && !segs[idx - 1].equals(api.slug, ignoreCase = true)) return null
    return segs[idx + 1]
}

private val UUID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

// ============================================================
// 2. 消息流原生媒体/APK/文件链接卡片（纯白克制风，支持任意 HTTP/HTTPS 直链）
// ============================================================

/** 支持任意 HTTP/HTTPS 直链的原生 APK 安装卡（与站内 ApkCard 同款交互，全程应用内下载校验安装）。 */
@Composable
fun UrlApkCard(
    api: Api,
    url: String,
    label: String,
    initialSize: Long = 0L,
    autoStart: Boolean = false,
    extraHeaders: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val installKey = remember(url) { "url_${urlStableHash(url)}" }
    val st = AppState.installs[installKey] ?: AppState.InstallStatus(sizeBytes = initialSize)
    val fileNameHint = remember(url, label) {
        guessFileNameFromUrl(url).takeIf { it.endsWith(".apk", true) }
            ?: label.takeIf { it.isNotBlank() }
            ?: "安装包.apk"
    }
    val host = remember(url) { hostLabelOfUrl(url) }

    fun startInstall() {
        if (!Installer.canInstall(ctx)) {
            AppState.updateInstall(installKey) {
                it.copy(phase = AppState.InstallPhase.ERROR, message = "需开启安装应用权限")
            }
            Installer.openInstallPermissionSettings(ctx)
            return
        }
        AppState.updateInstall(installKey) {
            it.copy(phase = AppState.InstallPhase.DOWNLOADING, progress = 0f, message = "")
        }
        scope.launch {
            val res = io {
                val f = File(ctx.cacheDir, "apks/$installKey.apk")
                if (f.exists() && f.length() >= 1024) {
                    runCatching { f.setLastModified(System.currentTimeMillis()) }
                } else {
                    api.downloadUrl(url, f, extraHeaders) { p ->
                        AppState.updateInstall(installKey) { it.copy(progress = p) }
                    }
                    DownloadCacheCleaner.trimQuotaIfNeeded(ctx.applicationContext)
                }
                AppState.updateInstall(installKey) {
                    it.copy(phase = AppState.InstallPhase.VERIFYING, message = "校验签名…")
                }
                val info = Installer.inspect(ctx, f) ?: run {
                    runCatching { f.delete() }
                    error("不是有效的 APK 安装包")
                }
                val match = Installer.signatureMatchesInstalled(ctx, f, info.pkg)
                if (match == false) error("签名与已装版本不一致，已拦截")
                info to f
            }
            res.onSuccess { (info, f) ->
                Installer.install(ctx, f, installKey, info)
            }.onFailure { e ->
                AppState.updateInstall(installKey) {
                    it.copy(phase = AppState.InstallPhase.ERROR, message = e.message ?: "下载或安装失败")
                }
            }
        }
    }

    LaunchedEffect(url, autoStart) {
        if (autoStart && st.phase == AppState.InstallPhase.IDLE) {
            startInstall()
        }
    }

    Column(
        modifier
            .padding(top = 6.dp)
            .widthIn(max = 316.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(0.8.dp, Brand.Border, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Brand.Surface),
                contentAlignment = Alignment.Center
            ) {
                AppIcons.PackageBox(Brand.Ink, 19.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    st.label.ifEmpty { label.ifBlank { fileNameHint } },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    if (st.version.isNotEmpty()) add("v${st.version.trimStart('v', 'V')}")
                    val sz = Installer.formatSize(if (st.sizeBytes > 0) st.sizeBytes else initialSize)
                    if (sz.isNotEmpty()) add(sz)
                    if (isEmpty() && host.isNotEmpty()) add(host)
                    if (isEmpty()) add("APK")
                }.joinToString(" · ")
                Text(meta, fontSize = 11.5.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            when (st.phase) {
                AppState.InstallPhase.DOWNLOADING -> Text(
                    if (st.progress >= 0) "${(st.progress * 100).toInt()}%" else "…",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy
                )
                AppState.InstallPhase.VERIFYING -> Text("校验中", fontSize = 12.sp, color = Brand.Muted)
                AppState.InstallPhase.AWAITING_CONFIRM -> Text("待确认", fontSize = 12.sp, color = Brand.Navy, fontWeight = FontWeight.Medium)
                AppState.InstallPhase.INSTALLING -> MiniIndigoSpinner(15.dp)
                AppState.InstallPhase.INSTALLED -> OutlinedButton(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(16.dp),
                    onClick = { if (st.pkg.isEmpty() || !Installer.launchApp(ctx, st.pkg)) AppState.showToast("已安装") },
                    modifier = Modifier.height(32.dp)
                ) { Text("打开", fontSize = 12.5.sp, color = Brand.Ink) }
                AppState.InstallPhase.IDLE, AppState.InstallPhase.ERROR -> Button(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(16.dp),
                    onClick = { startInstall() },
                    modifier = Modifier.height(32.dp)
                ) { Text(if (st.phase == AppState.InstallPhase.ERROR) "重试" else "安装", fontSize = 12.5.sp) }
            }
        }

        if (st.phase == AppState.InstallPhase.DOWNLOADING) {
            if (st.progress >= 0f) {
                LinearProgressIndicator(
                    progress = { st.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Brand.Surface
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Brand.Surface
                )
            }
        }
        if (st.message.isNotEmpty()) {
            Text(
                st.message,
                fontSize = 11.5.sp,
                color = if (st.phase == AppState.InstallPhase.ERROR) Brand.Danger else Brand.Muted,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/** 原地极简音频播放条（支持站内附件、外链与本地 file://，自动管理 MediaPlayer 生命周期）。 */
@Composable
fun AudioCard(
    api: Api,
    url: String,
    name: String,
    autoPlay: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember(url) { mutableStateOf<MediaPlayer?>(null) }
    var preparing by remember(url) { mutableStateOf(false) }
    var playing by remember(url) { mutableStateOf(false) }
    var posMs by remember(url) { mutableIntStateOf(0) }
    var durMs by remember(url) { mutableIntStateOf(0) }
    var err by remember(url) { mutableStateOf("") }

    DisposableEffect(url) {
        onDispose {
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
        }
    }

    LaunchedEffect(playing, player) {
        while (playing) {
            val mp = player ?: break
            runCatching {
                posMs = mp.currentPosition
                if (mp.duration > 0) durMs = mp.duration
            }
            delay(250L)
        }
    }

    fun togglePlay() {
        val cur = player
        if (cur != null) {
            runCatching {
                if (playing) {
                    cur.pause()
                    playing = false
                } else {
                    cur.start()
                    playing = true
                }
            }
            return
        }
        if (preparing) return
        preparing = true
        err = ""
        scope.launch {
            val resolved = io { api.resolveMedia(url) }.getOrNull()
            if (resolved == null) {
                preparing = false
                err = "音频地址加载失败"
                return@launch
            }
            val (finalUrl, headers) = resolved
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
            }
            runCatching {
                if (finalUrl.startsWith("file://", true)) {
                    mp.setDataSource(ctx, Uri.parse(finalUrl))
                } else {
                    mp.setDataSource(ctx, Uri.parse(finalUrl), headers)
                }
                mp.setOnPreparedListener {
                    preparing = false
                    durMs = it.duration.coerceAtLeast(0)
                    player = it
                    it.start()
                    playing = true
                }
                mp.setOnCompletionListener {
                    playing = false
                    posMs = 0
                    runCatching { it.seekTo(0) }
                }
                mp.setOnErrorListener { _, _, _ ->
                    preparing = false
                    playing = false
                    err = "音频无法播放"
                    runCatching { mp.release() }
                    player = null
                    true
                }
                mp.prepareAsync()
            }.onFailure {
                preparing = false
                err = "音频无法播放"
                runCatching { mp.release() }
            }
        }
    }

    LaunchedEffect(url, autoPlay) {
        if (autoPlay) togglePlay()
    }

    fun fmtMs(ms: Int): String {
        val sec = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(sec / 60, sec % 60)
    }

    val frac = if (durMs > 0) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
    val displayTitle = name.ifBlank { guessFileNameFromUrl(url).ifBlank { "音频" } }

    Column(
        modifier
            .padding(top = 6.dp)
            .widthIn(max = 304.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Brand.SurfaceAlt)
            .border(0.7.dp, Brand.Border, RoundedCornerShape(13.dp))
            .clickable { togglePlay() }
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Brand.Ink),
                contentAlignment = Alignment.Center
            ) {
                when {
                    preparing -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.8.dp, color = Color.White)
                    playing -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.size(width = 3.dp, height = 11.dp).clip(RoundedCornerShape(1.dp)).background(Color.White))
                        Box(Modifier.size(width = 3.dp, height = 11.dp).clip(RoundedCornerShape(1.dp)).background(Color.White))
                    }
                    else -> Icon(Icons.Default.PlayArrow, "播放", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    displayTitle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFFE0E3EC))
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Brand.Navy)
                    )
                }
            }
            Spacer(Modifier.width(9.dp))
            Text(
                when {
                    durMs > 0 -> if (playing || posMs > 0) "${fmtMs(posMs)}/${fmtMs(durMs)}" else fmtMs(durMs)
                    preparing -> "加载"
                    else -> "音频"
                },
                fontSize = 11.sp,
                color = Brand.Muted
            )
        }
        if (err.isNotEmpty()) {
            Text(err, fontSize = 11.sp, color = Brand.Danger, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

/** 通用 URL 文件卡：支持站内或外链文件，点击应用内下载 → 可预览文档直开 FilePreviewDialog，其他弹浏览器级落地卡。 */
@Composable
fun UrlFileCard(
    api: Api,
    url: String,
    name: String,
    mime: String = "",
    sizeBytes: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val displayName = remember(name, url) { name.ifBlank { guessFileNameFromUrl(url).ifBlank { "文件" } } }
    val previewKind = remember(displayName, mime) { detectPreviewKind(displayName, mime) }
    val canPreview = previewKind != PreviewKind.EXTERNAL
    val host = remember(url) { hostLabelOfUrl(url) }

    var downloading by remember(url) { mutableStateOf(false) }
    var progress by remember(url) { mutableFloatStateOf(0f) }
    var previewFile by remember(url) { mutableStateOf<File?>(null) }
    var actionFile by remember(url) { mutableStateOf<File?>(null) }

    Column(
        modifier
            .padding(top = 6.dp)
            .widthIn(max = 312.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brand.SurfaceAlt)
            .border(0.7.dp, Brand.Border, RoundedCornerShape(12.dp))
            .clickable(enabled = !downloading) {
                downloading = true
                progress = 0f
                scope.launch {
                    val key = urlStableHash(url)
                    val safe = sanitizeFileName(displayName, "file")
                    val f = File(ctx.cacheDir, "files/url_${key}_$safe")
                    val ok = if (f.exists() && f.length() > 0) {
                        runCatching { f.setLastModified(System.currentTimeMillis()) }
                        Result.success(f)
                    } else io {
                        api.downloadUrl(url, f) { p -> progress = p }
                        DownloadCacheCleaner.trimQuotaIfNeeded(ctx.applicationContext)
                        f
                    }
                    downloading = false
                    ok.onSuccess { downloaded ->
                        if (canPreview) previewFile = downloaded
                        else actionFile = downloaded
                    }.onFailure {
                        AppState.showToast("下载失败：${it.message}", MicroToastIcon.INFO, danger = true)
                    }
                }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (badgeBg, badgeFg) = fileBadgeColors(previewKind)
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    fileBadgeText(displayName, previewKind),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    displayName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sz = Installer.formatSize(sizeBytes)
                val hint = if (canPreview) "应用内预览" else "点击下载"
                val sub = when {
                    downloading -> if (progress >= 0f) "下载中 ${(progress * 100).toInt()}%" else "下载中…"
                    sz.isNotEmpty() -> "$sz · $hint"
                    host.isNotEmpty() -> "$host · $hint"
                    else -> hint
                }
                Text(sub, fontSize = 11.5.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (downloading) {
            if (progress >= 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Brand.Border
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Brand.Border
                )
            }
        }
    }

    previewFile?.let { f ->
        FilePreviewDialog(
            api = api,
            att = Att(urlStableHash(url), displayName, Installer.inferMime(displayName, mime), f.length()),
            file = f,
            kind = previewKind,
            onDismiss = { previewFile = null }
        )
    }

    actionFile?.let { f ->
        FileActionSheetDialog(
            file = f,
            displayName = displayName,
            mime = mime,
            onDismiss = { actionFile = null }
        )
    }
}

/**
 * 独行疑似下载链接的智能块：
 * - 初始以克制下划线文字链呈现，后台轻量探测一次响应头；
 * - 若服务端明确返回 APK / 视频 / 图片 / 音频 / 文档 / 文件流，原地自动升级为对应原生卡片；
 * - 若返回普通网页（text/html）或探测无结果，保持克制文字链，点击由应用内浏览器接管。
 */
@Composable
fun SmartLinkBlock(api: Api, url: String, label: String) {
    val cached = remember(url) { LinkProbeCache.peek(url) }
    var meta by remember(url) { mutableStateOf(cached.second) }
    var probed by remember(url) { mutableStateOf(cached.first) }

    LaunchedEffect(url) {
        if (!probed) {
            meta = LinkProbeCache.probe(api, url, timeoutMs = 2200L)
            probed = true
        }
    }

    val m = meta
    val detectedKind = remember(url, label, m) {
        if (m == null) UrlKind.WEB
        else classifyUrl(m.finalUrl.ifBlank { url }, label, m.contentType, m.fileName)
    }
    val resolvedUrl = m?.finalUrl?.ifBlank { url } ?: url
    val resolvedName = m?.fileName?.ifBlank { label } ?: label

    when (detectedKind) {
        UrlKind.APK -> UrlApkCard(api = api, url = resolvedUrl, label = label.ifBlank { resolvedName }, initialSize = m?.contentLength ?: 0L)
        UrlKind.VIDEO -> VideoCard(api = api, ref = MediaRef(resolvedUrl, resolvedName.ifBlank { "视频" }))
        UrlKind.IMAGE -> MediaGallery(api = api, items = listOf(MediaRef(resolvedUrl, resolvedName.ifBlank { "图片" })))
        UrlKind.AUDIO -> AudioCard(api = api, url = resolvedUrl, name = resolvedName)
        UrlKind.PREVIEW_FILE, UrlKind.DOWNLOAD_FILE -> UrlFileCard(
            api = api,
            url = resolvedUrl,
            name = resolvedName,
            mime = m?.contentType.orEmpty(),
            sizeBytes = m?.contentLength ?: 0L
        )
        UrlKind.WEB -> Text(
            inline("[${label.ifBlank { url }}]($url)"),
            fontSize = 15.sp,
            lineHeight = 23.sp,
            color = Brand.Ink
        )
    }
}

// ============================================================
// 3. 浏览器级文件落地操作卡（其他应用打开 / 保存至下载 / 分享）
// ============================================================

@Composable
fun FileActionSheetDialog(
    file: File,
    displayName: String,
    mime: String = "",
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = remember(displayName, mime) { detectPreviewKind(displayName, mime) }
    val (badgeBg, badgeFg) = remember(kind) { fileBadgeColors(kind) }
    val sizeStr = remember(file.absolutePath) { Installer.formatSize(file.length()) }
    var saving by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x55000000))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color.White)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding()
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFDFE2E9))
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(badgeBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(fileBadgeText(displayName, kind), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = badgeFg)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (sizeStr.isNotEmpty()) {
                            Text(sizeStr, fontSize = 12.sp, color = Brand.Muted)
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(2.dp))
                ActionRow(
                    label = "用其他应用打开",
                    onClick = {
                        if (!Installer.openFile(ctx, file, mime)) {
                            AppState.showToast("没有可打开此文件的应用", MicroToastIcon.INFO)
                        } else {
                            onDismiss()
                        }
                    },
                    icon = { tint -> AppIcons.Expand(tint, ROW_ICON) }
                )
                ActionRow(
                    label = if (saving) "正在保存…" else "保存到手机下载",
                    onClick = {
                        if (saving) return@ActionRow
                        saving = true
                        scope.launch {
                            val r = io { Installer.saveFileToDownloads(ctx, file, displayName, mime) }
                            saving = false
                            r.onSuccess {
                                AppState.showToast("已保存到下载目录")
                                onDismiss()
                            }.onFailure {
                                AppState.showToast("保存失败：${it.message}", MicroToastIcon.INFO, danger = true)
                            }
                        }
                    },
                    icon = { tint -> AppIcons.Download(tint, ROW_ICON) }
                )
                ActionRow(
                    label = "分享文件",
                    onClick = {
                        if (!Installer.shareFile(ctx, file, displayName, mime)) {
                            AppState.showToast("无法分享文件", MicroToastIcon.INFO)
                        } else {
                            onDismiss()
                        }
                    },
                    icon = { tint -> AppIcons.ShareOut(tint, ROW_ICON) }
                )
            }
        }
    }
}

// ============================================================
// 4. 全局应用内链接路由器与托管宿主（接管全应用 LocalUriHandler）
// ============================================================

data class LinkOpenRequest(
    val url: String,
    val titleHint: String = "",
    val seq: Long = SystemClock.uptimeMillis(),
)

object InAppLinkRouter {
    val activeRequest = mutableStateOf<LinkOpenRequest?>(null)

    fun open(rawUrl: String, titleHint: String = "") {
        val u = rawUrl.trim()
        if (u.isEmpty()) return
        activeRequest.value = LinkOpenRequest(u, titleHint, SystemClock.uptimeMillis())
    }

    fun dismiss() {
        activeRequest.value = null
    }
}

/** 防止嵌套 BrandTheme（如 Dialog 内部）重复挂载多个 InAppLinkHost。 */
val LocalInAppLinkHostActive = compositionLocalOf { false }

/** 供 BrandTheme 注入的全局 UriHandler：拦截全部 Compose LinkAnnotation.Url 点击，留在应用内处理。 */
object InAppUriHandler : UriHandler {
    override fun openUri(uri: String) {
        InAppLinkRouter.open(uri)
    }
}

private sealed class ResolvedLinkTarget {
    data object Loading : ResolvedLinkTarget()
    data class Web(val url: String, val title: String) : ResolvedLinkTarget()
    data class Image(val url: String, val name: String) : ResolvedLinkTarget()
    data class Video(val url: String, val name: String) : ResolvedLinkTarget()
    data class Audio(val url: String, val name: String) : ResolvedLinkTarget()
    data class Apk(val url: String, val name: String, val size: Long) : ResolvedLinkTarget()
    data class FileDownload(val url: String, val name: String, val mime: String, val size: Long, val previewKind: PreviewKind) : ResolvedLinkTarget()
}

@Composable
fun InAppLinkHost() {
    val req = InAppLinkRouter.activeRequest.value ?: return
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val api = remember { Api(prefs) }
    val scope = rememberCoroutineScope()

    var target by remember(req.seq) { mutableStateOf<ResolvedLinkTarget>(ResolvedLinkTarget.Loading) }
    var fileProgress by remember(req.seq) { mutableFloatStateOf(0f) }
    var downloadedPreview by remember(req.seq) { mutableStateOf<Triple<File, String, PreviewKind>?>(null) }
    var downloadedAction by remember(req.seq) { mutableStateOf<Triple<File, String, String>?>(null) }

    LaunchedEffect(req.seq) {
        val raw = req.url.trim()
        // 1. 非 http(s) 协议（mailto:/tel:/第三方 App scheme）直接交给系统处理
        if (!raw.startsWith("http://", true) && !raw.startsWith("https://", true) && !raw.startsWith("/")) {
            val ok = runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (!ok) AppState.showToast("无法打开此链接", MicroToastIcon.INFO)
            InAppLinkRouter.dismiss()
            return@LaunchedEffect
        }

        val fullUrl = api.resolveUrl(raw)

        // 2. 站内 Multica 任务深链 → 应用内直接跳工作任务详情
        val ownIssueRef = parseMulticaIssueRef(api, fullUrl)
        if (!ownIssueRef.isNullOrBlank() && api.loggedIn) {
            val issueId = if (UUID_RE.matches(ownIssueRef)) ownIssueRef
            else io { api.issue(ownIssueRef).id }.getOrNull()
            if (!issueId.isNullOrBlank()) {
                AppState.openIssueReq.value = issueId to SystemClock.uptimeMillis()
                InAppLinkRouter.dismiss()
                return@LaunchedEffect
            }
        }

        // 3. 静态后缀先判断；无后缀链接快速 HEAD 探测（≤1.8s）精准分流 APK/媒体/文件/网页
        var kind = classifyUrl(fullUrl, req.titleHint)
        var finalUrl = fullUrl
        var fileName = guessFileNameFromUrl(fullUrl).ifBlank { req.titleHint }
        var mime = ""
        var size = 0L

        if (kind == UrlKind.WEB) {
            val meta = LinkProbeCache.probe(api, fullUrl, timeoutMs = 1800L)
            if (meta != null) {
                finalUrl = meta.finalUrl.ifBlank { fullUrl }
                mime = meta.contentType
                if (meta.fileName.isNotBlank()) fileName = meta.fileName
                if (meta.contentLength > 0) size = meta.contentLength
                kind = classifyUrl(finalUrl, req.titleHint, meta.contentType, meta.fileName)
            }
        }

        when (kind) {
            UrlKind.IMAGE -> target = ResolvedLinkTarget.Image(finalUrl, fileName.ifBlank { "图片" })
            UrlKind.VIDEO -> target = ResolvedLinkTarget.Video(finalUrl, fileName.ifBlank { "视频" })
            UrlKind.AUDIO -> target = ResolvedLinkTarget.Audio(finalUrl, fileName.ifBlank { "音频" })
            UrlKind.APK -> target = ResolvedLinkTarget.Apk(finalUrl, fileName.ifBlank { "安装包.apk" }, size)
            UrlKind.PREVIEW_FILE, UrlKind.DOWNLOAD_FILE -> {
                val safeName = fileName.ifBlank { guessFileNameFromUrl(finalUrl).ifBlank { "文件" } }
                val pk = detectPreviewKind(safeName, mime)
                target = ResolvedLinkTarget.FileDownload(finalUrl, safeName, mime, size, pk)
                fileProgress = 0f
                val dest = File(ctx.cacheDir, "files/url_${urlStableHash(finalUrl)}_${sanitizeFileName(safeName)}")
                val ok = if (dest.exists() && dest.length() > 0) {
                    runCatching { dest.setLastModified(System.currentTimeMillis()) }
                    Result.success(dest)
                } else io {
                    api.downloadUrl(finalUrl, dest) { p -> fileProgress = p }
                    DownloadCacheCleaner.trimQuotaIfNeeded(ctx.applicationContext)
                    dest
                }
                ok.onSuccess { f ->
                    if (pk != PreviewKind.EXTERNAL) downloadedPreview = Triple(f, safeName, pk)
                    else downloadedAction = Triple(f, safeName, mime)
                }.onFailure { e ->
                    AppState.showToast("下载失败：${e.message}", MicroToastIcon.INFO, danger = true)
                    InAppLinkRouter.dismiss()
                }
            }
            UrlKind.WEB -> target = ResolvedLinkTarget.Web(finalUrl, req.titleHint)
        }
    }

    when (val t = target) {
        ResolvedLinkTarget.Loading -> {
            Dialog(
                onDismissRequest = { InAppLinkRouter.dismiss() },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x28000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            InAppLinkRouter.dismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        Modifier
                            .shadow(10.dp, RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MiniIndigoSpinner(16.dp)
                        Text("正在打开…", fontSize = 14.sp, color = Brand.Ink, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        is ResolvedLinkTarget.Image -> {
            GalleryViewer(api = api, items = listOf(MediaRef(t.url, t.name)), start = 0) {
                InAppLinkRouter.dismiss()
            }
        }
        is ResolvedLinkTarget.Video -> {
            VideoPlayerDialog(api = api, ref = MediaRef(t.url, t.name)) {
                InAppLinkRouter.dismiss()
            }
        }
        is ResolvedLinkTarget.Audio -> {
            Dialog(
                onDismissRequest = { InAppLinkRouter.dismiss() },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x44000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            InAppLinkRouter.dismiss()
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFFDFE2E9)))
                        Spacer(Modifier.height(12.dp))
                        AudioCard(api = api, url = t.url, name = t.name, autoPlay = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        is ResolvedLinkTarget.Apk -> {
            Dialog(
                onDismissRequest = { InAppLinkRouter.dismiss() },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x44000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            InAppLinkRouter.dismiss()
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFFDFE2E9)))
                        Spacer(Modifier.height(10.dp))
                        UrlApkCard(
                            api = api,
                            url = t.url,
                            label = t.name,
                            initialSize = t.size,
                            autoStart = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
        is ResolvedLinkTarget.FileDownload -> {
            val prev = downloadedPreview
            val act = downloadedAction
            when {
                prev != null -> FilePreviewDialog(
                    api = api,
                    att = Att(urlStableHash(t.url), prev.second, Installer.inferMime(prev.second, t.mime), prev.first.length()),
                    file = prev.first,
                    kind = prev.third,
                    onDismiss = { InAppLinkRouter.dismiss() }
                )
                act != null -> FileActionSheetDialog(
                    file = act.first,
                    displayName = act.second,
                    mime = act.third,
                    onDismiss = { InAppLinkRouter.dismiss() }
                )
                else -> Dialog(
                    onDismissRequest = { InAppLinkRouter.dismiss() },
                    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
                ) {
                    Box(
                        Modifier.fillMaxSize().background(Color(0x44000000)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            Modifier
                                .width(276.dp)
                                .shadow(14.dp, RoundedCornerShape(18.dp))
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White)
                                .padding(16.dp)
                        ) {
                            Text(t.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (fileProgress >= 0f) "正在下载 ${(fileProgress * 100).toInt()}%" else "正在下载…",
                                fontSize = 12.sp,
                                color = Brand.Muted
                            )
                            Spacer(Modifier.height(10.dp))
                            if (fileProgress >= 0f) {
                                LinearProgressIndicator(
                                    progress = { fileProgress },
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                    color = Brand.Navy,
                                    trackColor = Brand.Surface
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                    color = Brand.Navy,
                                    trackColor = Brand.Surface
                                )
                            }
                        }
                    }
                }
            }
        }
        is ResolvedLinkTarget.Web -> {
            InAppBrowserDialog(
                api = api,
                initialUrl = t.url,
                initialTitle = t.title,
                onDismiss = { InAppLinkRouter.dismiss() }
            )
        }
    }
}

// ============================================================
// 5. 应用内全屏浏览器 + 浏览器级 DownloadListener 下载接管
// ============================================================

private data class BrowserDownloadState(
    val url: String,
    val fileName: String,
    val mime: String,
    val headers: Map<String, String>,
    val progress: Float = 0f,
    val doneFile: File? = null,
    val error: String = "",
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppBrowserDialog(
    api: Api,
    initialUrl: String,
    initialTitle: String = "",
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var pageTitle by remember(initialUrl) { mutableStateOf(initialTitle.ifBlank { hostLabelOfUrl(initialUrl) }) }
    var loadProgress by remember(initialUrl) { mutableIntStateOf(15) }
    var canGoBack by remember(initialUrl) { mutableStateOf(false) }
    var canGoForward by remember(initialUrl) { mutableStateOf(false) }
    var showMoreMenu by remember(initialUrl) { mutableStateOf(false) }
    var webViewRef by remember(initialUrl) { mutableStateOf<WebView?>(null) }

    // HTML5 视频全屏自定义视图
    var customVideoView by remember(initialUrl) { mutableStateOf<View?>(null) }
    var customVideoCallback by remember(initialUrl) { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    // 浏览器级下载接管状态
    var dlState by remember(initialUrl) { mutableStateOf<BrowserDownloadState?>(null) }
    var dlJob by remember(initialUrl) { mutableStateOf<Job?>(null) }
    var dlPreview by remember(initialUrl) { mutableStateOf<Triple<File, String, PreviewKind>?>(null) }
    var dlImageOverlay by remember(initialUrl) { mutableStateOf<Pair<File, String>?>(null) }
    var dlVideoOverlay by remember(initialUrl) { mutableStateOf<MediaRef?>(null) }
    var dlAudioOverlay by remember(initialUrl) { mutableStateOf<Pair<String, String>?>(null) }
    var dlApkSheet by remember(initialUrl) { mutableStateOf<Triple<String, String, Map<String, String>>?>(null) }

    fun cancelDownload() {
        dlJob?.cancel()
        dlJob = null
        dlState = null
    }

    fun startBrowserDownload(
        dlUrl: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        val cookie = runCatching { CookieManager.getInstance().getCookie(dlUrl) }.getOrNull().orEmpty()
        val headers = buildMap {
            if (cookie.isNotBlank()) put("Cookie", cookie)
            if (!userAgent.isNullOrBlank()) put("User-Agent", userAgent)
        }
        val guessed = run {
            val utf8Disp = Regex("filename\\*\\s*=\\s*(?:UTF-8''|utf-8'')([^;\\s]+)")
                .find(contentDisposition.orEmpty())?.groupValues?.get(1)?.let { enc ->
                    runCatching { URLDecoder.decode(enc.trim('"', '\''), "UTF-8") }.getOrNull()
                }
            utf8Disp?.takeIf { it.isNotBlank() }
                ?: URLUtil.guessFileName(dlUrl, contentDisposition, mimeType).ifBlank { guessFileNameFromUrl(dlUrl) }
                    .ifBlank { "download.bin" }
        }
        val cleanMime = mimeType?.substringBefore(';')?.trim().orEmpty()
        val kind = classifyUrl(dlUrl, guessed, cleanMime, guessed, treatHtmlAsFile = false)

        // APK 直接走原生 UrlApkCard 下载校验与安装闭环
        if (kind == UrlKind.APK) {
            dlApkSheet = Triple(dlUrl, guessed, headers)
            return
        }

        dlJob?.cancel()
        dlState = BrowserDownloadState(dlUrl, guessed, cleanMime, headers, progress = 0f)
        dlJob = scope.launch {
            val dest = File(ctx.cacheDir, "files/dl_${urlStableHash(dlUrl)}_${sanitizeFileName(guessed)}")
            val res = runCatching {
                withContext(Dispatchers.IO) {
                    api.downloadUrl(dlUrl, dest, headers) { p ->
                        dlState = dlState?.copy(progress = p)
                    }
                    DownloadCacheCleaner.trimQuotaIfNeeded(ctx.applicationContext)
                }
                dest
            }
            res.onSuccess { f ->
                when (kind) {
                    UrlKind.IMAGE -> {
                        dlState = null
                        dlImageOverlay = f to guessed
                    }
                    UrlKind.VIDEO -> {
                        dlState = null
                        dlVideoOverlay = MediaRef(Uri.fromFile(f).toString(), guessed)
                    }
                    UrlKind.AUDIO -> {
                        dlState = null
                        dlAudioOverlay = Uri.fromFile(f).toString() to guessed
                    }
                    UrlKind.PREVIEW_FILE -> {
                        val pk = detectPreviewKind(guessed, cleanMime)
                        if (pk != PreviewKind.EXTERNAL) {
                            dlState = null
                            dlPreview = Triple(f, guessed, pk)
                        } else {
                            dlState = dlState?.copy(progress = 1f, doneFile = f)
                        }
                    }
                    else -> {
                        val pk = detectPreviewKind(guessed, cleanMime)
                        if (pk != PreviewKind.EXTERNAL && pk != PreviewKind.HTML) {
                            dlState = null
                            dlPreview = Triple(f, guessed, pk)
                        } else {
                            dlState = dlState?.copy(progress = 1f, doneFile = f)
                        }
                    }
                }
            }.onFailure { e ->
                if (e is CancellationException) return@onFailure
                dlState = dlState?.copy(error = e.message ?: "下载失败")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            dlJob?.cancel()
            runCatching { customVideoCallback?.onCustomViewHidden() }
            runCatching { webViewRef?.destroy() }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = {
            when {
                customVideoView != null -> {
                    runCatching { customVideoCallback?.onCustomViewHidden() }
                    customVideoView = null
                    customVideoCallback = null
                }
                webViewRef?.canGoBack() == true -> webViewRef?.goBack()
                else -> onDismiss()
            }
        },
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
                // 极简原生浏览器顶栏：✕ · 标题/域名 · ⋯
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(start = 4.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Ink, modifier = Modifier.size(21.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            pageTitle.ifBlank { hostLabelOfUrl(currentUrl).ifBlank { "网页" } },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val host = hostLabelOfUrl(currentUrl)
                        if (host.isNotEmpty()) {
                            Text(
                                host,
                                fontSize = 11.sp,
                                color = Brand.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.MoreVert, "更多", tint = Brand.InkSoft, modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            containerColor = Color.White
                        ) {
                            DropdownMenuItem(
                                text = { Text("刷新页面", fontSize = 14.sp, color = Brand.Ink) },
                                onClick = {
                                    showMoreMenu = false
                                    webViewRef?.reload()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("复制链接", fontSize = 14.sp, color = Brand.Ink) },
                                onClick = {
                                    showMoreMenu = false
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("url", currentUrl))
                                    AppState.showToast("已复制链接")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("在系统浏览器打开", fontSize = 14.sp, color = Brand.Ink) },
                                onClick = {
                                    showMoreMenu = false
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }.onFailure {
                                        AppState.showToast("未找到系统浏览器", MicroToastIcon.INFO)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("分享链接", fontSize = 14.sp, color = Brand.Ink) },
                                onClick = {
                                    showMoreMenu = false
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, currentUrl)
                                    }
                                    runCatching {
                                        ctx.startActivity(Intent.createChooser(share, "分享链接").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                            )
                        }
                    }
                }

                // 2dp 冷靛加载进度条（严禁绿色）
                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = Brand.Navy,
                        trackColor = Brand.LavenderSoft
                    )
                } else {
                    HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        factory = { c ->
                            WebView(c).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(AColor.WHITE)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    setSupportZoom(true)
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    mediaPlaybackRequiresUserGesture = false
                                    allowFileAccess = false
                                    allowContentAccess = false
                                }
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                                        val u = request.url ?: return false
                                        val scheme = u.scheme?.lowercase().orEmpty()
                                        if (scheme == "http" || scheme == "https") {
                                            val str = u.toString()
                                            // 页内点到直接 APK 链接，直接走应用内安装器而不空转 WebView
                                            if (looksLikeApk(str)) {
                                                startBrowserDownload(str, v.settings.userAgentString, null, "application/vnd.android.package-archive")
                                                return true
                                            }
                                            return false
                                        }
                                        // 第三方 App scheme / mailto / tel 交给系统尝试拉起
                                        if (request.hasGesture()) {
                                            runCatching {
                                                c.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                        }
                                        return true
                                    }

                                    override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        canGoBack = v.canGoBack()
                                        canGoForward = v.canGoForward()
                                    }

                                    override fun onPageFinished(v: WebView, url: String?) {
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        if (!v.title.isNullOrBlank()) pageTitle = v.title!!
                                        canGoBack = v.canGoBack()
                                        canGoForward = v.canGoForward()
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(v: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }

                                    override fun onReceivedTitle(v: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }

                                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                        customVideoView = view
                                        customVideoCallback = callback
                                    }

                                    override fun onHideCustomView() {
                                        customVideoView = null
                                        customVideoCallback = null
                                    }
                                }

                                setDownloadListener { dlUrl, ua, cd, mime, _ ->
                                    startBrowserDownload(dlUrl, ua, cd, mime)
                                }

                                webViewRef = this
                                val initHeaders = if (api.isOwnServer(initialUrl) && api.token.isNotEmpty()) {
                                    mapOf("Authorization" to "Bearer ${api.token}", "X-Workspace-Slug" to api.slug)
                                } else emptyMap()
                                loadUrl(initialUrl, initHeaders)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // 浏览器底部下载接管浮卡（支持下载进度 + 完成后的 3 项文件落地操作）
                    dlState?.let { st ->
                        BrowserDownloadDock(
                            state = st,
                            onCancel = { cancelDownload() },
                            onRetry = { startBrowserDownload(st.url, st.headers["User-Agent"], null, st.mime) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                    }
                }

                // 仅在产生浏览历史时按需露出底部精简导航条，平时零占位
                AnimatedVisibility(visible = canGoBack || canGoForward) {
                    Column {
                        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Color.White)
                                .padding(horizontal = 24.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                enabled = canGoBack,
                                onClick = { view.tickHaptic(); webViewRef?.goBack() },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    "后退",
                                    tint = if (canGoBack) Brand.Ink else Brand.Border,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                enabled = canGoForward,
                                onClick = { view.tickHaptic(); webViewRef?.goForward() },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    "前进",
                                    tint = if (canGoForward) Brand.Ink else Brand.Border,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = { view.tickHaptic(); webViewRef?.reload() },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Default.Refresh, "刷新", tint = Brand.InkSoft, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }

            // HTML5 视频全屏承接容器
            customVideoView?.let { cv ->
                AndroidView(
                    factory = { c ->
                        FrameLayout(c).apply {
                            setBackgroundColor(AColor.BLACK)
                            (cv.parent as? ViewGroup)?.removeView(cv)
                            addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 浏览器内拦截 APK 下载 → 底部浮起原生安装卡
            dlApkSheet?.let { (apkUrl, apkName, headers) ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x44000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            dlApkSheet = null
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFFDFE2E9)))
                        Spacer(Modifier.height(10.dp))
                        UrlApkCard(
                            api = api,
                            url = apkUrl,
                            label = apkName,
                            autoStart = true,
                            extraHeaders = headers,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 浏览器内拦截音视频/图片/文档下载 → 直通原生播放器与预览器
            dlPreview?.let { (f, name, pk) ->
                FilePreviewDialog(
                    api = api,
                    att = Att(urlStableHash(f.absolutePath), name, Installer.inferMime(name), f.length()),
                    file = f,
                    kind = pk,
                    onDismiss = { dlPreview = null }
                )
            }
            dlImageOverlay?.let { (f, name) ->
                LocalFileImageOverlay(file = f, title = name, onDismiss = { dlImageOverlay = null })
            }
            dlVideoOverlay?.let { ref ->
                VideoPlayerDialog(api = api, ref = ref, onDismiss = { dlVideoOverlay = null })
            }
            dlAudioOverlay?.let { (aUrl, aName) ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x44000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            dlAudioOverlay = null
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFFDFE2E9)))
                        Spacer(Modifier.height(10.dp))
                        AudioCard(api = api, url = aUrl, name = aName, autoPlay = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            MicroToastHost()
        }
    }
}

@Composable
private fun BrowserDownloadDock(
    state: BrowserDownloadState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = remember(state.fileName, state.mime) { detectPreviewKind(state.fileName, state.mime) }
    val (badgeBg, badgeFg) = remember(kind) { fileBadgeColors(kind) }
    var saving by remember(state.url) { mutableStateOf(false) }

    Column(
        modifier
            .fillMaxWidth()
            .shadow(14.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(0.7.dp, Brand.Border, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Text(fileBadgeText(state.fileName, kind), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = badgeFg)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(state.fileName, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val statusText = when {
                    state.error.isNotEmpty() -> state.error
                    state.doneFile != null -> {
                        val sz = Installer.formatSize(state.doneFile.length())
                        if (sz.isNotEmpty()) "$sz · 已下载" else "已下载"
                    }
                    state.progress >= 0f -> "下载中 ${(state.progress * 100).toInt()}%"
                    else -> "下载中…"
                }
                Text(
                    statusText,
                    fontSize = 11.5.sp,
                    color = if (state.error.isNotEmpty()) Brand.Danger else Brand.Muted,
                    maxLines = 1
                )
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, "关闭", tint = Brand.Subtle, modifier = Modifier.size(16.dp))
            }
        }

        if (state.doneFile == null && state.error.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            if (state.progress >= 0f) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Brand.Surface
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Brand.Surface
                )
            }
        } else if (state.error.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "重试下载",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Navy,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Brand.LavenderSoft)
                        .clickable { onRetry() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        } else if (state.doneFile != null) {
            val f = state.doneFile
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(
                    Modifier
                        .weight(1.2f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.Ink)
                        .clickable {
                            if (!Installer.openFile(ctx, f, state.mime)) {
                                AppState.showToast("没有可打开此文件的应用", MicroToastIcon.INFO)
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("其他应用打开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.SurfaceAlt)
                        .border(0.6.dp, Brand.Border, RoundedCornerShape(10.dp))
                        .clickable(enabled = !saving) {
                            saving = true
                            scope.launch {
                                val r = io { Installer.saveFileToDownloads(ctx, f, state.fileName, state.mime) }
                                saving = false
                                r.onSuccess { AppState.showToast("已保存到下载目录") }
                                    .onFailure { AppState.showToast("保存失败", MicroToastIcon.INFO, danger = true) }
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (saving) "保存中" else "存至下载", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Ink)
                }
                Box(
                    Modifier
                        .weight(0.8f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.SurfaceAlt)
                        .border(0.6.dp, Brand.Border, RoundedCornerShape(10.dp))
                        .clickable {
                            if (!Installer.shareFile(ctx, f, state.fileName, state.mime)) {
                                AppState.showToast("无法分享", MicroToastIcon.INFO)
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("分享", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Ink)
                }
            }
        }
    }
}

// ============================================================
// 6. 下载资源自动清理机制（启动清 24 小时前旧资源 + 300 MB LRU 容量兜底）
// ============================================================

/**
 * 统一管理应用下载缓存（apks / ota / files / files/share / 过期临时截屏录帧）：
 * 1. 每次冷启动后台静默清理超过 24 小时未使用的下载文件与超过 1 小时的断点残片（.part）；
 * 2. 单日高频下载大 APK/视频时，总体积超过 300 MB 自动按最久未使用（LRU）淘汰至 200 MB，
 *    保护正在下载或刚访问的文件，同时跳过仍在 Outbox 暂存箱中的截屏文件。
 */
object DownloadCacheCleaner {
    private const val MAX_AGE_MS = 24L * 60L * 60L * 1000L // 1 天
    private const val STALE_PART_MS = 60L * 60L * 1000L // 1 小时前的残留 .part
    private const val ACTIVE_GRACE_MS = 60L * 1000L // 1 分钟内刚写入/访问的文件绝不误删
    private const val MAX_TOTAL_BYTES = 300L * 1024L * 1024L // 300 MB 上限
    private const val TARGET_BYTES = 200L * 1024L * 1024L // 触发淘汰后收敛至 200 MB

    private val lock = Any()

    /** 启动异步清理入口（后台单线程执行，零主线程阻塞）。 */
    fun pruneAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        Thread({
            runCatching { pruneOnStartup(appCtx) }
        }, "download-cache-cleaner").apply { isDaemon = true }.start()
    }

    /** 每次启动清理 24 小时前下载的资源，并做一次总容量上限检查。 */
    fun pruneOnStartup(ctx: Context): Pair<Int, Long> = synchronized(lock) {
        val now = System.currentTimeMillis()
        var deletedCount = 0
        var freedBytes = 0L

        val protectedPaths = Outbox.items.mapNotNull { it.shot?.absolutePath }.toSet()

        // 1. 清理 apks / ota / files（含 files/share）中超过 24 小时的文件及过期 .part
        val managedDirs = listOf("apks", "ota", "files").map { File(ctx.cacheDir, it) }
        for (dir in managedDirs) {
            if (!dir.exists()) continue
            dir.walkBottomUp().forEach { f ->
                if (f == dir) return@forEach
                if (f.isDirectory) {
                    if (f.listFiles().isNullOrEmpty()) runCatching { f.delete() }
                    return@forEach
                }
                if (f.absolutePath in protectedPaths) return@forEach
                val age = (now - f.lastModified()).coerceAtLeast(0L)
                val expired = if (f.name.endsWith(".part", true)) age >= STALE_PART_MS else age >= MAX_AGE_MS
                if (expired) {
                    val len = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        deletedCount++
                        freedBytes += len
                    }
                }
            }
        }

        // 2. 清理超过 24 小时的孤立截屏/录帧临时目录（避开 Outbox 暂存箱）
        val shotsDir = File(ctx.cacheDir, "shots")
        if (shotsDir.exists()) {
            shotsDir.listFiles()?.forEach { f ->
                if (f.isFile && f.absolutePath !in protectedPaths && (now - f.lastModified()) >= MAX_AGE_MS) {
                    val len = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        deletedCount++
                        freedBytes += len
                    }
                }
            }
        }
        ctx.cacheDir.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name.startsWith("rec_") && (now - f.lastModified()) >= MAX_AGE_MS) {
                val len = f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                if (runCatching { f.deleteRecursively() }.getOrDefault(false)) {
                    deletedCount++
                    freedBytes += len
                }
            }
        }

        // 3. 容量上限兜底（即使都在 24 小时内，超过 300 MB 按 LRU 清理到 200 MB）
        val (lruCount, lruFreed) = trimQuotaLocked(ctx, now, protectedPaths)
        deletedCount += lruCount
        freedBytes += lruFreed

        if (deletedCount > 0) {
            android.util.Log.i("MFLOAT", "DownloadCacheCleaner pruned $deletedCount files (${Installer.formatSize(freedBytes)})")
        }
        deletedCount to freedBytes
    }

    /** 下载完成后的轻量容量兜底：超 300 MB 时按最旧文件开始淘汰到 200 MB。 */
    fun trimQuotaIfNeeded(ctx: Context) = synchronized(lock) {
        val now = System.currentTimeMillis()
        val protectedPaths = Outbox.items.mapNotNull { it.shot?.absolutePath }.toSet()
        trimQuotaLocked(ctx, now, protectedPaths)
    }

    private fun trimQuotaLocked(ctx: Context, now: Long, protectedPaths: Set<String>): Pair<Int, Long> {
        val managedDirs = listOf("apks", "ota", "files").map { File(ctx.cacheDir, it) }
        val allFiles = managedDirs
            .filter { it.exists() }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile }.toList() }
        var total = allFiles.sumOf { it.length() }
        if (total <= MAX_TOTAL_BYTES) return 0 to 0L

        var count = 0
        var freed = 0L
        for (f in allFiles.sortedBy { it.lastModified() }) {
            if (total <= TARGET_BYTES) break
            if (f.absolutePath in protectedPaths) continue
            if (f.name.endsWith(".part", true)) continue
            if (now - f.lastModified() < ACTIVE_GRACE_MS) continue
            val len = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                total -= len
                freed += len
                count++
            }
        }
        return count to freed
    }
}
