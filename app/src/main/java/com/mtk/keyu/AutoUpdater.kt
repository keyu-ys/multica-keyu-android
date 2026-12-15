package com.mtk.keyu

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class OtaManifest(
    val pkg: String,
    val versionCode: Long,
    val versionName: String,
    val downloadUrl: String = "",
    val attachmentId: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val notes: String = "",
) {
    val hasDownload: Boolean get() = downloadUrl.isNotEmpty() || attachmentId.isNotEmpty()
}

/**
 * 弱设计全局更新引擎（仿 Codex 桌面端体验）：
 * - 只读构建时配置的下载站固定地址（multica.otaSiteUrl），不依赖任何任务或服务端配置；未配置则不检查；
 * - 后台检查永远静默不打扰：发现新版仅点亮侧边栏右下角下载图标；用户轻点下载图标后再下载、校验 SHA-256 + 包名 + 签名并拉起覆盖安装。
 */
object AutoUpdater {
    private val mutex = Mutex()
    @Volatile private var lastQuietCheckMs = 0L

    fun currentVersionCode(ctx: Context): Long = runCatching {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(1L)

    fun currentVersionName(ctx: Context): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty().ifEmpty { "0.1.2" }
    }.getOrDefault("0.1.2")

    private const val STALE_MS = 24L * 60 * 60 * 1000
    const val PREF_OTA_AUTO_INSTALL = "ota_auto_install"
    @Volatile private var stagedSilentInfo: Pair<OtaManifest, Pair<Installer.ApkInfo, File>>? = null

