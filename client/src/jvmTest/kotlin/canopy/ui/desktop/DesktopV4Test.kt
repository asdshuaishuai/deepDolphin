// DesktopV4Test.kt —— v0.4 外壳纯函数判据：导航映射、搜索、画布布局/缩放、线程、文档堆、里程碑筛选。

package canopy.ui.desktop

import canopy.ai.AiEventKind
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.ai.AiLogEntry
import canopy.engine.Branch
import canopy.engine.CommitTypeCount
import canopy.engine.DocEntry
import canopy.engine.DocsPayload
import canopy.engine.Milestone
import canopy.engine.Project
import canopy.engine.UpdateReceipt
import canopy.ui.ShortcutMap
import canopy.ui.Skins
import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopV4Test {
    private fun project(
        name: String,
        branch: String? = "main",
        dirty: Long? = 0,
        readable: Boolean = true,
    ): Project = Project(
        id = "p_$name",
        name = name,
        path = "/tmp/$name",
        kind = "git",
        error = if (readable) null else "路径不存在或卷未挂载",
        currentBranch = branch,
        branches = listOf(Branch(name = branch ?: "main", isCurrent = true)),
        userDirtyCount = dirty,
        repoBranchCount = 2,
        commitCount = 5,
        lastCommitAt = "2026-12-01T10:00:00+08:00",
        lastCommitAgo = "1 天前",
        docs = listOf(DocEntry("README.md", true), DocEntry("AGENTS.md", false)),
        commitTypes = listOf(CommitTypeCount("fix", 2), CommitTypeCount("docs", 1)),
    )

    @Test
    fun deepLinksMapToThreeDesktopSections() {
        assertEquals(DeskSection.OVERVIEW, deskSectionFor(null, null))
        assertEquals(DeskSection.OVERVIEW, deskSectionFor("dashboard", null))
        assertEquals(DeskSection.MILESTONES, deskSectionFor("milestones", null))
        assertEquals(DeskSection.CANVAS, deskSectionFor("project", "atlas"))
        assertEquals(DeskSection.CANVAS, deskSectionFor("graph", "atlas"))
        assertEquals(DeskSection.CANVAS, deskSectionFor(null, "atlas"))
        assertEquals(DeskSection.OVERVIEW, deskSectionFor("unknown", null))
    }

    @Test
    fun repoSearchMatchesBranchesAndKeepsUnreadableProjects() {
        val good = project("atlas", branch = "feature/b3")
        val bad = project("broken", readable = false)
        assertTrue(repoMatches(good, "atlas"))
        assertTrue(repoMatches(good, "FEATURE/B3"))
        assertTrue(repoMatches(good, ""))
        assertFalse(repoMatches(good, "zzz"))
        assertTrue(repoMatches(bad, "broken"))
        val all = listOf(good, bad)
        assertEquals(listOf(good, bad), filterRepos(all, ""))
        assertEquals(listOf(good), filterRepos(all, "atlas"))
        assertEquals(emptyList(), filterRepos(all, "nomatch"))
    }

    @Test
    fun needsAttentionIncludesUnreadableAndDirtyButNotClean() {
        val clean = project("clean", dirty = 0)
        val dirty = project("dirty", dirty = 3)
        val broken = project("broken", readable = false)
        val needs = needsAttentionProjects(listOf(clean, dirty, broken))
        assertEquals(listOf("dirty", "broken"), needs.map { it.name })
    }

    @Test
    fun canvasLayoutCoversEveryObjectWithoutOverlapAndStaysInBounds() {
        val layout = canvasLayout()
        assertEquals(CanvasObjectId.entries.toSet(), layout.keys)
        layout.forEach { (id, r) ->
            assertTrue(r.x >= 0f && r.y >= 0f, "$id 起点越界")
            assertTrue(r.x + r.w <= CANVAS_W, "$id 右边越界")
            assertTrue(r.y + r.h <= CANVAS_H, "$id 下边越界")
            assertTrue(r.w > 0f && r.h > 0f, "$id 尺寸无效")
        }
        val entries = layout.entries.toList()
        for (i in entries.indices) {
            for (j in i + 1 until entries.size) {
                val a = entries[i].value
                val b = entries[j].value
                val separated = a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y
                assertTrue(separated, "${entries[i].key} 与 ${entries[j].key} 重叠")
            }
        }
    }

    @Test
    fun zoomAndPanAreClamped() {
        assertTrue(fitScale(0f, 0f) == 1f)
        assertEquals(1.15f, fitScale(4000f, 3000f), "再大视口也不超过上限")
        assertTrue(fitScale(720f, 600f) <= 1f)
        assertEquals(CANVAS_MIN_ZOOM, clampZoom(0.01f))
        assertEquals(CANVAS_MAX_ZOOM, clampZoom(99f))
        val (x, y) = clampPan(-9999f, 9999f, 960f, 640f, 800f, 600f)
        assertTrue(x >= -960f + 200f, "左侧不能拖丢")
        assertTrue(y <= 600f * 0.75f, "下侧不能拖丢")
    }

    @Test
    fun commitAggregationSkipsUnreadableAndSorts() {
        val a = project("a").copy(commitTypes = listOf(CommitTypeCount("fix", 2), CommitTypeCount("docs", 1)))
        val b = project("b").copy(commitTypes = listOf(CommitTypeCount("fix", 3), CommitTypeCount("feat", 1)))
        val broken = project("broken", readable = false).copy(commitTypes = listOf(CommitTypeCount("fix", 99)))
        val agg = aggregateCommitTypes(listOf(a, b, broken))
        assertEquals(listOf(CommitTypeCount("fix", 5), CommitTypeCount("docs", 1), CommitTypeCount("feat", 1)), agg)
    }

    @Test
    fun repoThreadsDeduplicatesByOperationAndFiltersRepo() {
        val entries = listOf(
            AiLogEntry(1, "op1", AiOperationKind.DEEP_UPDATE, "atlas", AiOperationStatus.RUNNING, 100, "深度更新", "开始"),
            AiLogEntry(2, "op1", AiOperationKind.DEEP_UPDATE, "atlas", AiOperationStatus.SUCCEEDED, 200, "深度更新", "完成"),
            AiLogEntry(3, "op2", AiOperationKind.BRIEF, "other", AiOperationStatus.RUNNING, 300, "说明 other", "运行"),
            AiLogEntry(4, "op3", AiOperationKind.BRIEF, "atlas", AiOperationStatus.RUNNING, 150, "说明 atlas", "运行中"),
        )
        val threads = repoThreads(entries, "atlas")
        assertEquals(listOf("op3", "op1"), threads.map { it.operationId }, "运行中的在前，旧 op 只留最新一条")
        assertEquals("完成", threads.first { it.operationId == "op1" }.latestMessage)
        assertEquals("op2", recentThreads(entries, 3).first().operationId, "全局线程运行中优先且按时间倒序")
    }

    @Test
    fun docStackDistinguishesNotDisclosedAndMissing() {
        val p = project("atlas")
        val payload = DocsPayload(project = "atlas", docs = listOf(
            canopy.engine.DocContent("atlas", "README.md", "hello"),
        ))
        val stack = docStack(p, payload)
        assertEquals(2, stack?.size)
        assertEquals(true, stack!![0].exists)
        assertEquals(5, stack[0].chars)
        assertEquals(false, stack[1].exists)
        assertNull(docStack(null, null), "项目与 payload 都没有 = 未披露")
        assertNull(docStack(p.copy(docs = null), DocsPayload("atlas")))
        assertEquals(emptyList(), docStack(p.copy(docs = emptyList()), null), "披露为空列表 ≠ 未披露")
    }

    @Test
    fun pulseFactsKeepUnknownAsNullNotZero() {
        val p = project("atlas").copy(userDirtyCount = -1, commitCount = -1, repoBranchCount = -1, docs = null)
        val facts = pulseFacts(p)
        assertNull(facts.branches)
        assertNull(facts.dirty)
        assertNull(facts.commits)
        assertNull(facts.docs)
        assertEquals(1, pulseFacts(project("atlas")).docs)
    }

    @Test
    fun milestoneFiltersCoverProjectBucketAndQuery() {
        val items = listOf(
            Milestone("p_a", "atlas", "v1.0", "发布", "2026-12-01", "v1.0", "open", daysToTarget = 3),
            Milestone("p_a", "atlas", "v1.1", "下一版", "", "", "done", daysToTarget = 0),
            Milestone("p_b", "beacon", "drop", "放弃项", "", "", "dropped", daysToTarget = 0),
            Milestone("p_b", "beacon", "unknown", "读不出来", "", "", null, daysToTarget = 0),
        )
        assertEquals(4, filterMilestones(items, null, MsBucket.ALL, "").size)
        assertEquals(listOf("v1.0"), filterMilestones(items, "p_a", MsBucket.OPEN, "").map { it.name })
        assertEquals(listOf("v1.1"), filterMilestones(items, "p_a", MsBucket.DONE, "").map { it.name })
        assertEquals(listOf("drop", "unknown"), filterMilestones(items, "p_b", MsBucket.OTHER, "").map { it.name })
        assertEquals(listOf("v1.1"), filterMilestones(items, null, MsBucket.ALL, "v1.1").map { it.name })
        assertEquals(listOf("v1.0"), upcomingMilestones(items, 3).map { it.name })
    }

    @Test
    fun canvasStampSeparatesNotRunFailureAndOK() {
        val idle = canvasStamp(null, false, null)
        assertEquals(StampTone.IDLE, idle.tone)
        val warn = canvasStamp(null, false, "engine timeout")
        assertEquals(StampTone.WARN, warn.tone)
        val running = canvasStamp(null, true, null)
        assertEquals(StampTone.RUNNING, running.tone)
        val bad = canvasStamp(UpdateReceipt(ok = false, mode = "shallow"), false, null)
        assertEquals(StampTone.WARN, bad.tone)
        val ok = canvasStamp(
            UpdateReceipt(ok = true, mode = "deep", branchCount = 2, docs = listOf(canopy.engine.DocChange("README.md", changed = true))),
            false, null,
        )
        assertEquals(StampTone.OK, ok.tone)
        assertTrue(ok.subtitle.contains("文档 1 处变更"))
    }

    @Test
    fun unreadableProjectCardKeepsEngineReason() {
        val p = project("broken", readable = false)
        assertTrue(repoCardSummary(p).contains("路径不存在或卷未挂载"))
        assertEquals("读不出来", repoStatusLabel(p))
    }

    @Test
    fun canvasGeometryCentersAndClamps() {
        val g = canvasGeometry(1000f, 600f, 1f, 0f, 0f)
        assertTrue(g.scale > 0f)
        assertTrue(g.offsetX >= 0f, "适配后的画布应在视口内")
        assertTrue(g.offsetY >= 0f, "适配后的画布应在视口内")
        assertEquals((1000f - g.contentW) / 2f, g.offsetX, 0.01f)
        assertEquals((600f - g.contentH) / 2f, g.offsetY, 0.01f)
    }

    @Test
    fun zoomAtPointKeepsAnchorContentFixedAndRespectsZoomBounds() {
        val vw = 1000f
        val vh = 620f
        val zoom = 1f
        val pan = Offset(12f, -16f)
        val anchor = Offset(430f, 280f)
        val old = canvasGeometry(vw, vh, zoom, pan.x, pan.y)
        val contentX = (anchor.x - old.offsetX) / old.scale
        val contentY = (anchor.y - old.offsetY) / old.scale
        val (newZoom, newPan) = zoomAtPoint(vw, vh, zoom, pan.x, pan.y, 1.25f, anchor)
        assertTrue(newZoom > zoom)
        val next = canvasGeometry(vw, vh, newZoom, newPan.x, newPan.y)
        assertEquals(contentX, (anchor.x - next.offsetX) / next.scale, 1.5f, "光标下的画布点缩放后应保持不动")
        assertEquals(contentY, (anchor.y - next.offsetY) / next.scale, 1.5f, "光标下的画布点缩放后应保持不动")
        val (maxZoom, _) = zoomAtPoint(vw, vh, zoom, pan.x, pan.y, 99f, anchor)
        assertEquals(CANVAS_MAX_ZOOM, maxZoom)
        val (minZoom, _) = zoomAtPoint(vw, vh, zoom, pan.x, pan.y, 0.001f, anchor)
        assertEquals(CANVAS_MIN_ZOOM, minZoom)
        // 工具条按钮等价于以视口中心为锚点
        val centerOld = canvasGeometry(vw, vh, zoom, pan.x, pan.y)
        val centerAnchor = Offset(vw / 2f, vh / 2f)
        val cx = (centerAnchor.x - centerOld.offsetX) / centerOld.scale
        val (cz, cp) = zoomAtPoint(vw, vh, zoom, pan.x, pan.y, 0.9f, centerAnchor)
        val centerNew = canvasGeometry(vw, vh, cz, cp.x, cp.y)
        assertEquals(cx, (centerAnchor.x - centerNew.offsetX) / centerNew.scale, 1.5f)
    }


    @Test
    fun desktopBridgeOnlyRoutesNavigationActions() {
        listOf(
            ShortcutMap.Action.DASHBOARD, ShortcutMap.Action.BOARD, ShortcutMap.Action.MILESTONES,
            ShortcutMap.Action.CONFIDENCE, ShortcutMap.Action.PATCHCHECK, ShortcutMap.Action.CURRENT_PROJECT,
        ).forEach { assertTrue(DesktopBridge.isNavigation(it), "$it 应走桌面导航桥") }
        listOf(
            ShortcutMap.Action.SETTINGS, ShortcutMap.Action.REFRESH, ShortcutMap.Action.SHALLOW_UPDATE,
            ShortcutMap.Action.DEEP_UPDATE, ShortcutMap.Action.STOP_UPDATE, ShortcutMap.Action.FOCUS_SEARCH,
        ).forEach { assertFalse(DesktopBridge.isNavigation(it), "$it 不应被导航桥吞掉") }
    }


    @Test
    fun commandPaletteFiltersActionsAndRepos() {
        val all = listOf(project("atlas", branch="feature/b3"), project("broken", readable=false))
        val empty = paletteEntries(all, "")
        assertTrue(empty.any { it is PaletteEntry.Action && it.id == "overview" })
        assertTrue(empty.any { it is PaletteEntry.Action && it.id == "scan" })
        assertEquals(listOf("atlas", "broken"), empty.filterIsInstance<PaletteEntry.Repo>().map { it.name })
        val queryRepo = paletteEntries(all, "feature")
        assertEquals(listOf("atlas"), queryRepo.filterIsInstance<PaletteEntry.Repo>().map { it.name })
        assertTrue(queryRepo.none { it is PaletteEntry.Action && it.id == "overview" })
        val unreadable = paletteEntries(all, "broken")
        assertTrue(unreadable.filterIsInstance<PaletteEntry.Repo>().single().subtitle.contains("读不出来"))
        val queryAction = paletteEntries(all, "扫描")
        assertTrue(queryAction.any { it is PaletteEntry.Action && it.id == "scan" })
        assertTrue(queryAction.none { it is PaletteEntry.Repo })
        // 仓库超过上限只保留前 maxRepos 个；数百仓库下命令面板不会膨胀
        val many = (1..40).map { project("repo$it") }
        assertEquals(6, paletteEntries(many, "repo", maxRepos = 6).count { it is PaletteEntry.Repo })
    }


    @Test
    fun designDraftDimensionsStayPinned() {
        assertEquals(36, DesktopDims.TopBar)
        assertEquals(46, DesktopDims.ContentBar)
        assertEquals(232, DesktopDims.SidebarWide)
        assertEquals(176, DesktopDims.SidebarCompact)
        assertEquals(1080, DesktopDims.RootCompactBelow)
        assertEquals(188, DesktopDims.PrefsRail)
        assertEquals(900f, CANVAS_W)
        assertEquals(620f, CANVAS_H)
        // 14 套皮肤都有专属签名（不允许落进 OTHER 统一处理）
        Skins.all.forEach { skin ->
            assertTrue(d4SkinFlavor(skin.id) != D4SkinFlavor.OTHER, "皮肤 ${skin.id} 缺主题签名映射")
        }
    }

}
