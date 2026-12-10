package com.mtk.keyu

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.delay

/** 渲染过的高度缓存（内存 + SharedPreferences 持久化）：列表回滚与冷启动直接占好位置，不跳动。 */
private val webHeightCache = java.util.concurrent.ConcurrentHashMap<Int, Int>()
@Volatile private var webHeightHydrated = false
private const val WEB_HEIGHT_PREFS = "web_heights"
private const val WEB_HEIGHT_MAX_ENTRIES = 200

private fun hydrateWebHeightCache(ctx: Context) {
    if (webHeightHydrated) return
    synchronized(webHeightCache) {
        if (webHeightHydrated) return
        val prefs = ctx.applicationContext.getSharedPreferences(WEB_HEIGHT_PREFS, Context.MODE_PRIVATE)
        prefs.all.forEach { (k, v) ->
            val key = k.toIntOrNull()
            val h = (v as? Number)?.toInt()
            if (key != null && h != null && h > 0) webHeightCache[key] = h
        }
        webHeightHydrated = true
    }
}

private fun saveWebHeight(ctx: Context, key: Int, height: Int) {
    webHeightCache[key] = height
    val prefs = ctx.applicationContext.getSharedPreferences(WEB_HEIGHT_PREFS, Context.MODE_PRIVATE)
    val ed = prefs.edit().putInt(key.toString(), height)
    if (prefs.all.size > WEB_HEIGHT_MAX_ENTRIES) {
        val drop = prefs.all.keys.filter { it != key.toString() }.take(prefs.all.size - WEB_HEIGHT_MAX_ENTRIES + 20)
        drop.forEach { ed.remove(it) }
    }
    ed.apply()
}

private fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private const val HEIGHT_FIX_STYLE = """<style id="__mc_hfix">html,body{height:auto!important;min-height:0!important;}</style>"""
private const val HEIGHT_END_MARKER = """<div id="__mc_end" style="height:0;clear:both;margin:0;padding:0;overflow:hidden"></div>"""

private const val HEIGHT_BRIDGE = """<script>(function(){var last=0,tm=0;function measure(){try{var b=document.body;if(!b)return 0;var e=document.getElementById('__mc_end');var cs=getComputedStyle(b);var pb=parseFloat(cs.paddingBottom)||0;var endH=e?(e.getBoundingClientRect().bottom-b.getBoundingClientRect().top+pb):0;var offH=b.offsetHeight||0;var scrH=b.scrollHeight||0;var h=Math.max(offH,endH);if(Math.abs(scrH-window.innerHeight)>4){h=Math.max(h,scrH);}return Math.ceil(h);}catch(err){return 0;}}function emit(){try{var h=measure();if(h>0&&Math.abs(h-last)>=2){last=h;MulticaBridge.h(h);}}catch(err){}}function sched(){clearTimeout(tm);tm=setTimeout(function(){if(window.requestAnimationFrame){requestAnimationFrame(emit);}else{emit();}},60);}window.addEventListener('load',sched);if(window.ResizeObserver&&document.body){try{new ResizeObserver(sched).observe(document.body);}catch(err){}}setTimeout(emit,80);setTimeout(sched,350);setTimeout(sched,1200);})();</script>"""

private const val BASE_STYLE = """<style>html,body{margin:0;padding:0;background:#fff;color:#0c0d10;font-family:-apple-system,system-ui,'PingFang SC',sans-serif;font-size:14px;line-height:1.55;word-wrap:break-word}body{padding:10px 12px}img,video,svg,canvas{max-width:100%;height:auto}table{border-collapse:collapse;max-width:100%}td,th{border:1px solid #e8eaef;padding:4px 8px}pre{white-space:pre-wrap}</style>"""

/** 把智能体给的 HTML 片段 / 整页包成可在手机上正确缩放、能回报稳定内容高度的文档。 */
internal fun wrapHtmlDocument(html: String): String {
    val viewport = "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=5\">"
    val isFull = Regex("<html[\\s>]|<!doctype", RegexOption.IGNORE_CASE).containsMatchIn(html)
    if (!isFull) {
        return "<!doctype html><html><head><meta charset=\"utf-8\">$viewport$BASE_STYLE$HEIGHT_FIX_STYLE</head><body>$html$HEIGHT_END_MARKER$HEIGHT_BRIDGE</body></html>"
    }
    var doc = html
    val headInsert = if (!Regex("name=[\"']viewport", RegexOption.IGNORE_CASE).containsMatchIn(doc)) {
        "$viewport$HEIGHT_FIX_STYLE"
    } else {
        HEIGHT_FIX_STYLE
    }
    doc = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(doc)?.let { m ->
        doc.substring(0, m.range.last + 1) + headInsert + doc.substring(m.range.last + 1)
    } ?: (headInsert + doc)
    val bodyEnd = doc.lastIndexOf("</body>", ignoreCase = true)
    val tail = HEIGHT_END_MARKER + HEIGHT_BRIDGE
    return if (bodyEnd >= 0) doc.substring(0, bodyEnd) + tail + doc.substring(bodyEnd) else doc + tail
}

