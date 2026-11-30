package com.mtk.keyu

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs

// ============================================================
// 文案与分组
// ============================================================

object WorkText {
    /** 「与我相关」：需要我看/回的通知（含表情回应）；状态、优先级、日期等变更只在「全部」里出现。 */
    val relevantTypes = setOf(
        "mentioned", "issue_assigned", "new_comment", "reaction_added", "task_failed",
        "agent_blocked", "agent_completed", "task_completed", "review_requested",
        "quick_create_failed", "doc_mentioned", "doc_comment", "share_created"
    )

    fun isRelevant(i: InboxItem) = i.type in relevantTypes

    fun statusLabel(status: String, name: String = ""): String = name.ifEmpty {
        when (status) {
            "backlog" -> "待规划"
            "todo" -> "待办"
            "in_progress" -> "进行中"
            "in_review" -> "待验收"
            "done" -> "已完成"
            "blocked" -> "已阻塞"
            "cancelled" -> "已取消"
            else -> status
        }
    }

    fun priorityLabel(p: String): String = when (p) {
        "urgent" -> "紧急"; "high" -> "高"; "medium" -> "中"; "low" -> "低"; "none", "" -> "无"
        else -> p
    }

    fun actorName(type: String, id: String, fallback: String = ""): String = when (type) {
        "agent" -> AppState.agentName(id) ?: fallback.ifEmpty { "智能体" }
        "member" -> AppState.members[id]?.name ?: fallback.ifEmpty { "同事" }
        "system" -> "系统"
        else -> fallback.ifEmpty { "Multica" }
    }

    fun actorAvatar(type: String, id: String, fallback: String = ""): String? = when (type) {
        "agent" -> AppState.agent(id)?.avatarUrl
        "member" -> AppState.members[id]?.avatarUrl ?: fallback
        else -> null
    }?.ifEmpty { null } ?: fallback.ifEmpty { null }

    private fun detail(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key) }.getOrDefault("")

    fun inboxVerb(i: InboxItem): String = when (i.type) {
        "new_comment" -> "评论了"
        "mentioned" -> "提到了你"
        "issue_assigned" -> "把任务派给了你"
        "unassigned" -> "取消了你的指派"
        "assignee_changed" -> "更换了负责人"
        "status_changed" -> "状态改为 " + statusLabel(detail(i.details, "to").ifEmpty { i.issueStatus })
        "priority_changed" -> "调整了优先级"
        "start_date_changed", "due_date_changed" -> "调整了日期"
        "task_failed" -> "执行失败"
        "agent_blocked" -> "被阻塞，需要你处理"
        "agent_completed", "task_completed" -> "完成了"
        "reaction_added" -> {
            val emoji = detail(i.details, "emoji")
            val isComment = detail(i.details, "comment_id").isNotEmpty()
            when {
                emoji.isNotEmpty() && isComment -> "用 $emoji 回应了你的评论"
                emoji.isNotEmpty() -> "用 $emoji 回应了任务"
                else -> "回应了你"
            }
        }
        "issue_created" -> "新建了任务"
        "issue_subscribed" -> "你已关注"
        "review_requested" -> "请你验收"
        "doc_comment" -> "评论了文档"
        "doc_mentioned" -> "在文档中提到了你"
        "quick_create_done" -> "快速创建完成"
        "quick_create_failed" -> "快速创建失败"
        "share_created" -> detail(i.details, "to").let { if (it.isNotEmpty()) "分享给 $it" else "分享到了工作区" }
        else -> "有新动态"
    }

    fun activityText(e: TimelineEntry): String {
        val who = actorName(e.actorType, e.actorId, e.actorName)
        val verb = when (e.action) {
            "created" -> "创建了任务"
            "status_changed" -> "将状态改为 " + statusLabel(detail(e.details, "to"))
            "assignee_changed" -> {
                val toType = detail(e.details, "to_type"); val toId = detail(e.details, "to_id")
                when {
                    toId.isEmpty() -> "取消了指派"
                    toType == e.actorType && toId == e.actorId -> "认领了任务"
                    else -> "指派给 " + actorName(toType, toId)
                }
            }
            "priority_changed" -> "将优先级改为 " + priorityLabel(detail(e.details, "to"))
            "title_changed" -> "修改了标题"
            "description_changed", "description_updated" -> "更新了描述"
            "task_completed" -> "完成了一次执行"
            "task_failed" -> "执行失败"
            "duplicate_marked" -> "标记为重复任务"
            "duplicate_unmarked" -> "取消了重复标记"
            "duplicate_added", "duplicate_removed" -> "调整了重复任务"
            "squad_handoff" -> "移交了任务"
            "squad_leader_evaluated" -> "评估了任务"
            "environment_controlled" -> "操作了运行环境"
            "pr_auto_complete_changed" -> "调整了 PR 自动完成"
            "due_date_changed", "start_date_changed" -> "调整了日期"
            "label_added", "labels_changed" -> "调整了标签"
            "parent_changed" -> "调整了父任务"
            "project_changed" -> "调整了所属项目"
            else -> "更新了任务"
        }
        return "$who $verb"
    }
}

data class InboxGroup(
    val key: String,
    val latest: InboxItem,
    val items: List<InboxItem>,
) {
    val unread get() = items.count { !it.read }
}

/** 「我发起」的分享在收件箱里没有通知（自己的动作不会通知自己），用合成条目补进列表。 */
const val SHARE_ITEM_PREFIX = "share:"
fun InboxItem.isSynthShare() = id.startsWith(SHARE_ITEM_PREFIX)

fun mergeMyShares(inbox: List<InboxItem>, shares: List<ChatShare>, myId: String, hidden: Set<String>): List<InboxItem> {
    val real = inbox.filterNot { it.isSynthShare() }
    val present = real.map { it.issueId }.toSet()
    val synth = shares.filter { it.issueId !in present && it.issueId !in hidden }.map { s ->
        InboxItem(
            id = SHARE_ITEM_PREFIX + s.issueId,
            type = "share_created",
            issueId = s.issueId,
            issueIdentifier = s.identifier,
            title = s.title,
            body = "",
            read = true,
            archived = false,
            createdAt = s.lastActivityAt.ifEmpty { s.createdAt },
            issueStatus = s.status,
            actorType = "member",
            actorId = myId,
            details = JSONObject().put("to", s.toNames).toString(),
        )
    }
    return real + synth
}

fun groupInbox(items: List<InboxItem>, relevantOnly: Boolean): List<InboxGroup> =
    items.filter { !relevantOnly || WorkText.isRelevant(it) }
        .groupBy { it.issueId.ifEmpty { it.id } }
        .map { (k, v) -> InboxGroup(k, v.maxBy { it.createdAt }, v.sortedByDescending { it.createdAt }) }
        .sortedByDescending { it.latest.createdAt }

fun workUnreadOf(items: List<InboxItem>, muted: Set<String> = AppState.mutedIssues.value): Int =
    groupInbox(items, relevantOnly = true).count { it.unread > 0 && it.key !in muted }

// ============================================================
// 收件箱列表
// ============================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkInbox(
    api: Api,
    relevantOnly: Boolean,
    onRelevantChange: (Boolean) -> Unit,
    refreshKey: Int,
    onOpen: (InboxGroup) -> Unit,
    onAuthExpired: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }
    val scope = rememberCoroutineScope()
    var items by remember(scopeKey) {
        val initial = WorkCache.getInbox(scopeKey)
        mutableStateOf(initial)
    }
    var inProgressIds by remember(scopeKey) { mutableStateOf(WorkCache.inProgressIssueIds) }
    var activeTasks by remember(scopeKey) { mutableStateOf(WorkCache.activeTasks) }
    var childActiveTasks by remember(scopeKey) { mutableStateOf(WorkCache.childActiveTasks) }
    var menuGroup by remember { mutableStateOf<InboxGroup?>(null) }
    var shareGroup by remember { mutableStateOf<InboxGroup?>(null) }
    val myUserId = remember { prefs.getString("user_id", "").orEmpty() }
    var myShareIds by remember { mutableStateOf(WorkCache.myShares.map { it.issueId }.toSet()) }
    fun hiddenShares(): Set<String> = prefs.getStringSet("hidden_my_shares", emptySet()).orEmpty()
    // 归档：真实通知走服务端；「我发起」的合成条目只在本机隐藏
    fun archiveIds(ids: Set<String>) {
        val synthIssueIds = ids.filter { it.startsWith(SHARE_ITEM_PREFIX) }.map { it.removePrefix(SHARE_ITEM_PREFIX) }
        if (synthIssueIds.isNotEmpty()) {
            prefs.edit().putStringSet("hidden_my_shares", hiddenShares() + synthIssueIds).apply()
        }
        val real = ids.filterNot { it.startsWith(SHARE_ITEM_PREFIX) }
        if (real.isNotEmpty()) scope.launch { io { real.forEach { api.archiveInbox(it) } } }
    }
    val mutedIssues = AppState.mutedIssues.value
    LaunchedEffect(Unit) { AppState.hydrateMuted(prefs) }
    var loading by remember(scopeKey) { mutableStateOf(items.isEmpty()) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var wsTick by remember { mutableIntStateOf(0) }
    val wsConnected = RealtimeClient.connected.value

    suspend fun load() {
        val res = coroutineScope {
            val prep = async(Dispatchers.IO) {
                if (AppState.members.isEmpty()) {
                    val cachedMembers = LocalStore.loadMembers(scopeKey)
                    if (cachedMembers.isNotEmpty()) AppState.members.putAll(cachedMembers)
                }
                runCatching { api.members() }.onSuccess { m ->
                    if (m.isNotEmpty()) LocalStore.saveMembers(scopeKey, m)
                }
            }
            val inboxDef = async(Dispatchers.IO) { runCatching { api.inbox() } }
            val sharesDef = async(Dispatchers.IO) { runCatching { api.myChatShares() }.getOrNull() }
            val inProgDef = async(Dispatchers.IO) { runCatching { api.inProgressIssues() }.getOrDefault(emptyList()) }
            prep.await()
            val shares = sharesDef.await()?.also { WorkCache.myShares = it } ?: WorkCache.myShares
            myShareIds = shares.map { it.issueId }.toSet()
            inboxDef.await().map { mergeMyShares(it, shares, myUserId, hiddenShares()) to inProgDef.await() }
        }
        res.onSuccess { (rawList, inProgRefs) ->
            val list = WorkCache.applyRecentReads(rawList)
            val inProg = inProgRefs.map { it.id }.toSet()
            val childrenByParent = inProgRefs.filter { it.parentId.isNotEmpty() }.groupBy({ it.parentId }, { it.id })
            if (list != items) items = list
            WorkCache.setInbox(scopeKey, list)
            inProgressIds = inProg
            WorkCache.inProgressIssueIds = inProg
            AppState.workUnread.intValue = workUnreadOf(list)
            error = ""
            // 并发查询靠前任务、进行中任务及其活跃子任务的智能体实时运行态，让卡片一眼可见「智能体正在工作」
            val curGroups = groupInbox(list, relevantOnly)
            val visibleIssueIds = curGroups.take(16).mapNotNull { it.latest.issueId.takeIf { id -> id.isNotEmpty() } }
            val childProbePairs = visibleIssueIds.flatMap { pid ->
                childrenByParent[pid].orEmpty().map { cid -> pid to cid }
            }
            val probeIds = buildList {
                addAll(visibleIssueIds)
                groupInbox(list, false).forEach { g ->
                    if (g.latest.issueId in inProg) add(g.latest.issueId)
                }
                childProbePairs.forEach { add(it.second) }
            }.distinct().take(24)
            if (probeIds.isNotEmpty()) {
                scope.launch {
                    val found = coroutineScope {
                        probeIds.map { id ->
                            async(Dispatchers.IO) { id to api.activeIssueTask(id) }
                        }.awaitAll().mapNotNull { (id, task) -> task?.let { id to it } }.toMap()
                    }
                    val merged = WorkCache.activeTasks.toMutableMap()
                    probeIds.forEach { id ->
                        val t = found[id]
                        if (t != null) merged[id] = t else merged.remove(id)
                    }
                    WorkCache.activeTasks = merged
                    activeTasks = merged

                    val childActive = mutableMapOf<String, PendingTask>()
                    for ((pid, cid) in childProbePairs) {
                        val t = found[cid] ?: continue
                        if (pid !in childActive || t.status == "running") childActive[pid] = t
                    }
                    WorkCache.childActiveTasks = childActive
                    childActiveTasks = childActive
                }
            }
            // 后台静默预取顶部未读/最新任务，点进去 0ms 秒开
            val topIds = groupInbox(list, relevantOnly = true).take(4)
                .ifEmpty { groupInbox(list, relevantOnly = false).take(3) }
                .mapNotNull { it.latest.issueId.takeIf { id -> id.isNotEmpty() } }
            scope.launch { WorkCache.prefetchIssues(api, scopeKey, topIds) }
        }.onFailure { e ->
            if (e is AuthExpired) onAuthExpired() else error = e.message ?: "加载失败"
        }
        loading = false
    }

    // 收到 WebSocket 实时事件时立即触发刷新
    LaunchedEffect(Unit) {
        RealtimeClient.events.collect { ev ->
            if (ev.type.startsWith("inbox:") || ev.type.startsWith("comment:") ||
                ev.type.startsWith("issue:") || ev.type.startsWith("task:") ||
                ev.type.startsWith("reaction:") || ev.type.startsWith("issue_reaction:")
            ) {
                wsTick++
            }
        }
    }

    LaunchedEffect(refreshKey, wsTick, relevantOnly, AppState.resumeTick.intValue) {
        while (true) {
            load()
            AppState.foregroundPause(
                when {
                    activeTasks.isNotEmpty() -> if (RealtimeClient.connected.value) 10_000L else 5_000L
                    RealtimeClient.connected.value -> 25_000L
                    else -> 10_000L
                }
            )
        }
    }

    val groups = remember(items, relevantOnly) { groupInbox(items, relevantOnly) }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        val filterView = androidx.compose.ui.platform.LocalView.current
        val filterProgress by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (relevantOnly) 0f else 1f,
            animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.80f, stiffness = 480f),
            label = "workFilter"
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpringDualPill(
                progress = filterProgress,
                cornerRadius = 17.dp,
                pad = 2.5.dp,
                left = {
                    Text(
                        "与我相关",
                        fontSize = 12.5.sp,
                        fontWeight = if (relevantOnly) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (relevantOnly) Brand.Ink else Brand.Muted,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!relevantOnly) {
                                    filterView.tickHaptic()
                                    onRelevantChange(true)
                                }
                            }
                            .padding(horizontal = 13.dp, vertical = 5.dp)
                    )
                },
                right = {
                    Text(
                        "全部",
                        fontSize = 12.5.sp,
                        fontWeight = if (!relevantOnly) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (!relevantOnly) Brand.Ink else Brand.Muted,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (relevantOnly) {
                                    filterView.tickHaptic()
                                    onRelevantChange(false)
                                }
                            }
                            .padding(horizontal = 13.dp, vertical = 5.dp)
                    )
                }
            )
            Spacer(Modifier.weight(1f))
            if (error.isNotEmpty()) {
                Text(
                    if (items.isNotEmpty()) "离线 · 显示已缓存" else "网络异常，稍后重试",
                    fontSize = 11.sp,
                    color = if (items.isNotEmpty()) Brand.Muted else Brand.Danger
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.Lavender)
                }
                groups.isEmpty() -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 160.dp)) {
                        Text("暂无动态", fontSize = 15.sp, color = Brand.InkSoft, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (relevantOnly) "有人 @你、派任务给你或智能体回复时会出现在这里" else "收件箱是空的",
                            fontSize = 12.sp, color = Brand.Subtle
                        )
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(groups, key = { it.key }) { g ->
                        SwipeArchiveRow(onArchive = {
                            val ids = g.items.map { it.id }.toSet()
                            items = items.filterNot { it.id in ids }
                            WorkCache.setInbox(scopeKey, items)
                            AppState.workUnread.intValue = workUnreadOf(items)
                            archiveIds(ids)
                        }) {
                            val issId = g.latest.issueId
                            val muteKey = issId.ifEmpty { g.key }
                            InboxCard(
                                g = g,
                                inProgress = issId.isNotEmpty() && (issId in inProgressIds || g.latest.issueStatus == "in_progress"),
                                activeTask = issId.takeIf { it.isNotEmpty() }?.let { activeTasks[it] },
                                childActiveTask = issId.takeIf { it.isNotEmpty() }?.let { childActiveTasks[it] },
                                muted = muteKey in mutedIssues,
                                mine = issId.isNotEmpty() && issId in myShareIds,
                                onLongPress = { menuGroup = g }
                            ) {
                                // 乐观标记该任务全部通知已读，并立刻同步服务端持久化（绝不回弹）
                                val targetIssueId = g.latest.issueId
                                val allGroupIds = if (targetIssueId.isNotEmpty()) {
                                    items.filter { it.issueId == targetIssueId }.map { it.id }.toSet()
                                } else {
                                    g.items.map { it.id }.toSet()
                                }
                                val unreadIds = if (targetIssueId.isNotEmpty()) {
                                    items.filter { !it.read && it.issueId == targetIssueId }.map { it.id }
                                } else {
                                    g.items.filter { !it.read }.map { it.id }
                                }
                                items = WorkCache.markReadLocally(scopeKey, targetIssueId, allGroupIds, items)
                                if (unreadIds.isNotEmpty() || targetIssueId.isNotEmpty()) {
                                    scope.launch { io { api.markIssueInboxRead(targetIssueId, unreadIds) } }
                                }
                                onOpen(g)
                            }
                        }
                    }
                }
            }
        }
    }

    menuGroup?.let { g ->
        val muteKey = g.latest.issueId.ifEmpty { g.key }
        val isMuted = muteKey in mutedIssues
        InboxGroupActionSheet(
            title = g.latest.title.ifEmpty { "（无标题）" },
            muted = isMuted,
            hasUnread = g.unread > 0,
            canShare = g.latest.issueId.isNotEmpty(),
            onShare = {
                menuGroup = null
                shareGroup = g
            },
            onToggleMute = {
                val nowMuted = AppState.toggleIssueMuted(prefs, muteKey)
                AppState.showToast(
                    if (nowMuted) "已开启免打扰" else "已取消免打扰",
                    if (nowMuted) MicroToastIcon.MUTE else MicroToastIcon.UNMUTE
                )
                menuGroup = null
            },
            onMarkRead = {
                val targetIssueId = g.latest.issueId
                val allIds = if (targetIssueId.isNotEmpty()) {
                    items.filter { it.issueId == targetIssueId }.map { it.id }.toSet()
                } else {
                    g.items.map { it.id }.toSet()
                }
                val unreadIds = if (targetIssueId.isNotEmpty()) {
                    items.filter { !it.read && it.issueId == targetIssueId }.map { it.id }
                } else {
                    g.items.filter { !it.read }.map { it.id }
                }
                items = WorkCache.markReadLocally(scopeKey, targetIssueId, allIds, items)
                scope.launch { io { api.markIssueInboxRead(targetIssueId, unreadIds) } }
                menuGroup = null
            },
            onArchive = {
                val ids = g.items.map { it.id }.toSet()
                items = items.filterNot { it.id in ids }
                WorkCache.setInbox(scopeKey, items)
                AppState.workUnread.intValue = workUnreadOf(items)
                archiveIds(ids)
                menuGroup = null
            },
            onDismiss = { menuGroup = null }
        )
    }

    shareGroup?.let { g ->
        val linkRef = g.latest.issueIdentifier.ifEmpty { g.latest.issueId }
        InAppShareSheet(
            api = api,
            prefs = prefs,
            issueId = g.latest.issueId,
            issueTitle = g.latest.title,
            comment = null,
            shareUrl = api.issueWebUrl(linkRef),
            onDismiss = { shareGroup = null },
            onSentInCurrentIssue = { names ->
                shareGroup = null
                AppState.showToast("已发站内消息提醒 $names")
            },
            onCreatedNewIssue = { _, names ->
                shareGroup = null
                AppState.showToast("已发站内消息给 $names")
            }
        )
    }
}

