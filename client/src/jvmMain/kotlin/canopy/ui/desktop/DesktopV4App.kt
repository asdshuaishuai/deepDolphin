// DesktopV4App.kt —— v0.4 桌面客户端根：顶栏（菜单 / 引擎状态 / 偏好）+ 工作台侧栏 + 综合预览 + 里程碑 + 任务画布。
//
// 【信息架构】侧栏只有工作台：搜索、综合预览、里程碑、仓库列表与状态条；
// 「添加 / 扫描仓库」在综合预览页头；偏好设置是原生风格的独立模态窗口（顶栏齿轮 / 菜单进入）。
// 【数据纪律】所有 KPI / 语言 / 提交构成 / 待办 / 线程 / 里程碑全部来自 AppModel 的引擎事实与
// DesktopLogic 纯函数；空态 / 失败 / 未披露分开呈现，失败项目保留在侧栏与预览卡上。
// 【模态宿主】ConfirmHost 与 SheetScrim 由 App 根托管；本根托管 ScanSheet / AgentSheet / AiActivitySheet /
// CommitSheet / 批量确认与结果面板 / 偏好窗口 / ACP 权限确认，所有弹层仍走既有 SheetPresence 退场。

package canopy.ui.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import canopy.agent.AcpPermissionCenter
import canopy.agent.AcpRegistry
import canopy.agent.BUILTIN_AGENT_ID
import canopy.engine.Milestone
import canopy.engine.Project
import canopy.engine.StatusEnvelope
import canopy.ui.AgentBulkResultSheet
import canopy.ui.AgentSheet
import canopy.ui.AiActivitySheet
import canopy.ui.AppModel
import canopy.ui.BulkUpdateConfirmDialog
import canopy.ui.CommitSheet
import canopy.ui.ConfStore
import canopy.ui.Composition12
import canopy.ui.DashKpi
import canopy.ui.DashKpiKind
import canopy.ui.DashMilestoneScope
import canopy.ui.DashSpan
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.FluentDropdown
import canopy.ui.FluentIcon
import canopy.ui.GraphKind
import canopy.ui.GraphPage
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.LoadState
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.ShortcutMap
import canopy.ui.SidebarSearchFocus
import canopy.ui.SheetPresence
import canopy.ui.SheetSurface
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.askMilestoneConfirm
import canopy.ui.askRemoveProjectConfirm
import canopy.ui.briefTask
import canopy.ui.dashKpis
import canopy.ui.dashSummaryLine
import canopy.ui.retainLast
import kotlinx.coroutines.flow.collect
import java.awt.Desktop
import java.net.URI

private fun openUrl(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}

