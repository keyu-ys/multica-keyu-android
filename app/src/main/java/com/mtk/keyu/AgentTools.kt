package com.mtk.keyu

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

internal enum class AgentToolKind(val title: String, val pickTitle: String) {
    SKILL("技能", "选用技能"),
    MCP("MCP", "选用 MCP"),
}

/**
 * 智能体设置「技能与工具」分组：从工作区已有的技能 / MCP 库里为当前智能体勾选启用。
 * 勾选与取消即时生效（独立接口，不走底部「应用更改」草稿）；非所有者只读查阅。
 */
@Composable
internal fun AgentToolsSection(
    api: Api,
    agent: Agent,
    canEdit: Boolean,
    onAuthExpired: () -> Unit,
    onSkillsChanged: (List<AgentToolItem>) -> Unit,
) {
    var boundSkills by remember(agent.id) {
        mutableStateOf(
            agent.skills.takeIf { it.isNotEmpty() }
                ?.map { AgentToolItem(it.id, it.name, it.description, it.enabled) }
        )
    }
    var boundMcp by remember(agent.id) { mutableStateOf<List<AgentToolItem>?>(null) }
    var skillsFailed by remember(agent.id) { mutableStateOf(false) }
    var mcpFailed by remember(agent.id) { mutableStateOf(false) }
    var picker by remember(agent.id) { mutableStateOf<AgentToolKind?>(null) }

    LaunchedEffect(agent.id) {
        io { api.agentSkills(agent.id) }
            .onSuccess { boundSkills = it; skillsFailed = false }
            .onFailure { if (it is AuthExpired) onAuthExpired() else if (boundSkills == null) skillsFailed = true }
        io { api.agentMcpServers(agent.id) }
            .onSuccess { boundMcp = it; mcpFailed = false }
            .onFailure { if (it is AuthExpired) onAuthExpired() else mcpFailed = true }
    }

    SheetGroupLabel("技能与工具")
    SheetCard {
        AgentToolRow(
            kind = AgentToolKind.SKILL,
            items = boundSkills,
            failed = skillsFailed,
            onClick = { picker = AgentToolKind.SKILL }
        )
        CardDivider()
        AgentToolRow(
            kind = AgentToolKind.MCP,
            items = boundMcp,
            failed = mcpFailed,
            onClick = { picker = AgentToolKind.MCP }
        )
    }

    picker?.let { kind ->
        AgentToolPickerDialog(
            api = api,
            agent = agent,
            kind = kind,
            initialBound = (if (kind == AgentToolKind.SKILL) boundSkills else boundMcp).orEmpty(),
            canEdit = canEdit,
            onBoundChanged = { list ->
                if (kind == AgentToolKind.SKILL) {
                    boundSkills = list
                    skillsFailed = false
                    onSkillsChanged(list)
                } else {
                    boundMcp = list
                    mcpFailed = false
                }
            },
            onAuthExpired = onAuthExpired,
            onDismiss = { picker = null }
        )
    }
}

@Composable
private fun AgentToolRow(
    kind: AgentToolKind,
    items: List<AgentToolItem>?,
    failed: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressOutset(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowLead { if (kind == AgentToolKind.SKILL) AppIcons.Sparkle(Brand.InkSoft, ROW_ICON) else AppIcons.Plug(Brand.InkSoft, ROW_ICON) }
        Text(kind.title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = Brand.Ink, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        when {
            items == null && failed -> Text("重试", fontSize = 13.sp, color = Brand.Danger)
            items == null -> CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.5.dp, color = Brand.Navy)
            items.isEmpty() -> Text("未选用", fontSize = 13.sp, color = Brand.Subtle)
            else -> Text("${items.size} 项", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Brand.Navy)
        }
        Spacer(Modifier.width(2.dp))
        AppIcons.ChevronRight(Brand.Subtle, 15.dp)
    }
}

