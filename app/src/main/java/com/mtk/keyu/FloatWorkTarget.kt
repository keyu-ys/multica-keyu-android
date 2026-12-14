package com.mtk.keyu

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** 悬浮发送目标板块：聊天 / 工作。 */
enum class FloatChannel { CHAT, WORK }

/** 悬浮发送工作目标持久化与情境感知（App 内正在看某条任务时自动预锁定）。 */
object FloatTargetStore {
    private const val KEY_CHANNEL = "float_target_channel"
    private const val KEY_ISSUE_ID = "float_target_issue_id"
    private const val KEY_ISSUE_TITLE = "float_target_issue_title"
    private const val KEY_ISSUE_ROOT_TITLE = "float_target_issue_root_title"

    fun isForegroundIssue(issueId: String): Boolean =
        issueId.isNotEmpty() && AppState.appInForeground && AppState.foregroundIssueId == issueId

    fun initialChannel(prefs: SharedPreferences): FloatChannel {
        if (AppState.appInForeground && !AppState.foregroundIssueId.isNullOrEmpty()) {
            return FloatChannel.WORK
        }
        return if (prefs.getString(KEY_CHANNEL, "chat") == "work") FloatChannel.WORK else FloatChannel.CHAT
    }

    fun initialIssueId(prefs: SharedPreferences): String {
        if (AppState.appInForeground && !AppState.foregroundIssueId.isNullOrEmpty()) {
            return AppState.foregroundIssueId.orEmpty()
        }
        return prefs.getString(KEY_ISSUE_ID, "").orEmpty()
    }

    fun savedIssueTitle(prefs: SharedPreferences): String =
        prefs.getString(KEY_ISSUE_TITLE, "").orEmpty()

    fun savedIssueRootTitle(prefs: SharedPreferences): String =
        prefs.getString(KEY_ISSUE_ROOT_TITLE, "").orEmpty()

    fun rememberChannel(prefs: SharedPreferences, channel: FloatChannel) {
        prefs.edit().putString(KEY_CHANNEL, if (channel == FloatChannel.WORK) "work" else "chat").apply()
    }

    fun rememberIssue(
        prefs: SharedPreferences,
        issueId: String,
        title: String,
        rootTitle: String = title,
    ) {
        if (issueId.isEmpty()) return
        prefs.edit()
            .putString(KEY_ISSUE_ID, issueId)
            .putString(KEY_ISSUE_TITLE, title)
            .putString(KEY_ISSUE_ROOT_TITLE, rootTitle.ifEmpty { title })
            .apply()
    }
}

data class FloatWorkBranch(
    val id: String,
    val title: String,
    val isRoot: Boolean,
    val status: String,
    val assigneeType: String = "",
    val assigneeId: String = "",
    val assigneeName: String = "",
)

data class FloatWorkGroup(
    val rootId: String,
    val rootTitle: String,
    val rootIdentifier: String,
    val status: String,
    val unread: Boolean,
    val assigneeType: String = "",
    val assigneeId: String = "",
    val branches: List<FloatWorkBranch> = emptyList(),
)

data class FloatWorkSelection(
    val issueId: String,
    val rootId: String,
    val title: String,
    val rootTitle: String,
    val subLabel: String,
    val status: String,
    val assigneeType: String,
    val assigneeId: String,
    val isCurrentForeground: Boolean,
)

data class FloatMentionItem(
    val type: String, // agent | squad | member
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val roleTag: String = "",
    val isMine: Boolean = false,
    val ownerLabel: String = "",
) {
    val key: String get() = "$type:$id"
    val protocolToken: String get() = "[@$name](mention://$type/$id)"
}

private fun branchStatusRank(status: String): Int = when (status) {
    "in_progress" -> 0
    "in_review" -> 1
    "blocked" -> 2
    "todo" -> 3
    "backlog" -> 4
    "done" -> 5
    else -> 6
}

