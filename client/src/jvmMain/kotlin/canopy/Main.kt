// Main.kt —— Canopy（Compose Multiplatform）入口。
//
// 批 1：窗口 + 引擎探活（C1）+ 仪表盘（C3）+ C2 周期轮询。
// 能力分批落地（C1–C11，对位 archive/bui 与 macos 基准）；每一步都可运行验证。

package canopy

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import java.awt.Dimension
import java.io.File
import androidx.compose.ui.window.application
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.ApplicationScope
import canopy.engine.EngineLocator
import canopy.engine.EngineProbe
import canopy.ai.AiSettingsMigration
import canopy.ai.ModelCatalogStore
import canopy.sysint.TrayQuickView
import canopy.ui.ConfirmHost
import canopy.ui.ConfStore
import canopy.ui.SecretStore
import canopy.ui.GraphKind
import canopy.ui.GraphNoProject
import canopy.ui.GraphPage
import canopy.ui.HelpTooltip
import canopy.ui.NavTrace
import canopy.ui.NoRippleIndication
import canopy.ui.askRemoveProjectConfirm
import canopy.ui.ScanSheet
import canopy.ui.SheetScrim
import canopy.ui.SkinBackdrop
import canopy.ui.Skins
import canopy.ui.retainLast
import canopy.ui.subtleLayer
import canopy.ui.tintPressed
import canopy.ui.AgentBulkResultSheet
import canopy.ui.AgentSheet
import canopy.ui.AiActivitySheet
import canopy.ui.AppMenuBar
import canopy.ui.AppModel
import canopy.ui.AppModel.Route
import canopy.ui.BoardPage
import canopy.ui.BulkUpdateConfirmDialog
import canopy.ui.ConfidencePage
import canopy.ui.DashboardPage
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.fluentColorScheme
import canopy.ui.FluentShapes
import canopy.ui.FluentTypography
import canopy.ui.isRepoScoped
import canopy.ui.L10n
import canopy.ui.Liveness
import canopy.ui.livenessOf
import canopy.ui.MilestonesPage
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.PatchCheckPage
import canopy.ui.ProjectDetailView
import canopy.ui.QuickViewDialog
import canopy.ui.Radius
import canopy.ui.runShortcut
import canopy.ui.SearchEmpty
import canopy.ui.SearchFilter
import canopy.ui.SettingsPage
import canopy.ui.AppShortcuts
import canopy.ui.FluentButton
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.ScrollColumn
import canopy.ui.IconButton
import canopy.ui.Emphasis
import canopy.ui.SidebarSearchFocus
import canopy.ui.SidebarStatusStrip
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.WorkBar
import canopy.ui.desktop.DesktopBridge
import canopy.ui.desktop.DesktopV4App
import canopy.ui.desktop.PrefsTab
import canopy.ui.ShortcutMap
import canopy.sysint.SystemMotion
import kotlinx.coroutines.launch

/** 托盘「速览」→ 速览窗开合的跨线程触发（AWT 菜单回调在 EDT，组合在 Compose 主线程；
 *  StateFlow 线程安全，Compose 侧 collectAsState 消费）。 */
object QuickViewTrigger {
    val open = kotlinx.coroutines.flow.MutableStateFlow(false)
}

