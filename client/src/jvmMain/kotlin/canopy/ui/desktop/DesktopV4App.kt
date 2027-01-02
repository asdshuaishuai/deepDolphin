// DesktopV4App.kt —— v0.4 桌面客户端根：38dp 顶栏 + 232dp 工作台侧栏 + 48dp 内容条 + 三视图（综合预览 / 里程碑 / 任务画布）。
//
// 【信息架构】侧栏只有工作台：品牌、搜索、综合预览、里程碑、仓库列表与状态条；「添加 / 扫描仓库」在综合预览页头；
// 偏好设置是窗口内模态（顶栏齿轮 / 菜单 / 内容条 Agent 胶囊进入），不占主导航。
// 【数据纪律】所有 KPI / 语言 / 待办 / 线程 / 里程碑全部来自 AppModel 的引擎事实与 DesktopLogic 纯函数；
// 空态 / 失败 / 未披露分开呈现，失败项目保留在侧栏与预览卡上。
// 【模态宿主】ConfirmHost 与 SheetScrim 由 App 根托管；本根托管 ScanSheet / AgentSheet / AiActivitySheet /
// CommitSheet / 批量确认与结果面板 / 偏好窗口 / ACP 权限确认。

package canopy.ui.desktop

import canopy.ui.d4Edge
import canopy.ui.D4Edge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.FluentIcon
import canopy.ui.GraphKind
import canopy.ui.GraphPage
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.LoadState
import canopy.ui.Material
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.ShortcutMap
import canopy.ui.SidebarSearchFocus
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.animateTone
import canopy.ui.quickTween
import canopy.ui.retainLast
import canopy.ui.askRemoveProjectConfirm
import canopy.ui.toneFill
import canopy.ui.toneStroke
import kotlinx.coroutines.flow.collect
import java.awt.Desktop
import java.net.URI

private fun openUrl(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}

