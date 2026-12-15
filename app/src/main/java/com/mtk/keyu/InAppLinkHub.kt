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
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// ============================================================
// 1. 链接类型识别、轻量响应头探测缓存与通用工具
// ============================================================

enum class UrlKind { APK, VIDEO, IMAGE, AUDIO, PREVIEW_FILE, DOWNLOAD_FILE, WEB }

private val AUDIO_EXT_RE = Regex("\\.(mp3|m4a|aac|wav|ogg|flac|opus|amr)(\\?.*)?$", RegexOption.IGNORE_CASE)
private val APK_EXT_RE = Regex("\\.apk(\\?.*)?$", RegexOption.IGNORE_CASE)
private val APK_QUERY_FILE_RE = Regex(
    "(?:^|[?&;=\"'\\s/])([A-Za-z0-9._\\-\\u4e00-\\u9fa5]+\\.apk)(?=$|[&;\"'\\s])",
    RegexOption.IGNORE_CASE
)
private val CODE_REPO_WEB_PATH_RE = Regex(
    "/(blob|tree|wiki|commit|commits|pull|pulls|merge_requests|issues)(/|$)",
    RegexOption.IGNORE_CASE
)
private val APK_INLINE_LABEL_HINT_RE = Regex(
    "(?:^|[^A-Za-z])apk(?:$|[^A-Za-z])|安卓包|安装包|测试包|正式包|预览包|构建包|渠道包",
    RegexOption.IGNORE_CASE
)
private val NON_ANDROID_PKG_HINT_RE = Regex(
    "(?:^|[^A-Za-z])(ipa|ios|hap|appstore|testflight|dmg|exe|msi|pkg|deb|rpm)(?:$|[^A-Za-z])|鸿蒙|苹果",
    RegexOption.IGNORE_CASE
)
private val GENERIC_APK_ACTION_LABEL_RE = Regex(
    "^(?:点击|立即|点此|直接|前往|去)?\\s*(?:下载|获取|安装)?\\s*(?:最新|当前|安卓|Android)?\\s*(?:测试包|正式包|安装包|预览包|构建包|渠道包|新包|应用|包)?\\s*(?:apk)?\\s*(?:下载|安装|链接|地址)?$",
    RegexOption.IGNORE_CASE
)
private val GENERIC_OR_HASH_APK_FILE_RE = Regex(
    "^(?:[0-9a-f]{16,}|app|base|output|download|package|release|debug|app-release|app-debug|universal)\\.apk$",
    RegexOption.IGNORE_CASE
)
private val DOWNLOAD_FILE_EXT_RE = Regex(
    "\\.(zip|rar|7z|tar|gz|tgz|bz2|xz|docx?|xlsx?|pptx?|ipa|hap|dmg|exe|msi|pkg|deb|rpm|bin|iso)(\\?.*)?$",
    RegexOption.IGNORE_CASE
)
private val DOWNLOAD_HINT_URL_RE = Regex("/(download|dl|artifact|artifacts|package|packages|file|files|release|apk)(/|$|\\?)", RegexOption.IGNORE_CASE)
private val DOWNLOAD_HINT_LABEL_RE = Regex("(apk|安装包|下载|正式包|测试包|构建包|附件|录像|视频|音频|录音|pdf|文档|报告)", RegexOption.IGNORE_CASE)

fun isCodeRepoWebViewUrl(nameOrUrl: String): Boolean {
    val path = nameOrUrl.substringBefore('?').substringBefore('#')
    return CODE_REPO_WEB_PATH_RE.containsMatchIn(path)
}

fun extractApkNameFromQuery(rawUrl: String): String? {
    val noHash = rawUrl.substringBefore('#')
    val qIdx = noHash.indexOf('?')
    if (qIdx < 0 || qIdx + 1 >= noHash.length) return null
    val rawQuery = noHash.substring(qIdx + 1)
    val decoded = runCatching { URLDecoder.decode(rawQuery, "UTF-8") }.getOrDefault(rawQuery)
    return APK_QUERY_FILE_RE.find(decoded)?.groupValues?.get(1)
        ?: APK_QUERY_FILE_RE.find(rawQuery)?.groupValues?.get(1)
}

fun looksLikeAudio(nameOrUrl: String): Boolean = AUDIO_EXT_RE.containsMatchIn(nameOrUrl.substringBefore('#'))
fun looksLikeApk(nameOrUrl: String): Boolean {
    val noHash = nameOrUrl.substringBefore('#').trim()
    if (noHash.isEmpty() || isCodeRepoWebViewUrl(noHash)) return false
    if (APK_EXT_RE.containsMatchIn(noHash)) return true
    return extractApkNameFromQuery(noHash) != null
}
fun looksLikeApkLink(label: String, url: String): Boolean {
    val u = url.trim()
    if (u.isEmpty() || isCodeRepoWebViewUrl(u)) return false
    if (looksLikeApk(u)) return true
    val l = label.trim()
    return l.isNotEmpty() && looksLikeApk(l) && !isFeishuWebUrl(u) && !isPgyerAppUrl(u)
}
fun shouldProbeInlineApkCandidate(label: String, url: String): Boolean {
    val u = url.trim()
    val l = label.trim()
    if (l.isEmpty() || u.isEmpty()) return false
    val supportedScheme = u.startsWith("http://", true) || u.startsWith("https://", true) || u.startsWith("/api/attachments/", true)
    if (!supportedScheme) return false
    if (isFeishuWebUrl(u) || isPgyerAppUrl(u) || isCodeRepoWebViewUrl(u) || looksLikeApkLink(l, u)) return false
    if (looksLikeDownloadFile(u) || looksLikeImage(u) || looksLikeVideo(u) || looksLikeAudio(u) || looksLikeBinaryPreviewFileUrl(u)) return false
    if (NON_ANDROID_PKG_HINT_RE.containsMatchIn(l) || NON_ANDROID_PKG_HINT_RE.containsMatchIn(u.substringBefore('?'))) return false
    return APK_INLINE_LABEL_HINT_RE.containsMatchIn(l)
}
fun looksLikeDownloadFile(nameOrUrl: String): Boolean = DOWNLOAD_FILE_EXT_RE.containsMatchIn(nameOrUrl.substringBefore('#'))

fun looksLikePreviewFileUrl(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#')
    val low = clean.lowercase()
    if (low.contains("/blob/") || low.contains("/tree/") || low.contains("/wiki/")) return false
    val last = clean.substringAfterLast('/')
    if (!last.contains('.')) return false
    val ext = last.substringAfterLast('.').lowercase()
    // 普通网页 .html/.htm 默认走应用内浏览器，不把普通网页误判为纯文件下载
    if (ext in setOf("html", "htm", "php", "asp", "aspx", "jsp")) return false
    return detectPreviewKind(last, "") != PreviewKind.EXTERNAL
}

/** 明确属于二进制直览文档（如 PDF），无需探测即可按文件处理。 */
fun looksLikeBinaryPreviewFileUrl(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#')
    val last = clean.substringAfterLast('/')
    return last.endsWith(".pdf", ignoreCase = true)
}

/** 可能是网页路径也可能是原始文本文件的后缀（不含明显的代码托管网页路径 /blob/ /tree/ /wiki/），需按响应头 Content-Type 分流。 */
fun looksLikeAmbiguousTextFileUrl(url: String): Boolean {
    if (!looksLikePreviewFileUrl(url) || looksLikeBinaryPreviewFileUrl(url)) return false
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    if (path.contains("/blob/") || path.contains("/tree/") || path.contains("/wiki/")) return false
    return true
}

/** 从 Android `intent://` 链接中提取 `S.browser_fallback_url`（若有效则留在应用内打开，绝不跳出外部）。 */
private fun extractIntentFallbackUrl(rawIntentUrl: String): String? {
    val m = Regex("S\\.browser_fallback_url=([^;#]+)").find(rawIntentUrl) ?: return null
    val decoded = runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull()?.trim().orEmpty()
    return decoded.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
}

