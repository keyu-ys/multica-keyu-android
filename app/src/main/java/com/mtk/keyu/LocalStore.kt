package com.mtk.keyu

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 轻量级本地 SQLite 持久化缓存（按 server + slug + email 隔离）：
 * - 实现冷启动与切页 0ms 秒开（SWR：先展示本地数据，后台静默同步）；
 * - 支持离线浏览历史会话、工作收件箱、任务时间线与成员头像信息；
 * - 支持按会话 / 任务自动持久化未发送草稿。
 */
object LocalStore {
    private const val DB_NAME = "multica_cache.db"
    private const val DB_VERSION = 7

    @Volatile private var helper: CacheDbHelper? = null

    fun init(ctx: Context) {
        if (appCtx == null) appCtx = ctx.applicationContext
        AccessRevocationManager.init(ctx)
        if (helper == null) {
            synchronized(this) {
                if (helper == null) {
                    helper = CacheDbHelper(ctx.applicationContext)
                }
            }
        }
    }

    private fun db(): SQLiteDatabase? = runCatching { helper?.writableDatabase }.getOrNull()

    // ---------------- 聊天分享卡片缓存（按会话） ----------------
    private fun sharePrefs() = appCtx?.getSharedPreferences("share_cache", Context.MODE_PRIVATE)

