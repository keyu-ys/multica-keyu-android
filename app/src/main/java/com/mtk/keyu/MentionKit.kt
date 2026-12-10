package com.mtk.keyu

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 聊天页与工作页共用的 `@` 提及数据结构、协议编解码、输入框实时高亮与原生分组提及面板。
 */
internal data class MentionTarget(
    val type: String, // "agent" | "squad" | "member" | "all"
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val offline: Boolean = false,
    val subLabel: String = "",
    val isCurrent: Boolean = false,
    val isMine: Boolean = false,
    val ownerLabel: String = "",
)

internal val MENTION_LINK_RE = Regex("\\[([^\\]]+)]\\(mention://(agent|squad|member|all)/([0-9a-fA-F-]+|all)\\)")
internal val ANY_MENTION_LINK_RE = Regex("\\[([^\\]]+)]\\(mention://([a-zA-Z0-9_-]+)/([^)\\s]+)\\)")
private val TRUNCATED_MENTION_TAIL_RE = Regex("\\[([^\\]]+)]\\(mention://[^)]*$")

/**
 * 解析输入框光标前正在输入的 `@` 查询词：
 * - 允许中文句中直接打 `@`（仅排除邮箱等 ASCII 字母数字/点/下划线紧跟 `@` 的场景）；
 * - 兼容名字里带空格的对象（如 `UI 助手`、`Code Reviewer`）；
 * - 已选中或继续输入正文时自动收起面板。
 */
internal fun trailingAtQuery(text: String, knownNames: Collection<String> = emptyList()): String? {
    val lastAt = text.lastIndexOf('@')
    if (lastAt < 0) return null
    if (lastAt > 0) {
        val prev = text[lastAt - 1]
        if (prev == '[' || prev in 'a'..'z' || prev in 'A'..'Z' || prev in '0'..'9' || prev == '.' || prev == '_') {
            return null
        }
    }
    val after = text.substring(lastAt + 1)
    if (after.length > 32 || after.contains('\n')) return null
    if (after.contains("](mention://")) return null
    if (after.isEmpty()) return ""
    if (after.any { it == ' ' || it == '\t' || it in "，。！？；：、" }) {
        val trimmed = after.trimEnd()
        if (trimmed.isEmpty()) return null
        if (after.endsWith(" ") && knownNames.any { it.equals(trimmed, ignoreCase = true) }) return null
        val matchesAny = knownNames.any { it.contains(trimmed, ignoreCase = true) }
        return if (matchesAny) after else null
    }
    return after
}

/**
 * 将输入框里的 `@名字`（以及按需 `@all` / `@所有人`）转为 Multica 服务端协议 `[@名字](mention://type/id)`。
 */
internal fun resolveMentionsForProtocol(
    rawText: String,
    picked: Map<String, MentionTarget>,
    knownTargets: List<MentionTarget>,
    allowAll: Boolean = true,
): String {
    if (rawText.isBlank() || !rawText.contains('@')) return rawText.trim()
    val byName = LinkedHashMap<String, MentionTarget>()
    picked.values.forEach { byName[it.name.lowercase()] = it }
    knownTargets.forEach { byName.putIfAbsent(it.name.lowercase(), it) }
    if (allowAll) {
        byName.putIfAbsent("all", MentionTarget("all", "all", "all", null))
        byName.putIfAbsent("所有人", MentionTarget("all", "all", "所有人", null))
    }

    val sorted = byName.values.sortedByDescending { it.name.length }
    var out = rawText
    for (t in sorted) {
        val token = "@${t.name}"
        if (!out.contains(token, ignoreCase = true)) continue
        val escaped = Regex.escape(token)
        val lastChar = t.name.lastOrNull()
        val tailBoundary = if (lastChar != null && (lastChar in 'a'..'z' || lastChar in 'A'..'Z' || lastChar in '0'..'9' || lastChar == '_' || lastChar == '-')) {
            "(?![A-Za-z0-9_-])"
        } else ""
        val re = Regex("(?<!\\[)$escaped$tailBoundary(?!\\]\\(mention://)", RegexOption.IGNORE_CASE)
        if (re.containsMatchIn(out)) {
            val label = if (t.type == "all") "all" else t.name
            out = re.replace(out) { "[@$label](mention://${t.type}/${t.id})" }
        }
    }
    return out.trim()
}

