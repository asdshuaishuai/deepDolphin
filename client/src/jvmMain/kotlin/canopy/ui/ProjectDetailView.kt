// ProjectDetailView.kt —— 项目详情页（C3）：脉搏/提交构成/分支/日志/文档四态 + git 操作（C8）+ 更新（C4）
// + 图谱两页入口（busy 生成→成功即开页）+ 提交单对位（类型前缀选择 + 引擎结果反馈）。
//
// 【口径】全部来自 status <n> / docs 的引擎事实（进度日志读 status 内嵌的 project.journal），读不出来的字段如实披露（-1 / 缺键）。
// 【性能纪律】分支 / 里程碑 / 日志 / 文档 / 更新回执都是外层 LazyColumn 的独立 item；
// 分组卡只共享绘制外壳，不再把整组数据塞进一个 item 里一次组合。

package canopy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import canopy.engine.*
import canopy.ui.Palette
import canopy.ui.Space
import canopy.ui.Type
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.PaddingValues

/** 详情页 lazy item 的身份键；日志优先用引擎 id，旧契约缺 id 时才退到位置 + 内容指纹。 */
internal object ProjectDetailKeys {
    fun milestone(m: Milestone): String = "detail-milestone:${m.id}"
    fun branch(b: Branch): String = "branch:${b.name}"
    fun journal(e: JournalEntryRecord, index: Int): String =
        if (e.id.isNotBlank()) "journal:id:${e.id}"
        else "journal:fallback:$index:${e.at}/${e.branch}/${e.mode}/${e.summary}"
    fun doc(file: String): String = "doc:$file"
    fun updateDoc(file: String): String = "update-doc:$file"
}

private fun Modifier.pageGap(): Modifier = padding(bottom = Space.lg)

/**
 * 拆分卡片的连续外壳。LazyColumn 的每个 item 各自测量，无法再共用一个 ColumnScope；
 * 这里只复用 GlassCard 的静态 Fluent 令牌（Card / Stroke / 阴影 / 顶部光泽），按首尾收圆角。
 * 中间行不带阴影，避免每一行都出现一张悬浮卡。
 */
