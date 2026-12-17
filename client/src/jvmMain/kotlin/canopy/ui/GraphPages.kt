// GraphPages.kt —— 图谱两页：代码图谱 / 架构图（mac CodeGraphPage.swift / ArchPage.swift /
// GraphWebView.swift / GraphChrome.swift 的 Compose 对位）。
//
// ⚠️ 用户定稿 2026-10-27（mac 基准同款）：**客户端不再原生绘制**。引擎 `render index` /
// `render arch` 的交互 HTML 产物（零依赖单文件：图谱自带列表/热力图双模式、关系连线、
// 下钻、返回上级、搜索、明暗主题、置信度报告）就是正身，本页用 WebView 直接装载该文件。
// 两份绘制实现必然漂移，HTML 的交互面客户端追不上。
//
// 页面职责收敛为三件事：
//   ① 显式触发 AI agent 按引擎 skill graph playbook 生成（基础 index-only / 可选置信度评估包）；
//   ② 只读探测已有产物并回读版本/治理信号；
//   ③ 把引擎 HTML 产物装进 WebView；已有产物直接复用，没有产物时不静默生成。
//
// 【代码图谱与架构图】两个独立功能。代码图谱可选「置信度评估」= 置信度 + OCR + 补丁；
// 架构图没有该开关。置信度/OCR/补丁不再是独立侧栏页，统一由图谱 agent 工作流承担。
//
// 【页面框架】页头（标题 + 回执胶囊 + 三个按钮）之下整页都是产物：引擎产物在嵌入模式下自己收拢成
// 「命令条 + 画布 + 通栏底条」，布局按它拿到的视口算（按可用区域选列、泳道折行、取景），所以外壳这边
// 要做的只是——给它一个稳定、尽量大的视口（页头高度恒定、底下不压条）、把控件高/圆角/颜色令牌递过去。
//
// 【打开形态】用户定稿 2026-11-25：图谱两页**跟着仓库走**、是专门的页面、不弹窗——
// 路由 Route.GRAPH / Route.ARCH + selectedProject（仓库），入口在各仓库的详情页里。
// （mac 是独立最大化窗口 GraphWindows.open；此处以用户定稿为准，不追 mac。）
// 换仓库即换页；侧栏高亮所属仓库，页头「返回仓库」回详情。
// 【入口接线】详情页只开仓库对应的图谱页；页内先只读探测已有产物，没有产物时由用户显式点
// 「AI 生成」。GraphAgentController 把引擎 playbook 播种给 Koog/系统 agent，完成后回读产物。

package canopy.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// ── 回执/产物路径提取（纯函数；对位 mac CodeGraphPageVM.receipt / extractHTMLPath + 复用判定）──
//
// 输出形状以真机引擎为准（fixtures/render/ 四个文件取自 cambium 真跑）：
//   已重绘：/home/…/render/index.html · 首版（第 0 版）
//     图例注明：无置信度数据（confidence.json 缺席）——本页只呈现结构
//   已复用（产物未变）：/home/…/render/index.html · 首版（第 0 版）
//   已复用持久化渲染（首版（第 0 版））：/home/…/render/arch.html
// 路径黏在全角冒号后**无空格**——mac 的空格分词 + hasPrefix("/") 在此形状会漏提，
// 这里如实适配为「/ 开头、.html 结尾、不含空白」的 token 正则（语义同为绝对路径产物）。

/** 引擎回执的末行（版本/复用判定给用户看；mac receipt 同逻辑：最后一个非空行）。 */
fun receiptLine(text: String): String? =
    text.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }

/** 产物绝对路径：全文第一个「以 / 开头、以 .html 结尾、中间无空白」的片段；没有 = null。 */
fun extractHtmlPath(text: String): String? =
    text.lineSequence()
        .flatMap { HTML_PATH_TOKEN.findAll(it) }
        .firstOrNull()?.value

// '/' 前不能是路径构成字符（字母数字/_/.-）——相对路径 render/index.html 里的 "/index.html"
// 不算产物（绝对路径语义与 mac hasPrefix("/") 一致）；真机输出里路径黏在全角冒号后，天然满足。
private val HTML_PATH_TOKEN = Regex("""(?<![\w/.-])/[^\s]+\.html""")

