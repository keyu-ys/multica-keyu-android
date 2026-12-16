package com.mtk.keyu

import android.app.AlarmManager
import android.app.NotificationManager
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
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

// ============================================================
// 消息触达可靠性：默认开启策略、持久化水位线、开机自启、Doze 定时兜底、ROM 跳转
// ============================================================

object NotifPrefs {
    const val KEY_NOTIF = "notif"
    const val KEY_NOTIF_EXPLICIT_OFF = "notif_explicit_off"
    const val KEY_NOTIF_AUTO_PROMPTED = "notif_auto_prompted"
    const val KEY_INAPP_BANNER = "inapp_banner"
    const val KEY_WORK_NOTIFY = "work_notify"

    /**
     * 默认开启后台通知：只要用户未主动关闭过，即视为期望开启；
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

    fun isWorkNotifyEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_WORK_NOTIFY, true)
}

/**
 * 安装生命周期级一次通知开启引导标记：
 * 独立存放在 `install_lifetime_flags`，退出登录、切工作区、清业务缓存均不清理，仅卸载重装重置。
 */
object NotifInstallGuide {
    private const val PREF_NAME = "install_lifetime_flags"
    private const val KEY_SHOWN = "notif_enable_guide_shown"

    fun hasShown(ctx: Context): Boolean =
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOWN, false)

