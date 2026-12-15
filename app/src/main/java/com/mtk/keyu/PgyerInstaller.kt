package com.mtk.keyu

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// ============================================================
// 蒲公英应用分发链接识别、无广告直链解析与原生 APK 安装卡
// ============================================================

private val PGYER_HOSTS = setOf(
    "pgyer.com",
    "www.pgyer.com",
    "m.pgyer.com",
    "xcxwo.com",
    "www.xcxwo.com",
)

private val PGYER_RESERVED_PATHS = setOf(
    "doc", "docs", "price", "pricing", "user", "users", "manager", "about", "tools",
    "account", "login", "register", "signup", "api", "apiv2", "help", "blog", "news",
    "feedback", "contact", "terms", "privacy", "download", "static", "assets",
    "campaign", "app", "apps", "my", "publish", "cert", "sign", "udid", "ios",
    "android", "harmony", "support", "faq", "status", "console", "home", "index",
    "search", "explore", "enterprise", "team", "order", "pay", "vip", "ad",
)

private val PGYER_URL_IN_TEXT_RE = Regex(
    "(https?://(?:www\\.|m\\.)?(?:pgyer\\.com|xcxwo\\.com)/(?:app/view/)?[A-Za-z0-9._-]+(?:\\?[A-Za-z0-9_=&%.+-]+)?)",
    RegexOption.IGNORE_CASE
)

/** 判断 URL 是否为蒲公英应用分发短链或应用详情链接（自动排除文档/官网/静态资源）。 */
fun isPgyerAppUrl(rawUrl: String): Boolean = extractPgyerShortcut(rawUrl) != null

/** 提取蒲公英短链标识（如 `https://www.pgyer.com/abc123` -> `abc123`）；非应用分发页返回 null。 */
fun extractPgyerShortcut(rawUrl: String): String? {
    val u = rawUrl.trim().toHttpUrlOrNull() ?: return null
    if (u.scheme != "http" && u.scheme != "https") return null
    if (u.host.lowercase() !in PGYER_HOSTS) return null
    val segs = u.pathSegments.filter { it.isNotBlank() }
    if (segs.isEmpty()) return null
    if (segs.size == 1) {
        val seg = segs[0]
        if (seg.length !in 2..64) return null
        if (seg.lowercase() in PGYER_RESERVED_PATHS) return null
        if (seg.contains('.')) return null
        if (!seg.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }) return null
        return seg
    }
    if (segs.size == 3 && segs[0].equals("app", true) && segs[1].equals("view", true) && segs[2].length >= 4) {
        return segs[2]
    }
    return null
}

/** 从一段 Markdown/纯文本中提取去重后的蒲公英应用链接，供正文段落下方自动挂原生安装卡。 */
fun extractPgyerUrlsInText(text: String): List<String> {
    if (!text.contains("pgyer.com", ignoreCase = true) && !text.contains("xcxwo.com", ignoreCase = true)) {
        return emptyList()
    }
    val seen = LinkedHashSet<String>()
    val result = mutableListOf<String>()
    PGYER_URL_IN_TEXT_RE.findAll(text).forEach { m ->
        val raw = m.groupValues[1].trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '）', '。', '，', '；')
        val key = extractPgyerShortcut(raw)?.lowercase() ?: return@forEach
        if (seen.add(key)) {
            result.add(raw)
        }
    }
    return result
}

data class PgyerMeta(
    val pageUrl: String,
    val shortcut: String,
    val appName: String = "",
    val iconUrl: String = "",
    val version: String = "",
    val build: String = "",
    val sizeLabel: String = "",
    val sizeBytes: Long = 0L,
    val platform: String = "unknown", // "android" | "ios" | "harmony" | "unknown"
    val buildKey: String = "",
    val needsPassword: Boolean = false,
) {
    val versionDisplay: String
        get() = when {
            version.isNotEmpty() && build.isNotEmpty() -> "v${version.trimStart('v', 'V')} ($build)"
            version.isNotEmpty() -> "v${version.trimStart('v', 'V')}"
            build.isNotEmpty() -> "build $build"
            else -> ""
        }
}

sealed class PgyerResolveResult {
    data class Ready(
        val meta: PgyerMeta,
        val apkUrl: String,
        val buildKey: String,
        val headers: Map<String, String>,
    ) : PgyerResolveResult()

    data class NeedPassword(
        val meta: PgyerMeta,
        val message: String = "",
    ) : PgyerResolveResult()

    data class UnsupportedPlatform(
        val meta: PgyerMeta,
        val platform: String,
    ) : PgyerResolveResult()

    data class Error(
        val meta: PgyerMeta?,
        val message: String,
    ) : PgyerResolveResult()
}