/** 刷新悬浮面板/确认卡所需的工作数据（同源收件箱 + 拓扑 + 协作成员/小队/当前任务运行态）。 */
suspend fun refreshFloatWorkData(
    api: Api,
    prefs: SharedPreferences,
    scopeKey: String,
    selectedIssueId: String,
) = withContext(Dispatchers.IO) {
    WorkCache.hydrateTopology(prefs, scopeKey)
    if (WorkCache.items.isEmpty()) {
        WorkCache.getInbox(scopeKey)
    }
    val myUserId = prefs.getString("user_id", "").orEmpty()
    val hiddenShares = prefs.getStringSet("hidden_my_shares", emptySet()).orEmpty()
    val hiddenWs = prefs.getStringSet("hidden_ws_issues", emptySet()).orEmpty()
    coroutineScope {
        val inboxDef = async { runCatching { api.inbox() }.getOrNull() }
        val sharesDef = async { runCatching { api.myChatShares() }.getOrNull() }
        val inProgDef = async { runCatching { api.inProgressIssues() }.getOrDefault(emptyList()) }
        val inRevDef = async { runCatching { api.issuesByStatus("in_review") }.getOrDefault(emptyList()) }
        val todoDef = async { runCatching { api.issuesByStatus("todo") }.getOrDefault(emptyList()) }
        val blockedDef = async { runCatching { api.issuesByStatus("blocked") }.getOrDefault(emptyList()) }
        val topoDef = async { runCatching { api.recentIssueRefs(100) }.getOrNull() }
        val agentsDef = async {
            runCatching { api.agents(force = false) }.getOrNull()
        }
        val archivedAgentsDef = async {
            runCatching { api.archivedAgents(force = false) }.getOrNull()
        }
        val squadsDef = async {
            runCatching { api.squads(force = false) }.getOrNull()
        }
        val membersDef = async {
            runCatching { api.members() }.getOrNull()
        }
        val issueDef = async {
            if (selectedIssueId.isNotEmpty() && WorkCache.getIssue(scopeKey, selectedIssueId) == null) {
                runCatching { api.issue(selectedIssueId) }.getOrNull()
            } else null
        }

        val activeWsRefs = (inProgDef.await() + inRevDef.await() + todoDef.await() + blockedDef.await())
            .associateBy { it.id }.values.toList()
        val recentRefs = topoDef.await().orEmpty()
        val allTopoRefs = (recentRefs + activeWsRefs)
        if (allTopoRefs.isNotEmpty()) WorkCache.mergeTopology(prefs, scopeKey, allTopoRefs)
        val shares = sharesDef.await()?.also { WorkCache.myShares = it } ?: WorkCache.myShares
        inboxDef.await()?.let { rawInbox ->
            val withShares = mergeMyShares(rawInbox, shares, myUserId, hiddenShares)
            val merged = mergeWorkspaceActive(withShares, activeWsRefs, hiddenWs)
            // 与工作列表保持同一套父节点溯源补齐，确保深层子/孙单归拢到同一个开端总目标
            val inboxDistinctIds = merged.mapNotNull { it.issueId.takeIf { id -> id.isNotEmpty() } }.distinct()
            val fetchedMissing = mutableListOf<InProgressRef>()
            var frontier = inboxDistinctIds.filter { !WorkCache.topologyRefs.containsKey(it) }.take(12)
            var hop = 0
            while (frontier.isNotEmpty() && hop++ < 4) {
                val briefs = frontier.map { mid ->
                    async { runCatching { api.issue(mid) }.getOrNull() }
                }.awaitAll().filterNotNull()
                val refs = briefs.map { b ->
                    InProgressRef(
                        id = b.id,
                        parentId = b.parentIssueId,
                        identifier = b.identifier,
                        title = b.title,
                        status = b.status,
                        assigneeType = b.assigneeType,
                        assigneeId = b.assigneeId,
                        updatedAt = b.updatedAt,
                        creatorType = b.creatorType,
                        creatorId = b.creatorId,
                        requesterId = b.requesterId,
                    )
                }
                if (refs.isEmpty()) break
                fetchedMissing += refs
                refs.forEach { WorkCache.topologyRefs[it.id] = it }
                val nextParents = buildSet {
                    inboxDistinctIds.forEach { cid ->
                        var cur = cid
                        var d = 0
                        while (d++ < 4) {
                            val pid = WorkCache.topologyRefs[cur]?.parentId.orEmpty()
                            if (pid.isEmpty()) break
                            if (!WorkCache.topologyRefs.containsKey(pid)) {
                                add(pid)
                                break
                            }
                            cur = pid
                        }
                    }
                }
                frontier = nextParents.take(10)
            }
            if (fetchedMissing.isNotEmpty()) {
                WorkCache.mergeTopology(prefs, scopeKey, fetchedMissing)
            }
            val adjusted = WorkCache.applyRecentReads(merged)
            WorkCache.setInbox(scopeKey, adjusted)
            AppState.workUnread.intValue = workUnreadOf(adjusted)
        }
        agentsDef.await()?.let { a -> if (a.isNotEmpty()) LocalStore.saveAgents(scopeKey, a) }
        archivedAgentsDef.await()
        squadsDef.await()
        membersDef.await()?.let { m -> if (m.isNotEmpty()) LocalStore.saveMembers(scopeKey, m) }
        issueDef.await()?.let { iss -> WorkCache.setIssue(scopeKey, iss) }
    }
}

