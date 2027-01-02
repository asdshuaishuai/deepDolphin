// DesktopMotionTest.kt —— 桌面外壳跳转动效与共享控件的判据：纯函数方向、手动推帧节奏、减少动效、图谱边界、
// 分组控件尺寸、以及源码接线守卫。

package canopy.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runDesktopComposeUiTest
import canopy.ui.FluentShapes
import canopy.ui.FluentTypography
import canopy.ui.GraphKind
import canopy.ui.Motion
import canopy.ui.fluentColorScheme
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopMotionTest {
    private val priorMotion = Motion.reducedMotion

    @AfterTest
    fun restoreMotion() {
        Motion.reducedMotion = priorMotion
    }

    @Test
    fun deskPageKeyMirrorsContentSwitchPrecedence() {
        assertEquals(DeskPageKey(DeskPage.OVERVIEW), deskPageKey(DeskSection.OVERVIEW, null, "atlas"))
        assertEquals(DeskPageKey(DeskPage.MILESTONES), deskPageKey(DeskSection.MILESTONES, null, "atlas"))
        assertEquals(DeskPageKey(DeskPage.CANVAS, "atlas"), deskPageKey(DeskSection.CANVAS, null, "atlas"))
        assertEquals(DeskPageKey(DeskPage.CANVAS, ""), deskPageKey(DeskSection.CANVAS, null, null))
        // 图谱页优先：只要图谱种类与非空仓库同时存在，哪怕 section 还停在 OVERVIEW 也按图谱页算
        assertEquals(DeskPageKey(DeskPage.GRAPH, "INDEX:atlas"), deskPageKey(DeskSection.OVERVIEW, GraphKind.INDEX, "atlas"))
        // 没有仓库不成图谱页：落回 section，不造出空仓库的图谱键
        assertEquals(DeskPageKey(DeskPage.OVERVIEW), deskPageKey(DeskSection.OVERVIEW, GraphKind.INDEX, null))
    }

    @Test
    fun deskPageShiftFollowsSidebarOrderAndKeepsSameLevelCentered() {
        val overview = DeskPageKey(DeskPage.OVERVIEW)
        val milestones = DeskPageKey(DeskPage.MILESTONES)
        val canvasA = DeskPageKey(DeskPage.CANVAS, "atlas")
        val canvasB = DeskPageKey(DeskPage.CANVAS, "btree")
        val graph = DeskPageKey(DeskPage.GRAPH, "INDEX:atlas")
        assertEquals(0, deskPageShift(overview, overview), "同一页不位移")
        assertEquals(1, deskPageShift(overview, milestones), "按侧栏顺序前进 = 从右滑入")
        assertEquals(1, deskPageShift(milestones, canvasA), "里程碑 → 仓库画布 = 前进")
        assertEquals(-1, deskPageShift(canvasA, overview), "回综合预览 = 后退（从左滑入）")
        assertEquals(-1, deskPageShift(graph, canvasA), "图谱返回画布 = 后退")
        assertEquals(0, deskPageShift(canvasA, canvasB), "仓库甲 → 仓库乙同级：只淡入，不横向乱滑")
        assertEquals(0, deskPageShift(canvasA, DeskPageKey(DeskPage.CANVAS)), "同级换成未选仓库也只淡入")
        // 图谱页是互操作节点，进场不能套 graphicsLayer 位移
        assertTrue(deskPageEntersWithMotion(overview))
        assertTrue(deskPageEntersWithMotion(milestones))
        assertTrue(deskPageEntersWithMotion(canvasA))
        assertFalse(deskPageEntersWithMotion(graph), "图谱页必须保持瞬时切换")
        assertTrue(DESK_PAGE_ENTER_MS in 100..200, "入场要短于模态 260ms、又不至于看不出来")
        assertTrue(DESK_PAGE_ENTER_SHIFT.value in 8f..16f, "位移是小位移（方向信息为主）")
    }

    @Test
    fun enteringPageFadesAndSlidesFromTheSideThenSettles() = runDesktopComposeUiTest {
        Motion.reducedMotion = false
        mainClock.autoAdvance = false
        val key = mutableStateOf(deskPageKey(DeskSection.OVERVIEW, null, null))
        var state: DeskPageEnterState? = null
        setContent { state = rememberDeskPageEnter(key.value) }
        waitForIdle()
        assertEquals(1f, state!!.progress.value, 1e-4f, "首次组合直接到位（冷启动第一屏不先空一下）")
        assertEquals(0, state!!.shift)
        assertFalse(state!!.animate, "首次组合不播动画")

        key.value = deskPageKey(DeskSection.MILESTONES, null, null)
        // autoAdvance=false 时状态变更要推一帧才走重组；这一帧也是动画的第一拍（只记起点，值不动）
        mainClock.advanceTimeByFrame()
        assertEquals(0f, state!!.progress.value, 1e-4f, "新页入场从 0 起步（不能先闪一帧旧状态）")
        assertEquals(1, state!!.shift, "综合预览 → 里程碑：从右滑入")
        assertTrue(state!!.animate)
        repeat(3) { mainClock.advanceTimeByFrame() }
        val early = state!!.progress.value
        assertTrue(early > 0f && early < 1f, "入场进行中（$early）")
        var last = early
        repeat(11) {
            mainClock.advanceTimeByFrame()
            assertTrue(state!!.progress.value >= last, "入场进度不许回退：$last → ${state!!.progress.value}")
            last = state!!.progress.value
        }
        assertEquals(1f, last, 1e-4f, "180ms（14 帧内）必须到位")
    }

    @Test
    fun reducedMotionSkipsThePageEnterEntirely() = runDesktopComposeUiTest {
        Motion.reducedMotion = true
        mainClock.autoAdvance = false
        val key = mutableStateOf(deskPageKey(DeskSection.OVERVIEW, null, null))
        var state: DeskPageEnterState? = null
        setContent { state = rememberDeskPageEnter(key.value) }
        waitForIdle()
        key.value = deskPageKey(DeskSection.MILESTONES, null, null)
        mainClock.advanceTimeByFrame()
        assertEquals(1f, state!!.progress.value, 1e-4f, "减少动效：直接到位")
        assertFalse(state!!.animate, "减少动效不启动动画")
    }

    @Test
    fun graphPageStaysInstantEvenWithMotionEnabled() = runDesktopComposeUiTest {
        Motion.reducedMotion = false
        mainClock.autoAdvance = false
        val key = mutableStateOf(deskPageKey(DeskSection.CANVAS, null, "atlas"))
        var state: DeskPageEnterState? = null
        setContent { state = rememberDeskPageEnter(key.value) }
        waitForIdle()
        key.value = deskPageKey(DeskSection.CANVAS, GraphKind.INDEX, "atlas")
        mainClock.advanceTimeByFrame()
        assertEquals(1f, state!!.progress.value, 1e-4f, "图谱页不套入场图层：WebView 互操作节点不能进 graphicsLayer 变换")
        assertFalse(state!!.animate)
    }

    @Test
    fun contentFadeEnterRunsOnlyWhenKeyChanges() = runDesktopComposeUiTest {
        Motion.reducedMotion = false
        mainClock.autoAdvance = false
        val key = mutableStateOf("agent")
        var progress: androidx.compose.runtime.State<Float>? = null
        setContent { progress = rememberContentFadeEnter(key.value) }
        waitForIdle()
        assertEquals(1f, progress!!.value, 1e-4f, "首次组合直接到位")
        key.value = "general"
        mainClock.advanceTimeByFrame()
        assertEquals(0f, progress!!.value, 1e-4f, "切换页签从 0 淡入")
        repeat(2) { mainClock.advanceTimeByFrame() }
        val early = progress!!.value
        assertTrue(early > 0f && early < 1f, "淡入进行中（$early）")
        var last = early
        repeat(10) {
            mainClock.advanceTimeByFrame()
            assertTrue(progress!!.value >= last, "淡入不许回退")
            last = progress!!.value
        }
        assertEquals(1f, last, 1e-4f, "120ms（12 帧内）到位")
    }

    @Test
    fun segmentedControlKeepsSharedDimensionsAndReportsSelection() = runComposeUiTest {
        var picked = ""
        setContent {
            MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                Box(Modifier.fillMaxSize()) {
                    D4Segmented(
                        options = listOf(SegmentOption("ALL", "全部"), SegmentOption("OPEN", "进行中", 2)),
                        selected = "ALL",
                        onSelect = { picked = it },
                    )
                }
            }
        }
        waitForIdle()
        val bar = onNodeWithTag("d4-segmented").fetchSemanticsNode().boundsInRoot
        val allTab = onNodeWithTag("d4-segment-ALL").fetchSemanticsNode().boundsInRoot
        val openTab = onNodeWithTag("d4-segment-OPEN").fetchSemanticsNode().boundsInRoot
        assertEquals(SegmentDims.BarHeight.toFloat(), bar.height / density.density, 0.5f, "分段条高 30dp")
        assertEquals(SegmentDims.TabHeight.toFloat(), allTab.height / density.density, 0.5f, "页签盒高 26dp")
        assertEquals(SegmentDims.TabHeight.toFloat(), openTab.height / density.density, 0.5f)
        onNodeWithTag("d4-segment-OPEN").performClick()
        waitForIdle()
        assertEquals("OPEN", picked, "点击页签回报选项 id")
    }

    @Test
    fun shellWiringUsesPageMotionSharedSegmentedAndContentFade() {
        fun code(name: String): String =
            File("src/jvmMain/kotlin/canopy/ui/desktop/$name").readText().lineSequence().joinToString("\n") { it.substringBefore("//") }
        val app = code("DesktopV4App.kt")
        assertTrue(app.contains("val pageKey = deskPageKey(section, graphKind, selectedRepo)"), "页面键要由壳状态推出来")
        assertTrue(app.contains("DeskPageEnter(pageKey)"), "内容区要套页面入场图层（摘掉就退回瞬时切换）")
        val overview = code("DesktopV4Overview.kt")
        val milestones = code("DesktopV4Milestones.kt")
        assertTrue(code("DesktopV4Segmented.kt").contains("internal fun D4Segmented("), "分段控件必须只有一处实现")
        assertTrue(overview.contains("D4Segmented("), "综合预览时间跨度要走共享分段控件")
        assertTrue(milestones.contains("D4Segmented("), "里程碑状态桶要走共享分段控件")
        assertFalse(overview.contains("private fun SpanTabs"), "旧 SpanTabs 副本应删掉")
        assertTrue(code("DesktopV4Prefs.kt").contains("ContentFadeEnter(tab"), "偏好页签切换要淡入")
        assertTrue(milestones.contains("ContentFadeEnter(selected?.id"), "里程碑详情切换要淡入")
        val motion = code("DesktopMotion.kt")
        assertFalse(Regex("scaleX|scaleY").containsMatchIn(motion), "页面 / 详情入场只许淡入 + 平移，不许缩放")
        assertFalse(motion.contains("AnimatedContent"), "不做交叉淡入：双组合会双建图谱 WebView")
        assertFalse(code("DesktopV4Style.kt").contains("fun D4Segmented"), "分段控件实现不在样式文件里重复一份")
        // 页面标题统一一档：两页都引用 D4Type.pageTitle（旧 22sp / 24sp 手写值已删）
        assertTrue(overview.contains("style = D4Type.pageTitle"))
        assertTrue(milestones.contains("style = D4Type.pageTitle"))
        assertFalse(overview.contains("fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold"))
    }
}