@Composable
fun App(
    initialSection: String? = null,
    initialProject: String? = null,
    onTraySummary: ((String) -> Unit)? = null,
    onQuit: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var probe by remember { mutableStateOf<EngineProbe?>(null) }
    var busy by remember { mutableStateOf(true) }
    var model by remember { mutableStateOf<AppModel?>(null) }
    // 托盘速览窗开合（mac MenuBarExtra 弹窗对位）：托盘菜单回调翻 QuickViewTrigger，
    // 窗体是 QuickViewDialog（380px；引擎缺席时也开得出——missing-engine 三态在窗内）。
    val quickViewOpen by QuickViewTrigger.open.collectAsState()

    // 深链只应用一次（「重新检测引擎」不再重复跳转）
    var deepLinkPending by remember { mutableStateOf(true) }

    fun reprobe() {
        busy = true
        scope.launch {
            probe = EngineLocator.probe()
            model = probe?.takeIf { it.found }?.let { AppModel(it.path) }
            // 全窗口快捷键在 AWT 层统一接管，动作执行的唯一出口是 runShortcut——焦点在主画布、输入框、
            // 弹出的菜单/对话框还是图谱页的 WebView 里都一致生效（不再挂在 Compose 的焦点链上）
            model?.let { m ->
                AppShortcuts.onCommandPalette = {
                    if (DesktopBridge.active) {
                        DesktopBridge.requestPalette(); true
                    } else false
                }
                AppShortcuts.install { action, source ->
                    when {
                        // 导航型快捷键与设置由 v0.4 外壳接管（AWT 线程 → DesktopBridge → Compose 状态）；
                        // 旧外壳（兼容路径）未挂桥时回退 runShortcut。
                        action == ShortcutMap.Action.FOCUS_SEARCH -> SidebarSearchFocus.request(source)
                        action == ShortcutMap.Action.SETTINGS && DesktopBridge.active -> {
                            DesktopBridge.requestPrefs(PrefsTab.AGENT); true
                        }
                        DesktopBridge.isNavigation(action) && DesktopBridge.active -> {
                            DesktopBridge.emit(action); true
                        }
                        else -> m.runShortcut(action) { SidebarSearchFocus.request(source) }
                    }
                }
            }
            model?.refreshAll()
            model?.startPolling() // C2 周期轮询 5 分钟
            // 深链路由必须在 model 就绪**之后**落地。原来紧跟在异步 reprobe() 后面同步执行，
            // 那时 model 还是 null——--section/--project 从来没生效过（二次验证抓到）。
            if (deepLinkPending) {
                deepLinkPending = false
                // section 与 project 一次落地：原来分两次 goRoute，带 --project 的 --section graph
                // 会被后一发 PROJECT 覆盖——图谱深链从来没落到过图谱页
                val section = initialSection?.let { sec ->
                    canopy.ui.AppModel.Route.entries.firstOrNull { it.name.lowercase() == sec }
                }
                when {
                    section != null -> model?.goRoute(section, initialProject)
                    initialProject != null -> model?.goRoute(canopy.ui.AppModel.Route.PROJECT, initialProject)
                }
            }
            // 托盘摘要行随探活结果刷新（引擎缺席也要在托盘里说真话，不挂着初始化文案）
            if (model == null) onTraySummary?.invoke(L10n.t("bar.noEngine"))
            busy = false
        }
    }

    // 托盘摘要行（mac BarView header summaryLine 对位）：status 流每次到货推一行。
    // env == null 是「还没读到」，不是「没有项目」——分开说（侧栏空态同纪律）。
    LaunchedEffect(model) {
        val m = model ?: return@LaunchedEffect
        val reducedMotion = withContext(Dispatchers.IO) {
            // 显式设置优先；未配置时读桌面系统的减少动效偏好（Linux GNOME enable-animations / macOS reduceMotion），
            // 环境变量 CANOPY_REDUCED_MOTION=1 可显式覆盖（自动化 / 远程环境）。
            ConfStore.readKey("app.reducedMotion")?.toBooleanStrictOrNull() ?: SystemMotion.current()
        }
        Motion.reducedMotion = reducedMotion
        // 旧版本只有一把全局 key：启动时迁移到当时配置的渠道，之后各渠道严格独立。
        val resolved = withContext(Dispatchers.IO) {
            val saved = ConfStore.readAi()
            val catalog = ModelCatalogStore.load(File(System.getProperty("user.home"))).catalog
            val migrated = AiSettingsMigration.resolve(saved, catalog)
            if (migrated != saved) ConfStore.writeAi(migrated)
            migrated
        }
        if (resolved.providerID.isNotBlank() && resolved.providerID != "mock") {
            withContext(Dispatchers.IO) { SecretStore.migrateLegacyKey(SecretStore.keyIdentity(resolved)) }
        }
        m.status.collect { env ->
            onTraySummary?.invoke(
                if (env == null) L10n.t("cmp.tray.reading")
                else TrayQuickView.summaryLine(
                    total = env.projects.size,
                    dirtyProjects = env.summary.dirtyProjects,
                )
            )
        }
    }

    LaunchedEffect(Unit) { reprobe() }
    DisposableEffect(Unit) { onDispose { model?.stop() } }

    // mac NavigationSplitView 对位：无常驻顶栏——品牌入侧栏，引擎态全屏居中呈现。
    // 皮肤材质铺满**整个窗口**，三种态都画在它上面。菜单条的底是 Palette.Sidebar，玻璃 / Aero 的皮肤里它是
    // 半透明的一层：身后若不是皮肤材质而是窗口默认的白底，整条就成了白的、白字压白底（glass / liquid 真窗口
    // 实拍抓到；离屏体检原先把 App 包在背景里，看不到这个）。探测中 / 引擎缺席两态的文字同理。
    Box(Modifier.fillMaxSize()) {
        SkinBackdrop(Modifier.fillMaxSize())
        when {
            busy -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Palette.AccentText, strokeWidth = 2.dp)
                    Spacer(Modifier.height(Space.md))
                    Text(L10n.t("cmp.probe.locating"), style = Type.body.copy(color = Palette.TextSecondary))
                }
            }
            probe != null && probe!!.found && model != null -> DesktopV4App(
                model = model!!,
                initialSection = initialSection,
                initialProject = initialProject,
                onQuit = onQuit,
            )
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(L10n.t("bar.noEngine"), style = Type.title.copy(color = Palette.AmberText))
                    Spacer(Modifier.height(Space.sm))
                    Text(L10n.t("cmp.probe.binHint"), style = Type.body.copy(color = Palette.TextSecondary))
                    Spacer(Modifier.height(Space.lg))
                    Button(
                        onClick = { reprobe() },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(Radius.control),
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                    ) { Text(L10n.t("setup.recheck")) }
                }
            }
        }
        // 模态遮罩与确认框盖在**整窗**之上（菜单条 + 侧栏 + 内容区）：见 ui/ConfirmDialog.kt。
        // 挂在 App 根而不是页面里——页面级遮罩只盖得住内容区，侧栏和工作条照样能点。
        model?.let { m ->
            SheetScrim(m)
            ConfirmHost(m)
        }
    }

    // 托盘速览窗（mac BarView 完整形态）：引擎缺席时也开得出（missing-engine 三态在窗内）。
    // 常驻组合、由 present 开合：退场动画播完才撤窗口，要有人在那 150ms 里留着它
    // （原来 if (quickViewOpen) 一撤状态窗口就没，没有退场）。
    QuickViewDialog(
        model = model,
        present = quickViewOpen,
        onOpenPanel = { java.awt.Window.getWindows().filter { it.isVisible }.forEach { it.toFront() } },
        onQuit = { onQuit?.invoke() },
        onDismiss = { QuickViewTrigger.open.value = false },
        onRedetect = {
            QuickViewTrigger.open.value = false
            reprobe()
        },
    )
}

