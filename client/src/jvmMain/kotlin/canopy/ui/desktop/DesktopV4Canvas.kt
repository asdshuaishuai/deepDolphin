// DesktopV4Canvas.kt —— v0.5 仓库任务画布：992×820 三列白板（左 256 / 中 376 / 右 280，外框留白 24）。
//
// 【布局契约】所有物件矩形来自 DesktopLogic.canvasLayout(hasAgents)（纯函数，判据守门）；
// 子组件在画板右侧 340×820 就地展开（不弹窗），连线点与窗口几何来自 DesktopCanvasLogic。
// 【动作只走真实引擎/Agent 通道】更新、Git 操作、项目说明、权限按钮全部经 AppModel / AcpPermissionCenter。
// 【数据纪律】不伪造提交哈希、步骤比例或文档正文：缺字段显示「?」/空态；Git Tree 只消费引擎 git log --json。
// 【主题】颜色 / 字号 / 圆角 / 材质一律从 Palette / Type / Radius / Material 取，随 14 套皮肤切换。

package canopy.ui.desktop

import canopy.ui.d4Edge
import canopy.ui.D4Edge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import canopy.agent.AcpPermissionCenter
import canopy.engine.Project
import canopy.ui.AppModel
import canopy.ui.AppLanguage
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.FluentIcon
import canopy.ui.GraphKind
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.LoadState
import canopy.ui.Liveness
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.ink
import canopy.ui.livenessOf
import canopy.ui.readableOn
import canopy.ui.skinShadow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ══════════════════ 子组件状态（画面层）══════════════════

enum class CanvasChildKind { DOC, AGENT, GIT, GITTREE, OP_DETAIL, BRIEF }
enum class CanvasChildSource { DOC_ROW, AGENT_CARD, OP_ROW, GIT_PILL, GIT_ROW, BRIEF_LINK }

/** 当前在画板右侧展开的关联子组件：kind + 来源（用于连线、选中态与头部来源说明）。 */
data class ActiveChild(
    val kind: CanvasChildKind,
    val source: CanvasChildSource,
    val sourceLabel: String,
    val sourceRect: CanvasRect,
    val sourceKey: String? = null,
    val sourceIndex: Int = 0,
    val doc: String? = null,
    val runKey: String? = null,
    val runId: String? = null,
    val opId: String? = null,
    val hash: String? = null,
) {
    /**
     * 同一类面板的可替换键。文档**按文件各成一窗**（用户 2026-12-30 定：一个子面板只放一个元素，
     * 多份文档是多扇窗，不是在一个窗里上下滚动）；Git / Git Tree / 项目说明各唯一；
     * 操作详情与每次 Agent 执行可并存。点已打开的元素不会重复开窗，而是定位到那扇窗（openPanel → locatePanel）。
     */
    val panelKey: String get() = when (kind) {
        CanvasChildKind.DOC -> "doc:${doc ?: sourceKey ?: "?"}"
        CanvasChildKind.GIT -> "git"
        CanvasChildKind.GITTREE -> "gittree"
        CanvasChildKind.BRIEF -> "brief"
        CanvasChildKind.OP_DETAIL -> "op:${opId ?: sourceKey ?: "?"}"
        CanvasChildKind.AGENT -> "agent:${runKey ?: runId ?: opId ?: "pending"}"
    }
}

private fun resolveSourceRect(
    active: ActiveChild,
    layout: Map<CanvasObjectId, CanvasRect>,
    filteredRows: List<CanvasOpRow>,
    docEntries: List<DocSyncEntry>,
    runs: List<CanvasAgentRun>,
): CanvasRect = when (active.source) {
    CanvasChildSource.DOC_ROW -> {
        val idx = docEntries.indexOfFirst { it.file == active.sourceKey }
        if (idx >= 0) docRowRect(layout, idx) else active.sourceRect
    }
    CanvasChildSource.AGENT_CARD -> {
        val idx = runs.indexOfFirst { it.id == active.sourceKey }
        if (idx >= 0) agentCardRect(layout, idx) else active.sourceRect
    }
    CanvasChildSource.OP_ROW -> {
        val idx = filteredRows.indexOfFirst { it.id == active.sourceKey }
        if (idx >= 0) opRowRect(layout, idx) else active.sourceRect
    }
    CanvasChildSource.GIT_PILL -> gitPillRect(layout)
    CanvasChildSource.GIT_ROW -> {
        val idx = active.sourceIndex.coerceIn(0, 1)
        gitLatestRowRect(layout, idx)
    }
    CanvasChildSource.BRIEF_LINK -> briefLinkRect(layout)
}

private fun resolveActiveRun(active: ActiveChild, runs: List<CanvasAgentRun>): CanvasAgentRun? {
    active.runKey?.let { k -> runs.firstOrNull { it.id == k }?.let { return it } }
    active.runId?.let { rid -> runs.firstOrNull { it.runId == rid }?.let { return it } }
    return runs.firstOrNull { it.waiting } ?: runs.firstOrNull()
}

private fun childAccent(active: ActiveChild, runs: List<CanvasAgentRun>, rows: List<CanvasOpRow>): Color = when (active.kind) {
    CanvasChildKind.AGENT -> {
        val run = resolveActiveRun(active, runs)
        when {
            run?.waiting == true -> Palette.Amber
            run?.status == canopy.ai.AiOperationStatus.FAILED -> Palette.Red
            else -> Palette.Ai
        }
    }
    CanvasChildKind.GIT, CanvasChildKind.GITTREE, CanvasChildKind.BRIEF -> Palette.Amber
    CanvasChildKind.DOC -> Palette.Accent
    CanvasChildKind.OP_DETAIL -> {
        val row = rows.firstOrNull { it.id == active.opId }
        when (row?.kind) {
            CanvasOpKind.UPDATE -> Palette.Green
            CanvasOpKind.DOC -> Palette.Accent
            CanvasOpKind.GIT -> Palette.Amber
            CanvasOpKind.AI -> Palette.Ai
            null -> Palette.Accent
        }
    }
}