    fun loadChatShares(sessionId: String): List<ChatShare> {
        if (sessionId.isEmpty()) return emptyList()
        val raw = sharePrefs()?.getString("s_$sessionId", null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ChatShare(
                    o.optString("id"), o.optString("ident"), o.optString("title"), o.optString("status"),
                    sessionId, o.optString("msg"), o.optString("to"), o.optString("at"), o.optString("act")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveChatShares(sessionId: String, list: List<ChatShare>) {
        if (sessionId.isEmpty()) return
        val arr = org.json.JSONArray()
        list.forEach {
            arr.put(
                org.json.JSONObject().put("id", it.issueId).put("ident", it.identifier).put("title", it.title)
                    .put("status", it.status).put("msg", it.msgId).put("to", it.toNames)
                    .put("at", it.createdAt).put("act", it.lastActivityAt)
            )
        }
        sharePrefs()?.edit()?.putString("s_$sessionId", arr.toString())?.apply()
    }

    // ---------------- 思考过程摘要缓存 ----------------
    // 回复顶部的「思考 · N 步」摘要原先只在内存里，冷启动后要等网络拉回才出现，
    // 出现时把最后一条回复从顶部撑高，列表随之抽动。按 taskId 落到本地，首帧即可画出。
    @Volatile private var appCtx: Context? = null
    private val thinkingMem = java.util.concurrent.ConcurrentHashMap<String, List<ThinkingNode>>()
    private val preToolMem = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val tokSpeedMem = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val breakdownMem = java.util.concurrent.ConcurrentHashMap<String, TaskTimingBreakdown>()
    private const val THINKING_KEEP = 160

    private fun thinkingPrefs() = appCtx?.getSharedPreferences("thinking_cache", Context.MODE_PRIVATE)

    fun loadThinking(taskId: String): List<ThinkingNode>? {
        if (taskId.isEmpty()) return null
        thinkingMem[taskId]?.let { return it }
        val raw = thinkingPrefs()?.getString("t2_$taskId", null) ?: return null
        val list = runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ThinkingNode(o.optString("t"), o.optString("d"), o.optBoolean("k", true))
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        thinkingMem[taskId] = list
        return list
    }

    /** 返回 null 表示本机尚未拉取过该任务的旁白记录；返回空列表表示已核实该任务无前置旁白。 */
    fun loadPreToolNarrations(taskId: String): List<String>? {
        if (taskId.isEmpty()) return null
        preToolMem[taskId]?.let { return it }
        val raw = thinkingPrefs()?.getString("p3_$taskId", null) ?: return null
        val list = runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        }.getOrNull() ?: return null
        preToolMem[taskId] = list
        return list
    }

    /** 返回 null 表示本机尚未测定过该任务的流式速率；返回 0 表示已核实无达标流式段（如短句瞬发）。 */
    fun loadThinkingSpeed(taskId: String): Int? {
        if (taskId.isEmpty()) return null
        tokSpeedMem[taskId]?.let { return it }
        val p = thinkingPrefs() ?: return null
        val key = "s1_$taskId"
        if (!p.contains(key)) return null
        val v = p.getInt(key, 0)
        tokSpeedMem[taskId] = v
        return v
    }

    fun saveThinkingSpeed(taskId: String, tokPerSec: Int?) {
        if (taskId.isEmpty()) return
        val v = (tokPerSec ?: 0).coerceAtLeast(0)
        if (tokSpeedMem[taskId] == v) return
        tokSpeedMem[taskId] = v
        val p = thinkingPrefs() ?: return
        val e = p.edit()
            .putInt("s1_$taskId", v)
            .putLong("ts_$taskId", System.currentTimeMillis())
        trimThinkingPrefs(p, e, taskId)
        e.apply()
    }

    fun loadThinkingBreakdown(taskId: String): TaskTimingBreakdown? {
        if (taskId.isEmpty()) return null
        breakdownMem[taskId]?.let { return it }
        val raw = thinkingPrefs()?.getString("b1_$taskId", null) ?: return null
        val b = runCatching {
            val o = org.json.JSONObject(raw)
            TaskTimingBreakdown(
                totalMs = o.optLong("tot", 0L),
                thinkMs = o.optLong("th", 0L),
                toolMs = o.optLong("tl", 0L),
                genMs = o.optLong("gn", 0L),
                tokPerSec = o.optInt("sp", 0).takeIf { it > 0 },
            )
        }.getOrNull()?.takeIf { it.totalMs > 0L } ?: return null
        breakdownMem[taskId] = b
        return b
    }

    fun saveThinkingBreakdown(taskId: String, breakdown: TaskTimingBreakdown?) {
        if (taskId.isEmpty() || breakdown == null || breakdown.totalMs <= 0L) return
        if (breakdownMem[taskId] == breakdown) return
        breakdownMem[taskId] = breakdown
        val p = thinkingPrefs() ?: return
        val o = org.json.JSONObject()
            .put("tot", breakdown.totalMs)
            .put("th", breakdown.thinkMs)
            .put("tl", breakdown.toolMs)
            .put("gn", breakdown.genMs)
            .put("sp", breakdown.tokPerSec ?: 0)
        val e = p.edit()
            .putString("b1_$taskId", o.toString())
            .putLong("ts_$taskId", System.currentTimeMillis())
        trimThinkingPrefs(p, e, taskId)
        e.apply()
    }

    // ---------------- 近 7 天模型体感账本（本机实测中位吐字 / 中位思考） ----------------
    data class ModelPerfSample(
        val taskId: String,
        val provider: String,
        val model: String,
        val tokPerSec: Int,
        val thinkMs: Long,
        val totalMs: Long,
        val recordedAtMs: Long,
    )

    data class ModelPerfSummary(
        val provider: String,
        val model: String,
        val runCount: Int,
        val medianTokPerSec: Int?,
        val medianThinkMs: Long?,
    )

    private fun perfPrefs() = appCtx?.getSharedPreferences("model_perf_ledger", Context.MODE_PRIVATE)
    private val perfLock = Any()

    private fun readPerfSamplesUnsafe(p: android.content.SharedPreferences): MutableList<ModelPerfSample> {
        val raw = p.getString("samples_v1", null) ?: return mutableListOf()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tid = o.optString("id")
                val model = o.optString("m")
                if (tid.isEmpty() || model.isEmpty()) return@mapNotNull null
                ModelPerfSample(
                    taskId = tid,
                    provider = o.optString("p"),
                    model = model,
                    tokPerSec = o.optInt("sp", 0),
                    thinkMs = o.optLong("th", 0L),
                    totalMs = o.optLong("tot", 0L),
                    recordedAtMs = o.optLong("at", 0L),
                )
            }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    fun recordModelPerfSample(sample: ModelPerfSample) {
        if (sample.taskId.isEmpty() || sample.model.isBlank()) return
        val p = perfPrefs() ?: return
        val cutoff = System.currentTimeMillis() - 7L * 86_400_000L
        synchronized(perfLock) {
            val list = readPerfSamplesUnsafe(p)
                .filter { it.recordedAtMs >= cutoff && it.taskId != sample.taskId }
                .toMutableList()
            list.add(sample)
            val kept = if (list.size > 200) list.takeLast(200) else list
            val arr = org.json.JSONArray()
            kept.forEach {
                arr.put(
                    org.json.JSONObject()
                        .put("id", it.taskId)
                        .put("p", it.provider)
                        .put("m", it.model)
                        .put("sp", it.tokPerSec)
                        .put("th", it.thinkMs)
                        .put("tot", it.totalMs)
                        .put("at", it.recordedAtMs)
                )
            }
            p.edit().putString("samples_v1", arr.toString()).apply()
        }
    }

    private fun medianLong(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2L
    }

    fun loadModelPerfSummaries(days: Int = 7): List<ModelPerfSummary> {
        val p = perfPrefs() ?: return emptyList()
        val cutoff = System.currentTimeMillis() - days.coerceIn(1, 30) * 86_400_000L
        val samples = synchronized(perfLock) {
            readPerfSamplesUnsafe(p).filter { it.recordedAtMs >= cutoff }
        }
        return samples
            .groupBy { "${it.provider.trim().lowercase()}|${it.model.trim().lowercase()}" }
            .values
            .map { group ->
                val rep = group.last()
                val speeds = group.mapNotNull { it.tokPerSec.takeIf { v -> v > 0 }?.toLong() }
                val thinks = group.mapNotNull { it.thinkMs.takeIf { v -> v >= 200L } }
                ModelPerfSummary(
                    provider = rep.provider,
                    model = rep.model,
                    runCount = group.size,
                    medianTokPerSec = medianLong(speeds)?.toInt(),
                    medianThinkMs = medianLong(thinks),
                )
            }
    }

    fun medianThinkMsForModel(model: String, days: Int = 7): Long? {
        val key = model.trim().lowercase()
        if (key.isEmpty()) return null
        val p = perfPrefs() ?: return null
        val cutoff = System.currentTimeMillis() - days.coerceIn(1, 30) * 86_400_000L
        val thinks = synchronized(perfLock) {
            readPerfSamplesUnsafe(p)
                .filter { it.recordedAtMs >= cutoff && it.model.trim().lowercase() == key && it.thinkMs >= 200L }
                .map { it.thinkMs }
        }
        return if (thinks.size >= 3) medianLong(thinks) else null
    }

    private fun trimThinkingPrefs(p: android.content.SharedPreferences, e: android.content.SharedPreferences.Editor, keepTaskId: String) {
        val stamps = p.all.filterKeys { it.startsWith("ts_") }
        if (stamps.size >= THINKING_KEEP) {
            stamps.entries
                .sortedBy { (it.value as? Long) ?: 0L }
                .take(stamps.size - THINKING_KEEP + 1)
                .forEach {
                    val id = it.key.removePrefix("ts_")
                    if (id != keepTaskId) {
                        e.remove("ts_$id").remove("t_$id").remove("t2_$id").remove("p_$id").remove("p2_$id").remove("p3_$id").remove("s1_$id").remove("b1_$id")
                        thinkingMem.remove(id)
                        preToolMem.remove(id)
                        tokSpeedMem.remove(id)
                        breakdownMem.remove(id)
                    }
                }
        }
    }

    fun saveThinking(taskId: String, nodes: List<ThinkingNode>) {
        if (taskId.isEmpty() || nodes.isEmpty()) return
        if (thinkingMem[taskId] == nodes) return
        thinkingMem[taskId] = nodes
        val p = thinkingPrefs() ?: return
        val arr = org.json.JSONArray()
        nodes.forEach { arr.put(org.json.JSONObject().put("t", it.title).put("d", it.detail).put("k", it.isThinking)) }
        val e = p.edit()
            .putString("t2_$taskId", arr.toString())
            .remove("t_$taskId")
            .putLong("ts_$taskId", System.currentTimeMillis())
        trimThinkingPrefs(p, e, taskId)
        e.apply()
    }

    fun savePreToolNarrations(taskId: String, narrations: List<String>) {
        if (taskId.isEmpty()) return
        val cleaned = narrations.map { it.trim() }.filter { it.isNotEmpty() }
        if (preToolMem[taskId] == cleaned) return
        preToolMem[taskId] = cleaned
        val p = thinkingPrefs() ?: return
        val arr = org.json.JSONArray()
        cleaned.forEach { arr.put(it) }
        val e = p.edit()
            .putString("p3_$taskId", arr.toString())
            .remove("p_$taskId")
            .remove("p2_$taskId")
            .putLong("ts_$taskId", System.currentTimeMillis())
        trimThinkingPrefs(p, e, taskId)
        e.apply()
    }

    fun scopeOf(prefs: android.content.SharedPreferences): String {
        val server = prefs.getString("server", BuildConfig.DEFAULT_SERVER).orEmpty().trim().trimEnd('/')
        val slug = prefs.getString("slug", BuildConfig.DEFAULT_SLUG).orEmpty().trim()
        val email = prefs.getString("email", "").orEmpty().trim().lowercase()
        return "$server|$slug|$email"
    }

    fun scopeOf(api: Api, prefs: android.content.SharedPreferences): String {
        val email = prefs.getString("email", "").orEmpty().trim().lowercase()
        return "${api.server}|${api.slug}|$email"
    }

    // ---------------- Agents & Members ----------------

    fun saveAgents(scope: String, list: List<Agent>) {
        val d = db() ?: return
        runCatching {
            d.beginTransaction()
            try {
                d.delete("agents", "scope = ?", arrayOf(scope))
                list.forEachIndexed { idx, a ->
                    val cv = ContentValues().apply {
                        put("scope", scope)
                        put("id", a.id)
                        put("name", a.name)
                        put("description", a.desc)
                        put("status", a.status)
                        put("avatar_url", a.avatarUrl)
                        put("can_invoke", if (a.canInvoke) 1 else 0)
                        put("owner_id", a.ownerId)
                        put("is_owner", if (a.isOwner) 1 else 0)
                        put("runtime_id", a.runtimeId)
                        put("runtime_bound", if (a.runtimeBound) 1 else 0)
                        put("model", a.model)
                        put("thinking_level", a.thinkingLevel)
                        put("service_tier", a.serviceTier)
                        put("max_concurrent_tasks", a.maxConcurrentTasks)
                        put("permission_mode", a.permissionMode)
                        put("permission_ws", if (a.permissionWorkspaceWide) 1 else 0)
                        put("instructions", a.instructions)
                        put("skills_json", encodeSkills(a.skills))
                        put("sort_idx", idx)
                    }
                    d.insertWithOnConflict("agents", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    fun loadAgents(scope: String): List<Agent> {
        val d = db() ?: return emptyList()
        return runCatching {
            val out = mutableListOf<Agent>()
            d.rawQuery(
                """SELECT id, name, description, status, avatar_url, can_invoke,
                          owner_id, is_owner, runtime_id, runtime_bound, model,
                          thinking_level, service_tier, max_concurrent_tasks,
                          permission_mode, permission_ws, instructions, skills_json
                   FROM agents WHERE scope = ? ORDER BY sort_idx ASC""",
                arrayOf(scope)
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        Agent(
                            id = c.getString(0),
                            name = c.getString(1),
                            desc = c.getString(2),
                            status = c.getString(3),
                            avatarUrl = c.getString(4),
                            canInvoke = c.getInt(5) != 0,
                            ownerId = c.getString(6).orEmpty(),
                            isOwner = c.getInt(7) != 0,
                            runtimeId = c.getString(8).orEmpty(),
                            runtimeBound = c.getInt(9) != 0,
                            model = c.getString(10).orEmpty(),
                            thinkingLevel = c.getString(11).orEmpty(),
                            serviceTier = c.getString(12).orEmpty(),
                            maxConcurrentTasks = c.getInt(13).coerceIn(1, 50),
                            permissionMode = c.getString(14).orEmpty().ifEmpty { "private" },
                            permissionWorkspaceWide = c.getInt(15) != 0,
                            instructions = c.getString(16).orEmpty(),
                            skills = decodeSkills(c.getString(17)),
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveMembers(scope: String, map: Map<String, Member>) {
        val d = db() ?: return
        runCatching {
            d.beginTransaction()
            try {
                d.delete("members", "scope = ?", arrayOf(scope))
                map.values.forEach { m ->
                    val cv = ContentValues().apply {
                        put("scope", scope)
                        put("user_id", m.userId)
                        put("name", m.name)
                        put("avatar_url", m.avatarUrl)
                    }
                    d.insertWithOnConflict("members", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    fun loadMembers(scope: String): Map<String, Member> {
        val d = db() ?: return emptyMap()
        return runCatching {
            val out = LinkedHashMap<String, Member>()
            d.rawQuery(
                "SELECT user_id, name, avatar_url FROM members WHERE scope = ?",
                arrayOf(scope)
            ).use { c ->
                while (c.moveToNext()) {
                    val uid = c.getString(0)
                    out[uid] = Member(uid, c.getString(1), c.getString(2))
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    // ---------------- Chat Sessions & Messages ----------------

    fun saveSessions(scope: String, list: List<Session>) {
        val d = db() ?: return
        runCatching {
            d.beginTransaction()
            try {
                d.delete("sessions", "scope = ?", arrayOf(scope))
                list.forEach { s ->
                    val cv = ContentValues().apply {
                        put("scope", scope)
                        put("id", s.id)
                        put("agent_id", s.agentId)
                        put("title", s.title)
                        put("updated_at", s.updatedAt)
                        put("unread", if (s.unread) 1 else 0)
                        put("pinned", if (s.pinned) 1 else 0)
                    }
                    d.insertWithOnConflict("sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    fun loadSessions(scope: String): List<Session> {
        val d = db() ?: return emptyList()
        return runCatching {
            val out = mutableListOf<Session>()
            d.rawQuery(
                "SELECT id, agent_id, title, updated_at, unread, pinned FROM sessions WHERE scope = ? ORDER BY pinned DESC, updated_at DESC",
                arrayOf(scope)
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        Session(
                            id = c.getString(0),
                            agentId = c.getString(1),
                            title = c.getString(2),
                            updatedAt = c.getString(3),
                            unread = c.getInt(4) != 0,
                            pinned = c.getInt(5) != 0
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    /** 增量合并写入聊天消息，不清空已分页拉取的更早历史；仅保留最近 300 条防无限膨胀。 */
    fun upsertChatMessages(scope: String, sessionId: String, msgs: List<Msg>) {
        if (sessionId.isEmpty() || msgs.isEmpty()) return
        val d = db() ?: return
        runCatching {
            d.beginTransaction()
            try {
                msgs.forEach { m ->
                    val cv = ContentValues().apply {
                        put("scope", scope)
                        put("session_id", sessionId)
                        put("id", m.id)
                        put("role", m.role)
                        put("content", m.content)
                        put("created_at", m.createdAt)
                        put("failed", if (m.failed) 1 else 0)
                        if (m.elapsedMs != null) put("elapsed_ms", m.elapsedMs) else putNull("elapsed_ms")
                        put("atts_json", encodeAtts(m.atts))
                        if (m.taskId != null) put("task_id", m.taskId) else putNull("task_id")
                        put("message_kind", m.messageKind.ifEmpty { "message" })
                    }
                    d.insertWithOnConflict("chat_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                // 超出 300 条裁剪最老记录
                d.execSQL(
                    """DELETE FROM chat_messages WHERE scope = ? AND session_id = ? AND id NOT IN (
                        SELECT id FROM chat_messages WHERE scope = ? AND session_id = ? ORDER BY created_at DESC LIMIT 300
                    )""",
                    arrayOf(scope, sessionId, scope, sessionId)
                )
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    fun loadChatMessages(scope: String, sessionId: String, limit: Int = 120): List<Msg> {
        if (sessionId.isEmpty()) return emptyList()
        val d = db() ?: return emptyList()
        return runCatching {
            val out = mutableListOf<Msg>()
            d.rawQuery(
                """SELECT id, role, content, created_at, failed, elapsed_ms, atts_json, task_id, message_kind
                   FROM (
                     SELECT id, role, content, created_at, failed, elapsed_ms, atts_json, task_id, message_kind
                     FROM chat_messages
                     WHERE scope = ? AND session_id = ?
                     ORDER BY created_at DESC, id DESC
                     LIMIT ?
                   ) ORDER BY created_at ASC, id ASC""",
                arrayOf(scope, sessionId, limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        Msg(
                            id = c.getString(0),
                            role = c.getString(1),
                            content = c.getString(2),
                            createdAt = c.getString(3),
                            failed = c.getInt(4) != 0,
                            elapsedMs = if (c.isNull(5)) null else c.getLong(5),
                            atts = decodeAtts(c.getString(6)),
                            taskId = if (c.isNull(7)) null else c.getString(7),
                            messageKind = if (c.isNull(8)) "message" else c.getString(8).ifEmpty { "message" }
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    // ---------------- Work Inbox & Issues ----------------

    fun saveInbox(scope: String, items: List<InboxItem>) {
        val d = db() ?: return
        runCatching {
            d.beginTransaction()
            try {
                d.delete("inbox_items", "scope = ?", arrayOf(scope))
                items.forEach { i ->
                    val cv = ContentValues().apply {
                        put("scope", scope)
                        put("id", i.id)
                        put("type", i.type)
                        put("issue_id", i.issueId)
                        put("issue_identifier", i.issueIdentifier)
                        put("title", i.title)
                        put("body", i.body)
                        put("is_read", if (i.read) 1 else 0)
                        put("archived", if (i.archived) 1 else 0)
                        put("created_at", i.createdAt)
                        put("issue_status", i.issueStatus)
                        put("actor_type", i.actorType)
                        put("actor_id", i.actorId)
                        put("details", i.details)
                    }
                    d.insertWithOnConflict("inbox_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    fun loadInbox(scope: String): List<InboxItem> {
        val d = db() ?: return emptyList()
        return runCatching {
            val out = mutableListOf<InboxItem>()
            d.rawQuery(
                """SELECT id, type, issue_id, issue_identifier, title, body, is_read, archived,
                          created_at, issue_status, actor_type, actor_id, details
                   FROM inbox_items WHERE scope = ? AND archived = 0 ORDER BY created_at DESC""",
                arrayOf(scope)
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        InboxItem(
                            id = c.getString(0),
                            type = c.getString(1),
                            issueId = c.getString(2),
                            issueIdentifier = c.getString(3),
                            title = c.getString(4),
                            body = c.getString(5),
                            read = c.getInt(6) != 0,
                            archived = c.getInt(7) != 0,
                            createdAt = c.getString(8),
                            issueStatus = c.getString(9),
                            actorType = c.getString(10),
                            actorId = c.getString(11),
                            details = c.getString(12)
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveIssue(scope: String, iss: IssueBrief) {
        val d = db() ?: return
        runCatching {
            val cv = ContentValues().apply {
                put("scope", scope)
                put("id", iss.id)
                put("identifier", iss.identifier)
                put("title", iss.title)
                put("description", iss.description)
                put("status", iss.status)
                put("status_name", iss.statusName)
                put("assignee_type", iss.assigneeType)
                put("assignee_id", iss.assigneeId)
                put("reactions_json", encodeReactions(iss.reactions))
                put("synced_ms", System.currentTimeMillis())
                put("parent_issue_id", iss.parentIssueId)
                put("creator_type", iss.creatorType)
                put("creator_id", iss.creatorId)
                if (iss.stage != null) put("stage", iss.stage) else putNull("stage")
                put("is_chat_share", if (iss.isChatShare) 1 else 0)
                put("updated_at", iss.updatedAt)
                put("requester_id", iss.requesterId)
            }
            d.insertWithOnConflict("issues", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun loadIssue(scope: String, issueId: String): IssueBrief? {
        if (issueId.isEmpty()) return null
        val d = db() ?: return null
        return runCatching {
            d.rawQuery(
                """SELECT id, identifier, title, description, status, status_name, assignee_type, assignee_id, reactions_json,
                          parent_issue_id, creator_type, creator_id, stage, is_chat_share, updated_at, requester_id
                   FROM issues WHERE scope = ? AND id = ? LIMIT 1""",
                arrayOf(scope, issueId)
            ).use { c ->
                if (c.moveToFirst()) {
                    IssueBrief(
                        id = c.getString(0),
                        identifier = c.getString(1),
                        title = c.getString(2),
                        description = c.getString(3),
                        status = c.getString(4),
                        statusName = c.getString(5),
                        assigneeType = c.getString(6),
                        assigneeId = c.getString(7),
                        reactions = decodeReactions(c.getString(8)),
                        isChatShare = c.getInt(13) != 0,
                        parentIssueId = c.getString(9).orEmpty(),
                        creatorType = c.getString(10).orEmpty(),
                        creatorId = c.getString(11).orEmpty(),
                        stage = if (c.isNull(12)) null else c.getInt(12),
                        updatedAt = c.getString(14).orEmpty(),
                        requesterId = c.getString(15).orEmpty(),
                    )
                } else null
            }
        }.getOrNull()
    }

    fun saveTimeline(scope: String, issueId: String, entries: List<TimelineEntry>) {
        if (issueId.isEmpty()) return
        val d = db() ?: return
        runCatching {
            d.beginTransaction()
            try {
                d.delete("issue_timeline", "scope = ? AND issue_id = ?", arrayOf(scope, issueId))
                entries.forEach { e ->
                    val cv = ContentValues().apply {
                        put("scope", scope)
                        put("issue_id", issueId)
                        put("id", e.id)
                        put("kind", e.kind)
                        put("actor_type", e.actorType)
                        put("actor_id", e.actorId)
                        put("actor_name", e.actorName)
                        put("actor_avatar", e.actorAvatar)
                        put("created_at", e.createdAt)
                        put("action", e.action)
                        put("details", e.details)
                        put("content", e.content)
                        put("parent_id", e.parentId)
                        put("deleted", if (e.deleted) 1 else 0)
                        put("atts_json", encodeAtts(e.atts))
                        put("reactions_json", encodeReactions(e.reactions))
                    }
                    d.insertWithOnConflict("issue_timeline", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    fun loadTimeline(scope: String, issueId: String): List<TimelineEntry> {
        if (issueId.isEmpty()) return emptyList()
        val d = db() ?: return emptyList()
        return runCatching {
            val out = mutableListOf<TimelineEntry>()
            d.rawQuery(
                """SELECT id, kind, actor_type, actor_id, actor_name, actor_avatar, created_at,
                          action, details, content, parent_id, deleted, atts_json, reactions_json
                   FROM issue_timeline WHERE scope = ? AND issue_id = ?
                   ORDER BY created_at ASC, id ASC""",
                arrayOf(scope, issueId)
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        TimelineEntry(
                            id = c.getString(0),
                            kind = c.getString(1),
                            actorType = c.getString(2),
                            actorId = c.getString(3),
                            actorName = c.getString(4),
                            actorAvatar = c.getString(5),
                            createdAt = c.getString(6),
                            action = c.getString(7),
                            details = c.getString(8),
                            content = c.getString(9),
                            parentId = c.getString(10),
                            deleted = c.getInt(11) != 0,
                            atts = decodeAtts(c.getString(12)),
                            reactions = decodeReactions(c.getString(13))
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    // ---------------- Drafts ----------------
    private val draftMem = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun saveDraft(scope: String, key: String, text: String) {
        draftMem["$scope|$key"] = if (text.isBlank()) "" else text
        val d = db() ?: return
        runCatching {
            if (text.isBlank()) {
                d.delete("drafts", "scope = ? AND draft_key = ?", arrayOf(scope, key))
            } else {
                val cv = ContentValues().apply {
                    put("scope", scope)
                    put("draft_key", key)
                    put("content", text)
                    put("updated_ms", System.currentTimeMillis())
                }
                d.insertWithOnConflict("drafts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    fun loadDraft(scope: String, key: String): String {
        val memKey = "$scope|$key"
        draftMem[memKey]?.let { return it }
        val d = db() ?: return ""
        val loaded = runCatching {
            d.rawQuery(
                "SELECT content FROM drafts WHERE scope = ? AND draft_key = ? LIMIT 1",
                arrayOf(scope, key)
            ).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
        }.getOrDefault("")
        draftMem[memKey] = loaded
        return loaded
    }

    // ---------------- Maintenance ----------------

    private val allCacheTables = listOf(
        "agents", "members", "sessions", "chat_messages",
        "inbox_items", "issues", "issue_timeline", "drafts",
    )

    /** 精准清理指定工作区 scope（server|slug|email）下的全部离线业务表与草稿内存缓存。 */
    fun clearScope(scope: String) {
        if (scope.isBlank()) return
        val d = db()
        runCatching {
            if (d != null) {
                d.beginTransaction()
                try {
                    allCacheTables.forEach { table ->
                        d.delete(table, "scope = ?", arrayOf(scope))
                    }
                    d.setTransactionSuccessful()
                } finally {
                    d.endTransaction()
                }
            }
        }
        val prefix = "$scope|"
        draftMem.keys.removeIf { it.startsWith(prefix) }
    }

    /** 清理不按工作区隔离的共享本地缓存（媒体/附件磁盘、思考过程、分享卡片、工作内存与 Markdown 缓存）。 */
    fun clearSharedEphemeralCaches(ctx: Context) {
        thinkingMem.clear()
        preToolMem.clear()
        clearReplyDigestCache()
        runCatching { ctx.applicationContext.getSharedPreferences("share_cache", Context.MODE_PRIVATE).edit().clear().commit() }
        runCatching { ctx.applicationContext.getSharedPreferences("thinking_cache", Context.MODE_PRIVATE).edit().clear().commit() }
        WorkCache.clear()
        MediaCache.clearAll(ctx)
        MarkdownCache.clear()
        runCatching { File(ctx.cacheDir, "shots").deleteRecursively() }
        runCatching {
            ctx.cacheDir.listFiles()?.forEach { f ->
                if (f.isDirectory && f.name.startsWith("rec_")) f.deleteRecursively()
            }
        }
    }

    fun clearAll(ctx: Context) {
        val d = db()
        runCatching {
            if (d != null) {
                d.beginTransaction()
                try {
                    allCacheTables.forEach { d.delete(it, null, null) }
                    d.setTransactionSuccessful()
                } finally {
                    d.endTransaction()
                }
                d.execSQL("VACUUM")
            }
        }
        draftMem.clear()
        clearSharedEphemeralCaches(ctx)
        AppState.clearEphemeralCaches()
        Api.resetConnections()
    }

    fun totalCacheBytes(ctx: Context): Long {
        var total = 0L
        val dbFile = ctx.getDatabasePath(DB_NAME)
        if (dbFile.exists()) total += dbFile.length()
        listOf("-wal", "-shm").forEach { suf ->
            val f = File(dbFile.path + suf)
            if (f.exists()) total += f.length()
        }
        total += MediaCache.diskSizeBytes(ctx)
        listOf("avatars", "files", "apks", "ota").forEach { sub ->
            val dir = File(ctx.cacheDir, sub)
            if (dir.exists()) {
                dir.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
            }
        }
        return total
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }

    private fun encodeAtts(atts: List<Att>): String {
        if (atts.isEmpty()) return "[]"
        val arr = JSONArray()
        atts.forEach { a ->
            arr.put(JSONObject().put("id", a.id).put("name", a.name).put("type", a.type).put("size", a.size))
        }
        return arr.toString()
    }

    private fun decodeAtts(raw: String?): List<Att> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
                Att(o.optString("id"), o.optString("name"), o.optString("type"), o.optLong("size", 0L))
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeReactions(list: List<Reaction>): String {
        if (list.isEmpty()) return "[]"
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().put("id", r.id).put("at", r.actorType).put("ai", r.actorId).put("e", r.emoji))
        }
        return arr.toString()
    }

    private fun decodeReactions(raw: String?): List<Reaction> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o ->
                val e = o.optString("e")
                if (e.isEmpty()) null else Reaction(o.optString("id"), o.optString("at"), o.optString("ai"), e)
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSkills(list: List<AgentSkillRef>): String {
        if (list.isEmpty()) return "[]"
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("n", s.name).put("d", s.description).put("e", s.enabled))
        }
        return arr.toString()
    }

    private fun decodeSkills(raw: String?): List<AgentSkillRef> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                val name = o.optString("n")
                if (name.isEmpty()) null else AgentSkillRef(o.optString("id"), name, o.optString("d"), o.optBoolean("e", true))
            }
        }.getOrDefault(emptyList())
    }

    private class CacheDbHelper(ctx: Context) : SQLiteOpenHelper(ctx, DB_NAME, null, DB_VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS agents (
                    scope TEXT NOT NULL,
                    id TEXT NOT NULL,
                    name TEXT NOT NULL,
                    description TEXT NOT NULL,
                    status TEXT NOT NULL,
                    avatar_url TEXT NOT NULL,
                    can_invoke INTEGER NOT NULL DEFAULT 0,
                    owner_id TEXT NOT NULL DEFAULT '',
                    is_owner INTEGER NOT NULL DEFAULT 0,
                    runtime_id TEXT NOT NULL DEFAULT '',
                    runtime_bound INTEGER NOT NULL DEFAULT 1,
                    model TEXT NOT NULL DEFAULT '',
                    thinking_level TEXT NOT NULL DEFAULT '',
                    service_tier TEXT NOT NULL DEFAULT '',
                    max_concurrent_tasks INTEGER NOT NULL DEFAULT 6,
                    permission_mode TEXT NOT NULL DEFAULT 'private',
                    permission_ws INTEGER NOT NULL DEFAULT 0,
                    instructions TEXT NOT NULL DEFAULT '',
                    skills_json TEXT NOT NULL DEFAULT '[]',
                    sort_idx INTEGER NOT NULL,
                    PRIMARY KEY (scope, id)
                )"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS members (
                    scope TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    name TEXT NOT NULL,
                    avatar_url TEXT NOT NULL,
                    PRIMARY KEY (scope, user_id)
                )"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS sessions (
                    scope TEXT NOT NULL,
                    id TEXT NOT NULL,
                    agent_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    unread INTEGER NOT NULL,
                    pinned INTEGER NOT NULL,
                    PRIMARY KEY (scope, id)
                )"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS chat_messages (
                    scope TEXT NOT NULL,
                    session_id TEXT NOT NULL,
                    id TEXT NOT NULL,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    failed INTEGER NOT NULL,
                    elapsed_ms INTEGER,
                    atts_json TEXT NOT NULL,
                    task_id TEXT,
                    message_kind TEXT NOT NULL DEFAULT 'message',
                    PRIMARY KEY (scope, session_id, id)
                )"""
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_msg_time ON chat_messages (scope, session_id, created_at)")

            db.execSQL(
                """CREATE TABLE IF NOT EXISTS inbox_items (
                    scope TEXT NOT NULL,
                    id TEXT NOT NULL,
                    type TEXT NOT NULL,
                    issue_id TEXT NOT NULL,
                    issue_identifier TEXT NOT NULL,
                    title TEXT NOT NULL,
                    body TEXT NOT NULL,
                    is_read INTEGER NOT NULL,
                    archived INTEGER NOT NULL,
                    created_at TEXT NOT NULL,
                    issue_status TEXT NOT NULL,
                    actor_type TEXT NOT NULL,
                    actor_id TEXT NOT NULL,
                    details TEXT NOT NULL,
                    PRIMARY KEY (scope, id)
                )"""
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_inbox_time ON inbox_items (scope, created_at DESC)")

            db.execSQL(
                """CREATE TABLE IF NOT EXISTS issues (
                    scope TEXT NOT NULL,
                    id TEXT NOT NULL,
                    identifier TEXT NOT NULL,
                    title TEXT NOT NULL,
                    description TEXT NOT NULL,
                    status TEXT NOT NULL,
                    status_name TEXT NOT NULL,
                    assignee_type TEXT NOT NULL,
                    assignee_id TEXT NOT NULL,
                    reactions_json TEXT NOT NULL,
                    synced_ms INTEGER NOT NULL,
                    parent_issue_id TEXT NOT NULL DEFAULT '',
                    creator_type TEXT NOT NULL DEFAULT '',
                    creator_id TEXT NOT NULL DEFAULT '',
                    stage INTEGER,
                    is_chat_share INTEGER NOT NULL DEFAULT 0,
                    updated_at TEXT NOT NULL DEFAULT '',
                    requester_id TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY (scope, id)
                )"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS issue_timeline (
                    scope TEXT NOT NULL,
                    issue_id TEXT NOT NULL,
                    id TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    actor_type TEXT NOT NULL,
                    actor_id TEXT NOT NULL,
                    actor_name TEXT NOT NULL,
                    actor_avatar TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    action TEXT NOT NULL,
                    details TEXT NOT NULL,
                    content TEXT NOT NULL,
                    parent_id TEXT NOT NULL,
                    deleted INTEGER NOT NULL,
                    atts_json TEXT NOT NULL,
                    reactions_json TEXT NOT NULL,
                    PRIMARY KEY (scope, issue_id, id)
                )"""
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_timeline_time ON issue_timeline (scope, issue_id, created_at)")

            db.execSQL(
                """CREATE TABLE IF NOT EXISTS drafts (
                    scope TEXT NOT NULL,
                    draft_key TEXT NOT NULL,
                    content TEXT NOT NULL,
                    updated_ms INTEGER NOT NULL,
                    PRIMARY KEY (scope, draft_key)
                )"""
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                runCatching { db.execSQL("ALTER TABLE agents ADD COLUMN can_invoke INTEGER NOT NULL DEFAULT 0") }
            }
            if (oldVersion < 3) {
                listOf(
                    "ALTER TABLE agents ADD COLUMN owner_id TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE agents ADD COLUMN is_owner INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE agents ADD COLUMN runtime_id TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE agents ADD COLUMN runtime_bound INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE agents ADD COLUMN model TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE agents ADD COLUMN thinking_level TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE agents ADD COLUMN service_tier TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE agents ADD COLUMN max_concurrent_tasks INTEGER NOT NULL DEFAULT 6",
                    "ALTER TABLE agents ADD COLUMN permission_mode TEXT NOT NULL DEFAULT 'private'",
                    "ALTER TABLE agents ADD COLUMN permission_ws INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE agents ADD COLUMN instructions TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE agents ADD COLUMN skills_json TEXT NOT NULL DEFAULT '[]'",
                ).forEach { sql -> runCatching { db.execSQL(sql) } }
            }
            if (oldVersion < 4) {
                runCatching { db.execSQL("ALTER TABLE chat_messages ADD COLUMN message_kind TEXT NOT NULL DEFAULT 'message'") }
            }
            if (oldVersion < 5) {
                listOf(
                    "ALTER TABLE issues ADD COLUMN parent_issue_id TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE issues ADD COLUMN creator_type TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE issues ADD COLUMN creator_id TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE issues ADD COLUMN stage INTEGER",
                    "ALTER TABLE issues ADD COLUMN is_chat_share INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE issues ADD COLUMN updated_at TEXT NOT NULL DEFAULT ''",
                ).forEach { sql -> runCatching { db.execSQL(sql) } }
            }
            if (oldVersion < 6) {
                runCatching { db.execSQL("ALTER TABLE issues ADD COLUMN requester_id TEXT NOT NULL DEFAULT ''") }
            }
            if (oldVersion < 7) {
                runCatching {
                    val knownNames = LinkedHashSet<String>().apply {
                        add("all")
                        add("所有人")
                    }
                    db.rawQuery(
                        """SELECT name FROM agents WHERE name != ''
                           UNION SELECT name FROM members WHERE name != ''
                           UNION SELECT DISTINCT actor_name FROM issue_timeline WHERE actor_name != ''""",
                        null
                    ).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0)?.trim().orEmpty()
                            if (name.isNotEmpty()) knownNames.add(name)
                        }
                    }
                    val staleKeys = mutableListOf<Pair<String, String>>()
                    db.rawQuery(
                        "SELECT scope, draft_key, content FROM drafts WHERE draft_key LIKE 'issue:%'",
                        null
                    ).use { c ->
                        while (c.moveToNext()) {
                            val sc = c.getString(0).orEmpty()
                            val dk = c.getString(1).orEmpty()
                            val content = c.getString(2).orEmpty()
                            if (isBareMentionOnlyText(content, knownNames)) {
                                staleKeys.add(sc to dk)
                            }
                        }
                    }
                    staleKeys.forEach { (sc, dk) ->
                        db.delete("drafts", "scope = ? AND draft_key = ?", arrayOf(sc, dk))
                    }
                }
            }
        }
    }
}
