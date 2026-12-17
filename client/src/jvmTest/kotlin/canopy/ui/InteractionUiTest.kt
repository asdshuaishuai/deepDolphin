// InteractionUiTest.kt —— 交互反馈与过渡的界面级判据（离屏 Compose 场景：量的是真的像素、命中与组合次数）。
//
// 【量的是什么】Interactions.kt 的几条承诺，各拿一条钉住：
//   · 层反馈：静置透明 → 悬停提亮 → 按下走皮肤的按下面 → 离开回到透明（中心像素逐态量）；
//     整卡可点的卡走 GlassCard.onClick，按下态才落在卡片上；
//   · 进出场：present=true 当帧就在场、淡入到不透明；present=false 之后**内容还在**，退场播完才走；
//     退场播到一半再打开，接着淡回来，之后仍能正常退场；
//   · 颜色动画按预乘插值：静置透明 → 悬停不透明浅色，逐帧量没有任何一帧比两端更暗（真窗口抓到的「悬停闪暗」）；
//   · 侧栏导航项的悬停 / 按下色相对侧栏底色算（默认皮肤里直接用 CardHover 只差 3 个灰阶）；
//   · 动画值只在绘制期读：悬停 / 按下渐变播完，拿动画值的那个作用域与按钮里的内容都一次没重组；
//   · 按下色接线：描边次按钮按下 = 皮肤令牌 CardPressed，实心主按钮与选中的实心胶囊按下 = pressedOf
//     算出的保底色（后者是扫描单模式页签的静态底色盖住动画层缺陷修掉后的像素判据）。
// 另有页签下划线「切换即落位」与骨架静态占位的像素判据。
//
// 【测试环境的三条实测事实，写判据要照着来】
//   ① 测试时钟：mainClock.advanceTimeBy 逐帧推进**已经在跑**的动画；但「状态变更 → 依赖它的 effect 协程
//      真正起跑」要先过 waitForIdle。状态一变就拨时钟，拨的全是空帧——所以每个变更后先 settle()。
//   ② performClick 对带 OnClick 的节点是**直接调语义动作**，不经过指针输入。量「挡没挡住点击」必须用
//      真实指针注入（performMouseInput 的 press / release，或不带 OnClick 的父节点上的 performClick）。
//   ③ 整层 alpha = 0 的节点在合并语义树里算「没显示」、会被跳过：查存在性走未合并树。
//
// 【为什么不建窗口】弹窗宿主（SheetPresence）拆出了不带 Dialog 的 PresentRetainer——判据离屏可测，
// 不依赖显示器也不弹真窗口；Dialog 那一层只是一行包装。

package canopy.ui