@Composable
fun DesktopCanvasPage(
    model: AppModel,
    repoName: String?,
    projects: List<Project>,
    onOpenGraph: (GraphKind) -> Unit,
    onOpenMilestones: () -> Unit = {},
    onOpenPrefs: (PrefsTab) -> Unit = {},
) {
    if (repoName.isNullOrBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconBox(FluentIcon.Board, size = 32.dp, tint = Palette.TextSecondary)
                Spacer(Modifier.height(Space.md))
                Text(L10n.t("cmp.d4.canvas.empty"), style = Type.body, color = Palette.TextSecondary)
            }
        }
        return
    }
    val statusProject = projects.firstOrNull { it.name == repoName }
    val detail by model.detail.collectAsState()
    val detailState by model.detailState.collectAsState()
    val detailError = (detailState as? LoadState.Failed)?.reason
    val docsPayload by model.docs.collectAsState()
    val busy by model.busyAction.collectAsState()
    val lastError by model.lastError.collectAsState()
    val lastUpdate by model.lastUpdate.collectAsState()
    val refreshing by model.refreshing.collectAsState()
    val graphRendering by model.graphRendering.collectAsState()
    val aiEntries by model.aiOperations.entries.collectAsState()
    val pendingPermission by AcpPermissionCenter.pending.collectAsState()
    val milestones by model.milestones.collectAsState()
    val gitFeedback by model.gitFeedback.collectAsState()
    val gitLog by model.gitLog.collectAsState()
    val gitLogState by model.gitLogState.collectAsState()

    val liveProject = detail?.projects?.firstOrNull { it.name == repoName } ?: statusProject
    val liveness = liveProject?.let { livenessOf(it) } ?: Liveness.UNKNOWN
    val threads = remember(aiEntries, repoName) { repoThreads(aiEntries, repoName) }
    val runs = remember(threads, pendingPermission) { canvasAgentRuns(threads, pendingPermission) }
    val hasAgents = runs.isNotEmpty()
    val layout = remember(hasAgents) { canvasLayout(hasAgents) }
    val milestone = remember(milestones, repoName) {
        milestones?.milestones.orEmpty()
            .filter { it.status == "open" && (it.projectName == repoName || it.projectId == repoName) }
            .sortedBy { if (it.daysToTarget >= 0) it.daysToTarget else Long.MAX_VALUE }
            .firstOrNull()
    }
    val branch = liveProject?.currentBranch?.takeIf { it.isNotBlank() } ?: "?"
    val dirtyText = when {
        liveProject == null || !liveProject.isReadable -> L10n.t("cmp.d4.repoUnreadable")
        liveProject.userDirtyCount == null || liveProject.userDirtyCount < 0 -> L10n.t("cmp.d4.dirtyUnknown")
        liveProject.userDirtyCount == 0L -> L10n.t("cmp.d4.dirtyClean")
        else -> L10n.t("cmp.d4.dirtyCount", liveProject.userDirtyCount)
    }
    val metaLine = listOfNotNull(
        branch,
        liveProject?.let { repoLivenessWord(it) } ?: "?",
        dirtyText,
        pendingPermission?.let { L10n.t("cmp.d4.canvas.waitingPermissionLine", 1) },
    ).joinToString(" · ")
    val receipt = updateReceiptFor(lastUpdate, repoName, liveProject)
    val fb = gitFeedback?.takeIf { it.project == repoName }
    val fbModel = fb?.let { CanvasGitFeedback(it.op, it.project, it.ok, it.text, it.message, it.at, it.paths) }
    val opRows = remember(repoName, liveProject, threads, pendingPermission, receipt, fbModel, L10n.language) {
        canvasOperationRows(repoName, liveProject, threads, pendingPermission, receipt, fbModel)
    }
    val docEntries = remember(liveProject, docsPayload) { docSyncEntries(liveProject, docsPayload) }
    val gitStatus = remember(liveProject) { canvasGitStatus(liveProject) }
    val latestRows = remember(liveProject, gitLog) { latestGitRows(liveProject, gitLog, 2) }

    var filter by remember(repoName) { mutableStateOf(CanvasOpFilter.ALL) }
    val counts = remember(opRows) { operationFilterCounts(opRows) }
    val filteredRows = remember(opRows, filter) { filterOperationRows(opRows, filter) }
    // 画板可同时展开多个子组件：按 panelKey 去重，点击未打开的新来源就追加一个面板。
    var openChildren by remember(repoName) { mutableStateOf<List<ActiveChild>>(emptyList()) }
    var focusedKey by remember(repoName) { mutableStateOf<String?>(null) }
    val panelCount = openChildren.size
    val panelOpen = panelCount > 0
    // 面板跨度（含用户拖拽调尺寸）：只在子面板层 / 布局 / 绘制期读，拖拽调尺寸不重组主画板（与 zoom/pan 同纪律）。
    val panelSpansState = remember(repoName) { mutableStateOf<Map<String, CanvasPanelSpan>>(emptyMap()) }
    fun orderedSpans(): List<CanvasPanelSpan> =
        openChildren.map { panelSpansState.value[it.panelKey] ?: canvasPanelDefaultSize(it.kind == CanvasChildKind.DOC) }
    // 主画板等比缩放（用户拖右缘/底缘/角点）：同样只在布局期 / 绘制层 / 指针回调里读，
    // 拖拽调画板尺寸不重组主画板卡片树，只重走画板外框这一处 layout 与内容绘制层的 scale。
    val sheetScaleState = remember(repoName) { mutableStateOf(1f) }
    val sheetSpanState = remember {
        derivedStateOf { CanvasPanelSpan(CANVAS_W * sheetScaleState.value, CANVAS_H * sheetScaleState.value) }
    }
    // 平移/缩放存 State 对象、只在 graphicsLayer / 指针回调 / 独立重组域里读；
    // 拖拽与滚轮不再重组整棵画布树（旧实现每帧改 composition 里的 geo，整页重组导致卡顿）。
    val zoomState = remember(repoName) { mutableStateOf(1f) }
    val panState = remember(repoName) { mutableStateOf(Offset.Zero) }
    val viewportState = remember { mutableStateOf(IntSize.Zero) }
    // 绝对缩放锁：拖拽调面板尺寸期间必须锁住有效缩放。不锁的话场景每变宽一点、适配比例就变小一点，
    // 面板屏幕尺寸几乎不变（用户实测「原地颤动」）。锁存在时几何走 sceneGeometryAtScale，面板 1:1 跟手；
    // resizeAnchor 记起拖时画板左上角的屏幕位置，拖拽中把左上角钉在那里，面板只朝右/下长。
    val scaleLockState = remember(repoName) { mutableStateOf<Float?>(null) }
    val resizeAnchorState = remember { mutableStateOf<Offset?>(null) }
    // 最大化（放大 / 还原）：CANVAS_BOARD_KEY = 主画板铺满舞台（按比例放大，构图不变）；面板键 = 该面板
    // 铺满舞台并按 100% 重排（真正的自适应大小）。只在绘制 / 布局 / 回调里读，和 zoom/pan 同纪律。
    val maximizedKeyState = remember(repoName) { mutableStateOf<String?>(null) }
    val locateScope = rememberCoroutineScope()
    var locateJob by remember { mutableStateOf<Job?>(null) }
    var pendingLocateKey by remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    // 根画板纵向位置：展开面板时顶部留 32 给走线，否则贴场景顶。
    val sheetTop = if (panelCount > 0) CANVAS_OPEN_TOP.dp else 0.dp
    // 主画板最大化时的几何：画板连同边距铺满视口、居中；此时缩放 / 平移手势全部让位（见舞台的 pointerInput）
    fun boardGeometry(): CanvasGeometry {
        val vp = viewportState.value
        val scene = canvasScene(panelCount, orderedSpans(), sheetScaleState.value)
        return sceneGeometryForRect(vp.width.toFloat(), vp.height.toFloat(), scene.sheet, CANVAS_STAGE_MARGIN_DP * density.density, 1.5f)
    }
    fun currentScale(): Float {
        if (maximizedKeyState.value == CANVAS_BOARD_KEY) return boardGeometry().scale
        scaleLockState.value?.let { return it.coerceIn(SCENE_MIN_SCALE, SCENE_MAX_SCALE) }
        val vp = viewportState.value
        return sceneScale(vp.width.toFloat(), vp.height.toFloat(), zoomState.value, panelCount, orderedSpans(), sheetScaleState.value)
    }
    fun currentGeometry(): CanvasGeometry {
        if (maximizedKeyState.value == CANVAS_BOARD_KEY) return boardGeometry()
        val vp = viewportState.value
        val w = vp.width.toFloat()
        val h = vp.height.toFloat()
        val p = panState.value
        return scaleLockState.value?.let { sceneGeometryAtScale(w, h, it, p.x, p.y, panelCount, orderedSpans(), sheetScaleState.value) }
            ?: sceneGeometry(w, h, zoomState.value, p.x, p.y, panelCount, orderedSpans(), sheetScaleState.value)
    }
    fun fit() {
        maximizedKeyState.value = null
        scaleLockState.value = null
        zoomState.value = 1f
        // 场景放得下就居中；放不下（适配被可读下限截住）时贴左上角而不是居中——居中会把主画板的左半边
        // 切到视口外，用户按「适配」想找回画板，结果找不到 RAIL / NOTE 那一列。贴左上角 = 画板完整在眼前，
        // 右侧多出的面板靠点击定位。
        val vp = viewportState.value
        val g = sceneGeometry(vp.width.toFloat(), vp.height.toFloat(), 1f, 0f, 0f, panelCount, orderedSpans(), sheetScaleState.value)
        val margin = CANVAS_STAGE_MARGIN_DP * density.density
        panState.value = Offset(
            if (g.contentW > vp.width) margin - g.centeredX else 0f,
            if (g.contentH > vp.height) margin - g.centeredY else 0f,
        )
    }
    fun zoomAt(factor: Float, anchor: Offset) {
        val vp = viewportState.value
        val w = vp.width.toFloat()
        val h = vp.height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = panState.value
        scaleLockState.value?.let { lock ->
            val (ns, np) = sceneZoomAtScale(w, h, lock, p.x, p.y, factor, anchor, panelCount, orderedSpans(), sheetScaleState.value)
            scaleLockState.value = ns
            panState.value = np
            return
        }
        val (nz, np) = sceneZoomAtPoint(w, h, zoomState.value, p.x, p.y, factor, anchor, panelCount, orderedSpans(), sheetScaleState.value)
        zoomState.value = nz
        panState.value = np
    }
    fun zoomBy(factor: Float) {
        val vp = viewportState.value
        zoomAt(factor, Offset(vp.width / 2f, vp.height / 2f))
    }
    fun holdResizeAnchor() {
        val lock = scaleLockState.value
        val anchor = resizeAnchorState.value
        if (lock != null && anchor != null) {
            val vp = viewportState.value
            panState.value = scenePanForOffset(
                vp.width.toFloat(), vp.height.toFloat(), lock, anchor.x, anchor.y,
                panelCount, orderedSpans(), sheetScaleState.value,
            )
        }
    }
    fun resizePanel(key: String, width: Float, height: Float) {
        val (w, h) = canvasPanelSizeClamp(width, height)
        if (panelSpansState.value[key] == CanvasPanelSpan(w, h)) return
        panelSpansState.value = panelSpansState.value + (key to CanvasPanelSpan(w, h))
        holdResizeAnchor()
    }
    // 主画板调尺寸：与子面板共用同一把绝对缩放锁与锚点（begin/endPanelResize），画板左上角钉在起拖位置、只朝右/下长。
    fun resizeSheet(width: Float, height: Float) {
        val next = canvasSheetScaleFromDrag(width, height, sheetScaleState.value)
        if (sheetScaleState.value == next) return
        sheetScaleState.value = next
        holdResizeAnchor()
    }
    fun beginPanelResize() {
        val g = currentGeometry()
        scaleLockState.value = g.scale
        resizeAnchorState.value = Offset(g.offsetX, g.offsetY)
    }
    fun endPanelResize() { resizeAnchorState.value = null }
    // 定位：把某扇窗平移到视口里（只平移，倍率低于可读下限时先提到下限）。带动画，新定位打断旧动画。
    fun locatePanel(key: String) {
        val idx = openChildren.indexOfFirst { it.panelKey == key }
        if (idx < 0) return
        val vp = viewportState.value
        val w = vp.width.toFloat()
        val h = vp.height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (maximizedKeyState.value != null && maximizedKeyState.value != key) maximizedKeyState.value = null
        if (maximizedKeyState.value == key) return
        // 场景每多一扇窗，「按内容适配」就会把倍率往下拽一点——开窗时把倍率锁在当前值，窗多了靠平移不靠缩
        var scale = currentScale()
        if (scale < SCENE_READABLE_MIN_SCALE) scale = SCENE_READABLE_MIN_SCALE
        scaleLockState.value = scale
        val scene = canvasScene(panelCount, orderedSpans(), sheetScaleState.value)
        val rect = scene.children.getOrNull(idx) ?: return
        val target = scenePanToShowRect(
            w, h, scale, scene.width, scene.height, rect, CANVAS_STAGE_MARGIN_DP * density.density,
            // 画板和这扇窗一起放得下就整段定位：点完还能接着点画板上的下一个元素
            context = scene.sheet,
        )
        val from = panState.value
        focusedKey = key
        // 一条进度动画同时插值两个轴（两个协程各动一轴会互相覆盖）；只写 panState = 只走绘制层
        locateJob?.cancel()
        locateJob = locateScope.launch {
            if (Motion.reducedMotion) {
                panState.value = target
                return@launch
            }
            animate(0f, 1f, animationSpec = tween(Motion.duration(260), easing = Motion.easeOut)) { t, _ ->
                panState.value = Offset(lerp(from.x, target.x, t), lerp(from.y, target.y, t))
            }
        }
    }
    fun openPanel(child: ActiveChild) {
        val key = child.panelKey
        val exists = openChildren.any { it.panelKey == key }
        openChildren = if (exists) {
            openChildren.map { if (it.panelKey == key) child else it }
        } else openChildren + child
        focusedKey = key
        // 新窗要等它进了场景才有矩形可定位：记下来，下一帧（openChildren 变化）再定位
        pendingLocateKey = key
    }
    fun closePanel(key: String) {
        openChildren = openChildren.filterNot { it.panelKey == key }
        if (focusedKey == key) focusedKey = openChildren.lastOrNull()?.panelKey
        if (maximizedKeyState.value == key) maximizedKeyState.value = null
    }
    fun toggleMaximize(key: String) {
        maximizedKeyState.value = if (maximizedKeyState.value == key) null else key
    }
    LaunchedEffect(openChildren.size, pendingLocateKey) {
        val key = pendingLocateKey ?: return@LaunchedEffect
        pendingLocateKey = null
        locatePanel(key)
    }
    LaunchedEffect(repoName) { model.loadGitLog(repoName) }

    val resolvedSources = remember(openChildren, layout, filteredRows, docEntries, runs) {
        openChildren.associate { it.panelKey to resolveSourceRect(it, layout, filteredRows, docEntries, runs) }
    }
    // 子面板宿主的数据与动作：面板层与放大浮层共用同一份（稳定引用，拖拽帧里未变化的面板整体跳过重组）
    val hostParams = remember(
        repoName, liveProject, docsPayload, docEntries, opRows, runs, gitLog, gitLogState, pendingPermission, gitStatus, fbModel, busy,
    ) {
        ChildHostParams(
            repoName = repoName,
            project = liveProject,
            docs = docsPayload,
            docEntries = docEntries,
            opRows = opRows,
            runs = runs,
            aiEntries = aiEntries,
            gitLog = gitLog,
            gitLogState = gitLogState,
            pending = pendingPermission,
            gitStatus = gitStatus,
            gitFeedback = fbModel,
            busy = busy,
            onRetryGitLog = { model.loadGitLog(repoName, force = true) },
            onGitOp = { op -> model.gitOp(op, repoName) },
            onCommit = { msg, paths -> model.gitOp("commit", repoName, msg, paths) },
            onRetryUpdate = { deep ->
                model.updateProject(repoName, deep)
                // 面板原来绑着失败的那条执行记录；重试会新开一条，松开绑定让面板跟到最新（resolveChildRun 兜底取运行中 / 最新）
                openChildren = openChildren.map { if (it.kind == CanvasChildKind.AGENT) it.copy(runKey = null, runId = null) else it }
            },
            onSelectiveCommit = { model.openCommitSheet(repoName) },
            onRunBrief = { focus -> model.runBrief(repoName, focus) },
            onStop = { model.stopUpdate() },
        )
    }
    // STACK 卡上高亮所有已打开的文档窗（文档按文件各成一窗）
    val openDocs = remember(openChildren) { openChildren.filter { it.kind == CanvasChildKind.DOC }.mapNotNull { it.doc }.toSet() }
    val activeRunIds = remember(openChildren, runs) {
        openChildren.filter { it.kind == CanvasChildKind.AGENT }
            .mapNotNull { resolveActiveRun(it, runs)?.id }.toSet()
    }
    val focusRequester = remember { FocusRequester() }
    // 放大 / 还原也要重新要焦点：鼠标点过的那枚标记按钮会随场景里的窗（放大）或随放大浮层（还原）离开组合树，
    // 焦点跟着丢，Esc 就再也送不到画布（onPreviewKeyEvent 只在子树里有焦点节点时触发；真窗口实拍抓到——
    // 单测的语义点击不动焦点，判据得用真指针点击 + 真按键：escapeStillReachesTheCanvasAfterMaximizingWithTheMouse）
    val maximizedForFocus = maximizedKeyState.value
    LaunchedEffect(panelCount, focusedKey, maximizedForFocus) {
        if (panelOpen || maximizedForFocus != null) runCatching { focusRequester.requestFocus() }
    }

    Column(
        Modifier.fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                    when {
                        // 放大态下 Esc 先还原，不关窗（关窗是不可逆的，还原不是）
                        maximizedKeyState.value != null -> maximizedKeyState.value = null
                        panelOpen -> {
                            val key = focusedKey ?: openChildren.lastOrNull()?.panelKey
                            if (key != null) closePanel(key)
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                } else false
            }
            .padding(start = Space.lg, end = Space.lg, top = Space.md, bottom = Space.sm),
    ) {
        CanvasPageHeader(
            repoName = repoName,
            liveProject = liveProject,
            liveness = liveness,
            pendingPermission = pendingPermission != null,
            metaLine = metaLine,
            graphRendering = graphRendering,
            refreshing = refreshing,
            zoomPercent = { (currentScale() * 100).roundToInt() },
            onZoomOut = { zoomBy(0.9f) },
            onZoomIn = { zoomBy(1.1f) },
            onFit = { fit() },
            onRefresh = { model.refreshAll() },
        )
        (lastError ?: detailError)?.let { err ->
            Spacer(Modifier.height(Space.xs))
            D4Inset(Modifier.fillMaxWidth(), PaddingValues(Space.md)) {
                IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(err, style = Type.label, color = Palette.AmberText, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        fb?.let { f ->
            Spacer(Modifier.height(Space.xs))
            D4Inset(Modifier.fillMaxWidth(), PaddingValues(Space.md)) {
                IconBox(if (f.ok) FluentIcon.CheckmarkCircle else FluentIcon.Warning, size = 14.dp, tint = if (f.ok) Palette.GreenText else Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(
                    "git ${f.op} $repoName：${f.text.trim().take(240).ifEmpty { if (f.ok) "引擎无输出" else "引擎未给出原因" }}",
                    style = Type.label, color = if (f.ok) Palette.TextSecondary else Palette.AmberText,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))

        // ── 画布舞台（圆角外框 + 点阵 + 场景：根画板 992×820 + 右侧 340 子组件）──
        val flavor = d4SkinFlavor()
        val worldShape = RoundedCornerShape(Radius.overlay)
        Box(
            // 舞台 = 画布的边框容器（外框档）：落在它上面、不在任何卡片里的文字（底部提示）到舞台边 ≥ 24
            Modifier.weight(1f).fillMaxWidth().testTag("canvas-stage").d4Edge(D4Edge.FRAME).clip(RoundedCornerShape(Radius.panel))
                .background(if (flavor.isGlassy()) Palette.BgBase.copy(alpha = 0.45f) else Palette.BgBase)
                .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.panel))
                .clipToBounds()
                .onSizeChanged { viewportState.value = it }
                .pointerInput(repoName, panelCount) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (maximizedKeyState.value != null) continue
                            if (event.type == PointerEventType.Scroll) {
                                val change = event.changes.firstOrNull() ?: continue
                                val delta = change.scrollDelta
                                if (delta.x == 0f && delta.y == 0f) continue
                                event.changes.forEach { it.consume() }
                                val vp = viewportState.value
                                val w = vp.width.toFloat()
                                val h = vp.height.toFloat()
                                if (w <= 0f || h <= 0f) continue
                                val curPan = panState.value
                                val zoomModifier = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
                                if (zoomModifier) {
                                    if (delta.y != 0f) {
                                        zoomAt(if (delta.y < 0f) 1.08f else 0.92f, change.position)
                                    }
                                } else {
                                    val spans = orderedSpans()
                                    val g = currentGeometry()
                                    val nextX = curPan.x - delta.x * 48f
                                    val nextY = curPan.y - delta.y * 48f
                                    val sc = canvasScene(panelCount, spans, sheetScaleState.value)
                                    val c = clampPan(g.centeredX + nextX, g.centeredY + nextY, sc.width * g.scale, sc.height * g.scale, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
                                    panState.value = Offset(c.first - g.centeredX, c.second - g.centeredY)
                                }
                            }
                        }
                    }
                }
                .pointerInput(repoName, panelCount) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        val vp = viewportState.value
                        val w = vp.width.toFloat()
                        val h = vp.height.toFloat()
                        if (w <= 0f || h <= 0f) return@detectDragGestures
                        // 放大态：画布不响应平移（放大态的几何由 boardGeometry / 浮层接管）
                        if (maximizedKeyState.value != null) return@detectDragGestures
                        val curPan = panState.value
                        val spans = orderedSpans()
                        val g = currentGeometry()
                        val nextX = curPan.x + drag.x
                        val nextY = curPan.y + drag.y
                        val sc = canvasScene(panelCount, spans, sheetScaleState.value)
                        val c = clampPan(g.centeredX + nextX, g.centeredY + nextY, sc.width * g.scale, sc.height * g.scale, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
                        panState.value = Offset(c.first - g.centeredX, c.second - g.centeredY)
                    }
                },
        ) {
            D4DotGrid(Modifier.matchParentSize())
            Box(
                // requiredSize 在大场景超出视口时会把内容居中放进被压缩的占位框，导致左列被裁；
                // 这里用 layout 固定场景尺寸并强制放在 (0,0)，再由 graphicsLayer 施加居中/缩放/平移。
                Modifier.layout { measurable, constraints ->
                    val sc = canvasScene(panelCount, orderedSpans(), sheetScaleState.value)
                    val w = sc.width.dp.roundToPx()
                    val h = sc.height.dp.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
                }.graphicsLayer {
                    val g = currentGeometry()
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = g.scale
                    scaleY = g.scale
                    translationX = g.offsetX
                    translationY = g.offsetY
                },
            ) {
                // 放大态（任何一项）：场景里的其它元素都不渲染——放大浮层 / 主画板铺满舞台，背后的东西画了也看不见
                val maximizedKey = maximizedKeyState.value
                val boardMaximized = maximizedKey == CANVAS_BOARD_KEY
                if (maximizedKey == null || boardMaximized) {
                // ── 根画板：内容固定按 992×820 排版，外框按用户拖拽的等比倍率（sheetScale）撑大 ──
                Box(
                    Modifier.testTag("canvas-sheet").d4Edge(D4Edge.FRAME)
                        // 尺寸 / 位置只在布局期读 sheetScale：拖拽调画板不重组卡片树，只重走这一处 layout。
                        .offset { IntOffset(0, sheetTop.roundToPx()) }
                        .layout { measurable, constraints ->
                            val w = (CANVAS_W * sheetScaleState.value).dp.roundToPx()
                            val h = (CANVAS_H * sheetScaleState.value).dp.roundToPx()
                            val placeable = measurable.measure(Constraints.fixed(w, h))
                            layout(w, h) { placeable.place(0, 0) }
                        }
                        .skinShadow(Radius.overlay)
                        .clip(worldShape)
                        .background(if (flavor.isGlassy()) Palette.BgBase.copy(alpha = 0.38f) else Palette.Inset)
                        .border(Material.borderWidth, Palette.Stroke, worldShape),
                ) {
                    Box(
                        // requiredSize：无视外框传下来的（可能更小的）约束，内容永远是 992×820 的设计坐标；
                        // 绘制层等比放大——文字按最终倍率重新栅格化（不糊），卡片不重排。
                        Modifier.requiredSize(CANVAS_W.dp, CANVAS_H.dp)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = sheetScaleState.value
                                scaleY = sheetScaleState.value
                            }
                            // 独立绘制层：右侧面板拖拽/增删时场景层只重新录制变化的面板，
                            // 主画板（几百个文字节点）的显示列表走缓存，不逐帧重录。
                            .graphicsLayer(),
                    ) {
                    CanvasMatBackdrop(Modifier.matchParentSize())
                    CanvasSheetHeader(
                        repoName = repoName,
                        branch = branch,
                        dirtyText = dirtyText,
                        word = liveProject?.let { repoLivenessWord(it) } ?: "?",
                        milestone = milestone,
                        needs = liveProject?.isReadable == false || pendingPermission != null || liveness == Liveness.NEEDS_ACTION,
                        pendingCount = if (pendingPermission != null) 1 else 0,
                        onOpenMilestones = onOpenMilestones,
                        boardMaximized = boardMaximized,
                        onToggleMaximize = { toggleMaximize(CANVAS_BOARD_KEY) },
                    )
                    CanvasObjectHost(layout.getValue(CanvasObjectId.UPDATE)) {
                        UpdateRailCard(
                            project = liveProject,
                            busy = busy,
                            onShallow = { model.updateProject(repoName, false) },
                            onDeep = { model.updateProject(repoName, true) },
                            onStop = { model.stopUpdate() },
                            onOpenPrefs = { onOpenPrefs(PrefsTab.AGENT) },
                        )
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.GRAPH_PORTAL)) {
                        GraphPortalCard(project = liveProject, onOpenGraph = onOpenGraph)
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.BRIEF)) {
                        BriefNoteCard(onBrief = {
                            openPanel(ActiveChild(
                                kind = CanvasChildKind.BRIEF,
                                source = CanvasChildSource.BRIEF_LINK,
                                sourceLabel = L10n.t("cmp.d4.canvas.brief.fromNote"),
                                sourceRect = briefLinkRect(layout),
                            ))
                        })
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.STAMP)) {
                        StampCardV4(receipt, busy, lastError)
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.OPS)) {
                        OperationLogPanel(
                            project = liveProject,
                            rows = filteredRows,
                            counts = counts,
                            filter = filter,
                            openChildren = openChildren,
                            gitLog = gitLog,
                            hasAgents = hasAgents,
                            busy = busy,
                            onFilter = { filter = it },
                            onGitPill = {
                                openPanel(ActiveChild(
                                    kind = CanvasChildKind.GIT,
                                    source = CanvasChildSource.GIT_PILL,
                                    sourceLabel = L10n.t("cmp.d4.canvas.git.fromPill"),
                                    sourceRect = gitPillRect(layout),
                                ))
                            },
                            onRow = { row, index ->
                                val rect = opRowRect(layout, index)
                                openPanel(when (row.target) {
                                    CanvasOpTarget.AGENT -> ActiveChild(
                                        kind = CanvasChildKind.AGENT,
                                        source = CanvasChildSource.OP_ROW,
                                        sourceKey = row.id,
                                        sourceLabel = L10n.t("cmp.d4.canvas.op.fromOp", row.time),
                                        sourceRect = rect,
                                        runId = row.aiRunId,
                                    )
                                    CanvasOpTarget.GIT -> ActiveChild(
                                        kind = CanvasChildKind.GIT,
                                        source = CanvasChildSource.OP_ROW,
                                        sourceKey = row.id,
                                        sourceLabel = L10n.t("cmp.d4.canvas.git.fromPill"),
                                        sourceRect = rect,
                                    )
                                    CanvasOpTarget.DETAIL -> ActiveChild(
                                        kind = CanvasChildKind.OP_DETAIL,
                                        source = CanvasChildSource.OP_ROW,
                                        sourceKey = row.id,
                                        sourceLabel = L10n.t("cmp.d4.canvas.op.fromOp", "${row.time} ${row.kind.name}"),
                                        sourceRect = rect,
                                        opId = row.id,
                                    )
                                })
                            },
                            onLatestRow = { hash, index ->
                                openPanel(ActiveChild(
                                    kind = CanvasChildKind.GITTREE,
                                    source = CanvasChildSource.GIT_ROW,
                                    sourceKey = hash,
                                    sourceIndex = index,
                                    sourceLabel = L10n.t("cmp.d4.canvas.git.fromMini"),
                                    sourceRect = gitLatestRowRect(layout, index),
                                    hash = hash,
                                ))
                            },
                            onGitTreeLink = {
                                val first = latestRows.firstOrNull()
                                openPanel(ActiveChild(
                                    kind = CanvasChildKind.GITTREE,
                                    source = CanvasChildSource.GIT_ROW,
                                    sourceKey = first?.hash,
                                    sourceIndex = 0,
                                    sourceLabel = L10n.t("cmp.d4.canvas.git.fromTreeLink"),
                                    sourceRect = latestRows.firstOrNull()?.let { gitLatestRowRect(layout, 0) } ?: gitMiniRect(layout),
                                    hash = first?.hash,
                                ))
                            },
                        )
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.AGENT_LANE)) {
                        AgentLaneCard(
                            runs = runs,
                            layout = layout,
                            busy = busy,
                            activeRunIds = activeRunIds,
                            onStop = { model.stopUpdate() },
                            onOpenRun = { run, index ->
                                openPanel(ActiveChild(
                                    kind = CanvasChildKind.AGENT,
                                    source = CanvasChildSource.AGENT_CARD,
                                    sourceKey = run.id,
                                    sourceLabel = L10n.t("cmp.d4.canvas.exec.fromCard", clockLabelEpoch(run.updatedAt)),
                                    sourceRect = agentCardRect(layout, index),
                                    runKey = run.id,
                                    runId = run.runId,
                                ))
                            },
                        )
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.DOCS)) {
                        DocsStackCard(
                            entries = docEntries,
                            layout = layout,
                            activeDocs = openDocs,
                            onOpenDoc = { entry, index ->
                                openPanel(ActiveChild(
                                    kind = CanvasChildKind.DOC,
                                    source = CanvasChildSource.DOC_ROW,
                                    sourceKey = entry.file,
                                    sourceLabel = L10n.t("cmp.d4.canvas.doc.fromStack", docEntries.size),
                                    sourceRect = docRowRect(layout, index),
                                    doc = entry.file,
                                ))
                            },
                        )
                    }
                    CanvasObjectHost(layout.getValue(CanvasObjectId.PULSE)) {
                        PulseCard(liveProject)
                    }
                    SheetWiresOverlay(
                        layout = layout,
                        rows = filteredRows,
                        runs = runs,
                        openChildren = openChildren,
                    )
                    }
                    // 主画板调尺寸手柄（与子面板同一套）：右缘拉宽 / 底缘拉高 / 角点双向；等比锁定见 canvasSheetScaleFromDrag。
                    // 手柄挂在未缩放的外框上：拖拽增量就是场景 dp，画板屏幕尺寸 1:1 跟手。放大态不出手柄（放大态几何不归手柄管）。
                    if (!boardMaximized) {
                    PanelResizeGrip(
                        cursorMode = java.awt.Cursor.E_RESIZE_CURSOR,
                        drawGrip = false,
                        span = sheetSpanState,
                        onDragStarted = { beginPanelResize() },
                        onResize = { w, h -> resizeSheet(w, h) },
                        onDragFinished = { endPanelResize() },
                        modifier = Modifier.align(Alignment.CenterEnd).width(10.dp).fillMaxHeight().testTag("canvas-sheet-resize-east"),
                    )
                    PanelResizeGrip(
                        cursorMode = java.awt.Cursor.S_RESIZE_CURSOR,
                        drawGrip = false,
                        span = sheetSpanState,
                        onDragStarted = { beginPanelResize() },
                        onResize = { w, h -> resizeSheet(w, h) },
                        onDragFinished = { endPanelResize() },
                        modifier = Modifier.align(Alignment.BottomStart).height(10.dp).fillMaxWidth().testTag("canvas-sheet-resize-south"),
                    )
                    PanelResizeGrip(
                        cursorMode = java.awt.Cursor.SE_RESIZE_CURSOR,
                        drawGrip = true,
                        span = sheetSpanState,
                        onDragStarted = { beginPanelResize() },
                        onResize = { w, h -> resizeSheet(w, h) },
                        onDragFinished = { endPanelResize() },
                        modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-4).dp, y = (-4).dp)
                            .testTag("canvas-sheet-resize-corner").size(22.dp),
                    )
                    }
                }
                }

                // ── 右侧关联子组件：独立重组域。拖拽调尺寸只重组这一层（子面板 + 活动连线），
                //    主画板卡片、点阵、平移缩放都不受影响；文档面板默认按「最大适配」开大。──
                if (maximizedKey == null) {
                CanvasChildPanelsLayer(
                    openChildren = openChildren,
                    focusedKey = focusedKey,
                    panelSpansState = panelSpansState,
                    resolvedSources = resolvedSources,
                    onClosePanel = { closePanel(it) },
                    onOpenPanel = { openPanel(it) },
                    host = hostParams,
                    sheetScaleState = sheetScaleState,
                    onResizePanel = ::resizePanel,
                    onResizeStarted = ::beginPanelResize,
                    onResizeFinished = ::endPanelResize,
                    onToggleMaximize = { toggleMaximize(it) },
                )
                }
            }

            // ── 放大态的面板：盖在整个舞台上、不随场景缩放，内容按 100% 重排（自适应大小）──
            val maxKey = maximizedKeyState.value
            if (maxKey != null && maxKey != CANVAS_BOARD_KEY) {
                val maxIndex = openChildren.indexOfFirst { it.panelKey == maxKey }
                if (maxIndex >= 0) {
                    MaximizedPanelOverlay(
                        child = openChildren[maxIndex],
                        host = hostParams,
                        onClose = { closePanel(it) },
                        onOpenPanel = { openPanel(it) },
                        onToggleMaximize = { toggleMaximize(it) },
                    )
                }
            }
            if (maxKey == null) {
            Text(
                L10n.t("cmp.d4.canvas.stageHint"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = Palette.TextSecondary,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = CANVAS_FRAME_INSET.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            }
        }
    }
}

