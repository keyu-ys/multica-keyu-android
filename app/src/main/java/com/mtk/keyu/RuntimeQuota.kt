package com.mtk.keyu

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlin.math.roundToInt
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------- 持久化与数据聚合 ----------------

object QuotaPrefs {
    private const val KEY_FOLLOWED = "quota_followed_machines:"
    private const val KEY_ACTIVE = "quota_active_machine:"
    private const val KEY_CACHE = "quota_snapshot_cache:"

    fun loadFollowedMachines(prefs: SharedPreferences, scopeKey: String): List<String> {
        val raw = prefs.getString(KEY_FOLLOWED + scopeKey, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }.distinct()
        }.getOrDefault(emptyList())
    }

    fun saveFollowedMachines(prefs: SharedPreferences, scopeKey: String, ids: List<String>) {
        val arr = JSONArray()
        ids.distinct().forEach { arr.put(it) }
        prefs.edit().putString(KEY_FOLLOWED + scopeKey, arr.toString()).apply()
    }

    fun loadActiveMachine(prefs: SharedPreferences, scopeKey: String): String =
        prefs.getString(KEY_ACTIVE + scopeKey, "").orEmpty()

    fun saveActiveMachine(prefs: SharedPreferences, scopeKey: String, machineKey: String) {
        prefs.edit().putString(KEY_ACTIVE + scopeKey, machineKey).apply()
    }

    fun loadCachedSnapshots(prefs: SharedPreferences, scopeKey: String): Map<String, RuntimeRateLimitSnapshot> {
        val raw = prefs.getString(KEY_CACHE + scopeKey, null) ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val map = LinkedHashMap<String, RuntimeRateLimitSnapshot>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val rid = keys.next()
                val rl = root.optJSONObject(rid) ?: continue
                val wArr = rl.optJSONArray("windows")
                val windows = if (wArr != null) {
                    (0 until wArr.length()).mapNotNull { i ->
                        val w = wArr.optJSONObject(i) ?: return@mapNotNull null
                        val kind = w.optString("kind").trim()
                        if (kind.isEmpty()) return@mapNotNull null
                        val used = if (w.has("used_percent") && !w.isNull("used_percent")) {
                            w.optDouble("used_percent").takeIf { it.isFinite() }
                        } else null
                        RuntimeRateLimitWindow(
                            kind = kind,
                            usedPercent = used,
                            windowMinutes = w.optLong("window_minutes", 0L),
                            resetsAt = w.optString("resets_at").trim(),
                            status = w.optString("status").trim(),
                            group = w.optString("group").trim(),
                            label = w.optString("label").trim(),
                        )
                    }
                } else emptyList()
                val cObj = rl.optJSONObject("credits")
                val credits = if (cObj != null) {
                    RuntimeRateLimitCredits(
                        hasCredits = cObj.optBoolean("has_credits", false),
                        unlimited = cObj.optBoolean("unlimited", false),
                        balance = cObj.optString("balance").trim(),
                    )
                } else null
                map[rid] = RuntimeRateLimitSnapshot(
                    runtimeId = rid,
                    planType = rl.optString("plan_type").trim(),
                    status = rl.optString("status").trim(),
                    windows = windows,
                    credits = credits,
                    observedAt = rl.optString("observed_at").trim(),
                )
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun saveCachedSnapshots(prefs: SharedPreferences, scopeKey: String, map: Map<String, RuntimeRateLimitSnapshot>) {
        val root = JSONObject()
        map.forEach { (rid, s) ->
            val obj = JSONObject()
                .put("plan_type", s.planType)
                .put("status", s.status)
                .put("observed_at", s.observedAt)
            if (s.credits != null) {
                obj.put(
                    "credits",
                    JSONObject()
                        .put("has_credits", s.credits.hasCredits)
                        .put("unlimited", s.credits.unlimited)
                        .put("balance", s.credits.balance)
                )
            }
            val wArr = JSONArray()
            s.windows.forEach { w ->
                val wo = JSONObject()
                    .put("kind", w.kind)
                    .put("window_minutes", w.windowMinutes)
                    .put("resets_at", w.resetsAt)
                    .put("status", w.status)
                    .put("group", w.group)
                    .put("label", w.label)
                if (w.usedPercent != null) wo.put("used_percent", w.usedPercent)
                wArr.put(wo)
            }
            obj.put("windows", wArr)
            root.put(rid, obj)
        }
        prefs.edit().putString(KEY_CACHE + scopeKey, root.toString()).apply()
    }

    /** 侧边栏入口轻提示点：仅在已关注机器的缓存快照中存在未重置且余量 ≤15% 的窗口时点亮。 */
    fun hasLowCachedQuota(prefs: SharedPreferences, scopeKey: String): Boolean {
        val followed = loadFollowedMachines(prefs, scopeKey).toSet()
        if (followed.isEmpty()) return false
        val snaps = loadCachedSnapshots(prefs, scopeKey)
        val runtimes = AppState.allRuntimes()
        if (runtimes.isEmpty() || snaps.isEmpty()) return false
        val nowMs = System.currentTimeMillis()
        for (rt in runtimes) {
            if (machineKeyFor(rt) !in followed) continue
            val snap = AppState.runtimeRateLimitsCache[rt.id] ?: snaps[rt.id] ?: continue
            for (w in snap.windows) {
                val resetMs = parseEpochMs(w.resetsAt)
                val hasReset = resetMs != null && resetMs <= nowMs
                if (hasReset) continue
                val used = w.usedPercent ?: continue
                if (100.0 - used <= 15.0) return true
            }
        }
        return false
    }
}

private data class QuotaWindowView(
    val label: String,
    val remainingPct: Int,
    val hasReset: Boolean,
    val resetCaption: String,
    val shortReset: String,
    val countdown: String,
    val isLimited: Boolean,
)

private data class QuotaCreditView(
    val amountText: String,
    val unitText: String,
    val desc: String,
)

private data class QuotaChannelView(
    val key: String,
    val runtimeId: String,
    val provider: String,
    val name: String,
    val shortName: String,
    val brandTag: String,
    val observedText: String,
    val primary: QuotaWindowView?,
    val secondary: QuotaWindowView?,
    val credit: QuotaCreditView?,
    val scanning: Boolean,
)

private data class QuotaMachineView(
    val machineKey: String,
    val name: String,
    val online: Boolean,
    val isMine: Boolean,
    val summary: String,
    val runtimes: List<AgentRuntime>,
)

private fun machineKeyFor(rt: AgentRuntime): String =
    rt.daemonId.ifEmpty { rt.hostLabel.ifEmpty { rt.id } }

private fun machineDisplayName(rt: AgentRuntime): String =
    rt.hostLabel.removeSuffix(".local").ifEmpty { rt.name.ifEmpty { "运行机" } }

private fun isQuotaProvider(provider: String): Boolean =
    provider.lowercase() in setOf("codex", "claude")

private fun providerOrder(provider: String): Int = when (provider.lowercase()) {
    "codex" -> 0
    "antigravity" -> 1
    "claude" -> 2
    else -> 3
}

private fun providerDisplayName(provider: String): String = when (provider.lowercase()) {
    "codex" -> "Codex"
    "claude" -> "Claude Code"
    "antigravity" -> "Antigravity"
    else -> provider.replaceFirstChar { it.uppercase() }
}

private fun providerShortName(provider: String): String = when (provider.lowercase()) {
    "codex" -> "Codex"
    "claude" -> "Claude"
    "antigravity" -> "反重力"
    else -> provider
}