/** Mermaid：先走国内 npmmirror，失败再试 jsdelivr / unpkg；语法错误直接显示原因。 */
internal fun mermaidDocument(src: String): String = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=6">
<style>html,body{margin:0;background:#fff;font-family:system-ui,sans-serif}#c{padding:12px;display:flex;justify-content:center}#c svg{max-width:100%;height:auto}#e{color:#d63b30;font-size:13px;padding:12px;white-space:pre-wrap}#l{color:#7b818e;font-size:13px;padding:16px;text-align:center}</style></head>
<body><div id="l">正在绘制流程图…</div><div id="c"></div><div id="e"></div><pre id="s" style="display:none">${escapeHtml(src)}</pre>
<script>
var urls=["https://registry.npmmirror.com/mermaid/11.4.1/files/dist/mermaid.min.js","https://cdn.jsdelivr.net/npm/mermaid@11.4.1/dist/mermaid.min.js","https://unpkg.com/mermaid@11.4.1/dist/mermaid.min.js"];
function load(i){if(i>=urls.length){done('流程图引擎加载失败，请检查网络后重试');return}var s=document.createElement('script');s.src=urls[i];s.onload=draw;s.onerror=function(){load(i+1)};document.head.appendChild(s)}
function done(err){document.getElementById('l').style.display='none';if(err)document.getElementById('e').textContent=err;setTimeout(function(){try{MulticaBridge.h(Math.ceil(document.body.scrollHeight))}catch(e){}},30)}
function draw(){try{mermaid.initialize({startOnLoad:false,theme:'neutral',securityLevel:'strict',fontFamily:'system-ui,sans-serif'});mermaid.render('mm'+Date.now(),document.getElementById('s').textContent).then(function(r){document.getElementById('c').innerHTML=r.svg;done()}).catch(function(e){done('流程图语法有误：'+(e&&e.message?e.message:e))})}catch(e){done('流程图语法有误：'+e.message)}}
load(0);
</script></body></html>"""

private class HeightBridge(private val onHeight: (Int) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface
    fun h(px: Int) { main.post { onHeight(px) } }
}

/** 沙箱 WebView：无本地文件/内容访问、不允许页面内跳转（用户点链接时交给系统浏览器）。 */
@SuppressLint("SetJavaScriptEnabled")
private fun sandboxWebView(ctx: Context, zoomable: Boolean, onHeight: ((Int) -> Unit)?): WebView = WebView(ctx).apply {
    layoutParams = android.view.ViewGroup.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        android.view.ViewGroup.LayoutParams.MATCH_PARENT
    )
    setBackgroundColor(AColor.WHITE)
    isVerticalScrollBarEnabled = zoomable
    isHorizontalScrollBarEnabled = false
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportZoom(zoomable)
        builtInZoomControls = zoomable
        displayZoomControls = false
        mediaPlaybackRequiresUserGesture = true
    }
    if (onHeight != null) addJavascriptInterface(HeightBridge(onHeight), "MulticaBridge")
    else addJavascriptInterface(HeightBridge {}, "MulticaBridge")
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url ?: return true
            val scheme = u.scheme?.lowercase().orEmpty()
            if ((scheme == "http" || scheme == "https" || scheme == "mailto") &&
                !u.host.equals("preview.multica.local", ignoreCase = true)
            ) {
                InAppLinkRouter.open(u.toString())
            }
            return true
        }
    }
}

private const val BASE_URL = "https://preview.multica.local/"

/**
 * 富代码块卡片（与网页端一致的两种：```html 网页预览、```mermaid 流程图）。
 * 极简原生顶栏：标题 · 源码切换图标 · 全屏图标，去掉网页式小文字按钮。
 */
@Composable
fun RichFenceCard(kind: String, body: String, title: String?) {
    val ctx = LocalContext.current
    val view = LocalView.current
    remember(ctx) { hydrateWebHeightCache(ctx); true }
    val isMermaid = kind == "mermaid"
    val doc = remember(body, kind) { if (isMermaid) mermaidDocument(body) else wrapHtmlDocument(body) }
    val key = remember(doc) { doc.hashCode() }
    var showSource by remember(key) { mutableStateOf(false) }
    var heightDp by remember(key) { mutableIntStateOf(webHeightCache[key] ?: 0) }
    var full by remember(key) { mutableStateOf(false) }
    var copied by remember(key) { mutableStateOf(false) }
    val webAlpha by animateFloatAsState(
        targetValue = if (heightDp > 0) 1f else 0f,
        animationSpec = tween(120),
        label = "richWebAlpha"
    )
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    val shape = RoundedCornerShape(14.dp)
    val cardTitle = title?.takeIf { it.isNotBlank() } ?: if (isMermaid) "流程图" else "交互预览"

    Column(Modifier.fillMaxWidth().clip(shape).border(0.7.dp, Color(0xFFEAECEF), shape).background(Color.White)) {
        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                cardTitle,
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Brand.InkSoft,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            val restIconTint = Color(0xFF8E96A8)
            if (showSource) {
                val copyTint = if (copied) Brand.Navy else restIconTint
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (copied) Brand.LavenderSoft else Color.Transparent)
                        .clickable {
                            view.tickHaptic()
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(kind, body))
                            copied = true
                            AppState.showToast("已复制")
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (copied) AppIcons.Check(copyTint, 14.dp) else AppIcons.CopyDoc(copyTint, 14.5.dp)
                }
                Spacer(Modifier.width(2.dp))
            }
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (showSource) Brand.LavenderSoft else Color.Transparent)
                    .clickable {
                        view.tickHaptic()
                        showSource = !showSource
                    },
                contentAlignment = Alignment.Center
            ) {
                AppIcons.CodeBrackets(if (showSource) Brand.Navy else restIconTint, 14.5.dp)
            }
            Spacer(Modifier.width(2.dp))
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        view.tickHaptic()
                        full = true
                    },
                contentAlignment = Alignment.Center
            ) {
                AppIcons.Expand(restIconTint, 14.5.dp)
            }
        }
        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
        if (showSource) {
            val srcHScroll = rememberScrollState()
            Text(
                body, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, color = Brand.InkSoft,
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                    .claimHorizontalGestures(enabled = srcHScroll.maxValue > 0)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(srcHScroll).padding(12.dp)
            )
        } else {
            val h = if (heightDp > 0) heightDp.coerceIn(48, 520) else 140
            Box(Modifier.fillMaxWidth().height(h.dp).claimHorizontalGestures(enabled = true)) {
                AndroidView(
                    factory = { c ->
                        val touchSlop = android.view.ViewConfiguration.get(c).scaledTouchSlop
                        var sx = 0f
                        var sy = 0f
                        sandboxWebView(c, zoomable = false) { px ->
                            val next = px.coerceIn(48, 2400)
                            if (next > 0 && (heightDp == 0 || kotlin.math.abs(next - heightDp) >= 4)) {
                                heightDp = next
                                saveWebHeight(ctx, key, next)
                            }
                        }.also { wv ->
                            wv.setOnTouchListener { v, ev ->
                                when (ev.actionMasked) {
                                    android.view.MotionEvent.ACTION_DOWN -> {
                                        sx = ev.x; sy = ev.y
                                    }
                                    android.view.MotionEvent.ACTION_MOVE -> {
                                        val dx = kotlin.math.abs(ev.x - sx)
                                        val dy = kotlin.math.abs(ev.y - sy)
                                        if (dx > touchSlop && dx > dy * 1.15f) {
                                            v.parent?.requestDisallowInterceptTouchEvent(true)
                                        }
                                    }
                                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                                        v.parent?.requestDisallowInterceptTouchEvent(false)
                                    }
                                }
                                false
                            }
                            wv.loadDataWithBaseURL(BASE_URL, doc, "text/html", "utf-8", null)
                        }
                    },
                    onRelease = { it.destroy() },
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = webAlpha }
                )
                if (heightDp == 0) CircularProgressIndicator(Modifier.align(Alignment.Center).size(18.dp), strokeWidth = 2.dp, color = Brand.Lavender)
                if (heightDp > 520) {
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp)
                            .shadow(3.5.dp, RoundedCornerShape(99.dp), clip = false, ambientColor = Color(0x121B2550), spotColor = Color(0x181B2550))
                            .liquidGlassOverlay(RoundedCornerShape(99.dp), 16.dp, LiquidGlassTone.LIGHT)
                            .clip(RoundedCornerShape(99.dp))
                            .clickable {
                                view.tickHaptic()
                                full = true
                            }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        AppIcons.Expand(Brand.Navy, 12.dp)
                        Text("展开全屏", fontSize = 11.sp, color = Brand.Navy, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
    if (full) {
        Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            LightDialogSystemBars()
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().background(Color.White)) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { full = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
                        }
                        Text(cardTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            view.tickHaptic()
                            showSource = !showSource
                        }) {
                            AppIcons.CodeBrackets(if (showSource) Brand.Navy else Brand.InkSoft, 18.dp)
                        }
                        val copyTint = if (copied) Brand.Navy else Brand.InkSoft
                        IconButton(onClick = {
                            view.tickHaptic()
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(kind, body))
                            copied = true
                            AppState.showToast("已复制")
                        }) {
                            if (copied) AppIcons.Check(copyTint, 16.dp) else AppIcons.CopyDoc(copyTint, 18.dp)
                        }
                    }
                    HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                    if (showSource) {
                        Text(
                            body, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 19.sp, color = Brand.InkSoft,
                            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(14.dp)
                        )
                    } else {
                        AndroidView(
                            factory = { c -> sandboxWebView(c, zoomable = true, onHeight = null).also { it.loadDataWithBaseURL(BASE_URL, doc, "text/html", "utf-8", null) } },
                            onRelease = { it.destroy() },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
                MicroToastHost()
            }
        }
    }
}