@Composable
fun DesktopV4App(
    model: AppModel,
    initialSection: String? = null,
    initialProject: String? = null,
    onQuit: (() -> Unit)? = null,
) {
    val status by model.status.collectAsState()
    val statusState by model.statusState.collectAsState()
    val projects = status?.projects.orEmpty()
    val legacyRoute by model.route.collectAsState()
    val legacySelected by model.selectedProject.collectAsState()
    val scanSheet by model.scanSheet.collectAsState()
    val agentOpen by model.agentOpen.collectAsState()
    val aiLogOpen by model.aiLogOpen.collectAsState()
    val commitSheet by model.commitSheet.collectAsState()
    val pendingPermission by AcpPermissionCenter.pending.collectAsState()
    val lastResult by model.lastResult.collectAsState()
    val lastError by model.lastError.collectAsState()
    val refreshing by model.refreshing.collectAsState()

    val initialKind = remember(initialSection) { graphKindOf(initialSection) }
    var section by remember { mutableStateOf(if (initialKind != null) DeskSection.CANVAS else deskSectionFor(initialSection, initialProject)) }
    var selectedRepo by remember { mutableStateOf(initialProject?.takeIf { it.isNotBlank() }) }
    var graphKind by remember { mutableStateOf(initialKind) }
    var graphConfidence by remember {
        mutableStateOf(initialSection?.trim()?.lowercase() in setOf("confidence", "patchcheck"))
    }
    var prefsOpen by remember { mutableStateOf(initialSection?.trim()?.lowercase() == "settings") }
    var prefsTab by remember { mutableStateOf(PrefsTab.AGENT) }
    var paletteOpen by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }

    // 深链 / 旧路由 → 新外壳的一次性对齐（model 在 App 根里已经走过 goRoute）。
    LaunchedEffect(initialSection, initialProject) {
        val s = initialSection?.trim()?.lowercase().orEmpty()
        val p = initialProject?.takeIf { it.isNotBlank() }
        val kind = graphKindOf(s)
        when {
            kind != null -> {
                section = DeskSection.CANVAS
                graphKind = kind
                graphConfidence = s == "confidence" || s == "patchcheck"
                if (p != null) {
                    selectedRepo = p
                    model.goRoute(kind.route, p)
                }
            }
            p != null -> {
                selectedRepo = p
                section = DeskSection.CANVAS
                graphKind = null
                graphConfidence = false
                model.goRoute(AppModel.Route.PROJECT, p)
            }
            s == "milestones" -> {
                section = DeskSection.MILESTONES
                model.goRoute(AppModel.Route.MILESTONES)
            }
        }
    }
    // graph 深链未带 project：优先取 model 已选中的仓库，否则等仓库列表到达后取第一个可读仓库。
    LaunchedEffect(legacySelected, graphKind, projects) {
        if (graphKind != null && selectedRepo == null) {
            selectedRepo = legacySelected ?: projects.firstOrNull { it.isReadable }?.name ?: projects.firstOrNull()?.name
        }
    }
    // 图谱页「返回仓库」走 model.goRoute(PROJECT, name)：清掉图谱覆盖层，回到任务画布。
    LaunchedEffect(legacyRoute) {
        if (graphKind != null && (legacyRoute == AppModel.Route.PROJECT)) {
            graphKind = null
            graphConfidence = false
            section = DeskSection.CANVAS
            selectedRepo = legacySelected ?: selectedRepo
        }
    }

    fun openOverview() {
        section = DeskSection.OVERVIEW
        graphKind = null
        graphConfidence = false
        model.goRoute(AppModel.Route.DASHBOARD)
    }
    fun openMilestones() {
        section = DeskSection.MILESTONES
        graphKind = null
        graphConfidence = false
        model.goRoute(AppModel.Route.MILESTONES)
    }
    fun openRepo(name: String) {
        if (name.isBlank()) return
        selectedRepo = name
        section = DeskSection.CANVAS
        graphKind = null
        graphConfidence = false
        model.goRoute(AppModel.Route.PROJECT, name)
    }
    fun openGraph(kind: GraphKind, confidence: Boolean = false) {
        val repo = selectedRepo
            ?: projects.firstOrNull { it.isReadable }?.name
            ?: projects.firstOrNull()?.name
            ?: return
        selectedRepo = repo
        section = DeskSection.CANVAS
        graphKind = kind
        graphConfidence = confidence
        model.goRoute(kind.route, repo)
    }
    fun openPrefs(tab: PrefsTab) {
        prefsTab = tab
        prefsOpen = true
    }

    // AWT 快捷键桥：导航 / 设置动作落到新外壳状态（刷新、深浅更新、停止仍走 model.runShortcut）。
    DisposableEffect(Unit) {
        DesktopBridge.active = true
        onDispose { DesktopBridge.active = false }
    }
    LaunchedEffect(Unit) {
        DesktopBridge.commands.collect { action ->
            when (action) {
                ShortcutMap.Action.DASHBOARD, ShortcutMap.Action.BOARD -> openOverview()
                ShortcutMap.Action.MILESTONES -> openMilestones()
                ShortcutMap.Action.CURRENT_PROJECT -> {
                    if (section != DeskSection.CANVAS || selectedRepo == null) {
                        val first = projects.firstOrNull { it.isReadable } ?: projects.firstOrNull()
                        first?.let { openRepo(it.name) }
                    }
                }
                ShortcutMap.Action.CONFIDENCE, ShortcutMap.Action.PATCHCHECK ->
                    openGraph(GraphKind.INDEX, confidence = true)
                else -> Unit
            }
        }
    }
    LaunchedEffect(Unit) {
        DesktopBridge.prefsRequests.collect { tab ->
            if (tab != null) {
                prefsTab = tab
                prefsOpen = true
                DesktopBridge.consumePrefs()
            }
        }
    }
    LaunchedEffect(Unit) {
        DesktopBridge.paletteRequests.collect { wanted ->
            if (wanted) {
                paletteOpen = true
                DesktopBridge.consumePalette()
            }
        }
    }

    val currentTitle = when {
        graphKind != null && selectedRepo != null -> graphKind!!.titleWord()
        section == DeskSection.OVERVIEW -> L10n.t("cmp.d4.nav.overview")
        section == DeskSection.MILESTONES -> L10n.t("ms.page.title")
        selectedRepo != null -> selectedRepo!!
        else -> L10n.t("cmp.d4.canvas.title")
    }
    val needsCount = remember(projects) { needsAttentionProjects(projects).size }
    val currentSubtitle = when {
        graphKind != null -> selectedRepo.orEmpty()
        section == DeskSection.OVERVIEW -> if (needsCount > 0) {
            L10n.t("cmp.kpi.summaryAttention", projects.size, needsCount)
        } else {
            L10n.t("cmp.kpi.summary", projects.size)
        }
        section == DeskSection.MILESTONES -> L10n.t("cmp.d4.overview.sub")
        selectedRepo != null -> liveRepoSubtitle(projects, selectedRepo!!)
        else -> ""
    }
    val agentLabel = remember(prefsOpen, L10n.language) {
        val id = ConfStore.readKey("agent.default") ?: BUILTIN_AGENT_ID
        if (id == BUILTIN_AGENT_ID) "Canopy Agent" else AcpRegistry.load().byId(id)?.name ?: id
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().then(
                // 偏好窗口打开时，底层外壳在合并语义树里整体隐去（模态之下是惰性上下文）。
                // 已知边界：离屏对比度体检读未合并语义树，仍会量到遮罩压暗的底层文字（见 PLAN）。
                if (prefsOpen) Modifier.clearAndSetSemantics { } else Modifier,
            ),
        ) {
            DesktopTopBar(
                title = currentTitle,
                model = model,
                onOpenOverview = ::openOverview,
                onOpenMilestones = ::openMilestones,
                onOpenPrefs = ::openPrefs,
                onQuit = onQuit,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val compact = maxWidth < DesktopDims.RootCompactBelow.dp
                Row(Modifier.fillMaxSize()) {
                    DesktopSidebar(
                        model = model,
                        projects = projects,
                        section = section,
                        selectedRepo = selectedRepo,
                        graphOpen = graphKind != null,
                        search = search,
                        onSearch = { search = it },
                        onOverview = ::openOverview,
                        onMilestones = ::openMilestones,
                        onRepo = ::openRepo,
                        width = if (compact) DesktopDims.SidebarCompact.dp else DesktopDims.SidebarWide.dp,
                        compact = compact,
                    )
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Stroke))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        // 内容条（设计稿 46px 面包屑 + 默认执行者 + 命令胶囊 + 刷新）：
                        // 页面级反馈条只在综合预览 / 里程碑显示；画布与详情自带走参与错误呈现。
                        Column(Modifier.fillMaxSize()) {
                            DesktopContentBar(
                                title = currentTitle,
                                subtitle = currentSubtitle,
                                agentLabel = agentLabel,
                                refreshing = refreshing,
                                onPalette = { paletteOpen = true },
                                onPrefs = { openPrefs(PrefsTab.AGENT) },
                                onRefresh = { model.refreshAll() },
                            )
                            if (section != DeskSection.CANVAS && graphKind == null) {
                                DesktopFeedbackStrip(model, lastResult, lastError)
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when {
                                    graphKind != null && selectedRepo != null -> GraphPage(model, graphKind!!, selectedRepo!!, initialConfidenceEvaluation = graphConfidence)
                                    section == DeskSection.OVERVIEW -> OverviewPage(
                                        model = model,
                                        status = status,
                                        statusState = statusState,
                                        projects = projects,
                                        onOpenRepo = ::openRepo,
                                        onOpenMilestones = ::openMilestones,
                                    )
                                    section == DeskSection.MILESTONES -> DesktopMilestonesPage(
                                        model = model,
                                        projects = projects,
                                        onOpenRepo = ::openRepo,
                                    )
                                    else -> DesktopCanvasPage(
                                        model = model,
                                        repoName = selectedRepo,
                                        projects = projects,
                                        onBack = ::openOverview,
                                        onOpenGraph = { openGraph(it, confidence = false) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // 画布外的 ACP 权限确认（画布内由 Agent 线程物件就地承载）。
        if (pendingPermission != null && (section != DeskSection.CANVAS || graphKind != null)) {
            PermissionPromptCard(
                pending = pendingPermission!!,
                modifier = Modifier.align(Alignment.BottomEnd).padding(Space.lg),
            )
        }
        // 命令胶囊 / Ctrl+K 面板。
        DesktopCommandPalette(
            open = paletteOpen,
            model = model,
            projects = projects,
            onDismiss = { paletteOpen = false },
            onOverview = ::openOverview,
            onMilestones = ::openMilestones,
            onRepo = ::openRepo,
            onPrefs = ::openPrefs,
        )
        // 偏好设置（窗口内模态）。
        if (prefsOpen) {
            DesktopPrefsOverlay(
                model = model,
                onDismiss = { prefsOpen = false },
                initialTab = prefsTab,
            )
        }
    }

    // ── 既有单证弹层（在这些弹层上，App 根的 SheetScrim / ConfirmHost 负责遮罩与确认）──
    val scanSingle = retainLast(scanSheet)
    DesktopScanSheet(model, initialSingle = scanSingle ?: false, present = scanSheet != null)
    AgentSheet(model, present = agentOpen)
    AiActivitySheet(model, present = aiLogOpen)
    val commitProject = retainLast(commitSheet)
    CommitSheet(model, project = commitProject ?: "", present = commitSheet != null)
    BulkUpdateConfirmDialog(model)
    AgentBulkResultSheet(model)
}

private fun liveRepoSubtitle(projects: List<Project>, repo: String): String {
    val p = projects.firstOrNull { it.name == repo } ?: return repo
    return listOfNotNull(
        p.currentBranch?.takeIf { it.isNotBlank() }?.let { "分支 $it" },
        if (p.isReadable) null else "读不出来",
    ).joinToString(" · ").ifBlank { p.path }
}

@Composable
private fun DesktopContentBar(
    title: String,
    subtitle: String,
    agentLabel: String,
    refreshing: Boolean,
    onPalette: () -> Unit,
    onPrefs: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(DesktopDims.ContentBar.dp).background(Palette.BgBase).padding(horizontal = Space.xl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Canopy", style = Type.micro, color = Palette.TextSecondary)
            Text(" / ", style = Type.micro, color = Palette.TextSecondary)
            Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.width(Space.sm))
                Text(
                    subtitle, style = Type.micro, color = Palette.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            D4MiniButton(
                "${L10n.t("cmp.d4.palette.open")}  Ctrl+K",
                onPalette,
                icon = FluentIcon.Search,
            )
            Spacer(Modifier.width(Space.sm))
            D4MiniButton(agentLabel, onPrefs, icon = FluentIcon.Bot)
            Spacer(Modifier.width(Space.xs))
            D4ToolButton(
                FluentIcon.ArrowSync,
                onClick = onRefresh,
                enabled = !refreshing,
                description = L10n.t("toolbar.refresh"),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
    }
}

private fun graphKindOf(section: String?): GraphKind? = when (section?.trim()?.lowercase()) {
    "graph", "confidence" -> GraphKind.INDEX
    "arch" -> GraphKind.ARCH
    else -> null
}

@Composable
private fun DesktopFeedbackStrip(model: AppModel, result: String?, error: String?) {
    if (result == null && error == null) return
    Row(
        Modifier.fillMaxWidth().background(Palette.Inlay).padding(horizontal = Space.xl, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val failed = result != null && "✗" in result
        IconBox(
            if (error != null || failed) FluentIcon.Warning else FluentIcon.CheckmarkCircle,
            size = 16.dp,
            tint = if (error != null || failed) Palette.AmberText else Palette.GreenText,
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            result ?: error.orEmpty().removePrefix("⚠ "),
            style = Type.label,
            color = if (error != null || failed) Palette.AmberText else Palette.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        D4ToolButton(FluentIcon.Dismiss, onClick = { model.dismissFeedback() })
    }
}

@Composable
private fun PermissionPromptCard(pending: canopy.agent.PendingPermission, modifier: Modifier = Modifier) {
    D4Card(modifier.width(360.dp), padding = PaddingValues(Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(FluentIcon.Key, size = 18.dp, tint = Palette.AmberText)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.thread.permission"), style = Type.card.copy(fontWeight = FontWeight.SemiBold))
                Text("${pending.agentName} · ${pending.toolTitle}", style = Type.micro, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            val allow = pending.allowOption()
            val reject = pending.rejectOption()
            D4MiniButton(L10n.t("cmp.d4.thread.allowOnce"), { AcpPermissionCenter.respond(allow?.optionId) }, enabled = allow != null, container = Palette.Accent, onContainer = Palette.OnAccent)
            D4MiniButton(L10n.t("cmp.d4.thread.deny"), { AcpPermissionCenter.respond(reject?.optionId) }, enabled = reject != null, container = Palette.Red, onContainer = canopy.ui.readableOn(Palette.Red))
            Spacer(Modifier.weight(1f))
            Text(pending.toolKind.ifBlank { "tool" }, style = Type.micro, color = Palette.TextTertiary)
        }
    }
}

// ══════════════════ 顶栏 ══════════════════

@Composable
private fun DesktopTopBar(
    title: String,
    model: AppModel,
    onOpenOverview: () -> Unit,
    onOpenMilestones: () -> Unit,
    onOpenPrefs: (PrefsTab) -> Unit,
    onQuit: (() -> Unit)?,
) {
    val status by model.status.collectAsState()
    val refreshing by model.refreshing.collectAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(DesktopDims.TopBar.dp).background(Palette.Sidebar).padding(horizontal = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(Radius.control)).background(Palette.Accent.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Sparkle, size = 14.dp, tint = Palette.AccentText) }
            Spacer(Modifier.width(Space.sm))
            Text("Canopy", style = Type.card.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary)
            Spacer(Modifier.width(Space.md))
            TopMenu(L10n.t("cmp.d4.menu.file")) { close ->
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.d4.addScan"), style = Type.body) },
                    onClick = { close(); model.openScanSheet(false) },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.d4.prefs.title"), style = Type.body) },
                    onClick = { close(); onOpenPrefs(PrefsTab.GENERAL) },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.d4.nav.overview"), style = Type.body) },
                    onClick = { close(); onOpenOverview() },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("ms.page.title"), style = Type.body) },
                    onClick = { close(); onOpenMilestones() },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("common.quit"), style = Type.body) },
                    onClick = { close(); onQuit?.invoke() },
                )
            }
            TopMenu(L10n.t("cmp.d4.menu.actions")) { close ->
                DropdownMenuItem(
                    text = { Text(L10n.t("toolbar.refresh"), style = Type.body) },
                    onClick = { close(); model.refreshAll() },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("update.shallowAll"), style = Type.body) },
                    onClick = { close(); model.requestBulkUpdate(deep = false) },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("update.deepAll"), style = Type.body) },
                    onClick = { close(); model.requestBulkUpdate(deep = true) },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.ai.logTitle"), style = Type.body) },
                    onClick = { close(); model.openAiLog() },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.menu.stopUpdate"), style = Type.body) },
                    onClick = { close(); model.stopUpdate() },
                )
            }
            TopMenu(L10n.t("cmp.d4.menu.help")) { close ->
                DropdownMenuItem(
                    text = { Text(L10n.t("settings.openSource"), style = Type.body) },
                    onClick = { close(); onOpenPrefs(PrefsTab.CREDITS) },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.d4.agent.registry"), style = Type.body) },
                    onClick = { close(); openUrl(canopy.agent.ACP_REGISTRY_URL) },
                )
                DropdownMenuItem(
                    text = { Text(L10n.t("menu.github"), style = Type.body) },
                    onClick = { close(); openUrl("https://github.com/asdshuaishuai/deepDolphin") },
                )
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (refreshing) D4LiveDot(Palette.Accent, size = 6.dp) else D4LiveDot(if (status != null) Palette.Green else Palette.Amber, size = 7.dp)
            Spacer(Modifier.width(Space.xs))
            Text(L10n.t("cmp.d4.status.connected"), style = Type.micro, color = Palette.TextSecondary)
            Spacer(Modifier.width(Space.md))
            D4ToolButton(FluentIcon.Settings, onClick = { onOpenPrefs(PrefsTab.AGENT) }, description = L10n.t("cmp.d4.prefs.title"))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
    }
}