@Composable
private fun DetailSectionSurface(
    modifier: Modifier = Modifier,
    first: Boolean = true,
    last: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(Space.lg),
    content: @Composable ColumnScope.() -> Unit,
) {
    val top = if (first) Radius.card else 0.dp
    val bottom = if (last) Radius.card else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    Column(
        modifier
            .fillMaxWidth()
            .skinShadow(if (first || last) Radius.card else 0.dp)
            .clip(shape)
            .background(Palette.Card)
            .then(if (first) Modifier.skinGloss(Radius.card) else Modifier)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun ProjectDetailView(model: AppModel) {
    val name by model.selectedProject.collectAsState()
    val detail by model.detail.collectAsState()
    val detailState by model.detailState.collectAsState()
    val docs by model.docs.collectAsState()
    val lastResult by model.lastResult.collectAsState()
    val lastUpdate by model.lastUpdate.collectAsState()
    val busyAction by model.busyAction.collectAsState()
    val milestones by model.milestones.collectAsState()
    val refreshing by model.refreshing.collectAsState()

    val p = detail?.projects?.firstOrNull()

    ScrollLazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Space.xl, vertical = Space.lg),
        verticalArrangement = Arrangement.Top,
    ) {
        // ── 页头（唯一 chrome 落点：PageHeader 纪律）──
        // 深浅更新由 WorkBar 按当前范围唯一持有；详情页不再摆第二套同义动作。
        item(key = "header") {
            Row(Modifier.fillMaxWidth().pageGap(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    TruncatedText(name ?: L10n.t("nav.projectDetail"), Modifier.fillMaxWidth(), style = Type.title)
                    p?.headline?.let {
                        Spacer(Modifier.height(Space.xs))
                        TruncatedText(it, Modifier.fillMaxWidth(), style = Type.label, maxLines = 2)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    // 一键项目说明：AI 融进操作，动作条就地打开 agent sheet，不做独立 AI 入口。
                    ActionText(L10n.t("detail.brief"), Palette.Ai, enabled = name != null) {
                        name?.let { model.openAgent(briefTask(it), title = L10n.t("detail.brief")) }
                    }
                    // 图谱两页入口：只开仓库对应的页面；没有产物时由用户显式点「AI 生成」。
                    GraphEntryChip(
                        label = L10n.t("nav.graph"),
                        icon = GraphKind.INDEX.tileIcon,
                        tint = Palette.AccentText,
                        enabled = name != null,
                    ) { name?.let { model.renderGraphArtifact(it, GraphKind.INDEX) } }
                    GraphEntryChip(
                        label = L10n.t("nav.arch"),
                        icon = GraphKind.ARCH.tileIcon,
                        tint = Palette.DeepText,
                        enabled = name != null,
                    ) { name?.let { model.renderGraphArtifact(it, GraphKind.ARCH) } }
                    ActionText(L10n.t("toolbar.refresh"), Palette.TextSecondary, enabled = !refreshing) {
                        name?.let { model.loadDetail(it) }
                    }
                }
            }
        }

        // 更新结果用 typed receipt 展示；AI 已在深更新内部参与文档同步，不再挂只读摘要。
        val updateForProject = lastUpdate?.takeIf { it.project == name }
        if (updateForProject != null) {
            updateReceiptItems(updateForProject)
        } else {
            lastResult?.let {
                item(key = "lastResult") {
                    GlassCard(Modifier.fillMaxWidth().pageGap()) { TruncatedText(it, maxLines = 3) }
                }
            }
        }

        when (val st = detailState) {
            is LoadState.Failed -> item(key = "failed") {
                GlassCard(Modifier.fillMaxWidth().pageGap()) {
                    Text(L10n.t("cmp.err.detailRead"), style = Type.section.copy(color = Palette.AmberText))
                    TruncatedText(st.reason, style = Type.body.copy(color = Palette.TextSecondary), maxLines = 3)
                }
            }
            is LoadState.Loading -> item(key = "loading") {
                GlassCard(Modifier.fillMaxWidth().pageGap()) {
                    Text(L10n.t("bar.loading"), style = Type.body.copy(color = Palette.TextSecondary))
                }
            }
            else -> {
                if (p == null) {
                    item(key = "nodata") {
                        GlassCard(Modifier.fillMaxWidth().pageGap()) { Text(L10n.t("cmp.detail.noData"), style = Type.body) }
                    }
                } else {
                    if (!p.isReadable) {
                        item(key = "unreadable") { UnreadableCard(p, Modifier.pageGap()) }
                    } else {
                        item(key = "pulseRow") {
                            Row(Modifier.fillMaxWidth().pageGap(), horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                                PulseCard(p, Modifier.weight(1f))
                                CommitTypesCard(p, Modifier.weight(1f))
                            }
                        }
                        branchSectionItems(p)
                        val mine = milestones?.milestones.orEmpty().filter { it.projectName == p.name }
                        if (mine.isNotEmpty()) detailMilestoneItems(model, mine)
                        item(key = "git") { GitCard(model, p, busyAction, Modifier.pageGap()) }
                        if (p.journal.isNotEmpty()) journalSectionItems(p)
                        managedDocItems(docs?.docs.orEmpty(), docs?.unreadable.orEmpty())
                    }
                }
            }
        }
    }
    // 提交单：页头动作条是唯一入口；常驻组合，按业务状态开合。
    val commitSheet by model.commitSheet.collectAsState()
    CommitSheet(model, retainLast(commitSheet) ?: name.orEmpty(), present = commitSheet != null)
}

@Composable
private fun UnreadableCard(p: Project, modifier: Modifier = Modifier) {
    GlassCard(modifier) {
        Pill(L10n.t("ms.filter.unreadable"), Palette.Red)
        Spacer(Modifier.height(Space.sm))
        TruncatedText(p.error ?: L10n.t("cmp.err.noReason"), style = Type.body.copy(color = Palette.TextSecondary), maxLines = 3)
        TruncatedText(L10n.t("cmp.detail.path", p.path), style = Type.micro, maxLines = 2)
    }
}

/** 工程脉搏：当前/默认分支、脏度、提交数、进度时间戳。 */
@Composable
private fun PulseCard(p: Project, modifier: Modifier = Modifier) {
    SectionCard(L10n.t("detail.pulse"), modifier) {
        val branchLine = if (p.currentBranch == p.defaultBranch) {
            L10n.t("cmp.detail.currentIsDefault", p.currentBranch ?: "?")
        } else {
            L10n.t("cmp.detail.branchLine", p.currentBranch ?: "?", p.defaultBranch ?: "?")
        }
        TruncatedText(branchLine, style = Type.body, maxLines = 2)
        Spacer(Modifier.height(Space.sm))
        val dirty = p.dirty
        val dirtyText = when {
            dirty == null -> L10n.t("cmp.detail.dirtyNA")
            dirty.ok && dirty.clean -> L10n.t("cmp.detail.dirtyClean")
            dirty.ok -> L10n.t("cmp.detail.dirtyCounts", dirty.total, dirty.staged, dirty.modified, dirty.untracked)
            else -> L10n.t("cmp.detail.dirtyFailed", dirty.err ?: L10n.t("cmp.err.noReasonAlt"))
        }
        TruncatedText(dirtyText, style = Type.body, maxLines = 3)
        Spacer(Modifier.height(2.dp))
        TruncatedText(
            buildString {
                append(L10n.t("cmp.detail.commitCount", if ((p.commitCount ?: -1) < 0) L10n.t("cmp.detail.commitCountNA") else p.commitCount.toString()))
                p.lastCommitAgo?.let { append(L10n.t("cmp.detail.lastCommitAt", it)) }
            },
            style = Type.body,
            maxLines = 2,
        )
        p.mergeHint?.let { hint ->
            Spacer(Modifier.height(Space.sm))
            TruncatedText(
                L10n.t("cmp.detail.mergeHint", hint.description, hint.ahead, hint.behind),
                style = Type.body.copy(color = Palette.AccentText),
                maxLines = 3,
            )
        }
        p.warnings?.takeIf { it.isNotEmpty() }?.forEach { w ->
            TruncatedText("⚠ $w", style = Type.micro.copy(color = Palette.AmberText), maxLines = 2)
        }
    }
}

/** 提交构成 12 色（对位 logic/CommitTypeComposition：12 类不取模）。 */
@Composable
private fun CommitTypesCard(p: Project, modifier: Modifier = Modifier) {
    SectionCard(L10n.t("detail.composition"), modifier) {
        val types = p.commitTypes
        if (types.isEmpty()) {
            Text(L10n.t("detail.commit.none"), style = Type.body.copy(color = Palette.TextTertiary))
        } else {
            CommitCompositionBlock(types, sampleTruncated = false)
            if (p.commitTypesTruncated == true) Text(L10n.t("dash.card.sample"), style = Type.micro, color = Palette.AmberText)
        }
    }
}

/** 分支卡拆成「卡头 + 每个分支一个 item」；外壳首尾相接，视觉仍是一张分区卡。 */
internal fun LazyListScope.branchSectionItems(p: Project) {
    val empty = p.branches.isEmpty()
    item(key = "branch-header") {
        DetailSectionSurface(
            modifier = if (empty) Modifier.pageGap() else Modifier,
            first = true,
            last = empty,
            contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.lg, bottom = if (empty) Space.lg else 0.dp),
        ) {
            Text(L10n.t("detail.branchProgress", branchScopeLine(p.branches.size, p.repoBranchCount)), style = Type.section)
            if (empty) {
                Spacer(Modifier.height(Space.sm))
                Text(L10n.t("detail.branch.empty"), style = Type.body.copy(color = Palette.TextSecondary))
                Text(L10n.t("detail.branch.empty.hint"), style = Type.micro)
            } else {
                Spacer(Modifier.height(Space.sm))
            }
        }
    }
    if (!empty) {
        itemsIndexed(p.branches, key = { _, b -> ProjectDetailKeys.branch(b) }) { idx, b ->
            val last = idx == p.branches.lastIndex
            DetailSectionSurface(
                modifier = if (last) Modifier.pageGap() else Modifier,
                first = false,
                last = last,
                contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.md),
            ) { BranchRow(b) }
        }
    }
}

