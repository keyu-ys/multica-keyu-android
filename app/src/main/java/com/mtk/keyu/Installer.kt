package com.mtk.keyu

import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/**
 * APK 校验与安装器：
 * - 使用 PackageInstaller + setAppPackageName + USER_ACTION_NOT_REQUIRED（Android 12+ 同源更新可免确认）；
 * - 严格只做覆盖安装，绝不卸载；
 * - 已装同包名时强制比对签名，防止误装异签包。
 */
object Installer {
    const val ACTION_INSTALL_RESULT = "com.mtk.keyu.INSTALL_RESULT"
    const val EXTRA_ATT_ID = "att_id"
    const val EXTRA_PKG = "pkg"
    const val EXTRA_LABEL = "label"
    const val EXTRA_VERSION = "version"
    const val EXTRA_VERSION_CODE = "version_code"
    const val EXTRA_PREV_VERSION = "prev_version"
    const val EXTRA_SIZE_BYTES = "size_bytes"
    const val EXTRA_AUTO_UPDATED = "auto_updated"

    data class ApkInfo(val pkg: String, val version: String, val code: Long, val label: String, val sizeBytes: Long)

    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun canInstallOrEngine(ctx: Context): Boolean = canInstall(ctx) || LocalShellEngine.isReadyCached()