/** 关闭钩子的宽限时间：到点进程还在就硬退（见 [armExitWatchdog]）。 */
private const val EXIT_GRACE_MS = 4_000L

/**
 * 退出兜底：关闭钩子跑完自然退出最好；[EXIT_GRACE_MS] 内没退就 halt。
 * 实测抓到过：图谱页的浏览器状态异常后，CEF 的关闭钩子卡在「等客户端销毁」——进程收了 SIGTERM
 * 四分钟不退，窗口一直留在屏幕上。带原生组件的应用不能指望用户自己去杀进程。
 */
private fun armExitWatchdog() {
    Thread {
        Thread.sleep(EXIT_GRACE_MS)
        Runtime.getRuntime().halt(0)
    }.apply { isDaemon = true; name = "exit-watchdog" }.start()
}

/** 应用内退出的唯一出口（关窗 / 菜单 / 托盘）：关闭钩子 + 硬退兜底。
 *  （exitApplication 是 ApplicationScope 的成员，只能在 application {} 的作用域里调。） */
private fun ApplicationScope.exitApp() {
    armExitWatchdog()
    exitApplication()
}

fun main(vararg args: String) {
    // 皮肤在界面组装前恢复（settings.conf 的 app.skin；令牌是全局状态）
    Skins.restore()
    // 启动打点（T0=main 进入；窗口首组合打 STARTUP_MS——性能判据）
    StartupMark.t0 = System.currentTimeMillis()
    // 外部 SIGTERM（会话注销、关机）走同一个带兜底的出口：先照常跑关闭钩子，卡住就硬退。
    // jdk.unsupported 的 Signal 不在（极简运行时）时保持默认行为，不影响启动。
    runCatching {
        sun.misc.Signal.handle(sun.misc.Signal("TERM")) {
            armExitWatchdog()
            Runtime.getRuntime().exit(0)
        }
    }
    application {
    // C10 深链：--section dashboard|board|milestones / --project <名>
    val link = canopy.sysint.SysInt.parseDeepLink(args.toList())
    // 托盘速览（mac BarView MenuBarExtra 对位；AWT SystemTray/X11）：
    // isSupported() == false（如 Wayland 原生会话）→ install 返回 null，静默降级不报错。
    val tray = TrayQuickView.install(
        onOpenPanel = { java.awt.Window.getWindows().filter { it.isVisible }.forEach { it.toFront() } },
        onQuit = { exitApp() },
        onQuickView = { QuickViewTrigger.open.value = true },
    )
    Window(
        onCloseRequest = {
            tray?.remove()
            exitApp()
        },
        state = WindowState(width = 1280.dp, height = 860.dp),
        title = "Canopy",
        // 不传就是 Compose 自带的 Kotlin 图标。资源在构建时从 assets/icon/out/ 并进来（见 build.gradle.kts）
        icon = painterResource("icon/canopy.png"),
    ) {
        LaunchedEffect(Unit) { StartupMark.report() }
        // 窗口最小尺寸：再窄图谱两页的嵌入产物就要退化成上下排（它的断点按视口宽算，视口 = 窗口 − 侧栏 230），
        // 画布只剩两百来像素高；其它页在这个宽度下也都还能正常用。
        // Compose 的 Window 没有这个参数，落在 AWT 的窗口上（dp 按当前 density 换算成像素）
        MinimumWindowSize(DpSize(960.dp, 640.dp))
        // 品牌升级（deepDolphin → Canopy）：旧品牌的自启条目换成指向当前客户端的新条目——只在启动时做一次。
        // 不换的话，开机自启会去拉旧安装路径（升级后多半已经卸掉），用户的「开机自启」就这么静默失效了。
        LaunchedEffect(Unit) {
            canopy.sysint.migrateLegacyAutostart(canopy.sysint.SysInt.autostartDir(), canopy.ui.autostartEntry())
        }

        // 根主题：所有没显式配色的 Material 组件从这里取缺省（Fluent 暗色方案），
        // 不再回落到 M3 默认浅色——开关、输入框描边、菜单在暗色界面上曾经很突兀
        MaterialTheme(
            colorScheme = fluentColorScheme(),
            typography = FluentTypography,
            shapes = FluentShapes,
        ) {
            // Material 的水波纹全局关掉：Fluent 的按压反馈是「层」（底色提亮 / 按下面），不扩散波纹。
            // 原先只有显式写了 indication = null 的调用点没有波纹，裸 clickable {} 的十几处
            // （导航项、仓库行、chip、确认键…）按下会冒出一圈 Material 波纹——同一屏两套按压语言。
            // 关掉之后这些调用点统一挂 Interactions.kt 的层反馈。
            CompositionLocalProvider(LocalIndication provides NoRippleIndication) {
                App(
                    initialSection = link.section,
                    initialProject = link.project,
                    onTraySummary = tray?.let { t -> { line: String -> t.updateSummary(line) } },
                    onQuit = { exitApp() },
                )
            }
        }
    }
    }
}