const val PREF_FEISHU_OPEN_IN_APP = "feishu_open_in_app"
private val FEISHU_APP_PACKAGES = listOf("com.ss.android.lark", "com.larksuite.suite")
private val FEISHU_HOST_SUFFIXES = listOf("feishu.cn", "larkoffice.com", "larksuite.com", "feishu.net")
private val FEISHU_APP_SCHEMES = setOf("lark", "feishu", "feishu-open", "x-feishu", "snssdk1161")

fun isFeishuHost(host: String): Boolean {
    val clean = host.trim().lowercase()
    if (clean.isEmpty()) return false
    return FEISHU_HOST_SUFFIXES.any { s -> clean == s || clean.endsWith(".$s") }
}

fun isFeishuWebUrl(rawUrl: String): Boolean {
    val host = rawUrl.trim().toHttpUrlOrNull()?.host ?: return false
    return isFeishuHost(host)
}

fun isFeishuLoginUrl(rawUrl: String): Boolean {
    val u = rawUrl.trim().toHttpUrlOrNull() ?: return false
    if (!isFeishuHost(u.host)) return false
    val host = u.host.lowercase()
    return host.startsWith("accounts.") || host.startsWith("passport.") || host.startsWith("login.") ||
        u.encodedPath.contains("/accounts/page/login", ignoreCase = true)
}

private fun isFeishuAppScheme(scheme: String): Boolean = scheme.trim().lowercase() in FEISHU_APP_SCHEMES

private fun isFeishuIntentUrl(rawIntentUrl: String): Boolean {
    val low = rawIntentUrl.lowercase()
    return low.contains("com.ss.android.lark") ||
        low.contains("com.larksuite.suite") ||
        low.contains("scheme=lark") ||
        low.contains("scheme=feishu")
}

fun findInstalledFeishuPackage(ctx: Context): String? {
    val pm = ctx.packageManager
    return FEISHU_APP_PACKAGES.firstOrNull { pkg ->
        runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
    }
}

/** 若当前停留在飞书登录跳转页，优先提取 redirect 目标文档链接再交给飞书客户端打开。 */
fun resolveFeishuTargetUrl(currentUrl: String, initialUrl: String): String {
    val cur = currentUrl.trim()
    val init = initialUrl.trim()
    if (isFeishuLoginUrl(cur)) {
        val u = cur.toHttpUrlOrNull()
        val redirect = listOf("redirect_uri", "redirect_url")
            .firstNotNullOfOrNull { key -> u?.queryParameter(key)?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) } }
        if (!redirect.isNullOrBlank()) return redirect
        return init.ifBlank { cur }
    }
    return if (cur.startsWith("http://", true) || cur.startsWith("https://", true)) cur else init
}

/** 精准唤起本机飞书客户端打开指定文档或页面链接（依次尝试 scheme 与 applink，成功即返回 true）。 */
fun openInFeishuApp(ctx: Context, targetUrl: String, pkgHint: String? = null): Boolean {
    val pkg = pkgHint ?: findInstalledFeishuPackage(ctx) ?: return false
    val raw = targetUrl.trim()
    if (raw.isEmpty()) return false
    val parsed = raw.toHttpUrlOrNull()
    val isDirectAppUri = isFeishuAppScheme(raw.substringBefore(':')) ||
        parsed?.host?.equals("applink.feishu.cn", ignoreCase = true) == true ||
        parsed?.host?.equals("applink.larksuite.com", ignoreCase = true) == true
    val candidates = if (isDirectAppUri) {
        listOf(Uri.parse(raw))
    } else {
        val enc = URLEncoder.encode(raw, "UTF-8")
        val appLinkHost = if (pkg == "com.larksuite.suite") "applink.larksuite.com" else "applink.feishu.cn"
        listOf(
            Uri.parse("lark://client/web_url/open?mode=window&url=$enc"),
            Uri.parse("https://$appLinkHost/client/web_url/open?mode=window&url=$enc")
        )
    }
    for (uri in candidates) {
        val ok = runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (ok) return true
    }
    return false
}

