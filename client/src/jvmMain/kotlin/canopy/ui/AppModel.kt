// AppModel.kt —— 进程级数据编排（mac Model.swift / archive-bui appstate 对位）。
//
// 【纪律】每数据源一份自己的 LoadState（不共用 lastError）；UI 只消费 StateFlow；
// 所有引擎调用在 Dispatchers.IO；refreshAll 顺序 status → dashboard → milestones。

package canopy.ui

import canopy.engine.gitOpPathsProblem
import canopy.ui.desktop.updateFailureReason
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import canopy.engine.*
import canopy.ai.AIConfig
import canopy.ai.AgentTask
import canopy.ai.AiEventSink
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.ai.AiOperationStore
import canopy.ai.extractJsonObject
import canopy.agent.discoverSystemAgents
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

// 读态三态（加载/成功/失败——与 BUI 三态判定一致：failed ≠ empty）
sealed interface LoadState {
    data object Loading : LoadState
    data object Loaded : LoadState
    data class Failed(val reason: String) : LoadState
}

/** MultiResults.results 二态解码的批包装（updateAll / runScheduledUpdate 共用一份口径）。 */
internal fun decodeUpdateOutcomes(r: MultiResults): List<UpdateOutcome> = r.results.map(::decodeUpdateOutcome)

class AppModel(private val engineBin: String) {

    val engine = Engine(engineBin)
    val aiOperations = AiOperationStore()

    private val _status = MutableStateFlow<StatusEnvelope?>(null)
    val status: StateFlow<StatusEnvelope?> = _status.asStateFlow()
    private val _statusState = MutableStateFlow<LoadState>(LoadState.Loading)
    val statusState: StateFlow<LoadState> = _statusState.asStateFlow()

    private val _dashboard = MutableStateFlow<DashboardData?>(null)
    val dashboard: StateFlow<DashboardData?> = _dashboard.asStateFlow()
    private val _dashState = MutableStateFlow<LoadState>(LoadState.Loading)
    val dashState: StateFlow<LoadState> = _dashState.asStateFlow()

    private val _milestones = MutableStateFlow<MilestoneList?>(null)
    val milestones: StateFlow<MilestoneList?> = _milestones.asStateFlow()
    private val _msState = MutableStateFlow<LoadState>(LoadState.Loading)
    val msState: StateFlow<LoadState> = _msState.asStateFlow()

    /** 提交速度（综合预览的卡）：引擎 velocity，全部注册仓库；null = 还没拿到。 */
    private val _velocity = MutableStateFlow<List<canopy.engine.VelocityReport>?>(null)
    val velocity: StateFlow<List<canopy.engine.VelocityReport>?> = _velocity.asStateFlow()
    private val _velocityState = MutableStateFlow<LoadState>(LoadState.Loading)
    val velocityState: StateFlow<LoadState> = _velocityState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /**
     * 上次刷新成功时间（mac Model.swift:160 @Published lastRefreshed 对位；
     * 侧栏状态条右侧读它）。null = 还没成功刷新过——「尚未刷新」而非编一个 0 点。
     */
    private val _lastRefreshed = MutableStateFlow<java.time.LocalDateTime?>(null)
    val lastRefreshed: StateFlow<java.time.LocalDateTime?> = _lastRefreshed.asStateFlow()

    // ── 批 2：路由 + 详情 + 写操作反馈 ──
    // 对位 mac：侧栏没有 AI 入口——AI 以 agent sheet 形态从详情页（深浅更新旁）触发，
    // 设置（含 AI tab）收在侧栏最底部「设置」（mac 原生 Settings scene 的 Linux 对位）。
    // GRAPH / ARCH：代码图谱与架构图——跟着仓库走的独立页面（用户定稿 2026-11-25：不弹窗，
    // 专门一页，入口在各仓库详情里）。与 mac 的「独立最大化窗口」不同，以用户定稿为准。
    enum class Route { DASHBOARD, BOARD, MILESTONES, CONFIDENCE, PATCHCHECK, PROJECT, GRAPH, ARCH, SETTINGS }

    private val _route = MutableStateFlow(Route.DASHBOARD)
    val route: StateFlow<Route> = _route.asStateFlow()
    private val _selectedProject = MutableStateFlow<String?>(null)
    val selectedProject: StateFlow<String?> = _selectedProject.asStateFlow()

    /**
     * agent sheet 开合（对位 mac GraphChrome 的 AgentView(initialTask:) 语义）。
     * 没有独立入口——AI 融进操作：深/浅更新完成后就地「AI 解读」、一键「项目群/项目说明」
     * 都带着预填任务打开（mac GroupBriefButton / ProjectBriefButton 对位）。
     * title = sheet 头部措辞（「项目群说明」「项目说明」…）；null 时由 AgentSheet
     * 按有无任务回退到「更新解读 / AI」既有口径。
     */
    private val _agentOpen = MutableStateFlow(false)
    val agentOpen: StateFlow<Boolean> = _agentOpen.asStateFlow()
    private val _aiLogOpen = MutableStateFlow(false)
    val aiLogOpen: StateFlow<Boolean> = _aiLogOpen.asStateFlow()
    fun openAiLog() { _aiLogOpen.value = true }
    fun closeAiLog() { _aiLogOpen.value = false }
    private val _agentTask = MutableStateFlow<String?>(null)
    val agentTask: StateFlow<String?> = _agentTask.asStateFlow()
    private val _agentTitle = MutableStateFlow<String?>(null)
    val agentTitle: StateFlow<String?> = _agentTitle.asStateFlow()
    fun openAgent(task: String? = null, title: String? = null) {
        _agentTask.value = task; _agentTitle.value = title; _agentOpen.value = true
    }
    fun closeAgent() {
        _agentOpen.value = false; _agentTask.value = null; _agentTitle.value = null
    }

