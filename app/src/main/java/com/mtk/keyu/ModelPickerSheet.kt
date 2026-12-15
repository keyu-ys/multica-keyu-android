package com.mtk.keyu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 将带 provider/ 前缀的模型标识拆分为「清晰主标题 + 灰字副标」：
 * 如 `google-ai-ultra/gemini-4-neon` → `("gemini-4-neon", "google-ai-ultra")`，
 * 避免在窄容器中被前缀挤掉真正区分模型的后缀。
 */
internal fun splitProviderAndModel(
    rawId: String,
    rawLabel: String = "",
    explicitProvider: String = "",
): Pair<String, String> {
    val id = rawId.trim()
    val lbl = rawLabel.trim()
    val prov = explicitProvider.trim()
    if (id.isEmpty()) return "跟随默认" to ""

    val slash = id.indexOf('/')
    val idProv = if (slash > 0) id.substring(0, slash).trim() else ""
    val idShort = if (slash in 0 until id.lastIndex) id.substring(slash + 1).trim() else id

    val cleanLabel = when {
        lbl.isEmpty() || lbl.equals(id, ignoreCase = true) -> idShort
        idProv.isNotEmpty() && lbl.startsWith("$idProv/", ignoreCase = true) ->
            lbl.substring(idProv.length + 1).trim().ifEmpty { idShort }
        lbl.contains('/') && lbl.substringBefore('/').equals(prov, ignoreCase = true) ->
            lbl.substringAfter('/').trim().ifEmpty { lbl }
        else -> lbl
    }

    val sub = when {
        idProv.isNotEmpty() -> prov.ifEmpty { idProv }
        prov.isNotEmpty() -> prov
        !cleanLabel.equals(id, ignoreCase = true) -> id
        else -> ""
    }
    return cleanLabel to sub
}