private fun providerBrandLabel(provider: String, planType: String): String {
    val cleanPlan = planType.trim().replaceFirstChar { it.uppercase() }
    val base = when (provider.lowercase()) {
        "codex" -> "OpenAI"
        "claude" -> "独立订阅"
        "antigravity" -> "Antigravity"
        else -> provider
    }
    return if (cleanPlan.isNotEmpty() && !cleanPlan.equals(base, ignoreCase = true)) "$base · $cleanPlan" else base
}

private fun parseEpochMs(iso: String): Long? {
    if (iso.isBlank()) return null
    return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
}

private fun formatCountdown(diffMs: Long): String {
    if (diffMs <= 0L) return "即将"
    val mins = (diffMs / 60_000L).coerceAtLeast(1L)
    val days = mins / (60L * 24L)
    val hrs = (mins % (60L * 24L)) / 60L
    val remMins = mins % 60L
    return when {
        days > 0 -> if (hrs > 0) "${days}天${hrs}h" else "${days}天"
        hrs > 0 -> if (remMins > 0) "${hrs}h${remMins}m" else "${hrs}h"
        else -> "${remMins}m"
    }
}

private fun formatResetCaptions(resetsAt: String, nowMs: Long): Triple<String, String, String> {
    val ms = parseEpochMs(resetsAt) ?: return Triple("未提供重置时间", "—", "")
    if (ms <= nowMs) return Triple("已过重置点", "已重置", "")
    val zdt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val date = zdt.toLocalDate()
    val hm = "%02d:%02d".format(zdt.hour, zdt.minute)
    val full = when (date) {
        today -> "今日 $hm 重置"
        today.plusDays(1) -> "明日 $hm 重置"
        else -> "%02d-%02d %s 重置".format(date.monthValue, date.dayOfMonth, hm)
    }
    val short = when (date) {
        today -> "今日 $hm"
        today.plusDays(1) -> "明日 $hm"
        else -> "%02d-%02d".format(date.monthValue, date.dayOfMonth)
    }
    return Triple(full, short, formatCountdown(ms - nowMs))
}

private fun formatObservedAgo(iso: String, nowMs: Long): String {
    val ms = parseEpochMs(iso) ?: return ""
    val diffSec = ((nowMs - ms) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "刚刚"
        diffSec < 3600 -> "${diffSec / 60} 分钟前"
        diffSec < 86400 -> "${diffSec / 3600} 小时前"
        else -> "${diffSec / 86400} 天前"
    }
}

private fun buildWindowView(w: RuntimeRateLimitWindow, defaultLabel: String, nowMs: Long): QuotaWindowView? {
    val resetMs = parseEpochMs(w.resetsAt)
    val hasReset = resetMs != null && resetMs <= nowMs
    val used = w.usedPercent
    if (!hasReset && used == null) return null
    val rem = if (hasReset) 100 else (100.0 - (used ?: 0.0)).roundToInt().coerceIn(0, 100)
    val isLimited = !hasReset && (w.status == "rejected" || rem <= 0)
    val (fullRst, shortRst, cd) = formatResetCaptions(w.resetsAt, nowMs)
    val lbl = w.label.ifEmpty { defaultLabel }
    return QuotaWindowView(
        label = lbl,
        remainingPct = rem,
        hasReset = hasReset,
        resetCaption = fullRst,
        shortReset = shortRst,
        countdown = cd,
        isLimited = isLimited,
    )
}

private fun buildCreditView(c: RuntimeRateLimitCredits?): QuotaCreditView? {
    if (c == null) return null
    if (c.unlimited) return QuotaCreditView("无限", "", "当前账号无额度上限")
    if (!c.hasCredits && c.balance.isBlank()) return null
    val rawBal = c.balance.trim()
    if (rawBal.isEmpty()) return null
    val num = rawBal.toDoubleOrNull()
    val formatted = when {
        num == null -> rawBal
        num >= 1.0 && num == num.toLong().toDouble() -> DecimalFormat("#,###").format(num.toLong())
        else -> DecimalFormat("#,##0.##").format(num)
    }
    return QuotaCreditView(
        amountText = formatted,
        unitText = "credits",
        desc = "耗尽自动兜底",
    )
}

private fun buildChannelsForMachine(
    machine: QuotaMachineView,
    snapshots: Map<String, RuntimeRateLimitSnapshot>,
    scanningRuntimeIds: Set<String>,
    nowMs: Long,
): List<QuotaChannelView> {
    val sortedRts = machine.runtimes
        .filter { isQuotaProvider(it.provider) || snapshots[it.id] != null }
        .sortedWith(compareBy({ providerOrder(it.provider) }, { it.name }))

    val out = mutableListOf<QuotaChannelView>()
    for (rt in sortedRts) {
        val snap = snapshots[rt.id]
        val isScan = rt.id in scanningRuntimeIds
        val observedText = if (snap != null) {
            formatObservedAgo(snap.observedAt, nowMs).ifEmpty { if (rt.isOnline) "已同步" else "离线缓存" }
        } else {
            if (rt.isOnline) "待任务上报" else "离线"
        }

        if (snap == null || snap.windows.isEmpty()) {
            out += QuotaChannelView(
                key = rt.id,
                runtimeId = rt.id,
                provider = rt.provider,
                name = providerDisplayName(rt.provider),
                shortName = providerShortName(rt.provider),
                brandTag = providerBrandLabel(rt.provider, snap?.planType.orEmpty()),
                observedText = observedText,
                primary = null,
                secondary = null,
                credit = buildCreditView(snap?.credits),
                scanning = isScan,
            )
            continue
        }

        val distinctGroups = snap.windows.map { it.group }.filter { it.isNotEmpty() }.distinct()
        val grouped = if (distinctGroups.size > 1) {
            distinctGroups.map { g -> g to snap.windows.filter { it.group == g } }
        } else {
            listOf("" to snap.windows)
        }

        grouped.forEachIndexed { idx, (grp, wins) ->
            val shortRaw = wins.firstOrNull { it.kind == "session" || (it.windowMinutes in 1L..720L) }
            val longRaw = wins.firstOrNull { it.kind.startsWith("weekly") || it.windowMinutes >= 1440L }
            val fallbackA = wins.firstOrNull()
            val fallbackB = wins.drop(1).firstOrNull()

            val shortView = (shortRaw ?: if (longRaw == null) fallbackA else null)
                ?.let { buildWindowView(it, "5 小时", nowMs) }
            val longView = (longRaw ?: if (shortRaw != null) null else fallbackB)
                ?.let { buildWindowView(it, "7 天", nowMs) }

            val primary = longView ?: shortView
            val secondary = if (longView != null && shortView != null) shortView else null

            val chName = if (grp.isNotEmpty()) grp else providerDisplayName(rt.provider)
            val chShort = if (grp.isNotEmpty()) grp.take(7) else providerShortName(rt.provider)
            out += QuotaChannelView(
                key = if (grp.isNotEmpty()) "${rt.id}:$grp" else rt.id,
                runtimeId = rt.id,
                provider = rt.provider,
                name = chName,
                shortName = chShort,
                brandTag = providerBrandLabel(rt.provider, snap.planType),
                observedText = observedText,
                primary = primary,
                secondary = secondary,
                credit = if (idx == 0) buildCreditView(snap.credits) else null,
                scanning = isScan,
            )
        }
    }
    return out
}

