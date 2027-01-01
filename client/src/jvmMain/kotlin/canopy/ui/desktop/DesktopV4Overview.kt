// DesktopV4Overview.kt —— 综合预览页：页头 / 四张 KPI / 仓库预览双列卡 / 右栏三卡 / 底部语言与活跃图。
//
// 【布局契约】1440×950 设计稿：左列宽 = 内容宽 - 2×16 - 292（右栏） - 12；仓库卡两列 174dp 高；
// 右栏三张卡固定 292dp 宽；<900dp 内容宽切紧凑（单列、KPI 2×2、右栏顺排）。
// 【数据纪律】chips / 语言 / 活跃柱 / 待办全部来自 DesktopLogic 纯函数 + AppModel 事实；
// 缺字段呈现「?」或空态，不回落 0。

package canopy.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import canopy.agent.PendingPermission
import canopy.ai.AiOperationStatus
import canopy.engine.DocEntry
import canopy.engine.LangCount
import canopy.engine.Milestone
import canopy.engine.MilestoneList
import canopy.engine.Project
import canopy.engine.StatusEnvelope
import canopy.engine.VelocityReport
import canopy.ui.AppModel
import canopy.ui.Composition12
import canopy.ui.DashKpi
import canopy.ui.DashKpiKind as UiDashKpiKind
import canopy.ui.DashSpan
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.Liveness
import canopy.ui.LoadState
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.D4Edge
import canopy.ui.d4Edge
import canopy.ui.dashKpis
import canopy.ui.livenessOf
import kotlin.math.max
import kotlin.math.roundToLong

/** 画布任务色板 → 当前皮肤的语义色。 */
private fun taskColor(tone: TaskTone): Color = when (tone) {
    TaskTone.GREEN -> Palette.Shallow
    TaskTone.PURPLE -> Palette.Deep
    TaskTone.CYAN -> Palette.Ai
    TaskTone.AMBER -> Palette.Amber
    TaskTone.RED -> Palette.Red
    TaskTone.BLUE -> Palette.Accent
    TaskTone.NEUTRAL -> Palette.TextTertiary
}

private fun taskInk(tone: TaskTone): Color = when (tone) {
    TaskTone.GREEN -> Palette.ShallowText
    TaskTone.PURPLE -> Palette.DeepText
    TaskTone.CYAN -> Palette.AiText
    TaskTone.AMBER -> Palette.AmberText
    TaskTone.RED -> Palette.RedText
    TaskTone.BLUE -> Palette.AccentText
    TaskTone.NEUTRAL -> Palette.TextTertiary
}

private fun taskIcon(tone: TaskTone): FluentIcon = when (tone) {
    TaskTone.GREEN -> FluentIcon.ArrowSync
    TaskTone.PURPLE -> FluentIcon.DocumentText
    TaskTone.CYAN -> FluentIcon.Bot
    TaskTone.AMBER -> FluentIcon.Key
    TaskTone.RED -> FluentIcon.Warning
    TaskTone.BLUE -> FluentIcon.Flowchart
    TaskTone.NEUTRAL -> FluentIcon.Circle
}

