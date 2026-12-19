// DesktopCanvasChildren.kt —— v0.5 画布右侧的关联子组件（图画板内展开、非弹窗）。
//
// 六类子组件：受管文档同步视图 / Agent 执行 / Git 操作（含提交表单）/ Git Tree /
// 操作详情 / 项目说明。全部只读展示或把动作交回既有通道（AcpPermissionCenter、model.gitOp、
// model.runBrief、model.join loadGitLog）；数据缺失如实写「?」/空态，不伪造提交树或步骤比例。

package canopy.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import canopy.agent.AcpPermissionCenter
import canopy.agent.PendingPermission
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.engine.DocsPayload
import canopy.engine.GitLogPayload
import canopy.engine.Project
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.L10n
import canopy.ui.LoadState
import canopy.ui.MarkdownText
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import kotlinx.coroutines.launch

// ══════════════════ 子组件宿主 ══════════════════

@Composable
internal fun CanvasChildHost(
    active: ActiveChild,
    accent: Color,
    repoName: String,
    project: Project?,
    docs: DocsPayload?,
    docEntries: List<DocSyncEntry>,
    rows: List<CanvasOpRow>,
    runs: List<CanvasAgentRun>,
    gitLog: GitLogPayload?,
    gitLogState: LoadState,
    pending: PendingPermission?,
    gitStatus: CanvasGitStatus,
    gitFeedback: CanvasGitFeedback?,
    busy: Boolean,
    onClose: () -> Unit,
    onOpenDoc: (String) -> Unit,
    onRetryGitLog: () -> Unit,
    onGitOp: (String) -> Unit,
    onCommit: (String) -> Unit,
    onRunBrief: (List<String>) -> Unit,
    onStop: () -> Unit,
) {
    when (active.kind) {
        CanvasChildKind.DOC -> DocSyncChild(
            active = active,
            accent = accent,
            entries = docEntries,
            onClose = onClose,
        )
        CanvasChildKind.AGENT -> AgentChild(
            active = active,
            accent = accent,
            run = resolveChildRun(active, runs),
            pending = pending,
            busy = busy,
            onStop = onStop,
            onClose = onClose,
        )
        CanvasChildKind.GIT -> GitChild(
            repoName = repoName,
            project = project,
            status = gitStatus,
            feedback = gitFeedback,
            rows = rows,
            accent = accent,
            sourceLabel = active.sourceLabel,
            busy = busy,
            onGitOp = onGitOp,
            onCommit = onCommit,
            onClose = onClose,
        )
        CanvasChildKind.GITTREE -> GitTreeChild(
            active = active,
            accent = accent,
            project = project,
            gitLog = gitLog,
            gitLogState = gitLogState,
            onRetry = onRetryGitLog,
            onClose = onClose,
        )
        CanvasChildKind.OP_DETAIL -> OpDetailChild(
            active = active,
            accent = accent,
            row = rows.firstOrNull { it.id == active.opId },
            onOpenDoc = onOpenDoc,
            onClose = onClose,
        )
        CanvasChildKind.BRIEF -> BriefChild(
            active = active,
            accent = accent,
            repoName = repoName,
            project = project,
            docs = docs,
            rows = rows,
            gitLog = gitLog,
            busy = busy,
            onRunBrief = onRunBrief,
            onClose = onClose,
        )
    }
}

private fun resolveChildRun(active: ActiveChild, runs: List<CanvasAgentRun>): CanvasAgentRun? {
    active.runKey?.let { k -> runs.firstOrNull { it.id == k }?.let { return it } }
    active.runId?.let { rid -> runs.firstOrNull { it.runId == rid }?.let { return it } }
    return runs.firstOrNull { it.waiting } ?: runs.firstOrNull()
}

// ══════════════════ 共用外壳 ══════════════════

@Composable
private fun ChildHeader(
    icon: FluentIcon,
    accent: Color,
    sourceLabel: String,
    title: String,
    onClose: () -> Unit,
    tags: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = Space.md, end = Space.md, top = Space.md, bottom = Space.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(Radius.tile)).background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { IconBox(icon, size = 16.dp, tint = accent) }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    IconBox(FluentIcon.ArrowRight, size = 9.dp, tint = accent)
                    Text(
                        sourceLabel,
                        style = Type.micro.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                        color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(
                        title,
                        style = Type.card.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                        color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    tags?.invoke(this)
                }
            }
            D4ToolButton(
                FluentIcon.Dismiss,
                onClick = onClose,
                description = L10n.t("common.close"),
                bordered = true,
                size = 26.dp,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
    }
}

@Composable
private fun ChildFooter(
    meta: String,
    onClose: (() -> Unit)? = null,
    buttons: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Stroke))
        Row(
            Modifier.fillMaxWidth().padding(start = Space.md, end = Space.md, top = Space.sm, bottom = Space.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(
                meta,
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (buttons != null) buttons()
            if (onClose != null) {
                D4MiniButton(L10n.t("common.close"), onClose, height = 28.dp)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = Type.micro.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp),
        color = Palette.TextSecondary,
        maxLines = 1,
    )
}

@Composable
private fun DetailBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.controlLg))
            .background(Palette.Inset)
            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .padding(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
        content = content,
    )
}

@Composable
private fun KvRow(key: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            key,
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 17.sp),
            color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(64.dp),
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            value,
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 17.sp),
            color = Palette.TextSecondary,
            modifier = Modifier.weight(1f),
        )
    }
}

// ══════════════════ 1) 受管文档同步视图（README / AGENTS / CLAUDE 一起打开）══════════════════