/** 复用判定（mac text.contains("复用")；引擎 en 语言的 "reused" 同语义一并识别）。 */
fun renderReused(text: String): Boolean =
    text.contains("复用") || text.contains("reused", ignoreCase = true)

/**
 * 置信度快照过期判定：引擎校验过「快照依据的索引版本 ≠ 当前索引版本」就不把旧快照叠上去
 * （旧行为是悄悄叠一张可能错位的热力图），回执里如实写明要先生成快照。
 * 那一句由引擎 `confidenceStaleNote` 唯一构造、CLI 文本与页面图例同一句；中英各认一处稳定锚。
 */
fun renderStaleConfidence(text: String): Boolean =
    text.contains("置信度快照过期") || text.contains("snapshot is stale", ignoreCase = true)

/**
 * 渲染完要不要补生成置信度快照再重绘：只有热力图（INDEX）会过期；架构图不叠加置信度。
 * 过期时这一页没有热力图，而本会话已经强制重绘过、刷新按钮也不会再生成快照——必须自愈。
 */
fun needsConfidenceRefresh(kind: GraphKind, text: String): Boolean =
    kind == GraphKind.INDEX && renderStaleConfidence(text)

/**
 * 要不要强制重建：只有「用户点了刷新」才是手动重建——
 * · 架构图是快照（引擎 2026-11-28 起：源码变动不再自愈重建），点「刷新」是唯一的手动重建入口 → force；
 * · 代码图谱平时靠引擎探针自愈（打开页面即随变动重构），点「刷新」不强推——
 *   但会话内首绘保留一次强制（旧产物可能是纯结构版，不 --force 会被一直复用）。
 * allowForce=false 的后台核验永远不强推。纯函数，判据见 GraphParseTest。
 */
internal fun graphShouldForce(
    kind: GraphKind,
    project: String,
    allowForce: Boolean,
    userRefresh: Boolean,
    forcedThisSession: HashSet<String>,
): Boolean = allowForce && (
    (kind == GraphKind.ARCH && userRefresh) ||
        (kind == GraphKind.INDEX && !userRefresh && forcedThisSession.add(project))
    )

/** 同源产物要不要重载 WebView：非复用（文件真的重写了）或路径变了才重载，否则不闪。 */
fun shouldReloadWebView(reused: Boolean, pathChanged: Boolean): Boolean = !reused || pathChanged

/** 回执里的产物绝对路径：全角或半角冒号后面的 `/…/x.html`（网址不算——它的冒号后面紧跟第二个斜杠）。 */
private val ARTIFACT_PATH_IN_RECEIPT = Regex("""[：:]\s*/(?!/)[^\s]*\.html""")

/**
 * 回执条上给用户看的一行：去掉产物的本机绝对路径——
 * 「已重绘：/home/…/store/p_x/render/index.html · 第 2 版」→「已重绘 · 第 2 版」。
 * 路径是内部位置，摆在状态条上只是一长串挤占宽度的字符；要用它时有去处（页头的「在浏览器中打开」、
 * WebView 没就位时的降级视图）。其余文字原样保留，一个字不改。
 */
fun receiptSummary(text: String): String =
    ARTIFACT_PATH_IN_RECEIPT.replace(text, "").replace(Regex("""\s*·\s*"""), " · ").trim()

// ── 页面模型（mac CodeGraphPageVM / ArchPageVM 的公共骨架；两页只差 kind 的命令与文案）──

/** 回执（mac GraphStatusBar 的 (ok, text) 对位）：渲染结果 / 装载问题 / 缩放核对；显示在页头的胶囊里，null = 不显示。 */
data class GraphReceipt(val ok: Boolean, val text: String)

/** 图谱两页的进程内产物缓存（mac static lastGoodPath 对位）：再次进页先秒出旧图。 */
private val lastGoodPath = mutableMapOf<String, String>()

/** 缓存键的唯一口径（页内 init 与外部记账共用，防两处拼串漂移）。 */
private fun graphCacheKey(kind: GraphKind, project: String): String = "${kind.name}:$project"