/**
 * 构建悬浮发送工作选择器列表：
 * - 严格与工作列表「全部」栏 100% 同源、同序（仅来自 `WorkCache.getInbox(scopeKey)` 经 `groupInbox(..., relevantOnly = false)` 按开端总目标归拢）；
 * - 绝不混入工作区其他人的任务或收件箱之外的无关任务（仅当用户此刻正在 App 前台查看某条任务且它不在收件箱时，额外置顶该当前任务以便顺手发送）；
 * - 多分支任务支持行内展开选总单或任意子单；不包含「新建工作任务」。
 */
fun buildFloatWorkGroups(
    prefs: SharedPreferences,
    scopeKey: String,
    foregroundIssueId: String = if (AppState.appInForeground) AppState.foregroundIssueId.orEmpty() else "",
): List<FloatWorkGroup> {
    val inboxItems = WorkCache.getInbox(scopeKey)
    val inboxGroups = groupInbox(inboxItems, relevantOnly = false).filter { it.rootIssueId.isNotEmpty() }
    val seenRoots = LinkedHashSet<String>()
    val result = ArrayList<FloatWorkGroup>()

    fun buildBranches(rootId: String, rootTitle: String, rootStatus: String, rootAssigneeType: String, rootAssigneeId: String): List<FloatWorkBranch> {
        val descendants = WorkCache.descendantsOfRoot(rootId)
        if (descendants.isEmpty()) return emptyList()
        val rootAssigneeName = if (rootAssigneeId.isNotEmpty()) WorkText.actorName(rootAssigneeType, rootAssigneeId) else ""
        val rootBranch = FloatWorkBranch(
            id = rootId,
            title = rootTitle,
            isRoot = true,
            status = rootStatus,
            assigneeType = rootAssigneeType,
            assigneeId = rootAssigneeId,
            assigneeName = rootAssigneeName,
        )
        val childBranches = descendants
            .sortedWith(compareBy<InProgressRef> { branchStatusRank(it.status) }.thenByDescending { it.updatedAt })
            .map { ref ->
                FloatWorkBranch(
                    id = ref.id,
                    title = ref.title.ifEmpty { ref.identifier.ifEmpty { "子任务" } },
                    isRoot = false,
                    status = ref.status,
                    assigneeType = ref.assigneeType,
                    assigneeId = ref.assigneeId,
                    assigneeName = if (ref.assigneeId.isNotEmpty()) WorkText.actorName(ref.assigneeType, ref.assigneeId) else "",
                )
            }
        return listOf(rootBranch) + childBranches
    }

    fun addRoot(rootId: String, titleFallback: String, identFallback: String, statusFallback: String, unread: Boolean) {
        if (rootId.isEmpty() || !seenRoots.add(rootId)) return
        val ref = WorkCache.topologyRefs[rootId]
        val brief = WorkCache.getIssue(scopeKey, rootId)
        val rootTitle = ref?.title?.takeIf { it.isNotBlank() }
            ?: brief?.title?.takeIf { it.isNotBlank() }
            ?: titleFallback.ifBlank { identFallback.ifBlank { "未命名工作" } }
        val rootIdent = ref?.identifier?.takeIf { it.isNotBlank() }
            ?: brief?.identifier?.takeIf { it.isNotBlank() }
            ?: identFallback
        val rootStatus = ref?.status?.takeIf { it.isNotBlank() }
            ?: brief?.status?.takeIf { it.isNotBlank() }
            ?: statusFallback
        val aType = ref?.assigneeType?.ifEmpty { brief?.assigneeType.orEmpty() }.orEmpty()
        val aId = ref?.assigneeId?.ifEmpty { brief?.assigneeId.orEmpty() }.orEmpty()
        val branches = buildBranches(rootId, rootTitle, rootStatus, aType, aId)
        result.add(
            FloatWorkGroup(
                rootId = rootId,
                rootTitle = rootTitle,
                rootIdentifier = rootIdent,
                status = rootStatus,
                unread = unread,
                assigneeType = aType,
                assigneeId = aId,
                branches = branches,
            )
        )
    }

    // 1. 仅当此刻正处于某条任务详情前台时，将该当前任务置顶方便顺手直发
    if (foregroundIssueId.isNotEmpty()) {
        val fgRoot = WorkCache.resolveRootIssueId(foregroundIssueId).ifEmpty { foregroundIssueId }
        val hitInbox = inboxGroups.firstOrNull { it.rootIssueId == fgRoot }
        if (hitInbox != null) {
            addRoot(hitInbox.rootIssueId, hitInbox.rootTitle, hitInbox.rootIdentifier, hitInbox.latest.issueStatus, hitInbox.unread > 0)
        } else {
            val brief = WorkCache.getIssue(scopeKey, fgRoot) ?: WorkCache.getIssue(scopeKey, foregroundIssueId)
            addRoot(fgRoot, brief?.title.orEmpty(), brief?.identifier.orEmpty(), brief?.status.orEmpty(), false)
        }
    }

    // 2. 严格按工作列表「全部」栏原样同源条目与顺序展示（不混入其他无关工作区任务）
    for (g in inboxGroups) {
        addRoot(g.rootIssueId, g.rootTitle, g.rootIdentifier, g.latest.issueStatus, g.unread > 0)
    }

    return result
}

