package canopy.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 离屏渲染帧率上限的取法（CEF 的 windowless_frame_rate 默认 30，整页 rAF / CSS 过渡 / 画布重绘都被钉在 30Hz；
 * 2026-01-02 真窗口实测 30.0fps、慢帧 0——不是跑不动，是被封顶）。
 */
class WindowlessFrameRateTest {
    @Test
    fun followsTheDisplayRefreshRate() {
        assertEquals(60, windowlessFrameRate(60), "60Hz 的屏：对齐刷新率")
        assertEquals(50, windowlessFrameRate(50), "低于封顶：照刷新率")
        assertEquals(30, windowlessFrameRate(30))
    }

    @Test
    fun unknownRefreshRateFallsBackToSixty() {
        // AWT 在 X11 下读不到 modeline 时 refreshRate 回 0；负数同样是「不知道」
        assertEquals(60, windowlessFrameRate(0))
        assertEquals(60, windowlessFrameRate(-1))
    }

    @Test
    fun cappedAtSixtyOnHighRefreshDisplays() {
        // 本机 100Hz 实测：要 100 时 81fps、最差帧 40ms；要 60 时 59.7fps、慢帧 0——离屏每帧都回 EDT 上传纹理，稳的 60 好过抖的 81
        assertEquals(60, windowlessFrameRate(100))
        assertEquals(60, windowlessFrameRate(144))
        assertEquals(60, windowlessFrameRate(240))
    }

    @Test
    fun neverSlowerThanTheCefDefault() {
        // 低于 30 的读数（误报）不许把页面压到比 CEF 默认还慢
        assertEquals(30, windowlessFrameRate(24))
        assertEquals(30, windowlessFrameRate(1))
    }
}