/**
 * 进程内缓存记一笔产物路径——详情页入口 render 成功后调用（本批接线）：
 * 随后 openGraph/openArch 打开的页 init 即命中缓存先秒开旧图，
 * 页内后台核验再跑一遍 render，引擎复用判定毫秒级返回且不触发 WebView 重载（不闪）。
 */
fun rememberGraphArtifact(kind: GraphKind, project: String, path: String) {
    lastGoodPath[graphCacheKey(kind, project)] = path
}

@Stable
class GraphPageModel(
    val projectName: String,
    val kind: GraphKind,
    private val model: AppModel,
    private val renderOperation: suspend (Boolean, Boolean, Boolean) -> String = { background, userRefresh, confidenceEvaluation ->
        model.renderGraph(kind, projectName, allowForce = !background, userRefresh = userRefresh, confidenceEvaluation = confidenceEvaluation)
    },
    private val probeOperation: suspend () -> Pair<Boolean, String> = {
        model.engine.renderCheck(kind.cliKind, projectName)
    },
) {
    var rendering by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** WebView 正在展示的产物路径（null = 还没有，显示引导空态）。 */
    var htmlPath by mutableStateOf<String?>(null)
        private set
    /** 重新渲染后路径不变也要刷新 WebView（对位 mac reloadToken）。 */
    var reloadToken by mutableIntStateOf(0)
        private set
    /** 引擎回执（末行）：版本/复用/装载问题给用户看（页头的回执胶囊）。 */
    var status by mutableStateOf<GraphReceipt?>(null)

    private val cacheKey: String get() = graphCacheKey(kind, projectName)
    private val operationMutex = Mutex()
    private var generation = 0

    init {
        htmlPath = lastGoodPath[cacheKey]
    }

    /**
     * render（index --confidence / arch）：复用判定在引擎侧（产物新鲜就只报复用，代价毫秒级）。
     * `background` = 先秒出缓存产物后的后台核验：产物仍是复用就不重载 WebView
     * （重载会闪一下，画面没变就不闪）。
     */
    suspend fun render(background: Boolean, userRefresh: Boolean = false, confidenceEvaluation: Boolean = false) {
        operationMutex.withLock {
            val request = ++generation
            if (!background) {
                rendering = true; error = null
            }
            try {
                val text = renderOperation(background, userRefresh, confidenceEvaluation)
                if (request != generation) return@withLock
                receiptLine(text)?.let { status = GraphReceipt(ok = true, text = it) }
                val p = extractHtmlPath(text)
                if (p != null) {
                    val reused = renderReused(text)
                    val pathChanged = htmlPath != p
                    htmlPath = p
                    lastGoodPath[cacheKey] = p
                    if (shouldReloadWebView(reused, pathChanged)) reloadToken++
                } else {
                    error = text.ifBlank { L10n.t("cmp.err.renderNoPath", kind.cliKind) }
                    status = GraphReceipt(ok = false, text = receiptLine(text) ?: "render failed")
                }
            } catch (e: Exception) {
                if (request == generation) {
                    error = e.message ?: e.javaClass.simpleName
                    status = GraphReceipt(ok = false, text = error!!)
                }
            } finally {
                if (request == generation) rendering = false
            }
        }
    }

    fun clearStatus() {
        status = null
    }

    /** 只探测已有产物，绝不触发生成；AI agent 完成后用这条把产物装载进 WebView。 */
    suspend fun probeExisting() {
        operationMutex.withLock {
            val request = ++generation
            try {
                val (exists, out) = probeOperation()
                if (request != generation) return@withLock
                if (exists) {
                    val path = extractHtmlPath(out)
                    if (path != null) {
                        val changed = htmlPath != path
                        htmlPath = path
                        lastGoodPath[cacheKey] = path
                        if (changed) reloadToken++
                        status = GraphReceipt(ok = true, text = receiptLine(out) ?: path)
                    }
                } else {
                    htmlPath = null
                    status = null
                }
            } catch (e: Exception) {
                if (request == generation) error = e.message ?: e.javaClass.simpleName
            }
        }
    }
}