/**
 * 判断草稿是否仅包含 `@对象`（无任何正文文案），用于拦截旧版遗留或未完待续的裸 `@` 占坑。
 */
internal fun isBareMentionOnlyText(rawText: String, knownNames: Collection<String>): Boolean {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty() || !trimmed.startsWith('@') || trimmed.contains('\n')) return false
    val sortedNames = knownNames
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
        .sortedByDescending { it.length }
        .toList()
    var rest = trimmed
    while (rest.startsWith('@')) {
        val afterAt = rest.substring(1)
        val matched = sortedNames.firstOrNull { name ->
            afterAt.startsWith(name, ignoreCase = true) &&
                (afterAt.length == name.length || afterAt[name.length].isWhitespace())
        } ?: break
        rest = afterAt.substring(matched.length).trimStart()
    }
    if (rest.isEmpty()) return true
    return rest.split(Regex("\\s+")).all { it.startsWith('@') }
}

/**
 * 将含 `[@名称](mention://type/id)` 或 `[TASK-123](mention://issue/id)` 的文本还原为干净的可读文本，
 * 供复制、引用回复、重新编辑、会话标题等场景使用，杜绝露出原始协议串（兼容被服务端截断的残缺尾部）。
 */
internal fun stripMentionProtocolForDisplay(rawText: String): String {
    if (!rawText.contains("](mention://")) return rawText
    val clean = ANY_MENTION_LINK_RE.replace(rawText) { m ->
        val label = m.groupValues[1]
        val type = m.groupValues[2].lowercase()
        val isEntity = type == "issue" || type == "doc" || type == "project"
        if (isEntity || label.startsWith("@")) label else "@$label"
    }
    return if (clean.contains("](mention://")) {
        TRUNCATED_MENTION_TAIL_RE.replace(clean) { m ->
            val label = m.groupValues[1]
            if (label.startsWith("@")) label else "@$label"
        }
    } else clean
}

/**
 * 将含 `[@名称](mention://type/id)`、`[TASK-123](mention://issue/id)` 以及纯文本任务编号（如 `TASK-123`）
 * 渲染为带冷雾深靛高亮与可点击跳转的 AnnotatedString，供聊天用户气泡、排队消息栏等非 Markdown 文本场景使用。
 */
internal fun buildMentionStyledText(
    rawText: String,
    issuePrefix: String = AppState.workspaceIssuePrefix.value,
): AnnotatedString {
    val hasProtocol = rawText.contains("](mention://")
    val hasIssueCandidate = issuePrefix.isNotEmpty() && rawText.contains('-')
    if (!hasProtocol && !hasIssueCandidate) return AnnotatedString(rawText)
    val mentionStyle = SpanStyle(
        color = Brand.AtPillFg,
        fontWeight = FontWeight.Medium
    )
    val bubbleIssueStyle = SpanStyle(
        color = Brand.Navy,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    return buildAnnotatedString {
        var idx = 0
        if (hasProtocol) {
            ANY_MENTION_LINK_RE.findAll(rawText).forEach { m ->
                if (m.range.first > idx) {
                    appendPlainWithIssueRefs(rawText.substring(idx, m.range.first), issuePrefix, bubbleIssueStyle, pillKind = "issue_bubble")
                }
                val rawLabel = m.groupValues[1]
                val type = m.groupValues[2].lowercase()
                val id = m.groupValues[3]
                val isIssueRef = type == "issue"
                val isEntityRef = isIssueRef || type == "doc" || type == "project"
                val display = if (isEntityRef || rawLabel.startsWith("@")) rawLabel else "@$rawLabel"
                if (isIssueRef) {
                    val url = "mention://issue/$id"
                    val startIdx = length
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = url,
                            styles = TextLinkStyles(style = bubbleIssueStyle),
                            linkInteractionListener = LinkInteractionListener { InAppLinkRouter.open(url, display) }
                        )
                    ) { append("\u202F$display\u202F") }
                    addStringAnnotation(PILL_BG_TAG, "issue_bubble", startIdx, length)
                } else {
                    withStyle(mentionStyle) { append(display) }
                }
                idx = m.range.last + 1
            }
        }
        if (idx < rawText.length) {
            appendPlainWithIssueRefs(rawText.substring(idx), issuePrefix, bubbleIssueStyle, pillKind = "issue_bubble")
        }
    }
}