    fun markShown(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOWN, true)
            .apply()
    }

    fun needsGuide(ctx: Context, prefs: SharedPreferences): Boolean {
        if (hasShown(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val sysOn = nm.areNotificationsEnabled()
        val appOn = NotifPrefs.isNotifDesired(prefs)
        val chOk = Notify.isReplyChannelReady(ctx)
        return !sysOn || !appOn || !chOk
    }
}

/**
 * 通知已读水位线持久化（按 `server|slug` 隔离）：
 * 解决系统杀进程或服务重启后把已到未看的新消息重新当成基线吞掉的问题。
 */
object NotifWatermark {
    private const val PREF_NAME = "notif_watermark"
    private const val MAX_SESSIONS = 60
    private const val MAX_INBOX_IDS = 200

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun scopeHash(scopeKey: String): String {
        if (scopeKey.isBlank()) return "default"
        return runCatching {
            MessageDigest.getInstance("SHA-256")
                .digest(scopeKey.toByteArray())
                .take(8)
                .joinToString("") { "%02x".format(it) }
        }.getOrElse { scopeKey.hashCode().toUInt().toString(16) }
    }

    fun isSessionsPrimed(ctx: Context, scopeKey: String): Boolean =
        prefs(ctx).getBoolean("sp_${scopeHash(scopeKey)}", false)

    fun loadSessionTimestamps(ctx: Context, scopeKey: String): MutableMap<String, String> {
        val raw = prefs(ctx).getString("s_${scopeHash(scopeKey)}", "").orEmpty()
        val out = LinkedHashMap<String, String>()
        if (raw.isEmpty()) return out
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    fun saveSessionTimestamps(ctx: Context, scopeKey: String, map: Map<String, String>) {
        val trimmed = map.entries
            .filter { it.key.isNotEmpty() && it.value.isNotEmpty() }
            .sortedByDescending { it.value }
            .take(MAX_SESSIONS)
        val obj = JSONObject()
        trimmed.forEach { (k, v) -> obj.put(k, v) }
        val h = scopeHash(scopeKey)
        prefs(ctx).edit()
            .putString("s_$h", obj.toString())
            .putBoolean("sp_$h", true)
            .apply()
    }

    fun loadNewestSessionAt(ctx: Context, scopeKey: String): String =
        prefs(ctx).getString("sn_${scopeHash(scopeKey)}", "").orEmpty()

    fun loadNotifiedMsgIds(ctx: Context, scopeKey: String): MutableMap<String, String> {
        val raw = prefs(ctx).getString("sm_${scopeHash(scopeKey)}", "").orEmpty()
        val out = LinkedHashMap<String, String>()
        if (raw.isEmpty()) return out
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    fun saveSessionWatermarks(
        ctx: Context,
        scopeKey: String,
        map: Map<String, String>,
        newestAt: String,
        notifiedMsgIds: Map<String, String>,
    ) {
        val trimmed = map.entries
            .filter { it.key.isNotEmpty() && it.value.isNotEmpty() }
            .sortedByDescending { it.value }
            .take(MAX_SESSIONS)
        val obj = JSONObject()
        trimmed.forEach { (k, v) -> obj.put(k, v) }
        val keptIds = trimmed.map { it.key }.toHashSet()
        val msgObj = JSONObject()
        notifiedMsgIds.entries
            .filter { it.key.isNotEmpty() && it.value.isNotEmpty() && (keptIds.isEmpty() || it.key in keptIds) }
            .take(MAX_SESSIONS)
            .forEach { (k, v) -> msgObj.put(k, v) }
        val h = scopeHash(scopeKey)
        prefs(ctx).edit()
            .putString("s_$h", obj.toString())
            .putString("sn_$h", newestAt)
            .putString("sm_$h", msgObj.toString())
            .putBoolean("sp_$h", true)
            .apply()
    }

    fun isInboxPrimed(ctx: Context, scopeKey: String): Boolean =
        prefs(ctx).getBoolean("ip_${scopeHash(scopeKey)}", false)

    fun loadInboxWatermark(ctx: Context, scopeKey: String): Pair<String, MutableSet<String>> {
        val p = prefs(ctx)
        val h = scopeHash(scopeKey)
        val newest = p.getString("in_$h", "").orEmpty()
        val rawIds = p.getString("ii_$h", "").orEmpty()
        val set = LinkedHashSet<String>()
        if (rawIds.isNotEmpty()) {
            runCatching {
                val arr = JSONArray(rawIds)
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i)
                    if (id.isNotEmpty()) set.add(id)
                }
            }
        }
        return newest to set
    }

    fun saveInboxWatermark(ctx: Context, scopeKey: String, newestAt: String, seenIds: Collection<String>) {
        val list = seenIds.filter { it.isNotEmpty() }
        val tail = if (list.size > MAX_INBOX_IDS) list.drop(list.size - MAX_INBOX_IDS) else list
        val arr = JSONArray()
        tail.forEach { arr.put(it) }
        val h = scopeHash(scopeKey)
        prefs(ctx).edit()
            .putString("in_$h", newestAt)
            .putString("ii_$h", arr.toString())
            .putBoolean("ip_$h", true)
            .apply()
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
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

/** 开机完成或应用覆盖安装后自动恢复后台通知监听、对账自更新卡片并在装前处于前台时无缝拉回原会话。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appCtx = context.applicationContext
        AccessRevocationManager.init(appCtx)
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (!Api(prefs).loggedIn || AccessRevocationManager.isCurrentWorkspaceBlocked(prefs)) return
        if (NotifPrefs.isNotifDesired(prefs) || prefs.getBoolean("bubble", false)) {
            runCatching { ReplyService.start(appCtx) }
            KeepAliveScheduler.schedule(appCtx)
        }
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val (_, recentCardApk) = runCatching { InstalledApkLedger.reconcileSelfUpdateFromCache(appCtx) }.getOrDefault(false to false)
            val snap = SelfUpdateReopenStore.consumeIfFresh(appCtx)
            when {
                snap != null && snap.wasForeground -> {
                    SelfUpdateReopenStore.launchReopenActivity(appCtx, snap)
                }
                snap != null && !snap.wasForeground && snap.autoUpdated && NotifPrefs.isNotifDesired(prefs) -> {
                    val appLabel = InstalledApkLedger.getInstalledAppLabel(appCtx, appCtx.packageName).ifEmpty { "Multica 助手" }
                    val appIcon = InstalledApkLedger.loadAppIconBitmap(appCtx, appCtx.packageName, roundedForNotif = true)
                    if (snap.issueId.isNotEmpty()) {
                        Notify.upgradeToAppAutoUpdated(
                            ctx = appCtx,
                            appLabel = appLabel,
                            pkg = appCtx.packageName,
                            newVersion = snap.newVersion,
                            prevVersion = snap.prevVersion,
                            senderName = snap.senderName,
                            originalDigest = snap.originalDigest,
                            appIconBitmap = appIcon,
                            issueId = snap.issueId,
                            issueTitle = snap.issueTitle,
                        )
                    } else if (snap.sessionId.isNotEmpty()) {
                        Notify.upgradeToAppAutoUpdated(
                            ctx = appCtx,
                            appLabel = appLabel,
                            pkg = appCtx.packageName,
                            newVersion = snap.newVersion,
                            prevVersion = snap.prevVersion,
                            senderName = snap.senderName,
                            originalDigest = snap.originalDigest,
                            appIconBitmap = appIcon,
                            sessionId = snap.sessionId,
                            agentId = snap.agentId,
                            sessionTitle = snap.sessionTitle,
                        )
                    }
                }
                snap == null && recentCardApk -> {
                    SelfUpdateReopenStore.launchReopenActivity(appCtx, null)
                }
            }
        }
    }
}

/** Doze 周期唤醒接收器：续订下一轮唤醒，并触发在线补拉或尝试拉活服务。 */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        AccessRevocationManager.init(appCtx)
        val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val shouldRun = Api(prefs).loggedIn &&
            !AccessRevocationManager.isCurrentWorkspaceBlocked(prefs) &&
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
        guideText = "在「应用信息 → 耗电详情 → 应用启动管理」中关闭自动管理，允许自启动与后台活动"
    ),
    XIAOMI(
        displayName = "小米 / HyperOS",
        autoStartLabel = "自启动管理",
        guideText = "请开启自启动、省电策略选无限制，并在多任务界面下拉加锁"
    ),
    OPPO_FAMILY(
        displayName = "OPPO / 一加 / 真我",
        autoStartLabel = "自启动管理",
        guideText = "开启允许自启动，并将电池管理设为允许完全后台行为"
    ),
    VIVO_FAMILY(
        displayName = "vivo / iQOO",
        autoStartLabel = "自启动与后台高耗电",
        guideText = "开启允许自启动，并将本应用加入后台高耗电白名单"
    ),
    GENERIC(
        displayName = "安卓系统",
        autoStartLabel = "后台与自启动管理",
        guideText = "在应用权限与电池管理中允许后台运行和开机自启动"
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