/** 工作列表长按底部操作卡：分享 / 消息免打扰 / 标为已读 / 归档。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxGroupActionSheet(
    title: String,
    muted: Boolean,
    hasUnread: Boolean,
    canShare: Boolean,
    onShare: () -> Unit,
    onToggleMute: () -> Unit,
    onMarkRead: () -> Unit,
    onArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        scrimColor = Color(0x4A000000),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        ActionSheetBody(title) {
            if (canShare) {
                ActionRow("分享", onClick = onShare) { AppIcons.ShareOut(it, ROW_ICON) }
            }
            ActionRow(if (muted) "取消免打扰" else "消息免打扰", onClick = onToggleMute) {
                if (muted) AppIcons.Bell(it, ROW_ICON) else AppIcons.BellOff(it, ROW_ICON)
            }
            if (hasUnread) {
                ActionRow("标为已读", onClick = onMarkRead) { AppIcons.CheckCircle(it, ROW_ICON) }
            }
            ActionRow("归档", danger = true, onClick = onArchive) { AppIcons.ArchiveBox(it, ROW_ICON) }
        }
    }
}

/** 二级工作缓存（进程内存 + SQLite 磁盘持久化 + 热任务静默预取）。 */
object WorkCache {
    @Volatile var items: List<InboxItem> = emptyList()
    /** 我从聊天发起的分享（工作 id 集合用于「我发起」标签；列表用于拉取失败时沿用）。 */
    @Volatile var myShares: List<ChatShare> = emptyList()
    @Volatile var inProgressIssueIds: Set<String> = emptySet()
    @Volatile var activeTasks: Map<String, PendingTask> = emptyMap()
    @Volatile var childActiveTasks: Map<String, PendingTask> = emptyMap()
    private val issues = java.util.concurrent.ConcurrentHashMap<String, IssueBrief>()
    private val timelines = java.util.concurrent.ConcurrentHashMap<String, List<TimelineEntry>>()
    private val lastSyncedMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val recentlyReadAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val prefetchMutex = kotlinx.coroutines.sync.Mutex()

    /** 本地乐观标已读并记录 10 秒保护窗，防止刚点进详情马上返回时被旧拉取覆盖回弹。 */
    fun markReadLocally(
        scope: String,
        issueId: String,
        itemIds: Collection<String>,
        base: List<InboxItem> = items,
    ): List<InboxItem> {
        val now = System.currentTimeMillis()
        if (issueId.isNotEmpty()) recentlyReadAt["issue:$issueId"] = now
        itemIds.forEach { if (it.isNotEmpty()) recentlyReadAt[it] = now }
        val idSet = itemIds.toSet()
        val updated = base.map {
            if (it.id in idSet || (issueId.isNotEmpty() && it.issueId == issueId)) it.copy(read = true) else it
        }
        setInbox(scope, updated)
        AppState.workUnread.intValue = workUnreadOf(updated)
        return updated
    }

    fun applyRecentReads(list: List<InboxItem>): List<InboxItem> {
        if (recentlyReadAt.isEmpty()) return list
        val now = System.currentTimeMillis()
        recentlyReadAt.entries.removeIf { now - it.value > 10_000L }
        if (recentlyReadAt.isEmpty()) return list
        return list.map { item ->
            val hit = recentlyReadAt.containsKey(item.id) ||
                (item.issueId.isNotEmpty() && recentlyReadAt.containsKey("issue:${item.issueId}"))
            if (hit && !item.read) item.copy(read = true) else item
        }
    }

    fun setActiveTask(issueId: String, task: PendingTask?) {
        if (issueId.isEmpty()) return
        val next = activeTasks.toMutableMap()
        if (task != null) next[issueId] = task else next.remove(issueId)
        activeTasks = next
    }

    fun setInProgress(issueId: String, inProgress: Boolean) {
        if (issueId.isEmpty()) return
        inProgressIssueIds = if (inProgress) inProgressIssueIds + issueId else inProgressIssueIds - issueId
    }

    fun getInbox(scope: String): List<InboxItem> {
        if (items.isNotEmpty()) return items
        val disk = LocalStore.loadInbox(scope)
        if (disk.isNotEmpty()) items = disk
        return disk
    }

    fun setInbox(scope: String, list: List<InboxItem>) {
        items = list
        LocalStore.saveInbox(scope, list)
    }

    fun getIssue(scope: String, issueId: String): IssueBrief? {
        val k = "$scope|$issueId"
        issues[k]?.let { return it }
        return LocalStore.loadIssue(scope, issueId)?.also { issues[k] = it }
    }

    fun setIssue(scope: String, iss: IssueBrief) {
        issues["$scope|${iss.id}"] = iss
        LocalStore.saveIssue(scope, iss)
    }

    fun getTimeline(scope: String, issueId: String): List<TimelineEntry> {
        val k = "$scope|$issueId"
        timelines[k]?.let { return it }
        val disk = LocalStore.loadTimeline(scope, issueId)
        if (disk.isNotEmpty()) timelines[k] = disk
        return disk
    }

    fun setTimeline(scope: String, issueId: String, entries: List<TimelineEntry>) {
        timelines["$scope|$issueId"] = entries
        lastSyncedMs["$scope|$issueId"] = System.currentTimeMillis()
        LocalStore.saveTimeline(scope, issueId, entries)
    }

    /** 静默预取收件箱排在最前的几个任务，节流 45 秒避免重复请求。 */
    suspend fun prefetchIssues(api: Api, scope: String, issueIds: List<String>) {
        if (issueIds.isEmpty()) return
        if (!prefetchMutex.tryLock()) return
        try {
            val now = System.currentTimeMillis()
            for (id in issueIds.distinct().take(4)) {
                val k = "$scope|$id"
                val prev = lastSyncedMs[k] ?: 0L
                if (now - prev < 45_000L && timelines.containsKey(k) && issues.containsKey(k)) continue
                io {
                    val iss = api.issue(id)
                    val tl = api.timeline(id)
                    iss to tl
                }.onSuccess { (iss, tl) ->
                    setIssue(scope, iss)
                    setTimeline(scope, id, tl)
                }
                delay(180)
            }
        } finally {
            prefetchMutex.unlock()
        }
    }

    fun clear() {
        items = emptyList()
        inProgressIssueIds = emptySet()
        activeTasks = emptyMap()
        childActiveTasks = emptyMap()
        issues.clear()
        timelines.clear()
        lastSyncedMs.clear()
    }
}

@Composable
private fun FilterCapsuleItem(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .then(
                if (selected) Modifier.shadow(
                    elevation = 1.2.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x12000000),
                    spotColor = Color(0x1F000000)
                ) else Modifier
            )
            .clip(CircleShape)
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Brand.Ink else Brand.Muted,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
    }
}

/**
 * 仅响应「右向左」左滑归档；「左向右」滑动完全不消费事件，
 * 让外层 HorizontalPager 实现丝滑的 1:1 跟手切回「聊天」页。
 */
