// DesktopV4Canvas.kt —— 仓库任务画布：每个仓库是一块可平移/缩放的画布，物件承载真实动作与事实。
//
// 【画布纪律】坐标映射（fitScale / clampPan）、画布物件列表、线程汇总、文档堆、脉搏缺字段、回执状态
// 全在 DesktopLogic.kt 的纯函数里；这里只渲染，不写算术、不在视图里判业务规则。
// 【动作只走真实引擎/Agent 通道】更新轨道调用 model.updateProject；图谱入口打开独立图谱页；
// 便签调用 openAgent；文档/日志/脉搏读引擎 status/detail/journal；权限卡片接 AcpPermissionCenter。
// 不伪造「演示数据」：没有的东西显示空态或「?」，失败项目保留原因。

package canopy.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import canopy.agent.AcpPermissionCenter
import canopy.ai.AiOperationStatus
import canopy.engine.Project
import canopy.engine.UpdateReceipt
import canopy.ui.AppModel
import canopy.ui.FluentIcon
import canopy.ui.GraphKind
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.Liveness
import canopy.ui.MarkdownText
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.SheetPresence
import canopy.ui.SheetSurface
import canopy.ui.Space
import canopy.ui.retainLast
import canopy.ui.Type
import canopy.ui.briefTask
import canopy.ui.livenessOf
import canopy.ui.skinShadow
import kotlin.math.roundToInt