/** 启动耗时上报（T0 由 main 记；窗口首组合时打 STARTUP_MS）。 */
internal object StartupMark {
    @Volatile var t0 = 0L
    @Volatile private var reported = false
    fun report() {
        if (t0 > 0 && !reported) {
            reported = true
            println("STARTUP_MS=" + (System.currentTimeMillis() - t0))
        }
    }
}

/**
 * 侧栏外壳（C3 四页路由；项目行点击进详情；布局对位 mac NavigationSplitView 侧栏）。
 *
 * **2026-12-31 核实：产品里不可达。** `App()` 的根只剩三态（探测中 / `DesktopV4App` / 引擎缺席），本函数全仓没有调用方
 * （主源码与测试都搜过）；它下面的 `PageStage` → DashboardPage / BoardPage / MilestonesPage / ProjectDetailView / SettingsPage、
 * `RepoItem`、`WorkBar`、`AppMenuBar` 也只经它可达。留在仓里的原因：这些文件里住着外壳与判据还在用的原语与纯函数
 * （GlassCard / Pill / SectionCard / ActionText / livenessOf / commitMessage / WorkBarScope…），拆开是单独一批。
 * 留白纪律（EdgeAudit）与皮肤体检都**没有**量这棵树——不要把它接回根上；要删的话连同只有它用的判据一起清，
 * 并在 PLAN 里写明判据数为什么减少。
 */