@Composable
private fun AgentToolPickerDialog(
    api: Api,
    agent: Agent,
    kind: AgentToolKind,
    initialBound: List<AgentToolItem>,
    canEdit: Boolean,
    onBoundChanged: (List<AgentToolItem>) -> Unit,
    onAuthExpired: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf<List<AgentToolItem>?>(null) }
    var loadError by remember { mutableStateOf("") }
    var bound by remember { mutableStateOf(initialBound) }
    var pending by remember { mutableStateOf(setOf<String>()) }
    var query by remember { mutableStateOf("") }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        loadError = ""
        io { if (kind == AgentToolKind.SKILL) api.workspaceSkills() else api.workspaceMcpServers() }
            .onSuccess { library = it }
            .onFailure { e ->
                if (e is AuthExpired) onAuthExpired()
                else loadError = e.message?.take(60) ?: "加载失败"
            }
        io { if (kind == AgentToolKind.SKILL) api.agentSkills(agent.id) else api.agentMcpServers(agent.id) }
            .onSuccess { bound = it; onBoundChanged(it) }
    }

    fun toggle(item: AgentToolItem) {
        if (!canEdit || item.id in pending) return
        val wasBound = bound.any { it.id == item.id }
        pending = pending + item.id
        scope.launch {
            io {
                when {
                    kind == AgentToolKind.SKILL && wasBound -> api.removeAgentSkill(agent.id, item.id)
                    kind == AgentToolKind.SKILL -> api.addAgentSkill(agent.id, item.id)
                    wasBound -> api.removeAgentMcp(agent.id, item.id)
                    else -> api.addAgentMcp(agent.id, item.id)
                }
            }.onSuccess {
                val next = if (wasBound) bound.filterNot { it.id == item.id } else bound + item.copy(enabled = true)
                bound = next
                onBoundChanged(next)
            }.onFailure { e ->
                if (e is AuthExpired) onAuthExpired()
                else AppState.showToast("${if (wasBound) "取消" else "选用"}失败：${e.message?.take(40) ?: "请重试"}", MicroToastIcon.INFO, danger = true)
            }
            pending = pending - item.id
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LightDialogSystemBars()
        Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .systemBarsPadding()
                .imePadding()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(kind.pickTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brand.Ink)
                    val lib = library
                    Text(
                        when {
                            lib == null -> "${agent.name} · 读取工作区${kind.title}…"
                            else -> "${agent.name} · ${bound.size} / ${lib.size}"
                        },
                        style = BrandType.CaptionNum,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Brand.Surface)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, "关闭", tint = Brand.Muted, modifier = Modifier.size(16.dp))
                }
            }

            if (!canEdit) {
                Text(
                    "只读",
                    fontSize = 12.sp,
                    color = Brand.Muted,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Spacer(Modifier.height(8.dp))
            }

            val lib = library
            if ((lib?.size ?: 0) > 6) {
                Row(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcons.Search(Brand.Subtle, 15.dp)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("筛选${kind.title}…", fontSize = 13.5.sp, color = Brand.Subtle)
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 13.5.sp, color = Brand.Ink),
                            cursorBrush = SolidColor(Brand.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close, "清空", tint = Brand.Subtle,
                            modifier = Modifier.pressOutset(5.dp, 5.dp, CircleShape) { query = "" }.size(14.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    lib == null && loadError.isNotEmpty() -> Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("读取失败：$loadError", fontSize = 13.sp, color = Brand.Muted)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "重试",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Brand.Navy,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brand.LavenderSoft)
                                .clickable { reloadKey++ }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    lib == null -> CircularProgressIndicator(
                        Modifier.align(Alignment.Center).size(22.dp),
                        strokeWidth = 2.dp,
                        color = Brand.Navy
                    )
                    else -> {
                        // 工作区库为准，已选但库里已不存在的条目追加在末尾，仍可取消
                        val all = remember(lib, bound) {
                            lib + bound.filter { b -> lib.none { it.id == b.id } }
                        }
                        val q = query.trim()
                        val shown = if (q.isEmpty()) all else all.filter {
                            it.name.contains(q, ignoreCase = true) || it.description.contains(q, ignoreCase = true)
                        }
                        if (all.isEmpty()) {
                            Text(
                                "工作区还没有可用的${kind.title}，可在网页端添加后再来选用",
                                fontSize = 13.sp,
                                color = Brand.Muted,
                                modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp)
                            )
                        } else {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(shown, key = { it.id }) { item ->
                                    val b = bound.firstOrNull { it.id == item.id }
                                    AgentToolPickRow(
                                        kind = kind,
                                        item = item,
                                        selected = b != null,
                                        disabledBinding = b != null && !b.enabled,
                                        busy = item.id in pending,
                                        enabled = canEdit,
                                        onClick = { toggle(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brand.Navy)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Text("完成", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
        MicroToastHost()
        }
    }
}

@Composable
private fun AgentToolPickRow(
    kind: AgentToolKind,
    item: AgentToolItem,
    selected: Boolean,
    disabledBinding: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Brand.LavenderSoft else Brand.SurfaceAlt)
            .border(0.6.dp, if (selected) Brand.Navy.copy(alpha = 0.22f) else Brand.Border, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.name,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) Brand.Navy else Brand.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (disabledBinding) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "已停用",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Brand.Surface)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            val sub = if (kind == AgentToolKind.MCP) "" else item.description
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    sub,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = Brand.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            when {
                busy -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.8.dp, color = Brand.Navy)
                selected -> Box(
                    Modifier.size(22.dp).clip(CircleShape).background(Brand.Navy),
                    contentAlignment = Alignment.Center
                ) { AppIcons.Check(Color.White, 13.dp) }
                else -> Box(
                    Modifier
                        .size(21.dp)
                        .clip(CircleShape)
                        .border(1.4.dp, Brand.BorderStrong, CircleShape)
                )
            }
        }
    }
}