@Composable
private fun SwipeArchiveRow(onArchive: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val maxRevealPx = with(density) { 148.dp.toPx() }
    val triggerPx = with(density) { 104.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxWidth()) {
        if (offsetX.value < -1f) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(Brand.LavenderSoft)
                    .padding(end = 20.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text("归档", color = Brand.Navy, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalDx = 0f
                        var totalDy = 0f
                        var draggingLeft = false
                        var abandoned = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                if (draggingLeft) {
                                    val cur = offsetX.value
                                    scope.launch {
                                        if (cur <= -triggerPx) {
                                            offsetX.animateTo(-maxRevealPx * 1.4f, tween(160))
                                            onArchive()
                                        } else {
                                            offsetX.animateTo(0f, tween(180))
                                        }
                                    }
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (!draggingLeft && !abandoned) {
                                totalDx += delta.x
                                totalDy += delta.y
                                if (kotlin.math.abs(totalDy) > slop && kotlin.math.abs(totalDy) > kotlin.math.abs(totalDx)) {
                                    abandoned = true // 纵向列表滚动，交给 LazyColumn
                                } else if (totalDx > slop && offsetX.value >= -1f) {
                                    abandoned = true // 向右滑，完全不消费，交给 HorizontalPager 跟手切回聊天
                                } else if (totalDx < -slop && kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy) * 1.2f) {
                                    draggingLeft = true
                                }
                            }
                            if (draggingLeft) {
                                change.consume()
                                val next = (offsetX.value + delta.x).coerceIn(-maxRevealPx, 0f)
                                scope.launch { offsetX.snapTo(next) }
                            }
                        }
                    }
                }
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InboxCard(
    g: InboxGroup,
    inProgress: Boolean,
    activeTask: PendingTask?,
    childActiveTask: PendingTask?,
    muted: Boolean = false,
    mine: Boolean = false,
    onLongPress: () -> Unit = {},
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val i = g.latest
    val unread = g.unread > 0
    val actor = WorkText.actorName(i.actorType, i.actorId)
    val preview = Notify.cleanSummary(i.body, false, 0).takeIf { i.body.isNotBlank() }
    val failed = i.type == "task_failed" || i.type == "quick_create_failed" || i.type == "agent_blocked"
    val effectiveTask = activeTask ?: childActiveTask
    val agentWorking = effectiveTask != null
    val isChildOnly = activeTask == null && childActiveTask != null
    val isQueued = effectiveTask?.status == "queued" || effectiveTask?.status == "waiting_local_directory"
    val showInProgress = agentWorking || inProgress
    val workingAgentName = remember(effectiveTask?.chatSessionId, i.actorType, actor) {
        effectiveTask?.chatSessionId?.takeIf { it.isNotEmpty() }?.let { AppState.agent(it)?.name }
            ?: if (i.actorType == "agent") actor else "智能体"
    }
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val pulseAlpha = if (agentWorking) {
        val tr = rememberInfiniteTransition(label = "agent_work_pulse")
        tr.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            label = "dot_alpha"
        ).value
    } else 1f

    val rowBg = when {
        agentWorking -> Color(0xFFF4FBF7)
        unread -> Brand.SurfaceAlt
        else -> Color.White
    }
    Column(Modifier.fillMaxWidth().background(rowBg)) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress()
                    }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(44.dp)) {
                Avatar(actor, WorkText.actorAvatar(i.actorType, i.actorId), size = 44.dp)
                if (agentWorking) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .padding(2.dp)
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .alpha(pulseAlpha)
                                .clip(CircleShape)
                                .background(Color(0xFF12A150))
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                  Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        i.title.ifEmpty { "（无标题）" },
                        fontSize = 15.5.sp,
                        lineHeight = 21.sp,
                        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                        color = Brand.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(platformStyle = noFontPad),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (mine) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "我发起",
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = Brand.Subtle,
                            maxLines = 1,
                            softWrap = false,
                            style = TextStyle(platformStyle = noFontPad)
                        )
                    }
                  }
                    // 状态不再用彩色胶囊挤标题：工作中由头像角标脉冲 + 第二行绿字表达；进行中仅留时间旁一个小点
                    if (!agentWorking && showInProgress) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(6.dp).background(Color(0xFFD98200), CircleShape))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        timeLabel(i.createdAt),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = Brand.Subtle,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(platformStyle = noFontPad)
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (agentWorking) {
                        val prefix = if (isChildOnly) "子任务 · " else ""
                        Text(
                            if (isQueued) "${prefix}$workingAgentName 排队待处理…" else "${prefix}$workingAgentName 正在工作…",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF0E8A44),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = noFontPad),
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Text(
                            if (preview != null && i.type in setOf("new_comment", "mentioned")) "$actor：$preview"
                            else "$actor ${WorkText.inboxVerb(i)}" + (preview?.let { "：$it" } ?: ""),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = if (failed) Brand.Danger else Brand.Muted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = noFontPad),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (muted) {
                        Spacer(Modifier.width(8.dp))
                        AppIcons.BellOff(Brand.Subtle, 13.dp)
                    }
                    if (unread) {
                        Spacer(Modifier.width(8.dp))
                        if (muted) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFC2C7D2)))
                        } else {
                            CountBadge(g.unread)
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 72.dp, end = 16.dp),
            color = Color(0xFFF0F1F4),
            thickness = 0.5.dp
        )
    }
}

// ============================================================
// 任务群聊页（人为主、智能体消息卡片为辅 + 头像优先 + 右侧边栏）
// ============================================================

private data class MentionTarget(
    val type: String, // "agent" | "member"
    val id: String,
    val name: String,
    val avatarUrl: String?,
)

private val TRAILING_AT_RE = Regex("(?:^|\\s)@([^\\s@]{0,20})$")

private fun trailingAtQuery(text: String): String? =
    TRAILING_AT_RE.find(text)?.groupValues?.get(1)

private fun foldDisplayName(name: String, maxLen: Int = 8): String {
    val clean = name.trim()
    if (clean.length <= maxLen) return clean
    return clean.take(maxLen - 1) + "…"
}

/**
 * 将输入框里的 `@名字` 转为 Multica 服务端协议 `[@名字](mention://type/id)`，
 * 并按方案 B 计算 `suppress_agent_ids`：默认不唤起负责智能体，仅在显式 `@` 智能体或点亮头像时唤起。
 */
private fun resolveMentionsForSend(
    rawText: String,
    picked: Map<String, MentionTarget>,
    knownTargets: List<MentionTarget>,
    awakenedAgentIds: Set<String>,
    assigneeAgent: Agent?,
): Pair<String, List<String>> {
    val byName = LinkedHashMap<String, MentionTarget>()
    picked.values.forEach { byName[it.name] = it }
    knownTargets.forEach { byName.putIfAbsent(it.name, it) }

    val sorted = byName.values.sortedByDescending { it.name.length }
    val mentionedAgentIds = LinkedHashSet<String>()
    var out = rawText

    for (t in sorted) {
        val token = "@${t.name}"
        if (!out.contains(token)) continue
        val escaped = Regex.escape(token)
        // 避免重复替换已经是 [@name](mention://...) 的部分
        val re = Regex("(?<!\\[)$escaped(?!\\]\\(mention://)")
        if (re.containsMatchIn(out)) {
            out = re.replace(out) { "[@${t.name}](mention://${t.type}/${t.id})" }
            if (t.type == "agent") mentionedAgentIds.add(t.id)
        }
    }

    // 点亮头像但正文没写 @智能体 时，非负责智能体需要显式补上 mention 才能被服务端唤起
    val extraPrefix = buildString {
        for (aid in awakenedAgentIds) {
            if (aid in mentionedAgentIds) continue
            if (assigneeAgent != null && aid == assigneeAgent.id) continue
            val agent = AppState.agent(aid) ?: continue
            append("[@${agent.name}](mention://agent/$aid) ")
            mentionedAgentIds.add(aid)
        }
    }
    val finalContent = (extraPrefix + out).trim()

    // 方案 B：若任务有负责智能体，且用户既未 @ 它也未点亮它，则屏蔽本次自动唤起
    val suppress = if (
        assigneeAgent != null &&
        assigneeAgent.id !in mentionedAgentIds &&
        assigneeAgent.id !in awakenedAgentIds
    ) listOf(assigneeAgent.id) else emptyList()

    return finalContent to suppress
}

