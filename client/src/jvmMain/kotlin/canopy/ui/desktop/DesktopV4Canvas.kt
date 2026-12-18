// DesktopV4Canvas.kt —— 仓库任务画布：900×620 白板世界，左列 Rail/Portal/Note/Stamp，中右双 Agent 线程，底部 Stack/Pulse/Ledger。
//
// 【布局契约】物件矩形全部来自 DesktopLogic.canvasLayout()（纯函数，判据守门）；世界缩放/平移由
// canvasGeometry / clampZoom / zoomAtPoint 纯函数定价。视图只负责绘制与把动作接回 AppModel。
// 【动作只走真实引擎/Agent 通道】浅/深更新 → updateProject；图谱入口 → onOpenGraph(INDEX/ARCH)；
// 说明 → openAgent(briefTask)；权限按钮 → AcpPermissionCenter；文档行 → 原生 Markdown 阅读器；
// Ledger 的 git 标签 → commit/pull/push/fetch/stash/unstash 白名单菜单。
// 【数据纪律】不伪造进度百分比、快照时间或提交哈希：缺字段显示「?」/空态；失败项目保留原因。

package canopy.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import canopy.agent.AcpPermissionCenter
import canopy.agent.PendingPermission
import canopy.ai.AiOperationStatus
import canopy.engine.Project
import canopy.engine.UpdateReceipt
import canopy.ui.AppModel
import canopy.ui.DropdownMenu
import canopy.ui.DropdownMenuItem
import canopy.ui.FluentIcon
import canopy.ui.GraphKind
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.Liveness
import canopy.ui.MarkdownText
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.SheetPresence
import canopy.ui.SheetSurface
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.briefTask
import canopy.ui.livenessOf
import canopy.ui.retainLast
import canopy.ui.skinShadow
import kotlin.math.roundToInt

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
    val milestones by model.milestones.collectAsState()
    val gitFeedback by model.gitFeedback.collectAsState()
    val liveness = liveProject?.let { livenessOf(it) } ?: Liveness.UNKNOWN
    var openDoc by remember(repoName) { mutableStateOf<String?>(null) }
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
    var zoomFactor by remember(repoName) { mutableStateOf(1f) }
    var pan by remember(repoName) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val geo = canvasGeometry(viewport.width.toFloat(), viewport.height.toFloat(), zoomFactor, pan.x, pan.y)
    fun fit() { zoomFactor = 1f; pan = Offset.Zero }
    fun zoomBy(factor: Float) {
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        if (w > 0f && h > 0f) {
            val (nz, np) = zoomAtPoint(w, h, zoomFactor, pan.x, pan.y, factor, Offset(w / 2f, h / 2f))
            zoomFactor = nz
            pan = np
        }
    }

    Column(Modifier.fillMaxSize().padding(start = Space.lg, end = Space.lg, top = Space.md, bottom = Space.xs)) {
        // ── 页头卡片（50dp）：仓库身份 + 任务白板工具栏 ──
        val flavor = d4SkinFlavor()
        val headerShape = RoundedCornerShape(Radius.panel)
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
                    Text(repoName, style = Type.card.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(Space.sm))
                    val tone = when {
                        liveProject?.isReadable == false -> Palette.Red
                        pendingPermission != null || liveness == Liveness.NEEDS_ACTION -> Palette.Amber
                        liveness == Liveness.RECENT -> Palette.Green
                        else -> Palette.Deep
                    }
                    D4Tag(
                        when {
                            liveProject?.isReadable == false -> L10n.t("cmp.d4.repoUnreadable")
                            pendingPermission != null || liveness == Liveness.NEEDS_ACTION -> L10n.t("cmp.d4.status.needsYou")
                            liveness == Liveness.RECENT -> L10n.t("cmp.d4.status.quiet")
                            else -> L10n.t("cmp.d4.status.quiet")
                        },
                        tone,
                    )
                }
                Text(metaLine, style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                Text(L10n.t("cmp.d4.canvas.boardLabel"), style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextSecondary, modifier = Modifier.padding(horizontal = Space.xs))
                Box(Modifier.width(1.dp).height(14.dp).background(Palette.Stroke))
                ZoomGlyphButton(minus = true, onClick = { zoomBy(0.9f) }, description = L10n.t("cmp.d4.canvas.zoomOut"))
                Text("${(geo.scale * 100).roundToInt()}%", style = Type.label.copy(fontWeight = FontWeight.Medium, lineHeight = 16.sp), color = Palette.TextPrimary, modifier = Modifier.width(36.dp).padding(horizontal = 2.dp), maxLines = 1)
                ZoomGlyphButton(minus = false, onClick = { zoomBy(1.1f) }, description = L10n.t("cmp.d4.canvas.zoomIn"))
                CanvasToolLabel(L10n.t("cmp.d4.canvas.fit"), FluentIcon.Scan, onClick = { fit() })
                CanvasToolLabel(L10n.t("cmp.d4.canvas.tidy"), FluentIcon.Board, onClick = { fit() })
            }
            Spacer(Modifier.width(Space.sm))
            D4ToolButton(
                FluentIcon.ArrowSync,
                onClick = { model.refreshAll() },
                enabled = !refreshing,
                description = L10n.t("toolbar.refresh"),
                bordered = true,
                size = 30.dp,
            )
        }
        (lastError ?: detailError)?.let { err ->
            Spacer(Modifier.height(Space.xs))
            D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.xs)) {
                IconBox(FluentIcon.Warning, size = 14.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(err, style = Type.label, color = Palette.AmberText, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        gitFeedback?.takeIf { it.project == repoName }?.let { fb ->
            Spacer(Modifier.height(Space.xs))
            D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.xs)) {
                IconBox(if (fb.ok) FluentIcon.CheckmarkCircle else FluentIcon.Warning, size = 14.dp, tint = if (fb.ok) Palette.GreenText else Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(
                    "git ${fb.op} $repoName：${fb.text.trim().take(240).ifEmpty { if (fb.ok) "引擎无输出" else "引擎未给出原因" }}",
                    style = Type.label, color = if (fb.ok) Palette.TextSecondary else Palette.AmberText,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))

        // ── 画布面板（圆角外框 + 点阵 + 900×620 白板）──
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(Radius.panel))
                .background(if (flavor.isGlassy()) Palette.BgBase.copy(alpha = 0.45f) else Palette.BgBase)
                .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.panel))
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
            D4DotGrid(Modifier.matchParentSize())
            val worldShape = RoundedCornerShape(Radius.overlay)
            Box(
                Modifier.requiredSize(CANVAS_W.dp, CANVAS_H.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = geo.scale
                        scaleY = geo.scale
                        translationX = geo.offsetX
                        translationY = geo.offsetY
                    }
                    .skinShadow(Radius.overlay)
                    .clip(worldShape)
                    .background(if (flavor.isGlassy()) Palette.BgBase.copy(alpha = 0.38f) else Palette.Inset)
                    .border(Material.borderWidth, Palette.Stroke, worldShape),
            ) {
                CanvasMatBackdrop(Modifier.matchParentSize())
                CanvasSheetHeader(
                    repoName = repoName,
                    branch = branch,
                    word = liveProject?.let { repoLivenessWord(it) } ?: "?",
                    dirtyText = dirtyText,
                    milestone = milestone,
                    needs = liveProject?.isReadable == false || pendingPermission != null || liveness == Liveness.NEEDS_ACTION,
                    onOpenMilestones = onOpenMilestones,
                )
                val layout = remember { canvasLayout() }
                CanvasObjectHost(CanvasObjectId.UPDATE, layout.getValue(CanvasObjectId.UPDATE)) {
                    UpdateRailCard(
                        project = liveProject,
                        busy = busy,
                        onShallow = { model.updateProject(repoName, false) },
                        onDeep = { model.updateProject(repoName, true) },
                        onStop = { model.stopUpdate() },
                        onOpenPrefs = { onOpenPrefs(PrefsTab.AGENT) },
                    )
                }
                CanvasObjectHost(CanvasObjectId.GRAPH_PORTAL, layout.getValue(CanvasObjectId.GRAPH_PORTAL)) {
                    GraphPortalCard(project = liveProject, onOpenGraph = onOpenGraph)
                }
                CanvasObjectHost(CanvasObjectId.BRIEF, layout.getValue(CanvasObjectId.BRIEF)) {
                    BriefNoteCard(onBrief = { model.openAgent(briefTask(repoName), L10n.t("cmp.d4.canvas.brief")) })
                }
                CanvasObjectHost(CanvasObjectId.STAMP, layout.getValue(CanvasObjectId.STAMP)) {
                    StampCardV4(lastUpdate, busy, lastError)
                }
                val threads = remember(aiEntries, repoName) { repoThreads(aiEntries, repoName) }
                CanvasObjectHost(CanvasObjectId.THREADS, layout.getValue(CanvasObjectId.THREADS)) {
                    AgentThreadCard(
                        thread = threads.getOrNull(0),
                        pending = pendingPermission,
                        busy = busy,
                        onStop = { model.stopUpdate() },
                    )
                }
                CanvasObjectHost(CanvasObjectId.THREADS_SECOND, layout.getValue(CanvasObjectId.THREADS_SECOND)) {
                    AgentThreadCard(
                        thread = threads.getOrNull(1),
                        pending = null,
                        busy = busy,
                        onStop = { model.stopUpdate() },
                    )
                }
                CanvasObjectHost(CanvasObjectId.DOCS, layout.getValue(CanvasObjectId.DOCS)) {
                    DocsStackCard(liveProject, docsPayload, onOpenDoc = { openDoc = it })
                }
                CanvasObjectHost(CanvasObjectId.PULSE, layout.getValue(CanvasObjectId.PULSE)) {
                    PulseCard(liveProject)
                }
                CanvasObjectHost(CanvasObjectId.LEDGER, layout.getValue(CanvasObjectId.LEDGER)) {
                    LedgerCard(liveProject, busy, onOpenCommit = { model.openCommitSheet(repoName) }, onGitOp = { op -> model.gitOp(op, repoName) })
                }
            }
            Text(
                L10n.t("cmp.d4.canvas.hint"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = Palette.TextTertiary,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Space.xs),
                maxLines = 1,
            )
        }
    }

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