@Composable
private fun DocSyncChild(
    active: ActiveChild,
    accent: Color,
    entries: List<DocSyncEntry>,
    onClose: () -> Unit,
) {
    val initial = remember(active.doc, entries) { docSyncInitialSelection(entries, active.doc) }
    var selected by remember(active.doc, entries) { mutableStateOf(initial) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun goTo(file: String) {
        selected = file
        val idx = entries.indexOfFirst { it.file == file }
        if (idx < 0) return
        scope.launch {
            if (Motion.reducedMotion) state.scrollToItem(idx + 0)
            else state.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(initial) {
        val idx = entries.indexOfFirst { it.file == initial }
        if (idx > 0) state.scrollToItem(idx)
    }

    Column(Modifier.fillMaxSize()) {
        ChildHeader(
            icon = FluentIcon.DocumentText,
            accent = accent,
            sourceLabel = active.sourceLabel,
            title = L10n.t("cmp.d4.canvas.doc.title"),
            onClose = onClose,
            tags = { if (entries.isNotEmpty()) CanvasTag(L10n.t("cmp.d4.canvas.doc.syncTag"), accent) },
        )
        if (entries.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(Space.md)) {
                D4EmptyNote(L10n.t("cmp.d4.canvas.docsNone"), Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        } else {
            // sticky 同步标签：固定在子组件顶部，不随文档栈滚走
            Column(
                Modifier.fillMaxWidth().background(Palette.Panel)
                    .padding(start = Space.md, end = Space.md, top = Space.sm, bottom = Space.xs),
            ) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    entries.forEach { entry ->
                        val activeTab = selected == entry.file
                        val interaction = remember(entry.file) { MutableInteractionSource() }
                        val hovered by interaction.collectIsHoveredAsState()
                        Row(
                            Modifier.height(23.dp).clip(RoundedCornerShape(Radius.tile))
                                .background(
                                    when {
                                        activeTab -> Palette.RowSurface
                                        hovered -> Palette.RowSurface.copy(alpha = 0.55f)
                                        else -> Color.Transparent
                                    },
                                )
                                .then(
                                    if (activeTab) Modifier.border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.tile))
                                    else Modifier,
                                )
                                .hoverable(interaction)
                                .clickable(interactionSource = interaction, indication = null) { goTo(entry.file) }
                                .padding(horizontal = Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val dot = when (entry.state) {
                                DocSyncState.CURRENT -> Palette.Green
                                DocSyncState.MISSING -> Palette.Amber
                                DocSyncState.UNREADABLE -> Palette.Red
                                DocSyncState.EMPTY -> Palette.TextSecondary
                                DocSyncState.UNKNOWN -> Palette.TextSecondary
                            }
                            Box(Modifier.size(5.dp).clip(RoundedCornerShape(999.dp)).background(dot))
                            Text(
                                entry.file,
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (activeTab) FontWeight.Bold else FontWeight.Medium),
                                color = if (activeTab) Palette.TextPrimary else Palette.TextSecondary,
                                maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Space.xs))
                Row(Modifier.fillMaxWidth().height(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        L10n.t("cmp.d4.canvas.doc.syncMeta", entries.size),
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                        color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        L10n.t("cmp.d4.canvas.doc.syncHint"),
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                        color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                    )
                }
            }
            LazyColumn(
                state = state,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                itemsIndexed(entries, key = { _, e -> e.file }) { _, entry ->
                    DocSyncSection(entry, selected == entry.file)
                }
            }
        }
        ChildFooter(
            meta = L10n.t("cmp.d4.canvas.doc.foot"),
            onClose = onClose,
        )
    }
}

@Composable
private fun DocSyncSection(entry: DocSyncEntry, active: Boolean) {
    val shape = RoundedCornerShape(Radius.controlLg)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Palette.Inset)
            .border(
                Material.borderWidth,
                if (active) Palette.Accent.copy(alpha = 0.40f).compositeOver(Palette.Stroke) else Palette.Stroke,
                shape,
            )
            .padding(Space.sm).testTag("doc-section-${entry.file}"),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
            Text(
                docStateMeta(entry),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, softWrap = false,
            )
        }
        when (entry.state) {
            DocSyncState.MISSING -> Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile))
                    .background(Palette.Panel.copy(alpha = 0.55f))
                    .border(Material.borderWidth, Palette.StrokeHover, RoundedCornerShape(Radius.tile))
                    .padding(Space.sm),
            ) {
                Text(
                    L10n.t("cmp.d4.canvas.doc.missingPlaceholder"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Palette.TextSecondary,
                )
            }
            DocSyncState.UNREADABLE -> D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                IconBox(FluentIcon.Warning, size = 13.dp, tint = Palette.AmberText)
                Spacer(Modifier.width(Space.xs))
                Text(L10n.t("cmp.detail.docsUnreadable", entry.file), style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.AmberText)
            }
            DocSyncState.EMPTY -> D4EmptyNote(L10n.t("cmp.detail.emptyFile"), Modifier.fillMaxWidth())
            else -> {
                val body = entry.content
                if (body == null) {
                    D4EmptyNote(L10n.t("cmp.detail.docsNoContent"), Modifier.fillMaxWidth())
                } else {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile))
                            .background(Palette.BgBase.copy(alpha = 0.65f))
                            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.tile))
                            .padding(Space.sm),
                    ) {
                        MarkdownText(
                            body,
                            Modifier.fillMaxWidth(),
                            style = Type.body.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        )
                    }
                }
            }
        }
    }
}

private fun docStateMeta(entry: DocSyncEntry): String = when (entry.state) {
    DocSyncState.CURRENT -> L10n.t("cmp.d4.canvas.doc.syncedMeta")
    DocSyncState.MISSING -> L10n.t("cmp.d4.canvas.doc.waitDeep")
    DocSyncState.UNREADABLE -> L10n.t("cmp.d4.canvas.doc.readFailedMeta")
    DocSyncState.EMPTY -> ""
    DocSyncState.UNKNOWN -> "?"
}

// ══════════════════ 2) Agent 执行子组件 ══════════════════