private class SessionCookieJar : CookieJar {
    private val store = LinkedHashMap<String, Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { c ->
            store["${c.domain}|${c.path}|${c.name}"] = c
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.entries.removeIf { it.value.expiresAt < now }
        return store.values.filter { it.matches(url) }
    }

    @Synchronized
    fun cookieHeaderFor(url: HttpUrl): String =
        loadForRequest(url).joinToString("; ") { "${it.name}=${it.value}" }
}

/**
 * 蒲公英公开页元信息与直链解析器：
 * - 不携带任何 Multica 账号鉴权头，隔离第三方域名；
 * - 预设密码来自本机未入库 local.properties 注入的 BuildConfig.PGYER_PRESET_PASSWORDS，不硬编码；
 * - 解锁成功的短链密码持久化在本机 SharedPreferences，后续同一短链发新版免重复输入；
 * - 下载直接转交进程级 ApkDownloadManager（支持几百兆大包后台下载、IO 安装、装完异步删缓存）。
 */
object PgyerResolver {
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private const val PREVIEW_TTL_MS = 60_000L
    private const val PREF_RECENT_PWDS = "pgyer_recent_pwds"

    private val previewCache = ConcurrentHashMap<String, Pair<PgyerMeta, Long>>()

    private fun newSessionClient(jar: SessionCookieJar): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun peekPreview(url: String): PgyerMeta? {
        val key = extractPgyerShortcut(url)?.lowercase() ?: return null
        val hit = previewCache[key] ?: return null
        if (System.currentTimeMillis() - hit.second > PREVIEW_TTL_MS) return null
        return hit.first
    }

    /** 读取本机已为该蒲公英短链确认记住的安装密码（未记录或无密码时返回空串）。 */
    fun rememberedPassword(ctx: Context, rawUrl: String): String {
        val shortcut = extractPgyerShortcut(rawUrl)?.lowercase() ?: return ""
        val prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        return prefs.getString("pgyer_pwd_$shortcut", "").orEmpty().trim()
    }

    /** 轻量拉取公开页元信息（图标 / 应用名 / 版本 / 大小 / 平台 / 当前构建 aKey），不提交密码。 */
    suspend fun fetchPreview(rawUrl: String): PgyerMeta? = withContext(Dispatchers.IO) {
        val shortcut = extractPgyerShortcut(rawUrl) ?: return@withContext null
        peekPreview(rawUrl)?.let { return@withContext it }
        runCatching {
            val jar = SessionCookieJar()
            val client = newSessionClient(jar)
            val req = Request.Builder().url(rawUrl.trim()).header("User-Agent", MOBILE_UA).build()
            val html = client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
            val meta = parseHtmlMeta(rawUrl.trim(), shortcut, html)
            previewCache[shortcut.lowercase()] = meta to System.currentTimeMillis()
            meta
        }.getOrNull()
    }

    /** 完整解析出可直连下载的真实 APK 地址（自动按优先级尝试已记密码与本机预设密码）。 */
    suspend fun resolveDirectApk(
        ctx: Context,
        rawUrl: String,
        manualPassword: String? = null,
    ): PgyerResolveResult = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        val shortcut = extractPgyerShortcut(url)
            ?: return@withContext PgyerResolveResult.Error(null, "不是有效的蒲公英应用链接")
        val prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val jar = SessionCookieJar()
        val client = newSessionClient(jar)