@Composable
private fun BranchRow(b: Branch) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Box(Modifier.size(8.dp).background(branchStatusTint(b.status), androidx.compose.foundation.shape.CircleShape))
        TruncatedText(
            b.name,
            modifier = Modifier.weight(1f),
            style = Type.body.copy(fontFamily = FontFamily.Monospace),
        )
        if (b.isCurrent) Pill(L10n.t("detail.branch.current"), Palette.Accent)
        if (b.isDefault) Pill(L10n.t("detail.branch.default"), Palette.TextSecondary)
        TruncatedText(
            b.statusLabel.ifBlank { b.status },
            modifier = Modifier.widthIn(max = 140.dp),
            style = Type.label,
            color = Palette.TextSecondary,
        )
        if (b.provider.isNotBlank() && b.provider != "rules") Pill(b.provider, Palette.Ai)
        if (b.pendingCommits > 0) {
            Text(L10n.t("detail.pending.invalid"), style = Type.label, color = Palette.AmberText, maxLines = 1)
        } else if (b.baselineReset) {
            Text(L10n.t("detail.baseline.reset"), style = Type.label, color = Palette.TextTertiary, maxLines = 1)
        }
    }
    Column(Modifier.padding(start = Space.lg), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        TruncatedText(b.summary, style = Type.label, color = Palette.TextSecondary, maxLines = 2)
        Text("${b.headShort} · ${b.headAgo}", style = Type.micro)
        b.highlights.forEach { h -> TruncatedText("· $h", style = Type.micro, maxLines = 1) }
        Row(Modifier.fillMaxWidth()) {
            if (b.aheadOfDefault > 0 && !b.baselineReset) {
                Text(L10n.t("detail.branch.ahead", b.aheadOfDefault), style = Type.micro, color = Palette.AccentText, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            Text(branchStaleText(b.staleDays), style = Type.micro, color = branchStatusTint(b.status), maxLines = 1)
        }
        b.nextSteps.forEach { n ->
            Row {
                IconBox(FluentIcon.ArrowRight, size = 12.dp, tint = Palette.AccentText)
                Spacer(Modifier.width(Space.sm))
                TruncatedText(n, style = Type.micro, color = Palette.AccentText, maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** 分支档位 → 颜色（mac StatusDot：active=绿 / idle=黄 / stale=橙 / merged=紫 / 其余中性灰）。 */
private fun branchStatusTint(status: String): Color = when (status) {
    "active" -> Palette.GreenText
    "idle" -> Palette.YellowText
    "stale" -> Palette.AmberText
    "merged" -> Palette.DeepText
    else -> Palette.TextTertiary
}

/** 详情页里程碑卡：达成率摘要与每条里程碑分层 lazy 渲染，行卡仍是原来的 GlassCard。 */
internal fun LazyListScope.detailMilestoneItems(model: AppModel, mine: List<Milestone>) {
    item(key = "milestones") { DetailMilestoneSummary(mine, Modifier.padding(bottom = Space.sm)) }
    itemsIndexed(mine, key = { _, m -> ProjectDetailKeys.milestone(m) }) { idx, m ->
        Box(Modifier.padding(bottom = if (idx == mine.lastIndex) Space.lg else Space.sm)) {
            GuardedMilestoneRow(model, m)
        }
    }
}

@Composable
private fun DetailMilestoneSummary(mine: List<Milestone>, modifier: Modifier = Modifier) {
    SectionCard(L10n.t("detail.ms.count", mine.size), modifier) {
        if (mine.isEmpty()) {
            Text(L10n.t("detail.ms.none"), style = Type.body.copy(color = Palette.TextSecondary))
            Text(L10n.t("detail.ms.none.hint"), style = Type.micro)
        } else {
            val t = milestoneRatioOf(mine)
            val decided = t.done + t.open
            if (decided > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Text(L10n.t("detail.ms.rate"), style = Type.label, color = Palette.TextSecondary)
                    val pct = (t.done.toDouble() * 100 / decided).roundToInt()
                    Text("$pct%", style = Type.section)
                    Text("${t.done}/$decided", style = Type.label, color = Palette.TextSecondary)
                    if (t.unknown > 0) Text(L10n.t("detail.ms.unknownDenom", t.unknown), style = Type.label, color = Palette.AmberText)
                }
                Spacer(Modifier.height(Space.sm))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(Radius.chip)).background(Palette.BarTrack)) {
                    Box(Modifier.fillMaxWidth((t.done.toFloat() / decided).coerceIn(0f, 1f)).height(6.dp).background(Palette.Deep))
                }
            }
        }
    }
}

/**
 * git 白名单六操作（C8）+ 提交入口。提交是唯一入口，点开提交单；
 * 其余五操作 + 改动构成披露 + 结果横幅留在本卡。
 */
@Composable
private fun GitCard(model: AppModel, p: Project, busy: Boolean, modifier: Modifier = Modifier) {
    val feedback by model.gitFeedback.collectAsState()

    SectionCard(L10n.t("detail.gitOps"), modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            ActionText(L10n.t("gitop.commit"), Palette.Accent, enabled = !busy && p.isGit) { model.openCommitSheet(p.name) }
            listOf("pull", "push", L10n.t("dash.stash"), "unstash", "fetch").forEach { op ->
                ActionText(op, Palette.TextSecondary, enabled = !busy) { model.gitOp(op, p.name) }
            }
        }
        Spacer(Modifier.height(Space.sm))
        val dirty = p.dirty
        TruncatedText(
            when {
                dirty == null -> L10n.t("cmp.detail.dirtyCardNA")
                !dirty.ok -> L10n.t("cmp.detail.dirtyCardFailed", dirty.err ?: L10n.t("cmp.err.noReasonAlt"))
                dirty.clean -> L10n.t("cmp.detail.dirtyCardClean")
                else -> L10n.t("cmp.detail.dirtyCardWill", dirty.staged, dirty.modified, dirty.untracked, dirty.conflicts)
            },
            style = Type.body.copy(color = Palette.TextSecondary),
            maxLines = 3,
        )
        feedback?.let { fb ->
            Spacer(Modifier.height(Space.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (fb.ok) "✓" else "⚠", style = Type.label.copy(color = if (fb.ok) Palette.GreenText else Palette.AmberText))
                Spacer(Modifier.width(Space.sm))
                TruncatedText(
                    "git ${fb.op} ${fb.project}：${fb.text.trim().take(240).ifEmpty { if (fb.ok) "（引擎无输出）" else "（引擎未给出原因）" }}",
                    modifier = Modifier.weight(1f),
                    style = Type.micro.copy(fontFamily = FontFamily.Monospace),
                    color = if (fb.ok) Palette.TextSecondary else Palette.AmberText,
                    maxLines = 3,
                )
            }
        }
    }
}

/** 进度日志：卡头、每条日志、截断披露各自成为顶层 item。 */
internal fun LazyListScope.journalSectionItems(p: Project) {
    item(key = "journal-header") {
        DetailSectionSurface(
            first = true,
            last = false,
            contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.lg, bottom = 0.dp),
        ) {
            Text(
                L10n.t(
                    "detail.journalCard",
                    entryCountLine(p.progress.entryCount, p.progress.entriesKept, p.progress.entryCountTruncated),
                ),
                style = Type.section,
            )
            Spacer(Modifier.height(Space.sm))
        }
    }
    itemsIndexed(p.journal, key = { idx, e -> ProjectDetailKeys.journal(e, idx) }) { _, e ->
        DetailSectionSurface(
            first = false,
            last = false,
            contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.xs),
        ) { JournalRow(e) }
    }
    item(key = "journal-footer") {
        DetailSectionSurface(
            modifier = Modifier.pageGap(),
            first = false,
            last = true,
            contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = 0.dp, bottom = Space.lg),
        ) {
            if (p.journalTruncated == true) {
                Text(L10n.t("detail.journal.truncated", p.journal.size, p.journalLimit), style = Type.micro, color = Palette.AmberText)
            }
            (p.journalUnparsableLines ?: 0).takeIf { it > 0 }?.let {
                Text(L10n.t("detail.journal.unparsable", it), style = Type.micro, color = Palette.AmberText)
            }
        }
    }
}

