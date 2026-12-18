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
import canopy.ui.Liveness
import canopy.ui.daysSinceLastCommit
import canopy.ui.livenessOf
import canopy.ui.updatedWithin
import kotlin.math.max
import kotlin.math.min

/** 设计稿 v0.4 的固定尺寸契约（dp；与 DESIGN.md 尺寸对齐，判据 DesktopV4Test 守卫）。 */
object DesktopDims {
    const val TopBar = 36
    const val ContentBar = 46
    const val SidebarWide = 232
    const val SidebarCompact = 176
    const val RootCompactBelow = 1080
    const val OverviewCompactBelow = 900
    const val PrefsRail = 188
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
const val CANVAS_W = 900f
const val CANVAS_H = 620f
const val CANVAS_MIN_ZOOM = 0.55f
const val CANVAS_MAX_ZOOM = 1.35f

data class CanvasRect(val x: Float, val y: Float, val w: Float, val h: Float)

enum class CanvasObjectId {
    UPDATE, GRAPH_PORTAL, BRIEF, STAMP, DOCS, PULSE, THREADS, LEDGER
}

/**
 * 画布物件布局（与设计稿 v0.4 的 900×620 世界坐标对齐）：
 * 上方更新轨 + 图谱入口 + 说明便签；中部印章 / Agent 线程；下方文档堆 / 脉搏 / 日志。
 * 坐标与尺寸全为 4 的倍数，缩放后仍保持视觉节奏。
 */
fun canvasLayout(): Map<CanvasObjectId, CanvasRect> = linkedMapOf(
    CanvasObjectId.UPDATE to CanvasRect(20f, 20f, 500f, 120f),
    CanvasObjectId.GRAPH_PORTAL to CanvasRect(536f, 20f, 344f, 120f),
    CanvasObjectId.STAMP to CanvasRect(20f, 156f, 176f, 120f),
    CanvasObjectId.THREADS to CanvasRect(212f, 156f, 324f, 216f),
    CanvasObjectId.BRIEF to CanvasRect(536f, 156f, 344f, 116f),
    CanvasObjectId.DOCS to CanvasRect(20f, 292f, 176f, 292f),
    CanvasObjectId.PULSE to CanvasRect(536f, 288f, 344f, 132f),
    CanvasObjectId.LEDGER to CanvasRect(212f, 388f, 324f, 196f),
)

/** 画布适配缩放：留 6% 边距，限制在合理视距内（视口再大也不超过 1.15）。 */
fun fitScale(viewportW: Float, viewportH: Float, padding: Float = 0.94f): Float {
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