@Composable
fun SidebarShell(model: AppModel, onQuit: () -> Unit = {}) {
    val route by model.route.collectAsState()
    val dash by model.dashboard.collectAsState()
    val status by model.status.collectAsState()
    val selected by model.selectedProject.collectAsState()
    val projects = status?.projects.orEmpty()

    // ── 侧栏搜索（mac PanelView.swift:19-36/238-262 sidebarSearch 对位）──
    // 搜索词空 = 不过滤；匹配键 = 项目名 + 分支名（记得「那条 feat 分支」也能搜到）。
    // 判定全在 SearchFilter 纯函数（可单测），这里只消费。
    var projectQuery by remember { mutableStateOf("") }
    val shownProjects = SearchFilter.filter(projects, projectQuery) { p ->
        p.name + " " + p.branches.joinToString(" ") { it.name }
    }
    // Ctrl+F 要能把光标送进搜索框（mac 自建搜索框 + @FocusState 的 Compose 对位：
    // FocusRequester 只吃自建输入框——这是不用封装件、用 BasicTextField 的原因）
    val searchFocus = SidebarSearchFocus.requester

    // 皮肤材质（玻璃壁纸 / 皮革 / 星星贴纸…）由 App 根铺满整个窗口——菜单条也在它上面；外壳与页面在这里透明或半透明
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
        // ── 侧栏 ──
        Column(
            Modifier.width(230.dp).fillMaxHeight().background(Palette.Sidebar)
                .padding(horizontal = Space.md, vertical = Space.lg),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // 品牌区（mac 侧栏顶部 app 名对位）
            Text("Canopy", style = Type.title, color = Palette.TextPrimary)
            Text(L10n.t("cmp.sidebar.subtitle"), style = Type.micro, color = Palette.TextTertiary)
            Spacer(Modifier.height(Space.md))
            // 侧栏搜索框（mac sidebarSearch：放大镜 + 素输入框 + 清除钮；
            // 搜索框在侧栏顶部、仓库组之上——过滤的是下面的「仓库」组）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.control))
                    .background(Palette.Inlay)
                    .padding(horizontal = Space.sm, vertical = 6.dp),
            ) {
                IconBox(FluentIcon.Search, size = 16.dp, tint = Palette.TextSecondary)
                Spacer(Modifier.width(Space.sm))
                BasicTextField(
                    value = projectQuery,
                    onValueChange = { projectQuery = it },
                    singleLine = true,
                    textStyle = Type.body.copy(color = Palette.TextPrimary),
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                    decorationBox = { inner ->
                        Box {
                            if (projectQuery.isEmpty()) {
                                Text(L10n.t("panel.search.placeholder"), style = Type.body, color = Palette.TextTertiary)
                            }
                            inner()
                        }
                    },
                )
                if (projectQuery.isNotEmpty()) {
                    Spacer(Modifier.width(Space.xs))
                    // 清除钮走 IconButton：32dp 点击区 + 悬停 / 按下 / 焦点环。
                    // 原先是 12dp 字形 + 4dp 内边距 = 20dp 的裸 clickable，点不准、悬停没反应、按下是波纹
                    IconButton(FluentIcon.Dismiss, onClick = { projectQuery = "" })
                }
            }
            Spacer(Modifier.height(Space.sm))
            // 列表区可滚动（mac NavigationSplitView 内的 List 对位）：项目多时不再把多出的行压没，
            // 也不再挤掉底部的「添加/扫描」「设置」与状态条（二次验证抓到）
            ScrollColumn(Modifier.weight(1f)) {
            NavGroupLabel(L10n.t("nav.views"))
            NavItem(L10n.t("nav.dashboard"), Route.DASHBOARD == route, icon = FluentIcon.Home) { model.goRoute(Route.DASHBOARD) }
            // 行内计数（mac countedRow 对位）：看板 = 要你动手的项目数；里程碑 = 进行中 + 已达成。
            // 仪表盘还没读到时不出数（null ≠ 0）。
            val attentionCount: Long? = dash?.let { projects.count { livenessOf(it) == Liveness.NEEDS_ACTION } }?.toLong()
            val milestoneCount: Long? = dash?.let { it.milestones.counts.open + it.milestones.counts.done }
            NavItem(L10n.t("board.title"), Route.BOARD == route, count = attentionCount, icon = FluentIcon.Board) {
                model.goRoute(Route.BOARD)
            }
            NavItem(L10n.t("ms.page.title"), Route.MILESTONES == route, count = milestoneCount, icon = FluentIcon.Target) {
                model.goRoute(Route.MILESTONES)
            }
            // 置信度 / OCR / 补丁不是独立导航：它们作为代码图谱的可选置信度评估包，
            // 由 GraphPage 内的模式选择与 agent 工作流承担；这里不再放两个全局入口。
            // 仓库组计数 = 过滤后口径（readable/总数 既有披露不变，只是数的是 shown 集）；
            // 搜出来一部分时给 resultSummary 一行（mac resultSummary 对位）
            NavGroupLabel(L10n.t("nav.repos.count", shownProjects.count { it.isReadable }, shownProjects.size))
            SearchFilter.resultSummary(projects.size, shownProjects.size)?.let {
                Text(it, style = Type.micro, color = Palette.TextSecondary)
            }
            // 空结果两态分开说（mac emptyReason/emptyText 对位）：「本来就没有」≠「没匹配上」
            SearchFilter.emptyReason(projects.size, shownProjects.size, projectQuery)?.let { reason ->
                Text(
                    SearchFilter.emptyText(reason),
                    style = Type.micro,
                    color = if (reason == SearchEmpty.NoData) Palette.TextTertiary else Palette.TextSecondary,
                )
            }
            // 仓库组首行（mac PanelView.swift:153-166 对位）：已在某个仓库的页面里 = 一行说明；
            // 否则给「打开项目详情」直接进列表里的第一个
            val repoPage = selected?.takeIf { route.isRepoScoped() }
            if (repoPage != null) {
                Text(
                    L10n.t(if (route == Route.GRAPH) "nav.graph" else if (route == Route.ARCH) "nav.arch" else "nav.projectDetail"),
                    style = Type.micro,
                    color = Palette.TextSecondary,
                )
            } else if (projects.isNotEmpty()) {
                NavItem(L10n.t("nav.openProjectDetail"), false, icon = FluentIcon.FolderOpen) {
                    projects.first().name.let { model.goRoute(Route.PROJECT, it) }
                }
            }
            shownProjects.forEach { p ->
                RepoItem(
                    p.name + (if (p.isReadable) "" else L10n.t("cmp.repos.unreadableSuffix")),
                    status = if (p.isReadable) p.primaryBranch?.status else null,
                    // 有未提交改动时行尾给「●N」（mac PanelView.swift:186-189 对位）
                    dirtyCount = (p.userDirtyCount ?: 0).takeIf { it > 0 },
                    unreadable = !p.isReadable,
                    // 仓库级页面（详情 + 跟仓库走的图谱两页）都高亮所属仓库
                    selected = route.isRepoScoped() && selected == p.name,
                    // 读不出的项目也要能点进去看原因——不可点等于把失败藏起来
                    onDelete = { model.askRemoveProjectConfirm(p.name) },
                ) { model.goRoute(Route.PROJECT, p.name) }
            }
            } // 列表区（可滚动）收口
            // 「添加 / 扫描项目」是动作不是导航项，放侧栏底部动作区（mac PanelView.swift:213-221 对位；
            // 原来挂在仪表盘 hero 上，mac 的 hero 只有项目群说明）
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
            NavItem(L10n.t("nav.addScan"), false, icon = FluentIcon.FolderAdd) { model.openScanSheet(single = false) }
            // 设置收在侧栏最底部（mac 原生 Settings scene 的 Linux 对位）
            NavItem(L10n.t("toolbar.settings"), Route.SETTINGS == route, icon = FluentIcon.Settings) {
                model.goRoute(Route.SETTINGS)
            }
            // ── 侧栏底部状态条（mac WorkBar.swift SidebarStatusStrip 对位，PanelView.swift:228
            //    挂点同位：设置项之下、侧栏最底）──
            // 原来这里是静态的「引擎在线」绿点——探活成功≠一直在采集，那是把常量画成状态。
            // 换成动态两行：有没有东西在跑（busy 聚合）+ 上次刷新时间（lastRefreshed）。
            Spacer(Modifier.height(Space.sm))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
            SidebarStatusStrip(model)
        }
        // ── 主区 ──
        Box(Modifier.weight(1f).fillMaxHeight().background(Palette.BgBase)) {
            Column(Modifier.fillMaxSize()) {
                // 内容区顶部工作条（mac WorkBar；PanelView.swift:465-469 挂点对位）：
                // ⚠️ 只在**有项目**时出现——没项目时范围选择器没有第二个选项，
                // 它就是一根装饰条（mac 原话）。范围选择器 + 双轨链都在这条上。
                // 设置页不挂工作条（mac 设置是独立窗口，上面没有范围选择器与更新按钮）。
                // macOS 基准里工作条随页面直接显隐，不做高度展开动画。
                if (projects.isNotEmpty() && route != Route.SETTINGS) WorkBar(model)
                // 全局反馈条（mac PanelView 的 lastError / 写操作结果）：在看板、里程碑、置信度、
                // 体检、设置页点「停止更新」或里程碑增删，原来没有任何可见反馈。
                // 项目详情页有自己的结果行（带就地「AI 解读」），不重复显示；
                // 图谱两页没有自己的结果行，渲染失败/置信度快照跳过都在这条上说。
                if (route != Route.PROJECT) FeedbackStrip(model)
                Box(Modifier.weight(1f)) { PageStage(model, route, selected) }
            }
        }
        }
    }
    // agent sheet（对位 mac .sheet(showAgent)：作用域跟随侧栏选中）
    val agentOpen by model.agentOpen.collectAsState()
    AgentSheet(model, present = agentOpen)

    val aiLogOpen by model.aiLogOpen.collectAsState()
    AiActivitySheet(model, present = aiLogOpen)

    // 扫描单（对位 mac .sheet(showScan)，PanelView.swift:92-94）：侧栏底部「添加 / 扫描」打开
    val scanSingle by model.scanSheet.collectAsState()
    // 关闭时业务值先清空、窗口还在播退场：留住最后一次的模式给退场那几帧
    val scanShownSingle = retainLast(scanSingle) ?: false
    ScanSheet(model, initialSingle = scanShownSingle, present = scanSingle != null)

    // 全量更新两框（对位 mac CambiumApp.swift:327-356：告知式确认框 + 全量结果面板
    // 都挂在主面板上——双轨按钮「· 全部」是唯一发起入口）。
    // 三个弹层都常驻组合、各自按业务状态开合（SheetPresence 负责退场播完才撤窗口）
    BulkUpdateConfirmDialog(model)
    AgentBulkResultSheet(model)
}