/** 清理 Android WebView UA 中的 `; wv` 标记，按标准移动浏览器呈现以减少第三方站点降级与强拉端弹窗。 */
private fun sanitizeWebViewUserAgent(defaultUa: String): String =
    defaultUa
        .replace(Regex(";\\s*wv(?=\\))", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bVersion/[\\d.]+\\s+"), "")
        .replace(Regex("\\s{2,}"), " ")
        .trim()

private fun flushWebViewCookies() {
    runCatching { CookieManager.getInstance().flush() }
}

/** 独行无后缀链接是否具有下载/媒体特征，值得静默做一次 HEAD 探测以尝试升级原生卡片。 */
fun shouldAutoProbeStandaloneLink(label: String, url: String): Boolean {
    if (isFeishuWebUrl(url)) return false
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
    val decodedSeg = if (seg.isBlank() || seg.equals("download", true)) ""
    else runCatching { URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
    if (decodedSeg.endsWith(".apk", true)) return decodedSeg
    extractApkNameFromQuery(rawUrl)?.let { return it }
    return decodedSeg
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
// 2. 进程级大 APK 下载与安装托管（滑走列表/关弹窗不中断、IO 线程安装防 ANR）
// ============================================================

object ApkDownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, okhttp3.Call>()
    private val cancelledKeys = ConcurrentHashMap.newKeySet<String>()

    fun start(
        ctx: Context,
        api: Api,
        installKey: String,
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val appCtx = ctx.applicationContext
        if (!Installer.canInstallOrEngine(appCtx)) {
            AppState.updateInstall(installKey) {
                it.copy(phase = AppState.InstallPhase.ERROR, message = "需开启安装应用权限")
            }
            Installer.openInstallPermissionSettings(ctx)
            return
        }
        val existing = jobs[installKey]
        if (existing != null && existing.isActive) return
        cancelledKeys.remove(installKey)

        AppState.updateInstall(installKey) {
            it.copy(phase = AppState.InstallPhase.DOWNLOADING, progress = 0f, confirmIntent = null, message = "准备下载…")
        }

        val job = scope.launch {
            val targetFile = File(appCtx.cacheDir, "apks/$installKey.apk")
            try {
                // 几百兆大包避免囤积：开下新 APK 前先在后台删掉更早未装完的旧 APK（绝不阻塞主线程）
                DownloadCacheCleaner.clearOtherApksBlocking(appCtx, keepPath = targetFile.absolutePath)

                if (targetFile.exists() && targetFile.length() >= 1024) {
                    runCatching { targetFile.setLastModified(System.currentTimeMillis()) }
                    AppState.updateInstall(installKey) {
                        it.copy(sizeBytes = targetFile.length(), progress = 1f)
                    }
                } else {
                    api.downloadUrl(
                        rawUrl = url,
                        dest = targetFile,
                        extraHeaders = extraHeaders,
                        onBytes = { read, total ->
                            if (installKey in cancelledKeys) return@downloadUrl
                            val msg = if (total > 0) {
                                "${Installer.formatSize(read)} / ${Installer.formatSize(total)}"
                            } else {
                                "已下载 ${Installer.formatSize(read)}"
                            }
                            AppState.updateInstall(installKey) {
                                it.copy(
                                    sizeBytes = if (total > 0) total else it.sizeBytes,
                                    message = msg
                                )
                            }
                        },
                        onCall = { call ->
                            activeCalls[installKey] = call
                            if (installKey in cancelledKeys) call.cancel()
                        },
                        onProgress = { p ->
                            if (installKey in cancelledKeys) return@downloadUrl
                            AppState.updateInstall(installKey) { it.copy(progress = p) }
                        }
                    )
                }

                if (installKey in cancelledKeys) return@launch
                AppState.updateInstall(installKey) {
                    it.copy(phase = AppState.InstallPhase.VERIFYING, message = "校验签名…")
                }
                val info = Installer.inspect(appCtx, targetFile) ?: run {
                    runCatching { targetFile.delete() }
                    error("不是有效的 APK 安装包")
                }
                val match = Installer.signatureMatchesInstalled(appCtx, targetFile, info.pkg)
                if (match == false) {
                    runCatching { targetFile.delete() }
                    error("签名与已装版本不一致，已拦截")
                }

                // 全程在 Dispatchers.IO 拷贝几百兆安装包到 PackageInstaller Session，彻底杜绝主线程 ANR
                Installer.install(appCtx, targetFile, installKey, info)
            } catch (e: CancellationException) {
                runCatching { File(targetFile.parentFile, targetFile.name + ".part").delete() }
                AppState.updateInstall(installKey) {
                    it.copy(phase = AppState.InstallPhase.IDLE, progress = 0f, message = "")
                }
            } catch (e: Throwable) {
                runCatching { File(targetFile.parentFile, targetFile.name + ".part").delete() }
                val cancelled = (installKey in cancelledKeys) ||
                    (e is java.io.InterruptedIOException && e.message == "已取消下载")
                AppState.updateInstall(installKey) {
                    if (cancelled) it.copy(phase = AppState.InstallPhase.IDLE, progress = 0f, message = "")
                    else it.copy(phase = AppState.InstallPhase.ERROR, message = e.message ?: "下载或安装失败")
                }
            } finally {
                activeCalls.remove(installKey)
                jobs.remove(installKey)
            }
        }
        jobs[installKey] = job
    }

    fun clearCancelled(installKey: String) {
        cancelledKeys.remove(installKey)
    }

    fun isCancelled(installKey: String): Boolean = installKey in cancelledKeys

    fun registerExternalCall(installKey: String, call: okhttp3.Call) {
        activeCalls[installKey] = call
        if (installKey in cancelledKeys) call.cancel()
    }

    fun unregisterExternalCall(installKey: String) {
        activeCalls.remove(installKey)
    }

    fun cancel(ctx: Context, installKey: String) {
        cancelledKeys.add(installKey)
        activeCalls.remove(installKey)?.cancel()
        jobs.remove(installKey)?.cancel()
        val appCtx = ctx.applicationContext
        DownloadCacheCleaner.runOffMain {
            File(appCtx.cacheDir, "apks/$installKey.apk.part").delete()
        }
        AppState.updateInstall(installKey) {
            it.copy(phase = AppState.InstallPhase.IDLE, progress = 0f, autoUpdating = false, message = "")
        }
    }
}

// ============================================================
// 2b. 消息流原生媒体/APK/文件链接卡片（纯白克制风，支持任意 HTTP/HTTPS 直链）
// ============================================================

/** 支持任意 HTTP/HTTPS 直链的原生 APK 安装卡（进程级后台下载 + IO 线程安装 + 装完自动删缓存）。 */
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
    val installKey = remember(url) { "url_${urlStableHash(url)}" }
    val st = AppState.installs[installKey] ?: AppState.InstallStatus(sizeBytes = initialSize)
    val pkgTick = AppState.packageChangeTick.intValue
    val cachedProbe = remember(url) { LinkProbeCache.peek(url) }
    var probedMeta by remember(url) { mutableStateOf(cachedProbe.second) }
    LaunchedEffect(url, initialSize) {
        if (initialSize <= 0L && st.sizeBytes <= 0L && !cachedProbe.first) {
            probedMeta = LinkProbeCache.probe(api, url, timeoutMs = 2200L)
        }
    }
    val resolvedApkFileName = remember(url, probedMeta) {
        probedMeta?.fileName?.takeIf { it.endsWith(".apk", true) }
            ?: guessFileNameFromUrl(probedMeta?.finalUrl?.ifBlank { url } ?: url).takeIf { it.endsWith(".apk", true) }
            ?: guessFileNameFromUrl(url).takeIf { it.endsWith(".apk", true) }
    }
    val fileNameHint = remember(url, label, resolvedApkFileName) {
        resolvedApkFileName
            ?: label.takeIf { it.isNotBlank() }
            ?: "安装包.apk"
    }
    val effectiveSize = when {
        st.sizeBytes > 0L -> st.sizeBytes
        initialSize > 0L -> initialSize
        (probedMeta?.contentLength ?: 0L) > 0L -> probedMeta!!.contentLength
        else -> 0L
    }
    val resolved = remember(installKey, st, pkgTick, effectiveSize) {
        InstalledApkLedger.resolveCardState(ctx, installKey, st, effectiveSize)
    }
    val effectivePhase = if (resolved.isInstalled) AppState.InstallPhase.INSTALLED else st.phase
    val displayTitle = remember(resolved.isInstalled, resolved.appLabel, st.label, label, resolvedApkFileName, fileNameHint) {
        when {
            resolved.isInstalled && resolved.appLabel.isNotEmpty() -> resolved.appLabel
            st.label.isNotEmpty() -> st.label
            label.isBlank() -> fileNameHint
            resolvedApkFileName != null &&
                GENERIC_APK_ACTION_LABEL_RE.matches(label.trim()) &&
                !GENERIC_OR_HASH_APK_FILE_RE.matches(resolvedApkFileName) -> resolvedApkFileName
            else -> label
        }
    }
    val host = remember(url) { hostLabelOfUrl(url) }
    val meta = buildList {
        val verSum = resolved.versionSummary
        if (verSum.isNotEmpty()) add(verSum)
        val sz = Installer.formatSize(if (resolved.sizeBytes > 0L) resolved.sizeBytes else effectiveSize)
        if (sz.isNotEmpty()) add(sz)
        if (st.notInstalledSkip && !resolved.isInstalled) add("仅已装应用支持自动更新")
        if (isEmpty() && host.isNotEmpty()) add(host)
        if (isEmpty()) add("APK")
    }.joinToString(" · ")
    var showActions by remember(url) { mutableStateOf(false) }

    fun triggerPrimaryInstall() {
        when {
            resolved.isInstalled || st.phase == AppState.InstallPhase.INSTALLED -> {
                val targetPkg = resolved.appPkg.ifEmpty { st.pkg }
                if (targetPkg.isEmpty() || !Installer.launchApp(ctx, targetPkg)) AppState.showToast("已安装")
            }
            st.phase == AppState.InstallPhase.AWAITING_CONFIRM -> {
                if (!Installer.launchPendingConfirm(ctx, st.confirmIntent)) {
                    ApkDownloadManager.start(ctx, api, installKey, url, extraHeaders)
                }
            }
            st.phase == AppState.InstallPhase.IDLE || st.phase == AppState.InstallPhase.ERROR -> {
                ApkDownloadManager.start(ctx, api, installKey, url, extraHeaders)
            }
        }
    }

    LaunchedEffect(url, autoStart) {
        if (autoStart && !resolved.isInstalled && st.phase == AppState.InstallPhase.IDLE) {
            ApkDownloadManager.start(ctx, api, installKey, url, extraHeaders)
        }
    }

    val cardBg = if (resolved.isInstalled) ApkInstalledCardBg else Color.White
    val cardBorderColor = if (resolved.isInstalled) ApkInstalledCardBorder else Color(0xFFEAECEF)
    val cardBorderWidth = if (resolved.isInstalled) 0.8.dp else 0.7.dp

    Column(
        modifier
            .padding(top = 6.dp)
            .widthIn(max = 316.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(cardBorderWidth, cardBorderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showActions = true }
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ApkCardIconBox(
                    appIcon = resolved.appIcon,
                    isInstalled = resolved.isInstalled,
                    contentDescription = displayTitle,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            displayTitle,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val pillLabel = when {
                            resolved.isInstalled && resolved.autoUpdated -> "已自动更新"
                            resolved.isInstalled -> "已安装"
                            st.autoUpdating && (st.phase == AppState.InstallPhase.DOWNLOADING || st.phase == AppState.InstallPhase.VERIFYING || st.phase == AppState.InstallPhase.INSTALLING) -> "自动更新中"
                            st.notInstalledSkip -> "本机未装"
                            else -> null
                        }
                        if (pillLabel != null) {
                            Spacer(Modifier.width(6.dp))
                            ApkCardStatusPill(
                                text = pillLabel,
                                muted = st.notInstalledSkip && !resolved.isInstalled,
                            )
                        }
                    }
                    Text(meta, fontSize = 11.5.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            when (effectivePhase) {
                AppState.InstallPhase.DOWNLOADING -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        if (st.progress >= 0) "${(st.progress * 100).toInt()}%" else "…",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Navy
                    )
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "取消下载",
                        tint = Brand.Subtle,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable { ApkDownloadManager.cancel(ctx, installKey) }
                            .padding(1.dp)
                    )
                }
                AppState.InstallPhase.VERIFYING -> Text("校验中", fontSize = 12.sp, color = Brand.Muted)
                AppState.InstallPhase.AWAITING_CONFIRM -> Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerPrimaryInstall() },
                    modifier = Modifier.height(29.dp)
                ) { Text("去确认", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                AppState.InstallPhase.INSTALLING -> MiniIndigoSpinner(15.dp)
                AppState.InstallPhase.INSTALLED -> OutlinedButton(
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Brand.Navy),
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, Brand.Navy),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerPrimaryInstall() },
                    modifier = Modifier.height(29.dp)
                ) { Text(if (resolved.isSelfApp) "已生效" else "打开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Brand.Navy) }
                AppState.InstallPhase.IDLE, AppState.InstallPhase.ERROR -> Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerPrimaryInstall() },
                    modifier = Modifier.height(29.dp)
                ) { Text(if (st.phase == AppState.InstallPhase.ERROR) "重试" else "安装", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        if (effectivePhase == AppState.InstallPhase.DOWNLOADING) {
            if (st.progress >= 0f) {
                LinearProgressIndicator(
                    progress = { st.progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            }
        }
        if (st.message.isNotEmpty() && !resolved.isInstalled) {
            Text(
                st.message,
                fontSize = 11.5.sp,
                color = if (st.phase == AppState.InstallPhase.ERROR) Brand.Danger else Brand.Muted,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }

    if (showActions) {
        val publicUrl = remember(url) {
            if (url.startsWith("http", ignoreCase = true) && !url.contains("/api/attachments/", ignoreCase = true)) url else null
        }
        ApkActionSheetDialog(
            api = api,
            title = displayTitle,
            metaLine = meta,
            cacheKeyHint = installKey,
            installCacheKeyHint = installKey,
            installPhase = effectivePhase,
            iconBitmap = resolved.appIcon,
            copyableUrl = publicUrl,
            onPrimaryInstallAction = { triggerPrimaryInstall() },
            resolveDownload = {
                ApkDownloadSourceResult.Ready(
                    cacheKey = installKey,
                    url = url,
                    fileName = Installer.sanitizeApkFileName(fileNameHint),
                    headers = extraHeaders,
                    installCacheKey = installKey,
                )
            },
            onDismiss = { showActions = false },
        )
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
            val mp = player
            player = null
            if (mp != null) {
                DownloadCacheCleaner.runOffMain {
                    runCatching { mp.stop() }
                    runCatching { mp.release() }
                }
            }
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
                    player = null
                    DownloadCacheCleaner.runOffMain { runCatching { mp.release() } }
                    true
                }
                mp.prepareAsync()
            }.onFailure {
                preparing = false
                err = "音频无法播放"
                DownloadCacheCleaner.runOffMain { runCatching { mp.release() } }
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
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF6F7FA))
            .border(0.65.dp, Color(0x0F141822), RoundedCornerShape(14.dp))
            .clickable { togglePlay() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Brand.Navy),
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
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF6F7FA))
            .border(0.65.dp, Color(0x0F141822), RoundedCornerShape(14.dp))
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
                    .clip(RoundedCornerShape(9.dp))
                    .background(badgeBg)
                    .border(0.6.dp, Color(0x12141822), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                val badgeTxt = fileBadgeText(displayName, previewKind)
                Text(
                    badgeTxt,
                    fontSize = 10.sp,
                    letterSpacing = if (badgeTxt.length >= 4) (-0.4).sp else 0.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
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
                val hint = if (canPreview) "预览" else "下载"
                val sub = when {
                    downloading -> if (progress >= 0f) "下载中 ${(progress * 100).toInt()}%" else "下载中…"
                    sz.isNotEmpty() -> "$sz · $hint"
                    host.isNotEmpty() -> "$host · $hint"
                    else -> hint
                }
                Text(sub, fontSize = 11.5.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            AppIcons.ChevronRight(Brand.Subtle, 15.dp)
        }
        if (downloading) {
            if (progress >= 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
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

/**
 * 行内疑似安装包下载接口（如无 `.apk` 后缀的网关/制品下载链接）的静默升级卡片：
 * - 上方正文/列表行已正常展示文字链接，此处仅在后台响应头明确判定为 APK 时才在下方挂出原生安装卡片；
 * - 若服务端返回普通网页或其他文件，完全静默不占空间、不产生重复文字链。
 */
@Composable
fun InlineProbedApkCard(api: Api, url: String, label: String) {
    val cached = remember(url) { LinkProbeCache.peek(url) }
    var meta by remember(url) { mutableStateOf(cached.second) }
    var probed by remember(url) { mutableStateOf(cached.first) }

    LaunchedEffect(url) {
        if (!probed) {
            meta = LinkProbeCache.probe(api, url, timeoutMs = 2200L)
            probed = true
        }
    }

    val m = meta ?: return
    val detectedKind = remember(url, label, m) {
        classifyUrl(m.finalUrl.ifBlank { url }, label, m.contentType, m.fileName)
    }
    if (detectedKind == UrlKind.APK) {
        val resolvedUrl = m.finalUrl.ifBlank { url }
        val resolvedName = m.fileName.ifBlank { label }
        UrlApkCard(
            api = api,
            url = resolvedUrl,
            label = label.ifBlank { resolvedName },
            initialSize = m.contentLength.coerceAtLeast(0L)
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
        LightDialogSystemBars()
        Box(
            Modifier
                .fillMaxSize()
                .background(Brand.Scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color.White)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Brand.BorderStrong)
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(badgeBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(fileBadgeText(displayName, kind), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = badgeFg)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(displayName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (sizeStr.isNotEmpty()) {
                            Text(sizeStr, style = BrandType.CaptionNum, color = Brand.Muted)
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
    val forceWeb: Boolean = false,
)

object InAppLinkRouter {
    val activeRequest = mutableStateOf<LinkOpenRequest?>(null)

    fun open(rawUrl: String, titleHint: String = "", forceWeb: Boolean = false) {
        val u = rawUrl.trim()
        if (u.isEmpty()) return
        activeRequest.value = LinkOpenRequest(u, titleHint, SystemClock.uptimeMillis(), forceWeb = forceWeb)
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
    data class PgyerApk(val url: String, val name: String) : ResolvedLinkTarget()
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
        val scopeKey = "${api.server}|${api.slug}"

        suspend fun resolveIssueRef(ref: String): Triple<String, String, String>? {
            if (ref.isEmpty() || !api.loggedIn) return null
            if (UUID_RE.matches(ref)) {
                val cached = WorkCache.getIssue(scopeKey, ref)
                val hintIdent = cached?.identifier?.ifEmpty { req.titleHint } ?: req.titleHint
                return Triple(ref, cached?.title.orEmpty(), hintIdent)
            }
            WorkCache.findByIdentifier(scopeKey, ref)?.let { return it }
            val fetched = io { api.resolveIssueByIdentifier(ref) }.getOrNull()
            if (fetched != null && fetched.id.isNotEmpty()) {
                WorkCache.setIssue(scopeKey, fetched)
                return Triple(fetched.id, fetched.title, fetched.identifier.ifEmpty { ref.uppercase() })
            }
            return null
        }

        // 0. 站内任务引用协议 `mention://issue/<idOrIdent>` → 直接应用内跳任务详情（保留原 Tab，返回直回原位）
        if (raw.startsWith("mention://issue/", true)) {
            val ref = raw.substringAfter("mention://issue/").substringBefore('?').substringBefore('#').trim()
            if (ref.isNotEmpty() && api.loggedIn) {
                val hit = resolveIssueRef(ref)
                if (hit != null) {
                    AppState.openIssueReq.value = AppState.OpenIssueRequest(
                        issueId = hit.first,
                        titleHint = hit.second,
                        identifierHint = hit.third,
                        switchToWorkTab = false,
                    )
                } else {
                    AppState.showToast("未找到任务 $ref", MicroToastIcon.INFO)
                }
            }
            InAppLinkRouter.dismiss()
            return@LaunchedEffect
        }

        // 1. 非 http(s) 协议：mailto:/tel: 交系统处理，飞书深链直唤本机飞书，其余不强行跳出外部浏览器
        if (!raw.startsWith("http://", true) && !raw.startsWith("https://", true) && !raw.startsWith("/")) {
            val rawScheme = raw.substringBefore(':')
            if (isFeishuAppScheme(rawScheme)) {
                if (!openInFeishuApp(ctx, raw)) {
                    AppState.showToast("未安装飞书客户端", MicroToastIcon.INFO)
                }
            } else if (raw.startsWith("mailto:", true) || raw.startsWith("tel:", true)) {
                val ok = runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
                if (!ok) AppState.showToast("无法打开此链接", MicroToastIcon.INFO)
            } else {
                AppState.showToast("不支持在应用内打开该链接", MicroToastIcon.INFO)
            }
            InAppLinkRouter.dismiss()
            return@LaunchedEffect
        }

        val fullUrl = api.resolveUrl(raw)

        // 2. 站内 Multica 任务深链 → 应用内直接跳工作任务详情（保留原 Tab，返回直回原位）
        val ownIssueRef = parseMulticaIssueRef(api, fullUrl)
        if (!ownIssueRef.isNullOrBlank() && api.loggedIn) {
            val hit = resolveIssueRef(ownIssueRef)
            if (hit != null) {
                AppState.openIssueReq.value = AppState.OpenIssueRequest(
                    issueId = hit.first,
                    titleHint = hit.second,
                    identifierHint = hit.third,
                    switchToWorkTab = false,
                )
                InAppLinkRouter.dismiss()
                return@LaunchedEffect
            }
        }

        // 2b. 蒲公英应用分发链接 → 直接唤起原生解析与直装卡（免广告免层层跳转；forceWeb 时才进应用内浏览器）
        if (!req.forceWeb && isPgyerAppUrl(fullUrl)) {
            target = ResolvedLinkTarget.PgyerApk(fullUrl, req.titleHint)
            return@LaunchedEffect
        }

        // 2c. 飞书/Lark 链接：若开启默认直跳且本机已装飞书则直接交接，否则 0ms 秒开应用内持久化浏览器
        if (isFeishuWebUrl(fullUrl)) {
            if (!req.forceWeb && prefs.getBoolean(PREF_FEISHU_OPEN_IN_APP, false) && openInFeishuApp(ctx, fullUrl)) {
                InAppLinkRouter.dismiss()
                return@LaunchedEffect
            }
            target = ResolvedLinkTarget.Web(fullUrl, req.titleHint)
            return@LaunchedEffect
        }

        // 3. 精准分流：
        // - 明确媒体/APK/PDF/二进制下载后缀直接进对应原生视图；
        // - 歧义文本后缀（如 GitHub /blob/.../README.md）或带下载特征链接先做 ≤1.8s HEAD 探测，若返回 text/html 仍进应用内浏览器；
        // - 普通网页链接 0ms 秒开应用内浏览器（若实际是文件流，浏览器 DownloadListener 会无缝接管）。
        val ambiguousTextUrl = looksLikeAmbiguousTextFileUrl(fullUrl)
        var kind = if (ambiguousTextUrl) UrlKind.WEB else classifyUrl(fullUrl, req.titleHint)
        var finalUrl = fullUrl
        var fileName = guessFileNameFromUrl(fullUrl).ifBlank { req.titleHint }
        var mime = ""
        var size = 0L

        val needProbe = ambiguousTextUrl ||
            (kind == UrlKind.WEB && shouldAutoProbeStandaloneLink(req.titleHint, fullUrl))
        if (needProbe && !req.forceWeb) {
            val meta = LinkProbeCache.probe(api, fullUrl, timeoutMs = 1800L)
            if (meta != null) {
                finalUrl = meta.finalUrl.ifBlank { fullUrl }
                if (isPgyerAppUrl(finalUrl)) {
                    target = ResolvedLinkTarget.PgyerApk(finalUrl, req.titleHint)
                    return@LaunchedEffect
                }
                mime = meta.contentType
                if (meta.fileName.isNotBlank()) fileName = meta.fileName
                if (meta.contentLength > 0) size = meta.contentLength
                kind = classifyUrl(finalUrl, req.titleHint, meta.contentType, meta.fileName)
            } else if (ambiguousTextUrl && !fullUrl.contains("/blob/", true) && !fullUrl.contains("/tree/", true)) {
                kind = classifyUrl(fullUrl, req.titleHint)
            }
        }
        if (req.forceWeb) {
            target = ResolvedLinkTarget.Web(fullUrl, req.titleHint)
            return@LaunchedEffect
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
                LightDialogSystemBars()
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brand.Scrim)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            InAppLinkRouter.dismiss()
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Brand.BorderStrong))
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
                LightDialogSystemBars()
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brand.Scrim)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            InAppLinkRouter.dismiss()
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Brand.BorderStrong))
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
        is ResolvedLinkTarget.PgyerApk -> {
            Dialog(
                onDismissRequest = { InAppLinkRouter.dismiss() },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            ) {
                LightDialogSystemBars()
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brand.Scrim)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            InAppLinkRouter.dismiss()
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Brand.BorderStrong))
                        Spacer(Modifier.height(10.dp))
                        PgyerApkCard(
                            api = api,
                            url = t.url,
                            label = t.name,
                            autoStart = true,
                            onOpenWebFallback = { InAppLinkRouter.open(t.url, t.name, forceWeb = true) },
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
                    LightDialogSystemBars()
                    Box(
                        Modifier.fillMaxSize().background(Brand.Scrim),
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
    val prefs = remember(ctx) { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var pageTitle by remember(initialUrl) { mutableStateOf(initialTitle.ifBlank { hostLabelOfUrl(initialUrl) }) }
    var loadProgress by remember(initialUrl) { mutableIntStateOf(0) }
    var isLoadingPage by remember(initialUrl) { mutableStateOf(true) }
    var firstPaintRevealed by remember(initialUrl) { mutableStateOf(false) }
    var loadEpoch by remember(initialUrl) { mutableIntStateOf(0) }
    var slowLoadHint by remember(initialUrl) { mutableStateOf(false) }
    var targetProgress by remember(initialUrl) { mutableFloatStateOf(0.14f) }
    var progressVisible by remember(initialUrl) { mutableStateOf(true) }
    var spaProbeJob by remember(initialUrl) { mutableStateOf<Job?>(null) }
    var canGoBack by remember(initialUrl) { mutableStateOf(false) }
    var canGoForward by remember(initialUrl) { mutableStateOf(false) }
    var showMoreMenu by remember(initialUrl) { mutableStateOf(false) }
    var webViewRef by remember(initialUrl) { mutableStateOf<WebView?>(null) }
    var pageError by remember(initialUrl) { mutableStateOf<String?>(null) }

    val feishuPkg = remember(ctx) { findInstalledFeishuPackage(ctx) }
    val isFeishuContext = remember(initialUrl, currentUrl) { isFeishuWebUrl(initialUrl) || isFeishuWebUrl(currentUrl) }
    var feishuDefaultApp by remember { mutableStateOf(prefs.getBoolean(PREF_FEISHU_OPEN_IN_APP, false)) }

    fun revealFirstPaint() {
        spaProbeJob?.cancel()
        spaProbeJob = null
        firstPaintRevealed = true
        slowLoadHint = false
    }

    fun scheduleSpaReadinessProbe(v: WebView) {
        if (firstPaintRevealed || pageError != null) return
        spaProbeJob?.cancel()
        spaProbeJob = scope.launch {
            var ready = false
            for (attempt in 0 until 11) {
                var probeDone = false
                v.evaluateJavascript(
                    "(function(){try{var b=document.body;if(!b)return '0';if((b.innerText||'').trim().length>=8)return '1';var els=b.querySelectorAll('img,svg,canvas,input,textarea,video,iframe,button');for(var i=0;i<els.length&&i<24;i++){var r=els[i].getBoundingClientRect();if(r.width>=16&&r.height>=16)return '1';}return '0';}catch(e){return '1';}})()"
                ) { res ->
                    if (res?.contains("1") == true) ready = true
                    probeDone = true
                }
                var waited = 0
                while (!probeDone && waited < 120) {
                    delay(20L)
                    waited += 20
                }
                if (ready || firstPaintRevealed || pageError != null) break
                if (attempt < 10) delay(140L)
            }
            if (!firstPaintRevealed && pageError == null) {
                revealFirstPaint()
            }
        }
    }

    fun triggerReload(resetSkeletonIfHidden: Boolean) {
        pageError = null
        isLoadingPage = true
        loadProgress = 12
        targetProgress = 0.14f
        progressVisible = true
        slowLoadHint = false
        if (resetSkeletonIfHidden) {
            spaProbeJob?.cancel()
            spaProbeJob = null
            firstPaintRevealed = false
        }
        loadEpoch++
        webViewRef?.reload()
    }

    // 阻尼连续进度条推进：防止卡在 15% 或僵硬跳满；首屏已出内容后若后台脚本拖尾，最多跟进 1s 自动滑满淡隐
    LaunchedEffect(loadEpoch, isLoadingPage, firstPaintRevealed, pageError) {
        if (pageError != null) {
            progressVisible = false
            return@LaunchedEffect
        }
        if (isLoadingPage || !firstPaintRevealed) {
            progressVisible = true
            var postPaintMs = 0L
            while (isLoadingPage || !firstPaintRevealed) {
                if (firstPaintRevealed && (loadProgress >= 85 || postPaintMs >= 1000L)) break
                val real = (loadProgress / 100f).coerceIn(0f, 0.94f)
                val next = maxOf(targetProgress + (0.92f - targetProgress) * 0.14f, real).coerceAtMost(0.92f)
                targetProgress = next
                delay(120L)
                if (firstPaintRevealed) postPaintMs += 120L
            }
        }
        targetProgress = 1f
        delay(240L)
        progressVisible = false
    }

    // 慢网兜底定时器：3.5s 浮现轻重试，12s 安全阀防三方脚本卡死遮罩
    LaunchedEffect(loadEpoch, firstPaintRevealed, pageError) {
        if (!firstPaintRevealed && pageError == null) {
            delay(3500L)
            if (!firstPaintRevealed && pageError == null) {
                slowLoadHint = true
            }
            delay(8500L)
            if (!firstPaintRevealed && pageError == null && loadProgress >= 50) {
                revealFirstPaint()
            }
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "browserProgress"
    )
    val animatedProgressAlpha by animateFloatAsState(
        targetValue = if (progressVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "browserProgressAlpha"
    )

    // HTML5 视频全屏自定义视图
    var customVideoView by remember(initialUrl) { mutableStateOf<View?>(null) }
    var customVideoCallback by remember(initialUrl) { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    // 浏览器级下载接管状态
    var dlState by remember(initialUrl) { mutableStateOf<BrowserDownloadState?>(null) }
    var dlJob by remember(initialUrl) { mutableStateOf<Job?>(null) }
    var dlCall by remember(initialUrl) { mutableStateOf<okhttp3.Call?>(null) }
    var dlPreview by remember(initialUrl) { mutableStateOf<Triple<File, String, PreviewKind>?>(null) }
    var dlImageOverlay by remember(initialUrl) { mutableStateOf<Pair<File, String>?>(null) }
    var dlVideoOverlay by remember(initialUrl) { mutableStateOf<MediaRef?>(null) }
    var dlAudioOverlay by remember(initialUrl) { mutableStateOf<Pair<String, String>?>(null) }
    var dlApkSheet by remember(initialUrl) { mutableStateOf<Triple<String, String, Map<String, String>>?>(null) }

    fun cancelDownload() {
        dlCall?.cancel()
        dlCall = null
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

        dlCall?.cancel()
        dlCall = null
        dlJob?.cancel()
        dlState = BrowserDownloadState(dlUrl, guessed, cleanMime, headers, progress = 0f)
        dlJob = scope.launch {
            val dest = File(ctx.cacheDir, "files/dl_${urlStableHash(dlUrl)}_${sanitizeFileName(guessed)}")
            val res = runCatching {
                withContext(Dispatchers.IO) {
                    api.downloadUrl(
                        rawUrl = dlUrl,
                        dest = dest,
                        extraHeaders = headers,
                        onCall = { c -> dlCall = c }
                    ) { p ->
                        dlState = dlState?.copy(progress = p)
                    }
                    DownloadCacheCleaner.trimQuotaIfNeeded(ctx.applicationContext)
                }
                dest
            }
            dlCall = null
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
                if (e is CancellationException || (e is java.io.InterruptedIOException && e.message == "已取消下载")) return@onFailure
                dlState = dlState?.copy(error = e.message ?: "下载失败")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            dlCall?.cancel()
            dlCall = null
            dlJob?.cancel()
            spaProbeJob?.cancel()
            spaProbeJob = null
            flushWebViewCookies()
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
        val dialogView = LocalView.current
        SideEffect {
            val w = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            w?.setWindowAnimations(0)
        }
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .systemBarsPadding()
                    .imePadding()
            ) {
                // 极简原生浏览器顶栏（zIndex 置顶防原生 WebView 初始化首帧越界遮盖）：✕ · 标题/域名 · ⋯
                Column(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(2f)
                        .background(Color.White)
                ) {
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
                        val host = hostLabelOfUrl(currentUrl)
                        val displayTitle = pageTitle.ifBlank { host.ifBlank { "网页" } }
                        Text(
                            displayTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subHost = when {
                            host.isNotEmpty() && !host.equals(displayTitle, ignoreCase = true) -> host
                            !firstPaintRevealed || isLoadingPage -> "连接中…"
                            else -> ""
                        }
                        if (subHost.isNotEmpty()) {
                            Text(
                                subHost,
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
                            if (isFeishuContext && feishuPkg != null) {
                                DropdownMenuItem(
                                    text = { Text("在飞书打开", fontSize = 14.sp, color = Brand.Ink) },
                                    onClick = {
                                        showMoreMenu = false
                                        view.tickHaptic()
                                        flushWebViewCookies()
                                        val dest = resolveFeishuTargetUrl(currentUrl, initialUrl)
                                        if (openInFeishuApp(ctx, dest, feishuPkg)) {
                                            onDismiss()
                                        } else {
                                            AppState.showToast("无法打开飞书客户端", MicroToastIcon.INFO)
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("飞书链接默认用飞书打开", fontSize = 14.sp, color = Brand.Ink)
                                            if (feishuDefaultApp) {
                                                Spacer(Modifier.width(12.dp))
                                                AppIcons.Check(Brand.Navy, 15.dp)
                                            }
                                        }
                                    },
                                    onClick = {
                                        val next = !feishuDefaultApp
                                        feishuDefaultApp = next
                                        prefs.edit().putBoolean(PREF_FEISHU_OPEN_IN_APP, next).apply()
                                        showMoreMenu = false
                                        AppState.showToast(
                                            if (next) "后续将默认用飞书打开" else "后续将默认在应用内打开"
                                        )
                                    }
                                )
                                HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                            }
                            DropdownMenuItem(
                                text = { Text("刷新页面", fontSize = 14.sp, color = Brand.Ink) },
                                onClick = {
                                    showMoreMenu = false
                                    triggerReload(resetSkeletonIfHidden = !firstPaintRevealed || pageError != null)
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

                // 固定 0.5dp 极细分割线（不和进度条互换，避免完成后高度微跳）
                HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                }

                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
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
                                    userAgentString = sanitizeWebViewUserAgent(userAgentString)
                                    javaScriptCanOpenWindowsAutomatically = true
                                    setSupportMultipleWindows(true)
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
                                        // 飞书专用 scheme：自动拉端静默吞掉防骚扰，用户主动点击则精准交接本机飞书
                                        if (isFeishuAppScheme(scheme)) {
                                            if (request.hasGesture()) {
                                                flushWebViewCookies()
                                                val ok = openInFeishuApp(c, u.toString(), feishuPkg) ||
                                                    openInFeishuApp(c, resolveFeishuTargetUrl(currentUrl, initialUrl), feishuPkg)
                                                if (ok) {
                                                    onDismiss()
                                                } else {
                                                    AppState.showToast("未安装飞书客户端", MicroToastIcon.INFO)
                                                }
                                            }
                                            return true
                                        }
                                        // intent:// 自动提取 fallback 网页留在应用内打开，非手势自动拉端静默拦截
                                        if (scheme == "intent") {
                                            val intentStr = u.toString()
                                            if (request.hasGesture() && isFeishuIntentUrl(intentStr) && feishuPkg != null) {
                                                flushWebViewCookies()
                                                val dest = resolveFeishuTargetUrl(currentUrl, initialUrl)
                                                if (openInFeishuApp(c, dest, feishuPkg)) {
                                                    onDismiss()
                                                    return true
                                                }
                                            }
                                            val fallback = extractIntentFallbackUrl(intentStr)
                                            if (!fallback.isNullOrBlank()) {
                                                v.loadUrl(fallback)
                                            } else if (request.hasGesture()) {
                                                AppState.showToast("已留在应用内，未跳出外部应用", MicroToastIcon.INFO)
                                            }
                                            return true
                                        }
                                        // 仅 mailto/tel 交系统拨号/邮件；其他第三方 App scheme 一律留在应用内不强跳
                                        if (request.hasGesture() && (scheme == "mailto" || scheme == "tel")) {
                                            runCatching {
                                                c.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                        } else if (request.hasGesture()) {
                                            AppState.showToast("已留在应用内，未跳出外部应用", MicroToastIcon.INFO)
                                        }
                                        return true
                                    }

                                    override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                        pageError = null
                                        isLoadingPage = true
                                        loadProgress = 12
                                        if (firstPaintRevealed) {
                                            targetProgress = 0.14f
                                            progressVisible = true
                                        }
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        canGoBack = v.canGoBack()
                                        canGoForward = v.canGoForward()
                                    }

                                    override fun onPageCommitVisible(v: WebView, url: String?) {
                                        scheduleSpaReadinessProbe(v)
                                    }

                                    override fun onPageFinished(v: WebView, url: String?) {
                                        isLoadingPage = false
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        if (!v.title.isNullOrBlank()) pageTitle = v.title!!
                                        canGoBack = v.canGoBack()
                                        canGoForward = v.canGoForward()
                                        if (isFeishuContext || isFeishuWebUrl(url.orEmpty())) {
                                            flushWebViewCookies()
                                        }
                                        if (!firstPaintRevealed && pageError == null && spaProbeJob == null) {
                                            scheduleSpaReadinessProbe(v)
                                        }
                                    }

                                    override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                                        // 支持 SPA 前端路由（React/Vue/飞书等）实时同步地址与前进后退态
                                        if (!url.isNullOrBlank() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                                            currentUrl = url
                                        }
                                        canGoBack = v.canGoBack()
                                        canGoForward = v.canGoForward()
                                    }

                                    override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) {
                                            val desc = error.description?.toString()?.trim().orEmpty()
                                            pageError = desc.ifEmpty { "请检查网络或内网连接后重试" }
                                            isLoadingPage = false
                                            slowLoadHint = false
                                            spaProbeJob?.cancel()
                                            spaProbeJob = null
                                            firstPaintRevealed = true
                                        }
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(v: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }

                                    override fun onReceivedTitle(v: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }

                                    override fun onCreateWindow(
                                        v: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: Message?,
                                    ): Boolean {
                                        // 拦截 target="_blank" 与 window.open()，全部收拢在当前应用内浏览器打开，不跳外部
                                        val hostWeb = v ?: return false
                                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                        val temp = WebView(c).apply {
                                            webViewClient = object : WebViewClient() {
                                                override fun shouldOverrideUrlLoading(tv: WebView, req: WebResourceRequest): Boolean {
                                                    val next = req.url?.toString().orEmpty()
                                                    val nextScheme = next.substringBefore(':')
                                                    if (next.startsWith("http://", true) || next.startsWith("https://", true)) {
                                                        if (looksLikeApk(next)) {
                                                            startBrowserDownload(next, hostWeb.settings.userAgentString, null, "application/vnd.android.package-archive")
                                                        } else {
                                                            hostWeb.loadUrl(next)
                                                        }
                                                    } else if (isFeishuAppScheme(nextScheme)) {
                                                        // 弹窗拉端静默拦截，不打断当前文档浏览
                                                    } else if (next.startsWith("intent:", true)) {
                                                        extractIntentFallbackUrl(next)?.let { hostWeb.loadUrl(it) }
                                                    }
                                                    runCatching { tv.destroy() }
                                                    return true
                                                }
                                            }
                                            postDelayed({ runCatching { destroy() } }, 15_000L)
                                        }
                                        transport.webView = temp
                                        resultMsg.sendToTarget()
                                        return true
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

                    // 方案 A：冷灰微光文档骨架首屏承接（真实内容绘制就绪前防止死白屏，200ms 柔和淡出）
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !firstPaintRevealed && pageError == null,
                        enter = EnterTransition.None,
                        exit = fadeOut(tween(durationMillis = 200)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        WebPageLoadingSkeleton(
                            slowHint = slowLoadHint,
                            onRetry = {
                                view.tickHaptic()
                                triggerReload(resetSkeletonIfHidden = true)
                            }
                        )
                    }

                    // 顶边 2dp 阻尼冷靛连续进度条（严禁绿色；不挤压正文布局）
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .height(2.dp)
                            .graphicsLayer { alpha = animatedProgressAlpha }
                            .background(Brand.LavenderSoft)
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                                .background(Brand.Navy)
                        )
                    }

                    // 纯白原生断网/加载失败兜底页（替代 WebView 默认报错页）
                    pageError?.let { errText ->
                        Column(
                            Modifier
                                .fillMaxSize()
                                .background(Color.White)
                                .padding(horizontal = 32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("页面暂时无法访问", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                            Spacer(Modifier.height(6.dp))
                            Text(errText, fontSize = 12.5.sp, color = Brand.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(18.dp))
                            Button(
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp),
                                onClick = {
                                    triggerReload(resetSkeletonIfHidden = true)
                                }
                            ) {
                                Text("重新加载", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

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
                        .background(Brand.Scrim)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            dlApkSheet = null
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(Color.White)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .navigationBarsPadding()
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Brand.BorderStrong))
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
                        .background(Brand.Scrim)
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
                        .background(Brand.Navy)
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
// 6. 下载资源异步自动清理机制（分池管理、绝不阻塞主线程）
// ============================================================

/**
 * 统一后台异步管理应用下载缓存（单后台线程串行执行，严禁在主线程做大文件删除/遍历）：
 * 1. 大 APK 专池（`apks/` + `ota/`）：
 *    - 安装成功即异步删除，零几百兆残留；
 *    - 开下新 APK 前自动清掉更早未装完的旧 APK（最多仅保留当前 1 个在途大包）；
 *    - 每次冷启动异步清理超过 24 小时未装完的残留包与超过 1 小时的 `.part` 残片；
 *    - 不与普通文档池混算配额，避免单个几百兆 APK 误伤清光当天的 PDF/视频/文档。
 * 2. 普通文件池（`files/` 含 `files/share`）：
 *    - 每次冷启动异步清理超过 24 小时的文件；
 *    - 独立容量上限 300 MB，超限时按最久未使用（LRU）异步淘汰至 200 MB。
 * 3. 临时截屏/录帧（`shots/` 与 `rec_*`）：
 *    - 每次冷启动异步清理超过 24 小时的孤立临时文件，严格跳过仍在 `Outbox` 暂存箱中的素材。
 */
object DownloadCacheCleaner {
    private const val MAX_AGE_MS = 24L * 60L * 60L * 1000L // 1 天
    private const val STALE_PART_MS = 60L * 60L * 1000L // 1 小时前的残留 .part
    private const val ACTIVE_GRACE_MS = 60L * 1000L // 1 分钟内刚写入/访问的文件绝不误删
    private const val MAX_FILES_POOL_BYTES = 300L * 1024L * 1024L // 普通文件池 300 MB 上限
    private const val TARGET_FILES_POOL_BYTES = 200L * 1024L * 1024L // 淘汰收敛至 200 MB

    private val lock = Any()
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "download-cache-io").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    /** 提交任意资源释放/文件清理任务到低优先级单后台线程，绝不阻塞主线程。 */
    fun runOffMain(block: () -> Unit) {
        ioExecutor.execute { runCatching(block) }
    }

    /** 启动异步清理入口（后台低优先级线程执行，零主线程阻塞）。 */
    fun pruneAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        runOffMain { pruneOnStartup(appCtx) }
    }

    /** 下载普通文件完成后的异步容量兜底（仅裁剪 files/ 独立池，不阻塞调用方）。 */
    fun trimQuotaIfNeeded(ctx: Context) {
        val appCtx = ctx.applicationContext
        runOffMain {
            synchronized(lock) {
                val now = System.currentTimeMillis()
                val protectedPaths = Outbox.items.mapNotNull { it.shot?.absolutePath }.toSet()
                trimFilesPoolLocked(appCtx, now, protectedPaths)
            }
        }
    }

    /** 开下新 APK 前在 IO 线程清理 apks/ 目录里更早的旧 APK，防止囤积多个几百兆安装包。 */
    fun clearOtherApksBlocking(ctx: Context, keepPath: String) = synchronized(lock) {
        clearOtherInDirLocked(File(ctx.cacheDir, "apks"), keepPath)
    }

    /** 开下新 OTA 前在 IO 线程清理 ota/ 目录里更早的旧升级包。 */
    fun clearOtherOtasBlocking(ctx: Context, keepPath: String) = synchronized(lock) {
        clearOtherInDirLocked(File(ctx.cacheDir, "ota"), keepPath)
    }

    private fun clearOtherInDirLocked(dir: File, keepPath: String) {
        if (!dir.exists()) return
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            if (f.absolutePath == keepPath || f.absolutePath == "$keepPath.part") return@forEach
            if (f.name.endsWith(".part", true) && (now - f.lastModified()) < STALE_PART_MS) return@forEach
            runCatching { f.delete() }
        }
    }

    /** 每次启动清理 24 小时前下载的资源、已生效的旧 OTA 包，并对普通文件池做容量上限检查。 */
    fun pruneOnStartup(ctx: Context): Pair<Int, Long> = synchronized(lock) {
        val now = System.currentTimeMillis()
        var deletedCount = 0
        var freedBytes = 0L

        val protectedPaths = Outbox.items.mapNotNull { it.shot?.absolutePath }.toSet()

        // 1. 清理 apks / ota / files（含 files/share）中超过 24 小时的文件、已生效旧 OTA 及过期 .part
        val managedDirs = listOf("apks", "ota", "files").map { File(ctx.cacheDir, it) }
        for (dir in managedDirs) {
            if (!dir.exists()) continue
            val isOtaDir = dir.name == "ota"
            dir.walkBottomUp().forEach { f ->
                if (f == dir) return@forEach
                if (f.isDirectory) {
                    if (f.listFiles().isNullOrEmpty()) runCatching { f.delete() }
                    return@forEach
                }
                if (f.absolutePath in protectedPaths) return@forEach
                val age = (now - f.lastModified()).coerceAtLeast(0L)
                val obsoleteOta = isOtaDir && f.name.startsWith("keyu_") && f.name.endsWith(".apk") &&
                    (f.name.removePrefix("keyu_").removeSuffix(".apk").toIntOrNull()?.let { it <= BuildConfig.VERSION_CODE } == true)
                val expired = obsoleteOta ||
                    if (f.name.endsWith(".part", true)) age >= STALE_PART_MS else age >= MAX_AGE_MS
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

        // 3. 普通文件池独立容量上限兜底（apks/ 已有「装完即删 + 最多留 1 个」，不与普通文件混算）
        val (lruCount, lruFreed) = trimFilesPoolLocked(ctx, now, protectedPaths)
        deletedCount += lruCount
        freedBytes += lruFreed

        if (deletedCount > 0) {
            android.util.Log.i("MFLOAT", "DownloadCacheCleaner pruned $deletedCount files (${Installer.formatSize(freedBytes)})")
        }
        deletedCount to freedBytes
    }

    private fun trimFilesPoolLocked(ctx: Context, now: Long, protectedPaths: Set<String>): Pair<Int, Long> {
        val dir = File(ctx.cacheDir, "files")
        if (!dir.exists()) return 0 to 0L
        val allFiles = dir.walkTopDown().filter { it.isFile }.toList()
        var total = allFiles.sumOf { it.length() }
        if (total <= MAX_FILES_POOL_BYTES) return 0 to 0L

        var count = 0
        var freed = 0L
        for (f in allFiles.sortedBy { it.lastModified() }) {
            if (total <= TARGET_FILES_POOL_BYTES) break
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

/**
 * 方案 A：应用内网页首屏微光文档骨架，与 ChatSyncSkeleton 视觉同源，避免打开 SPA 网页时先晒白屏。
 */
@Composable
private fun WebPageLoadingSkeleton(
    slowHint: Boolean,
    onRetry: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "webLoadSkel")
    val shimmerX by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "webShimmerX"
    )
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx().coerceAtLeast(1f) }
        val brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFFF0F2F7), Color(0xFFF8F9FC), Color(0xFFF0F2F7)),
            startX = (shimmerX - 0.5f) * widthPx,
            endX = (shimmerX + 0.5f) * widthPx
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Box(Modifier.width(68.dp).height(18.dp).clip(RoundedCornerShape(6.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.78f).height(22.dp).clip(RoundedCornerShape(7.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.50f).height(22.dp).clip(RoundedCornerShape(7.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.42f).height(11.dp).clip(RoundedCornerShape(5.dp)).background(brush))
            Spacer(Modifier.height(2.dp))
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
            Spacer(Modifier.height(2.dp))
            Box(Modifier.fillMaxWidth().height(13.dp).clip(RoundedCornerShape(5.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.92f).height(13.dp).clip(RoundedCornerShape(5.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.74f).height(13.dp).clip(RoundedCornerShape(5.dp)).background(brush))
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color(0xFFF6F7FB))
                    .border(0.5.dp, Brand.Border, RoundedCornerShape(13.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.fillMaxWidth(0.36f).height(12.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                    Box(Modifier.fillMaxWidth(0.88f).height(11.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                    Box(Modifier.fillMaxWidth(0.70f).height(11.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                }
            }
            Box(Modifier.fillMaxWidth(0.95f).height(13.dp).clip(RoundedCornerShape(5.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.66f).height(13.dp).clip(RoundedCornerShape(5.dp)).background(brush))
        }

        // 超过 3.5s 才浮现的轻量重试胶囊（正常网速下 0 占位）
        androidx.compose.animation.AnimatedVisibility(
            visible = slowHint,
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 },
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
        ) {
            Row(
                Modifier
                    .shadow(6.dp, RoundedCornerShape(999.dp), ambientColor = Color(0x141B2550), spotColor = Color(0x1C1B2550))
                    .liquidGlassOverlay(RoundedCornerShape(999.dp), 18.dp, LiquidGlassTone.LIGHT)
                    .clip(RoundedCornerShape(999.dp))
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("加载较慢", fontSize = 12.sp, color = Brand.Muted)
                Text(
                    "重试",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Navy,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Brand.LavenderSoft)
                        .clickable { onRetry() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}
