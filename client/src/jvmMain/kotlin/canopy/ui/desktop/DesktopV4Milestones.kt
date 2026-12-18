// DesktopV4Milestones.kt —— 里程碑页：左列表（筛选 / 卡片）+ 右详情面板 + 新建表单 + 达成彩纸。
//
// 【布局契约】与设计稿一致：页头与筛选条固定；正文 Row：左列表弹性宽、右详情 292dp 固定宽；
// 卡片 100dp 高、选中态 accent 描边；详情面板首行元信息凹槽、描述、动作行（标记达成 / 搁置 / 删除）。
// 【数据纪律】进度比例引擎未披露：不画假百分比/假完成项，用真实字段（截止 / 提交 / 标签 / 达成时间）；
// 动作全部走引擎 CLI（done / reopen / drop / remove / add），失败原因由反馈条呈现。

package canopy.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import canopy.engine.Milestone
import canopy.engine.Project
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import canopy.ui.DashMilestoneScope
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.LoadState
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.SheetPresence
import canopy.ui.SheetSurface
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.askMilestoneConfirm
import kotlin.math.roundToLong

private fun msStatusLabel(status: String?): String = when (status) {
    "done" -> L10n.t("ms.filter.done")
    "open" -> L10n.t("ms.filter.open")
    "dropped" -> L10n.t("ms.filter.dropped")
    else -> L10n.t("cmp.ms.unverifiable")
}

private fun msStatusColor(status: String?): Color = when (status) {
    "done" -> Palette.Green
    "open" -> Palette.Amber
    "dropped" -> Palette.Inlay
    else -> Palette.Amber
}