    fun isSelfInstalled(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName == ctx.packageName }
                .getOrDefault(false)
        } else {
            @Suppress("DEPRECATION")
            runCatching { ctx.packageManager.getInstallerPackageName(ctx.packageName) == ctx.packageName }
                .getOrDefault(false)
        }

    fun openInstallPermissionSettings(ctx: Context) {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    fun inspect(ctx: Context, apk: File): ApkInfo? {
        if (!apk.exists() || apk.length() < 1024) return null
        val pm = ctx.packageManager
        val pi = pm.getPackageArchiveInfo(apk.absolutePath, 0) ?: return null
        pi.applicationInfo?.apply {
            sourceDir = apk.absolutePath
            publicSourceDir = apk.absolutePath
        }
        val label = pi.applicationInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pi.packageName
        val code = pi.longVersionCode
        return ApkInfo(pi.packageName, pi.versionName ?: "", code, label, apk.length())
    }

    /** 已装同包名时，校验签名一致；返回 null 表示未安装该包名，true 一致，false 不一致。 */
    fun signatureMatchesInstalled(ctx: Context, apk: File, pkg: String): Boolean? {
        val pm = ctx.packageManager
        val installed = try {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (_: Exception) {
            return null
        }
        val incoming = pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        fun sigs(pi: PackageInfo): Set<String> =
            pi.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        val a = sigs(installed)
        val b = sigs(incoming)
        return a.isNotEmpty() && a == b
    }

    /** 自动安装安全门槛：仅限本机已安装且签名严格一致的覆盖更新包（不绑定特定 App）。 */
    fun isSafeForAutoInstall(ctx: Context, apk: File, info: ApkInfo): Boolean {
        return signatureMatchesInstalled(ctx, apk, info.pkg) == true
    }

    fun install(ctx: Context, apk: File, attId: String, info: ApkInfo) {
        val appCtx = ctx.applicationContext
        val prevVer = InstalledApkLedger.getInstalledVersionName(appCtx, info.pkg)
        val isSelfCard = info.pkg == appCtx.packageName && !attId.startsWith("ota_")
        val wasFg = AppState.appInForeground
        if (isSelfCard) {
            InstalledApkLedger.recordInstalled(
                ctx = appCtx,
                installKey = attId,
                pkg = info.pkg,
                label = info.label,
                versionName = info.version,
                versionCode = info.code,
                prevVersionName = prevVer,
                sizeBytes = info.sizeBytes,
                autoUpdated = false,
                pendingSelfCommit = true,
                syncCommit = true,
            )
            SelfUpdateReopenStore.recordBeforeSelfInstallSync(
                ctx = appCtx,
                wasForeground = wasFg,
                sessionId = AppState.foregroundSessionId.orEmpty(),
                issueId = AppState.foregroundIssueId.orEmpty(),
                autoUpdated = false,
                newVersion = info.version,
                prevVersion = prevVer,
            )
        }
        if (LocalShellEngine.ensureReadyBlocking(ctx)) {
            AppState.updateInstall(attId) {
                it.copy(
                    phase = AppState.InstallPhase.INSTALLING,
                    pkg = info.pkg,
                    label = info.label,
                    version = info.version,
                    versionCode = info.code,
                    prevVersion = prevVer,
                    sizeBytes = info.sizeBytes,
                    message = "静默安装中…"
                )
            }
            val reopenPkg = if (isSelfCard && wasFg) appCtx.packageName else ""
            val silentRes = kotlinx.coroutines.runBlocking {
                LocalShellEngine.installApk(appCtx, apk, reopenSelfPkg = reopenPkg)
            }
            if (silentRes.isSuccess) {
                deleteCachedApkAsync(appCtx, attId)
                if (!attId.startsWith("ota_")) {
                    InstalledApkLedger.recordInstalled(
                        ctx = appCtx,
                        installKey = attId,
                        pkg = info.pkg,
                        label = info.label,
                        versionName = info.version,
                        versionCode = info.code,
                        prevVersionName = prevVer,
                        sizeBytes = info.sizeBytes,
                        autoUpdated = false,
                    )
                } else {
                    AppState.updateInstall(attId) {
                        it.copy(
                            phase = AppState.InstallPhase.INSTALLED,
                            pkg = info.pkg,
                            label = info.label,
                            confirmIntent = null,
                            message = ""
                        )
                    }
                    AppState.bumpPackageChange()
                }
                if (info.pkg != ctx.packageName) {
                    if (AppState.appInForeground) {
                        AppState.showToast("${info.label} 已安装完成")
                    } else if (info.pkg.isNotEmpty()) {
                        Notify.ensure(ctx)
                        Notify.installDone(ctx, info.label, info.pkg)
                        if (AppState.bubbleRunning.value) {
                            val notice = AppState.CompletionNotice(
                                sessionId = "",
                                agentName = info.label,
                                summary = "新版本已静默安装完成，可直接打开验收",
                                hasApk = true,
                                installedPkg = info.pkg
                            )
                            AppState.completionNotice.value = notice
                            AppState.notifyBubble()
                            FloatPanelOverlay.showCompletion(appCtx, notice)
                        }
                    }
                }
                return
            } else {
                val errMsg = silentRes.exceptionOrNull()?.message.orEmpty()
                android.util.Log.w("MFLOAT", "LocalShellEngine silent install failed, falling back: $errMsg")
                if (
                    !LocalShellEngine.warnedSecuritySettingThisProcess &&
                    (errMsg.contains("USER_RESTRICTED", ignoreCase = true) ||
                        errMsg.contains("SecurityException", ignoreCase = true) ||
                        errMsg.contains("permission", ignoreCase = true) ||
                        errMsg.contains("not allowed", ignoreCase = true) ||
                        errMsg.contains("MIUI", ignoreCase = true))
                ) {
                    LocalShellEngine.warnedSecuritySettingThisProcess = true
                    AppState.showToast("需开启「USB 调试（安全设置）」才能静默装包，已改用系统安装", MicroToastIcon.INFO)
                }
            }
        }
        if (!canInstall(ctx)) {
            if (isSelfCard) {
                InstalledApkLedger.clearPending(appCtx, attId)
                SelfUpdateReopenStore.clearSync(appCtx)
            }
            error("请先开启「安装应用」权限或恢复本地免确认服务")
        }
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(info.pkg)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        AppState.updateInstall(attId) {
            it.copy(
                phase = AppState.InstallPhase.INSTALLING,
                pkg = info.pkg,
                label = info.label,
                version = info.version,
                versionCode = info.code,
                prevVersion = prevVer,
                sizeBytes = info.sizeBytes,
                message = "正在提交系统安装…"
            )
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { input ->
                        val buf = ByteArray(1 shl 18) // 256 KB 缓冲，避免几百兆 APK 写入过慢
                        var n: Int
                        while (input.read(buf).also { n = it } >= 0) {
                            out.write(buf, 0, n)
                        }
                    }
                    session.fsync(out)
                }
                val intent = Intent(ctx, InstallReceiver::class.java)
                    .setAction(ACTION_INSTALL_RESULT)
                    .putExtra(EXTRA_ATT_ID, attId)
                    .putExtra(EXTRA_PKG, info.pkg)
                    .putExtra(EXTRA_LABEL, info.label)
                    .putExtra(EXTRA_VERSION, info.version)
                    .putExtra(EXTRA_VERSION_CODE, info.code)
                    .putExtra(EXTRA_PREV_VERSION, prevVer)
                    .putExtra(EXTRA_SIZE_BYTES, info.sizeBytes)
                    .putExtra(EXTRA_AUTO_UPDATED, false)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                val pi = PendingIntent.getBroadcast(ctx, sessionId, intent, flags)
                session.commit(pi.intentSender)
            }
        } catch (e: Throwable) {
            if (isSelfCard) {
                InstalledApkLedger.clearPending(appCtx, attId)
                SelfUpdateReopenStore.clearSync(appCtx)
            }
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    /** 安装成功后在后台线程异步删除缓存 APK（系统已将包写入 /data/app，避免几百兆大包占空间且绝不阻塞主线程）。 */
    fun deleteCachedApkAsync(ctx: Context, attId: String) {
        if (attId.isBlank()) return
        val appCtx = ctx.applicationContext
        DownloadCacheCleaner.runOffMain {
            if (attId.startsWith("ota_")) {
                val ver = attId.removePrefix("ota_")
                File(appCtx.cacheDir, "ota/keyu_$ver.apk").delete()
            } else {
                File(appCtx.cacheDir, "apks/$attId.apk").delete()
            }
        }
    }

    /** 前台拉起挂起的系统安装确认弹窗；若系统会话已过期或未保存 Intent 返回 false，由调用方即时重提交安装。 */
    fun launchPendingConfirm(ctx: Context, confirmIntent: Intent?): Boolean {
        if (confirmIntent == null) return false
        return runCatching {
            val i = Intent(confirmIntent)
            if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            true
        }.getOrDefault(false)
    }

    fun launchApp(ctx: Context, pkg: String): Boolean {
        if (pkg == ctx.packageName && AppState.appInForeground) {
            AppState.showToast("当前已在最新版本中")
            return true
        }
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
    }

    fun inferMime(fileName: String, rawMime: String? = null): String {
        val clean = rawMime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (clean.isNotEmpty() && clean != "application/octet-stream" && clean != "*/*") return clean
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "md", "markdown" -> "text/markdown"
            "html", "htm" -> "text/html"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "txt", "log", "yaml", "yml", "xml", "kt", "java", "py", "js", "ts", "sh" -> "text/plain"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "zip" -> "application/zip"
            "gz", "tgz" -> "application/gzip"
            "7z" -> "application/x-7z-compressed"
            "rar" -> "application/vnd.rar"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }
    }

    fun openFile(ctx: Context, file: File, mime: String?): Boolean {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val resolvedMime = inferMime(file.name, mime)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, resolvedMime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val direct = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
        if (direct) return true
        val chooser = Intent.createChooser(intent, "选择打开方式")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return runCatching { ctx.startActivity(chooser); true }.getOrDefault(false)
    }

    /** 保存文件到系统 Download/Multica 目录（Android 10+ 走 MediaStore 无需额外存储权限）。 */
    fun saveFileToDownloads(ctx: Context, file: File, displayName: String, mime: String? = null): String {
        val safeName = displayName.substringAfterLast('/').substringBefore('?')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { file.name }
        val resolvedMime = inferMime(safeName, mime)
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, if (resolvedMime == "*/*") "application/octet-stream" else resolvedMime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Multica")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("无法写入下载目录")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out, 1 shl 17) }
            } ?: error("下载目录写入流打开失败")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return safeName
    }

    /** 清洗 APK 分享/保存文件名并补齐 `.apk` 后缀，避免路径分隔符或空白字符异常。 */
    fun sanitizeApkFileName(rawName: String, fallbackBase: String = "app"): String {
        val base = rawName.substringAfterLast('/').substringBefore('#').substringBefore('?')
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .ifBlank {
                fallbackBase.trim()
                    .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                    .trim('_')
                    .ifBlank { "app" }
            }
        return if (base.endsWith(".apk", ignoreCase = true)) base else "$base.apk"
    }

    /**
     * 通过 FileProvider 唤起系统分享面板发送安装包（适配微信/飞书等）：
     * - 使用 `application/octet-stream` 避免部分系统分享面板过滤微信；
     * - 若文件已位于 `cacheDir/files/` 下且同名，则直接共享免二次拷贝大包。
     */
    fun shareApk(ctx: Context, file: File, displayName: String): Boolean {
        val safeName = sanitizeApkFileName(displayName)
        val filesRoot = File(ctx.cacheDir, "files").canonicalPath
        val target = if (file.canonicalPath.startsWith(filesRoot) && file.name == safeName) {
            file
        } else {
            val dir = File(ctx.cacheDir, "files/apk_share/direct").apply { mkdirs() }
            val dst = File(dir, safeName)
            if (dst.canonicalPath != file.canonicalPath) {
                file.inputStream().use { input ->
                    dst.outputStream().use { out -> input.copyTo(out, 1 shl 17) }
                }
            }
            dst
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", target)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, safeName)
            clipData = ClipData.newRawUri(safeName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "分享安装包").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching { ctx.startActivity(chooser); true }.getOrDefault(false)
    }

    /** 通过 FileProvider 唤起系统分享面板（保留原文件名）。 */
    fun shareFile(ctx: Context, file: File, displayName: String, mime: String? = null): Boolean {
        val safeName = displayName.substringAfterLast('/').substringBefore('?')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { file.name }
        val shareDir = File(ctx.cacheDir, "files/share").apply { mkdirs() }
        val target = File(shareDir, safeName)
        if (target.absolutePath != file.absolutePath) {
            file.copyTo(target, overwrite = true)
        }
        val resolvedMime = inferMime(safeName, mime)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", target)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = resolvedMime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(safeName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "分享文件").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching { ctx.startActivity(chooser); true }.getOrDefault(false)
    }

    fun formatSize(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
