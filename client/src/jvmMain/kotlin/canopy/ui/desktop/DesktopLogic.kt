// DesktopLogic.kt —— v0.4 桌面外壳的零依赖判定层（导航 / 搜索 / 画布缩放 / 线程汇总 / 里程碑筛选）。
//
// 【为什么单独一层】外壳与画布交互大多靠肉眼看：筛选摆着不动、缩放越界、线程混项目，
// 组合式单测抓不到这些。这里只放纯函数与数据，视图只渲染结果；每条判定在 DesktopV4Test 有直测。

package canopy.ui.desktop

import canopy.ai.AiLogEntry
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.engine.CommitTypeCount
import canopy.engine.DocsPayload
import canopy.engine.LangCount
import canopy.engine.Milestone
import canopy.engine.Project
import androidx.compose.ui.geometry.Offset
import canopy.ui.DashSpan
import canopy.ui.L10n
import canopy.ui.Liveness
import canopy.ui.daysSinceLastCommit
import canopy.ui.livenessOf
import canopy.ui.updatedWithin
import kotlin.math.max
import kotlin.math.min

/** 设计稿 v0.4 的固定尺寸契约（dp；与 DESIGN.md 尺寸对齐，判据 DesktopV4Test 守卫）。 */
object DesktopDims {
    /** 顶栏 42 = 文字实排 17 + 上下各 12（条的内框留白）；38 时文字离窗口上沿只有 10.5。 */
    const val TopBar = 42
    const val ContentBar = 48
    const val SidebarWide = 232
    const val SidebarCompact = 176
    const val RootCompactBelow = 1080
    const val OverviewCompactBelow = 900
    const val PrefsRail = 180
    const val PrefsWidthMax = 866
    const val PrefsHeightMax = 610
    const val OverviewRail = 292
    /** KPI 卡 124 / 仓库卡 192：留白纪律（外框 24）之后按内容实排高度重算，见 PLAN「留白纪律·外壳」。 */
    const val KpiCardHeight = 124
    const val RepoCardHeight = 192
    /** 里程碑卡 136：留白纪律（外框 24）之后按内容实排高度重算。 */
    const val MilestoneCardHeight = 136
    const val MilestoneDetailWidth = 292
}

/** 桌面外壳的三类视图：综合预览 / 里程碑 / 仓库任务画布。 */
enum class DeskSection { OVERVIEW, MILESTONES, CANVAS }

/**
 * 深链 / 启动参数 → 新外壳视图。旧路由名仍可落地：
 * dashboard / board / settings / confidence / patchcheck 都落到综合预览；
 * milestones 落到里程碑；带 project 的一律进任务画布（graph / arch 深链在画布上打开图谱页）。
 */
fun deskSectionFor(section: String?, project: String?): DeskSection {
    val s = section?.trim()?.lowercase().orEmpty()
    return when {
        s == "milestones" -> DeskSection.MILESTONES
        !project.isNullOrBlank() -> DeskSection.CANVAS
        s == "graph" || s == "arch" || s == "project" -> DeskSection.CANVAS
        else -> DeskSection.OVERVIEW
    }
}

/** 侧栏搜索：匹配名 / 路径 / 当前分支 / 分支列表；空词保留全部，失败项目也留在列表里。 */
fun repoMatches(project: Project, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    val haystack = buildString {
        append(project.name).append(' ')
        append(project.path).append(' ')
        append(project.currentBranch.orEmpty()).append(' ')
        append(project.defaultBranch.orEmpty()).append(' ')
        project.branches.forEach { append(it.name).append(' ') }
        project.headline?.let { append(it).append(' ') }
    }.lowercase()
    return haystack.contains(q)
}

fun filterRepos(projects: List<Project>, query: String): List<Project> =
    if (query.isBlank()) projects else projects.filter { repoMatches(it, query) }