// ---------------- 主页面 ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuntimeQuotaScreen(
    api: Api,
    prefs: SharedPreferences,
    onBack: () -> Unit,
    onAuthExpired: () -> Unit,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }
    val myId = remember { prefs.getString("user_id", "").orEmpty().trim() }

    val rtsVer = AppState.runtimesVersion.intValue
    val agentsVer = AppState.agentsVersion.intValue

    var followedKeys by remember(scopeKey) { mutableStateOf(QuotaPrefs.loadFollowedMachines(prefs, scopeKey)) }
    var activeKey by remember(scopeKey) { mutableStateOf(QuotaPrefs.loadActiveMachine(prefs, scopeKey)) }
    var activeChannelKey by remember { mutableStateOf("") }
    var sheetOpen by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var lastAutoFetchAt by remember { mutableLongStateOf(0L) }
    var sloshTrigger by remember { mutableIntStateOf(0) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var quotaTab by remember { mutableStateOf("quota") }
    var usageRows by remember(scopeKey) { mutableStateOf<List<RuntimeUsageRow>>(emptyList()) }
    var usageLoading by remember { mutableStateOf(false) }
    var usageFetchedAt by remember { mutableLongStateOf(0L) }
    var perfSort by remember { mutableStateOf("tok") }
    var perfTick by remember { mutableIntStateOf(0) }

    val snapshots = remember(scopeKey) {
        mutableStateMapOf<String, RuntimeRateLimitSnapshot>().apply {
            putAll(QuotaPrefs.loadCachedSnapshots(prefs, scopeKey))
            putAll(AppState.runtimeRateLimitsCache)
        }
    }
    var scanningRuntimeIds by remember { mutableStateOf(emptySet<String>()) }

    // 传感器倾角：重力感应驱动液面晃动，离屏自动注销零耗电
    var sensorTilt by remember { mutableFloatStateOf(0f) }
    DisposableEffect(ctx) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            private var filtered = 0f
            override fun onSensorChanged(ev: SensorEvent) {
                val raw = (ev.values.getOrNull(0) ?: 0f) / 9.81f
                val clamped = (-raw).coerceIn(-0.42f, 0.42f)
                filtered = filtered * 0.84f + clamped * 0.16f
                sensorTilt = filtered
            }
            override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
        }
        if (sm != null && sensor != null) {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose {
            if (sm != null) sm.unregisterListener(listener)
        }
    }

    // 持续帧循环推进波浪与气泡物理时间
    var animTime by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    animTime += dt
                }
                lastNs = ns
            }
        }
    }

    // 聚合同机器下的 Runtime
    val allMachines = remember(rtsVer, agentsVer, myId, snapshots.size) {
        val myAgentRuntimeIds = AppState.allAgents()
            .filter { it.isOwner && it.runtimeId.isNotEmpty() }
            .map { it.runtimeId }
            .toSet()
        AppState.allRuntimes()
            .filter { it.canUse }
            .groupBy { machineKeyFor(it) }
            .mapNotNull { (mKey, rts) ->
                val quotaRts = rts.filter { isQuotaProvider(it.provider) || snapshots[it.id] != null || AppState.runtimeRateLimitsCache[it.id] != null }
                if (quotaRts.isEmpty()) return@mapNotNull null
                val online = quotaRts.any { it.isOnline }
                val isMine = quotaRts.any { it.ownerId == myId || it.id in myAgentRuntimeIds }
                val names = quotaRts
                    .sortedBy { providerOrder(it.provider) }
                    .map { providerShortName(it.provider) }
                    .distinct()
                    .joinToString(" · ")
                QuotaMachineView(
                    machineKey = mKey,
                    name = machineDisplayName(quotaRts.first()),
                    online = online,
                    isMine = isMine,
                    summary = if (online) names else "$names · 离线",
                    runtimes = quotaRts,
                )
            }
            .sortedWith(compareByDescending<QuotaMachineView> { it.isMine }.thenByDescending { it.online }.thenBy { it.name })
    }

    val followedMachines = remember(allMachines, followedKeys) {
        val map = allMachines.associateBy { it.machineKey }
        followedKeys.mapNotNull { map[it] }
    }
    val currentMachine = remember(followedMachines, activeKey) {
        followedMachines.firstOrNull { it.machineKey == activeKey } ?: followedMachines.firstOrNull()
    }

    LaunchedEffect(currentMachine?.machineKey) {
        val mk = currentMachine?.machineKey.orEmpty()
        if (mk.isNotEmpty() && mk != activeKey) {
            activeKey = mk
            QuotaPrefs.saveActiveMachine(prefs, scopeKey, mk)
        }
    }

    fun refreshMachine(targetMachine: QuotaMachineView?, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAutoFetchAt < 15_000L) return
        if (refreshing) return
        lastAutoFetchAt = now
        refreshing = true
        val targetIds = targetMachine?.runtimes?.map { it.id }?.toSet().orEmpty()
        scanningRuntimeIds = targetIds
        if (targetIds.isNotEmpty()) sloshTrigger++

        scope.launch {
            try {
                io { api.runtimes() }.onFailure { e ->
                    if (e is AuthExpired) onAuthExpired()
                }
                val m = targetMachine ?: currentMachine
                if (m != null) {
                    val rts = m.runtimes.filter { isQuotaProvider(it.provider) || snapshots[it.id] != null }
                    coroutineScope {
                        rts.mapIndexed { idx, rt ->
                            async(Dispatchers.IO) {
                                // 错峰回传产生“逐支注液”的清晰节奏感
                                val t0 = System.currentTimeMillis()
                                val res = runCatching { api.runtimeRateLimits(rt.id) }
                                val wait = (420L + idx * 240L) - (System.currentTimeMillis() - t0)
                                if (wait > 0) delay(wait)
                                res.onSuccess { snap ->
                                    if (snap != null) snapshots[rt.id] = snap
                                }
                                scanningRuntimeIds = scanningRuntimeIds - rt.id
                            }
                        }.awaitAll()
                    }
                    io { QuotaPrefs.saveCachedSnapshots(prefs, scopeKey, snapshots.toMap()) }
                    nowMs = System.currentTimeMillis()
                    sloshTrigger++
                    view.tickHaptic()
                }
            } finally {
                scanningRuntimeIds = emptySet()
                refreshing = false
            }
        }
    }

    fun refreshPerfUsage(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && usageRows.isNotEmpty() && now - usageFetchedAt < 30_000L) {
            perfTick++
            return
        }
        if (usageLoading) return
        usageLoading = true
        scope.launch {
            try {
                if (AppState.allRuntimes().isEmpty()) {
                    io { api.runtimes() }.onFailure { e -> if (e is AuthExpired) onAuthExpired() }
                }
                val myAgentRtIds = AppState.allAgents()
                    .filter { it.isOwner && it.runtimeId.isNotEmpty() }
                    .map { it.runtimeId }
                    .toSet()
                val candidates = AppState.allRuntimes().filter { it.canUse }
                val mine = candidates.filter { it.ownerId == myId || it.id in myAgentRtIds }
                val targetRts = (if (mine.isNotEmpty()) mine else candidates).distinctBy { it.id }
                val collected = coroutineScope {
                    targetRts.map { rt ->
                        async(Dispatchers.IO) { api.runtimeUsage(rt.id, days = 7) }
                    }.awaitAll().flatten()
                }
                usageRows = collected
                usageFetchedAt = System.currentTimeMillis()
                perfTick++
            } finally {
                usageLoading = false
            }
        }
    }

    // 进页面自动同步（先 0ms 展示缓存，再拉一次服务端最新列表与快照）
    LaunchedEffect(scopeKey) {
        refreshMachine(currentMachine, force = false)
    }
    LaunchedEffect(quotaTab, scopeKey) {
        if (quotaTab == "perf") refreshPerfUsage(force = false)
    }

    val channels = remember(currentMachine, snapshots.toMap(), scanningRuntimeIds, nowMs) {
        if (currentMachine == null) emptyList()
        else buildChannelsForMachine(currentMachine, snapshots, scanningRuntimeIds, nowMs)
    }
    val currentChannel = remember(channels, activeChannelKey) {
        channels.firstOrNull { it.key == activeChannelKey } ?: channels.firstOrNull()
    }
    LaunchedEffect(currentChannel?.key) {
        val ck = currentChannel?.key.orEmpty()
        if (ck.isNotEmpty() && ck != activeChannelKey) activeChannelKey = ck
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color.White, Color(0xFFF7F9FE), Color(0xFFF2F5FB))
                )
            )
            .systemBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            // 极简 3 元素顶栏（去圆框回归裸图标与整洁一体）
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
                }

                if (quotaTab == "perf") {
                    Text(
                        "额度",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                    )
                    IconButton(
                        enabled = !usageLoading,
                        onClick = {
                            view.tickHaptic()
                            refreshPerfUsage(force = true)
                        }
                    ) {
                        if (usageLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Brand.Navy
                            )
                        } else {
                            Icon(Icons.Default.Refresh, "刷新", tint = Brand.InkSoft)
                        }
                    }
                } else if (currentMachine == null) {
                    Text(
                        "额度",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                    )
                    Spacer(Modifier.size(48.dp))
                } else {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .clickable {
                                view.tickHaptic()
                                sheetOpen = true
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .size(6.5.dp)
                                .clip(CircleShape)
                                .background(if (currentMachine.online) Brand.Success else Brand.BorderStrong)
                        )
                        Text(
                            currentMachine.name,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(Dp.Unspecified)
                        )
                        if (followedMachines.size > 1) {
                            Text(
                                "${followedMachines.size}台",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Muted,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Brand.LavenderSoft)
                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                style = TextStyle(fontFeatureSettings = "tnum", platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                        Text("▾", fontSize = 12.sp, color = Brand.Muted)
                    }

                    IconButton(
                        enabled = !refreshing,
                        onClick = {
                            view.tickHaptic()
                            refreshMachine(currentMachine, force = true)
                        }
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Brand.Navy
                            )
                        } else {
                            Icon(Icons.Default.Refresh, "刷新", tint = Brand.InkSoft)
                        }
                    }
                }
            }

            // 极简二段切换：剩余额度 | 速度与缓存
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 4.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEDF0F7))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                listOf("quota" to "剩余额度", "perf" to "速度与缓存").forEach { (key, label) ->
                    val active = quotaTab == key
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .then(
                                if (active) Modifier.shadow(1.5.dp, CircleShape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)).background(Color.White)
                                else Modifier
                            )
                            .clickable {
                                if (quotaTab != key) {
                                    view.tickHaptic()
                                    quotaTab = key
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) Brand.Ink else Brand.Muted,
                        )
                    }
                }
            }

            if (quotaTab == "perf") {
                val localSummaries = remember(perfTick, scopeKey) { LocalStore.loadModelPerfSummaries(days = 7) }
                ModelPerfLedgerView(
                    usageRows = usageRows,
                    localSummaries = localSummaries,
                    loading = usageLoading,
                    sortKey = perfSort,
                    onSortChange = {
                        view.tickHaptic()
                        perfSort = it
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else if (currentMachine == null) {
                // 空态：默认未关注任何机器，自由按需添加
                EmptyQuotaStage(
                    animTime = animTime,
                    sensorTilt = sensorTilt,
                    onChooseMachine = {
                        view.tickHaptic()
                        sheetOpen = true
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else if (currentChannel != null) {
                // 主舞台（支持左右横滑切换渠道）
                var dragAccum by remember { mutableFloatStateOf(0f) }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(channels, currentChannel.key) {
                            detectHorizontalDragGestures(
                                onDragStart = { dragAccum = 0f },
                                onHorizontalDrag = { _, delta -> dragAccum += delta },
                                onDragEnd = {
                                    if (channels.size > 1 && abs(dragAccum) > 70f) {
                                        val curIdx = channels.indexOfFirst { it.key == currentChannel.key }.coerceAtLeast(0)
                                        val nextIdx = if (dragAccum < 0f) (curIdx + 1) % channels.size
                                        else (curIdx - 1 + channels.size) % channels.size
                                        activeChannelKey = channels[nextIdx].key
                                        sloshTrigger++
                                        view.tickHaptic()
                                    }
                                    dragAccum = 0f
                                }
                            )
                        }
                        .padding(horizontal = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Top
                ) {
                    Spacer(Modifier.height(10.dp))
                    // L2 渠道标题 + L3 同步时间（紧贴顶栏下方，消灭顶部大块留白）
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                currentChannel.name,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Brand.Ink,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                currentChannel.brandTag,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF9098AB),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        if (currentChannel.scanning) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(bottom = 2.dp)
                            ) {
                                SamplingEqualizer(animTime)
                                Text("同步中", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Brand.Navy)
                            }
                        } else {
                            Text(
                                currentChannel.observedText,
                                fontSize = 11.sp,
                                color = Color(0xFF9098AB),
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                    }

                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.weight(0.55f))

                        val pri = currentChannel.primary
                        val sec = currentChannel.secondary

                        if (pri == null && !currentChannel.scanning) {
                            // 暂无快照态：纯净玻璃舱 + 说明
                            LiquidVesselCanvas(
                                targetFraction = 0.08f,
                                displayText = "—",
                                isLow = false,
                                isScanning = false,
                                isSecondary = false,
                                ceilingFraction = null,
                                animTime = animTime,
                                sensorTilt = sensorTilt,
                                sloshTrigger = sloshTrigger,
                                onTap = {
                                    sloshTrigger++
                                    view.tickHaptic()
                                },
                                modifier = Modifier.width(204.dp).height(198.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("暂无额度快照", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.InkSoft)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "该运行机在执行过一次任务后会自动上报最新额度",
                                fontSize = 11.5.sp,
                                color = Brand.Muted,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            val hasDual = sec != null
                            val mainTarget = when {
                                currentChannel.scanning -> 0.48f
                                pri == null -> 0.08f
                                else -> (pri.remainingPct / 100f).coerceIn(0.035f, 1f)
                            }
                            val secTarget = when {
                                sec == null -> 0f
                                currentChannel.scanning -> 0.48f
                                else -> (sec.remainingPct / 100f).coerceIn(0.05f, 1f)
                            }
                            val ceilingFraction = if (
                                !currentChannel.scanning &&
                                pri != null && sec != null &&
                                !pri.hasReset && !sec.hasReset &&
                                pri.remainingPct < sec.remainingPct
                            ) (pri.remainingPct / 100f).coerceIn(0.05f, 0.96f) else null

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    LiquidVesselCanvas(
                                        targetFraction = mainTarget,
                                        displayText = if (currentChannel.scanning) "···" else "${pri?.remainingPct ?: 0}%",
                                        isLow = !currentChannel.scanning && (pri?.remainingPct ?: 100) <= 15,
                                        isScanning = currentChannel.scanning,
                                        isSecondary = false,
                                        ceilingFraction = null,
                                        animTime = animTime,
                                        sensorTilt = sensorTilt,
                                        sloshTrigger = sloshTrigger,
                                        onTap = {
                                            sloshTrigger++
                                            view.tickHaptic()
                                        },
                                        modifier = Modifier
                                            .width(if (hasDual) 168.dp else 216.dp)
                                            .height(204.dp)
                                    )
                                    Spacer(Modifier.height(9.dp))
                                    Text(
                                        pri?.label ?: "主窗口",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Brand.InkSoft
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        if (currentChannel.scanning) "读取最新快照…" else (pri?.resetCaption.orEmpty()),
                                        fontSize = 11.sp,
                                        fontWeight = if (pri?.hasReset == true) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (pri?.hasReset == true) Brand.Navy else Color(0xFF8C94A8)
                                    )
                                }

                                if (sec != null) {
                                    // 7 天主池（左） -> 5 小时即时窗（右） 的可视化虹吸连通导管
                                    SiphonConduitCanvas(
                                        animTime = animTime,
                                        isScanning = currentChannel.scanning,
                                        isConstrained = pri != null && !pri.hasReset && pri.remainingPct <= 15,
                                        modifier = Modifier
                                            .width(28.dp)
                                            .height(116.dp)
                                            .padding(bottom = 52.dp)
                                    )

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        LiquidVesselCanvas(
                                            targetFraction = secTarget,
                                            displayText = if (currentChannel.scanning) "··" else "${sec.remainingPct}%",
                                            isLow = !currentChannel.scanning && sec.remainingPct <= 15,
                                            isScanning = currentChannel.scanning,
                                            isSecondary = true,
                                            ceilingFraction = ceilingFraction,
                                            animTime = animTime,
                                            sensorTilt = sensorTilt,
                                            sloshTrigger = sloshTrigger,
                                            onTap = {
                                                sloshTrigger++
                                                view.tickHaptic()
                                            },
                                            modifier = Modifier.width(88.dp).height(160.dp)
                                        )
                                        Spacer(Modifier.height(9.dp))
                                        Text(
                                            sec.label,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Brand.InkSoft
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            if (currentChannel.scanning) "—" else sec.shortReset,
                                            fontSize = 11.sp,
                                            fontWeight = if (sec.hasReset) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (sec.hasReset) Brand.Navy else Color(0xFF8C94A8)
                                        )
                                    }
                                }
                            }

                            // 7 天总池与 5 小时短期窗重置关系胶囊（仅双窗口时显现）
                            if (pri != null && sec != null && !currentChannel.scanning) {
                                val relDanger = (!pri.hasReset && pri.remainingPct <= 15) || (!sec.hasReset && sec.remainingPct <= 15)
                                val relText = when {
                                    !pri.hasReset && pri.remainingPct == 0 ->
                                        "7 天总池已耗尽 · 需等 ${pri.shortReset} 重置"
                                    !pri.hasReset && pri.remainingPct <= 15 ->
                                        "7 天总池偏紧（余 ${pri.remainingPct}%）· ${pri.shortReset} 重置"
                                    !sec.hasReset && sec.remainingPct == 0 ->
                                        "5 小时窗已满载 · ${sec.countdown.ifEmpty { sec.shortReset }}后回血"
                                    !sec.hasReset && sec.remainingPct <= 15 ->
                                        "5 小时窗偏紧 · ${sec.countdown.ifEmpty { sec.shortReset }}后回血"
                                    sec.hasReset ->
                                        "5 小时窗已重置 · 由 7 天总池（余 ${pri.remainingPct}%）供能"
                                    sec.countdown.isNotEmpty() ->
                                        "7 天总池供能 · 5 小时窗 ${sec.countdown}后重置"
                                    else ->
                                        "7 天总池余 ${pri.remainingPct}% · 5 小时窗 ${sec.shortReset} 重置"
                                }
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    relText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (relDanger) Brand.Danger else Color(0xFF39487A),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (relDanger) Color(0xFFFEF2F2) else Color(0xFFEDF1FB))
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // 磁吸深靛实体充值卡（有余额才显现，无卡不占位）
                        currentChannel.credit?.let { cr ->
                            Spacer(Modifier.height(16.dp))
                            MagneticReserveCard(cr = cr, animTime = animTime)
                        }

                        Spacer(Modifier.weight(1f))
                    }
                }

                // 底部迷你试管架（一眼扫完本机全部渠道）
                if (channels.isNotEmpty()) {
                    MiniVesselDock(
                        channels = channels,
                        selectedKey = currentChannel.key,
                        onSelect = { ch ->
                            activeChannelKey = ch.key
                            sloshTrigger++
                            view.tickHaptic()
                        }
                    )
                }
            }
        }
    }

    if (sheetOpen) {
        FollowedMachineSheet(
            machines = allMachines,
            followedKeys = followedKeys,
            activeMachineKey = currentMachine?.machineKey.orEmpty(),
            onSelectMachine = { m ->
                activeKey = m.machineKey
                QuotaPrefs.saveActiveMachine(prefs, scopeKey, m.machineKey)
                activeChannelKey = ""
                sheetOpen = false
                sloshTrigger++
                view.tickHaptic()
            },
            onFollowMachine = { m ->
                val next = (followedKeys + m.machineKey).distinct()
                followedKeys = next
                QuotaPrefs.saveFollowedMachines(prefs, scopeKey, next)
                activeKey = m.machineKey
                QuotaPrefs.saveActiveMachine(prefs, scopeKey, m.machineKey)
                activeChannelKey = ""
                sheetOpen = false
                view.tickHaptic()
                refreshMachine(m, force = true)
            },
            onRemoveMachine = { m ->
                val next = followedKeys.filterNot { it == m.machineKey }
                followedKeys = next
                QuotaPrefs.saveFollowedMachines(prefs, scopeKey, next)
                if (activeKey == m.machineKey) {
                    activeKey = next.firstOrNull().orEmpty()
                    QuotaPrefs.saveActiveMachine(prefs, scopeKey, activeKey)
                }
                view.tickHaptic()
            },
            onDismiss = { sheetOpen = false }
        )
    }
}

