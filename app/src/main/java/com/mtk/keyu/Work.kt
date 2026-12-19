package com.mtk.keyu

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import org.json.JSONArray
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

    /** 工作板块允许触发推送提醒的未读消息类型：仅真实评论/@我/派单/验收/阻塞/失败，屏蔽纯进度与状态变更打扰。 */
    val pushTypes = setOf(
        "mentioned", "issue_assigned", "new_comment", "task_failed",
        "agent_blocked", "review_requested", "quick_create_failed",
        "doc_mentioned", "doc_comment", "share_created"
    )

    fun isPushWorthy(i: InboxItem) = i.type in pushTypes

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
        "squad" -> AppState.squadName(id) ?: fallback.ifEmpty { "小队" }
        "member" -> AppState.members[id]?.name ?: fallback.ifEmpty { "同事" }
        "system" -> "系统"
        else -> fallback.ifEmpty { "Multica" }
    }

    fun actorAvatar(type: String, id: String, fallback: String = ""): String? = when (type) {
        "agent" -> AppState.agentAvatar(id)
        "squad" -> AppState.squad(id)?.avatarUrl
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
        "workspace_active" -> statusLabel(i.issueStatus).ifEmpty { "进行中" }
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
    val rootIssueId: String,
    val rootTitle: String,
    val rootIdentifier: String,
    val latest: InboxItem,
    val items: List<InboxItem>,
    val isMultiBranch: Boolean = false,
    val branchCount: Int = 0,
    val pendingReviewCount: Int = 0,
    val activeSubCount: Int = 0,
    val memberIssueIds: Set<String> = emptySet(),
    val unreadIssueIds: Set<String> = emptySet(),
    val lastActivityAt: String = latest.createdAt,
    val latestActiveIssueId: String = latest.issueId,
    val rootStatus: String = latest.issueStatus,
) {
    val unread get() = items.count { !it.read }
}

/** 「我发起」的分享在收件箱里没有通知（自己的动作不会通知自己），用合成条目补进列表。 */
const val SHARE_ITEM_PREFIX = "share:"
fun InboxItem.isSynthShare() = id.startsWith(SHARE_ITEM_PREFIX)

/** 全工作区活跃未完结任务占位前缀（仅在「全部」视图展现，不参与「与我相关」与未读角标，保持 全部 ⊇ 与我相关 同源不变量）。 */
const val WORKSPACE_ITEM_PREFIX = "ws_active:"
fun InboxItem.isSynthWorkspace() = id.startsWith(WORKSPACE_ITEM_PREFIX)

private val WORKSPACE_ACTIVE_STATUSES = setOf("in_progress", "in_review", "todo", "blocked")

fun mergeWorkspaceActive(
    inbox: List<InboxItem>,
    activeRefs: List<InProgressRef>,
    hiddenWsIds: Set<String>,
): List<InboxItem> {
    val real = inbox.filterNot { it.isSynthWorkspace() }
    val present = real.map { it.issueId }.toSet()
    val synth = activeRefs.filter {
        it.id.isNotEmpty() &&
            it.status in WORKSPACE_ACTIVE_STATUSES &&
            it.id !in present &&
            it.id !in hiddenWsIds
    }.map { ref ->
        InboxItem(
            id = WORKSPACE_ITEM_PREFIX + ref.id,
            type = "workspace_active",
            issueId = ref.id,
            issueIdentifier = ref.identifier,
            title = ref.title,
            body = "",
            read = true,
            archived = false,
            createdAt = ref.updatedAt,
            issueStatus = ref.status,
            actorType = ref.assigneeType.ifEmpty { ref.creatorType },
            actorId = ref.assigneeId.ifEmpty { ref.creatorId },
            details = "",
        )
    }
    return real + synth
}