// ── 主区页面舞台 ──

internal fun AppModel.Route.graphKind(): GraphKind? = when (this) {
    AppModel.Route.GRAPH, AppModel.Route.CONFIDENCE, AppModel.Route.PATCHCHECK -> GraphKind.INDEX
    AppModel.Route.ARCH -> GraphKind.ARCH
    else -> null
}

/**
 * 主区页面舞台：页面选择直接切换，对齐 macOS `switch model.selection` 的瞬时行为。
 *
 * 图谱两页仍是独立仓库页面，且继续瞬时进出：Linux JCEF 是真实 X 子窗口，Compose 的淡入淡出
 * 会画出垃圾帧，不能用普通页面过渡包住。引擎生成 HTML 内部的动画不属于客户端 motion。
 */
@Composable
private fun PageStage(model: AppModel, route: AppModel.Route, selected: String?) {
    val graphKind = route.graphKind()
    val status by model.status.collectAsState()
    val graphProject = selected ?: status?.projects?.firstOrNull { it.isReadable }?.name

    LaunchedEffect(route, selected) {
        NavTrace.start("route=$route project=$selected")
        withFrameNanos { }
        NavTrace.mark("page-first-frame key=$route")
    }

    if (graphKind != null) {
        // 路由守卫没给出仓库（一个项目都没有）：如实说，不画没有主体的图
        if (graphProject.isNullOrBlank()) GraphNoProject() else GraphPage(
            model,
            graphKind,
            graphProject,
            initialConfidenceEvaluation = route == AppModel.Route.CONFIDENCE || route == AppModel.Route.PATCHCHECK,
        )
        return
    }

    when (route) {
        Route.DASHBOARD -> DashboardPage(model)
        Route.BOARD -> BoardPage(model)
        Route.MILESTONES -> MilestonesPage(model)
        // 旧深链已由 graphKind() 收敛到代码图谱；这里不再渲染独立置信度/补丁页。
        Route.CONFIDENCE, Route.PATCHCHECK -> Unit
        Route.PROJECT -> ProjectDetailView(model)
        Route.SETTINGS -> SettingsPage(model)
        Route.GRAPH, Route.ARCH -> Unit // graphKind 已在上方处理
    }
}