@Composable
private fun JournalRow(e: JournalEntryRecord) {
    val badge = commitCountBadge(e.commitCount, e.commitCountScope, e.commitCountTruncated)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            journalModeLabel(e.mode), style = Type.micro, color = Palette.TextSecondary,
            modifier = Modifier.clip(RoundedCornerShape(Radius.control)).background(Palette.Stroke)
                .padding(horizontal = Space.xs, vertical = 1.dp),
        )
        Spacer(Modifier.width(Space.sm + 2.dp))
        TruncatedText(
            e.branch,
            modifier = Modifier.widthIn(max = 180.dp),
            style = Type.label.copy(fontFamily = FontFamily.Monospace),
            color = Palette.TextSecondary,
        )
        Spacer(Modifier.width(Space.sm))
        TruncatedText(e.summary, style = Type.label, maxLines = 1, modifier = Modifier.weight(1f))
        badge.text?.let {
            Spacer(Modifier.width(Space.sm))
            TruncatedText(
                it,
                modifier = Modifier.widthIn(max = 140.dp),
                style = Type.micro.copy(fontWeight = FontWeight.SemiBold),
                color = if (badge.scope.isIncremental) Palette.GreenText else Palette.TextSecondary,
            )
        }
    }
    badge.note?.let { TruncatedText(it, style = Type.micro, color = Palette.AmberText, maxLines = 2) }
}