// ══════════════════ 页头卡片 / 画板头部 ══════════════════

@Composable
private fun CanvasPageHeader(
    repoName: String,
    liveProject: Project?,
    liveness: Liveness,
    pendingPermission: Boolean,
    metaLine: String,
    graphRendering: String?,
    refreshing: Boolean,
    zoomPercent: () -> Int,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onFit: () -> Unit,
    onRefresh: () -> Unit,
) {
    val headerShape = RoundedCornerShape(Radius.panel)
    val zoomPercentText = "${zoomPercent()}%"
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(headerShape)
            .background(Palette.Panel)
            .border(Material.borderWidth, Palette.Stroke, headerShape)
            .padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        D4Avatar(repoName, size = 28.dp, dimmed = liveProject?.isReadable == false)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    repoName,
                    style = Type.card.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(Space.sm))
                val tone = when {
                    liveProject?.isReadable == false -> Palette.Red
                    pendingPermission || liveness == Liveness.NEEDS_ACTION -> Palette.Amber
                    liveness == Liveness.RECENT -> Palette.Green
                    else -> Palette.Deep
                }
                D4Tag(
                    when {
                        liveProject?.isReadable == false -> L10n.t("cmp.d4.repoUnreadable")
                        pendingPermission || liveness == Liveness.NEEDS_ACTION -> L10n.t("cmp.d4.status.needsYou")
                        else -> L10n.t("cmp.d4.status.quiet")
                    },
                    tone,
                )
            }
            Text(metaLine, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (graphRendering != null) {
            D4Tag(L10n.t("cmp.detail.graphRendering"), Palette.Ai, dot = true)
            Spacer(Modifier.width(Space.sm))
        }
        Row(
            Modifier.height(30.dp).clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Inset)
                .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
                .padding(horizontal = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                L10n.t("cmp.d4.canvas.boardLabel"),
                style = Type.label.copy(lineHeight = 16.sp),
                color = Palette.TextSecondary,
                modifier = Modifier.padding(horizontal = Space.xs),
            )
            Box(Modifier.width(1.dp).height(14.dp).background(Palette.Stroke))
            ZoomGlyphButton(minus = true, onClick = onZoomOut, description = L10n.t("cmp.d4.canvas.zoomOut"))
            Text(
                zoomPercentText,
                style = Type.label.copy(fontWeight = FontWeight.Medium, lineHeight = 16.sp),
                color = Palette.TextPrimary,
                modifier = Modifier.width(36.dp).padding(horizontal = 2.dp).testTag("canvas-zoom-label"),
                maxLines = 1,
            )
            ZoomGlyphButton(minus = false, onClick = onZoomIn, description = L10n.t("cmp.d4.canvas.zoomIn"))
            CanvasToolLabel(L10n.t("cmp.d4.canvas.fit"), FluentIcon.Scan, onClick = onFit)
            CanvasToolLabel(L10n.t("cmp.d4.canvas.tidy"), FluentIcon.Board, onClick = onFit)
        }
        Spacer(Modifier.width(Space.sm))
        D4ToolButton(
            FluentIcon.ArrowSync,
            onClick = onRefresh,
            enabled = !refreshing,
            description = L10n.t("toolbar.refresh"),
            bordered = true,
            size = 30.dp,
        )
    }
}