@Composable
private fun AgentChild(
    active: ActiveChild,
    accent: Color,
    run: CanvasAgentRun?,
    pending: PendingPermission?,
    busy: Boolean,
    onStop: () -> Unit,
    onClose: () -> Unit,
) {
    if (run == null) {
        Column(Modifier.fillMaxSize()) {
            ChildHeader(
                icon = FluentIcon.Bot, accent = accent, sourceLabel = active.sourceLabel,
                title = L10n.t("cmp.d4.canvas.agent.none"), onClose = onClose,
            )
            Box(Modifier.weight(1f).fillMaxWidth().padding(Space.md)) {
                D4EmptyNote(L10n.t("cmp.d4.thread.none"), Modifier.fillMaxWidth())
            }
            ChildFooter(L10n.t("cmp.d4.canvas.agent.foot"), onClose = onClose)
        }
        return
    }
    val (statusText, statusColor) = childRunStatus(run)
    val states = remember(run.steps, run.stepDone, run.waiting, run.status) { agentStepStates(run) }
    val icon = when (run.kind) {
        AiOperationKind.BRIEF -> FluentIcon.ChatHelp
        AiOperationKind.ARCHITECTURE, AiOperationKind.CODEGRAPH -> FluentIcon.Flowchart
        AiOperationKind.AGENT -> FluentIcon.Bot
        else -> FluentIcon.Bot
    }
    var decision by remember(active.sourceKey, active.sourceLabel, run.id) { mutableStateOf<String?>(null) }
    val livePending = pending?.takeIf { run.waiting }
    val scroll = rememberScrollState()

    Column(Modifier.fillMaxSize()) {
        ChildHeader(
            icon = icon,
            accent = accent,
            sourceLabel = active.sourceLabel,
            title = run.title,
            onClose = onClose,
            tags = { CanvasTag(statusText, statusColor) },
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = Space.md, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(
                "${run.backend} · ACP · ${run.operationKey} · ${clockLabelEpoch(run.updatedAt)}",
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // 运行摘要：步骤条 + 完成步数/总步数 + 说明
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Inset)
                    .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
                    .padding(horizontal = Space.sm, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                AgentStepBars(states, Modifier.width(96.dp), height = 4.dp)
                Text(
                    L10n.t("cmp.d4.canvas.agent.stepSummary", "${run.stepDone}/${run.stepTotal}", agentStepSummary(run)),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            // 竖向时间线 + 内联权限盒
            Column(Modifier.fillMaxWidth()) {
                run.steps.forEachIndexed { idx, step ->
                    val st = states.getOrNull(idx) ?: AgentStepState.TODO
                    val last = idx == run.steps.lastIndex
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Canvas(Modifier.width(16.dp).fillMaxHeight()) {
                            val cx = size.width / 2f
                            val cy = 8.dp.toPx()
                            if (!last) {
                                drawLine(Palette.StrokeHover, Offset(cx, cy + 7.dp.toPx()), Offset(cx, size.height + 8.dp.toPx()), strokeWidth = 1.dp.toPx())
                            }
                            val c = when (st) {
                                AgentStepState.DONE -> Palette.Green
                                AgentStepState.CURRENT_WAIT -> Palette.Amber
                                AgentStepState.CURRENT_AI -> Palette.Ai
                                AgentStepState.FAILED -> Palette.Red
                                AgentStepState.TODO -> Palette.TextSecondary
                            }
                            val r = 5.5.dp.toPx()
                            drawCircle(c.copy(alpha = if (st == AgentStepState.TODO) 0.08f else 0.16f), radius = r + 2.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(Palette.Panel, radius = r, center = Offset(cx, cy))
                            drawCircle(c, radius = r, center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
                            if (st == AgentStepState.DONE) {
                                drawCircle(c, radius = 1.8.dp.toPx(), center = Offset(cx, cy))
                            }
                        }
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else Space.sm)) {
                            Text(
                                step,
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (st == AgentStepState.CURRENT_AI || st == AgentStepState.CURRENT_WAIT) FontWeight.Bold else FontWeight.Medium),
                                color = when (st) {
                                    AgentStepState.DONE -> Palette.TextSecondary
                                    AgentStepState.CURRENT_WAIT -> Palette.AmberText
                                    AgentStepState.CURRENT_AI -> Palette.TextPrimary
                                    AgentStepState.FAILED -> Palette.RedText
                                    AgentStepState.TODO -> Palette.TextSecondary
                                },
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                stepDescription(st),
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            if (last && livePending != null && decision == null) {
                                Spacer(Modifier.height(Space.xs))
                                PermissionBoxV5(
                                    pending = livePending,
                                    onDecide = { choice, optionId ->
                                        decision = choice
                                        AcpPermissionCenter.respond(optionId)
                                    },
                                )
                            }
                            if (last && decision != null) {
                                Spacer(Modifier.height(Space.xs))
                                ResolvedDecisionBox(decision!!)
                            }
                        }
                    }
                }
            }
            // 最近输出（真实 AI 日志消息；没有就如实说没有）
            DetailBox {
                SectionLabel(L10n.t("cmp.d4.canvas.agent.live"))
                Text(
                    run.latestMessage.ifBlank { L10n.t("cmp.d4.canvas.agent.noOutput") },
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = Palette.TextSecondary,
                )
            }
        }
        ChildFooter(
            meta = L10n.t("cmp.d4.canvas.agent.foot"),
            buttons = {
                D4MiniButton(
                    L10n.t("agent.stop"),
                    onStop,
                    enabled = run.active || busy,
                    height = 28.dp,
                    icon = FluentIcon.Stop,
                    container = Palette.Red.copy(alpha = 0.16f),
                    onContainer = Palette.RedText,
                )
            },
            onClose = null,
        )
    }
}

private fun childRunStatus(run: CanvasAgentRun): Pair<String, Color> = when {
    run.waiting -> L10n.t("cmp.d4.thread.waitPermissionShort") to Palette.Amber
    run.status == AiOperationStatus.RUNNING -> L10n.t("cmp.d4.thread.running") to Palette.Ai
    run.status == AiOperationStatus.SUCCEEDED -> L10n.t("cmp.d4.thread.done") to Palette.Green
    run.status == AiOperationStatus.FAILED -> L10n.t("cmp.d4.thread.failed") to Palette.Red
    run.status == AiOperationStatus.CANCELLED -> L10n.t("cmp.d4.canvas.op.statusCancelled") to Palette.TextSecondary
    run.status == AiOperationStatus.DEGRADED -> L10n.t("cmp.d4.thread.degraded") to Palette.TextSecondary
    else -> L10n.t("cmp.d4.thread.idle") to Palette.TextSecondary
}

private fun agentStepSummary(run: CanvasAgentRun): String = when {
    run.waiting -> L10n.t("cmp.d4.canvas.agent.summaryWaiting")
    run.status == AiOperationStatus.RUNNING -> L10n.t("cmp.d4.canvas.agent.summaryRunning")
    run.status == AiOperationStatus.SUCCEEDED -> L10n.t("cmp.d4.canvas.agent.summaryDone")
    run.status == AiOperationStatus.FAILED -> L10n.t("cmp.d4.canvas.agent.summaryFailed")
    run.status == AiOperationStatus.CANCELLED -> L10n.t("cmp.d4.canvas.op.statusCancelled")
    run.status == AiOperationStatus.DEGRADED -> L10n.t("cmp.d4.thread.degraded")
    else -> L10n.t("cmp.d4.thread.idle")
}

private fun stepDescription(st: AgentStepState): String = when (st) {
    AgentStepState.DONE -> L10n.t("cmp.d4.canvas.agent.stepDone")
    AgentStepState.CURRENT_WAIT -> L10n.t("cmp.d4.canvas.agent.stepWait")
    AgentStepState.CURRENT_AI -> L10n.t("cmp.d4.canvas.agent.stepRunning")
    AgentStepState.FAILED -> L10n.t("cmp.d4.canvas.agent.stepFailed")
    AgentStepState.TODO -> L10n.t("cmp.d4.canvas.agent.stepTodo")
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PermissionBoxV5(pending: PendingPermission, onDecide: (choice: String, optionId: String?) -> Unit) {
    val shape = RoundedCornerShape(Radius.controlLg)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Palette.Amber.copy(alpha = 0.08f).compositeOver(Palette.Inset))
            .border(Material.borderWidth, Palette.Amber.copy(alpha = 0.46f), shape)
            .padding(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(FluentIcon.ShieldCheckmark, size = 13.dp, tint = Palette.AmberText)
            Spacer(Modifier.width(Space.xs))
            Text(
                L10n.t("cmp.d4.thread.requestWriteTitle", pending.agentName),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                color = Palette.AmberText, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
            Text(
                pending.toolTitle.ifBlank { L10n.t("cmp.d4.thread.permission") },
                style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        val allowOnce = pending.allowOption()
        val allowAlways = pending.options.firstOrNull { it.kind == "allow_always" }
        val reject = pending.rejectOption()
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            D4MiniButton(
                L10n.t("cmp.d4.thread.allowOnce"),
                { onDecide("once", allowOnce?.optionId) },
                enabled = allowOnce != null,
                height = 24.dp,
                primary = true,
            )
            if (allowAlways != null) {
                D4MiniButton(
                    L10n.t("cmp.d4.canvas.agent.allowAlwaysTask"),
                    { onDecide("always", allowAlways.optionId) },
                    height = 24.dp,
                )
            }
            D4MiniButton(
                L10n.t("cmp.d4.thread.deny"),
                { onDecide("deny", reject?.optionId) },
                enabled = reject != null,
                height = 24.dp,
                container = Palette.Red.copy(alpha = 0.16f),
                onContainer = Palette.RedText,
            )
        }
    }
}

@Composable
private fun ResolvedDecisionBox(choice: String) {
    val allow = choice == "once" || choice == "always"
    val tag = when (choice) {
        "once" -> L10n.t("cmp.d4.canvas.agent.approvedOnce")
        "always" -> L10n.t("cmp.d4.canvas.agent.approvedAlways")
        else -> L10n.t("cmp.d4.canvas.agent.denied")
    }
    val desc = if (allow) L10n.t("cmp.d4.canvas.agent.resolvedAllow") else L10n.t("cmp.d4.canvas.agent.resolvedDeny")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile))
            .background(Palette.Inset)
            .border(Material.borderWidth, Palette.StrokeHover, RoundedCornerShape(Radius.tile))
            .padding(horizontal = Space.sm, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        CanvasTag(tag, if (allow) Palette.Green else Palette.Amber)
        Text(desc, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 2)
    }
}

