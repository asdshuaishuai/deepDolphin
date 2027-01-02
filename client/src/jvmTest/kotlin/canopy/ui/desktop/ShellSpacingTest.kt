// ShellSpacingTest.kt —— 留白纪律铺到整个外壳：综合预览 / 里程碑 / 顶栏侧栏内容条 / 偏好各页 / 命令面板 / 各类单与确认框。
//
// 【为什么要有它】画布那一批（DesktopCanvasUiTest.textKeepsItsDistanceFromEdges）只收了画布；用户说的是「所有贴边文字」。
// 外壳各页用同一把尺（EdgeAudit）：假引擎回引擎仓契约测试用的同一份 fixture（status / dashboard / milestones…），
// 整棵树逐个文字量。可选 CANOPY_SHELL_CAPTURE=<目录> 离屏留图（注意：本环境的离屏截图会把过期图层叠印出来，
// 量的是语义树，不受影响；真窗口实拍另归档）。
// 【数据纪律】fixture 不改字段、不合成；引擎缺席时这些页面本来就是空态，量不到东西。

package canopy.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.runDesktopComposeUiTest
import canopy.engine.MilestoneList
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import canopy.ui.ConfirmHost
import canopy.ui.D4EdgeKey
import canopy.ui.D4Edge
import canopy.ui.DirectoryPickerDialog
import canopy.ui.FluentShapes
import canopy.ui.FluentTypography
import canopy.ui.L10n
import canopy.ui.QuickViewDialog
import canopy.ui.Skins
import canopy.ui.Space
import canopy.ui.askMilestoneConfirm
import canopy.ui.bulkConfirmTitle
import canopy.ui.fluentColorScheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ShellSpacingTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    /** 假引擎：按命令名回引擎仓契约 fixture（src/jvmTest/resources/fixtures），不碰真实仓库与配置。 */
    private fun fixtureEngine(): File {
        val fixtures = File("src/jvmTest/resources/fixtures").absoluteFile
        val f = File.createTempFile("canopy-shell-fixture-engine-", ".py").apply { deleteOnExit() }
        f.writeText(
            """
            #!/usr/bin/env python3
            import sys, json, os
            args = sys.argv[1:]
            fixtures = ${'"'}${fixtures.path}${'"'}
            def emit(name):
                with open(os.path.join(fixtures, name + ".json"), encoding="utf-8") as fh:
                    print(fh.read())
            if args and args[0] == "status":
                emit("status")
            elif args and args[0] == "dashboard":
                emit("dashboard")
            elif args and args[0] == "milestone" and len(args) > 1 and args[1] == "list":
                emit("milestones")
            elif args and args[0] == "velocity":
                emit("velocity")
            elif args and args[0] == "docs":
                emit("docs")
            elif args and args[0] == "journal":
                emit("journal")
            elif args and args[0] == "git" and len(args) > 1 and args[1] == "log":
                emit("git_log")
            elif args and args[0] == "tools":
                print("[]")
            else:
                print(json.dumps({"code": "UNSUPPORTED", "message": "unsupported: " + " ".join(args)}))
                sys.exit(1)
            """.trimIndent(),
        )
        f.setExecutable(true, false)
        return f
    }

    private fun waitFor(timeoutMs: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(40)
        assertTrue(cond(), "条件在 ${timeoutMs}ms 内未满足")
    }

    private fun ComposeUiTest.settle() {
        repeat(4) {
            Thread.sleep(80)
            waitForIdle()
        }
    }

    private fun ComposeUiTest.capture(name: String) {
        val dir = System.getenv("CANOPY_SHELL_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } } ?: return
        val root = onAllNodes(isRoot(), useUnmergedTree = true)[0]
        val bitmap = root.captureToImage().asSkiaBitmap()
        val bytes = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)?.bytes ?: return
        File(dir, "$name.png").writeBytes(bytes)
    }

    private fun ComposeUiTest.hasText(text: String): Boolean =
        onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** 起整个外壳（顶栏 + 侧栏 + 内容条 + 页面），等状态与里程碑到位后交给 [block]；[extra] 挂在根上的其它弹层宿主。 */
    private fun withShell(
        initialSection: String?,
        height: Int = 1000,
        extra: @androidx.compose.runtime.Composable (AppModel) -> Unit = {},
        block: suspend ComposeUiTest.(AppModel, EdgeAudit) -> Unit,
    ) = runDesktopComposeUiTest(width = 1600, height = height) {
        val priorSkin = Skins.current
        Skins.apply(Skins.byId.getValue("fluent"))
        val model = AppModel(fixtureEngine().absolutePath)
        val audit = EdgeAudit()
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize()) {
                        DesktopV4App(model = model, initialSection = initialSection)
                        extra(model)
                    }
                }
            }
            // 与 Main.kt 同构：真窗口里启动即 refreshAll()，这里手动触发一次（AppModel 自己不在 init 里刷新）
            model.refreshAll()
            waitFor { model.status.value != null && model.milestones.value is MilestoneList }
            settle()
            block(model, audit)
        } finally {
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    /** 范围内（这些前缀的 scope）必须 0 违规；别的 scope 此时不该出现在报告里。 */
    private fun EdgeAudit.assertClean(vararg scopes: String) {
        assertTrue(audited > 0, "判据没量到任何文字")
        val mine = violations.filter { v -> scopes.any { s -> v.startsWith("$s：") || v.startsWith("$s·") } }
        assertTrue(mine.isEmpty(), "（本用例 ${mine.size} 处）\n" + mine.distinct().take(1500).joinToString("\n"))
    }

    /** 文字被省略号吃掉 = 信息丢了。KPI 卡的说明行不许截断：Aero 真窗口里「… · 2 个项目读不出来」被截成「2 个项目…」，
     *  读不出来的项目数正是不能吞的那半句（用户 2026-12-31 复审要求「注意细节」时抓到）。 */
    private fun ComposeUiTest.assertNoEllipsis(region: Rect, what: String, minTexts: Int = 8) {
        val anyText = SemanticsMatcher("hasText") { it.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true }
        val nodes = onAllNodes(anyText, useUnmergedTree = true).fetchSemanticsNodes().filter { region.contains(it.boundsInRoot.center) }
        assertTrue(nodes.size >= minTexts, "$what：区域 $region 里的文字太少（${nodes.size}），判据量了个空")
        val cut = nodes.filter { n ->
            val action = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return@filter false
            val results = mutableListOf<TextLayoutResult>()
            action(results)
            // 只认「超出最大行数」：这一版 Compose 的 didOverflowWidth 对单行文字也报 true（量过，「6」也 true），
            // 不能当截断信号；被 maxLines 吃掉的文字会先折行再被省略，didExceedMaxLines 才是真的
            results.firstOrNull()?.multiParagraph?.didExceedMaxLines == true
        }
        assertTrue(cut.isEmpty(), "$what 的文字被截断：" + cut.joinToString { n -> n.config.getOrNull(SemanticsProperties.Text)!!.joinToString(" ") { t -> t.text }.take(48) })
    }

    @Test
    fun sidebarSelectionKeepsNavLabelsInPlace() = withShell("dashboard") { _, _ ->
        val overviewLabel = onNodeWithTag("nav-overview-label", useUnmergedTree = true)
        val milestonesLabel = onNodeWithTag("nav-milestones-label", useUnmergedTree = true)
        val overviewBefore = overviewLabel.fetchSemanticsNode().boundsInRoot
        val milestonesBefore = milestonesLabel.fetchSemanticsNode().boundsInRoot
        // 导航项高 30dp（选中 / 未选中同高）
        assertEquals(30f, onNodeWithTag("nav-overview").fetchSemanticsNode().boundsInRoot.height / density.density, 0.5f)
        onNodeWithTag("nav-milestones").performClick()
        settle()
        val overviewAfter = overviewLabel.fetchSemanticsNode().boundsInRoot
        val milestonesAfter = milestonesLabel.fetchSemanticsNode().boundsInRoot
        // 原实现只在选中项前面插 2dp 指示条 + 4dp 间隔，切换页面时图标与文字整行右移 6dp。
        // 指示槽常驻后，选中 / 取消选中都不应改变标题左缘（2027-01-02「细节尺寸」）。
        assertEquals(overviewBefore.left, overviewAfter.left, 0.5f, "取消选中后导航标题左缘不能移动（指示槽常驻）")
        assertEquals(milestonesBefore.left, milestonesAfter.left, 0.5f, "选中后导航标题左缘不能移动（指示槽常驻）")
    }

    @Test
    fun overviewKeepsTextAwayFromEdges() = withShell("dashboard") { _, audit ->
        audit.audit(this, "综合预览")
        // KPI 卡那一排（1600×1000 窗口里 y≈205–325）
        assertNoEllipsis(Rect(250f, 190f, 1590f, 335f), "KPI 卡说明")
        // 顶栏 Agent 按钮里的「默认」徽标：完整落在按钮里（原来是实心片、字到边 4dp；用户 2027-01-01 圈出）
        audit.assertBadgeInsideControls(this, L10n.t("cmp.d4.agent.defaultTag"), "顶栏 Agent 按钮", minInsetDp = 6f, ownTag = true)
        // 侧栏仓库行：需要处理的仓库用与综合预览卡同一枚「需要你」标签，不再是一个点加一个写死的「1」
        val sidebar = Rect(0f, 250f, 232f * density.density, 900f * density.density)
        val anyText = SemanticsMatcher("hasText") { it.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true }
        val sidebarTexts = onAllNodes(anyText, useUnmergedTree = true).fetchSemanticsNodes().filter { sidebar.contains(it.boundsInRoot.center) }
        assertTrue(sidebarTexts.any { n -> n.config.getOrNull(SemanticsProperties.Text)!!.any { it.text == L10n.t("cmp.d4.status.needsYou") } },
            "侧栏里需要处理的仓库行应带「需要你」标签（fixture 的 atlas 有未提交改动）")
        assertFalse(sidebarTexts.any { n -> n.config.getOrNull(SemanticsProperties.Text)!!.any { it.text == "1" } }, "侧栏仓库行不该再有写死的「1」")
        // 右栏与左列对齐（用户 2027-01-01：「这个布局可以对齐一下」）。量的是外框（FRAME）容器。
        // 1000 高的窗口里夹具的三张卡（596dp）放不下，右栏走可滚分支：顶边仍与仓库卡齐，底边不在此断言（见 …WhenItFits）
        val (leftColumn, rail) = overviewColumns()
        assertEquals(leftColumn.minOf { it.top }, rail.minOf { it.top }, 1.5f, "右栏顶边应与仓库卡顶边齐：左 $leftColumn 右 $rail")
        capture("overview")
        audit.assertClean("综合预览")
    }

    /** 左列（仓库卡 + 两张图）与右栏（三张卡）的外框矩形。 */
    private fun ComposeUiTest.overviewColumns(): Pair<List<Rect>, List<Rect>> {
        val d = density.density
        val frames = onAllNodes(SemanticsMatcher("FRAME") { it.config.getOrNull(D4EdgeKey) == D4Edge.FRAME }, useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot }.filter { !it.isEmpty }
        val railLeft = (1600f - DesktopDims.OverviewRail - 26f) * d
        val rail = frames.filter { it.left >= railLeft }
        val leftColumn = frames.filter { it.right <= railLeft && it.top > 340f * d }
        assertTrue(rail.size >= 3, "右栏应有三张卡（实际 ${rail.size}）")
        assertTrue(leftColumn.size >= 3, "左列应有仓库卡与两张图（实际 ${leftColumn.size}）")
        return leftColumn to rail
    }

    /** 分析区两张卡（语言分布 + 提交速度）的合围矩形：按卡标题找到所在的外框（FRAME）容器。 */
    private fun ComposeUiTest.analyticsRow(): Rect {
        fun frameOf(titleKey: String): Rect {
            var a: SemanticsNode? = onNodeWithText(L10n.t(titleKey), useUnmergedTree = true).fetchSemanticsNode().parent
            while (a != null && a.config.getOrNull(D4EdgeKey) != D4Edge.FRAME) a = a.parent
            return checkNotNull(a).boundsInRoot
        }
        val a = frameOf("cmp.d4.preview.languages")
        val b = frameOf("cmp.d4.velocity.title")
        return Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }

    /**
     * 提交速度卡读的是引擎 velocity（`cambium velocity --json`），数字逐字钉死、由 fixture 手算：
     * 夹具三份回执共 12 周，完整周 11 个合计 2 次提交 → 每周 0.2（未完的那周不进均值）；近 7 天 2 次、上一个 7 天 0 次 → ^+2；
     * 末周（W53，三仓库合计也是 2 次）未完 → 那一根柱子半透明、摘要行带「本周未完」。原先这张卡画的是进度日志里记下的提交数（引擎更新时数到的），
     * 与 git 历史对不上——所以判据对着引擎回执的周数据核，而不是对着卡自己的输出核。
     */
    @Test
    fun overviewVelocityCardShowsEngineNumbers() = withShell("dashboard") { model, audit ->
        waitFor { model.velocity.value != null }
        settle()
        val reports = checkNotNull(model.velocity.value)
        assertEquals(3, reports.size, "前提：夹具三份回执都到了")
        assertTrue(reports.all { it.ok }, "前提：夹具三份都读得出")
        for (text in listOf(
            L10n.t("cmp.d4.velocity.title"),
            L10n.t("cmp.d4.velocity.weeks", 12L),
            L10n.t("cmp.d4.velocity.perWeek", "0.2"),
            L10n.t("cmp.d4.velocity.trend7d", "^", "+2"),
            L10n.t("cmp.d4.velocity.partial"),
        )) {
            assertTrue(hasText(text), "提交速度卡应有「$text」（回执 ${reports.map { r -> r.project + ":" + r.weeks.map { it.commits } }}）")
        }
        assertFalse(hasText(L10n.t("cmp.d4.velocity.unreadable")), "三份都读得出，不该显示「读不出来」")
        // 周柱的语义披露：12 根、按周键对三个仓库求和、未满的是最后一根
        val bars = onAllNodes(SemanticsMatcher("VelocityBars") { it.config.contains(VelocityBarsKey) }, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(1, bars.size, "提交速度卡应恰好有一组周柱")
        val v = bars.single().config[VelocityBarsKey]
        assertEquals(List<Long>(9) { 0L } + listOf(2L, 0L, 2L), v.values, "柱高 = 三个仓库同一周的提交数之和（W51 gameflow 2；W53 vtest 1 + vtest2 1）")
        assertEquals(11, v.partialIndex, "未满周（W53）是最后一根：漏传则本周被读成「掉下去了」")
        // 两张卡的文字不许被省略号吃掉：卡高固定 154dp、宽度随右栏，四语言里最长的日文摘要行也在这个宽度里
        val row = analyticsRow()
        assertNoEllipsis(row, "分析区两张卡", minTexts = 5)
        capture("overview-velocity")
        audit.audit(this, "综合预览·分析区")
        audit.assertClean("综合预览·分析区")
    }

    /** 窗口够高、右栏放得下时：顶边与仓库卡齐，底边（最后一张卡撑到底）与语言分布 / 活跃图齐；两张图紧跟仓库卡、不钉在页底。
     *  用 1400 高：夹具的仓库列表正好 4 行，1200 高时「列表占满」和「列表按内容」两种量法结果一样，量不出差别。 */
    @Test
    fun overviewRailAlignsWithTheLeftColumnWhenItFits() = withShell("dashboard", height = 1400) { _, audit ->
        val (leftColumn, rail) = overviewColumns()
        assertEquals(leftColumn.minOf { it.top }, rail.minOf { it.top }, 1.5f, "右栏顶边应与仓库卡顶边齐：左 $leftColumn 右 $rail")
        assertEquals(leftColumn.maxOf { it.bottom }, rail.maxOf { it.bottom }, 1.5f, "右栏底边应与语言分布 / 活跃图底边齐：左 $leftColumn 右 $rail")
        // 仓库列表与两张图之间只有一个 8dp 间隔：两张图紧跟仓库卡，不钉在页底（钉在页底会在中间空出一大段，真窗口实拍抓到）
        val d = density.density
        var a: SemanticsNode? = onNodeWithText(L10n.t("cmp.d4.preview.languages"), useUnmergedTree = true).fetchSemanticsNode().parent
        while (a != null && a.config.getOrNull(D4EdgeKey) != D4Edge.FRAME) a = a.parent
        val analyticsTop = checkNotNull(a).boundsInRoot.top
        val cardsBottom = leftColumn.filter { it.top < analyticsTop }.maxOf { it.bottom }
        assertEquals(Space.sm.value * d, analyticsTop - cardsBottom, 1.5f, "仓库卡与两张图之间应只有一个 8dp 间隔（实际 ${(analyticsTop - cardsBottom) / d}dp）")
        capture("overview-tall")
        audit.audit(this, "综合预览·高窗")
        audit.assertClean("综合预览·高窗")
    }

    @Test
    fun milestonesKeepsTextAwayFromEdges() = withShell("milestones") { _, audit ->
        audit.audit(this, "里程碑")
        capture("milestones")
        audit.assertClean("里程碑")
    }

    @Test
    fun commandPaletteKeepsTextAwayFromEdges() = withShell("dashboard") { _, audit ->
        DesktopBridge.requestPalette()
        settle()
        assertTrue(onAllNodesWithText(L10n.t("cmp.d4.palette.open"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "前提：命令面板应打开")
        audit.audit(this, "命令面板")
        capture("palette")
        audit.assertClean("命令面板")
    }

    @Test
    fun prefsTabsKeepTextAwayFromEdges() = withShell("settings") { _, audit ->
        for (tab in PrefsTab.entries) {
            DesktopBridge.requestPrefs(tab)
            settle()
            assertTrue(hasText(L10n.t(tab.titleKey)), "前提：偏好·${tab.name} 应打开")
            audit.audit(this, "偏好·${tab.name}")
            capture("prefs-${tab.name.lowercase()}")
        }
        // 偏好是模态：底下的外壳被 blur + clearAndSetSemantics，量到的都是偏好自己的文字
        audit.assertClean("偏好")
    }

    @Test
    fun sheetsKeepTextAwayFromEdges() = withShell("dashboard") { model, audit ->
        // 每张单都先断言它真的开了，再量——弹层是独立 Dialog，量个空也会是绿的
        model.openScanSheet(single = false)
        settle()
        assertTrue(hasText(L10n.t("cmp.d4.addScan")), "前提：扫描单应打开")
        audit.audit(this, "扫描单·批量")
        capture("scan-bulk")
        model.openScanSheet(single = true)
        settle()
        assertTrue(hasText(L10n.t("cmp.scan.singleSubtitle")), "前提：单个扫描单应打开")
        audit.audit(this, "扫描单·单个")
        model.closeScanSheet()
        settle()
        model.openAiLog()
        settle()
        assertTrue(hasText(L10n.t("cmp.ai.logTitle")), "前提：AI 活动日志应打开")
        audit.audit(this, "AI 活动日志")
        capture("ai-log")
        model.closeAiLog()
        settle()
        model.openCommitSheet("atlas")
        settle()
        assertTrue(hasText(L10n.t("detail.commitChanges")), "前提：提交单应打开")
        // 清单态按内容收缩：原来固定占窗口 66% 高（1000 高窗口 = 660px），几个文件中间空一大片（Aero 真窗口实拍抓到）
        val title = onNodeWithText(L10n.t("detail.commitChanges"), useUnmergedTree = true).fetchSemanticsNode()
        var sheet: SemanticsNode? = title.parent
        while (sheet != null && sheet.config.getOrNull(D4EdgeKey) != D4Edge.FRAME) sheet = sheet.parent
        val sheetH = checkNotNull(sheet) { "提交单应挂在 FRAME 容器里" }.boundsInRoot.height
        assertTrue(sheetH < 600f, "提交单只有几个文件时应按内容收缩，不占满 66%（实际 ${sheetH}px）")
        audit.audit(this, "提交单")
        capture("commit-sheet")
        model.closeCommitSheet()
        settle()
        val before = audit.audited
        model.openAgent(task = "整理 README", title = "整理 README")
        settle()
        assertTrue(onAllNodesWithText("整理 README", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "前提：Agent 面板应打开")
        audit.audit(this, "Agent 面板")
        capture("agent-sheet")
        assertTrue(audit.audited > before + 2, "前提：Agent 面板应带来新的文字（实际只多了 ${audit.audited - before}）")
        audit.assertClean("扫描单", "AI 活动日志", "提交单", "Agent 面板")
    }

    /** 英文文案长一截：留白与语言无关，但英文更容易把固定宽度的盒子撑到裁字——同一把尺换语言再量一遍。 */
    @Test
    fun englishPagesKeepTextAwayFromEdgesAndUnclipped() {
        L10n.applyLanguage(AppLanguage.EN)
        try {
            for (section in listOf("dashboard", "milestones", "settings")) {
                withShell(section) { model, audit ->
                    if (section == "settings") {
                        for (tab in PrefsTab.entries) {
                            DesktopBridge.requestPrefs(tab)
                            settle()
                            audit.audit(this, "EN 偏好·${tab.name}")
                        }
                    } else audit.audit(this, "EN $section")
                    model.openScanSheet(single = false)
                    settle()
                    audit.audit(this, "EN 扫描单")
                    audit.assertClean("EN")
                }
            }
        } finally {
            L10n.applyLanguage(AppLanguage.ZH_CN)
        }
    }

    @Test
    fun bulkConfirmKeepsTextAwayFromEdges() = withShell("dashboard") { model, audit ->
        // 批量更新确认框：外壳里常驻挂载的 BulkUpdateConfirmDialog
        model.requestBulkUpdate(deep = false)
        settle()
        assertTrue(hasText(bulkConfirmTitle(deep = false)), "前提：批量更新确认框应打开")
        audit.audit(this, "批量更新确认框")
        capture("bulk-confirm")
        model.cancelBulkUpdate()
        settle()
        audit.assertClean("批量更新确认框")
    }

    @Test
    fun rootLevelDialogsKeepTextAwayFromEdges() = withShell(
        "milestones",
        extra = { model ->
            // 这几个挂在 App 根（Main.kt）而不是外壳上：确认框宿主、目录选择框、托盘速览窗
            ConfirmHost(model)
            DirectoryPickerDialog(present = true, current = "/tmp", onPick = {}, onDismiss = {})
            QuickViewDialog(model, present = true, onOpenPanel = {}, onQuit = {}, onDismiss = {}, onRedetect = {})
        },
    ) { model, audit ->
        assertTrue(onAllNodesWithText(L10n.t("ms.page.title"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "前提：里程碑页应在")
        audit.audit(this, "目录选择框")
        capture("directory-picker")
        audit.audit(this, "托盘速览")
        model.askMilestoneConfirm(drop = false, project = "atlas", name = "接入统一登录")
        settle()
        assertTrue(hasText(L10n.t("cmp.ms.confirmDelete")), "前提：里程碑删除确认框应打开")
        audit.audit(this, "删除确认框")
        model.resolveConfirm(false)
        settle()
        audit.assertClean("目录选择框", "托盘速览", "删除确认框")
    }
}