/** 需要用户动手的项目：读不出来（失败原因必须留在界面）或有未提交/未跟踪/stash/待合入分支。 */
fun needsAttentionProjects(projects: List<Project>): List<Project> =
    projects.filter { !it.isReadable || livenessOf(it) == Liveness.NEEDS_ACTION }

/** 画布内容坐标系（单位：dp 的设计基准；实际缩放由 fitScale 决定）。 */
/** 画板构图尺寸。2026-12-31 从 920×620 放大到 992×820：外框留白 12 → 24、卡内行按文字实排高度重算之后放不回原尺寸，见 PLAN「留白纪律」。 */
const val CANVAS_W = 992f
const val CANVAS_H = 820f
const val CANVAS_MIN_ZOOM = 0.55f
const val CANVAS_MAX_ZOOM = 1.35f

data class CanvasRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    /** 两个矩形的外接矩形（同在场景坐标系里）。 */
    infix fun union(other: CanvasRect): CanvasRect {
        val x0 = min(x, other.x)
        val y0 = min(y, other.y)
        val x1 = max(x + w, other.x + other.w)
        val y1 = max(y + h, other.y + other.h)
        return CanvasRect(x0, y0, x1 - x0, y1 - y0)
    }
}

enum class CanvasObjectId {
    UPDATE, GRAPH_PORTAL, BRIEF, STAMP, OPS, AGENT_LANE, DOCS, PULSE
}

/**
 * 画布物件布局（992×820 世界坐标；2026-12-31 从 920×620 放大——留白纪律：外框 24 / 卡内行 12，行高按文字实排高度算）：
 * 三列 256 / 376 / 280（边距 24、列距 12 / 20）：列宽各加 24，内宽与原来一样，文字换行不变；
 * 左列四卡铺满 712 高：RAIL 236（两行 60 的动作行）/ PORTAL 188 / NOTE 152 / STAMP 100，间距 12；
 * 中列整列是操作记录主面板，**正好 7 行**操作（标题 40 + 筛选 22 + 行区 444 + Git 最新提交小栏目 92 + 底栏 40）；
 * 右列是执行记录轨道（无 AI 记录 144 / 有记录 240：两张 78 的执行卡）+ 文档堆（无记录放得下 5 行 / 有记录 3 行，
 * 行高 44）+ 仓库脉搏 208（四个格子各 68：数字 22 + 说明 17 + 内框留白 12×2 + 描边 = 65 起）。
 * 文字实排高度（探针实测，见 PLAN）：12sp → 17、13sp → 19、15sp → 22；行高 = 文字 + 内框留白 12×2 再取 4 的倍数。
 * 所有尺寸都是 4 的倍数。
 */
fun canvasLayout(hasAgents: Boolean = true): Map<CanvasObjectId, CanvasRect> {
    val boardTop = 84f
    val boardH = 712f
    val leftX = 24f
    val centerX = 292f
    val rightX = 688f
    val leftW = 256f
    val centerW = 376f
    val rightW = 280f
    val gap = 12f
    // 执行轨道：无 AI 记录时只放「暂无」信息盒（144）；有记录时两张执行卡（240 = 外框 24×2 + 眉标 18 + 间距 8 + 78×2 + 8 + 描边）
    val agentH = if (hasAgents) 240f else 144f
    // 文档堆：有 AI 记录时放得下 3 行（240），没有时 5 行（336）；行区都是整行放完不留半行。
    // 脉搏拿剩下的 208：四个格子各 68
    val docsH = if (hasAgents) 240f else 336f
    val pulseH = boardH - agentH - docsH - gap * 2f
    val docsY = boardTop + agentH + gap
    val pulseY = docsY + docsH + gap
    return linkedMapOf(
        CanvasObjectId.UPDATE to CanvasRect(leftX, boardTop, leftW, 236f),
        CanvasObjectId.GRAPH_PORTAL to CanvasRect(leftX, boardTop + 248f, leftW, 188f),
        CanvasObjectId.BRIEF to CanvasRect(leftX, boardTop + 448f, leftW, 152f),
        CanvasObjectId.STAMP to CanvasRect(leftX, boardTop + 612f, leftW, 100f),
        CanvasObjectId.OPS to CanvasRect(centerX, boardTop, centerW, boardH),
        CanvasObjectId.AGENT_LANE to CanvasRect(rightX, boardTop, rightW, agentH),
        CanvasObjectId.DOCS to CanvasRect(rightX, docsY, rightW, docsH),
        CanvasObjectId.PULSE to CanvasRect(rightX, pulseY, rightW, pulseH),
    )
}