// ---------------- 空态舞台 ----------------

@Composable
private fun EmptyQuotaStage(
    animTime: Float,
    sensorTilt: Float,
    onChooseMachine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 30.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LiquidVesselCanvas(
            targetFraction = 0.24f + sin(animTime * 1.1f) * 0.03f,
            displayText = "+",
            isLow = false,
            isScanning = false,
            isSecondary = false,
            ceilingFraction = null,
            animTime = animTime,
            sensorTilt = sensorTilt,
            sloshTrigger = 0,
            onTap = onChooseMachine,
            modifier = Modifier.width(114.dp).height(138.dp)
        )
        Spacer(Modifier.height(22.dp))
        Text(
            "添加一台关注的运行机",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Brand.Ink,
            letterSpacing = (-0.3).sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "选一台常用电脑查看剩余额度。多台机器若共用同一账号，只需添加一台。",
            fontSize = 13.sp,
            color = Brand.Muted,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(26.dp))
        Box(
            Modifier
                .height(46.dp)
                .shadow(8.dp, CircleShape, ambientColor = Brand.PrimaryActionAmbient, spotColor = Brand.PrimaryActionSpot)
                .clip(CircleShape)
                .background(Brand.PrimaryActionBrush)
                .clickable(onClick = onChooseMachine)
                .padding(horizontal = 26.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("+ 选择运行机", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
    }
}

// ---------------- Compose Canvas 物理液态能量舱 ----------------

private data class VesselBubble(val xFrac: Float, val phase: Float, val radiusDp: Float, val speed: Float)

@Composable
private fun LiquidVesselCanvas(
    targetFraction: Float,
    displayText: String,
    isLow: Boolean,
    isScanning: Boolean,
    isSecondary: Boolean,
    ceilingFraction: Float?,
    animTime: Float,
    sensorTilt: Float,
    sloshTrigger: Int,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val levelAnim = remember { Animatable(targetFraction) }
    val sloshAnim = remember { Animatable(1f) }
    val kickAnim = remember { Animatable(0f) }

    LaunchedEffect(targetFraction) {
        levelAnim.animateTo(
            targetValue = targetFraction,
            animationSpec = spring(dampingRatio = 0.68f, stiffness = 210f)
        )
    }

    LaunchedEffect(sloshTrigger) {
        if (sloshTrigger > 0) {
            launch {
                kickAnim.snapTo(if (sloshTrigger % 2 == 0) 0.24f else -0.24f)
                kickAnim.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 140f))
            }
            launch {
                sloshAnim.snapTo(2.3f)
                sloshAnim.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 90f))
            }
        }
    }

    val bubbles = remember {
        listOf(
            VesselBubble(0.22f, 0.10f, 3.4f, 0.14f),
            VesselBubble(0.41f, 0.42f, 2.2f, 0.19f),
            VesselBubble(0.58f, 0.74f, 3.0f, 0.16f),
            VesselBubble(0.76f, 0.28f, 2.5f, 0.21f),
            VesselBubble(0.33f, 0.85f, 1.9f, 0.24f),
            VesselBubble(0.67f, 0.53f, 2.8f, 0.15f),
            VesselBubble(0.50f, 0.18f, 3.6f, 0.13f),
        )
    }

    val fontSize = if (isSecondary) 20.sp else 40.sp
    val textLayout = remember(displayText, fontSize) {
        textMeasurer.measure(
            text = displayText,
            style = TextStyle(
                fontSize = fontSize,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = if (isSecondary) (-0.4).sp else (-1.2).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )
    }

    val waveSpeed = if (isScanning) 5.2f else 2.2f
    val phase = animTime * waveSpeed
    val cornerRadiusDp = if (isSecondary) 28.dp else 42.dp

    Canvas(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(cornerRadiusDp),
                ambientColor = if (isLow) Color(0x28D63B30) else Color(0x1E182144),
                spotColor = if (isLow) Color(0x32D63B30) else Color(0x24182144),
            )
            .clip(RoundedCornerShape(cornerRadiusDp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap
            )
    ) {
        val w = size.width
        val h = size.height
        val pad = 1.5.dp.toPx()
        val rx = w - pad * 2f
        val ry = h - pad * 2f
        val radPx = cornerRadiusDp.toPx()
        val lvl = levelAnim.value.coerceIn(0.02f, 1f)
        val baseY = pad + ry * (1f - lvl)
        val edgeDamp = ((1f - lvl) / 0.06f).coerceIn(0.25f, 1f)
        val amp = (if (isScanning) 6.5.dp.toPx() else 3.2.dp.toPx()) * sloshAnim.value * edgeDamp
        val totalTilt = (sensorTilt + kickAnim.value).coerceIn(-0.48f, 0.48f)
        val slopePx = totalTilt * (if (isSecondary) 18.dp.toPx() else 34.dp.toPx())

        val vesselPath = Path().apply {
            addRoundRect(RoundRect(Rect(pad, pad, w - pad, h - pad), CornerRadius(radPx, radPx)))
        }

        // 玻璃腔体背景
        drawRect(
            brush = Brush.verticalGradient(listOf(Color(0xFFFAFBFF), Color(0xFFEEF2FA))),
            size = size
        )

        val textTopLeft = Offset(
            x = (w - textLayout.size.width) / 2f,
            y = pad + ry * 0.43f - textLayout.size.height / 2f
        )

        // 1. 水上数字（深靛 / 珊瑚红）
        val aboveColor = when {
            isScanning -> Color(0xFF4C5E96)
            isLow -> Brand.Danger
            else -> Color(0xFF151C36)
        }
        drawText(textLayoutResult = textLayout, color = aboveColor, topLeft = textTopLeft)

        val inset = if (isSecondary) 10.dp.toPx() else 14.dp.toPx()
        // 2. 7 天总池上限参考虚线（当 7 天余量 < 5 小时余量时在副舱标出）
        if (ceilingFraction != null) {
            val cy = pad + ry * (1f - ceilingFraction)
            drawLine(
                color = Color(0x661B2550),
                start = Offset(pad + inset, cy),
                end = Offset(w - pad - inset, cy),
                strokeWidth = 1.1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        }

        // 3. 后浪景深层
        val backPath = Path().apply {
            moveTo(pad, h)
            var x = pad
            val step = 6f
            while (x <= w - pad + step) {
                val cx = x.coerceAtMost(w - pad)
                val nx = (cx - w / 2f) / (rx / 2f)
                val y = baseY + nx * slopePx * 0.72f + sin(nx * 2.5f - phase * 0.85f + 1.2f) * (amp * 0.72f) - 3.dp.toPx()
                lineTo(cx, y)
                x += step
            }
            lineTo(w - pad, h)
            close()
        }
        val backColor = when {
            isScanning -> Color(0x56829CE8)
            isLow -> Color(0x52F0766C)
            else -> Color(0x4D748EE0)
        }
        drawPath(backPath, color = backColor)

        // 4. 前浪主液面 + 水下实时纯白反色大数字
        val frontPath = Path().apply {
            moveTo(pad, h)
            var x = pad
            val step = 5f
            while (x <= w - pad + step) {
                val cx = x.coerceAtMost(w - pad)
                val nx = (cx - w / 2f) / (rx / 2f)
                val y = baseY + nx * slopePx + sin(nx * 2.7f + phase) * amp
                lineTo(cx, y)
                x += step
            }
            lineTo(w - pad, h)
            close()
        }

        val liqBrush = when {
            isScanning -> Brush.verticalGradient(listOf(Color(0xFF7893E4), Color(0xFF2B3D7E)), startY = baseY - 12f, endY = h)
            isLow -> Brush.verticalGradient(listOf(Color(0xFFF26B5E), Color(0xFFC93228)), startY = baseY - 12f, endY = h)
            isSecondary -> Brush.verticalGradient(listOf(Color(0xFF6B82CE), Color(0xFF2A3B7A)), startY = baseY - 12f, endY = h)
            else -> Brush.verticalGradient(
                0f to Color(0xFF465EB2),
                0.45f to Color(0xFF253573),
                1f to Color(0xFF141D40),
                startY = baseY - 12f,
                endY = h
            )
        }

        clipPath(frontPath) {
            drawRect(brush = liqBrush, size = size)

            // 微气泡
            val bCount = if (isScanning) bubbles.size else if (isSecondary) 3 else 5
            val bMul = if (isScanning) 2.5f else 0.7f
            for (i in 0 until bCount) {
                val b = bubbles[i]
                val prog = (b.phase + animTime * b.speed * bMul) % 1f
                val bx = pad + 10.dp.toPx() + b.xFrac * (rx - 20.dp.toPx())
                val span = (h - baseY - 10.dp.toPx()).coerceAtLeast(12f)
                val by = baseY + 6.dp.toPx() + (1f - prog) * span
                drawCircle(
                    color = Color.White.copy(alpha = if (isScanning) 0.42f else 0.18f),
                    radius = (if (isSecondary) b.radiusDp * 0.65f else b.radiusDp).dp.toPx(),
                    center = Offset(bx, by)
                )
            }

            // 液面下纯白反色数字
            drawText(textLayoutResult = textLayout, color = Color.White, topLeft = textTopLeft)
        }

        // 5. 表面张力高光弯月线
        val rimPath = Path().apply {
            var x = pad
            val step = 5f
            var started = false
            while (x <= w - pad + step) {
                val cx = x.coerceAtMost(w - pad)
                val nx = (cx - w / 2f) / (rx / 2f)
                val y = baseY + nx * slopePx + sin(nx * 2.7f + phase) * amp
                if (!started) { moveTo(cx, y); started = true } else lineTo(cx, y)
                x += step
            }
        }
        drawPath(rimPath, color = Color.White.copy(alpha = 0.56f), style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round))

        // 6. 右侧玻璃丝印刻度（仅主舱）
        if (!isSecondary) {
            listOf(0.25f, 0.50f, 0.75f).forEach { f ->
                val sy = pad + ry * f
                drawLine(
                    color = Color(0x241B2550),
                    start = Offset(w - pad - 12.dp.toPx(), sy),
                    end = Offset(w - pad - 5.dp.toPx(), sy),
                    strokeWidth = 1.dp.toPx()
                )
            }
        }

        // 7. 左侧弧面高光
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(Color.White.copy(alpha = 0.52f), Color.White.copy(alpha = 0.12f), Color.Transparent),
                startX = pad + 4.dp.toPx(),
                endX = pad + 24.dp.toPx()
            ),
            topLeft = Offset(pad + 4.dp.toPx(), pad + 10.dp.toPx()),
            size = Size(20.dp.toPx(), ry - 20.dp.toPx())
        )

        // 8. 玻璃外框描边
        drawPath(
            path = vesselPath,
            color = if (isLow) Color(0x38D63B30) else Color(0x181B2550),
            style = Stroke(width = 1.2.dp.toPx())
        )
    }
}

