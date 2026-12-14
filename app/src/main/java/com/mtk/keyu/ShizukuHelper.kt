package com.mtk.keyu

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Shizuku 远端 UserService（运行在 Shell 权限进程）：
 * 仅按需绑定调用「流式静默覆盖安装」与「抓取指定包名近 2 分钟崩溃 logcat」，用完即销毁。
 */
class ShizukuToolsService : IShizukuTools.Stub {
    constructor() : super()
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        exitProcess(0)
    }

    override fun installApkFromFd(pfd: ParcelFileDescriptor?, sizeBytes: Long): String {
        if (pfd == null) return "ERR:null fd"
        return try {
            val proc = ProcessBuilder("pm", "install", "-r", "-S", sizeBytes.toString())
                .redirectErrorStream(true)
                .start()
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                proc.outputStream.use { out ->
                    val buf = ByteArray(1 shl 18) // 256 KB
                    var n: Int
                    while (input.read(buf).also { n = it } >= 0) {
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            val output = proc.inputStream.bufferedReader().use { it.readText() }.trim()
            val finished = proc.waitFor(180, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return "ERR:install timeout"
            }
            if (proc.exitValue() == 0 || output.contains("Success", ignoreCase = true)) {
                "OK"
            } else {
                "ERR:${output.ifEmpty { "exit=${proc.exitValue()}" }.take(240)}"
            }
        } catch (t: Throwable) {
            "ERR:${(t.message ?: t.javaClass.simpleName).take(200)}"
        }
    }

    override fun dumpCrashLogs(targetPkg: String?, maxLines: Int): String {
        val pkg = targetPkg?.trim().orEmpty()
        val limit = maxLines.coerceIn(20, 200)
        return try {
            val pids = if (pkg.isNotEmpty()) queryPids(pkg) else emptySet()
            val proc = ProcessBuilder("logcat", "-d", "-v", "time", "-b", "main,crash", "*:E")
                .redirectErrorStream(true)
                .start()
            val raw = proc.inputStream.bufferedReader().use { it.readText() }
            if (!proc.waitFor(8, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
            }
            filterRelevantErrorLines(raw, pkg, pids, limit)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun queryPids(pkg: String): Set<String> = runCatching {
        val proc = ProcessBuilder("pidof", pkg).redirectErrorStream(true).start()
        val text = proc.inputStream.bufferedReader().use { it.readText() }.trim()
        proc.waitFor(3, TimeUnit.SECONDS)
        text.split(Regex("\\s+")).filter { it.isNotEmpty() && it.all(Char::isDigit) }.toSet()
    }.getOrDefault(emptySet())

    private fun filterRelevantErrorLines(
        raw: String,
        pkg: String,
        pids: Set<String>,
        maxLines: Int,
    ): String {
        if (raw.isBlank()) return ""
        val kept = ArrayList<String>()
        var inCrashBlock = false
        var crashBlockBudget = 0
        for (line in raw.lineSequence()) {
            val trim = line.trimEnd()
            if (trim.isEmpty() || trim.startsWith("--------- beginning of")) continue
            val startsFatal = trim.contains("FATAL EXCEPTION") ||
                trim.contains("AndroidRuntime") ||
                trim.contains("*** *** *** ***")
            val mentionsPkg = pkg.isNotEmpty() && trim.contains(pkg)
            val mentionsPid = pids.any { pid -> Regex("\\(\\s*$pid\\):").containsMatchIn(trim) }
            if (startsFatal) {
                inCrashBlock = true
                crashBlockBudget = 32
                kept.add(trim)
            } else if (mentionsPkg || mentionsPid) {
                kept.add(trim)
                if (inCrashBlock && crashBlockBudget > 0) crashBlockBudget--
            } else if (inCrashBlock && crashBlockBudget > 0) {
                kept.add(trim)
                crashBlockBudget--
                if (crashBlockBudget == 0) inCrashBlock = false
            } else {
                inCrashBlock = false
            }
        }
        if (kept.isEmpty()) return ""
        val tail = if (kept.size > maxLines) kept.takeLast(maxLines) else kept
        val joined = tail.joinToString("\n")
        return if (joined.length > 16_000) joined.takeLast(16_000) else joined
    }
}

/** Shizuku 客户端调度封装（免 Root 静默装包 + 按需捞取崩溃日志，不可用时无感回退标准通道）。 */
object ShizukuHelper {
    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    private const val REQ_CODE = 5201

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NEED_PERMISSION, READY }

    val statusVersion = mutableIntStateOf(0)
    @Volatile private var initialized = false

    private val receivedListener = Shizuku.OnBinderReceivedListener {
        statusVersion.intValue++
    }
    private val deadListener = Shizuku.OnBinderDeadListener {
        statusVersion.intValue++
    }
    private val permListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == REQ_CODE) statusVersion.intValue++
    }

    fun init() {
        if (initialized) return
        initialized = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(receivedListener)
            Shizuku.addBinderDeadListener(deadListener)
            Shizuku.addRequestPermissionResultListener(permListener)
        }
    }

    fun isInstalled(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0)
        true
    }.getOrDefault(false)

    fun status(ctx: Context): Status = runCatching {
        if (!Shizuku.pingBinder()) {
            return if (isInstalled(ctx)) Status.NOT_RUNNING else Status.NOT_INSTALLED
        }
        if (Shizuku.isPreV11()) return Status.NOT_RUNNING
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            Status.READY
        } else {
            Status.NEED_PERMISSION
        }
    }.getOrElse {
        if (isInstalled(ctx)) Status.NOT_RUNNING else Status.NOT_INSTALLED
    }

    fun isReady(): Boolean = runCatching {
        Shizuku.pingBinder() &&
            !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(REQ_CODE)
            }
        }
    }

    fun openShizukuApp(ctx: Context): Boolean {
        val intent = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG) ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
    }

    private suspend fun <T> withService(
        ctx: Context,
        timeoutMs: Long,
        block: (IShizukuTools) -> T,
    ): T? {
        if (!isReady()) return null
        val deferred = CompletableDeferred<IShizukuTools?>()
        val args = Shizuku.UserServiceArgs(
            ComponentName(ctx.packageName, ShizukuToolsService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_tools")
            .debuggable(false)
            .version(1)

        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                deferred.complete(service?.let { IShizukuTools.Stub.asInterface(it) })
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (!deferred.isCompleted) deferred.complete(null)
            }
        }
        return try {
            withContext(Dispatchers.Main) {
                Shizuku.bindUserService(args, conn)
            }
            val svc = withTimeoutOrNull(10_000L) { deferred.await() } ?: return null
            withTimeoutOrNull(timeoutMs) {
                withContext(Dispatchers.IO) { block(svc) }
            }
        } finally {
            runCatching { Shizuku.unbindUserService(args, conn, true) }
        }
    }

    suspend fun installApk(ctx: Context, apk: File): Result<Unit> {
        if (!isReady()) return Result.failure(IllegalStateException("Shizuku 未就绪"))
        if (!apk.exists() || apk.length() < 1024) return Result.failure(IllegalArgumentException("安装包无效"))
        val pfd = ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            val res = withService(ctx, 185_000L) { svc ->
                svc.installApkFromFd(pfd, apk.length())
            } ?: return Result.failure(IllegalStateException("Shizuku 服务响应超时"))
            if (res == "OK") Result.success(Unit)
            else Result.failure(IllegalStateException(res.removePrefix("ERR:")))
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { pfd.close() }
        }
    }

    suspend fun dumpCrashLogs(ctx: Context, targetPkg: String, maxLines: Int = 120): String {
        if (!isReady() || targetPkg.isBlank()) return ""
        return runCatching {
            withService(ctx, 15_000L) { svc ->
                svc.dumpCrashLogs(targetPkg, maxLines)
            }.orEmpty().trim()
        }.getOrDefault("")
    }
}