/** 从带协议的历史消息里提取 `name -> MentionTarget` 映射，方便「重新编辑」时无缝保留结构化引用。 */
internal fun extractPickedMentionsFromProtocol(
    rawText: String,
    knownTargets: List<MentionTarget>,
): Map<String, MentionTarget> {
    if (!rawText.contains("](mention://")) return emptyMap()
    val byKey = knownTargets.associateBy { "${it.type}:${it.id}" }
    val out = LinkedHashMap<String, MentionTarget>()
    MENTION_LINK_RE.findAll(rawText).forEach { m ->
        val cleanName = m.groupValues[1].removePrefix("@").trim()
        val type = m.groupValues[2]
        val id = m.groupValues[3]
        if (cleanName.isNotEmpty()) {
            val hit = byKey["$type:$id"] ?: MentionTarget(type, id, cleanName, null)
            out[cleanName] = hit
        }
    }
    return out
}

/**
 * 输入框内实时引用高亮（1:1 OffsetMapping.Identity，零光标偏移、零拼音组字干扰）：
 * 仅对已命中的 `@智能体 / @人员 / @小队` 渲染钴蓝加粗高亮，所见即所得。
 */
internal class MentionHighlightTransformation(
    private val knownNames: List<String>,
) : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val raw = text.text
        if (knownNames.isEmpty() || !raw.contains('@')) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val highlightStyle = SpanStyle(
            color = Color(0xFF2B5CE6),
            fontWeight = FontWeight.Medium
        )
        val styled = buildAnnotatedString {
            append(raw)
            for (name in knownNames) {
                if (name.isEmpty()) continue
                val token = "@$name"
                var startIdx = 0
                while (startIdx < raw.length) {
                    val idx = raw.indexOf(token, startIdx, ignoreCase = true)
                    if (idx < 0) break
                    val prevOk = idx == 0 || raw[idx - 1].let { prev ->
                        prev != '[' && prev !in 'a'..'z' && prev !in 'A'..'Z' && prev !in '0'..'9' && prev != '.' && prev != '_'
                    }
                    val endIdx = idx + token.length
                    val lastChar = name.lastOrNull()
                    val nextOk = if (endIdx < raw.length && lastChar != null &&
                        (lastChar in 'a'..'z' || lastChar in 'A'..'Z' || lastChar in '0'..'9' || lastChar == '_' || lastChar == '-')
                    ) {
                        val next = raw[endIdx]
                        next !in 'a'..'z' && next !in 'A'..'Z' && next !in '0'..'9' && next != '_' && next != '-'
                    } else true
                    if (prevOk && nextOk) {
                        addStyle(highlightStyle, idx, endIdx)
                    }
                    startIdx = endIdx
                }
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

private enum class MentionCategory(val label: String) {
    MINE("我的"),
    SHARED("共享"),
    MEMBER("人员"),
    SQUAD("小队"),
}

/**
 * 统一原生 `@` 提及面板（聊天页与工作页共用）：
 * - 极简 4 签（我的 / 共享 / 人员 / 小队，按实际候选按需显现，默认直落「我的」）；
 * - 手打 `@关键词` 时自动跨全量检索且我的智能体优先置顶；
 * - 紧凑纵向单行列表（支持 20+ 智能体/人员快速检索与单手点选，最多露约 4.5 行可顺滑滚）。
 */
@Composable
internal fun UnifiedMentionPickerPanel(
    query: String,
    agents: List<MentionTarget>,
    squads: List<MentionTarget>,
    members: List<MentionTarget>,
    includeAll: Boolean,
    glassBackdrop: LiquidGlassBackdropState? = null,
    glassScrollTick: (() -> Int)? = null,
    glassContentVersion: Int = 0,
    onPick: (MentionTarget) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val q = query.trim()

    val mineAgents = remember(agents) { agents.filter { it.isMine } }
    val sharedAgents = remember(agents) { agents.filter { !it.isMine } }

    val filteredMineAgents = remember(mineAgents, q) {
        if (q.isEmpty()) mineAgents else mineAgents.filter {
            it.name.contains(q, ignoreCase = true) || it.subLabel.contains(q, ignoreCase = true)
        }
    }
    val filteredSharedAgents = remember(sharedAgents, q) {
        if (q.isEmpty()) sharedAgents else sharedAgents.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.subLabel.contains(q, ignoreCase = true) ||
                it.ownerLabel.contains(q, ignoreCase = true)
        }
    }
    val filteredMembers = remember(members, q) {
        if (q.isEmpty()) members else members.filter {
            it.name.contains(q, ignoreCase = true) || it.subLabel.contains(q, ignoreCase = true)
        }
    }
    val filteredSquads = remember(squads, q) {
        if (q.isEmpty()) squads else squads.filter { it.name.contains(q, ignoreCase = true) }
    }
    val showAllTarget = remember(includeAll, q) {
        includeAll && (q.isEmpty() || "all".contains(q, ignoreCase = true) || "所有人".contains(q))
    }

    // 仅露出有候选的分组，默认第一顺位即「我的」
    val availableCats = remember(mineAgents.size, sharedAgents.size, members.size, squads.size, includeAll) {
        buildList {
            if (mineAgents.isNotEmpty()) add(MentionCategory.MINE)
            if (sharedAgents.isNotEmpty()) add(MentionCategory.SHARED)
            if (members.isNotEmpty() || includeAll) add(MentionCategory.MEMBER)
            if (squads.isNotEmpty()) add(MentionCategory.SQUAD)
        }
    }
    var cat by remember { mutableStateOf(availableCats.firstOrNull() ?: MentionCategory.MINE) }
    LaunchedEffect(availableCats) {
        if (cat !in availableCats) {
            cat = availableCats.firstOrNull() ?: MentionCategory.MINE
        }
    }

    val isSearching = q.isNotEmpty()
    val rows = remember(isSearching, cat, filteredMineAgents, filteredSharedAgents, filteredMembers, filteredSquads, showAllTarget) {
        buildList {
            if (isSearching) {
                addAll(filteredMineAgents)
                addAll(filteredSharedAgents)
                if (showAllTarget) {
                    add(MentionTarget("all", "all", "all", null, subLabel = "提醒全体成员"))
                }
                addAll(filteredMembers)
                addAll(filteredSquads)
            } else {
                when (cat) {
                    MentionCategory.MINE -> addAll(filteredMineAgents)
                    MentionCategory.SHARED -> addAll(filteredSharedAgents)
                    MentionCategory.MEMBER -> {
                        if (showAllTarget) {
                            add(MentionTarget("all", "all", "all", null, subLabel = "提醒全体成员"))
                        }
                        addAll(filteredMembers)
                    }
                    MentionCategory.SQUAD -> addAll(filteredSquads)
                }
            }
        }
    }

    val panelShape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .shadow(8.dp, panelShape, clip = false, ambientColor = Color(0x160C0D10), spotColor = Color(0x200C0D10))
            .then(
                if (glassBackdrop != null) {
                    Modifier
                        .liquidGlassSurface(
                            backdrop = glassBackdrop,
                            shape = panelShape,
                            cornerRadiusDp = 18.dp,
                            style = LiquidGlassStyle.SHEET_BAR,
                            scrollTick = glassScrollTick,
                            contentVersion = glassContentVersion
                        )
                        .clip(panelShape)
                } else {
                    Modifier
                        .clip(panelShape)
                        .background(Color.White)
                        .border(0.7.dp, Brand.Border, panelShape)
                }
            )
    ) {
        // 顶行：极简 4 签（一屏完整露出零横滑） + 右上 ✕
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSearching) {
                Text(
                    "匹配「@$q」",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Navy,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            } else if (availableCats.size > 1) {
                Row(
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    availableCats.forEach { c ->
                        val selected = c == cat
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) Brand.LavenderSoft else Color.Transparent)
                                .clickable { cat = c }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                c.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) Brand.Navy else Brand.Muted,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else {
                Text(
                    availableCats.firstOrNull()?.label ?: "提及智能体或成员",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Brand.Muted,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            }
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, "关闭", tint = Brand.Subtle, modifier = Modifier.size(15.dp))
            }
        }
        HorizontalDivider(color = Color(0xFFF1F2F6), thickness = 0.5.dp)

        if (rows.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (q.isEmpty()) "暂无可提及的对象" else "没有匹配的智能体或成员",
                    fontSize = 12.5.sp,
                    color = Brand.Subtle
                )
            }
        } else {
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 228.dp),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                items(rows, key = { "${it.type}:${it.id}" }) { t ->
                    MentionCandidateRow(target = t, showOwnershipTag = isSearching, onClick = { onPick(t) })
                }
            }
        }
    }
}