/** 画布适配缩放：留一成边距（设计稿 1440×950 适配为 89%），限制在合理视距内（视口再大也不超过 1.15）。 */
fun fitScale(viewportW: Float, viewportH: Float, padding: Float = 0.895f): Float {
    if (viewportW <= 0f || viewportH <= 0f) return 1f
    val raw = min(viewportW / CANVAS_W, viewportH / CANVAS_H) * padding
    return raw.coerceIn(0.45f, 1.15f)
}

fun clampZoom(zoom: Float): Float = zoom.coerceIn(CANVAS_MIN_ZOOM, CANVAS_MAX_ZOOM)

/**
 * 平移限幅：让画布中心始终落在视口内（内容至少有一部分可见），避免拖丢。
 * 返回 (offsetX, offsetY)，单位为 px。
 */
fun clampPan(offsetX: Float, offsetY: Float, contentW: Float, contentH: Float, viewportW: Float, viewportH: Float): Pair<Float, Float> {
    val minX = -contentW + viewportW * 0.25f
    val maxX = viewportW * 0.75f
    val minY = -contentH + viewportH * 0.25f
    val maxY = viewportH * 0.75f
    return offsetX.coerceIn(min(minX, maxX), max(minX, maxX)) to offsetY.coerceIn(min(minY, maxY), max(minY, maxY))
}

/** 最近活跃项目聚合出来的提交构成（按次数降序，同数按类型名排序，保证判据稳定）。 */
fun aggregateCommitTypes(projects: List<Project>): List<CommitTypeCount> {
    val totals = linkedMapOf<String, Long>()
    for (p in projects) {
        if (!p.isReadable) continue
        for (c in p.commitTypes) {
            if (c.kind.isBlank() || c.count <= 0) continue
            totals[c.kind] = (totals[c.kind] ?: 0L) + c.count
        }
    }
    return totals.map { CommitTypeCount(it.key, it.value) }
        .sortedWith(compareByDescending<CommitTypeCount> { it.count }.thenBy { it.kind })
}

/** 语言分布按仓库数降序；空名过滤；保留引擎给的全量（UI 自行截断，不在这里丢事实）。 */
fun sortedLanguages(langs: List<LangCount>): List<LangCount> =
    langs.filter { it.language.isNotBlank() && it.count > 0 }
        .sortedWith(compareByDescending<LangCount> { it.count }.thenBy { it.language })

/** 画布“线程”物件的一条摘要：同一 operationId 只留最新一条日志，避免把进度刷屏。 */
data class ThreadSummary(
    val operationId: String,
    val title: String,
    val kind: AiOperationKind,
    val status: AiOperationStatus,
    val latestMessage: String,
    val backend: String?,
    val updatedAt: Long,
) {
    val running: Boolean get() = status == AiOperationStatus.RUNNING
}

