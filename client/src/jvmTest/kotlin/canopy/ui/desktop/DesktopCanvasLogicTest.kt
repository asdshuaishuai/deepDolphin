// DesktopCanvasLogicTest.kt —— v0.5 画布重构纯函数判据（布局 / 连线 / 操作记录 / 执行记录 / 文档同步 / Git Tree）。

package canopy.ui.desktop

import androidx.compose.ui.geometry.Offset
import canopy.agent.AcpPermissionOption
import canopy.agent.PendingPermission
import canopy.ai.AiEventKind
import canopy.ai.AiLogEntry
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.engine.Branch
import canopy.engine.CommitTypeCount
import canopy.engine.Dirty
import canopy.engine.DocChange
import canopy.engine.DocContent
import canopy.engine.DocEntry
import canopy.engine.DocsPayload
import canopy.engine.GitLogBranch
import canopy.engine.GitLogCommit
import canopy.engine.GitLogPayload
import canopy.engine.JournalEntryRecord
import canopy.engine.PullReceipt
import canopy.engine.Project
import canopy.engine.UpdateReceipt
import canopy.ui.AppLanguage
import canopy.ui.L10n
import kotlin.test.BeforeTest
import java.time.Instant
import java.time.ZoneId
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopCanvasLogicTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    private fun project(name: String = "atlas") = Project(
        id = "p_$name",
        name = name,
        path = "/tmp/$name",
        kind = "git",
        currentBranch = "main",
        defaultBranch = "main",
        userDirtyCount = 2,
        untrackedCount = 1,
        repoBranchCount = 2,
        commitCount = 6,
        dirty = Dirty(ok = true, clean = false, modified = 2, untracked = 1, total = 3),
        branches = listOf(
            Branch(
                name = "main", head = "1111111", headShort = "1111111",
                headDate = "2026-12-18T10:00:00+08:00", headAgo = "1 小时前",
                headSubject = "docs: 更新 README", isCurrent = true, pendingCommits = 1,
            ),
            Branch(
                name = "feat/login", head = "2222222", headShort = "2222222",
                headDate = "2026-12-17T10:00:00+08:00", headAgo = "1 天前",
                headSubject = "feat: 登录",
            ),
        ),
        docs = listOf(DocEntry("README.md", true), DocEntry("AGENTS.md", false), DocEntry("CLAUDE.md", true)),
        commitTypes = listOf(CommitTypeCount("docs", 2), CommitTypeCount("fix", 1)),
        journal = listOf(
            JournalEntryRecord(
                id = "j1", at = "2026-12-18T09:00:00+08:00", project = "atlas", projectId = "p_atlas",
                branch = "main", mode = "shallow", providerLabel = "规则引擎", commitCount = 0,
                summary = "已是最新", highlights = listOf("拉取代码"), docs = listOf("README.md"),
            ),
        ),
    )

    private val pending = PendingPermission(
        agentId = "claude-acp", agentName = "Claude Agent", sessionId = "s_1",
        toolTitle = "写入 README.md", toolKind = "write",
        options = listOf(
            AcpPermissionOption("allow_1", "允许一次", "allow_once"),
            AcpPermissionOption("allow_all", "始终允许", "allow_always"),
            AcpPermissionOption("reject_1", "拒绝", "reject_once"),
        ),
    )

    // ── 布局与场景 ──

    @Test
    fun canvasLayoutPinsThreeColumnsAndNoAiCollapse() {
        val withAi = canvasLayout(hasAgents = true)
        assertEquals(CanvasObjectId.entries.toSet(), withAi.keys)
        assertEquals(CanvasRect(24f, 84f, 256f, 236f), withAi.getValue(CanvasObjectId.UPDATE))
        assertEquals(CanvasRect(24f, 332f, 256f, 188f), withAi.getValue(CanvasObjectId.GRAPH_PORTAL))
        // NOTE 152：眉标 18 + 标题 17 + 说明 17 + 链接行 18 = 70，加外框留白 24×2 = 118 起，余下给「生成说明」上方呼吸
        assertEquals(CanvasRect(24f, 532f, 256f, 152f), withAi.getValue(CanvasObjectId.BRIEF))
        assertEquals(CanvasRect(24f, 696f, 256f, 100f), withAi.getValue(CanvasObjectId.STAMP))
        assertEquals(CanvasRect(292f, 84f, 376f, 712f), withAi.getValue(CanvasObjectId.OPS))
        assertEquals(CanvasRect(688f, 84f, 280f, 240f), withAi.getValue(CanvasObjectId.AGENT_LANE))
        assertEquals(CanvasRect(688f, 336f, 280f, 240f), withAi.getValue(CanvasObjectId.DOCS))
        assertEquals(CanvasRect(688f, 588f, 280f, 208f), withAi.getValue(CanvasObjectId.PULSE))
        // 左列四卡严格铺满 712 高：236+12+188+12+152+12+100
        assertEquals(796f, withAi.getValue(CanvasObjectId.STAMP).let { it.y + it.h })
        // 无 AI：执行轨道收成 144 高（只放「暂无」信息盒），文档堆拿去放 5 行
        val empty = canvasLayout(hasAgents = false)
        assertEquals(144f, empty.getValue(CanvasObjectId.AGENT_LANE).h)
        assertEquals(CanvasRect(688f, 240f, 280f, 336f), empty.getValue(CanvasObjectId.DOCS))
        assertEquals(CanvasRect(688f, 588f, 280f, 208f), empty.getValue(CanvasObjectId.PULSE))
        // 所有矩形都在 992×820 内且互不重叠
        listOf(withAi, empty).forEach { layout ->
            val entries = layout.entries.toList()
            entries.forEach { (id, r) ->
                assertTrue(r.x >= 0f && r.y >= 0f && r.x + r.w <= CANVAS_W && r.y + r.h <= CANVAS_H, "$id 越界：$r")
            }
            for (i in entries.indices) for (j in i + 1 until entries.size) {
                val a = entries[i].value
                val b = entries[j].value
                val sep = a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y
                assertTrue(sep, "${entries[i].key} 与 ${entries[j].key} 重叠")
            }
        }
    }

    @Test
    fun slotRectsStayInsideTheirPanelsAndMatchClickZones() {
        val layout = canvasLayout(true)
        val ops = layout.getValue(CanvasObjectId.OPS)
        // 7 条操作行刚好在 Git 小栏目上方；第 7 条不压到 mini
        val rows = (0 until OPS_VISIBLE_ROWS).map { opRowRect(layout, it) }
        rows.forEach { r ->
            assertTrue(r.x >= ops.x && r.x + r.w <= ops.x + ops.w, "操作行越过中列面板横向边界")
            assertTrue(r.y >= ops.y && r.y + r.h <= ops.y + ops.h)
        }
        assertTrue(rows.last().y + rows.last().h < gitMiniRect(layout).y, "第 $OPS_VISIBLE_ROWS 条操作行不得压进 Git 小栏目")
        val mini = gitMiniRect(layout)
        assertTrue(mini.x >= ops.x && mini.x + mini.w <= ops.x + ops.w)
        assertTrue(gitLatestRowRect(layout, 1).let { it.y + it.h <= mini.y + mini.h - 8f }, "两行最新提交应在小栏目内")
        val lane = layout.getValue(CanvasObjectId.AGENT_LANE)
        (0..1).forEach { idx ->
            val c = agentCardRect(layout, idx)
            assertTrue(c.x >= lane.x && c.x + c.w <= lane.x + lane.w)
            assertTrue(c.y >= lane.y && c.y + c.h <= lane.y + lane.h, "执行卡 $idx 越过轨道底边")
        }
        // 文档堆：有 AI 记录放得下 3 行、没有时 5 行——行区的最后一行整行在卡里
        listOf(true to 3, false to 5).forEach { (agents, n) ->
            val l = canvasLayout(agents)
            val docs = l.getValue(CanvasObjectId.DOCS)
            (0 until n).forEach { idx ->
                val r = docRowRect(l, idx)
                assertTrue(r.x >= docs.x && r.x + r.w <= docs.x + docs.w)
                assertTrue(r.y >= docs.y && r.y + r.h <= docs.y + docs.h, "文档行 $idx（有 AI=$agents）越过文档堆底边")
            }
        }
        val brief = layout.getValue(CanvasObjectId.BRIEF)
        val link = briefLinkRect(layout)
        assertTrue(link.y >= brief.y && link.y + link.h <= brief.y + brief.h && link.x + link.w <= brief.x + brief.w)
        val pill = gitPillRect(layout)
        assertTrue(pill.x >= ops.x && pill.x + pill.w <= ops.x + ops.w)
    }

    @Test
    fun sceneGeometryAndAnchorZoomRespectChildOpenContentSize() {
        val closed = canvasScene(false)
        assertEquals(992f, closed.width)
        assertEquals(820f, closed.height)
        assertNull(closed.child)
        val open = canvasScene(true)
        assertEquals(CANVAS_W + CANVAS_WIRE_GAP + CANVAS_CHILD_W, open.width)
        assertEquals(CANVAS_OPEN_H, open.height)
        assertEquals(CanvasRect(CANVAS_W + CANVAS_WIRE_GAP, 32f, CANVAS_CHILD_W, CANVAS_H), open.child)
        assertEquals(1, open.children.size)
        // 多面板：并排排列，场景宽度随面板数增长且互不重叠
        val two = canvasScene(2)
        val firstX = CANVAS_W + CANVAS_WIRE_GAP
        assertEquals(listOf(CanvasRect(firstX, 32f, CANVAS_CHILD_W, CANVAS_H), CanvasRect(firstX + CANVAS_CHILD_W + CANVAS_PANEL_GAP, 32f, CANVAS_CHILD_W, CANVAS_H)), two.children)
        assertEquals(CANVAS_W + CANVAS_WIRE_GAP + CANVAS_CHILD_W * 2f + CANVAS_PANEL_GAP, two.width)
        assertEquals(CANVAS_OPEN_H, two.height)
        val three = canvasScene(3)
        assertEquals(3, three.children.size)
        assertEquals(two.width + CANVAS_CHILD_W + CANVAS_PANEL_GAP, three.width)
        assertEquals(three.width, three.children.last().let { it.x + it.w })
        // 两扇窗在 1440×900 里按可读下限也放不下：适配停在 0.85，多出来的靠平移（不把字缩糊）
        val gTwo = sceneGeometry(1440f, 900f, 1f, 0f, 0f, 2)
        assertEquals(two.width * gTwo.scale, gTwo.contentW, 0.01f)
        assertEquals(SCENE_READABLE_MIN_SCALE, gTwo.scale, 0.001f)
        assertTrue(gTwo.contentW > 1440f, "放不下的场景宽度必须真的超出视口，否则下一条断言没有意义")
        assertEquals(gTwo.scale, sceneScale(1440f, 900f, 1f, 2), 0.001f)
        // 1600×1000 里两扇窗放得下，完整居中
        val gTwoBig = sceneGeometry(1600f, 1000f, 1f, 0f, 0f, 2)
        assertTrue(gTwoBig.offsetX >= 0f && gTwoBig.offsetY >= 0f, "两个面板并排应完整落在 1600×1000 视口内：${gTwoBig.contentW}×${gTwoBig.contentH}")
        val gOpen = sceneGeometry(1600f, 1000f, 1f, 0f, 0f, true)
        assertTrue(gOpen.scale > 0f && gOpen.contentW == open.width * gOpen.scale)
        assertTrue(gOpen.offsetX >= 0f && gOpen.offsetY >= 0f, "适配后的展开场景应完整落在视口内")
        val anchor = Offset(520f, 310f)
        val old = sceneGeometry(1600f, 1000f, 1f, 0f, 0f, true)
        val contentX = (anchor.x - old.offsetX) / old.scale
        val contentY = (anchor.y - old.offsetY) / old.scale
        val (z, p) = sceneZoomAtPoint(1600f, 1000f, 1f, 0f, 0f, 1.25f, anchor, true)
        val next = sceneGeometry(1600f, 1000f, z, p.x, p.y, true)
        assertEquals(contentX, (anchor.x - next.offsetX) / next.scale, 1.5f)
        assertEquals(contentY, (anchor.y - next.offsetY) / next.scale, 1.5f)
    }

    @Test
    fun wireRoutingUsesDirectCurveForRightColumnAndGutterForLeftCenter() {
        val layout = canvasLayout(true)
        val brief = briefLinkRect(layout)
        assertEquals(CanvasSourceZone.LEFT, canvasSourceZone(brief))
        val doc = docRowRect(layout, 0)
        assertEquals(CanvasSourceZone.RIGHT, canvasSourceZone(doc))
        val op = opRowRect(layout, 0)
        assertEquals(CanvasSourceZone.CENTER, canvasSourceZone(op))
        val agent = agentCardRect(layout, 0)
        assertEquals(CanvasSourceZone.RIGHT, canvasSourceZone(agent))

        val direct = canvasWire(doc, CanvasSourceZone.RIGHT)
        assertEquals(CanvasWireMode.DIRECT, direct.mode)
        assertEquals(2, direct.points.size)
        val scene = canvasScene(true)
        assertEquals(scene.child!!.x, direct.end.x, 0.001f)
        assertEquals(scene.child!!.y + CANVAS_CHILD_ANCHOR_Y, direct.end.y, 0.001f)

        val leftWire = canvasWire(brief, CanvasSourceZone.LEFT)
        assertEquals(CanvasWireMode.ORTHO, leftWire.mode)
        assertEquals(6, leftWire.points.size)
        // 走廊 = 列间空隙中线：左列右缘 280 与中列左缘 292 之间 → 286
        assertEquals(286f, leftWire.points[1].x, "左列走线在 x=286 走廊折向上方")
        assertEquals(286f, leftWire.points[2].x)
        assertEquals(20f, leftWire.points[2].y, "走线沿画板上方留白（32-12）")
        assertEquals(canvasScene(true).child!!.x - 12f, leftWire.points[4].x, "子组件左缘 12px 处下到端口")
        assertEquals(direct.end, leftWire.end)
        val centerWire = canvasWire(op, CanvasSourceZone.CENTER)
        // 中列右缘 668 与右列左缘 688 之间 → 678
        assertEquals(678f, centerWire.points[1].x, "中列走线在 x=678 走廊折上")
        // 第二个面板的端口落到第二个子组件左缘，不复用第一面板
        val secondWire = canvasWire(doc, CanvasSourceZone.RIGHT, panelIndex = 1)
        assertEquals(canvasScene(2).children[1].x, secondWire.end.x, 0.001f)
        assertEquals(canvasScene(2).children[1].y + CANVAS_CHILD_ANCHOR_Y, secondWire.end.y, 0.001f)

        // 常驻细线：AI 行右缘 → 执行卡左缘
        val (a, b) = aiLinkEndpoints(0, 0, layout)
        val row = opRowRect(layout, 0)
        val card = agentCardRect(layout, 0)
        assertEquals(row.x + row.w, a.x, 0.001f)
        assertEquals(row.y + row.h / 2f, a.y, 0.001f)
        assertEquals(card.x, b.x, 0.001f)
        assertEquals(card.y + card.h / 2f, b.y, 0.001f)
    }

    // ── 操作记录 ──

    @Test
    fun operationLogAggregatesAllKindsFiltersAndSortsNewestFirst() {
        val p = project()
        val entries = listOf(
            AiLogEntry(1, "op-brief", AiOperationKind.BRIEF, "atlas", AiOperationStatus.RUNNING, 1_000L, "项目说明", "起草摘要", "Claude Agent"),
            AiLogEntry(2, "op-graph", AiOperationKind.CODEGRAPH, "atlas", AiOperationStatus.SUCCEEDED, 2_000L, "架构图重绘", "完成产物", "OpenCode"),
        )
        val threads = repoThreads(entries, "atlas")
        val receipt = UpdateReceipt(
            ok = true, mode = "deep", project = "atlas", projectId = "p_atlas",
            at = "2026-12-18T10:05:00+08:00", branchCount = 2, providerLabel = "规则引擎",
            docs = listOf(DocChange("README.md", changed = true), DocChange("CLAUDE.md", created = true)),
        )
        val fb = CanvasGitFeedback("pull", "atlas", true, "Already up to date.", null, 1_700_000_000_000L)
        val rows = canvasOperationRows("atlas", p, threads, pending, receipt, fb)

        assertTrue(rows.any { it.kind == CanvasOpKind.AI && it.tone == CanvasOpTone.WAITING && it.title == "项目说明" }, "等待权限挂到运行中的 AI 线程")
        assertTrue(rows.any { it.kind == CanvasOpKind.AI && it.tone == CanvasOpTone.DONE && it.title == "架构图重绘" })
        assertTrue(rows.any { it.kind == CanvasOpKind.UPDATE && it.title == L10n.t("cmp.d4.canvas.op.shallowTitle", "main") })
        assertTrue(rows.any { it.kind == CanvasOpKind.UPDATE && it.title == L10n.t("cmp.d4.canvas.op.deepTitle", "main") }, "本次回执与 journal 去重后成为深更新行")
        assertEquals(2, rows.count { it.kind == CanvasOpKind.DOC }, "回执里的 README 修改 + CLAUDE 新增各一行")
        assertTrue(rows.any { it.kind == CanvasOpKind.GIT && it.title == L10n.t("cmp.d4.canvas.op.gitOpTitle", "pull") })
        assertTrue(rows.any { it.kind == CanvasOpKind.GIT && it.title.contains("docs: 更新 README") }, "分支头事实补一条最新提交")
        // 时间倒序：sortKey 单调不增
        rows.zipWithNext().forEach { (a, b) -> assertTrue(a.sortKey >= b.sortKey, "操作记录必须时间倒序：${a.title} < ${b.title}") }
        // 筛选计数与纯函数筛选结果一致
        val counts = operationFilterCounts(rows)
        assertEquals(rows.size, counts[CanvasOpFilter.ALL])
        assertEquals(rows.count { it.kind == CanvasOpKind.AI }, counts[CanvasOpFilter.AI])
        assertEquals(rows.count { it.kind == CanvasOpKind.UPDATE }, counts[CanvasOpFilter.UPDATE])
        assertEquals(rows.count { it.kind == CanvasOpKind.GIT }, counts[CanvasOpFilter.GIT])
        assertEquals(rows.count { it.kind == CanvasOpKind.DOC }, counts[CanvasOpFilter.DOC])
        assertEquals(rows.filter { it.kind == CanvasOpKind.AI }, filterOperationRows(rows, CanvasOpFilter.AI))
        assertEquals(rows, filterOperationRows(rows, CanvasOpFilter.ALL))
    }

    @Test
    fun operationLogDoesNotFabricateCommitsOrHashes() {
        val p = project().copy(branches = emptyList(), journal = emptyList())
        val rows = canvasOperationRows("atlas", p, emptyList(), null, null, null)
        assertEquals(emptyList(), rows, "没有任何操作事实时不生成假行（尤其不伪造本地提交行）")
        val failed = CanvasGitFeedback("commit", "atlas", false, "nothing to commit", "更新", 1_700_000_000_000L)
        val failRows = canvasOperationRows("atlas", p, emptyList(), null, null, failed)
        val commitRow = failRows.single { it.kind == CanvasOpKind.GIT }
        assertEquals(CanvasOpTone.FAILED, commitRow.tone)
        assertTrue(commitRow.summary.contains("nothing to commit"), "失败原因保留在行摘要里")
        assertNull(commitRow.commitHash, "引擎没回 hash 就不写 hash")
        // 失败/未披露不回落成 0
        val unknown = project().copy(branches = emptyList(), journal = listOf(
            JournalEntryRecord(id = "j2", at = "", mode = "shallow", branch = "", commitCount = -1, providerLabel = ""),
        ))
        val row = canvasOperationRows("atlas", unknown, emptyList(), null, null, null).single()
        assertTrue(row.summary.isNotBlank() && row.summary != "0")
        assertTrue(row.title.contains("?"), "缺分支写 ?")
        assertEquals("?", row.time, "缺时间写 ?")
    }

    // ── 执行记录与权限 ──

    @Test
    fun agentRunsAttachPendingComputeStepsAndCollapseWhenEmpty() {
        val entries = listOf(
            AiLogEntry(1, "op-wait", AiOperationKind.BRIEF, "atlas", AiOperationStatus.RUNNING, 1_000L, "README 文档同步", "草案 1；草案 2；等待确认", "Claude Agent"),
            AiLogEntry(2, "op-done", AiOperationKind.CODEGRAPH, "atlas", AiOperationStatus.SUCCEEDED, 2_000L, "架构图重绘", "写出产物", "OpenCode"),
        )
        val threads = repoThreads(entries, "atlas")
        val runs = canvasAgentRuns(threads, pending)
        assertEquals(2, runs.size)
        assertEquals("op-wait", runs[0].id)
        assertTrue(runs[0].waiting)
        assertEquals(pending, runs[0].pending)
        assertEquals(4, runs[0].steps.size)
        assertEquals(3, runs[0].stepDone)
        val waitStates = agentStepStates(runs[0])
        assertEquals(listOf(AgentStepState.DONE, AgentStepState.DONE, AgentStepState.DONE, AgentStepState.CURRENT_WAIT), waitStates)
        assertEquals(AgentStepState.DONE, agentStepStates(runs[1]).last(), "成功的线程全部步骤完成")
        assertEquals(AgentStepState.DONE, agentStepStates(runs[1]).first())

        // 只有 pending 没有线程：合成一张等待卡，不虚构线程日志
        val synthetic = canvasAgentRuns(emptyList(), pending)
        assertEquals(1, synthetic.size)
        assertTrue(synthetic[0].waiting)
        assertEquals(1, synthetic[0].stepTotal)
        assertEquals(listOf(AgentStepState.CURRENT_WAIT), agentStepStates(synthetic[0]))
        // 既无线程也无权限：执行轨道为空（视图收成 84 高）
        assertEquals(emptyList(), canvasAgentRuns(emptyList(), null))
    }

    // ── 文档同步 ──

    @Test
    fun docSyncListsAllDocsTogetherAndDistinguishesMissingUnreadableEmpty() {
        val p = project()
        val payload = DocsPayload(
            project = "atlas",
            docs = listOf(
                DocContent("atlas", "README.md", "# Atlas\n正文"),
                DocContent("atlas", "AGENTS.md", "ignored because missing"),
                DocContent("atlas", "CLAUDE.md", ""),
            ),
            unreadable = listOf("CLAUDE.md"),
        )
        val entries = docSyncEntries(p, payload)
        assertEquals(listOf("README.md", "AGENTS.md", "CLAUDE.md"), entries.map { it.file }, "所有受管文档在一个同步清单里一起打开")
        assertEquals(listOf(DocSyncState.CURRENT, DocSyncState.MISSING, DocSyncState.UNREADABLE), entries.map { it.state })
        assertEquals(1, docSyncSyncedCount(entries))
        assertEquals("AGENTS.md", docSyncInitialSelection(entries, "AGENTS.md"))
        assertEquals("README.md", docSyncInitialSelection(entries, "NOPE.md"), "未知文件名回落到 README")
        assertNull(docSyncInitialSelection(emptyList(), "README.md"))
        // 空文件与缺失是两种状态
        val emptyPayload = DocsPayload("atlas", docs = listOf(DocContent("atlas", "AGENTS.md", "")))
        val emptyProject = p.copy(docs = listOf(DocEntry("AGENTS.md", true)))
        val emptyEntries = docSyncEntries(emptyProject, emptyPayload)
        assertEquals(DocSyncState.EMPTY, emptyEntries.single().state)
        // 未披露时没有任何假文档
        assertEquals(emptyList(), docSyncEntries(p.copy(docs = null), null))
    }

    // ── Git 状态与提交表单 ──

    @Test
    fun gitStatusAndInlineCommitRulesStayHonest() {
        val p = project()
        val s = canvasGitStatus(p)
        assertEquals("main", s.branch)
        assertEquals(false, s.clean)
        assertEquals(2L, s.modified)
        assertEquals(1L, s.untracked)
        assertEquals(true, canvasGitStatus(p.copy(dirty = Dirty(ok = true, clean = true), userDirtyCount = 0, untrackedCount = 0)).clean)
        assertNull(canvasGitStatus(p.copy(dirty = null, userDirtyCount = null, untrackedCount = null)).clean, "未知脏度不回落干净")
        assertNull(canvasGitStatus(null).modified)

        assertEquals("docs: 更新 README", commitMessageFor("docs", "更新 README", ""))
        assertEquals("docs: 更新 README\n\n补充说明", commitMessageFor("docs", "更新 README", "补充说明"))
        assertEquals("fix: 修复登录", commitMessageFor("docs", "fix: 修复登录", ""), "已带 type 前缀时不再叠加第二层")
        assertNull(commitMessageFor("docs", "   ", "desc"))
        assertEquals("chore: 杂项", commitMessageFor(" ", "杂项", ""))

        val msg = commitMessageFor("docs", "更新 README", "")
        assertTrue(canSubmitInlineCommit(busy = false, message = msg, status = s, isGit = true))
        assertFalse(canSubmitInlineCommit(busy = true, message = msg, status = s, isGit = true))
        assertFalse(canSubmitInlineCommit(busy = false, message = null, status = s, isGit = true))
        assertFalse(canSubmitInlineCommit(busy = false, message = msg, status = s, isGit = false))
        val clean = s.copy(clean = true)
        assertFalse(canSubmitInlineCommit(busy = false, message = msg, status = clean, isGit = true), "工作区干净时不可提交")
        assertEquals(listOf("pull", "push", "fetch", "stash", "unstash"), CANVAS_GIT_OPS, "Git 操作白名单不含破坏性命令")

        // 内联表单是整仓提交：表单上明说带走几个文件（已修改 + 未跟踪）；缺字段显示「?」不回落成 0
        assertEquals("3", inlineCommitFileCount(s))
        assertEquals("0", inlineCommitFileCount(s.copy(modified = 0, untracked = 0)), "已知是 0 就是 0，不是「?」")
        assertEquals("?", inlineCommitFileCount(s.copy(modified = null)), "已修改数缺字段")
        assertEquals("?", inlineCommitFileCount(s.copy(untracked = null)), "未跟踪数缺字段")
        assertEquals("?", inlineCommitFileCount(CanvasGitStatus("main", false, null, null)))
    }

    // ── Git 最新提交 / Git Tree ──

    @Test
    fun latestGitRowsPreferLogAndFallBackToBranchHeads() {
        val p = project()
        val fromHeads = latestGitRows(p, null, 2)
        assertEquals(2, fromHeads.size)
        assertEquals("1111111", fromHeads[0].hash, "当前分支头优先")
        assertEquals("docs: 更新 README", fromHeads[0].subject)
        assertEquals("main", fromHeads[0].refLabel)
        assertEquals("feat/login", fromHeads[1].refLabel)
        assertEquals(emptyList(), latestGitRows(p.copy(error = "读不出来"), null, 2))

        val log = GitLogPayload(
            project = "atlas", ok = true, branch = "main",
            branches = listOf(GitLogBranch("main", true, "aaaaaaa")),
            commits = listOf(
                GitLogCommit("aaaaaaa111", "aaaaaaa", "feat: 合并登录", "Alice", "2026-12-18T10:00:00+08:00", listOf("c", "b"), listOf("HEAD -> main")),
                GitLogCommit("bbbbbbb222", "bbbbbbb", "feat: 登录", "Bob", "2026-12-17T10:00:00+08:00", listOf("c"), listOf("feat/login")),
            ),
        )
        val fromLog = latestGitRows(p, log, 2)
        assertEquals("aaaaaaa", fromLog[0].hash)
        assertEquals("feat: 合并登录", fromLog[0].subject)
        assertEquals("HEAD → main", fromLog[0].refLabel, "ref 标签来自引擎 git log 输出")
    }

    @Test
    fun gitTreeLanesFollowParentageAndKeepRefKinds() {
        val log = GitLogPayload(
            project = "atlas", ok = true, branch = "main",
            branches = listOf(GitLogBranch("main", true, "a"), GitLogBranch("feat/login", false, "b")),
            commits = listOf(
                GitLogCommit("a000000", "a000000", "merge feat/login", "Alice", "2026-12-18T10:00:00+08:00", parents = listOf("c000000", "b000000"), refs = listOf("HEAD -> main", "origin/main")),
                GitLogCommit("b000000", "b000000", "feat: login", "Bob", "2026-12-17T10:00:00+08:00", parents = listOf("c000000"), refs = listOf("feat/login")),
                GitLogCommit("c000000", "c000000", "chore: init", "Bob", "2026-12-16T10:00:00+08:00", parents = emptyList(), refs = listOf("tag: v0.1.0")),
            ),
        )
        val tree = buildGitTree(log, "main")
        assertEquals(3, tree.rows.size)
        assertEquals(listOf(0, 1, 0), tree.rows.map { it.lane }, "分叉的 feature 提交在第二泳道，主线保持泳道 0")
        assertEquals(2, tree.laneCount)
        assertTrue(tree.rows[0].merge, "多父提交是合并节点")
        assertFalse(tree.rows[1].merge)
        assertEquals(listOf("main", "feat/login"), tree.branchNames)
        assertTrue(GitTreeEdge(0, 2, 0, 0) in tree.edges, "合并提交第一父边连回主线")
        assertTrue(GitTreeEdge(0, 1, 0, 1) in tree.edges, "合并提交第二父边连到 feature 泳道")
        assertTrue(GitTreeEdge(1, 2, 1, 0) in tree.edges, "feature 汇回主线")
        assertEquals(listOf(GitRefKind.CURRENT, GitRefKind.REMOTE), tree.rows[0].refs.map { it.kind })
        assertEquals("HEAD → main", tree.rows[0].refs[0].label)
        assertEquals(GitRefKind.TAG, tree.rows[2].refs.single().kind)
        assertEquals("tag v0.1.0", tree.rows[2].refs.single().label)
        assertEquals(GitRefKind.BRANCH, tree.rows[1].refs.single().kind)

        val empty = buildGitTree(GitLogPayload(project = "atlas", ok = true, branches = listOf(GitLogBranch("main", true, "?"))), "main")
        assertEquals(emptyList(), empty.rows)
        assertEquals(listOf("main"), empty.branchNames)
    }

    @Test
    fun canvasSceneRespectsPerPanelSpansAndClamps() {
        // 不传跨度时 = 画板 + 连线间隙 26 + 标准面板
        val firstX = CANVAS_W + CANVAS_WIRE_GAP
        assertEquals(firstX + CANVAS_CHILD_W, canvasScene(1).width)
        assertEquals(CANVAS_W + CANVAS_WIRE_GAP + CANVAS_CHILD_W * 2f + CANVAS_PANEL_GAP, canvasScene(2).width)
        // 自定义跨度：子面板矩形/场景宽高都随跨度走
        val custom = canvasScene(2, listOf(CanvasPanelSpan(560f, 720f), CanvasPanelSpan(400f, 500f)))
        assertEquals(
            listOf(CanvasRect(firstX, 32f, 560f, 720f), CanvasRect(firstX + 560f + CANVAS_PANEL_GAP, 32f, 400f, 500f)),
            custom.children,
        )
        assertEquals(firstX + 560f + CANVAS_PANEL_GAP + 400f, custom.width)
        // 面板 720 比画板 820 矮：场景高度仍以画板高为准（矮面板不缩场景）
        assertEquals(CANVAS_OPEN_H, custom.height)
        // 钳制：过小面板夹到下限
        val clamped = canvasScene(1, listOf(CanvasPanelSpan(200f, 300f)))
        assertEquals(CanvasRect(firstX, 32f, CANVAS_CHILD_MIN_W, CANVAS_CHILD_MIN_H), clamped.child)
        assertEquals(CANVAS_OPEN_H, clamped.height)
        assertEquals(firstX + CANVAS_CHILD_MIN_W, clamped.width)
        assertEquals(CANVAS_CHILD_MIN_W to CANVAS_CHILD_MAX_H, canvasPanelSizeClamp(1f, 99999f))
        assertEquals(CANVAS_CHILD_MAX_W to CANVAS_CHILD_MIN_H, canvasPanelSizeClamp(99999f, 1f))
        // 文档面板默认「最大适配」尺寸，其余面板默认标准尺寸
        val doc = canvasPanelDefaultSize(true)
        assertEquals(CANVAS_DOC_CHILD_W, doc.width)
        assertEquals(CANVAS_DOC_CHILD_H, doc.height)
        val std = canvasPanelDefaultSize(false)
        assertEquals(CANVAS_CHILD_W, std.width)
        assertEquals(CANVAS_H, std.height)
    }

    @Test
    fun wireAndGeometryFollowPanelSpans() {
        val spans = listOf(CanvasPanelSpan(560f, 720f), CanvasPanelSpan(400f, 500f))
        val scene = canvasScene(2, spans)
        val doc = CanvasRect(300f, 300f, 200f, 60f)
        val wire = canvasWire(doc, CanvasSourceZone.RIGHT, panelIndex = 1, panelSpans = spans)
        assertEquals(scene.children[1].x, wire.end.x, 0.001f, "第二个面板端口随自定义跨度移动")
        assertEquals(scene.children[1].y + CANVAS_CHILD_ANCHOR_Y, wire.end.y, 0.001f)
        val g = sceneGeometry(1440f, 900f, 1f, 0f, 0f, 2, spans)
        assertEquals(scene.width * g.scale, g.contentW, 0.01f)
        // 适配有可读下限：这么宽的场景不再被缩进视口（那会把字缩糊），而是停在 0.85 靠平移；
        // 放得下的场景仍然完整居中在视口里
        assertEquals(SCENE_READABLE_MIN_SCALE, g.scale, 0.001f, "大跨度场景的适配停在可读下限")
        assertTrue(g.offsetX < 0f, "超出视口的部分靠平移，场景左缘允许出视口")
        val fits = sceneGeometry(1440f, 900f, 1f, 0f, 0f, 1, listOf(CanvasPanelSpan()))
        assertTrue(fits.offsetX >= 0f && fits.offsetY >= 0f, "放得下的场景应完整落在视口内")
        val zoom = sceneZoomAtPoint(1440f, 900f, 1f, 0f, 0f, 1.1f, Offset(700f, 450f), 2, spans)
        assertTrue(zoom.first > 1f, "以指针为锚的缩放应随跨度生效")
    }

    @Test
    fun operationFooterKeepsBreathingRoomAboveTheCardEdge() {
        val layout = canvasLayout(hasAgents = false)
        val ops = layout.getValue(CanvasObjectId.OPS)
        val footer = opsFooterRect(layout)
        val mini = gitMiniRect(layout)
        val bottomGap = ops.y + ops.h - (footer.y + footer.h)
        assertTrue(bottomGap >= 16f, "操作记录底栏文字离卡片底边至少 16dp（实测 $bottomGap）")
        assertTrue(mini.y + mini.h <= footer.y, "Git 小栏目不得压到底栏：mini=${mini.y + mini.h} footer=${footer.y}")
        assertTrue(footer.y - (mini.y + mini.h) >= 4f, "小栏目与底栏之间保留间距")
        val rows = (0 until OPS_VISIBLE_ROWS).map { opRowRect(layout, it) }
        assertTrue(rows.last().y + rows.last().h < mini.y, "$OPS_VISIBLE_ROWS 行操作仍完整落在小栏目上方")
        // 两行 footer 文本都落在同一条基线带里（高度 16，垂直居中）
        assertEquals(OPS_FOOT_H, footer.h)
    }

    @Test
    fun gitMiniKeepsTwelveDpHeaderInsetWhileSevenRowsStayVisible() {
        val layout = canvasLayout(hasAgents = true)
        val ops = layout.getValue(CanvasObjectId.OPS)
        val mini = gitMiniRect(layout)
        // 栏目标题行 18 = 文字实际 17：首行提交从 内框 12 + 标题行 18 + 间距 2 开始，标题到小栏目顶边 ≥ 12
        assertEquals(CANVAS_INNER_INSET + GIT_MINI_HEAD_H + 2f, gitLatestRowRect(layout, 0).y - mini.y, 0.001f, "首行提交应从 12 + 标题行 18 + 间距 2 开始")
        assertEquals(GIT_MINI_H, 92f, "Git 小栏目应为 92 高（描边 1 + 上 12 + 标题 18 + 2 + 两行 44 + 下 14 + 描边 1）")
        // 7 行操作（每行 60 = 两行文字 34 + 内框留白 12×2 取整）完整可见、不压小栏目
        val rowsBottom = ops.y + OPS_ROWS_START + OPS_VISIBLE_ROWS * (opRowRect(layout, 0).h + 4f) - 4f
        assertTrue(rowsBottom + OPS_ROWS_BOTTOM_GAP <= mini.y + 0.001f, "$OPS_VISIBLE_ROWS 行操作行应完整落在小栏目上方：rowsBottom=$rowsBottom mini=${mini.y}")
        assertEquals(CANVAS_INNER_INSET, gitLatestRowRect(layout, 0).x - mini.x, 0.001f, "提交行与小栏目左右各留 12")
        assertEquals(CANVAS_INNER_INSET, mini.x + mini.w - (gitLatestRowRect(layout, 0).let { it.x + it.w }), 0.001f)
        // 操作记录标题行上内边距 = 外框留白 24：胶囊离卡片顶边 ≥ 24
        assertTrue(gitPillRect(layout).y - ops.y >= CANVAS_FRAME_INSET, "Git 胶囊离卡片顶边至少 24：${gitPillRect(layout).y - ops.y}")
    }

    @Test
    fun rowHeightsLeaveTheInnerInsetAroundRealTextHeight() {
        // 行高 = 文字实排高度 + 内框留白 12×2，再取 4 的倍数。12sp 的字在这套字体里实排 17dp（行高写 15 压不过
        // 字体自然行高，探针实测）——按标称行高 15 算出来的 54 / 40 落到真实只剩 10 / 11.5dp，这就是用户实拍里的贴边。
        val singleLine = 17f
        val twoLines = 34f
        listOf("操作行" to OPS_ROW_H, "文档行" to DOC_ROW_H).forEach { (name, h) ->
            val text = if (name == "操作行") twoLines else singleLine
            assertTrue((h - text) / 2f >= CANVAS_INNER_INSET, "$name 高 $h：$text 高的文字上下各只剩 ${(h - text) / 2f}dp")
            assertEquals(0f, h % 4f, "$name 高应是 4 的倍数：$h")
        }
        // 画板高正好装下 7 行操作：行区 = 7 × 60 + 6 × 4 = 444，第 8 行一行都露不出来。
        // 纯函数不扣卡片上下各 1dp 的描边，所以量出来的行区比视图里的多 2：真实行区 = 下面这个数 − 2。
        val ops = canvasLayout().getValue(CanvasObjectId.OPS)
        val rowsArea = gitMiniRect(canvasLayout()).let { it.y - (ops.y + OPS_ROWS_START) } - OPS_ROWS_BOTTOM_GAP
        val seven = OPS_VISIBLE_ROWS * OPS_ROW_H + (OPS_VISIBLE_ROWS - 1) * 4f
        assertTrue(rowsArea - 2f >= seven, "行区放不下 $OPS_VISIBLE_ROWS 行：${rowsArea - 2f} < $seven")
        // 第 8 行的顶边最多落在行区底边上（一行像素都不露）
        assertTrue(rowsArea - 2f <= seven + 4f + 0.001f, "行区多到能露出第 ${OPS_VISIBLE_ROWS + 1} 行：${rowsArea - 2f} > ${seven + 4f}")
    }

    @Test
    fun sheetScaleGrowsSceneMovesChildrenAndWiresProportionally() {
        // 关闭面板：世界 = 画板按倍率等比放大
        val closed = canvasScene(0, sheetScale = 1.5f)
        assertEquals(CanvasRect(0f, 0f, CANVAS_W * 1.5f, CANVAS_H * 1.5f), closed.sheet)
        assertEquals(CANVAS_W * 1.5f, closed.width)
        assertEquals(CANVAS_H * 1.5f, closed.height)
        assertEquals(1.5f, closed.sheetScale, 0.001f)
        // 钳制：再小不到 0.6（595×492），再大不过 2（1984×1640）
        assertEquals(CANVAS_W * 0.6f, canvasScene(0, sheetScale = 0.1f).sheet.w)
        assertEquals(CANVAS_H * 0.6f, canvasScene(0, sheetScale = 0.1f).sheet.h)
        assertEquals(CANVAS_W * 2f, canvasScene(0, sheetScale = 9f).sheet.w)
        assertEquals(CANVAS_H * 2f, canvasScene(0, sheetScale = 9f).sheet.h)
        // 展开面板：子组件从放大后的画板右缘 + 26 起排，场景高度取画板与面板的大者
        val open = canvasScene(1, sheetScale = 1.5f)
        assertEquals(CanvasRect(0f, 32f, CANVAS_W * 1.5f, CANVAS_H * 1.5f), open.sheet)
        assertEquals(CanvasRect(CANVAS_W * 1.5f + CANVAS_WIRE_GAP, 32f, CANVAS_CHILD_W, CANVAS_H), open.child)
        assertEquals(32f + CANVAS_H * 1.5f + 8f, open.height, 0.001f)
        // 活动连线：来源端口按倍率换算，仍落在同一张卡片上
        val layout = canvasLayout(true)
        val doc = docRowRect(layout, 0)
        val wire = canvasWire(doc, CanvasSourceZone.RIGHT, sheetScale = 1.5f)
        assertEquals((doc.x + doc.w) * 1.5f, wire.start.x, 0.001f)
        assertEquals(32f + (doc.y + doc.h / 2f) * 1.5f, wire.start.y, 0.001f)
        assertEquals(open.child!!.x, wire.end.x, 0.001f)
        val left = canvasWire(briefLinkRect(layout), CanvasSourceZone.LEFT, sheetScale = 1.5f)
        assertEquals(286f * 1.5f, left.points[1].x, 0.001f, "左列走廊随画板等比外移")
        // 场景几何跟着走：放大后画板屏幕宽度 = 992 × 倍率 × 场景缩放
        val g = sceneGeometry(1600f, 900f, 1f, 0f, 0f, 0, sheetScale = 1.5f)
        assertEquals(CANVAS_W * 1.5f * g.scale, g.contentW, 0.01f)
    }

    @Test
    fun sheetScaleFromDragLocksAspectRatioOnTheDominantAxis() {
        // 拖右缘：只有宽在变 → 按宽定倍率（高被 CANVAS_W:CANVAS_H 锁死）
        assertEquals(1.1f, canvasSheetScaleFromDrag(CANVAS_W * 1.1f, CANVAS_H, 1f), 0.001f)
        // 拖底缘：只有高在变 → 按高定倍率
        assertEquals(1.1f, canvasSheetScaleFromDrag(CANVAS_W, CANVAS_H * 1.1f, 1f), 0.001f)
        // 拖角点：两向同比例 → 取宽；宽不动只有高动 → 取高
        assertEquals(1.1f, canvasSheetScaleFromDrag(CANVAS_W * 1.1f, CANVAS_H * 1.1f, 1f), 0.001f)
        assertEquals(1.2f, canvasSheetScaleFromDrag(CANVAS_W, CANVAS_H * 1.2f, 1f), 0.001f)
        // 钳制到 [0.6, 2]
        assertEquals(2f, canvasSheetScaleFromDrag(4000f, 3000f, 1f), 0.001f)
        assertEquals(0.6f, canvasSheetScaleFromDrag(-500f, -400f, 1f), 0.001f)
        // 没有位移 → 倍率不变
        assertEquals(1.3f, canvasSheetScaleFromDrag(CANVAS_W * 1.3f, CANVAS_H * 1.3f, 1.3f), 0.001f)
    }

    @Test
    fun fitNeverShrinksBelowReadableMinimum() {
        // 用户实拍：四扇窗时适配把画布缩到 60%，12sp 的字只剩 7px，看什么都是糊的。
        val spans = listOf(CanvasPanelSpan(560f, 720f), CanvasPanelSpan(), CanvasPanelSpan(), CanvasPanelSpan())
        val wide = sceneScale(1392f, 816f, 1f, 4, spans)
        assertEquals(SCENE_READABLE_MIN_SCALE, wide, 0.001f, "场景再宽，适配也只缩到可读下限")
        // 下限不是固定值：大视口照常按内容适配，最高 1.15 封顶
        val scene = canvasScene(4, spans)
        assertEquals(min(3000f / scene.width, 2000f / scene.height) * 0.895f, sceneScale(3000f, 2000f, 1f, 4, spans), 0.001f)
        assertEquals(1.15f, sceneScale(5000f, 4000f, 1f, 4, spans), 0.001f)
        // 手动缩小不受限（滚轮 / 减号是用户自己的选择）
        assertTrue(sceneScale(1392f, 816f, 0.5f, 1, spans) < SCENE_READABLE_MIN_SCALE)
    }

    @Test
    fun panToShowRectKeepsBoardWhenTogetherTheyFitElseShowsThePanelAlone() {
        val spans = listOf(CanvasPanelSpan(560f, 720f))
        val scene = canvasScene(1, spans)
        val panel = scene.child!!
        val scale = 0.85f
        // 不带上下文：面板放得下 → 居中
        val pan = scenePanToShowRect(1392f, 816f, scale, scene.width, scene.height, panel)
        val g = sceneGeometryAtScale(1392f, 816f, scale, pan.x, pan.y, 1, spans)
        val left = g.offsetX + panel.x * scale
        assertEquals((1392f - panel.w * scale) / 2f, left, 0.5f, "放得下的面板定位后应居中")
        // 带主画板：画板 + 面板一起放得下 → 整段可见（点完画板上的元素，画板还在眼前）
        val pan2 = scenePanToShowRect(1392f, 816f, scale, scene.width, scene.height, panel, context = scene.sheet)
        val g2 = sceneGeometryAtScale(1392f, 816f, scale, pan2.x, pan2.y, 1, spans)
        val boardLeft = g2.offsetX + scene.sheet.x * scale
        val panelRight = g2.offsetX + (panel.x + panel.w) * scale
        assertTrue(boardLeft >= -0.5f && panelRight <= 1392.5f, "画板与面板都应完整在视口里：board=$boardLeft panelRight=$panelRight")
        assertEquals((1392f - (scene.sheet union panel).w * scale) / 2f, boardLeft, 0.5f, "整段放得下时居中（没给边距）")
        // 窄视口：画板 + 面板放不下 → 只保证面板完整可见
        val pan3 = scenePanToShowRect(800f, 816f, scale, scene.width, scene.height, panel, context = scene.sheet)
        val g3 = sceneGeometryAtScale(800f, 816f, scale, pan3.x, pan3.y, 1, spans)
        val l3 = g3.offsetX + panel.x * scale
        assertTrue(l3 >= -0.5f && l3 + panel.w * scale <= 800.5f, "窄视口下面板仍应完整可见：left=$l3 right=${l3 + panel.w * scale}")
        // 第二扇窄面板（前面隔着一扇宽面板）在宽视口里也能被完整定位到
        val two = canvasScene(2, listOf(CanvasPanelSpan(560f, 720f), CanvasPanelSpan()))
        val second = two.children[1]
        val pan4 = scenePanToShowRect(1392f, 816f, scale, two.width, two.height, second, 16f, context = two.sheet)
        val g4 = sceneGeometryAtScale(1392f, 816f, scale, pan4.x, pan4.y, 2, listOf(CanvasPanelSpan(560f, 720f), CanvasPanelSpan()))
        val l4 = g4.offsetX + second.x * scale
        assertTrue(l4 >= -0.5f && l4 + second.w * scale <= 1392.5f, "被定位的第二扇窗应完整可见：left=$l4 right=${l4 + second.w * scale}")
    }

    @Test
    fun geometryForRectFillsViewportWithMarginAndCenters() {
        val rect = CanvasRect(0f, 32f, CANVAS_W, CANVAS_H)
        val g = sceneGeometryForRect(1392f, 816f, rect, marginPx = 16f, maxScale = 1.5f)
        // 高度先到边：(816 - 32) / 820 = 0.956 < 1.5 封顶
        assertEquals((816f - 32f) / CANVAS_H, g.scale, 0.001f)
        assertEquals((1392f - CANVAS_W * g.scale) / 2f, g.offsetX, 0.01f, "放大后左右居中")
        assertEquals((816f - CANVAS_H * g.scale) / 2f - 32f * g.scale, g.offsetY, 0.01f, "上下居中（矩形自身在场景里有 y 偏移）")
        // 封顶：大视口里最多 1.5 倍
        assertEquals(1.5f, sceneGeometryForRect(4000f, 3000f, rect, 16f, 1.5f).scale, 0.001f)
    }

    @Test
    fun docPanelKeyIsPerFileSoDocsOpenOneWindowEach() {
        val a = ActiveChild(CanvasChildKind.DOC, CanvasChildSource.DOC_ROW, "s", CanvasRect(0f, 0f, 1f, 1f), sourceKey = "README.md", doc = "README.md")
        val b = ActiveChild(CanvasChildKind.DOC, CanvasChildSource.DOC_ROW, "s", CanvasRect(0f, 0f, 1f, 1f), sourceKey = "AGENTS.md", doc = "AGENTS.md")
        assertTrue(a.panelKey != b.panelKey, "两份文档是两扇窗，键必须不同：${a.panelKey} vs ${b.panelKey}")
        assertEquals(a.panelKey, a.copy(source = CanvasChildSource.OP_ROW, sourceLabel = "别的来源").panelKey, "同一份文档从别的入口点，仍是同一扇窗（点击 = 定位）")
        // 其余类型不变
        assertEquals("git", ActiveChild(CanvasChildKind.GIT, CanvasChildSource.GIT_PILL, "s", CanvasRect(0f, 0f, 1f, 1f)).panelKey)
    }

    @Test
    fun absoluteScaleKeepsPanelScreenSizeGrowingOneToOne() {
        // 复现「原地颤动」：走按内容适配的 sceneGeometry 时，面板跨度变大 → 适配比例同比变小，
        // 屏幕上的面板宽度只按占比缓慢变化（拖 200dp 屏幕只长几十像素）。
        val vpW = 1600f
        val vpH = 900f
        val small = canvasScene(1, listOf(CanvasPanelSpan(560f, 720f)))
        val big = canvasScene(1, listOf(CanvasPanelSpan(760f, 720f)))
        val fitSmall = sceneGeometry(vpW, vpH, 1f, 0f, 0f, 1, listOf(CanvasPanelSpan(560f, 720f)))
        val fitBig = sceneGeometry(vpW, vpH, 1f, 0f, 0f, 1, listOf(CanvasPanelSpan(760f, 720f)))
        val fitGrowPx = 760f * fitBig.scale - 560f * fitSmall.scale
        // 1600×900 里：560 面板的场景适配到 0.91，760 面板的场景撞上可读下限停在 0.85——拖 200dp 屏幕只长 138px
        assertTrue(fitGrowPx < 160f, "适配缩放下拖 200dp 面板屏幕增量被适配吃掉（实测 $fitGrowPx px）——这就是原地颤动")
        // 锁定绝对缩放后：屏幕增量 = 跨度增量 × scale，1:1 跟手
        val lock = fitSmall.scale
        val lockedSmall = sceneGeometryAtScale(vpW, vpH, lock, 0f, 0f, 1, listOf(CanvasPanelSpan(560f, 720f)))
        val lockedBig = sceneGeometryAtScale(vpW, vpH, lock, 0f, 0f, 1, listOf(CanvasPanelSpan(760f, 720f)))
        assertEquals(lock, lockedBig.scale, 0.0001f, "拖拽期间缩放必须锁死")
        assertEquals(200f * lock, 760f * lockedBig.scale - 560f * lockedSmall.scale, 0.01f)
        assertEquals((big.width - small.width) * lock, lockedBig.contentW - lockedSmall.contentW, 0.01f)

        // 左上角钉在起拖位置：拖拽前后画板左上角屏幕坐标不变（面板只朝右/下长）
        val anchor = Offset(lockedSmall.offsetX, lockedSmall.offsetY)
        val panBig = scenePanForOffset(vpW, vpH, lock, anchor.x, anchor.y, 1, listOf(CanvasPanelSpan(760f, 720f)))
        val anchoredBig = sceneGeometryAtScale(vpW, vpH, lock, panBig.x, panBig.y, 1, listOf(CanvasPanelSpan(760f, 720f)))
        assertEquals(anchor.x, anchoredBig.offsetX, 0.01f)
        assertEquals(anchor.y, anchoredBig.offsetY, 0.01f)

        // 锁定缩放下以指针为锚缩放：锚点处的场景坐标前后不动
        val anchorPt = Offset(700f, 450f)
        val before = sceneGeometryAtScale(vpW, vpH, lock, panBig.x, panBig.y, 1, listOf(CanvasPanelSpan(760f, 720f)))
        val (newScale, newPan) = sceneZoomAtScale(vpW, vpH, lock, panBig.x, panBig.y, 1.25f, anchorPt, 1, listOf(CanvasPanelSpan(760f, 720f)))
        val after = sceneGeometryAtScale(vpW, vpH, newScale, newPan.x, newPan.y, 1, listOf(CanvasPanelSpan(760f, 720f)))
        val cxBefore = (anchorPt.x - before.offsetX) / before.scale
        val cyBefore = (anchorPt.y - before.offsetY) / before.scale
        val cxAfter = (anchorPt.x - after.offsetX) / after.scale
        val cyAfter = (anchorPt.y - after.offsetY) / after.scale
        assertEquals(cxBefore, cxAfter, 0.5f)
        assertEquals(cyBefore, cyAfter, 0.5f)
        assertTrue(newScale > lock)
    }

    @Test
    fun docSyncStateTagKeysSeparateMissingEmptyAndUnreadable() {
        assertEquals("cmp.d4.canvas.doc.emptyTag", docSyncStateTagKey(DocSyncState.EMPTY))
        assertEquals("cmp.d4.canvas.doc.unreadableTag", docSyncStateTagKey(DocSyncState.UNREADABLE))
        assertEquals("cmp.d4.canvas.docMissing", docSyncStateTagKey(DocSyncState.MISSING))
        assertEquals(null, docSyncStateTagKey(DocSyncState.UNKNOWN))
    }

    @Test
    fun branchHeadSnapshotOnlyShowsFactsWithoutTreeLines() {
        val snap = branchHeadSnapshot(project())
        assertEquals(2, snap.size)
        assertEquals("1111111", snap[0].short)
        assertEquals(GitRefKind.CURRENT, snap[0].refs.single().kind)
        assertTrue(snap.all { it.merge.not() })
        assertEquals(emptyList(), branchHeadSnapshot(project().copy(error = "读不出来")))
    }

    // ── 项目说明事实 ──

    @Test
    fun briefFactsSummarizeOnlyDisclosedFacts() {
        val p = project()
        val docsPayload = DocsPayload("atlas", docs = listOf(DocContent("atlas", "README.md", "# hi")))
        val rows = canvasOperationRows("atlas", p, emptyList(), null, null, null)
        val facts = canvasBriefFacts(p, docsPayload, rows, null)
        assertEquals(3, facts.docsManaged)
        assertEquals(2, facts.docsCurrent)
        assertEquals(1, facts.docsMissing)
        assertEquals(rows.size, facts.opCount)
        assertEquals(rows.count { it.kind == CanvasOpKind.AI }, facts.aiCount)
        assertEquals(rows.count { it.kind == CanvasOpKind.GIT }, facts.gitCount)
        assertNotNull(facts.latestCommit)
        assertEquals(66, facts.coverage)
    }

    // ── Agent 子组件的执行日志：执行中铺开、结束即收拢（用户：「执行的时候把 agent 的完整执行日志显示出来，执行完成再收拢」）──

    private fun logEntry(id: Long, op: String) =
        AiLogEntry(id = id, operationId = op, kind = AiOperationKind.AGENT, scope = "gameflow", status = AiOperationStatus.RUNNING, timestamp = id, title = "PROGRESS", message = "m$id")

    @Test
    fun agentLogIsLiveWhileRunningAndFoldsOnceDone() {
        assertEquals(AgentLogMode.LIVE, agentLogMode(active = true))
        assertEquals(AgentLogMode.LIVE, agentLogMode(active = true, userOpen = false), "执行中用户点过也不收：执行时看日志是这块面板的本职")
        assertEquals(AgentLogMode.COLLAPSED, agentLogMode(active = false), "结束后默认收拢")
        assertEquals(AgentLogMode.COLLAPSED, agentLogMode(active = false, userOpen = false))
        assertEquals(AgentLogMode.EXPANDED, agentLogMode(active = false, userOpen = true), "结束后用户点开才展开")
    }

    @Test
    fun agentRunLogKeepsOnlyThatOperationInTimeOrder() {
        val entries = listOf(logEntry(3, "ai-2"), logEntry(2, "ai-1"), logEntry(1, "ai-1"), logEntry(4, "ai-3"))
        assertEquals(listOf(1L, 2L), agentRunLog(entries, "ai-1").map { it.id }, "只取这次执行、按时间正序")
        assertTrue(agentRunLog(entries, null).isEmpty(), "没有 run id（合成卡）= 没有日志")
        assertTrue(agentRunLog(entries, "ai-9").isEmpty())
        assertEquals("12:05:09", clockLabelSeconds(Instant.parse("2026-12-31T04:05:09Z").toEpochMilli(), ZoneId.of("Asia/Shanghai")), "日志行的时间到秒")
    }

    // ── 失败态的重试区（用户：「git 操作失败了，可以给一个重试区间，毕竟很多时候是真的网络不好」）──

    @Test
    fun failedUpdatesAndGitOpsGetARetryThatReplaysTheSameCommand() {
        assertEquals(CanvasRetry.Update(deep = true), canvasRunRetry(AiOperationKind.DEEP_UPDATE, AiOperationStatus.FAILED))
        assertNull(canvasRunRetry(AiOperationKind.DEEP_UPDATE, AiOperationStatus.SUCCEEDED), "成功的没有重试")
        assertNull(canvasRunRetry(AiOperationKind.DEEP_UPDATE, AiOperationStatus.CANCELLED), "用户自己停的不劝重试")
        assertNull(canvasRunRetry(AiOperationKind.AGENT, AiOperationStatus.FAILED), "项目说明的失败不走更新重试")
        assertEquals(CanvasRetry.Git("pull"), canvasGitRetry(CanvasGitFeedback("pull", "gameflow", false, "fatal: unable to access 'https://github.com/'")))
        val commit = CanvasGitFeedback("commit", "gameflow", false, "rejected", message = "docs: x", paths = listOf("a.md", "b.md"))
        assertEquals(CanvasRetry.Git("commit"), canvasGitRetry(commit), "提交失败可重放：信息与勾选集都在回执里")
        assertEquals(listOf("a.md", "b.md"), commit.paths)
        assertNull(canvasGitRetry(commit.copy(ok = true)), "成功的没有重试")
        assertNull(canvasGitRetry(commit.copy(message = " ")), "提交没有信息可重放的就没有重试（被客户端拦下的那种）")
        assertNull(canvasGitRetry(null))
        assertEquals("重试深更新", canvasRetryLabel(CanvasRetry.Update(deep = true)))
        assertEquals("重试浅更新", canvasRetryLabel(CanvasRetry.Update(deep = false)))
        assertEquals("重试 拉取", canvasRetryLabel(CanvasRetry.Git("pull")), "git 操作的重试用词表里的动词，不是裸 op")
        assertEquals("拉取", gitOpWord("pull"))
        assertEquals("rebase", gitOpWord("rebase"), "词表里没有的 op 原样显示")
    }

    @Test
    fun failedReceiptExplainsWhyAndTheDetailFollowsTheLatestReceipt() {
        val p = project().copy(branches = emptyList(), journal = emptyList())
        val failed = UpdateReceipt(ok = false, mode = "shallow", projectId = "p_atlas", project = "atlas", at = "2026-12-31T10:00:00+08:00",
            pull = PullReceipt(attempted = true, ok = false, output = "git pull --ff-only 失败：Could not resolve host: github.com"))
        val row = canvasOperationRows("atlas", p, emptyList(), null, failed, null).single { it.id.startsWith("receipt-") }
        val reason = row.detail.single { it.key == "原因" }
        assertEquals("git pull --ff-only 失败：Could not resolve host: github.com", reason.value, "操作详情要把引擎写的原因摆出来（「失败要说清是哪一种」）")
        assertEquals(reason.value, updateFailureReason(failed))
        assertEquals("引擎没有说明原因", updateFailureReason(failed.copy(pull = null)), "引擎没写就说没写，不编")
        assertEquals("引擎没有说明原因", updateFailureReason(failed.copy(pull = PullReceipt(ok = false, output = "  "))))
        val ok = UpdateReceipt(ok = true, mode = "deep", projectId = "p_atlas", project = "atlas", at = "2026-12-31T10:01:00+08:00")
        assertTrue(canvasOperationRows("atlas", p, emptyList(), null, ok, null).single { it.id.startsWith("receipt-") }.detail.none { it.key == "原因" }, "成功的回执没有「原因」字段")
        // 重试换了一份新回执：从旧回执行点开的详情跟着新回执走，不变「空」
        val rows = canvasOperationRows("atlas", p, emptyList(), null, ok, null)
        assertSame(rows.single { it.id.startsWith("receipt-") }, resolveDetailRow(rows, "receipt-${failed.at}"))
        assertEquals("receipt-${ok.at}", resolveDetailRow(rows, "receipt-${ok.at}")?.id)
        assertNull(resolveDetailRow(rows, "journal-j9"), "不是从回执点开的不乱跟")
    }

    @Test
    fun logDurationReadsNaturally() {
        assertEquals("842 ms", durationLabel(842))
        assertEquals("1.0 s", durationLabel(1000))
        assertEquals("12.3 s", durationLabel(12345))
    }

    @Test
    fun failedReceiptRowsCarryTheirRetryAndSuccessfulOnesDoNot() {
        val p = project().copy(branches = emptyList(), journal = emptyList())
        val failedShallow = UpdateReceipt(ok = false, mode = "shallow", projectId = "p_atlas", project = "atlas", at = "2026-12-31T10:00:00+08:00")
        val failedDeep = UpdateReceipt(ok = false, mode = "deep", projectId = "p_atlas", project = "atlas", at = "2026-12-31T10:00:00+08:00")
        val okDeep = UpdateReceipt(ok = true, mode = "deep", projectId = "p_atlas", project = "atlas", at = "2026-12-31T10:00:00+08:00")
        fun receiptRow(r: UpdateReceipt) = canvasOperationRows("atlas", p, emptyList(), null, r, null).single { it.id.startsWith("receipt-") }
        assertEquals(CanvasRetry.Update(deep = false), receiptRow(failedShallow).retry, "浅更新失败 → 重试浅更新")
        assertEquals(CanvasRetry.Update(deep = true), receiptRow(failedDeep).retry, "深更新失败 → 重试深更新")
        assertNull(receiptRow(okDeep).retry, "成功的回执没有重试")
        val fb = CanvasGitFeedback("push", "atlas", false, "Could not resolve host: github.com", at = 1_700_000_000_000L)
        val gitRow = canvasOperationRows("atlas", p, emptyList(), null, null, fb).single { it.kind == CanvasOpKind.GIT }
        assertEquals(CanvasRetry.Git("push"), gitRow.retry, "失败的 git 回执行也带着重试（目标面板是 Git 面板）")
    }

    @Test
    fun retryHintOnlyChangesItsWordingOnNetworkLookingFailures() {
        assertTrue(failureLooksLikeNetwork("致命错误：无法访问 'https://github.com/x/y.git/'：Error in the HTTP2 framing layer"))
        assertTrue(failureLooksLikeNetwork("fatal: unable to access 'https://github.com/': Could not resolve host: github.com"))
        assertTrue(failureLooksLikeNetwork("ERROR: Could not read from remote repository."), "git 的大写原话也认")
        assertTrue(failureLooksLikeNetwork("git pull --ff-only 失败；fatal: SSL certificate problem"))
        assertFalse(failureLooksLikeNetwork("CONFLICT (content): Merge conflict in README.md"), "冲突不是网络问题，提示语不能乱说")
        assertFalse(failureLooksLikeNetwork("nothing to commit, working tree clean"))
        assertFalse(failureLooksLikeNetwork(""), "没有原因也不乱猜")
        val net = retryHint("Could not resolve host: github.com")
        val plain = retryHint("Merge conflict in README.md")
        assertTrue(net != plain && "网络" in net && "网络" !in plain, "像网络问题才说网络：$net / $plain")
        // 失败文案 = ERROR 事件 + 结束消息：深更新把 git 的原话写进结束消息，工具输出不算
        val log = listOf(
            logEntry(1, "ai-1").copy(event = AiEventKind.TOOL_FINISHED.name, message = "README 提到 SSL 证书怎么配"),
            logEntry(2, "ai-1").copy(event = AiEventKind.FINISHED.name, message = "规则同步也失败：git pull --ff-only 失败；致命错误：无法访问 'https://github.com/'"),
        )
        assertEquals("规则同步也失败：git pull --ff-only 失败；致命错误：无法访问 'https://github.com/'", canvasFailureText(log.last().message, log))
        assertTrue(failureLooksLikeNetwork(canvasFailureText(log.last().message, log)), "结束消息里的网络原话要认")
        val onlyTool = listOf(logEntry(1, "ai-1").copy(event = AiEventKind.TOOL_FINISHED.name, message = "README 提到 SSL 证书怎么配"))
        assertEquals("", canvasFailureText("", onlyTool), "工具输出不进失败文案：README 里一个 ssl 不该让提示语说网络")
        assertFalse(failureLooksLikeNetwork(canvasFailureText("", onlyTool)))
    }
}