@Composable
internal fun DesktopOverviewPage(
    model: AppModel,
    status: StatusEnvelope?,
    statusState: LoadState,
    projects: List<Project>,
    milestones: MilestoneList?,
    pendingPermission: PendingPermission?,
    onOpenRepo: (String) -> Unit,
    onOpenMilestones: () -> Unit,
) {
    val dash by model.dashboard.collectAsState()
    val aiEntries by model.aiOperations.entries.collectAsState()
    val refreshing by model.refreshing.collectAsState()
    var span by remember { mutableStateOf(DashSpan.ALL) }
    val kpis = remember(dash, projects, L10n.language) { dash?.let { dashKpis(it, projects) }.orEmpty() }
    val needs = remember(projects) { needsAttentionProjects(projects) }
    val threads = remember(aiEntries) { recentThreads(aiEntries, 4) }
    val upcoming = remember(milestones) { upcomingMilestones(milestones?.milestones.orEmpty(), 3) }
    val languages = remember(dash) { sortedLanguages(dash?.languages.orEmpty()).take(5) }
    val velocity by model.velocity.collectAsState()
    val velocityState by model.velocityState.collectAsState()
    val visible = remember(projects, span) { activeWithin(projects, span) }
    val shown = projects
    val summary = kpis.takeIf { it.isNotEmpty() }?.let { overviewSubtitle(projects, needs.size, pendingPermission != null) }
        ?: L10n.t("cmp.d4.overview.sub")
    val spanLabel = span.label

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < DesktopDims.OverviewCompactBelow.dp
        if (compact) {
            // 页面容器的留白 = 外框档 24（用户「所有贴边文字」纪律；ShellSpacingTest 逐个文字量）
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(Space.xxl),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                item(key = "header") { OverviewHeader(compact = true, summary = summary, span = span, spanLabel = spanLabel, visible = visible, refreshing = refreshing, onSpan = { span = it }, onReindex = { model.refreshAll() }, onScan = { model.openScanSheet(false) }) }
                item(key = "kpis") { OverviewKpis(kpis, statusState, compact = true, dash = dash, projects = projects, pending = pendingPermission) }
                if (projects.isEmpty() && status != null) item(key = "empty") { OverviewEmpty(model) }
                if (projects.isNotEmpty()) {
                    item(key = "repo-header") { RepoHeader(shown.size, shown.count { it.isReadable }) }
                    items(shown.chunked(1), key = { "c-" + it.joinToString("|") { p -> p.name } }) { row ->
                        row.forEach { p ->
                            RepoPreviewCard(p, threads = repoThreads(aiEntries, p.name), pending = pendingPermission, openMilestones = openMilestonesFor(milestones, p.name), modifier = Modifier.fillMaxWidth(), onClick = { onOpenRepo(p.name) })
                        }
                    }
                    item(key = "analytics") { OverviewAnalytics(languages, velocity, velocityState) }
                    item(key = "rail") { OverviewRail(model, projects = projects, needs = needs, threads = threads, upcoming = upcoming, pending = pendingPermission, onOpenRepo = onOpenRepo, onOpenMilestones = onOpenMilestones) }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.padding(start = Space.xxl, end = Space.xxl, top = Space.xxl)) {
                    OverviewHeader(compact = false, summary = summary, span = span, spanLabel = spanLabel, visible = visible, refreshing = refreshing, onSpan = { span = it }, onReindex = { model.refreshAll() }, onScan = { model.openScanSheet(false) })
                }
                Spacer(Modifier.height(Space.lg))
                Box(Modifier.padding(horizontal = Space.xxl)) {
                    OverviewKpis(kpis, statusState, compact = false, dash = dash, projects = projects, pending = pendingPermission)
                }
                Spacer(Modifier.height(Space.md))
                Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space.xxl, vertical = Space.xxl)) {
                    // 「仓库预览」那一行的高度：右栏要让过它才和仓库卡的顶边齐（用户 2027-01-01：「这个布局可以对齐一下」）
                    var headerPx by remember { mutableIntStateOf(0) }
                    // 左列内容的高：仓库列表 + 间隔 + 两张图。右栏撑到的是这个底边，不是页面底部——两张图钉在页底会在
                    // 仓库卡和图之间空出一大段（真窗口实拍抓到）。状态都在这个普通组合作用域里读，再作为参数往下传
                    var gridPx by remember { mutableIntStateOf(0) }
                    var analyticsPx by remember { mutableIntStateOf(0) }
                    val density = LocalDensity.current
                    // 在普通组合作用域里读这个状态：BoxWithConstraints 的内容是在测量期子组合的，直接在里面读不会触发它重新量。
                    // 右栏让过的是「表头 + 表头下面那个 4dp 间隔」，才和仓库卡的顶边齐
                    val headerDp = with(density) { headerPx.toDp() } + Space.xs
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (projects.isEmpty() && status != null) {
                            OverviewEmpty(model)
                        } else {
                            Box(Modifier.onSizeChanged { headerPx = it.height }) { RepoHeader(shown.size, shown.count { it.isReadable }) }
                            Spacer(Modifier.height(Space.xs))
                            LazyColumn(
                                // fill = false：内容放得下就按内容高，两张图紧跟在仓库卡下面；放不下才占满余下高度、自己滚
                                Modifier.weight(1f, fill = false).fillMaxWidth().onSizeChanged { gridPx = it.height },
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                items(shown.chunked(2), key = { row -> row.joinToString("|") { it.name.ifBlank { it.path } } }) { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                        row.forEach { p ->
                                            RepoPreviewCard(
                                                p,
                                                threads = repoThreads(aiEntries, p.name),
                                                pending = pendingPermission,
                                                openMilestones = openMilestonesFor(milestones, p.name),
                                                modifier = Modifier.weight(1f),
                                                onClick = { onOpenRepo(p.name) },
                                            )
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                            // 语言分布 / 近 7 天活跃紧跟仓库列表，不跟着列表滚
                            if (projects.isNotEmpty()) {
                                Spacer(Modifier.height(Space.sm))
                                Box(Modifier.onSizeChanged { analyticsPx = it.height }) { OverviewAnalytics(languages, velocity, velocityState) }
                            }
                        }
                    }
                    Spacer(Modifier.width(Space.md))
                    val railViewportPx = if (projects.isNotEmpty() && analyticsPx > 0) gridPx + with(density) { Space.sm.roundToPx() } + analyticsPx else null
                    AlignedRail(headerDp = headerDp, viewportPx = railViewportPx, modifier = Modifier.width(DesktopDims.OverviewRail.dp).fillMaxHeight()) {
                        OverviewRail(model, projects = projects, needs = needs, threads = threads, upcoming = upcoming, pending = pendingPermission, onOpenRepo = onOpenRepo, onOpenMilestones = onOpenMilestones)
                    }
                }
            }
        }
    }
}

private fun openMilestonesFor(ms: MilestoneList?, repo: String): Int =
    ms?.milestones.orEmpty().count { it.status == "open" && (it.projectName == repo || it.projectId == repo) }