/** 两页只差这些：CLI 子命令、路由、标题词、副标题（mac L10n 口径）、图标瓦片色与字形。 */
enum class GraphKind(
    val cliKind: String,
    val route: AppModel.Route,
    private val titleKey: String,
    private val subtitleKey: String,
    val tileIcon: FluentIcon,
) {
    INDEX(
        cliKind = "index",
        route = AppModel.Route.GRAPH,
        titleKey = "nav.graph",
        subtitleKey = "cgraph.subtitle",
        tileIcon = FluentIcon.DataHistogram,
    ),
    ARCH(
        cliKind = "arch",
        route = AppModel.Route.ARCH,
        titleKey = "nav.arch",
        subtitleKey = "arch.subtitle",
        tileIcon = FluentIcon.Organization,
    );

    /** 瓦片色随换肤派生，不能像旧枚举字段那样在类加载时冻结。 */
    fun tileBrush(): Brush = when (this) {
        INDEX -> accentBrush()
        ARCH -> deepBrush()
    }

    /** 标题词随取随译（枚举只存键——L10n.t 在调用点求值，换语言即时生效）。 */
    fun titleWord(): String = L10n.t(titleKey)
    fun subtitle(): String = L10n.t(subtitleKey)
}

// ── 页面形态（用户定稿：跟着仓库走的独立页面，不弹窗）──

/** 路由守卫没给出仓库（一个项目都没有）：如实说，不画没有主体的图（由 Main 的页面舞台直接摆）。 */
@Composable
fun GraphNoProject() {
    Box(Modifier.fillMaxSize().padding(Space.xl), contentAlignment = Alignment.Center) {
        Text(L10n.t("cmp.graph.noProject"), style = Type.body.copy(color = Palette.TextSecondary))
    }
}

/**
 * 图谱页本体：跑 `render <kind> <仓库>`（复用或重绘，回执带版本），页头一行回执，整页装引擎的 HTML 产物。
 * 进页即建浏览器、离页即销（页面舞台按路由直接摆它）；进页先秒出已有产物，同时在后台核验一次新鲜度。
 * WebView 在 Linux 上是真实的子窗口——藏不住也留不得，见 Main.PageStage 的说明。
 */
@Composable
internal fun GraphPage(
    model: AppModel,
    kind: GraphKind,
    name: String,
    initialConfidenceEvaluation: Boolean = false,
) {
    val vm = remember(name, kind) { GraphPageModel(name, kind, model) }
    val controller = remember(name, kind) { GraphAgentController(model, kind, name) }
    var confidenceEvaluation by remember(name, kind) { mutableStateOf(initialConfidenceEvaluation) }
    var showAgentPanel by remember(name, kind) { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(vm) {
        NavTrace.mark("graph-enter ${kind.name}")
        // 进页只探测已有产物；没有产物时等用户显式点「AI 生成」，GUI 不静默直出。
        vm.probeExisting()
    }
    fun generate() {
        showAgentPanel = true
        scope.launch {
            controller.generate(confidenceEvaluation)
            if (controller.error == null) vm.probeExisting()
        }
    }
    Column(Modifier.fillMaxSize()) {
        GraphPageHeader(
            kind = kind,
            repo = name,
            rendering = vm.rendering || controller.busy,
            status = vm.status,
            onDismissStatus = { vm.clearStatus() },
            onRefresh = { scope.launch { vm.render(background = false, userRefresh = true, confidenceEvaluation = confidenceEvaluation) } },
            onBack = { model.goRoute(AppModel.Route.PROJECT, name) },
            onOpenExternal = vm.htmlPath?.let { path ->
                {
                    openArtifactExternally(path)?.let { err ->
                        vm.status = GraphReceipt(ok = false, text = err)
                    }
                }
            },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.sm),
        ) {
            if (kind == GraphKind.INDEX) {
                ChoicePill(L10n.t("cmp.graph.modeBasic"), selected = !confidenceEvaluation) { confidenceEvaluation = false }
                ChoicePill(L10n.t("cmp.graph.modeConfidence"), selected = confidenceEvaluation) { confidenceEvaluation = true }
            }
            Spacer(Modifier.weight(1f))
            if (controller.busy) {
                ActionText(L10n.t("agent.stop"), Palette.Amber) { controller.cancel() }
                CircularProgressIndicator(Modifier.size(14.dp), color = Palette.AccentText, strokeWidth = 2.dp)
            } else {
                FluentButton(L10n.t("cmp.graph.aiGenerate"), onClick = { generate() }, container = Palette.Accent)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // 视口大小只由外壳决定：agent 面板浮在画布上，不再插入布局把 WebView 挤小。
            GraphContentArea(Modifier.fillMaxSize(), vm)
            if (showAgentPanel && (controller.busy || controller.error != null || controller.events.isNotEmpty() || controller.lastResult != null)) {
                GlassCard(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = Space.xl)
                        .padding(bottom = Space.md)
                        .heightIn(max = 140.dp),
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(L10n.t("cmp.graph.agentEvents"), style = Type.micro.copy(color = Palette.TextSecondary), modifier = Modifier.weight(1f))
                            ActionText(L10n.t("common.close"), Palette.TextSecondary) { showAgentPanel = false }
                        }
                        controller.events.takeLast(20).forEach { line ->
                            Text(line, style = Type.micro, maxLines = 2)
                        }
                        controller.error?.let { Text(L10n.t("cmp.graph.generateFailed", it), style = Type.micro.copy(color = Palette.AmberText)) }
                        controller.lastResult?.let { MarkdownText(it, style = Type.micro) }
                    }
                }
            }
        }
    }
}