// ══════════════════ 3) Git 操作子组件（含提交表单二级）══════════════════

private val INLINE_COMMIT_TYPES = listOf("docs", "feat", "fix", "chore", "refactor")

@Composable
private fun GitChild(
    repoName: String,
    project: Project?,
    status: CanvasGitStatus,
    feedback: CanvasGitFeedback?,
    rows: List<CanvasOpRow>,
    accent: Color,
    sourceLabel: String,
    busy: Boolean,
    onGitOp: (String) -> Unit,
    onCommit: (String) -> Unit,
    onClose: () -> Unit,
) {
    val isGit = project?.isGit == true && project.isReadable
    var showForm by remember { mutableStateOf(false) }
    var commitType by remember { mutableStateOf("docs") }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val message = remember(commitType, title, description) { commitMessageFor(commitType, title, description) }
    val gitRows = remember(rows) { rows.filter { it.kind == CanvasOpKind.GIT }.take(2) }
    val scroll = rememberScrollState()

    // 提交成功才收起（失败留在表单里；与弹窗提交同款纪律）
    LaunchedEffect(feedback?.at, feedback?.ok, submitted) {
        if (submitted && feedback != null && feedback.op == "commit" && feedback.ok) onClose()
    }

    Column(Modifier.fillMaxSize()) {
        ChildHeader(
            icon = FluentIcon.BranchFork,
            accent = accent,
            sourceLabel = sourceLabel,
            title = L10n.t("cmp.d4.canvas.git.ops"),
            onClose = onClose,
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = Space.md, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            if (!showForm) {
                // 工作区摘要：分支名/状态/计数都挤在一行，分支组必须 let 出右侧计数（英文标签比中文宽约 40%，
                // 旧写法固定 widthIn(max=96) 会把计数挤出卡片或截断）；分支名在组内可收缩省略，计数永远完整靠右。
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Inset)
                        .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
                        .padding(horizontal = Space.sm, vertical = Space.sm).testTag("git-summary-row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconBox(FluentIcon.BranchFork, size = 13.dp, tint = Palette.TextSecondary)
                        Text(
                            status.branch,
                            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                            color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).testTag("git-summary-branch"),
                        )
                        when (status.clean) {
                            true -> CanvasTag(L10n.t("cmp.d4.canvas.git.clean"), Palette.Green)
                            false -> CanvasTag(L10n.t("cmp.d4.canvas.git.dirty"), Palette.Amber)
                            null -> CanvasTag(L10n.t("cmp.d4.canvas.git.statusUnknown"), Palette.Inlay)
                        }
                    }
                    Text(
                        L10n.t("cmp.d4.canvas.git.counts", status.modified?.toString() ?: "?", status.untracked?.toString() ?: "?"),
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                        color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                        modifier = Modifier.testTag("git-summary-counts"),
                    )
                }
                if (!isGit) D4EmptyNote(L10n.t("cmp.d4.canvas.git.noRepo"), Modifier.fillMaxWidth())
                feedback?.let { fb -> GitFeedbackBox(fb) }
                SectionLabel(L10n.t("cmp.d4.canvas.git.quick"))
                GitActionRow(
                    icon = FluentIcon.Edit,
                    title = L10n.t("cmp.d4.canvas.git.commitEntry"),
                    sub = L10n.t("cmp.d4.canvas.git.commitEntrySub"),
                    primary = true,
                    enabled = isGit && !busy,
                    showChevron = true,
                    onClick = { showForm = true },
                )
                listOf(
                    Triple("pull", FluentIcon.ArrowSync, "cmp.d4.canvas.git.pullSub"),
                    Triple("push", FluentIcon.ArrowRight, "cmp.d4.canvas.git.pushSub"),
                    Triple("fetch", FluentIcon.Scan, "cmp.d4.canvas.git.fetchSub"),
                    Triple("stash", FluentIcon.Folder, "cmp.d4.canvas.git.stashSub"),
                    Triple("unstash", FluentIcon.FolderOpen, "cmp.d4.canvas.git.unstashSub"),
                ).forEach { (op, icon, subKey) ->
                    GitActionRow(
                        icon = icon,
                        title = op.replaceFirstChar { it.uppercase() },
                        sub = L10n.t(subKey),
                        primary = false,
                        enabled = isGit && !busy,
                        showChevron = false,
                        onClick = { onGitOp(op) },
                    )
                }
                SectionLabel(L10n.t("cmp.d4.canvas.git.recent"), Modifier.padding(top = Space.xs))
                DetailBox {
                    if (gitRows.isEmpty()) {
                        Text(
                            L10n.t("cmp.d4.canvas.git.noRecent"),
                            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                            color = Palette.TextSecondary,
                        )
                    } else {
                        gitRows.forEach { r ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                                Text(
                                    r.time,
                                    style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 15.sp),
                                    color = Palette.AccentText, maxLines = 1, softWrap = false,
                                )
                                Text(
                                    r.title,
                                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                    color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    r.status,
                                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                                    color = if (r.tone == CanvasOpTone.FAILED) Palette.RedText else Palette.GreenText,
                                    maxLines = 1, softWrap = false,
                                )
                            }
                        }
                    }
                }
                Text(
                    L10n.t("cmp.d4.canvas.git.note"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Palette.TextSecondary,
                )
            } else {
                val backInteraction = remember { MutableInteractionSource() }
                Row(
                    Modifier.clip(RoundedCornerShape(Radius.tile)).hoverable(backInteraction)
                        .clickable(interactionSource = backInteraction, indication = null) { showForm = false }
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    IconBox(FluentIcon.ArrowLeft, size = 12.dp, tint = Palette.TextSecondary)
                    Text(
                        L10n.t("cmp.d4.canvas.git.back"),
                        style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
                        color = Palette.TextSecondary,
                    )
                }
                Text(
                    L10n.t("cmp.d4.canvas.git.commitType"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = Palette.TextSecondary,
                )
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    INLINE_COMMIT_TYPES.forEach { t ->
                        val active = commitType == t
                        val chipInteraction = remember(t) { MutableInteractionSource() }
                        Box(
                            Modifier.height(24.dp).clip(RoundedCornerShape(Radius.tile))
                                .background(if (active) Palette.Accent.copy(alpha = 0.14f) else Palette.Inset)
                                .border(
                                    Material.borderWidth,
                                    if (active) Palette.Accent.copy(alpha = 0.42f) else Palette.Stroke,
                                    RoundedCornerShape(Radius.tile),
                                )
                                .hoverable(chipInteraction, enabled = !busy)
                                .clickable(interactionSource = chipInteraction, indication = null, enabled = !busy) { commitType = t }
                                .padding(horizontal = Space.sm),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                t,
                                style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
                                color = if (active) Palette.AccentText else Palette.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    L10n.t("cmp.d4.canvas.git.commitTitleLabel"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = Palette.TextSecondary,
                )
                D4TextField(
                    value = title,
                    onValueChange = { title = it; submitted = false },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = L10n.t("cmp.d4.canvas.git.commitTitlePlaceholder"),
                    enabled = isGit && !busy,
                )
                Text(
                    L10n.t("cmp.d4.canvas.git.commitDesc"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = Palette.TextSecondary,
                )
                D4TextField(
                    value = description,
                    onValueChange = { description = it; submitted = false },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = L10n.t("cmp.d4.canvas.git.commitDescPlaceholder"),
                    enabled = isGit && !busy,
                    singleLine = false,
                )
                Text(
                    L10n.t("cmp.d4.canvas.git.commitHint"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary,
                )
                if (status.clean == true) {
                    D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.xs)) {
                        IconBox(FluentIcon.Info, size = 13.dp, tint = Palette.AmberText)
                        Spacer(Modifier.width(Space.xs))
                        Text(L10n.t("cmp.d4.canvas.git.commitClean"), style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.AmberText)
                    }
                }
                if (submitted && feedback != null && feedback.op == "commit" && !feedback.ok) {
                    GitFeedbackBox(feedback)
                }
            }
        }
        if (showForm) {
            val canSubmit = canSubmitInlineCommit(busy, message, status, isGit)
            ChildFooter(
                meta = L10n.t("cmp.d4.canvas.git.footForm"),
                buttons = {
                    D4MiniButton(
                        if (busy) L10n.t("cmp.d4.canvas.git.commitRunning") else L10n.t("cmp.d4.canvas.git.commitSubmit"),
                        onClick = {
                            val msg = message
                            if (msg != null) {
                                submitted = true
                                onCommit(msg)
                            }
                        },
                        enabled = canSubmit,
                        height = 28.dp,
                        primary = true,
                        icon = FluentIcon.Checkmark,
                    )
                },
            )
        } else {
            ChildFooter(
                meta = L10n.t("cmp.d4.canvas.git.footHome"),
                onClose = onClose,
            )
        }
    }
}

