// DesignRefinementTest.kt —— Fluent 设计系统判据（用户定稿：完全的 Fluent 美学；WinUI 3 暗色域）：
// 安静 hero（无多色渐变）、白 alpha 分层表面、白三级文字、圆角三档、accent 亮蓝配近黑文字。

package canopy.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesignRefinementTest {

    @BeforeTest
    fun pinZh() {
        // 断言锚定 zh 文案：钉住语言，防宿主 locale / settings.conf 漂移翻红
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    // ── hero：安静分层（两端同族近灰，禁多色）──

    @Test
    fun heroStopsStayQuietLayered() {
        val stops = heroStops()
        assertEquals(listOf(Palette.HeroTop, Palette.HeroBottom), stops)
        val dr = kotlin.math.abs(stops[0].red - stops[1].red)
        val dg = kotlin.math.abs(stops[0].green - stops[1].green)
        val db = kotlin.math.abs(stops[0].blue - stops[1].blue)
        assertTrue(dr + dg + db < 0.3f, "hero 两端必须是同族近灰（Fluent 安静头），不许多色渐变")
    }

    @Test
    fun heroBrushIsGradientType() {
        val brush = heroBrushDiagonal()
        assertTrue(brush.toString().contains("Gradient("), "hero 必须是渐变：${brush::class.simpleName}")
    }

    // ── 表面：Mica 底 + 白 alpha 分层 ──

    @Test
    fun surfacesFollowFluentLayering() {
        assertEquals(Color(0xFF1F1F1F), Palette.BgBase)   // SolidBackgroundFillColorBase 暗色
        assertEquals(Color(0xFF292929), Palette.Card)     // Layer ~4% 白
        assertEquals(Color(0xFF191919), Palette.Sidebar)  // NavigationView pane
        assertEquals(Color(0x14FFFFFF), Palette.Stroke)   // 白 8% hairline
    }

    @Test
    fun sidebarIsDarkerThanBase() {
        // 侧栏必须比页面底更暗（分层的视觉锚点）
        val lum = { c: Color -> c.red + c.green + c.blue }
        assertTrue(lum(Palette.Sidebar) < lum(Palette.BgBase))
    }

    @Test
    fun textFollowsWhiteThreeLevels() {
        assertEquals(Color(0xFFFFFFFF), Palette.TextPrimary)   // 100%
        assertEquals(Color(0xA8FFFFFF), Palette.TextSecondary) // 66%
        assertEquals(Color(0x87FFFFFF), Palette.TextTertiary)  // 53%（由下面一条对比度判据定）
    }

    @Test
    fun everyTextLevelStaysReadableOnEverySurface() {
        // WCAG 正文底线 4.5:1：三级文字都是半透明白，合成到每一种底色上都要过线。
        // 三级文字原来 45%，在卡片底（#292929）上只有 4.2:1——时间戳、文件名这类小字发灰。
        fun blend(fg: Color, bg: Color): Color = Color(
            red = fg.red * fg.alpha + bg.red * (1 - fg.alpha),
            green = fg.green * fg.alpha + bg.green * (1 - fg.alpha),
            blue = fg.blue * fg.alpha + bg.blue * (1 - fg.alpha),
            alpha = 1f,
        )

        fun luminance(c: Color): Double {
            fun channel(v: Float) = v.toDouble().let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
        }

        fun contrast(a: Color, b: Color): Double {
            val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
            return (hi + 0.05) / (lo + 0.05)
        }

        val surfaces = listOf("页面底" to Palette.BgBase, "卡片" to Palette.Card, "卡片 hover" to Palette.CardHover, "侧栏" to Palette.Sidebar)
        val levels = listOf("一级" to Palette.TextPrimary, "二级" to Palette.TextSecondary, "三级" to Palette.TextTertiary)
        levels.forEach { (levelName, text) ->
            surfaces.forEach { (surfaceName, bg) ->
                val ratio = contrast(blend(text, bg), bg)
                assertTrue(ratio >= 4.5, "$levelName 文字在$surfaceName 上只有 ${"%.2f".format(ratio)}:1，不到正文 4.5:1 的底线")
            }
        }
    }

    // ── accent：Fluent 暗色亮蓝 + 近黑文字（对比度纪律）──

    @Test
    fun accentIsFluentDarkBlueWithDarkOnColor() {
        assertEquals(Color(0xFF60CDFF), Palette.Accent)
        assertEquals(Color(0xFF1B1B1B), Palette.OnAccent)
        // 亮 accent 上必须配深文字（WCAG 方向性校验）
        val lum = { c: Color -> 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue }
        assertTrue(lum(Palette.Accent) - lum(Palette.OnAccent) > 0.4f, "accent 与其上文字的明度差必须够大")
    }

    // ── 圆角与动效档 ──

    @Test
    fun radiusFollowsFluentTiers() {
        assertEquals(4.dp, Radius.chip)
        assertEquals(4.dp, Radius.control)
        assertEquals(8.dp, Radius.card)
    }

    @Test
    fun motionTiersMatchMacOs() {
        assertEquals(120, Motion.quick)
        assertEquals(200, Motion.standard)
    }

    @Test
    fun compositionSequenceIsTwelveDistinctColors() {
        assertEquals(12, Composition12.size)
        assertEquals(12, Composition12.distinct().size, "12 色不许取模复用")
    }

    @Test
    fun settingsScrollPortUsesRemainingHeightAndReadsAreDeferred() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/AiViews.kt").readText()
        val scrollPort = Regex("""ScrollColumn\(\s*Modifier\.weight\(1f\)\.fillMaxWidth\(\)""").containsMatchIn(text)
        assertTrue(scrollPort, "设置滚动区只能消费剩余高度，不能 fillMaxSize 撑出父列")
        assertFalse(text.contains("remember { ConfStore.readAi() }"), "AI 配置读取必须离开 composition")
        assertFalse(text.contains("remember { model.autoUpdateSettings() }"), "定时配置读取必须离开 composition")
        assertFalse(text.contains("remember { autostartEntry() }"), "/proc 与文件探测必须离开 composition")
    }

    @Test
    fun largeCatalogDropdownIsFilteredAndVirtualized() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/Controls.kt").readText()
        assertTrue(text.contains("matches.take(200)"), "下拉必须限制单批候选，避免一次组合近万项")
        assertTrue(text.contains("LazyColumn(Modifier.fillMaxWidth().heightIn"), "下拉候选必须是 lazy 可见行")
    }

    @Test
    fun graphOperationsAreSerializedAndViewportStable() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/GraphPages.kt").readText()
        assertTrue(text.contains("operationMutex.withLock"), "probe/render 必须串行，慢探测不能覆盖新渲染")
        assertTrue(text.contains("Box(Modifier.weight(1f).fillMaxWidth())"), "agent 面板必须浮在稳定视口上")
        assertTrue(text.contains("GraphContentArea(Modifier.fillMaxSize(), vm)"), "WebView 视口不能被 agent 面板插入布局挤小")
    }

    @Test
    fun webViewLoadGenerationTracksEveryInput() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/HtmlWebView.kt").readText()
        assertTrue(text.contains("remember(source, reloadToken, headScript)"), "装载身份必须包含垫片脚本")
        assertTrue(text.contains("seenLoading"), "旧 Finished 不能在新请求开始前被当成新页面完成")
        assertTrue(text.contains("stateAtLoad"), "旧请求仍在 Loading 时不能直接把其状态借给新请求")
        assertTrue(text.contains("activeLoad != currentKey"), "过期加载事件必须被丢弃")
    }

    @Test
    fun presentRetainerKeepsAnimationReadsOutOfComposition() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/Interactions.kt").readText()
        assertTrue(text.contains("val shown = present || retained"), "退场在场状态只能由动画结束翻转，不能逐帧读动画值")
        assertFalse(text.contains("present || motion.value"), "组合期读 Animatable.value 会逐帧重组弹层内容")
    }

    @Test
    fun settingsWritesAreSerializedAtomicAndLatestToggleWins() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/AiViews.kt").readText()
        assertTrue(text.contains("private val writeLock = Any()"), "配置读写必须串行，避免 read-merge-write 交错")
        assertTrue(text.contains("StandardCopyOption.ATOMIC_MOVE"), "配置必须原子替换，不能留半份文件")
        assertTrue(text.contains("Channel<Boolean>(Channel.CONFLATED)"), "快速切换只能保留最后一次待写状态")
    }

    @Test
    fun workBarIsTheSoleUpdateActionOwner() {
        val dashboard = java.io.File("src/jvmMain/kotlin/canopy/ui/DashboardView.kt").readText()
        val board = java.io.File("src/jvmMain/kotlin/canopy/ui/BoardView.kt").readText()
        val detail = java.io.File("src/jvmMain/kotlin/canopy/ui/ProjectDetailView.kt").readText()
        assertFalse(dashboard.contains("model.runUpdate("), "仪表盘不得再摆第二套更新入口")
        assertFalse(board.contains("model.updateProject("), "看板逐卡更新必须收归工作条")
        assertFalse(detail.contains("model.updateProject("), "详情页不得再摆第二套更新入口")
    }

    @Test
    fun refreshAndUpdateActionsHaveSingleOwners() {
        val dashboard = java.io.File("src/jvmMain/kotlin/canopy/ui/DashboardView.kt").readText()
        val board = java.io.File("src/jvmMain/kotlin/canopy/ui/BoardView.kt").readText()
        val detail = java.io.File("src/jvmMain/kotlin/canopy/ui/ProjectDetailView.kt").readText()
        val menu = java.io.File("src/jvmMain/kotlin/canopy/ui/MenuBar.kt").readText()
        val workbar = java.io.File("src/jvmMain/kotlin/canopy/ui/WorkBar.kt").readText()
        val graph = java.io.File("src/jvmMain/kotlin/canopy/ui/GraphPages.kt").readText()
        assertFalse(dashboard.contains("model.refreshAll("), "仪表盘不再复制全局刷新")
        assertFalse(board.contains("model.refreshAll("), "看板不再复制全局刷新")
        assertFalse(detail.contains("model.refreshAll("), "详情页不再复制全局刷新")
        assertEquals(1, Regex("model\\.refreshAll\\(").findAll(menu).count(), "全局刷新只保留菜单条右上角一个")
        assertFalse(menu.contains("model.runUpdate("), "操作菜单不再复制工作条更新")
        assertTrue(workbar.contains("model.runUpdate(deep = false)") && workbar.contains("model.runUpdate(deep = true)"), "工作条是更新动作唯一所有者")
        assertTrue(graph.contains("toolbar.refresh"), "图谱页刷新是渲染动作，不属于全局数据刷新，保留")
    }

    @Test
    fun markdownPathsNeverFallBackToRawText() {
        val detail = java.io.File("src/jvmMain/kotlin/canopy/ui/ProjectDetailView.kt").readText()
        val ai = java.io.File("src/jvmMain/kotlin/canopy/ui/AiViews.kt").readText()
        val graph = java.io.File("src/jvmMain/kotlin/canopy/ui/GraphPages.kt").readText()
        val canvas = java.io.File("src/jvmMain/kotlin/canopy/ui/desktop/DesktopCanvasChildren.kt").readText()
        // 托管文档按文件格式走富渲染（DocumentText：.md = 原生 Markdown，其余按扩展名着色）；两处文档正文都带着文件名进去
        assertTrue(detail.contains("DocumentText(file = d.file, content = d.content"), "详情页托管文档必须按文件格式走富渲染")
        assertTrue(canvas.contains("file = entry.file,") && canvas.contains("DocumentText("), "画布文档面板必须按文件格式走富渲染")
        assertTrue(ai.contains("MarkdownText(L10n.doc(docTab)"), "内置文档必须走原生 Markdown")
        assertTrue(ai.contains("MarkdownText(m.text"), "assistant 消息必须走原生 Markdown")
        assertTrue(graph.contains("controller.lastResult?.let { MarkdownText(it, style = Type.micro) }"), "图谱 agent 结果必须走原生 Markdown")
        assertFalse(Regex("(?<!Markdown)Text\\(d\\.content").containsMatchIn(detail), "托管文档不得回退到源码文本")
        assertFalse(Regex("(?<!Markdown)Text\\(entry\\.content").containsMatchIn(canvas), "画布文档不得回退到源码文本")
        assertFalse(Regex("(?<!Markdown)Text\\(L10n\\.doc").containsMatchIn(ai), "内置文档不得回退到源码文本")
        assertFalse(graph.contains("controller.lastResult?.let { Text("), "图谱 agent 结果不得回退到源码文本")
    }

    @Test
    fun webViewIsOnlyUsedForGraphArtifacts() {
        val dir = java.io.File("src/jvmMain/kotlin/canopy")
        val users = dir.walkTopDown().filter { it.extension == "kt" && it.name != "HtmlWebView.kt" }
            .filter { "HtmlWebView(" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("GraphPages.kt"), users, "WebView 只能用于代码图谱与架构图产物")
    }

    @Test
    fun motionParityRemovesDecorativeAndStructuralAnimation() {
        val design = java.io.File("src/jvmMain/kotlin/canopy/ui/Design.kt").readText()
        val main = java.io.File("src/jvmMain/kotlin/canopy/Main.kt").readText()
        val buttons = java.io.File("src/jvmMain/kotlin/canopy/ui/Buttons.kt").readText()
        val interactions = java.io.File("src/jvmMain/kotlin/canopy/ui/Interactions.kt").readText()
        val dashboard = java.io.File("src/jvmMain/kotlin/canopy/ui/DashboardView.kt").readText()
        val board = java.io.File("src/jvmMain/kotlin/canopy/ui/BoardView.kt").readText()
        val confidence = java.io.File("src/jvmMain/kotlin/canopy/ui/ConfidencePages.kt").readText()
        val quick = java.io.File("src/jvmMain/kotlin/canopy/ui/QuickView.kt").readText()
        val stage = main.substringAfter("private fun PageStage(").substringBefore("/** 导航文字左缘")
        val pivot = buttons.substringAfter("fun Pivot(").substringBefore("/** Fluent 开关配色")
        assertFalse(design.contains("fun Modifier.hoverLift"), "macOS 基准没有卡片 hover 上浮")
        assertFalse(dashboard.contains("translationY") || board.contains("translationY"), "卡片不得再接回位移")
        assertFalse(stage.contains("AnimatedContent"), "页面舞台必须瞬时切换")
        assertFalse(pivot.contains("Animatable"), "Pivot 下划线不得滑动")
        assertFalse(interactions.contains("translationY"), "sheet 不得上浮")
        assertFalse(confidence.contains("AnimatedVisibility"), "disclosure 不得做高度动画")
        assertFalse(quick.contains("AnimatedVisibility"), "速览刷新不得做展开动画")
    }

    @Test
    fun agentTranscriptUsesMacOsStandardAutoScroll() {
        val text = java.io.File("src/jvmMain/kotlin/canopy/ui/AiViews.kt").readText()
        assertTrue(text.contains("rememberLazyListState()"), "agent transcript 必须保留列表状态")
        assertTrue(text.contains("listState.animateToLast(transcriptItemCount - 1)"), "新内容必须跟随到底部")
        assertTrue(text.contains("progress.animateTo(distance, animationSpec = standardTween())"), "自动滚动必须用 200ms easeInOut")
    }

    @Test
    fun aiActivityLogCoversEveryAiEntryAndStaysReadOnly() {
        val model = java.io.File("src/jvmMain/kotlin/canopy/ui/AppModel.kt").readText()
        val graph = java.io.File("src/jvmMain/kotlin/canopy/ui/GraphAgentController.kt").readText()
        val ai = java.io.File("src/jvmMain/kotlin/canopy/ui/AiViews.kt").readText()
        val main = java.io.File("src/jvmMain/kotlin/canopy/Main.kt").readText()
        val menu = java.io.File("src/jvmMain/kotlin/canopy/ui/MenuBar.kt").readText()
        val sheet = java.io.File("src/jvmMain/kotlin/canopy/ui/AiActivitySheet.kt").readText()
        val scrim = java.io.File("src/jvmMain/kotlin/canopy/ui/ConfirmDialog.kt").readText()
        assertTrue(model.contains("aiOperations.begin(AiOperationKind.DEEP_UPDATE"), "深更新必须进入全局日志")
        assertTrue(graph.contains("model.aiOperations.begin("), "图谱生成必须进入全局日志")
        assertTrue(ai.contains("sink = AiEventSink"), "agent 对话必须把 typed 事件送入全局日志")
        assertTrue(ai.contains("aiOperations.begin(AiOperationKind.CONNECTIVITY_TEST"), "连通性测试必须进入全局日志")
        assertTrue(main.contains("AiActivitySheet(model, present = aiLogOpen)"), "根层必须挂载日志弹窗")
        assertTrue(menu.contains("model.openAiLog()"), "操作菜单必须能打开日志")
        assertTrue(scrim.contains("|| aiLog"), "日志弹窗必须接入模态遮罩")
        assertFalse(sheet.contains("OutlinedTextField") || sheet.contains("BasicTextField"), "日志弹窗不得有输入框")
        assertFalse(sheet.contains("AIEngineFactory") || sheet.contains("AgentCore"), "日志弹窗不得触发模型或 agent")
    }

    @Test
    fun repositoryRowsExposeRemovalOnlyThroughOverflowMenu() {
        val main = java.io.File("src/jvmMain/kotlin/canopy/Main.kt").readText()
        val model = java.io.File("src/jvmMain/kotlin/canopy/ui/AppModel.kt").readText()
        val row = main.substringAfter("fun RepoItem(").substringBefore("/** 档位 → 颜色")
        assertFalse(Regex("""IconButton\(\s*FluentIcon\.Delete""").containsMatchIn(row), "仓库行不得直接摆删除按钮")
        assertTrue(row.contains("FluentIcon.MoreVertical"), "仓库行必须用三个点承载破坏动作")
        assertTrue(row.contains("ContextMenuArea(items = { contextItems }, enabled = onDelete != null)"), "右键菜单必须与三个点共用同一组动作")
        assertTrue(row.contains("listOf(ContextMenuItem(L10n.t(\"cmp.repo.remove\")) { onDelete?.invoke() })"), "右键菜单必须复用 onDelete，不另写一条删除链")
        assertTrue(Regex("""menuOpen = false\s+remove\(\)""").containsMatchIn(row), "三个点菜单必须先关闭再请求删除")
        assertTrue(main.contains("onDelete = { model.askRemoveProjectConfirm(p.name) }"), "仓库行必须把删除动作接到确认框")
        assertTrue(model.contains("engine.removeProject(name)"), "删除必须经引擎移除注册项，客户端不能自己写业务数据")
    }

    @Test
    fun spacingStaysOnTheFourPixelGrid() {
        // 间距纪律（2026-12-06 全局收敛后钉住）：界面代码里的间距类裸 dp 只允许 4px 网格值
        // （4/8/12/16/20/24…= Space 令牌档）或 ≤2dp 的极紧凑/hairline 白名单；此前散落的
        // 3 / 5 / 6 / 10 / 18dp 各写各的，文字与组件的间距全应用不一致。
        // 只查**间距类**调用（spacedBy / Spacer / padding）；height( / width( 是组件尺寸不归它管；
        // 只查**代码行**（滤掉注释）。
        val dir = java.io.File("src/jvmMain/kotlin/canopy")
        val bad = dir.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            val text = f.readLines().filter { it.trimStart().startsWith("//") == false }.joinToString("\n")
            Regex("(spacedBy\\(|Spacer\\(Modifier\\.(?:width|height)\\(|\\.padding\\((?:start|end|top|bottom|horizontal|vertical)? ?=? ?)(\\d+)\\.dp")
                .findAll(text).mapNotNull { m ->
                    val n = m.groupValues[2].toInt()
                    if (n % 4 == 0 || n <= 2) null else "${f.name}:${text.substring(0, m.range.first).count { c -> c == '\n' } + 1}=${n}dp"
                }
        }.toList()
        assertTrue(bad.isEmpty(), "间距必须走 4px 网格（Space 令牌档）或 ≤2dp 极紧凑白名单：$bad")
    }
}