fun mergeMyShares(inbox: List<InboxItem>, shares: List<ChatShare>, myId: String, hidden: Set<String>): List<InboxItem> {
    val real = inbox.filterNot { it.isSynthShare() }
    val present = real.map { it.issueId }.toSet()
    val synth = shares.filter {
        it.issueId !in present && it.issueId !in hidden &&
            it.status != "done" && it.status != "cancelled"
    }.map { s ->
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

private fun isRefRelatedToUser(ref: InProgressRef, myUserId: String): Boolean {
    if (myUserId.isEmpty()) return false
    if (ref.assigneeType == "member" && ref.assigneeId == myUserId) return true
    if (ref.creatorType == "member" && ref.creatorId == myUserId) return true
    if (ref.requesterId == myUserId) return true
    if (ref.assigneeType == "agent" && AppState.agentOwnerId(ref.assigneeId) == myUserId) return true
    if (ref.creatorType == "agent" && AppState.agentOwnerId(ref.creatorId) == myUserId) return true
    if (ref.assigneeType == "squad") {
        val leaderId = AppState.squad(ref.assigneeId)?.leaderId.orEmpty()
        if (leaderId.isNotEmpty() && AppState.agentOwnerId(leaderId) == myUserId) return true
    }
    return false
}

/**
 * 严格以唯一「开端总目标（Root Issue）」单行归拢收件箱动态：
 * 同一棵任务树下的主单、子单、孙单全部向上溯源汇聚至开端总目标名下，消除过程碎片刷屏；
 * 同时基于同一份 items 源过滤，数学上严格保持「全部 ⊇ 与我相关」同源不变量。
 */
fun groupInbox(
    items: List<InboxItem>,
    relevantOnly: Boolean,
    myUserId: String = AppState.myUserId,
): List<InboxGroup> {
    val grouped = items
        .groupBy { item ->
            if (item.issueId.isEmpty()) item.id else WorkCache.resolveRootIssueId(item.issueId)
        }
        .mapNotNull { (k, rawGroup) ->
            val sorted = rawGroup.sortedByDescending { it.createdAt }
            val latest = sorted.first()
            if (latest.issueId.isEmpty()) {
                InboxGroup(
                    key = k,
                    rootIssueId = "",
                    rootTitle = latest.title,
                    rootIdentifier = "",
                    latest = latest,
                    items = sorted,
                )
            } else {
                val rootId = k
                val rootRef = WorkCache.topologyRefs[rootId]
                val rootItem = sorted.firstOrNull { it.issueId == rootId }
                val rootStatus = rootRef?.status?.takeIf { it.isNotBlank() }
                    ?: rootItem?.issueStatus?.takeIf { it.isNotBlank() }
                    ?: if (latest.issueId == rootId) latest.issueStatus else ""
                if (rootStatus == "cancelled" || (rootStatus.isEmpty() && sorted.all { it.issueStatus == "cancelled" })) {
                    return@mapNotNull null
                }
                if (rootStatus == "done" && sorted.none { !it.read }) {
                    return@mapNotNull null
                }
                val rTitle = rootRef?.title?.takeIf { it.isNotBlank() }
                    ?: rootItem?.title?.takeIf { it.isNotBlank() }
                    ?: latest.title
                val rIdent = rootRef?.identifier?.takeIf { it.isNotBlank() }
                    ?: rootItem?.issueIdentifier?.takeIf { it.isNotBlank() }
                    ?: latest.issueIdentifier
                val descendants = WorkCache.descendantsOfRoot(rootId)
                val memberIds = buildSet {
                    add(rootId)
                    sorted.forEach { if (it.issueId.isNotEmpty()) add(it.issueId) }
                    descendants.forEach { add(it.id) }
                }
                val unreadIssIds = sorted.asSequence()
                    .filter { !it.read && it.issueId.isNotEmpty() }
                    .map { it.issueId }
                    .toSet()
                val branchCnt = (memberIds.size - 1).coerceAtLeast(descendants.size)
                val pendingRevCnt = descendants.count { it.status == "in_review" }
                val activeSubCnt = descendants.count { it.status == "in_progress" || it.status == "todo" }
                var maxActAt = latest.createdAt
                var maxActIssueId = latest.issueId
                fun considerActivity(ts: String?, iid: String) {
                    if (!ts.isNullOrEmpty() && ts > maxActAt) {
                        maxActAt = ts
                        maxActIssueId = iid
                    }
                }
                considerActivity(rootRef?.updatedAt, rootId)
                descendants.forEach { d -> considerActivity(d.updatedAt, d.id) }
                InboxGroup(
                    key = rootId,
                    rootIssueId = rootId,
                    rootTitle = rTitle,
                    rootIdentifier = rIdent,
                    latest = latest,
                    items = sorted,
                    isMultiBranch = branchCnt > 0,
                    branchCount = branchCnt,
                    pendingReviewCount = pendingRevCnt,
                    activeSubCount = activeSubCnt,
                    memberIssueIds = memberIds,
                    unreadIssueIds = unreadIssIds,
                    lastActivityAt = maxActAt.ifEmpty { latest.createdAt },
                    latestActiveIssueId = maxActIssueId.ifEmpty { rootId },
                    rootStatus = rootStatus,
                )
            }
        }
        .sortedByDescending { it.lastActivityAt }

    if (!relevantOnly) return grouped
    return grouped.filter { g ->
        if (g.items.any { WorkText.isRelevant(it) }) return@filter true
        if (g.rootIssueId.isEmpty() || myUserId.isEmpty()) return@filter false
        val rootHit = WorkCache.topologyRefs[g.rootIssueId]?.let { isRefRelatedToUser(it, myUserId) } == true
        if (rootHit) return@filter true
        WorkCache.descendantsOfRoot(g.rootIssueId).any { isRefRelatedToUser(it, myUserId) }
    }
}

fun workUnreadOf(items: List<InboxItem>, muted: Set<String> = AppState.mutedIssues.value): Int =
    groupInbox(items, relevantOnly = true).count { g ->
        g.items.any { !it.read && WorkText.isRelevant(it) } && g.key !in muted
    }

internal data class WorkOwnerSection(
    val ownerKey: String,
    val displayName: String,
    val avatarName: String,
    val avatarUrl: String?,
    val isMe: Boolean,
    val isUnassigned: Boolean,
    val groups: List<InboxGroup>,
    val latestActivityAt: String,
)

internal fun groupAllByOwner(groups: List<InboxGroup>, myUserId: String): List<WorkOwnerSection> {
    if (groups.isEmpty()) return emptyList()

    fun resolveHuman(type: String, id: String): Pair<String, Boolean>? {
        if (id.isEmpty()) return null
        return when (type) {
            "member" -> id to true
            "agent" -> {
                val oid = AppState.agentOwnerId(id)
                if (oid.isNotEmpty()) oid to true else "agent:$id" to false
            }
            "squad" -> {
                val lid = AppState.squad(id)?.leaderId.orEmpty()
                val oid = if (lid.isNotEmpty()) AppState.agentOwnerId(lid) else ""
                if (oid.isNotEmpty()) oid to true else "squad:$id" to false
            }
            else -> null
        }
    }

    val buckets = LinkedHashMap<String, MutableList<InboxGroup>>()
    for (g in groups) {
        val ref = g.rootIssueId.takeIf { it.isNotEmpty() }?.let { WorkCache.topologyRefs[it] }
        val resolved = resolveHuman(ref?.assigneeType.orEmpty(), ref?.assigneeId.orEmpty())
            ?: ref?.requesterId?.takeIf { it.isNotEmpty() }?.let { it to true }
            ?: resolveHuman(ref?.creatorType.orEmpty(), ref?.creatorId.orEmpty())
            ?: resolveHuman(g.latest.actorType, g.latest.actorId)
        val ownerKey = resolved?.first ?: "unassigned"
        buckets.getOrPut(ownerKey) { mutableListOf() }.add(g)
    }

    return buckets.map { (key, list) ->
        val sortedGroups = list.sortedByDescending { it.lastActivityAt }
        val maxTime = sortedGroups.firstOrNull()?.lastActivityAt.orEmpty()
        val isMe = myUserId.isNotEmpty() && key == myUserId
        val isUnassigned = key == "unassigned"
        val (displayName, avatarName, avatarUrl) = when {
            isMe -> {
                val m = AppState.members[myUserId]
                val prof = AppState.meProfile.value
                Triple("我的", m?.name ?: prof?.name ?: "我", m?.avatarUrl ?: prof?.avatarUrl)
            }
            isUnassigned -> Triple("未指派", "未", null)
            key.startsWith("agent:") -> {
                val aid = key.removePrefix("agent:")
                val n = AppState.agentName(aid) ?: "智能体"
                Triple(n, n, AppState.agentAvatar(aid))
            }
            key.startsWith("squad:") -> {
                val sid = key.removePrefix("squad:")
                val sq = AppState.squad(sid)
                val n = sq?.name ?: "小队"
                Triple(n, n, sq?.avatarUrl)
            }
            else -> {
                val m = AppState.members[key]
                val n = m?.name ?: "同事"
                Triple(n, n, m?.avatarUrl)
            }
        }
        WorkOwnerSection(
            ownerKey = key,
            displayName = displayName,
            avatarName = avatarName,
            avatarUrl = avatarUrl?.ifEmpty { null },
            isMe = isMe,
            isUnassigned = isUnassigned,
            groups = sortedGroups,
            latestActivityAt = maxTime,
        )
    }.sortedWith(
        compareBy<WorkOwnerSection> {
            when {
                it.isMe -> 0
                it.isUnassigned -> 2
                else -> 1
            }
        }.thenByDescending { it.latestActivityAt }
    )
}

// ============================================================
// 收件箱列表
// ============================================================

/** 构造 72% 活跃工作快切浮层的有序工作列表：与「全部」同源按开端总目标归拢，按已完成未读 → 进行中（实时运行态）→ 当前 → 最近活跃排序。 */
internal fun buildActiveWorkDeckGroups(
    inboxItems: List<InboxItem>,
    activeTasks: Map<String, PendingTask>,
    childActiveTasks: Map<String, PendingTask>,
    currentIssueId: String,
): List<InboxGroup> =
    groupInbox(inboxItems, relevantOnly = false)
        .filter { it.rootIssueId.isNotEmpty() }
        .sortedWith(
            compareBy<InboxGroup> { g ->
                val running = g.rootIssueId in activeTasks ||
                    g.rootIssueId in childActiveTasks ||
                    g.memberIssueIds.any { it in activeTasks }
                val isCur = currentIssueId == g.rootIssueId || currentIssueId in g.memberIssueIds
                when {
                    g.unread > 0 && !running -> 0
                    running -> 1
                    isCur -> 2
                    else -> 3
                }
            }.thenByDescending { it.lastActivityAt }
        )
        .take(18)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkInbox(
    api: Api,
    filterMode: WorkFilterMode,
    onFilterModeChange: (WorkFilterMode) -> Unit,
    refreshKey: Int,
    onOpen: (InboxGroup) -> Unit,
    onOpenDirect: (issueId: String, title: String, identifier: String) -> Unit,
    onAuthExpired: () -> Unit,
    topOverlayPadding: Dp = 0.dp,
    listState: LazyListState = rememberLazyListState(),
) {
    val relevantOnly = filterMode == WorkFilterMode.RELEVANT
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }
    remember(scopeKey) { WorkCache.hydrateTopology(prefs, scopeKey); true }
    val scope = rememberCoroutineScope()
    var items by remember(scopeKey) {
        val initial = WorkCache.getInbox(scopeKey)
        mutableStateOf(initial)
    }
    var snoozedItems by remember(scopeKey) { mutableStateOf(WorkCache.snoozedItems) }
    var snoozedExpanded by remember(scopeKey) { mutableStateOf(false) }
    var inProgressIds by remember(scopeKey) { mutableStateOf(WorkCache.inProgressIssueIds) }
    var activeTasks by remember(scopeKey) { mutableStateOf(WorkCache.activeTasks) }
    var childActiveTasks by remember(scopeKey) { mutableStateOf(WorkCache.childActiveTasks) }
    var watchedIssueIds by remember(scopeKey) { mutableStateOf(emptySet<String>()) }
    var probeGen by remember(scopeKey) { mutableIntStateOf(0) }
    var previewGen by remember(scopeKey) { mutableIntStateOf(0) }
    var menuGroup by remember { mutableStateOf<InboxGroup?>(null) }
    var menuUnread by remember { mutableStateOf<UnreadInboxEntry?>(null) }
    var snoozeTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) } // (itemId, issueId, title)
    var shareGroup by remember { mutableStateOf<InboxGroup?>(null) }
    val myUserId = remember { prefs.getString("user_id", "").orEmpty() }
    val effectiveMyUserId = myUserId.ifEmpty { AppState.myUserId }
    var expandedOwners by remember(scopeKey) {
        mutableStateOf(if (effectiveMyUserId.isNotEmpty()) setOf(effectiveMyUserId) else emptySet())
    }
    var initializedMyExpand by remember(scopeKey) { mutableStateOf(effectiveMyUserId.isNotEmpty()) }
    LaunchedEffect(effectiveMyUserId) {
        if (effectiveMyUserId.isNotEmpty()) {
            AppState.myUserId = effectiveMyUserId
            if (!initializedMyExpand) {
                initializedMyExpand = true
                expandedOwners = expandedOwners + effectiveMyUserId
            }
        }
    }
    var myShareIds by remember { mutableStateOf(WorkCache.myShares.map { it.issueId }.toSet()) }
    fun hiddenShares(): Set<String> = prefs.getStringSet("hidden_my_shares", emptySet()).orEmpty()
    fun hiddenWsIssues(): Set<String> = prefs.getStringSet("hidden_ws_issues", emptySet()).orEmpty()
    // 归档：真实通知走服务端；合成条目只在本机隐藏（已归档过的任务不再由全区活跃流回填）
    fun archiveIds(ids: Set<String>, issueIdsInGroup: Set<String> = emptySet()) {
        val synthShareIds = ids.filter { it.startsWith(SHARE_ITEM_PREFIX) }.map { it.removePrefix(SHARE_ITEM_PREFIX) }
        if (synthShareIds.isNotEmpty()) {
            prefs.edit().putStringSet("hidden_my_shares", hiddenShares() + synthShareIds).apply()
        }
        val synthWsIds = ids.filter { it.startsWith(WORKSPACE_ITEM_PREFIX) }.map { it.removePrefix(WORKSPACE_ITEM_PREFIX) } +
            issueIdsInGroup.filter { it.isNotEmpty() }
        if (synthWsIds.isNotEmpty()) {
            prefs.edit().putStringSet("hidden_ws_issues", hiddenWsIssues() + synthWsIds).apply()
        }
        val real = ids.filterNot { it.startsWith(SHARE_ITEM_PREFIX) || it.startsWith(WORKSPACE_ITEM_PREFIX) }
        if (real.isNotEmpty()) scope.launch { io { real.forEach { api.archiveInbox(it) } } }
    }
    val mutedIssues = AppState.mutedIssues.value
    LaunchedEffect(Unit) { AppState.hydrateMuted(prefs) }
    var loading by remember(scopeKey) { mutableStateOf(items.isEmpty()) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val inboxRefreshSignal = remember(scopeKey) {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    suspend fun load() {
        val res = coroutineScope {
            val prep = async(Dispatchers.IO) {
                if (AppState.members.isEmpty()) {
                    val cachedMembers = LocalStore.loadMembers(scopeKey)
                    if (cachedMembers.isNotEmpty()) AppState.updateMembers(cachedMembers)
                }
                if (AppState.allAgents().isEmpty()) {
                    val cachedAgents = LocalStore.loadAgents(scopeKey)
                    if (cachedAgents.isNotEmpty()) AppState.updateAgents(cachedAgents)
                }
                runCatching { api.agents(force = false) }.onSuccess { a ->
                    if (a.isNotEmpty()) LocalStore.saveAgents(scopeKey, a)
                }
                runCatching { api.archivedAgents(force = false) }
                runCatching { api.squads(force = false) }
                runCatching { api.members() }.onSuccess { m ->
                    if (m.isNotEmpty()) LocalStore.saveMembers(scopeKey, m)
                }
            }
            val inboxDef = async(Dispatchers.IO) { runCatching { api.inbox() } }
            val snoozedDef = async(Dispatchers.IO) { runCatching { api.snoozedInbox() }.getOrNull() }
            val sharesDef = async(Dispatchers.IO) { runCatching { api.myChatShares() }.getOrNull() }
            val inProgDef = async(Dispatchers.IO) { runCatching { api.inProgressIssues() }.getOrDefault(emptyList()) }
            val inRevDef = async(Dispatchers.IO) { runCatching { api.issuesByStatus("in_review") }.getOrDefault(emptyList()) }
            val todoDef = async(Dispatchers.IO) { runCatching { api.issuesByStatus("todo") }.getOrDefault(emptyList()) }
            val blockedDef = async(Dispatchers.IO) { runCatching { api.issuesByStatus("blocked") }.getOrDefault(emptyList()) }
            val recentTopoDef = async(Dispatchers.IO) { runCatching { api.recentIssueRefs(100) }.getOrDefault(emptyList()) }
            prep.await()
            snoozedDef.await()?.let { sList ->
                WorkCache.snoozedItems = sList
                snoozedItems = sList
            }
            val shares = sharesDef.await()?.also { WorkCache.myShares = it } ?: WorkCache.myShares
            myShareIds = shares.map { it.issueId }.toSet()
            val activeWorkspaceRefs = (inProgDef.await() + inRevDef.await() + todoDef.await() + blockedDef.await())
                .associateBy { it.id }.values.toList()
            val recentTopoList = recentTopoDef.await()
            inboxDef.await().map { rawInbox ->
                val withShares = mergeMyShares(rawInbox, shares, myUserId, hiddenShares())
                val mergedAll = mergeWorkspaceActive(withShares, activeWorkspaceRefs, hiddenWsIssues())
                Triple(mergedAll, activeWorkspaceRefs, recentTopoList)
            }
        }
        res.onSuccess { (rawList, activeWsRefs, recentTopoList) ->
            val inProgRefsList = activeWsRefs.filter { it.status == "in_progress" }
            WorkCache.mergeTopology(prefs, scopeKey, recentTopoList + activeWsRefs)
            // 补齐收件箱条目向上的缺失父/祖父节点拓扑，确保任意孙子单都能 100% 溯源到唯一开端总目标
            val inboxDistinctIds = rawList.mapNotNull { it.issueId.takeIf { id -> id.isNotEmpty() } }.distinct()
            val fetchedMissing = mutableListOf<InProgressRef>()
            coroutineScope {
                var frontier = inboxDistinctIds.filter { !WorkCache.topologyRefs.containsKey(it) }.take(12)
                var hop = 0
                while (frontier.isNotEmpty() && hop++ < 4) {
                    val briefs = frontier.map { mid ->
                        async(Dispatchers.IO) { runCatching { api.issue(mid) }.getOrNull() }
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
            }
            if (fetchedMissing.isNotEmpty()) {
                WorkCache.mergeTopology(prefs, scopeKey, fetchedMissing)
            }

            val list = WorkCache.applyRecentReads(rawList)
            val inProg = (inProgRefsList + recentTopoList.filter { it.status == "in_progress" }).map { it.id }.toSet()
            val allKnownTopo = WorkCache.topologyRefs.values.toList()
            val childrenByRoot = allKnownTopo
                .filter { it.parentId.isNotEmpty() && it.status != "cancelled" }
                .groupBy({ WorkCache.resolveRootIssueId(it.id) }, { it.id })
            if (list != items) items = list
            WorkCache.setInbox(scopeKey, list)
            inProgressIds = inProg
            WorkCache.inProgressIssueIds = inProg
            AppState.workUnread.intValue = workUnreadOf(list)
            error = ""
            // 仅探测当前收件箱真实总目标及其活跃子任务的实时运行态
            val allGroups = groupInbox(list, relevantOnly = false)
            val inboxRootIds = allGroups.mapNotNull { it.rootIssueId.takeIf { id -> id.isNotEmpty() } }
            val visibleRootIds = inboxRootIds.take(18)
            val childProbePairs = visibleRootIds.flatMap { rid ->
                val famKids = (childrenByRoot[rid].orEmpty() + (allGroups.firstOrNull { it.rootIssueId == rid }?.memberIssueIds.orEmpty() - rid)).distinct()
                famKids.filter { it in inProg }.map { cid -> rid to cid }
            }
            val probeIds = buildList {
                addAll(visibleRootIds)
                allGroups.forEach { g ->
                    g.memberIssueIds.forEach { mid -> if (mid in inProg) add(mid) }
                }
                childProbePairs.forEach { add(it.second) }
            }.distinct().take(28)
            watchedIssueIds = (allGroups.flatMap { it.memberIssueIds } + childProbePairs.map { it.second }).toSet()
            val gen = ++probeGen
            if (probeIds.isNotEmpty()) {
                scope.launch {
                    val foundLists = coroutineScope {
                        probeIds.map { id ->
                            async(Dispatchers.IO) { id to api.activeIssueTasks(id) }
                        }.awaitAll().toMap()
                    }
                    if (gen != probeGen) return@launch
                    // 以本轮真实探测结果重建缓存，彻底清理已结束或离开列表的过期运行态
                    val nextLists = mutableMapOf<String, List<PendingTask>>()
                    val nextPrimary = mutableMapOf<String, PendingTask>()
                    probeIds.forEach { id ->
                        val tl = foundLists[id].orEmpty()
                        if (tl.isNotEmpty()) {
                            nextLists[id] = tl
                            nextPrimary[id] = tl.first()
                        }
                    }
                    WorkCache.activeTasksByIssue = nextLists
                    WorkCache.activeTasks = nextPrimary
                    activeTasks = nextPrimary

                    val childActive = mutableMapOf<String, PendingTask>()
                    for ((pid, cid) in childProbePairs) {
                        val t = nextPrimary[cid] ?: continue
                        if (pid !in childActive || t.status == "running") childActive[pid] = t
                    }
                    WorkCache.childActiveTasks = childActive
                    childActiveTasks = childActive
                }
            } else {
                WorkCache.activeTasksByIssue = emptyMap()
                WorkCache.activeTasks = emptyMap()
                WorkCache.childActiveTasks = emptyMap()
                activeTasks = emptyMap()
                childActiveTasks = emptyMap()
            }
            // 后台静默预取顶部未读/最新总任务，点进去 0ms 秒开
            val relevantGroups = groupInbox(list, relevantOnly = true, effectiveMyUserId)
            val topIds = relevantGroups.take(4)
                .ifEmpty { allGroups.take(3) }
                .mapNotNull { it.rootIssueId.takeIf { id -> id.isNotEmpty() } }
            scope.launch { WorkCache.prefetchIssues(api, scopeKey, topIds) }

            // 后台为通知箱滞后于真实最新活跃时间的条目拉取最新 1 条评论摘要与时间戳（优先覆盖「与我相关」及「全部」顶部）
            val pGen = ++previewGen
            val needPreviewGroups = (relevantGroups.take(18) + allGroups.take(12))
                .distinctBy { it.key }
                .filter { g ->
                    g.rootIssueId.isNotEmpty() &&
                        (g.lastActivityAt > g.latest.createdAt || g.latest.type == "workspace_active" || g.latest.body.isBlank()) &&
                        WorkCache.latestCommentPreview[g.rootIssueId]?.first != g.lastActivityAt
                }
            if (needPreviewGroups.isNotEmpty()) {
                scope.launch {
                    coroutineScope {
                        needPreviewGroups.map { g ->
                            async(Dispatchers.IO) {
                                if (pGen != previewGen) return@async
                                val targetId = g.latestActiveIssueId.ifEmpty { g.rootIssueId }
                                val c = api.latestIssueComment(targetId)
                                    ?: if (targetId != g.rootIssueId) api.latestIssueComment(g.rootIssueId) else null
                                if (c != null && pGen == previewGen) {
                                    WorkCache.putLatestCommentPreview(g.rootIssueId, g.lastActivityAt, c)
                                }
                            }
                        }.awaitAll()
                    }
                }
            }
        }.onFailure { e ->
            if (e is AuthExpired) onAuthExpired()
            else if (e !is WorkspaceAccessRevoked) error = e.message ?: "加载失败"
        }
        loading = false
    }

    val latestFilterMode by rememberUpdatedState(filterMode)
    // 收到 WebSocket 实时事件时按需唤醒刷新（忽略高频流式事件与无关任务事件，且不取消在途请求）
    LaunchedEffect(scopeKey) {
        RealtimeClient.events.collect { ev ->
            if (ev.type == "task:message" || ev.type == "task:progress" || ev.type == "task:usage") return@collect
            val isAllMode = latestFilterMode == WorkFilterMode.ALL
            val shouldRefresh = when {
                ev.type.startsWith("inbox:") -> true
                ev.type == "issue:created" -> isAllMode
                ev.type.startsWith("comment:") || ev.type.startsWith("issue:") ||
                    ev.type.startsWith("task:") || ev.type.startsWith("reaction:") ||
                    ev.type.startsWith("issue_reaction:") -> {
                    isAllMode || ev.issueId.isEmpty() || ev.issueId in watchedIssueIds
                }
                else -> false
            }
            if (shouldRefresh) inboxRefreshSignal.tryEmit(Unit)
        }
    }

    LaunchedEffect(refreshKey, filterMode, AppState.resumeTick.intValue) {
        while (true) {
            load()
            val delayMs = when {
                activeTasks.isNotEmpty() || childActiveTasks.isNotEmpty() -> if (RealtimeClient.connected.value) 15_000L else 8_000L
                RealtimeClient.connected.value -> 30_000L
                else -> 12_000L
            }
            if (awaitSignalOrForegroundPause(inboxRefreshSignal, delayMs)) {
                delay(450L)
            }
        }
    }

    val topoVer = WorkCache.topologyVersion.intValue
    val agentsVer = AppState.agentsVersion.intValue
    val membersVer = AppState.membersVersion.intValue
    val unreadEntries = remember(items, mutedIssues, topoVer, agentsVer) {
        buildUnreadEntries(items, mutedIssues)
    }
    val actionUnreadEntries = remember(unreadEntries) { unreadEntries.filter { it.actionRequired } }
    val fyiUnreadEntries = remember(unreadEntries) { unreadEntries.filterNot { it.actionRequired } }
    val groups = remember(items, filterMode, topoVer, agentsVer, effectiveMyUserId) {
        if (filterMode == WorkFilterMode.UNREAD) emptyList()
        else groupInbox(items, relevantOnly = filterMode == WorkFilterMode.RELEVANT, effectiveMyUserId)
    }
    val ownerSections = remember(groups, filterMode, membersVer, agentsVer, effectiveMyUserId) {
        if (filterMode == WorkFilterMode.ALL) groupAllByOwner(groups, effectiveMyUserId) else emptyList()
    }

    // 为未读条目中正文为空者后台补拉最新评论摘要
    LaunchedEffect(unreadEntries, filterMode) {
        if (filterMode != WorkFilterMode.UNREAD) return@LaunchedEffect
        val missing = unreadEntries.take(12).filter { e ->
            e.issueId.isNotEmpty() &&
                e.latest.body.isBlank() &&
                WorkCache.latestCommentPreview[e.issueId] == null
        }
        if (missing.isEmpty()) return@LaunchedEffect
        coroutineScope {
            missing.map { e ->
                async(Dispatchers.IO) {
                    val c = api.latestIssueComment(e.issueId)
                    if (c != null) {
                        WorkCache.putLatestCommentPreview(e.issueId, e.latest.createdAt, c)
                    }
                }
            }.awaitAll()
        }
    }

    fun fetchPreviewsForSection(sec: WorkOwnerSection) {
        val candidates = sec.groups.take(10).filter { g ->
            g.rootIssueId.isNotEmpty() &&
                (g.lastActivityAt > g.latest.createdAt || g.latest.type == "workspace_active" || g.latest.body.isBlank()) &&
                WorkCache.latestCommentPreview[g.rootIssueId]?.first != g.lastActivityAt
        }
        if (candidates.isEmpty()) return
        scope.launch {
            coroutineScope {
                candidates.map { g ->
                    async(Dispatchers.IO) {
                        val targetId = g.latestActiveIssueId.ifEmpty { g.rootIssueId }
                        val c = api.latestIssueComment(targetId)
                            ?: if (targetId != g.rootIssueId) api.latestIssueComment(g.rootIssueId) else null
                        if (c != null) {
                            WorkCache.putLatestCommentPreview(g.rootIssueId, g.lastActivityAt, c)
                        }
                    }
                }.awaitAll()
            }
        }
    }

    fun markGroupFamilyRead(g: InboxGroup) {
        val famIssueIds = g.memberIssueIds.ifEmpty { setOfNotNull(g.rootIssueId.takeIf { it.isNotEmpty() }) }
        if (famIssueIds.isNotEmpty()) {
            val allFamItemIds = items.filter { it.issueId in famIssueIds }.map { it.id }.toSet() + g.items.map { it.id }
            val unreadByIssue = items
                .filter { !it.read && it.issueId in famIssueIds }
                .groupBy({ it.issueId }, { it.id })
            items = WorkCache.markFamilyReadLocally(scopeKey, famIssueIds, allFamItemIds, items)
            if (unreadByIssue.isNotEmpty()) {
                scope.launch {
                    io {
                        unreadByIssue.forEach { (iid, uIds) ->
                            api.markIssueInboxRead(iid, uIds)
                        }
                    }
                }
            }
        } else {
            val allGroupIds = g.items.map { it.id }.toSet()
            val unreadIds = g.items.filter { !it.read }.map { it.id }
            items = WorkCache.markReadLocally(scopeKey, "", allGroupIds, items)
            if (unreadIds.isNotEmpty()) {
                scope.launch { io { api.markIssueInboxRead("", unreadIds) } }
            }
        }
    }

    fun markUnreadEntryRead(entry: UnreadInboxEntry) {
        val ids = entry.items.map { it.id }
        items = WorkCache.markReadLocally(scopeKey, entry.issueId, ids, items)
        scope.launch {
            io { api.markIssueInboxRead(entry.issueId, ids) }
        }
    }

    fun markEntriesReadBatch(entries: List<UnreadInboxEntry>, toastMsg: String) {
        if (entries.isEmpty()) return
        val issueIds = entries.mapNotNull { it.issueId.takeIf { id -> id.isNotEmpty() } }.toSet()
        val itemIds = entries.flatMap { e -> e.items.map { it.id } }
        items = WorkCache.markFamilyReadLocally(scopeKey, issueIds, itemIds, items)
        AppState.showToast(toastMsg)
        scope.launch {
            io {
                entries.forEach { e ->
                    api.markIssueInboxRead(e.issueId, e.items.map { it.id })
                }
            }
        }
    }

    fun performSnooze(itemId: String, issueId: String, label: String, untilIso: String) {
        val nextItems = items.filterNot { it.id == itemId || (issueId.isNotEmpty() && it.issueId == issueId && !it.isSynthWorkspace() && !it.isSynthShare()) }
        items = nextItems
        WorkCache.setInbox(scopeKey, nextItems)
        AppState.workUnread.intValue = workUnreadOf(nextItems)
        AppState.showToast("已延后至 $label")
        scope.launch {
            io {
                api.snoozeInbox(itemId, untilIso)
                api.snoozedInbox()
            }.onSuccess { updatedSnoozed ->
                WorkCache.snoozedItems = updatedSnoozed
                snoozedItems = updatedSnoozed
            }.onFailure {
                AppState.showToast("延后失败，请重试", MicroToastIcon.INFO, danger = true)
                inboxRefreshSignal.tryEmit(Unit)
            }
        }
    }

    fun performUnsnooze(s: SnoozedInboxItem) {
        val nextSnoozed = snoozedItems.filterNot { it.itemId == s.itemId || (s.issueId.isNotEmpty() && it.issueId == s.issueId) }
        snoozedItems = nextSnoozed
        WorkCache.snoozedItems = nextSnoozed
        AppState.showToast("已恢复到未读")
        scope.launch {
            io { api.unsnoozeInbox(s.itemId, markRead = false) }.onSuccess {
                inboxRefreshSignal.tryEmit(Unit)
            }.onFailure {
                AppState.showToast("恢复失败，请重试", MicroToastIcon.INFO, danger = true)
                inboxRefreshSignal.tryEmit(Unit)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.White)) {
        val filterDensity = LocalDensity.current
        val filterView = LocalView.current
        var filterBarPx by remember { mutableIntStateOf(with(filterDensity) { 44.dp.roundToPx() }) }
        val filterBarDp = with(filterDensity) { filterBarPx.toDp() }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } },
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
        ) {
            val isEmptyForCurrentMode = if (filterMode == WorkFilterMode.UNREAD) {
                unreadEntries.isEmpty() && snoozedItems.isEmpty()
            } else {
                groups.isEmpty()
            }
            val showInboxSkeleton = rememberSmoothLoadingVisible(loading && isEmptyForCurrentMode)
            when {
                loading && isEmptyForCurrentMode -> {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showInboxSkeleton,
                        enter = fadeIn(tween(120)),
                        exit = fadeOut(tween(150)),
                        modifier = Modifier.fillMaxSize().padding(top = topOverlayPadding + filterBarDp)
                    ) {
                        ChatSyncSkeleton()
                    }
                }
                filterMode == WorkFilterMode.UNREAD -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = topOverlayPadding + filterBarDp + 2.dp, bottom = 28.dp)
                ) {
                    if (unreadEntries.isEmpty()) {
                        item(key = "unread_zero") {
                            UnreadZeroEmptyState(hasSnoozed = snoozedItems.isNotEmpty())
                        }
                    } else {
                        if (actionUnreadEntries.isNotEmpty()) {
                            item(key = "sec_unread_action") {
                                UnreadSectionHeader("需我处理", actionUnreadEntries.size)
                            }
                            itemsIndexed(actionUnreadEntries, key = { _, e -> "ua_${e.key}" }) { _, entry ->
                                SwipeUnreadTriageRow(
                                    canSnooze = entry.issueId.isNotEmpty(),
                                    onMarkRead = {
                                        markUnreadEntryRead(entry)
                                        AppState.showToast("已标为已读")
                                    },
                                    onSnooze = {
                                        snoozeTarget = Triple(entry.latest.id, entry.issueId, entry.title)
                                    }
                                ) {
                                    UnreadInboxRow(
                                        entry = entry,
                                        onLongPress = { menuUnread = entry },
                                        onClick = {
                                            markUnreadEntryRead(entry)
                                            if (entry.issueId.isNotEmpty()) {
                                                onOpenDirect(entry.issueId, entry.title, entry.identifier)
                                            } else {
                                                AppState.showToast("该动态请在电脑端查看", MicroToastIcon.INFO)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        if (fyiUnreadEntries.isNotEmpty()) {
                            item(key = "sec_unread_fyi") {
                                UnreadSectionHeader(
                                    title = "动态与完成",
                                    count = fyiUnreadEntries.size,
                                    trailingLabel = "清掉动态",
                                    onTrailingClick = {
                                        filterView.tickHaptic()
                                        markEntriesReadBatch(fyiUnreadEntries, "已清掉 ${fyiUnreadEntries.size} 条动态")
                                    }
                                )
                            }
                            itemsIndexed(fyiUnreadEntries, key = { _, e -> "uf_${e.key}" }) { _, entry ->
                                SwipeUnreadTriageRow(
                                    canSnooze = entry.issueId.isNotEmpty(),
                                    onMarkRead = {
                                        markUnreadEntryRead(entry)
                                        AppState.showToast("已标为已读")
                                    },
                                    onSnooze = {
                                        snoozeTarget = Triple(entry.latest.id, entry.issueId, entry.title)
                                    }
                                ) {
                                    UnreadInboxRow(
                                        entry = entry,
                                        onLongPress = { menuUnread = entry },
                                        onClick = {
                                            markUnreadEntryRead(entry)
                                            if (entry.issueId.isNotEmpty()) {
                                                onOpenDirect(entry.issueId, entry.title, entry.identifier)
                                            } else {
                                                AppState.showToast("该动态请在电脑端查看", MicroToastIcon.INFO)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (snoozedItems.isNotEmpty()) {
                        item(key = "sec_snoozed_hdr") {
                            SnoozedSectionHeader(
                                count = snoozedItems.size,
                                expanded = snoozedExpanded,
                                onClick = {
                                    filterView.tickHaptic()
                                    snoozedExpanded = !snoozedExpanded
                                }
                            )
                        }
                        if (snoozedExpanded) {
                            itemsIndexed(snoozedItems, key = { _, s -> "sn_${s.itemId}_${s.issueId}" }) { _, s ->
                                SnoozedInboxRow(
                                    item = s,
                                    onOpen = {
                                        if (s.issueId.isNotEmpty()) {
                                            onOpenDirect(s.issueId, s.issueTitle, s.issueIdentifier)
                                        }
                                    },
                                    onUnsnooze = {
                                        filterView.tickHaptic()
                                        performUnsnooze(s)
                                    }
                                )
                            }
                        }
                    }
                }
                groups.isEmpty() -> BoxWithConstraints(Modifier.fillMaxSize().padding(top = topOverlayPadding + filterBarDp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = maxHeight)
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(bottom = 104.dp, start = 28.dp, end = 28.dp)
                        ) {
                            Text(
                                "暂无动态",
                                fontSize = 15.sp,
                                color = Brand.InkSoft,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (relevantOnly) "有人 @你、派任务给你或智能体回复时会出现在这里" else "收件箱是空的",
                                fontSize = 12.sp,
                                color = Brand.Subtle,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = topOverlayPadding + filterBarDp + 2.dp, bottom = 24.dp)
                ) {
                    fun openGroupCard(g: InboxGroup) {
                        val rootId = g.rootIssueId
                        if (g.isMultiBranch && rootId.isNotEmpty()) {
                            MissionDirectFlowBridge.arm(
                                DirectFlowLaunchSpec(
                                    rootIssueId = rootId,
                                    focusIssueId = if (g.unread > 0) g.latest.issueId else null,
                                    unreadIssueIds = g.unreadIssueIds,
                                )
                            )
                        }
                        markGroupFamilyRead(g)
                        onOpen(g)
                    }

                    fun archiveGroupCard(g: InboxGroup) {
                        val famIds = g.memberIssueIds
                        val ids = if (famIds.isNotEmpty()) {
                            items.filter { it.issueId in famIds }.map { it.id }.toSet() + g.items.map { it.id }
                        } else {
                            g.items.map { it.id }.toSet()
                        }
                        items = items.filterNot { it.id in ids }
                        WorkCache.setInbox(scopeKey, items)
                        AppState.workUnread.intValue = workUnreadOf(items)
                        archiveIds(ids, famIds)
                    }

                    if (relevantOnly) {
                        itemsIndexed(groups, key = { _, g -> g.key }) { idx, g ->
                            val rootId = g.rootIssueId
                            val muteKey = rootId.ifEmpty { g.key }
                            SwipeArchiveRow(onArchive = { archiveGroupCard(g) }) {
                                val subActive = g.memberIssueIds.firstNotNullOfOrNull { mid ->
                                    if (mid != rootId) activeTasks[mid] else null
                                } ?: rootId.takeIf { it.isNotEmpty() }?.let { childActiveTasks[it] }
                                InboxCard(
                                    g = g,
                                    inProgress = rootId.isNotEmpty() && (
                                        rootId in inProgressIds ||
                                            g.memberIssueIds.any { it in inProgressIds } ||
                                            g.activeSubCount > 0 ||
                                            g.latest.issueStatus == "in_progress"
                                        ),
                                    activeTask = rootId.takeIf { it.isNotEmpty() }?.let { activeTasks[it] },
                                    childActiveTask = subActive,
                                    phaseOffset = (idx * 0.27f) % 1f,
                                    muted = muteKey in mutedIssues,
                                    mine = rootId.isNotEmpty() && (rootId in myShareIds || g.memberIssueIds.any { it in myShareIds }),
                                    onLongPress = { menuGroup = g },
                                    onClick = { openGroupCard(g) }
                                )
                            }
                        }
                    } else {
                        ownerSections.forEach { sec ->
                            val isExpanded = sec.ownerKey in expandedOwners
                            val secUnread = sec.groups.count { g ->
                                g.items.any { !it.read && WorkText.isRelevant(it) } && g.key !in mutedIssues
                            }
                            val secWorking = sec.groups.any { g ->
                                val rid = g.rootIssueId
                                rid.isNotEmpty() && (
                                    rid in activeTasks ||
                                        rid in childActiveTasks ||
                                        g.memberIssueIds.any { it in activeTasks }
                                    )
                            }
                            val secInProgress = secWorking || sec.groups.any { g ->
                                val rid = g.rootIssueId
                                rid.isNotEmpty() && (
                                    rid in inProgressIds ||
                                        g.memberIssueIds.any { it in inProgressIds } ||
                                        g.activeSubCount > 0 ||
                                        g.latest.issueStatus == "in_progress"
                                    )
                            }
                            item(key = "owner_hdr_${sec.ownerKey}") {
                                WorkOwnerSectionHeader(
                                    section = sec,
                                    expanded = isExpanded,
                                    unreadCount = secUnread,
                                    hasWorking = secWorking,
                                    hasInProgress = secInProgress,
                                    onClick = {
                                        filterView.tickHaptic()
                                        expandedOwners = if (isExpanded) {
                                            expandedOwners - sec.ownerKey
                                        } else {
                                            fetchPreviewsForSection(sec)
                                            expandedOwners + sec.ownerKey
                                        }
                                    }
                                )
                            }
                            if (isExpanded) {
                                itemsIndexed(sec.groups, key = { _, g -> "${sec.ownerKey}_${g.key}" }) { idx, g ->
                                    val rootId = g.rootIssueId
                                    val muteKey = rootId.ifEmpty { g.key }
                                    SwipeArchiveRow(onArchive = { archiveGroupCard(g) }) {
                                        val subActive = g.memberIssueIds.firstNotNullOfOrNull { mid ->
                                            if (mid != rootId) activeTasks[mid] else null
                                        } ?: rootId.takeIf { it.isNotEmpty() }?.let { childActiveTasks[it] }
                                        InboxCard(
                                            g = g,
                                            inProgress = rootId.isNotEmpty() && (
                                                rootId in inProgressIds ||
                                                    g.memberIssueIds.any { it in inProgressIds } ||
                                                    g.activeSubCount > 0 ||
                                                    g.latest.issueStatus == "in_progress"
                                                ),
                                            activeTask = rootId.takeIf { it.isNotEmpty() }?.let { activeTasks[it] },
                                            childActiveTask = subActive,
                                            phaseOffset = (idx * 0.27f) % 1f,
                                            muted = muteKey in mutedIssues,
                                            mine = rootId.isNotEmpty() && (rootId in myShareIds || g.memberIssueIds.any { it in myShareIds }),
                                            onLongPress = { menuGroup = g },
                                            onClick = { openGroupCard(g) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 顶栏下方统一柔幕过滤条（紧贴主顶栏下方无割裂，下方列表顺滑柔隐进入）
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topOverlayPadding)
                .onSizeChanged { filterBarPx = it.height }
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.White,
                        0.78f to Color.White.copy(alpha = 0.96f),
                        1.00f to Color.Transparent
                    )
                )
                .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WorkFilterTriPill(
                selected = filterMode,
                unreadCount = unreadEntries.size,
                onSelect = onFilterModeChange,
            )
            Spacer(Modifier.weight(1f))
            val hasExpandedColleague = filterMode == WorkFilterMode.ALL && ownerSections.any { !it.isMe && it.ownerKey in expandedOwners }
            when {
                error.isNotEmpty() -> Text(
                    if (items.isNotEmpty()) "离线" else "网络异常",
                    fontSize = 11.sp,
                    color = if (items.isNotEmpty()) Brand.Muted else Brand.Danger
                )
                filterMode == WorkFilterMode.UNREAD && fyiUnreadEntries.isNotEmpty() -> Text(
                    "清掉动态",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            filterView.tickHaptic()
                            markEntriesReadBatch(fyiUnreadEntries, "已清掉 ${fyiUnreadEntries.size} 条动态")
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                hasExpandedColleague -> Text(
                    "收起",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            filterView.tickHaptic()
                            expandedOwners = if (effectiveMyUserId.isNotEmpty()) setOf(effectiveMyUserId) else emptySet()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }

    menuGroup?.let { g ->
        val muteKey = g.rootIssueId.ifEmpty { g.key }
        val isMuted = muteKey in mutedIssues
        val latestReal = g.items.firstOrNull { !it.isSynthShare() && !it.isSynthWorkspace() }
        InboxGroupActionSheet(
            title = g.rootTitle.ifEmpty { g.latest.title.ifEmpty { "（无标题）" } },
            muted = isMuted,
            hasUnread = g.unread > 0,
            canMarkUnread = g.unread == 0 && latestReal != null,
            canSnooze = latestReal != null && latestReal.issueId.isNotEmpty(),
            canShare = g.rootIssueId.isNotEmpty(),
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
                markGroupFamilyRead(g)
                menuGroup = null
            },
            onMarkUnread = {
                latestReal?.let { real ->
                    items = WorkCache.markUnreadLocally(scopeKey, real.id, real.issueId, items)
                    AppState.showToast("已标为未读")
                    scope.launch {
                        io { api.markInboxUnread(real.id) }.onFailure {
                            AppState.showToast("标记未读失败", MicroToastIcon.INFO, danger = true)
                            inboxRefreshSignal.tryEmit(Unit)
                        }
                    }
                }
                menuGroup = null
            },
            onSnooze = {
                latestReal?.let { real ->
                    snoozeTarget = Triple(real.id, real.issueId, g.rootTitle.ifEmpty { real.title })
                }
                menuGroup = null
            },
            onArchive = {
                val famIds = g.memberIssueIds
                val ids = if (famIds.isNotEmpty()) {
                    items.filter { it.issueId in famIds }.map { it.id }.toSet() + g.items.map { it.id }
                } else {
                    g.items.map { it.id }.toSet()
                }
                items = items.filterNot { it.id in ids }
                WorkCache.setInbox(scopeKey, items)
                AppState.workUnread.intValue = workUnreadOf(items)
                archiveIds(ids, famIds)
                menuGroup = null
            },
            onDismiss = { menuGroup = null }
        )
    }

    menuUnread?.let { entry ->
        val muteKey = entry.rootIssueId.ifEmpty { entry.key }
        val isMuted = muteKey in mutedIssues
        UnreadItemActionSheet(
            title = entry.title,
            muted = isMuted,
            canSnooze = entry.issueId.isNotEmpty(),
            onMarkRead = {
                markUnreadEntryRead(entry)
                AppState.showToast("已标为已读")
                menuUnread = null
            },
            onSnooze = {
                snoozeTarget = Triple(entry.latest.id, entry.issueId, entry.title)
                menuUnread = null
            },
            onToggleMute = {
                val nowMuted = AppState.toggleIssueMuted(prefs, muteKey)
                AppState.showToast(
                    if (nowMuted) "已开启免打扰" else "已取消免打扰",
                    if (nowMuted) MicroToastIcon.MUTE else MicroToastIcon.UNMUTE
                )
                menuUnread = null
            },
            onArchive = {
                val ids = entry.items.map { it.id }.toSet()
                items = items.filterNot { it.id in ids }
                WorkCache.setInbox(scopeKey, items)
                AppState.workUnread.intValue = workUnreadOf(items)
                archiveIds(ids, setOfNotNull(entry.issueId.takeIf { it.isNotEmpty() }))
                AppState.showToast("已归档")
                menuUnread = null
            },
            onDismiss = { menuUnread = null }
        )
    }

    snoozeTarget?.let { (itemId, issueId, title) ->
        SnoozePickerSheet(
            title = title,
            onSelect = { label, untilIso ->
                snoozeTarget = null
                performSnooze(itemId, issueId, label, untilIso)
            },
            onDismiss = { snoozeTarget = null }
        )
    }

    shareGroup?.let { g ->
        val shareIssueId = g.rootIssueId.ifEmpty { g.latest.issueId }
        val linkRef = g.rootIdentifier.ifEmpty { g.latest.issueIdentifier.ifEmpty { shareIssueId } }
        InAppShareSheet(
            api = api,
            prefs = prefs,
            issueId = shareIssueId,
            issueTitle = g.rootTitle.ifEmpty { g.latest.title },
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

/** 工作列表长按底部操作卡：分享 / 消息免打扰 / 标为已读或未读 / 稍后提醒 / 归档。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxGroupActionSheet(
    title: String,
    muted: Boolean,
    hasUnread: Boolean,
    canMarkUnread: Boolean = false,
    canSnooze: Boolean = false,
    canShare: Boolean,
    onShare: () -> Unit,
    onToggleMute: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit = {},
    onSnooze: () -> Unit = {},
    onArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        ActionSheetBody(title = title, heading = "工作操作", onClose = onDismiss) {
            if (canShare) {
                ActionRow("分享", onClick = onShare) { AppIcons.ShareOut(it, ROW_ICON) }
            }
            ActionRow(if (muted) "取消免打扰" else "消息免打扰", onClick = onToggleMute) {
                if (muted) AppIcons.Bell(it, ROW_ICON) else AppIcons.BellOff(it, ROW_ICON)
            }
            if (hasUnread) {
                ActionRow("标为已读", onClick = onMarkRead) { AppIcons.CheckCircle(it, ROW_ICON) }
            } else if (canMarkUnread) {
                ActionRow("标为未读", onClick = onMarkUnread) { AppIcons.Bell(it, ROW_ICON) }
            }
            if (canSnooze) {
                ActionRow("稍后提醒", onClick = onSnooze) { AppIcons.Clock(it, ROW_ICON) }
            }
            ActionRow("归档", danger = true, onClick = onArchive) { AppIcons.ArchiveBox(it, ROW_ICON) }
        }
    }
}

/** 二级工作缓存（进程内存 + SQLite 磁盘持久化 + 热任务静默预取）。 */
object WorkCache {
    @Volatile var items: List<InboxItem> = emptyList()
    val rawUnreadCount = mutableIntStateOf(0)
    private fun countRawUnread(list: List<InboxItem>): Int =
        list.count { !it.read && !it.archived && !it.isSynthShare() && !it.isSynthWorkspace() }
    @Volatile var snoozedItems: List<SnoozedInboxItem> = emptyList()
    /** 我从聊天发起的分享（工作 id 集合用于「我发起」标签；列表用于拉取失败时沿用）。 */
    @Volatile var myShares: List<ChatShare> = emptyList()
    @Volatile var inProgressIssueIds: Set<String> = emptySet()
    @Volatile var activeTasks: Map<String, PendingTask> = emptyMap()
    @Volatile var activeTasksByIssue: Map<String, List<PendingTask>> = emptyMap()
    @Volatile var childActiveTasks: Map<String, PendingTask> = emptyMap()
    @Volatile var liveStepByTaskId: Map<String, String> = emptyMap()
    val topologyRefs = java.util.concurrent.ConcurrentHashMap<String, InProgressRef>()
    val topologyVersion = mutableIntStateOf(0)
    val latestCommentPreview = java.util.concurrent.ConcurrentHashMap<String, Pair<String, TimelineEntry>>()
    val previewVersion = mutableIntStateOf(0)
    @Volatile private var hydratedTopoScope: String = ""
    private val issues = java.util.concurrent.ConcurrentHashMap<String, IssueBrief>()
    private val timelines = java.util.concurrent.ConcurrentHashMap<String, List<TimelineEntry>>()
    private val lastSyncedMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val recentlyReadAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    data class CommentThinkingInfo(
        val nodes: List<ThinkingNode>,
        val elapsedMs: Long?,
        val tokPerSec: Int? = null,
        val breakdown: TaskTimingBreakdown? = null,
    )
    private data class FinishedTaskMeta(
        val taskId: String,
        val nodes: List<ThinkingNode>,
        val preToolNarrations: List<String>?,
        val elapsedMs: Long?,
        val tokPerSec: Int? = null,
        val breakdown: TaskTimingBreakdown? = null,
    )
    private val commentThinking = java.util.concurrent.ConcurrentHashMap<String, CommentThinkingInfo>()
    private val commentPreTool = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val taskToCommentId = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val finishedTaskCache = java.util.concurrent.ConcurrentHashMap<String, FinishedTaskMeta>()
    val commentPreToolVersion = mutableIntStateOf(0)
    private val prefetchMutex = kotlinx.coroutines.sync.Mutex()

    /** 记录某智能体在当前任务上刚刚完成的思考节点与前置旁白，待对应评论落入时间线后自动挂载与精准剥离。 */
    fun saveFinishedTaskThinking(
        issueId: String,
        agentId: String,
        taskId: String,
        nodes: List<ThinkingNode>,
        elapsedMs: Long?,
        preToolNarrations: List<String>? = null,
        tokPerSec: Int? = null,
        breakdown: TaskTimingBreakdown? = null,
    ) {
        if (issueId.isEmpty() || (nodes.isEmpty() && preToolNarrations == null && tokPerSec == null && breakdown == null)) return
        val key = "$issueId|$agentId"
        val prev = finishedTaskCache[key]
        val mergedNodes = if (nodes.isNotEmpty()) nodes else prev?.nodes.orEmpty()
        val mergedNarrs = preToolNarrations ?: prev?.preToolNarrations
        val mergedElapsed = elapsedMs ?: prev?.elapsedMs
        val mergedSpeed = tokPerSec ?: prev?.tokPerSec
        val mergedBreakdown = breakdown ?: prev?.breakdown
        finishedTaskCache[key] = FinishedTaskMeta(taskId, mergedNodes, mergedNarrs, mergedElapsed, mergedSpeed, mergedBreakdown)
        if (taskId.isNotEmpty()) {
            if (mergedNodes.isNotEmpty()) LocalStore.saveThinking(taskId, mergedNodes)
            if (mergedNarrs != null) LocalStore.savePreToolNarrations(taskId, mergedNarrs)
            if (mergedSpeed != null) LocalStore.saveThinkingSpeed(taskId, mergedSpeed)
            if (mergedBreakdown != null) LocalStore.saveThinkingBreakdown(taskId, mergedBreakdown)
            // 若新评论已先落地并绑定了该 taskId，异步尾段补拉完成后立即回填
            val boundCommentId = taskToCommentId[taskId]
            if (!boundCommentId.isNullOrEmpty()) {
                var changed = false
                if (mergedNodes.isNotEmpty() || mergedSpeed != null || mergedBreakdown != null) {
                    val existing = commentThinking[boundCommentId]
                    val nextInfo = CommentThinkingInfo(
                        nodes = if (mergedNodes.isNotEmpty()) mergedNodes else existing?.nodes.orEmpty(),
                        elapsedMs = existing?.elapsedMs ?: mergedElapsed,
                        tokPerSec = mergedSpeed ?: existing?.tokPerSec,
                        breakdown = mergedBreakdown ?: existing?.breakdown,
                    )
                    if (nextInfo != existing) {
                        commentThinking[boundCommentId] = nextInfo
                        changed = true
                    }
                }
                if (mergedNarrs != null) {
                    commentPreTool[boundCommentId] = mergedNarrs
                    LocalStore.savePreToolNarrations("cmt_$boundCommentId", mergedNarrs)
                    changed = true
                }
                if (changed) AppState.onMain { commentPreToolVersion.intValue++ }
            }
        }
    }

    /** 尝试将刚结束任务的思考过程与前置旁白绑定到对应智能体最新产出的评论上。 */
    fun bindFinishedThinkingToComment(issueId: String, comment: TimelineEntry) {
        if (comment.kind != "comment" || comment.actorType != "agent") return
        val key = "$issueId|${comment.actorId}"
        val hit = finishedTaskCache.remove(key) ?: finishedTaskCache.remove("$issueId|") ?: return
        if (hit.taskId.isNotEmpty()) {
            taskToCommentId[hit.taskId] = comment.id
        }
        var changed = false
        if ((hit.nodes.isNotEmpty() || hit.tokPerSec != null || hit.breakdown != null) && !commentThinking.containsKey(comment.id)) {
            commentThinking[comment.id] = CommentThinkingInfo(hit.nodes, hit.elapsedMs, hit.tokPerSec, hit.breakdown)
            changed = true
        }
        if (hit.preToolNarrations != null) {
            commentPreTool[comment.id] = hit.preToolNarrations
            LocalStore.savePreToolNarrations("cmt_${comment.id}", hit.preToolNarrations)
            changed = true
        }
        if (changed) AppState.onMain { commentPreToolVersion.intValue++ }
    }

    fun getCommentThinking(commentId: String): CommentThinkingInfo? = commentThinking[commentId]

    fun getCommentPreToolNarrations(commentId: String): List<String>? {
        if (commentId.isEmpty()) return null
        commentPreTool[commentId]?.let { return it }
        return LocalStore.loadPreToolNarrations("cmt_$commentId")?.also { commentPreTool[commentId] = it }
    }

    fun setActiveTasks(issueId: String, tasks: List<PendingTask>) {
        if (issueId.isEmpty()) return
        val nextList = activeTasksByIssue.toMutableMap()
        val nextPrimary = activeTasks.toMutableMap()
        if (tasks.isNotEmpty()) {
            nextList[issueId] = tasks
            nextPrimary[issueId] = tasks.first()
        } else {
            nextList.remove(issueId)
            nextPrimary.remove(issueId)
        }
        activeTasksByIssue = nextList
        activeTasks = nextPrimary
    }

    fun setLiveStep(taskId: String, step: String) {
        if (taskId.isEmpty() || step.isBlank()) return
        if (liveStepByTaskId[taskId] == step) return
        val next = liveStepByTaskId.toMutableMap()
        next[taskId] = step
        liveStepByTaskId = next
    }

    /** 本地乐观标已读并记录 10 秒保护窗，防止刚点进详情马上返回时被旧拉取覆盖回弹。 */
    fun markReadLocally(
        scope: String,
        issueId: String,
        itemIds: Collection<String>,
        base: List<InboxItem> = items,
    ): List<InboxItem> = markFamilyReadLocally(
        scope = scope,
        issueIds = if (issueId.isEmpty()) emptySet() else setOf(issueId),
        itemIds = itemIds,
        base = base,
    )

    fun markFamilyReadLocally(
        scope: String,
        issueIds: Set<String>,
        itemIds: Collection<String>,
        base: List<InboxItem> = items,
    ): List<InboxItem> {
        val now = System.currentTimeMillis()
        issueIds.forEach { if (it.isNotEmpty()) recentlyReadAt["issue:$it"] = now }
        itemIds.forEach { if (it.isNotEmpty()) recentlyReadAt[it] = now }
        val idSet = itemIds.toSet()
        val updated = base.map {
            if (it.id in idSet || (it.issueId.isNotEmpty() && it.issueId in issueIds)) it.copy(read = true) else it
        }
        setInbox(scope, updated)
        AppState.workUnread.intValue = workUnreadOf(updated)
        return updated
    }

    fun markUnreadLocally(
        scope: String,
        itemId: String,
        issueId: String,
        base: List<InboxItem> = items,
    ): List<InboxItem> {
        recentlyReadAt.remove(itemId)
        if (issueId.isNotEmpty()) recentlyReadAt.remove("issue:$issueId")
        val updated = base.map {
            if (it.id == itemId) it.copy(read = false) else it
        }
        setInbox(scope, updated)
        AppState.workUnread.intValue = workUnreadOf(updated)
        return updated
    }

    fun resolveRootIssueId(issueId: String): String {
        if (issueId.isEmpty()) return ""
        var cur = issueId
        val seen = HashSet<String>()
        var hops = 0
        while (hops++ < 5 && seen.add(cur)) {
            val pid = topologyRefs[cur]?.parentId.orEmpty()
            if (pid.isEmpty()) break
            cur = pid
        }
        return cur
    }

    fun descendantsOfRoot(rootId: String): List<InProgressRef> {
        if (rootId.isEmpty() || topologyRefs.isEmpty()) return emptyList()
        return topologyRefs.values.filter { ref ->
            ref.id != rootId && ref.status != "cancelled" && resolveRootIssueId(ref.id) == rootId
        }
    }

    fun putLatestCommentPreview(rootIssueId: String, stamp: String, entry: TimelineEntry) {
        if (rootIssueId.isEmpty()) return
        val prev = latestCommentPreview[rootIssueId]
        val nextStamp = maxOf(stamp, entry.createdAt)
        if (prev != null && prev.second.id == entry.id && prev.first >= nextStamp) return
        latestCommentPreview[rootIssueId] = nextStamp to entry
        previewVersion.intValue++
    }

    fun recordTimelinePreview(issueId: String, timeline: List<TimelineEntry>) {
        if (issueId.isEmpty() || timeline.isEmpty()) return
        val latestCmt = timeline.asReversed().firstOrNull {
            !it.deleted && it.kind == "comment" && it.actorType != "system" &&
                (it.content.isNotBlank() || it.atts.isNotEmpty())
        } ?: return
        val rootId = resolveRootIssueId(issueId).ifEmpty { issueId }
        val prev = latestCommentPreview[rootId]?.second
        if (prev == null || latestCmt.createdAt >= prev.createdAt) {
            putLatestCommentPreview(rootId, latestCmt.createdAt, latestCmt)
        }
    }

    fun hydrateTopology(prefs: android.content.SharedPreferences, scope: String) {
        if (scope.isEmpty() || hydratedTopoScope == scope) return
        hydratedTopoScope = scope
        val raw = prefs.getString("mission_topo_$scope", "").orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            var added = false
            for (idx in 0 until arr.length()) {
                val o = arr.optJSONObject(idx) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                topologyRefs[id] = InProgressRef(
                    id = id,
                    parentId = o.optString("p"),
                    identifier = o.optString("k"),
                    title = o.optString("t"),
                    status = o.optString("s", "in_progress"),
                    assigneeType = o.optString("at"),
                    assigneeId = o.optString("ai"),
                    updatedAt = o.optString("u"),
                    creatorType = o.optString("ct"),
                    creatorId = o.optString("ci"),
                    requesterId = o.optString("rq"),
                )
                added = true
            }
            if (added) topologyVersion.intValue++
        }
    }

    fun mergeTopology(prefs: android.content.SharedPreferences?, scope: String, refs: Collection<InProgressRef>) {
        if (refs.isEmpty()) return
        var changed = false
        for (r in refs) {
            if (r.id.isEmpty()) continue
            val prev = topologyRefs[r.id]
            val mergedRef = if (prev != null) {
                r.copy(
                    updatedAt = r.updatedAt.ifEmpty { prev.updatedAt },
                    creatorType = r.creatorType.ifEmpty { prev.creatorType },
                    creatorId = r.creatorId.ifEmpty { prev.creatorId },
                    requesterId = r.requesterId.ifEmpty { prev.requesterId },
                )
            } else r
            if (prev != mergedRef) {
                topologyRefs[r.id] = mergedRef
                changed = true
            }
        }
        if (changed) {
            topologyVersion.intValue++
            if (prefs != null && scope.isNotEmpty()) {
                runCatching {
                    val arr = JSONArray()
                    topologyRefs.values.take(500).forEach { r ->
                        arr.put(
                            JSONObject()
                                .put("id", r.id)
                                .put("p", r.parentId)
                                .put("k", r.identifier)
                                .put("t", r.title)
                                .put("s", r.status)
                                .put("u", r.updatedAt)
                                .put("at", r.assigneeType)
                                .put("ai", r.assigneeId)
                                .put("ct", r.creatorType)
                                .put("ci", r.creatorId)
                                .put("rq", r.requesterId)
                        )
                    }
                    prefs.edit().putString("mission_topo_$scope", arr.toString()).apply()
                }
            }
        }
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
        if (disk.isNotEmpty()) {
            items = disk
            rawUnreadCount.intValue = countRawUnread(disk)
        }
        return disk
    }

    fun setInbox(scope: String, list: List<InboxItem>) {
        items = list
        rawUnreadCount.intValue = countRawUnread(list)
        LocalStore.saveInbox(scope, list)
    }

    fun getIssue(scope: String, issueId: String): IssueBrief? {
        val k = "$scope|$issueId"
        issues[k]?.let { return it }
        return LocalStore.loadIssue(scope, issueId)?.also { issues[k] = it }
    }

    /** 按任务编号（如 `TASK-123`）从本地内存索引 0ms 查回 `(issueId, title, identifier)`。 */
    fun findByIdentifier(scope: String, identifier: String): Triple<String, String, String>? {
        val target = identifier.trim()
        if (target.isEmpty()) return null
        val scopePrefix = "$scope|"
        issues.entries.firstOrNull { (k, v) ->
            k.startsWith(scopePrefix) && v.identifier.equals(target, ignoreCase = true)
        }?.value?.let { return Triple(it.id, it.title, it.identifier) }
        topologyRefs.values.firstOrNull { it.identifier.equals(target, ignoreCase = true) }
            ?.let { return Triple(it.id, it.title, it.identifier) }
        items.firstOrNull { it.issueIdentifier.equals(target, ignoreCase = true) && it.issueId.isNotEmpty() }
            ?.let { return Triple(it.issueId, it.title, it.issueIdentifier) }
        return null
    }

    fun setIssue(scope: String, iss: IssueBrief) {
        issues["$scope|${iss.id}"] = iss
        if (iss.id.isNotEmpty()) {
            val prev = topologyRefs[iss.id]
            val nextRef = InProgressRef(
                id = iss.id,
                parentId = iss.parentIssueId,
                identifier = iss.identifier,
                title = iss.title,
                status = iss.status,
                assigneeType = iss.assigneeType,
                assigneeId = iss.assigneeId,
                updatedAt = iss.updatedAt,
                creatorType = iss.creatorType,
                creatorId = iss.creatorId,
                requesterId = iss.requesterId,
            )
            if (prev != nextRef) {
                topologyRefs[iss.id] = nextRef
                topologyVersion.intValue++
            }
        }
        LocalStore.saveIssue(scope, iss)
    }

    fun applyStatusChangeLocally(
        prefs: android.content.SharedPreferences?,
        scope: String,
        targetIds: Collection<String>,
        newStatus: String,
    ) {
        if (targetIds.isEmpty()) return
        val idSet = targetIds.filter { it.isNotEmpty() }.toSet()
        if (idSet.isEmpty()) return
        val patchedRefs = ArrayList<InProgressRef>()
        for (tid in idSet) {
            issues["$scope|$tid"]?.let { cur ->
                val next = cur.copy(status = newStatus, statusName = "")
                issues["$scope|$tid"] = next
                LocalStore.saveIssue(scope, next)
            }
            topologyRefs[tid]?.let { ref ->
                patchedRefs += ref.copy(status = newStatus)
            }
            setInProgress(tid, newStatus == "in_progress")
            if (newStatus == "done" || newStatus == "cancelled") {
                setActiveTasks(tid, emptyList())
            }
        }
        if (patchedRefs.isNotEmpty()) {
            mergeTopology(prefs, scope, patchedRefs)
        } else {
            topologyVersion.intValue++
        }
        val curInbox = items
        if (curInbox.any { it.issueId in idSet }) {
            val nextInbox = if (newStatus == "done" || newStatus == "cancelled") {
                val now = System.currentTimeMillis()
                idSet.forEach { recentlyReadAt["issue:$it"] = now }
                curInbox.map {
                    if (it.issueId in idSet) {
                        recentlyReadAt[it.id] = now
                        it.copy(issueStatus = newStatus, read = true)
                    } else it
                }
            } else {
                curInbox.map { if (it.issueId in idSet) it.copy(issueStatus = newStatus) else it }
            }
            setInbox(scope, nextInbox)
            AppState.workUnread.intValue = workUnreadOf(nextInbox)
        }
        mutateCachedMissionStatus(idSet, newStatus)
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
        snoozedItems = emptyList()
        inProgressIssueIds = emptySet()
        activeTasks = emptyMap()
        activeTasksByIssue = emptyMap()
        childActiveTasks = emptyMap()
        liveStepByTaskId = emptyMap()
        topologyRefs.clear()
        hydratedTopoScope = ""
        topologyVersion.intValue++
        issues.clear()
        timelines.clear()
        lastSyncedMs.clear()
        latestCommentPreview.clear()
        previewVersion.intValue++
        commentThinking.clear()
        commentPreTool.clear()
        taskToCommentId.clear()
        finishedTaskCache.clear()
        AppState.onMain { commentPreToolVersion.intValue++ }
    }
}

/** 「全部」视图负责人折叠行：同事默认收起为极简紧凑单行，点击按需展开，不常驻霸占视野。 */
@Composable
private fun WorkOwnerSectionHeader(
    section: WorkOwnerSection,
    expanded: Boolean,
    unreadCount: Int,
    hasWorking: Boolean,
    hasInProgress: Boolean,
    onClick: () -> Unit,
) {
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val chevRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "ownerChevron"
    )
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (expanded) Color(0xFFFAFBFD) else Color.White)
            .clickable(onClick = onClick)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(section.avatarName, section.avatarUrl, size = 26.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                section.displayName,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(platformStyle = noFontPad),
                modifier = Modifier.weight(1f)
            )
            if (!expanded) {
                if (hasWorking) {
                    MiniIndigoSpinner(10.dp)
                    Spacer(Modifier.width(6.dp))
                } else if (hasInProgress) {
                    Box(Modifier.size(5.5.dp).clip(CircleShape).background(Brand.IndigoSoft))
                    Spacer(Modifier.width(6.dp))
                }
                if (unreadCount > 0) {
                    CountBadge(unreadCount, bg = Brand.Navy)
                    Spacer(Modifier.width(6.dp))
                }
            }
            Text(
                "${section.groups.size}",
                fontSize = 12.sp,
                color = Brand.Muted,
                style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
            )
            Spacer(Modifier.width(4.dp))
            Box(Modifier.graphicsLayer { rotationZ = chevRot }) {
                AppIcons.ChevronRight(if (expanded) Brand.Navy else Brand.Subtle, 14.dp)
            }
        }
        HorizontalDivider(color = Brand.Hairline, thickness = 0.5.dp)
    }
}

/** 卡片第二行极细冷靛旋转微环（统一替代旧版绿点与粗糙系统转圈）。 */
@Composable
internal fun MiniIndigoSpinner(size: androidx.compose.ui.unit.Dp = 11.5.dp) {
    val tr = rememberInfiniteTransition(label = "miniIndigoSpin")
    val angle by tr.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "miniAngle"
    )
    Canvas(Modifier.size(size)) {
        val sw = 1.4.dp.toPx()
        val inset = sw / 2f
        val arcSize = Size(this.size.width - sw, this.size.height - sw)
        drawCircle(
            color = Color(0xFFE2E6F2),
            radius = (this.size.minDimension - sw) / 2f,
            style = Stroke(sw)
        )
        rotate(angle) {
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.2f to Brand.Lavender,
                    0.48f to Color(0xFF3B52A8),
                    0.62f to Color.Transparent
                ),
                startAngle = 0f,
                sweepAngle = 175f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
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
internal fun InboxCard(
    g: InboxGroup,
    inProgress: Boolean,
    activeTask: PendingTask?,
    childActiveTask: PendingTask?,
    phaseOffset: Float = 0f,
    muted: Boolean = false,
    mine: Boolean = false,
    isCurrent: Boolean = false,
    cardStyle: Boolean = false,
    onLongPress: () -> Unit = {},
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val i = g.latest
    val unread = g.unread > 0
    val previewVer = WorkCache.previewVersion.intValue
    val liveComment = remember(g.rootIssueId, previewVer) {
        if (g.rootIssueId.isNotEmpty()) WorkCache.latestCommentPreview[g.rootIssueId]?.second else null
    }
    val preview = Notify.cleanSummary(
        if (i.actorType == "agent") cleanAssistantReplyText(i.body) else i.body,
        false,
        0
    ).takeIf { i.body.isNotBlank() }
    val useFreshComment = liveComment != null &&
        (i.type == "workspace_active" || liveComment.createdAt > i.createdAt || (preview == null && i.body.isBlank()))
    val effectiveActorType = if (useFreshComment) liveComment!!.actorType else i.actorType
    val effectiveActorId = if (useFreshComment) liveComment!!.actorId else i.actorId
    val effectiveActorFallback = if (useFreshComment) liveComment!!.actorName else ""
    val actor = WorkText.actorName(effectiveActorType, effectiveActorId, effectiveActorFallback)
    val effectiveAvatar = WorkText.actorAvatar(effectiveActorType, effectiveActorId, if (useFreshComment) liveComment!!.actorAvatar else "")
    val displayTime = if (g.lastActivityAt > i.createdAt) g.lastActivityAt else i.createdAt
    val failed = i.type == "task_failed" || i.type == "quick_create_failed" || i.type == "agent_blocked"
    val effectiveTask = activeTask ?: childActiveTask
    val agentWorking = effectiveTask != null
    val isChildOnly = activeTask == null && childActiveTask != null
    val isQueued = effectiveTask?.status == "queued" || effectiveTask?.status == "waiting_local_directory"
    val showInProgress = agentWorking || inProgress
    val workingAgentId = effectiveTask?.chatSessionId.orEmpty()
    val workingAgentObj = remember(workingAgentId) {
        workingAgentId.takeIf { it.isNotEmpty() }?.let { AppState.agent(it) }
    }
    val workingAgentName = workingAgentObj?.name
        ?: if (i.actorType == "agent") actor else "智能体"
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val cardShape = RoundedCornerShape(15.dp)
    val isProminent = agentWorking || unread
    val borderColor = if (unread && !agentWorking) Color(0xFFDFE3F0) else Color(0xFFE7EAF0)
    val shadowElev = if (isProminent) 3.dp else 1.dp
    val spotTint = if (isProminent) Color(0x161B2550) else Color(0x0D0C0D10)

    // 主工作列表保持原生纯白通栏消息列表质感（无方块边框）；72% 活跃工作快切浮层则使用圆角卡片与聊天浮层同源
    val containerMod = if (cardStyle) {
        Modifier
            .fillMaxWidth()
            .shadow(elevation = shadowElev, shape = cardShape, ambientColor = spotTint, spotColor = spotTint)
            .clip(cardShape)
            .background(Color.White)
            .border(if (unread) 0.85.dp else 0.7.dp, borderColor, cardShape)
    } else {
        Modifier
            .fillMaxWidth()
            .background(Color.White)
    }
    Box(
        containerMod.combinedClickable(
            onClick = onClick,
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPress()
            }
        )
    ) {
        if (agentWorking && cardStyle) {
            AnimatedTopBorderIndigoGlint(
                phaseOffset = phaseOffset,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(7.dp)
            )
        }
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (cardStyle) 13.dp else 16.dp,
                        vertical = if (cardStyle) 11.5.dp else 13.5.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val avatarName = if (agentWorking && workingAgentObj != null) workingAgentObj.name else actor
                val avatarUrl = if (agentWorking && workingAgentObj != null) workingAgentObj.avatarUrl else effectiveAvatar
                val avaActorType = if (agentWorking && workingAgentObj != null) "agent" else effectiveActorType
                val avaActorId = if (agentWorking && workingAgentObj != null) workingAgentObj.id else effectiveActorId
                val avaSize = if (cardStyle) 42.dp else 44.dp
                Box(Modifier.size(avaSize)) {
                    if (g.isMultiBranch) {
                        Avatar(avatarName, avatarUrl, size = avaSize)
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .padding(1.3.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEEF2FF)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_rt_flow),
                                contentDescription = null,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    } else {
                        ActorAvatar(
                            actorType = avaActorType,
                            actorId = avaActorId,
                            name = avatarName,
                            avatarUrl = avatarUrl,
                            size = avaSize
                        )
                    }
                }
                Spacer(Modifier.width(if (cardStyle) 11.dp else 12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            g.rootTitle.ifEmpty { i.title.ifEmpty { "（无标题）" } },
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = if (unread || agentWorking) FontWeight.SemiBold else FontWeight.Medium,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = noFontPad),
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isCurrent) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "当前",
                                fontSize = 11.sp,
                                color = Brand.Navy,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = noFontPad),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Brand.LavenderSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        } else if (mine) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "我发起",
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                color = Brand.Muted,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(platformStyle = noFontPad)
                            )
                        }
                    }
                    if (!agentWorking && showInProgress) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(6.dp).background(Brand.IndigoSoft, CircleShape))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        timeLabel(displayTime),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                        color = if (unread && !muted) Brand.Navy else Brand.Muted,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (agentWorking) {
                        val prefix = if (isChildOnly) "子任务 · " else ""
                        val statusText = if (isQueued) {
                            "${prefix}${foldDisplayName(workingAgentName, 12)} · 排队待处理"
                        } else {
                            "${prefix}${foldDisplayName(workingAgentName, 12)} · 正在处理"
                        }
                        MiniIndigoSpinner(11.5.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            statusText,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Navy,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = noFontPad),
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        if (g.isMultiBranch && g.branchCount > 0) {
                            val highlightReview = g.pendingReviewCount > 0
                            val pillLabel = when {
                                g.pendingReviewCount > 0 -> "${g.branchCount}支线 · ${g.pendingReviewCount}待验"
                                g.activeSubCount > 0 -> "${g.branchCount}支线 · ${g.activeSubCount}推进"
                                else -> "${g.branchCount}支线"
                            }
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (highlightReview) Brand.LavenderSoft else Brand.AgentBadgeBg)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    pillLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (highlightReview) Brand.Navy else Brand.AgentBadgeFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(platformStyle = noFontPad, fontFeatureSettings = "tnum")
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        val subTail = if (i.issueId.isNotEmpty() && i.issueId != g.rootIssueId && preview == null && i.title.isNotBlank()) {
                            i.title
                        } else preview
                        val freshPreviewText = if (useFreshComment) {
                            val freshSrc = if (liveComment!!.actorType == "agent") {
                                cleanAssistantReplyText(liveComment.content, WorkCache.getCommentPreToolNarrations(liveComment.id))
                            } else liveComment.content
                            Notify.cleanSummary(freshSrc, false, 0)
                                .ifEmpty { if (liveComment.atts.isNotEmpty()) "[图片/文件]" else "" }
                        } else null
                        val summaryLine = when {
                            useFreshComment && !freshPreviewText.isNullOrBlank() -> "$actor：$freshPreviewText"
                            useFreshComment -> "$actor ${WorkText.statusLabel(g.rootStatus).ifEmpty { "有新动态" }}"
                            preview != null && i.type in setOf("new_comment", "mentioned") -> "$actor：$preview"
                            i.type == "workspace_active" -> {
                                val stText = WorkText.statusLabel(g.rootStatus).ifEmpty { "进行中" }
                                if (actor.isNotEmpty() && actor != "Multica") "$stText · $actor" else stText
                            }
                            else -> "$actor ${WorkText.inboxVerb(i)}" + (subTail?.let { "：$it" } ?: "")
                        }
                        Text(
                            summaryLine,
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
                            CountBadge(g.unread, bg = Brand.Navy)
                        }
                    }
                }
            }
            }
            if (!cardStyle) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 72.dp, end = 16.dp),
                    color = Brand.Hairline,
                    thickness = 0.5.dp
                )
            }
        }
    }
}

// ============================================================
// 任务群聊页（人为主、智能体消息卡片为辅 + 头像优先 + 右侧边栏）
// ============================================================

private val NOTE_PREFIX_RE = Regex("^\\s*/note(?:$|\\s)", RegexOption.IGNORE_CASE)

/**
 * 等待刷新信号或前台定时休眠（绝不取消外层协程，也不在后台唤醒）：
 * 返回 true 表示由信号唤醒，false 表示正常超时或从后台回到前台。
 */
internal suspend fun awaitSignalOrForegroundPause(signal: SharedFlow<Unit>, timeoutMs: Long): Boolean {
    if (!AppState.appInForegroundState.value) {
        snapshotFlow { AppState.appInForegroundState.value }.first { it }
        return false
    }
    var fromSignal = false
    withTimeoutOrNull(timeoutMs) {
        val bg = snapshotFlow { AppState.appInForegroundState.value }.filter { !it }.map { false }
        val sig = signal.map { true }
        fromSignal = merge(sig, bg).first()
    }
    if (!AppState.appInForegroundState.value) {
        snapshotFlow { AppState.appInForegroundState.value }.first { it }
        return false
    }
    return fromSignal
}

private fun foldDisplayName(name: String, maxLen: Int = 8): String {
    val clean = name.trim()
    if (clean.length <= maxLen) return clean
    return clean.take(maxLen - 1) + "…"
}

private fun commentPreviewSignature(resolvedContent: String, hasImages: Boolean, parentId: String?): String {
    val trimmed = resolvedContent.trim()
    if (trimmed.isEmpty() && !hasImages) return "empty"
    if (NOTE_PREFIX_RE.containsMatchIn(trimmed)) return "note|${parentId.orEmpty()}"
    val tokens = linkedSetOf<String>()
    MENTION_LINK_RE.findAll(trimmed).forEach { m ->
        val type = m.groupValues[2]
        val id = m.groupValues[3]
        tokens.add("$type:$id")
    }
    return "active|${parentId.orEmpty()}|${tokens.joinToString(",")}"
}

private fun extractMentionLabels(resolvedContent: String): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    MENTION_LINK_RE.findAll(resolvedContent).forEach { m ->
        val label = m.groupValues[1].removePrefix("@").trim()
        val type = m.groupValues[2]
        val id = m.groupValues[3]
        if (label.isNotEmpty()) map["$type:$id"] = label
    }
    return map
}

private fun blockedShortReason(reasonCode: String): String = when (reasonCode) {
    "invocation_not_allowed" -> "仅留言不触发"
    "target_unavailable" -> "不可用"
    "runtime_offline" -> "运行环境离线"
    "runtime_unusable" -> "运行环境异常"
    "runtime_profile_missing" -> "未配置模型"
    "agent_runtime_required" -> "未绑定运行环境"
    "runtime_access_denied" -> "无权访问环境"
    else -> "未能触发"
}

private fun isRuntimeFaultReason(reasonCode: String): Boolean = reasonCode in setOf(
    "runtime_offline",
    "runtime_unusable",
    "runtime_profile_missing",
    "agent_runtime_required",
)

private fun resolveOutcomeTargetName(
    outcome: CommentTriggerOutcome,
    mentionLabels: Map<String, String>,
): String {
    val key = "${outcome.targetType}:${outcome.targetId}"
    mentionLabels[key]?.takeIf { it.isNotBlank() }?.let { return it }
    return when (outcome.targetType) {
        "agent" -> AppState.agentName(outcome.targetId) ?: "智能体"
        "squad" -> AppState.squadName(outcome.targetId) ?: "小队"
        else -> "目标"
    }
}

@Composable
fun IssueScreen(
    api: Api,
    issueId: String,
    titleHint: String,
    identifierHint: String,
    onBack: () -> Unit,
    onOpenChild: (String, String, String) -> Unit = { _, _, _ -> },
    onSwitchIssue: (String, String, String) -> Unit = { _, _, _ -> },
    onAuthExpired: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val rootView = LocalView.current
    val inputFocus = remember(issueId) { FocusRequester() }
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val scopeKey = remember(api.server, api.slug) { LocalStore.scopeOf(api, prefs) }
    val myId = remember { prefs.getString("user_id", "").orEmpty() }
    val myName = remember { prefs.getString("user_name", "").orEmpty().ifEmpty { "我" } }

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }

    fun focusAndShowKeyboard() {
        runCatching { inputFocus.requestFocus() }
        keyboard?.show()
        rootView.post { keyboard?.show() }
    }

    // SWR 秒开：先从内存 / SQLite 立即恢复任务详情、时间线与未发草稿
    var issue by remember(issueId) { mutableStateOf(WorkCache.getIssue(scopeKey, issueId)) }
    var entries by remember(issueId) { mutableStateOf(WorkCache.getTimeline(scopeKey, issueId)) }
    var children by remember(issueId) { mutableStateOf(listOf<ChildIssueBrief>()) }
    var activeChildTasks by remember(issueId) { mutableStateOf(listOf<Pair<ChildIssueBrief, PendingTask>>()) }
    var pendingLocalComment by remember(issueId) { mutableStateOf<TimelineEntry?>(null) }
    var visibleLimit by remember(issueId) { mutableIntStateOf(25) }
    var unreadNewIds by remember(issueId) { mutableStateOf(listOf<String>()) }
    var activeTasks by remember(issueId) {
        mutableStateOf(
            WorkCache.activeTasksByIssue[issueId].orEmpty()
                .ifEmpty { listOfNotNull(WorkCache.activeTasks[issueId]) }
        )
    }
    val active = activeTasks.firstOrNull()
    var liveMsgsByTask by remember(issueId) { mutableStateOf<Map<String, List<TaskMsg>>>(emptyMap()) }
    var liveLastEventMsByTask by remember(issueId) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var loading by remember(issueId) { mutableStateOf(entries.isEmpty()) }
    var error by remember(issueId) { mutableStateOf("") }
    var showDrawer by remember(issueId) { mutableStateOf(false) }
    val directFlowSpec = remember(issueId) { MissionDirectFlowBridge.consume(issueId) }
    val initialReturnSpec = remember(issueId) { MissionReturnBridge.consume(issueId) }
    var directRootMode by remember(issueId) { mutableStateOf(directFlowSpec != null) }
    var showRoundtable by remember(issueId) { mutableStateOf(directFlowSpec != null) }
    var sessionUnreadIssueIds by remember(issueId) {
        mutableStateOf(directFlowSpec?.unreadIssueIds ?: initialReturnSpec?.unreadIssueIds.orEmpty())
    }
    var returnFlowSpecState by remember(issueId) { mutableStateOf(initialReturnSpec) }
    var initialFlowFocusKey by remember(issueId) {
        mutableStateOf(directFlowSpec?.focusIssueId?.takeIf { it.isNotEmpty() }?.let { "issue:$it" })
    }
    var originChain by remember(issueId) { mutableStateOf<List<IssueBrief>>(emptyList()) }
    var rootChildren by remember(issueId) { mutableStateOf<List<ChildIssueBrief>>(emptyList()) }
    var drawerOverFlow by remember(issueId) { mutableStateOf(false) }
    var drawerAutoCascade by remember(issueId) { mutableStateOf(false) }
    var statusUpdatingIds by remember(issueId) { mutableStateOf(setOf<String>()) }
    var flowDrawerBrief by remember(issueId) { mutableStateOf<IssueBrief?>(null) }
    var flowDrawerTimeline by remember(issueId) { mutableStateOf<List<TimelineEntry>>(emptyList()) }
    var flowDrawerChildren by remember(issueId) { mutableStateOf<List<ChildIssueBrief>>(emptyList()) }
    var flashEntryId by remember(issueId) { mutableStateOf<String?>(null) }
    LaunchedEffect(flashEntryId) {
        if (flashEntryId != null) {
            delay(1200L)
            flashEntryId = null
        }
    }
    var workDeckOpen by remember(issueId) { mutableStateOf(false) }
    val workDeckProgress = remember(issueId) { Animatable(0f) }
    var workDeckDragging by remember(issueId) { mutableStateOf(false) }
    val smartDigest = AppState.smartDigestEnabled.value
    var userEditedInput by remember(issueId) { mutableStateOf(false) }
    var staleBareDraftCleared by remember(issueId) { mutableStateOf(false) }
    var inputField by remember(issueId) {
        val rawDraft = LocalStore.loadDraft(scopeKey, "issue:$issueId")
        val initialNames = AppState.allAgents().map { it.name } +
            AppState.allSquads().map { it.name } +
            AppState.members.values.map { it.name } +
            listOf("all", "所有人")
        val draft = if (isBareMentionOnlyText(rawDraft, initialNames)) {
            staleBareDraftCleared = true
            ""
        } else {
            rawDraft
        }
        mutableStateOf(TextFieldValue(draft, TextRange(draft.length)))
    }
    val input = inputField.text
    var images by remember(issueId) { mutableStateOf(listOf<Uri>()) }
    var sending by remember(issueId) { mutableStateOf(false) }
    var stopping by remember(issueId) { mutableStateOf(false) }
    var steerMode by remember(issueId) { mutableStateOf(true) }
    var replyTo by remember(issueId) { mutableStateOf<TimelineEntry?>(null) }
    // 方案 A：由服务端 trigger-preview 决定本次将触发谁；仅当用户主动点 × 才记录单次跳过的 agent id
    var triggerPreview by remember(issueId) { mutableStateOf(CommentTriggerPreview()) }
    var suppressedAgentIds by remember(issueId) { mutableStateOf(setOf<String>()) }
    var pickedMentions by remember(issueId) { mutableStateOf(mapOf<String, MentionTarget>()) }
    var showMentionPicker by remember(issueId) { mutableStateOf(false) }
    var dismissedAtInput by remember(issueId) { mutableStateOf<String?>(null) }
    var expectActiveUntilMs by remember(issueId) { mutableLongStateOf(0L) }
    val timelineTrigger = remember(issueId) {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    val activeTrigger = remember(issueId) {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    val liveMsgTrigger = remember(issueId) {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    val childrenTrigger = remember(issueId) {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    val forceIssueRefresh = remember(issueId) { java.util.concurrent.atomic.AtomicBoolean(false) }
    fun triggerReload() {
        forceIssueRefresh.set(true)
        timelineTrigger.tryEmit(Unit)
        activeTrigger.tryEmit(Unit)
        childrenTrigger.tryEmit(Unit)
    }

    fun mutateIssueStatusWithSync(
        targetId: String,
        newStatus: String,
        cascadeChildIds: List<String> = emptyList(),
        suppressRun: Boolean = false,
        customToast: String? = null,
    ) {
        if (targetId.isEmpty()) return
        val allAffected = (listOf(targetId) + cascadeChildIds).distinct().filter { it.isNotEmpty() }
        val prevIssue = issue
        val prevOriginChain = originChain
        val prevChildren = children
        val prevRootChildren = rootChildren
        val prevFlowBrief = flowDrawerBrief
        val prevFlowChildren = flowDrawerChildren

        fun patchBrief(b: IssueBrief?): IssueBrief? =
            if (b != null && b.id in allAffected) b.copy(status = newStatus, statusName = "") else b

        fun patchChildList(list: List<ChildIssueBrief>): List<ChildIssueBrief> =
            list.map { c -> if (c.id in allAffected) c.copy(status = newStatus) else c }

        issue = patchBrief(issue)
        originChain = originChain.map { b -> patchBrief(b) ?: b }
        children = patchChildList(children)
        rootChildren = patchChildList(rootChildren)
        flowDrawerBrief = patchBrief(flowDrawerBrief)
        flowDrawerChildren = patchChildList(flowDrawerChildren)
        mutateCachedMissionStatus(allAffected, newStatus)
        scope.launch { io { WorkCache.applyStatusChangeLocally(prefs, scopeKey, allAffected, newStatus) } }

        statusUpdatingIds = statusUpdatingIds + allAffected
        scope.launch {
            val res = io {
                cascadeChildIds.forEach { cid ->
                    api.updateIssueStatus(cid, newStatus, suppressRun = true)
                }
                api.updateIssueStatus(targetId, newStatus, suppressRun = suppressRun)
            }
            statusUpdatingIds = statusUpdatingIds - allAffected.toSet()
            res.onSuccess { updated ->
                if (updated.id == issueId) issue = updated
                if (flowDrawerBrief?.id == updated.id) flowDrawerBrief = updated
                io { WorkCache.setIssue(scopeKey, updated) }
                triggerReload()
                val msg = customToast ?: when {
                    cascadeChildIds.isNotEmpty() && newStatus == "done" ->
                        "总单及 ${cascadeChildIds.size} 个子任务已全部结清"
                    newStatus == "done" -> "已结单"
                    newStatus == "cancelled" -> "已取消任务"
                    suppressRun && newStatus == "in_progress" -> "已重新打开"
                    else -> "状态已改为「${WorkText.statusLabel(newStatus)}」"
                }
                AppState.showToast(msg)
            }.onFailure { e ->
                issue = prevIssue
                originChain = prevOriginChain
                children = prevChildren
                rootChildren = prevRootChildren
                flowDrawerBrief = prevFlowBrief
                flowDrawerChildren = prevFlowChildren
                prevIssue?.let { mutateCachedMissionStatus(listOf(it.id), it.status) }
                prevChildren.forEach { mutateCachedMissionStatus(listOf(it.id), it.status) }
                if (e is AuthExpired) onAuthExpired()
                else if (e !is WorkspaceAccessRevoked) AppState.showToast("修改状态失败：${e.message}", MicroToastIcon.INFO, danger = true)
            }
        }
    }
    val listState = remember(issueId) { androidx.compose.foundation.lazy.LazyListState() }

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

    DisposableEffect(issueId) {
        AppState.foregroundIssueId = issueId
        Notify.clearConversation(ctx, issueId = issueId)
        onDispose { if (AppState.foregroundIssueId == issueId) AppState.foregroundIssueId = null }
    }
    LaunchedEffect(AppState.appInForegroundState.value, issueId) {
        if (AppState.appInForegroundState.value && issueId.isNotEmpty()) {
            Notify.clearConversation(ctx, issueId = issueId)
        }
    }

    var showPhotoSheet by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        images = (images + uris).distinct().take(6)
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) images = (images + u).distinct().take(6)
        cameraUri = null
    }
    fun launchCamera() {
        runCatching {
            val dir = java.io.File(ctx.cacheDir, "files").apply { mkdirs() }
            val f = java.io.File(dir, "camera_${System.currentTimeMillis()}.jpg")
            val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            cameraUri = u
            takePhoto.launch(u)
        }.onFailure { AppState.showToast("无法打开相机", MicroToastIcon.INFO) }
    }

    val watchedTreeIds = remember(issueId, children, originChain, rootChildren) {
        buildSet {
            add(issueId)
            children.forEach { add(it.id) }
            originChain.forEach { add(it.id) }
            rootChildren.forEach { add(it.id) }
        }
    }
    val latestWatchedTreeIds by rememberUpdatedState(watchedTreeIds)

    // 订阅 WebSocket 实时事件：按事件类型分流唤醒（覆盖整棵任务树含子单，绝不漏掉子单动态）
    LaunchedEffect(issueId) {
        RealtimeClient.events.collect { ev ->
            if (ev.issueId.isNotEmpty() && ev.issueId !in latestWatchedTreeIds) return@collect
            val isSelf = ev.issueId.isEmpty() || ev.issueId == issueId
            when {
                ev.type == "ws:reconnected" -> {
                    forceIssueRefresh.set(true)
                    timelineTrigger.tryEmit(Unit)
                    activeTrigger.tryEmit(Unit)
                    childrenTrigger.tryEmit(Unit)
                }
                ev.type == "task:message" || ev.type == "task:progress" || ev.type == "task:usage" -> {
                    if (isSelf) liveMsgTrigger.tryEmit(Unit)
                }
                ev.type.startsWith("task:") -> {
                    if (isSelf) {
                        activeTrigger.tryEmit(Unit)
                        if (ev.type == "task:completed" || ev.type == "task:failed" || ev.type == "task:cancelled") {
                            forceIssueRefresh.set(true)
                            timelineTrigger.tryEmit(Unit)
                        }
                    } else {
                        childrenTrigger.tryEmit(Unit)
                    }
                }
                ev.type.startsWith("comment:") || ev.type.startsWith("activity:") ||
                    ev.type.startsWith("reaction:") || ev.type.startsWith("issue_reaction:") ||
                    ev.type.startsWith("issue:") -> {
                    if (ev.type.startsWith("issue:")) {
                        forceIssueRefresh.set(true)
                        childrenTrigger.tryEmit(Unit)
                    }
                    if (isSelf) {
                        timelineTrigger.tryEmit(Unit)
                        activeTrigger.tryEmit(Unit)
                    } else {
                        childrenTrigger.tryEmit(Unit)
                    }
                }
            }
        }
    }

    // 打开圆桌指挥室时，按需追溯主任务源头链、完整任务线与 Runtime（供识别每个 AI 模型大脑图标）
    LaunchedEffect(issueId, showRoundtable, issue?.parentIssueId) {
        if (!showRoundtable) return@LaunchedEffect
        io {
            if (AppState.allRuntimes().isEmpty()) {
                runCatching { api.runtimes() }
            }
            val pid = issue?.parentIssueId.orEmpty()
            if (pid.isNotEmpty()) {
                val chain = mutableListOf<IssueBrief>()
                var curParent = pid
                var depth = 0
                while (curParent.isNotEmpty() && depth++ < 3) {
                    val anc = runCatching { api.issue(curParent) }.getOrNull() ?: break
                    chain.add(anc)
                    curParent = anc.parentIssueId
                }
                val ordered = chain.asReversed()
                val rootKids = ordered.firstOrNull()?.let { root ->
                    runCatching { api.childIssues(root.id) }.getOrDefault(emptyList())
                }.orEmpty()
                ordered to rootKids
            } else {
                emptyList<IssueBrief>() to emptyList<ChildIssueBrief>()
            }
        }.onSuccess { (chain, kids) ->
            originChain = chain
            rootChildren = kids
        }
    }

    // 加载子任务并探测是否有活跃子任务正在执行（供流底轻露出、右侧边栏与圆桌指挥室展示）
    suspend fun refreshChildrenAndActive() {
        io { api.childIssues(issueId) }.onSuccess { list ->
            children = list
            val inProgChildren = list.filter { it.status == "in_progress" }.take(6)
            if (inProgChildren.isNotEmpty()) {
                val runningKids = coroutineScope {
                    inProgChildren.map { c ->
                        async(Dispatchers.IO) { c to api.activeIssueTask(c.id) }
                    }.awaitAll().mapNotNull { (c, t) -> t?.let { c to it } }
                }
                activeChildTasks = runningKids
            } else {
                activeChildTasks = emptyList()
            }
        }
    }

    LaunchedEffect(issueId, showDrawer, showRoundtable, activeTasks.size) {
        if (showDrawer || showRoundtable || children.isEmpty()) {
            refreshChildrenAndActive()
        }
    }

    LaunchedEffect(issueId) {
        childrenTrigger.collect {
            delay(250L)
            refreshChildrenAndActive()
        }
    }

    // 精确判断是否在最底部（reverseLayout 下以 index 0 的实际底端偏移为准，避免短尾项被划出就误判离开底部）
    val scrollDensity = LocalDensity.current
    val atBottomPx = remember(scrollDensity) { with(scrollDensity) { 56.dp.roundToPx() } }
    val showJumpPx = remember(scrollDensity) { with(scrollDensity) { 140.dp.roundToPx() } }
    val isAtBottom by remember(atBottomPx) {
        derivedStateOf {
            if (!listState.canScrollBackward) return@derivedStateOf true
            val info = listState.layoutInfo
            if (info.totalItemsCount == 0) return@derivedStateOf true
            val item0 = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return@derivedStateOf false
            (-item0.offset).coerceAtLeast(0) <= atBottomPx
        }
    }
    val showJumpBottom by remember(showJumpPx) {
        derivedStateOf {
            if (!listState.canScrollBackward) return@derivedStateOf false
            val info = listState.layoutInfo
            if (info.totalItemsCount == 0) return@derivedStateOf false
            val item0 = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return@derivedStateOf true
            (-item0.offset).coerceAtLeast(0) > showJumpPx
        }
    }
    LaunchedEffect(isAtBottom) {
        if (isAtBottom && unreadNewIds.isNotEmpty()) unreadNewIds = emptyList()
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

    // 进入任务详情页即无条件向服务端同步已读；若从脉络页跨单点了输入，只自动聚焦并唤起键盘，不预先填入 @对象
    LaunchedEffect(issueId) {
        val unreadIds = WorkCache.items.filter { !it.read && it.issueId == issueId }.map { it.id }
        val allIds = WorkCache.items.filter { it.issueId == issueId }.map { it.id }
        WorkCache.markReadLocally(scopeKey, issueId, allIds)
        io { api.markIssueInboxRead(issueId, unreadIds) }
        if (staleBareDraftCleared) {
            io { LocalStore.saveDraft(scopeKey, "issue:$issueId", "") }
        }
        if (MissionWhisperBridge.consumeFocusOnly(issueId)) {
            delay(180L)
            focusAndShowKeyboard()
        }
    }

    val fetchingFinishedTaskIds = remember(issueId) { java.util.Collections.synchronizedSet(HashSet<String>()) }
    fun captureFinishedTask(prev: PendingTask, msgsForPrev: List<TaskMsg>) {
        val elapsed = parseEpochMs(prev.createdAt)?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
        val nodes = extractThinkingNodes(msgsForPrev)
        if (nodes.isNotEmpty()) {
            WorkCache.saveFinishedTaskThinking(issueId, prev.chatSessionId, prev.taskId, nodes, elapsed)
        }
        // 结单时始终补拉一次尾段 taskMessages，确保后台唤醒后的全部前置旁白完整入账
        if (prev.taskId.isNotEmpty() && fetchingFinishedTaskIds.add(prev.taskId)) {
            scope.launch {
                try {
                    val since = msgsForPrev.lastOrNull()?.seq ?: 0
                    val tail = io { api.taskMessages(prev.taskId, since) }.getOrNull().orEmpty()
                    val complete = (msgsForPrev + tail).associateBy { it.seq }.values.sortedBy { it.seq }
                    if (complete.isNotEmpty()) {
                        WorkCache.saveFinishedTaskThinking(
                            issueId = issueId,
                            agentId = prev.chatSessionId,
                            taskId = prev.taskId,
                            nodes = extractThinkingNodes(complete),
                            elapsedMs = elapsed,
                            preToolNarrations = extractPreToolNarrations(complete),
                            tokPerSec = extractSettledTokPerSec(complete),
                            breakdown = extractTaskTimingBreakdown(complete, elapsed),
                        )
                    }
                } finally {
                    fetchingFinishedTaskIds.remove(prev.taskId)
                }
            }
        }
    }

    // 主同步循环：并行拉取任务信息、时间线与运行态，WS 信号只排队唤醒、绝不取消在途请求
    LaunchedEffect(issueId, AppState.resumeTick.intValue) {
        val activeIssueId = issueId
        var round = 0
        var lastTail = entries.lastOrNull()?.id.orEmpty()
        while (true) {
            val fetched = runCatching {
                coroutineScope {
                    val prepDef = async(Dispatchers.IO) {
                        if (AppState.members.isEmpty()) {
                            val cachedMembers = LocalStore.loadMembers(scopeKey)
                            if (cachedMembers.isNotEmpty()) AppState.updateMembers(cachedMembers)
                        }
                        if (AppState.allAgents().isEmpty()) {
                            val cachedAgents = LocalStore.loadAgents(scopeKey)
                            if (cachedAgents.isNotEmpty()) AppState.updateAgents(cachedAgents)
                        }
                        runCatching { api.agents(force = false) }.onSuccess { a ->
                            if (a.isNotEmpty()) LocalStore.saveAgents(scopeKey, a)
                        }
                        runCatching { api.archivedAgents(force = false) }
                        runCatching { api.squads(force = false) }
                        runCatching { api.members() }.onSuccess { m ->
                            if (m.isNotEmpty()) LocalStore.saveMembers(scopeKey, m)
                        }
                    }
                    val needIssueRefresh = round % 2 == 0 || issue == null || forceIssueRefresh.getAndSet(false)
                    val issDef = async(Dispatchers.IO) {
                        if (needIssueRefresh) api.issue(issueId) else issue
                    }
                    val tlDef = async(Dispatchers.IO) { api.timeline(issueId) }
                    val actDef = async(Dispatchers.IO) { api.activeIssueTasks(issueId) }
                    prepDef.await()
                    Triple(issDef.await(), tlDef.await(), actDef.await())
                }
            }
            fetched.onSuccess { (iss, tl, nextActs) ->
                if (iss != null && iss != issue) {
                    issue = iss
                    WorkCache.setIssue(scopeKey, iss)
                }
                if (iss != null) {
                    WorkCache.setInProgress(issueId, iss.status == "in_progress")
                }
                val tail = tl.lastOrNull()?.id.orEmpty()
                val curAtBottom = isAtBottom
                // 记录刚结束任务的思考节点与前置旁白，待新评论落地立即挂载与精准剥离
                val nextIds = nextActs.map { it.taskId }.toSet()
                for (prev in activeTasks) {
                    if (prev.taskId !in nextIds) {
                        captureFinishedTask(prev, liveMsgsByTask[prev.taskId].orEmpty())
                    }
                }
                var newAgentCommentArrived = false
                if (tl != entries) {
                    val prevIds = entries.map { it.id }.toSet()
                    val newAgentComments = tl.filter { it.id !in prevIds && it.kind == "comment" && it.actorType == "agent" }
                    newAgentCommentArrived = newAgentComments.isNotEmpty()
                    newAgentComments.forEach { WorkCache.bindFinishedThinkingToComment(issueId, it) }
                    entries = tl
                    WorkCache.setTimeline(scopeKey, issueId, tl)
                    WorkCache.recordTimelinePreview(issueId, tl)
                }
                if (pendingLocalComment != null && tl.any {
                        it.kind == "comment" && it.actorType == "member" && it.actorId == myId &&
                            it.content.trim() == pendingLocalComment?.content?.trim()
                    }
                ) {
                    pendingLocalComment = null
                }
                if (nextIds != activeTasks.map { it.taskId }.toSet()) {
                    liveMsgsByTask = liveMsgsByTask.filterKeys { it in nextIds }
                    liveLastEventMsByTask = liveLastEventMsByTask.filterKeys { it in nextIds }
                }
                activeTasks = nextActs
                WorkCache.setActiveTasks(issueId, nextActs)
                if (nextActs.isNotEmpty()) {
                    expectActiveUntilMs = 0L
                    if (newAgentCommentArrived) {
                        // 新评论已落地但运行态接口可能慢半拍才清理：1.2s 后补查一次运行态及时收口转圈
                        launch {
                            delay(1_200L)
                            activeTrigger.tryEmit(Unit)
                        }
                    }
                }
                if (tail != lastTail) {
                    val unreadIds = WorkCache.items.filter { !it.read && it.issueId == issueId }.map { it.id }
                    WorkCache.markReadLocally(scopeKey, issueId, WorkCache.items.filter { it.issueId == issueId }.map { it.id })
                    io { api.markIssueInboxRead(issueId, unreadIds) }
                    if (lastTail.isNotEmpty()) {
                        val lastEntry = tl.lastOrNull()
                        if (lastEntry != null && lastEntry.kind == "comment" && !lastEntry.deleted &&
                            !(lastEntry.actorType == "member" && myId.isNotEmpty() && lastEntry.actorId == myId)
                        ) {
                            val actorName = WorkText.actorName(lastEntry.actorType, lastEntry.actorId, lastEntry.actorName).ifBlank { "工作动态" }
                            val actorAv = WorkText.actorAvatar(lastEntry.actorType, lastEntry.actorId).orEmpty()
                            val issTitle = listOf(issue?.identifier.orEmpty(), issue?.title.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
                            runCatching {
                                ApkAutoUpdater.enqueueFromNewMessage(
                                    ctx = ctx,
                                    api = api,
                                    msgUniqueKey = "work_tl:$issueId:${lastEntry.id}",
                                    rawContent = lastEntry.content,
                                    atts = lastEntry.atts,
                                    source = ApkAutoUpdateSource.Work(
                                        issueId = issueId,
                                        issueTitle = issTitle,
                                        senderName = actorName,
                                        avatarUrl = actorAv,
                                        originalDigest = Notify.cleanSummary(
                                            if (lastEntry.actorType == "agent") {
                                                cleanAssistantReplyText(lastEntry.content, WorkCache.getCommentPreToolNarrations(lastEntry.id))
                                            } else lastEntry.content,
                                            false,
                                            0
                                        ),
                                    )
                                )
                            }
                        }
                        if (curAtBottom) {
                            scope.launch {
                                if (issueId == activeIssueId) {
                                    delay(40)
                                    try {
                                        withTimeoutOrNull(1_200) { listState.animateScrollToItem(0) }
                                    } catch (ce: CancellationException) {
                                        if (!currentCoroutineContext().isActive) throw ce
                                    }
                                }
                            }
                        } else {
                            val prevIdx = tl.indexOfLast { it.id == lastTail }
                            val newlyAdded = (if (prevIdx >= 0) tl.drop(prevIdx + 1) else emptyList())
                                .filter { it.kind == "comment" && !it.deleted && !(it.actorType == "member" && it.actorId == myId) }
                            if (newlyAdded.isNotEmpty()) {
                                unreadNewIds = (unreadNewIds + newlyAdded.map { it.id }).distinct()
                            }
                        }
                    }
                    lastTail = tail
                }
                error = ""
            }.onFailure { e ->
                if (e is AuthExpired) { onAuthExpired(); return@LaunchedEffect }
                if (e is WorkspaceAccessRevoked) return@LaunchedEffect
                error = e.message ?: "加载失败"
            }
            loading = false
            round++
            val nextDelay = when {
                activeTasks.isNotEmpty() || sending -> 6_000L
                RealtimeClient.connected.value -> 25_000L
                else -> 8_000L
            }
            if (awaitSignalOrForegroundPause(timelineTrigger, nextDelay)) {
                forceIssueRefresh.set(true)
                delay(180L)
            }
        }
    }

    // 独立运行态快查循环：发送评论或收到 task:* 事件后秒级探明运行态（支持多智能体并行），不被大 timeline 拖慢
    LaunchedEffect(issueId, AppState.resumeTick.intValue) {
        var activeFailStreak = 0
        while (true) {
            val now = System.currentTimeMillis()
            val delayMs = when {
                activeTasks.isEmpty() && now < expectActiveUntilMs -> 1_200L
                activeTasks.isNotEmpty() -> if (RealtimeClient.connected.value) 10_000L else 4_000L
                RealtimeClient.connected.value -> 30_000L
                else -> 12_000L
            }
            val wokeBySignal = awaitSignalOrForegroundPause(activeTrigger, delayMs)
            if (wokeBySignal) delay(120L)
            val prevActs = activeTasks
            val res = io { api.activeIssueTasksStrict(issueId) }
            val nextActs = if (res.isSuccess) {
                activeFailStreak = 0
                res.getOrThrow()
            } else {
                activeFailStreak++
                // 单次瞬断保留 prevActs 防闪跳；连续 2 次探活失败则不再无限保留旧缓存假转圈
                if (activeFailStreak >= 2) emptyList() else prevActs
            }
            val nextIds = nextActs.map { it.taskId }.toSet()
            var anyFinished = false
            for (prev in prevActs) {
                if (prev.taskId !in nextIds) {
                    anyFinished = true
                    captureFinishedTask(prev, liveMsgsByTask[prev.taskId].orEmpty())
                }
            }
            if (nextIds != prevActs.map { it.taskId }.toSet()) {
                liveMsgsByTask = liveMsgsByTask.filterKeys { it in nextIds }
            }
            activeTasks = nextActs
            WorkCache.setActiveTasks(issueId, nextActs)
            if (nextActs.isNotEmpty()) {
                expectActiveUntilMs = 0L
            }
            if (anyFinished) {
                // 刚有任务从运行中结束：立刻拉一次时间线拿最终回复并绑定思考节点
                timelineTrigger.tryEmit(Unit)
            }
        }
    }

    // 独立思考进度增量循环：并发拉取本任务上所有运行中智能体的 taskMessages，高频 task:message 在此消化
    val activeTaskIdsKey = remember(activeTasks) { activeTasks.map { it.taskId } }
    LaunchedEffect(activeTaskIdsKey, AppState.resumeTick.intValue) {
        if (activeTaskIdsKey.isEmpty()) return@LaunchedEffect
        while (true) {
            val tasksSnapshot = activeTasks
            if (tasksSnapshot.isEmpty()) break
            val updates = coroutineScope {
                tasksSnapshot.map { task ->
                    async(Dispatchers.IO) {
                        val existing = liveMsgsByTask[task.taskId].orEmpty()
                        val since = existing.lastOrNull()?.seq ?: 0
                        val delta = runCatching { api.taskMessages(task.taskId, since) }.getOrNull().orEmpty()
                        task to delta
                    }
                }.awaitAll()
            }
            val nextMap = liveMsgsByTask.toMutableMap()
            val nextEventMs = liveLastEventMsByTask.toMutableMap()
            var changed = false
            var eventMsChanged = false
            val nowLocal = System.currentTimeMillis()
            for ((task, delta) in updates) {
                val existingList = nextMap[task.taskId].orEmpty()
                val merged = if (delta.isNotEmpty()) {
                    ((existingList) + delta).associateBy { it.seq }.values.sortedBy { it.seq }
                } else {
                    existingList
                }
                if (merged.size > existingList.size) {
                    changed = true
                    nextMap[task.taskId] = merged
                    val ts = if (existingList.isEmpty()) {
                        val srvMs = merged.asReversed().firstNotNullOfOrNull { parseEpochMs(it.createdAt) }
                        if (srvMs != null && srvMs in (nowLocal - 10 * 60_000L)..nowLocal) srvMs else nowLocal
                    } else {
                        nowLocal
                    }
                    nextEventMs[task.taskId] = ts
                    eventMsChanged = true
                }
                val digest = extractThinkingDigest(task, merged, lastEventLocalMs = nextEventMs[task.taskId])
                WorkCache.setLiveStep(task.taskId, liveStepHeadline(digest))
            }
            if (changed) liveMsgsByTask = nextMap
            if (eventMsChanged) liveLastEventMsByTask = nextEventMs
            val delayMs = if (RealtimeClient.connected.value) 3_200L else 2_000L
            if (awaitSignalOrForegroundPause(liveMsgTrigger, delayMs)) {
                delay(380L)
            }
        }
    }

    val iss = issue
    val agentsVer = AppState.agentsVersion.intValue
    val squadsVer = AppState.squadsVersion.intValue
    val assigneeAgent = remember(iss, agentsVer) {
        iss?.takeIf { it.assigneeType == "agent" }?.let { AppState.agent(it.assigneeId) }
    }
    val assigneeSquad = remember(iss, squadsVer) {
        iss?.takeIf { it.assigneeType == "squad" }?.let { AppState.squad(it.assigneeId) }
    }
    val runningAgentId = active?.chatSessionId.orEmpty().ifEmpty { assigneeAgent?.id ?: assigneeSquad?.leaderId.orEmpty() }
    val runningAgent = runningAgentId.takeIf { it.isNotEmpty() }?.let { AppState.agent(it) } ?: assigneeAgent
    val runningAgentName = runningAgent?.name ?: assigneeSquad?.name ?: "智能体"
    val allWithLocal = remember(entries, pendingLocalComment) {
        val loc = pendingLocalComment
        if (loc != null) entries + loc else entries
    }
    val byId = remember(allWithLocal) { allWithLocal.associateBy { it.id } }
    // 回复引用展示：若 parentId 本身就是子回复（精确 reply-to-reply），直接引用该条；
    // 旧版被折叠到首条的回复则按讨论内最近一条智能体/同事消息智能还原。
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
                val directParent = byId[c.parentId]
                val pick = if (directParent != null && directParent.parentId.isNotEmpty()) {
                    directParent
                } else {
                    val lastOwn = prior.indexOfLast { it.actorType == c.actorType && it.actorId == c.actorId }
                    val others = prior.drop(lastOwn + 1)
                    val mentionMe = if (c.actorId.isNotEmpty()) others.lastOrNull { it.content.contains("/${c.actorId})") } else null
                    mentionMe ?: others.lastOrNull() ?: directParent
                }
                if (pick != null) result[c.id] = pick
            }
            prior += c
        }
        result
    }
    val visibleEntries = remember(allWithLocal, visibleLimit) {
        if (allWithLocal.size > visibleLimit) allWithLocal.takeLast(visibleLimit) else allWithLocal
    }

    // 参与者聚合（负责人优先，其次时间线里发过言的人/智能体/小队；展示用全量，可 @ 智能体按权限过滤）
    val invocableAgents = remember(agentsVer) { AppState.invocableAgents() }
    val invocableSquads = remember(squadsVer, agentsVer) { AppState.invocableSquads() }
    val membersVer = AppState.membersVersion.intValue
    val allWorkspaceMembers = remember(membersVer) { AppState.members.values.toList() }
    val participants = remember(iss, entries, agentsVer, squadsVer, allWorkspaceMembers.size) {
        val list = mutableListOf<MentionTarget>()
        val seen = HashSet<String>()
        fun add(type: String, id: String, fallbackName: String = "", fallbackAvatar: String = "") {
            if (id.isEmpty() || type !in setOf("agent", "squad", "member")) return
            val key = "$type:$id"
            if (!seen.add(key)) return
            val name = WorkText.actorName(type, id, fallbackName)
            val avatar = WorkText.actorAvatar(type, id, fallbackAvatar)
            list.add(MentionTarget(type, id, name, avatar))
        }
        iss?.let { if (it.assigneeId.isNotEmpty()) add(it.assigneeType, it.assigneeId) }
        entries.asReversed().forEach { e -> add(e.actorType, e.actorId, e.actorName, e.actorAvatar) }
        iss?.let { if (it.creatorId.isNotEmpty()) add(it.creatorType, it.creatorId) }
        list
    }

    // 协议解析全量目标表（包含所有智能体/小队/同事），确保手打或选中任意 @对象 都能转为 mention:// 协议，
    // 防止因解析漏掉而被服务端退化为触发任务负责人（@面板仍只展示可调用对象）
    val allAgentsSnapshot = remember(agentsVer) { AppState.allAgents() }
    val allSquadsSnapshot = remember(squadsVer) { AppState.allSquads() }
    val allKnownTargets = remember(allAgentsSnapshot, allSquadsSnapshot, allWorkspaceMembers, participants) {
        val map = LinkedHashMap<String, MentionTarget>()
        participants.forEach { map["${it.type}:${it.id}"] = it }
        allAgentsSnapshot.forEach {
            val isOff = !it.runtimeBound || it.status.equals("offline", ignoreCase = true)
            map.putIfAbsent("agent:${it.id}", MentionTarget("agent", it.id, it.name, it.avatarUrl, offline = isOff))
        }
        allSquadsSnapshot.forEach {
            map.putIfAbsent("squad:${it.id}", MentionTarget("squad", it.id, it.name, it.avatarUrl))
        }
        allWorkspaceMembers.forEach { map.putIfAbsent("member:${it.userId}", MentionTarget("member", it.userId, it.name, it.avatarUrl)) }
        map.values.toList()
    }
    val knownTargetNames = remember(allKnownTargets) {
        allKnownTargets.map { it.name } + listOf("all", "所有人")
    }
    LaunchedEffect(issueId, knownTargetNames) {
        if (!userEditedInput && inputField.text.isNotEmpty() && isBareMentionOnlyText(inputField.text, knownTargetNames)) {
            inputField = TextFieldValue("")
            io { LocalStore.saveDraft(scopeKey, "issue:$issueId", "") }
        }
    }

    // 自动防抖保存草稿（不保存无正文的裸 @对象）
    LaunchedEffect(issueId, input, knownTargetNames) {
        delay(350)
        val persisted = if (isBareMentionOnlyText(input, knownTargetNames)) "" else input
        io { LocalStore.saveDraft(scopeKey, "issue:$issueId", persisted) }
    }

    val cursorPos = inputField.selection.start.coerceIn(0, input.length)
    val rawAtQuery = remember(input, cursorPos, knownTargetNames) {
        trailingAtQuery(input.substring(0, cursorPos), knownTargetNames)
    }
    val atQuery = if (dismissedAtInput == input) null else rawAtQuery
    val mentionPanelOpen = showMentionPicker || atQuery != null

    // 草稿与服务端 trigger-preview 联动：与发送共用同一套协议转换，所见即所得
    val previewResolvedContent = remember(input, pickedMentions, allKnownTargets) {
        resolveMentionsForProtocol(input.trim(), pickedMentions, allKnownTargets)
    }
    val previewSignature = remember(previewResolvedContent, images.isNotEmpty(), replyTo?.id) {
        commentPreviewSignature(previewResolvedContent, images.isNotEmpty(), replyTo?.id)
    }
    LaunchedEffect(issueId, replyTo?.id) {
        suppressedAgentIds = emptySet()
        triggerPreview = CommentTriggerPreview()
    }
    LaunchedEffect(issueId, previewSignature, active?.taskId, iss?.assigneeId, iss?.assigneeType) {
        if (previewSignature == "empty" || previewSignature.startsWith("note|")) {
            triggerPreview = CommentTriggerPreview()
            return@LaunchedEffect
        }
        delay(260L)
        val contentForPreview = previewResolvedContent.ifEmpty { "（见图片）" }
        val res = io { api.previewCommentTriggers(issueId, contentForPreview, replyTo?.id) }.getOrNull()
        if (res != null) {
            triggerPreview = res
        }
    }

    fun insertMention(target: MentionTarget) {
        userEditedInput = true
        val curText = inputField.text
        val start = inputField.selection.start.coerceIn(0, curText.length)
        val end = inputField.selection.end.coerceIn(start, curText.length)
        val before = curText.substring(0, start)
        val after = curText.substring(end)
        val q = trailingAtQuery(before, knownTargetNames)
        val inserted = "@${target.name} "
        val (newBefore, newText) = if (q != null) {
            val cut = before.lastIndexOf('@').coerceAtLeast(0)
            val prefix = before.substring(0, cut) + inserted
            prefix to (prefix + after)
        } else {
            val sep = if (before.isNotEmpty() && !before.endsWith(" ") && !before.endsWith("\n")) " " else ""
            val prefix = before + sep + inserted
            prefix to (prefix + after)
        }
        inputField = TextFieldValue(newText, TextRange(newBefore.length))
        pickedMentions = pickedMentions + (target.name to target)
        showMentionPicker = false
        dismissedAtInput = null
    }

    /** 工作页专属待决策回填：点选某位智能体评论的选项时，自动回填文案、挂回复引用并自动 @该智能体触发精准唤醒。 */
    fun fillDecisionReply(comment: TimelineEntry, chosenText: String) {
        val clean = chosenText.trim()
        if (clean.isEmpty()) return
        userEditedInput = true
        replyTo = comment
        val authorName = WorkText.actorName(comment.actorType, comment.actorId, comment.actorName)
        val authorAvatar = WorkText.actorAvatar(comment.actorType, comment.actorId, comment.actorAvatar)
        val shouldMention = comment.actorType == "agent" &&
            comment.actorId.isNotEmpty() &&
            AppState.canInvokeAgent(comment.actorId) &&
            !clean.contains("@$authorName")
        val finalText = if (shouldMention) {
            val target = MentionTarget("agent", comment.actorId, authorName, authorAvatar)
            pickedMentions = pickedMentions + (authorName to target)
            "@$authorName $clean"
        } else {
            clean
        }
        inputField = TextFieldValue(finalText, TextRange(finalText.length))
        showMentionPicker = false
        dismissedAtInput = null
        AppState.showToast(if (shouldMention) "已填入并 @${foldDisplayName(authorName, 10)}" else "已填入回复")
    }

    fun openWorkDeck() {
        dismissKeyboard()
        workDeckOpen = true
        scope.launch {
            workDeckProgress.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 420f))
        }
    }

    fun closeWorkDeck() {
        workDeckOpen = false
        workDeckDragging = false
        scope.launch {
            workDeckProgress.animateTo(0f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
        }
    }

    // 返回键优先级：三级正序闭环（右侧抽屉 → 全局脉络 → 子单对话 → 工作列表）
    BackHandler(onBack = {
        dismissKeyboard()
        when {
            showDrawer -> showDrawer = false
            showRoundtable -> {
                if (directRootMode) onBack() else showRoundtable = false
            }
            workDeckOpen || workDeckProgress.value > 0.05f -> closeWorkDeck()
            mentionPanelOpen -> {
                showMentionPicker = false
                dismissedAtInput = input
            }
            replyTo != null -> replyTo = null
            returnFlowSpecState != null -> {
                val spec = returnFlowSpecState!!
                initialFlowFocusKey = spec.focusNodeKey
                if (spec.fromDirectRootMode) directRootMode = true
                returnFlowSpecState = null
                showRoundtable = true
            }
            else -> onBack()
        }
    })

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
    var showTopOriginSheet by remember(issueId) { mutableStateOf(false) }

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
                triggerReload()
            }.onFailure { e ->
                entries = prev
                WorkCache.setTimeline(scopeKey, issueId, prev)
                if (e is AuthExpired) onAuthExpired()
                else if (e !is WorkspaceAccessRevoked) AppState.showToast("表情回应失败：${e.message}", MicroToastIcon.INFO, danger = true)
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
                triggerReload()
            }.onFailure { e ->
                issue = prev
                WorkCache.setIssue(scopeKey, prev)
                if (e is AuthExpired) onAuthExpired()
                else if (e !is WorkspaceAccessRevoked) AppState.showToast("表情回应失败：${e.message}", MicroToastIcon.INFO, danger = true)
            }
        }
    }

    val deckP = workDeckProgress.value.coerceIn(0f, 1f)
    val rtDepthP by animateFloatAsState(
        targetValue = if (showRoundtable && !directRootMode) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 360f),
        label = "rt_recess"
    )
    val recessP = maxOf(deckP, rtDepthP * 0.72f)
    val workBackdrop = rememberLiquidGlassBackdrop()
    val workDensity = LocalDensity.current
    var workTopBarPx by remember { mutableIntStateOf(with(workDensity) { 92.dp.roundToPx() }) }
    var workBottomBarPx by remember { mutableIntStateOf(with(workDensity) { 86.dp.roundToPx() }) }
    val workTopBarDp = with(workDensity) { workTopBarPx.toDp() }
    val workBottomBarDp = with(workDensity) { workBottomBarPx.toDp() }
    val workGlassTick = { listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset }
    val workGlassVer = allWithLocal.size * 31 + activeTasks.size * 7 + (if (pendingLocalComment != null) 13 else 0) +
        (liveMsgsByTask.values.flatten().lastOrNull()?.content?.length ?: 0)
    val liveHeaderCount = activeTasks.size + (if (activeChildTasks.isNotEmpty()) 1 else 0)
    var prevLiveHeaderCount by remember(issueId) { mutableIntStateOf(liveHeaderCount) }
    LaunchedEffect(liveHeaderCount) {
        val grew = liveHeaderCount > prevLiveHeaderCount
        val delta = (liveHeaderCount - prevLiveHeaderCount).coerceAtLeast(0)
        prevLiveHeaderCount = liveHeaderCount
        if (grew && !listState.isScrollInProgress &&
            listState.firstVisibleItemIndex <= delta + 1 &&
            listState.firstVisibleItemScrollOffset <= showJumpPx
        ) {
            try {
                listState.scrollToItem(0, 0)
            } catch (ce: CancellationException) {
                if (!currentCoroutineContext().isActive) throw ce
            }
        }
    }
    val workChapters = remember(allWithLocal, myId) {
        buildWorkChapters(allWithLocal, myId)
    }
    val currentWorkChapterIdx by remember(workChapters, allWithLocal.size, liveHeaderCount) {
        derivedStateOf {
            if (workChapters.isEmpty() || allWithLocal.isEmpty()) 0
            else {
                val maxVisIdx = listState.layoutInfo.visibleItemsInfo
                    .map { it.index - liveHeaderCount }
                    .filter { it in 0 until visibleEntries.size }
                    .maxOrNull() ?: (listState.firstVisibleItemIndex - liveHeaderCount).coerceAtLeast(0)
                val topAllIdx = (allWithLocal.lastIndex - maxVisIdx).coerceIn(0, allWithLocal.lastIndex)
                val hit = workChapters.indexOfLast { it.targetIndex <= topAllIdx }
                if (hit >= 0) hit else 0
            }
        }
    }
    val unreadEntries = remember(unreadNewIds, allWithLocal) {
        if (unreadNewIds.isEmpty()) emptyList()
        else {
            val idSet = unreadNewIds.toSet()
            allWithLocal.filter { it.id in idSet }
        }
    }
    val hasUnreadNew = unreadEntries.isNotEmpty()
    val hasMentionUnread = remember(unreadEntries, myId) {
        myId.isNotEmpty() && unreadEntries.any { it.content.contains("mention://member/$myId") }
    }
    val unreadAuthors = remember(unreadEntries) {
        val out = mutableListOf<Pair<String, String?>>()
        val seen = HashSet<String>()
        unreadEntries.forEach { e ->
            val k = "${e.actorType}:${e.actorId}"
            if (seen.add(k)) {
                out.add(WorkText.actorName(e.actorType, e.actorId, e.actorName) to WorkText.actorAvatar(e.actorType, e.actorId, e.actorAvatar))
            }
        }
        out.take(2)
    }
    val botView = LocalView.current
    val topMarginPx = remember(workDensity) { with(workDensity) { 12.dp.roundToPx() } }
    val showBtn = (showJumpBottom || hasUnreadNew) && allWithLocal.isNotEmpty()
    val workCanScroll by remember(allWithLocal.size, visibleLimit) {
        derivedStateOf {
            allWithLocal.size > visibleLimit ||
                listState.canScrollForward || listState.canScrollBackward
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (recessP > 0.004f || workDeckOpen || (showRoundtable && !directRootMode)) Color(0xFF141720) else Brand.CanvasWork)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (recessP > 0.003f || workDeckDragging) {
                        val sc = 1f - recessP * 0.065f
                        scaleX = sc
                        scaleY = sc
                        translationY = -recessP * 12f
                        val r = (24f * recessP).dp.toPx()
                        shape = RoundedCornerShape(r)
                        clip = true
                    }
                }
                .background(Brand.CanvasWork)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Layer 0：底层通栏群聊时间线（内部铺实色画布底，杜绝普通文字区域透明度为 0 引起的锐字穿透重影）
            Box(
                Modifier
                    .fillMaxSize()
                    .liquidGlassBackdropSource(workBackdrop, Brand.CanvasWork)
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
                                if (showMentionPicker || atQuery != null) {
                                    showMentionPicker = false
                                    dismissedAtInput = input
                                }
                            }
                        }
                    }
            ) {
                val showIssueSkeleton = rememberSmoothLoadingVisible(loading && allWithLocal.isEmpty())
                when {
                    loading && allWithLocal.isEmpty() -> {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showIssueSkeleton,
                            enter = fadeIn(tween(120)),
                            exit = fadeOut(tween(150)),
                            modifier = Modifier.fillMaxSize().padding(top = workTopBarDp, bottom = workBottomBarDp)
                        ) {
                            ChatSyncSkeleton()
                        }
                    }
                    allWithLocal.isEmpty() && error.isNotEmpty() -> Column(
                        Modifier.fillMaxSize().padding(top = workTopBarDp, bottom = workBottomBarDp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("加载失败", color = Brand.InkSoft, fontSize = 14.sp)
                        Text(error.take(80), color = Brand.Subtle, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 30.dp, vertical = 4.dp))
                        TextButton(onClick = { loading = true; triggerReload() }) { Text("重试", color = Brand.Navy) }
                    }
                    else -> {
                        DisableFocusAutoScroll {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().nestedScroll(dismissOnScroll),
                                reverseLayout = true,
                                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = workTopBarDp + 10.dp, bottom = workBottomBarDp + 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                            // 对话流最底端（reverseLayout 顶部项）：实时运行中思考与工具步骤 + 吐字预览（支持多智能体并行）
                            if (activeTasks.isNotEmpty()) {
                                items(activeTasks.asReversed(), key = { "live_task_${it.taskId}" }) { t ->
                                    val taskMsgs = liveMsgsByTask[t.taskId].orEmpty()
                                    val taskLastMs = liveLastEventMsByTask[t.taskId]
                                    val digest = remember(t, taskMsgs, taskLastMs) {
                                        extractThinkingDigest(t, taskMsgs, lastEventLocalMs = taskLastMs)
                                    }
                                    val taskAgentId = t.chatSessionId.ifEmpty { assigneeAgent?.id ?: assigneeSquad?.leaderId.orEmpty() }
                                    val taskAgent = remember(taskAgentId, agentsVer) {
                                        taskAgentId.takeIf { it.isNotEmpty() }?.let { AppState.agent(it) } ?: assigneeAgent
                                    }
                                    val taskAgentName = taskAgent?.name ?: assigneeSquad?.name ?: "智能体"
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        LiveThinkingBlock(
                                            pendingTask = t,
                                            digest = digest,
                                            leadingAvatar = {
                                                if (taskAgent != null) {
                                                    AgentAvatar(taskAgent, fallbackName = taskAgentName, size = 19.dp)
                                                } else if (assigneeSquad != null) {
                                                    ActorAvatar("squad", assigneeSquad.id, taskAgentName, assigneeSquad.avatarUrl, size = 19.dp)
                                                } else {
                                                    Avatar(taskAgentName, null, size = 19.dp)
                                                }
                                            },
                                            showStreamingPreview = true
                                        )
                                    }
                                }
                            }
                            // 活跃子任务快捷露出：一眼可见哪个子任务正在跑，点击直达子任务
                            if (activeChildTasks.isNotEmpty()) {
                                item(key = "live_children_bar") {
                                    val (firstChild, firstTask) = activeChildTasks.first()
                                    val childStep = WorkCache.liveStepByTaskId[firstTask.taskId]
                                    val childTitle = if (activeChildTasks.size > 1) {
                                        "${activeChildTasks.size} 个子任务进行中 · ${firstChild.title}"
                                    } else {
                                        "子任务进行中 · ${firstChild.title}" + (childStep?.let { " · $it" } ?: "")
                                    }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(Color.White)
                                            .border(0.6.dp, Color(0xFFE4E8F3), RoundedCornerShape(11.dp))
                                            .clickable {
                                                dismissKeyboard()
                                                onOpenChild(firstChild.id, firstChild.title, firstChild.identifier)
                                            }
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        MiniIndigoSpinner(12.dp)
                                        Text(
                                            childTitle,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Brand.Navy,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AppIcons.ChevronRight(Brand.Subtle, 14.dp)
                                    }
                                }
                            }
                            items(visibleEntries.asReversed(), key = { it.id }) { e ->
                                if (e.kind == "comment") {
                                    val isLocalPending = e.id.startsWith("local_pending_")
                                    val isFlash = flashEntryId == e.id
                                    val commentThinking = if (e.actorType == "agent") WorkCache.getCommentThinking(e.id) else null
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (isFlash) Modifier
                                                    .background(Color(0x162B5CE6), RoundedCornerShape(14.dp))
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
                                            smartDigest = smartDigest,
                                            thinkingSummary = commentThinking,
                                            onFillDecision = if (!isLocalPending && e.actorType == "agent") {
                                                { chosen -> fillDecisionReply(e, chosen) }
                                            } else null,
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
                                    // 弱化系统状态类记录：清晰可读但不抢正文焦点（任务初始目标与分享内容已统一归口至流首「任务源头卡」）
                                    Text(
                                        "${WorkText.activityText(e)} · ${timeLabel(e.createdAt)}",
                                        style = TextStyle(
                                            fontSize = 11.sp,
                                            color = Brand.Muted,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                    )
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
                            } else if (iss != null && iss.description.isNotBlank()) {
                                // 方案 B：固定作为消息流最开端的第 0 条「任务源头卡」（reverseLayout 尾项即视觉最顶部，展开走 78% 抽屉零高度抖动）
                                item(key = "task_origin_card_${iss.id}") {
                                    TaskOriginStreamCard(
                                        api = api,
                                        iss = iss,
                                        myId = myId,
                                        atts = allAttachments,
                                        onToggleReaction = { emoji -> toggleIssueReaction(emoji) },
                                        onOpenEmojiPicker = { dismissKeyboard(); emojiPickerTarget = "issue" },
                                        onBeforeOpenSheet = { dismissKeyboard() },
                                    )
                                }
                            }
                            }
                        }
                        if (!loading && allWithLocal.isEmpty() && activeTasks.isEmpty() && activeChildTasks.isEmpty() && (iss == null || iss.description.isBlank())) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("暂无讨论消息", fontSize = 13.sp, color = Brand.Subtle, modifier = Modifier.padding(bottom = 48.dp))
                            }
                        }

                        // 用户滑到未读新卡进入视口时自动消掉对应计数（按 item key 匹配，避免新消息前置导致索引偏移误消）
                        LaunchedEffect(listState, unreadNewIds) {
                            if (unreadNewIds.isEmpty()) return@LaunchedEffect
                            snapshotFlow {
                                listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet()
                            }.collect { visKeys ->
                                if (visKeys.isEmpty() || unreadNewIds.isEmpty()) return@collect
                                val remaining = unreadNewIds.filterNot { it in visKeys }
                                if (remaining.size != unreadNewIds.size) unreadNewIds = remaining
                            }
                        }
                    }
                }
            }

            // 右侧目录细条（Layer 0 之上的兄弟节点，避免与顶/底液态玻璃栏重叠）
            if (!(loading && allWithLocal.isEmpty()) && !(allWithLocal.isEmpty() && error.isNotEmpty())) {
                Box(Modifier.fillMaxSize().padding(top = workTopBarDp, bottom = workBottomBarDp)) {
                    TimelineRadarOverlay(
                        chapters = workChapters,
                        currentChapterIndex = currentWorkChapterIdx,
                        canScroll = workCanScroll,
                        isScrolling = listState.isScrollInProgress,
                        bezelSettled = !showDrawer && !showRoundtable && !workDeckOpen && workDeckProgress.value < 0.01f,
                        onHorizontalSwipeLeft = null,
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
                                try {
                                    listState.animateScrollToItem(targetListIdx + liveHeaderCount)
                                } catch (ce: CancellationException) {
                                    if (!currentCoroutineContext().isActive) throw ce
                                }
                            }
                        }
                    )
                }
            }

            // Layer 1：顶部极简 4 元素柔幕顶栏（去圆框回归裸图标与纯净柔幕，液态玻璃聚焦底部操作区）
            val originCardKeyForBar = iss?.id?.let { "task_origin_card_$it" }
            val showTopOriginStrip by remember(iss?.id, iss?.description, allWithLocal.size, visibleLimit, mentionPanelOpen, loading) {
                derivedStateOf {
                    val hasDesc = iss != null && iss.description.isNotBlank()
                    val visItems = listState.layoutInfo.visibleItemsInfo
                    if (loading || !hasDesc || mentionPanelOpen || originCardKeyForBar == null || visItems.isEmpty()) {
                        false
                    } else {
                        val visKeys = visItems.mapNotNull { it.key as? String }
                        val originVisible = originCardKeyForBar in visKeys
                        !originVisible && (allWithLocal.size > visibleLimit || listState.canScrollForward)
                    }
                }
            }
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.00f to Brand.CanvasWork,
                            0.88f to Brand.CanvasWork,
                            0.95f to Brand.CanvasWork.copy(alpha = 0.80f),
                            1.00f to Color.Transparent
                        )
                    )
                    .onSizeChanged { workTopBarPx = it.height }
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { dismissKeyboard() }
                        .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (returnFlowSpecState != null) {
                        Row(
                            Modifier
                                .padding(start = 6.dp, end = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    rootView.tickHaptic()
                                    dismissKeyboard()
                                    val spec = returnFlowSpecState!!
                                    initialFlowFocusKey = spec.focusNodeKey
                                    if (spec.fromDirectRootMode) directRootMode = true
                                    returnFlowSpecState = null
                                    showRoundtable = true
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回脉络",
                                tint = Brand.Navy,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                "脉络",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Brand.Navy,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    } else {
                        IconButton(onClick = { dismissKeyboard(); onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Brand.Ink)
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                    }
                    Spacer(Modifier.width(10.dp))
                    val stack = participants.take(3)
                    val activeAiCollaborators = remember(iss, entries) {
                        val ids = HashSet<String>()
                        iss?.let {
                            if ((it.assigneeType == "agent" || it.assigneeType == "squad") && it.assigneeId.isNotEmpty()) {
                                ids += "${it.assigneeType}:${it.assigneeId}"
                            }
                        }
                        entries.forEach { e ->
                            if (!e.deleted && e.kind == "comment" && (e.actorType == "agent" || e.actorType == "squad") && e.actorId.isNotEmpty()) {
                                ids += "${e.actorType}:${e.actorId}"
                            }
                        }
                        ids.size
                    }
                    val hasMultiFlow = children.isNotEmpty() ||
                        !iss?.parentIssueId.isNullOrEmpty() ||
                        originChain.isNotEmpty() ||
                        rootChildren.isNotEmpty() ||
                        activeAiCollaborators >= 2
                    val roundtableLive = activeTasks.isNotEmpty() || activeChildTasks.isNotEmpty()
                    if (stack.isNotEmpty()) {
                        val stackInteraction = remember { MutableInteractionSource() }
                        val stackPressed by stackInteraction.collectIsPressedAsState()
                        val stackScale by animateFloatAsState(
                            targetValue = if (stackPressed) 0.90f else 1f,
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = 540f),
                            label = "stack_press"
                        )
                        val livePulse = if (roundtableLive) {
                            val inf = rememberInfiniteTransition(label = "top_rt_live")
                            val a by inf.animateFloat(
                                initialValue = 0.30f,
                                targetValue = 0.85f,
                                animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                                label = "top_rt_alpha"
                            )
                            a
                        } else 0f
                        Row(
                            Modifier
                                .graphicsLayer {
                                    scaleX = stackScale
                                    scaleY = stackScale
                                }
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = stackInteraction,
                                    indication = null
                                ) {
                                    rootView.tickHaptic()
                                    dismissKeyboard()
                                    if (workDeckOpen) closeWorkDeck()
                                    showDrawer = false
                                    showRoundtable = true
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy((-6).dp)
                        ) {
                            stack.forEachIndexed { idx, p ->
                                Box {
                                    Box(
                                        Modifier.border(
                                            width = 1.6.dp,
                                            color = if (roundtableLive && idx == 0) Brand.Navy.copy(alpha = livePulse) else Color.White,
                                            shape = CircleShape
                                        )
                                    ) {
                                        if (idx == stack.lastIndex) {
                                            Avatar(p.name, p.avatarUrl, size = 23.dp)
                                        } else {
                                            ActorAvatar(p.type, p.id, p.name, p.avatarUrl, size = 23.dp)
                                        }
                                    }
                                    if (idx == stack.lastIndex) {
                                        Box(
                                            Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color.White)
                                                .padding(1.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFEEF2FF)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_rt_flow),
                                                contentDescription = null,
                                                modifier = Modifier.size(8.5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    IconButton(
                        onClick = {
                            dismissKeyboard()
                            drawerOverFlow = false
                            showRoundtable = false
                            showDrawer = true
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        AppIcons.PanelRight(Brand.InkSoft, 19.dp)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(visible = showTopOriginStrip && iss != null) {
                    val curIss = iss
                    if (curIss != null) {
                        val originExcerpt = remember(curIss.description) {
                            curIss.description
                                .replace(Regex("[#*`>\\[\\]()!]"), " ")
                                .replace(Regex("\\s+"), " ")
                                .trim()
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF2F4FA))
                                    .border(0.5.dp, Brand.Border, RoundedCornerShape(10.dp))
                                    .clickable {
                                        botView.tickHaptic()
                                        dismissKeyboard()
                                        showTopOriginSheet = true
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    if (curIss.isChatShare) "源头" else "目标",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Navy,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                                Text(
                                    "· $originExcerpt",
                                    fontSize = 11.5.sp,
                                    color = Brand.InkSoft,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "详情 ↗",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Brand.Navy,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                        }
                    }
                }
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
            }

            // ScrollEdgeEffect 柔和边界渐隐：动态贴合底部 Dock 高度（含补充给这一轮等状态行），彻底防止文字压底碰撞
            val workBottomFadeDp = (workBottomBarDp + 26.dp).coerceAtLeast(88.dp)
            LiquidGlassScrollEdgeFade(
                color = Brand.CanvasWork,
                topEdge = false,
                height = workBottomFadeDp,
                solidEdgeFraction = 0.42f,
                midAlpha = 0.78f,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(workBottomFadeDp)
            )

            // Layer 2：底部悬浮液态玻璃区（透明露底 + 居中液态玻璃回到底部圆钮 + 26dp 液态玻璃输入大胶囊）
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !(loading && allWithLocal.isEmpty()) && !(allWithLocal.isEmpty() && error.isNotEmpty()) && showBtn,
                    enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 480f)) { it / 2 },
                    exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp)
                ) {
                    Row(
                        Modifier
                            .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 480f))
                            .height(36.dp)
                            .shadow(
                                elevation = if (hasUnreadNew) 5.dp else 4.dp,
                                shape = RoundedCornerShape(18.dp),
                                clip = false,
                                ambientColor = Color(0x141B2550),
                                spotColor = Color(0x1E1B2550)
                            )
                            .liquidGlassSurface(
                                backdrop = workBackdrop,
                                shape = RoundedCornerShape(18.dp),
                                cornerRadiusDp = 18.dp,
                                style = LiquidGlassStyle.ORB,
                                scrollTick = workGlassTick,
                                contentVersion = workGlassVer,
                                tone = if (hasUnreadNew) LiquidGlassTone.NAVY_ACCENT else LiquidGlassTone.LIGHT
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                botView.tickHaptic()
                                scope.launch {
                                    suspend fun scrollCardHeadIfTall(targetListIdx: Int, fallbackAbsoluteBottom: Boolean): Boolean {
                                        val info = listState.layoutInfo
                                        val vpH = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                                        val vis = info.visibleItemsInfo.firstOrNull { it.index == targetListIdx }
                                        if (vis != null) {
                                            if (vis.size > vpH * 0.85f) {
                                                val off = (vis.size - vpH + topMarginPx).coerceAtLeast(0)
                                                listState.animateScrollToItem(targetListIdx, off)
                                                return true
                                            }
                                            listState.animateScrollToItem(if (fallbackAbsoluteBottom) 0 else targetListIdx, 0)
                                            return false
                                        }
                                        listState.animateScrollToItem(targetListIdx, 0)
                                        withFrameNanos { }
                                        val afterInfo = listState.layoutInfo
                                        val afterVp = (afterInfo.viewportEndOffset - afterInfo.viewportStartOffset).coerceAtLeast(1)
                                        val measured = afterInfo.visibleItemsInfo.firstOrNull { it.index == targetListIdx }
                                        if (measured != null && measured.size > afterVp * 0.85f) {
                                            val off = (measured.size - afterVp + topMarginPx).coerceAtLeast(0)
                                            listState.animateScrollToItem(targetListIdx, off)
                                            return true
                                        }
                                        if (fallbackAbsoluteBottom && targetListIdx != 0) {
                                            listState.animateScrollToItem(0, 0)
                                        }
                                        return false
                                    }

                                    if (unreadEntries.isNotEmpty()) {
                                        val firstUnread = unreadEntries.first()
                                        val allIdx = allWithLocal.indexOfFirst { it.id == firstUnread.id }
                                        val entryFromEnd = if (allIdx >= 0) (allWithLocal.lastIndex - allIdx).coerceAtLeast(0) else 0
                                        val targetListIdx = if (allIdx >= 0) liveHeaderCount + entryFromEnd else 0
                                        if (entryFromEnd >= visibleLimit) {
                                            visibleLimit = (entryFromEnd + 10).coerceAtMost(allWithLocal.size)
                                            withFrameNanos { }
                                        }
                                        flashEntryId = firstUnread.id
                                        scrollCardHeadIfTall(targetListIdx, fallbackAbsoluteBottom = false)
                                        unreadNewIds = unreadNewIds.filterNot { it == firstUnread.id }
                                    } else {
                                        val newestCommentAllIdx = allWithLocal.indexOfLast { it.kind == "comment" && !it.deleted }
                                        val newestListIdx = if (newestCommentAllIdx >= 0) {
                                            liveHeaderCount + (allWithLocal.lastIndex - newestCommentAllIdx).coerceAtLeast(0)
                                        } else 0
                                        if (listState.firstVisibleItemIndex <= newestListIdx) {
                                            listState.animateScrollToItem(0, 0)
                                        } else {
                                            val landedOnHead = scrollCardHeadIfTall(newestListIdx, fallbackAbsoluteBottom = true)
                                            if (landedOnHead && newestCommentAllIdx >= 0) {
                                                flashEntryId = allWithLocal[newestCommentAllIdx].id
                                            }
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = if (hasUnreadNew) 11.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (hasUnreadNew && unreadAuthors.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy((-5).dp)
                            ) {
                                unreadAuthors.forEach { (aName, aAvatar) ->
                                    Box(Modifier.border(1.2.dp, Color(0xCCFFFFFF), CircleShape)) {
                                        Avatar(aName, aAvatar, size = 17.dp)
                                    }
                                }
                            }
                        }
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            "回到底部",
                            tint = if (hasUnreadNew) Color.White else Brand.Ink,
                            modifier = Modifier.size(if (hasUnreadNew) 16.dp else 20.dp)
                        )
                        if (hasUnreadNew) {
                            val label = when {
                                hasMentionUnread && unreadEntries.size > 1 -> "@你 · ${unreadEntries.size}"
                                hasMentionUnread -> "有人 @你"
                                unreadEntries.size > 1 -> "${unreadEntries.size} 条新消息"
                                else -> "有新消息"
                            }
                            Text(
                                label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                    }
                }

                Column(
                    Modifier.fillMaxWidth()
                ) {

            LaunchedEffect(mentionPanelOpen) {
                if (mentionPanelOpen) {
                    io { api.members() }.onSuccess { m ->
                        if (m.isNotEmpty()) io { LocalStore.saveMembers(scopeKey, m) }
                    }
                }
            }

            // @ 提及选择面板（与聊天页统一：极简 4 签默认「我的」，含我的 / 共享 / 人员 / 小队）
            AnimatedVisibility(visible = mentionPanelOpen) {
                UnifiedMentionPickerPanel(
                    query = atQuery.orEmpty(),
                    agents = invocableAgents
                        .sortedByDescending { it.isOwner }
                        .map {
                            val isOff = !it.runtimeBound || it.status.equals("offline", ignoreCase = true)
                            val ownerName = if (!it.isOwner) AppState.members[it.ownerId]?.name?.trim().orEmpty() else ""
                            MentionTarget(
                                type = "agent",
                                id = it.id,
                                name = it.name,
                                avatarUrl = it.avatarUrl,
                                offline = isOff,
                                subLabel = agentModelSummary(it),
                                isMine = it.isOwner,
                                ownerLabel = ownerName
                            )
                        },
                    squads = invocableSquads.map { MentionTarget("squad", it.id, it.name, it.avatarUrl) },
                    members = allWorkspaceMembers
                        .filter { it.userId.isNotEmpty() && it.userId != myId }
                        .sortedWith { a, b -> AppState.compareDisplayNames(a.name, b.name) }
                        .map { MentionTarget("member", it.userId, it.name, it.avatarUrl) },
                    includeAll = true,
                    glassBackdrop = workBackdrop,
                    glassScrollTick = workGlassTick,
                    glassContentVersion = workGlassVer,
                    onPick = { insertMention(it) },
                    onClose = {
                        showMentionPicker = false
                        dismissedAtInput = input
                    }
                )
            }

            // 底部：按需轻浮补充模式芯片 + 触发预览条 + 统一 26dp 悬浮大胶囊 + 底栏上拉呼出 72% 活跃工作
            val pullDensity = LocalDensity.current
            val pullView = LocalView.current
            val imeVisible = WindowInsets.ime.getBottom(pullDensity) > 0
            val latestImeVisible by rememberUpdatedState(imeVisible)
            val latestWorkDeckOpen by rememberUpdatedState(workDeckOpen)
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { workBottomBarPx = it.height }
                    .pointerInput(issueId) {
                        val capsuleLockY = 26.dp.toPx()
                        val handleLockY = 12.dp.toPx()
                        val handleZonePx = 28.dp.toPx()
                        val fullPx = with(pullDensity) { 280.dp.toPx() }
                        val openThreshold = 0.20f
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (latestImeVisible || latestWorkDeckOpen) return@awaitEachGesture
                            val onHandle = down.position.y >= size.height - handleZonePx
                            val lockY = if (onHandle) handleLockY else capsuleLockY
                            val ratio = if (onHandle) 0.90f else 1.25f
                            var dxSum = 0f
                            var dySum = 0f
                            var pullingUp = false
                            var aborted = false
                            try {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) {
                                        if (pullingUp) {
                                            ch.consume()
                                            val reached = workDeckProgress.value >= openThreshold
                                            workDeckDragging = false
                                            if (reached) {
                                                pullView.tickHaptic()
                                                openWorkDeck()
                                            } else {
                                                closeWorkDeck()
                                            }
                                        }
                                        break
                                    }
                                    val d = ch.positionChange()
                                    dxSum += d.x
                                    dySum += d.y
                                    if (!pullingUp && !aborted) {
                                        if (dySum <= -lockY && kotlin.math.abs(dySum) >= kotlin.math.abs(dxSum) * ratio) {
                                            pullingUp = true
                                            workDeckDragging = true
                                            dismissKeyboard()
                                        } else if (dySum > 14.dp.toPx() || kotlin.math.abs(dxSum) > 36.dp.toPx()) {
                                            aborted = true
                                        }
                                    }
                                    if (pullingUp) {
                                        ch.consume()
                                        val next = ((-dySum - lockY).coerceAtLeast(0f) / fullPx).coerceIn(0f, 1f)
                                        scope.launch { workDeckProgress.snapTo(next) }
                                    }
                                }
                            } finally {
                                if (pullingUp && workDeckDragging) {
                                    workDeckDragging = false
                                    if (!workDeckOpen) closeWorkDeck()
                                }
                            }
                        }
                    }
                    .padding(top = 4.dp)
            ) {
                val act = active
                val explicitMentions = remember(previewResolvedContent) {
                    MENTION_LINK_RE.findAll(previewResolvedContent).map { it.groupValues[2] to it.groupValues[3] }.toList()
                }
                val runningTaskAgentId = act?.chatSessionId.orEmpty()
                // 仅当本次发送确实会触发当前运行中的智能体时，才展示「补充给这一轮」并传 steer=true；
                // 明确 @ 其他智能体或同事时不再误带 steer，也不让界面误导用户以为在补充负责人。
                val runningAgentTargeted = remember(
                    act?.taskId, act?.canSupplement, runningTaskAgentId,
                    triggerPreview.agents, suppressedAgentIds, explicitMentions
                ) {
                    when {
                        act == null || !act.canSupplement -> false
                        triggerPreview.agents.isNotEmpty() ->
                            triggerPreview.agents.any { it.id == runningTaskAgentId && it.id !in suppressedAgentIds }
                        explicitMentions.isNotEmpty() ->
                            explicitMentions.any { (type, id) -> type == "agent" && id == runningTaskAgentId }
                        else -> true
                    }
                }
                if (act != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (runningAgentTargeted) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ModeChip("补充给这一轮", steerMode) { steerMode = true }
                                ModeChip("等它做完再处理", !steerMode) { steerMode = false }
                            }
                        } else if (!act.canSupplement) {
                            Text(
                                if (activeTasks.size > 1) "${activeTasks.size} 个任务排队中" else "排队等待执行",
                                fontSize = 11.5.sp,
                                color = Brand.Subtle
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        // 极简实色停止钮：利落高对比圆边，不抢右下角持续发送按钮
                        Box(
                            Modifier
                                .size(28.dp)
                                .shadow(1.5.dp, CircleShape, clip = false, ambientColor = Color(0x141B2550), spotColor = Color(0x1C1B2550))
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(0.65.dp, Color(0x1C1B2550), CircleShape)
                                .clickable(enabled = !stopping) {
                                    pullView.tickHaptic()
                                    stopping = true
                                    val targets = activeTasks.toList()
                                    scope.launch {
                                        val okAny = coroutineScope {
                                            targets.map { t -> async(Dispatchers.IO) { runCatching { api.cancelTask(t.taskId) }.isSuccess } }
                                                .awaitAll().any { it }
                                        }
                                        if (okAny) {
                                            activeTasks = emptyList()
                                            WorkCache.setActiveTasks(issueId, emptyList())
                                            AppState.showToast("已停止")
                                        } else {
                                            AppState.showToast("停止失败", MicroToastIcon.INFO, danger = true)
                                        }
                                        stopping = false
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (stopping) {
                                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp, color = Brand.Navy)
                            } else {
                                Box(Modifier.size(8.5.dp).clip(RoundedCornerShape(2.dp)).background(Brand.Navy))
                            }
                        }
                    }
                }

                // 方案 A：按需显形的触发预览条（与服务端 trigger-preview 同步；拦截提示仅在用户显式 @ 时克制展现）
                val previewAgents = triggerPreview.agents
                val explicitMentionIds = remember(explicitMentions) { explicitMentions.map { it.second }.toSet() }
                val previewBlocked = remember(triggerPreview.blocked, explicitMentionIds) {
                    triggerPreview.blocked.filter { it.targetId in explicitMentionIds }
                }
                val showPreviewBar = previewAgents.isNotEmpty() || previewBlocked.isNotEmpty()
                if (showPreviewBar) {
                    val mentionLabels = remember(previewResolvedContent) { extractMentionLabels(previewResolvedContent) }
                    val allSkipped = previewAgents.isNotEmpty() && previewAgents.all { it.id in suppressedAgentIds }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (previewAgents.isNotEmpty()) {
                            Text(
                                if (allSkipped) "已跳过" else "将触发",
                                fontSize = 11.sp,
                                color = Brand.Subtle,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                            )
                        }
                        previewAgents.forEach { ag ->
                            val skipped = ag.id in suppressedAgentIds
                            val chipShape = CircleShape
                            Row(
                                Modifier
                                    .clip(chipShape)
                                    .background(if (skipped) Brand.Surface else Color(0xFFEDF3FF))
                                    .border(
                                        width = 0.7.dp,
                                        color = if (skipped) Brand.Border else Color(0xFFCFE0FF),
                                        shape = chipShape
                                    )
                                    .clickable {
                                        suppressedAgentIds = if (skipped) suppressedAgentIds - ag.id else suppressedAgentIds + ag.id
                                    }
                                    .padding(start = 3.dp, end = 7.dp, top = 2.5.dp, bottom = 2.5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.alpha(if (skipped) 0.45f else 1f)) {
                                    AgentAvatar(
                                        agent = AppState.agent(ag.id),
                                        fallbackName = ag.name,
                                        size = 16.dp,
                                        badgeSurfaceColor = if (skipped) Brand.Surface else Color(0xFFEDF3FF)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    foldDisplayName(ag.name, 10),
                                    fontSize = 11.sp,
                                    fontWeight = if (skipped) FontWeight.Normal else FontWeight.Medium,
                                    color = if (skipped) Brand.Subtle else Brand.Navy,
                                    textDecoration = if (skipped) TextDecoration.LineThrough else TextDecoration.None,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (skipped) "↺" else "×",
                                    fontSize = 11.sp,
                                    color = if (skipped) Brand.Muted else Color(0xFF4B5B8A),
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                        }
                        previewBlocked.forEach { blk ->
                            val targetName = foldDisplayName(resolveOutcomeTargetName(blk, mentionLabels), 8)
                            val reason = blockedShortReason(blk.reasonCode)
                            val isFault = isRuntimeFaultReason(blk.reasonCode)
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (isFault) Color(0xFFFEF3F2) else Brand.Surface)
                                    .border(0.7.dp, if (isFault) Color(0xFFFBD5D5) else Brand.Border, CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "$targetName · $reason",
                                    fontSize = 11.sp,
                                    color = if (isFault) Brand.Danger else Brand.Muted,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                )
                            }
                        }
                    }
                }

                val placeholder = if (replyTo != null) {
                    "回复 ${foldDisplayName(WorkText.actorName(replyTo!!.actorType, replyTo!!.actorId, replyTo!!.actorName), 8)}…"
                } else {
                    "发消息…"
                }
                val workMentionVisual = remember(knownTargetNames) {
                    MentionHighlightTransformation(knownTargetNames.distinct().sortedByDescending { it.length })
                }
                val canSend = (input.isNotBlank() || images.isNotEmpty()) && !sending && iss != null
                UnifiedComposerCapsule(
                    value = inputField,
                    onValueChange = { next ->
                        userEditedInput = true
                        inputField = next
                        if (dismissedAtInput != null && dismissedAtInput != next.text) {
                            dismissedAtInput = null
                        }
                    },
                    placeholder = placeholder,
                    focusRequester = inputFocus,
                    onFocusAndShowKeyboard = { focusAndShowKeyboard() },
                    visualTransformation = workMentionVisual,
                    quoteLabel = replyTo?.let { r ->
                        val rSrc = if (r.actorType == "agent") {
                            cleanAssistantReplyText(r.content, WorkCache.getCommentPreToolNarrations(r.id))
                        } else r.content
                        "回复 ${WorkText.actorName(r.actorType, r.actorId, r.actorName)}：${Notify.cleanSummary(rSrc, false, 0)}"
                    },
                    onClearQuote = { replyTo = null },
                    images = images,
                    onRemoveImage = { u -> images = images - u },
                    onPlusClick = {
                        dismissKeyboard()
                        if (images.size >= 6) AppState.showToast("最多 6 张", MicroToastIcon.INFO) else showPhotoSheet = true
                    },
                    showAtButton = true,
                    atActive = mentionPanelOpen,
                    onAtClick = {
                        if (mentionPanelOpen) {
                            showMentionPicker = false
                            dismissedAtInput = input
                        } else {
                            dismissKeyboard()
                            dismissedAtInput = null
                            showMentionPicker = true
                        }
                    },
                    showStopInActionSlot = false,
                    canSend = canSend,
                    sending = sending,
                    onSendClick = {
                        val rawText = input.trim()
                        val imgs = images
                        // 透传精确的被回复评论 ID，不折叠到线程首条，保留服务端 thread_parent 触发信号
                        val parent = replyTo?.id
                        val resolvedContent = resolveMentionsForProtocol(
                            rawText = rawText,
                            picked = pickedMentions,
                            knownTargets = allKnownTargets
                        )
                        val sendContent = resolvedContent.ifEmpty { "（见图片）" }
                        // 仅在用户主动点 × 跳过预览芯片时传 suppress_agent_ids，否则完全遵循服务端原生规则
                        val suppressIds = suppressedAgentIds.filter { sid ->
                            triggerPreview.agents.any { it.id == sid }
                        }
                        val sendMentions = MENTION_LINK_RE.findAll(sendContent).map { it.groupValues[2] to it.groupValues[3] }.toList()
                        val steerTargetMatch = when {
                            active?.canSupplement != true -> false
                            triggerPreview.agents.isNotEmpty() ->
                                triggerPreview.agents.any { it.id == active.chatSessionId && it.id !in suppressIds }
                            sendMentions.isNotEmpty() ->
                                sendMentions.any { (type, id) -> type == "agent" && id == active.chatSessionId }
                            else -> true
                        }
                        val steer = steerTargetMatch && steerMode
                        val hasOnlyHumanMention = MENTION_LINK_RE.findAll(sendContent).toList().let { list ->
                            list.any { it.groupValues[2] == "member" || it.groupValues[2] == "all" } &&
                                list.none { it.groupValues[2] == "agent" || it.groupValues[2] == "squad" }
                        }
                        val previewExpectsTrigger = triggerPreview.agents.any { it.id !in suppressIds } ||
                            (triggerPreview.agents.isEmpty() && !hasOnlyHumanMention && (assigneeAgent != null || assigneeSquad != null) && !NOTE_PREFIX_RE.containsMatchIn(sendContent))
                        val sentMentionLabels = extractMentionLabels(sendContent)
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
                        inputField = TextFieldValue("")
                        images = emptyList()
                        replyTo = null
                        suppressedAgentIds = emptySet()
                        triggerPreview = CommentTriggerPreview()
                        pickedMentions = emptyMap()
                        showMentionPicker = false
                        dismissedAtInput = null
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
                                }.onSuccess { postRes ->
                                    val sendMentionIds = sendMentions.map { it.second }.toSet()
                                    val blocked = postRes.triggerOutcomes.filter { it.status == "blocked" }
                                    val explicitBlocked = blocked.filter { it.targetId in sendMentionIds }
                                    val triggered = postRes.triggerOutcomes.any {
                                        it.status in setOf("queued", "coalesced", "deferred", "steered")
                                    }
                                    if (explicitBlocked.isNotEmpty()) {
                                        val first = explicitBlocked.first()
                                        val name = foldDisplayName(resolveOutcomeTargetName(first, sentMentionLabels), 10)
                                        if (first.reasonCode == "invocation_not_allowed") {
                                            AppState.showToast("已发送（$name 仅所属成员可触发）", MicroToastIcon.INFO, danger = false)
                                        } else {
                                            val reason = blockedShortReason(first.reasonCode)
                                            AppState.showToast("未触发 $name：$reason", MicroToastIcon.INFO, danger = true)
                                        }
                                    }
                                    if (triggered || (previewExpectsTrigger && blocked.isEmpty())) {
                                        expectActiveUntilMs = System.currentTimeMillis() + 12_000L
                                    }
                                    triggerReload()
                                }.onFailure { e ->
                                    pendingLocalComment = null
                                    if (inputField.text.isBlank() && rawText.isNotEmpty()) {
                                        inputField = TextFieldValue(rawText, TextRange(rawText.length))
                                    }
                                    if (images.isEmpty() && imgs.isNotEmpty()) images = imgs
                                    if (e is AuthExpired) onAuthExpired()
                                    else if (e !is WorkspaceAccessRevoked) AppState.showToast("发送失败：${e.message}", MicroToastIcon.INFO, danger = true)
                                }
                            } finally {
                                sending = false
                            }
                        }
                    },
                    bottomPadding = if (!imeVisible) 2.dp else 8.dp,
                    glassBackdrop = workBackdrop,
                    glassScrollTick = workGlassTick,
                    glassContentVersion = workGlassVer
                )
                // 底部微条（键盘收起时显现，轻点或上拉唤出 72% 活跃工作快切浮层）
                if (!imeVisible) {
                    ComposerPullHandle(dragging = workDeckDragging) {
                        pullView.tickHaptic()
                        openWorkDeck()
                    }
                }
            }
            }
        }
        }

        // 72% 底部生长「活跃工作」快切浮层（与聊天页活跃会话浮层同源，单手一键切换多个任务）
        if (workDeckOpen || deckP > 0.004f) {
            ActiveWorkDeckOverlay(
                progress = deckP,
                isInteractive = workDeckOpen,
                currentIssueId = issueId,
                mutedIssues = AppState.mutedIssues.value,
                onDragFraction = { delta ->
                    workDeckDragging = true
                    val next = (workDeckProgress.value + delta).coerceIn(0f, 1f)
                    scope.launch { workDeckProgress.snapTo(next) }
                },
                onDragEnd = { velocityY ->
                    workDeckDragging = false
                    if (velocityY > 520f || workDeckProgress.value < 0.66f) closeWorkDeck()
                    else openWorkDeck()
                },
                onDismiss = { closeWorkDeck() },
                onViewAll = {
                    closeWorkDeck()
                    onBack()
                },
                onSelectWork = { g ->
                    val targetId = g.rootIssueId.ifEmpty { g.latest.issueId }
                    closeWorkDeck()
                    if (targetId.isNotEmpty()) {
                        val famIds = g.memberIssueIds.ifEmpty { setOf(targetId) }
                        val allIds = WorkCache.items.filter { it.issueId in famIds }.map { it.id }
                        val unreadByIss = WorkCache.items
                            .filter { !it.read && it.issueId in famIds }
                            .groupBy({ it.issueId }, { it.id })
                        if (g.isMultiBranch) {
                            MissionDirectFlowBridge.arm(
                                DirectFlowLaunchSpec(
                                    rootIssueId = targetId,
                                    focusIssueId = if (g.unread > 0) g.latest.issueId else null,
                                    unreadIssueIds = g.unreadIssueIds,
                                )
                            )
                        }
                        WorkCache.markFamilyReadLocally(scopeKey, famIds, allIds)
                        if (unreadByIss.isNotEmpty()) {
                            scope.launch {
                                io {
                                    unreadByIss.forEach { (iid, uIds) ->
                                        api.markIssueInboxRead(iid, uIds)
                                    }
                                }
                            }
                        }
                        if (targetId == issueId && g.isMultiBranch) {
                            directRootMode = true
                            sessionUnreadIssueIds = g.unreadIssueIds
                            showRoundtable = true
                        } else if (targetId != issueId) {
                            onSwitchIssue(
                                targetId,
                                g.rootTitle.ifEmpty { g.latest.title },
                                g.rootIdentifier.ifEmpty { g.latest.issueIdentifier }
                            )
                        }
                    }
                }
            )
        }

        // 右侧边栏抽屉：任务链接、参与者、任务说明、产物与文件、子任务（主页面为 10f；在全局脉络内唤起时置顶为 25f）
        val inFlowDrawer = showRoundtable || drawerOverFlow
        val drawerIss = if (inFlowDrawer) (flowDrawerBrief ?: originChain.firstOrNull() ?: iss) else iss
        val drawerChildren = if (inFlowDrawer && flowDrawerChildren.isNotEmpty()) flowDrawerChildren else children
        val drawerParticipants = remember(
            inFlowDrawer, drawerIss, flowDrawerTimeline, drawerChildren, participants, agentsVer, squadsVer, allWorkspaceMembers.size
        ) {
            if (!inFlowDrawer || drawerIss == null) {
                participants
            } else {
                val list = mutableListOf<MentionTarget>()
                val seen = HashSet<String>()
                fun add(type: String, id: String, fallbackName: String = "", fallbackAvatar: String = "") {
                    if (id.isEmpty() || type !in setOf("agent", "squad", "member")) return
                    val key = "$type:$id"
                    if (!seen.add(key)) return
                    val name = WorkText.actorName(type, id, fallbackName)
                    val avatar = WorkText.actorAvatar(type, id, fallbackAvatar)
                    list.add(MentionTarget(type, id, name, avatar))
                }
                if (drawerIss.creatorId.isNotEmpty()) add(drawerIss.creatorType, drawerIss.creatorId)
                if (drawerIss.assigneeId.isNotEmpty()) add(drawerIss.assigneeType, drawerIss.assigneeId)
                val tl = if (drawerIss.id == issueId && flowDrawerTimeline.isEmpty()) entries else flowDrawerTimeline
                tl.asReversed().forEach { e -> add(e.actorType, e.actorId, e.actorName, e.actorAvatar) }
                drawerChildren.forEach { c -> if (c.assigneeId.isNotEmpty()) add(c.assigneeType, c.assigneeId) }
                list
            }
        }
        val drawerAttachments = remember(inFlowDrawer, drawerIss?.id, flowDrawerTimeline, allAttachments) {
            if (!inFlowDrawer || drawerIss == null || (drawerIss.id == issueId && flowDrawerTimeline.isEmpty())) {
                allAttachments
            } else {
                val seen = HashSet<String>()
                flowDrawerTimeline.asReversed().flatMap { it.atts }.filter { seen.add(it.id) }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .then(if (inFlowDrawer) Modifier.zIndex(25f) else Modifier.zIndex(10f))
        ) {
            IssueRightDrawer(
                visible = showDrawer && drawerIss != null,
                api = api,
                iss = drawerIss,
                myId = myId,
                participants = drawerParticipants,
                attachments = drawerAttachments,
                children = drawerChildren,
                autoExpandCascade = drawerAutoCascade,
                onConsumedAutoCascade = { drawerAutoCascade = false },
                statusUpdatingIds = statusUpdatingIds,
                onToggleIssueReaction = { emoji -> toggleIssueReaction(emoji) },
                onOpenIssueEmojiPicker = { emojiPickerTarget = "issue" },
                onChangeIssueStatus = { targetSt, cascadeKids, suppress ->
                    val targetIssue = drawerIss ?: return@IssueRightDrawer
                    rootView.tickHaptic(strong = targetSt == "done")
                    val toastText = when {
                        cascadeKids.isNotEmpty() && targetSt == "done" ->
                            "总单及 ${cascadeKids.size} 个子任务已全部结清"
                        targetSt == "done" && targetIssue.status == "in_review" -> "已验收结单"
                        else -> null
                    }
                    mutateIssueStatusWithSync(
                        targetId = targetIssue.id,
                        newStatus = targetSt,
                        cascadeChildIds = cascadeKids,
                        suppressRun = suppress,
                        customToast = toastText,
                    )
                },
                onQuickCloseChild = { child ->
                    rootView.tickHaptic(strong = true)
                    val remainingOpen = drawerChildren.count {
                        it.id != child.id && it.status != "done" && it.status != "cancelled"
                    }
                    val parentOpen = drawerIss?.status !in setOf("done", "cancelled")
                    val toastText = if (remainingOpen == 0 && parentOpen) {
                        "子任务已全结 · 已通知总单收口"
                    } else {
                        "子任务已结单"
                    }
                    mutateIssueStatusWithSync(
                        targetId = child.id,
                        newStatus = "done",
                        suppressRun = false,
                        customToast = toastText,
                    )
                },
                onDismiss = {
                    drawerAutoCascade = false
                    showDrawer = false
                },
                onOpenChild = { child ->
                    if (showRoundtable) {
                        val nextUnread = sessionUnreadIssueIds - child.id
                        sessionUnreadIssueIds = nextUnread
                        showDrawer = false
                        showRoundtable = false
                        if (child.id == issueId) {
                            returnFlowSpecState = ReturnToFlowSpec(
                                focusNodeKey = "issue:${child.id}",
                                fromDirectRootMode = directRootMode,
                                unreadIssueIds = nextUnread,
                            )
                        } else {
                            MissionReturnBridge.arm(
                                targetIssueId = child.id,
                                focusNodeKey = "issue:${child.id}",
                                fromDirectRootMode = directRootMode,
                                unreadIssueIds = nextUnread,
                            )
                            onSwitchIssue(child.id, child.title, child.identifier)
                        }
                    } else {
                        showDrawer = false
                        onOpenChild(child.id, child.title, child.identifier)
                    }
                }
            )
        }

        // 全屏双列并发脉络与联动焦点镜（zIndex = 20f）：轻点右上角参与者头像叠层或右侧抽屉「全局脉络」进入
        WorkRoundtableOverlay(
            visible = showRoundtable,
            api = api,
            scopeKey = scopeKey,
            issue = iss,
            issueId = issueId,
            titleHint = titleHint,
            identifierHint = identifierHint,
            myId = myId,
            myName = myName,
            entries = allWithLocal,
            activeTasks = activeTasks,
            liveMsgsByTask = liveMsgsByTask,
            children = children,
            activeChildTasks = activeChildTasks,
            originChain = originChain,
            rootChildren = rootChildren,
            directRootMode = directRootMode,
            unreadIssueIds = sessionUnreadIssueIds,
            initialFocusKey = initialFlowFocusKey,
            onConsumedInitialFocus = { initialFlowFocusKey = null },
            onClearUnreadIssue = { clearedId -> sessionUnreadIssueIds = sessionUnreadIssueIds - clearedId },
            onArmSameIssueReturn = { focusKey ->
                returnFlowSpecState = ReturnToFlowSpec(
                    focusNodeKey = focusKey,
                    fromDirectRootMode = directRootMode,
                    unreadIssueIds = sessionUnreadIssueIds,
                )
            },
            onOpenTaskInfoDrawer = { rBrief, rTimeline, rKids, autoCascade ->
                flowDrawerBrief = rBrief
                flowDrawerTimeline = rTimeline
                flowDrawerChildren = rKids
                drawerOverFlow = true
                drawerAutoCascade = autoCascade
                showDrawer = true
            },
            onQuickCloseNodeIssue = { targetNodeIssueId ->
                mutateIssueStatusWithSync(
                    targetId = targetNodeIssueId,
                    newStatus = "done",
                    suppressRun = false,
                    customToast = "已验收结单",
                )
            },
            onExitDirectRoot = { onBack() },
            onDismiss = { showRoundtable = false },
            onDiveToEntry = { entryId ->
                if (entryId.isNullOrEmpty()) {
                    scope.launch { runCatching { listState.animateScrollToItem(0) } }
                } else {
                    val allIdx = allWithLocal.indexOfFirst { it.id == entryId }
                    if (allIdx >= 0) {
                        val liveHdr = activeTasks.size + (if (activeChildTasks.isNotEmpty()) 1 else 0)
                        val targetListIdx = (allWithLocal.lastIndex - allIdx).coerceAtLeast(0)
                        val needExpand = targetListIdx >= visibleLimit
                        if (needExpand) {
                            visibleLimit = (targetListIdx + 10).coerceAtMost(allWithLocal.size)
                        }
                        flashEntryId = entryId
                        scope.launch {
                            if (needExpand) withFrameNanos { }
                            runCatching { listState.animateScrollToItem(targetListIdx + liveHdr) }
                        }
                    }
                }
            },
            onSwitchIssue = { targetId, targetTitle, targetIdentifier ->
                if (targetId.isNotEmpty() && targetId != issueId) {
                    onSwitchIssue(targetId, targetTitle, targetIdentifier)
                }
            },
            onWhisperSeat = { _ ->
                scope.launch {
                    delay(140L)
                    focusAndShowKeyboard()
                }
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
            val rawForAction = if (liveComment.actorType == "agent") {
                cleanAssistantReplyText(liveComment.content, WorkCache.getCommentPreToolNarrations(liveComment.id))
            } else {
                liveComment.content
            }
            val cleanText = rawForAction.replace(Regex("!(?:file)?\\[[^\\]]*]\\(/api/attachments/[^)]*\\)"), "").trim()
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
                    triggerReload()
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

        if (showPhotoSheet) {
            PhotoQuickSheet(
                maxCount = (6 - images.size).coerceAtLeast(0),
                onDone = { picked ->
                    if (picked.isNotEmpty()) images = (images + picked).distinct().take(6)
                    showPhotoSheet = false
                },
                onCamera = { launchCamera() },
                onAlbum = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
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

        if (showTopOriginSheet && iss != null) {
            TaskOriginDetailSheet(
                iss = iss,
                api = api,
                atts = allAttachments,
                onDismiss = { showTopOriginSheet = false }
            )
        }
    }
}

@Composable
private fun DrawerGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(2.5.dp, shape, ambientColor = Brand.CardAmbient, spotColor = Brand.CardSpot)
            .clip(shape)
            .background(Color.White)
            .border(0.5.dp, Color(0x0A181E3E), shape),
        content = content
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IssueRightDrawer(
    visible: Boolean,
    api: Api,
    iss: IssueBrief?,
    myId: String,
    participants: List<MentionTarget>,
    attachments: List<Att>,
    children: List<ChildIssueBrief>,
    autoExpandCascade: Boolean = false,
    onConsumedAutoCascade: () -> Unit = {},
    statusUpdatingIds: Set<String> = emptySet(),
    onToggleIssueReaction: (String) -> Unit = {},
    onOpenIssueEmojiPicker: () -> Unit = {},
    onChangeIssueStatus: (targetStatus: String, cascadeChildIds: List<String>, suppressRun: Boolean) -> Unit = { _, _, _ -> },
    onQuickCloseChild: (ChildIssueBrief) -> Unit = {},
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
                    .fillMaxWidth(0.82f)
                    .widthIn(max = 332.dp)
                    .shadow(18.dp)
                    .background(Brand.CanvasWork)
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
                    Text("任务信息", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                    if (iss != null && iss.identifier.isNotEmpty()) {
                        Text(
                            iss.identifier,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Muted,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = Brand.Hairline, thickness = 0.5.dp)

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    DisableFocusAutoScroll {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                    if (iss != null) {
                        // 状态胶囊 + 一键结单舱（支持 6 态切换、验收秒结与总单未结子单连带收口）
                        val curStatus = iss.status.ifEmpty { "todo" }
                        val isTerminal = curStatus == "done" || curStatus == "cancelled"
                        val openChildren = remember(children) {
                            children.filter { it.status != "done" && it.status != "cancelled" }
                        }
                        val isUpdatingSelf = iss.id in statusUpdatingIds
                        var pickerOpen by remember(iss.id) { mutableStateOf(false) }
                        var cascadeOpen by remember(iss.id) { mutableStateOf(false) }

                        LaunchedEffect(autoExpandCascade, visible, iss.id, openChildren.size) {
                            if (visible && autoExpandCascade) {
                                if (openChildren.isNotEmpty() && !isTerminal) {
                                    pickerOpen = false
                                    cascadeOpen = true
                                }
                                onConsumedAutoCascade()
                            }
                        }

                        fun statusDotColor(st: String): Color = when (st) {
                            "todo", "backlog" -> Brand.Subtle
                            "in_progress" -> Brand.Navy
                            "in_review" -> Brand.IndigoAccent
                            "blocked" -> Brand.Warning
                            "done" -> Brand.Success
                            "cancelled" -> Brand.BorderStrong
                            else -> Brand.Muted
                        }

                        DrawerGroupCard(Modifier.padding(0.dp)) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !isUpdatingSelf) {
                                                pickerOpen = !pickerOpen
                                                cascadeOpen = false
                                            }
                                            .padding(horizontal = 2.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(statusDotColor(curStatus))
                                        )
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            WorkText.statusLabel(curStatus, iss.statusName),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Brand.Ink,
                                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Icon(
                                            Icons.Default.KeyboardArrowDown,
                                            contentDescription = "切换状态",
                                            tint = Brand.Subtle,
                                            modifier = Modifier
                                                .size(15.dp)
                                                .graphicsLayer { rotationZ = if (pickerOpen) 180f else 0f }
                                        )
                                    }

                                    Spacer(Modifier.width(6.dp))

                                    when {
                                        isUpdatingSelf -> {
                                            Box(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(Brand.SurfaceAlt)
                                                    .padding(horizontal = 13.dp, vertical = 6.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                MiniIndigoSpinner(12.5.dp)
                                            }
                                        }
                                        !isTerminal && cascadeOpen && openChildren.isNotEmpty() -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Box(
                                                    Modifier
                                                        .clip(CircleShape)
                                                        .background(Brand.Surface)
                                                        .clickable {
                                                            cascadeOpen = false
                                                            onChangeIssueStatus("done", emptyList(), false)
                                                        }
                                                        .padding(horizontal = 9.5.dp, vertical = 6.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        "仅本单",
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = Brand.InkSoft,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                    )
                                                }
                                                Row(
                                                    Modifier
                                                        .clip(CircleShape)
                                                        .background(Brand.Navy)
                                                        .clickable {
                                                            val kids = openChildren.map { it.id }
                                                            cascadeOpen = false
                                                            onChangeIssueStatus("done", kids, false)
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    AppIcons.Check(Color.White, 11.5.dp)
                                                    Text(
                                                        "含${openChildren.size}子单",
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color.White,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                    )
                                                }
                                                Box(
                                                    Modifier
                                                        .size(24.dp)
                                                        .clip(CircleShape)
                                                        .clickable { cascadeOpen = false },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(Icons.Default.Close, "取消", tint = Brand.Subtle, modifier = Modifier.size(13.5.dp))
                                                }
                                            }
                                        }
                                        !isTerminal -> {
                                            Row(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(Brand.Navy)
                                                    .clickable {
                                                        pickerOpen = false
                                                        if (openChildren.isNotEmpty()) {
                                                            cascadeOpen = true
                                                        } else {
                                                            onChangeIssueStatus("done", emptyList(), false)
                                                        }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.5.dp)
                                            ) {
                                                AppIcons.Check(Color.White, 12.dp)
                                                Text(
                                                    if (curStatus == "in_review") "验收结单" else "结单",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color.White,
                                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                )
                                            }
                                        }
                                        else -> {
                                            Box(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(Brand.Surface)
                                                    .clickable {
                                                        pickerOpen = false
                                                        cascadeOpen = false
                                                        onChangeIssueStatus("in_progress", emptyList(), true)
                                                    }
                                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    "重新打开",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Brand.InkSoft,
                                                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                )
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = pickerOpen) {
                                    val options = remember {
                                        listOf(
                                            "todo" to "待办",
                                            "in_progress" to "进行中",
                                            "in_review" to "待验收",
                                            "blocked" to "已阻塞",
                                            "done" to "已完成",
                                            "cancelled" to "已取消",
                                        )
                                    }
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        options.chunked(3).forEach { rowOpts ->
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                rowOpts.forEach { (stKey, stLabel) ->
                                                    val sel = curStatus == stKey
                                                    Row(
                                                        Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(if (sel) Brand.LavenderSoft else Brand.SurfaceAlt)
                                                            .border(
                                                                width = if (sel) 1.dp else 0.5.dp,
                                                                color = if (sel) Brand.Navy.copy(alpha = 0.45f) else Color(0x10181E3E),
                                                                shape = RoundedCornerShape(10.dp)
                                                            )
                                                            .clickable {
                                                                pickerOpen = false
                                                                if (stKey != curStatus) {
                                                                    if (stKey == "done" && openChildren.isNotEmpty()) {
                                                                        cascadeOpen = true
                                                                    } else {
                                                                        val suppress = isTerminal && stKey !in setOf("done", "cancelled")
                                                                        onChangeIssueStatus(stKey, emptyList(), suppress)
                                                                    }
                                                                }
                                                            }
                                                            .padding(vertical = 6.5.dp, horizontal = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.Center
                                                    ) {
                                                        Box(
                                                            Modifier
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(statusDotColor(stKey))
                                                        )
                                                        Spacer(Modifier.width(5.dp))
                                                        Text(
                                                            stLabel,
                                                            fontSize = 11.5.sp,
                                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                                            color = if (sel) Brand.Navy else Brand.InkSoft,
                                                            maxLines = 1,
                                                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    thickness = 0.5.dp,
                                    color = Brand.Hairline
                                )

                                val ctx = LocalContext.current
                                val issueUrl = remember(iss.id, iss.identifier) {
                                    api.issueWebUrl(iss.identifier.ifEmpty { iss.id })
                                }
                                var copiedUrl by remember(issueUrl) { mutableStateOf(false) }
                                LaunchedEffect(copiedUrl) { if (copiedUrl) { delay(1500); copiedUrl = false } }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            cm.setPrimaryClip(android.content.ClipData.newPlainText("issue_link", issueUrl))
                                            copiedUrl = true
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (copiedUrl) {
                                        AppIcons.Check(Brand.Navy, 15.dp)
                                    } else {
                                        AppIcons.LinkChain(Brand.InkSoft, 16.dp)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        if (copiedUrl) "已复制" else "复制链接",
                                        fontSize = 14.sp,
                                        fontWeight = if (copiedUrl) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (copiedUrl) Brand.Navy else Brand.Ink
                                    )
                                }
                            }
                        }

                        // 参与者头像墙（自动折行微胶囊，一眼看全所有人不裁切）
                        if (participants.isNotEmpty()) {
                            Column {
                                Text(
                                    "参与者（${participants.size}）",
                                    fontSize = 11.5.sp,
                                    color = Brand.Muted,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                                )
                                DrawerGroupCard {
                                    FlowRow(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        participants.forEach { p ->
                                            Row(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFF4F6FA))
                                                    .border(0.6.dp, Brand.Border, CircleShape)
                                                    .padding(start = 4.dp, end = 10.dp, top = 3.5.dp, bottom = 3.5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                ActorAvatar(p.type, p.id, p.name, p.avatarUrl, size = 24.dp, badgeSurfaceColor = Color(0xFFF4F6FA))
                                                Text(
                                                    p.name,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Brand.Ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 任务说明（超长自动折叠，避免把下方的产物与子任务顶出几屏外）
                        Column {
                            val desc = iss.description.trim()
                            val descLong = remember(desc) { desc.length > 260 || desc.count { it == '\n' } > 7 }
                            var descExpanded by remember(iss.id, desc.length) { mutableStateOf(false) }
                            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("任务说明", fontSize = 11.5.sp, color = Brand.Muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (descLong && descExpanded) {
                                    Text(
                                        "收起",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Brand.Navy,
                                        modifier = Modifier.pressOutset(6.dp, 2.dp, RoundedCornerShape(6.dp)) { descExpanded = false }
                                    )
                                }
                            }
                            DrawerGroupCard {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    if (desc.isBlank()) {
                                        Text("暂无说明", fontSize = 12.5.sp, color = Brand.Subtle)
                                    } else {
                                        CollapsibleContentBox(
                                            collapsible = descLong,
                                            expanded = descExpanded,
                                            onToggle = { descExpanded = !descExpanded },
                                            fadeColor = Color.White,
                                            collapsedMaxHeight = 180.dp,
                                            expandLabel = "展开全部说明",
                                            collapseLabel = "收起说明"
                                        ) {
                                            SelectionContainer { Markdown(desc, api = api) }
                                        }
                                    }
                                    if (iss.reactions.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
                                        Spacer(Modifier.height(8.dp))
                                        ReactionBar(
                                            reactions = iss.reactions,
                                            myId = myId,
                                            onToggle = onToggleIssueReaction,
                                            onOpenPicker = onOpenIssueEmojiPicker
                                        )
                                    }
                                }
                            }
                        }

                        // 产物与文件（文件较多时默认展示前 4 项，支持一键展开/收起）
                        Column {
                            Text(
                                "产物与文件（${attachments.size}）",
                                fontSize = 11.5.sp,
                                color = Brand.Muted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                            )
                            DrawerGroupCard {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    if (attachments.isEmpty()) {
                                        Text("暂无文件或图片产物", fontSize = 12.sp, color = Brand.Subtle)
                                    } else {
                                        val imgs = attachments.filter { it.isImage() }
                                        val files = attachments.filterNot { it.isImage() }
                                        var filesExpanded by remember(iss.id, files.size) { mutableStateOf(false) }
                                        val shownFiles = if (filesExpanded || files.size <= 4) files else files.take(4)
                                        if (imgs.isNotEmpty()) {
                                            MediaGallery(api, imgs.map { it.toMediaRef() })
                                            if (files.isNotEmpty()) Spacer(Modifier.height(8.dp))
                                        }
                                        shownFiles.forEach { a ->
                                            when {
                                                a.isVideo() -> VideoCard(api, a.toMediaRef())
                                                a.name.endsWith(".apk", true) -> ApkCard(api, a)
                                                else -> FileAttachmentCard(api, a)
                                            }
                                            Spacer(Modifier.height(6.dp))
                                        }
                                        if (files.size > 4) {
                                            Text(
                                                if (filesExpanded) "收起文件" else "展开其余 ${files.size - 4} 个文件",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Brand.Navy,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .pressOutset(6.dp, 3.dp, RoundedCornerShape(7.dp)) { filesExpanded = !filesExpanded }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 子任务（超过 5 项默认折叠，分组白卡 + 缩进发丝线 + 行内速结）
                        Column {
                            val doneChildCount = remember(children) {
                                children.count { it.status == "done" || it.status == "cancelled" }
                            }
                            Text(
                                if (children.isEmpty()) "子任务（0）" else "子任务（$doneChildCount/${children.size} 已完结）",
                                fontSize = 11.5.sp,
                                color = Brand.Muted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                            )
                            DrawerGroupCard {
                                if (children.isEmpty()) {
                                    Text(
                                        "暂无子任务",
                                        fontSize = 12.sp,
                                        color = Brand.Subtle,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                } else {
                                    var childrenExpanded by remember(iss.id, children.size) { mutableStateOf(false) }
                                    val shownChildren = if (childrenExpanded || children.size <= 5) children else children.take(5)
                                    Column(Modifier.fillMaxWidth()) {
                                        shownChildren.forEachIndexed { idx, c ->
                                            if (idx > 0) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 42.dp, end = 14.dp),
                                                    color = Brand.Hairline,
                                                    thickness = 0.5.dp
                                                )
                                            }
                                            val cActor = if (c.assigneeId.isNotEmpty()) WorkText.actorName(c.assigneeType, c.assigneeId) else ""
                                            val cAvatar = if (c.assigneeId.isNotEmpty()) WorkText.actorAvatar(c.assigneeType, c.assigneeId) else null
                                            val cClosed = c.status == "done" || c.status == "cancelled"
                                            val cUpdating = c.id in statusUpdatingIds
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onOpenChild(c) }
                                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (cActor.isNotEmpty()) {
                                                    ActorAvatar(
                                                        actorType = c.assigneeType,
                                                        actorId = c.assigneeId,
                                                        name = cActor,
                                                        avatarUrl = cAvatar,
                                                        size = 20.dp,
                                                        badgeSurfaceColor = Color.White
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                }
                                                Text(
                                                    c.title.ifEmpty { "（无标题）" },
                                                    fontSize = 13.sp,
                                                    color = if (cClosed) Brand.Muted else Brand.Ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                when {
                                                    cUpdating -> {
                                                        MiniIndigoSpinner(12.dp)
                                                        Spacer(Modifier.width(6.dp))
                                                    }
                                                    cClosed -> {
                                                        Text(
                                                            if (c.status == "cancelled") "已取消" else "已完成",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = Brand.Muted,
                                                            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                    }
                                                    else -> {
                                                        Row(
                                                            Modifier
                                                                .clip(CircleShape)
                                                                .background(Brand.AgentBadgeBg)
                                                                .clickable { onQuickCloseChild(c) }
                                                                .padding(horizontal = 8.5.dp, vertical = 3.5.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                                                        ) {
                                                            AppIcons.Check(Brand.Navy, 10.5.dp)
                                                            Text(
                                                                "结单",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = Brand.Navy,
                                                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                                                            )
                                                        }
                                                        Spacer(Modifier.width(4.dp))
                                                    }
                                                }
                                                AppIcons.ChevronRight(Brand.Subtle, 15.dp)
                                            }
                                        }
                                        if (children.size > 5) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                                color = Brand.Hairline,
                                                thickness = 0.5.dp
                                            )
                                            Text(
                                                if (childrenExpanded) "收起子任务" else "展开其余 ${children.size - 5} 个子任务",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Brand.Navy,
                                                modifier = Modifier
                                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                                    .pressOutset(6.dp, 3.dp, RoundedCornerShape(7.dp)) { childrenExpanded = !childrenExpanded }
                                            )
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
    }
}

@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 11.5.sp,
        color = if (selected) Color.White else Brand.InkSoft,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .shadow(
                elevation = if (selected) 2.dp else 1.5.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = Color(if (selected) 0x181B2550 else 0x101B2550),
                spotColor = Color(if (selected) 0x221B2550 else 0x161B2550)
            )
            .clip(CircleShape)
            .background(if (selected) Brand.Navy else Color.White)
            .then(if (selected) Modifier else Modifier.border(0.65.dp, Color(0x1C1B2550), CircleShape))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.5.dp)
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
    smartDigest: Boolean = true,
    thinkingSummary: WorkCache.CommentThinkingInfo? = null,
    onFillDecision: ((String) -> Unit)? = null,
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
    val preToolVer = WorkCache.commentPreToolVersion.intValue
    val agentPreTool = remember(e.id, preToolVer, isAgent) {
        if (isAgent) WorkCache.getCommentPreToolNarrations(e.id) else null
    }
    val agentDisplayContent = remember(e.id, e.content, isAgent, agentPreTool) {
        if (isAgent && e.content.isNotBlank()) cleanAssistantReplyText(e.content, agentPreTool) else e.content.trim()
    }
    val text = e.content.replace(Regex("!(?:file)?\\[[^\\]]*]\\(/api/attachments/[^)]*\\)"), "").trim()
    val triggerLongPress: () -> Unit = {
        if (!sendingHint) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onOpenActions()
        }
    }
    val quote: @Composable () -> Unit = {
        if (parent != null) {
            val parentSrc = if (parent.actorType == "agent") {
                cleanAssistantReplyText(parent.content, WorkCache.getCommentPreToolNarrations(parent.id))
            } else parent.content
            Text(
                "↪ 回复 ${WorkText.actorName(parent.actorType, parent.actorId, parent.actorName)}：${Notify.cleanSummary(parentSrc, false, 0)}",
                fontSize = 12.sp, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
    }
    val refSource = if (isAgent) agentDisplayContent else e.content
    val referenced = remember(e.id, refSource) {
        Regex("/api/attachments/([0-9a-fA-F-]{36})/").findAll(refSource).map { it.groupValues[1] }.toSet()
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
                val bubbleShape = RoundedCornerShape(19.dp, 19.dp, 6.dp, 19.dp)
                Column(
                    Modifier.widthIn(max = 300.dp)
                        .shadow(
                            elevation = 4.5.dp,
                            shape = bubbleShape,
                            clip = false,
                            ambientColor = Brand.BubbleMeShadowAmbient,
                            spotColor = Brand.BubbleMeShadowSpot
                        )
                        .liquidGlassUserBubble(bubbleShape)
                        .clip(bubbleShape)
                        .combinedClickable(
                            onClick = onTapContent,
                            onLongClick = triggerLongPress
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (text.isNotEmpty() && text != "（见图片）") {
                        val isLongMine = text.length > 420 || text.count { it == '\n' } > 12
                        var mineExpanded by remember(e.id) { mutableStateOf(false) }
                        CollapsibleContentBox(
                            collapsible = isLongMine,
                            expanded = mineExpanded,
                            onToggle = { mineExpanded = !mineExpanded },
                            fadeColor = Brand.BubbleMeFade,
                            collapsedMaxHeight = 220.dp
                        ) {
                            Markdown(e.content.trim(), api = api, atts = e.atts)
                        }
                    }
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
                    fontSize = 11.sp,
                    color = if (sendingHint) Brand.Navy else Brand.Muted,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(top = 3.dp, end = 4.dp)
                )
            }
        }
        // 智能体消息卡片（柔白大圆角卡片 + 宽漫射影，长按弹出飞书风格底部操作卡）
        isAgent -> {
            val cardShape = RoundedCornerShape(18.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .shadow(3.dp, cardShape, ambientColor = Brand.CardAmbient, spotColor = Brand.CardSpot)
                    .clip(cardShape)
                    .background(Color.White)
                    .border(0.5.dp, Color(0x0A181E3E), cardShape)
                    .combinedClickable(
                        onClick = onTapContent,
                        onLongClick = triggerLongPress
                    )
                    .padding(start = 15.dp, end = 15.dp, top = 12.dp, bottom = 13.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val canMentionThisAgent = AppState.canInvokeAgent(e.actorId)
                    Box(
                        Modifier
                            .then(
                                if (canMentionThisAgent) Modifier.clickable { onQuickMention(MentionTarget("agent", e.actorId, name, avatarUrl)) }
                                else Modifier
                            )
                    ) {
                        ActorAvatar("agent", e.actorId, name, avatarUrl, size = 24.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        foldDisplayName(name, 16),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "智能体",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.AgentBadgeFg,
                        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Brand.AgentBadgeBg)
                            .padding(horizontal = 6.5.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        timeLabel(e.createdAt),
                        fontSize = 11.sp,
                        color = Brand.Muted,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (thinkingSummary != null && (thinkingSummary.nodes.isNotEmpty() || thinkingSummary.tokPerSec != null || thinkingSummary.breakdown != null)) {
                    SettledThinkingSummary(
                        nodes = thinkingSummary.nodes,
                        elapsedMs = thinkingSummary.elapsedMs,
                        tokPerSec = thinkingSummary.tokPerSec,
                        breakdown = thinkingSummary.breakdown,
                    )
                }
                quote()
                val digest = remember(e.id, agentDisplayContent, smartDigest) {
                    if (smartDigest && agentDisplayContent.isNotBlank()) {
                        buildReplyDigest(agentDisplayContent, alreadyCleaned = true)
                    } else null
                }
                if (agentDisplayContent.isNotBlank() || e.atts.isEmpty()) {
                    if (digest != null) {
                        ReplyDigestView(
                            digest = digest,
                            raw = agentDisplayContent,
                            api = api,
                            atts = e.atts,
                            onFillInput = onFillDecision,
                            stableKey = e.id,
                        )
                    } else {
                        val reveal = remember(e.id) { AppState.shouldReveal(e.id, e.createdAt) }
                        Markdown(agentDisplayContent.ifEmpty { "（空）" }, api = api, atts = e.atts, reveal = reveal)
                    }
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
        // 同事或系统消息气泡（左对齐，真人同事用同源冷雾浅灰瓷底与智能体全宽白卡分层）
        else -> {
            val isHuman = e.actorType == "member"
            val colBg = if (isHuman) Brand.BubbleHumanBg else Color(0xFFFAFAFC)
            val colBorder = if (isHuman) Color(0x12181E3E) else Color(0x0E181E3E)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(Modifier.clip(CircleShape).clickable(enabled = isHuman) { onQuickMention(MentionTarget("member", e.actorId, name, avatarUrl)) }) {
                    Avatar(name, avatarUrl, size = 32.dp)
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Brand.InkSoft)
                        if (isHuman) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "同事",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.HumanBadgeFg,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Brand.HumanBadgeBg)
                                    .padding(horizontal = 6.5.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            timeLabel(e.createdAt),
                            fontSize = 11.sp,
                            color = Brand.Muted,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    quote()
                    val bubbleShape = RoundedCornerShape(6.dp, 19.dp, 19.dp, 19.dp)
                    Column(
                        Modifier.widthIn(max = 290.dp)
                            .clip(bubbleShape)
                            .background(colBg, bubbleShape)
                            .border(0.5.dp, colBorder, bubbleShape)
                            .combinedClickable(
                                onClick = onTapContent,
                                onLongClick = triggerLongPress
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        if (e.content.isNotBlank() || e.atts.isEmpty()) {
                            val colBody = e.content.trim().ifEmpty { "（空）" }
                            val isLongCol = colBody.length > 420 || colBody.count { it == '\n' } > 12
                            var colExpanded by remember(e.id) { mutableStateOf(false) }
                            CollapsibleContentBox(
                                collapsible = isLongCol,
                                expanded = colExpanded,
                                onToggle = { colExpanded = !colExpanded },
                                fadeColor = colBg,
                                collapsedMaxHeight = 220.dp
                            ) {
                                Markdown(colBody, api = api, atts = e.atts)
                            }
                        }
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

/** 分享弹层公用同事选择器：中文拼音排序、已选置前、≥8 人自动带实时搜索、深靛选中环。 */
@Composable
private fun ShareColleagueRow(
    allMembers: List<Member>,
    selectedIds: Set<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggle: (String) -> Unit,
    avatarSize: Dp = 36.dp,
) {
    val q = query.trim()
    val displayMembers = remember(allMembers, selectedIds, q) {
        val sorted = allMembers.sortedWith { a, b ->
            val sa = a.userId in selectedIds
            val sb = b.userId in selectedIds
            if (sa != sb) if (sa) -1 else 1
            else AppState.compareDisplayNames(a.name, b.name)
        }
        if (q.isEmpty()) sorted else sorted.filter { it.name.contains(q, ignoreCase = true) }
    }

    if (allMembers.size >= 8 || q.isNotEmpty()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brand.Surface)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcons.Search(Brand.Subtle, 14.dp)
            Spacer(Modifier.width(7.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("搜同事姓名…", fontSize = 12.5.sp, color = Brand.Subtle)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 12.5.sp, color = Brand.Ink),
                    cursorBrush = SolidColor(Brand.Ink),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Default.Close,
                    "清空",
                    tint = Brand.Subtle,
                    modifier = Modifier.size(14.dp).clickable { onQueryChange("") }
                )
            }
        }
    }

    if (displayMembers.isEmpty()) {
        Text("没有匹配的同事", fontSize = 12.sp, color = Brand.Subtle, modifier = Modifier.padding(vertical = 8.dp))
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            displayMembers.forEach { m ->
                val sel = m.userId in selectedIds
                Column(
                    Modifier
                        .width(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggle(m.userId) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .border(if (sel) 2.dp else 0.dp, if (sel) Brand.Navy else Color.Transparent, CircleShape)
                                .padding(2.dp)
                        ) {
                            Avatar(m.name, m.avatarUrl, size = avatarSize)
                        }
                        if (sel) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .padding(1.2.dp)
                                    .clip(CircleShape)
                                    .background(Brand.Navy),
                                contentAlignment = Alignment.Center
                            ) {
                                AppIcons.Check(Color.White, 8.dp)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        m.name,
                        fontSize = 11.sp,
                        color = if (sel) Brand.Navy else Brand.InkSoft,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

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

    val membersVer = AppState.membersVersion.intValue
    val members = remember(membersVer, myId) {
        AppState.members.values
            .filter { it.userId.isNotEmpty() && it.userId != myId }
            .sortedWith { a, b -> AppState.compareDisplayNames(a.name, b.name) }
    }
    var memberQuery by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    // false = 在当前任务内发引用消息 @同事（不惊动智能体）；true = 转发形成一条新的站内讨论消息发给同事
    var createNewThread by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        io { api.members() }.onSuccess { map ->
            if (map.isNotEmpty()) io { LocalStore.saveMembers(scopeKey, map) }
        }
    }

    val authorName = comment?.let { WorkText.actorName(it.actorType, it.actorId, it.actorName) }.orEmpty()
    val rawCommentSource = if (comment != null && comment.actorType == "agent") {
        cleanAssistantReplyText(comment.content, WorkCache.getCommentPreToolNarrations(comment.id))
    } else comment?.content.orEmpty()
    val rawCommentText = rawCommentSource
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
    LiquidGlassModalSheet(
        onDismissRequest = { if (!sending) onDismiss() },
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp)
        ) {
            SheetHeaderBar(title = "分享", onClose = { if (!sending) onDismiss() })
            Spacer(Modifier.height(12.dp))

            // 分享内容预览卡片
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(Brand.Surface)
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                if (comment != null && issueTitle.isNotEmpty()) {
                    Text(
                        issueTitle,
                        fontSize = 12.sp,
                        color = Brand.Muted,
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
                style = BrandType.CaptionNum,
                color = Brand.Muted,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(8.dp))
            if (members.isEmpty()) {
                Text("暂无可选同事", fontSize = 12.5.sp, color = Brand.Subtle)
            } else {
                ShareColleagueRow(
                    allMembers = members,
                    selectedIds = selectedIds,
                    query = memberQuery,
                    onQueryChange = { memberQuery = it },
                    onToggle = { uid ->
                        selectedIds = if (uid in selectedIds) selectedIds - uid else selectedIds + uid
                    },
                    avatarSize = 36.dp
                )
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
                    .background(if (canSend) Brand.Navy else Brand.PrimaryActionDisabled)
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
    val membersVer = AppState.membersVersion.intValue
    val members = remember(membersVer, myId) {
        AppState.members.values
            .filter { it.userId.isNotEmpty() && it.userId != myId }
            .sortedWith { a, b -> AppState.compareDisplayNames(a.name, b.name) }
    }
    var memberQuery by remember { mutableStateOf("") }
    var invitedIds by remember { mutableStateOf(setOf<String>()) }
    var creating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var created by remember { mutableStateOf<Triple<IssueBrief, String, String>?>(null) }

    LaunchedEffect(Unit) {
        io { api.members() }.onSuccess { map ->
            if (map.isNotEmpty()) io { LocalStore.saveMembers(scopeKey, map) }
        }
    }

    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LiquidGlassModalSheet(
        onDismissRequest = { if (!creating) onDismiss() },
        sheetState = state,
        style = LiquidGlassSheetStyle.TALL_READER,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp)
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
                        Text(url, fontSize = 12.5.sp, color = Brand.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                            .background(Brand.Navy)
                            .clickable { onOpenCreatedIssue(iss) }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("进入讨论", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            } else {
                SheetHeaderBar(title = "分享", onClose = { if (!creating) onDismiss() })

                if (members.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (invitedIds.isEmpty()) "同事" else "同事 · ${invitedIds.size}",
                        style = BrandType.CaptionNum,
                        color = Brand.Muted,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(8.dp))
                    ShareColleagueRow(
                        allMembers = members,
                        selectedIds = invitedIds,
                        query = memberQuery,
                        onQueryChange = { memberQuery = it },
                        onToggle = { uid ->
                            invitedIds = if (uid in invitedIds) invitedIds - uid else invitedIds + uid
                        },
                        avatarSize = 34.dp
                    )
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
                Text("主题", fontSize = 12.sp, color = Brand.Muted, fontWeight = FontWeight.Medium)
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
                        .background(if (canCreate) Brand.Navy else Brand.PrimaryActionDisabled)
                        .clickable(enabled = canCreate) {
                            creating = true
                            errorMsg = ""
                            val body = buildString {
                                append("由 **$myName** 从与 **$agentName** 的对话分享：\n\n")
                                if (singleOnly && focusMsg != null) {
                                    val cleanFocus = if (focusMsg.role != "user" && !focusMsg.failed) {
                                        cleanAssistantReplyText(
                                            focusMsg.content,
                                            focusMsg.taskId?.let { AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it) }
                                        )
                                    } else focusMsg.content.trim()
                                    append(cleanFocus)
                                } else {
                                    allMsgs.takeLast(12).forEach { msg ->
                                        val speaker = if (msg.role == "user") myName else agentName
                                        val cleanMsg = if (msg.role != "user" && !msg.failed) {
                                            cleanAssistantReplyText(
                                                msg.content,
                                                msg.taskId?.let { AppState.preToolNarrations[it] ?: LocalStore.loadPreToolNarrations(it) }
                                            )
                                        } else msg.content.trim()
                                        append("### $speaker\n")
                                        append(cleanMsg.ifEmpty { "（附件消息）" })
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

/** 表情回应条（飞书风格）：胶囊内直接展示「表情 | 回复人姓名」，点击即时切换自己的回应，长按展开全部回应人明细抽屉。 */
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
    val membersVer = AppState.membersVersion.intValue
    val agentsVer = AppState.agentsVersion.intValue
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val grouped = remember(reactions) {
        val map = LinkedHashMap<String, MutableList<Reaction>>()
        reactions.forEach { r -> map.getOrPut(r.emoji) { mutableListOf() }.add(r) }
        map.entries.map { it.key to it.value.toList() }
    }
    var detailEmoji by remember { mutableStateOf<String?>(null) }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (alignEnd) Alignment.End else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = if (alignEnd) Modifier.fillMaxWidth() else Modifier
    ) {
        grouped.forEach { (emoji, list) ->
            val mine = list.any { it.actorType == "member" && it.actorId == myId }
            val resolvedNames = remember(list, membersVer, agentsVer, myId) {
                list.map { r ->
                    val raw = WorkText.actorName(r.actorType, r.actorId)
                    val fixed = if (raw == "同事" && r.actorType == "member" && r.actorId == myId) "我" else raw
                    foldDisplayName(fixed, 10)
                }.distinct()
            }
            val label = when {
                resolvedNames.isEmpty() -> "${list.size}"
                resolvedNames.size <= 3 -> resolvedNames.joinToString("、")
                else -> "${resolvedNames.take(2).joinToString("、")} 等 ${resolvedNames.size} 人"
            }
            val shape = RoundedCornerShape(13.dp)
            Row(
                Modifier
                    .widthIn(max = 260.dp)
                    .clip(shape)
                    .background(if (mine) Brand.LavenderSoft else Color(0xFFF3F5FA))
                    .border(0.7.dp, if (mine) Brand.Navy.copy(alpha = 0.38f) else Brand.Border, shape)
                    .combinedClickable(
                        onClick = { onToggle(emoji) },
                        onLongClick = { detailEmoji = emoji }
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    emoji,
                    fontSize = 13.sp,
                    style = TextStyle(platformStyle = noFontPad)
                )
                Box(
                    Modifier
                        .padding(horizontal = 5.dp)
                        .width(0.8.dp)
                        .height(10.dp)
                        .background(if (mine) Brand.Navy.copy(alpha = 0.22f) else Color(0xFFD5DAE5))
                )
                Text(
                    label,
                    fontSize = 11.5.sp,
                    fontWeight = if (mine) FontWeight.Medium else FontWeight.Normal,
                    color = if (mine) Brand.Navy else Brand.InkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = noFontPad)
                )
            }
        }
        val addShape = RoundedCornerShape(13.dp)
        Row(
            Modifier
                .clip(addShape)
                .background(Color(0xFFF3F5FA))
                .border(0.6.dp, Brand.Border, addShape)
                .clickable(onClick = onOpenPicker)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (reactions.isEmpty()) "☺ 回应" else "+",
                fontSize = 11.5.sp,
                color = Brand.Muted,
                fontWeight = FontWeight.Medium,
                style = TextStyle(platformStyle = noFontPad)
            )
        }
    }

    val activeDetailEmoji = detailEmoji
    if (activeDetailEmoji != null && grouped.isNotEmpty()) {
        ReactionDetailSheet(
            grouped = grouped,
            initialEmoji = activeDetailEmoji,
            myId = myId,
            onDismiss = { detailEmoji = null }
        )
    }
}

/** 表情回应明细抽屉：顶部按表情分签切换，下方展示完整回复人头像与姓名列表。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReactionDetailSheet(
    grouped: List<Pair<String, List<Reaction>>>,
    initialEmoji: String,
    myId: String,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val membersVer = AppState.membersVersion.intValue
    val agentsVer = AppState.agentsVersion.intValue
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    var selectedEmoji by remember(initialEmoji, grouped) {
        mutableStateOf(
            if (grouped.any { it.first == initialEmoji }) initialEmoji
            else grouped.firstOrNull()?.first.orEmpty()
        )
    }
    val currentReactors = remember(grouped, selectedEmoji) {
        grouped.firstOrNull { it.first == selectedEmoji }?.second.orEmpty()
    }

    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 18.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                grouped.forEach { (emoji, list) ->
                    val sel = emoji == selectedEmoji
                    val chipShape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier
                            .clip(chipShape)
                            .background(if (sel) Brand.LavenderSoft else Color(0xFFF3F5FA))
                            .border(0.7.dp, if (sel) Brand.Navy.copy(alpha = 0.4f) else Brand.Border, chipShape)
                            .clickable { selectedEmoji = emoji }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(emoji, fontSize = 14.sp, style = TextStyle(platformStyle = noFontPad))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${list.size}",
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (sel) Brand.Navy else Brand.InkSoft,
                            style = TextStyle(platformStyle = noFontPad)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Brand.Border, thickness = 0.5.dp)
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                currentReactors.forEach { r ->
                    val rawName = remember(r.actorType, r.actorId, membersVer, agentsVer) {
                        WorkText.actorName(r.actorType, r.actorId)
                    }
                    val displayName = if (rawName == "同事" && r.actorType == "member" && r.actorId == myId) "我" else rawName
                    val avatarUrl = remember(r.actorType, r.actorId, membersVer, agentsVer) {
                        WorkText.actorAvatar(r.actorType, r.actorId)
                    }
                    val tag = when {
                        r.actorType == "agent" -> "智能体"
                        r.actorType == "member" && r.actorId == myId -> "自己"
                        else -> ""
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActorAvatar(r.actorType, r.actorId, displayName, avatarUrl, size = 30.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            displayName,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(platformStyle = noFontPad),
                            modifier = Modifier.weight(1f)
                        )
                        if (tag.isNotEmpty()) {
                            Text(
                                tag,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (r.actorType == "agent") Brand.AgentBadgeFg else Brand.Muted,
                                style = TextStyle(platformStyle = noFontPad)
                            )
                        }
                    }
                }
            }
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
    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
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
    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("长按拖选所需文本", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink, modifier = Modifier.weight(1f))
                Text(
                    "完成",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            DisableFocusAutoScroll {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiPickerSheet(
    activeEmojis: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.FLOATING_ISLAND,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) {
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
fun CountBadge(n: Int, modifier: Modifier = Modifier, bg: Color = Brand.Navy) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fixed = with(density) { (10f / fontScale).sp }
    Box(
        modifier
            .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
            .background(bg, RoundedCornerShape(50))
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


/**
 * 群聊页流首第 0 条「任务源头卡」：
 * 短说明完整直出；长说明（如数千字 PRD）固定 132dp 预览配极简纸张折缝，
 * 点击打开 78% 杂志留白底部精读抽屉——流内卡片高度恒定不变，彻底杜绝 reverseLayout 顶栏圆点抖动与讨论流被顶飞。
 */
@Composable
private fun TaskOriginStreamCard(
    api: Api,
    iss: IssueBrief,
    myId: String,
    atts: List<Att> = emptyList(),
    onToggleReaction: (String) -> Unit = {},
    onOpenEmojiPicker: () -> Unit = {},
    onBeforeOpenSheet: () -> Unit = {},
) {
    val desc = iss.description.trim()
    if (desc.isEmpty()) return
    val view = LocalView.current
    var showDetailSheet by remember(iss.id) { mutableStateOf(false) }

    val allBlocks = remember(desc) {
        MarkdownCache.get(desc) ?: parseMarkdown(desc).also { MarkdownCache.put(desc, it) }
    }
    val hasHeavy = remember(desc, allBlocks, atts) {
        desc.contains("![") || desc.contains("```") || allBlocks.any {
            it is MdBlock.Code || it is MdBlock.Table || it is MdBlock.Gallery || it is MdBlock.Video ||
                it is MdBlock.Audio || it is MdBlock.ApkLink || it is MdBlock.PgyerLink ||
                it is MdBlock.InlineApkProbe || it is MdBlock.RawHtml ||
                extractBlockInlineApkTargets(it, atts).isNotEmpty()
        }
    }
    val long = remember(desc, allBlocks, hasHeavy) {
        desc.length > 200 || desc.count { it == '\n' } > 5 || allBlocks.size > 5 || hasHeavy
    }
    val previewBlocks = remember(allBlocks) { allBlocks.take(6) }

    val curSt = iss.status.ifEmpty { "todo" }
    val dotColor = when (curSt) {
        "todo", "backlog" -> Brand.Subtle
        "in_progress" -> Brand.Navy
        "in_review" -> Brand.IndigoAccent
        "blocked" -> Brand.Warning
        "done" -> Brand.Success
        "cancelled" -> Brand.BorderStrong
        else -> Brand.Muted
    }
    val creatorLabel = remember(iss.creatorType, iss.creatorId) {
        if (iss.creatorId.isNotEmpty()) {
            "${foldDisplayName(WorkText.actorName(iss.creatorType, iss.creatorId), 10)} 发起"
        } else ""
    }
    val cardShape = RoundedCornerShape(14.dp)
    val openSheet = {
        view.tickHaptic()
        onBeforeOpenSheet()
        showDetailSheet = true
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Color(0xFFF7F8FB))
            .border(0.65.dp, Color(0x0F141822), cardShape)
            .then(
                if (long) Modifier.clickable(onClick = openSheet) else Modifier
            )
            .padding(
                start = 14.dp,
                end = 14.dp,
                top = 12.dp,
                bottom = if (long) 8.dp else 12.dp
            )
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (iss.isChatShare) "任务源头 · 分享内容" else "任务目标",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Brand.Navy,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            Text(
                " · ${WorkText.statusLabel(curSt, iss.statusName)}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (curSt == "in_review") Brand.IndigoAccent else Brand.Muted,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
            Spacer(Modifier.weight(1f))
            if (creatorLabel.isNotEmpty()) {
                Text(
                    creatorLabel,
                    fontSize = 11.sp,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        if (!long) {
            SelectionContainer { Markdown(desc, api = api, atts = atts) }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 132.dp)
                    .clipToBounds()
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(align = Alignment.Top, unbounded = true),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    previewBlocks.forEach { b -> MdBlockView(b, api, atts) }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0x00F7F8FB),
                                0.68f to Color(0xF0F7F8FB),
                                1f to Color(0xFFF7F8FB)
                            )
                        )
                )
            }
            PaperCreaseRow(
                primaryLabel = "展开全部说明",
                metaLabel = approxCharsLabel(desc.length),
                onClick = openSheet
            )
        }
        if (iss.reactions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            ReactionBar(
                reactions = iss.reactions,
                myId = myId,
                onToggle = onToggleReaction,
                onOpenPicker = onOpenEmojiPicker
            )
        }
    }

    if (showDetailSheet) {
        TaskOriginDetailSheet(
            iss = iss,
            api = api,
            atts = atts,
            onDismiss = { showDetailSheet = false }
        )
    }
}

/** 72% 底部生长「活跃工作」快切浮层：与「全部」同源，按已完成未读 → 进行中（顶边冷靛流光）→ 当前 → 最近活跃排序。 */
@Composable
private fun ActiveWorkDeckOverlay(
    progress: Float,
    isInteractive: Boolean,
    currentIssueId: String,
    mutedIssues: Set<String>,
    onDragFraction: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onDismiss: () -> Unit,
    onViewAll: () -> Unit,
    onSelectWork: (InboxGroup) -> Unit,
) {
    val p = progress.coerceIn(0f, 1f)
    DarkStatusBarOverlayEffect(p > 0.25f)
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val topoVer = WorkCache.topologyVersion.intValue
    val groups = remember(WorkCache.items, WorkCache.activeTasks, WorkCache.childActiveTasks, currentIssueId, topoVer) {
        buildActiveWorkDeckGroups(
            inboxItems = WorkCache.items,
            activeTasks = WorkCache.activeTasks,
            childActiveTasks = WorkCache.childActiveTasks,
            currentIssueId = currentIssueId,
        )
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .zIndex(20f)
    ) {
        val sheetHeightPx = with(density) { (maxHeight * 0.72f).toPx().coerceAtLeast(1f) }
        val sheetOffsetY = ((1f - p) * sheetHeightPx).roundToInt()

        // 顶露 28% 退后原任务页的微暗遮罩：仅展开态可点击，收起动画期间彻底透传不吃输入栏点击
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f * p))
                .then(
                    if (isInteractive) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                    } else Modifier
                )
        )

        val bodyPullDown = remember(sheetHeightPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f && !listState.canScrollBackward) {
                        onDragFraction(-available.y / sheetHeightPx)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }
                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (p < 0.995f) onDragEnd(available.y)
                    return Velocity.Zero
                }
            }
        }

        val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        val workDeckDensity = LocalDensity.current
        var workDeckHeaderPx by remember { mutableIntStateOf(with(workDeckDensity) { 64.dp.roundToPx() }) }
        val workDeckHeaderDp = with(workDeckDensity) { workDeckHeaderPx.toDp() }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.56f)
                .offset { IntOffset(0, sheetOffsetY) }
                .shadow(20.dp, sheetShape, ambientColor = Color(0x28000000), spotColor = Color(0x28000000))
                .clip(sheetShape)
                .background(Color(0xFFF4F5F9))
                .then(
                    if (isInteractive) {
                        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    } else Modifier
                )
                .navigationBarsPadding()
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFFF4F5F9))
            ) {
                if (groups.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(top = workDeckHeaderDp), contentAlignment = Alignment.Center) {
                        Text("暂无活跃工作", fontSize = 13.5.sp, color = Brand.Subtle)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(bodyPullDown),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = workDeckHeaderDp + 4.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        itemsIndexed(groups, key = { _, g -> g.rootIssueId.ifEmpty { g.key } }) { idx, g ->
                            val rid = g.rootIssueId
                            val act = WorkCache.activeTasks[rid]
                            val childAct = g.memberIssueIds.firstNotNullOfOrNull { mid ->
                                if (mid != rid) WorkCache.activeTasks[mid] else null
                            } ?: WorkCache.childActiveTasks[rid]
                            InboxCard(
                                g = g,
                                inProgress = rid in WorkCache.inProgressIssueIds ||
                                    g.memberIssueIds.any { it in WorkCache.inProgressIssueIds } ||
                                    g.activeSubCount > 0 ||
                                    g.latest.issueStatus == "in_progress",
                                activeTask = act,
                                childActiveTask = childAct,
                                phaseOffset = (idx * 0.27f) % 1f,
                                muted = rid in mutedIssues,
                                isCurrent = currentIssueId == rid || currentIssueId in g.memberIssueIds,
                                cardStyle = true,
                                onClick = { onSelectWork(g) }
                            )
                        }
                    }
                }
            }

            // 顶部浮动液态玻璃把手里栏
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .onSizeChanged { workDeckHeaderPx = it.height }
                    .background(
                        Brush.verticalGradient(
                            0.00f to Color(0xFFF4F5F9),
                            0.65f to Color(0xFFF4F5F9).copy(alpha = 0.88f),
                            1.00f to Color.Transparent
                        )
                    )
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dy -> onDragFraction(-dy / sheetHeightPx) },
                        onDragStopped = { vy -> onDragEnd(vy) }
                    )
                    .padding(top = 10.dp, bottom = 12.dp, start = 18.dp, end = 14.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Brand.BorderStrong)
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "活跃工作",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink
                    )
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onViewAll)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("全部", fontSize = 13.sp, color = Brand.Muted)
                        AppIcons.ChevronRight(Brand.Subtle, 14.dp)
                    }
                }
            }
        }
    }
}