@Composable
private fun GitFeedbackBox(fb: CanvasGitFeedback) {
    val ok = fb.ok
    D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
        IconBox(if (ok) FluentIcon.CheckmarkCircle else FluentIcon.Warning, size = 13.dp, tint = if (ok) Palette.GreenText else Palette.AmberText)
        Spacer(Modifier.width(Space.xs))
        Text(
            fb.text.trim().take(360).ifEmpty { if (ok) L10n.t("cmp.d4.canvas.git.resultOk", fb.op) else L10n.t("cmp.d4.canvas.git.resultFail", fb.op) },
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
            color = if (ok) Palette.TextSecondary else Palette.AmberText,
            maxLines = 4, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GitActionRow(
    icon: FluentIcon,
    title: String,
    sub: String,
    primary: Boolean,
    enabled: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Radius.controlLg)
    val bg = when {
        !enabled -> Palette.Inset.copy(alpha = 0.5f)
        primary -> Palette.Accent.copy(alpha = if (hovered) 0.22f else 0.14f)
        hovered -> Palette.RowSurface
        else -> Palette.Inset
    }
    val border = when {
        !enabled -> Palette.Stroke
        primary -> Palette.Accent.copy(alpha = 0.36f)
        hovered -> Palette.StrokeHover
        else -> Palette.Stroke
    }
    Row(
        Modifier.fillMaxWidth().height(36.dp).clip(shape).background(bg)
            .border(Material.borderWidth, border, shape)
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(Radius.tile))
                .background(if (primary) Palette.Accent else Palette.Inset)
                .border(Material.borderWidth, if (primary) Color.Transparent else Palette.Stroke, RoundedCornerShape(Radius.tile)),
            contentAlignment = Alignment.Center,
        ) {
            IconBox(
                icon,
                size = 13.dp,
                tint = when {
                    !enabled -> Palette.TextSecondary
                    primary -> Palette.OnAccent
                    else -> Palette.TextSecondary
                },
            )
        }
        Text(
            title,
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold),
            color = if (enabled) Palette.TextPrimary else Palette.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            sub,
            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
            color = Palette.TextSecondary, maxLines = 1, softWrap = false,
        )
        if (showChevron) IconBox(FluentIcon.ChevronRight, size = 11.dp, tint = Palette.TextSecondary)
    }
}