@Composable
fun DesktopCanvasPage(
    model: AppModel,
    repoName: String?,
    projects: List<Project>,
    onBack: () -> Unit,
    onOpenGraph: (GraphKind) -> Unit,
) {
    if (repoName.isNullOrBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconBox(FluentIcon.Board, size = 32.dp, tint = Palette.TextTertiary)
                Spacer(Modifier.height(Space.md))
                Text(L10n.t("cmp.d4.canvas.empty"), style = Type.body, color = Palette.TextSecondary)
            }
        }
        return
    }
    val statusProject = projects.firstOrNull { it.name == repoName }
    val detail by model.detail.collectAsState()
    val detailState by model.detailState.collectAsState()
    val detailError = (detailState as? canopy.ui.LoadState.Failed)?.reason
    val docsPayload by model.docs.collectAsState()
    val liveProject = detail?.projects?.firstOrNull { it.name == repoName } ?: statusProject
    val busy by model.busyAction.collectAsState()
    val lastError by model.lastError.collectAsState()
    val lastResult by model.lastResult.collectAsState()
    val lastUpdate by model.lastUpdate.collectAsState()
    val refreshing by model.refreshing.collectAsState()
    val graphRendering by model.graphRendering.collectAsState()
    val aiEntries by model.aiOperations.entries.collectAsState()
    val pendingPermission by AcpPermissionCenter.pending.collectAsState()
    val gitFeedback by model.gitFeedback.collectAsState()
    val liveness = liveProject?.let { livenessOf(it) } ?: Liveness.UNKNOWN
    var openDoc by remember(repoName) { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        // ── 页头：仓库标题 + 状态 + 返回 / 刷新 / 日志 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            D4ToolButton(FluentIcon.ArrowLeft, onClick = onBack, label = L10n.t("cmp.d4.canvas.back"))
            Spacer(Modifier.width(Space.md))
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(Radius.control))
                    .background(if (liveProject?.isReadable == false) Palette.Red.copy(alpha = 0.16f) else Palette.Accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                IconBox(
                    if (liveProject?.isReadable == false) FluentIcon.Warning else FluentIcon.Folder,
                    size = 17.dp,
                    tint = if (liveProject?.isReadable == false) Palette.RedText else Palette.AccentText,
                )
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(repoName, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(Space.sm))
                    val liveColor = when (liveness) {
                        Liveness.NEEDS_ACTION -> Palette.Amber
                        Liveness.UNREADABLE -> Palette.Red
                        Liveness.RECENT -> Palette.Green
                        else -> Palette.TextTertiary
                    }
                    D4Tag(repoStatusLabel(liveProject ?: Project(name = repoName)), liveColor, dot = liveness == Liveness.RECENT)
                }
                Text(
                    buildString {
                        liveProject?.currentBranch?.takeIf { it.isNotBlank() }?.let { append("分支 $it · ") }
                        append(liveProject?.path.orEmpty().ifBlank { "路径未披露" })
                    },
                    style = Type.label, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (graphRendering != null) {
                D4Tag(L10n.t("cmp.detail.graphRendering"), Palette.Ai, dot = true)
                Spacer(Modifier.width(Space.sm))
            }
            D4ToolButton(FluentIcon.ArrowSync, onClick = { model.refreshAll() }, enabled = !refreshing, label = L10n.t("toolbar.refresh"))
            Spacer(Modifier.width(Space.xs))
            D4ToolButton(FluentIcon.History, onClick = { model.openAiLog() }, label = L10n.t("cmp.ai.logTitle"))
            Spacer(Modifier.width(Space.xs))
            CanvasGitMenu(
                enabled = liveProject?.isGit == true && !busy,
                onCommit = { model.openCommitSheet(repoName) },
                onOp = { op -> model.gitOp(op, repoName) },
            )
        }
        (lastError ?: detailError)?.let { err ->
            D4Inset(
                Modifier.fillMaxWidth().padding(horizontal = Space.xl).padding(bottom = Space.sm),
            ) {
                IconBox(FluentIcon.Warning, size = 16.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.sm))
                Text(err, style = Type.label, color = Palette.AmberText, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        gitFeedback?.takeIf { it.project == repoName }?.let { fb ->
            D4Inset(Modifier.fillMaxWidth().padding(horizontal = Space.xl).padding(bottom = Space.sm)) {
                IconBox(if (fb.ok) FluentIcon.CheckmarkCircle else FluentIcon.Warning, size = 16.dp, tint = if (fb.ok) Palette.GreenText else Palette.AmberText)
                Spacer(Modifier.width(Space.sm))
                Text(
                    "git ${fb.op} $repoName：${fb.text.trim().take(240).ifEmpty { if (fb.ok) "引擎无输出" else "引擎未给出原因" }}",
                    style = Type.micro, color = if (fb.ok) Palette.TextSecondary else Palette.AmberText,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // ── 画布视口 ──
        CanvasViewport(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space.md),
            repoName = repoName,
            project = liveProject,
            detailLoading = detailState is canopy.ui.LoadState.Loading,
            docsPayload = docsPayload,
            busy = busy,
            lastUpdate = lastUpdate,
            lastError = lastError,
            lastResult = lastResult,
            threads = repoThreads(aiEntries, repoName),
            pendingPermission = pendingPermission,
            onShallow = { model.updateProject(repoName, false) },
            onDeep = { model.updateProject(repoName, true) },
            onStop = { model.stopUpdate() },
            onOpenGraph = onOpenGraph,
            onBrief = { model.openAgent(briefTask(repoName), L10n.t("cmp.d4.canvas.brief")) },
            onOpenCommit = { model.openCommitSheet(repoName) },
            onOpenLog = { model.openAiLog() },
            onOpenDoc = { openDoc = it },
        )
    }

    // 文档阅读器：引擎 docs 返回的原始 Markdown 经原生 MarkdownText 渲染（不起 WebView）。
    val shownDoc = retainLast(openDoc)
    SheetPresence(present = openDoc != null, onDismissRequest = { openDoc = null }) { motion ->
        SheetSurface(Modifier.fillMaxWidth(0.72f).fillMaxHeight(0.84f), motion) {
            val file = shownDoc.orEmpty()
            val content = docsPayload?.docs?.firstOrNull { it.file == file }
            val unreadable = docsPayload?.unreadable.orEmpty()
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(file.ifBlank { L10n.t("detail.managedDocs") }, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(repoName, style = Type.label, color = Palette.TextSecondary)
                    }
                    D4ToolButton(FluentIcon.Dismiss, onClick = { openDoc = null }, description = L10n.t("common.close"))
                }
                Spacer(Modifier.height(Space.sm))
                if (file.isNotBlank() && file in unreadable) {
                    D4Inset(Modifier.fillMaxWidth()) {
                        IconBox(FluentIcon.Warning, size = 16.dp, tint = Palette.AmberText)
                        Spacer(Modifier.width(Space.sm))
                        Text(L10n.t("cmp.detail.docsUnreadable", file), style = Type.label, color = Palette.AmberText)
                    }
                } else if (content == null) {
                    D4EmptyNote(L10n.t("cmp.detail.docsNoContent"))
                } else if (content.content.isBlank()) {
                    D4EmptyNote(L10n.t("cmp.detail.emptyFile"))
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        MarkdownText(content.content, Modifier.fillMaxWidth(), style = Type.body)
                    }
                }
            }
        }
    }
}