/** 导航文字左缘的缩进常量：导航项 padding(horizontal = Space.md) + 图标偏移 13dp 之和；
 * 有名字防止被「顺手归档」改掉破坏对齐（导航项内边距上 4px 网格时同步 +2）。 */
private val NavTextIndent = 25.dp

/** 分组小标题（mac List Section header 对位：大写微字号 + tertiary 色）。 */
@Composable
fun NavGroupLabel(label: String) {
    Text(
        label.uppercase(),
        style = Type.micro.copy(fontWeight = FontWeight.Bold),
        color = Palette.TextTertiary,
        modifier = Modifier.padding(start = NavTextIndent, top = Space.md, bottom = Space.xs), // 与导航文字左缘对齐
    )
}

@Composable
fun NavItem(label: String, selected: Boolean, count: Long? = null, icon: FluentIcon? = null, onClick: () -> Unit) {
    // Fluent NavigationView 形态：选中 = 左 accent pill 指示条 + accent 10% 分层底，
    // 选择状态瞬时落位；hover / 按下只保留 120ms 层反馈。
    val interaction = remember { MutableInteractionSource() }
    val idle = if (selected) Palette.Accent.copy(alpha = 0.10f) else Color.Transparent
    val layer = Modifier.subtleLayer(
        interaction,
        radius = Radius.control,
        idle = idle,
        hover = if (selected) Palette.Accent.copy(alpha = 0.15f) else Palette.CardHover,
        pressed = if (selected) tintPressed(idle) else Palette.CardPressed,
        // 静置透明的导航项落在侧栏上：悬停 / 按下相对侧栏底色算（直接用 CardHover 只差 3 个灰阶，真窗口实测）
        backdrop = Palette.Sidebar,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(layer)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = Space.md, vertical = Space.sm),
    ) {
        // Fluent 选中 pill 指示条（3dp 宽 16dp 高圆条，accent）：选择时立即到位，不做滑动/淡入。
        val pill = if (selected) Palette.AccentText else Color.Transparent
        Box(
            Modifier.width(3.dp).height(16.dp)
                .drawBehind { drawRoundRect(pill, cornerRadius = CornerRadius(2.dp.toPx())) }
        )
        Spacer(Modifier.width(Space.sm))
        // 图标（Fluent NavigationView：选中项图标转 accent，未选中跟随次级文字）
        icon?.let {
            IconBox(it, size = 18.dp, tint = if (selected) Palette.AccentText else Palette.TextSecondary)
            Spacer(Modifier.width(Space.sm))
        }
        Text(
            label,
            style = Type.body.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = Palette.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        // 行内计数用文字而不是 badge（mac 实测：选择型列表的行上挂 .badge 会让这一行点不动）
        count?.let {
            Spacer(Modifier.width(Space.sm))
            Text(it.toString(), style = Type.micro, color = Palette.TextSecondary)
        }
    }
}

/**
 * 页面顶部的反馈条：写操作结果一行 / 最近的读取错误；可关。
 * macOS 基准里结果条随状态直接显隐，不做高度展开动画。
 */