/** 托管文档四态：存在可读 / 存在但读不出 / 不存在 / 未披露；每份文档一个 lazy item。 */
internal fun LazyListScope.managedDocItems(docs: List<DocContent>, unreadable: List<String>) {
    if (docs.isEmpty()) {
        item(key = "docs-empty") { DocsEmptyCard(unreadable, Modifier.pageGap()) }
    } else {
        docs.forEach { d ->
            item(key = ProjectDetailKeys.doc(d.file)) { ManagedDocCard(d, Modifier.pageGap()) }
        }
    }
    if (unreadable.isNotEmpty()) {
        item(key = "docs-unreadable") {
            GlassCard(Modifier.fillMaxWidth().pageGap()) {
                TruncatedText(
                    L10n.t("cmp.detail.docsUnreadable", unreadable.joinToString("、")),
                    style = Type.label,
                    color = Palette.AmberText,
                    maxLines = 3,
                )
            }
        }
    }
}

@Composable
private fun DocsEmptyCard(unreadable: List<String>, modifier: Modifier = Modifier) {
    GlassCard(modifier) {
        Text(L10n.t("detail.managedDocs"), style = Type.section)
        Spacer(Modifier.height(Space.sm))
        TruncatedText(
            if (unreadable.isNotEmpty()) L10n.t("cmp.detail.docsUnreadable", unreadable.joinToString("、"))
            else L10n.t("cmp.detail.docsNoContent"),
            style = Type.body.copy(color = if (unreadable.isNotEmpty()) Palette.AmberText else Palette.TextSecondary),
            maxLines = 3,
        )
    }
}