@Composable
private fun MentionCandidateRow(
    target: MentionTarget,
    showOwnershipTag: Boolean = false,
    onClick: () -> Unit,
) {
    val displayName = if (target.type == "all") "所有人" else target.name
    val isMineSearchTag = showOwnershipTag && target.type == "agent" && target.isMine && !target.isCurrent && !target.offline
    val roleLabel = when {
        target.isCurrent -> "当前"
        target.offline -> "离线"
        target.type == "agent" && !target.isMine -> if (target.ownerLabel.isNotEmpty()) "${target.ownerLabel} 共享" else "共享"
        isMineSearchTag -> "我的"
        target.type == "agent" -> ""
        target.type == "squad" -> if (showOwnershipTag) "小队" else ""
        target.type == "member" -> if (showOwnershipTag) "人员" else ""
        else -> ""
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (target.type) {
            "all" -> Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEDF3FF)),
                contentAlignment = Alignment.Center
            ) {
                Text("@", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF2B5CE6))
            }
            "agent" -> Box(Modifier.alpha(if (target.offline) 0.55f else 1f)) {
                if (target.offline) {
                    Avatar(target.name, target.avatarUrl, size = 32.dp)
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .padding(1.5.dp)
                    ) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFFB4B9C5)))
                    }
                } else {
                    ActorAvatar("agent", target.id, target.name, target.avatarUrl, size = 32.dp)
                }
            }
            else -> ActorAvatar(target.type, target.id, target.name, target.avatarUrl, size = 32.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                displayName,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (target.offline) Brand.Muted else Brand.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (target.subLabel.isNotBlank()) {
                Text(
                    target.subLabel,
                    fontSize = 11.5.sp,
                    color = Brand.Subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (roleLabel.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                roleLabel,
                fontSize = 10.5.sp,
                fontWeight = if (target.isCurrent || isMineSearchTag) FontWeight.Medium else FontWeight.Normal,
                color = if (target.isCurrent || isMineSearchTag) Brand.Navy else Brand.Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (target.isCurrent || isMineSearchTag) Brand.LavenderSoft else Brand.Surface)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