// ---------------- 7 天 -> 5 小时 虹吸连通导管 ----------------

@Composable
private fun SiphonConduitCanvas(
    animTime: Float,
    isScanning: Boolean,
    isConstrained: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val yLeft = h * 0.58f
        val yRight = h * 0.42f
        val p = Path().apply {
            moveTo(0f, yLeft)
            cubicTo(w * 0.38f, yLeft, w * 0.62f, yRight, w, yRight)
        }
        // 玻璃导管底影
        drawPath(
            path = p,
            color = if (isConstrained) Color(0x26D63B30) else Color(0x242B3D7E),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
        )
        // 内芯液流线
        drawPath(
            path = p,
            color = if (isConstrained) Color(0x70D63B30) else Color(0x66394E99),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
        // 由左（7 天主池）向右（5 小时短期窗）流动的脉冲能量珠
        val speed = if (isScanning) 1.6f else 0.55f
        val t = (animTime * speed) % 1f
        val omt = 1f - t
        val bx = 3f * omt * omt * t * (w * 0.38f) +
            3f * omt * t * t * (w * 0.62f) +
            t * t * t * w
        val by = omt * omt * omt * yLeft +
            3f * omt * omt * t * yLeft +
            3f * omt * t * t * yRight +
            t * t * t * yRight
        drawCircle(
            color = if (isConstrained) Brand.Danger else Brand.Navy,
            radius = 2.8.dp.toPx(),
            center = Offset(bx, by)
        )
    }
}

