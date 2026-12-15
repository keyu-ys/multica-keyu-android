package com.mtk.keyu

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * 内置本机 Shell 权限轻量守护进程（通过本机 ADB `app_process` 启动，运行在 `com.android.shell` UID 2000）：
 * 1. 仅绑定 `127.0.0.1` 回环地址，绝不对局域网/外网监听；
 * 2. 强制校验 256-bit 随机一次性令牌（读取后立即删除磁盘令牌文件，恒定时间比对）；
 * 3. 严格 5 条白名单指令集（PING / INSTALL / TOP_PKG / CRASH_LOG / SHUTDOWN），不提供任何通用 Shell 执行口。
 */
object LocalShellDaemon {
    const val PROTOCOL_VERSION = 3
    private val workerPool = Executors.newCachedThreadPool()

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.firstOrNull() == "--selftest") {
            runSelfTest()
            return
        }
        if (args.size < 2) {
            System.err.println("usage: LocalShellDaemon <port> <tokenFile>")
            exitProcess(2)
        }
        val port = args[0].toIntOrNull() ?: exitProcess(2)
        val tokenFile = File(args[1])
        val token = runCatching { tokenFile.readText(Charsets.UTF_8).trim() }.getOrDefault("")
        runCatching { tokenFile.delete() }
        if (token.length < 32 || port !in 1024..65535) {
            exitProcess(3)
        }
        val expectedBytes = token.toByteArray(Charsets.UTF_8)

        val server = try {
            ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
        } catch (_: Throwable) {
            exitProcess(4)
        }
        while (true) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            workerPool.execute {
                handleClient(client, server, expectedBytes)
            }
        }
    }

    private fun runSelfTest() {
        val spakeOk = runCatching { Spake2Ed25519.selfTest() }.getOrDefault(false)
        val x509Ok = runCatching {
            val kpg = java.security.KeyPairGenerator.getInstance("RSA")
            kpg.initialize(java.security.spec.RSAKeyGenParameterSpec(2048, java.security.spec.RSAKeyGenParameterSpec.F4))
            val kp = kpg.generateKeyPair()
            val priv = kp.private as java.security.interfaces.RSAPrivateKey
            val pub = kp.public as java.security.interfaces.RSAPublicKey
            val cert = LocalAdbKey.buildSelfSignedX509Cert(priv, pub)
            cert.verify(pub)
            val adbPub = LocalAdbKey.adbEncoded(pub, "multica@selftest")
            adbPub.isNotEmpty()
        }.getOrDefault(false)
        val conscryptOk = runCatching {
            LocalAdbKey.ensureConscryptProvider()
            val ssl = javax.net.ssl.SSLContext.getInstance("TLSv1.3", org.conscrypt.Conscrypt.newProvider())
            ssl.protocol == "TLSv1.3"
        }.getOrDefault(false)
        println("SELFTEST spake2=$spakeOk x509=$x509Ok conscrypt=$conscryptOk")
        exitProcess(if (spakeOk && x509Ok && conscryptOk) 0 else 1)
    }

    private fun handleClient(client: Socket, server: ServerSocket, expectedToken: ByteArray) {
        try {
            client.soTimeout = 190_000
            val input = client.getInputStream()
            val output = client.getOutputStream()

            // 不使用 BufferedReader，避免预读缓冲吞掉 INSTALL 后续 APK 二进制流首部字节
            val authLine = readAsciiLine(input, maxLen = 256) ?: return
            val authBytes = authLine.toByteArray(Charsets.UTF_8)
            if (!MessageDigest.isEqual(authBytes, expectedToken)) {
                Thread.sleep(200)
                writeLine(output, "ERR:unauthorized")
                return
            }

            val cmdLine = readAsciiLine(input, maxLen = 512) ?: return
            val parts = cmdLine.trim().split(' ')
            when (parts.firstOrNull().orEmpty()) {
                "PING" -> writeLine(output, "PONG $PROTOCOL_VERSION")

                "INSTALL" -> {
                    val sizeBytes = parts.getOrNull(1)?.toLongOrNull() ?: -1L
                    val reopenPkg = parts.getOrNull(2).orEmpty().trim()
                    if (sizeBytes < 1024L || sizeBytes > 2_000_000_000L) {
                        writeLine(output, "ERR:invalid size")
                        return
                    }
                    val res = streamInstallApk(input, sizeBytes)
                    if (res == "OK" && reopenPkg.isNotEmpty() && reopenPkg.matches(Regex("^[A-Za-z0-9._]+$"))) {
                        Thread {
                            runCatching {
                                Thread.sleep(360)
                                runCmd("am", "start", "-n", "$reopenPkg/.MainActivity", "--ez", "from_self_update", "true", timeoutSec = 5)
                            }
                        }.apply { isDaemon = true; start() }
                    }
                    writeLine(output, res)
                }

                "TOP_PKG" -> {
                    val selfPkg = parts.getOrNull(1).orEmpty()
                    val pkg = detectTopExternalPackage(selfPkg)
                    writeLine(output, "OK $pkg")
                }

                "CRASH_LOG" -> {
                    val pkg = parts.getOrNull(1).orEmpty()
                    val maxLines = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(20, 200) ?: 120
                    val text = dumpCrashLogs(pkg, maxLines)
                    val bytes = text.toByteArray(Charsets.UTF_8)
                    writeLine(output, "OK ${bytes.size}")
                    if (bytes.isNotEmpty()) {
                        output.write(bytes)
                        output.flush()
                    }
                }

                "SHUTDOWN" -> {
                    writeLine(output, "BYE")
                    runCatching { client.close() }
                    runCatching { server.close() }
                    exitProcess(0)
                }

                else -> writeLine(output, "ERR:unknown command")
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { client.close() }
        }
    }

    internal fun readAsciiLine(input: InputStream, maxLen: Int = 512): String? {
        val buf = ByteArray(maxLen)
        var idx = 0
        while (idx < maxLen) {
            val b = input.read()
            if (b == -1) return if (idx == 0) null else String(buf, 0, idx, Charsets.UTF_8)
            if (b == '\n'.code) {
                val end = if (idx > 0 && buf[idx - 1] == '\r'.code.toByte()) idx - 1 else idx
                return String(buf, 0, end, Charsets.UTF_8)
            }
            buf[idx++] = b.toByte()
        }
        return String(buf, 0, idx, Charsets.UTF_8)
    }

    private fun writeLine(output: OutputStream, line: String) {
        output.write((line + "\n").toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun streamInstallApk(input: InputStream, sizeBytes: Long): String {
        return try {
            val proc = ProcessBuilder("pm", "install", "-r", "-S", sizeBytes.toString())
                .redirectErrorStream(true)
                .start()
            proc.outputStream.use { out ->
                val buf = ByteArray(1 shl 18) // 256 KB
                var remaining = sizeBytes
                while (remaining > 0L) {
                    val want = minOf(buf.size.toLong(), remaining).toInt()
                    val n = input.read(buf, 0, want)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
                out.flush()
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

    private fun detectTopExternalPackage(selfPkg: String): String {
        val self = selfPkg.trim()
        val activityDump = runCmd("dumpsys", "activity", "activities", timeoutSec = 5)
        if (activityDump.isNotEmpty()) {
            val pkg = extractExternalPkg(
                text = activityDump,
                lineFilter = { line ->
                    line.contains("mResumedActivity") ||
                        line.contains("topResumedActivity") ||
                        line.contains("ResumedActivity")
                },
                selfPkg = self
            )
            if (pkg.isNotEmpty()) return pkg
        }
        val windowDump = runCmd("dumpsys", "window", "displays", timeoutSec = 5)
        if (windowDump.isNotEmpty()) {
            val pkg = extractExternalPkg(
                text = windowDump,
                lineFilter = { line ->
                    line.contains("mCurrentFocus") || line.contains("mFocusedApp")
                },
                selfPkg = self
            )
            if (pkg.isNotEmpty()) return pkg
        }
        return ""
    }

    private fun runCmd(vararg cmd: String, timeoutSec: Long): String = runCatching {
        val proc = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().use { it.readText() }
        if (!proc.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
        }
        out
    }.getOrDefault("")

    private fun extractExternalPkg(
        text: String,
        lineFilter: (String) -> Boolean,
        selfPkg: String,
    ): String {
        val componentRegex = Regex("([a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+)/[a-zA-Z0-9_.\$]+")
        for (line in text.lineSequence()) {
            if (!lineFilter(line)) continue
            for (match in componentRegex.findAll(line)) {
                val pkg = match.groupValues[1]
                if (!shouldSkipPkg(pkg, selfPkg)) return pkg
            }
        }
        return ""
    }

    private fun shouldSkipPkg(pkg: String, selfPkg: String): Boolean {
        if (pkg.isBlank() || pkg == selfPkg) return true
        val lower = pkg.lowercase()
        if (lower == "android" || lower == "com.android.systemui") return true
        return lower.contains("launcher") ||
            lower.endsWith(".home") ||
            lower.contains("unihome") ||
            lower.contains("miui.home") ||
            lower.contains("trebuchet")
    }

    private fun dumpCrashLogs(targetPkg: String, maxLines: Int): String {
        val pkg = targetPkg.trim()
        return try {
            val pids = if (pkg.isNotEmpty()) queryPids(pkg) else emptySet()
            val proc = ProcessBuilder("logcat", "-d", "-v", "time", "-b", "main,crash", "*:E")
                .redirectErrorStream(true)
                .start()
            val raw = proc.inputStream.bufferedReader().use { it.readText() }
            if (!proc.waitFor(8, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
            }
            filterRelevantErrorLines(raw, pkg, pids, maxLines)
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