@Composable
private fun OverviewHeader(
    compact: Boolean,
    summary: String,
    span: DashSpan,
    spanLabel: String,
    visible: List<Project>,
    refreshing: Boolean,
    onSpan: (DashSpan) -> Unit,
    onReindex: () -> Unit,
    onScan: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                D4Eyebrow(L10n.t("cmp.d4.eyebrow.overview"))
                Spacer(Modifier.height(2.dp))
                Text(L10n.t("cmp.d4.nav.overview"), style = Type.title.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(2.dp))
                Text(summary, style = Type.label, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!compact) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    SpanTabs(span, onSpan)
                    D4PillButton(L10n.t("cmp.d4.reindex"), onReindex, enabled = !refreshing, icon = FluentIcon.ArrowSync)
                    D4PrimaryButton(L10n.t("cmp.d4.addScan"), onScan, icon = FluentIcon.Add)
                }
            }
        }
        if (compact) {
            Spacer(Modifier.height(Space.sm))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                SpanTabs(span, onSpan)
                Spacer(Modifier.weight(1f))
                D4ToolButton(FluentIcon.ArrowSync, onClick = onReindex, enabled = !refreshing, description = L10n.t("cmp.d4.reindex"), bordered = true)
                D4PrimaryButton(L10n.t("cmp.d4.addScan"), onScan, icon = FluentIcon.Add)
            }
        }
    }
}