// ---------------- 磁吸深靛实体充值卡 ----------------

@Composable
private fun MagneticReserveCard(
    cr: QuotaCreditView,
    animTime: Float,
) {
    val sheenPos = ((animTime * 0.24f) % 1.8f) - 0.4f
    Box(
        Modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(18.dp), ambientColor = Brand.PrimaryActionAmbient, spotColor = Brand.PrimaryActionSpot)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF141C3D), Color(0xFF243572), Color(0xFF18234C))
                )
            )
            .border(0.75.dp, Color(0x36FFFFFF), RoundedCornerShape(18.dp))
    ) {
        // 轻光泽扫过
        Canvas(Modifier.matchParentSize()) {
            val sx = size.width * sheenPos
            drawRect(
                brush = Brush.linearGradient(
                    listOf(Color.Transparent, Color(0x18FFFFFF), Color.Transparent),
                    start = Offset(sx - 60f, 0f),
                    end = Offset(sx + 60f, size.height)
                ),
                size = size
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                Modifier.weight(1f).padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 金属芯片图标
                Box(
                    Modifier
                        .size(width = 24.dp, height = 17.dp)
                        .clip(RoundedCornerShape(4.5.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFE8EEFF), Color(0xFF9BB0E8), Color(0xFFCEDBFF))))
                        .padding(3.dp)
                        .border(0.7.dp, Color(0x52141C3D), RoundedCornerShape(2.dp))
                )
                Column {
                    Text("充值卡", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                    Text(cr.desc, fontSize = 10.5.sp, color = Color(0xFFB4C3EB), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    cr.amountText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    letterSpacing = (-0.5).sp,
                    maxLines = 1,
                    softWrap = false
                )
                if (cr.unitText.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        cr.unitText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFB4C3EB),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
            }
        }
    }
}