    // 图谱两页是路由（Route.GRAPH / Route.ARCH）+ selectedProject（仓库）——不再是开合流 + 弹窗。
    // 单仓库锁定：入口处定死，页面内无切换；「返回仓库」回 Route.PROJECT。

    /** 返回当前仓库的详情页（图谱两页的「返回仓库」）。 */
    fun backToRepo() {
        _selectedProject.value?.let { goRoute(Route.PROJECT, it) }
    }

    /**
     * 图谱两页的入口：详情页只把用户带到仓库对应的图谱页。
     * 生成不在 GUI 里静默直出——GraphPage 显式调用 agent，agent 按引擎 skill graph playbook 执行。
     * 已有产物由 GraphPageModel.probeExisting 只读探测；没有产物就显示 AI 生成入口。
     */
    private val _graphRendering = MutableStateFlow<String?>(null) // "<kind>:<project>"；null = 空闲
    val graphRendering: StateFlow<String?> = _graphRendering.asStateFlow()

    fun beginGraphGeneration(kind: GraphKind, project: String) {
        _graphRendering.value = "${kind.name}:$project"
    }

    fun endGraphGeneration() {
        _graphRendering.value = null
    }

    /** 详情页入口只负责开页；生成由图谱页内的 agent 控制器显式触发。 */
    fun renderGraphArtifact(project: String, kind: GraphKind) {
        goRoute(kind.route, project)
    }

    /**
     * 图谱渲染的统一口径——详情页入口与图谱页自身（深链直达、页内刷新）共用，不各写一套。
     * [allowForce] = 这次是「真的在出图」（首开/刷新）：代码图谱的热力图以置信度快照为数据源，
     * 先出快照再渲染；[userRefresh] = 用户点了「刷新」——架构图的手动重建入口（引擎 2026-11-28 起
     * 源码变动不再自动重建，见引擎 AGENTS.md 不变量 163）；每个仓库每会话首次强制重绘一次
     * （旧的纯结构产物不 --force 会被一直复用）。
     * false = 先秒出缓存产物后的后台核验，只问引擎「还新鲜吗」（复用就不重载，画面不闪）。
     * 快照生成失败不堵路（仍出结构图），但写进结果行说出来——否则用户以为这个仓库没有热点。
     * 渲染回执说「置信度快照过期」（源码变了、索引被重建，引擎不再把旧快照叠上去）时补生成一次再重绘：
     * 否则这一页没有热力图，而本会话已经强制重绘过、刷新按钮也不会再生成快照。
     * 返回引擎原始输出。
     */
    suspend fun renderGraph(
        kind: GraphKind,
        project: String,
        allowForce: Boolean,
        userRefresh: Boolean = false,
        confidenceEvaluation: Boolean = true,
    ): String {
        var confNote: String? = null
        val useConfidence = kind == GraphKind.INDEX && confidenceEvaluation
        val force = graphShouldForce(kind, project, allowForce, userRefresh, graphForcedThisSession)
        if (force && useConfidence) {
            confNote = confidenceGenNote(project)
        }
        var text = engine.renderGraph(kind.cliKind, project, withConfidence = useConfidence, force = force)
        // 补生成失败就留着过期回执（结构图照常可看），原因写进结果行——不吞
        if (useConfidence && needsConfidenceRefresh(kind, text)) {
            confNote = confidenceGenNote(project)
            if (confNote == null) {
                text = engine.renderGraph(kind.cliKind, project, withConfidence = true, force = true)
            }
        }
        // 后台核验不改写结果行（别把上一条写操作的结果冲掉）；真的出图时这条就是最新结果
        if (allowForce || confNote != null) {
            _lastResult.value = confNote?.let { L10n.t("cmp.graph.confSkipped", it) }
        }
        return text
    }

    /** confidence gen：成功返回 null，失败返回原因；协程取消原样抛出（那不是失败，是调用方不要了）。 */
    private suspend fun confidenceGenNote(project: String): String? = try {
        engine.confidenceGen(project)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.javaClass.simpleName
    }

    /** 本次会话里已经强制重绘过图谱的仓库（见 [renderGraph] 的 force 说明）。 */
    private val graphForcedThisSession = HashSet<String>()

    private val _detail = MutableStateFlow<StatusEnvelope?>(null) // status <name> 单项目信封
    val detail: StateFlow<StatusEnvelope?> = _detail.asStateFlow()
    private val _detailState = MutableStateFlow<LoadState>(LoadState.Loading)
    val detailState: StateFlow<LoadState> = _detailState.asStateFlow()

    private val _docs = MutableStateFlow<DocsPayload?>(null)
    val docs: StateFlow<DocsPayload?> = _docs.asStateFlow()

    // ── v0.5 Git Tree 数据源（只读 git log --json；失败如实留给子组件展示）──
    private val _gitLog = MutableStateFlow<GitLogPayload?>(null)
    val gitLog: StateFlow<GitLogPayload?> = _gitLog.asStateFlow()
    private val _gitLogState = MutableStateFlow<LoadState>(LoadState.Loading)
    val gitLogState: StateFlow<LoadState> = _gitLogState.asStateFlow()
    private val gitLogRequest = java.util.concurrent.atomic.AtomicInteger(0)
    private var gitLogProject: String? = null