// ══════════════════ 4) Git Tree 子组件 ══════════════════

@Composable
private fun GitTreeChild(
    active: ActiveChild,
    accent: Color,
    project: Project?,
    gitLog: GitLogPayload?,
    gitLogState: LoadState,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val currentBranch = project?.currentBranch?.takeIf { it.isNotBlank() } ?: project?.defaultBranch?.takeIf { it.isNotBlank() } ?: "?"
    val tree = remember(gitLog, currentBranch) {
        gitLog?.takeIf { it.ok && it.commits.isNotEmpty() }?.let { buildGitTree(it, currentBranch) }
    }
    val snapshot = remember(project) { branchHeadSnapshot(project) }
    val rows = tree?.rows.orEmpty()
    var selected by remember(active.hash, tree) { mutableStateOf(active.hash) }
    LaunchedEffect(tree) {
        if (selected == null || rows.none { it.hash == selected }) selected = rows.firstOrNull()?.hash
    }
    val scroll = rememberScrollState()
    val failed = gitLogState as? LoadState.Failed

    Column(Modifier.fillMaxSize()) {
        ChildHeader(
            icon = FluentIcon.BranchFork,
            accent = accent,
            sourceLabel = active.sourceLabel,
            title = "Git Tree",
            onClose = onClose,
            tags = { CanvasTag(L10n.t("cmp.d4.canvas.tree.badge"), accent) },
        )
        Column(Modifier.weight(1f).fillMaxWidth()) {
            when {
                failed != null -> {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(scroll)
                            .padding(horizontal = Space.md, vertical = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        D4Inset(Modifier.fillMaxWidth(), PaddingValues(horizontal = Space.sm, vertical = Space.xs)) {
                            IconBox(FluentIcon.Warning, size = 13.dp, tint = Palette.AmberText)
                            Spacer(Modifier.width(Space.xs))
                            Text(
                                L10n.t("cmp.d4.canvas.tree.unavailable", failed.reason),
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                color = Palette.AmberText,
                            )
                        }
                        BranchSnapshotSection(snapshot)
                    }
                }
                gitLogState is LoadState.Loading && tree == null -> {
                    Box(Modifier.fillMaxSize().padding(Space.md)) {
                        D4EmptyNote(L10n.t("cmp.d4.canvas.tree.loading"), Modifier.fillMaxWidth())
                    }
                }
                tree == null || rows.isEmpty() -> {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(scroll)
                            .padding(horizontal = Space.md, vertical = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        D4EmptyNote(L10n.t("cmp.d4.canvas.tree.empty"), Modifier.fillMaxWidth())
                        BranchSnapshotSection(snapshot)
                    }
                }
                else -> {
                    // 摘要 + 图例固定；下方提交列表滚动
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(start = Space.md, end = Space.md, top = Space.sm),
                    ) {
                        // 分支/标签/排序一行：分支组占左并可省略，右侧排序文案始终完整（英文下三者合计会超过 316 面板）。
                        Row(
                            Modifier.fillMaxWidth().height(22.dp).testTag("tree-summary-row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                IconBox(FluentIcon.BranchFork, size = 12.dp, tint = Palette.TextPrimary)
                                Text(
                                    currentBranch,
                                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                                    color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false).testTag("tree-summary-branch"),
                                )
                                CanvasTag(
                                    if (tree.truncated) L10n.t("cmp.d4.canvas.tree.commitsPlus", rows.size) else L10n.t("cmp.d4.canvas.tree.commits", rows.size),
                                    Palette.Accent,
                                )
                                CanvasTag(L10n.t("cmp.d4.canvas.tree.branches", tree.branchNames.size), Palette.Deep)
                            }
                            Text(
                                L10n.t("cmp.d4.canvas.tree.order"),
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                                modifier = Modifier.testTag("tree-summary-order"),
                            )
                        }
                        Spacer(Modifier.height(Space.xs))
                        val tags = rows.flatMap { it.refs }.filter { it.kind == GitRefKind.TAG }.map { it.label }.distinct().take(2)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            tree.branchNames.take(4).forEachIndexed { idx, name ->
                                GitLegend(name, if (idx == 0) Palette.Accent else Palette.Deep, line = true)
                            }
                            tags.forEach { t -> GitLegend(t, Palette.Green, line = false) }
                        }
                        Spacer(Modifier.height(Space.xs))
                    }
                    Box(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
                        Column(Modifier.fillMaxWidth()) {
                            val rowH = 44.dp
                            Box(Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth()) {
                                    rows.forEachIndexed { idx, row ->
                                        GitCommitRow(
                                            row = row,
                                            selected = selected == row.hash,
                                            height = rowH,
                                            onClick = { selected = row.hash },
                                        )
                                    }
                                }
                                GitGraphCanvas(
                                    data = tree,
                                    selectedHash = selected,
                                    rowHeight = rowH,
                                    modifier = Modifier.width(54.dp).height(rowH * rows.size),
                                )
                            }
                            Text(
                                L10n.t("cmp.d4.canvas.tree.note"),
                                style = Type.label.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                color = Palette.TextSecondary,
                                modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                            )
                        }
                    }
                }
            }
        }
        ChildFooter(
            meta = if (rows.isNotEmpty()) L10n.t("cmp.d4.canvas.tree.foot", rows.size)
                else L10n.t("cmp.d4.canvas.tree.footSnapshot", snapshot.size),
            buttons = {
                if (failed != null || tree == null || rows.isEmpty()) {
                    D4MiniButton(L10n.t("cmp.d4.canvas.tree.retry"), onRetry, height = 28.dp, icon = FluentIcon.ArrowSync)
                }
            },
            onClose = onClose,
        )
    }
}