// ---------------- 底部迷你试管架 ----------------

@Composable
private fun MiniVesselDock(
    channels: List<QuotaChannelView>,
    selectedKey: String,
    onSelect: (QuotaChannelView) -> Unit,
) {
    val dockShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(10.dp, dockShape, clip = false, ambientColor = Color(0x14182144), spotColor = Color(0x1A182144))
            .liquidGlassOverlay(dockShape, 26.dp, LiquidGlassTone.LIGHT)
            .clip(dockShape)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 18.dp)
            .navigationBarsPadding(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        channels.forEach { ch ->
            val sel = ch.key == selectedKey
            val pri = ch.primary
            val pct = pri?.remainingPct ?: 0
            val isLow = !ch.scanning && pri != null && pct <= 15
            val targetH = when {
                ch.scanning -> 0.50f
                pri == null -> 0.08f
                else -> (pct / 100f).coerceIn(0.08f, 1f)
            }
            val lift by animateDpAsState(
                targetValue = if (sel) (-2).dp else 0.dp,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                label = "miniLift"
            )
            Box(
                Modifier
                    .then(if (channels.size >= 3) Modifier.weight(1f) else Modifier.width(88.dp))
                    .padding(top = 2.dp)
                    .graphicsLayer { translationY = lift.toPx() }
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (sel) Color.White else Color.Transparent)
                    .then(
                        if (sel) Modifier
                            .shadow(6.dp, RoundedCornerShape(16.dp), ambientColor = Brand.CardAmbient, spotColor = Brand.CardSpot)
                            .border(1.2.dp, Brand.Navy, RoundedCornerShape(16.dp))
                        else Modifier
                    )
                    .clickable { onSelect(ch) }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(34.dp).height(46.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(24.dp)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFEAEEF8))
                                .border(0.8.dp, Color(0x161B2550), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            val liqBrush = when {
                                ch.scanning -> Brush.verticalGradient(listOf(Color(0xFF98AEEB), Color(0xFF607BD0)))
                                isLow -> Brush.verticalGradient(listOf(Color(0xFFF26B5E), Color(0xFFD63B30)))
                                else -> Brush.verticalGradient(listOf(Color(0xFF4962B5), Color(0xFF182248)))
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(targetH)
                                    .background(liqBrush)
                            )
                        }
                        if (ch.credit != null) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(width = 12.dp, height = 8.5.dp)
                                    .clip(RoundedCornerShape(2.5.dp))
                                    .background(Brand.Navy)
                                    .border(0.8.dp, Color.White, RoundedCornerShape(2.5.dp))
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            ch.scanning -> "··"
                            pri == null -> "—"
                            else -> "${pct}%"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isLow) Brand.Danger else Color(0xFF151C36),
                        maxLines = 1
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        ch.shortName,
                        fontSize = 10.5.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) Brand.Navy else Color(0xFF7C8498),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ---------------- 极简声波均衡器（冷靛同步中，严禁绿色） ----------------

@Composable
private fun SamplingEqualizer(animTime: Float) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(10.dp)
    ) {
        listOf(0f, 1.3f, 2.6f).forEach { phase ->
            val f = (0.4f + 0.6f * ((sin(animTime * 8f + phase) + 1f) / 2f))
            Box(
                Modifier
                    .width(2.dp)
                    .height((10f * f).dp)
                    .clip(CircleShape)
                    .background(Brand.Navy)
            )
        }
    }
}