/** 只看属于该仓库的 Agent 线程；运行中的排前，随后按时间倒序。 */
fun repoThreads(entries: List<AiLogEntry>, repo: String, limit: Int = 6): List<ThreadSummary> {
    val latest = linkedMapOf<String, AiLogEntry>()
    for (e in entries) {
        if (e.scope != repo && !e.title.contains(repo)) continue
        val prev = latest[e.operationId]
        if (prev == null || e.id >= prev.id) latest[e.operationId] = e
    }
    return latest.values
        .map { e ->
            ThreadSummary(
                operationId = e.operationId,
                title = e.title.ifBlank { e.kind.name },
                kind = e.kind,
                status = e.status,
                latestMessage = e.message,
                backend = e.backend,
                updatedAt = e.timestamp,
            )
        }
        .sortedWith(compareByDescending<ThreadSummary> { it.running }.thenByDescending { it.updatedAt })
        .take(limit)
}

/** 画布文档堆：优先用引擎 status 的 docs 披露（存在性）；没有再用 docs 命令的正文清单。 */
data class DocStackItem(val file: String, val exists: Boolean?, val chars: Int?)

fun docStack(project: Project?, payload: DocsPayload?): List<DocStackItem>? {
    val disclosed = project?.docs
    if (disclosed != null) {
        val content = payload?.docs.orEmpty().associateBy { it.file }
        return disclosed.map { d ->
            val body = content[d.file]
            DocStackItem(d.file, d.exists, body?.content?.length)
        }
    }
    val files = payload?.docs.orEmpty()
    if (files.isEmpty()) return null
    return files.map { DocStackItem(it.file, true, it.content.length) }
}

/** 里程碑筛选页签。 */
enum class MsBucket { ALL, OPEN, DONE, OTHER }

fun milestoneBucket(m: Milestone): MsBucket = when {
    m.status == "done" -> MsBucket.DONE
    m.status == "open" -> MsBucket.OPEN
    else -> MsBucket.OTHER
}

fun filterMilestones(items: List<Milestone>, projectId: String?, bucket: MsBucket, query: String): List<Milestone> {
    val q = query.trim().lowercase()
    return items.filter { m ->
        (projectId == null || m.projectId == projectId) &&
            (bucket == MsBucket.ALL || milestoneBucket(m) == bucket) &&
            (q.isEmpty() || m.name.lowercase().contains(q) ||
                m.projectName.lowercase().contains(q) ||
                m.tag.lowercase().contains(q) ||
                (m.description ?: "").lowercase().contains(q))
    }
}

/** 画布“最近日志”的三条关键事实：兼容引擎缺失字段，不在视图里写算术。 */
data class PulseFacts(
    val branches: Long?,
    val dirty: Long?,
    val commits: Long?,
    val docs: Int?,
    val lastCommitAgo: String?,
)

fun pulseFacts(project: Project?): PulseFacts {
    if (project == null) return PulseFacts(null, null, null, null, null)
    // -1 是引擎“读不出来”的哨兵：保留为 null，界面显示「?」而不是 0。
    fun nonNeg(v: Long?): Long? = v?.takeIf { it >= 0 }
    val dirty = project.userDirtyCount?.takeIf { it >= 0 } ?: project.dirty?.takeIf { it.ok && it.total >= 0 }?.total
    return PulseFacts(
        // repoBranchCount = 仓库真实分支数；缺键 / -1 显示「?」，不拿 tracked 数组长度冒充全量。
        branches = nonNeg(project.repoBranchCount),
        dirty = dirty,
        commits = nonNeg(project.commitCount),
        docs = project.docs?.let { list -> list.count { it.exists } },
        lastCommitAgo = project.lastCommitAgo?.takeIf { it.isNotBlank() },
    )
}

/** 仓库预览卡片的一句话副标题；缺字段用「?」不回落 0。 */
fun repoCardSummary(project: Project): String = when {
    !project.isReadable -> "读不出来：${project.error ?: "未知原因"}"
    else -> listOfNotNull(
        project.currentBranch?.takeIf { it.isNotBlank() }?.let { "分支 $it" },
        project.userDirtyCount?.takeIf { it >= 0 }?.let { if (it == 0L) "工作区干净" else "$it 处改动" },
        project.lastCommitAgo?.takeIf { it.isNotBlank() }?.let { "最近 $it" },
    ).joinToString(" · ").ifBlank { project.headline ?: "暂无摘要" }
}