fun floatGroupsContainIssue(groups: List<FloatWorkGroup>, issueId: String): Boolean {
    if (issueId.isEmpty()) return false
    return groups.any { g -> g.rootId == issueId || g.branches.any { it.id == issueId } }
}

fun resolveFloatWorkSelection(
    prefs: SharedPreferences,
    scopeKey: String,
    issueId: String,
    groups: List<FloatWorkGroup>,
): FloatWorkSelection? {
    if (issueId.isEmpty()) return null
    val rootId = WorkCache.resolveRootIssueId(issueId).ifEmpty { issueId }
    val group = groups.firstOrNull { it.rootId == rootId }
    val branch = group?.branches?.firstOrNull { it.id == issueId }
    val ref = WorkCache.topologyRefs[issueId]
    val rootRef = WorkCache.topologyRefs[rootId]
    val brief = WorkCache.getIssue(scopeKey, issueId)
    val rootBrief = WorkCache.getIssue(scopeKey, rootId)

    val rootTitle = group?.rootTitle?.takeIf { it.isNotBlank() }
        ?: rootRef?.title?.takeIf { it.isNotBlank() }
        ?: rootBrief?.title?.takeIf { it.isNotBlank() }
        ?: FloatTargetStore.savedIssueRootTitle(prefs).takeIf { it.isNotBlank() }
        ?: ref?.title?.takeIf { it.isNotBlank() }
        ?: brief?.title?.takeIf { it.isNotBlank() }
        ?: FloatTargetStore.savedIssueTitle(prefs).ifBlank { "工作任务" }

    val ownTitle = branch?.title?.takeIf { it.isNotBlank() }
        ?: ref?.title?.takeIf { it.isNotBlank() }
        ?: brief?.title?.takeIf { it.isNotBlank() }
        ?: rootTitle

    val isSub = issueId != rootId
    val subLabel = when {
        isSub -> "支线 · $ownTitle"
        group != null && group.branches.size > 1 -> "总单"
        else -> ""
    }
    val status = branch?.status?.ifEmpty { null }
        ?: ref?.status?.ifEmpty { null }
        ?: brief?.status?.ifEmpty { null }
        ?: group?.status.orEmpty()
    val aType = branch?.assigneeType?.ifEmpty { null }
        ?: ref?.assigneeType?.ifEmpty { null }
        ?: brief?.assigneeType?.ifEmpty { null }
        ?: group?.assigneeType.orEmpty()
    val aId = branch?.assigneeId?.ifEmpty { null }
        ?: ref?.assigneeId?.ifEmpty { null }
        ?: brief?.assigneeId?.ifEmpty { null }
        ?: group?.assigneeId.orEmpty()

    return FloatWorkSelection(
        issueId = issueId,
        rootId = rootId,
        title = if (isSub) ownTitle else rootTitle,
        rootTitle = rootTitle,
        subLabel = subLabel,
        status = status,
        assigneeType = aType,
        assigneeId = aId,
        isCurrentForeground = FloatTargetStore.isForegroundIssue(issueId),
    )
}