/** 画布页头的 Git 操作菜单（C8 白名单五操作 + 提交单入口；失败原因由模型 gitFeedback 带状展示）。 */
@Composable
private fun CanvasGitMenu(enabled: Boolean, onCommit: () -> Unit, onOp: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        D4ToolButton(FluentIcon.BranchFork, onClick = { open = true }, label = "Git", enabled = enabled)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Palette.Popover) {
            DropdownMenuItem(
                text = { Text(L10n.t("gitop.commit"), style = Type.body) },
                onClick = { open = false; onCommit() },
            )
            listOf(
                "pull" to "gitop.pull",
                "push" to "gitop.push",
                "fetch" to "gitop.fetch",
                "stash" to "gitop.stash",
                "unstash" to "gitop.unstash",
            ).forEach { (op, key) ->
                DropdownMenuItem(
                    text = { Text(L10n.t(key), style = Type.body) },
                    onClick = { open = false; onOp(op) },
                )
            }
        }
    }
}

@Composable
private fun CanvasViewport(
    modifier: Modifier,
    repoName: String,
    project: Project?,
    detailLoading: Boolean,
    docsPayload: canopy.engine.DocsPayload?,
    busy: Boolean,
    lastUpdate: UpdateReceipt?,
    lastError: String?,
    lastResult: String?,
    threads: List<ThreadSummary>,
    pendingPermission: canopy.agent.PendingPermission?,
    onShallow: () -> Unit,
    onDeep: () -> Unit,
    onStop: () -> Unit,
    onOpenGraph: (GraphKind) -> Unit,
    onBrief: () -> Unit,
    onOpenCommit: () -> Unit,
    onOpenLog: () -> Unit,
    onOpenDoc: (String) -> Unit,
) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoomFactor by remember(repoName) { mutableStateOf(1f) } // 相对适配缩放；1 = 适配视口
    var pan by remember(repoName) { mutableStateOf(Offset.Zero) }
    val layout = remember { canvasLayout() }
    val geo = canvasGeometry(viewport.width.toFloat(), viewport.height.toFloat(), zoomFactor, pan.x, pan.y)
    fun fit() {
        zoomFactor = 1f
        pan = Offset.Zero
    }
    fun zoomAt(factor: Float, anchor: Offset) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        if (w <= 0f || h <= 0f) return
        val (nextZoom, nextPan) = zoomAtPoint(w, h, zoomFactor, pan.x, pan.y, factor, anchor)
        zoomFactor = nextZoom
        pan = nextPan
    }
    fun zoomBy(factor: Float) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        if (w > 0f && h > 0f) zoomAt(factor, Offset(w / 2f, h / 2f))
    }

    Column(modifier) {
        // ── 工具栏 ──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text(L10n.t("cmp.d4.canvas.title"), style = Type.label, color = Palette.TextSecondary)
            Spacer(Modifier.weight(1f))
            D4ToolButton(FluentIcon.Delete, onClick = { zoomBy(0.88f) }, label = "−", description = L10n.t("cmp.d4.canvas.zoomOut"))
            Text("${(zoomFactor * 100).roundToInt()}%", style = Type.label, color = Palette.TextSecondary, modifier = Modifier.width(48.dp))
            D4ToolButton(FluentIcon.Add, onClick = { zoomBy(1.14f) }, label = "+", description = L10n.t("cmp.d4.canvas.zoomIn"))
            D4ToolButton(FluentIcon.Scan, onClick = { fit() }, label = L10n.t("cmp.d4.canvas.fit"))
        }
        // ── 画布 ──
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.card))
                .background(Palette.BgBase.copy(alpha = 0.86f))
                .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.card))
                .clipToBounds()
                .onSizeChanged { viewport = it }
                .pointerInput(repoName) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Scroll) {
                                val change = event.changes.firstOrNull() ?: continue
                                val delta = change.scrollDelta
                                if (delta.x == 0f && delta.y == 0f) continue
                                event.changes.forEach { it.consume() }
                                val w = viewport.width.toFloat()
                                val h = viewport.height.toFloat()
                                if (w <= 0f || h <= 0f) continue
                                val zoomModifier = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
                                if (zoomModifier) {
                                    if (delta.y != 0f) {
                                        val factor = if (delta.y < 0f) 1.08f else 0.92f
                                        val (nextZoom, nextPan) = zoomAtPoint(w, h, zoomFactor, pan.x, pan.y, factor, change.position)
                                        zoomFactor = nextZoom
                                        pan = nextPan
                                    }
                                } else {
                                    // 无修饰滚轮 = 平移（与设计提示「拖动平移 · Ctrl+滚轮缩放」一致）。
                                    val g = canvasGeometry(w, h, zoomFactor, pan.x, pan.y)
                                    val nextX = pan.x - delta.x * 48f
                                    val nextY = pan.y - delta.y * 48f
                                    val c = clampPan(g.centeredX + nextX, g.centeredY + nextY, g.contentW, g.contentH, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
                                    pan = Offset(c.first - g.centeredX, c.second - g.centeredY)
                                }
                            }
                        }
                    }
                }
                .pointerInput(repoName) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        val w = viewport.width.toFloat()
                        val h = viewport.height.toFloat()
                        if (w <= 0f || h <= 0f) return@detectDragGestures
                        val g = canvasGeometry(w, h, zoomFactor, pan.x, pan.y)
                        val nextX = pan.x + drag.x
                        val nextY = pan.y + drag.y
                        val c = clampPan(g.centeredX + nextX, g.centeredY + nextY, g.contentW, g.contentH, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
                        pan = Offset(c.first - g.centeredX, c.second - g.centeredY)
                    }
                },
        ) {
            // 坐标空间 960×640（dp），按 scale 从左上角缩放并平移到视口中心。
            Box(
                Modifier
                    .size(CANVAS_W.dp, CANVAS_H.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = geo.scale
                        scaleY = geo.scale
                        translationX = geo.offsetX
                        translationY = geo.offsetY
                    },
            ) {
                CanvasMatBackdrop(Modifier.matchParentSize())
                // 顶层物件由布局表决定；每个物件是真实动作入口。
                CanvasObjectHost(
                    id = CanvasObjectId.UPDATE,
                    rect = layout.getValue(CanvasObjectId.UPDATE),
                ) {
                    UpdateRailObject(
                        project = project,
                        busy = busy,
                        lastResult = lastResult,
                        lastError = lastError,
                        onShallow = onShallow,
                        onDeep = onDeep,
                        onStop = onStop,
                    )
                }
                CanvasObjectHost(CanvasObjectId.GRAPH_PORTAL, layout.getValue(CanvasObjectId.GRAPH_PORTAL)) {
                    GraphPortalObject(project, busy = busy, onOpenGraph = onOpenGraph)
                }
                CanvasObjectHost(CanvasObjectId.BRIEF, layout.getValue(CanvasObjectId.BRIEF)) {
                    BriefNoteObject(project, onBrief = onBrief, onCommit = onOpenCommit)
                }
                CanvasObjectHost(CanvasObjectId.STAMP, layout.getValue(CanvasObjectId.STAMP)) {
                    StampObject(lastUpdate, busy, lastError)
                }
                CanvasObjectHost(CanvasObjectId.THREADS, layout.getValue(CanvasObjectId.THREADS)) {
                    ThreadsObject(
                        threads = threads,
                        pendingPermission = pendingPermission,
                        onOpenLog = onOpenLog,
                    )
                }
                CanvasObjectHost(CanvasObjectId.DOCS, layout.getValue(CanvasObjectId.DOCS)) {
                    DocsStackObject(project, docsPayload, onOpenDoc = onOpenDoc)
                }
                CanvasObjectHost(CanvasObjectId.PULSE, layout.getValue(CanvasObjectId.PULSE)) {
                    PulseObject(project)
                }
                CanvasObjectHost(CanvasObjectId.LEDGER, layout.getValue(CanvasObjectId.LEDGER)) {
                    LedgerObject(project, onOpenCommit = onOpenCommit)
                }
            }
            // 底部提示：拖拽 / 滚轮缩放；左下显示引擎是否还在加载详情。
            Row(
                Modifier.align(Alignment.BottomStart).padding(Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                D4Inset(padding = PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                    Text(L10n.t("cmp.d4.canvas.pan"), style = Type.micro, color = Palette.TextSecondary)
                    if (detailLoading) {
                        Spacer(Modifier.width(Space.sm))
                        D4LiveDot(color = Palette.Accent, size = 6.dp)
                        Spacer(Modifier.width(Space.xs))
                        Text("读取详情…", style = Type.micro, color = Palette.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun CanvasObjectHost(id: CanvasObjectId, rect: CanvasRect, content: @Composable () -> Unit) {
    Box(Modifier.offset(rect.x.dp, rect.y.dp).size(rect.w.dp, rect.h.dp)) {
        content()
    }
}

@Composable
private fun UpdateRailObject(
    project: Project?,
    busy: Boolean,
    lastResult: String?,
    lastError: String?,
    onShallow: () -> Unit,
    onDeep: () -> Unit,
    onStop: () -> Unit,
) {
    D4Object(Modifier.fillMaxSize(), accentStroke = busy, padding = PaddingValues(Space.md)) {
        D4ObjectTitle(L10n.t("cmp.d4.canvas.updateRail"), FluentIcon.ArrowSync, tint = Palette.AccentText) {
            if (busy) {
                D4LiveDot(Palette.Accent, size = 8.dp)
                Spacer(Modifier.width(Space.xs))
                Text("运行中", style = Type.micro, color = Palette.AccentText)
            } else {
                D4Tag(if (project?.isReadable == false) "读不出来" else "就绪", if (project?.isReadable == false) Palette.Red else Palette.Green)
            }
        }
        Spacer(Modifier.height(Space.sm))
        val failedResult = lastResult?.contains("✗") == true
        Text(
            lastResult ?: lastError ?: project?.headline ?: "浅更新拉代码；深更新让 Agent 同步文档",
            style = Type.body, color = if (lastError != null || failedResult) Palette.AmberText else Palette.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Space.sm))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            D4MiniButton(L10n.t("update.shallowWord"), onShallow, enabled = !busy, container = Palette.Accent, onContainer = Palette.OnAccent)
            D4MiniButton(L10n.t("update.deepWord"), onDeep, enabled = !busy, container = Palette.Deep, onContainer = phaseOn(Palette.Deep))
            if (busy) D4MiniButton(L10n.t("agent.stop"), onStop, container = Palette.Red, onContainer = phaseOn(Palette.Red))
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    project == null -> "?"
                    project.userDirtyCount == null -> "脏度 ?"
                    project.userDirtyCount < 0 -> "脏度 ?"
                    project.userDirtyCount == 0L -> "工作区干净"
                    else -> "${project.userDirtyCount} 处改动"
                },
                style = Type.micro, color = Palette.TextTertiary, maxLines = 1,
            )
        }
    }
}

private fun phaseOn(c: Color): Color = canopy.ui.readableOn(c)

@Composable
private fun GraphPortalObject(project: Project?, busy: Boolean, onOpenGraph: (GraphKind) -> Unit) {
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.md)) {
        D4ObjectTitle(L10n.t("cmp.d4.canvas.graphPortal"), FluentIcon.Flowchart, tint = Palette.DeepText)
        Spacer(Modifier.height(Space.xs))
        Text(L10n.t("cmp.d4.canvas.graphHint"), style = Type.label, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            D4MiniButton(
                GraphKind.INDEX.titleWord(), { onOpenGraph(GraphKind.INDEX) },
                icon = GraphKind.INDEX.tileIcon, iconTint = Palette.AccentText,
            )
            D4MiniButton(
                GraphKind.ARCH.titleWord(), { onOpenGraph(GraphKind.ARCH) },
                icon = GraphKind.ARCH.tileIcon, iconTint = Palette.DeepText,
            )
            if (project?.isReadable == false) {
                D4Tag("项目读不出来", Palette.Red)
            }
        }
    }
}