@Composable
private fun ZoomGlyphButton(minus: Boolean, onClick: () -> Unit, description: String) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.size(24.dp).clip(RoundedCornerShape(Radius.control))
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
        Modifier.height(26.dp).clip(RoundedCornerShape(Radius.control))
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
private fun CanvasObjectHost(id: CanvasObjectId, rect: CanvasRect, content: @Composable () -> Unit) {
    Box(Modifier.offset(rect.x.dp, rect.y.dp).size(rect.w.dp, rect.h.dp)) {
        content()
    }
}

@Composable
private fun CanvasSheetHeader(
    repoName: String,
    branch: String,
    word: String,
    dirtyText: String,
    milestone: canopy.engine.Milestone?,
    needs: Boolean,
    onOpenMilestones: () -> Unit,
) {
    Row(
        Modifier.offset(x = 28.dp, y = 20.dp).size(width = (CANVAS_W - 56f).dp, height = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        D4Avatar(repoName, size = 32.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(repoName, style = Type.card.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$branch · $word · $dirtyText", style = Type.label.copy(lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                Text(L10n.t("cmp.d4.canvas.milestoneChip", milestone.name, days), style = Type.label.copy(lineHeight = 16.sp), color = Palette.DeepText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(Space.sm))
        }
        if (needs) D4Tag(L10n.t("cmp.d4.status.needsYou"), Palette.Amber)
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
    D4Object(Modifier.fillMaxSize(), accentStroke = busy, padding = PaddingValues(Space.sm + 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            D4Eyebrow("RAIL · " + L10n.t("cmp.d4.canvas.next"))
            Spacer(Modifier.weight(1f))
            Text(L10n.t("cmp.d4.canvas.clickExpand"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary)
        }
        Spacer(Modifier.height(Space.xs))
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
        Spacer(Modifier.height(Space.xs))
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
            Text(L10n.t("cmp.d4.rail.executor"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary)
            Spacer(Modifier.width(Space.sm))
            D4PillButton(
                currentAgentLabel(),
                onOpenPrefs,
                height = 24.dp,
                icon = FluentIcon.Bot,
                iconTint = Palette.AccentText,
                iconTile = true,
                badge = L10n.t("cmp.d4.agent.defaultTag"),
                badgeColor = Palette.Accent,
            )
            if (busy) {
                Spacer(Modifier.width(Space.xs))
                D4MiniButton(L10n.t("agent.stop"), onStop, icon = FluentIcon.Stop, height = 24.dp, container = Palette.Red.copy(alpha = 0.16f), onContainer = Palette.RedText)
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
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(Radius.controlLg))
            .background(if (hovered && enabled) Palette.RowSurface.copy(alpha = 0.9f) else Palette.RowSurface)
            .border(Material.borderWidth, if (hovered && enabled) Palette.StrokeHover else Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(Radius.control)).background(if (enabled) tint.copy(alpha = 0.16f) else Palette.Inset),
            contentAlignment = Alignment.Center,
        ) { IconBox(icon, size = 15.dp, tint = if (enabled) ink else Palette.TextTertiary) }
        Spacer(Modifier.width(Space.sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp), color = if (enabled) Palette.TextPrimary else Palette.TextTertiary, maxLines = 1)
            Text(subtitle, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Space.xs))
        D4Tag(tag, tagColor, solid = true)
    }
}

@Composable
private fun GraphPortalCard(project: Project?, onOpenGraph: (GraphKind) -> Unit) {
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.sm + 2.dp)) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            val tones = remember(project?.id, project?.commitTypes) { portalGridTones(project) }
            Column(
                Modifier.size(width = 58.dp, height = 66.dp).clip(RoundedCornerShape(Radius.controlLg))
                    .background(Palette.Inset).border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tones.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { q ->
                            val c = portalToneColor(q)
                            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(c.copy(alpha = 0.18f)).border(Material.borderWidth, c.copy(alpha = 0.45f), RoundedCornerShape(2.dp)))
                        }
                    }
                }
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                D4Eyebrow("PORTAL · " + L10n.t("cmp.d4.canvas.portalSub"))
                Text(L10n.t("cmp.d4.canvas.graphTitle"), style = Type.card.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (project?.isReadable == false) L10n.t("cmp.d4.repoUnreadable") else L10n.t("cmp.d4.canvas.graphHintV4"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = if (project?.isReadable == false) Palette.RedText else Palette.TextTertiary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    PortalLink(L10n.t("cmp.d4.canvas.openFull"), onClick = { onOpenGraph(GraphKind.INDEX) })
                    PortalLink(L10n.t("cmp.d4.canvas.archLink"), onClick = { onOpenGraph(GraphKind.ARCH) }, secondary = true)
                }
            }
        }
    }
}