/** 构造快捷 + @对象 候选项（当前任务负责人优先 → 我的/共享智能体 → 小队 → 同事）。 */
fun buildFloatMentionCandidates(
    selection: FloatWorkSelection?,
    myUserId: String,
): List<FloatMentionItem> {
    val map = LinkedHashMap<String, FloatMentionItem>()
    fun put(
        type: String,
        id: String,
        name: String,
        avatar: String?,
        roleTag: String,
        isMine: Boolean = false,
        ownerLabel: String = "",
    ) {
        if (id.isEmpty() || name.isBlank()) return
        map.putIfAbsent("$type:$id", FloatMentionItem(type, id, name, avatar, roleTag, isMine, ownerLabel))
    }

    // 1. 当前任务负责人置顶（若为智能体则检查可调用权限并附带归属）
    if (selection != null && selection.assigneeId.isNotEmpty() && selection.assigneeType in setOf("agent", "squad", "member")) {
        val canAdd = selection.assigneeType != "agent" || AppState.canInvokeAgent(selection.assigneeId)
        if (canAdd) {
            val assigneeAgent = if (selection.assigneeType == "agent") AppState.agent(selection.assigneeId) else null
            val ownerName = if (assigneeAgent != null && !assigneeAgent.isOwner) {
                AppState.members[assigneeAgent.ownerId]?.name?.trim().orEmpty()
            } else ""
            put(
                type = selection.assigneeType,
                id = selection.assigneeId,
                name = WorkText.actorName(selection.assigneeType, selection.assigneeId),
                avatar = WorkText.actorAvatar(selection.assigneeType, selection.assigneeId),
                roleTag = "负责人",
                isMine = assigneeAgent?.isOwner ?: false,
                ownerLabel = ownerName,
            )
        }
    }

    // 2. 可调用智能体（我的智能体优先，其次按最近活跃会话顺序）
    val recentOrder = AppState.sessions.map { it.agentId }.distinct()
    val invAgents = AppState.invocableAgents().sortedWith(
        compareByDescending<Agent> { it.isOwner }
            .thenBy { val idx = recentOrder.indexOf(it.id); if (idx >= 0) idx else Int.MAX_VALUE }
            .thenBy { it.name.lowercase() }
    )
    invAgents.forEach { a ->
        val ownerName = if (!a.isOwner) AppState.members[a.ownerId]?.name?.trim().orEmpty() else ""
        val tag = when {
            a.isOwner -> ""
            ownerName.isNotEmpty() -> "$ownerName 共享"
            else -> "共享"
        }
        put("agent", a.id, a.name, a.avatarUrl, tag, isMine = a.isOwner, ownerLabel = ownerName)
    }

    // 3. 可调用小队
    AppState.invocableSquads().forEach { s -> put("squad", s.id, s.name, s.avatarUrl, "小队") }

    // 4. 工作区同事（排除自己）
    AppState.members.values
        .filter { it.userId.isNotEmpty() && it.userId != myUserId }
        .sortedBy { it.name.lowercase() }
        .forEach { m -> put("member", m.userId, m.name, m.avatarUrl, "同事") }

    return map.values.toList()
}

/** 将 Outbox 文字与额外选择的 @对象 合并为带完整 mention:// 协议的评论正文。 */
fun buildFloatWorkCommentText(
    items: List<Outbox.Item>,
    extraMentions: List<FloatMentionItem>,
): String {
    val hasCollage = items.any { it.shot?.name?.startsWith("collage_") == true }
    val rawNotes = StringBuilder()
    items.forEachIndexed { i, it ->
        val trimmed = it.note.trim()
        if (trimmed.isNotEmpty()) {
            if (rawNotes.isNotEmpty()) rawNotes.append("\n")
            rawNotes.append(if (items.size > 1) "${i + 1}. $trimmed" else trimmed)
        }
    }
    val resolvedBody = resolveInlineMentions(rawNotes.toString())
    val mentionPrefix = extraMentions.joinToString(" ") { it.protocolToken }
    val bodyOrFallback = resolvedBody.ifEmpty {
        if (hasCollage) "（见连续操作录帧拼图）" else "（见截图）"
    }
    return if (mentionPrefix.isEmpty()) bodyOrFallback else "$mentionPrefix $bodyOrFallback"
}

/** 解析用户手打在速记中的 `@名字`，转为服务端标准 `[@名字](mention://type/id)`。 */
private fun resolveInlineMentions(rawText: String): String {
    if (rawText.isBlank() || !rawText.contains('@')) return rawText.trim()
    val targets = LinkedHashMap<String, Triple<String, String, String>>() // lowercaseName -> (type, id, displayName)
    AppState.allAgents().forEach { targets.putIfAbsent(it.name.lowercase(), Triple("agent", it.id, it.name)) }
    AppState.allSquads().forEach { targets.putIfAbsent(it.name.lowercase(), Triple("squad", it.id, it.name)) }
    AppState.members.values.forEach { targets.putIfAbsent(it.name.lowercase(), Triple("member", it.userId, it.name)) }
    targets.putIfAbsent("all", Triple("all", "all", "all"))
    targets.putIfAbsent("所有人", Triple("all", "all", "all"))

    var out = rawText
    for ((_, triple) in targets.entries.sortedByDescending { it.key.length }) {
        val (type, id, name) = triple
        val matchName = if (type == "all") {
            if (out.contains("@所有人")) "所有人" else "all"
        } else name
        val token = "@$matchName"
        if (!out.contains(token, ignoreCase = true)) continue
        val escaped = Regex.escape(token)
        val lastChar = matchName.lastOrNull()
        val tailBoundary = if (lastChar != null && (lastChar in 'a'..'z' || lastChar in 'A'..'Z' || lastChar in '0'..'9' || lastChar == '_' || lastChar == '-')) {
            "(?![A-Za-z0-9_-])"
        } else ""
        val re = Regex("(?<!\\[)$escaped$tailBoundary(?!\\]\\(mention://)", RegexOption.IGNORE_CASE)
        if (re.containsMatchIn(out)) {
            val label = if (type == "all") "all" else name
            out = re.replace(out) { "[@$label](mention://$type/$id)" }
        }
    }
    return out.trim()
}