@Composable
fun IssueScreen(
    api: Api,
    issueId: String,
    titleHint: String,
    identifierHint: String,
    onBack: () -> Unit,
    onOpenChild: (String, String, String) -> Unit = { _, _, _ -> },
    onAuthExpired: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }
    val myId = remember { prefs.getString("user_id", "").orEmpty() }
    val myName = remember { prefs.getString("user_name", "").orEmpty().ifEmpty { "我" } }

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }

    // SWR 秒开：先从内存 / SQLite 立即恢复任务详情、时间线与未发草稿
    var issue by remember(issueId) { mutableStateOf(WorkCache.getIssue(scopeKey, issueId)) }
    var entries by remember(issueId) { mutableStateOf(WorkCache.getTimeline(scopeKey, issueId)) }
    var children by remember(issueId) { mutableStateOf(listOf<ChildIssueBrief>()) }
    var pendingLocalComment by remember(issueId) { mutableStateOf<TimelineEntry?>(null) }
    var visibleLimit by remember(issueId) { mutableIntStateOf(25) }
    var hasNewBelow by remember(issueId) { mutableStateOf(false) }
    var active by remember(issueId) { mutableStateOf<PendingTask?>(null) }
    var liveMsgs by remember(issueId) { mutableStateOf(listOf<TaskMsg>()) }
    var loading by remember(issueId) { mutableStateOf(entries.isEmpty()) }
    var error by remember(issueId) { mutableStateOf("") }
    var showDrawer by remember(issueId) { mutableStateOf(false) }
    var input by remember(issueId) { mutableStateOf(LocalStore.loadDraft(scopeKey, "issue:$issueId")) }
    var images by remember(issueId) { mutableStateOf(listOf<Uri>()) }
    var sending by remember(issueId) { mutableStateOf(false) }
    var stopping by remember(issueId) { mutableStateOf(false) }
    var steerMode by remember(issueId) { mutableStateOf(true) }
    var replyTo by remember(issueId) { mutableStateOf<TimelineEntry?>(null) }
    // 方案 B：默认空集合，不主动唤起智能体；点亮头像或 @智能体 时才唤起
    var awakenedAgentIds by remember(issueId) { mutableStateOf(setOf<String>()) }
    var pickedMentions by remember(issueId) { mutableStateOf(mapOf<String, MentionTarget>()) }
    var showMentionPicker by remember(issueId) { mutableStateOf(false) }
    var reload by remember(issueId) { mutableIntStateOf(0) }
    var wsTick by remember(issueId) { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    val dismissOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && abs(available.y) > 4f) {
                    dismissKeyboard()
                }
                return Offset.Zero
            }
        }
    }

    // 自动防抖保存草稿
    LaunchedEffect(issueId, input) {
        delay(350)
        io { LocalStore.saveDraft(scopeKey, "issue:$issueId", input) }
    }

    // 返回键优先级：右侧抽屉 → @ 面板 → 回复引用条 → 退出任务页
    BackHandler(onBack = {
        dismissKeyboard()
        when {
            showDrawer -> showDrawer = false
            showMentionPicker -> showMentionPicker = false
            replyTo != null -> replyTo = null
            else -> onBack()
        }
    })
    DisposableEffect(issueId) {
        AppState.foregroundIssueId = issueId
        onDispose { if (AppState.foregroundIssueId == issueId) AppState.foregroundIssueId = null }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        images = (images + uris).distinct().take(6)
    }

    // 订阅 WebSocket 实时事件：仅命中当前任务或相关评论/执行事件时立刻刷新
    LaunchedEffect(issueId) {
        RealtimeClient.events.collect { ev ->
            val relevant = ev.issueId == issueId ||
                (ev.issueId.isEmpty() && (
                    ev.type.startsWith("comment:") || ev.type.startsWith("task:") ||
                        ev.type.startsWith("activity:") || ev.type.startsWith("reaction:") ||
                        ev.type.startsWith("issue_reaction:")
                    ))
            if (relevant) wsTick++
        }
    }

    // 加载子任务（供右侧边栏展示）
    LaunchedEffect(issueId, showDrawer) {
        if (showDrawer || children.isEmpty()) {
            io { api.childIssues(issueId) }.onSuccess { children = it }
        }
    }

    // 滑回最新（reverseLayout 下 index <= 1）自动清除「有新动态」胶囊
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }
    LaunchedEffect(atBottom) {
        if (atBottom) hasNewBelow = false
    }

    // 长任务本地窗口化分批展开：滑近当前已展示最老一条时自动从本地再展 25 条，0ms 不卡顿
    LaunchedEffect(listState, entries.size, visibleLimit) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to info.totalItemsCount
        }.collect { (lastVisible, total) ->
            if (entries.size > visibleLimit && total > 0 && lastVisible >= total - 4) {
                visibleLimit = (visibleLimit + 25).coerceAtMost(entries.size)
            }
        }
    }

    // 进入任务详情页即无条件向服务端同步已读（即使此前已预取缓存、tail 未变化也不漏标）
    LaunchedEffect(issueId) {
        val unreadIds = WorkCache.items.filter { !it.read && it.issueId == issueId }.map { it.id }
        val allIds = WorkCache.items.filter { it.issueId == issueId }.map { it.id }
        WorkCache.markReadLocally(scopeKey, issueId, allIds)
        io { api.markIssueInboxRead(issueId, unreadIds) }
    }

    LaunchedEffect(issueId, reload, wsTick, AppState.resumeTick.intValue) {
        var round = 0
        var lastTail = entries.lastOrNull()?.id.orEmpty()
        while (true) {
            io {
                if (AppState.members.isEmpty()) {
                    val cachedMembers = LocalStore.loadMembers(scopeKey)
                    if (cachedMembers.isNotEmpty()) AppState.members.putAll(cachedMembers)
                }
                runCatching { api.members() }.onSuccess { m ->
                    if (m.isNotEmpty()) LocalStore.saveMembers(scopeKey, m)
                }
                val iss = if (round % 4 == 0 || issue == null) api.issue(issueId) else issue
                Triple(iss, api.timeline(issueId), api.activeIssueTask(issueId))
            }.onSuccess { (iss, tl, act) ->
                if (iss != null && iss != issue) {
                    issue = iss
                    WorkCache.setIssue(scopeKey, iss)
                }
                if (iss != null) {
                    WorkCache.setInProgress(issueId, iss.status == "in_progress")
                }
                val tail = tl.lastOrNull()?.id.orEmpty()
                val curAtBottom = listState.firstVisibleItemIndex <= 1
                if (tl != entries) {
                    entries = tl
                    WorkCache.setTimeline(scopeKey, issueId, tl)
                }
                if (pendingLocalComment != null && tl.any {
                        it.kind == "comment" && it.actorType == "member" && it.actorId == myId &&
                            it.content.trim() == pendingLocalComment?.content?.trim()
                    }
                ) {
                    pendingLocalComment = null
                }
                if (act?.taskId != active?.taskId) liveMsgs = emptyList()
                active = act
                WorkCache.setActiveTask(issueId, act)
                if (act != null) {
                    val since = liveMsgs.lastOrNull()?.seq ?: 0
                    val delta = io { api.taskMessages(act.taskId, since) }.getOrNull().orEmpty()
                    if (delta.isNotEmpty()) liveMsgs = (liveMsgs + delta).associateBy { it.seq }.values.sortedBy { it.seq }
                }
                if (tail != lastTail) {
                    val unreadIds = WorkCache.items.filter { !it.read && it.issueId == issueId }.map { it.id }
                    WorkCache.markReadLocally(scopeKey, issueId, WorkCache.items.filter { it.issueId == issueId }.map { it.id })
                    io { api.markIssueInboxRead(issueId, unreadIds) }
                    if (lastTail.isNotEmpty()) {
                        if (curAtBottom) {
                            delay(40)
                            withTimeoutOrNull(1_200) { listState.animateScrollToItem(0) }
                        } else {
                            hasNewBelow = true
                        }
                    }
                    lastTail = tail
                }
                error = ""
            }.onFailure { e ->
                if (e is AuthExpired) { onAuthExpired(); return@LaunchedEffect }
                error = e.message ?: "加载失败"
            }
            loading = false
            round++
            val nextDelay = when {
                active != null || sending -> 2_500L
                RealtimeClient.connected.value -> 25_000L
                else -> 8_000L
            }
            AppState.foregroundPause(nextDelay)
        }
    }

    val iss = issue
    val assigneeAgent = iss?.takeIf { it.assigneeType == "agent" }?.let { AppState.agent(it.assigneeId) }
    val runningAgentId = active?.chatSessionId.orEmpty().ifEmpty { assigneeAgent?.id.orEmpty() }
    val runningAgent = runningAgentId.takeIf { it.isNotEmpty() }?.let { AppState.agent(it) } ?: assigneeAgent
    val runningAgentName = runningAgent?.name ?: "智能体"
    val allWithLocal = remember(entries, pendingLocalComment) {
        val loc = pendingLocalComment
        if (loc != null) entries + loc else entries
    }
    val byId = remember(allWithLocal) { allWithLocal.associateBy { it.id } }
    // 回复引用对齐网页端：服务端把讨论里的回复都挂在首条消息下，直接引用 parentId 会显示成「回复首条」，
    // 与实际在回应的那句话对不上。这里在同一条讨论内、本人上次发言之后往前找：优先找 @ 了本人的那条，其次找最近一条，最后才回退首条。
    val quoteParentById = remember(allWithLocal) {
        fun rootOf(id: String): String {
            var cur = id
            var guard = 0
            while (guard++ < 20) {
                val p = byId[cur]?.parentId.orEmpty()
                if (p.isEmpty() || byId[p] == null) return cur
                cur = p
            }
            return cur
        }
        val seenInThread = HashMap<String, MutableList<TimelineEntry>>()
        val result = HashMap<String, TimelineEntry>()
        allWithLocal.filter { it.kind == "comment" }.forEach { c ->
            val root = rootOf(c.id)
            val prior = seenInThread.getOrPut(root) { mutableListOf() }
            if (c.parentId.isNotEmpty()) {
                // 只看本人上次在这条讨论发言之后的消息，避免引用到很早以前的旧话
                val lastOwn = prior.indexOfLast { it.actorType == c.actorType && it.actorId == c.actorId }
                val others = prior.drop(lastOwn + 1)
                val mentionMe = if (c.actorId.isNotEmpty()) others.lastOrNull { it.content.contains("/${c.actorId})") } else null
                val pick = mentionMe ?: others.lastOrNull() ?: byId[c.parentId]
                if (pick != null) result[c.id] = pick
            }
            prior += c
        }
        result
    }
    val visibleEntries = remember(allWithLocal, visibleLimit) {
        if (allWithLocal.size > visibleLimit) allWithLocal.takeLast(visibleLimit) else allWithLocal
    }

    // 参与者聚合（负责人优先，其次时间线里发过言的人和智能体；展示用全量，但可 @ / 可唤起严格按权限过滤）
    val agentsVer = AppState.agentsVersion.intValue
    val invocableAgents = remember(agentsVer) { AppState.invocableAgents() }
    val allWorkspaceMembers = AppState.members.values.toList()
    val participants = remember(iss, entries, agentsVer, allWorkspaceMembers.size) {
        val list = mutableListOf<MentionTarget>()
        val seen = HashSet<String>()
        fun add(type: String, id: String, fallbackName: String = "", fallbackAvatar: String = "") {
            if (id.isEmpty() || type !in setOf("agent", "member")) return
            val key = "$type:$id"
            if (!seen.add(key)) return
            val name = WorkText.actorName(type, id, fallbackName)
            val avatar = WorkText.actorAvatar(type, id, fallbackAvatar)
            list.add(MentionTarget(type, id, name, avatar))
        }
        iss?.let { if (it.assigneeId.isNotEmpty()) add(it.assigneeType, it.assigneeId) }
        entries.asReversed().forEach { e -> add(e.actorType, e.actorId, e.actorName, e.actorAvatar) }
        list
    }

    // 输入框上方的快选头像：仅包含当前用户有权限对话/唤起的智能体（不足则补有权限智能体前 2 个）+ 本任务同事
    val quickAgents = remember(participants, invocableAgents) {
        val inTask = participants.filter { it.type == "agent" && AppState.canInvokeAgent(it.id) }
        val extra = invocableAgents.filter { a -> inTask.none { it.id == a.id } }.take((2 - inTask.size).coerceAtLeast(0))
            .map { MentionTarget("agent", it.id, it.name, it.avatarUrl) }
        (inTask + extra).take(4)
    }
    val quickMembers = remember(participants, allWorkspaceMembers, myId) {
        val inTask = participants.filter { it.type == "member" && it.id != myId }
        val extra = allWorkspaceMembers.filter { m -> m.userId != myId && inTask.none { it.id == m.userId } }
            .take((3 - inTask.size).coerceAtLeast(0))
            .map { MentionTarget("member", it.userId, it.name, it.avatarUrl) }
        (inTask + extra).take(4)
    }
    val allKnownTargets = remember(invocableAgents, allWorkspaceMembers, participants) {
        val map = LinkedHashMap<String, MentionTarget>()
        // 只把「有权限的智能体」与「同事」纳入可 @ 解析表；未授权智能体即使手打 @ 也不转成 mention:// 触发协议
        participants.filter { it.type == "member" || AppState.canInvokeAgent(it.id) }.forEach { map["${it.type}:${it.id}"] = it }
        invocableAgents.forEach { map.putIfAbsent("agent:${it.id}", MentionTarget("agent", it.id, it.name, it.avatarUrl)) }
        allWorkspaceMembers.forEach { map.putIfAbsent("member:${it.userId}", MentionTarget("member", it.userId, it.name, it.avatarUrl)) }
        map.values.toList()
    }

    val atQuery = remember(input) { trailingAtQuery(input) }
    val mentionPanelOpen = showMentionPicker || atQuery != null

    fun insertMention(target: MentionTarget) {
        val q = trailingAtQuery(input)
        input = if (q != null) {
            val cut = input.length - (q.length + 1)
            input.substring(0, cut.coerceAtLeast(0)) + "@${target.name} "
        } else {
            val sep = if (input.isNotEmpty() && !input.endsWith(" ") && !input.endsWith("\n")) " " else ""
            input + sep + "@${target.name} "
        }
        pickedMentions = pickedMentions + (target.name to target)
        showMentionPicker = false
    }

    // 汇总本任务时间线中的所有附件（供右侧抽屉「产物与文件」使用）
    val allAttachments = remember(entries) {
        val seen = HashSet<String>()
        entries.asReversed().flatMap { it.atts }.filter { seen.add(it.id) }
    }

    // 表情回复状态：null 表示关闭，"issue" 表示给任务本身回应，"comment:<id>" 表示给某条评论回应
    var emojiPickerTarget by remember(issueId) { mutableStateOf<String?>(null) }
    // 飞书风格长按消息底部操作卡片 & 自由选词弹窗 & 应用内分享给同事弹窗
    var actionComment by remember(issueId) { mutableStateOf<TimelineEntry?>(null) }
    var selectTextContent by remember(issueId) { mutableStateOf<String?>(null) }
    var inAppShareTarget by remember(issueId) { mutableStateOf<Pair<TimelineEntry?, String>?>(null) }

    fun toggleCommentReaction(commentId: String, emoji: String) {
        val prev = entries
        val idx = prev.indexOfFirst { it.id == commentId }
        if (idx < 0) return
        val cur = prev[idx]
        val existed = cur.reactions.any { it.actorType == "member" && it.actorId == myId && it.emoji == emoji }
        val nextReactions = if (existed) {
            cur.reactions.filterNot { it.actorType == "member" && it.actorId == myId && it.emoji == emoji }
        } else {
            cur.reactions + Reaction("local_${System.currentTimeMillis()}", "member", myId, emoji)
        }
        val nextList = prev.toMutableList().apply { this[idx] = cur.copy(reactions = nextReactions) }
        entries = nextList
        WorkCache.setTimeline(scopeKey, issueId, nextList)
        scope.launch {
            io {
                if (existed) api.removeCommentReaction(commentId, emoji)
                else api.addCommentReaction(commentId, emoji)
            }.onSuccess {
                reload++
            }.onFailure { e ->
                entries = prev
                WorkCache.setTimeline(scopeKey, issueId, prev)
                if (e is AuthExpired) onAuthExpired()
                else AppState.showToast("表情回应失败：${e.message}", MicroToastIcon.INFO, danger = true)
            }
        }
    }

    fun toggleIssueReaction(emoji: String) {
        val prev = issue ?: return
        val existed = prev.reactions.any { it.actorType == "member" && it.actorId == myId && it.emoji == emoji }
        val nextReactions = if (existed) {
            prev.reactions.filterNot { it.actorType == "member" && it.actorId == myId && it.emoji == emoji }
        } else {
            prev.reactions + Reaction("local_${System.currentTimeMillis()}", "member", myId, emoji)
        }
        val nextIss = prev.copy(reactions = nextReactions)
        issue = nextIss
        WorkCache.setIssue(scopeKey, nextIss)
        scope.launch {
            io {
                if (existed) api.removeIssueReaction(issueId, emoji)
                else api.addIssueReaction(issueId, emoji)
            }.onSuccess {
                reload++
            }.onFailure { e ->
                issue = prev
                WorkCache.setIssue(scopeKey, prev)
                if (e is AuthExpired) onAuthExpired()
                else AppState.showToast("表情回应失败：${e.message}", MicroToastIcon.INFO, danger = true)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.White)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .systemBarsPadding()
                .imePadding()
        ) {
            // 极简群聊顶栏：返回 + 标题 + 参与头像叠层 + ⋯（已去掉状态行和详情行）
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { dismissKeyboard() }
                    .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { dismissKeyboard(); onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
                }
                Text(
                    iss?.title ?: titleHint,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (issueId in AppState.mutedIssues.value) {
                    Spacer(Modifier.width(5.dp))
                    AppIcons.BellOff(Brand.Subtle, 14.dp)
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier
                        .clip(CircleShape)
                        .clickable { dismissKeyboard(); showDrawer = true }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val stack = participants.take(3)
                    if (stack.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            stack.forEachIndexed { idx, p ->
                                Box(
                                    Modifier
                                        .offset(x = (-6 * idx).dp)
                                        .border(1.5.dp, Color.White, CircleShape)
                                ) {
                                    Avatar(p.name, p.avatarUrl, size = 22.dp)
                                }
                            }
                        }
                        if (stack.size > 1) Spacer(Modifier.width(2.dp))
                    }
                    Text(
                        "⋯",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Brand.InkSoft,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

            if (error.isNotEmpty() && allWithLocal.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF3F4F8))
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("离线 · 显示已缓存内容", fontSize = 11.sp, color = Brand.Muted)
                }
            }

            // 群聊时间线（点击空白收起键盘 + 滑动收起键盘；右侧任务信息抽屉仅由右上角按钮打开）
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Brand.SurfaceAlt)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            var moved = false
                            var upTime = 0L
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    moved = true
                                }
                                if (change.changedToUpIgnoreConsumed()) {
                                    upTime = change.uptimeMillis
                                    break
                                }
                            }
                            if (!moved && upTime > 0L && (upTime - down.uptimeMillis) < 280L) {
                                dismissKeyboard()
                                if (showMentionPicker) showMentionPicker = false
                            }
                        }
                    }
            ) {
                when {
                    loading && allWithLocal.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Brand.Lavender)
                    }
                    allWithLocal.isEmpty() && error.isNotEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("加载失败", color = Brand.InkSoft, fontSize = 14.sp)
                        Text(error.take(80), color = Brand.Subtle, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 30.dp, vertical = 4.dp))
                        TextButton(onClick = { loading = true; reload++ }) { Text("重试", color = Brand.Navy) }
                    }
                    else -> {
                        val workChapters = remember(allWithLocal, myId) {
                            buildWorkChapters(allWithLocal, myId)
                        }
                        val currentWorkChapterIdx by remember(workChapters, allWithLocal.size) {
                            derivedStateOf {
                                if (workChapters.isEmpty() || allWithLocal.isEmpty()) 0
                                else {
                                    val maxVisIdx = listState.layoutInfo.visibleItemsInfo
                                        .map { it.index }
                                        .filter { it < visibleEntries.size }
                                        .maxOrNull() ?: listState.firstVisibleItemIndex
                                    val topAllIdx = (allWithLocal.lastIndex - maxVisIdx).coerceIn(0, allWithLocal.lastIndex)
                                    val hit = workChapters.indexOfLast { it.targetIndex <= topAllIdx }
                                    if (hit >= 0) hit else 0
                                }
                            }
                        }
                        var flashEntryId by remember(issueId) { mutableStateOf<String?>(null) }
                        LaunchedEffect(flashEntryId) {
                            if (flashEntryId != null) {
                                delay(1200L)
                                flashEntryId = null
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().nestedScroll(dismissOnScroll),
                            reverseLayout = true,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(visibleEntries.asReversed(), key = { it.id }) { e ->
                                if (e.kind == "comment") {
                                    val isLocalPending = e.id.startsWith("local_pending_")
                                    val isFlash = flashEntryId == e.id
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .then(
                                                if (isFlash) Modifier
                                                    .background(Color(0x162B5CE6))
                                                    .border(1.2.dp, Color(0x662B5CE6), RoundedCornerShape(14.dp))
                                                    .padding(4.dp)
                                                else Modifier
                                            )
                                    ) {
                                        CommentItem(
                                            api = api,
                                            e = e,
                                            mine = e.actorType == "member" && e.actorId == myId,
                                            myId = myId,
                                            parent = quoteParentById[e.id] ?: byId[e.parentId],
                                            sendingHint = isLocalPending,
                                            onToggleReaction = { emoji -> if (!isLocalPending) toggleCommentReaction(e.id, emoji) },
                                            onOpenEmojiPicker = { if (!isLocalPending) emojiPickerTarget = "comment:${e.id}" },
                                            onOpenActions = {
                                                if (!isLocalPending) {
                                                    dismissKeyboard()
                                                    actionComment = e
                                                }
                                            },
                                            onTapContent = { dismissKeyboard() },
                                            onQuickMention = { target ->
                                                if (!isLocalPending) insertMention(target)
                                            }
                                        )
                                    }
                                } else {
                                  Column(Modifier.fillMaxWidth()) {
                                    // 弱化系统状态类记录：不抢焦点
                                    Text(
                                        "${WorkText.activityText(e)} · ${timeLabel(e.createdAt)}",
                                        fontSize = 10.5.sp,
                                        color = Color(0xFFB4B9C5),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
                                    )
                                    // 聊天分享建出的群：分享内容作为群里第一条，紧跟「创建」记录
                                    val shareIss = issue
                                    if (e.action == "created" && shareIss != null && shareIss.isChatShare && shareIss.description.isNotBlank()) {
                                        Spacer(Modifier.height(10.dp))
                                        SharedContentCard(api, shareIss.description)
                                    }
                                  }
                                }
                            }
                            if (allWithLocal.size > visibleLimit) {
                                item(key = "load_more_local") {
                                    Text(
                                        "显示最近 ${visibleEntries.size} / ${allWithLocal.size} 条 · 点击或上滑加载更早",
                                        fontSize = 11.sp,
                                        color = Brand.Navy,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { visibleLimit = (visibleLimit + 25).coerceAtMost(allWithLocal.size) }
                                            .padding(vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        if (hasNewBelow) {
                            Row(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp)
                                    .shadow(4.dp, RoundedCornerShape(18.dp))
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Brand.Ink)
                                    .clickable {
                                        hasNewBelow = false
                                        scope.launch { listState.animateScrollToItem(0) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("有新动态", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }

                        // 右侧目录细条：轻点弹出底部目录抽屉，按住上下拖进鱼眼雷达；置于最顶层避免被有新动态按钮遮挡
                        val workCanScroll by remember(allWithLocal.size, visibleLimit) {
                            derivedStateOf {
                                val info = listState.layoutInfo
                                allWithLocal.size > visibleLimit ||
                                    ((listState.canScrollForward || listState.canScrollBackward) &&
                                        info.totalItemsCount > info.visibleItemsInfo.size + 1)
                            }
                        }
                        TimelineRadarOverlay(
                            chapters = workChapters,
                            currentChapterIndex = currentWorkChapterIdx,
                            canScroll = workCanScroll,
                            isScrolling = listState.isScrollInProgress,
                            onJump = { chap ->
                                dismissKeyboard()
                                val targetListIdx = (allWithLocal.lastIndex - chap.targetIndex).coerceAtLeast(0)
                                val needExpand = targetListIdx >= visibleLimit
                                if (needExpand) {
                                    visibleLimit = (targetListIdx + 10).coerceAtMost(allWithLocal.size)
                                }
                                flashEntryId = chap.id
                                scope.launch {
                                    if (needExpand) {
                                        withFrameNanos { }
                                    }
                                    listState.animateScrollToItem(targetListIdx)
                                }
                            }
                        )
                    }
                }
            }

            // @ 成员与智能体选择面板（头像为主、轻折叠名字；仅展示有权限调用的智能体）
            AnimatedVisibility(visible = mentionPanelOpen) {
                MentionPickerPanel(
                    query = atQuery.orEmpty(),
                    agents = invocableAgents.map { MentionTarget("agent", it.id, it.name, it.avatarUrl) },
                    members = allWorkspaceMembers.filter { it.userId != myId }.map { MentionTarget("member", it.userId, it.name, it.avatarUrl) },
                    onPick = { insertMention(it) },
                    onClose = { showMentionPicker = false }
                )
            }

            // 底部：运行状态 + 头像快选协作栏 + 输入框
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
            Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 10.dp, vertical = 7.dp)) {
                val act = active
                if (act != null) {
                    val digest = remember(act, liveMsgs) { extractThinkingDigest(act, liveMsgs) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Brand.LavenderSoft, RoundedCornerShape(10.dp))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(runningAgentName, runningAgent?.avatarUrl, size = 18.dp)
                        Spacer(Modifier.width(6.dp))
                        CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = Brand.Navy)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${if (act.status == "queued") "排队中" else "处理中"} · ${digest.stageLabel}",
                            fontSize = 11.5.sp, color = Brand.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (stopping) "停止中…" else "停止", fontSize = 11.5.sp, color = Brand.Danger, fontWeight = FontWeight.Medium,
                            modifier = Modifier.pressOutset(6.dp, 3.dp, RoundedCornerShape(7.dp), enabled = !stopping) {
                                stopping = true
                                scope.launch {
                                    io { api.cancelTask(act.taskId) }
                                        .onSuccess { active = null; AppState.showToast("已停止") }
                                        .onFailure { AppState.showToast(it.message ?: "停止失败", MicroToastIcon.INFO, danger = true) }
                                    stopping = false
                                }
                            }.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (act.canSupplement) {
                        Row(Modifier.padding(top = 5.dp, start = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ModeChip("补充给这一轮", steerMode) { steerMode = true }
                            ModeChip("等它做完再处理", !steerMode) { steerMode = false }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }

                // 头像优先协作快选栏（方案 B：默认静音智能体，点头像点亮唤起；点同事头像直接 @）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        quickAgents.forEach { ag ->
                            val on = ag.id in awakenedAgentIds || input.contains("@${ag.name}")
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (on) Color(0xFFEDF3FF) else Color.Transparent)
                                    .border(
                                        width = if (on) 1.dp else 0.7.dp,
                                        color = if (on) Color(0xFF3370FF) else Brand.Border,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        awakenedAgentIds = if (ag.id in awakenedAgentIds) awakenedAgentIds - ag.id else awakenedAgentIds + ag.id
                                    }
                                    .padding(
                                        start = 2.dp,
                                        end = if (on) 8.dp else 2.dp,
                                        top = 2.dp,
                                        bottom = 2.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.alpha(if (on) 1f else 0.72f)) {
                                    Avatar(ag.name, ag.avatarUrl, size = 22.dp)
                                }
                                if (on) {
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        if (quickAgents.size == 1) "唤起" else foldDisplayName(ag.name, 6),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFF2B5CE6),
                                        maxLines = 1,
                                        softWrap = false,
                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                    )
                                }
                            }
                        }

                        if (quickAgents.isNotEmpty() && quickMembers.isNotEmpty()) {
                            Box(Modifier.width(0.8.dp).height(14.dp).background(Brand.Border))
                        }

                        quickMembers.forEach { mb ->
                            val mentioned = input.contains("@${mb.name}")
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .border(
                                        width = if (mentioned) 1.2.dp else 0.6.dp,
                                        color = if (mentioned) Color(0xFF3370FF) else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { insertMention(mb) }
                                    .padding(1.5.dp)
                            ) {
                                Box(Modifier.alpha(if (mentioned) 1f else 0.78f)) {
                                    Avatar(mb.name, mb.avatarUrl, size = 22.dp)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(6.dp))
                    Text(
                        "@",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (mentionPanelOpen) Color.White else Color(0xFF2B5CE6),
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (mentionPanelOpen) Color(0xFF3370FF) else Color(0xFFEDF3FF))
                            .clickable {
                                if (!mentionPanelOpen) dismissKeyboard()
                                showMentionPicker = !showMentionPicker
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                replyTo?.let { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp).background(Brand.Surface, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "回复 ${WorkText.actorName(r.actorType, r.actorId, r.actorName)}：${Notify.cleanSummary(r.content, false, 0)}",
                            fontSize = 11.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        Text("✕", fontSize = 12.sp, color = Brand.Subtle, modifier = Modifier.padding(start = 8.dp).pressOutset(5.dp, 3.dp, RoundedCornerShape(6.dp)) { replyTo = null })
                    }
                }
                if (images.isNotEmpty()) {
                    Row(Modifier.padding(bottom = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        images.forEach { u -> PickedImageThumb(u) { images = images - u } }
                    }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).clickable {
                            dismissKeyboard()
                            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Add, "图片", tint = Brand.Muted, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.width(4.dp))
                    val anyAgentActive = awakenedAgentIds.isNotEmpty() ||
                        invocableAgents.any { input.contains("@${it.name}") }
                    val placeholder = if (anyAgentActive) "发消息并唤起智能体…" else "群聊发言，@ 或点头像可唤起…"
                    Box(
                        Modifier.weight(1f).heightIn(min = 36.dp).background(Brand.Surface, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (input.isEmpty()) Text(placeholder, fontSize = 13.5.sp, color = Brand.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicTextField(
                            value = input,
                            onValueChange = { next ->
                                input = next
                                if (trailingAtQuery(next) == null && !showMentionPicker) {
                                    showMentionPicker = false
                                }
                            },
                            textStyle = TextStyle(fontSize = 14.sp, color = Brand.Ink, lineHeight = 20.sp),
                            cursorBrush = SolidColor(Brand.Navy),
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    val canSend = (input.isNotBlank() || images.isNotEmpty()) && !sending && iss != null
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(if (canSend) Brand.Ink else Color(0xFFD6DAE2))
                            .clickable(enabled = canSend) {
                                val rawText = input.trim()
                                val imgs = images
                                val parent = replyTo?.let { it.parentId.ifEmpty { it.id } }
                                val steer = active?.canSupplement == true && steerMode
                                val (resolvedContent, suppressIds) = resolveMentionsForSend(
                                    rawText = rawText,
                                    picked = pickedMentions,
                                    knownTargets = allKnownTargets,
                                    awakenedAgentIds = awakenedAgentIds,
                                    assigneeAgent = assigneeAgent
                                )
                                val sendContent = resolvedContent.ifEmpty { "（见图片）" }
                                val optimistic = TimelineEntry(
                                    id = "local_pending_${System.currentTimeMillis()}",
                                    kind = "comment",
                                    actorType = "member",
                                    actorId = myId,
                                    actorName = myName,
                                    actorAvatar = "",
                                    createdAt = java.time.OffsetDateTime.now().toString(),
                                    action = "",
                                    details = "",
                                    content = sendContent,
                                    parentId = parent.orEmpty(),
                                    deleted = false,
                                    atts = emptyList()
                                )
                                pendingLocalComment = optimistic
                                input = ""
                                images = emptyList()
                                replyTo = null
                                awakenedAgentIds = emptySet()
                                pickedMentions = emptyMap()
                                showMentionPicker = false
                                sending = true
                                scope.launch { runCatching { listState.animateScrollToItem(0) } }
                                scope.launch {
                                    try {
                                        io {
                                            LocalStore.saveDraft(scopeKey, "issue:$issueId", "")
                                            val ids = imgs.mapIndexed { idx, u ->
                                                val name = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                                    if (c.moveToFirst()) c.getString(0) else null
                                                } ?: "image_$idx.jpg"
                                                val mime = ctx.contentResolver.getType(u) ?: "image/jpeg"
                                                api.uploadForIssue(issueId, name, mime, ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() })
                                            }
                                            api.comment(issueId, sendContent, ids, steer, parent, suppressIds)
                                        }.onSuccess {
                                            reload++
                                        }.onFailure { e ->
                                            pendingLocalComment = null
                                            if (input.isBlank() && rawText.isNotEmpty()) input = rawText
                                            if (images.isEmpty() && imgs.isNotEmpty()) images = imgs
                                            if (e is AuthExpired) onAuthExpired()
                                            else AppState.showToast("发送失败：${e.message}", MicroToastIcon.INFO, danger = true)
                                        }
                                    } finally {
                                        sending = false
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (sending) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                        else Icon(Icons.Default.KeyboardArrowUp, "发送", tint = Color.White, modifier = Modifier.size(21.dp))
                    }
                }
            }
        }

        // 右侧边栏抽屉：任务链接、参与者、任务说明、产物与文件、子任务
        IssueRightDrawer(
            visible = showDrawer && iss != null,
            api = api,
            iss = iss,
            myId = myId,
            participants = participants,
            attachments = allAttachments,
            children = children,
            onDismiss = { showDrawer = false },
            onOpenChild = { child ->
                showDrawer = false
                onOpenChild(child.id, child.title, child.identifier)
            }
        )

        actionComment?.let { targetComment ->
            val liveComment = entries.firstOrNull { it.id == targetComment.id } ?: targetComment
            val linkRef = iss?.identifier?.ifEmpty { issueId } ?: identifierHint.ifEmpty { issueId }
            val commentUrl = api.commentWebUrl(linkRef, liveComment.id)
            val myActive = remember(liveComment.reactions, myId) {
                liveComment.reactions.filter { it.actorType == "member" && it.actorId == myId }.map { it.emoji }.toSet()
            }
            val authorName = WorkText.actorName(liveComment.actorType, liveComment.actorId, liveComment.actorName)
            val authorAvatar = WorkText.actorAvatar(liveComment.actorType, liveComment.actorId, liveComment.actorAvatar)
            val isMine = liveComment.actorType == "member" && liveComment.actorId == myId
            val canMentionAuthor = when {
                isMine -> false
                liveComment.actorType == "agent" -> AppState.canInvokeAgent(liveComment.actorId)
                liveComment.actorType == "member" && liveComment.actorId.isNotEmpty() -> true
                else -> false
            }
            val cleanText = liveComment.content.replace(Regex("!(?:file)?\\[[^\\]]*]\\(/api/attachments/[^)]*\\)"), "").trim()
            CommentActionSheet(
                activeEmojis = myActive,
                hasText = cleanText.isNotEmpty(),
                canMentionAuthor = canMentionAuthor,
                authorLabel = foldDisplayName(authorName, 8),
                onPickEmoji = { emoji ->
                    toggleCommentReaction(liveComment.id, emoji)
                    actionComment = null
                },
                onReply = {
                    replyTo = liveComment
                    actionComment = null
                },
                onShare = {
                    actionComment = null
                    inAppShareTarget = liveComment to commentUrl
                },
                onCopyLink = {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("comment_link", commentUrl))
                    AppState.showToast("已复制链接")
                    actionComment = null
                },
                onCopyText = {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("comment_text", cleanText.ifEmpty { commentUrl }))
                    AppState.showToast("已复制")
                    actionComment = null
                },
                onSelectText = {
                    selectTextContent = cleanText
                    actionComment = null
                },
                onMentionAuthor = {
                    insertMention(MentionTarget(liveComment.actorType, liveComment.actorId, authorName, authorAvatar))
                    actionComment = null
                },
                onDismiss = { actionComment = null }
            )
        }

        inAppShareTarget?.let { (commentToShare, shareUrl) ->
            InAppShareSheet(
                api = api,
                prefs = prefs,
                issueId = issueId,
                issueTitle = iss?.title?.ifEmpty { titleHint } ?: titleHint,
                comment = commentToShare,
                shareUrl = shareUrl,
                onDismiss = { inAppShareTarget = null },
                onSentInCurrentIssue = { names ->
                    inAppShareTarget = null
                    reload++
                    AppState.showToast("已发站内消息提醒 $names")
                },
                onCreatedNewIssue = { createdIss, names ->
                    inAppShareTarget = null
                    AppState.showToast("已发站内消息给 $names")
                    onOpenChild(createdIss.id, createdIss.title, createdIss.identifier)
                }
            )
        }

        selectTextContent?.let { textToSelect ->
            FreeTextSelectSheet(
                text = textToSelect,
                onDismiss = { selectTextContent = null }
            )
        }

        emojiPickerTarget?.let { target ->
            val myActiveEmojis = remember(target, entries, iss, myId) {
                val list = if (target == "issue") iss?.reactions.orEmpty()
                else entries.firstOrNull { it.id == target.removePrefix("comment:") }?.reactions.orEmpty()
                list.filter { it.actorType == "member" && it.actorId == myId }.map { it.emoji }.toSet()
            }
            EmojiPickerSheet(
                activeEmojis = myActiveEmojis,
                onPick = { emoji ->
                    if (target == "issue") toggleIssueReaction(emoji)
                    else toggleCommentReaction(target.removePrefix("comment:"), emoji)
                    emojiPickerTarget = null
                },
                onDismiss = { emojiPickerTarget = null }
            )
        }
    }
}

@Composable
private fun MentionPickerPanel(
    query: String,
    agents: List<MentionTarget>,
    members: List<MentionTarget>,
    onPick: (MentionTarget) -> Unit,
    onClose: () -> Unit,
) {
    val q = query.trim()
    val filteredAgents = remember(agents, q) {
        if (q.isEmpty()) agents else agents.filter { it.name.contains(q, ignoreCase = true) }
    }
    val filteredMembers = remember(members, q) {
        if (q.isEmpty()) members else members.filter { it.name.contains(q, ignoreCase = true) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White)
            .border(0.5.dp, Brand.Border)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (q.isEmpty()) "选择要 @ 的智能体或同事" else "匹配「@$q」",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Muted,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Default.Close, "关闭", tint = Brand.Subtle,
                modifier = Modifier.pressOutset(5.dp, 5.dp, CircleShape, onClick = onClose).size(16.dp)
            )
        }
        if (filteredAgents.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("智能体 · 选中即唤起", fontSize = 10.5.sp, color = Brand.Subtle)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                filteredAgents.forEach { t ->
                    Column(
                        Modifier
                            .width(58.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(t) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Avatar(t.name, t.avatarUrl, size = 36.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            t.name,
                            fontSize = 10.5.sp,
                            color = Brand.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        if (filteredMembers.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("同事 · 仅通知对方，不打扰智能体", fontSize = 10.5.sp, color = Brand.Subtle)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                filteredMembers.forEach { t ->
                    Column(
                        Modifier
                            .width(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(t) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Avatar(t.name, t.avatarUrl, size = 34.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            t.name,
                            fontSize = 10.5.sp,
                            color = Brand.InkSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        if (filteredAgents.isEmpty() && filteredMembers.isEmpty()) {
            Text("没有匹配的成员或智能体", fontSize = 12.sp, color = Brand.Subtle, modifier = Modifier.padding(vertical = 10.dp))
        }
    }
}

@Composable
private fun IssueRightDrawer(
    visible: Boolean,
    api: Api,
    iss: IssueBrief?,
    myId: String,
    participants: List<MentionTarget>,
    attachments: List<Att>,
    children: List<ChildIssueBrief>,
    onDismiss: () -> Unit,
    onOpenChild: (ChildIssueBrief) -> Unit,
) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x52000000))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
        )
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(initialOffsetX = { it }),
        exit = slideOutHorizontally(targetOffsetX = { it }),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            val drawerGuard = LocalHorizontalGuard.current
            Column(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.84f)
                    .widthIn(max = 320.dp)
                    .shadow(18.dp)
                    .background(Color.White)
                    .systemBarsPadding()
                    .pointerInput(drawerGuard) {
                        val closePx = 56.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                            var closed = false
                            var aborted = drawerGuard?.locked == true
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Final)
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (drawerGuard?.locked == true || change.isConsumed) aborted = true
                                if (!closed && !aborted) {
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (dx > closePx && dx > abs(dy) * 1.4f) {
                                        closed = true
                                        onDismiss()
                                    }
                                }
                                if (change.changedToUpIgnoreConsumed()) break
                            }
                        }
                    }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("任务信息", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                    if (iss != null && iss.identifier.isNotEmpty()) {
                        Text(iss.identifier, fontSize = 11.5.sp, color = Brand.Subtle)
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (iss != null) {
                        // 任务链接
                        val ctx = LocalContext.current
                        val issueUrl = remember(iss.id, iss.identifier) {
                            api.issueWebUrl(iss.identifier.ifEmpty { iss.id })
                        }
                        var copiedUrl by remember(issueUrl) { mutableStateOf(false) }
                        LaunchedEffect(copiedUrl) { if (copiedUrl) { delay(1500); copiedUrl = false } }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (copiedUrl) Brand.SuccessSoft else Brand.Surface)
                                    .clickable {
                                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("issue_link", issueUrl))
                                        copiedUrl = true
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val linkTint = if (copiedUrl) Brand.Success else Brand.Ink
                                    if (copiedUrl) AppIcons.Check(linkTint, 14.dp) else AppIcons.LinkChain(linkTint, 15.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (copiedUrl) "已复制链接" else "复制任务链接",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = linkTint
                                    )
                                }
                            }
                        }

                        // 参与者头像墙
                        if (participants.isNotEmpty()) {
                            Column {
                                Text("参与者（${participants.size}）", fontSize = 11.5.sp, color = Brand.Subtle, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(8.dp))
                                val partScroll = rememberScrollState()
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .claimHorizontalGestures(enabled = partScroll.maxValue > 0)
                                        .horizontalScroll(partScroll),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    participants.forEach { p ->
                                        Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Avatar(p.name, p.avatarUrl, size = 34.dp)
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                p.name,
                                                fontSize = 10.5.sp,
                                                color = Brand.InkSoft,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 任务说明
                        Column {
                            Text("任务说明", fontSize = 11.5.sp, color = Brand.Subtle, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brand.SurfaceAlt)
                                    .padding(12.dp)
                            ) {
                                if (iss.description.isBlank()) {
                                    Text("暂无说明", fontSize = 12.5.sp, color = Brand.Subtle)
                                } else {
                                    SelectionContainer { Markdown(iss.description, api = api) }
                                }
                            }
                        }

                        // 产物与文件
                        Column {
                            Text("产物与文件（${attachments.size}）", fontSize = 11.5.sp, color = Brand.Subtle, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            if (attachments.isEmpty()) {
                                Text("暂无文件或图片产物", fontSize = 12.sp, color = Brand.Subtle)
                            } else {
                                val imgs = attachments.filter { it.isImage() }
                                val files = attachments.filterNot { it.isImage() }
                                if (imgs.isNotEmpty()) {
                                    MediaGallery(api, imgs.map { it.toMediaRef() })
                                    if (files.isNotEmpty()) Spacer(Modifier.height(8.dp))
                                }
                                files.forEach { a ->
                                    when {
                                        a.isVideo() -> VideoCard(api, a.toMediaRef())
                                        a.name.endsWith(".apk", true) -> ApkCard(api, a)
                                        else -> FileAttachmentCard(api, a)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        }

                        // 子任务
                        Column {
                            Text("子任务（${children.size}）", fontSize = 11.5.sp, color = Brand.Subtle, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            if (children.isEmpty()) {
                                Text("暂无子任务", fontSize = 12.sp, color = Brand.Subtle)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    children.forEach { c ->
                                        val cActor = if (c.assigneeId.isNotEmpty()) WorkText.actorName(c.assigneeType, c.assigneeId) else ""
                                        val cAvatar = if (c.assigneeId.isNotEmpty()) WorkText.actorAvatar(c.assigneeType, c.assigneeId) else null
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Brand.SurfaceAlt)
                                                .clickable { onOpenChild(c) }
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (cActor.isNotEmpty()) {
                                                Avatar(cActor, cAvatar, size = 20.dp)
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            Text(
                                                c.title.ifEmpty { "（无标题）" },
                                                fontSize = 13.sp,
                                                color = Brand.Ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            AppIcons.ChevronRight(Brand.Subtle, 15.dp)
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

@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, fontSize = 11.sp,
        color = if (selected) Brand.Navy else Brand.Muted,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .border(0.8.dp, if (selected) Brand.Navy else Brand.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentItem(
    api: Api,
    e: TimelineEntry,
    mine: Boolean,
    myId: String = "",
    parent: TimelineEntry?,
    sendingHint: Boolean = false,
    onToggleReaction: (String) -> Unit = {},
    onOpenEmojiPicker: () -> Unit = {},
    onOpenActions: () -> Unit = {},
    onTapContent: () -> Unit = {},
    onQuickMention: (MentionTarget) -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val name = WorkText.actorName(e.actorType, e.actorId, e.actorName)
    val avatarUrl = WorkText.actorAvatar(e.actorType, e.actorId, e.actorAvatar)
    val isAgent = e.actorType == "agent"
    val text = e.content.replace(Regex("!(?:file)?\\[[^\\]]*]\\(/api/attachments/[^)]*\\)"), "").trim()
    val triggerLongPress: () -> Unit = {
        if (!sendingHint) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onOpenActions()
        }
    }
    val quote: @Composable () -> Unit = {
        if (parent != null) {
            Text(
                "↪ 回复 ${WorkText.actorName(parent.actorType, parent.actorId, parent.actorName)}：${Notify.cleanSummary(parent.content, false, 0)}",
                fontSize = 11.sp, color = Brand.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
    }
    val referenced = remember(e.id, e.content) {
        Regex("/api/attachments/([0-9a-fA-F-]{36})/").findAll(e.content).map { it.groupValues[1] }.toSet()
    }
    val rest = e.atts.filterNot { it.id in referenced }
    val restMedia: @Composable () -> Unit = {
        val imgs = rest.filter { it.isImage() }
        if (imgs.isNotEmpty()) Box(Modifier.padding(top = 6.dp)) { MediaGallery(api, imgs.map { it.toMediaRef() }) }
        rest.filterNot { it.isImage() }.forEach { a ->
            Box(Modifier.padding(top = 6.dp)) {
                when {
                    a.isVideo() -> VideoCard(api, a.toMediaRef())
                    a.name.endsWith(".apk", true) -> ApkCard(api, a)
                    else -> FileAttachmentCard(api, a)
                }
            }
        }
    }
    if (e.deleted) {
        Text("（评论已删除）", fontSize = 11.sp, color = Brand.Subtle, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        return
    }
    when {
        // 自己发的群聊气泡（右对齐，长按弹出飞书风格操作卡）
        mine -> {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                Box(Modifier.widthIn(max = 280.dp)) { quote() }
                val bubbleShape = RoundedCornerShape(18.dp, 18.dp, 5.dp, 18.dp)
                Column(
                    Modifier.widthIn(max = 300.dp)
                        .clip(bubbleShape)
                        .background(Color(0xFFEDF2FF), bubbleShape)
                        .combinedClickable(
                            onClick = onTapContent,
                            onLongClick = triggerLongPress
                        )
                        .padding(horizontal = 13.dp, vertical = 9.dp)
                ) {
                    if (text.isNotEmpty() && text != "（见图片）") Markdown(e.content.trim(), api = api, atts = e.atts)
                    restMedia()
                }
                if (e.reactions.isNotEmpty()) {
                    Spacer(Modifier.height(5.dp))
                    ReactionBar(
                        reactions = e.reactions,
                        myId = myId,
                        alignEnd = true,
                        onToggle = onToggleReaction,
                        onOpenPicker = onOpenEmojiPicker
                    )
                }
                Text(
                    if (sendingHint) "发送中…" else timeLabel(e.createdAt),
                    fontSize = 10.5.sp,
                    color = if (sendingHint) Brand.Navy else Brand.Subtle,
                    modifier = Modifier.padding(top = 3.dp, end = 4.dp)
                )
            }
        }
        // 智能体消息卡片（极简卡片，长按弹出飞书风格底部操作卡）
        isAgent -> {
            val cardShape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(Color.White)
                    .border(0.6.dp, Color(0xFFE6E9F2), cardShape)
                    .combinedClickable(
                        onClick = onTapContent,
                        onLongClick = triggerLongPress
                    )
                    .padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val canMentionThisAgent = AppState.canInvokeAgent(e.actorId)
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .then(
                                if (canMentionThisAgent) Modifier.clickable { onQuickMention(MentionTarget("agent", e.actorId, name, avatarUrl)) }
                                else Modifier
                            )
                    ) {
                        Avatar(name, avatarUrl, size = 22.dp)
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        foldDisplayName(name, 16),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "智能体",
                        fontSize = 9.5.sp,
                        color = Color(0xFF5A6578),
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        modifier = Modifier
                            .background(Color(0xFFF1F3FA), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    Text(timeLabel(e.createdAt), fontSize = 10.5.sp, color = Brand.Subtle)
                }
                Spacer(Modifier.height(6.dp))
                quote()
                if (e.content.isNotBlank() || e.atts.isEmpty()) {
                    val reveal = remember(e.id) { AppState.shouldReveal(e.id, e.createdAt) }
                    Markdown(e.content.trim().ifEmpty { "（空）" }, api = api, atts = e.atts, reveal = reveal)
                }
                restMedia()
                if (e.reactions.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                    ReactionBar(
                        reactions = e.reactions,
                        myId = myId,
                        onToggle = onToggleReaction,
                        onOpenPicker = onOpenEmojiPicker
                    )
                }
            }
        }
        // 同事发的群聊气泡（左对齐，长按弹出飞书风格底部操作卡）
        else -> {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(Modifier.clip(CircleShape).clickable { onQuickMention(MentionTarget("member", e.actorId, name, avatarUrl)) }) {
                    Avatar(name, avatarUrl, size = 32.dp)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Brand.InkSoft)
                        Spacer(Modifier.width(6.dp))
                        Text(timeLabel(e.createdAt), fontSize = 10.5.sp, color = Brand.Subtle)
                    }
                    Spacer(Modifier.height(3.dp))
                    quote()
                    val bubbleShape = RoundedCornerShape(5.dp, 16.dp, 16.dp, 16.dp)
                    Column(
                        Modifier.widthIn(max = 290.dp)
                            .clip(bubbleShape)
                            .background(Color.White, bubbleShape)
                            .border(0.5.dp, Brand.Border, bubbleShape)
                            .combinedClickable(
                                onClick = onTapContent,
                                onLongClick = triggerLongPress
                            )
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        if (e.content.isNotBlank() || e.atts.isEmpty()) Markdown(e.content.trim().ifEmpty { "（空）" }, api = api, atts = e.atts)
                        restMedia()
                    }
                    if (e.reactions.isNotEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        ReactionBar(
                            reactions = e.reactions,
                            myId = myId,
                            onToggle = onToggleReaction,
                            onOpenPicker = onOpenEmojiPicker
                        )
                    }
                }
            }
        }
    }
}

// ============================================================
// 应用内「分享给同事」（在 Multica 站内直接形成消息通知对方）
// ============================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InAppShareSheet(
    api: Api,
    prefs: android.content.SharedPreferences,
    issueId: String,
    issueTitle: String,
    comment: TimelineEntry?,
    shareUrl: String,
    onDismiss: () -> Unit,
    onSentInCurrentIssue: (String) -> Unit,
    onCreatedNewIssue: (IssueBrief, String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val myId = remember { prefs.getString("user_id", "").orEmpty() }
    val myName = remember { prefs.getString("user_name", "").orEmpty().ifEmpty { "我" } }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }

    var members by remember { mutableStateOf(AppState.members.values.filter { it.userId != myId }) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    // false = 在当前任务内发引用消息 @同事（不惊动智能体）；true = 转发形成一条新的站内讨论消息发给同事
    var createNewThread by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (members.isEmpty()) {
            io { api.members() }.onSuccess { map ->
                if (map.isNotEmpty()) {
                    LocalStore.saveMembers(scopeKey, map)
                    members = map.values.filter { it.userId != myId }
                }
            }
        }
    }

    val authorName = comment?.let { WorkText.actorName(it.actorType, it.actorId, it.actorName) }.orEmpty()
    val rawCommentText = comment?.content.orEmpty()
        .replace(Regex("!(?:file)?\\[[^\\]]*]\\(/api/attachments/[^)]*\\)"), "")
        .trim()
    val previewSummary = remember(comment, issueTitle) {
        if (comment != null) {
            val s = Notify.cleanSummary(rawCommentText, false, 0).ifEmpty { "（附件消息）" }
            "$authorName：$s"
        } else {
            issueTitle.ifEmpty { "当前工作讨论" }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!sending) onDismiss() },
        sheetState = sheetState,
        containerColor = Color.White,
        scrimColor = Color(0x52000000),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
        ) {
            Text("分享", fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
            Spacer(Modifier.height(12.dp))

            // 分享内容预览卡片
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Color(0xFFF6F7FA))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                if (comment != null && issueTitle.isNotEmpty()) {
                    Text(
                        issueTitle,
                        fontSize = 11.sp,
                        color = Brand.Subtle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    previewSummary,
                    fontSize = 13.sp,
                    color = Brand.InkSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp
                )
            }

            Spacer(Modifier.height(14.dp))

            // 选择同事（头像优先，可多选）
            Text(
                if (selectedIds.isEmpty()) "同事" else "同事 · ${selectedIds.size}",
                fontSize = 11.5.sp,
                color = Brand.Subtle,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(8.dp))
            if (members.isEmpty()) {
                Text("暂无可选同事", fontSize = 12.5.sp, color = Brand.Subtle)
            } else {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    members.forEach { m ->
                        val sel = m.userId in selectedIds
                        Column(
                            Modifier
                                .width(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedIds = if (sel) selectedIds - m.userId else selectedIds + m.userId
                                }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .border(if (sel) 2.dp else 0.dp, if (sel) Color(0xFF3370FF) else Color.Transparent, CircleShape)
                                    .padding(2.dp)
                            ) {
                                Avatar(m.name, m.avatarUrl, size = 36.dp)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                m.name,
                                fontSize = 11.sp,
                                color = if (sel) Color(0xFF2B5CE6) else Brand.InkSoft,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 站内发送方式切换
            Row(
                Modifier
                    .background(Color(0xFFF2F3F7), CircleShape)
                    .padding(2.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterCapsuleItem("当前讨论 @提醒", !createNewThread) { createNewThread = false }
                FilterCapsuleItem("单独发新消息", createNewThread) { createNewThread = true }
            }

            Spacer(Modifier.height(10.dp))

            // 可选附言
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Brand.Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                if (note.isEmpty()) Text("附言", fontSize = 13.5.sp, color = Brand.Subtle)
                BasicTextField(
                    value = note,
                    onValueChange = { note = it },
                    maxLines = 3,
                    textStyle = TextStyle(fontSize = 13.5.sp, color = Brand.Ink),
                    cursorBrush = SolidColor(Brand.Ink),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (errorMsg.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(errorMsg, fontSize = 12.sp, color = Brand.Danger)
            }

            Spacer(Modifier.height(14.dp))

            val canSend = selectedIds.isNotEmpty() && !sending
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (canSend) Brand.Ink else Color(0xFFD6DAE2))
                    .clickable(enabled = canSend) {
                        sending = true
                        errorMsg = ""
                        val chosen = members.filter { it.userId in selectedIds }
                        val names = chosen.joinToString("、") { it.name }
                        val mentions = chosen.joinToString(" ") { "[@${it.name}](mention://member/${it.userId})" }
                        val noteText = note.trim()
                        val allAgentIds = AppState.allAgents().map { it.id }
                        scope.launch {
                            if (!createNewThread) {
                                val msg = buildString {
                                    append(mentions)
                                    append(" ")
                                    append(noteText.ifEmpty { if (comment != null) "分享这条消息给你看下" else "分享这个工作给你看下" })
                                }
                                io {
                                    api.comment(
                                        issueId = issueId,
                                        text = msg,
                                        attachmentIds = emptyList(),
                                        steer = false,
                                        parentId = comment?.id,
                                        suppressAgentIds = allAgentIds
                                    )
                                }.onSuccess {
                                    onSentInCurrentIssue(names)
                                }.onFailure { e ->
                                    errorMsg = e.message ?: "发送失败"
                                }
                            } else {
                                val newTitle = buildString {
                                    append("分享：")
                                    append((issueTitle.ifEmpty { previewSummary }).take(26))
                                }
                                val body = buildString {
                                    append("由 **$myName** 分享自「$issueTitle」：\n\n")
                                    if (comment != null) {
                                        append("> **$authorName**：\n\n")
                                        append(rawCommentText.ifEmpty { "（附件消息）" })
                                        append("\n\n")
                                    }
                                    append("原消息直达：$shareUrl")
                                }
                                io {
                                    val created = api.createIssue(newTitle, body)
                                    val firstMsg = "$mentions ${noteText.ifEmpty { "分享这条内容给你看下" }}"
                                    runCatching {
                                        api.comment(
                                            issueId = created.id,
                                            text = firstMsg,
                                            attachmentIds = emptyList(),
                                            steer = false,
                                            parentId = null,
                                            suppressAgentIds = allAgentIds
                                        )
                                    }
                                    created
                                }.onSuccess { created ->
                                    onCreatedNewIssue(created, names)
                                }.onFailure { e ->
                                    errorMsg = e.message ?: "发送失败"
                                }
                            }
                            sending = false
                        }
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                if (sending) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(
                        if (selectedIds.isEmpty()) "请先选择同事" else "发站内消息给 ${selectedIds.size} 位同事",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            // 底部弱化次要入口：复制链接 / 转发到微信飞书等外部应用
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "复制链接",
                    fontSize = 12.sp,
                    color = Brand.Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("share_link", shareUrl))
                            AppState.showToast("已复制链接")
                            onDismiss()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                Text("·", fontSize = 12.sp, color = Brand.Border)
                Text(
                    "转发到其他应用",
                    fontSize = 12.sp,
                    color = Brand.Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val shareBody = buildString {
                                if (issueTitle.isNotEmpty()) append("【$issueTitle】\n")
                                if (comment != null) append("$previewSummary\n")
                                append(shareUrl)
                            }
                            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, shareBody)
                            }
                            ctx.startActivity(android.content.Intent.createChooser(intent, "转发到其他应用"))
                            onDismiss()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

// ============================================================
// 私聊会话 → 在 Multica 站内分享给同事形成消息
// ============================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareCollabSheet(
    api: Api,
    prefs: android.content.SharedPreferences,
    defaultTitle: String,
    agentName: String,
    allMsgs: List<Msg>,
    focusMsg: Msg?,
    initialSingleOnly: Boolean,
    onDismiss: () -> Unit,
    onOpenCreatedIssue: (IssueBrief) -> Unit,
    sessionId: String = "",
    onShared: (ChatShare) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val myId = remember { prefs.getString("user_id", "").orEmpty() }
    val myName = remember { prefs.getString("user_name", "").orEmpty().ifEmpty { "我" } }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }

    var title by remember { mutableStateOf(defaultTitle) }
    var note by remember { mutableStateOf("") }
    var singleOnly by remember { mutableStateOf(initialSingleOnly && focusMsg != null) }
    var members by remember { mutableStateOf(AppState.members.values.filter { it.userId != myId }) }
    var invitedIds by remember { mutableStateOf(setOf<String>()) }
    var creating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var created by remember { mutableStateOf<Triple<IssueBrief, String, String>?>(null) }

    LaunchedEffect(Unit) {
        if (members.isEmpty()) {
            io { api.members() }.onSuccess { map ->
                if (map.isNotEmpty()) {
                    LocalStore.saveMembers(scopeKey, map)
                    members = map.values.filter { it.userId != myId }
                }
            }
        }
    }

    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!creating) onDismiss() },
        sheetState = state,
        containerColor = Color.White,
        scrimColor = Color(0x66000000),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
        ) {
            val done = created
            if (done != null) {
                val (iss, url, targetNames) = done
                Text(
                    if (targetNames.isNotEmpty()) "已发站内消息给 $targetNames" else "已创建站内讨论",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Brand.Ink
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    SelectionContainer {
                        Text(url, fontSize = 12.5.sp, color = Color(0xFF2B5CE6), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brand.Surface)
                            .clickable {
                                val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_SUBJECT, iss.title)
                                    putExtra(android.content.Intent.EXTRA_TEXT, "${iss.title}\n$url")
                                }
                                ctx.startActivity(android.content.Intent.createChooser(share, "转发到其他应用"))
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("转发到其他应用", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brand.Ink)
                            .clickable { onOpenCreatedIssue(iss) }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("进入讨论", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            } else {
                Text("分享", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)

                if (members.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (invitedIds.isEmpty()) "同事" else "同事 · ${invitedIds.size}",
                        fontSize = 11.5.sp,
                        color = Brand.Subtle,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        members.forEach { m ->
                            val sel = m.userId in invitedIds
                            Column(
                                Modifier
                                    .width(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        invitedIds = if (sel) invitedIds - m.userId else invitedIds + m.userId
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .border(if (sel) 2.dp else 0.dp, if (sel) Color(0xFF3370FF) else Color.Transparent, CircleShape)
                                        .padding(2.dp)
                                ) {
                                    Avatar(m.name, m.avatarUrl, size = 34.dp)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    m.name,
                                    fontSize = 10.5.sp,
                                    color = if (sel) Color(0xFF2B5CE6) else Brand.InkSoft,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                if (focusMsg != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier
                            .background(Color(0xFFF2F3F7), CircleShape)
                            .padding(2.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterCapsuleItem("仅这条消息", singleOnly) { singleOnly = true }
                        FilterCapsuleItem("整段会话（最近 ${allMsgs.size.coerceAtMost(12)} 条）", !singleOnly) { singleOnly = false }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("主题", fontSize = 11.5.sp, color = Brand.Subtle, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    if (title.isEmpty()) Text("输入标题…", fontSize = 14.sp, color = Brand.Subtle)
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 14.sp, color = Brand.Ink),
                        cursorBrush = SolidColor(Brand.Ink),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    if (note.isEmpty()) Text("附言", fontSize = 13.5.sp, color = Brand.Subtle)
                    BasicTextField(
                        value = note,
                        onValueChange = { note = it },
                        maxLines = 2,
                        textStyle = TextStyle(fontSize = 13.5.sp, color = Brand.Ink),
                        cursorBrush = SolidColor(Brand.Ink),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorMsg.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(errorMsg, fontSize = 12.sp, color = Brand.Danger)
                }

                Spacer(Modifier.height(14.dp))
                val canCreate = title.isNotBlank() && !creating
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (canCreate) Brand.Ink else Color(0xFFD6DAE2))
                        .clickable(enabled = canCreate) {
                            creating = true
                            errorMsg = ""
                            val body = buildString {
                                append("由 **$myName** 从与 **$agentName** 的对话分享：\n\n")
                                if (singleOnly && focusMsg != null) {
                                    append(focusMsg.content.trim())
                                } else {
                                    allMsgs.takeLast(12).forEach { msg ->
                                        val speaker = if (msg.role == "user") myName else agentName
                                        append("### $speaker\n")
                                        append(msg.content.trim().ifEmpty { "（附件消息）" })
                                        append("\n\n")
                                    }
                                }
                            }.trim()
                            val chosenMembers = members.filter { it.userId in invitedIds }
                            val chosenNames = chosenMembers.joinToString("、") { it.name }
                            val noteText = note.trim()
                            val allAgentIds = AppState.allAgents().map { it.id }
                            val anchorMsgId = (if (singleOnly && focusMsg != null) focusMsg else allMsgs.lastOrNull())?.id.orEmpty()
                            scope.launch {
                                io {
                                    val iss = api.createIssue(title.trim(), body)
                                    // 打上来源标记：聊天里留分享卡片、工作列表「我发起」都据此还原（失败不影响分享本身）
                                    runCatching { api.tagChatShare(iss.id, sessionId, anchorMsgId, chosenNames) }
                                    if (chosenMembers.isNotEmpty()) {
                                        val mentions = chosenMembers.joinToString(" ") { "[@${it.name}](mention://member/${it.userId})" }
                                        val commentBody = "$mentions ${noteText.ifEmpty { "分享这段内容给你看下" }}"
                                        runCatching { api.comment(iss.id, commentBody, emptyList(), false, null, suppressAgentIds = allAgentIds) }
                                    }
                                    iss
                                }.onSuccess { iss ->
                                    val url = api.issueWebUrl(iss.identifier.ifEmpty { iss.id })
                                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("collab_link", url))
                                    created = Triple(iss, url, chosenNames)
                                    onShared(
                                        ChatShare(
                                            issueId = iss.id,
                                            identifier = iss.identifier,
                                            title = iss.title.ifEmpty { title.trim() },
                                            status = iss.status,
                                            sessionId = sessionId,
                                            msgId = anchorMsgId,
                                            toNames = chosenNames,
                                            createdAt = java.time.Instant.now().toString(),
                                            lastActivityAt = java.time.Instant.now().toString(),
                                        )
                                    )
                                }.onFailure { e ->
                                    errorMsg = e.message ?: "发送失败"
                                }
                                creating = false
                            }
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (creating) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text(
                            if (invitedIds.isNotEmpty()) "发站内消息给 ${invitedIds.size} 位同事" else "发到工作区并复制链接",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

private val QUICK_EMOJIS = listOf(
    "👍", "❤️", "🎉", "👀", "🚀", "👏", "✅", "🔥",
    "😂", "🙏", "👌", "💯", "🤔", "⚡", "🎯", "💪"
)

/** 表情回应条：按 emoji 聚合展示计数；点击切换自己的回应，长按查看回应人名单，点 + 弹出快捷面板。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ReactionBar(
    reactions: List<Reaction>,
    myId: String,
    alignEnd: Boolean = false,
    showAddWhenEmpty: Boolean = false,
    onToggle: (String) -> Unit,
    onOpenPicker: () -> Unit,
) {
    if (reactions.isEmpty() && !showAddWhenEmpty) return
    val ctx = LocalContext.current
    val grouped = remember(reactions) {
        val map = LinkedHashMap<String, MutableList<Reaction>>()
        reactions.forEach { r -> map.getOrPut(r.emoji) { mutableListOf() }.add(r) }
        map.entries.map { it.key to it.value.toList() }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp, if (alignEnd) Alignment.End else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = if (alignEnd) Modifier.fillMaxWidth() else Modifier
    ) {
        grouped.forEach { (emoji, list) ->
            val mine = list.any { it.actorType == "member" && it.actorId == myId }
            val shape = RoundedCornerShape(12.dp)
            Row(
                Modifier
                    .clip(shape)
                    .background(if (mine) Brand.LavenderSoft else Color(0xFFF3F4F8))
                    .border(0.7.dp, if (mine) Brand.Navy.copy(alpha = 0.45f) else Brand.Border, shape)
                    .combinedClickable(
                        onClick = { onToggle(emoji) },
                        onLongClick = {
                            val names = list.map { WorkText.actorName(it.actorType, it.actorId) }.distinct().joinToString("、")
                            AppState.showToast("$emoji：$names")
                        }
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(emoji, fontSize = 12.5.sp)
                Spacer(Modifier.width(3.dp))
                Text(
                    "${list.size}",
                    fontSize = 11.sp,
                    fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (mine) Brand.Navy else Brand.InkSoft
                )
            }
        }
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFF3F4F8))
                .border(0.6.dp, Brand.Border, RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenPicker)
                .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (reactions.isEmpty()) "☺ 回应" else "+",
                fontSize = 11.sp,
                color = Brand.Muted,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/** 飞书风格长按消息底部操作卡：顶部快捷表情回应条 + 下方 4 列宫格操作（回复/分享/复制链接/复制/自由选词/@TA）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentActionSheet(
    activeEmojis: Set<String>,
    hasText: Boolean,
    canMentionAuthor: Boolean,
    authorLabel: String,
    onPickEmoji: (String) -> Unit,
    onReply: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
    onCopyText: () -> Unit,
    onSelectText: () -> Unit,
    onMentionAuthor: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var expandEmojis by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        scrimColor = Color(0x4A000000),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 26.dp)) {
            // 1. 顶部飞书风格快捷表情回应条（默认 6 个高频 + 右侧展开全部 16 个，零裁切）
            if (!expandEmojis) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF5F6FA))
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QUICK_EMOJIS.take(6).forEach { emoji ->
                        val active = emoji in activeEmojis
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(if (active) Brand.LavenderSoft else Color.Transparent)
                                .then(
                                    if (active) Modifier.border(1.dp, Brand.Navy.copy(alpha = 0.55f), CircleShape)
                                    else Modifier
                                )
                                .clickable { onPickEmoji(emoji) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emoji, fontSize = 21.sp)
                        }
                    }
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .border(0.6.dp, Brand.Border, CircleShape)
                            .clickable { expandEmojis = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Add, "更多表情", tint = Brand.InkSoft, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF5F6FA))
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QUICK_EMOJIS.chunked(6).forEach { row ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            row.forEach { emoji ->
                                val active = emoji in activeEmojis
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(if (active) Brand.LavenderSoft else Color.Transparent)
                                        .then(
                                            if (active) Modifier.border(1.dp, Brand.Navy.copy(alpha = 0.55f), CircleShape)
                                            else Modifier
                                        )
                                        .clickable { onPickEmoji(emoji) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(emoji, fontSize = 21.sp)
                                }
                            }
                            repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // 2. 飞书风格 4 列宫格操作卡
            data class SheetAction(
                val label: String,
                val onClick: () -> Unit,
                val icon: @Composable () -> Unit,
            )
            val actions = buildList {
                add(SheetAction("回复", onReply) { AppIcons.ReplyArrow(Brand.Ink, 21.dp) })
                add(SheetAction("分享", onShare) { AppIcons.ShareOut(Brand.Ink, 21.dp) })
                add(SheetAction("复制链接", onCopyLink) { AppIcons.LinkChain(Brand.Ink, 21.dp) })
                add(SheetAction("复制", onCopyText) { AppIcons.CopyDoc(Brand.Ink, 21.dp) })
                if (hasText) {
                    add(SheetAction("自由选词", onSelectText) { AppIcons.TextSelect(Brand.Ink, 21.dp) })
                }
                if (canMentionAuthor) {
                    add(SheetAction("@$authorLabel", onMentionAuthor) { AppIcons.At(Brand.Ink, 21.dp) })
                }
            }

            actions.chunked(4).forEachIndexed { rowIdx, rowItems ->
                if (rowIdx > 0) Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { act ->
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = act.onClick)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFF5F6FA)),
                                contentAlignment = Alignment.Center
                            ) {
                                act.icon()
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                act.label,
                                fontSize = 11.5.sp,
                                color = Brand.InkSoft,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 自由选词弹窗：长按消息后点「自由选词」可精细框选局部文本或代码片段。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FreeTextSelectSheet(
    text: String,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        scrimColor = Color(0x4A000000),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("长按拖选所需文本", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                Text(
                    "完成",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 380.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFF7F8FA))
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                SelectionContainer {
                    Text(text, fontSize = 14.5.sp, lineHeight = 22.sp, color = Brand.Ink)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiPickerSheet(
    activeEmojis: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        scrimColor = Color(0x52000000),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            Text("选择表情回应", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
            Spacer(Modifier.height(14.dp))
            QUICK_EMOJIS.chunked(4).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { emoji ->
                        val active = emoji in activeEmojis
                        Box(
                            Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) Brand.LavenderSoft else Brand.Surface)
                                .border(
                                    if (active) 1.dp else 0.5.dp,
                                    if (active) Brand.Navy else Brand.Border,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { onPick(emoji) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emoji, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
    }
}

/** 未读数徽标：固定最小尺寸的胶囊，单个数字时为正圆，不随系统字号变形。 */
@Composable
fun CountBadge(n: Int, modifier: Modifier = Modifier) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fixed = with(density) { (10f / fontScale).sp }
    Box(
        modifier
            .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
            .background(Brand.Danger, RoundedCornerShape(50))
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (n > 99) "99+" else "$n",
            fontSize = fixed,
            lineHeight = fixed,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
        )
    }
}


/** 群聊页顶部的「分享内容」卡片：默认折叠，可展开全文。 */
@Composable
private fun SharedContentCard(api: Api, description: String) {
    var expanded by remember(description) { mutableStateOf(false) }
    val long = description.length > 360 || description.count { it == '\n' } > 10
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(0.8.dp, Color(0xFFE3E6EE), RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcons.ShareOut(Brand.Muted, 14.dp)
            Spacer(Modifier.width(6.dp))
            Text("分享内容", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = Brand.Muted)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (long && !expanded) Modifier.heightIn(max = 240.dp) else Modifier)
                .clip(RoundedCornerShape(2.dp))
        ) {
            SelectionContainer { Markdown(description, api = api) }
        }
        if (long) {
            Text(
                if (expanded) "收起" else "展开全文",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Navy,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .pressOutset(6.dp, 3.dp) { expanded = !expanded }
            )
        }
    }
}