@Composable
internal fun DesktopMilestonesPage(model: AppModel, projects: List<Project>, onOpenRepo: (String) -> Unit) {
    val ms by model.milestones.collectAsState()
    val msState by model.msState.collectAsState()
    val busyAction by model.busyAction.collectAsState()
    val readable = remember(projects) { projects.filter { it.isReadable } }
    var projectFilter by remember { mutableStateOf<String?>(null) }
    var bucket by remember { mutableStateOf(MsBucket.ALL) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var fProject by remember { mutableStateOf("") }
    var fName by remember { mutableStateOf("") }
    var fTag by remember { mutableStateOf("") }
    var fDate by remember { mutableStateOf("") }
    var fDesc by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var celebrateTick by remember { mutableStateOf(0) }

    val all = ms?.milestones.orEmpty()
    val knownGroups = remember(all) { DashMilestoneScope.groups(all) }
    val scoped = remember(all, projectFilter) { filterMilestones(all, projectFilter, MsBucket.ALL, "") }
    val bucketCounts = remember(scoped) { milestoneBucketCounts(scoped) }
    val filtered = remember(scoped, bucket) {
        if (bucket == MsBucket.ALL) scoped else scoped.filter { milestoneBucket(it) == bucket }
    }
    val selected = filtered.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull()
    val tally = remember(filtered) { DashMilestoneScope.tally(filtered) }
    val knownProjectNames = remember(projects) { projects.map { it.name }.toSet() }
    val openCount = all.count { it.status == "open" }
    val doneCount = all.count { it.status == "done" }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 900.dp
        Column(Modifier.fillMaxSize().padding(horizontal = Space.xl, vertical = Space.md)) {
            // 页头：eyebrow / 标题 / 副说明 + 主操作
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    D4Eyebrow(L10n.t("cmp.d4.eyebrow.milestones"))
                    Spacer(Modifier.height(2.dp))
                    Text(L10n.t("ms.page.title"), style = Type.title.copy(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        L10n.t("cmp.d4.ms.subtitle", openCount, doneCount),
                        style = Type.label, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                D4PrimaryButton(L10n.t("ms.new"), { showForm = true }, icon = FluentIcon.Add)
            }
            Spacer(Modifier.height(Space.md))
            // 筛选条：分段桶 + 仓库下拉（设计稿无搜索框；搜索退到详情/仓库筛选）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MilestoneBuckets(bucket, bucketCounts, onPick = { bucket = it })
                Spacer(Modifier.weight(1f))
                Text(L10n.t("cmp.d4.ms.repoLabel"), style = Type.label, color = Palette.TextTertiary)
                Spacer(Modifier.width(Space.sm))
                MilestoneRepoFilter(
                    groups = knownGroups.map { it.projectId to it.projectName },
                    selected = projectFilter,
                    onSelect = { projectFilter = it },
                )
            }
            if (!DashMilestoneScope.isComplete(all, ms?.readCount) && all.isNotEmpty()) {
                Spacer(Modifier.height(Space.sm))
                D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.sm)) {
                    IconBox(FluentIcon.Info, size = 14.dp, tint = Palette.AmberText)
                    Spacer(Modifier.width(Space.xs))
                    Text(L10n.t("cmp.ms.detailPartial", all.size, ms?.readCount ?: "?"), style = Type.label, color = Palette.AmberText)
                }
            }
            Spacer(Modifier.height(Space.md))
            when (val st = msState) {
                is LoadState.Failed -> D4Card(Modifier.fillMaxWidth()) {
                    Text(L10n.t("ms.page.unreadable"), style = Type.section.copy(color = Palette.AmberText))
                    Spacer(Modifier.height(Space.xs))
                    Text(st.reason, style = Type.body, color = Palette.TextSecondary)
                    Spacer(Modifier.height(Space.xs))
                    Text(L10n.t("cmp.ms.loadFailed"), style = Type.label)
                }
                LoadState.Loading -> if (all.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        repeat(3) { Box(Modifier.fillMaxWidth().height(DesktopDims.MilestoneCardHeight.dp).clip(RoundedCornerShape(Radius.panel)).background(Palette.Panel)) }
                    }
                } else MilestoneBody(
                    Modifier.weight(1f), compact, filtered, selected, knownProjectNames, busy = busyAction,
                    onSelect = { selectedId = it.id },
                    onOpenRepo = onOpenRepo,
                    onDone = { m -> model.milestoneAction(m.projectId, m.name, "done"); celebrateTick++ },
                    onReopen = { m -> model.milestoneAction(m.projectId, m.name, "reopen") },
                    onDrop = { m -> model.askMilestoneConfirm(drop = true, project = m.projectId, name = m.name) },
                    onRemove = { m -> model.askMilestoneConfirm(drop = false, project = m.projectId, name = m.name) },
                )
                else -> if (filtered.isEmpty()) {
                    D4Card(Modifier.fillMaxWidth()) {
                        Text(if (all.isEmpty()) L10n.t("ms.empty") else L10n.t("ms.empty.search"), style = Type.section)
                        Spacer(Modifier.height(Space.xs))
                        Text(if (all.isEmpty()) L10n.t("ms.empty.hint") else L10n.t("ms.empty.search"), style = Type.body, color = Palette.TextSecondary)
                        Spacer(Modifier.height(Space.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            D4MiniButton(L10n.t("cmp.ms.allShort"), { projectFilter = null; bucket = MsBucket.ALL })
                            D4PrimaryButton(L10n.t("ms.new"), { showForm = true }, icon = FluentIcon.Add)
                        }
                    }
                } else MilestoneBody(
                    Modifier.weight(1f), compact, filtered, selected, knownProjectNames, busy = busyAction,
                    onSelect = { selectedId = it.id },
                    onOpenRepo = onOpenRepo,
                    onDone = { m -> model.milestoneAction(m.projectId, m.name, "done"); celebrateTick++ },
                    onReopen = { m -> model.milestoneAction(m.projectId, m.name, "reopen") },
                    onDrop = { m -> model.askMilestoneConfirm(drop = true, project = m.projectId, name = m.name) },
                    onRemove = { m -> model.askMilestoneConfirm(drop = false, project = m.projectId, name = m.name) },
                )
            }
            // 底部健康说明（小字，不占卡片层级）
            if (all.isNotEmpty()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    ms?.let { L10n.t("cmp.ms.healthLine", it.readCount, it.storeHealth.ifBlank { "?" }) } ?: L10n.t("ms.page.loading"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Palette.TextTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        MilestoneConfetti(celebrateTick, Modifier.fillMaxSize())
    }

    SheetPresence(present = showForm, onDismissRequest = { showForm = false }) { motion ->
        SheetSurface(Modifier.width(620.dp).heightIn(max = 560.dp), motion, contentPadding = PaddingValues(0.dp)) {
            DesktopMilestoneForm(
                projects = readable,
                project = fProject,
                name = fName,
                tag = fTag,
                date = fDate,
                description = fDesc,
                error = formError,
                busy = busyAction,
                onProject = { fProject = it },
                onName = { fName = it },
                onTag = { fTag = it },
                onDate = { fDate = it },
                onDescription = { fDesc = it },
                onCreate = {
                    val issue = DashMilestoneScope.formIssue(fProject, fName)
                    formError = when (issue) {
                        DashMilestoneScope.FormIssue.Project -> L10n.t("cmp.ms.errProject")
                        DashMilestoneScope.FormIssue.Name -> L10n.t("cmp.ms.errName")
                        null -> null
                    }
                    if (issue == null) {
                        model.milestoneAdd(fProject, fName, fTag.ifBlank { null }, fDate.ifBlank { null }, fDesc.ifBlank { null })
                        fName = ""; fTag = ""; fDate = ""; fDesc = ""
                        showForm = false
                    }
                },
                onDismiss = { showForm = false },
                modifier = Modifier.fillMaxWidth().padding(Space.lg),
            )
        }
    }
}

@Composable
private fun MilestoneBuckets(bucket: MsBucket, counts: Map<MsBucket, Int>, onPick: (MsBucket) -> Unit) {
    val tabs = listOf(
        MsBucket.ALL to L10n.t("cmp.ms.allShort"),
        MsBucket.OPEN to L10n.t("ms.filter.open"),
        MsBucket.DONE to L10n.t("ms.filter.done"),
    )
    Row(
        Modifier.clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Panel)
            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { (b, label) ->
            val selected = b == bucket
            val interaction = remember(b) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                Modifier.height(26.dp).clip(RoundedCornerShape(Radius.control))
                    .background(if (selected) Palette.RowSurface else if (hovered) Palette.CardHover else Color.Transparent)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) { onPick(b) }
                    .padding(horizontal = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = Type.label.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal), color = if (selected) Palette.TextPrimary else Palette.TextSecondary, maxLines = 1)
                Spacer(Modifier.width(Space.xs))
                Text("${counts[b] ?: 0}", style = Type.label.copy(fontWeight = FontWeight.Medium), color = if (selected) Palette.AccentText else Palette.TextTertiary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MilestoneRepoFilter(
    groups: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = groups.firstOrNull { it.first == selected }?.second ?: L10n.t("cmp.d4.ms.allRepos")
    Box {
        D4PillButton(
            label,
            { open = true },
            icon = FluentIcon.Folder,
            chevron = true,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Palette.Popover) {
            DropdownMenuItem(
                text = { Text(L10n.t("cmp.d4.ms.allRepos"), style = Type.body) },
                onClick = { open = false; onSelect(null) },
            )
            groups.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name, style = Type.body) },
                    onClick = { open = false; onSelect(id) },
                )
            }
        }
    }
}