@Composable
private fun ZoomGlyphButton(minus: Boolean, onClick: () -> Unit, description: String) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.size(24.dp).clip(RoundedCornerShape(Radius.tile))
            .background(if (hovered) Palette.RowSurface else Color.Transparent)
            .semantics { contentDescription = description }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(10.dp)) {
            val c = Palette.TextSecondary
            val sw = 1.5.dp.toPx()
            drawLine(c, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = sw, cap = StrokeCap.Round)
            if (!minus) drawLine(c, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun CanvasToolLabel(text: String, icon: FluentIcon, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.d4Edge(D4Edge.CONTROL).height(26.dp).clip(RoundedCornerShape(Radius.tile))
            .background(if (hovered) Palette.RowSurface else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        IconBox(icon, size = 14.dp, tint = Palette.TextSecondary)
        Text(text, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun CanvasObjectHost(rect: CanvasRect, content: @Composable () -> Unit) {
    Box(Modifier.offset(rect.x.dp, rect.y.dp).size(rect.w.dp, rect.h.dp)) { content() }
}

@Composable
private fun CanvasSheetHeader(
    repoName: String,
    branch: String,
    dirtyText: String,
    word: String,
    milestone: canopy.engine.Milestone?,
    needs: Boolean,
    pendingCount: Int,
    onOpenMilestones: () -> Unit,
    boardMaximized: Boolean = false,
    onToggleMaximize: () -> Unit = {},
) {
    // 顶 12 + 64 高的行（36 高的文字块居中 → 离画板上沿 26）；卡片从 84 起（行底 76 + 8）
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).height(64.dp).padding(horizontal = CANVAS_FRAME_INSET.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        D4Avatar(repoName, size = 32.dp)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(
                repoName,
                style = Type.card.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                "$branch · $word · $dirtyText",
                if (pendingCount > 0) L10n.t("cmp.d4.canvas.waitingPermissionLine", pendingCount) else null,
            ).joinToString(" · ")
            Text(meta, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (milestone != null) {
            val days = when {
                milestone.overdue -> L10n.t("ms.overdue")
                milestone.daysToTarget >= 0 -> L10n.t("cmp.ms.daysLeft", milestone.daysToTarget)
                else -> L10n.t("cmp.d4.ms.noDate")
            }
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                Modifier.height(26.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Deep.copy(alpha = 0.10f))
                    .border(Material.borderWidth, Palette.Deep.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null, onClick = onOpenMilestones)
                    .padding(horizontal = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBox(FluentIcon.Target, size = 12.dp, tint = Palette.DeepText)
                Spacer(Modifier.width(Space.xs))
                Text(
                    L10n.t("cmp.d4.canvas.milestoneChip", milestone.name, days),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Palette.DeepText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (needs) {
            Spacer(Modifier.width(Space.sm))
            CanvasTag(L10n.t("cmp.d4.status.needsYou"), Palette.Amber, solid = false)
        }
        // 主画板的放大 / 还原标记（与子面板头部同一枚）：整张画布缩到看不清时，一键铺满舞台
        Spacer(Modifier.width(Space.sm))
        MaximizeGlyphButton(maximized = boardMaximized, onClick = onToggleMaximize, modifier = Modifier.testTag("canvas-board-maximize"))
    }
}

// ══════════════════ 连线绘制 ══════════════════

private fun DrawScope.drawWireCubic(from: Offset, to: Offset, color: Color, opacity: Float, widthDp: Float, ports: Boolean) {
    val dx = max(18f * this.density, (to.x - from.x) * 0.5f)
    val path = Path().apply {
        moveTo(from.x, from.y)
        cubicTo(from.x + dx, from.y, to.x - dx, to.y, to.x, to.y)
    }
    val w = widthDp.dp.toPx()
    drawPath(path, color.copy(alpha = opacity * 0.16f), style = Stroke(width = w * 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color.copy(alpha = opacity), style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (ports) {
        listOf(from, to).forEach { p ->
            drawCircle(color.copy(alpha = opacity * 0.20f), radius = 5.2.dp.toPx(), center = p)
            drawCircle(color.copy(alpha = max(0.75f, opacity)), radius = 2.6.dp.toPx(), center = p)
        }
    }
}

private fun DrawScope.roundedOrthoPath(raw: List<Offset>, radius: Float): Path {
    val pts = raw.filterIndexed { i, v -> i == 0 || (v - raw[i - 1]).getDistance() > 0.5f }
    val path = Path()
    if (pts.size < 2) return path
    path.moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size - 1) {
        val a = pts[i - 1]
        val b = pts[i]
        val c = pts[i + 1]
        val l1 = (b - a).getDistance()
        val l2 = (c - b).getDistance()
        if (l1 < 0.01f || l2 < 0.01f) continue
        val rr = min(radius, min(l1, l2) / 2f)
        val p1 = Offset(b.x - (b.x - a.x) / l1 * rr, b.y - (b.y - a.y) / l1 * rr)
        val p2 = Offset(b.x + (c.x - b.x) / l2 * rr, b.y + (c.y - b.y) / l2 * rr)
        path.lineTo(p1.x, p1.y)
        path.cubicTo(b.x, b.y, b.x, b.y, p2.x, p2.y)
    }
    val last = pts.last()
    path.lineTo(last.x, last.y)
    return path
}

@Composable
private fun ActiveWireOverlay(
    key: String,
    sourceRect: CanvasRect,
    panelIndex: Int,
    zone: CanvasSourceZone,
    color: Color,
    panelSpans: List<CanvasPanelSpan> = emptyList(),
    sheetScale: () -> Float = { 1f },
) {
    val enter = remember(key) { Animatable(if (Motion.reducedMotion) 1f else 0f) }
    LaunchedEffect(key) {
        if (Motion.reducedMotion) enter.snapTo(1f)
        else enter.animateTo(1f, tween(Motion.duration(220), easing = Motion.easeOut))
    }
    Canvas(Modifier.fillMaxSize()) {
        val wire = canvasWire(sourceRect, zone, panelIndex, panelSpans, sheetScale())
        val d = density
        val pts = wire.points.map { Offset(it.x * d, it.y * d) }
        val alpha = enter.value
        if (wire.mode == CanvasWireMode.DIRECT) {
            drawWireCubic(pts.first(), pts.last(), color, alpha * 0.95f, 1.8f, ports = true)
        } else {
            val path = roundedOrthoPath(pts, 9.dp.toPx())
            val w = 1.8.dp.toPx()
            drawPath(path, color.copy(alpha = alpha * 0.95f * 0.16f), style = Stroke(width = w * 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, color.copy(alpha = alpha * 0.95f), style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            listOf(pts.first(), pts.last()).forEach { p ->
                drawCircle(color.copy(alpha = alpha * 0.20f), radius = 5.2.dp.toPx(), center = p)
                drawCircle(color.copy(alpha = alpha * 0.95f), radius = 2.6.dp.toPx(), center = p)
            }
        }
    }
}

/** 主画板常驻细线：操作记录 AI 行 → 对应执行记录卡片（克制、低透明度；展开同一行时让位给活动连线）。 */
@Composable
private fun SheetWiresOverlay(
    layout: Map<CanvasObjectId, CanvasRect>,
    rows: List<CanvasOpRow>,
    runs: List<CanvasAgentRun>,
    openChildren: List<ActiveChild>,
) {
    Canvas(Modifier.fillMaxSize()) {
        val d = density
        val miniTop = gitMiniRect(layout).y
        rows.forEachIndexed { idx, row ->
            if (row.kind != CanvasOpKind.AI) return@forEachIndexed
            val r = opRowRect(layout, idx)
            if (r.y + r.h > miniTop) return@forEachIndexed
            if (openChildren.any { it.source == CanvasChildSource.OP_ROW && it.sourceKey == row.id }) return@forEachIndexed
            val runIdx = runs.indexOfFirst { it.runId != null && it.runId == row.aiRunId }
                .takeIf { it >= 0 } ?: runs.indexOfFirst { it.waiting }
            if (runIdx < 0 || runIdx > 1) return@forEachIndexed
            val (a, b) = aiLinkEndpoints(idx, runIdx, layout)
            val color = when (row.tone) {
                CanvasOpTone.WAITING -> Palette.Amber
                CanvasOpTone.RUNNING -> Palette.Ai
                else -> Palette.Accent
            }
            drawWireCubic(Offset(a.x * d, a.y * d), Offset(b.x * d, b.y * d), color, 0.50f, 1.35f, ports = true)
        }
    }
}

// ══════════════════ 左列物件 ══════════════════

@Composable
private fun UpdateRailCard(
    project: Project?,
    busy: Boolean,
    onShallow: () -> Unit,
    onDeep: () -> Unit,
    onStop: () -> Unit,
    onOpenPrefs: () -> Unit,
) {
    D4Object(Modifier.fillMaxSize(), accentStroke = busy) {
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            D4Eyebrow("RAIL · " + L10n.t("cmp.d4.canvas.next"))
            Spacer(Modifier.weight(1f))
            Text(
                L10n.t("cmp.d4.canvas.clickExpand"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(Space.sm))
        val pending = project?.primaryBranch?.pendingCommits ?: -1L
        RailActionRow(
            title = L10n.t("update.shallowWord"),
            subtitle = if (pending > 0) L10n.t("cmp.d4.rail.shallowPending", project?.currentBranch ?: "?", pending) else L10n.t("cmp.d4.rail.shallowReady"),
            icon = FluentIcon.ArrowSync,
            tint = Palette.Shallow,
            ink = Palette.ShallowText,
            tag = L10n.t("update.shallowWord"),
            tagColor = Palette.Shallow,
            enabled = !busy,
            onClick = onShallow,
        )
        Spacer(Modifier.height(Space.sm))
        val docs = project?.docs
        val docsLag = docs != null && docs.any { !it.exists }
        RailActionRow(
            title = L10n.t("update.deepWord"),
            subtitle = when {
                docs == null -> L10n.t("cmp.d4.rail.docsUnknown")
                docsLag -> L10n.t("cmp.d4.rail.docsLag", docs.filter { !it.exists }.joinToString(" / ") { it.file.substringBeforeLast('.') })
                else -> L10n.t("cmp.d4.rail.docsSynced")
            },
            icon = FluentIcon.Board,
            tint = Palette.Deep,
            ink = Palette.DeepText,
            tag = L10n.t("update.deepWord"),
            tagColor = Palette.Deep,
            enabled = !busy,
            onClick = onDeep,
        )
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                L10n.t("cmp.d4.rail.executor"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary,
                maxLines = 1,
            )
            // 胶囊按剩余宽度约束、靠右；放不下时省略的是文字，「默认」徽标不再被卡片圆角边裁掉
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                D4PillButton(
                    currentAgentLabel(),
                    onOpenPrefs,
                    height = 24.dp,
                    icon = FluentIcon.Bot,
                    iconTint = Palette.AccentText,
                    iconTile = true,
                    badge = if (busy) null else L10n.t("cmp.d4.agent.defaultTag"),
                    badgeColor = Palette.Accent,
                )
            }
            if (busy) {
                Spacer(Modifier.width(Space.xs))
                D4ToolButton(
                    FluentIcon.Stop,
                    onClick = onStop,
                    tint = Palette.RedText,
                    description = L10n.t("agent.stop"),
                    size = 24.dp,
                )
            }
        }
    }
}

@Composable
private fun RailActionRow(
    title: String,
    subtitle: String,
    icon: FluentIcon,
    tint: Color,
    ink: Color,
    tag: String,
    tagColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        // 行高 60 = 上 13 + 两行文字 34 + 下 13：12sp 的字在这套字体里实际排出来是 17dp 高（行高写 15/16 都压不过
        // 字体的自然行高，探针实测），按标称行高算 56 落到真实只剩 11dp。两行 34 + 内框留白 12×2 = 58，取 4 的倍数。
        Modifier.fillMaxWidth().height(60.dp).d4Edge(D4Edge.INNER).clip(RoundedCornerShape(Radius.controlLg))
            .background(if (hovered && enabled) Palette.RowSurface.copy(alpha = 0.9f) else Palette.RowSurface)
            .border(Material.borderWidth, if (hovered && enabled) Palette.StrokeHover else Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(Radius.tile)).background(if (enabled) tint.copy(alpha = 0.16f) else Palette.Inset),
            contentAlignment = Alignment.Center,
        ) { IconBox(icon, size = 15.dp, tint = if (enabled) ink else Palette.TextSecondary) }
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp), color = if (enabled) Palette.TextPrimary else Palette.TextSecondary, maxLines = 1)
            Text(subtitle, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Space.xs))
        D4Tag(tag, tagColor, solid = true)
    }
}

@Composable
private fun GraphPortalCard(project: Project?, onOpenGraph: (GraphKind) -> Unit) {
    D4Object(Modifier.fillMaxSize().testTag("portal-card")) {
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            D4Eyebrow("PORTAL · " + L10n.t("cmp.d4.canvas.portalSub"))
        }
        Spacer(Modifier.height(Space.xs))
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            val tones = remember(project?.id, project?.commitTypes) { portalGridTones(project) }
            Column(
                Modifier.size(width = 46.dp, height = 46.dp).clip(RoundedCornerShape(Radius.tile))
                    .background(Palette.Inset)
                    .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.tile))
                    .padding(Space.xs),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tones.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { q ->
                            val c = portalToneColor(q)
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp))
                                    .background(c.copy(alpha = 0.20f))
                                    .border(Material.borderWidth, c.copy(alpha = 0.45f), RoundedCornerShape(2.dp)),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(CANVAS_INNER_INSET.dp))
            Column(Modifier.weight(1f)) {
                Text(L10n.t("cmp.d4.canvas.graphTitle"), style = Type.card.copy(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (project?.isReadable == false) L10n.t("cmp.d4.repoUnreadable") else L10n.t("cmp.d4.canvas.graphHintV4"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = if (project?.isReadable == false) Palette.RedText else Palette.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 两条链接与卡片内容左缘对齐、间距统一 12dp；上下各留 4dp。链接是没有描边的文字，按外框量：
        // 文字 17 + 行内上下各 1 → 行高 20 才让字到卡片底边正好是外框留白 24 以上（16 高时字会溢出行框 1.5dp）。
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp).height(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PortalLink(L10n.t("cmp.d4.canvas.openFull"), onClick = { onOpenGraph(GraphKind.INDEX) })
            PortalLink(L10n.t("cmp.d4.canvas.archLink"), onClick = { onOpenGraph(GraphKind.ARCH) }, secondary = true)
        }
    }
}

private fun portalGridTones(project: Project?): List<Int> {
    if (project == null) return List(16) { 4 }
    val base = project.commitTypes.flatMap { c -> List(c.count.coerceAtMost(6L).toInt()) { c.kind.length } }
    val hash = project.name.hashCode()
    return List(16) { i ->
        val activity = base.getOrNull((i * 7 + kotlin.math.abs(hash)) % base.size.coerceAtLeast(1)) ?: ((hash ushr (i % 12)) and 3)
        (activity + i) % 6
    }
}

@Composable
private fun portalToneColor(q: Int): Color = when (q % 6) {
    0 -> Palette.Shallow
    1 -> Palette.Ai
    2 -> Palette.Deep
    3 -> Palette.Accent
    4 -> Palette.Amber
    else -> Palette.Inset
}

@Composable
private fun PortalLink(text: String, onClick: () -> Unit, secondary: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.clip(RoundedCornerShape(Radius.tile)).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
            color = if (secondary) Palette.TextSecondary else if (hovered) Palette.AccentText else Palette.AccentText.copy(alpha = 0.9f),
            maxLines = 1,
        )
        if (!secondary) {
            Spacer(Modifier.width(2.dp))
            IconBox(FluentIcon.Open, size = 11.dp, tint = Palette.AccentText)
        }
    }
}

@Composable
private fun BriefNoteCard(onBrief: () -> Unit) {
    val rotation = androidx.compose.animation.core.animateFloatAsState(0f, label = "d4NoteTilt")
    val shape = RoundedCornerShape(Radius.panel)
    val linkInteraction = remember { MutableInteractionSource() }
    val linkHovered by linkInteraction.collectIsHoveredAsState()
    Box(
        Modifier.fillMaxSize().testTag("note-card").d4Edge(D4Edge.FRAME).graphicsLayer { rotationZ = rotation.value }
            .skinShadow(Radius.panel).clip(shape)
            .background(Palette.Amber.copy(alpha = 0.07f).compositeOver(Palette.Card))
            .border(Material.borderWidth, Palette.Amber.copy(alpha = 0.22f), shape)
            .padding(CANVAS_FRAME_INSET.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 眉标行 18 = 文字实际 17：16 高时字上下各溢出 0.5，到卡片顶边只剩 23.5
            Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                D4Eyebrow("NOTE · " + L10n.t("cmp.d4.canvas.embedAction"), Modifier.testTag("note-eyebrow"))
            }
            Text(L10n.t("cmp.d4.canvas.brief"), style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp), color = Palette.TextPrimary, maxLines = 1)
            Text(
                L10n.t("cmp.d4.canvas.briefHintV4"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.height(18.dp).clip(RoundedCornerShape(Radius.tile)).hoverable(linkInteraction)
                    .clickable(interactionSource = linkInteraction, indication = null, onClick = onBrief)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    L10n.t("cmp.d4.canvas.generateBrief"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold),
                    color = if (linkHovered) Palette.AmberText else Palette.AmberText.copy(alpha = 0.92f),
                    maxLines = 1,
                )
                Spacer(Modifier.width(Space.xs))
                IconBox(FluentIcon.ArrowRight, size = 11.dp, tint = Palette.AmberText)
            }
        }
    }
}