@Composable
private fun TopMenu(label: String, content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(Radius.control))
                .background(if (open || hovered) Palette.CardHover else Color.Transparent)
                .hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null) { open = true }
                .padding(horizontal = Space.sm, vertical = Space.xs),
        ) {
            Text(label, style = Type.body, color = Palette.TextPrimary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Palette.Popover) {
            content { open = false }
        }
    }
}

// ══════════════════ 侧栏 ══════════════════

@Composable
private fun DesktopSidebar(
    model: AppModel,
    projects: List<Project>,
    section: DeskSection,
    selectedRepo: String?,
    graphOpen: Boolean,
    search: String,
    onSearch: (String) -> Unit,
    onOverview: () -> Unit,
    onMilestones: () -> Unit,
    onRepo: (String) -> Unit,
    width: Dp = DesktopDims.SidebarWide.dp,
    compact: Boolean = false,
) {
    val refreshing by model.refreshing.collectAsState()
    val busy by model.busyAction.collectAsState()
    val pendingPermission by AcpPermissionCenter.pending.collectAsState()
    val lastRefreshed by model.lastRefreshed.collectAsState()
    val milestones by model.milestones.collectAsState()
    val shown = remember(projects, search) { filterRepos(projects, search) }
    val needsCount = remember(projects) { needsAttentionProjects(projects).size }
    val openMs = milestones?.milestones.orEmpty().count { milestoneOpen(it) }
    Column(
        Modifier.width(width).fillMaxHeight().background(Palette.Sidebar)
            .padding(horizontal = if (compact) Space.sm else Space.md, vertical = Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        // 品牌
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(Radius.card)).background(Palette.Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Sparkle, size = 20.dp, tint = Palette.AccentText) }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text("Canopy", style = Type.title)
                Text(L10n.t("cmp.d4.sidebar.subtitle"), style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ThemeAccentBar()
        Spacer(Modifier.height(Space.xs))
        // 搜索
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(FluentIcon.Search, size = 16.dp, tint = Palette.TextSecondary)
            Spacer(Modifier.width(Space.xs))
            D4TextField(
                value = search,
                onValueChange = onSearch,
                modifier = Modifier.weight(1f).focusRequester(SidebarSearchFocus.requester),
                placeholder = L10n.t("cmp.d4.search"),
            )
            if (!compact && search.isBlank()) {
                Spacer(Modifier.width(Space.xs))
                Text("Ctrl+F", style = Type.micro, color = Palette.TextTertiary)
            }
        }
        Spacer(Modifier.height(Space.xs))
        // 工作台导航
        SideNavItem(L10n.t("cmp.d4.nav.overview"), FluentIcon.Home, selected = section == DeskSection.OVERVIEW && !graphOpen, badge = needsCount.takeIf { it > 0 }?.toString(), onClick = onOverview)
        SideNavItem(L10n.t("nav.milestones"), FluentIcon.Target, selected = section == DeskSection.MILESTONES && !graphOpen, badge = openMs.takeIf { it > 0 }?.toString(), onClick = onMilestones)
        Spacer(Modifier.height(Space.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("cmp.d4.repos.count", shown.count { it.isReadable }, shown.size), style = Type.label, color = Palette.TextTertiary, modifier = Modifier.weight(1f))
            if (search.isNotBlank()) {
                Text("${shown.size}/${projects.size}", style = Type.micro, color = Palette.TextTertiary)
            }
        }
        // 仓库列表（虚拟化；失败项目保留并带原因）
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (projects.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.overview.empty"))
            } else if (shown.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.searchEmpty") + " · $search")
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    items(shown, key = { it.name.ifBlank { it.path } }) { p ->
                        RepoRow(
                            project = p,
                            selected = section == DeskSection.CANVAS && selectedRepo == p.name && !graphOpen,
                            onClick = { onRepo(p.name) },
                            onDelete = { model.askRemoveProjectConfirm(p.name) },
                        )
                    }
                }
            }
        }
        // 底部状态条（设计稿：空闲/动作中 + 等待权限数 + 时钟）：不是静态「引擎在线」常量。
        Spacer(Modifier.height(Space.xs))
        Row(
            Modifier.fillMaxWidth().background(Palette.Inlay, RoundedCornerShape(Radius.control)).padding(horizontal = Space.sm, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val working = refreshing || busy
            D4LiveDot(if (working) Palette.Accent else Palette.Green, size = 7.dp, active = working)
            Spacer(Modifier.width(Space.xs))
            Column(Modifier.weight(1f)) {
                val waiting = pendingPermission?.let { " · " + L10n.t("cmp.d4.status.waitingPermission", 1) } ?: ""
                Text(
                    (if (working) L10n.t("cmp.d4.status.working") else L10n.t("cmp.d4.status.idle")) + waiting,
                    style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(lastRefreshed?.let { "${it.hour.toString().padStart(2, '0')}:${it.minute.toString().padStart(2, '0')}" } ?: "—", style = Type.micro, color = Palette.TextTertiary)
            }
            D4ToolButton(FluentIcon.ArrowSync, onClick = { model.refreshAll() }, enabled = !refreshing, description = L10n.t("toolbar.refresh"))
        }
    }
}