/**
 * 65% 全宽模型选择器（素纸微霜）：
 * - 脱离 82% 右侧窄抽屉限制，全宽展示模型完整名称（最多 2 行不切尾）与来源副标；
 * - LazyColumn 按需渲染，≥5 项自动露出搜索栏，支持「跟随运行环境默认」与手动输入模型 ID。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelPickerSheet(
    provider: String,
    catalog: RuntimeModelCatalog?,
    catalogModels: List<RuntimeModelOption>,
    loadingCatalog: Boolean,
    draftModel: String,
    canEdit: Boolean,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
    onSelectModel: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    var query by remember { mutableStateOf("") }
    var customOpen by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf(draftModel) }

    val q = query.trim()
    val displayModels = remember(catalogModels, draftModel, q) {
        val base = if (draftModel.isNotEmpty() && catalogModels.none { it.id == draftModel }) {
            listOf(RuntimeModelOption(draftModel, draftModel)) + catalogModels
        } else catalogModels
        if (q.isEmpty()) base else base.filter { m ->
            val (shortTitle, sub) = splitProviderAndModel(m.id, m.label, m.provider)
            m.id.contains(q, ignoreCase = true) ||
                m.label.contains(q, ignoreCase = true) ||
                shortTitle.contains(q, ignoreCase = true) ||
                sub.contains(q, ignoreCase = true)
        }
    }
    val defModel = remember(catalogModels) { catalogModels.firstOrNull { it.isDefault } }

    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.TALL_READER,
        maxHeightFraction = 0.65f,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "选择模型",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        style = TextStyle(platformStyle = noFontPad)
                    )
                    Spacer(Modifier.height(2.dp))
                    val subStatus = when {
                        loadingCatalog -> "正在从 ${agentProviderDisplayName(provider)} 拉取模型目录…"
                        catalog?.supported == false -> "${agentProviderDisplayName(provider)} · 由本地配置托管"
                        catalogModels.isNotEmpty() -> "${agentProviderDisplayName(provider)} · 共 ${catalogModels.size} 个可用"
                        !catalog?.error.isNullOrEmpty() -> "未获取到在线目录，可手动填写"
                        else -> agentProviderDisplayName(provider)
                    }
                    Text(
                        subStatus,
                        fontSize = 12.sp,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum", platformStyle = noFontPad)
                    )
                }
                if (canRefresh) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Brand.Surface)
                            .clickable(enabled = !loadingCatalog) {
                                view.tickHaptic()
                                onRefresh()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (loadingCatalog) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp, color = Brand.Navy)
                        }
                        Text(
                            if (loadingCatalog) "刷新中" else "刷新目录",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (loadingCatalog) Brand.Subtle else Brand.Navy,
                            style = TextStyle(platformStyle = noFontPad)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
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

            if (catalogModels.size >= 5 || q.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcons.Search(Brand.Subtle, 15.dp)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("搜索模型名或来源…", fontSize = 13.sp, color = Brand.Subtle)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 13.sp, color = Brand.Ink),
                            cursorBrush = SolidColor(Brand.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close,
                            "清空",
                            tint = Brand.Subtle,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { query = "" }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 420.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brand.SurfaceAlt)
                    .border(0.6.dp, Brand.Border, RoundedCornerShape(14.dp))
            ) {
                if (q.isEmpty()) {
                    item(key = "__default__") {
                        val defText = defModel?.let {
                            val (t, s) = splitProviderAndModel(it.id, it.label, it.provider)
                            if (s.isNotEmpty()) "当前默认：$s / $t" else "当前默认：$t"
                        } ?: "不指定模型，交由运行环境决定"
                        WideModelOptionRow(
                            title = "跟随运行环境默认",
                            subtitle = defText,
                            selected = draftModel.isEmpty(),
                            enabled = canEdit,
                            badge = null,
                            onClick = {
                                view.tickHaptic()
                                onSelectModel("")
                            }
                        )
                    }
                }

                itemsIndexed(displayModels, key = { _, m -> "m_${m.id}" }) { idx, m ->
                    if (q.isEmpty() || idx > 0) {
                        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 14.dp))
                    }
                    val (title, sub) = splitProviderAndModel(m.id, m.label, m.provider)
                    WideModelOptionRow(
                        title = title,
                        subtitle = sub,
                        selected = draftModel == m.id,
                        enabled = canEdit,
                        badge = if (m.isDefault) "默认" else null,
                        onClick = {
                            view.tickHaptic()
                            onSelectModel(m.id)
                        }
                    )
                }

                if (q.isNotEmpty() && displayModels.isEmpty()) {
                    item(key = "__empty__") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 22.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("没有匹配的模型", fontSize = 13.sp, color = Brand.Subtle)
                        }
                    }
                }

                if (canEdit) {
                    item(key = "__custom__") {
                        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 14.dp))
                        if (!customOpen) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        customText = draftModel
                                        customOpen = true
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("手动输入模型 ID", fontSize = 13.5.sp, color = Brand.Navy, fontWeight = FontWeight.Medium)
                                AppIcons.ChevronRight(Brand.Subtle, 15.dp)
                            }
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .border(0.7.dp, Brand.Border, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 11.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (customText.isEmpty()) {
                                        Text("输入模型 ID，留空即跟随默认", fontSize = 12.5.sp, color = Brand.Subtle)
                                    }
                                    BasicTextField(
                                        value = customText,
                                        onValueChange = { customText = it.trim() },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 13.sp, color = Brand.Ink, fontFamily = FontFamily.Monospace),
                                        cursorBrush = SolidColor(Brand.Ink),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Text(
                                    "确定",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Brand.Navy)
                                        .clickable {
                                            view.tickHaptic()
                                            onSelectModel(customText.trim())
                                        }
                                        .padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WideModelOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    badge: String?,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Brand.LavenderSoft else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) Brand.Navy else Brand.Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!badge.isNullOrEmpty()) {
                    Spacer(Modifier.width(7.dp))
                    Text(
                        badge,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Brand.Muted,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    color = Brand.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        if (selected) {
            Box(
                Modifier
                    .size(19.dp)
                    .clip(CircleShape)
                    .background(Brand.Navy),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        } else {
            Box(
                Modifier
                    .size(19.dp)
                    .border(1.2.dp, Brand.BorderStrong, CircleShape)
            )
        }
    }
}

/**
 * 65% 全宽「指定成员」多选抽屉：用于智能体调用权限勾选可调用同事。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemberMultiPickerSheet(
    api: Api,
    scopeKey: String,
    ownerUserId: String,
    initialSelectedIds: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    val membersVer = AppState.membersVersion.intValue
    var selected by remember(initialSelectedIds) { mutableStateOf(initialSelectedIds) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        io { api.members() }.onSuccess { m ->
            if (m.isNotEmpty()) io { LocalStore.saveMembers(scopeKey, m) }
        }
    }

    val allMembers = remember(membersVer, ownerUserId, selected) {
        AppState.members.values
            .filter { it.userId.isNotEmpty() && it.userId != ownerUserId }
            .sortedWith { a, b ->
                val sa = a.userId in selected
                val sb = b.userId in selected
                if (sa != sb) if (sa) -1 else 1
                else AppState.compareDisplayNames(a.name, b.name)
            }
    }
    val q = query.trim()
    val filtered = remember(allMembers, q) {
        if (q.isEmpty()) allMembers else allMembers.filter { it.name.contains(q, ignoreCase = true) }
    }

    LiquidGlassModalSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        style = LiquidGlassSheetStyle.TALL_READER,
        maxHeightFraction = 0.65f,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "指定可调用成员",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Brand.Ink,
                        style = TextStyle(platformStyle = noFontPad)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (selected.isEmpty()) "选择允许调用该智能体的同事" else "已选 ${selected.size} 位同事",
                        fontSize = 12.sp,
                        color = Brand.Muted,
                        style = TextStyle(fontFeatureSettings = "tnum", platformStyle = noFontPad)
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

            if (allMembers.size >= 6 || q.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brand.Surface)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcons.Search(Brand.Subtle, 15.dp)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("搜同事姓名…", fontSize = 13.sp, color = Brand.Subtle)
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 13.sp, color = Brand.Ink),
                            cursorBrush = SolidColor(Brand.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        Icon(Icons.Default.Close, "清空", tint = Brand.Subtle, modifier = Modifier.size(16.dp).clickable { query = "" })
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 360.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brand.SurfaceAlt)
                    .border(0.6.dp, Brand.Border, RoundedCornerShape(14.dp))
            ) {
                itemsIndexed(filtered, key = { _, m -> m.userId }) { idx, m ->
                    if (idx > 0) {
                        HorizontalDivider(color = Brand.Border, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 14.dp))
                    }
                    val sel = m.userId in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (sel) Brand.LavenderSoft else Color.Transparent)
                            .clickable {
                                view.tickHaptic()
                                selected = if (sel) selected - m.userId else selected + m.userId
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(m.name, m.avatarUrl, size = 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            m.name,
                            fontSize = 14.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (sel) Brand.Navy else Brand.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        if (sel) {
                            Box(
                                Modifier
                                    .size(19.dp)
                                    .clip(CircleShape)
                                    .background(Brand.Navy),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        } else {
                            Box(
                                Modifier
                                    .size(19.dp)
                                    .border(1.2.dp, Color(0xFFCFD4DF), CircleShape)
                            )
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item(key = "__empty__") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                            Text(if (q.isEmpty()) "暂无其他工作区成员" else "没有匹配的同事", fontSize = 13.sp, color = Brand.Subtle)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(Brand.Navy)
                    .clickable {
                        view.tickHaptic()
                        onConfirm(selected)
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (selected.isEmpty()) "确定（暂未选人）" else "确定（已选 ${selected.size} 人）",
                    style = BrandType.ListTitleStrong.tnum(),
                    color = Color.White
                )
            }
        }
    }
}