/** 仓库卡片上最多四个状态点：待处理 / 活跃 / 久未更新 / 其它。 */
fun repoStatusLabel(project: Project): String = when {
    !project.isReadable -> "读不出来"
    livenessOf(project) == Liveness.NEEDS_ACTION -> "待处理"
    livenessOf(project) == Liveness.RECENT -> "活跃中"
    livenessOf(project) == Liveness.ENGINE_STALE || livenessOf(project) == Liveness.QUIET -> "久未更新"
    else -> "其它"
}

/** 画布“更新回执”展示用的状态：区分跑成 / 未跑 / 失败，不把缺字段说成 0。 */
data class CanvasStamp(
    val title: String,
    val subtitle: String,
    val tone: StampTone,
)

enum class StampTone { IDLE, OK, WARN, RUNNING }

fun canvasStamp(receipt: canopy.engine.UpdateReceipt?, busy: Boolean, lastError: String?): CanvasStamp {
    if (busy) return CanvasStamp("更新中…", "正在运行引擎更新", StampTone.RUNNING)
    if (lastError != null) return CanvasStamp("上一次操作失败", lastError.take(120), StampTone.WARN)
    if (receipt == null) return CanvasStamp("尚未运行更新", "浅更新拉代码；深更新会同步文档", StampTone.IDLE)
    if (!receipt.ok) return CanvasStamp("更新未完成", receipt.mode.ifBlank { "unknown" }, StampTone.WARN)
    val docs = receipt.docs.count { it.changed || it.created }
    val tag = receipt.journalEntry?.mode?.let { "日志已记录 ($it)" } ?: "无日志条目"
    return CanvasStamp(
        title = if (receipt.mode == "deep") "深更新完成" else "浅更新完成",
        subtitle = "文档 $docs 处变更 · 分支 ${receipt.branchCount.takeIf { it >= 0 } ?: "?"} · $tag",
        tone = StampTone.OK,
    )
}

fun formatSince(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    val sec = max(0L, (now - timestamp) / 1000)
    return when {
        sec < 60 -> "刚刚"
        sec < 3600 -> "${sec / 60} 分钟前"
        sec < 86400 -> "${sec / 3600} 小时前"
        else -> "${sec / 86400} 天前"
    }
}

/** 全局最近 Agent 线程（综合预览用）：同一 operationId 留最新一条，运行中优先，再按时间倒序。 */
fun recentThreads(entries: List<AiLogEntry>, limit: Int = 4): List<ThreadSummary> {
    val latest = linkedMapOf<String, AiLogEntry>()
    for (e in entries) {
        val prev = latest[e.operationId]
        if (prev == null || e.id >= prev.id) latest[e.operationId] = e
    }
    return latest.values.map { e ->
        ThreadSummary(
            operationId = e.operationId,
            title = e.title.ifBlank { e.kind.name },
            kind = e.kind,
            status = e.status,
            latestMessage = e.message,
            backend = e.backend,
            updatedAt = e.timestamp,
        )
    }.sortedWith(compareByDescending<ThreadSummary> { it.running }.thenByDescending { it.updatedAt }).take(limit)
}

/** 未达成里程碑按紧迫度排序（逾期优先；读不出来的天数排最后）。 */
fun upcomingMilestones(items: List<Milestone>, limit: Int = 3): List<Milestone> =
    items.filter { milestoneBucket(it) == MsBucket.OPEN }
        .sortedWith(compareBy<Milestone> { if (it.overdue) 0 else 1 }.thenBy { if (it.daysToTarget >= 0) it.daysToTarget else Long.MAX_VALUE })
        .take(limit)

