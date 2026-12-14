package com.mtk.keyu

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings as AndroidSettings

// ============================================================
// 消息触达可靠性：默认开启策略、开机自启、Doze 定时兜底、国产 ROM 引导
// ============================================================

object NotifPrefs {
    const val KEY_NOTIF = "notif"
    const val KEY_NOTIF_EXPLICIT_OFF = "notif_explicit_off"
    const val KEY_NOTIF_AUTO_PROMPTED = "notif_auto_prompted"
    const val KEY_INAPP_BANNER = "inapp_banner"
    const val KEY_AUTOSTART_VISITED = "notif_autostart_visited"

    /**
     * 默认开启后台通知：只要用户未在设置页主动关闭过，即视为期望开启；
     * 老版本从未碰过设置的用户升级上来也会自动启用。
     */
    fun isNotifDesired(prefs: SharedPreferences): Boolean {
        if (prefs.getBoolean(KEY_NOTIF_EXPLICIT_OFF, false)) return false
        return if (prefs.contains(KEY_NOTIF)) prefs.getBoolean(KEY_NOTIF, true) else true
    }

    fun markExplicitChoice(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_NOTIF, enabled)
            .putBoolean(KEY_NOTIF_EXPLICIT_OFF, !enabled)
            .apply()
    }

    fun isInAppBannerEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_INAPP_BANNER, true)
}

/**
 * Doze 息屏低频唤醒调度器（12 分钟一轮）：
 * 仅使用 `AlarmManager.setAndAllowWhileIdle`（免特殊权限，API 29+ 全兼容），
 * 在息屏深度休眠冻结协程期间定时拉活并触发一次未读补拉。
 */
object KeepAliveScheduler {
    private const val INTERVAL_MS = 12L * 60_000L
    private const val REQ_CODE = 4201

    private fun pendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx.applicationContext, KeepAliveReceiver::class.java)
        return PendingIntent.getBroadcast(
            ctx.applicationContext,
            REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = SystemClock.elapsedRealtime() + INTERVAL_MS
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent(ctx))
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(ctx)) }
    }
}

/** 开机完成或应用覆盖安装后自动恢复后台通知监听与 Doze 唤醒调度。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!Api(prefs).loggedIn) return
        if (NotifPrefs.isNotifDesired(prefs) || prefs.getBoolean("bubble", false)) {
            runCatching { ReplyService.start(appCtx) }
            KeepAliveScheduler.schedule(appCtx)
        }
    }
}

/** Doze 周期唤醒接收器：续订下一轮唤醒，并触发在线补拉或尝试拉活服务。 */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val shouldRun = Api(prefs).loggedIn &&
            (NotifPrefs.isNotifDesired(prefs) || AppState.bubbleRunning.value || prefs.getBoolean("bubble", false))
        if (!shouldRun) {
            KeepAliveScheduler.cancel(appCtx)
            return
        }
        KeepAliveScheduler.schedule(appCtx)
        if (AppState.notifRunning.value) {
            ReplyService.triggerWakePoll(appCtx)
        } else {
            runCatching { ReplyService.start(appCtx) }
        }
    }
}

enum class RomKind(val displayName: String, val autoStartLabel: String, val guideText: String) {
    HUAWEI_HONOR(
        displayName = "华为 / 鸿蒙",
        autoStartLabel = "应用启动管理",
        guideText = "关闭「自动管理」，打开允许自启动、后台活动与关联启动"
    ),
    XIAOMI(
        displayName = "小米 / HyperOS",
        autoStartLabel = "自启动与防杀",
        guideText = "打开「自启动」，省电策略选「无限制」，多任务卡片下拉加锁"
    ),
    OPPO_FAMILY(
        displayName = "OPPO / 一加 / 真我",
        autoStartLabel = "自启动与耗电管理",
        guideText = "开启「允许自启动」，电池管理设为「允许完全后台行为」"
    ),
    VIVO_FAMILY(
        displayName = "vivo / iQOO",
        autoStartLabel = "后台高耗电与自启动",
        guideText = "开启「允许自启动」与「后台高耗电」白名单"
    ),
    GENERIC(
        displayName = "安卓系统",
        autoStartLabel = "后台与自启动权限",
        guideText = "在应用权限/电池管理中允许后台运行与开机自启动"
    ),
}

object RomNotifHelper {
    fun detectRom(): RomKind {
        val m = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return when {
            m.contains("huawei") || m.contains("honor") -> RomKind.HUAWEI_HONOR
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> RomKind.XIAOMI
            m.contains("oppo") || m.contains("oneplus") || m.contains("realme") -> RomKind.OPPO_FAMILY
            m.contains("vivo") || m.contains("iqoo") -> RomKind.VIVO_FAMILY
            else -> RomKind.GENERIC
        }
    }

    fun openAppNotifSettings(ctx: Context) {
        val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!tryStart(ctx, intent)) openAppDetails(ctx)
    }

    fun openChannelSettings(ctx: Context) {
        Notify.ensure(ctx)
        val intent = Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
            .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, Notify.CH_REPLY_V2)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!tryStart(ctx, intent)) openAppNotifSettings(ctx)
    }

    fun openBatteryOptimization(ctx: Context) {
        val direct = Intent(
            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${ctx.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStart(ctx, direct)) return
        val list = Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!tryStart(ctx, list)) openAppDetails(ctx)
    }

    fun openAutoStartSettings(ctx: Context): Boolean {
        val candidates = when (detectRom()) {
            RomKind.HUAWEI_HONOR -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                ComponentName("com.hihonor.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            )
            RomKind.XIAOMI -> listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ComponentName("com.miui.securitycenter", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
            )
            RomKind.OPPO_FAMILY -> listOf(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            )
            RomKind.VIVO_FAMILY -> listOf(
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManagerActivity"),
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            )
            RomKind.GENERIC -> emptyList()
        }
        for (cn in candidates) {
            val intent = Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryStart(ctx, intent)) return true
        }
        openAppDetails(ctx)
        return false
    }

    private fun openAppDetails(ctx: Context) {
        val intent = Intent(
            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${ctx.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tryStart(ctx, intent)
    }

    private fun tryStart(ctx: Context, intent: Intent): Boolean =
        runCatching {
            val resolved = ctx.packageManager.resolveActivity(intent, 0) ?: return false
            if (!resolved.activityInfo.exported) return false
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
}