@Composable
private fun FeedbackStrip(model: AppModel) {
    val result by model.lastResult.collectAsState()
    val error by model.lastError.collectAsState()
    if (result != null || error != null) {
        val shown = result
        val shownError = error
        Row(
            Modifier.fillMaxWidth().background(Palette.Inlay)
                .drawBehind {
                    drawRect(color = Palette.Stroke, size = size.copy(height = 1.dp.toPx()))
                }
                .padding(horizontal = Space.xl, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val failed = shown != null && "✗" in shown
            val (mark, markTint) = when {
                shownError != null -> FluentIcon.Warning to Palette.AmberText
                failed -> FluentIcon.ErrorCircle to Palette.AmberText
                else -> FluentIcon.CheckmarkCircle to Palette.GreenText
            }
            IconBox(mark, size = 16.dp, tint = markTint)
            Spacer(Modifier.width(Space.sm))
            Text(
                shown ?: shownError.orEmpty().removePrefix("⚠ "),
                style = Type.label,
                color = if (shownError != null || failed) Palette.AmberText else Palette.TextSecondary,
                maxLines = 3,
                modifier = Modifier.weight(1f),
            )
            IconButton(FluentIcon.Dismiss, onClick = { model.dismissFeedback() })
        }
    }
}

/** 仓库行（小字号版导航项；读不出来的项目用暗红名 + 问号 badge）。 */
@Composable
fun RepoItem(
    label: String,
    status: String?,
    dirtyCount: Long?,
    unreadable: Boolean,
    selected: Boolean,
    onDelete: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    // 删除是破坏动作，不能把垃圾桶直接摆在行尾：三个点菜单与右键菜单共享同一个回调，
    // 菜单项再进窗口级确认框。两个入口都只消费自己的点击，不触发行打开。
    var menuOpen by remember { mutableStateOf(false) }
    val contextItems = remember(onDelete) {
        listOf(ContextMenuItem(L10n.t("cmp.repo.remove")) { onDelete?.invoke() })
    }
    // Fluent：选中 = accent 8% 分层底；悬停提亮、按下走按下面。
    val interaction = remember { MutableInteractionSource() }
    val idle = if (selected) Palette.Accent.copy(alpha = 0.08f) else Color.Transparent
    val layer = Modifier.subtleLayer(
        interaction,
        radius = Radius.control,
        idle = idle,
        hover = if (selected) Palette.Accent.copy(alpha = 0.13f) else Palette.CardHover,
        pressed = if (selected) tintPressed(idle) else Palette.CardPressed,
        backdrop = Palette.Sidebar,
    )
    ContextMenuArea(items = { contextItems }, enabled = onDelete != null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(layer)
                // 读不出的行也能点进去看原因（enabled = !unreadable 等于把失败藏起来）
                .clickable(interactionSource = interaction, indication = null) { onClick() }
                .padding(horizontal = Space.md, vertical = Space.xs),
        ) {
            // 状态点读引擎的分支档位（mac StatusDot(status:) 对位）；读不出来 = 红点
            Box(
                Modifier.size(8.dp).background(repoRowTint(status, unreadable), androidx.compose.foundation.shape.CircleShape)
            )
            Spacer(Modifier.width(Space.sm))
            Text(
                label,
                style = Type.micro.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                color = if (unreadable) Palette.TextSecondary else Palette.TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            dirtyCount?.let {
                Spacer(Modifier.width(Space.xs))
                Box(Modifier.size(6.dp).background(Palette.Amber, androidx.compose.foundation.shape.CircleShape))
                Spacer(Modifier.width(Space.xs))
                Text(it.toString(), style = Type.micro, color = Palette.AmberText)
            }
            onDelete?.let { remove ->
                Spacer(Modifier.width(Space.xs))
                Box {
                    HelpTooltip(L10n.t("cmp.repo.actions")) {
                        IconButton(
                            FluentIcon.MoreVertical,
                            onClick = { menuOpen = true },
                            modifier = Modifier.semantics { contentDescription = L10n.t("cmp.repo.actions") },
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconBox(FluentIcon.Delete, size = 14.dp, tint = Palette.RedText)
                                    Spacer(Modifier.width(Space.sm))
                                    Text(L10n.t("cmp.repo.remove"), style = Type.body, color = Palette.RedText)
                                }
                            },
                            onClick = {
                                menuOpen = false
                                remove()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 档位 → 颜色（mac StatusDot：active=绿 / idle=黄 / stale=橙 / merged=紫）；没分支记录 = 中性灰。 */
private fun repoRowTint(status: String?, unreadable: Boolean): Color = when {
    unreadable -> Palette.RedText
    status == "active" -> Palette.GreenText
    status == "idle" -> Palette.YellowText
    status == "stale" -> Palette.AmberText
    status == "merged" -> Palette.DeepText
    else -> Palette.TextTertiary
}

/**
 * 给主窗口设最小尺寸（客户区口径）。尺寸是 dp，按当前 density 换算——高倍屏上窗口的最小尺寸与界面一起放大。
 * Compose 1.7 的 Window 没有这个参数，也不经组合局部暴露窗口对象：主窗口是进程里唯一一个 showing 的
 * java.awt.Frame（对话框都是 Dialog，速览窗不是 Frame），从 AWT 的窗口清单里认。窗口在首帧之后才显示，
 * 等它出现再设（最多 5 秒；等不到就不设，不影响启动）。
 */
@Composable
private fun MinimumWindowSize(size: DpSize) {
    val density = LocalDensity.current
    val pxW = with(density) { size.width.roundToPx() }
    val pxH = with(density) { size.height.roundToPx() }
    LaunchedEffect(Unit) {
        var frame: java.awt.Frame? = null
        for (attempt in 0 until 50) {
            frame = java.awt.Window.getWindows().filterIsInstance<java.awt.Frame>().firstOrNull { it.isShowing }
            if (frame != null) break
            delay(100)
        }
        // 最小尺寸是**客户区**口径（与页面的布局尺寸同一把尺）；AWT 的含窗框，把标题栏与边框加回去
        // （Insets 的 width()/height() 会与 Compose 的 Modifier.width 撞名，这里直接加四个边）
        val insets = frame?.insets
        if (frame != null && insets != null) {
            frame.minimumSize = Dimension(pxW + insets.left + insets.right, pxH + insets.top + insets.bottom)
        }
    }
}
