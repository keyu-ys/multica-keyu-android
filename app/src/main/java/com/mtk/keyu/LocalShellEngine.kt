package com.mtk.keyu

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import kotlin.random.Random

/**
 * 原生内置极速安装与日志引擎（零外部 App、零无障碍）：
 * - 通过本机无线调试配对并拉起只绑定 `127.0.0.1` 的白名单守护进程 `LocalShellDaemon`；
 * - 配对完成后即使关闭无线调试或切换到移动网络仍可持续工作，重启后支持免配对一键恢复；
 * - 任何情况下连接失效时自动无感回落到系统原生 `PackageInstaller`。
 */
object LocalShellEngine {
    private const val PREF_FILE = "local_shell_engine"
    private const val KEY_PAIRED = "local_engine_paired"
    private const val KEY_PORT = "local_engine_port"
    private const val KEY_TOKEN = "local_engine_token"

    enum class Status { UNSUPPORTED, NOT_PAIRED, PAIRED_STOPPED, READY }
    enum class PairingPhase { IDLE, SEARCHING, PORT_FOUND, PAIRING, STARTING, READY, ERROR }

    data class PrereqState(
        val wifiConnected: Boolean,
        val devOptionsEnabled: Boolean,
        val wirelessDebugEnabled: Boolean,
    )