/**
 * 用系统浏览器打开引擎产物（mac GraphHeaderView 的「在浏览器中打开」对位）：独立打开是完整版的图谱
 * （自带页头、技术状态条）。失败时如实返回原因，不静默。
 */
internal fun openArtifactExternally(path: String): String? = try {
    java.awt.Desktop.getDesktop().browse(java.io.File(path).toURI())
    null
} catch (e: Exception) {
    "browser: " + (e.message ?: e.javaClass.simpleName)
}

/**
 * 页头（与其它页头同一套间距与字级）：图标瓦片 + 标题 +「仓库 · 副标题」+ 回执胶囊 + 在浏览器中打开 / 刷新 / 返回仓库。
 * 回执（渲染结果 / 装载问题 / 缩放核对）摆在页头里而不是页面底下压一条：画布多出一条的高度，
 * 页面底部只剩产物自己的通栏底条。胶囊定高、单行——页头高度不随回执有无而变，WebView 不被挤动。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun GraphPageHeader(
    kind: GraphKind,
    repo: String,
    rendering: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onOpenExternal: (() -> Unit)? = null,
    status: GraphReceipt? = null,
    onDismissStatus: (() -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 窄内容区（≈ 最小窗口 960，内容区 730）：副标题让位。原先标题列是唯一带 weight 的一列，
        // 回执胶囊（最宽 360）与三个按钮先把宽度占满，标题被挤成一个字一行（实拍：「架构图」竖排）。
        // 现在标题按内容宽、永远单行；会伸缩的是回执胶囊（窄到只剩图标 + 关闭），其次是副标题。
        val compact = graphHeaderCompact(maxWidth.value)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 图标瓦片：圆角方块 + 白色图标，同一产品两个页面的视觉锚（渐变 = 语义色内部深→亮）
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(Radius.control)).background(kind.tileBrush()),
                contentAlignment = Alignment.Center,
            ) { IconBox(kind.tileIcon, size = 20.dp, tint = readableOn(Palette.Accent)) }
            Spacer(Modifier.width(Space.md))
            Column(Modifier.widthIn(min = 72.dp)) {
                Text(kind.titleWord(), style = Type.title, maxLines = 1, softWrap = false)
                if (!compact) {
                    Text("$repo · ${kind.subtitle()}", style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // 状态槽固定宽度：转圈出现/消失不再横向挤动右侧按钮。
            if (!compact) {
                Box(Modifier.width(112.dp), contentAlignment = Alignment.CenterStart) {
                    if (rendering) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), color = Palette.AccentText, strokeWidth = 2.dp)
                            Spacer(Modifier.width(Space.sm))
                            Text(L10n.t("graph.rendering"), style = Type.label, color = Palette.TextSecondary)
                        }
                    }
                }
            }
            status?.let { receipt ->
                GraphReceiptChip(receipt, onDismissStatus, Modifier.weight(1f, fill = false).padding(horizontal = Space.md))
            }
        onOpenExternal?.let { open ->
            IconButton(FluentIcon.Open, onClick = open)
            Spacer(Modifier.width(Space.sm))
        }
        FluentButton(L10n.t("toolbar.refresh"), onClick = onRefresh, icon = FluentIcon.ArrowSync, enabled = !rendering)
        Spacer(Modifier.width(Space.sm))
        FluentButton(L10n.t("cmp.graph.backToRepo"), onClick = onBack, icon = FluentIcon.ArrowLeft)
        }
    }
}

/** 页头里的回执胶囊（mac GraphStatusBar 的对位）：一行（ok = 绿✓ / 失败 = 橙⚠），可关闭；长文本截断。 */
@Composable
private fun GraphReceiptChip(receipt: GraphReceipt, onDismiss: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(ControlHeight)
            .widthIn(min = ReceiptMinWidth, max = ReceiptMaxWidth)
            .clip(RoundedCornerShape(Radius.chip))
            .background(if (receipt.ok) Palette.Card else Palette.Amber.copy(alpha = 0.10f))
            .border(Material.borderWidth, if (receipt.ok) Palette.Stroke else Palette.Amber.copy(alpha = 0.45f), RoundedCornerShape(Radius.chip))
            .padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(
            if (receipt.ok) FluentIcon.CheckmarkCircle else FluentIcon.Warning,
            size = 14.dp,
            tint = if (receipt.ok) Palette.GreenText else Palette.AmberText,
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            // 成功回执只留人读的部分；失败回执原文照录（原因里可能就有要去看的路径），放不下截断——
            // 完整原因在内容区的失败态与全局反馈条上都有
            if (receipt.ok) receiptSummary(receipt.text) else receipt.text,
            style = Type.label,
            color = if (receipt.ok) Palette.TextSecondary else Palette.AmberText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onDismiss != null) {
            Spacer(Modifier.width(Space.sm))
            // 关闭钮 20dp 点击区 + 悬停 / 按下（原来是 12dp 字形 + 4dp 的裸 clickable）
            val dismiss = remember { MutableInteractionSource() }
            Box(
                Modifier.size(20.dp)
                    .subtleLayer(dismiss, radius = Radius.chip)
                    .clickable(interactionSource = dismiss, indication = null, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Dismiss, size = 12.dp, tint = Palette.TextSecondary) }
        }
    }
}

