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
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 无线调试配对前台通知服务：
 * 在用户切到系统「开发者选项 → 无线调试」查看 6 位配对码时，实时探测本机配对端口，
 * 通过通知栏 `RemoteInput` 让用户不离开发现界面直接输入 6 位码完成配对与引擎拉起。
 */
class LocalAdbPairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mdns: LocalAdbMdns? = null
    @Volatile private var discoveredPort: Int = 0
    @Volatile private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                stopDiscovery()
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
                if (code.length != 6 || port !in 1024..65535) {
                    updateNotif("输入格式有误或端口未就绪", "请核对 6 位数字配对码后重试", allowInput = port in 1024..65535)
                    return START_NOT_STICKY
                }
                updateNotif("正在配对并启动引擎…", "端口 127.0.0.1:$port", allowInput = false)
                scope.launch {
                    val res = LocalShellEngine.pairAndStart(applicationContext, port, code)
                    if (res.isSuccess) {
                        stopDiscovery()
                        updateNotif("配对成功，本地引擎已就绪", "切回 Multica 助手即可零点击静默装包", allowInput = false)
                        stopForeground(STOP_FOREGROUND_DETACH)
                        stopSelf()
                    } else {
                        val msg = res.exceptionOrNull()?.message ?: "配对失败，请核对 6 位码"
                        updateNotif("配对未成功", msg, allowInput = discoveredPort in 1024..65535)
                    }
                }
            }

            else -> {
                if (!started) {
                    started = true
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIF_ID,
                            buildNotification("正在监听无线调试配对服务…", "请在开发者选项开启「无线调试」并点击「使用配对码配对」", allowInput = false),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                        )
                    } else {
                        startForeground(
                            NOTIF_ID,
                            buildNotification("正在监听无线调试配对服务…", "请在开发者选项开启「无线调试」并点击「使用配对码配对」", allowInput = false)
                        )
                    }
                    LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.SEARCHING
                    LocalShellEngine.pairingPort.intValue = 0
                    LocalShellEngine.pairingHint.value = "正在等待发现本机无线调试配对端口…"
                    startDiscovery()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startDiscovery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        stopDiscovery()
        mdns = LocalAdbMdns(this, LocalAdbMdns.TLS_PAIRING) { port ->
            if (port > 0) {
                discoveredPort = port
                LocalShellEngine.pairingPort.intValue = port
                LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.PORT_FOUND
                LocalShellEngine.pairingHint.value = "已发现配对端口 $port，请在通知栏输入 6 位配对码"
                updateNotif("已发现本机配对端口 $port", "点击下方「输入配对码」填写系统显示的 6 位数字", allowInput = true)
            } else if (port < 0 && LocalShellEngine.pairingPhase.value == LocalShellEngine.PairingPhase.PORT_FOUND) {
                discoveredPort = 0
                LocalShellEngine.pairingPort.intValue = 0
                LocalShellEngine.pairingPhase.value = LocalShellEngine.PairingPhase.SEARCHING
                LocalShellEngine.pairingHint.value = "等待开启无线调试配对窗口…"
                updateNotif("等待无线调试配对窗口…", "请点击「使用配对码配对」显示 6 位数字", allowInput = false)
            }
        }.also { it.start() }
    }

    private fun stopDiscovery() {
        mdns?.stop()
        mdns = null
    }

    override fun onDestroy() {
        stopDiscovery()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PAIRING, "无线调试配对助手", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "用于在系统设置界面直接输入 6 位无线调试配对码"
                setShowBadge(false)
            }
        )
    }

    private fun updateNotif(title: String, body: String, allowInput: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(title, body, allowInput))
    }

    private fun buildNotification(title: String, body: String, allowInput: Boolean): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            5210,
            Intent(this, LocalAdbPairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openAppIntent = PendingIntent.getActivity(
            this,
            5211,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CH_PAIRING)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)

        if (allowInput && discoveredPort in 1024..65535) {
            val remoteInput = RemoteInput.Builder(KEY_PAIR_CODE)
                .setLabel("输入 6 位配对码")
                .build()
            val replyIntent = PendingIntent.getService(
                this,
                5212,
                Intent(this, LocalAdbPairingService::class.java)
                    .setAction(ACTION_SUBMIT_CODE)
                    .putExtra(EXTRA_PORT, discoveredPort),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_stat, "输入配对码", replyIntent)
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(false)
                    .build()
            )
        }
        builder.addAction(0, "取消", stopIntent)
        return builder.build()
    }

    companion object {
        private const val CH_PAIRING = "local_adb_pairing"
        private const val NOTIF_ID = 5202
        private const val ACTION_START = "com.mtk.keyu.LOCAL_ADB_PAIR_START"
        private const val ACTION_SUBMIT_CODE = "com.mtk.keyu.LOCAL_ADB_PAIR_CODE"
        private const val ACTION_STOP = "com.mtk.keyu.LOCAL_ADB_PAIR_STOP"
        private const val EXTRA_PORT = "pair_port"
        private const val KEY_PAIR_CODE = "pairing_code"

        fun start(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val i = Intent(ctx, LocalAdbPairingService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, LocalAdbPairingService::class.java))
        }
    }
}