@Composable
private fun BriefNoteObject(project: Project?, onBrief: () -> Unit, onCommit: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val rotation by androidx.compose.animation.core.animateFloatAsState(
        if (hovered && !Motion.reducedMotion) -1.2f else 0f,
        canopy.ui.standardTween(), label = "d4NoteTilt",
    )
    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation }) {
        D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.md)) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth()
                    .background(Palette.Accent.copy(alpha = 0.10f), RoundedCornerShape(Radius.control))
                    .padding(PaddingValues(horizontal = Space.sm, vertical = Space.xs)),
            ) {
                Column {
                    D4ObjectTitle(L10n.t("cmp.d4.canvas.brief"), FluentIcon.ChatHelp, tint = Palette.AiText)
                    Text(
                        "让 Agent 以引擎事实为据，说明项目定位、风险与下一步。",
                        style = Type.micro, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                D4MiniButton(L10n.t("cmp.d4.canvas.brief"), onBrief, container = Palette.Ai, onContainer = canopy.ui.readableOn(Palette.Ai))
                D4MiniButton(L10n.t("detail.commitChanges"), onCommit, enabled = project?.userDirtyCount == null || project.userDirtyCount > 0, icon = FluentIcon.Edit)
            }
        }
    }
}

@Composable
private fun StampObject(receipt: UpdateReceipt?, busy: Boolean, lastError: String?) {
    val stamp = canvasStamp(receipt, busy, lastError)
    val toneColor = when (stamp.tone) {
        StampTone.OK -> Palette.Green
        StampTone.WARN -> Palette.Amber
        StampTone.RUNNING -> Palette.Accent
        StampTone.IDLE -> Palette.Inlay
    }
    val fg = if (stamp.tone == StampTone.IDLE) Palette.TextSecondary else canopy.ui.readableOn(toneColor)
    val icon = when (stamp.tone) {
        StampTone.OK -> FluentIcon.CheckmarkCircle
        StampTone.WARN -> FluentIcon.Warning
        StampTone.RUNNING -> FluentIcon.ArrowSync
        StampTone.IDLE -> FluentIcon.DocumentCheckmark
    }
    Box(
        Modifier.fillMaxSize().skinShadow(Radius.card).clip(RoundedCornerShape(Radius.card))
            .background(Palette.Card).border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.card))
            .padding(PaddingValues(Space.md)),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBox(icon, size = 24.dp, tint = if (stamp.tone == StampTone.IDLE) Palette.AccentText else fg)
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("cmp.d4.canvas.stamp"), style = Type.micro, color = Palette.TextTertiary)
                    Text(stamp.title, style = Type.card, color = if (stamp.tone == StampTone.IDLE) Palette.TextPrimary else fg, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            if (stamp.tone == StampTone.IDLE) {
                // 未运行更新时不要用半透明灰盒压住次级文字（frutiger 实拍 2.6:1）；直接落在卡片底上。
                Text(stamp.subtitle, style = Type.micro, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.chip)).background(toneColor.copy(alpha = 0.92f))
                        .padding(PaddingValues(horizontal = Space.sm, vertical = Space.xs)),
                ) {
                    Text(stamp.subtitle, style = Type.micro, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ThreadsObject(
    threads: List<ThreadSummary>,
    pendingPermission: canopy.agent.PendingPermission?,
    onOpenLog: () -> Unit,
) {
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.md)) {
        D4ObjectTitle(L10n.t("cmp.d4.canvas.threads"), FluentIcon.Bot, tint = Palette.AiText) {
            if (threads.any { it.running }) {
                D4LiveDot(Palette.Accent, size = 8.dp)
            }
            D4ToolButton(FluentIcon.History, onClick = onOpenLog, description = L10n.t("cmp.ai.logTitle"))
        }
        Spacer(Modifier.height(Space.sm))
        if (pendingPermission != null) {
            // 每次询问模式下的权限请求：允许一次 / 拒绝（走 AcpPermissionCenter）。
            D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.sm)) {
                Column(Modifier.weight(1f)) {
                    Text(L10n.t("cmp.d4.thread.permission"), style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary)
                    Text(pendingPermission.toolTitle, style = Type.micro, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Space.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        val allow = pendingPermission.allowOption()
                        val reject = pendingPermission.rejectOption()
                        D4MiniButton(L10n.t("cmp.d4.thread.allowOnce"), { AcpPermissionCenter.respond(allow?.optionId) }, enabled = allow != null, container = Palette.Accent, onContainer = Palette.OnAccent)
                        D4MiniButton(L10n.t("cmp.d4.thread.deny"), { AcpPermissionCenter.respond(reject?.optionId) }, enabled = reject != null, container = Palette.Red, onContainer = phaseOn(Palette.Red))
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
        }
        if (threads.isEmpty()) {
            D4EmptyNote(L10n.t("cmp.d4.thread.none") + "\n" + L10n.t("cmp.d4.thread.hint"))
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                threads.forEach { t ->
                    ThreadRow(t)
                }
            }
        }
    }
}

