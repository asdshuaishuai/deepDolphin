package canopy.ui

import androidx.compose.runtime.State
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 弹层入场动画的节奏（手动推帧时钟量）：首帧预热（alpha 0.004，真画一遍但看不见）→ 等两帧 → 从 0 淡入到 1；
 * 减少动效时直接到 1。
 *
 * 为什么要有这条：首开时模态的字形与渲染管线都是冷的，首帧真画一遍要 150–300ms；不预热的话 260ms 的淡入
 * 在首帧画完之前就被动画时钟走完——用户看到的是「遮罩先出、模态迟半秒硬蹦出来」（2026-01-02 逐帧实拍）。
 */
@OptIn(ExperimentalTestApi::class)
class OverlayMotionTest {
    private val priorMotion = Motion.reducedMotion

    @AfterTest
    fun restoreMotion() {
        Motion.reducedMotion = priorMotion
    }

    @Test
    fun warmUpFrameIsDrawnAtInvisibleAlphaThenTheFadeRunsFromZero() = runDesktopComposeUiTest {
        Motion.reducedMotion = false
        mainClock.autoAdvance = false
        var state: State<Float>? = null
        setContent { state = overlayAppear(warmUp = true) }
        waitForIdle()
        // 第 0 帧：预热帧——alpha 大于 0（Compose 才会真画）且肉眼不可见
        assertEquals(OVERLAY_WARM_ALPHA, state!!.value, "首帧应是预热帧")
        assertTrue(OVERLAY_WARM_ALPHA > 0f && OVERLAY_WARM_ALPHA <= 1f / 255f, "预热帧的 alpha 必须真画但不可见（8 位 alpha 最小一档）")
        // 预热要等两帧（一帧画、一帧确认上屏）：这两帧里进度不动
        mainClock.advanceTimeByFrame()
        assertEquals(OVERLAY_WARM_ALPHA, state!!.value, "预热第一帧：进度不该动")
        mainClock.advanceTimeByFrame()
        // 预热之后从 0 起步：预热那一帧的 alpha 不许带进动画（否则第一下就是看得见的跳变）
        assertEquals(0f, state!!.value, "淡入应从 0 起步")
        // animateTo 的第一拍只记起点（值仍是 0），第二拍起才推进
        mainClock.advanceTimeByFrame()
        assertEquals(0f, state!!.value, "淡入第一拍：记起点，值不动")
        mainClock.advanceTimeByFrame()
        val early = state!!.value
        assertTrue(early > 0f && early < 1f, "淡入进行中（$early）")
        // 时长 260ms：再 16 帧（267ms）后必须到位；中途的值必须单调不减（淡入不回退）
        var last = early
        repeat(16) {
            mainClock.advanceTimeByFrame()
            assertTrue(state!!.value >= last, "淡入不许回退：$last → ${state!!.value}")
            last = state!!.value
        }
        assertEquals(1f, last, 1e-4f, "260ms 后应到位")
    }

    @Test
    fun withoutWarmUpTheFadeStartsOnTheFirstFrame() = runDesktopComposeUiTest {
        Motion.reducedMotion = false
        mainClock.autoAdvance = false
        var state: State<Float>? = null
        setContent { state = overlayAppear(warmUp = false) }
        waitForIdle()
        assertEquals(0f, state!!.value, "不预热：首帧就是淡入的起点")
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertTrue(state!!.value > 0f, "第二帧应已在淡入（${state!!.value}）")
    }

    @Test
    fun reducedMotionSkipsTheFadeEntirely() = runDesktopComposeUiTest {
        Motion.reducedMotion = true
        mainClock.autoAdvance = false
        var state: State<Float>? = null
        setContent { state = overlayAppear(warmUp = true) }
        waitForIdle()
        assertEquals(1f, state!!.value, "减少动效：不预热、不淡入，直接到位")
    }
}