/** 时间窗内的项目（按最近提交从新到旧；缺时间的排最后，不丢项目）。 */
fun activeWithin(projects: List<Project>, span: DashSpan): List<Project> =
    projects.filter { updatedWithin(it, span.maxDays) }
        .sortedWith(compareBy<Project> { daysSinceLastCommit(it) ?: Int.MAX_VALUE }.thenBy { it.name.lowercase() })

fun commitMixWithin(projects: List<Project>, span: DashSpan, limit: Int = 5): List<CommitTypeCount> =
    aggregateCommitTypes(activeWithin(projects, span)).take(limit)

/** 画布某一帧的几何：内容缩放、居中后的偏移、被 clampPan 限幅后的可见偏移。 */
data class CanvasGeometry(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val centeredX: Float,
    val centeredY: Float,
    val contentW: Float,
    val contentH: Float,
)

fun canvasGeometry(
    viewportW: Float,
    viewportH: Float,
    zoomFactor: Float,
    panX: Float,
    panY: Float,
): CanvasGeometry {
    val base = fitScale(viewportW, viewportH)
    val scale = (base * zoomFactor).coerceIn(0.35f, 1.6f)
    val contentW = CANVAS_W * scale
    val contentH = CANVAS_H * scale
    val centeredX = (viewportW - contentW) / 2f
    val centeredY = (viewportH - contentH) / 2f
    val (dx, dy) = clampPan(
        centeredX + panX, centeredY + panY,
        contentW, contentH,
        viewportW.coerceAtLeast(1f), viewportH.coerceAtLeast(1f),
    )
    return CanvasGeometry(scale, dx, dy, centeredX, centeredY, contentW, contentH)
}

/** 以 anchor 为锚点缩放（光标下的画布点保持不动）；返回 (新 zoomFactor, 新 pan)。 */
fun zoomAtPoint(
    viewportW: Float,
    viewportH: Float,
    oldZoomFactor: Float,
    panX: Float,
    panY: Float,
    factor: Float,
    anchor: Offset,
): Pair<Float, Offset> {
    val old = canvasGeometry(viewportW, viewportH, oldZoomFactor, panX, panY)
    val newZoom = clampZoom(oldZoomFactor * factor)
    val base = fitScale(viewportW, viewportH)
    val newScale = (base * newZoom).coerceIn(0.35f, 1.6f)
    val contentX = (anchor.x - old.offsetX) / old.scale
    val contentY = (anchor.y - old.offsetY) / old.scale
    val newW = CANVAS_W * newScale
    val newH = CANVAS_H * newScale
    val newCenteredX = (viewportW - newW) / 2f
    val newCenteredY = (viewportH - newH) / 2f
    val rawPanX = anchor.x - contentX * newScale - newCenteredX
    val rawPanY = anchor.y - contentY * newScale - newCenteredY
    val checked = canvasGeometry(viewportW, viewportH, newZoom, rawPanX, rawPanY)
    return newZoom to Offset(checked.offsetX - newCenteredX, checked.offsetY - newCenteredY)
}

/** 仓库头像字母：设计稿取首尾字符（vtest→vt、itest→it、vtest2→v2）；单字符名原样。 */
fun repoMonogram(name: String): String {
    val cleaned = name.trim()
    if (cleaned.isEmpty()) return "?"
    if (cleaned.length == 1) return cleaned.lowercase()
    return (cleaned.first().toString() + cleaned.last().toString()).lowercase()
}

/** 侧栏 / 画布的状态动词（活跃 / 安静 / 需要处理 / 读不出来 / ?）。 */
fun repoLivenessWord(project: Project): String = when {
    !project.isReadable -> "读不出来"
    livenessOf(project) == Liveness.NEEDS_ACTION -> "活跃"
    livenessOf(project) == Liveness.RECENT -> "活跃"
    livenessOf(project) == Liveness.ENGINE_STALE || livenessOf(project) == Liveness.QUIET -> "安静"
    livenessOf(project) == Liveness.UNREADABLE -> "读不出来"
    else -> "?"
}