        try {
            // 1. 拉取最新页面与会话 Cookie
            val initReq = Request.Builder().url(url).header("User-Agent", MOBILE_UA).build()
            var currentPageUrl = url
            var html = client.newCall(initReq).execute().use { r ->
                if (!r.isSuccessful) error("页面访问失败 (HTTP ${r.code})")
                currentPageUrl = r.request.url.toString()
                r.body?.string().orEmpty()
            }
            var meta = parseHtmlMeta(currentPageUrl, shortcut, html)
            previewCache[shortcut.lowercase()] = meta to System.currentTimeMillis()

            // 若初始页面已明确识别为非安卓包（iOS / 鸿蒙），提前拦截不浪费流程
            if (meta.platform == "ios" || meta.platform == "harmony") {
                return@withContext PgyerResolveResult.UnsupportedPlatform(meta, meta.platform)
            }

            // 2. 若需要安装密码，按优先级尝试解锁
            if (meta.needsPassword) {
                val candidates = if (manualPassword != null) {
                    listOf(manualPassword.trim()).filter { it.isNotEmpty() }
                } else {
                    candidatePasswords(prefs, shortcut)
                }
                var unlockedHref = ""
                var lastPwdMsg = ""
                var matchedPwd = ""

                for (pwd in candidates) {
                    val form = FormBody.Builder().add("password", pwd).build()
                    val postReq = Request.Builder()
                        .url(currentPageUrl)
                        .post(form)
                        .header("User-Agent", MOBILE_UA)
                        .header("Referer", currentPageUrl)
                        .header("X-Requested-With", "XMLHttpRequest")
                        .build()
                    val postRaw = client.newCall(postReq).execute().use { r ->
                        if (!r.isSuccessful) "" else r.body?.string().orEmpty()
                    }
                    val json = runCatching { JSONObject(postRaw) }.getOrNull()
                    val code = json?.optString("code")?.trim().orEmpty()
                    val href = json?.optJSONObject("extra")?.optString("href")?.trim().orEmpty()
                    if (code == "0" && href.isNotEmpty()) {
                        unlockedHref = href
                        matchedPwd = pwd
                        break
                    } else {
                        lastPwdMsg = json?.optString("message")?.trim().orEmpty()
                    }
                }

                if (unlockedHref.isEmpty()) {
                    val hint = if (manualPassword != null) {
                        lastPwdMsg.ifBlank { "安装密码不正确，请重试" }
                    } else ""
                    return@withContext PgyerResolveResult.NeedPassword(meta, hint)
                }

                // 持久化该短链有效密码，后续同一短链发新版免再输
                rememberPassword(prefs, shortcut, matchedPwd)

                // 3. 拉取解锁后的应用详情页（携带 sig）
                val unlockReq = Request.Builder()
                    .url(unlockedHref)
                    .header("User-Agent", MOBILE_UA)
                    .header("Referer", currentPageUrl)
                    .build()
                html = client.newCall(unlockReq).execute().use { r ->
                    if (!r.isSuccessful) error("解锁页面加载失败 (HTTP ${r.code})")
                    currentPageUrl = r.request.url.toString()
                    r.body?.string().orEmpty()
                }
                meta = parseHtmlMeta(currentPageUrl, shortcut, html)
                previewCache[shortcut.lowercase()] = meta to System.currentTimeMillis()
            }

            // 4. 校验平台与安装可用状态
            if (meta.platform == "ios" || meta.platform == "harmony") {
                return@withContext PgyerResolveResult.UnsupportedPlatform(meta, meta.platform)
            }
            val isTeamInstall = extractJsVar(html, "isTeamInstall").equals("true", true)
            val hasTeamPerm = extractJsVar(html, "hasTeamInstallPermission").equals("true", true)
            if (isTeamInstall && !hasTeamPerm) {
                return@withContext PgyerResolveResult.Error(meta, "该包需要团队成员登录校验，请改用网页打开")
            }
            if (extractJsVar(html, "isInstallStart").equals("false", true)) {
                return@withContext PgyerResolveResult.Error(meta, "该安装包尚未开放下载")
            }
            if (extractJsVar(html, "isInstallEnd").equals("true", true)) {
                return@withContext PgyerResolveResult.Error(meta, "该安装链接已结束或失效")
            }

            val aKey = extractJsVar(html, "aKey").ifBlank { meta.buildKey }
            if (aKey.isBlank()) {
                return@withContext PgyerResolveResult.Error(meta, "未解析到有效安装包信息，请改用网页打开")
            }

            val httpDomain = extractJsVar(html, "httpDomain").ifBlank { "https://www.pgyer.com" }.trimEnd('/')
            val sig = extractJsVar(html, "sig")
            val timeSign = extractJsVar(html, "timeSign")
            val installToken = extractJsVar(html, "installToken")
            val channelId = extractJsVar(html, "channelId")
            val speedToken = extractJsVar(html, "speedToken")
            val useGoApp = extractJsVar(html, "useGoApp")
            val trafficPackage = extractJsVar(html, "trafficPackage")

            val installUrl = buildString {
                append(httpDomain).append("/app/install/").append(aKey)
                append("?time=").append(System.currentTimeMillis())
                if (sig.isNotEmpty()) append("&sig=").append(URLEncoder.encode(sig, "UTF-8"))
                if (channelId.isNotEmpty() && channelId != "0") append("&channelId=").append(URLEncoder.encode(channelId, "UTF-8"))
                if (useGoApp.isNotEmpty() && useGoApp != "false" && useGoApp != "0") append("&slow=").append(URLEncoder.encode(useGoApp, "UTF-8"))
                if (trafficPackage.equals("true", true)) append("&traffic=true")
                if (speedToken.isNotEmpty()) append("&speedToken=").append(URLEncoder.encode(speedToken, "UTF-8"))
                if (timeSign.isNotEmpty()) {
                    val decodedSign = decodeTimeSign(timeSign)
                    if (decodedSign.isNotEmpty()) append("&timeSign=").append(decodedSign)
                }
                if (installToken.isNotEmpty()) append("&installToken=").append(URLEncoder.encode(installToken, "UTF-8"))
            }

            // 5. 使用 Range: bytes=0-0 跟随重定向拿到最终 CDN APK 直链与精确字节数（绝不拉整包）
            val probeReq = Request.Builder()
                .url(installUrl)
                .header("User-Agent", MOBILE_UA)
                .header("Referer", currentPageUrl)
                .header("Range", "bytes=0-0")
                .build()
            val (finalApkUrl, exactSize) = client.newCall(probeReq).execute().use { r ->
                if (!r.isSuccessful) error("获取安装包直链失败 (HTTP ${r.code})")
                val ct = r.header("Content-Type").orEmpty().lowercase()
                if (ct.startsWith("text/html") || ct.startsWith("application/json")) {
                    error("下载链接校验未通过，请改用网页打开")
                }
                val resolved = r.request.url.toString()
                val total = parseTotalSizeFromHeaders(r.header("Content-Range"), r.body?.contentLength() ?: -1L)
                resolved to total
            }

            val updatedMeta = meta.copy(
                buildKey = aKey,
                sizeBytes = if (exactSize > 0L) exactSize else meta.sizeBytes,
                sizeLabel = if (exactSize > 0L) Installer.formatSize(exactSize) else meta.sizeLabel,
                platform = "android",
            )
            previewCache[shortcut.lowercase()] = updatedMeta to System.currentTimeMillis()

            val finalHttpUrl = finalApkUrl.toHttpUrlOrNull()
            val extraHeaders = buildMap {
                put("User-Agent", MOBILE_UA)
                put("Referer", currentPageUrl)
                if (finalHttpUrl != null) {
                    val cookie = jar.cookieHeaderFor(finalHttpUrl)
                    if (cookie.isNotBlank()) put("Cookie", cookie)
                }
            }

            PgyerResolveResult.Ready(
                meta = updatedMeta,
                apkUrl = finalApkUrl,
                buildKey = aKey,
                headers = extraHeaders,
            )
        } catch (e: Throwable) {
            PgyerResolveResult.Error(peekPreview(url), e.message ?: "解析失败")
        }
    }

    private fun candidatePasswords(prefs: SharedPreferences, shortcut: String): List<String> {
        val out = LinkedHashSet<String>()
        prefs.getString("pgyer_pwd_${shortcut.lowercase()}", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        BuildConfig.PGYER_PRESET_PASSWORDS
            .split(',', ';', ' ', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { out.add(it) }
        prefs.getString(PREF_RECENT_PWDS, "")
            .orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { out.add(it) }
        return out.toList()
    }

    private fun rememberPassword(prefs: SharedPreferences, shortcut: String, pwd: String) {
        val clean = pwd.trim()
        if (clean.isEmpty()) return
        val recent = LinkedHashSet<String>()
        recent.add(clean)
        prefs.getString(PREF_RECENT_PWDS, "")
            .orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { recent.add(it) }
        prefs.edit()
            .putString("pgyer_pwd_${shortcut.lowercase()}", clean)
            .putString(PREF_RECENT_PWDS, recent.take(5).joinToString("\n"))
            .apply()
    }

    /** 对齐蒲公英前端 `decodeData(timeSign)`：将前 24 位 hex 解码为 ASCII 转小写再编回 hex。 */
    private fun decodeTimeSign(raw: String): String {
        val clean = raw.trim()
        if (clean.length < 24) return ""
        val sb = StringBuilder(24)
        for (i in 0 until 12) {
            val byteVal = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return ""
            val lower = byteVal.toChar().lowercaseChar().code
            sb.append("%02x".format(lower))
        }
        return sb.toString()
    }

    private fun parseTotalSizeFromHeaders(contentRange: String?, contentLength: Long): Long {
        if (!contentRange.isNullOrBlank()) {
            val totalStr = contentRange.substringAfter('/', "").trim()
            totalStr.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        }
        return contentLength.takeIf { it > 0L } ?: 0L
    }

    private fun extractJsVar(html: String, name: String): String {
        val re = Regex("(?:^|[\\s,;])(?:var\\s+)?${Regex.escape(name)}\\s*=\\s*(['\"])([^'\"]*)\\1")
        return re.find(html)?.groupValues?.get(2)?.trim().orEmpty()
    }

    private fun extractMetaContent(html: String, attrName: String, attrValue: String): String {
        val p1 = Regex(
            "<meta\\b[^>]*\\b$attrName=[\"']${Regex.escape(attrValue)}[\"'][^>]*\\bcontent=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        )
        p1.find(html)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val p2 = Regex(
            "<meta\\b[^>]*\\bcontent=[\"']([^\"']+)[\"'][^>]*\\b$attrName=[\"']${Regex.escape(attrValue)}[\"']",
            RegexOption.IGNORE_CASE
        )
        return p2.find(html)?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun parseSizeToBytes(sizeLabel: String): Long {
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KMGT]?B)", RegexOption.IGNORE_CASE).find(sizeLabel) ?: return 0L
        val v = m.groupValues[1].toDoubleOrNull() ?: return 0L
        val mul = when (m.groupValues[2].uppercase()) {
            "GB" -> 1024.0 * 1024.0 * 1024.0
            "MB" -> 1024.0 * 1024.0
            "KB" -> 1024.0
            else -> 1.0
        }
        return (v * mul).toLong()
    }

    private fun parseHtmlMeta(pageUrl: String, shortcut: String, html: String): PgyerMeta {
        val ogTitle = extractMetaContent(html, "property", "og:title")
        val shareTitle = Regex("wxParam\\['shareTitle']\\s*=\\s*['\"]([^'\"]+)['\"]").find(html)?.groupValues?.get(1).orEmpty()
        val titleTag = Regex("<title>([^<]+)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim().orEmpty()
        val appName = ogTitle.ifBlank { shareTitle }
            .ifBlank { titleTag.replace(Regex("\\s*(?:Android|iOS|HarmonyOS)?\\s*版本.*$", RegexOption.IGNORE_CASE), "").trim() }
            .ifBlank { shortcut }

        val iconUrl = extractMetaContent(html, "property", "og:image")
            .ifBlank { Regex("wxParam\\['imgUrl']\\s*=\\s*['\"]([^'\"]+)['\"]").find(html)?.groupValues?.get(1).orEmpty() }

        val shareDescEnc = Regex("wxParam\\['shareDesc']\\s*=\\s*decodeURIComponent\\('([^']+)'").find(html)?.groupValues?.get(1).orEmpty()
        val shareDesc = if (shareDescEnc.isNotEmpty()) {
            runCatching { URLDecoder.decode(shareDescEnc.replace("+", "%20"), "UTF-8") }.getOrDefault("")
        } else ""

        var version = ""
        var build = ""
        var sizeLabel = ""

        if (shareDesc.isNotEmpty()) {
            Regex("版本[:：]\\s*([^\\s(（]+)(?:\\s*[（(]\\s*build\\s*([^)）]+)\\s*[)）])?", RegexOption.IGNORE_CASE)
                .find(shareDesc)?.let { m ->
                    version = m.groupValues[1].trim()
                    build = m.groupValues[2].trim()
                }
            Regex("大小[:：]\\s*([0-9]+(?:\\.[0-9]+)?\\s*[KMGT]?B)", RegexOption.IGNORE_CASE)
                .find(shareDesc)?.let { m ->
                    sizeLabel = m.groupValues[1].trim()
                }
        }
        if (version.isEmpty()) {
            Regex("版本[:：]\\s*([0-9A-Za-z._-]+)").find(html)?.let { version = it.groupValues[1].trim() }
        }
        if (build.isEmpty()) {
            Regex("build\\s*([0-9A-Za-z._-]+)", RegexOption.IGNORE_CASE).find(html)?.let { build = it.groupValues[1].trim() }
        }
        if (sizeLabel.isEmpty()) {
            Regex("大小[:：]\\s*([0-9]+(?:\\.[0-9]+)?\\s*[KMGT]?B)", RegexOption.IGNORE_CASE)
                .find(html)?.let { sizeLabel = it.groupValues[1].trim() }
        }

        val aType = extractJsVar(html, "aType").lowercase()
        val platform = when {
            aType == "android" -> "android"
            aType == "ios" -> "ios"
            aType == "harmony" -> "harmony"
            titleTag.contains("Android", ignoreCase = true) || html.contains("\"operatingSystem\": \"Android\"", true) -> "android"
            titleTag.contains("Harmony", ignoreCase = true) -> "harmony"
            titleTag.contains("iOS", ignoreCase = true) || html.contains("\"operatingSystem\": \"iOS\"", true) -> "ios"
            else -> "unknown"
        }

        val buildKey = extractJsVar(html, "aKey").ifBlank { extractJsVar(html, "aKeyForAdSense") }
        val needsPassword = html.contains("id=\"password\"") && html.contains("name=\"password\"")
        val sizeBytes = parseSizeToBytes(sizeLabel)

        return PgyerMeta(
            pageUrl = pageUrl,
            shortcut = shortcut,
            appName = appName,
            iconUrl = iconUrl,
            version = version,
            build = build,
            sizeLabel = sizeLabel,
            sizeBytes = sizeBytes,
            platform = platform,
            buildKey = buildKey,
            needsPassword = needsPassword,
        )
    }
}

/**
 * 蒲公英原生 APK 直装卡片：
 * - 自动拉取真实应用图标、应用名、版本号与体积，极简纯白克制风格（对齐 UrlApkCard）；
 * - 点击「安装」静默用已记密码 / 本机预设密码解锁并解析出真实 APK 地址，直通 ApkDownloadManager 下载安装；
 * - 遇到未命中预设密码的新链接时，原地平滑展开密码输入行；遇到 iOS / 鸿蒙等非安卓包自动展示「网页查看」兜底。
 */
@Composable
fun PgyerApkCard(
    api: Api,
    url: String,
    label: String = "",
    autoStart: Boolean = false,
    onOpenWebFallback: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val shortcut = remember(url) { extractPgyerShortcut(url).orEmpty() }

    var meta by remember(url) { mutableStateOf(PgyerResolver.peekPreview(url)) }
    var activeBuildKey by remember(url) { mutableStateOf(meta?.buildKey.orEmpty()) }
    var resolving by remember(url) { mutableStateOf(false) }
    var needPwd by remember(url) { mutableStateOf(false) }
    var pwdInput by remember(url) { mutableStateOf("") }
    var pwdError by remember(url) { mutableStateOf("") }
    var resolveError by remember(url) { mutableStateOf("") }
    var iconBmp by remember(meta?.iconUrl) {
        val u = meta?.iconUrl.orEmpty()
        mutableStateOf<ImageBitmap?>(if (u.isNotEmpty()) MediaCache.getMemory(u, full = false) else null)
    }

    // 加载公开页元信息（图标 / 版本 / 大小 / 构建 key）
    LaunchedEffect(url) {
        if (meta == null) {
            val fetched = PgyerResolver.fetchPreview(url)
            if (fetched != null) {
                meta = fetched
                if (activeBuildKey.isEmpty() && fetched.buildKey.isNotEmpty()) {
                    activeBuildKey = fetched.buildKey
                }
            }
        }
    }

    // 异步加载真实应用图标（复用 MediaCache 内存+磁盘缓存）
    LaunchedEffect(meta?.iconUrl) {
        val iUrl = meta?.iconUrl.orEmpty()
        if (iUrl.isNotEmpty() && iconBmp == null) {
            iconBmp = withContext(Dispatchers.IO) {
                runCatching {
                    MediaCache.loadBlocking(ctx, iUrl, full = false, maxSide = 256) { api.avatarBytes(iUrl) }
                }.getOrNull()
            }
        }
    }

    val installKey = remember(activeBuildKey, url) {
        if (activeBuildKey.isNotEmpty()) "pgyer_$activeBuildKey" else "pgyer_url_${urlStableHash(url)}"
    }
    val st = AppState.installs[installKey] ?: AppState.InstallStatus(sizeBytes = meta?.sizeBytes ?: 0L)
    val isNonAndroid = meta?.platform == "ios" || meta?.platform == "harmony"
    var showActions by remember(url) { mutableStateOf(false) }

    fun openInAppWeb() {
        if (onOpenWebFallback != null) onOpenWebFallback()
        else InAppLinkRouter.open(url, meta?.appName.orEmpty().ifBlank { label }, forceWeb = true)
    }

    fun triggerResolveAndInstall(manualPwd: String? = null) {
        if (resolving) return
        if (!Installer.canInstallOrEngine(ctx.applicationContext)) {
            resolveError = "需先开启允许安装应用权限"
            Installer.openInstallPermissionSettings(ctx)
            return
        }
        resolving = true
        resolveError = ""
        pwdError = ""
        scope.launch {
            val res = PgyerResolver.resolveDirectApk(ctx, url, manualPwd)
            resolving = false
            when (res) {
                is PgyerResolveResult.Ready -> {
                    meta = res.meta
                    activeBuildKey = res.buildKey
                    needPwd = false
                    pwdInput = ""
                    pwdError = ""
                    val key = "pgyer_${res.buildKey}"
                    AppState.updateInstall(key) {
                        it.copy(
                            label = res.meta.appName.ifBlank { it.label },
                            version = res.meta.versionDisplay.ifBlank { it.version },
                            sizeBytes = if (res.meta.sizeBytes > 0L) res.meta.sizeBytes else it.sizeBytes,
                        )
                    }
                    ApkDownloadManager.start(ctx, api, key, res.apkUrl, res.headers)
                }
                is PgyerResolveResult.NeedPassword -> {
                    meta = res.meta
                    if (res.meta.buildKey.isNotEmpty()) activeBuildKey = res.meta.buildKey
                    needPwd = true
                    pwdError = res.message
                }
                is PgyerResolveResult.UnsupportedPlatform -> {
                    meta = res.meta
                    resolveError = if (res.platform == "ios") "该链接为 iOS 安装包，仅支持网页查看" else "该链接为鸿蒙安装包，仅支持网页查看"
                }
                is PgyerResolveResult.Error -> {
                    if (res.meta != null) meta = res.meta
                    resolveError = res.message
                }
            }
        }
    }

    val pkgTick = AppState.packageChangeTick.intValue
    val resolved = remember(installKey, st, pkgTick, meta?.sizeBytes) {
        InstalledApkLedger.resolveCardState(ctx, installKey, st, meta?.sizeBytes ?: 0L)
    }
    val effectivePhase = if (resolved.isInstalled) AppState.InstallPhase.INSTALLED else st.phase

    LaunchedEffect(url, autoStart) {
        if (autoStart && !isNonAndroid && !resolved.isInstalled && st.phase == AppState.InstallPhase.IDLE) {
            triggerResolveAndInstall()
        }
    }

    val title = (if (resolved.isInstalled && resolved.appLabel.isNotBlank()) resolved.appLabel else null)
        ?: meta?.appName?.takeIf { it.isNotBlank() }
        ?: st.label.takeIf { it.isNotBlank() }
        ?: label.takeIf { it.isNotBlank() && !it.startsWith("http", true) }
        ?: shortcut.ifBlank { "安装包" }

    val metaLine = buildList {
        val ver = resolved.versionSummary.takeIf { it.isNotEmpty() }
            ?: meta?.versionDisplay?.ifEmpty { null }
            ?: st.version.takeIf { it.isNotEmpty() }?.let { if (it.startsWith("v", true)) it else "v$it" }
        if (!ver.isNullOrEmpty()) add(ver)
        val sz = meta?.sizeLabel?.takeIf { it.isNotBlank() }
            ?: Installer.formatSize(if (resolved.sizeBytes > 0L) resolved.sizeBytes else (meta?.sizeBytes ?: 0L))
        if (sz.isNotEmpty()) add(sz)
        when (meta?.platform) {
            "ios" -> add("仅支持 iOS")
            "harmony" -> add("仅支持鸿蒙")
            else -> if (st.notInstalledSkip && !resolved.isInstalled) add("仅已装应用支持自动更新")
            else if (ver.isNullOrEmpty() || sz.isEmpty()) add("蒲公英直装")
        }
    }.joinToString(" · ")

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
                    fallbackIcon = iconBmp,
                    isInstalled = resolved.isInstalled,
                    contentDescription = title,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val pillLabel = when {
                            isNonAndroid -> null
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
                    Text(
                        metaLine,
                        fontSize = 11.5.sp,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when {
                isNonAndroid -> OutlinedButton(
                    border = androidx.compose.foundation.BorderStroke(0.7.dp, Color(0xFFDCE1EE)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { openInAppWeb() },
                    modifier = Modifier.height(29.dp)
                ) { Text("网页", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Navy) }

                resolving -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    MiniIndigoSpinner(13.dp)
                    Text("解析中", fontSize = 12.sp, color = Brand.Muted)
                }

                effectivePhase == AppState.InstallPhase.DOWNLOADING -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        if (st.progress >= 0) "${(st.progress * 100).toInt()}%" else "…",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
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

                effectivePhase == AppState.InstallPhase.VERIFYING -> Text("校验中", fontSize = 12.sp, color = Brand.Muted)
                effectivePhase == AppState.InstallPhase.AWAITING_CONFIRM -> Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = {
                        if (!Installer.launchPendingConfirm(ctx, st.confirmIntent)) {
                            triggerResolveAndInstall()
                        }
                    },
                    modifier = Modifier.height(29.dp)
                ) { Text("去确认", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                effectivePhase == AppState.InstallPhase.INSTALLING -> MiniIndigoSpinner(15.dp)
                effectivePhase == AppState.InstallPhase.INSTALLED -> OutlinedButton(
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Brand.Navy),
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, Brand.Navy),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = {
                        val targetPkg = resolved.appPkg.ifEmpty { st.pkg }
                        if (targetPkg.isEmpty() || !Installer.launchApp(ctx, targetPkg)) AppState.showToast("已安装")
                    },
                    modifier = Modifier.height(29.dp)
                ) { Text(if (resolved.isSelfApp) "已生效" else "打开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Brand.Navy) }

                else -> Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.Navy, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                    shape = CircleShape,
                    onClick = { triggerResolveAndInstall() },
                    modifier = Modifier.height(29.dp)
                ) {
                    Text(
                        if (st.phase == AppState.InstallPhase.ERROR || resolveError.isNotEmpty()) "重试" else "安装",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 实时下载进度条（复用 ApkDownloadManager 大包状态）
        if (st.phase == AppState.InstallPhase.DOWNLOADING) {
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

        // 预设密码未命中时：原地平滑展开极简密码输入行（解锁成功本机自动记住）
        if (needPwd && !resolving && st.phase == AppState.InstallPhase.IDLE) {
            HorizontalDivider(color = Color(0xFFF1F2F6), thickness = 0.6.dp, modifier = Modifier.padding(top = 10.dp))
            Row(
                Modifier.fillMaxWidth().padding(top = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.Surface)
                        .border(0.7.dp, Brand.Border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (pwdInput.isEmpty()) {
                        Text("输入安装密码", fontSize = 12.5.sp, color = Brand.Subtle)
                    }
                    BasicTextField(
                        value = pwdInput,
                        onValueChange = { pwdInput = it; if (pwdError.isNotEmpty()) pwdError = "" },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = Brand.Ink),
                        cursorBrush = SolidColor(Brand.Ink),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = {
                            val v = pwdInput.trim()
                            if (v.isNotEmpty()) triggerResolveAndInstall(v)
                        }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Button(
                    enabled = pwdInput.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(10.dp),
                    onClick = { triggerResolveAndInstall(pwdInput.trim()) },
                    modifier = Modifier.height(34.dp)
                ) { Text("解锁", fontSize = 12.5.sp) }
            }
            if (pwdError.isNotEmpty()) {
                Text(pwdError, fontSize = 11.5.sp, color = Brand.Danger, modifier = Modifier.padding(top = 5.dp))
            }
        }

        val statusMsg = when {
            resolveError.isNotEmpty() -> resolveError
            st.message.isNotEmpty() && !resolved.isInstalled && st.phase != AppState.InstallPhase.INSTALLED -> st.message
            else -> ""
        }
        if (statusMsg.isNotEmpty()) {
            val isErr = resolveError.isNotEmpty() || st.phase == AppState.InstallPhase.ERROR
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    statusMsg,
                    fontSize = 11.5.sp,
                    color = if (isErr) Brand.Danger else Brand.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isErr) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "网页打开",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Navy,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { openInAppWeb() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }

    if (showActions) {
        val rememberedPwd = remember(url, showActions) { PgyerResolver.rememberedPassword(ctx, url) }
        ApkActionSheetDialog(
            api = api,
            title = title,
            metaLine = metaLine,
            cacheKeyHint = installKey,
            installCacheKeyHint = installKey,
            installPhase = effectivePhase,
            isNonAndroid = isNonAndroid,
            iconBitmap = resolved.appIcon ?: iconBmp,
            copyableUrl = url,
            rememberedPassword = rememberedPwd,
            onPrimaryInstallAction = {
                when (effectivePhase) {
                    AppState.InstallPhase.INSTALLED -> {
                        val targetPkg = resolved.appPkg.ifEmpty { st.pkg }
                        if (targetPkg.isEmpty() || !Installer.launchApp(ctx, targetPkg)) AppState.showToast("已安装")
                    }
                    AppState.InstallPhase.AWAITING_CONFIRM -> {
                        if (!Installer.launchPendingConfirm(ctx, st.confirmIntent)) {
                            triggerResolveAndInstall()
                        }
                    }
                    else -> triggerResolveAndInstall()
                }
            },
            onOpenWeb = { openInAppWeb() },
            resolveDownload = { manualPwd ->
                when (val res = PgyerResolver.resolveDirectApk(ctx, url, manualPwd)) {
                    is PgyerResolveResult.Ready -> {
                        meta = res.meta
                        activeBuildKey = res.buildKey
                        needPwd = false
                        pwdInput = ""
                        pwdError = ""
                        val key = "pgyer_${res.buildKey}"
                        AppState.updateInstall(key) {
                            it.copy(
                                label = res.meta.appName.ifBlank { it.label },
                                version = res.meta.versionDisplay.ifBlank { it.version },
                                sizeBytes = if (res.meta.sizeBytes > 0L) res.meta.sizeBytes else it.sizeBytes,
                            )
                        }
                        val baseName = res.meta.appName.ifBlank { shortcut.ifBlank { "app" } }
                        val verSuffix = res.meta.version.trim().trimStart('v', 'V')
                            .takeIf { it.isNotEmpty() }
                            ?.let { "_v$it" }
                            .orEmpty()
                        ApkDownloadSourceResult.Ready(
                            cacheKey = key,
                            url = res.apkUrl,
                            fileName = Installer.sanitizeApkFileName("$baseName$verSuffix", shortcut.ifBlank { "app" }),
                            headers = res.headers,
                            installCacheKey = key,
                        )
                    }
                    is PgyerResolveResult.NeedPassword -> {
                        meta = res.meta
                        if (res.meta.buildKey.isNotEmpty()) activeBuildKey = res.meta.buildKey
                        ApkDownloadSourceResult.NeedPassword(res.message)
                    }
                    is PgyerResolveResult.UnsupportedPlatform -> {
                        meta = res.meta
                        val msg = if (res.platform == "ios") "该链接为 iOS 安装包，不支持分享安卓 APK" else "该链接为鸿蒙安装包，不支持分享安卓 APK"
                        ApkDownloadSourceResult.Error(msg)
                    }
                    is PgyerResolveResult.Error -> {
                        if (res.meta != null) meta = res.meta
                        ApkDownloadSourceResult.Error(res.message)
                    }
                }
            },
            onDismiss = { showActions = false },
        )
    }
}