@Composable
private fun ManagedDocCard(d: DocContent, modifier: Modifier = Modifier) {
    DetailSectionSurface(modifier) {
        TruncatedText(d.file, style = Type.section)
        Spacer(Modifier.height(Space.sm))
        if (d.content.isBlank()) {
            Text(L10n.t("cmp.detail.emptyFile"), style = Type.label, color = Palette.TextTertiary)
        } else {
            MarkdownText(d.content, Modifier.fillMaxWidth())
        }
    }
}

/** 更新回执也按文档拆 item；长文件名 / 备份路径加权截断，不把摘要和按钮挤走。 */
internal fun LazyListScope.updateReceiptItems(receipt: UpdateReceipt) {
    val docs = receipt.docs
    item(key = "lastUpdate") {
        DetailSectionSurface(
            modifier = if (docs.isEmpty()) Modifier.pageGap() else Modifier,
            first = true,
            last = docs.isEmpty(),
            contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.lg, bottom = if (docs.isEmpty()) Space.lg else 0.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                TruncatedText(
                    L10n.t("cmp.update.doneDocs", receipt.mode, receipt.project, docs.count { it.changed || it.created }),
                    style = Type.body,
                    maxLines = 2,
                )
                receipt.pull?.let { pull ->
                    TruncatedText(
                        if (pull.attempted) L10n.t("cmp.update.pullOk") else L10n.t("cmp.update.pullSkipped", pull.skipped),
                        style = Type.micro.copy(color = Palette.TextSecondary),
                        maxLines = 2,
                    )
                }
                if (docs.isNotEmpty()) Spacer(Modifier.height(Space.sm))
            }
        }
    }
    if (docs.isNotEmpty()) {
        itemsIndexed(docs, key = { _, d -> ProjectDetailKeys.updateDoc(d.file) }) { idx, d ->
            val last = idx == docs.lastIndex
            DetailSectionSurface(
                modifier = if (last) Modifier.pageGap() else Modifier,
                first = false,
                last = last,
                contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TruncatedText(d.file, modifier = Modifier.weight(1f), style = Type.micro)
                    Spacer(Modifier.width(Space.sm))
                    val suffix = if (d.created) L10n.t("cmp.update.docCreated") else if (d.changed) L10n.t("cmp.update.docChanged") else L10n.t("cmp.update.docUnchanged")
                    TruncatedText(suffix, modifier = Modifier.widthIn(max = 180.dp), style = Type.micro)
                }
                if (d.backup.isNotBlank()) {
                    Spacer(Modifier.height(Space.xs))
                    TruncatedText(d.backup, style = Type.micro.copy(color = Palette.TextTertiary), maxLines = 2)
                }
            }
        }
    }
}