/** 回执胶囊的最大宽度：再宽就截断——页头右侧还有三个按钮，窄窗口下先让标题。 */
private val ReceiptMaxWidth = 360.dp

/** 回执胶囊的最小宽度：图标 + 关闭按钮——再窄就不成其为一条可关的回执了（这时让位的是副标题）。 */
private val ReceiptMinWidth = 52.dp

/** 页头内容区窄于这个宽度进入紧凑态（副标题不显示）。最小窗口 960 − 侧栏 230 = 730 落在里头，默认窗口 1280 不落。 */
internal val GraphHeaderCompactBelow = 860.dp

/** 页头要不要进紧凑态（纯函数，判据见 GraphParseTest）：只看内容区宽度。 */
internal fun graphHeaderCompact(contentWidthDp: Float): Boolean = contentWidthDp < GraphHeaderCompactBelow.value

/**
 * 仓库详情里进图谱两页的入口（用户定稿：入口在每个仓库里面）。
 * 带图标的小按钮——和旁边一排文字动作区分开，一眼能看出这是「进另一页」而不是又一个原地动作。
 */
@Composable
fun GraphEntryChip(label: String, icon: FluentIcon, tint: Color, enabled: Boolean, onClick: () -> Unit) {
    // Fluent reveal：hover 分层提亮 + 描边同步（与 GlassCard 同一节奏）；按下走按下面
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val stroke = animateTone(if (hovered && enabled) Palette.StrokeHover else Palette.Stroke)
    Row(
        Modifier
            .subtleLayer(interaction, radius = Radius.control, idle = Palette.Card, hover = Palette.CardHover, enabled = enabled)
            .toneStroke(stroke, Material.borderWidth, Radius.control)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(icon, size = 16.dp, tint = if (enabled) tint else Palette.TextTertiary)
        Spacer(Modifier.width(Space.sm))
        Text(label, style = Type.body, color = if (enabled) Palette.TextPrimary else Palette.TextTertiary)
    }
}