private fun milestoneOpen(m: Milestone): Boolean = m.status == "open"

@Composable
private fun SideNavItem(
    label: String,
    icon: FluentIcon,
    selected: Boolean,
    badge: String?,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Radius.control)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    selected -> Palette.Accent.copy(alpha = 0.16f)
                    hovered -> Palette.CardHover
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.sm, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Box(Modifier.width(3.dp).height(16.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Accent))
            Spacer(Modifier.width(Space.sm))
        }
        IconBox(icon, size = 18.dp, tint = if (selected) Palette.AccentText else Palette.TextSecondary)
        Spacer(Modifier.width(Space.sm))
        Text(
            label,
            style = Type.body.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) Palette.TextPrimary else Palette.TextSecondary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (badge != null) {
            D4Tag(badge, Palette.Accent)
        }
    }
}

@Composable
private fun RepoMoreButton(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.size(32.dp)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (hovered) Palette.CardHover else Color.Transparent)
            .semantics { contentDescription = L10n.t("cmp.repo.actions") }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(3) { Box(Modifier.size(3.dp).clip(RoundedCornerShape(999.dp)).background(Palette.TextSecondary)) }
        }
    }
}

@Composable
internal fun RepoRow(project: Project, selected: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember(project.name) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ContextMenuArea(items = { listOf(ContextMenuItem(L10n.t("cmp.repo.remove") + "…") { onDelete() }) }, enabled = true) {
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.control))
                    .background(
                        when {
                            selected -> Palette.Accent.copy(alpha = 0.14f)
                            hovered -> Palette.CardHover
                            else -> Color.Transparent
                        },
                    )
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                    .padding(horizontal = Space.sm, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected) {
                    Box(Modifier.width(3.dp).height(28.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Accent))
                    Spacer(Modifier.width(Space.sm))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBox(
                            if (project.isReadable) FluentIcon.Folder else FluentIcon.Warning,
                            size = 16.dp,
                            tint = if (project.isReadable) Palette.TextSecondary else Palette.RedText,
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            project.name.ifBlank { project.path },
                            style = Type.label.copy(fontWeight = FontWeight.SemiBold),
                            color = if (project.isReadable) Palette.TextPrimary else Palette.RedText,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        if (!project.isReadable) "读不出来：${project.error ?: "?"}"
                        else listOfNotNull(
                            project.currentBranch?.takeIf { it.isNotBlank() },
                            project.userDirtyCount?.takeIf { it > 0 }?.let { "$it 处改动" },
                            project.lastCommitAgo?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ").ifBlank { project.headline ?: "—" },
                        style = Type.micro, color = if (!project.isReadable) Palette.RedText else Palette.TextTertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                val liveness = canopy.ui.livenessOf(project)
                val dot = when (liveness) {
                    canopy.ui.Liveness.NEEDS_ACTION -> Palette.Amber
                    canopy.ui.Liveness.RECENT -> Palette.Green
                    canopy.ui.Liveness.UNREADABLE -> Palette.Red
                    else -> Palette.TextTertiary
                }
                Box(Modifier.size(7.dp).clip(RoundedCornerShape(999.dp)).background(dot))
                Spacer(Modifier.width(Space.xs))
                RepoMoreButton(onClick = { menuOpen = true })
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = Palette.Popover,
            ) {
                DropdownMenuItem(
                    text = { Text(L10n.t("cmp.repo.remove"), style = Type.body) },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    },
                )
            }
        }
    }
}

