package canopy.ui

import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import javax.swing.JPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 场景内叠加层 vs WebView 互操作组件的层级（机理见 SceneOverlays）。
 * 「叠加层画在静帧之上」是 AWT 的绘制顺序，离屏证不了；这里钉能钉的三件：
 * 登记计数、组件树里找得到 WebView 的 AWT 组件、静帧确实取到了组件的画面。
 */
class SceneOverlaysTest {
    @AfterTest
    fun reset() = SceneOverlays.reset()

    @Test
    fun coveredWhileAnyOverlayIsOpenAndNeverNegative() {
        assertFalse(SceneOverlays.covered)
        SceneOverlays.inc()
        assertTrue(SceneOverlays.covered, "一层开着就盖")
        SceneOverlays.inc()
        SceneOverlays.dec()
        assertTrue(SceneOverlays.covered, "两层开着关一层，还有一层")
        SceneOverlays.dec()
        assertFalse(SceneOverlays.covered, "都关了就不盖")
        SceneOverlays.dec()
        assertFalse(SceneOverlays.covered, "多减一次不许翻成负数后永远为真")
    }

    @Test
    fun webViewComponentIsRecognisedByItsPackageOnly() {
        assertTrue(isWebViewClassName("org.cef.browser.CefBrowserOsr\$UIComponent"), "java-cef 的 uiComponent")
        assertTrue(isWebViewClassName("dev.datlag.kcef.KCEFPanel"), "KCEF 自己的包装")
        assertFalse(isWebViewClassName("javax.swing.JPanel"))
        assertFalse(isWebViewClassName("org.cefthing.Fake"), "前缀要带点：org.cef 不是 org.cef.")
        assertFalse(isWebViewClassName("canopy.ui.webpanel"), "不按小写子串猜")
    }

    @Test
    fun findComponentsWalksTheWholeTreeDepthFirst() {
        val needle = object : JPanel() {}
        val root = JPanel()
        val branch = JPanel()
        val leaf = JPanel()
        leaf.add(needle)
        branch.add(JPanel())
        branch.add(leaf)
        root.add(JPanel())
        root.add(branch)
        assertEquals(listOf<Component>(needle), findComponents(root) { it === needle })
        assertEquals(emptyList(), findComponents(root) { false })
        assertEquals(emptyList(), findComponents(null) { true }, "没有宿主窗口（离屏测试）就什么也不动")
    }

    @Test
    fun captureStillPaintsWhatAnOrdinaryComponentPaints() {
        val panel = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                g.color = Color(12, 34, 56)
                g.fillRect(0, 0, width, height)
            }
        }
        panel.setSize(40, 30)
        assertEquals(Color(12, 34, 56).rgb, captureStill(panel)!!.getRGB(20, 15), "画得出画面的组件：静帧就是它自己的画面，不碰屏幕")
    }

    @Test
    fun captureStillGivesUpWhenTheComponentPaintsNothingAndIsNotOnScreen() {
        // GLCanvas 那类组件 paint 出来是空图 → 要退回屏幕取色；而没在屏上（离屏测试）连矩形都报不出来 → 如实 null
        // 不透明面板会由 UI 委托刷背景色，要的是真不画东西的面板
        val blank = JPanel().apply { isOpaque = false }
        blank.setSize(20, 20)
        assertFalse(captureComponent(blank)?.let(::hasVisiblePixels) ?: true, "不画东西的面板：paint 出来全透明（前提守卫）")
        assertNull(captureStill(blank), "空图 + 没在屏上 → 不编一张静帧")
    }

    @Test
    fun captureComponentPaintsWhatTheComponentPaints() {
        val panel = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                g.color = Color(12, 34, 56)
                g.fillRect(0, 0, width, height)
            }
        }
        assertNull(captureComponent(panel), "没布局（0×0）就取不到静帧，不编一张")
        panel.setSize(40, 30)
        val img = captureComponent(panel)!!
        assertEquals(40, img.width)
        assertEquals(30, img.height)
        assertEquals(Color(12, 34, 56).rgb, img.getRGB(20, 15), "静帧就是组件自己的画面")
    }
}