private fun portalGridTones(project: Project?): List<Int> {
    if (project == null) return List(12) { 4 }
    val base = project.commitTypes.flatMap { c -> List(c.count.coerceAtMost(6L).toInt()) { c.kind.length } }
    val hash = project.name.hashCode()
    return List(12) { i ->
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
        Modifier.clip(RoundedCornerShape(Radius.control)).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = Space.xs, vertical = 1.dp),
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
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val rotation = androidx.compose.animation.core.animateFloatAsState(
        if (hovered && !Motion.reducedMotion) -0.8f else 0f,
        canopy.ui.standardTween(), label = "d4NoteTilt",
    )
    val shape = RoundedCornerShape(Radius.panel)
    Box(
        Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.value }
            .skinShadow(Radius.panel).clip(shape)
            .background(Palette.Amber.copy(alpha = 0.07f).compositeOver(Palette.Card))
            .border(Material.borderWidth, Palette.Amber.copy(alpha = 0.22f), shape)
            .padding(horizontal = Space.md, vertical = Space.sm),
    ) {
        Column(Modifier.fillMaxSize()) {
            D4Eyebrow("NOTE · " + L10n.t("cmp.d4.canvas.embedAction"))
            Text(L10n.t("cmp.d4.canvas.brief"), style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp), color = Palette.TextPrimary, maxLines = 1)
            Text(
                L10n.t("cmp.d4.canvas.briefHintV4"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            val linkInteraction = remember { MutableInteractionSource() }
            val linkHovered by linkInteraction.collectIsHoveredAsState()
            Row(
                Modifier.clip(RoundedCornerShape(Radius.control)).hoverable(linkInteraction)
                    .clickable(interactionSource = linkInteraction, indication = null, onClick = onBrief)
                    .padding(horizontal = 2.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    L10n.t("cmp.d4.canvas.generateBrief"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold),
                    color = if (linkHovered) Palette.AccentText else Palette.TextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(Space.xs))
                IconBox(FluentIcon.ArrowRight, size = 12.dp, tint = Palette.AccentText)
            }
        }
    }
}