/** 将 Outbox 打包发送到指定工作任务（上传截图/崩溃日志附件 + 评论 + 页面上下文 + 可选单次跳过触发）。 */
suspend fun sendOutboxToWork(
    api: Api,
    prefs: SharedPreferences,
    targetIssueId: String,
    selection: FloatWorkSelection?,
    snapshot: List<Outbox.Item>,
    extraMentions: List<FloatMentionItem>,
    suppressedAgentIds: Set<String>,
    extraContextText: String = "",
    extraTextFiles: List<Pair<String, String>> = emptyList(),
): CommentPostResult = withContext(Dispatchers.IO) {
    val attachmentIds = ArrayList<String>()
    snapshot.forEach { it ->
        it.shot?.takeIf { f -> f.exists() }?.let { f ->
            val mime = if (f.name.endsWith(".jpg", true) || f.name.endsWith(".jpeg", true)) "image/jpeg" else "image/png"
            attachmentIds.add(api.uploadForIssue(targetIssueId, f.name, mime, f.readBytes()))
        }
    }
    extraTextFiles.forEach { (fileName, content) ->
        if (content.isNotBlank()) {
            attachmentIds.add(api.uploadForIssue(targetIssueId, fileName, "text/plain", content.toByteArray(Charsets.UTF_8)))
        }
    }
    val baseText = buildFloatWorkCommentText(snapshot, extraMentions)
    val text = buildString {
        append(baseText)
        if (extraContextText.isNotBlank()) {
            if (isNotEmpty()) append("\n\n")
            append(extraContextText)
        }
    }
    val res = api.comment(
        issueId = targetIssueId,
        text = text,
        attachmentIds = attachmentIds,
        steer = false,
        parentId = null,
        suppressAgentIds = suppressedAgentIds.toList(),
    )
    FloatTargetStore.rememberChannel(prefs, FloatChannel.WORK)
    FloatTargetStore.rememberIssue(
        prefs = prefs,
        issueId = targetIssueId,
        title = selection?.title ?: FloatTargetStore.savedIssueTitle(prefs),
        rootTitle = selection?.rootTitle ?: FloatTargetStore.savedIssueRootTitle(prefs),
    )
    runCatching {
        val active = api.activeIssueTasks(targetIssueId)
        WorkCache.setActiveTasks(targetIssueId, active)
    }
    res
}

// ==================== 白色发送确认卡：工作目标选择器（浅色原生极简风） ====================