// ══════════════════ 综合预览 ══════════════════

@Composable
private fun OverviewPage(
    model: AppModel,
    status: StatusEnvelope?,
    statusState: LoadState,
    projects: List<Project>,
    onOpenRepo: (String) -> Unit,
    onOpenMilestones: () -> Unit,
) {
    val dash by model.dashboard.collectAsState()
    val milestones by model.milestones.collectAsState()
    val aiEntries by model.aiOperations.entries.collectAsState()
    val refreshing by model.refreshing.collectAsState()
    var span by remember { mutableStateOf(DashSpan.ALL) }
    val kpis = remember(dash, projects, L10n.language) { dash?.let { dashKpis(it, projects) }.orEmpty() }
    val visible = remember(projects, span) { activeWithin(projects, span) }
    val needs = remember(projects) { needsAttentionProjects(projects) }
    val threads = remember(aiEntries) { recentThreads(aiEntries, 4) }
    val upcoming = remember(milestones) { upcomingMilestones(milestones?.milestones.orEmpty(), 3) }
    val languages = remember(dash) { sortedLanguages(dash?.languages.orEmpty()).take(5) }
    val mix = remember(projects, span) { commitMixWithin(projects, span, 5) }
    val shown = projects // 预览卡展示全部在册仓库（虚拟化行，不截断；失败项目保留）
    val summary = kpis.takeIf { it.isNotEmpty() }?.let { dashSummaryLine(it) } ?: L10n.t("cmp.d4.overview.sub")

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < DesktopDims.OverviewCompactBelow.dp
        val repoRows = remember(shown, compact) { shown.chunked(if (compact) 1 else 2) }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(L10n.t("cmp.d4.nav.overview"), style = Type.title)
                            Spacer(Modifier.height(Space.xs))
                            Text(summary, style = Type.label, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(Space.sm))
                    // 设计稿：时间窗分段 / 重新索引 / 项目群说明 / 添加扫描在页头右侧（窄窗保持一行可容纳）。
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Spacer(Modifier.weight(1f))
                        DashSpan.entries.forEach { s ->
                            D4MiniButton(
                                s.label,
                                { span = s },
                                container = if (s == span) Palette.Accent else Palette.Inlay,
                                onContainer = if (s == span) Palette.OnAccent else Palette.TextSecondary,
                            )
                        }
                        Spacer(Modifier.width(Space.xs))
                        D4MiniButton(
                            L10n.t("cmp.d4.reindex"),
                            { model.refreshAll() },
                            enabled = !refreshing,
                            icon = FluentIcon.ArrowSync,
                        )
                        D4MiniButton(
                            L10n.t("brief.button"),
                            { model.openAgent(briefTask(null), L10n.t("brief.button")) },
                            icon = FluentIcon.Sparkle,
                        )
                        D4PrimaryButton(L10n.t("cmp.d4.addScan"), { model.openScanSheet(false) }, icon = FluentIcon.Scan)
                    }
                }
            }
            item(key = "kpis") {
                when {
                    statusState is LoadState.Failed -> D4EmptyNote("综合预览读不出来：${statusState.reason}")
                    kpis.isEmpty() -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        repeat(4) { Box(Modifier.weight(1f).height(136.dp).clip(RoundedCornerShape(Radius.card)).background(Palette.Card)) }
                    }
                    compact -> Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                        kpis.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                                pair.forEach { kpi -> KpiCard(kpi, Modifier.weight(1f)) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        kpis.forEach { kpi ->
                            KpiCard(kpi, Modifier.weight(1f))
                        }
                    }
                }
            }
            if (projects.isEmpty() && status != null) {
                item(key = "empty") {
                    D4Card(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBox(FluentIcon.FolderAdd, size = 24.dp, tint = Palette.AccentText)
                            Spacer(Modifier.width(Space.md))
                            Column(Modifier.weight(1f)) {
                                Text(L10n.t("cmp.dash.heroEmpty"), style = Type.section)
                                Spacer(Modifier.height(Space.xs))
                                Text(L10n.t("cmp.dash.heroEmptyBody"), style = Type.label, color = Palette.TextSecondary)
                            }
                            D4PrimaryButton(L10n.t("cmp.d4.addScan"), { model.openScanSheet(false) }, icon = FluentIcon.Scan)
                        }
                    }
                }
            }
            if (projects.isNotEmpty()) {
                item(key = "main-panels") {
                    if (compact) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                            OverviewLeftPanels(model, span, visible, languages, mix, onOpenRepo)
                            OverviewRightPanels(model, needs, threads, upcoming, onOpenRepo, onOpenMilestones)
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                            OverviewLeftPanels(model, span, visible, languages, mix, onOpenRepo, Modifier.weight(1.15f))
                            OverviewRightPanels(model, needs, threads, upcoming, onOpenRepo, onOpenMilestones, Modifier.weight(0.95f))
                        }
                    }
                }
                item(key = "repo-header") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(L10n.t("cmp.d4.preview.repos"), style = Type.title)
                            Text(
                                L10n.t("cmp.d4.repos.count", shown.count { it.isReadable }, shown.size),
                                style = Type.label, color = Palette.TextSecondary,
                            )
                        }
                    }
                }
                items(repoRows, key = { row -> row.joinToString("|") { it.name.ifBlank { it.path } } }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        row.forEach { p ->
                            RepoPreviewCard(p, Modifier.weight(1f), onClick = { onOpenRepo(p.name) })
                        }
                        if (!compact && row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewLeftPanels(
    model: AppModel,
    span: DashSpan,
    visible: List<Project>,
    languages: List<canopy.engine.LangCount>,
    mix: List<canopy.engine.CommitTypeCount>,
    onOpenRepo: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.md)) {
        D4Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.d4.preview.active"), style = Type.section, modifier = Modifier.weight(1f))
                Text("${span.label} · ${visible.size}", style = Type.micro, color = Palette.TextTertiary)
            }
            Spacer(Modifier.height(Space.sm))
            if (visible.isEmpty()) {
                D4EmptyNote("这个时间窗内没有活跃项目")
            } else {
                visible.take(4).forEach { p ->
                    ActiveRow(p, onClick = { onOpenRepo(p.name) })
                }
                if (visible.size > 4) {
                    Text("另有 ${visible.size - 4} 个项目 · 共 ${visible.size} 个", style = Type.micro, color = Palette.TextTertiary)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            D4Card(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.preview.languages"), style = Type.section)
                Spacer(Modifier.height(Space.sm))
                if (languages.isEmpty()) D4EmptyNote("引擎未披露语言分布")
                else {
                    SegmentBar(languages.map { it.count }, languages.indices.map { Composition12[it % Composition12.size] })
                    Spacer(Modifier.height(Space.sm))
                    languages.take(4).forEachIndexed { i, l ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Space.xs)) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(999.dp)).background(Composition12[i % Composition12.size]))
                            Spacer(Modifier.width(Space.sm))
                            Text(l.language, style = Type.label, color = Palette.TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${l.count}", style = Type.micro, color = Palette.TextSecondary)
                        }
                    }
                }
            }
            D4Card(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.preview.commits"), style = Type.section)
                Spacer(Modifier.height(Space.sm))
                if (mix.isEmpty()) D4EmptyNote("引擎未披露提交构成")
                else {
                    SegmentBar(mix.map { it.count }, mix.indices.map { Composition12[it % Composition12.size] })
                    Spacer(Modifier.height(Space.sm))
                    mix.forEachIndexed { i, c ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Space.xs)) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(999.dp)).background(Composition12[i % Composition12.size]))
                            Spacer(Modifier.width(Space.sm))
                            Text(c.kind, style = Type.label, color = Palette.TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.count}", style = Type.micro, color = Palette.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewRightPanels(
    model: AppModel,
    needs: List<Project>,
    threads: List<ThreadSummary>,
    upcoming: List<canopy.engine.Milestone>,
    onOpenRepo: (String) -> Unit,
    onOpenMilestones: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.md)) {
        D4Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.d4.preview.needs"), style = Type.section, modifier = Modifier.weight(1f))
                if (needs.isNotEmpty()) D4Tag("${needs.size}", Palette.Amber)
            }
            Spacer(Modifier.height(Space.sm))
            if (needs.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.overview.needsNone"))
            } else {
                needs.take(4).forEach { p ->
                    ActiveRow(p, onClick = { onOpenRepo(p.name) }, showReason = true)
                }
                if (needs.size > 4) Text("另有 ${needs.size - 4} 个待处理项目", style = Type.micro, color = Palette.TextTertiary)
            }
        }
        D4Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("cmp.d4.preview.threads"), style = Type.section, modifier = Modifier.weight(1f))
                D4ToolButton(FluentIcon.History, onClick = { model.openAiLog() }, description = L10n.t("cmp.ai.logTitle"))
            }
            Spacer(Modifier.height(Space.sm))
            if (threads.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.overview.threadsNone"))
            } else {
                threads.forEach { t ->
                    Row(Modifier.fillMaxWidth().padding(vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                        D4LiveDot(
                            when (t.status) {
                                canopy.ai.AiOperationStatus.RUNNING -> Palette.Accent
                                canopy.ai.AiOperationStatus.SUCCEEDED -> Palette.Green
                                canopy.ai.AiOperationStatus.FAILED -> Palette.Red
                                else -> Palette.TextTertiary
                            },
                            size = 7.dp,
                            active = t.running,
                        )
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.latestMessage, style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        D4Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L10n.t("ms.page.title"), style = Type.section, modifier = Modifier.weight(1f))
                D4MiniButton(L10n.t("nav.milestones"), { onOpenMilestones() }, icon = FluentIcon.Target)
            }
            Spacer(Modifier.height(Space.sm))
            if (upcoming.isEmpty()) {
                D4EmptyNote("没有进行中的里程碑")
            } else {
                upcoming.forEach { m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(999.dp)).background(if (m.overdue) Palette.Amber else Palette.Accent))
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(m.name, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.projectName.ifBlank { m.projectId }, style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            when {
                                m.overdue -> L10n.t("ms.overdue")
                                m.daysToTarget >= 0 -> L10n.t("cmp.ms.daysLeft", m.daysToTarget)
                                else -> "日期 ?"
                            },
                            style = Type.micro,
                            color = if (m.overdue) Palette.AmberText else Palette.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(kpi: DashKpi, modifier: Modifier = Modifier) {
    D4Card(modifier.height(136.dp), padding = PaddingValues(Space.md)) {
        if (kpi.kind == DashKpiKind.MILESTONES) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                D4ProgressRing(
                    progress = if (kpi.progress == null) null else kpi.value / 100f,
                    size = 64.dp,
                    stroke = 6.dp,
                )
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(kpi.title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Space.xs))
                    Text(kpi.caption, style = Type.micro, color = Palette.TextTertiary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Text(kpi.title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.xs))
            val shown = rememberCountUp(kpi.value)
            Text(
                "$shown",
                style = Type.display,
                color = if (kpi.needsAttention) Palette.AmberText else Palette.TextPrimary,
            )
            Spacer(Modifier.weight(1f))
            Text(kpi.caption, style = Type.micro, color = Palette.TextTertiary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ActiveRow(project: Project, onClick: () -> Unit, showReason: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(Radius.control))
            .background(if (hovered) Palette.CardHover else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.xs, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(if (project.isReadable) FluentIcon.Folder else FluentIcon.Warning, size = 16.dp, tint = if (project.isReadable) Palette.TextSecondary else Palette.RedText)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(project.name, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (showReason) {
                    if (!project.isReadable) project.error ?: "读不出来"
                    else listOfNotNull(
                        project.userDirtyCount?.takeIf { it > 0 }?.let { "$it 处改动" },
                        project.stashCount?.takeIf { it > 0 }?.let { "stash $it" },
                        project.primaryBranch?.pendingCommits?.takeIf { it > 0 }?.let { "待记录 $it" },
                    ).joinToString(" · ").ifBlank { repoCardSummary(project) }
                } else {
                    project.lastCommitAgo?.takeIf { it.isNotBlank() } ?: project.headline ?: "最近提交 ?"
                },
                style = Type.micro, color = if (!project.isReadable) Palette.RedText else Palette.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconBox(FluentIcon.ChevronRight, size = 14.dp, tint = Palette.TextTertiary)
    }
}

@Composable
private fun SegmentBar(counts: List<Long>, colors: List<Color>) {
    val total = counts.sum().coerceAtLeast(1L)
    Row(
        Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(999.dp)).background(Palette.BarTrack),
    ) {
        counts.forEachIndexed { i, c ->
            if (c > 0) {
                Box(
                    Modifier.weight(c.toFloat() / total.toFloat()).fillMaxHeight().background(colors.getOrElse(i) { Palette.Accent }),
                )
            }
        }
    }
}

@Composable
private fun RepoPreviewCard(project: Project, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val live = canopy.ui.livenessOf(project)
    val tagColor = when {
        !project.isReadable -> Palette.Red
        live == canopy.ui.Liveness.NEEDS_ACTION -> Palette.Amber
        live == canopy.ui.Liveness.RECENT -> Palette.Green
        else -> Palette.Inlay
    }
    D4Card(
        modifier.height(156.dp),
        onClick = onClick,
        padding = PaddingValues(Space.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(Radius.control))
                    .background(if (project.isReadable) Palette.Accent.copy(alpha = 0.14f) else Palette.Red.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                IconBox(if (project.isReadable) FluentIcon.Folder else FluentIcon.Warning, size = 18.dp, tint = if (project.isReadable) Palette.AccentText else Palette.RedText)
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(project.name, style = Type.card.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    project.currentBranch?.let { "分支 $it" } ?: project.path,
                    style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            D4Tag(repoStatusLabel(project), tagColor, dot = live == canopy.ui.Liveness.RECENT)
        }
        Spacer(Modifier.height(Space.sm))
        Text(
            repoCardSummary(project),
            style = Type.label, color = if (project.isReadable) Palette.TextSecondary else Palette.RedText,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        // 设计稿的迷你任务条：四类运行时里可做的事以语义色块提示（不伪造状态/进度）。
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
            TaskChip(FluentIcon.ArrowSync, L10n.t("update.shallowWord"), Palette.Shallow)
            TaskChip(FluentIcon.Sparkle, L10n.t("update.deepWord"), Palette.Deep)
            TaskChip(FluentIcon.Bot, "Agent", Palette.Ai)
            TaskChip(FluentIcon.Flowchart, L10n.t("nav.graph"), Palette.Accent)
            Spacer(Modifier.weight(1f))
            Text(
                project.lastCommitAgo?.takeIf { it.isNotBlank() }?.let { "最近 $it" } ?: project.headline.orEmpty(),
                style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(Space.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(L10n.t("cmp.d4.card.open"), style = Type.micro.copy(fontWeight = FontWeight.SemiBold), color = Palette.AccentText)
            Spacer(Modifier.width(Space.xs))
            IconBox(FluentIcon.ArrowRight, size = 13.dp, tint = Palette.AccentText)
        }
    }
}

@Composable
private fun TaskChip(icon: FluentIcon, label: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(Radius.chip)).background(Palette.Inlay)
            .padding(horizontal = Space.xs, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(color))
        Spacer(Modifier.width(Space.xs))
        Text(label, style = Type.micro, color = Palette.TextSecondary, maxLines = 1)
    }
}

// ══════════════════ 里程碑页 ══════════════════

@Composable
private fun DesktopMilestonesPage(model: AppModel, projects: List<Project>, onOpenRepo: (String) -> Unit) {
    val ms by model.milestones.collectAsState()
    val msState by model.msState.collectAsState()
    val busyAction by model.busyAction.collectAsState()
    val readable = remember(projects) { projects.filter { it.isReadable } }
    var projectFilter by remember { mutableStateOf<String?>(null) }
    var bucket by remember { mutableStateOf(MsBucket.ALL) }
    var query by remember { mutableStateOf("") }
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
    val scoped = remember(all, projectFilter, query) { filterMilestones(all, projectFilter, MsBucket.ALL, query) }
    val bucketCounts = remember(scoped) {
        MsBucket.entries.associateWith { b -> if (b == MsBucket.ALL) scoped.size else scoped.count { milestoneBucket(it) == b } }
    }
    val filtered = remember(scoped, bucket) {
        if (bucket == MsBucket.ALL) scoped else scoped.filter { milestoneBucket(it) == bucket }
    }
    val selected = filtered.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull()
    val tally = remember(filtered) { DashMilestoneScope.tally(filtered) }
    val knownProjectNames = remember(projects) { projects.map { it.name }.toSet() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = Space.xl, vertical = Space.lg)) {
            // 页头
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("ms.page.title"), style = Type.title)
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        ms?.let { L10n.t("cmp.ms.healthLine", it.readCount, it.storeHealth.ifBlank { "?" }) } ?: L10n.t("ms.page.loading"),
                        style = Type.label, color = Palette.TextSecondary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text("进行中 ${tally.open}", style = Type.label, color = Palette.AccentText)
                    Text("· 已达成 ${tally.done}", style = Type.label, color = Palette.GreenText)
                    if (tally.unknown > 0) Text("· 无法核验 ${tally.unknown}", style = Type.label, color = Palette.AmberText)
                }
                Spacer(Modifier.width(Space.md))
                D4PrimaryButton(L10n.t("ms.new"), { showForm = true }, icon = FluentIcon.Add)
            }
            Spacer(Modifier.height(Space.md))
            // 筛选条
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                D4TextField(query, { query = it }, Modifier.weight(1f), placeholder = L10n.t("ms.search.placeholder"))
                MsBucket.entries.forEach { b ->
                    val base = when (b) {
                        MsBucket.ALL -> L10n.t("cmp.ms.allShort")
                        MsBucket.OPEN -> L10n.t("ms.filter.open")
                        MsBucket.DONE -> L10n.t("ms.filter.done")
                        MsBucket.OTHER -> L10n.t("cmp.d4.ms.other")
                    }
                    D4MiniButton(
                        L10n.t("ms.group.count", base, bucketCounts.getValue(b)),
                        { bucket = b },
                        container = if (bucket == b) Palette.Accent else Palette.Inlay,
                        onContainer = if (bucket == b) Palette.OnAccent else Palette.TextSecondary,
                    )
                }
                FluentDropdown(
                    options = listOf("" to L10n.t("ms.scope.all")) + knownGroups.map { it.projectId to it.projectName },
                    selectedKey = projectFilter ?: "",
                    placeholder = L10n.t("ms.scope.all"),
                    onSelect = { key -> projectFilter = key.takeIf { it.isNotBlank() } },
                    modifier = Modifier.width(156.dp),
                )
            }
            if (!DashMilestoneScope.isComplete(all, ms?.readCount) && all.isNotEmpty()) {
                Spacer(Modifier.height(Space.sm))
                D4Inset(Modifier.fillMaxWidth()) {
                    IconBox(FluentIcon.Info, size = 16.dp, tint = Palette.AmberText)
                    Spacer(Modifier.width(Space.sm))
                    Text(L10n.t("cmp.ms.detailPartial", all.size, ms?.readCount ?: "?"), style = Type.micro, color = Palette.AmberText)
                }
            }
            Spacer(Modifier.height(Space.md))
            when (val st = msState) {
                is LoadState.Failed -> D4Card(Modifier.fillMaxWidth()) {
                    Text(L10n.t("ms.page.unreadable"), style = Type.section.copy(color = Palette.AmberText))
                    Spacer(Modifier.height(Space.xs))
                    Text(st.reason, style = Type.body, color = Palette.TextSecondary)
                    Text(L10n.t("cmp.ms.loadFailed"), style = Type.micro)
                }
                LoadState.Loading -> if (all.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        repeat(3) {
                            Box(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(Radius.card)).background(Palette.Card))
                        }
                    }
                } else {
                    MilestonePanes(
                        Modifier.weight(1f),
                        filtered = filtered,
                        selected = selected,
                        projectFilter = projectFilter,
                        knownProjects = knownProjectNames,
                        busy = busyAction,
                        onSelect = { selectedId = it.id },
                        onOpenRepo = onOpenRepo,
                        onDone = { m ->
                            model.milestoneAction(m.projectId, m.name, "done")
                            celebrateTick++
                        },
                        onReopen = { m -> model.milestoneAction(m.projectId, m.name, "reopen") },
                        onDrop = { m -> model.askMilestoneConfirm(drop = true, project = m.projectId, name = m.name) },
                        onRemove = { m -> model.askMilestoneConfirm(drop = false, project = m.projectId, name = m.name) },
                        onClearFilter = { query = ""; projectFilter = null; bucket = MsBucket.ALL },
                    )
                }
                else -> {
                    if (filtered.isEmpty()) {
                        D4Card(Modifier.fillMaxWidth()) {
                            Text(
                                if (all.isEmpty()) L10n.t("ms.empty") else L10n.t("ms.empty.search"),
                                style = Type.section,
                            )
                            Spacer(Modifier.height(Space.xs))
                            Text(
                                if (all.isEmpty()) L10n.t("ms.empty.hint") else L10n.t("ms.empty.search"),
                                style = Type.body, color = Palette.TextSecondary,
                            )
                            Spacer(Modifier.height(Space.sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                D4MiniButton(L10n.t("cmp.ms.allShort"), { query = ""; projectFilter = null; bucket = MsBucket.ALL })
                                D4PrimaryButton(L10n.t("ms.new"), { showForm = true }, icon = FluentIcon.Add)
                            }
                        }
                    } else {
                        MilestonePanes(
                            Modifier.weight(1f),
                            filtered = filtered,
                            selected = selected,
                            projectFilter = projectFilter,
                            knownProjects = knownProjectNames,
                            busy = busyAction,
                            onSelect = { selectedId = it.id },
                            onOpenRepo = onOpenRepo,
                            onDone = { m ->
                                model.milestoneAction(m.projectId, m.name, "done")
                                celebrateTick++
                            },
                            onReopen = { m -> model.milestoneAction(m.projectId, m.name, "reopen") },
                            onDrop = { m -> model.askMilestoneConfirm(drop = true, project = m.projectId, name = m.name) },
                            onRemove = { m -> model.askMilestoneConfirm(drop = false, project = m.projectId, name = m.name) },
                            onClearFilter = { query = ""; projectFilter = null; bucket = MsBucket.ALL },
                        )
                    }
                }
            }
        }
        MilestoneConfetti(celebrateTick, Modifier.fillMaxSize())
    }

    // 新建里程碑 sheet（复用既有表单内容：校验 / 字段口径与旧页一致）。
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
private fun MilestonePanes(
    modifier: Modifier,
    filtered: List<Milestone>,
    selected: Milestone?,
    projectFilter: String?,
    knownProjects: Set<String>,
    busy: Boolean,
    onSelect: (Milestone) -> Unit,
    onOpenRepo: (String) -> Unit,
    onDone: (Milestone) -> Unit,
    onReopen: (Milestone) -> Unit,
    onDrop: (Milestone) -> Unit,
    onRemove: (Milestone) -> Unit,
    onClearFilter: () -> Unit,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        // 左侧列表（虚拟化）
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            items(filtered, key = { it.id }) { m ->
                val isSelected = selected?.id == m.id
                D4Card(
                    Modifier.fillMaxWidth().then(
                        if (isSelected) Modifier.border(Material.borderWidth.coerceAtLeast(2.dp), Palette.Accent.copy(alpha = 0.8f), RoundedCornerShape(Radius.card)) else Modifier
                    ),
                    onClick = { onSelect(m) },
                    padding = PaddingValues(Space.md),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBox(FluentIcon.Folder, size = 14.dp, tint = if (m.projectName in knownProjects) Palette.TextSecondary else Palette.RedText)
                        Spacer(Modifier.width(Space.xs))
                        Text(m.name, style = Type.card.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        D4Tag(
                            when (m.status) {
                                "done" -> L10n.t("ms.filter.done")
                                "open" -> L10n.t("ms.filter.open")
                                "dropped" -> L10n.t("ms.filter.dropped")
                                else -> L10n.t("cmp.ms.unverifiable")
                            },
                            when (m.status) {
                                "done" -> Palette.Green
                                "open" -> Palette.Accent
                                "dropped" -> Palette.Inlay
                                else -> Palette.Amber
                            },
                        )
                    }
                    Spacer(Modifier.height(Space.xs))
                    Text(m.projectName.ifBlank { m.projectId }, style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Space.xs))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        if (m.tag.isNotBlank()) Text("#${m.tag}", style = Type.micro, color = Palette.DeepText)
                        if (m.targetDate.isNotBlank()) Text("目标 ${m.targetDate}", style = Type.micro, color = Palette.TextTertiary)
                        if (m.overdue) Text(L10n.t("ms.overdue"), style = Type.micro, color = Palette.AmberText)
                        else if (m.status == "open" && m.daysToTarget >= 0) Text(L10n.t("cmp.ms.daysLeft", m.daysToTarget), style = Type.micro, color = Palette.TextTertiary)
                    }
                    Spacer(Modifier.height(Space.xs))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (m.commitsSinceReadable && m.commitsSince >= 0) L10n.t("ms.row.since", m.commitsSince.toString()) else L10n.t("cmp.ms.commitsUnreadable"),
                            style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        D4MiniButton(
                            "${L10n.t("cmp.d4.card.open")} →",
                            { onOpenRepo(m.projectName) },
                            enabled = m.projectName in knownProjects,
                        )
                    }
                }
            }
        }
        // 右侧详情
        D4Card(Modifier.weight(1.15f).fillMaxHeight(), padding = PaddingValues(Space.lg)) {
            val m = selected
            if (m == null) {
                D4EmptyNote("选一条里程碑查看详情")
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${m.projectName.ifBlank { m.projectId }} · ${m.status ?: "?"}", style = Type.label, color = Palette.TextSecondary)
                        }
                        D4Tag(
                            when (m.status) {
                                "done" -> L10n.t("ms.filter.done")
                                "open" -> L10n.t("ms.filter.open")
                                "dropped" -> L10n.t("ms.filter.dropped")
                                else -> L10n.t("cmp.ms.unverifiable")
                            },
                            when (m.status) {
                                "done" -> Palette.Green
                                "open" -> Palette.Accent
                                "dropped" -> Palette.Inlay
                                else -> Palette.Amber
                            },
                        )
                    }
                    Text(
                        m.description?.takeIf { it.isNotBlank() } ?: "（无描述）",
                        style = Type.body, color = if (m.description.isNullOrBlank()) Palette.TextTertiary else Palette.TextSecondary,
                    )
                    D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.sm)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                            DetailLine("目标日期", m.targetDate.ifBlank { "未设定" })
                            DetailLine("绑定 tag", m.tag.ifBlank { m.tagName.ifBlank { "未绑定" } })
                            DetailLine("创建以来提交", if (m.commitsSinceReadable && m.commitsSince >= 0) "${m.commitsSince}" else "读不出来")
                            DetailLine("达成时间", m.completedAt.ifBlank { "未达成" })
                        }
                    }
                    if (m.isUnknown || m.unverifiedReason.isNotBlank()) {
                        D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.sm)) {
                            IconBox(FluentIcon.Warning, size = 16.dp, tint = Palette.AmberText)
                            Spacer(Modifier.width(Space.sm))
                            Text(m.unverifiedReason.ifBlank { L10n.t("cmp.ms.unverifiable") }, style = Type.label, color = Palette.AmberText)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                        when (m.status) {
                            "done" -> D4PrimaryButton(L10n.t("ms.action.reopen"), { onReopen(m) }, enabled = !busy, icon = FluentIcon.ArrowSync)
                            "open" -> D4PrimaryButton(L10n.t("ms.action.done"), { onDone(m) }, enabled = !busy, icon = FluentIcon.Checkmark)
                            else -> D4PrimaryButton(L10n.t("ms.action.reopen"), { onReopen(m) }, enabled = !busy, icon = FluentIcon.ArrowSync)
                        }
                        if (m.status == "open" || m.status == "done") {
                            D4MiniButton(L10n.t("ms.action.drop"), { onDrop(m) }, enabled = !busy, icon = FluentIcon.FlagOff)
                        }
                        Spacer(Modifier.weight(1f))
                        D4MiniButton(L10n.t("ms.action.openProject"), { onOpenRepo(m.projectName) }, enabled = m.projectName in knownProjects, icon = FluentIcon.Open)
                        D4MiniButton(L10n.t("ms.row.delete"), { onRemove(m) }, enabled = !busy, icon = FluentIcon.Delete, container = Palette.Red.copy(alpha = 0.16f), onContainer = Palette.RedText)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.micro, color = Palette.TextTertiary, modifier = Modifier.width(96.dp))
        Text(value, style = Type.label, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MilestoneConfetti(tick: Int, modifier: Modifier = Modifier) {
    // 动画进度只在 Canvas 绘制期读取；playing 切换由协程驱动，逐帧不重组里程碑页。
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
            val colors = Composition12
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