    fun canSilentSelfInstall(ctx: Context): Boolean =
        LocalShellEngine.isReadyCached() ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Installer.canInstall(ctx) && Installer.isSelfInstalled(ctx))

    private fun canSilentSelfInstallLive(ctx: Context): Boolean =
        LocalShellEngine.ensureReadyBlocking(ctx) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Installer.canInstall(ctx) && Installer.isSelfInstalled(ctx))

    /** 记录检查结果：成功则清除提示；距上次成功超过 24 小时仍失败则点亮淡提示。 */
    private fun noteCheckResult(prefs: SharedPreferences, ok: Boolean) {
        val now = System.currentTimeMillis()
        if (ok) {
            prefs.edit().putLong("ota_last_ok_ms", now).apply()
            android.os.Handler(android.os.Looper.getMainLooper()).post { AppState.otaCheckStale.value = false }
            return
        }
        var lastOk = prefs.getLong("ota_last_ok_ms", 0L)
        if (lastOk == 0L) { lastOk = now; prefs.edit().putLong("ota_last_ok_ms", now).apply() }
        val stale = now - lastOk > STALE_MS
        android.os.Handler(android.os.Looper.getMainLooper()).post { AppState.otaCheckStale.value = stale }
    }

    /** 静默检查更新（默认节流 45 秒；手动检查立即执行）。只更新状态点亮图标，不主动弹系统安装打断用户。 */
    suspend fun check(
        ctx: Context,
        api: Api,
        prefs: SharedPreferences,
        manual: Boolean = false,
    ): String {
        val now = System.currentTimeMillis()
        if (!manual && (now - lastQuietCheckMs) < 45_000L) {
            val cur = AppState.otaState.value
            return if (cur.manifest != null && cur.phase == AppState.OtaPhase.AVAILABLE) {
                "发现新版本 ${verLabel(cur.manifest.versionName)}"
            } else "已是最新版本 ${verLabel(currentVersionName(ctx))}"
        }
        if (!api.otaConfigured) return "未配置更新地址"
        if (!mutex.tryLock()) return "正在检查更新…"
        try {
            lastQuietCheckMs = now
            if (manual) {
                AppState.updateOta { it.copy(phase = AppState.OtaPhase.CHECKING, message = "正在检查更新…") }
            }
            val manifest = withContext(Dispatchers.IO) {
                runCatching { api.fetchOtaManifest() }
            }.getOrElse { e ->
                noteCheckResult(prefs, ok = false)
                val msg = "暂时无法获取版本信息，请稍后再试"
                if (manual) AppState.updateOta { it.copy(phase = AppState.OtaPhase.ERROR, message = msg) }
                return msg
            }
            noteCheckResult(prefs, ok = manifest != null)

            val curVc = currentVersionCode(ctx)
            val curVn = currentVersionName(ctx)
            if (manifest == null) {
                // 没读到下载页的版本信息时如实提示，不冒充「已是最新」
                val msg = "暂时无法获取版本信息，请稍后再试"
                if (manual) AppState.updateOta { it.copy(phase = AppState.OtaPhase.ERROR, message = msg) }
                return msg
            }
            if (manifest.pkg != ctx.packageName || !manifest.hasDownload || manifest.versionCode <= curVc) {
                stagedSilentInfo = null
                AppState.updateOta {
                    AppState.OtaStatus(
                        phase = if (manual) AppState.OtaPhase.UP_TO_DATE else AppState.OtaPhase.IDLE,
                        message = if (manual) "已是最新版本 v$curVn" else ""
                    )
                }
                return "已是最新版本 v$curVn"
            }

            val canSilent = !manual && prefs.getBoolean(PREF_OTA_AUTO_INSTALL, true) && withContext(Dispatchers.IO) {
                canSilentSelfInstallLive(ctx)
            }
            if (canSilent) {
                val silentPrepared = prepareApkFile(ctx, api, manifest, emitProgress = false)
                if (silentPrepared.isSuccess) {
                    val (info, apkFile) = silentPrepared.getOrThrow()
                    if (!AppState.appInForeground) {
                        stagedSilentInfo = null
                        withContext(Dispatchers.IO) {
                            Installer.install(ctx.applicationContext, apkFile, "ota_${manifest.versionCode}", info)
                        }
                    } else {
                        stagedSilentInfo = manifest to (info to apkFile)
                        AppState.updateOta {
                            it.copy(
                                phase = AppState.OtaPhase.READY_SILENT,
                                manifest = manifest,
                                message = "新版本已就绪，离开应用后自动安装",
                                dismissed = false
                            )
                        }
                    }
                    return "发现新版本 ${verLabel(manifest.versionName)}（已静默准备）"
                }
            }

            AppState.updateOta {
                it.copy(
                    phase = AppState.OtaPhase.AVAILABLE,
                    manifest = manifest,
                    message = manifest.notes.ifEmpty { "发现新版本 ${verLabel(manifest.versionName)}" },
                    dismissed = false
                )
            }
            return "发现新版本 ${verLabel(manifest.versionName)}"
        } finally {
            mutex.unlock()
        }
    }

    /** 退回后台且不存在配置重建时，安装已静默就绪的新版本，确保下次启动直接生效。 */
    fun applyStagedSilentUpdateIfReady(ctx: Context) {
        val staged = stagedSilentInfo ?: return
        if (AppState.appInForeground) return
        val appCtx = ctx.applicationContext
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(PREF_OTA_AUTO_INSTALL, true)) return
        DownloadCacheCleaner.runOffMain {
            if (AppState.appInForeground || !canSilentSelfInstallLive(appCtx)) return@runOffMain
            val currentStaged = stagedSilentInfo ?: return@runOffMain
            stagedSilentInfo = null
            val (manifest, pair) = currentStaged
            val (info, apkFile) = pair
            if (!apkFile.exists() || apkFile.length() < 1024) return@runOffMain
            if (currentVersionCode(appCtx) >= manifest.versionCode) return@runOffMain
            runCatching {
                Installer.install(appCtx, apkFile, "ota_${manifest.versionCode}", info)
            }
        }
    }

    private suspend fun prepareApkFile(
        ctx: Context,
        api: Api,
        manifest: OtaManifest,
        emitProgress: Boolean,
    ): Result<Pair<Installer.ApkInfo, File>> = withContext(Dispatchers.IO) {
        runCatching {
            val apkFile = File(ctx.cacheDir, "ota/keyu_${manifest.versionCode}.apk")
            DownloadCacheCleaner.clearOtherOtasBlocking(ctx, keepPath = apkFile.absolutePath)
            val needDownload = !apkFile.exists() || apkFile.length() < 1024 ||
                (manifest.sha256.isNotEmpty() && !sha256(apkFile).equals(manifest.sha256, ignoreCase = true))
            if (needDownload) {
                val targetUrl = manifest.downloadUrl.ifEmpty {
                    "${api.server}/api/attachments/${manifest.attachmentId}/download"
                }
                api.downloadUrl(targetUrl, apkFile) { p ->
                    if (emitProgress) AppState.updateOta { it.copy(progress = p) }
                }
            }
            if (emitProgress) {
                AppState.updateOta { it.copy(phase = AppState.OtaPhase.VERIFYING, message = "正在校验安装包…") }
            }
            if (manifest.sha256.isNotEmpty()) {
                val actual = sha256(apkFile)
                if (!actual.equals(manifest.sha256, ignoreCase = true)) {
                    apkFile.delete()
                    error("安装包校验失败，请重试")
                }
            }
            val info = Installer.inspect(ctx, apkFile) ?: error("无效的安装包")
            if (info.pkg != ctx.packageName) error("包名不匹配，已拦截")
            if (Installer.signatureMatchesInstalled(ctx, apkFile, info.pkg) != true) {
                error("签名校验未通过，已拦截")
            }
            info to apkFile
        }
    }

    /** 用户点击亮起的下载图标后执行：流式下载 + SHA-256 校验 + 包名/同签名校验 + 拉起覆盖安装。 */
    suspend fun downloadAndInstall(ctx: Context, api: Api, manifest: OtaManifest) {
        if (!mutex.tryLock()) return
        try {
            if (!Installer.canInstallOrEngine(ctx)) {
                AppState.updateOta {
                    it.copy(
                        phase = AppState.OtaPhase.AVAILABLE,
                        manifest = manifest,
                        message = "请先开启「安装应用」权限"
                    )
                }
                withContext(Dispatchers.Main) {
                    Installer.openInstallPermissionSettings(ctx)
                }
                return
            }

            AppState.updateOta {
                it.copy(
                    phase = AppState.OtaPhase.DOWNLOADING,
                    manifest = manifest,
                    progress = 0f,
                    message = "正在下载 ${verLabel(manifest.versionName)}…"
                )
            }

            val res = prepareApkFile(ctx, api, manifest, emitProgress = true)

            res.onSuccess { (info, f) ->
                stagedSilentInfo = null
                AppState.updateOta {
                    it.copy(phase = AppState.OtaPhase.INSTALLING, manifest = manifest, message = "正在安装 ${verLabel(manifest.versionName)}…")
                }
                withContext(Dispatchers.IO) {
                    Installer.install(ctx, f, "ota_${manifest.versionCode}", info)
                }
            }.onFailure { e ->
                AppState.updateOta {
                    it.copy(phase = AppState.OtaPhase.ERROR, manifest = manifest, message = e.message ?: "更新失败")
                }
            }
        } finally {
            mutex.unlock()
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(1 shl 16)
            var n: Int
            while (ins.read(buf).also { n = it } >= 0) {
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/** 版本展示：老的语义化版本（0.1.2）前面加 v；日期版本（2026.11.27 Post1）原样展示。 */
fun verLabel(name: String): String =
    if (Regex("^\\d{1,2}\\.\\d+\\.\\d+$").matches(name)) "v$name" else name