/** 缩放倍率的写法：1× / 1.25×（Locale.ROOT——小数点恒为句点，回执文本不随区域设置变）。 */
internal fun scaleText(scale: Float): String =
    String.format(java.util.Locale.ROOT, "%.2f", scale).trimEnd('0').trimEnd('.') + "×"

/** 内容区（mac ZStack 对位）：有产物装 WebView；没有则 busy / error / 引导三态诚实。 */
@Composable
private fun GraphContentArea(modifier: Modifier, vm: GraphPageModel) {
    val path = vm.htmlPath
    Box(modifier.background(pageFill())) {
        if (path != null) {
            HtmlWebView(
                source = HtmlSource.LocalFile(path),
                modifier = Modifier.fillMaxSize(),
                reloadToken = vm.reloadToken,
                // 嵌入配置：收拢外壳 + 客户端的设计令牌（架构图另垫暗色，见 graphEmbedHeadScript）
                headScript = graphEmbedHeadScript(arch = vm.kind == GraphKind.ARCH),
                onEvent = { ev ->
                    when (ev) {
                        is HtmlWebEvent.Failed -> vm.status = GraphReceipt(ok = false, text = "WebView ${ev.why}")
                        // 外壳与内嵌内容的比例尺不是一把尺子：如实说，不悄悄缩放任何一边
                        is HtmlWebEvent.Scale -> if (ev.mismatched()) {
                            vm.status = GraphReceipt(
                                ok = false,
                                text = L10n.t("cmp.graph.scaleMismatch", scaleText(ev.hostScale), scaleText(ev.pageScale)),
                            )
                        }
                        is HtmlWebEvent.Loaded -> NavTrace.mark("graph-webview-loaded ${vm.kind.name}")
                        else -> {}
                    }
                },
                fallback = { pending -> WebViewFallback(pending, path) },
            )
        } else {
            when {
                vm.rendering -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Palette.AccentText, strokeWidth = 2.dp)
                        Spacer(Modifier.height(Space.md))
                        Text(L10n.t("graph.rendering"), style = Type.body.copy(color = Palette.TextSecondary))
                    }
                }
                vm.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(Space.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(L10n.t("cmp.graph.renderFailed"), style = Type.section.copy(color = Palette.AmberText))
                        Spacer(Modifier.height(Space.sm))
                        Text(vm.error ?: "", style = Type.body.copy(color = Palette.TextSecondary), maxLines = 6)
                    }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(L10n.t("cmp.graph.renderFirstOpen"), style = Type.body.copy(color = Palette.TextSecondary))
                }
            }
        }
    }
}

/**
 * JCEF 未就绪/失败时的整页降级（不空白）：装载中给阶段与下载进度，失败如实给原因；
 * 两种情况都附引擎产物路径——WebView 没就位时文件也在，用户可以自己打开。
 */
@Composable
private fun WebViewFallback(pending: WebRuntime.Pending, artifactPath: String) {
    val loading = pending is WebRuntime.Pending.Loading
    val detail = when (pending) {
        is WebRuntime.Pending.Loading -> pending.text
        is WebRuntime.Pending.Failed -> pending.why
    }
    val pct = (pending as? WebRuntime.Pending.Loading)?.pct
    Box(Modifier.fillMaxSize().background(pageFill()), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(Space.lg).width(420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                L10n.t(if (loading) "cmp.graph.webviewPreparing" else "cmp.graph.webviewNA"),
                style = Type.section.copy(color = if (loading) Palette.TextPrimary else Palette.AmberText),
            )
            Spacer(Modifier.height(Space.sm))
            Text(detail, style = Type.body.copy(color = Palette.TextSecondary), maxLines = 4)
            if (pct != null) {
                Spacer(Modifier.height(Space.md))
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier.fillMaxWidth(),
                    color = Palette.AccentText,
                    trackColor = Palette.Stroke,
                )
            }
            Spacer(Modifier.height(Space.md))
            Text(L10n.t("cmp.graph.artifactPath"), style = Type.label)
            Text(
                artifactPath,
                style = Type.micro.copy(fontFamily = FontFamily.Monospace),
                color = Palette.TextSecondary,
                maxLines = 2,
            )
        }
    }
}
