package com.mtk.keyu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ============================================================
// APK 原生操作抽屉与独立分享缓存池
// ============================================================

sealed class ApkDownloadSourceResult {
    data class Ready(
        val cacheKey: String,
        val url: String,
        val fileName: String,
        val headers: Map<String, String> = emptyMap(),
        val installCacheKey: String = cacheKey,
    ) : ApkDownloadSourceResult()

    data class NeedPassword(val message: String = "") : ApkDownloadSourceResult()
    data class Error(val message: String) : ApkDownloadSourceResult()
}

private enum class ApkSheetBusyAction {
    SHARE,
    SAVE,
}

private fun sanitizeCacheKeyDir(key: String): String =
    key.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "apk" }

/** 独立清理 `files/apk_share/`：最多保留最近 2 个额外安装包且总容量不超 300 MB，防大包囤积。 */
private fun pruneApkShareCache(root: File, keepDir: File) {
    val dirs = root.listFiles()
        ?.filter { it.isDirectory && it.name != keepDir.name }
        ?.sortedBy { it.lastModified() }
        ?: return
    val sizeOf: (File) -> Long = { dir ->
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
    var count = dirs.size
    var totalBytes = dirs.sumOf(sizeOf)
    val maxBytes = 300L * 1024L * 1024L
    for (dir in dirs) {
        if (count <= 2 && totalBytes <= maxBytes) break
        totalBytes -= sizeOf(dir)
        count--
        runCatching { dir.deleteRecursively() }
    }
}

/** 判断本地分享缓存池或安装缓存目录中是否已有可用 APK，供抽屉展示「已缓存」。 */
fun hasCachedShareApk(ctx: Context, cacheKey: String, installCacheKey: String = cacheKey): Boolean {
    val safeKey = sanitizeCacheKeyDir(cacheKey)
    val shareSubDir = File(ctx.cacheDir, "files/apk_share/$safeKey")
    val hasInShare = shareSubDir.listFiles()?.any {
        it.isFile && it.name.endsWith(".apk", ignoreCase = true) && it.length() >= 1024L
    } == true
    if (hasInShare) return true
    if (installCacheKey.isNotBlank()) {
        val installFile = File(ctx.cacheDir, "apks/$installCacheKey.apk")
        if (installFile.isFile && installFile.length() >= 1024L) return true
    }
    return false
}

/** 准备可直接用于系统分享/另存的本地 APK（命中同源缓存零重复下载，未命中则流式落盘）。 */
private fun prepareShareableApkBlocking(
    ctx: Context,
    api: Api,
    src: ApkDownloadSourceResult.Ready,
    onCall: (okhttp3.Call) -> Unit,
    onProgress: (Float) -> Unit,
): File {
    val appCtx = ctx.applicationContext
    val safeKey = sanitizeCacheKeyDir(src.cacheKey)
    val safeName = Installer.sanitizeApkFileName(src.fileName)
    val shareRoot = File(appCtx.cacheDir, "files/apk_share").apply { mkdirs() }
    val subDir = File(shareRoot, safeKey).apply { mkdirs() }
    val outFile = File(subDir, safeName)

    if (outFile.exists() && outFile.length() >= 1024L) {
        runCatching { subDir.setLastModified(System.currentTimeMillis()) }
        runCatching { outFile.setLastModified(System.currentTimeMillis()) }
        onProgress(1f)
        return outFile
    }

    val existingInstallApk = File(appCtx.cacheDir, "apks/${src.installCacheKey}.apk")
    if (existingInstallApk.exists() && existingInstallApk.length() >= 1024L) {
        pruneApkShareCache(shareRoot, subDir)
        val part = File(subDir, "$safeName.part")
        try {
            existingInstallApk.inputStream().use { input ->
                part.outputStream().use { out -> input.copyTo(out, 1 shl 17) }
            }
            if (outFile.exists()) outFile.delete()
            if (!part.renameTo(outFile)) {
                part.copyTo(outFile, overwrite = true)
                part.delete()
            }
        } catch (e: Throwable) {
            runCatching { part.delete() }
            throw e
        }
        runCatching { subDir.setLastModified(System.currentTimeMillis()) }
        runCatching { outFile.setLastModified(System.currentTimeMillis()) }
        onProgress(1f)
        return outFile
    }

    pruneApkShareCache(shareRoot, subDir)
    api.downloadUrl(
        rawUrl = src.url,
        dest = outFile,
        extraHeaders = src.headers,
        onCall = onCall,
        onProgress = onProgress,
    )
    if (!outFile.exists() || outFile.length() < 1024L) {
        runCatching { outFile.delete() }
        error("安装包下载失败")
    }
    runCatching { subDir.setLastModified(System.currentTimeMillis()) }
    runCatching { outFile.setLastModified(System.currentTimeMillis()) }
    return outFile
}

/**
 * APK 卡片原生底部操作抽屉（对齐 FileActionSheetDialog 极简实色风格）：
 * - 支持安装/打开、系统分享安装包（适配微信好友等）、保存到手机下载、复制直链/蒲公英链接与已记录密码；
 * - 分享/保存使用独立 `files/apk_share/` 缓存，不触发安装后自动删包逻辑，重复分享秒开系统面板。
 */
@Composable
fun ApkActionSheetDialog(
    api: Api,
    title: String,
    metaLine: String,
    cacheKeyHint: String,
    installCacheKeyHint: String = cacheKeyHint,
    installPhase: AppState.InstallPhase,
    isNonAndroid: Boolean = false,
    iconBitmap: ImageBitmap? = null,
    copyableUrl: String? = null,
    rememberedPassword: String = "",
    onPrimaryInstallAction: () -> Unit,
    onOpenWeb: (() -> Unit)? = null,
    resolveDownload: suspend (manualPassword: String?) -> ApkDownloadSourceResult,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var busyAction by remember { mutableStateOf<ApkSheetBusyAction?>(null) }
    var busyLabel by remember { mutableStateOf("") }
    var busyProgress by remember { mutableFloatStateOf(-1f) }
    var needPwdForAction by remember { mutableStateOf<ApkSheetBusyAction?>(null) }
    var pwdInput by remember { mutableStateOf("") }
    var pwdError by remember { mutableStateOf("") }
    var cachedReady by remember(cacheKeyHint, installCacheKeyHint) {
        mutableStateOf(hasCachedShareApk(ctx, cacheKeyHint, installCacheKeyHint))
    }
    var currentPwd by remember(copyableUrl, rememberedPassword) {
        mutableStateOf(rememberedPassword.trim())
    }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var activeCall by remember { mutableStateOf<okhttp3.Call?>(null) }

    fun cancelActiveTask(showToast: Boolean) {
        activeCall?.cancel()
        activeCall = null
        activeJob?.cancel()
        activeJob = null
        busyAction = null
        busyLabel = ""
        busyProgress = -1f
        if (showToast) {
            AppState.showToast("已取消", MicroToastIcon.INFO)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeCall?.cancel()
            activeJob?.cancel()
        }
    }

    fun startPrepare(action: ApkSheetBusyAction, manualPwd: String? = null) {
        if (busyAction != null) return
        busyAction = action
        busyLabel = "解析安装包…"
        busyProgress = -1f
        needPwdForAction = null
        pwdError = ""

        val job = scope.launch {
            try {
                when (val src = resolveDownload(manualPwd)) {
                    is ApkDownloadSourceResult.NeedPassword -> {
                        busyAction = null
                        busyLabel = ""
                        busyProgress = -1f
                        needPwdForAction = action
                        pwdError = src.message
                    }
                    is ApkDownloadSourceResult.Error -> {
                        busyAction = null
                        busyLabel = ""
                        busyProgress = -1f
                        AppState.showToast(src.message, MicroToastIcon.INFO, danger = true)
                    }
                    is ApkDownloadSourceResult.Ready -> {
                        if (!copyableUrl.isNullOrBlank() && isPgyerAppUrl(copyableUrl)) {
                            val latestPwd = PgyerResolver.rememberedPassword(ctx, copyableUrl)
                            if (latestPwd.isNotEmpty()) currentPwd = latestPwd
                        }
                        busyLabel = if (action == ApkSheetBusyAction.SHARE) "正在准备安装包…" else "正在下载安装包…"
                        val prepared = withContext(Dispatchers.IO) {
                            val apkFile = prepareShareableApkBlocking(
                                ctx = ctx,
                                api = api,
                                src = src,
                                onCall = { call -> activeCall = call },
                                onProgress = { p -> busyProgress = p },
                            )
                            if (action == ApkSheetBusyAction.SAVE) {
                                Installer.saveFileToDownloads(
                                    ctx = ctx,
                                    file = apkFile,
                                    displayName = src.fileName,
                                    mime = "application/vnd.android.package-archive",
                                )
                            }
                            apkFile
                        }
                        cachedReady = true
                        busyAction = null
                        busyLabel = ""
                        busyProgress = -1f
                        activeCall = null
                        if (action == ApkSheetBusyAction.SHARE) {
                            onDismiss()
                            if (!Installer.shareApk(ctx, prepared, src.fileName)) {
                                AppState.showToast("无法打开系统分享", MicroToastIcon.INFO, danger = true)
                            }
                        } else {
                            AppState.showToast("已保存到下载目录")
                            onDismiss()
                        }
                    }
                }
            } catch (_: CancellationException) {
                // 用户主动关闭或取消
            } catch (e: Throwable) {
                activeCall = null
                busyAction = null
                busyLabel = ""
                busyProgress = -1f
                if (e !is java.io.InterruptedIOException || e.message != "已取消下载") {
                    AppState.showToast(e.message ?: "处理失败", MicroToastIcon.INFO, danger = true)
                }
            } finally {
                activeCall = null
                activeJob = null
            }
        }
        activeJob = job
    }

    Dialog(
        onDismissRequest = {
            cancelActiveTask(showToast = false)
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        Box(
            Modifier
                .fillMaxSize()
                .background(Brand.Scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    cancelActiveTask(showToast = false)
                    onDismiss()
                },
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
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brand.LavenderSoft)
                            .border(0.5.dp, Brand.Hairline, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (iconBitmap != null) {
                            Image(
                                bitmap = iconBitmap,
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            AppIcons.PackageBox(Brand.Navy, 18.dp)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (metaLine.isNotBlank()) {
                            Text(
                                metaLine,
                                style = BrandType.CaptionNum,
                                color = Brand.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Brand.Surface)
                            .clickable {
                                cancelActiveTask(showToast = false)
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(16.dp))
                    }
                }

                Spacer(Modifier.height(2.dp))

                if (!isNonAndroid) {
                    val primaryBusy = installPhase == AppState.InstallPhase.DOWNLOADING ||
                        installPhase == AppState.InstallPhase.VERIFYING ||
                        installPhase == AppState.InstallPhase.INSTALLING
                    val primaryLabel = when (installPhase) {
                        AppState.InstallPhase.INSTALLED -> "打开应用"
                        AppState.InstallPhase.AWAITING_CONFIRM -> "去确认安装"
                        AppState.InstallPhase.DOWNLOADING,
                        AppState.InstallPhase.VERIFYING,
                        AppState.InstallPhase.INSTALLING -> "正在安装…"
                        AppState.InstallPhase.IDLE,
                        AppState.InstallPhase.ERROR -> "安装到本机"
                    }
                    ActionRow(
                        label = primaryLabel,
                        onClick = {
                            if (primaryBusy) return@ActionRow
                            cancelActiveTask(showToast = false)
                            onDismiss()
                            onPrimaryInstallAction()
                        },
                        icon = { tint ->
                            if (installPhase == AppState.InstallPhase.INSTALLED) {
                                AppIcons.Expand(tint, ROW_ICON)
                            } else {
                                AppIcons.PackageBox(if (primaryBusy) Brand.Muted else tint, ROW_ICON)
                            }
                        }
                    )

                    ApkBusyActionRow(
                        label = if (busyAction == ApkSheetBusyAction.SHARE) busyLabel else "分享安装包",
                        trailingHint = if (busyAction == null && cachedReady) "已缓存" else "",
                        isBusy = busyAction == ApkSheetBusyAction.SHARE,
                        enabled = busyAction == null || busyAction == ApkSheetBusyAction.SHARE,
                        progress = busyProgress,
                        onClick = { startPrepare(ApkSheetBusyAction.SHARE) },
                        onCancel = { cancelActiveTask(showToast = true) },
                        icon = { tint -> AppIcons.ShareOut(tint, ROW_ICON) }
                    )

                    ApkBusyActionRow(
                        label = if (busyAction == ApkSheetBusyAction.SAVE) busyLabel else "保存到手机下载",
                        trailingHint = "",
                        isBusy = busyAction == ApkSheetBusyAction.SAVE,
                        enabled = busyAction == null || busyAction == ApkSheetBusyAction.SAVE,
                        progress = busyProgress,
                        onClick = { startPrepare(ApkSheetBusyAction.SAVE) },
                        onCancel = { cancelActiveTask(showToast = true) },
                        icon = { tint -> AppIcons.Download(tint, ROW_ICON) }
                    )
                }

                if (!copyableUrl.isNullOrBlank()) {
                    val hasPwd = currentPwd.isNotEmpty()
                    ActionRow(
                        label = if (hasPwd) "复制链接与密码" else "复制下载链接",
                        onClick = {
                            val clipText = if (hasPwd) "$copyableUrl\n安装密码：$currentPwd" else copyableUrl
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("apk_link", clipText))
                            AppState.showToast(if (hasPwd) "已复制链接与安装密码" else "已复制下载链接")
                            onDismiss()
                        },
                        icon = { tint -> AppIcons.LinkChain(tint, ROW_ICON) }
                    )
                }

                if (isNonAndroid && onOpenWeb != null) {
                    ActionRow(
                        label = "网页打开",
                        onClick = {
                            onDismiss()
                            onOpenWeb()
                        },
                        icon = { tint -> AppIcons.Expand(tint, ROW_ICON) }
                    )
                }

                // 蒲公英带密码链接在抽屉内点击分享/保存且未命中本机记住密码时，原地展开解锁行
                val pendingPwdAction = needPwdForAction
                if (pendingPwdAction != null && busyAction == null) {
                    HorizontalDivider(color = Color(0xFFF1F2F6), thickness = 0.6.dp, modifier = Modifier.padding(top = 2.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(36.dp)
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
                                    if (v.isNotEmpty()) startPrepare(pendingPwdAction, v)
                                }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            enabled = pwdInput.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(10.dp),
                            onClick = { startPrepare(pendingPwdAction, pwdInput.trim()) },
                            modifier = Modifier.height(36.dp)
                        ) { Text("解锁", fontSize = 12.5.sp) }
                    }
                    if (pwdError.isNotEmpty()) {
                        Text(pwdError, fontSize = 11.5.sp, color = Brand.Danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkBusyActionRow(
    label: String,
    trailingHint: String,
    isBusy: Boolean,
    enabled: Boolean,
    progress: Float,
    onClick: () -> Unit,
    onCancel: () -> Unit,
    icon: @Composable (tint: Color) -> Unit,
) {
    val tint = if (enabled) Brand.Ink else Brand.Muted
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF6F7FA))
            .clickable(enabled = enabled && !isBusy, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ROW_ICON), contentAlignment = Alignment.Center) { icon(tint) }
            Spacer(Modifier.width(ROW_GAP))
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            when {
                isBusy -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            if (progress >= 0f) "${(progress * 100).toInt()}%" else "…",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Navy,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "取消",
                            tint = Brand.Subtle,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onCancel)
                                .padding(1.dp)
                        )
                    }
                }
                trailingHint.isNotEmpty() -> {
                    Text(trailingHint, fontSize = 12.sp, color = Brand.Muted)
                }
            }
        }
        if (isBusy) {
            if (progress >= 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(2.5.dp).clip(RoundedCornerShape(2.dp)),
                    color = Brand.Navy,
                    trackColor = Color(0xFFE4E7F0)
                )
            }
        }
    }
}