/** 平台键帽：macOS 显示 ⌘，其它平台显示 Ctrl（设计稿以 macOS 绘制，快捷键语义一致）。 */
internal fun d4ModKey(): String = if (System.getProperty("os.name").orEmpty().lowercase().contains("mac")) "⌘" else "Ctrl+"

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
    val refreshing by model.refreshing.collectAsState()
    val milestones by model.milestones.collectAsState()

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
    LaunchedEffect(legacySelected, graphKind, projects) {
        if (graphKind != null && selectedRepo == null) {
            selectedRepo = legacySelected ?: projects.firstOrNull { it.isReadable }?.name ?: projects.firstOrNull()?.name
        }
    }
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
        section == DeskSection.OVERVIEW -> overviewSubtitle(projects, needsCount, pendingPermission != null)
        section == DeskSection.MILESTONES -> {
            val all = milestones?.milestones.orEmpty()
            L10n.t("cmp.d4.ms.crumbSub", all.count { milestoneOpen(it) }, all.count { it.status == "done" })
        }
        selectedRepo != null -> liveRepoSubtitle(projects, selectedRepo!!)
        else -> ""
    }
    val agentLabel = remember(prefsOpen, L10n.language) {
        val id = ConfStore.readKey("agent.default") ?: BUILTIN_AGENT_ID
        if (id == BUILTIN_AGENT_ID) "Canopy Agent" else AcpRegistry.load().byId(id)?.name ?: id
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize()
                .then(if (prefsOpen) Modifier.blur(8.dp) else Modifier)
                .then(if (prefsOpen) Modifier.clearAndSetSemantics { } else Modifier),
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
                        Column(Modifier.fillMaxSize()) {
                            DesktopContentBar(
                                title = currentTitle,
                                subtitle = currentSubtitle,
                                agentLabel = agentLabel,
                                refreshing = refreshing,
                                hasEngine = status != null,
                                onPalette = { paletteOpen = true },
                                onPrefs = { openPrefs(PrefsTab.AGENT) },
                                onRefresh = { model.refreshAll() },
                            )
                            if (section != DeskSection.CANVAS && graphKind == null) {
                                DesktopFeedbackStrip(model)
                            }
                            // 页面容器 = 留白纪律的外框：页面里的文字到侧栏分隔线 / 内容条分隔线 / 窗口边 ≥ 24
                            Box(Modifier.weight(1f).fillMaxWidth().d4Edge(D4Edge.FRAME)) {
                                if (graphKind == null) D4DotGrid(Modifier.matchParentSize().alpha(0.85f))
                                val pageKey = deskPageKey(section, graphKind, selectedRepo)
                                // 只给新页面做短促入场（淡入 + 方向位移）；图谱页保持瞬时（见 DesktopMotion）
                                DeskPageEnter(pageKey) {
                                    when {
                                        graphKind != null && selectedRepo != null -> GraphPage(model, graphKind!!, selectedRepo!!, initialConfidenceEvaluation = graphConfidence)
                                        section == DeskSection.OVERVIEW -> DesktopOverviewPage(
                                            model = model,
                                            status = status,
                                            statusState = statusState,
                                            projects = projects,
                                            milestones = milestones,
                                            pendingPermission = pendingPermission,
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
                                            onOpenGraph = { openGraph(it, confidence = false) },
                                            onOpenMilestones = ::openMilestones,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (pendingPermission != null && (section != DeskSection.CANVAS || graphKind != null)) {
            PermissionPromptCard(
                pending = pendingPermission!!,
                modifier = Modifier.align(Alignment.BottomEnd).padding(Space.lg),
            )
        }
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
        if (prefsOpen) {
            DesktopPrefsOverlay(
                model = model,
                onDismiss = { prefsOpen = false },
                initialTab = prefsTab,
            )
        }
    }

    val scanSingle = retainLast(scanSheet)
    DesktopScanSheet(model, initialSingle = scanSingle ?: false, present = scanSheet != null)
    AgentSheet(model, present = agentOpen)
    AiActivitySheet(model, present = aiLogOpen)
    val commitProject = retainLast(commitSheet)
    CommitSheet(model, project = commitProject ?: "", present = commitSheet != null)
    BulkUpdateConfirmDialog(model)
    AgentBulkResultSheet(model)
}

internal fun overviewSubtitle(projects: List<Project>, needsCount: Int, pendingPermission: Boolean): String {
    val base = if (needsCount > 0) {
        L10n.t("cmp.kpi.summaryAttention", projects.size, needsCount)
    } else {
        L10n.t("cmp.kpi.summary", projects.size)
    }
    return if (pendingPermission) base + L10n.t("cmp.d4.waitingSuffix", 1) else base
}

private fun liveRepoSubtitle(projects: List<Project>, repo: String): String {
    val p = projects.firstOrNull { it.name == repo } ?: return L10n.t("cmp.d4.canvas.crumbSub", repo, "?", "?", "?")
    val branch = p.currentBranch?.takeIf { it.isNotBlank() } ?: "?"
    val word = repoLivenessWord(p)
    val dirty = when {
        !p.isReadable -> "读不出来"
        p.userDirtyCount == null || p.userDirtyCount < 0 -> "未提交 ?"
        p.userDirtyCount == 0L -> L10n.t("cmp.d4.dirtyClean")
        else -> L10n.t("cmp.d4.dirtyCount", p.userDirtyCount)
    }
    return L10n.t("cmp.d4.canvas.crumbSub", branch, word, dirty)
}

@Composable
private fun DesktopContentBar(
    title: String,
    subtitle: String,
    agentLabel: String,
    refreshing: Boolean,
    hasEngine: Boolean,
    onPalette: () -> Unit,
    onPrefs: () -> Unit,
    onRefresh: () -> Unit,
) {
    val flavor = d4SkinFlavor()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(DesktopDims.ContentBar.dp).d4Edge(D4Edge.INNER)
                .background(if (flavor.isGlassy()) Color.Transparent else Palette.BgBase)
                .padding(horizontal = Space.xl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Canopy", style = Type.label, color = Palette.TextSecondary, maxLines = 1)
            // 分隔符也是会被读到的文字：neo 等浅色皮肤下 TextTertiary 在该表面贴 3.0 线，离屏像素估色后实测 2.96 冲突；升到 TextSecondary。
            Text(" / ", style = Type.label, color = Palette.TextSecondary, maxLines = 1)
            Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.width(Space.sm))
                Text(
                    subtitle, style = Type.label, color = Palette.TextTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            D4PillButton(
                L10n.t("cmp.d4.palette.open"),
                onPalette,
                icon = FluentIcon.Search,
                keycap = d4ModKey() + "K",
            )
            Spacer(Modifier.width(Space.sm))
            D4PillButton(
                agentLabel,
                onPrefs,
                icon = FluentIcon.Bot,
                iconTint = Palette.AccentText,
                iconTile = true,
                badge = L10n.t("cmp.d4.agent.defaultTag"),
                badgeColor = Palette.Accent,
                chevron = true,
            )
            Spacer(Modifier.width(Space.sm))
            D4ToolButton(
                FluentIcon.ArrowSync,
                onClick = onRefresh,
                enabled = !refreshing && hasEngine,
                description = L10n.t("toolbar.refresh"),
                bordered = true,
                size = 30.dp,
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
private fun DesktopFeedbackStrip(model: AppModel) {
    val result by model.lastResult.collectAsState()
    val error by model.lastError.collectAsState()
    if (result == null && error == null) return
    // 反馈条也是「条」：文字到条边 ≥ 12（原上下 8）
    Row(
        Modifier.fillMaxWidth().d4Edge(D4Edge.INNER).background(Palette.Panel).padding(horizontal = Space.xl, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shownResult = result
        val failed = shownResult != null && "✗" in shownResult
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
        D4ToolButton(FluentIcon.Dismiss, onClick = { model.dismissFeedback() }, description = L10n.t("common.close"))
    }
}

@Composable
private fun PermissionPromptCard(pending: canopy.agent.PendingPermission, modifier: Modifier = Modifier) {
    D4Card(modifier.width(380.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(FluentIcon.Key, size = 18.dp, tint = Palette.AmberText)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.thread.permission"), style = Type.card.copy(fontWeight = FontWeight.SemiBold))
                Text("${pending.agentName} · ${pending.toolTitle}", style = Type.label, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            val allow = pending.allowOption()
            val reject = pending.rejectOption()
            D4MiniButton(L10n.t("cmp.d4.thread.allowOnce"), { AcpPermissionCenter.respond(allow?.optionId) }, enabled = allow != null, container = Palette.Accent, onContainer = Palette.OnAccent)
            D4MiniButton(L10n.t("cmp.d4.thread.deny"), { AcpPermissionCenter.respond(reject?.optionId) }, enabled = reject != null, container = Palette.Red, onContainer = canopy.ui.readableOn(Palette.Red))
            Spacer(Modifier.weight(1f))
            Text(pending.toolKind.ifBlank { "tool" }, style = Type.micro, color = Palette.TextTertiary)
        }
    }
}

// ══════════════════ 顶栏（38dp） ══════════════════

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
    val lastRefreshed by model.lastRefreshed.collectAsState()
    val clock = lastRefreshed?.let { "%02d:%02d".format(it.hour, it.minute) } ?: "--:--"
    Column(Modifier.fillMaxWidth()) {
        // 顶栏 / 侧栏 / 内容条是「条」不是「框」：按内框档量——条里的文字到条边（含窗口上沿）≥ 12。
        // 38 高时文字离上沿只有 10.5，所以 TopBar 抬到 42（见 DesktopDims）。
        Row(
            Modifier.fillMaxWidth().height(DesktopDims.TopBar.dp).d4Edge(D4Edge.INNER).background(Palette.Sidebar).padding(horizontal = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(size = 18.dp)
            Spacer(Modifier.width(Space.sm))
            Text("Canopy", style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary)
            Spacer(Modifier.width(Space.lg))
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
                    text = { Text(L10n.t("brief.button"), style = Type.body) },
                    onClick = { close(); model.openAgent(canopy.ui.briefTask(null), L10n.t("brief.button")) },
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
                Text("Canopy — $title", style = Type.label, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (refreshing) D4LiveDot(Palette.Accent, size = 6.dp, active = true)
            else D4LiveDot(if (status != null) Palette.Green else Palette.Amber, size = 6.dp, active = false)
            Spacer(Modifier.width(Space.xs))
            Text(
                if (status != null) L10n.t("cmp.d4.status.onlineSync", clock) else L10n.t("cmp.d4.status.offline"),
                style = Type.label, color = Palette.TextSecondary, maxLines = 1,
            )
            Spacer(Modifier.width(Space.sm))
            D4ToolButton(
                FluentIcon.Settings,
                onClick = { onOpenPrefs(PrefsTab.AGENT) },
                description = L10n.t("cmp.d4.prefs.title"),
                size = 28.dp,
            )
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
                .d4Edge(D4Edge.CONTROL)
                .clip(RoundedCornerShape(Radius.controlLg))
                .background(if (open || hovered) Palette.RowSurface else Color.Transparent)
                .hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null) { open = true }
                .padding(horizontal = Space.sm, vertical = Space.xs),
        ) {
            Text(label, style = Type.label, color = Palette.TextSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Palette.Popover) {
            content { open = false }
        }
    }
}

// ══════════════════ 侧栏（232dp / <1080 收窄 176dp） ══════════════════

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
    val clock = lastRefreshed?.let { "%02d:%02d".format(it.hour, it.minute) } ?: "--:--"
    Column(
        Modifier.width(width).fillMaxHeight().d4Edge(D4Edge.INNER).background(Palette.Sidebar)
            .padding(horizontal = if (compact) Space.sm else Space.md, vertical = Space.md),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Column(Modifier.padding(horizontal = Space.xs)) {
            Text("Canopy", style = Type.title.copy(fontWeight = FontWeight.Bold))
            Text(L10n.t("cmp.d4.sidebar.subtitle"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(Space.xs))
        D4TextField(
            value = search,
            onValueChange = onSearch,
            modifier = Modifier.fillMaxWidth().focusRequester(SidebarSearchFocus.requester),
            placeholder = if (compact) L10n.t("cmp.d4.search.short") else L10n.t("cmp.d4.search"),
            leading = { IconBox(FluentIcon.Search, size = 14.dp, tint = Palette.TextTertiary) },
            trailing = { if (!compact && search.isBlank()) D4Keycap(d4ModKey() + "F") },
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            L10n.t("cmp.d4.workbench"),
            style = Type.label.copy(fontWeight = FontWeight.Medium),
            color = Palette.TextTertiary,
            modifier = Modifier.padding(horizontal = Space.xs, vertical = Space.xs),
        )
        SideNavItem(L10n.t("cmp.d4.nav.overview"), FluentIcon.Home, selected = section == DeskSection.OVERVIEW && !graphOpen, badge = needsCount.takeIf { it > 0 }?.toString(), onClick = onOverview, tag = "nav-overview")
        SideNavItem(L10n.t("nav.milestones"), FluentIcon.Target, selected = section == DeskSection.MILESTONES && !graphOpen, badge = openMs.takeIf { it > 0 }?.toString(), onClick = onMilestones, tag = "nav-milestones")
        Box(Modifier.fillMaxWidth().padding(vertical = Space.xs).height(1.dp).background(Palette.Stroke))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(L10n.t("cmp.d4.repos"), style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextSecondary, modifier = Modifier.weight(1f))
            Text(
                L10n.t("cmp.d4.repos.readable", shown.count { it.isReadable }, shown.size),
                style = Type.label, color = Palette.TextTertiary,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (projects.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.overview.empty"))
            } else if (shown.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.searchEmpty") + " · $search")
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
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
        val working = refreshing || busy
        // 带描边的状态条是内框：文字到条边 ≥ 12（原上下 4）
        Row(
            Modifier.fillMaxWidth().d4Edge(D4Edge.INNER).background(Palette.Panel, RoundedCornerShape(Radius.controlLg))
                .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
                .padding(Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            D4LiveDot(if (working) Palette.Accent else Palette.Green, size = 6.dp, active = working)
            Spacer(Modifier.width(Space.xs))
            val waiting = pendingPermission?.let { " · " + L10n.t("cmp.d4.status.waitingPermission", 1) } ?: ""
            Text(
                (if (working) L10n.t("cmp.d4.status.working") else L10n.t("cmp.d4.status.idle")) + waiting,
                style = Type.label, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(clock, style = Type.label, color = Palette.TextTertiary, maxLines = 1)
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
    tag: String = "",
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 底色 / 描边 / 选中指示条都走绘制期动画（animateTone + toneFill/toneStroke）：切换选中不硬跳，逐帧不重组
    val bg = animateTone(
        when {
            selected -> Palette.Accent.copy(alpha = 0.16f)
            hovered -> Palette.RowSurface
            else -> Color.Transparent
        },
        label = "sideNavBg",
    )
    val stroke = animateTone(if (selected) Palette.Accent.copy(alpha = 0.35f) else Color.Transparent, label = "sideNavStroke")
    val mark = animateTone(if (selected) Palette.Accent else Color.Transparent, label = "sideNavMark")
    Row(
        Modifier
            .d4Edge(D4Edge.CONTROL)
            .fillMaxWidth()
            .height(30.dp)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
            .toneFill(bg, Radius.controlLg)
            .toneStroke(stroke, Material.borderWidth, Radius.controlLg)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 选中指示条的位置常驻（2dp + 4dp 间距）：原先只在选中时插入，图标和文字会被右推 6dp，
        // 切换页面时标题整行横向跳动（2027-01-02「细节尺寸」）；这里只让颜色淡入淡出。
        Box(Modifier.width(2.dp).height(14.dp).toneFill(mark, 999.dp))
        Spacer(Modifier.width(Space.xs))
        IconBox(icon, size = 16.dp, tint = if (selected) Palette.AccentText else Palette.TextSecondary)
        Spacer(Modifier.width(Space.sm))
        Text(
            label,
            style = Type.label.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) Palette.TextPrimary else Palette.TextSecondary,
            modifier = Modifier.weight(1f).then(if (tag.isNotBlank()) Modifier.testTag("$tag-label") else Modifier),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (badge != null) {
            Text(badge, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.AccentText, maxLines = 1)
        }
    }
}

@Composable
private fun RepoMoreButton(onClick: () -> Unit, visible: Boolean) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = animateTone(if (hovered) Palette.RowSurface else Color.Transparent, label = "repoMoreBg")
    val moreAlpha = animateFloatAsState(if (hovered || visible) 1f else 0f, quickTween(), label = "repoMoreAlpha")
    Box(
        Modifier.size(22.dp)
            .toneFill(bg, Radius.tile)
            .semantics { contentDescription = L10n.t("cmp.repo.actions") }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.graphicsLayer { alpha = moreAlpha.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            repeat(3) { Box(Modifier.size(3.dp).clip(RoundedCornerShape(999.dp)).background(Palette.TextSecondary)) }
        }
    }
}

@Composable
internal fun RepoRow(project: Project, selected: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember(project.name) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = animateTone(
        when {
            selected -> Palette.Accent.copy(alpha = 0.14f)
            hovered -> Palette.RowSurface
            else -> Color.Transparent
        },
        label = "repoRowBg",
    )
    val stroke = animateTone(if (selected) Palette.Accent.copy(alpha = 0.35f) else Color.Transparent, label = "repoRowStroke")
    ContextMenuArea(items = { listOf(ContextMenuItem(L10n.t("cmp.repo.remove") + "…") { onDelete() }) }, enabled = true) {
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .d4Edge(D4Edge.CONTROL)
                    .fillMaxWidth()
                    .height(44.dp)
                    .toneFill(bg, Radius.controlLg)
                    .toneStroke(stroke, Material.borderWidth, Radius.controlLg)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                    .padding(horizontal = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                D4Avatar(project.name.ifBlank { project.path }, size = 26.dp, dimmed = !project.isReadable)
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(
                        project.name.ifBlank { project.path },
                        style = Type.label.copy(fontWeight = FontWeight.SemiBold),
                        color = if (project.isReadable) Palette.TextPrimary else Palette.RedText,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val branch = project.currentBranch?.takeIf { it.isNotBlank() } ?: project.path
                    Text(
                        if (!project.isReadable) L10n.t("cmp.d4.repoUnreadable")
                        else "$branch · ${repoLivenessWord(project)}",
                        style = Type.label.copy(lineHeight = 16.sp),
                        color = if (!project.isReadable) Palette.RedText else Palette.TextTertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                val liveness = canopy.ui.livenessOf(project)
                val dot = when {
                    !project.isReadable -> Palette.Red
                    liveness == canopy.ui.Liveness.NEEDS_ACTION -> Palette.Amber
                    liveness == canopy.ui.Liveness.RECENT -> Palette.Green
                    else -> Palette.TextTertiary
                }
                // 行尾只留一个指示：需要处理 = 与综合预览卡同一枚「需要你」标签（原来是一个琥珀点加一个写死的「1」——
                // 它不是计数，读起来却像「1 件事」；用户 2027-01-01 实拍圈出）。其余状态仍是点：读不出来红 / 近期活跃绿 / 安静灰
                if (liveness == canopy.ui.Liveness.NEEDS_ACTION) {
                    D4Tag(L10n.t("cmp.d4.status.needsYou"), Palette.Amber)
                } else {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(dot))
                }
                Spacer(Modifier.width(Space.xs))
                RepoMoreButton(onClick = { menuOpen = true }, visible = hovered)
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