    fun readPrereqState(ctx: Context): PrereqState {
        val wifi = runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)
        val dev = runCatching {
            Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
        }.getOrDefault(false)
        val wireless = runCatching {
            Settings.Global.getInt(ctx.contentResolver, "adb_wifi_enabled", 0) != 0
        }.getOrDefault(false)
        return PrereqState(wifiConnected = wifi, devOptionsEnabled = dev, wirelessDebugEnabled = wireless)
    }

    val statusVersion = mutableIntStateOf(0)
    val pairingPhase = mutableStateOf(PairingPhase.IDLE)
    val pairingPort = mutableIntStateOf(0)
    val pairingHint = mutableStateOf("")
    val autoReconnectWatching = mutableStateOf(false)

    @Volatile private var readyCached = false
    @Volatile var lastExternalPkg: String = ""
    @Volatile var rebootHintShownThisProcess: Boolean = false
    @Volatile var warnedSecuritySettingThisProcess: Boolean = false
    private val reconnectMutex = Mutex()

    private fun enginePrefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun isReadyCached(): Boolean = isSupported() && readyCached

    fun isPaired(ctx: Context): Boolean = isSupported() && enginePrefs(ctx).getBoolean(KEY_PAIRED, false)

    fun status(ctx: Context): Status = when {
        !isSupported() -> Status.UNSUPPORTED
        readyCached -> Status.READY
        isPaired(ctx) -> Status.PAIRED_STOPPED
        else -> Status.NOT_PAIRED
    }

    @Volatile private var daemonProtocolVer = 0

    fun refreshStatusAsync(ctx: Context) {
        if (!isSupported()) return
        val appCtx = ctx.applicationContext
        DownloadCacheCleaner.runOffMain {
            val (alive, _) = pingBlocking(appCtx, timeoutMs = 800)
            if (alive && daemonProtocolVer in 1 until LocalShellDaemon.PROTOCOL_VERSION) {
                val pre = readPrereqState(appCtx)
                if (pre.wifiConnected && pre.wirelessDebugEnabled) {
                    kotlinx.coroutines.runBlocking {
                        runCatching { reconnectAndStartDaemon(appCtx) }
                    }
                }
            }
        }
    }

    /** 在 IO/后台线程同步确认本机引擎是否存活，防止冷启或 OTA 后缓存未刷新导致错失静默装包。 */
    fun ensureReadyBlocking(ctx: Context, timeoutMs: Int = 350): Boolean {
        if (!isSupported()) return false
        if (readyCached) return true
        if (!isPaired(ctx)) return false
        return pingBlocking(ctx.applicationContext, timeoutMs).first
    }

    suspend fun checkAlive(ctx: Context): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        if (!isSupported()) return@withContext false to -1L
        pingBlocking(ctx.applicationContext, timeoutMs = 1_200)
    }

    private fun pingBlocking(appCtx: Context, timeoutMs: Int): Pair<Boolean, Long> {
        val prefs = enginePrefs(appCtx)
        val port = prefs.getInt(KEY_PORT, 0)
        val token = prefs.getString(KEY_TOKEN, "").orEmpty()
        if (port !in 1024..65535 || token.isEmpty()) {
            setReady(false)
            return false to -1L
        }
        val t0 = System.currentTimeMillis()
        val ok = runCatching {
            Socket().use { s ->
                s.soTimeout = timeoutMs
                s.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                val out = s.getOutputStream()
                out.write("$token\nPING\n".toByteArray(Charsets.UTF_8))
                out.flush()
                val reply = LocalShellDaemon.readAsciiLine(s.getInputStream(), 64).orEmpty()
                if (reply.startsWith("PONG ")) {
                    daemonProtocolVer = reply.removePrefix("PONG ").trim().toIntOrNull() ?: 1
                    true
                } else if (reply == "PONG") {
                    daemonProtocolVer = 1
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(false)
        setReady(ok)
        val cost = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        return ok to if (ok) cost else -1L
    }

    private fun setReady(ready: Boolean) {
        if (readyCached != ready) {
            readyCached = ready
            statusVersion.intValue++
        }
    }

    fun openDeveloperOptionsOrAbout(ctx: Context, preferAdjacent: Boolean = false): Boolean {
        val devEnabled = runCatching {
            Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
        }.getOrDefault(false)
        val adjFlag = if (preferAdjacent) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0
        if (devEnabled) {
            val wirelessIntent = Intent()
                .setClassName("com.android.settings", "com.android.settings.SubSettings")
                .putExtra(":android:show_fragment", "com.android.settings.development.WirelessDebuggingFragment")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or adjFlag)
            if (runCatching { ctx.startActivity(wirelessIntent); true }.getOrDefault(false)) {
                return true
            }
            val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or adjFlag)
            if (runCatching { ctx.startActivity(devIntent); true }.getOrDefault(false)) {
                return true
            }
        }
        val aboutIntent = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!runCatching { ctx.startActivity(aboutIntent); true }.getOrDefault(false)) {
            val sysIntent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(sysIntent) }
        }
        return false
    }

    fun openWifiSettings(ctx: Context) {
        val wifi = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!runCatching { ctx.startActivity(wifi); true }.getOrDefault(false)) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    fun appLabelForPackage(ctx: Context, pkg: String): String {
        if (pkg.isBlank()) return ""
        return runCatching {
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            ctx.packageManager.getApplicationLabel(ai).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg.substringAfterLast('.')
    }

    suspend fun discoverPortOnce(ctx: Context, serviceType: String, timeoutMs: Long = 8_000L): Int? {
        if (!isSupported()) return null
        val found = CompletableDeferred<Int>()
        val mdns = LocalAdbMdns(ctx.applicationContext, serviceType) { port ->
            if (port > 0 && !found.isCompleted) found.complete(port)
        }
        mdns.start()
        return try {
            withTimeoutOrNull(timeoutMs) { found.await() }
        } finally {
            mdns.stop()
        }
    }

    /** 使用 6 位配对码完成本机 TLS 配对，并紧接着尝试免密连上调试端口启动守护进程。 */
    suspend fun pairAndStart(ctx: Context, port: Int, code: String): Result<Unit> {
        if (!isSupported()) return Result.failure(UnsupportedOperationException("需要 Android 11 及以上系统"))
        val cleanCode = code.trim()
        if (port !in 1024..65535) return Result.failure(IllegalArgumentException("配对端口无效"))
        if (!cleanCode.matches(Regex("^\\d{6}$"))) {
            return Result.failure(IllegalArgumentException("请输入系统显示的 6 位数字配对码"))
        }
        val appCtx = ctx.applicationContext
        val prefs = enginePrefs(appCtx)
        return withContext(Dispatchers.IO) {
            runCatching {
                pairingPhase.value = PairingPhase.PAIRING
                pairingHint.value = "正在完成本机安全配对…"
                val adbKey = LocalAdbKey(prefs)
                LocalAdbPairingClient("127.0.0.1", port, cleanCode, adbKey).use { client ->
                    client.start()
                }
                prefs.edit().putBoolean(KEY_PAIRED, true).apply()
                statusVersion.intValue++
                pairingPhase.value = PairingPhase.STARTING
                pairingHint.value = "配对成功，正在启动本地引擎…"
                val startRes = reconnectAndStartDaemon(appCtx, manualConnectPort = null)
                if (startRes.isFailure) {
                    val reason = startRes.exceptionOrNull()?.message.orEmpty()
                    pairingPhase.value = PairingPhase.ERROR
                    pairingHint.value = "配对已完成，请确认「无线调试」仍保持开启后点「一键恢复」（$reason）"
                    throw IllegalStateException(pairingHint.value)
                }
                pairingPhase.value = PairingPhase.READY
                pairingHint.value = "内置引擎已就绪"
            }.onFailure { e ->
                android.util.Log.w("MFLOAT", "pairAndStart failed port=$port: ${e.message}")
                if (pairingPhase.value != PairingPhase.ERROR) {
                    pairingPhase.value = PairingPhase.ERROR
                    pairingHint.value = e.message ?: "配对失败"
                }
            }
        }
    }

    /** 扫描（或指定）本机 `_adb-tls-connect._tcp` 端口，用已保存密钥启动 `LocalShellDaemon`。 */
    suspend fun reconnectAndStartDaemon(ctx: Context, manualConnectPort: Int? = null): Result<Unit> {
        if (!isSupported()) return Result.failure(UnsupportedOperationException("需要 Android 11 及以上系统"))
        val appCtx = ctx.applicationContext
        val prefs = enginePrefs(appCtx)
        return withContext(Dispatchers.IO) {
            reconnectMutex.withLock {
                runCatching {
                if (pingBlocking(appCtx, timeoutMs = 600).first) {
                    prefs.edit().putBoolean(KEY_PAIRED, true).apply()
                    pairingPhase.value = PairingPhase.READY
                    return@runCatching
                }
                val connectPort = manualConnectPort?.takeIf { it in 1024..65535 }
                    ?: discoverPortOnce(appCtx, LocalAdbMdns.TLS_CONNECT, timeoutMs = 8_000L)
                    ?: error("未发现无线调试服务端口，请确保连接 Wi-Fi 且已开启「无线调试」")
                android.util.Log.i("MFLOAT", "reconnectAndStartDaemon connectPort=$connectPort")

                val oldPort = prefs.getInt(KEY_PORT, 0)
                val oldTok = prefs.getString(KEY_TOKEN, "").orEmpty()
                if (oldPort in 1024..65535 && oldTok.isNotEmpty()) {
                    runCatching {
                        Socket().use { s ->
                            s.soTimeout = 500
                            s.connect(InetSocketAddress("127.0.0.1", oldPort), 500)
                            s.getOutputStream().write("$oldTok\nSHUTDOWN\n".toByteArray(Charsets.UTF_8))
                        }
                    }
                }

                val daemonPort = Random.nextInt(42_000, 59_000)
                val token = ByteArray(32).also { SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02x".format(it) }
                prefs.edit()
                    .putBoolean(KEY_PAIRED, true)
                    .putInt(KEY_PORT, daemonPort)
                    .putString(KEY_TOKEN, token)
                    .apply()

                val tokFile = "/data/local/tmp/.mk_tok_$daemonPort"
                val daemonApk = "/data/local/tmp/.mk_daemon.apk"
                val pkg = appCtx.packageName
                val launchCmd = "printf '%s\\n' '$token' > $tokFile && chmod 600 $tokFile && " +
                    "APK=\$(pm path $pkg | head -n 1 | cut -d: -f2) && " +
                    "cp \"\$APK\" ${daemonApk}.tmp && chmod 600 ${daemonApk}.tmp && mv -f ${daemonApk}.tmp $daemonApk && " +
                    "setsid sh -c 'CLASSPATH=\"$daemonApk\" app_process / com.mtk.keyu.LocalShellDaemon $daemonPort $tokFile " +
                    "</dev/null >/dev/null 2>&1 &' >/dev/null 2>&1 </dev/null; echo LAUNCHED"

                val adbKey = LocalAdbKey(prefs)
                val out = LocalAdbClient("127.0.0.1", connectPort, adbKey).use { adb ->
                    adb.connect()
                    adb.shellCommand(launchCmd)
                }
                if (!out.contains("LAUNCHED")) {
                    error("启动守护进程失败: ${out.take(120)}")
                }

                repeat(12) {
                    delay(280L)
                    if (pingBlocking(appCtx, timeoutMs = 600).first) {
                        pairingPhase.value = PairingPhase.READY
                        pairingHint.value = "内置引擎已就绪"
                        return@runCatching
                    }
                }
                error("本地守护进程未在预期时间内响应，请重试")
                }
            }
        }
    }

    suspend fun stopDaemon(ctx: Context) {
        if (!isSupported()) return
        val appCtx = ctx.applicationContext
        val prefs = enginePrefs(appCtx)
        withContext(Dispatchers.IO) {
            val port = prefs.getInt(KEY_PORT, 0)
            val token = prefs.getString(KEY_TOKEN, "").orEmpty()
            if (port in 1024..65535 && token.isNotEmpty()) {
                runCatching {
                    Socket().use { s ->
                        s.soTimeout = 1_000
                        s.connect(InetSocketAddress("127.0.0.1", port), 1_000)
                        s.getOutputStream().write("$token\nSHUTDOWN\n".toByteArray(Charsets.UTF_8))
                    }
                }
            }
            setReady(false)
        }
    }

    fun resetPairingState(ctx: Context) {
        val prefs = enginePrefs(ctx)
        prefs.edit().remove(KEY_PAIRED).remove(KEY_PORT).remove(KEY_TOKEN).apply()
        readyCached = false
        pairingPhase.value = PairingPhase.IDLE
        pairingPort.intValue = 0
        pairingHint.value = ""
        statusVersion.intValue++
    }

    suspend fun installApk(ctx: Context, apk: File, reopenSelfPkg: String = ""): Result<Unit> {
        if (!isReadyCached()) return Result.failure(IllegalStateException("内置引擎未就绪"))
        if (!apk.exists() || apk.length() < 1024L) return Result.failure(IllegalArgumentException("安装包无效"))
        val prefs = enginePrefs(ctx)
        val port = prefs.getInt(KEY_PORT, 0)
        val token = prefs.getString(KEY_TOKEN, "").orEmpty()
        if (port !in 1024..65535 || token.isEmpty()) {
            setReady(false)
            return Result.failure(IllegalStateException("引擎会话无效"))
        }
        val safeReopen = reopenSelfPkg.trim().takeIf { it.matches(Regex("^[A-Za-z0-9._]+$")) }.orEmpty()
        val installLine = if (safeReopen.isNotEmpty()) {
            "INSTALL ${apk.length()} $safeReopen"
        } else {
            "INSTALL ${apk.length()}"
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { s ->
                    s.soTimeout = 190_000
                    s.connect(InetSocketAddress("127.0.0.1", port), 3_000)
                    val out = s.getOutputStream()
                    val hdr = "$token\n$installLine\n".toByteArray(Charsets.UTF_8)
                    out.write(hdr)
                    apk.inputStream().use { input ->
                        val buf = ByteArray(1 shl 18) // 256 KB
                        var n: Int
                        while (input.read(buf).also { n = it } >= 0) {
                            out.write(buf, 0, n)
                        }
                    }
                    out.flush()
                    val reply = LocalShellDaemon.readAsciiLine(s.getInputStream(), 512).orEmpty()
                    if (reply != "OK") error(reply.removePrefix("ERR:").ifEmpty { "安装失败" })
                }
            }.onFailure { e ->
                if (e is java.net.ConnectException || e is java.net.SocketTimeoutException) {
                    setReady(false)
                }
            }
        }
    }

    suspend fun detectTopExternalPackage(ctx: Context): String {
        if (!isReadyCached()) return ""
        val prefs = enginePrefs(ctx)
        val port = prefs.getInt(KEY_PORT, 0)
        val token = prefs.getString(KEY_TOKEN, "").orEmpty()
        if (port !in 1024..65535 || token.isEmpty()) return ""
        val pkg = withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { s ->
                    s.soTimeout = 8_000
                    s.connect(InetSocketAddress("127.0.0.1", port), 2_000)
                    val out = s.getOutputStream()
                    out.write("$token\nTOP_PKG ${ctx.packageName}\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                    val line = LocalShellDaemon.readAsciiLine(s.getInputStream(), 512).orEmpty()
                    if (line.startsWith("OK ")) line.removePrefix("OK ").trim() else ""
                }
            }.getOrDefault("")
        }
        if (pkg.isNotEmpty()) lastExternalPkg = pkg
        return pkg
    }

    suspend fun dumpCrashLogs(ctx: Context, targetPkg: String, maxLines: Int = 120): String {
        if (!isReadyCached() || targetPkg.isBlank()) return ""
        val prefs = enginePrefs(ctx)
        val port = prefs.getInt(KEY_PORT, 0)
        val token = prefs.getString(KEY_TOKEN, "").orEmpty()
        if (port !in 1024..65535 || token.isEmpty()) return ""
        return withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { s ->
                    s.soTimeout = 12_000
                    s.connect(InetSocketAddress("127.0.0.1", port), 2_000)
                    val out = s.getOutputStream()
                    out.write("$token\nCRASH_LOG $targetPkg $maxLines\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                    val input = s.getInputStream()
                    val line = LocalShellDaemon.readAsciiLine(input, 128).orEmpty()
                    if (!line.startsWith("OK ")) return@runCatching ""
                    val len = line.removePrefix("OK ").trim().toIntOrNull() ?: 0
                    if (len <= 0 || len > 32_768) return@runCatching ""
                    val buf = ByteArray(len)
                    DataInputStream(input).readFully(buf)
                    String(buf, Charsets.UTF_8).trim()
                }
            }.getOrDefault("")
        }
    }
}