// ── 提交单纯函数（判据见 CommitFormTest）──

/**
 * 提交类型词表（引擎 kernel/git.cj:888 COMMIT_TYPE_ORDER 去 other；other 是引擎对
 * **无前缀**提交的归类，客户端用「无类型」表达同一件事，不发明第 13 类）。
 * 别名表对位引擎 commitTypeOf 的归并（feature/add→feat 等，git.cj:922-936）——
 * 只用于「信息已自带前缀就不重复加」的判定，不用于改写用户的信息。
 */
val COMMIT_TYPE_WORDS = listOf(
    "feat", "fix", "perf", "refactor", "docs", "test", "build", "ci", "style", "chore", "revert",
)

private val COMMIT_TYPE_ALIASES = listOf("feature", "add", "bugfix", "hotfix", "bug", "performance", "tests", "tst")

/** 信息开头是否已经是类型前缀（"feat: x" / "feat(api): x" / 别名同认）。 */
private fun typedAlready(msg: String): Boolean {
    val lower = msg.lowercase()
    return (COMMIT_TYPE_WORDS + COMMIT_TYPE_ALIASES).any {
        lower == it || lower.startsWith("$it:") || lower.startsWith("$it(")
    }
}

/**
 * 提交信息拼装：类型非空 → "<type>: <信息>"；信息已自带类型前缀 → 原样（不双前缀）；
 * 信息空白 → null（引擎要求 --message 非空，git.cj:1846「需要提交信息」——按钮可用性挂在这里）。
 */
fun commitMessage(type: String?, raw: String): String? {
    val msg = raw.trim()
    if (msg.isEmpty()) return null
    val t = type?.trim().orEmpty()
    if (t.isEmpty() || typedAlready(msg)) return msg
    return "$t: $msg"
}