    /** 拉取当前仓库的结构化提交历史；同一仓库已加载则不重复打引擎，切换仓库时序号防陈旧覆盖。 */
    fun loadGitLog(name: String, limit: Int = 50, force: Boolean = false) {
        if (!force && gitLogProject == name && _gitLogState.value is LoadState.Loaded && _gitLog.value?.project == name) return
        val req = gitLogRequest.incrementAndGet()
        gitLogProject = name
        _gitLogState.value = LoadState.Loading
        _gitLog.value = null
        scope.launch {
            try {
                val got = engine.gitLog(name, limit)
                if (req == gitLogRequest.get()) {
                    _gitLog.value = got
                    _gitLogState.value = LoadState.Loaded
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (req == gitLogRequest.get()) {
                    _gitLogState.value = LoadState.Failed(e.message ?: L10n.t("cmp.err.engineCall"))
                }
            }
        }
    }

    /** 写操作结果一行（「写操作必须留结果」纪律）；null = 无。 */
    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult.asStateFlow()
    private val _lastUpdate = MutableStateFlow<UpdateReceipt?>(null)
    val lastUpdate: StateFlow<UpdateReceipt?> = _lastUpdate.asStateFlow()
    private val _busyAction = MutableStateFlow(false)
    val busyAction: StateFlow<Boolean> = _busyAction.asStateFlow()

    fun goRoute(r: Route, project: String? = null) {
        // 图谱页没有仓库就没有主体：没点名时落列表里的第一个（深链 --section graph 不带 --project），
        // 一个项目都没有时留给页面自己的空态如实说
        var target = project
        if ((r == Route.GRAPH || r == Route.ARCH) && target.isNullOrBlank()) {
            target = _status.value?.projects?.firstOrNull { it.isReadable }?.name ?: _status.value?.projects?.firstOrNull()?.name
        }
        if (r.isRepoScoped() && target != null) {
            // 项目列表已到且不含该名 = 真不存在（mac Router 守卫对位）；
            // 列表还没到时不能判「不存在」——不知道 ≠ 没有，那会废掉深链
            val env = _status.value
            if (env != null && env.projects.none { it.name == target }) {
                _lastError.value = L10n.t("cmp.route.noProject", target)
                _route.value = Route.DASHBOARD
                _selectedProject.value = null
                return
            }
        }
        _route.value = r
        _selectedProject.value = target
        if (r == Route.PROJECT && target != null) loadDetail(target)
    }

    /** 详情请求序号：快速连点两个项目时，慢的后到不得覆盖先到的（否则标题是 B、内容是 A）。 */
    private val detailRequest = java.util.concurrent.atomic.AtomicInteger(0)

    /** 单项目详情：status <n>（含内嵌进度日志）→ docs（增强源，失败不短路）。 */
    fun loadDetail(name: String) {
        val req = detailRequest.incrementAndGet()
        // Loading 必须先于清空：否则快速切项目会短暂出现 Loaded + null 的假「无数据」态。
        _detailState.value = LoadState.Loading
        // 先清掉上一个项目的内容，别让 A 的卡片挂在 B 的标题下
        _detail.value = null
        _docs.value = null
        scope.launch {
            try {
                val got = engine.status(name)
                if (req == detailRequest.get()) {
                    _detail.value = got
                    _detailState.value = LoadState.Loaded
                }
            } catch (e: Exception) {
                if (req == detailRequest.get()) _detailState.value = LoadState.Failed(e.message ?: L10n.t("cmp.err.detailRead"))
            }
            // docs 是增强源：失败不短路详情页（托管文档卡按「未披露」如实显示）
            try {
                val got = engine.docs(name)
                if (req == detailRequest.get()) _docs.value = got
            } catch (_: Exception) {
                if (req == detailRequest.get()) _docs.value = null
            }
        }
    }

    // ── 确认框（破坏动作的唯一红门；窗口级模态）──
    //
    // 【为什么挂在 model 上】原来确认框是里程碑页里的页面级状态：遮罩只盖得住内容区，侧栏、工作条、
    // 菜单条照样能点——「确认删除」开着的时候还能顺手点一次「深更新」。挂在 model 上由 App 根渲染
    // （ui/ConfirmDialog.kt 的 ConfirmHost）：遮罩盖整窗，弹窗是模态窗口（Esc 关、关后焦点回原处）。
    // 请求带自己的回调，回答只走 resolveConfirm：确认 = 先清请求再执行回调
    // （回调里若再弹新的确认，不会被这一下误清）。
    private val _confirm = MutableStateFlow<ConfirmRequest?>(null)
    val confirm: StateFlow<ConfirmRequest?> = _confirm.asStateFlow()

    fun askConfirm(request: ConfirmRequest) {
        _confirm.value = request
    }

    /** 回答当前的请求：[answer] 为 true 才执行它的 onConfirm；没有待答的请求 = 什么都不做。 */
    fun resolveConfirm(answer: Boolean) {
        val r = _confirm.value ?: return
        _confirm.value = null
        if (answer) r.onConfirm()
    }

    /** 关掉页面顶部的反馈条（写操作结果 / 错误）。 */
    fun dismissFeedback() {
        _lastResult.value = null
        _lastError.value = null
    }

    /** 有更新进程在跑才允许「停止更新」（mac canStopUpdate 对位）。 */
    val canStopUpdate: Boolean get() = canopy.engine.EngineLocator.runningUpdateCount() > 0

    private suspend fun <T> withAction(
        label: String,
        successOf: (T) -> String? = { null },
        block: suspend () -> T,
    ): T? {
        // busy 时不许静默吞掉（用户点了没反应 = 不知道为什么）
        if (_busyAction.value) {
            _lastResult.value = L10n.t("cmp.action.busySkipped", label)
            return null
        }
        _busyAction.value = true
        try {
            val r = block()
            // 动作自己算好的结果行优先（「文档 N 处变更」原来被丢，只剩一个 ✓）
            _lastResult.value = successOf(r) ?: "$label ✓"
            refreshAll()
            // 正在看某个项目详情时，写操作之后要把详情重读一遍——否则脉搏/改动构成/日志
            // 还是操作前的数字，用户看到的是「点了没效果」
            if (_route.value == Route.PROJECT) _selectedProject.value?.let { loadDetail(it) }
            return r
        } catch (e: EngineStoppedException) {
            _lastResult.value = L10n.t("cmp.update.stopped", label)
            return null
        } catch (e: Exception) {
            _lastResult.value = "$label ✗ ${e.message}"
            return null
        } finally {
            _busyAction.value = false
        }
    }

    // ── C9 里程碑 CRUD（结果行按回执如实：建没建 / 生效没生效）──

    fun milestoneAdd(project: String, name: String, tag: String?, date: String?, desc: String?) {
        scope.launch {
            withAction(L10n.t("cmp.action.msAdd", name), successOf = { r ->
                if (r.created) L10n.t("cmp.ms.added", name) else L10n.t("cmp.ms.existed", name)
            }) { engine.milestoneAdd(project, name, tag, date, desc) }
        }
    }

    fun milestoneAction(project: String, name: String, action: String) {
        scope.launch {
            withAction(L10n.t("cmp.action.msActionLabel", name), successOf = { r -> msActionOutcome(r) }) {
                engine.milestoneAction(project, name, action)
            }
        }
    }

    fun milestoneRemove(project: String, name: String) {
        scope.launch {
            withAction(L10n.t("cmp.action.msRemove", name), successOf = { r ->
                if (r.removed) L10n.t("cmp.ms.removed", name) else L10n.t("cmp.ms.notRemoved", name)
            }) { engine.milestoneRemove(project, name) }
        }
    }

    // ── 项目群管理：扫描 / 添加（空态 CTA 与引擎 scan/add 的接线；结果如实披露）──

    /**
     * 扫描单（mac ScanSheet + PanelView.swift:92-94 sheet 挂点对位）：
     * 逐项目结论 = 客户端对照「扫描前在册路径集」推导（引擎 payload 只有聚合数
     * added/existing——candidates 不带归属标记，真机实测锚定，不发明）；聚合行
     * 仍以引擎口径为准，两处计数若分叉以聚合行兜底披露。
     */
    data class ScanOutcome(
        val root: String,
        val depth: Int,
        /** 逐项目行（新增 / 已在册）；引擎没跑成时为空。 */
        val rows: List<ScanRow>,
        /** 引擎口径聚合行（含覆盖度披露与「没有 git 仓库」的成立判定）。 */
        val aggregate: String,
        /** 表单级失败（引擎没跑成 / 输出不可解析）：有值时 rows/aggregate 不可信。 */
        val error: String? = null,
    )

    private val _scanOutcome = MutableStateFlow<ScanOutcome?>(null)
    val scanOutcome: StateFlow<ScanOutcome?> = _scanOutcome.asStateFlow()

    fun scanProjects(root: String, depth: Int) {
        scope.launch {
            if (_busyAction.value) return@launch
            _busyAction.value = true
            try {
                // 在册集快照必须在引擎跑之前取——scan 边跑边注册，跑完再取就全是「已在册」
                val before = _status.value?.projects?.map { it.path.trimEnd('/') }?.toSet() ?: emptySet()
                val r = engine.scan(root, depth)
                val outcome = ScanOutcome(
                    root = root,
                    depth = depth,
                    rows = scanRows(r.candidates, before),
                    aggregate = scanAggregateLine(r),
                )
                _scanOutcome.value = outcome
                _lastResult.value = outcome.aggregate
                refreshAll()
            } catch (e: Exception) {
                _scanOutcome.value = ScanOutcome(root, depth, emptyList(), "", e.message ?: L10n.t("cmp.action.scanFail"))
                _lastResult.value = L10n.t("cmp.action.scanFailWith", root, e.message ?: L10n.t("cmp.action.scanFail"))
            } finally {
                _busyAction.value = false
            }
        }
    }

    fun addProjectPath(path: String, name: String?) {
        scope.launch {
            withAction(L10n.t("cmp.action.addProject", path)) {
                val r = engine.addProject(path, name)
                L10n.t("cmp.action.addProjectDone", r.name.ifBlank { path })
            }
        }
    }

    /** 只移除项目注册项；磁盘仓库不动。若正在看该仓库，先回到仪表盘再刷新，避免重读已删除项目。 */
    fun removeProject(name: String) {
        scope.launch {
            withAction(L10n.t("cmp.action.removeProject", name), successOf = { r ->
                L10n.t("cmp.repo.removed", r.name.ifBlank { name })
            }) {
                val r = engine.removeProject(name)
                if (_selectedProject.value == name && _route.value.isRepoScoped()) {
                    _selectedProject.value = null
                    _route.value = Route.DASHBOARD
                }
                r
            }
        }
    }

    // ── 扫描单开合（mac .sheet(showScan) 对位；值 = 初始模式：true 单个添加 / false 批量扫描）──
    private val _scanSheet = MutableStateFlow<Boolean?>(null)
    val scanSheet: StateFlow<Boolean?> = _scanSheet.asStateFlow()

    fun openScanSheet(single: Boolean) {
        _scanSheet.value = single
    }

    fun closeScanSheet() {
        _scanSheet.value = null
    }

    // ── C8 git 白名单六操作 ──
    //
    // 【本批修正】原实现把「git $op $project ✓」写进 lastResult 就完了——引擎回执里的
    // ok=false（如 commit 撞上干净工作区、push 撞上远端拒绝）也被标成 ✓，output 一字不出。
    // 对位 mac CommitSheetView 的结果反馈口径：成败与原因留在用户正盯着的提交区，
    // 失败不弹走。feedback 流给 GitCard 就地渲染；lastResult 仍留一行页头摘要。
    data class GitFeedback(
        val op: String,
        val project: String,
        val ok: Boolean,
        val text: String,
        /** 提交操作的信息（仅 commit 带；失败/其它为空）。 */
        val message: String? = null,
        /** 提交带的勾选集（仅 commit）：失败重试要原样重放同一条命令行。 */
        val paths: List<String> = emptyList(),
        /** 完成时刻（毫秒），操作记录按它排序。 */
        val at: Long = System.currentTimeMillis(),
    )

    private val _gitFeedback = MutableStateFlow<GitFeedback?>(null)
    val gitFeedback: StateFlow<GitFeedback?> = _gitFeedback.asStateFlow()

    /**
     * 面板级 git 操作（白名单）。[paths] 非空 = 选文件提交（只对 commit 有意义）：经引擎 `--paths a,b` 只暂存并提交
     * 勾选的路径；勾选里有文件名带英文逗号的，CLI 表达不出来，就地报清楚而不是让引擎去撞（回执留在发起的那张单里）。
     */
    fun gitOp(op: String, project: String, message: String? = null, paths: List<String> = emptyList()) {
        scope.launch {
            // busy 时不许静默吞掉（与 withAction 同一条纪律：用户点了没反应 = 不知道为什么）
            if (_busyAction.value) {
                _lastResult.value = L10n.t("cmp.action.busySkipped", "git $op $project")
                return@launch
            }
            _busyAction.value = true
            _gitFeedback.value = null
            try {
                val bad = gitOpPathsProblem(paths)
                if (bad != null) {
                    _gitFeedback.value = GitFeedback(op, project, false, L10n.t("cmp.commit.commaInPath", bad), message, paths, System.currentTimeMillis())
                    _lastResult.value = "git $op $project ✗ ${L10n.t("cmp.commit.commaInPath", bad)}"
                    return@launch
                }
                val r = engine.gitOp(op, project, message, paths)
                _gitFeedback.value = GitFeedback(op, project, r.ok, r.output, message, paths, System.currentTimeMillis())
                // 失败时反馈条带引擎的原话（结构化回执的 output）；引擎没给才退回那句通用话
                _lastResult.value = "git $op $project " + if (r.ok) "✓" else "✗ " + r.output.trim().lineSequence().firstOrNull { it.isNotBlank() }?.take(120)?.let { "（$it）" } ?: L10n.t("cmp.action.gitOkFalse")
                refreshAll()
            } catch (e: Exception) {
                _gitFeedback.value = GitFeedback(op, project, false, e.message ?: L10n.t("cmp.err.engineCall"), message, paths, System.currentTimeMillis())
                _lastResult.value = "git $op $project ✗ ${e.message}"
            } finally {
                _busyAction.value = false
            }
        }
    }

    // ── C4 更新（浅/深；单项目/全项目）──

    private suspend fun deepUpdateWithAgent(project: String, operationId: String): UpdateReceipt {
        val plan = engine.deepPlan(project)
        val saved = ConfStore.readAi()
        val key = withContext(Dispatchers.IO) { SecretStore.loadKey(SecretStore.keyIdentity(saved)) } ?: ""
        val cfg = AIConfig(saved.providerID, saved.model, saved.baseURL, key, saved.apiFormat, saved.customEndpoint)
        val agents = withContext(Dispatchers.IO) { discoverSystemAgents().agents }
        val backend = UiAgentBackend.create(engineBin, cfg, agents)
        try {
            val prompt = deepUpdateAgentPrompt(plan)
            val result = backend.runTyped(
                AgentTask(
                    prompt = prompt,
                    system = "只依据引擎事实生成文档区域计划；不修改文件、不执行写操作。",
                    target = project,
                    allowedTools = setOf(
                        "get_group_context", "get_project_context", "get_project_docs", "get_journal",
                        "get_milestones", "index_overview", "index_query", "index_search", "index_grep",
                        "index_refs", "index_impact", "index_outline", "dendro_query", "arch_query",
                    ),
                ),
                AiEventSink { aiOperations.record(operationId, it) },
            )
            if (!result.ok) throw IllegalStateException(result.error ?: "agent 执行失败")
            val planJson = extractJsonObject(result.text)
                ?: throw IllegalStateException("AI 未返回文档区域计划 JSON")
            return engine.deepApply(project, planJson)
        } finally {
            backend.close()
        }
    }

    private suspend fun deepUpdateWithFallback(project: String): Pair<UpdateReceipt, String?> {
        val operationId = aiOperations.begin(AiOperationKind.DEEP_UPDATE, project, "深度更新 · $project")
        return try {
            val receipt = deepUpdateWithAgent(project, operationId)
            aiOperations.finish(operationId, AiOperationStatus.SUCCEEDED, "文档计划已由引擎应用")
            receipt to null
        } catch (e: CancellationException) {
            aiOperations.finish(operationId, AiOperationStatus.CANCELLED, "深度更新已取消")
            throw e
        } catch (e: Exception) {
            val note = "AI 不可用，已使用规则同步：${e.message}"
            try {
                val receipt = engine.update(project, deep = true)
                // 规则同步回了一份 ok=false 的回执（引擎不靠异常说失败，退出码 1 + 回执一起给）：按失败走，原因取 pull.output
                if (!receipt.ok) throw EngineException(updateFailureReason(receipt))
                aiOperations.finish(operationId, AiOperationStatus.DEGRADED, note)
                receipt to note
            } catch (fallbackError: Exception) {
                aiOperations.finish(operationId, AiOperationStatus.FAILED, "规则同步也失败：${fallbackError.message}")
                throw fallbackError
            }
        }
    }

    private suspend fun deepUpdateAllWithFallback(): MultiResults {
        val projects = _status.value?.projects.orEmpty()
        val results = ArrayList<JsonElement>()
        var failed = 0
        for (p in projects) {
            try {
                val (receipt, _) = deepUpdateWithFallback(p.name)
                results.add(contractJson.encodeToJsonElement(UpdateReceipt.serializer(), receipt))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += 1
                results.add(
                    JsonObject(
                        mapOf(
                            "code" to JsonPrimitive("UPDATE_FAILED"),
                            "message" to JsonPrimitive("${p.name} 深度更新失败：${e.message}"),
                        ),
                    ),
                )
            }
        }
        return MultiResults(results, projects.size.toLong(), failed.toLong(), (projects.size - failed).toLong())
    }

    fun updateProject(name: String, deep: Boolean) {
        scope.launch {
            val word = L10n.t(if (deep) "update.deepWord" else "update.shallowWord")
            withAction("$word $name", successOf = { it }) {
                val (r, note) = if (deep) deepUpdateWithFallback(name) else engine.update(name, deep = false) to null
                _lastUpdate.value = r
                // ok=false 的回执也是回执（行里有重试区），但结果行不能报成「文档 0 处变更」——那看着像成功
                if (!r.ok) throw EngineException(updateFailureReason(r))
                val text = L10n.t("cmp.update.doneDocs", word, name, r.docs.count { it.changed || it.created })
                if (note == null) text else "$text；$note"
            }
        }
    }

    fun updateAll(deep: Boolean) {
        scope.launch {
            val word = L10n.t(if (deep) "update.deepWord" else "update.shallowWord")
            withAction(L10n.t("cmp.update.allLabel", word)) {
                val r = if (deep) deepUpdateAllWithFallback() else engine.updateAll(deep = false)
                val ok = decodeUpdateOutcomes(r).count { it is UpdateOutcome.Success }
                L10n.t("cmp.update.allDone", word, ok, r.results.size)
            }
        }
    }

    // ── 提交单开合（mac CommitSheetView 的 sheet 挂点对位；值 = 项目名）──
    // 打开即重读详情（mac .task { await load() } 对位：sheet 里的清单不许用页面上的旧数据）。
    private val _commitSheet = MutableStateFlow<String?>(null)
    val commitSheet: StateFlow<String?> = _commitSheet.asStateFlow()

    fun openCommitSheet(project: String) {
        _commitSheet.value = project
        loadDetail(project)
    }

    fun closeCommitSheet() {
        _commitSheet.value = null
    }

    // ── 全量更新：告知式确认 + 结果面板（mac pendingBulkUpdate / agentBulkResult 对位）──
    //
    // 浅更新仍由引擎单发批量命令提效；深更新逐仓库走 agent 文档计划 → 引擎 apply，失败项目
    // 留在 results[] 里并带原因。AI 不可用逐项回退规则同步，不静默、不伪造 AI 简报。
    private val _pendingBulk = MutableStateFlow<Boolean?>(null) // true=深轨；null=没在等确认
    val pendingBulk: StateFlow<Boolean?> = _pendingBulk.asStateFlow()

    private val _bulkReport = MutableStateFlow<BulkReport?>(null)
    val bulkReport: StateFlow<BulkReport?> = _bulkReport.asStateFlow()

    /** 仪表盘筛选（时间跨度 + 提交类型；mac model.dashFilter 对位）：切页不丢。 */
    var dashFilter by mutableStateOf(DashFilter())

    /**
     * 双轨动作 / 重新索引的统一入口（mac Model.runUpdate 对位）：
     * 范围 = 单项目 → 直接跑（用户正盯着那个仓库，按钮上的范围文案就是确认）；
     * 范围 = 全部 → 先弹告知式确认。仪表盘「重新索引」原来直接调 updateAll，绕过了确认。
     */
    fun runUpdate(deep: Boolean) {
        // 「更新动作打在谁身上」用 updateScope（mac 同款：与范围选择器的 choice 是两个公式）
        val scoped = WorkBarScope.updateScope(_route.value, _selectedProject.value)
        if (scoped != null) updateProject(scoped, deep) else requestBulkUpdate(deep)
    }

    /** 双轨按钮「· 全部」范围先弹告知式确认（不直接跑——批量更新会改写多个仓库的托管区域）。 */
    fun requestBulkUpdate(deep: Boolean) {
        if (_busyAction.value) return
        _pendingBulk.value = deep
    }

    fun cancelBulkUpdate() {
        _pendingBulk.value = null
    }

    /**
     * 画布 NOTE 的项目说明：后台跑一次只读 Agent 任务，结果只写入 AI 操作日志（操作记录/执行记录
     * 自动出现行与卡片），不打开任何助手弹窗——与画布「展开不弹窗」口径一致。
     */
    fun runBrief(project: String, focus: List<String> = emptyList()) {
        scope.launch {
            if (_busyAction.value) {
                _lastResult.value = L10n.t("cmp.action.busySkipped", L10n.t("cmp.d4.canvas.brief"))
                return@launch
            }
            _busyAction.value = true
            val operationId = aiOperations.begin(AiOperationKind.AGENT, project, L10n.t("cmp.d4.canvas.briefTitle", project))
            try {
                val saved = ConfStore.readAi()
                val key = withContext(Dispatchers.IO) { SecretStore.loadKey(SecretStore.keyIdentity(saved)) } ?: ""
                val cfg = AIConfig(saved.providerID, saved.model, saved.baseURL, key, saved.apiFormat, saved.customEndpoint)
                val agents = withContext(Dispatchers.IO) { discoverSystemAgents().agents }
                val backend = UiAgentBackend.create(engineBin, cfg, agents)
                try {
                    val prompt = briefTask(project) + if (focus.isNotEmpty()) "\n关注点：" + focus.joinToString("、") else ""
                    val result = backend.runTyped(
                        AgentTask(
                            prompt = prompt,
                            system = "只依据引擎事实生成项目说明；不修改文件、不执行写操作。",
                            target = project,
                            allowedTools = setOf(
                                "get_group_context", "get_project_context", "get_project_docs", "get_journal",
                                "get_milestones", "index_overview", "arch_query",
                            ),
                        ),
                        AiEventSink { aiOperations.record(operationId, it) },
                    )
                    if (result.ok) {
                        aiOperations.finish(operationId, AiOperationStatus.SUCCEEDED, result.text.take(400))
                        _lastResult.value = L10n.t("cmp.d4.canvas.briefDone", project)
                    } else {
                        val err = result.error ?: "agent 执行失败"
                        aiOperations.finish(operationId, AiOperationStatus.FAILED, err)
                        _lastResult.value = L10n.t("cmp.d4.canvas.briefFailed", err)
                    }
                } finally {
                    backend.close()
                }
            } catch (e: CancellationException) {
                aiOperations.finish(operationId, AiOperationStatus.CANCELLED, L10n.t("cmp.d4.canvas.briefCancelled"))
                throw e
            } catch (e: Exception) {
                val err = e.message ?: "?"
                aiOperations.finish(operationId, AiOperationStatus.FAILED, "项目说明失败：$err")
                _lastResult.value = L10n.t("cmp.d4.canvas.briefFailed", err)
            } finally {
                _busyAction.value = false
            }
        }
    }

    /**
     * 停止更新（mac 菜单栏「停止更新」+ StopDecision 对位）：只终止 update/deep 的引擎子进程本体，
     * 不碰并行的读取/扫描/图谱渲染；先 SIGTERM 再强杀。被停的那次更新报「已停止」，不报失败。
     */
    fun stopUpdate() {
        // terminateUpdates 最多阻塞 2 秒：放到协程里，别卡界面线程
        scope.launch {
        val n = canopy.engine.EngineLocator.terminateUpdates()
        _lastResult.value = when {
            n == 1 -> L10n.t("cmp.stop.one")
            n > 1 -> L10n.t("cmp.stop.many", n)
            else -> L10n.t("cmp.stop.already", _status.value?.projects?.size ?: 0)
        }
        }
    }

    fun closeBulkResult() {
        _bulkReport.value = null
    }

    /** 确认框「全部更新」按下后的执行（mac CambiumApp.swift:336-344 对位：跑完把 report 交给面板）。 */
    fun confirmBulkUpdate(deep: Boolean) {
        _pendingBulk.value = null
        scope.launch {
            if (_busyAction.value) return@launch
            _busyAction.value = true
            try {
                // 名单在**发起时**取（mac updateAll 同款纪律：界面那份是上次加载的，
                // 注册表可能被别的进程改过；attempted 用于结果面板的覆盖度核对）
                val attempted = _status.value?.projects?.size ?: 0
                val r = if (deep) deepUpdateAllWithFallback() else engine.updateAll(false)
                val report = BulkReport.of(deep, attempted, r)
                _bulkReport.value = report
                _lastResult.value = report.headLine()
                refreshAll()
            } catch (e: Exception) {
                // 整发失败：引擎一个仓库的回执都没给，结果面板无从摊起——
                // 不开空面板，失败原因留页头反馈行（如实：什么都没跑成）
                _lastResult.value = if (e is EngineStoppedException) {
                    L10n.t("cmp.update.stoppedAll", L10n.t(if (deep) "update.deepWord" else "update.shallowWord"))
                } else {
                    L10n.t("cmp.update.allFailed", L10n.t(if (deep) "update.deepWord" else "update.shallowWord"), e.message ?: L10n.t("cmp.err.engineCall"))
                }
            } finally {
                _busyAction.value = false
            }
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ── 定时更新（mac AIIntegration.swift:119-173 setAutoUpdate / restartAutoTimer /
    //    runScheduledUpdate 对位）──
    //
    // 【与 mac 的差异，如实标注】mac 面板关了菜单栏进程还在，Timer 是常驻的；
    // CMP 无守护进程——定时器是本进程协程，应用存活期生效、退出即停，
    // 重启后 init 按配置重建（「重启后按配置恢复」）。mac 的系统通知 + AI 简报推送
    // CMP 未接（无通知通道消费方）：结果写进页头操作反馈行（lastResult），如实降级。
    private var autoTimerJob: Job? = null

    init { restartAutoTimer() }

    /** 当前配置（settings.conf 的 update.* 节；设置页「自动化」tab 读它）。 */
    fun autoUpdateSettings(): AutoUpdateSettings = ConfStore.readAuto()

    /**
     * 改配置 = 写 conf + 立即重启定时器（对位 mac setAutoUpdate「改完立即生效」，
     * 此设置不走草稿/保存流）。写失败如实回传给界面。
     */
    fun setAutoUpdate(cfg: AutoUpdateSettings): String? {
        val err = ConfStore.writeAuto(cfg)
        if (err == null) restartAutoTimer()
        return err
    }

    /**
     * （重）建定时器。必须先收掉旧的——否则每次调用都多挂一个周期协程
     * （mac 原话：面板开关 N 次 ⇒ N 个幽灵 timer）。hours ≤ 0 = 关闭，不挂。
     * 首轮延迟 10 分钟：避免「刚打开应用就全量更新」（mac firstRunTimer 600s 同款纪律）。
     */
    fun restartAutoTimer() {
        autoTimerJob?.cancel()
        autoTimerJob = null
        val cfg = ConfStore.readAuto()
        if (cfg.hours <= 0) return
        autoTimerJob = scope.launch {
            delay(600_000L)
            while (isActive) {
                runScheduledUpdate(cfg.deep)
                delay(cfg.hours * 3_600_000L)
            }
        }
    }

    /** 周期到点的那次更新（对位 mac runScheduledUpdate：busy 时不叠加，失败不静默）。 */
    private suspend fun runScheduledUpdate(deep: Boolean) {
        if (_busyAction.value || _refreshing.value) return
        val track = L10n.t(if (deep) "bulk.deepWord" else "bulk.shallowWord")
        // 必须过 busy 闸门：原来直接调引擎不置 busy，跑的十几分钟里界面显示「空闲」、
        // 更新按钮可点，用户能再发起一次并写同一批托管文档
        _busyAction.value = true
        try {
            val r = if (deep) deepUpdateAllWithFallback() else engine.updateAll(false)
            val ok = decodeUpdateOutcomes(r).count { it is UpdateOutcome.Success }
            _lastResult.value = L10n.t("cmp.update.schedDone", track, ok, r.results.size)
        } catch (e: EngineStoppedException) {
            _lastResult.value = L10n.t("cmp.update.stoppedAll", track)
        } catch (e: Exception) {
            _lastResult.value = L10n.t("cmp.update.schedFailed", track, e.message)
        } finally {
            _busyAction.value = false
        }
        refreshAll()
    }

    private var pollJob: Job? = null

    private val refreshQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * refreshAll：status → dashboard → milestones（失败不短路后续——尽力而为，逐源披露）。
     * 刷新进行中又来一次（写操作之后的刷新撞上 5 分钟轮询）要**合并**而不是丢弃——
     * 丢弃会让界面停在旧数据直到下次轮询。
     */
    fun refreshAll() {
        if (!refreshQueued.compareAndSet(false, true)) return // 已有刷新在排队/进行：合并
        scope.launch {
            do {
                refreshQueued.set(false)
                _refreshing.value = true
                try {
                    try {
                        _status.value = engine.status()
                        _statusState.value = LoadState.Loaded
                        // 刷新时间戳只在 status 成功时记（mac Model.swift:485-492：status 失败
                        // 提前 return、不更新 lastRefreshed——「读不出来」不算「刷新过」）
                        _lastRefreshed.value = java.time.LocalDateTime.now()
                        // 一次瞬时读取失败不该永远挂着（mac Model.swift:475：成功即清）
                        _lastError.value = null
                    } catch (e: Exception) {
                        _statusState.value = LoadState.Failed(e.message ?: L10n.t("cmp.err.statusRead"))
                        _lastError.value = e.message
                    }
                    try {
                        _dashboard.value = engine.dashboard()
                        _dashState.value = LoadState.Loaded
                    } catch (e: Exception) {
                        _dashState.value = LoadState.Failed(e.message ?: L10n.t("cmp.err.dashRead"))
                    }
                    try {
                        _milestones.value = engine.milestoneList()
                        _msState.value = LoadState.Loaded
                    } catch (e: Exception) {
                        _msState.value = LoadState.Failed(e.message ?: L10n.t("cmp.err.msRead"))
                    }
                    // 提交速度排在最后：它每个仓库跑一次 git log，别挡住前面三份；失败只影响这一张卡
                    try {
                        _velocity.value = engine.velocity()
                        _velocityState.value = LoadState.Loaded
                    } catch (e: Exception) {
                        _velocityState.value = LoadState.Failed(e.message ?: L10n.t("cmp.d4.velocity.failedGeneric"))
                    }
                } finally {
                    _refreshing.value = false
                }
            } while (refreshQueued.getAndSet(false))
        }
    }

    /** C2 周期轮询（默认 5 分钟，与 mac/BUI 一致）。 */
    fun startPolling(periodMs: Long = 300_000) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delay(periodMs)
                refreshAll()
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        autoTimerJob?.cancel()
        scope.cancel()
    }
}

/** 仓库级页面：详情 + 跟仓库走的图谱两页。页面主体就是选中的那个仓库——侧栏高亮它、
 *  更新范围收敛到它、换仓库即换页。 */
fun AppModel.Route.isRepoScoped(): Boolean =
    this == AppModel.Route.PROJECT || this == AppModel.Route.GRAPH || this == AppModel.Route.ARCH

/**
 * 一键说明任务串（纯函数，判据见 BriefTaskTest）。口径逐句对位 mac 基准，不发明问题：
 * - project = null（或空白，defensive）→ 项目群说明：mac GroupBriefButton 的固定问题
 *   （AIIntegration.swift:439，target .group）；
 * - project = 名称 → 单项目说明：mac AgentCore.projectBrief 的四段式问题
 *   （AgentCore.swift:469-476，target .project(name)）。
 */
fun briefTask(project: String?): String =
    if (project.isNullOrBlank()) {
        // mac 基准单行问题，字句保持一致
        "生成一份项目群说明（markdown）：项目构成与定位、各项目一句话现状、需要人处理的事项（未提交/停滞/待合入）、整体建议。400 字以内。"
    } else {
        // mac 基准多行问题（Swift 多行字面量去除缩进后的原文；引号是 ASCII 直引号）
        """
        为项目「${project}」生成一份**项目说明**（markdown），包含：
        1. 一句话定位（结合 README 与代码构成判断它是什么）
        2. 当前状态（分支进度、未提交/未跟踪/stash、最近活跃）
        3. 工程结构要点（语言构成、热点文件）
        4. 风险与建议下一步
        要求：面向"第一次接触这个项目的人"，500 字以内，具体、可执行、不编造。
        """.trimIndent()
    }

/**
 * 里程碑状态操作的结果行（契约 §3.8）。报「实际生效状态」而不是请求的动作：
 * applied=false = 写入被「同名 tag 已存在即自动 done」规则压回——那不是成功，必须说出来。
 * 纯函数，判据直接测（原来拼成「doneed / droped」，且 applied=false 也显示 ✓）。
 */
internal fun msActionOutcome(r: canopy.engine.MilestoneActionReceipt): String {
    val verb = when (r.status) {
        "done" -> L10n.t("cmp.ms.doneOk", r.milestone)
        "dropped" -> L10n.t("cmp.ms.dropOk", r.milestone)
        "open" -> L10n.t("cmp.ms.reopenOk", r.milestone)
        else -> L10n.t("cmp.ms.nowStatus", r.milestone, r.status)
    }
    return if (r.applied) verb else verb + L10n.t("cmp.ms.notApplied", r.requested, r.status)
}