/** 综合预览任务条的语义色。 */
enum class TaskTone { GREEN, PURPLE, CYAN, AMBER, RED, BLUE, NEUTRAL }

data class RepoTaskChip(val label: String, val tone: TaskTone)

/**
 * 仓库预览卡的四枚任务 chip（设计稿语义：浅更新 / 深更新 / Agent / 图谱 / 里程碑）：
 * 只表达引擎已披露的事实，不伪造进度；运行中的线程优先占第一枚。
 */
fun repoTasks(
    project: Project,
    threads: List<ThreadSummary> = emptyList(),
    pendingPermission: canopy.agent.PendingPermission? = null,
    openMilestones: Int = 0,
    max: Int = 4,
    compact: Boolean = false,
): List<RepoTaskChip> {
    if (!project.isReadable) return listOf(RepoTaskChip("读不出来", TaskTone.RED))
    val out = mutableListOf<RepoTaskChip>()
    val running = threads.firstOrNull { it.running }
    val pending = project.primaryBranch?.pendingCommits ?: -1L
    out += if (pending > 0) {
        RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.shallowPendingShort" else "cmp.d4.chip.shallowPendingFull", pending), TaskTone.AMBER)
    } else {
        RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.shallowReadyShort" else "cmp.d4.chip.shallowReadyFull"), TaskTone.GREEN)
    }
    val docs = project.docs
    out += when {
        docs == null -> RepoTaskChip(if (compact) "深更新 ?" else L10n.t("cmp.d4.chip.deepUnknown"), TaskTone.NEUTRAL)
        docs.any { !it.exists } -> RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.deepLagShort" else "cmp.d4.chip.deepLagFull"), TaskTone.PURPLE)
        else -> RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.deepSyncedShort" else "cmp.d4.chip.deepSyncedFull"), TaskTone.GREEN)
    }
    if (pendingPermission != null) out += RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.agentPendingShort" else "cmp.d4.chip.agentPendingFull"), TaskTone.AMBER)
    else if (running != null) out += RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.agentRunningShort" else "cmp.d4.chip.agentRunningFull", running.title.take(if (compact) 3 else 8)), TaskTone.CYAN)
    out += RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.graphShort" else "cmp.d4.chip.graphFull"), TaskTone.BLUE)
    out += if (openMilestones > 0) RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.milestoneOpenShort" else "cmp.d4.chip.milestoneOpenFull", openMilestones), TaskTone.PURPLE)
    else RepoTaskChip(L10n.t(if (compact) "cmp.d4.chip.milestoneNoneShort" else "cmp.d4.chip.milestoneNoneFull"), TaskTone.NEUTRAL)
    return out.take(max)
}

/** 任务条下方的五格迷你白板缩略：与四枚 chip 同源，空位落 Inset。 */
fun repoTileTones(project: Project, threads: List<ThreadSummary> = emptyList(), pendingPermission: canopy.agent.PendingPermission? = null, openMilestones: Int = 0): List<TaskTone> {
    if (!project.isReadable) return listOf(TaskTone.RED, TaskTone.NEUTRAL, TaskTone.NEUTRAL, TaskTone.NEUTRAL, TaskTone.NEUTRAL)
    val running = threads.firstOrNull { it.running }
    val pod = project.primaryBranch?.pendingCommits ?: -1L
    val agentTone = when {
        pendingPermission != null -> TaskTone.AMBER
        running != null -> TaskTone.CYAN
        else -> TaskTone.NEUTRAL
    }
    val docs = project.docs
    val deepTone = if (docs != null && docs.any { !it.exists }) TaskTone.AMBER else TaskTone.PURPLE
    return listOf(
        if (pod > 0) TaskTone.AMBER else TaskTone.GREEN,
        deepTone,
        agentTone,
        TaskTone.BLUE,
        if (openMilestones > 0) TaskTone.PURPLE else TaskTone.NEUTRAL,
    )
}