import canopy.NavItem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.hoverable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class InteractionUiTest {

    @BeforeTest
    fun pinDefaultSkin() {
        Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
    }

    /** 节点上 (x, y) 处的像素（节点自己的坐标系，px）。 */
    @OptIn(ExperimentalTestApi::class)
    private fun ComposeUiTest.pixelAt(node: SemanticsNodeInteraction, x: Int, y: Int): Color =
        node.captureToImage().toPixelMap()[x, y]

    /**
     * 状态变更之后让重组合与「依赖它的 effect 起跑」都落地，再拨一帧：此后动画已经有了第一帧
     * （进度 0），接下来的 advanceTimeBy(ms) 就是实打实的 ms。
     */
    private fun ComposeUiTest.settle() {
        waitForIdle()
        mainClock.advanceTimeByFrame()
        waitForIdle()
    }

    /**
     * 真实指针点击 [node] 上的 [position]（按下、松开各一发）。指针「已经在悬停」时 [hovering] = true
     * （enter 只能发一次，之后用 moveTo）；[node] 上没有 OnClick 时也可以直接 performClick——那才是真指针。
     */
    private fun realClick(node: SemanticsNodeInteraction, position: Offset = node.fetchSemanticsNode().let { androidx.compose.ui.geometry.Offset(it.boundsInRoot.center.x - it.boundsInRoot.left, it.boundsInRoot.center.y - it.boundsInRoot.top) }, hovering: Boolean = false) {
        node.performMouseInput { if (hovering) moveTo(position) else enter(position); press(MouseButton.Primary) }
        node.performMouseInput { release(MouseButton.Primary) }
    }

    /** [node] 倒数第二行里最长的一段连续 [color] 像素（键盘焦点环的边只有 2px，混不进来）。 */
    @OptIn(ExperimentalTestApi::class)
    private fun longestRun(node: SemanticsNodeInteraction, color: Color): IntRange {
        val pm = node.captureToImage().toPixelMap()
        val y = pm.height - 2
        var best = IntRange.EMPTY
        var start = -1
        for (x in 0..pm.width) {
            val on = x < pm.width && pm[x, y] == color
            if (on && start < 0) start = x
            if (!on && start >= 0) {
                if (x - start > best.last - best.first + 1) best = start until x
                start = -1
            }
        }
        return best
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun subtleLayerTintsOnHoverDarkensOnPressAndClearsOnLeave() = runComposeUiTest {
        val interaction = MutableInteractionSource()
        setContent {
            Box(Modifier.size(200.dp).background(Color.Black).testTag("stage")) {
                Box(
                    Modifier.size(100.dp).align(Alignment.Center).testTag("layer")
                        .subtleLayer(interaction, radius = 0.dp)
                        .clickable(interactionSource = interaction, indication = null) {},
                )
            }
        }
        fun center() = pixelAt(onNodeWithTag("stage"), 100, 100)
        waitForIdle()
        assertEquals(Color.Black, center(), "静置：透明层，露出黑底")

        onNodeWithTag("layer").performMouseInput { enter(center) }
        waitForIdle()
        assertEquals(Palette.CardHover, center(), "悬停：提亮到悬停面")

        onNodeWithTag("layer").performMouseInput { press(MouseButton.Primary) }
        waitForIdle()
        assertEquals(Palette.CardPressed, center(), "按下：走皮肤的按下面")

        // 拖出界再松手：不构成点击；指针出界，悬停也随之结束
        onNodeWithTag("layer").performMouseInput { moveTo(Offset(-5000f, -5000f)); release(MouseButton.Primary) }
        waitForIdle()
        assertEquals(Color.Black, center(), "离开：回到透明")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun clickableCardPressesThroughTheCardsOwnInteractionSource() = runComposeUiTest {
        // 整卡可点的卡走 GlassCard.onClick：点击与悬停共用一个源，按下态才落到卡片上
        setContent {
            Box(Modifier.size(200.dp).background(Color.Black)) {
                GlassCard(Modifier.size(100.dp).align(Alignment.Center).testTag("card"), interactive = true, onClick = {}) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        // 卡片四角内 4px：在圆角（8）以内、内边距（16）之外，是纯表面
        fun corner() = pixelAt(onNodeWithTag("card"), 4, 4)
        waitForIdle()
        assertEquals(Palette.Card, corner())
        onNodeWithTag("card").performMouseInput { enter(center) }
        waitForIdle()
        assertEquals(Palette.CardHover, corner())
        onNodeWithTag("card").performMouseInput { press(MouseButton.Primary) }
        waitForIdle()
        assertEquals(Palette.CardPressed, corner(), "整卡可点的卡按下时走按下面")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun presentRetainerKeepsContentUntilTheExitFinishes() = runComposeUiTest {
        mainClock.autoAdvance = false
        val present = mutableStateOf(false)
        setContent {
            Box(Modifier.size(200.dp).background(Color.Black).testTag("stage")) {
                PresentRetainer(present.value, enterMillis = Motion.standard) { _, motion ->
                    Box(
                        Modifier.size(100.dp).align(Alignment.Center).testTag("sheet")
                            .graphicsLayer { alpha = motion.value }
                            .background(Palette.Accent),
                    )
                }
            }
        }
        // 整层 alpha=0 的节点在合并语义树里算「没显示」、会被跳过：查存在性走未合并树
        fun sheet() = onNodeWithTag("sheet", useUnmergedTree = true)
        fun center() = pixelAt(onNodeWithTag("stage"), 100, 100)
        waitForIdle()
        sheet().assertDoesNotExist()

        runOnIdle { present.value = true }
        // Compose 1.13 在 autoAdvance=false 时先推进一帧才发布新组合的语义树。
        mainClock.advanceTimeByFrame()
        waitForIdle()
        sheet().assertExists()                        // 「该在」的当帧就在场，不等 effect
        assertEquals(Color.Black, center(), "进入的第一帧：整层透明")
        settle()
        val start = center()
        mainClock.advanceTimeBy(Motion.standard / 2L)
        val mid = center()
        mainClock.advanceTimeBy(Motion.standard.toLong())
        val end = center()
        assertTrue(start.luminance() < mid.luminance(), "淡入：半程已经亮起来（$start → $mid）")
        assertTrue(mid.luminance() < end.luminance(), "淡入：半程还没到头（$mid → $end）")
        assertEquals(Palette.Accent, end, "进入播完：不透明")

        runOnIdle { present.value = false }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        sheet().assertExists()                        // 业务上已经关了，内容还在
        settle()
        val exit = Motion.quick
        mainClock.advanceTimeBy(exit - 32L)
        sheet().assertExists()
        assertTrue(center().luminance() < end.luminance(), "退场：还在变暗")
        mainClock.advanceTimeBy(exit.toLong())
        sheet().assertDoesNotExist()                  // 退场播完才走
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun reopeningDuringTheExitBringsItStraightBack() = runComposeUiTest {
        mainClock.autoAdvance = false
        val present = mutableStateOf(false)
        setContent {
            PresentRetainer(present.value, enterMillis = Motion.standard) { _, _ -> Box(Modifier.size(50.dp).testTag("sheet")) }
        }
        fun sheet() = onNodeWithTag("sheet", useUnmergedTree = true)
        waitForIdle()
        sheet().assertDoesNotExist()

        runOnIdle { present.value = true }
        settle()
        mainClock.advanceTimeBy(Motion.standard.toLong())
        sheet().assertExists()

        runOnIdle { present.value = false }
        settle()
        mainClock.advanceTimeBy(48L)                  // 退场播到一半
        sheet().assertExists()

        runOnIdle { present.value = true }            // 中途反悔：接着淡回来
        settle()
        mainClock.advanceTimeBy(Motion.standard.toLong())
        sheet().assertExists()

        // 之后关掉仍能正常退场（中途反悔没有把「在场」卡死）
        runOnIdle { present.value = false }
        settle()
        mainClock.advanceTimeBy(Motion.standard.toLong())
        sheet().assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun buttonToneAnimationsNeverRecomposeItsContent() = runComposeUiTest {
        var contentCompositions = 0
        setContent {
            Box(Modifier.size(200.dp).background(Color.Black)) {
                Button(
                    onClick = {},
                    modifier = Modifier.align(Alignment.Center).testTag("btn"),
                ) {
                    SideEffect { contentCompositions++ }
                }
            }
        }
        waitForIdle()
        val baseline = contentCompositions
        // 按钮左缘内 6px、垂直居中：在圆角以内、内容（左右各 12 内边距）之外，是纯底色
        fun fill() = pixelAt(onNodeWithTag("btn"), 6, 16)
        val idle = fill()
        onNodeWithTag("btn").performMouseInput { enter(center) }
        waitForIdle()
        val hovered = fill()
        onNodeWithTag("btn").performMouseInput { press(MouseButton.Primary) }
        waitForIdle()
        val pressed = fill()
        assertFalse(idle == hovered || hovered == pressed || idle == pressed, "三态底色各不相同（动画真的播了）：$idle / $hovered / $pressed")
        assertEquals(baseline, contentCompositions, "底色逐帧变化只重绘，按钮里的内容不该重组")
        assertEquals(Palette.CardPressed, pressed, "描边次按钮的按下色是皮肤令牌 CardPressed")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun solidButtonPressesToTheContrastSafeColour() = runComposeUiTest {
        // 实心主按钮的按下色接线：原先是 alpha × 0.88（不透明底上 RGB 不变，等于没有按下态）；
        // 现在必须落在 pressedOf 算出的那一个上——既比静置暗，又守住了字上的对比度（后者由 MotionTest 逐皮肤量）
        mainClock.autoAdvance = false
        setContent {
            Box(Modifier.size(200.dp).background(Color.Black)) {
                FluentButton(text = "", onClick = {}, emphasis = Emphasis.Primary, modifier = Modifier.align(Alignment.Center).testTag("btn"))
            }
        }
        fun fill() = pixelAt(onNodeWithTag("btn"), 6, 16)
        settle()
        val idle = fill()
        onNodeWithTag("btn").performMouseInput { enter(center) }
        settle()
        mainClock.advanceTimeBy(Motion.quick.toLong())
        settle()
        val hovered = fill()
        onNodeWithTag("btn").performMouseInput { press(MouseButton.Primary) }
        settle()
        mainClock.advanceTimeBy(Motion.quick.toLong())
        settle()
        val pressed = fill()
        assertEquals(Palette.Accent, idle, "静置 = Accent")
        assertEquals(Palette.AccentHover, hovered, "悬停 = AccentHover")
        assertEquals(pressedOf(Palette.Accent, Palette.OnAccent), pressed, "按下 = pressedOf 算出的保底色")
        assertFalse(pressed == idle || pressed == hovered, "按下看得见：与静置、悬停都不同")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun buttonTextSitsVerticallyCentered() = runComposeUiTest {
        // 中文字体的 metrics 让单行文字在固定高组件里**偏下 ~2px**（真窗口实测：32dp 按钮内
        // 字形上空 8 / 下空 6，文字贴近底缘）——ButtonChrome 用内容整体上移 1px 补偿
        // （Buttons.kt）。这里钉住矫正：下空与上空之差不许超过 1px；补偿方向反了 / 被移除，红。
        setContent {
            Box(Modifier.size(160.dp, 60.dp).background(Color.Black)) {
                FluentButton(text = "开始扫描", onClick = {}, emphasis = Emphasis.Primary,
                    modifier = Modifier.align(Alignment.Center).testTag("btn"))
            }
        }
        waitForIdle()
        val pm = onNodeWithTag("btn").captureToImage().toPixelMap()
        val baseLum = pm[2, pm.height / 2].luminance()     // 按钮内边距处的底色（皮肤无关）
        var top = -1; var bot = -1
        for (y in 2 until pm.height - 2) {          // 避开圆角边缘露出的外背景
            var ink = 0
            for (x in 2 until pm.width - 2) if (kotlin.math.abs(pm[x, y].luminance() - baseLum) > 0.18f) ink++
            if (ink >= 3) { if (top < 0) top = y; bot = y }
        }
        assertTrue(top >= 0, "量到按钮内的文字字形")
        val upper = top - 2
        val lower = (pm.height - 3) - bot
        assertTrue(kotlin.math.abs(upper - lower) <= 1,
            "按钮文字必须垂直居中（上空 $upper 下空 $lower——metrics 补偿方向或量值不对）")
        println("CENTERPROBE upper=$upper lower=$lower")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun toneIsReadWhileDrawingNotDuringComposition() = runComposeUiTest {
        // 与 ButtonChrome / GlassCard / subtleLayer 同一种写法：animateTone 拿到的是 State，交给 toneFill 在绘制期读。
        // 量的是「拿动画值的那个组合作用域」：色值若在组合期被解包，扫过一列可点项就是逐帧重组整列
        mainClock.autoAdvance = false
        var compositions = 0
        val interaction = MutableInteractionSource()
        setContent {
            val hovered by interaction.collectIsHoveredAsState()
            val tone = animateTone(if (hovered) Color.Red else Color.Blue)
            SideEffect { compositions++ }
            Box(Modifier.size(100.dp).testTag("layer").toneFill(tone, 0.dp).hoverable(interaction))
        }
        fun fill() = pixelAt(onNodeWithTag("layer"), 50, 50)
        settle()
        assertEquals(Color.Blue, fill(), "静置：静置色")
        val baseline = compositions
        onNodeWithTag("layer").performMouseInput { enter(center) }
        settle()
        val afterHover = compositions
        assertEquals(baseline + 1, afterHover, "悬停状态翻转：作用域重组一次")
        mainClock.advanceTimeBy(48)
        settle()
        val midway = fill()
        mainClock.advanceTimeBy(Motion.quick.toLong())
        settle()
        assertEquals(Color.Red, fill(), "渐变播完：落到悬停色")
        assertFalse(midway == Color.Blue || midway == Color.Red, "中途采到的是过渡帧（动画确实逐帧在走）：$midway")
        assertEquals(afterHover, compositions, "渐变逐帧只重绘，作用域一次都不该重组")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun toneFromTransparentFadesInWithoutDarkening() = runComposeUiTest {
        // 真窗口逐帧抓到的缺陷：静置透明 → 悬停不透明浅色，非预乘插值的中间帧是半透明黑，
        // 导航项每次悬停进入都先暗到 178 再退回 247。这里逐帧量：任何一帧都不许比两端更暗
        mainClock.autoAdvance = false
        val interaction = MutableInteractionSource()
        setContent {
            Box(Modifier.size(100.dp).background(Color(250, 250, 250))) {
                Box(
                    Modifier.size(80.dp).testTag("layer").subtleLayer(
                        interaction, idle = Color.Transparent, hover = Color(247, 247, 247), pressed = Color(235, 235, 235),
                    ).clickable(interactionSource = interaction, indication = null) {},
                )
            }
        }
        fun fill() = pixelAt(onNodeWithTag("layer"), 40, 40)
        settle()
        assertEquals(Color(250, 250, 250), fill(), "静置：透明，露出底色")
        onNodeWithTag("layer").performMouseInput { enter(center) }
        var darkest = 255
        var frames = 0
        repeat(14) {
            settle()
            val v = fill()
            val level = (v.red * 255).toInt()
            darkest = minOf(darkest, level)
            if (v != Color(247, 247, 247)) frames++
        }
        assertEquals(Color(247, 247, 247), fill(), "渐变播完：落在悬停色")
        assertTrue(frames >= 3, "中间要真的有过渡帧（不是一步跳到位）：$frames")
        assertTrue(darkest >= 246, "某一帧比两端都暗（经过了半透明黑）：最暗 $darkest")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun navItemHoverAndPressedColoursFollowTheSidebar() = runComposeUiTest {
        // 导航项落在侧栏上：悬停 / 按下相对侧栏底色算（layerHover / layerPressed），
        // 不再直接用为卡片调的 CardHover（默认皮肤里它在侧栏上只差 3 个灰阶）
        setContent {
            Box(Modifier.size(240.dp, 60.dp).background(Palette.BgBase).background(Palette.Sidebar)) {
                NavItem("", selected = false) {}
            }
        }
        // 行内 (40,4)：层内、指示条（x 10..13）之外，没有图标也没有文字
        fun fill() = pixelAt(onNode(hasClickAction(), useUnmergedTree = true), 40, 4)
        waitForIdle()
        val sidebar = if (Palette.Sidebar.alpha < 1f) Palette.Sidebar.compositeOver(Palette.BgBase) else Palette.Sidebar
        assertEquals(sidebar, fill(), "静置：透明，就是侧栏")
        val hover = layerHover(sidebar, Palette.TextPrimary)
        val pressed = layerPressed(sidebar, Palette.TextPrimary)
        assertTrue(hover != Palette.CardHover, "夹具：这套皮肤的卡片悬停色恰好等于侧栏悬停色的话，这条判据量不出接线")
        onNode(hasClickAction()).performMouseInput { enter(center) }
        waitForIdle()
        assertEquals(hover, fill(), "悬停 = 相对侧栏算出来的悬停色")
        onNode(hasClickAction()).performMouseInput { press(MouseButton.Primary) }
        waitForIdle()
        assertEquals(pressed, fill(), "按下 = 相对侧栏算出来的按下色")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun selectedAccentPillKeepsItsHoverAndPressFeedback() = runComposeUiTest {
        // 选中的实心胶囊（扫描单的「单个 / 批量」）：按下还是 accent、只是压暗——选中态不丢。
        // 2026-12-05 抓到：这一颗的静态 accent 底画在自己的动画层**上面**，悬停 / 按下怎么点都看不出来
        setContent {
            Box(Modifier.size(200.dp, 40.dp).background(Color.Black)) {
                ScanModeTab("", selected = true, onClick = {})
            }
        }
        // 胶囊左内边距里（离左缘 6px、垂直居中）：在圆角与描边以内、文字以外，是纯底色
        fun fill() = pixelAt(onNode(hasClickAction(), useUnmergedTree = true), 6, 20)
        waitForIdle()
        assertEquals(Palette.Accent, fill(), "静置 = Accent")
        onNode(hasClickAction(), useUnmergedTree = true).performMouseInput { enter(center) }
        waitForIdle()
        assertEquals(Palette.AccentHover, fill(), "悬停 = AccentHover（选中的胶囊悬停也要有反应）")
        onNode(hasClickAction(), useUnmergedTree = true).performMouseInput { press(MouseButton.Primary) }
        waitForIdle()
        assertEquals(pressedOf(Palette.Accent, Palette.OnAccent), fill(), "按下 = 压暗后的 accent（选中态不丢）")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun skeletonPixelsStayStillAcrossFrames() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            Box(Modifier.size(120.dp, 40.dp).background(Color.Black)) {
                SkeletonLine(Modifier.size(100.dp, 12.dp).testTag("skeleton"))
            }
        }
        settle()
        val before = onNodeWithTag("skeleton").captureToImage().toPixelMap()
        mainClock.advanceTimeBy(400L)
        settle()
        val after = onNodeWithTag("skeleton").captureToImage().toPixelMap()
        assertEquals(before.width, after.width)
        assertEquals(before.height, after.height)
        for (y in 0 until before.height) {
            for (x in 0 until before.width) {
                assertEquals(before[x, y], after[x, y], "骨架跨帧不得移动或扫光：($x,$y)")
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun pivotUnderlineJumpsStraightToSelection() = runComposeUiTest {
        // 空标签：页签宽 = 左右内边距 32px，不需要字体也能量
        mainClock.autoAdvance = false
        var selected by mutableStateOf(0)
        setContent {
            Box(Modifier.size(200.dp).background(Color.Black)) {
                Pivot(listOf("", "", ""), selected = selected, onSelect = { selected = it }, modifier = Modifier.testTag("pivot"))
            }
        }
        fun underline() = longestRun(onNodeWithTag("pivot"), Palette.AccentText)
        settle()
        assertEquals(0..31, underline(), "初始：下划线在第一个页签下，直接落位")

        // 切到第三个页签。macOS 原生 TabView 没有自定义指示条滑动，选中即到位。
        runOnIdle { selected = 2 }
        settle()
        assertEquals(64..95, underline(), "切换后下划线立即在第三个页签下")
        mainClock.advanceTimeBy(32L)
        settle()
        assertEquals(64..95, underline(), "后续帧不得继续滑动")
    }

}