@Composable
private fun MilestoneBody(
    modifier: Modifier,
    compact: Boolean,
    filtered: List<Milestone>,
    selected: Milestone?,
    knownProjects: Set<String>,
    busy: Boolean,
    onSelect: (Milestone) -> Unit,
    onOpenRepo: (String) -> Unit,
    onDone: (Milestone) -> Unit,
    onReopen: (Milestone) -> Unit,
    onDrop: (Milestone) -> Unit,
    onRemove: (Milestone) -> Unit,
) {
    if (compact) {
        LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            items(filtered, key = { it.id }) { m ->
                MilestoneCard(m, m.id == selected?.id, knownProjects, Modifier.fillMaxWidth(), onClick = { onSelect(m) }, onOpenRepo = onOpenRepo)
            }
            item(key = "detail") {
                MilestoneDetail(Modifier.fillMaxWidth(), selected, selected != null && selected.projectName in knownProjects, busy, onOpenRepo, onDone, onReopen, onDrop, onRemove)
            }
        }
        return
    }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
            contentPadding = PaddingValues(bottom = Space.sm),
        ) {
            items(filtered, key = { it.id }) { m ->
                MilestoneCard(m, m.id == selected?.id, knownProjects, Modifier.fillMaxWidth(), onClick = { onSelect(m) }, onOpenRepo = onOpenRepo)
            }
            if (filtered.isEmpty()) {
                item(key = "empty") {
                    D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.lg)) {
                        Text(L10n.t("cmp.d4.ms.selectHint"), style = Type.label, color = Palette.TextSecondary)
                    }
                }
            }
        }
        Column(Modifier.width(DesktopDims.MilestoneDetailWidth.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            MilestoneDetail(Modifier.fillMaxWidth(), selected, selected != null && selected.projectName in knownProjects, busy, onOpenRepo, onDone, onReopen, onDrop, onRemove)
        }
    }
}