@Composable
private fun SpanTabs(span: DashSpan, onSpan: (DashSpan) -> Unit) {
    // 分段筛选是控件（带描边的切换条）：里面的页签盒各自也是控件
    Row(
        Modifier.d4Edge(D4Edge.CONTROL).clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Panel)
            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DashSpan.entries.forEach { s ->
            val selected = s == span
            val interaction = remember(s) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg by animateToneColor(if (selected) Palette.RowSurface else if (hovered) Palette.CardHover else Color.Transparent)
            Box(
                Modifier.d4Edge(D4Edge.CONTROL).height(26.dp).clip(RoundedCornerShape(Radius.tile)).background(bg)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) { onSpan(s) }
                    .padding(horizontal = Space.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(s.label, style = Type.label.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal), color = if (selected) Palette.TextPrimary else Palette.TextSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun animateToneColor(target: Color): State<Color> = animateColorAsState(target, tween(120), label = "d4Tone")

@Composable
private fun OverviewKpis(
    kpis: List<DashKpi>,
    statusState: LoadState,
    compact: Boolean,
    dash: canopy.engine.DashboardData?,
    projects: List<Project>,
    pending: PendingPermission?,
) {
    when {
        statusState is LoadState.Failed -> D4EmptyNote("综合预览读不出来：${statusState.reason}")
        kpis.isEmpty() -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            repeat(if (compact) 2 else 4) { Box(Modifier.weight(1f).height(DesktopDims.KpiCardHeight.dp).clip(RoundedCornerShape(Radius.panel)).background(Palette.Panel)) }
        }
        compact -> Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            kpis.chunked(2).forEach { pair ->
                // 同一行卡片等高（IntrinsicSize.Min）：说明折成两行时整行一起长高，不各长各的
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    pair.forEach { kpi -> KpiCard(kpi, dash, projects, pending, Modifier.weight(1f).fillMaxHeight()) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        else -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            kpis.forEach { kpi -> KpiCard(kpi, dash, projects, pending, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Composable
private fun KpiCard(kpi: DashKpi, dash: canopy.engine.DashboardData?, projects: List<Project>, pending: PendingPermission?, modifier: Modifier) {
    val caption = remember(kpi, dash, projects, L10n.language, pending) { kpiCaption(kpi, dash, projects, pending) }
    // KPI 卡是外框：留白 24。高 124 = 24×2 + 标题 17 + 间距 2 + 数字（26sp）38 + 说明 17 + 余量 2
    // 124 是最小高度：说明行允许折成两行（「当前分支 1 · 未跟踪文件 3 · stash 0 · 2 个项目读不出来」在 Aero 真窗口里
    // 被截成「2 个项目…」——读不出来的项目数正是不能吞的那半句），同一行的卡片随之等高
    D4Card(modifier.heightIn(min = DesktopDims.KpiCardHeight.dp).fillMaxHeight()) {
        Text(kpi.title, style = Type.label.copy(fontWeight = FontWeight.Medium, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        if (kpi.kind == UiDashKpiKind.MILESTONES) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(Modifier.fillMaxWidth()) {
                    val shown = rememberCountUp(kpi.value)
                    Text(
                        "$shown%",
                        style = Type.display.copy(fontSize = 26.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
                        color = Palette.TextPrimary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(caption, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.align(Alignment.CenterEnd).padding(end = Space.xs)) {
                    D4ProgressRing(progress = kpi.progress, size = 34.dp, stroke = 4.dp, showText = false)
                }
            }
        } else {
            val shown = rememberCountUp(kpi.value)
            Text(
                "$shown",
                style = Type.display.copy(fontSize = 26.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
                color = if (kpi.needsAttention) Palette.AmberText else Palette.TextPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(caption, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun kpiCaption(kpi: DashKpi, dash: canopy.engine.DashboardData?, projects: List<Project>, pending: PendingPermission?): String {
    val d = dash ?: return kpi.caption
    return when (kpi.kind) {
        UiDashKpiKind.PROJECTS -> L10n.t("cmp.d4.kpi.projCap", d.projects.total, d.projects.listed, d.projects.active30d) + if (d.projects.failed > 0) L10n.t("cmp.kpi.failedSuffix", d.projects.failed) else ""
        UiDashKpiKind.MILESTONES -> {
            val c = d.milestones.counts
            val total = c.open + c.done + c.dropped + c.unknown
            L10n.t("cmp.d4.kpi.msCap", c.open, c.done, total) + if (c.unknown > 0) L10n.t("cmp.kpi.msUnknown", c.unknown) else ""
        }
        UiDashKpiKind.ATTENTION -> L10n.t("cmp.d4.kpi.attnCap", d.projects.dirty, if (pending != null) 1 else 0)
        UiDashKpiKind.REACH -> {
            val realBranches = projects.sumOf { (it.repoBranchCount ?: -1).coerceAtLeast(0) }
            val unreadable = projects.count { (it.repoBranchCount ?: -1) < 0 }
            L10n.t("cmp.d4.kpi.reachCap", realBranches, d.work.untrackedFiles, d.work.stashes) + if (unreadable > 0) L10n.t("cmp.kpi.unreadableBranches", unreadable) else ""
        }
    }
}

@Composable
private fun OverviewEmpty(model: AppModel) {
    D4Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            D4Avatar("canopy", size = 34.dp)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.dash.heroEmpty"), style = Type.section)
                Spacer(Modifier.height(Space.xs))
                Text(L10n.t("cmp.dash.heroEmptyBody"), style = Type.label, color = Palette.TextSecondary)
            }
            D4PrimaryButton(L10n.t("cmp.d4.addScan"), { model.openScanSheet(false) }, icon = FluentIcon.Add)
        }
    }
}

@Composable
private fun RepoHeader(total: Int, readable: Int) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(L10n.t("cmp.d4.preview.repos"), style = Type.section.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold))
            Text(L10n.t("cmp.d4.preview.reposHint"), style = Type.label, color = Palette.TextTertiary, maxLines = 1)
        }
        Text(L10n.t("cmp.d4.repos.total", total), style = Type.label, color = Palette.TextTertiary, maxLines = 1)
    }
}

@Composable
internal fun RepoPreviewCard(
    project: Project,
    threads: List<ThreadSummary>,
    pending: PendingPermission?,
    openMilestones: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val live = livenessOf(project)
    val running = threads.firstOrNull { it.running }
    val statusText: String
    val statusColor: Color
    when {
        !project.isReadable -> { statusText = L10n.t("cmp.d4.repoUnreadable"); statusColor = Palette.Red }
        pending != null -> { statusText = L10n.t("cmp.d4.status.needsYou"); statusColor = Palette.Amber }
        running != null -> { statusText = L10n.t("cmp.d4.thread.running"); statusColor = Palette.Ai }
        live == Liveness.RECENT -> { statusText = L10n.t("cmp.d4.status.quiet"); statusColor = Palette.Green }
        live == Liveness.NEEDS_ACTION -> { statusText = L10n.t("cmp.d4.status.needsYou"); statusColor = Palette.Amber }
        else -> { statusText = L10n.t("cmp.d4.status.quiet"); statusColor = Palette.Green }
    }
    val meta = remember(project, L10n.language) {
        listOfNotNull(
            project.currentBranch?.takeIf { it.isNotBlank() } ?: project.path.takeIf { it.isNotBlank() },
            repoLivenessWord(project),
            when {
                !project.isReadable -> null
                project.userDirtyCount == null || project.userDirtyCount < 0 -> L10n.t("cmp.d4.dirtyUnknown")
                project.userDirtyCount == 0L -> L10n.t("cmp.d4.dirtyClean")
                else -> L10n.t("cmp.d4.dirtyCount", project.userDirtyCount)
            },
        ).joinToString(" · ")
    }
    BoxWithConstraints(modifier.height(DesktopDims.RepoCardHeight.dp)) {
        val compactChips = maxWidth < 360.dp
        val tasks = remember(project, threads, pending, openMilestones, L10n.language, compactChips) {
            repoTasks(project, threads, pending, openMilestones, max = 4, compact = compactChips)
        }
        // 仓库卡是外框（留白 24）。高 146 = 描边 2 + 24×2 + 头行 40 + 8 + 任务片 24 + 8 + 底行 18。
        // 头行按内容撑高（名字 15sp 22 + 元信息 17 = 39 → 40）：固定 32 高时这一列上下各溢出 3.5，名字到卡顶只剩 20.5。
        // 任务片下面原有一排五格色块（「迷你白板缩略」，只有色没有字，色还和任务片对不上）：用户实拍问「这是啥，
        // 只有一个框框什么信息都没有」——它想说的任务片已经用文字说了，2026-12-31 拆掉，卡高 192 → 146。
        D4Card(
            Modifier.fillMaxSize(),
            onClick = onClick,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                D4Avatar(project.name.ifBlank { project.path }, size = 32.dp, dimmed = !project.isReadable)
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(
                        project.name.ifBlank { project.path },
                        style = Type.card.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
                        color = if (project.isReadable) Palette.TextPrimary else Palette.RedText,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(meta, style = Type.label.copy(lineHeight = 16.sp), color = if (!project.isReadable) Palette.RedText else Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                D4Tag(statusText, statusColor, dot = running != null && pending == null)
            }
            Spacer(Modifier.height(Space.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                tasks.forEach { t ->
                    // 任务状态片是带描边的小胶囊 = 控件。只有一枚时不拉满整行（读不出来的仓库只有「读不出来」一枚，
                    // 拉满像一条横幅）
                    Row(
                        Modifier.then(if (tasks.size > 1) Modifier.weight(1f) else Modifier).height(24.dp).d4Edge(D4Edge.CONTROL).clip(RoundedCornerShape(Radius.tile)).background(Palette.Inset)
                            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.tile))
                            // 左右 2 不动：状态片是控件，留白纪律不管它；加宽会把「浅更新 · 已最新」挤成省略号（真窗口实拍抓到）
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconBox(taskIcon(t.tone), size = 11.dp, tint = taskInk(t.tone))
                        Spacer(Modifier.width(2.dp))
                        Text(t.label, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (tasks.isEmpty()) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(Space.sm))
            Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                val footer = remember(project, L10n.language) { repoFooterLine(project) }
                Text(
                    footer,
                    style = Type.label.copy(lineHeight = 16.sp),
                    color = if (!project.isReadable) Palette.RedText else Palette.TextTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.sm))
                Text(L10n.t("cmp.d4.card.openCanvas"), style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp), color = Palette.AccentText, maxLines = 1)
                Spacer(Modifier.width(2.dp))
                IconBox(FluentIcon.ArrowRight, size = 12.dp, tint = Palette.AccentText)
            }
        }
    }
}

// ── 右栏三卡：需要处理 / Agent 线程 / 里程碑 ──


/**
 * 右栏与左列对齐（用户 2027-01-01：「这个布局可以对齐一下」）：顶边一律让过「仓库预览」那一行与它下面的间隔，与仓库卡齐；
 * 放得下时最后一张卡撑到视口底边（= 左列内容的底边，即两张图的底边）；放不下就整栏可滚——对齐让位给不裁切。
 * [viewportPx] 是左列内容的高度（px），由调用点量好传进来；null = 用整块地方的高度。
 * 不用探针子组合去量自然高度（不摆放的节点仍留在语义树里，读屏和判据会把右栏数成两遍），
 * 改成在 [RailLayout] 里给最后一张卡一个「视口余下高度」的下限：放得下就被撑到底，内容更高时照长、外层照滚。
 */
@Composable
private fun AlignedRail(headerDp: Dp, viewportPx: Int?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        // 约束值与调用点传进来的数在测量期子组合里读没有问题——它们不是状态
        val viewport = viewportPx ?: with(density) { (maxHeight - headerDp).roundToPx() }.coerceAtLeast(0)
        Column(Modifier.fillMaxHeight().padding(top = headerDp).verticalScroll(rememberScrollState())) {
            RailLayout(viewportPx = viewport) { content() }
        }
    }
}

/** 右栏的量法：前面的卡按内容高；最后一张卡的高度下限 = 视口扣掉前面的卡之后余下的高度，上不封顶。 */
@Composable
private fun RailLayout(viewportPx: Int, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = Space.sm.roundToPx()
        val n = measurables.size
        if (n == 0) return@Layout layout(0, 0) {}
        val placeables = arrayOfNulls<Placeable>(n)
        var used = 0
        for (i in 0 until n - 1) {
            val p = measurables[i].measure(Constraints(maxWidth = constraints.maxWidth))
            placeables[i] = p
            used += p.height + gap
        }
        val last = measurables[n - 1].measure(
            Constraints(minWidth = 0, maxWidth = constraints.maxWidth, minHeight = (viewportPx - used).coerceAtLeast(0), maxHeight = Constraints.Infinity),
        )
        placeables[n - 1] = last
        layout(constraints.maxWidth, used + last.height) {
            var y = 0
            placeables.forEach { p ->
                p!!.place(0, y)
                y += p.height + gap
            }
        }
    }
}

@Composable
private fun OverviewRail(
    model: AppModel,
    projects: List<Project>,
    needs: List<Project>,
    threads: List<ThreadSummary>,
    upcoming: List<Milestone>,
    pending: PendingPermission?,
    onOpenRepo: (String) -> Unit,
    onOpenMilestones: () -> Unit,
) {
    val ms by model.milestones.collectAsState()
    val hasProject = projects.isNotEmpty()
    // 需要处理：权限等待 / 里程碑 / 脏仓库 / 不可读仓库（都来自引擎或 ACP 事实）。
    data class NeedUi(val title: String, val subtitle: String, val tone: TaskTone, val icon: FluentIcon, val onClick: () -> Unit)
    val needItems = buildList {
        if (pending != null) {
            add(
                NeedUi(
                    title = pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.permission") } + " □ " + L10n.t("cmp.d4.need.permSuffix"),
                    subtitle = pending.agentName + " · ACP",
                    tone = TaskTone.AMBER,
                    icon = FluentIcon.Key,
                    onClick = { pendingRepo(projects, pending)?.let { onOpenRepo(it) } ?: onOpenMilestones() },
                )
            )
        }
        upcoming.take(2).forEach { m ->
            val days = when {
                m.overdue -> L10n.t("ms.overdue")
                m.daysToTarget >= 0 -> L10n.t("cmp.ms.daysLeft", m.daysToTarget)
                else -> L10n.t("cmp.d4.ms.noDate")
            }
            add(
                NeedUi(
                    title = L10n.t("cmp.d4.need.msTitle", m.name, days),
                    subtitle = listOfNotNull(
                        m.projectName.ifBlank { m.projectId }.takeIf { it.isNotBlank() },
                        L10n.t("ms.filter.open"),
                        m.tag.takeIf { it.isNotBlank() }?.let { "#$it" },
                    ).joinToString(" · "),
                    tone = TaskTone.PURPLE,
                    icon = FluentIcon.Target,
                    onClick = onOpenMilestones,
                )
            )
        }
        needs.filter { it != projects.firstOrNull { p -> p.name == (pendingRepo(projects, pending) ?: "") } }.take(3).forEach { p ->
            val tone = if (!p.isReadable) TaskTone.RED else TaskTone.AMBER
            val title = if (!p.isReadable) L10n.t("cmp.d4.need.unreadable", p.name.ifBlank { p.path })
            else L10n.t("cmp.d4.need.dirty", p.userDirtyCount ?: 1)
            val sub = if (!p.isReadable) (p.error ?: L10n.t("cmp.d4.repoUnreadable"))
            else listOfNotNull(p.name, p.currentBranch?.takeIf { it.isNotBlank() }).joinToString(" · ")
            add(NeedUi(title, sub, tone, if (!p.isReadable) FluentIcon.Warning else FluentIcon.Folder, { onOpenRepo(p.name) }))
        }
    }.take(3)

    // 右栏三卡都是外框（默认留白 24）；卡内的行是内框（留白 12）
    D4Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("cmp.d4.preview.needs"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            CountBubble(needItems.size, Palette.Amber)
        }
        Spacer(Modifier.height(Space.sm))
        if (needItems.isEmpty()) {
            Text(L10n.t("cmp.d4.overview.needsNone"), style = Type.label, color = Palette.TextSecondary, modifier = Modifier.padding(vertical = Space.sm))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                needItems.forEach { item ->
                    NeedCardRow(item.title, item.subtitle, taskColor(item.tone), taskInk(item.tone), item.icon, item.onClick)
                }
            }
        }
    }

    // Agent 线程
    val threadRows: List<Triple<String, String, TaskTone>> = buildList {
        if (pending != null) {
            add(Triple(pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.permission") }, pending.agentName + " · " + L10n.t("cmp.d4.thread.waitingPermission"), TaskTone.AMBER))
        }
        threads.take(3).forEach { t ->
            val tone = when (t.status) {
                AiOperationStatus.RUNNING -> TaskTone.CYAN
                AiOperationStatus.SUCCEEDED -> TaskTone.GREEN
                AiOperationStatus.FAILED -> TaskTone.RED
                AiOperationStatus.DEGRADED -> TaskTone.AMBER
                else -> TaskTone.NEUTRAL
            }
            add(Triple(t.title, listOfNotNull(t.backend?.takeIf { it.isNotBlank() }, t.latestMessage.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { "-" }, tone))
        }
    }.take(3)
    D4Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("cmp.d4.preview.threads"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            CountBubble(threadRows.size, Palette.Ai)
        }
        Spacer(Modifier.height(Space.sm))
        if (threadRows.isEmpty()) {
            Text(L10n.t("cmp.d4.overview.threadsNone"), style = Type.label, color = Palette.TextSecondary, modifier = Modifier.padding(vertical = Space.sm))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                threadRows.forEach { (title, sub, tone) ->
                    D4Inset(Modifier.fillMaxWidth().clickable { model.openAiLog() }) {
                        Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(taskColor(tone)))
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(sub, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(Space.xs))
                        D4Tag(
                            when (tone) {
                                TaskTone.AMBER -> L10n.t("cmp.d4.thread.waitingPermission")
                                TaskTone.CYAN -> L10n.t("cmp.d4.thread.running")
                                TaskTone.GREEN -> L10n.t("cmp.d4.thread.done")
                                TaskTone.RED -> L10n.t("cmp.d4.thread.failed")
                                else -> L10n.t("cmp.d4.thread.idle")
                            },
                            taskColor(tone),
                        )
                    }
                }
            }
        }
    }

    // 里程碑
    D4Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("ms.page.title"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            val linkInteraction = remember { MutableInteractionSource() }
            val linkHovered by linkInteraction.collectIsHoveredAsState()
            Row(
                Modifier.clip(RoundedCornerShape(Radius.tile)).hoverable(linkInteraction)
                    .clickable(interactionSource = linkInteraction, indication = null, onClick = onOpenMilestones)
                    .padding(horizontal = Space.xs, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(L10n.t("cmp.d4.ms.viewAll"), style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp), color = if (linkHovered) Palette.AccentText else Palette.AccentText.copy(alpha = 0.9f), maxLines = 1)
                Spacer(Modifier.width(2.dp))
                IconBox(FluentIcon.ArrowRight, size = 12.dp, tint = Palette.AccentText)
            }
        }
        Spacer(Modifier.height(Space.sm))
        if (upcoming.isEmpty()) {
            Text(if (hasProject) L10n.t("cmp.d4.ms.noneUpcoming") else L10n.t("cmp.d4.ms.noneUpcoming"), style = Type.label, color = Palette.TextSecondary, modifier = Modifier.padding(vertical = Space.sm))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                upcoming.take(2).forEach { m ->
                    D4Inset(Modifier.fillMaxWidth().clickable { onOpenMilestones() }) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(m.name, style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(Space.xs))
                                Text(
                                    when {
                                        m.overdue -> L10n.t("ms.overdue")
                                        m.daysToTarget >= 0 -> L10n.t("cmp.ms.daysLeft", m.daysToTarget)
                                        else -> L10n.t("cmp.d4.ms.noDate")
                                    },
                                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                    color = if (m.overdue) Palette.AmberText else Palette.AmberText.copy(alpha = 0.9f),
                                    maxLines = 1,
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                listOfNotNull(
                                    m.projectName.ifBlank { m.projectId }.takeIf { it.isNotBlank() },
                                    if (m.status == "open") L10n.t("ms.filter.open") else L10n.t("cmp.rest"),
                                    m.tag.takeIf { it.isNotBlank() }?.let { "#$it" },
                                ).joinToString(" · "),
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(Space.xs))
                            D4ProgressBar(
                                progress = if (m.status == "done" || m.tagReached) 1f else null,
                                modifier = Modifier.fillMaxWidth(),
                                height = 2.dp,
                                color = Palette.Deep,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun pendingRepo(projects: List<Project>, pending: PendingPermission?): String? {
    if (pending == null) return null
    val tool = pending.toolTitle.lowercase()
    val raw = pending.toolTitle
    val found = projects.firstOrNull { p -> p.name.isNotBlank() && (tool.contains(p.name.lowercase()) || raw.contains(p.path)) }
    return found?.name
}

@Composable
private fun CountBubble(count: Int, color: Color) {
    Box(
        Modifier.size(20.dp).d4Edge(D4Edge.CONTROL).clip(RoundedCornerShape(999.dp)).background(color.copy(alpha = 0.16f))
            .border(Material.borderWidth, color.copy(alpha = 0.35f), RoundedCornerShape(999.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text("$count", style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp), color = inkOrText(color), maxLines = 1)
    }
}

private fun inkOrText(color: Color): Color = when (color) {
    Palette.Amber -> Palette.AmberText
    Palette.Ai -> Palette.AiText
    Palette.Red -> Palette.RedText
    Palette.Green -> Palette.GreenText
    Palette.Accent -> Palette.AccentText
    else -> Palette.TextSecondary
}

@Composable
private fun NeedCardRow(title: String, subtitle: String, tint: Color, ink: Color, icon: FluentIcon, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 带描边的两行行 = 内框：文字到行框四边 ≥ 12
    Row(
        Modifier.fillMaxWidth()
            .d4Edge(D4Edge.INNER)
            .clip(RoundedCornerShape(Radius.controlLg))
            .background(if (hovered) Palette.RowSurface else Palette.Inset)
            .border(Material.borderWidth, if (hovered) Palette.StrokeHover else Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(Radius.tile)).background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { IconBox(icon, size = 14.dp, tint = ink) }
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Space.xs))
        IconBox(FluentIcon.ChevronDown, size = 12.dp, tint = Palette.TextTertiary)
    }
}

// ── 底部两张分析卡：语言分布 / 近 7 天活跃 ──

@Composable
/**
 * 分析区两张卡：语言分布（引擎 dashboard）+ 提交速度（引擎 velocity：全部 ref 上按 ISO 周的提交数）。
 * 提交速度原先画的是进度日志里记下的提交数（引擎每次更新时数到的），现在换成 git 历史本身。
 */
private fun OverviewAnalytics(languages: List<LangCount>, velocity: List<VelocityReport>?, velocityState: LoadState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        D4Card(Modifier.weight(1f).height(154.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.d4.preview.languages"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                Text(L10n.t("cmp.d4.analytics.trackedFiles"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary)
            }
            Spacer(Modifier.height(Space.sm))
            if (languages.isEmpty()) {
                Text(L10n.t("cmp.d4.analytics.noLanguages"), style = Type.label, color = Palette.TextSecondary)
            } else {
                SegmentBar(languages.map { it.count }, languages.indices.map { Composition12[it % Composition12.size] })
                Spacer(Modifier.height(Space.sm))
                val total = languages.sumOf { it.count }.coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    languages.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                            row.forEachIndexed { idx, l ->
                                val i = languages.indexOf(l)
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(Composition12[i % Composition12.size]))
                                    Spacer(Modifier.width(Space.xs))
                                    Text("${l.language} ${(l.count * 100 / total)}%", style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (row.size < 3) { repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } }
                        }
                    }
                }
            }
        }
        // 提交速度：四态诚实——读取中 / 读不出来（带原因）/ 没有一个可读的仓库 / 有数据
        val overview = remember(velocity) { velocity?.let(::velocityOverview) }
        val windowWeeks = velocity?.firstOrNull { it.ok }?.windowWeeks?.takeIf { it > 0 } ?: overview?.weeks?.size?.toLong() ?: 12L
        D4Card(Modifier.weight(1.15f).height(154.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.d4.velocity.title"), style = Type.section.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                Text(L10n.t("cmp.d4.velocity.weeks", windowWeeks), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary)
            }
            Spacer(Modifier.height(Space.sm))
            when {
                velocityState is LoadState.Failed -> {
                    val why = (velocityState as LoadState.Failed).reason
                    Text(L10n.t("cmp.d4.velocity.failed", why), style = Type.label, color = Palette.AmberText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                overview == null && velocityState == LoadState.Loading -> Text(L10n.t("cmp.d4.velocity.loading"), style = Type.label, color = Palette.TextSecondary)
                overview == null -> Text(L10n.t("cmp.d4.velocity.unreadable"), style = Type.label, color = Palette.TextSecondary)
                else -> {
                    val partialIndex = overview.weeks.indexOfFirst { it.partial }.takeIf { it >= 0 }
                    WeekBars(overview.weeks.map { it.commits }, Modifier.fillMaxWidth().weight(1f), partialIndex = partialIndex)
                    Spacer(Modifier.height(Space.xs))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 未知显示「?」不显示 0：没有一个完整周时 perWeek 是 -1
                        Text(L10n.t("cmp.d4.velocity.perWeek", velocityPerWeekText(overview.perWeek)), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary)
                        Spacer(Modifier.width(Space.sm))
                        val change = overview.change7d
                        val signed = if (change > 0) "+$change" else change.toString()
                        Text(L10n.t("cmp.d4.velocity.trend7d", velocityTrendMark(overview.trend7d), signed), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary)
                        Spacer(Modifier.weight(1f))
                        val tail = when {
                            overview.unreadable > 0 -> L10n.t("cmp.d4.velocity.unreadableCount", overview.unreadable)
                            partialIndex != null -> L10n.t("cmp.d4.velocity.partial")
                            else -> ""
                        }
                        if (tail.isNotEmpty()) {
                            Text(tail, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 周柱的语义披露——**只给判据用**：Canvas 上没有文字，判据量不到「画的是哪几根、哪一根是未满周」。
 * 半透明那一根全靠调用点把 [WeekBars.partialIndex] 传进来，漏传了图照样画、只是本周被读成「掉下去了」，
 * 所以把柱高序列与未满下标挂在语义上，由判据对着引擎回执核。
 */
internal data class VelocityBars(val values: List<Long>, val partialIndex: Int?)

internal val VelocityBarsKey = SemanticsPropertyKey<VelocityBars>("VelocityBars")

/**
 * 周柱：[partialIndex] 那一根是还没过完的本周期（引擎恒发 partial=true），画成半透明——它天然比完整周矮，
 * 不标出来会被读成「这周掉下去了」。
 */
@Composable
private fun WeekBars(values: List<Long>, modifier: Modifier = Modifier, partialIndex: Int? = null) {
    val maxV = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val grow = remember { Animatable(0f) }
    LaunchedEffect(values) {
        if (Motion.reducedMotion) { grow.snapTo(1f); return@LaunchedEffect }
        grow.snapTo(0f)
        grow.animateTo(1f, tween(Motion.duration(650), easing = Motion.easeOut))
    }
    Canvas(modifier.semantics { this[VelocityBarsKey] = VelocityBars(values, partialIndex) }) {
        val n = max(1, values.size)
        val gap = 8.dp.toPx()
        val barW = (size.width - gap * (n - 1)) / n
        val baseY = size.height - 4.dp.toPx()
        val maxH = (size.height - 12.dp.toPx()).coerceAtLeast(1f)
        val p = grow.value
        values.forEachIndexed { i, v ->
            val h = (maxH * (v.toFloat() / maxV.toFloat()) * p).coerceAtLeast(2.dp.toPx())
            val x = i * (barW + gap)
            // 最后一根是本周：accent 色；未完的那一根整体压到一半透明
            val color = if (i == values.lastIndex) Palette.Accent else Palette.Deep
            val partial = i == partialIndex
            drawRoundRect(
                color = color.copy(alpha = (if (v > 0) 0.85f else 0.28f) * (if (partial) 0.5f else 1f)),
                topLeft = Offset(x, baseY - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
        }
        drawLine(Palette.Stroke, Offset(0f, baseY + 2.dp.toPx()), Offset(size.width, baseY + 2.dp.toPx()), strokeWidth = 1f)
    }
}

@Composable
private fun SegmentBar(counts: List<Long>, colors: List<Color>) {
    val total = counts.sum().coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)).background(Palette.BarTrack)) {
        counts.forEachIndexed { i, c ->
            if (c > 0) {
                Box(Modifier.weight(c.toFloat() / total.toFloat()).fillMaxHeight().background(colors.getOrElse(i) { Palette.Accent }))
            }
        }
    }
}