@Composable
private fun StampCardV4(receipt: canopy.engine.UpdateReceipt?, busy: Boolean, lastError: String?) {
    val stamp = canvasStamp(receipt, busy, lastError)
    val tone = when (stamp.tone) {
        StampTone.OK -> Palette.Green
        StampTone.WARN -> Palette.Amber
        StampTone.RUNNING -> Palette.Accent
        StampTone.IDLE -> Palette.Inlay
    }
    val inkCol = when (stamp.tone) {
        StampTone.OK -> Palette.GreenText
        StampTone.WARN -> Palette.AmberText
        StampTone.RUNNING -> Palette.AccentText
        StampTone.IDLE -> Palette.TextSecondary
    }
    val icon = when (stamp.tone) {
        StampTone.OK -> FluentIcon.CheckmarkCircle
        StampTone.WARN -> FluentIcon.Warning
        StampTone.RUNNING -> FluentIcon.ArrowSync
        StampTone.IDLE -> FluentIcon.Clock
    }
    val shape = RoundedCornerShape(Radius.controlLg)
    Row(
        Modifier.fillMaxSize().d4Edge(D4Edge.FRAME).clip(shape).background(Palette.Card)
            .border(Material.borderWidth, if (stamp.tone == StampTone.IDLE) Palette.Stroke else tone.copy(alpha = 0.45f), shape)
            .padding(horizontal = CANVAS_FRAME_INSET.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(Radius.tile)).background(tone.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { IconBox(icon, size = 14.dp, tint = inkCol) }
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            val at = receipt?.at?.takeIf { it.isNotBlank() }?.let { " · ${clockLabelIso(it)}" }.orEmpty()
            Text(
                L10n.t("cmp.d4.canvas.receipt") + at,
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
                color = Palette.TextSecondary,
                maxLines = 1,
            )
            val line = buildString {
                append(stamp.title)
                if (stamp.subtitle.isNotBlank()) append(" · ").append(stamp.subtitle)
            }
            Text(
                line,
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = if (stamp.tone == StampTone.WARN) Palette.AmberText else Palette.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ══════════════════ 通用小标签 / 步骤条 ══════════════════

@Composable
internal fun CanvasTag(text: String, color: Color, solid: Boolean = false, modifier: Modifier = Modifier) {
    // 配色与 D4Tag 同源（tagInks）
    val inks = tagInks(color, solid)
    val fg = inks.fg
    val bg = inks.bg
    val border = inks.border
    Row(
        modifier.d4Edge(D4Edge.CONTROL).clip(RoundedCornerShape(999.dp)).background(bg)
            .then(if (border != Color.Transparent) Modifier.border(Material.borderWidth, border, RoundedCornerShape(999.dp)) else Modifier)
            .padding(horizontal = Space.xs, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = Type.micro.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
            color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AgentStepBars(states: List<AgentStepState>, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        val safe = if (states.isEmpty()) listOf(AgentStepState.TODO) else states
        safe.forEach { st ->
            val c = when (st) {
                AgentStepState.DONE -> Palette.Green
                AgentStepState.CURRENT_WAIT -> Palette.Amber
                AgentStepState.CURRENT_AI -> Palette.Ai
                AgentStepState.FAILED -> Palette.Red
                AgentStepState.TODO -> Palette.StrokeHover
            }
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(999.dp)).background(c))
        }
    }
}

@Composable
private fun AgentStatusLabel(run: CanvasAgentRun): Pair<String, Color> = when {
    run.waiting -> L10n.t("cmp.d4.thread.waitPermissionShort") to Palette.Amber
    run.status == canopy.ai.AiOperationStatus.RUNNING -> L10n.t("cmp.d4.thread.running") to Palette.Ai
    run.status == canopy.ai.AiOperationStatus.SUCCEEDED -> L10n.t("cmp.d4.thread.done") to Palette.Green
    run.status == canopy.ai.AiOperationStatus.FAILED -> L10n.t("cmp.d4.thread.failed") to Palette.Red
    run.status == canopy.ai.AiOperationStatus.CANCELLED -> L10n.t("cmp.d4.canvas.op.statusCancelled") to Palette.TextSecondary
    run.status == canopy.ai.AiOperationStatus.DEGRADED -> L10n.t("cmp.d4.thread.degraded") to Palette.TextSecondary
    else -> L10n.t("cmp.d4.thread.idle") to Palette.TextSecondary
}

// ══════════════════ 中列：操作记录主面板 ══════════════════

@Composable
private fun OperationLogPanel(
    project: Project?,
    rows: List<CanvasOpRow>,
    counts: Map<CanvasOpFilter, Int>,
    filter: CanvasOpFilter,
    openChildren: List<ActiveChild>,
    gitLog: canopy.engine.GitLogPayload?,
    hasAgents: Boolean,
    busy: Boolean,
    onFilter: (CanvasOpFilter) -> Unit,
    onGitPill: () -> Unit,
    onRow: (CanvasOpRow, Int) -> Unit,
    onLatestRow: (hash: String, index: Int) -> Unit,
    onGitTreeLink: () -> Unit,
) {
    // 四边 24（D4Object 默认）：与纯函数里的 OPS_PAD_* 同值，gitMiniRect / opRowRect / opsFooterRect 钉在它上面
    D4Object(Modifier.fillMaxSize().testTag("ops-card")) {
        // 标题行（固定 40 高，和纯函数里的 OPS_HEAD_H / OPS_ROWS_START 对齐）：标题 13sp 实排 19 + 间距 2 + 副标 17 = 38，
        // 36 高时这一列上下各被切 1dp；40 让它放得下且字到卡片顶边 ≥ 外框留白 24。
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(26.dp).clip(RoundedCornerShape(Radius.tile)).background(Palette.Accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.History, size = 15.dp, tint = Palette.AccentText) }
            Spacer(Modifier.width(Space.xs))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        L10n.t("cmp.d4.canvas.op.title"),
                        style = Type.card.copy(fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                        color = Palette.TextPrimary, maxLines = 1,
                    )
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp)).background(Palette.RowSurface)
                            .padding(horizontal = Space.xs),
                    ) {
                        Text(
                            rows.size.toString(),
                            style = Type.micro.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                            color = Palette.TextSecondary, maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    L10n.t("cmp.d4.canvas.op.sub"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.xs))
            GitStatusPill(project, busy, onGitPill)
        }
        Spacer(Modifier.height(4.dp))
        // 筛选行（固定 22 高）
        Row(
            Modifier.fillMaxWidth().height(22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            CanvasOpFilter.entries.forEach { f ->
                val selected = f == filter
                val label = when (f) {
                    CanvasOpFilter.ALL -> L10n.t("cmp.d4.canvas.op.all")
                    CanvasOpFilter.AI -> L10n.t("cmp.d4.canvas.op.filterAi")
                    CanvasOpFilter.UPDATE -> L10n.t("cmp.d4.canvas.op.filterUpdate")
                    CanvasOpFilter.GIT -> L10n.t("cmp.d4.canvas.op.filterGit")
                    CanvasOpFilter.DOC -> L10n.t("cmp.d4.canvas.op.filterDoc")
                }
                val interaction = remember(f) { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                Row(
                    Modifier.height(22.dp).d4Edge(D4Edge.CONTROL).clip(RoundedCornerShape(Radius.tile))
                        .background(
                            when {
                                selected -> Palette.RowSurface
                                hovered -> Palette.RowSurface.copy(alpha = 0.55f)
                                else -> Color.Transparent
                            },
                        )
                        .then(
                            if (selected) Modifier.border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.tile))
                            else Modifier,
                        )
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null) { onFilter(f) }
                        .padding(horizontal = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (f == CanvasOpFilter.AI && counts[CanvasOpFilter.AI] ?: 0 > 0) {
                        Box(Modifier.size(5.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Amber))
                    }
                    Text(
                        label,
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                        color = if (selected) Palette.TextPrimary else Palette.TextSecondary, maxLines = 1, softWrap = false,
                    )
                    Text(
                        (counts[f] ?: 0).toString(),
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 操作行（剩余高度，可滚动；固定 OPS_ROW_H 高 / 4 间距，与 opRowRect 对齐）
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (rows.isEmpty()) {
                D4EmptyNote(L10n.t("cmp.d4.canvas.op.empty"), Modifier.fillMaxWidth())
            } else {
                rows.forEachIndexed { idx, row ->
                    CanvasOpRowView(
                        row = row,
                        selected = openChildren.any { it.source == CanvasChildSource.OP_ROW && it.sourceKey == row.id },
                        onClick = { onRow(row, idx) },
                    )
                }
            }
        }
        // Git 最新提交小栏目（固定 92 高，和 gitMiniRect / GIT_MINI_H 同值）；行区到小栏目 4dp（OPS_ROWS_BOTTOM_GAP 同值）
        Spacer(Modifier.height(OPS_ROWS_BOTTOM_GAP.dp))
        GitMiniSection(
            project = project,
            gitLog = gitLog,
            onOpenTree = onGitTreeLink,
            onOpenRow = onLatestRow,
        )
        Spacer(Modifier.height(OPS_FOOT_GAP.dp))
        Row(Modifier.fillMaxWidth().height(OPS_FOOT_H.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                L10n.t("cmp.d4.canvas.op.foot", counts[CanvasOpFilter.ALL] ?: rows.size),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag("ops-foot-left"),
            )
            Text(
                if (hasAgents) L10n.t("cmp.d4.canvas.op.hintAi") else L10n.t("cmp.d4.canvas.op.hintNoAi"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GitStatusPill(project: Project?, busy: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val enabled = project?.isGit == true && !busy
    // 与 Git 面板头、内联表单的文件数同源（canvasGitStatus：dirty.ok 时用原始 modified/untracked，托管文档的改动也算）。
    // 原来这里单读 userDirtyCount：真窗口里画板胶囊写「0 修改 / 3 未跟踪」、右侧 Git 面板写「1 修改 / 3 未跟踪」，同一个数两个出处。
    val status = canvasGitStatus(project)
    val mod = status.modified
    val untracked = status.untracked
    val label = if (mod != null && untracked != null) L10n.t("cmp.d4.canvas.gitPill", mod, untracked) else "git · ${mod ?: "?"} / ${untracked ?: "?"}"
    Row(
        Modifier.d4Edge(D4Edge.CONTROL).width(176.dp).height(24.dp).clip(RoundedCornerShape(999.dp))
            .background(Palette.Amber.copy(alpha = 0.10f))
            .border(Material.borderWidth, Palette.Amber.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconBox(FluentIcon.BranchFork, size = 11.dp, tint = Palette.AmberText)
        Text(
            label,
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
            color = if (hovered && enabled) Palette.AmberText else Palette.AmberText.copy(alpha = 0.9f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconBox(FluentIcon.ChevronDown, size = 10.dp, tint = Palette.AmberText.copy(alpha = 0.8f))
    }
}

@Composable
private fun CanvasOpRowView(row: CanvasOpRow, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember(row.id) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val toneColor = when (row.tone) {
        CanvasOpTone.WAITING -> Palette.Amber
        CanvasOpTone.RUNNING -> Palette.Ai
        CanvasOpTone.DONE -> Palette.Green
        CanvasOpTone.FAILED -> Palette.Red
        CanvasOpTone.NEUTRAL -> Palette.TextSecondary
    }
    val toneInk = when (row.tone) {
        CanvasOpTone.WAITING -> Palette.AmberText
        CanvasOpTone.RUNNING -> Palette.AiText
        CanvasOpTone.DONE -> Palette.GreenText
        CanvasOpTone.FAILED -> Palette.RedText
        CanvasOpTone.NEUTRAL -> Palette.TextSecondary
    }
    val baseBg = when (row.tone) {
        CanvasOpTone.WAITING -> Palette.Amber.copy(alpha = 0.08f).compositeOver(Palette.Inset)
        CanvasOpTone.RUNNING -> Palette.Ai.copy(alpha = 0.08f).compositeOver(Palette.Inset)
        else -> Palette.Inset
    }
    val bg = if (hovered) Palette.RowSurface else baseBg
    val border = when {
        selected -> Palette.Amber.copy(alpha = 0.55f)
        row.tone == CanvasOpTone.WAITING -> Palette.Amber.copy(alpha = 0.34f)
        row.tone == CanvasOpTone.RUNNING -> Palette.Ai.copy(alpha = 0.30f)
        else -> Palette.Stroke
    }
    val shape = RoundedCornerShape(Radius.controlLg)
    Box(
        Modifier.fillMaxWidth().height(OPS_ROW_H.dp).d4Edge(D4Edge.INNER).clip(shape).background(bg)
            .border(Material.borderWidth, border, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        if (row.kind == CanvasOpKind.AI) {
            Box(
                Modifier.align(Alignment.CenterStart).padding(vertical = Space.sm).width(2.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp)).background(toneColor),
            )
        }
        Row(
            Modifier.fillMaxSize().padding(horizontal = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(Radius.tile))
                    .background(toneColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                val icon = when (row.kind) {
                    CanvasOpKind.UPDATE -> FluentIcon.Board
                    CanvasOpKind.DOC -> FluentIcon.DocumentText
                    CanvasOpKind.GIT -> FluentIcon.BranchFork
                    CanvasOpKind.AI -> FluentIcon.Bot
                }
                IconBox(icon, size = 14.dp, tint = toneInk)
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(
                        row.title,
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                        color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (row.kind == CanvasOpKind.AI) {
                        val agent = row.actor.substringBefore(" · ").ifBlank { "Agent" }.removeSuffix(" Agent")
                        CanvasTag("AI · $agent", toneColor)
                    }
                }
                Text(
                    "${row.time} · ${row.actor} · ${row.summary}",
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.xs))
            Text(
                row.status,
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                color = toneInk, maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(2.dp))
            IconBox(FluentIcon.ChevronRight, size = 10.dp, tint = toneInk.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun GitMiniSection(
    project: Project?,
    gitLog: canopy.engine.GitLogPayload?,
    onOpenTree: () -> Unit,
    onOpenRow: (hash: String, index: Int) -> Unit,
) {
    val shape = RoundedCornerShape(Radius.controlLg)
    val latest = remember(project, gitLog) { latestGitRows(project, gitLog, 2) }
    val interaction = remember { MutableInteractionSource() }
    val linkHovered by interaction.collectIsHoveredAsState()
    Column(
        // testTag 放在 padding 之前：语义边界 = 小栏目外框（含内边距），判据才能量「标题到顶边」的距离。
        Modifier.fillMaxWidth().height(GIT_MINI_H.dp).d4Edge(D4Edge.INNER).testTag("git-mini").clip(shape).background(Palette.Inset)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(start = CANVAS_INNER_INSET.dp, end = CANVAS_INNER_INSET.dp, top = CANVAS_INNER_INSET.dp, bottom = 14.dp),
    ) {
        // 标题行 18 = 文字实际 17（16 高时字溢出 0.5，到小栏目顶边只剩 11.5）
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBox(FluentIcon.BranchFork, size = 10.dp, tint = Palette.TextSecondary)
            Spacer(Modifier.width(4.dp))
            Text(
                "GIT · " + L10n.t("cmp.d4.canvas.git.latest").uppercase(),
                style = Type.micro.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp),
                color = Palette.TextSecondary, maxLines = 1, modifier = Modifier.weight(1f).testTag("git-mini-title"),
            )
            Row(
                Modifier.clip(RoundedCornerShape(Radius.tile)).hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null, onClick = onOpenTree),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    L10n.t("cmp.d4.canvas.git.fullTree"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = if (linkHovered) Palette.AccentText else Palette.AccentText.copy(alpha = 0.92f),
                    maxLines = 1,
                )
                Spacer(Modifier.width(2.dp))
                IconBox(FluentIcon.Open, size = 9.dp, tint = Palette.AccentText)
            }
        }
        Spacer(Modifier.height(2.dp))
        Box(Modifier.fillMaxWidth().height(44.dp)) {
            if (latest.isEmpty()) {
                Text(
                    L10n.t("cmp.d4.canvas.git.latestNone"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary,
                    modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = Space.xs),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            } else {
                Column(Modifier.fillMaxWidth()) {
                    latest.take(2).forEachIndexed { idx, item ->
                        val rowInteraction = remember(item.hash, idx) { MutableInteractionSource() }
                        val hovered by rowInteraction.collectIsHoveredAsState()
                        Row(
                            Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(4.dp))
                                .background(if (hovered) Palette.RowSurface else Color.Transparent)
                                .hoverable(rowInteraction)
                                .clickable(interactionSource = rowInteraction, indication = null) { onOpenRow(item.hash, idx) }
                                .padding(horizontal = Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            val dot = if (idx % 2 == 0) Palette.Accent else Palette.Deep
                            val hashInk = if (idx % 2 == 0) Palette.AccentText else Palette.DeepText
                            Box(Modifier.width(10.dp), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(5.dp).clip(RoundedCornerShape(999.dp)).background(dot))
                            }
                            Text(
                                item.hash,
                                style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                                color = hashInk, maxLines = 1, softWrap = false,
                            )
                            Text(
                                item.subject,
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
                                color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${item.refLabel} · ${item.time}",
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ══════════════════ 右列：执行记录 / 文档堆 / 仓库脉搏 ══════════════════

@Composable
private fun AgentLaneCard(
    runs: List<CanvasAgentRun>,
    layout: Map<CanvasObjectId, CanvasRect>,
    busy: Boolean,
    activeRunIds: Set<String>,
    onStop: () -> Unit,
    onOpenRun: (run: CanvasAgentRun, index: Int) -> Unit,
) {
    D4Object(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(18.dp).testTag("exec-header-row"), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(Palette.Ai.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(FluentIcon.Bot, size = 11.dp, tint = Palette.AiText) }
            Spacer(Modifier.width(4.dp))
            Text(
                L10n.t("cmp.d4.canvas.exec.title"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                color = Palette.TextPrimary, maxLines = 1,
            )
            Spacer(Modifier.width(Space.xs))
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(Palette.Ai.copy(alpha = 0.14f))
                    .padding(horizontal = Space.xs),
            ) {
                Text(
                    runs.size.toString(),
                    style = Type.micro.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = Palette.AiText, maxLines = 1,
                )
            }
            if (runs.isNotEmpty()) {
                // 英文说明比中文长一倍；占满剩余宽度并靠右，超长省略而不是无省略静默裁掉。
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        L10n.t("cmp.d4.canvas.exec.derived"),
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                        color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("exec-header-derived"),
                    )
                }
            }
        }
        if (runs.isEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Row(
                Modifier.fillMaxWidth().weight(1f).d4Edge(D4Edge.INNER).clip(RoundedCornerShape(Radius.controlLg))
                    .background(Palette.BgBase)
                    .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
                    .padding(CANVAS_INNER_INSET.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                IconBox(FluentIcon.Bot, size = 12.dp, tint = Palette.TextSecondary)
                Text(
                    L10n.t("cmp.d4.canvas.exec.empty"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Spacer(Modifier.height(Space.sm))
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                runs.take(2).forEachIndexed { idx, run ->
                    AgentRunCard(
                        run = run,
                        selected = run.id in activeRunIds,
                        onClick = { onOpenRun(run, idx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AgentRunCard(run: CanvasAgentRun, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember(run.id) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val (statusText, statusColor) = AgentStatusLabel(run)
    val states = remember(run.steps, run.stepDone, run.waiting, run.status) { agentStepStates(run) }
    val shape = RoundedCornerShape(Radius.controlLg)
    val border = when {
        selected -> Palette.Accent.copy(alpha = 0.65f)
        run.waiting -> Palette.Amber.copy(alpha = 0.34f)
        run.status == canopy.ai.AiOperationStatus.RUNNING -> Palette.Ai.copy(alpha = 0.34f)
        else -> Palette.Stroke
    }
    // 卡高 78 = 内框留白 12×2 + 标题行 18 + 说明 17(+1) + 底行 18；74 高时底行（15）装不下 17 的字，
    // 「打开」到卡片底边只剩 11。
    Column(
        Modifier.fillMaxWidth().height(AGENT_CARD_H.dp).d4Edge(D4Edge.INNER).clip(shape)
            .background(if (hovered) Palette.RowSurface else Palette.Inset)
            .border(Material.borderWidth, border, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(Space.md),
    ) {
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                run.title,
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            CanvasTag(statusText, statusColor)
        }
        Text(
            "${run.agentLabel} · ${run.stepDone}/${run.stepTotal} " + L10n.t("cmp.d4.canvas.exec.stepsUnit"),
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
            color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            AgentStepBars(states, Modifier.weight(1f), height = 3.dp)
            Text(
                L10n.t("cmp.d4.canvas.exec.open"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                color = Palette.AccentText, maxLines = 1, softWrap = false,
            )
            IconBox(FluentIcon.Open, size = 9.dp, tint = Palette.AccentText)
        }
    }
}

@Composable
private fun DocsStackCard(
    entries: List<DocSyncEntry>,
    layout: Map<CanvasObjectId, CanvasRect>,
    activeDocs: Set<String>,
    onOpenDoc: (entry: DocSyncEntry, index: Int) -> Unit,
) {
    val synced = docSyncSyncedCount(entries)
    D4Object(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            D4Eyebrow("STACK · " + L10n.t("cmp.d4.canvas.docsShort"))
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                Text(
                    L10n.t("cmp.d4.canvas.doc.syncCount", entries.size),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
        when {
            entries.isEmpty() -> {
                D4EmptyNote(L10n.t("cmp.d4.canvas.docsNone"), Modifier.fillMaxWidth())
                Spacer(Modifier.weight(1f))
            }
            else -> Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                entries.forEachIndexed { idx, entry ->
                    val interaction = remember(entry.file) { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    val selected = entry.file in activeDocs
                    Row(
                        Modifier.fillMaxWidth().height(DOC_ROW_H.dp).d4Edge(D4Edge.INNER).clip(RoundedCornerShape(Radius.tile))
                            .background(if (hovered) Palette.RowSurface else Palette.Inset)
                            .then(
                                if (selected) Modifier.border(Material.borderWidth, Palette.Accent.copy(alpha = 0.5f), RoundedCornerShape(Radius.tile))
                                else Modifier,
                            )
                            .hoverable(interaction)
                            .clickable(interactionSource = interaction, indication = null) { onOpenDoc(entry, idx) }
                            .padding(horizontal = Space.md)
                            // 点击 = 定位：已打开的文档再点一下是跳到那扇窗，不是再开一扇
                            .testTag("doc-row-${entry.file}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconBox(FluentIcon.DocumentText, size = 11.dp, tint = Palette.TextSecondary)
                        Text(
                            entry.file,
                            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                            color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val tagText = docSyncStateTagKey(entry.state)?.let(L10n::t) ?: "?"
                        val tagColor = when (entry.state) {
                            DocSyncState.CURRENT -> Palette.Green
                            DocSyncState.MISSING -> Palette.Amber
                            DocSyncState.UNREADABLE -> Palette.Red
                            DocSyncState.EMPTY, DocSyncState.UNKNOWN -> Palette.Inlay
                        }
                        CanvasTag(tagText, tagColor)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        // 底行 18 = 文字实际 17（16 高时字下溢 0.5，到卡片底边只剩 23.5）
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (entries.isNotEmpty()) L10n.t("cmp.d4.canvas.doc.syncOpenHint") else "",
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (entries.isNotEmpty()) {
                Text(
                    L10n.t("cmp.d4.canvas.doc.allSynced", synced, entries.size),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PulseCard(project: Project?) {
    val facts = remember(project) { pulseFacts(project) }
    val coverage = remember(project) { docCoveragePercent(project) }
    D4Object(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            D4Eyebrow("PULSE · " + L10n.t("cmp.d4.canvas.pulseShort"))
        }
        Spacer(Modifier.height(Space.xs))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                PulseCell(facts.branches?.toString() ?: "?", L10n.t("cmp.d4.canvas.pulseBranches"), Modifier.weight(1f), "branches")
                PulseCell(facts.commits?.toString() ?: "?", L10n.t("cmp.d4.canvas.pulseCommits"), Modifier.weight(1f), "commits")
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                PulseCell(facts.dirty?.toString() ?: "?", L10n.t("cmp.d4.canvas.pulseDirty"), Modifier.weight(1f), "dirty")
                PulseCell(coverage?.let { "$it%" } ?: "?", L10n.t("cmp.d4.canvas.pulseCoverage"), Modifier.weight(1f), "coverage")
            }
        }
    }
}

@Composable
private fun PulseCell(value: String, label: String, modifier: Modifier, tag: String) {
    val shape = RoundedCornerShape(Radius.tile)
    Column(
        // weight 只分配主轴高度，不补宽度：不 fillMaxWidth 时格子宽度跟着文字长短走，
        // 四个脉搏格会一宽一窄对不齐、贴边也不一致（用户实拍指出）；这里让格子铺满各自的半列。
        modifier.fillMaxWidth().testTag("pulse-cell-$tag").d4Edge(D4Edge.INNER).clip(shape).background(Palette.Inset)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(CANVAS_INNER_INSET.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(value, style = Type.label.copy(fontSize = 15.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold), color = Palette.TextPrimary, maxLines = 1)
        Text(label, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ══════════════════ 子面板层：多面板并排 + 用户拖拽调尺寸 ══════════════════

/**
 * 右侧关联子面板层（画板内展开、非弹窗）。面板宽度/高度可由用户拖拽右缘/底缘/角点调整：
 * 文档同步面板默认按「最大适配」开大（584×920），其余面板默认 340×820；跨度存
 * [panelSpansState]，只在本层 / 场景布局 / 绘制期读——拖拽改尺寸只重组这一层，
 * 主画板卡片与平移缩放不受影响。任何面板处于放大态时整层不渲染（放大浮层盖在舞台上）。
 */
@Composable
private fun CanvasChildPanelsLayer(
    openChildren: List<ActiveChild>,
    focusedKey: String?,
    panelSpansState: State<Map<String, CanvasPanelSpan>>,
    resolvedSources: Map<String, CanvasRect>,
    host: ChildHostParams,
    sheetScaleState: State<Float>,
    onClosePanel: (String) -> Unit,
    onOpenPanel: (ActiveChild) -> Unit,
    onResizePanel: (String, Float, Float) -> Unit,
    onResizeStarted: () -> Unit,
    onResizeFinished: () -> Unit,
    onToggleMaximize: (String) -> Unit,
) {
    val spans = openChildren.map { panelSpansState.value[it.panelKey] ?: canvasPanelDefaultSize(it.kind == CanvasChildKind.DOC) }
    // 主画板拖大时子面板整体右移：scene 记住 sheetScale，只有位置变了的面板重组。
    val sheetScale = sheetScaleState.value
    val scene = remember(openChildren, spans, sheetScale) { canvasScene(openChildren.size, spans, sheetScale) }
    // 拖拽冻结：拖拽中的面板内容锁在起点尺寸（不随拖拽帧重排——大文档逐帧重排是卡顿根因），
    // 面板外框实时跟随鼠标（与拖窗口边框同体验），松手后内容按最终跨度重排一次。
    val frozenSpansState = remember { mutableStateOf<Map<String, CanvasPanelSpan>>(emptyMap()) }
    // 只捕获稳定引用（remember 的 State + 层参数 lambda），Compose 会记忆这两个 lambda，
    // 拖拽帧里未变化的面板才能整体跳过重组。
    val freezePanel: (String, CanvasPanelSpan) -> Unit = { key, span ->
        frozenSpansState.value = frozenSpansState.value + (key to span)
        onResizeStarted()
    }
    val unfreezePanel: (String) -> Unit = { key ->
        frozenSpansState.value = frozenSpansState.value - key
        onResizeFinished()
    }
    openChildren.forEachIndexed { panelIndex, child ->
        val childRect = scene.children.getOrNull(panelIndex) ?: return@forEachIndexed
        // 每个面板独立重组域 + 稳定 key：拖拽帧只有被拖的面板（及其后面的面板位置）变化，
        // 其余面板参数不变直接跳过重组；活动连线只做绘制。
        key(child.panelKey) {
            CanvasChildPanelItem(
                child = child,
                childRect = childRect,
                accent = childAccent(child, host.runs, host.opRows),
                focused = child.panelKey == focusedKey,
                frozenSpansState = frozenSpansState,
                onFreeze = freezePanel,
                onUnfreeze = unfreezePanel,
                host = host,
                onClose = onClosePanel,
                onOpenPanel = onOpenPanel,
                onResizePanel = onResizePanel,
                onResizeStarted = onResizeStarted,
                onResizeFinished = onResizeFinished,
                resizable = true,
                maximized = false,
                onToggleMaximize = onToggleMaximize,
            )
        }
    }

    // ── 活动连线：每个已打开面板各一条（端口落在对应子组件左缘，宽高变化跟手）──
    openChildren.forEachIndexed { panelIndex, child ->
        val src = resolvedSources[child.panelKey] ?: return@forEachIndexed
        ActiveWireOverlay(
            key = child.panelKey,
            sourceRect = src,
            panelIndex = panelIndex,
            zone = canvasSourceZone(src),
            color = childAccent(child, host.runs, host.opRows),
            panelSpans = spans,
            // 绘制期读：主画板拖拽帧里连线端口跟着卡片走，只重绘不重组。
            sheetScale = { sheetScaleState.value },
        )
    }
}

/**
 * 放大态的面板：铺满舞台（扣掉边距）、**不随场景缩放**，内容按 100% 重新排版。
 * 这才是「自适应大小」——不是把面板按倍率放大（字会糊），而是给它整块舞台让它自己重排：
 * 文档行宽随窗口变、一屏能看到的行数随窗口变。还原 = 回到场景里的跨度。
 */
@Composable
private fun MaximizedPanelOverlay(
    child: ActiveChild,
    host: ChildHostParams,
    onClose: (String) -> Unit,
    onOpenPanel: (ActiveChild) -> Unit,
    onToggleMaximize: (String) -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Palette.BgBase)
            .padding(CANVAS_STAGE_MARGIN_DP.dp)
            .testTag("canvas-maximized"),
    ) {
        CanvasChildPanelItem(
            child = child,
            childRect = CanvasRect(0f, 0f, 0f, 0f),
            accent = childAccent(child, host.runs, host.opRows),
            focused = true,
            frozenSpansState = remember { mutableStateOf<Map<String, CanvasPanelSpan>>(emptyMap()) },
            onFreeze = { _, _ -> },
            onUnfreeze = {},
            host = host,
            onClose = onClose,
            onOpenPanel = onOpenPanel,
            onResizePanel = { _, _, _ -> },
            onResizeStarted = {},
            onResizeFinished = {},
            resizable = false,
            maximized = true,
            onToggleMaximize = onToggleMaximize,
        )
    }
}

/** 单个子面板：外框 + 内容盒 + 三枚调尺寸手柄。参数全部稳定，未变化的面板在拖拽帧里整体跳过。
 *  放大态（maximized）铺满父容器、不带手柄；childRect 此时无意义。 */
@Composable
private fun CanvasChildPanelItem(
    child: ActiveChild,
    childRect: CanvasRect,
    accent: Color,
    focused: Boolean,
    frozenSpansState: State<Map<String, CanvasPanelSpan>>,
    onFreeze: (String, CanvasPanelSpan) -> Unit,
    onUnfreeze: (String) -> Unit,
    host: ChildHostParams,
    onClose: (String) -> Unit,
    onOpenPanel: (ActiveChild) -> Unit,
    onResizePanel: (String, Float, Float) -> Unit,
    onResizeStarted: () -> Unit,
    onResizeFinished: () -> Unit,
    resizable: Boolean,
    maximized: Boolean,
    onToggleMaximize: (String) -> Unit,
) {
    val key0 = child.panelKey
    val enter = remember(key0) { Animatable(if (Motion.reducedMotion) 1f else 0f) }
    LaunchedEffect(key0) {
        if (Motion.reducedMotion) enter.snapTo(1f)
        else enter.animateTo(1f, tween(Motion.duration(220), easing = Motion.easeOut))
    }
    val childShape = RoundedCornerShape(Radius.panel)
    Box(
        (if (maximized) {
            Modifier.fillMaxSize()
        } else {
            Modifier.offset(childRect.x.dp, childRect.y.dp).size(childRect.w.dp, childRect.h.dp)
        })
            .testTag("canvas-panel-$key0")
            // 面板外框 = 留白纪律的外框：内容到这圈描边 ≥ CANVAS_FRAME_INSET
            .d4Edge(D4Edge.FRAME)
            .graphicsLayer {
                alpha = enter.value
                translationX = (1f - enter.value) * 8.dp.toPx()
            }
            .skinShadow(Radius.panel)
            .clip(childShape)
            .background(Palette.Panel)
            .border(
                Material.borderWidth,
                accent.copy(alpha = if (focused) 0.62f else 0.38f).compositeOver(Palette.Stroke),
                childShape,
            ),
    ) {
        // 内容锁在拖拽起点尺寸：拖拽帧里外框实时变大、内容不重排（省掉逐帧全文换行），
        // 松手解冻后按最终跨度重排一次。冻结盒小于外框时留白、大于时被面板圆角裁切。
        val frozenSpan = if (maximized) null else frozenSpansState.value[key0]
        Box(
            Modifier.align(Alignment.TopStart)
                .then(if (frozenSpan == null) Modifier.fillMaxSize() else Modifier.size(frozenSpan.width.dp, frozenSpan.height.dp))
                // 内容自己的绘制层：外框逐帧变大时这份（冻结尺寸的）内容显示列表不重录，拖拽帧只剩外框。
                .graphicsLayer(),
        ) {
            key(child.kind, child.sourceKey, child.doc, child.runKey, child.hash) {
                CanvasChildHost(
                    active = child,
                    accent = accent,
                    host = host,
                    maximized = maximized,
                    onToggleMaximize = { onToggleMaximize(key0) },
                    onClose = { onClose(key0) },
                    onOpenDoc = { file ->
                        // 面板里点到另一份文档：同样一窗一份——已开就定位，没开就再开一扇
                        onOpenPanel(ActiveChild(
                            kind = CanvasChildKind.DOC,
                            source = child.source,
                            sourceKey = child.sourceKey,
                            sourceLabel = L10n.t("cmp.d4.canvas.doc.fromOp", file),
                            sourceRect = child.sourceRect,
                            doc = file,
                        ))
                    },
                )
            }
        }
        if (!resizable) return@Box
        // 拖拽调尺寸（与拖窗口边框同体验）：右缘拉宽 / 底缘拉高 / 角点双向，外框逐帧实时跟随；
        // 手柄在本层消费事件，画板平移不会抢。
        val span = rememberUpdatedState(CanvasPanelSpan(childRect.w, childRect.h))
        PanelResizeGrip(
            cursorMode = java.awt.Cursor.E_RESIZE_CURSOR,
            drawGrip = false,
            span = span,
            onDragStarted = { onFreeze(key0, it) },
            onResize = { w, _ -> onResizePanel(key0, w, childRect.h) },
            onDragFinished = { onUnfreeze(key0) },
            modifier = Modifier.align(Alignment.CenterEnd).width(10.dp).fillMaxHeight(),
        )
        PanelResizeGrip(
            cursorMode = java.awt.Cursor.S_RESIZE_CURSOR,
            drawGrip = false,
            span = span,
            onDragStarted = { onFreeze(key0, it) },
            onResize = { _, h -> onResizePanel(key0, childRect.w, h) },
            onDragFinished = { onUnfreeze(key0) },
            modifier = Modifier.align(Alignment.BottomStart).height(10.dp).fillMaxWidth(),
        )
        PanelResizeGrip(
            cursorMode = java.awt.Cursor.SE_RESIZE_CURSOR,
            drawGrip = true,
            span = span,
            onDragStarted = { onFreeze(key0, it) },
            onResize = { w, h -> onResizePanel(key0, w, h) },
            onDragFinished = { onUnfreeze(key0) },
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-4).dp, y = (-4).dp)
                .testTag("canvas-panel-resize-corner").size(22.dp),
        )
    }
}

/** 面板调尺寸手柄：边缘/角点小块。拖拽在手柄处消费，画板平移的 detectDragGestures 会因事件被消费而退出。
 *  起点跨度用 State 传：主画板的倍率只在布局期变，不在组合里读，拖拽帧不重组手柄所在的树。 */
@Composable
private fun PanelResizeGrip(
    cursorMode: Int,
    drawGrip: Boolean,
    span: State<CanvasPanelSpan>,
    onDragStarted: (CanvasPanelSpan) -> Unit = {},
    onResize: (Float, Float) -> Unit,
    onDragFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // pointerInput(Unit) 只启一次：拖拽起点/回调都用 rememberUpdatedState 取最新值，避免闭包陈旧。
    // ⚠ detectDragGestures 的 onDrag(change, dragAmount) 给的是**本事件增量**，不是从起点累计的量。
    // 真实鼠标一次拖动会来几十上百个细小事件；若每帧都写「起点 + 本帧增量」，面板永远只到
    // 「起点 + 最后一两像素」——表现为怎么拖都只原地颤动。必须自己把增量累计到当前跨度上。
    var dragCurrent by remember { mutableStateOf<CanvasPanelSpan?>(null) }
    val currentSpanState by rememberUpdatedState(span)
    val currentStarted by rememberUpdatedState(onDragStarted)
    val currentResize by rememberUpdatedState(onResize)
    val currentFinished by rememberUpdatedState(onDragFinished)
    // dragAmount 是手柄局部 px（已含场景缩放与密度），面板跨度是场景 dp：除回密度才是真实增量。
    val density = LocalDensity.current.density
    Box(
        modifier
            .pointerHoverIcon(PointerIcon(java.awt.Cursor.getPredefinedCursor(cursorMode)))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        val start = currentSpanState.value
                        dragCurrent = start
                        currentStarted(start)
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        val cur = dragCurrent ?: return@detectDragGestures
                        val next = CanvasPanelSpan(cur.width + drag.x / density, cur.height + drag.y / density)
                        dragCurrent = next
                        currentResize(next.width, next.height)
                    },
                    onDragEnd = { dragCurrent = null; currentFinished() },
                    onDragCancel = { dragCurrent = null; currentFinished() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (drawGrip) {
            Canvas(Modifier.size(12.dp)) {
                val color = Palette.StrokeHover
                val stroke = 1.5.dp.toPx()
                val d = size.width
                drawLine(color, Offset(0f, d), Offset(d, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(0f, d * 0.55f), Offset(d * 0.55f, 0f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(d * 0.45f, d), Offset(d, d * 0.45f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
    }
}
