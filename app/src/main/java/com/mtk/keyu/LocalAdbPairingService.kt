package com.mtk.keyu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 无线调试配对与重启自动恢复前台通知服务：
 * - 配对模式（`ACTION_START`）：常驻监听 `_adb-tls-pairing._tcp`，发现 6 位码窗口即弹高优 MessagingStyle + RemoteInput 通知（5 分钟超时自动退出）；
 * - 自动恢复模式（`ACTION_WATCH_RECONNECT`）：重启后引导用户去开无线调试，后台监听 `_adb-tls-connect._tcp`，开关一开即自动免密拉起守护进程并通知就绪（2 分钟超时自动退出）。
 */
class LocalAdbPairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mdns: LocalAdbMdns? = null
    private var timeoutJob: Job? = null
    @Volatile private var discoveredPort: Int = 0
    @Volatile private var started = false
    @Volatile private var mode: Int = MODE_NONE
    @Volatile private var reconnecting = false
    @Volatile private var pairingSucceeded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                android.util.Log.i("MFLOAT", "PairingService ACTION_STOP")
                timeoutJob?.cancel()
                stopDiscovery()
                cancelPromptNotification()
                LocalShellEngine.autoReconnectWatching.value = false
                if (LocalShellEngine.pairingPhase.value != LocalShellEngine.PairingPhase.READY) {
                    LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.IDLE
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }

            ACTION_SUBMIT_CODE -> {
                val results = RemoteInput.getResultsFromIntent(intent)
                val code = results?.getCharSequence(KEY_PAIR_CODE)?.toString()?.trim().orEmpty()
                val port = intent.getIntExtra(EXTRA_PORT, discoveredPort)
                android.util.Log.i("MFLOAT", "PairingService ACTION_SUBMIT_CODE port=$port len=${code.length}")
                if (code.length != 6 || port !in 1024..65535) {
                    showPromptNotification(
                        port = if (port in 1024..65535) port else discoveredPort,
                        title = "配对码格式有误",
                        body = "请点「输入配对码」核对并填入 6 位数字"
                    )
                    return START_NOT_STICKY
                }
                scheduleTimeout(PAIR_TIMEOUT_MS, "pairing submit timeout")
                updateServiceNotif("正在配对并启动引擎…", "端口 127.0.0.1:$port")
                scope.launch {
                    val res = LocalShellEngine.pairAndStart(applicationContext, port, code)
                    if (res.isSuccess) {
                        pairingSucceeded = true
                        timeoutJob?.cancel()
                        stopDiscovery()
                        showSuccessNotification(
                            title = "免确认装包已就绪",
                            body = "本地服务已就绪，无线调试稍后自动关闭也不影响"
                        )
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        val msg = res.exceptionOrNull()?.message ?: "配对未成功，请核对 6 位码"
                        updateServiceNotif("等待无线调试配对码", "请在系统配对弹窗处核对 6 位数字")
                        showPromptNotification(
                            port = discoveredPort,
                            title = "配对未成功，请重试",
                            body = msg.take(60)
                        )
                    }
                }
            }

            ACTION_WATCH_RECONNECT -> {
                pairingSucceeded = false
                LocalShellEngine.autoReconnectWatching.value = true
                if (!started || mode != MODE_WATCH_RECONNECT) {
                    started = true
                    mode = MODE_WATCH_RECONNECT
                    reconnecting = false
                    cancelPromptNotification()
                    promoteForeground(
                        "等待开启无线调试",
                        "在系统设置中打开「无线调试」后将自动免密恢复"
                    )
                    startConnectDiscovery()
                    scheduleTimeout(RECONNECT_TIMEOUT_MS, "auto-reconnect timeout")
                } else if (mdns == null && !reconnecting) {
                    startConnectDiscovery()
                    scheduleTimeout(RECONNECT_TIMEOUT_MS, "auto-reconnect timeout")
                }
            }

            else -> {
                pairingSucceeded = false
                LocalShellEngine.autoReconnectWatching.value = false
                if (!started || mode != MODE_PAIR) {
                    started = true
                    mode = MODE_PAIR
                    reconnecting = false
                    promoteForeground(
                        "正在等待无线调试配对码",
                        "进入开发者选项开「无线调试」→「使用配对码配对」"
                    )
                    LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.SEARCHING
                    LocalShellEngine.pairingPort.intValue = 0
                    LocalShellEngine.pairingHint.value = "正在等待发现本机无线调试配对端口…"
                    startDiscovery()
                    scheduleTimeout(PAIR_TIMEOUT_MS, "pairing discovery timeout")
                } else {
                    if (discoveredPort in 1024..65535) {
                        showPromptNotification(
                            port = discoveredPort,
                            title = "已发现配对端口 :$discoveredPort",
                            body = promptBodyCopy()
                        )
                    } else if (mdns == null) {
                        startDiscovery()
                    }
                    scheduleTimeout(PAIR_TIMEOUT_MS, "pairing discovery timeout")
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteForeground(title: String, body: String) {
        val ongoing = buildServiceNotification(title, body)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, ongoing, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, ongoing)
        }
    }

    private fun scheduleTimeout(timeoutMs: Long, reason: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(timeoutMs)
            android.util.Log.i("MFLOAT", "PairingService stop on $reason")
            stopDiscovery()
            cancelPromptNotification()
            LocalShellEngine.autoReconnectWatching.value = false
            if (mode == MODE_PAIR && LocalShellEngine.pairingPhase.value != LocalShellEngine.PairingPhase.READY) {
                LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.IDLE
                LocalShellEngine.pairingHint.value = ""
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startDiscovery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        stopDiscovery()
        mdns = LocalAdbMdns(this, LocalAdbMdns.TLS_PAIRING) { port ->
            if (port > 0) {
                android.util.Log.i("MFLOAT", "PairingService discovered pairing port=$port")
                discoveredPort = port
                scheduleTimeout(PAIR_TIMEOUT_MS, "pairing port active timeout")
                LocalShellEngine.pairingPort.intValue = port
                LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.PORT_FOUND
                LocalShellEngine.pairingHint.value = "已发现配对端口 $port，请在通知栏点「输入配对码」填入 6 位数字"
                updateServiceNotif("已发现配对端口 :$port", "请查看上方配对通知并填写 6 位配对码")
                showPromptNotification(
                    port = port,
                    title = "已发现配对端口 :$port",
                    body = promptBodyCopy()
                )
            } else if (port < 0 && LocalShellEngine.pairingPhase.value == LocalShellEngine.PairingPhase.PORT_FOUND) {
                android.util.Log.i("MFLOAT", "PairingService pairing port lost")
                discoveredPort = 0
                LocalShellEngine.pairingPort.intValue = 0
                cancelPromptNotification()
                LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.SEARCHING
                LocalShellEngine.pairingHint.value = "等待开启无线调试配对窗口…"
                updateServiceNotif("正在等待无线调试配对码", "请点「使用配对码配对」显示 6 位数字")
            }
        }.also { it.start() }
    }

    private fun startConnectDiscovery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        stopDiscovery()
        mdns = LocalAdbMdns(this, LocalAdbMdns.TLS_CONNECT) { port ->
            if (port > 0 && !reconnecting && mode == MODE_WATCH_RECONNECT) {
                reconnecting = true
                android.util.Log.i("MFLOAT", "PairingService auto-reconnect discovered connect port=$port")
                timeoutJob?.cancel()
                stopDiscovery()
                scope.launch {
                    updateServiceNotif("正在免密恢复本地服务…", "端口 127.0.0.1:$port")
                    val res = LocalShellEngine.reconnectAndStartDaemon(applicationContext, manualConnectPort = port)
                    if (res.isSuccess) {
                        pairingSucceeded = true
                        LocalShellEngine.autoReconnectWatching.value = false
                        showSuccessNotification(
                            title = "免确认装包已恢复",
                            body = "本地服务已就绪，无线调试稍后自动关闭也不影响"
                        )
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        reconnecting = false
                        val msg = res.exceptionOrNull()?.message ?: "恢复未成功，请确认已开启无线调试"
                        android.util.Log.w("MFLOAT", "PairingService auto-reconnect failed: $msg")
                        LocalShellEngine.pairingHint.value = msg
                        updateServiceNotif("等待开启无线调试", msg.take(60))
                        if (mode == MODE_WATCH_RECONNECT) {
                            startConnectDiscovery()
                            scheduleTimeout(RECONNECT_TIMEOUT_MS, "auto-reconnect retry timeout")
                        }
                    }
                }
            }
        }.also { it.start() }
    }

    private fun stopDiscovery() {
        mdns?.stop()
        mdns = null
    }

    override fun onDestroy() {
        timeoutJob?.cancel()
        stopDiscovery()
        LocalShellEngine.autoReconnectWatching.value = false
        if (!pairingSucceeded) cancelPromptNotification()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PAIRING, "无线调试配对保活", NotificationManager.IMPORTANCE_LOW).apply {
                description = "用于在切往系统设置期间持续监听本机配对端口"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_PAIRING_PROMPT, "无线调试配对输码提示", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "发现 6 位配对码窗口时弹出带输入框的快捷横幅"
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
            }
        )
    }

    private fun updateServiceNotif(title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildServiceNotification(title, body))
    }

    private fun buildServiceNotification(title: String, body: String): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            5210,
            Intent(this, LocalAdbPairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openAppIntent = PendingIntent.getActivity(
            this,
            5211,
            Intent(this, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_LOCAL_ENGINE, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_PAIRING)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, "取消", stopIntent)
            .build()
    }

    private fun promptBodyCopy(): String =
        if (RomNotifHelper.detectRom() == RomKind.XIAOMI) {
            "展开后点「输入配对码」，填入下方 6 位数字即可"
        } else {
            "点「输入配对码」直接填写下方 6 位数字"
        }

    private fun buildOpenPairIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        5213,
        Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_OPEN_LOCAL_ENGINE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun showPromptNotification(port: Int, title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (port !in 1024..65535) {
            nm.cancel(PROMPT_NOTIF_ID)
            return
        }
        val openPairIntent = buildOpenPairIntent()
        val remoteInput = RemoteInput.Builder(KEY_PAIR_CODE)
            .setLabel("输入 6 位配对码")
            .build()
        val replyIntent = PendingIntent.getForegroundService(
            this,
            5212,
            Intent(this, LocalAdbPairingService::class.java)
                .setAction(ACTION_SUBMIT_CODE)
                .putExtra(EXTRA_PORT, port),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val me = Person.Builder().setName("我").setKey("local_adb_me").build()
        val bot = Person.Builder().setName("配对端口 :$port").setKey("local_adb_pair").build()
        val style = NotificationCompat.MessagingStyle(me)
            .addMessage(body, System.currentTimeMillis(), bot)
        val n = NotificationCompat.Builder(this, CH_PAIRING_PROMPT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openPairIntent)
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOngoing(false)
            .setAutoCancel(false)
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_stat, "输入配对码", replyIntent)
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(false)
                    .build()
            )
            .build()
        nm.notify(PROMPT_NOTIF_ID, n)
    }

    /** 用无 RemoteInput 的完成通知覆盖原通知，立即消除系统直回加载圈且不触发后台跳页拦截。 */
    private fun showSuccessNotification(
        title: String = "免确认装包已就绪",
        body: String = "本地服务已就绪，无线调试稍后自动关闭也不影响",
    ) {
        val nm = getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(this, CH_PAIRING_PROMPT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(buildOpenPairIntent())
            .setOnlyAlertOnce(true)
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(8_000L)
            .build()
        nm.notify(PROMPT_NOTIF_ID, n)
    }

    private fun cancelPromptNotification() {
        runCatching { getSystemService(NotificationManager::class.java).cancel(PROMPT_NOTIF_ID) }
    }

    companion object {
        private const val CH_PAIRING = "local_adb_pairing"
        private const val CH_PAIRING_PROMPT = "local_adb_pairing_prompt"
        private const val NOTIF_ID = 5202
        private const val PROMPT_NOTIF_ID = 5203
        private const val ACTION_START = "com.mtk.keyu.LOCAL_ADB_PAIR_START"
        private const val ACTION_WATCH_RECONNECT = "com.mtk.keyu.LOCAL_ADB_WATCH_RECONNECT"
        private const val ACTION_SUBMIT_CODE = "com.mtk.keyu.LOCAL_ADB_PAIR_CODE"
        private const val ACTION_STOP = "com.mtk.keyu.LOCAL_ADB_PAIR_STOP"
        private const val EXTRA_PORT = "pair_port"
        private const val KEY_PAIR_CODE = "pairing_code"
        private const val MODE_NONE = 0
        private const val MODE_PAIR = 1
        private const val MODE_WATCH_RECONNECT = 2
        private const val PAIR_TIMEOUT_MS = 300_000L
        private const val RECONNECT_TIMEOUT_MS = 120_000L
        const val EXTRA_OPEN_LOCAL_ENGINE = "open_local_engine"

        fun start(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val i = Intent(ctx, LocalAdbPairingService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun startAutoReconnect(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val i = Intent(ctx, LocalAdbPairingService::class.java).setAction(ACTION_WATCH_RECONNECT)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, LocalAdbPairingService::class.java))
        }
    }
}