@Composable
private fun GitLegend(label: String, color: Color, line: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (line) {
            Box(Modifier.width(12.dp).height(2.dp).clip(RoundedCornerShape(2.dp)).background(color))
        } else {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(color))
        }
        Text(label, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun GitCommitRow(
    row: GitTreeRow,
    selected: Boolean,
    height: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val interaction = remember(row.hash) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val refs = row.refs.take(2)
    Box(
        Modifier.fillMaxWidth().height(height)
            .background(
                when {
                    selected -> Palette.Amber.copy(alpha = 0.09f).compositeOver(Palette.Panel)
                    hovered -> Palette.RowSurface
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        if (selected) {
            Box(Modifier.align(Alignment.CenterStart).width(2.dp).fillMaxHeight().background(Palette.Amber))
        }
        Column(
            Modifier.fillMaxSize().padding(start = 56.dp, end = Space.sm),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(
                    row.subject,
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                refs.forEach { r -> RefChip(r) }
            }
            Spacer(Modifier.height(1.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(
                    row.short,
                    style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                    color = Palette.AmberText, maxLines = 1, softWrap = false,
                )
                Text(
                    row.author,
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    row.time,
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun RefChip(ref: GitRefChip) {
    val color = when (ref.kind) {
        GitRefKind.CURRENT -> Palette.Accent
        GitRefKind.TAG -> Palette.Green
        GitRefKind.BRANCH -> Palette.Deep
        GitRefKind.REMOTE -> Palette.Inlay
    }
    // 提交行里最多摆两枚 ref 标签；长分支名要限宽省略，不能把提交标题挤成 0 宽或顶出面板。
    CanvasTag(ref.label, color, modifier = Modifier.widthIn(max = 88.dp).testTag("git-ref-chip"))
}

@Composable
private fun GitGraphCanvas(
    data: GitTreeData,
    selectedHash: String?,
    rowHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val d = density
        val rowPx = rowHeight.toPx()
        val laneGapPx = (if (data.laneCount <= 2) 24f else minOf(16f, 44f / maxOf(1, data.laneCount - 1))) * d
        val baseX = 10f * d
        fun x(lane: Int): Float = baseX + lane.coerceAtLeast(0) * laneGapPx
        fun y(rowIdx: Int): Float = rowIdx * rowPx + rowPx / 2f
        val laneColors = listOf(Palette.Accent, Palette.Deep, Palette.Ai, Palette.Green, Palette.Amber, Palette.Red)
        fun laneColor(lane: Int): Color = laneColors[((lane % laneColors.size) + laneColors.size) % laneColors.size]

        // 边：同泳道直线，跨泳道合并/分叉用三次曲线；半透明避免压住文字
        data.edges.forEach { e ->
            val from = Offset(x(e.fromLane), y(e.fromRow))
            val to = Offset(x(e.toLane), y(e.toRow))
            val col = laneColor(e.fromLane)
            val alpha = if (e.fromLane == e.toLane) 0.55f else 0.62f
            val sw = 1.6.dp.toPx()
            if (e.fromLane == e.toLane) {
                drawLine(col.copy(alpha = alpha), from, to, strokeWidth = sw, cap = StrokeCap.Round)
            } else {
                val my = (from.y + to.y) / 2f
                val path = Path().apply {
                    moveTo(from.x, from.y)
                    cubicTo(from.x, my, to.x, my, to.x, to.y)
                }
                drawPath(path, col.copy(alpha = alpha), style = Stroke(width = sw, cap = StrokeCap.Round))
            }
        }
        // 节点：选中提交加琥珀光环（设计稿 selected 口径）
        data.rows.forEachIndexed { idx, row ->
            val cx = x(row.lane)
            val cy = y(idx)
            val col = laneColor(row.lane)
            if (row.hash == selectedHash) {
                drawCircle(Palette.Amber.copy(alpha = 0.18f), radius = 7.5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Palette.Amber.copy(alpha = 0.80f), radius = 7.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.2.dp.toPx()))
            }
            drawCircle(Palette.Panel, radius = 4.2.dp.toPx(), center = Offset(cx, cy))
            drawCircle(col, radius = if (row.merge) 4.4.dp.toPx() else 3.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.8.dp.toPx()))
            if (row.merge) drawCircle(col, radius = 1.6.dp.toPx(), center = Offset(cx, cy))
        }
    }
}

@Composable
private fun BranchSnapshotSection(snapshot: List<GitTreeRow>) {
    if (snapshot.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        SectionLabel(L10n.t("cmp.d4.canvas.tree.branchHeads"))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Inset)
                .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg)),
        ) {
            snapshot.forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(38.dp).padding(horizontal = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    Text(
                        row.short,
                        style = Type.label.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                        color = Palette.AccentText, maxLines = 1, softWrap = false,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            row.subject,
                            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold),
                            color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${row.refs.firstOrNull()?.label ?: "?"} · ${row.time}",
                            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                            color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ══════════════════ 5) 操作详情子组件 ══════════════════

@Composable
private fun OpDetailChild(
    active: ActiveChild,
    accent: Color,
    row: CanvasOpRow?,
    onOpenDoc: (String) -> Unit,
    onClose: () -> Unit,
) {
    if (row == null) {
        Column(Modifier.fillMaxSize()) {
            ChildHeader(
                icon = FluentIcon.Info, accent = accent, sourceLabel = active.sourceLabel,
                title = L10n.t("cmp.d4.canvas.op.empty"), onClose = onClose,
            )
            Box(Modifier.weight(1f).fillMaxWidth().padding(Space.md)) {
                D4EmptyNote(L10n.t("cmp.d4.canvas.op.empty"), Modifier.fillMaxWidth())
            }
            ChildFooter(L10n.t("cmp.d4.canvas.op.detailFoot"), onClose = onClose)
        }
        return
    }
    val icon = when (row.kind) {
        CanvasOpKind.UPDATE -> FluentIcon.Board
        CanvasOpKind.DOC -> FluentIcon.DocumentText
        CanvasOpKind.GIT -> FluentIcon.BranchFork
        CanvasOpKind.AI -> FluentIcon.Bot
    }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        ChildHeader(
            icon = icon, accent = accent, sourceLabel = active.sourceLabel, title = row.title, onClose = onClose,
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = Space.md, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(
                "${row.time} · ${row.actor} · ${row.summary}",
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary,
            )
            DetailBox {
                row.detail.forEach { f -> KvRow(f.key, f.value) }
                if (row.detail.isEmpty()) {
                    Text("?", style = Type.label, color = Palette.TextSecondary)
                }
            }
            DetailBox {
                SectionLabel(L10n.t("cmp.d4.canvas.op.note"))
                Text(
                    row.note.ifBlank { "?" },
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = Palette.TextSecondary,
                )
                row.docFile?.let { file ->
                    Spacer(Modifier.height(Space.xs))
                    D4MiniButton(
                        L10n.t("cmp.d4.canvas.op.openDoc"),
                        { onOpenDoc(file) },
                        height = 28.dp,
                        icon = FluentIcon.DocumentText,
                        container = Palette.Accent.copy(alpha = 0.14f),
                        onContainer = Palette.AccentText,
                    )
                }
            }
        }
        ChildFooter(L10n.t("cmp.d4.canvas.op.detailFoot"), onClose = onClose)
    }
}

// ══════════════════ 6) 项目说明子组件 ══════════════════

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BriefChild(
    active: ActiveChild,
    accent: Color,
    repoName: String,
    project: Project?,
    docs: DocsPayload?,
    rows: List<CanvasOpRow>,
    gitLog: GitLogPayload?,
    busy: Boolean,
    onRunBrief: (List<String>) -> Unit,
    onClose: () -> Unit,
) {
    val facts = remember(project, docs, rows, gitLog) { canvasBriefFacts(project, docs, rows, gitLog) }
    val focusKeys = listOf(
        "cmp.d4.canvas.brief.focusStructure",
        "cmp.d4.canvas.brief.focusRisk",
        "cmp.d4.canvas.brief.focusNext",
        "cmp.d4.canvas.brief.focusCommits",
        "cmp.d4.canvas.brief.focusDocs",
    )
    var selectedFocus by remember { mutableStateOf(setOf(0, 1, 2)) }
    val scroll = rememberScrollState()
    val canRun = !busy && project?.isReadable != false

    Column(Modifier.fillMaxSize()) {
        ChildHeader(
            icon = FluentIcon.Sparkle,
            accent = accent,
            sourceLabel = active.sourceLabel,
            title = L10n.t("cmp.d4.canvas.brief"),
            onClose = onClose,
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = Space.md, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(
                L10n.t("cmp.d4.canvas.brief.scopeLine", repoName),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp),
                color = Palette.TextSecondary,
            )
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.controlLg))
                    .background(Palette.Inset)
                    .border(Material.borderWidth, Palette.StrokeHover, RoundedCornerShape(Radius.controlLg))
                    .padding(Space.sm),
            ) {
                Text(
                    L10n.t("cmp.d4.canvas.brief.body"),
                    style = Type.label.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = Palette.TextSecondary,
                )
            }
            Text(
                L10n.t("cmp.d4.canvas.brief.focus"),
                style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                color = Palette.TextSecondary,
            )
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                focusKeys.forEachIndexed { idx, key ->
                    val on = idx in selectedFocus
                    val chipInteraction = remember(idx) { MutableInteractionSource() }
                    Box(
                        Modifier.height(24.dp).clip(RoundedCornerShape(Radius.tile))
                            .background(if (on) Palette.Accent.copy(alpha = 0.14f) else Palette.Inset)
                            .border(
                                Material.borderWidth,
                                if (on) Palette.Accent.copy(alpha = 0.40f) else Palette.Stroke,
                                RoundedCornerShape(Radius.tile),
                            )
                            .hoverable(chipInteraction)
                            .clickable(interactionSource = chipInteraction, indication = null) {
                                selectedFocus = if (on) selectedFocus - idx else selectedFocus + idx
                            }
                            .padding(horizontal = Space.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            L10n.t(key),
                            style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                            color = if (on) Palette.AccentText else Palette.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            DetailBox {
                SectionLabel(L10n.t("cmp.d4.canvas.brief.after"))
                BriefEffectLine(L10n.t("cmp.d4.canvas.brief.afterOp"))
                BriefEffectLine(L10n.t("cmp.d4.canvas.brief.afterExec"))
            }
            SectionLabel(L10n.t("cmp.d4.canvas.brief.facts"))
            DetailBox {
                KvRow(
                    L10n.t("cmp.d4.canvas.brief.factDocs"),
                    if (facts.docsManaged > 0) L10n.t("cmp.d4.canvas.brief.docsValue", facts.docsManaged, facts.docsCurrent, facts.docsMissing)
                    else L10n.t("cmp.d4.canvas.docsNone"),
                )
                KvRow(
                    L10n.t("cmp.d4.canvas.brief.factOps"),
                    L10n.t("cmp.d4.canvas.brief.opsValue", facts.opCount, facts.aiCount, facts.gitCount),
                )
                KvRow(
                    L10n.t("cmp.d4.canvas.brief.factCommit"),
                    facts.latestCommit?.let { "${it.subject} · ${it.hash} · ${it.time}" } ?: L10n.t("cmp.d4.canvas.brief.gitNone"),
                )
                KvRow(
                    L10n.t("cmp.d4.canvas.brief.factPulse"),
                    L10n.t(
                        "cmp.d4.canvas.brief.pulseValue",
                        facts.pulse.branches?.toString() ?: "?",
                        facts.pulse.dirty?.toString() ?: "?",
                        facts.coverage?.let { "$it%" } ?: "?",
                    ),
                )
            }
        }
        ChildFooter(
            meta = L10n.t("cmp.d4.canvas.brief.foot"),
            buttons = {
                D4MiniButton(L10n.t("common.cancel"), onClose, height = 28.dp)
                D4MiniButton(
                    L10n.t("cmp.d4.canvas.brief.start"),
                    onClick = {
                        val labels = focusKeys.filterIndexed { idx, _ -> idx in selectedFocus }
                            .map { key -> L10n.t(key) }
                        onRunBrief(labels)
                        onClose()
                    },
                    enabled = canRun,
                    height = 28.dp,
                    primary = true,
                    icon = FluentIcon.Sparkle,
                )
            },
        )
    }
}

@Composable
private fun BriefEffectLine(text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(999.dp)).background(Palette.Green))
        Text(text, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), color = Palette.TextSecondary, maxLines = 2)
    }
}