/** 仓库卡页脚的一行最近动态：优先最新 journal 摘要/亮点，没有再用引擎 headline。 */
fun repoFooterLine(project: Project): String {
    if (!project.isReadable) return "读不出来：${project.error ?: "未知原因"}"
    val latest = project.journal.lastOrNull()
    val highlight = latest?.highlights?.firstOrNull { it.isNotBlank() }
    return highlight ?: latest?.summary?.takeIf { it.isNotBlank() }?.take(64) ?: project.headline ?: project.lastCommitAgo ?: "暂无摘要"
}

/** 受管文档覆盖率（%）；docs 未披露返回 null（UI 显示 ?，不回落 0）。 */
fun docCoveragePercent(project: Project?): Int? {
    val docs = project?.docs ?: return null
    if (docs.isEmpty()) return 0
    return (docs.count { it.exists } * 100 / docs.size)
}

/** 最近 N 天的提交活跃柱（按 journal.commitCount / 最近提交回落；不可读日期不编造）。 */
fun weekActivity(projects: List<Project>, days: Int = 7, now: java.time.Instant = java.time.Instant.now(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<Long> {
    val today = java.time.LocalDate.ofInstant(now, zone)
    val buckets = LongArray(days)
    for (p in projects) {
        if (!p.isReadable) continue
        var counted = false
        for (j in p.journal) {
            val count = j.commitCount?.takeIf { it > 0 } ?: continue
            val at = j.at.takeIf { it.isNotBlank() } ?: continue
            val day = runCatching { java.time.LocalDate.ofInstant(java.time.OffsetDateTime.parse(at).toInstant(), zone) }.getOrNull() ?: continue
            val diff = java.time.temporal.ChronoUnit.DAYS.between(day, today).toInt()
            if (diff in 0 until days) {
                buckets[days - 1 - diff] += count
                counted = true
            }
        }
        if (!counted) {
            val count = p.commitCount?.takeIf { it > 0 } ?: continue
            val at = p.lastCommitAt.takeIf { it.isNotBlank() } ?: continue
            val day = runCatching { java.time.LocalDate.ofInstant(java.time.OffsetDateTime.parse(at).toInstant(), zone) }.getOrNull() ?: continue
            val diff = java.time.temporal.ChronoUnit.DAYS.between(day, today).toInt()
            if (diff in 0 until days) buckets[days - 1 - diff] += count
        }
    }
    return buckets.toList()
}

/** 里程碑列表页的筛选计数（保持纯函数），返回每个桶的条数。 */
fun milestoneBucketCounts(items: List<Milestone>): Map<MsBucket, Int> =
    MsBucket.entries.associateWith { b -> if (b == MsBucket.ALL) items.size else items.count { milestoneBucket(it) == b } }

/** 线程卡上的步骤列表：把最新消息按分号 / 换行拆成可读步骤，空则单步。 */
fun threadSteps(t: ThreadSummary?): List<String> {
    if (t == null) return emptyList()
    val raw = t.latestMessage.trim()
    if (raw.isEmpty()) return listOf(t.title)
    val parts = raw.split('\n', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }
    return (listOf(t.title) + parts).distinct().take(4)
}


/** 里程碑卡的一行元信息：截止天数 + 创建以来提交；缺字段如实写「?」/「读不出来」。 */
fun milestoneMetaLine(m: Milestone): String {
    val deadline = when {
        m.overdue -> "已逾期"
        m.status == "done" -> "已达成"
        m.targetDate.isBlank() -> "无截止日期"
        m.daysToTarget >= 0 -> "还剩 ${m.daysToTarget} 天"
        else -> "截止 ${m.targetDate}"
    }
    val commits = if (m.commitsSinceReadable && m.commitsSince >= 0) "自创建以来 ${m.commitsSince} 次提交" else "创建以来提交 ?"
    return "$deadline · $commits"
}