@Composable
private fun StampCardV4(receipt: UpdateReceipt?, busy: Boolean, lastError: String?) {
    val stamp = canvasStamp(receipt, busy, lastError)
    val tone = when (stamp.tone) {
        StampTone.OK -> Palette.Green
        StampTone.WARN -> Palette.Amber
        StampTone.RUNNING -> Palette.Accent
        StampTone.IDLE -> Palette.Inlay
    }
    val ink = when (stamp.tone) {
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
        Modifier.fillMaxSize().clip(shape).background(Palette.Card)
            .border(Material.borderWidth, if (stamp.tone == StampTone.IDLE) Palette.Stroke else tone.copy(alpha = 0.45f), shape)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(Radius.control)).background(tone.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { IconBox(icon, size = 14.dp, tint = ink) }
        Spacer(Modifier.width(Space.sm))
        Text(L10n.t("cmp.d4.canvas.receipt"), style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp), color = ink, maxLines = 1)
        Spacer(Modifier.width(Space.xs))
        Text(
            buildString {
                append(stamp.title)
                if (stamp.subtitle.isNotBlank()) append(" · ").append(stamp.subtitle)
            },
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AgentThreadCard(
    thread: ThreadSummary?,
    pending: PendingPermission?,
    busy: Boolean,
    onStop: () -> Unit,
) {
    val active = thread?.running == true || pending != null
    val accent = when {
        pending != null -> Palette.Amber
        thread?.status == AiOperationStatus.SUCCEEDED -> Palette.Green
        thread?.status == AiOperationStatus.FAILED -> Palette.Red
        thread != null -> Palette.Ai
        else -> Palette.TextTertiary
    }
    val ink = when (accent) {
        Palette.Amber -> Palette.AmberText
        Palette.Ai -> Palette.AiText
        Palette.Green -> Palette.GreenText
        Palette.Red -> Palette.RedText
        else -> Palette.TextSecondary
    }
    D4Object(Modifier.fillMaxSize(), accentStroke = pending != null || thread?.running == true, padding = PaddingValues(Space.md)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(26.dp).clip(RoundedCornerShape(Radius.control)).background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(if (thread?.kind == canopy.ai.AiOperationKind.BRIEF) FluentIcon.ChatHelp else FluentIcon.Bot, size = 15.dp, tint = ink) }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                D4Eyebrow("AGENT THREAD · ACP")
                Text(
                    thread?.title ?: pending?.toolTitle?.takeIf { it.isNotBlank() } ?: L10n.t("cmp.d4.thread.none"),
                    style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp),
                    color = if (thread == null && pending == null) Palette.TextSecondary else Palette.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    thread != null -> listOfNotNull(thread.backend?.takeIf { it.isNotBlank() } ?: "Agent", thread.operationId.take(10)).joinToString(" · ")
                    pending != null -> listOfNotNull(pending.agentName, "ACP").joinToString(" · ")
                    else -> L10n.t("cmp.d4.thread.acpIdle")
                }
                Text(sub, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(Space.xs))
            when {
                pending != null -> D4Tag(L10n.t("cmp.d4.thread.waitPermissionShort"), Palette.Amber)
                thread != null -> D4Tag(
                    when (thread.status) {
                        AiOperationStatus.RUNNING -> L10n.t("cmp.d4.thread.running")
                        AiOperationStatus.SUCCEEDED -> L10n.t("cmp.d4.thread.done")
                        AiOperationStatus.FAILED -> L10n.t("cmp.d4.thread.failed")
                        AiOperationStatus.DEGRADED -> L10n.t("cmp.d4.thread.degraded")
                        else -> L10n.t("cmp.d4.thread.idle")
                    },
                    accent,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
        if (thread == null && pending == null) {
            Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconBox(FluentIcon.Bot, size = 30.dp, tint = Palette.TextTertiary.copy(alpha = 0.5f))
                Spacer(Modifier.height(Space.sm))
                Text(L10n.t("cmp.d4.thread.none"), style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextSecondary)
                Text(L10n.t("cmp.d4.thread.hint"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, textAlign = TextAlign.Center)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                D4ProgressBar(progress = null, modifier = Modifier.weight(1f), height = 3.dp, color = Palette.Ai)
                Spacer(Modifier.width(Space.sm))
                D4MiniButton(L10n.t("agent.stop"), onStop, enabled = busy, height = 26.dp, icon = FluentIcon.Stop, container = Palette.Red.copy(alpha = 0.12f), onContainer = Palette.RedText)
            }
            return@D4Object
        }
        val steps = remember(thread, pending, L10n.language) {
            buildList {
                thread?.let { addAll(threadSteps(it)) }
                if (pending != null) add(L10n.t("cmp.d4.thread.requestWrite"))
            }.ifEmpty { listOf(pending?.toolTitle ?: L10n.t("cmp.d4.thread.permission")) }.take(4)
        }
        ThreadTimeline(steps, pending != null, running = thread?.running == true)
        if (pending != null) {
            Spacer(Modifier.height(Space.xs))
            PermissionBoxV4(pending)
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                D4ProgressBar(
                    progress = if (pending != null) null else if (thread?.status == AiOperationStatus.SUCCEEDED) 1f else null,
                    modifier = Modifier.fillMaxWidth(),
                    height = 3.dp,
                    color = Palette.Ai,
                    indeterminate = thread?.running == true && pending == null,
                )
                Spacer(Modifier.height(Space.xs))
                Text(
                    when {
                        pending != null -> L10n.t("cmp.d4.thread.waitingWriteConfirm")
                        thread != null && thread.latestMessage.isNotBlank() -> thread.latestMessage
                        else -> L10n.t("cmp.d4.thread.idle")
                    },
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.sm))
            D4MiniButton(
                L10n.t("agent.stop"),
                onStop,
                enabled = active || busy,
                height = 26.dp,
                icon = FluentIcon.Stop,
                container = Palette.Red.copy(alpha = 0.12f),
                onContainer = Palette.RedText,
            )
        }
    }
}

@Composable
private fun ThreadTimeline(steps: List<String>, pending: Boolean, running: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        steps.forEachIndexed { i, label ->
            val last = i == steps.lastIndex
            val state = when {
                pending && last -> 2
                running && last -> 2
                i == 0 -> 1
                !pending && !running -> 1
                last -> 2
                else -> 0
            }
            Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.width(18.dp).fillMaxHeight()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val lineColor = Palette.StrokeHover
                    if (!last) drawLine(lineColor, Offset(cx, cy), Offset(cx, size.height), strokeWidth = 1.dp.toPx())
                    if (i > 0) drawLine(lineColor, Offset(cx, 0f), Offset(cx, cy), strokeWidth = 1.dp.toPx())
                    when (state) {
                        1 -> {
                            drawCircle(Palette.Green.copy(alpha = 0.22f), radius = 5.5.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(Palette.GreenText, radius = 5.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.6.dp.toPx()))
                            drawCircle(Palette.GreenText, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
                        }
                        2 -> {
                            val c = if (pending) Palette.Amber else Palette.Accent
                            val ci = if (pending) Palette.AmberText else Palette.AccentText
                            drawCircle(c.copy(alpha = 0.22f), radius = 5.5.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(ci, radius = 5.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.6.dp.toPx()))
                            drawCircle(ci, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
                        }
                        else -> drawCircle(Palette.TextTertiary.copy(alpha = 0.7f), radius = 5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.4.dp.toPx()))
                    }
                }
                Spacer(Modifier.width(Space.xs))
                Text(
                    label,
                    style = Type.label.copy(fontWeight = if (state == 2) FontWeight.SemiBold else FontWeight.Normal, lineHeight = 16.sp),
                    color = when {
                        state == 2 -> if (pending) Palette.AmberText else Palette.TextPrimary
                        state == 1 -> Palette.TextSecondary
                        else -> Palette.TextTertiary
                    },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(Modifier.fillMaxWidth().height(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.width(18.dp).fillMaxHeight()) {
                val cx = size.width / 2f
                drawLine(Palette.StrokeHover, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.dp.toPx())
                drawCircle(Palette.Ai.copy(alpha = 0.28f), radius = 4.dp.toPx(), center = Offset(cx, size.height / 2f))
                drawCircle(Palette.AiText, radius = 2.dp.toPx(), center = Offset(cx, size.height / 2f))
            }
        }
    }
}

@Composable
private fun PermissionBoxV4(pending: PendingPermission) {
    val shape = RoundedCornerShape(Radius.controlLg)
    val bg = Palette.Amber.copy(alpha = 0.08f).compositeOver(Palette.Card)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(bg)
            .border(Material.borderWidth, Palette.Amber.copy(alpha = 0.45f), shape)
            .padding(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(FluentIcon.ShieldCheckmark, size = 13.dp, tint = Palette.AmberText)
            Spacer(Modifier.width(Space.xs))
            Text(
                L10n.t("cmp.d4.thread.requestWriteTitle", pending.agentName),
                style = Type.label.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp),
                color = Palette.AmberText,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = 4.dp)) {
            Text(pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.permission") }, style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val allowOnce = pending.allowOption()
        val allowAlways = pending.options.firstOrNull { it.kind == "allow_always" }
        val reject = pending.rejectOption()
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
            D4MiniButton(
                L10n.t("cmp.d4.thread.allowOnce"),
                { AcpPermissionCenter.respond(allowOnce?.optionId) },
                enabled = allowOnce != null,
                container = Palette.Accent,
                onContainer = Palette.OnAccent,
                height = 24.dp,
            )
            if (allowAlways != null) {
                D4MiniButton(
                    L10n.t("cmp.d4.thread.allowAlways"),
                    { AcpPermissionCenter.respond(allowAlways.optionId) },
                    height = 24.dp,
                )
            }
            D4MiniButton(
                L10n.t("cmp.d4.thread.deny"),
                { AcpPermissionCenter.respond(reject?.optionId) },
                enabled = reject != null,
                height = 24.dp,
                container = Palette.Red.copy(alpha = 0.16f),
                onContainer = Palette.RedText,
            )
        }
    }
}

// ══════════════════ 底部三物件 ══════════════════

@Composable
private fun DocsStackCard(project: Project?, payload: canopy.engine.DocsPayload?, onOpenDoc: (String) -> Unit) {
    val stack = remember(project, payload) { docStack(project, payload) }
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.sm + 2.dp)) {
        D4Eyebrow("STACK · " + L10n.t("cmp.d4.canvas.docsShort"))
        Spacer(Modifier.height(Space.xs))
        when {
            stack == null -> D4EmptyNote(L10n.t("cmp.d4.canvas.docsNone"))
            stack.isEmpty() -> D4EmptyNote(L10n.t("cmp.d4.canvas.docsDisclosedEmpty"))
            else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                stack.take(6).forEach { d ->
                    val interaction = remember(d.file) { MutableInteractionSource() }
                    Row(
                        Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(Radius.control))
                            .background(Palette.RowSurface).hoverable(interaction)
                            .clickable(interactionSource = interaction, indication = null) { onOpenDoc(d.file) }
                            .padding(horizontal = Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            d.file.substringBeforeLast('.', d.file).uppercase(),
                            style = Type.label.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 16.sp),
                            color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        when (d.exists) {
                            true -> D4Tag(L10n.t("cmp.d4.canvas.docCurrent"), Palette.Green)
                            false -> D4Tag(L10n.t("cmp.d4.canvas.docMissing"), Palette.Amber)
                            null -> D4Tag("?", Palette.Inlay)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PulseCard(project: Project?) {
    val facts = remember(project) { pulseFacts(project) }
    val coverage = remember(project) { docCoveragePercent(project) }
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.sm + 2.dp)) {
        D4Eyebrow("PULSE · " + L10n.t("cmp.d4.canvas.pulseShort"))
        Spacer(Modifier.height(Space.xs))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                PulseCell(facts.branches?.toString() ?: "?", L10n.t("cmp.d4.canvas.pulseBranches"), Modifier.weight(1f))
                PulseCell(facts.commits?.toString() ?: "?", L10n.t("cmp.d4.canvas.pulseCommits"), Modifier.weight(1f))
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                PulseCell(facts.dirty?.toString() ?: "?", L10n.t("cmp.d4.canvas.pulseDirty"), Modifier.weight(1f))
                PulseCell(coverage?.let { "$it%" } ?: "?", L10n.t("cmp.d4.canvas.pulseCoverage"), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PulseCell(value: String, label: String, modifier: Modifier) {
    val shape = RoundedCornerShape(Radius.control)
    Column(
        modifier.clip(shape).background(Palette.RowSurface)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(horizontal = Space.sm, vertical = 2.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(value, style = Type.label.copy(fontSize = 15.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold), color = Palette.TextPrimary, maxLines = 1)
        Text(label, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LedgerCard(
    project: Project?,
    busy: Boolean,
    onOpenCommit: () -> Unit,
    onGitOp: (String) -> Unit,
) {
    var gitOpen by remember { mutableStateOf(false) }
    D4Object(Modifier.fillMaxSize(), padding = PaddingValues(Space.sm + 2.dp)) {
        D4Eyebrow("LEDGER · " + L10n.t("cmp.d4.canvas.ledgerShort"))
        Spacer(Modifier.height(Space.xs))
        val lines = remember(project) {
            if (project == null) emptyList()
            else project.journal.takeLast(3).reversed().flatMap { j ->
                val hl = j.highlights.take(1).ifEmpty { listOf(j.summary) }
                hl.map { h -> (j.at.takeIf { it.length >= 16 }?.substring(11, 16) ?: "--:--") to h }
            }.take(3)
        }
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            when {
                project == null -> Text("?", style = Type.label, color = Palette.TextTertiary)
                !project.isReadable -> D4EmptyNote("读不出来：${project.error ?: "引擎未给原因"}")
                lines.isEmpty() -> D4EmptyNote(L10n.t("cmp.d4.canvas.ledgerNone"))
                else -> lines.forEach { (time, msg) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(time, style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1)
                        Spacer(Modifier.width(Space.xs))
                        Text(msg, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Box {
            val dirty = project?.let { p ->
                if (!p.isReadable) L10n.t("cmp.d4.repoUnreadable")
                else {
                    val mod = p.userDirtyCount?.takeIf { it >= 0 }
                    val untracked = p.untrackedCount?.takeIf { it >= 0 }
                    if (mod != null && untracked != null) L10n.t("cmp.d4.canvas.gitPill", mod, untracked)
                    else "git · ${mod ?: "?"} / ${untracked ?: "?"}"
                }
            } ?: "git · ?"
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                Modifier.clip(RoundedCornerShape(999.dp)).background(Palette.Amber.copy(alpha = 0.10f))
                    .border(Material.borderWidth, Palette.Amber.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
                    .hoverable(interaction, enabled = project?.isGit == true && !busy)
                    .clickable(interactionSource = interaction, indication = null, enabled = project?.isGit == true && !busy) { gitOpen = true }
                    .padding(horizontal = Space.sm, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(dirty, style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold), color = if (hovered) Palette.AmberText else Palette.AmberText.copy(alpha = 0.9f), maxLines = 1)
            }
            DropdownMenu(expanded = gitOpen, onDismissRequest = { gitOpen = false }, containerColor = Palette.Popover) {
                DropdownMenuItem(text = { Text(L10n.t("gitop.commit"), style = Type.body) }, onClick = { gitOpen = false; onOpenCommit() })
                listOf(
                    "pull" to "gitop.pull",
                    "push" to "gitop.push",
                    "fetch" to "gitop.fetch",
                    "stash" to "gitop.stash",
                    "unstash" to "gitop.unstash",
                ).forEach { (op, key) ->
                    DropdownMenuItem(text = { Text(L10n.t(key), style = Type.body) }, onClick = { gitOpen = false; onGitOp(op) })
                }
            }
        }
    }
}