@Composable
private fun ThreadRow(t: ThreadSummary) {
    val dot = when (t.status) {
        AiOperationStatus.RUNNING -> Palette.Accent
        AiOperationStatus.SUCCEEDED -> Palette.Green
        AiOperationStatus.FAILED -> Palette.Red
        AiOperationStatus.CANCELLED -> Palette.TextTertiary
        AiOperationStatus.DEGRADED -> Palette.Amber
    }
    D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
        D4LiveDot(dot, size = 8.dp, active = t.running)
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.latestMessage, style = Type.micro, color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Space.sm))
        Text(formatSince(t.updatedAt), style = Type.micro, color = Palette.TextTertiary)
    }
}

@Composable
private fun DocsStackObject(project: Project?, payload: canopy.engine.DocsPayload?, onOpenDoc: (String) -> Unit) {
    val stack = docStack(project, payload)
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.md)) {
        D4ObjectTitle(L10n.t("cmp.d4.canvas.docs"), FluentIcon.DocumentText, tint = Palette.DeepText)
        Spacer(Modifier.height(Space.sm))
        when {
            stack == null -> D4EmptyNote(L10n.t("cmp.d4.canvas.docsNone"))
            stack.isEmpty() -> D4EmptyNote("引擎没有披露受管文档")
            else -> {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    stack.forEach { d ->
                        val docInteraction = remember(d.file) { MutableInteractionSource() }
                        D4Inset(
                            Modifier.fillMaxWidth().clickable(
                                interactionSource = docInteraction, indication = null,
                            ) { onOpenDoc(d.file) },
                            PaddingValues(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            IconBox(
                                if (d.exists == true) FluentIcon.DocumentCheckmark else FluentIcon.DocumentText,
                                size = 16.dp,
                                tint = if (d.exists == true) Palette.GreenText else Palette.TextTertiary,
                            )
                            Spacer(Modifier.width(Space.sm))
                            Column(Modifier.weight(1f)) {
                                Text(d.file, style = Type.label, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        d.exists == false -> "缺失"
                                        d.chars != null -> "${d.chars} 字符"
                                        d.exists == true -> "已存在"
                                        else -> "存在性 ?"
                                    },
                                    style = Type.micro, color = Palette.TextTertiary,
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
private fun PulseObject(project: Project?) {
    val facts = pulseFacts(project)
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.md)) {
        D4ObjectTitle(L10n.t("cmp.d4.canvas.pulse"), FluentIcon.CheckmarkCircle, tint = Palette.AiText) {
            Text(facts.lastCommitAgo ?: "最近提交 ?", style = Type.micro, color = Palette.TextTertiary)
        }
        Spacer(Modifier.height(Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            PulseMetric("分支", facts.branches?.toString() ?: "?", Modifier.weight(1f))
            PulseMetric("改动", facts.dirty?.toString() ?: "?", Modifier.weight(1f))
            PulseMetric("提交", facts.commits?.toString() ?: "?", Modifier.weight(1f))
            PulseMetric("文档", facts.docs?.let { "$it 份" } ?: "?", Modifier.weight(1f))
        }
        // 引擎的分支/合并建议也在画布上披露；没有 mergeHint（当前就在默认分支）时显示分支对照。
        if (project != null) {
            val hint = project.mergeHint
            val branchLine = if (hint != null) {
                L10n.t("cmp.detail.mergeHint", hint.description, hint.ahead, hint.behind)
            } else {
                L10n.t(
                    "cmp.detail.branchLine",
                    project.currentBranch?.takeIf { it.isNotBlank() } ?: "?",
                    project.defaultBranch?.takeIf { it.isNotBlank() } ?: "?",
                )
            }
            Text(
                branchLine, style = Type.micro,
                color = if (hint != null) Palette.AccentText else Palette.TextTertiary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PulseMetric(label: String, value: String, modifier: Modifier = Modifier) {
    // 四个数字量纲不同（分支 / 改动 / 提交 / 文档），不画互相比较的假进度条；只呈现事实数字。
    Column(modifier) {
        Text(value, style = Type.section.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, maxLines = 1)
        Text(label, style = Type.micro, color = Palette.TextTertiary)
        Spacer(Modifier.height(Space.xs))
        Box(Modifier.width(20.dp).height(2.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Accent.copy(alpha = 0.65f)))
    }
}

@Composable
private fun LedgerObject(project: Project?, onOpenCommit: () -> Unit) {
    val journal = project?.journal.orEmpty().takeLast(4).reversed()
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.md)) {
        D4ObjectTitle(L10n.t("cmp.d4.canvas.ledger"), FluentIcon.History, tint = Palette.AccentText) {
            D4ToolButton(FluentIcon.Open, onClick = onOpenCommit, label = L10n.t("gitop.commit"))
        }
        Spacer(Modifier.height(Space.sm))
        if (project != null && !project.isReadable) {
            D4EmptyNote("读不出来：${project.error ?: "引擎未给原因"}——下面没有日志，不是「没有日志」")
        } else if (journal.isEmpty()) {
            D4EmptyNote(L10n.t("cmp.d4.canvas.ledgerNone"))
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                journal.forEach { j ->
                    D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                        D4Tag(j.mode.ifBlank { "?" }, if (j.mode == "deep") Palette.Deep else Palette.Shallow)
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(j.summary.ifBlank { j.highlights.firstOrNull() ?: "（无摘要）" }, style = Type.label, color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = buildList {
                                add(j.at.ifBlank { "时间未披露" })
                                j.branch.takeIf { it.isNotBlank() }?.let { add("分支 $it") }
                                j.commitCount?.takeIf { it >= 0 }?.let { add("提交 $it") }
                                j.providerLabel.takeIf { it.isNotBlank() }?.let { add(it) }
                            }.joinToString(" · ")
                            Text(meta, style = Type.micro, color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