@Composable
fun FloatWorkPickerLight(
    groups: List<FloatWorkGroup>,
    selectedIssueId: String,
    onSelect: (issueId: String, title: String, rootTitle: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var expandedRootId by remember(selectedIssueId) {
        mutableStateOf(
            groups.firstOrNull { g -> g.branches.any { it.id == selectedIssueId } }?.rootId.orEmpty()
        )
    }

    val filtered = remember(groups, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) groups
        else groups.filter { g ->
            g.rootTitle.lowercase().contains(q) ||
                g.rootIdentifier.lowercase().contains(q) ||
                g.branches.any { it.title.lowercase().contains(q) }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brand.SurfaceAlt)
            .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
            .padding(6.dp)
    ) {
        if (groups.size > 4 || query.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color.White)
                    .border(0.6.dp, Brand.Border, RoundedCornerShape(9.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcons.Search(Brand.Subtle, 14.dp)
                Spacer(Modifier.width(7.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text("筛选工作任务", fontSize = 12.5.sp, color = Brand.Subtle)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Brand.Ink, fontSize = 12.5.sp),
                        cursorBrush = SolidColor(Brand.Navy),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "清除",
                        tint = Brand.Subtle,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable { query = "" }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Text(
                if (query.isEmpty()) "暂无可选工作任务" else "未找到匹配任务",
                fontSize = 13.sp,
                color = Brand.Muted,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 200.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(filtered, key = { it.rootId }) { g ->
                    val hasBranches = g.branches.size > 1
                    val isExpanded = hasBranches && (expandedRootId == g.rootId || query.isNotBlank())
                    val isRootSel = g.rootId == selectedIssueId && !hasBranches
                    val isGroupContainingSel = g.rootId == selectedIssueId || g.branches.any { it.id == selectedIssueId }

                    Column {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isRootSel) Brand.LavenderSoft else Color.Transparent)
                                .clickable {
                                    if (hasBranches) {
                                        expandedRootId = if (expandedRootId == g.rootId) "" else g.rootId
                                    } else {
                                        onSelect(g.rootId, g.rootTitle, g.rootTitle)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (g.unread) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Brand.Navy)
                                )
                                Spacer(Modifier.width(7.dp))
                            }
                            Text(
                                g.rootTitle,
                                fontSize = 13.5.sp,
                                fontWeight = if (isGroupContainingSel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isGroupContainingSel) Brand.Navy else Brand.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            if (hasBranches) {
                                Text(
                                    "${g.branches.size - 1} 子单",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Brand.Navy,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Brand.LavenderSoft)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Icon(
                                    if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = Brand.Muted,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Text(
                                    WorkText.statusLabel(g.status),
                                    fontSize = 11.sp,
                                    color = Brand.Subtle
                                )
                                if (isRootSel) {
                                    Spacer(Modifier.width(5.dp))
                                    Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(15.dp))
                                }
                            }
                        }

                        if (isExpanded) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, top = 2.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                g.branches.forEach { b ->
                                    val bSel = b.id == selectedIssueId
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (bSel) Color.White else Color.Transparent)
                                            .clickable { onSelect(b.id, b.title, g.rootTitle) }
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            if (b.isRoot) "总单" else "子单",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (bSel) Brand.Navy else Brand.Muted,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(if (bSel) Brand.LavenderSoft else Color(0xFFECEEF3))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            if (b.isRoot) g.rootTitle else b.title,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (bSel) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (bSel) Brand.Navy else Brand.InkSoft,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (b.assigneeName.isNotEmpty()) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                b.assigneeName,
                                                fontSize = 11.sp,
                                                color = Brand.Subtle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 82.dp)
                                            )
                                        }
                                        if (bSel) {
                                            Spacer(Modifier.width(5.dp))
                                            Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== 白色发送确认卡：触发预览 + 快捷 + @对象 ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatWorkTriggerSection(
    triggerPreview: CommentTriggerPreview,
    loadingPreview: Boolean,
    suppressedAgentIds: Set<String>,
    extraMentions: List<FloatMentionItem>,
    candidates: List<FloatMentionItem>,
    enabled: Boolean,
    onSuppressAgent: (String) -> Unit,
    onRestoreSuppressed: () -> Unit,
    onToggleMention: (FloatMentionItem) -> Unit,
) {
    var showMentionPicker by remember { mutableStateOf(false) }
    var mentionQuery by remember { mutableStateOf("") }

    val pickedKeys = remember(extraMentions) { extraMentions.map { it.key }.toSet() }
    val pickedAgentIds = remember(extraMentions) {
        extraMentions.filter { it.type == "agent" }.map { it.id }.toSet()
    }
    // 未被显式 @ 覆盖的默认/服务端触发智能体
    val implicitAgents = remember(triggerPreview.agents, pickedAgentIds) {
        triggerPreview.agents.filter { it.id !in pickedAgentIds }
    }
    val activeImplicitAgents = remember(implicitAgents, suppressedAgentIds) {
        implicitAgents.filter { it.id !in suppressedAgentIds }
    }
    val allImplicitSuppressed = implicitAgents.isNotEmpty() && activeImplicitAgents.isEmpty() && extraMentions.isEmpty()

    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (loadingPreview && activeImplicitAgents.isEmpty() && extraMentions.isEmpty() && !allImplicitSuppressed) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brand.SurfaceAlt)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    MiniIndigoSpinner(10.dp)
                    Text("检测触发", fontSize = 11.5.sp, color = Brand.Muted)
                }
            }

            // 默认触发智能体（点 × 单次跳过，不惊动 AI）
            activeImplicitAgents.forEach { a ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brand.LavenderSoft)
                        .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "将触发 · ${a.name}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Navy,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "跳过触发",
                        tint = Brand.Navy.copy(alpha = 0.72f),
                        modifier = Modifier
                            .size(14.dp)
                            .clickable(enabled = enabled) { onSuppressAgent(a.id) }
                    )
                }
            }

            // 已跳过全部默认触发：轻点可恢复
            if (allImplicitSuppressed) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brand.Surface)
                        .clickable(enabled = enabled) { onRestoreSuppressed() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("仅留痕，不触发", fontSize = 11.5.sp, color = Brand.Muted)
                }
            }

            // 显式补选的 @对象
            extraMentions.forEach { m ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brand.Ink)
                        .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "@${m.name}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "移除",
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier
                            .size(14.dp)
                            .clickable(enabled = enabled) { onToggleMention(m) }
                    )
                }
            }

            // 快捷 + @ 入口
            Row(
                Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (showMentionPicker) Brand.LavenderSoft else Color.White)
                    .border(
                        width = 0.7.dp,
                        color = if (showMentionPicker) Brand.Lavender else Brand.Border,
                        shape = RoundedCornerShape(99.dp)
                    )
                    .clickable(enabled = enabled) { showMentionPicker = !showMentionPicker }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    "+ @",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (showMentionPicker) Brand.Navy else Brand.InkSoft
                )
            }
        }

        AnimatedVisibility(visible = showMentionPicker) {
            val mineAgents = remember(candidates) { candidates.filter { it.type == "agent" && it.isMine } }
            val sharedAgents = remember(candidates) { candidates.filter { it.type == "agent" && !it.isMine } }
            val memberItems = remember(candidates) { candidates.filter { it.type == "member" } }
            val squadItems = remember(candidates) { candidates.filter { it.type == "squad" } }
            val floatCats = remember(mineAgents.size, sharedAgents.size, memberItems.size, squadItems.size) {
                buildList {
                    if (mineAgents.isNotEmpty()) add("mine" to "我的")
                    if (sharedAgents.isNotEmpty()) add("shared" to "共享")
                    if (memberItems.isNotEmpty()) add("member" to "同事")
                    if (squadItems.isNotEmpty()) add("squad" to "小队")
                }
            }
            var floatCat by remember { mutableStateOf(floatCats.firstOrNull()?.first ?: "mine") }
            LaunchedEffect(floatCats) {
                if (floatCats.none { it.first == floatCat }) {
                    floatCat = floatCats.firstOrNull()?.first ?: "mine"
                }
            }
            val isSearchingFloat = mentionQuery.trim().isNotEmpty()
            val filtered = remember(candidates, mineAgents, sharedAgents, memberItems, squadItems, floatCat, mentionQuery) {
                val q = mentionQuery.trim().lowercase()
                if (q.isNotEmpty()) {
                    candidates.filter {
                        it.name.lowercase().contains(q) ||
                            it.roleTag.lowercase().contains(q) ||
                            it.ownerLabel.lowercase().contains(q)
                    }
                } else {
                    when (floatCat) {
                        "mine" -> mineAgents
                        "shared" -> sharedAgents
                        "member" -> memberItems
                        "squad" -> squadItems
                        else -> candidates
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brand.SurfaceAlt)
                    .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                    .padding(6.dp)
            ) {
                if (!isSearchingFloat && floatCats.size > 1) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 5.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        floatCats.forEach { (key, label) ->
                            val active = floatCat == key
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) Color.White else Color.Transparent)
                                    .border(
                                        width = if (active) 0.5.dp else 0.dp,
                                        color = if (active) Brand.Border else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable(enabled = enabled) { floatCat = key }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) Brand.Navy else Brand.Muted,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                if (candidates.size > 6 || mentionQuery.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 5.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .border(0.6.dp, Brand.Border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcons.Search(Brand.Subtle, 13.dp)
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.weight(1f)) {
                            if (mentionQuery.isEmpty()) {
                                Text("搜索智能体、小队或同事（自动搜全部）", fontSize = 12.sp, color = Brand.Subtle)
                            }
                            BasicTextField(
                                value = mentionQuery,
                                onValueChange = { mentionQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Brand.Ink, fontSize = 12.sp),
                                cursorBrush = SolidColor(Brand.Navy),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        "暂无可提及对象",
                        fontSize = 12.5.sp,
                        color = Brand.Muted,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 164.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(filtered, key = { it.key }) { item ->
                            val sel = item.key in pickedKeys
                            val displayTag = when {
                                item.roleTag.isNotEmpty() -> item.roleTag
                                isSearchingFloat && item.type == "agent" && item.isMine -> "我的"
                                else -> ""
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (sel) Brand.LavenderSoft else Color.Transparent)
                                    .clickable(enabled = enabled) { onToggleMention(item) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ActorAvatar(
                                    actorType = item.type,
                                    actorId = item.id,
                                    name = item.name,
                                    avatarUrl = item.avatarUrl,
                                    size = 24.dp,
                                    badgeSurfaceColor = if (sel) Brand.LavenderSoft else Brand.SurfaceAlt
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    item.name,
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) Brand.Navy else Brand.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (displayTag.isNotEmpty()) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        displayTag,
                                        fontSize = 11.sp,
                                        color = if (displayTag == "我的") Brand.Navy else Brand.Subtle
                                    )
                                }
                                if (sel) {
                                    Spacer(Modifier.width(5.dp))
                                    Icon(Icons.Default.Check, null, tint = Brand.Navy, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