@Composable
private fun MilestoneCard(
    m: Milestone,
    selected: Boolean,
    knownProjects: Set<String>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onOpenRepo: (String) -> Unit,
) {
    val shape = RoundedCornerShape(Radius.panel)
    val meta = remember(m, L10n.language) { milestoneMetaLine(m) }
    D4Card(
        modifier = modifier.height(DesktopDims.MilestoneCardHeight.dp).then(
            if (selected) Modifier.border(Material.borderWidth, Color.Transparent, shape) else Modifier
        ),
        onClick = onClick,
        padding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
        highlighted = selected,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            D4Avatar(m.projectName.ifBlank { m.projectId }, size = 26.dp, dimmed = m.projectName !in knownProjects && m.projectName.isNotBlank())
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = Type.card.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(
                    m.projectName.ifBlank { m.projectId }.takeIf { it.isNotBlank() },
                    m.tag.takeIf { it.isNotBlank() }?.let { "#$it" },
                    m.tagName.takeIf { it.isNotBlank() && it != m.tag },
                ).joinToString(" · ")
                Text(sub.ifBlank { L10n.t("cmp.d4.ms.noTag") }, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            D4Tag(msStatusLabel(m.status), msStatusColor(m.status))
        }
        Spacer(Modifier.height(Space.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(meta, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (m.tag.isNotBlank()) {
                Spacer(Modifier.width(Space.xs))
                Text(if (m.tagReached) L10n.t("cmp.d4.ms.tagReached") else L10n.t("cmp.d4.ms.tagPending"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = if (m.tagReached) Palette.GreenText else Palette.TextTertiary, maxLines = 1)
            }
        }
        Spacer(Modifier.height(Space.xs))
        D4ProgressBar(
            progress = if (m.status == "done" || m.tagReached) 1f else null,
            modifier = Modifier.fillMaxWidth(),
            height = 3.dp,
            color = if (m.status == "done") Palette.Green else Palette.Deep,
        )
        Spacer(Modifier.height(Space.xs))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val link = remember { MutableInteractionSource() }
            val hover by link.collectIsHoveredAsState()
            Row(
                Modifier.clip(RoundedCornerShape(Radius.control)).hoverable(link)
                    .clickable(interactionSource = link, indication = null) { onOpenRepo(m.projectName) }
                    .padding(horizontal = Space.xs, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(L10n.t("cmp.d4.ms.openRepo", m.projectName.ifBlank { m.projectId }), style = Type.label.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp), color = if (hover) Palette.AccentText else Palette.AccentText.copy(alpha = 0.9f), maxLines = 1)
                Spacer(Modifier.width(2.dp))
                IconBox(FluentIcon.ArrowRight, size = 12.dp, tint = Palette.AccentText)
            }
            Spacer(Modifier.weight(1f))
            Text(
                when (m.status) {
                    "done" -> L10n.t("cmp.d4.ms.archived")
                    "open" -> L10n.t("cmp.d4.ms.canComplete")
                    else -> msStatusLabel(m.status)
                },
                style = Type.label.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
                color = if (m.status == "open") Palette.TextSecondary else Palette.TextTertiary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MilestoneDetail(
    modifier: Modifier,
    m: Milestone?,
    projectKnown: Boolean,
    busy: Boolean,
    onOpenRepo: (String) -> Unit,
    onDone: (Milestone) -> Unit,
    onReopen: (Milestone) -> Unit,
    onDrop: (Milestone) -> Unit,
    onRemove: (Milestone) -> Unit,
) {
    D4Card(modifier, padding = PaddingValues(Space.lg)) {
        if (m == null) {
            Text(L10n.t("cmp.d4.ms.selectHint"), style = Type.label, color = Palette.TextSecondary)
            return@D4Card
        }
        Text(m.name, style = Type.section.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(Space.xs))
        Text(
            "${m.projectName.ifBlank { m.projectId }} · ${msStatusLabel(m.status)}",
            style = Type.label, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Space.md))
        D4Inset(Modifier.fillMaxWidth(), PaddingValues(Space.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L10n.t("cmp.d4.ms.detailRepo"), style = Type.label, color = Palette.TextTertiary, modifier = Modifier.width(64.dp))
                    Text(m.projectName.ifBlank { m.projectId }, style = Type.label, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(Space.sm))
                    val link = remember { MutableInteractionSource() }
                    val hover by link.collectIsHoveredAsState()
                    Row(
                        Modifier.clip(RoundedCornerShape(Radius.control)).hoverable(link)
                            .clickable(interactionSource = link, indication = null) { onOpenRepo(m.projectName) }
                            .padding(horizontal = Space.xs, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(L10n.t("cmp.d4.card.openCanvas"), style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = if (hover) Palette.AccentText else Palette.AccentText.copy(alpha = 0.9f), maxLines = 1)
                        Spacer(Modifier.width(2.dp))
                        IconBox(FluentIcon.ArrowRight, size = 12.dp, tint = Palette.AccentText)
                    }
                }
                DetailLineV4(L10n.t("cmp.d4.ms.detailTag"), m.tag.ifBlank { m.tagName.ifBlank { L10n.t("cmp.d4.ms.noTag") } })
                DetailLineV4(L10n.t("cmp.d4.ms.detailDeadline"), when {
                    m.targetDate.isBlank() -> L10n.t("cmp.d4.ms.noDate")
                    m.overdue -> "${m.targetDate} · ${L10n.t("ms.overdue")}"
                    m.daysToTarget >= 0 -> "${m.targetDate} · ${L10n.t("cmp.ms.daysLeft", m.daysToTarget)}"
                    else -> m.targetDate
                })
                DetailLineV4(L10n.t("cmp.d4.ms.detailCommits"), if (m.commitsSinceReadable && m.commitsSince >= 0) "${m.commitsSince}" else "?")
                if (m.completedAt.isNotBlank()) DetailLineV4(L10n.t("cmp.d4.ms.detailCompleted"), m.completedAt)
            }
        }
        Spacer(Modifier.height(Space.md))
        Text(
            m.description?.takeIf { it.isNotBlank() } ?: L10n.t("cmp.d4.ms.noDesc"),
            style = Type.label.copy(lineHeight = 18.sp),
            color = if (m.description.isNullOrBlank()) Palette.TextTertiary else Palette.TextSecondary,
        )
        if (m.isUnknown || m.unverifiedReason.isNotBlank()) {
            Spacer(Modifier.height(Space.sm))
            D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.sm)) {
                IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(m.unverifiedReason.ifBlank { L10n.t("cmp.ms.unverifiable") }, style = Type.label, color = Palette.AmberText)
            }
        }
        Spacer(Modifier.height(Space.md))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            when (m.status) {
                "done" -> D4MiniButton(L10n.t("ms.action.reopen"), { onReopen(m) }, enabled = !busy, icon = FluentIcon.ArrowSync, primary = true)
                "open" -> D4MiniButton(L10n.t("ms.action.done"), { onDone(m) }, enabled = !busy, icon = FluentIcon.Checkmark, primary = true)
                else -> D4MiniButton(L10n.t("ms.action.reopen"), { onReopen(m) }, enabled = !busy, icon = FluentIcon.ArrowSync)
            }
            if (m.status == "open" || m.status == "done") {
                D4MiniButton(L10n.t("ms.action.drop"), { onDrop(m) }, enabled = !busy, icon = FluentIcon.FlagOff)
            }
            D4MiniButton(L10n.t("ms.row.delete"), { onRemove(m) }, enabled = !busy, icon = FluentIcon.Delete)
        }
    }
}

@Composable
private fun DetailLineV4(label: String, value: String, valueColor: Color = Palette.TextPrimary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.label, color = Palette.TextTertiary, modifier = Modifier.width(64.dp))
        Text(value, style = Type.label, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MilestoneConfetti(tick: Int, modifier: Modifier = Modifier) {
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(tick) {
        if (tick <= 0 || Motion.reducedMotion) {
            playing = false
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        playing = true
        progress.snapTo(0f)
        progress.animateTo(1f, androidx.compose.animation.core.tween(Motion.duration(1100), easing = Motion.easeOut))
        playing = false
    }
    if (playing) {
        androidx.compose.foundation.Canvas(modifier) {
            val p = progress.value
            val colors = canopy.ui.Composition12
            val cx = size.width * 0.5f
            val cy = size.height * 0.42f
            repeat(32) { i ->
                val angle = (i * 0.618f * 6.283f) % 6.283f
                val speed = 120f + (i % 5) * 42f
                val dx = kotlin.math.cos(angle) * speed * p
                val dy = kotlin.math.sin(angle) * speed * p + 180f * p * p
                val alpha = (1f - p).coerceIn(0f, 1f)
                drawRect(
                    color = colors[i % colors.size].copy(alpha = alpha),
                    topLeft = androidx.compose.ui.geometry.Offset(cx + dx - 4f, cy + dy - 4f),
                    size = androidx.compose.ui.geometry.Size(8f, if (i % 2 == 0) 8f else 4f),
                )
            }
        }
    }
}