// ---------------- 关注 / 管理运行机抽屉 ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FollowedMachineSheet(
    machines: List<QuotaMachineView>,
    followedKeys: List<String>,
    activeMachineKey: String,
    onSelectMachine: (QuotaMachineView) -> Unit,
    onFollowMachine: (QuotaMachineView) -> Unit,
    onRemoveMachine: (QuotaMachineView) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val followed = machines.filter { it.machineKey in followedKeys }
    val available = machines.filter { it.machineKey !in followedKeys }

    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
        showDragHandle = true,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
        ) {
            SheetHeaderBar(title = "关注的运行机", onClose = onDismiss)
            Spacer(Modifier.height(10.dp))

            if (followed.isNotEmpty()) {
                Text("已关注（点选切换）", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Muted)
                Spacer(Modifier.height(6.dp))
                followed.forEach { m ->
                    val isCur = m.machineKey == activeMachineKey
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 7.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isCur) Brand.LavenderSoft else Brand.Surface)
                            .then(if (isCur) Modifier.border(1.dp, Color(0xFFC8D5F8), RoundedCornerShape(14.dp)) else Modifier)
                            .clickable { onSelectMachine(m) }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(if (m.online) Brand.Success else Brand.BorderStrong)
                                )
                                Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(m.summary, fontSize = 12.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFEAEFF8))
                                .clickable { onRemoveMachine(m) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text("移除", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Muted)
                        }
                    }
                }
            }

            if (available.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("可添加", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.Muted)
                Spacer(Modifier.height(6.dp))
                available.forEach { m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 7.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFF7F8FC))
                            .clickable { onFollowMachine(m) }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(if (m.online) Brand.Success else Color(0xFFB8BFC9))
                                )
                                Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                                if (m.isMine) {
                                    Text(
                                        "我的",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Brand.Navy,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color(0xFFE8EEFD))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(m.summary, fontSize = 11.sp, color = Color(0xFF848C9F), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Brand.Navy)
                                .clickable { onFollowMachine(m) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("+ 关注", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            } else if (followed.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text("暂无可用运行机，请确认电脑 Daemon 已登录上线", fontSize = 12.5.sp, color = Brand.Muted)
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "多台电脑共用同一账号时，只需关注其中一台即可。",
                fontSize = 11.sp,
                color = Color(0xFF8E96A9),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        }
    }
}

// ---------------- 速度与缓存账本（近 7 天） ----------------

private data class ModelLedgerRow(
    val key: String,
    val provider: String,
    val model: String,
    val runCount: Int,
    val medianTokPerSec: Int?,
    val medianThinkMs: Long?,
    val cacheHitPct: Int?,
    val hasServerUsage: Boolean,
    val totalTokens: Long,
)

@Composable
private fun ModelPerfLedgerView(
    usageRows: List<RuntimeUsageRow>,
    localSummaries: List<LocalStore.ModelPerfSummary>,
    loading: Boolean,
    sortKey: String,
    onSortChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = remember(usageRows, localSummaries, sortKey) {
        data class ServerAgg(
            val provider: String,
            val model: String,
            var input: Long = 0L,
            var output: Long = 0L,
            var cacheRead: Long = 0L,
            var cacheWrite: Long = 0L,
        )
        val srvMap = LinkedHashMap<String, ServerAgg>()
        usageRows.forEach { r ->
            val key = "${r.provider.trim().lowercase()}|${r.model.trim().lowercase()}"
            val agg = srvMap.getOrPut(key) { ServerAgg(r.provider, r.model) }
            agg.input += r.inputTokens
            agg.output += r.outputTokens
            agg.cacheRead += r.cacheReadTokens
            agg.cacheWrite += r.cacheWriteTokens
        }
        val localMap = localSummaries.associateBy { "${it.provider.trim().lowercase()}|${it.model.trim().lowercase()}" }
        val allKeys = (srvMap.keys + localMap.keys).distinct()

        val merged = allKeys.map { k ->
            val s = srvMap[k]
            val l = localMap[k]
            val denom = if (s != null) s.input + s.cacheRead + s.cacheWrite else 0L
            val hitPct = if (s != null && denom > 0L) ((s.cacheRead * 100.0) / denom).roundToInt().coerceIn(0, 100) else null
            val prov = (l?.provider?.takeIf { it.isNotBlank() } ?: s?.provider.orEmpty())
            val mdl = (l?.model?.takeIf { it.isNotBlank() } ?: s?.model.orEmpty())
            ModelLedgerRow(
                key = k,
                provider = prov,
                model = mdl,
                runCount = l?.runCount ?: 0,
                medianTokPerSec = l?.medianTokPerSec,
                medianThinkMs = l?.medianThinkMs,
                cacheHitPct = hitPct,
                hasServerUsage = s != null,
                totalTokens = if (s != null) denom + s.output else 0L,
            )
        }

        when (sortKey) {
            "think" -> merged.sortedWith(
                compareBy<ModelLedgerRow> { it.medianThinkMs == null }
                    .thenBy { it.medianThinkMs ?: Long.MAX_VALUE }
                    .thenByDescending { it.cacheHitPct ?: -1 }
            )
            "cache" -> merged.sortedWith(
                compareByDescending<ModelLedgerRow> { it.cacheHitPct ?: -1 }
                    .thenByDescending { it.medianTokPerSec ?: -1 }
                    .thenByDescending { it.totalTokens }
            )
            else -> merged.sortedWith(
                compareByDescending<ModelLedgerRow> { it.medianTokPerSec ?: -1 }
                    .thenByDescending { it.cacheHitPct ?: -1 }
                    .thenByDescending { it.totalTokens }
            )
        }
    }

    Column(
        modifier
            .padding(horizontal = 22.dp)
            .navigationBarsPadding()
    ) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("tok" to "按吐字", "think" to "按响应", "cache" to "按缓存").forEach { (k, lbl) ->
                val active = sortKey == k
                Text(
                    lbl,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) Color.White else Brand.Muted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) Brand.Ink else Color(0xFFEDF0F7))
                        .clickable { onSortChange(k) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "近 7 天",
                fontSize = 11.5.sp,
                color = Brand.Subtle,
                fontWeight = FontWeight.Medium,
            )
        }

        Spacer(Modifier.height(12.dp))

        if (rows.isEmpty() && loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.Navy)
            }
        } else if (rows.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无模型速度与缓存记录", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Brand.InkSoft)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "正常聊天几轮后会自动沉淀中位吐字与响应数据",
                        fontSize = 12.sp,
                        color = Brand.Muted,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            val listState = rememberLazyListState()
            LaunchedEffect(sortKey) { listState.scrollToItem(0) }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(rows, key = { it.key }) { r ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 11.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    r.model,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                val eng = providerShortName(r.provider)
                                if (eng.isNotBlank()) {
                                    Text(
                                        eng,
                                        fontSize = 11.sp,
                                        color = Brand.Subtle,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            Text(
                                when {
                                    r.runCount > 0 -> "${r.runCount} 次实测"
                                    r.hasServerUsage -> "运行端汇总"
                                    else -> ""
                                },
                                style = TextStyle(fontSize = 11.sp, color = Color(0xFF969EB0), fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            LedgerMetricTile(
                                label = "中位吐字",
                                value = r.medianTokPerSec?.let { "约 $it tok/s" } ?: "—",
                                highlight = sortKey == "tok" && r.medianTokPerSec != null,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = "中位思考",
                                value = r.medianThinkMs?.let { formatBriefSec(it) } ?: "—",
                                highlight = sortKey == "think" && r.medianThinkMs != null,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = "7 天缓存",
                                value = r.cacheHitPct?.let { "$it%" } ?: "—",
                                highlight = sortKey == "cache" && r.cacheHitPct != null,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(Color(0xFFECEFF6)))
                }
                item {
                    Text(
                        "吐字与思考取自本机近期对话实测中位数；缓存命中率来自运行端近 7 天真实汇总（更新存在短暂延迟）。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFF8E96A9),
                        modifier = Modifier.padding(top = 12.dp, bottom = 18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LedgerMetricTile(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (highlight) Color(0xFFEEF2FD) else Color(0xFFF6F8FC))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 10.5.sp, color = Brand.Subtle, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = TextStyle(
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (highlight) Brand.Navy else Brand.InkSoft,
                fontFeatureSettings = "tnum"
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
