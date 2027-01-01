package canopy.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 「动画流畅度」批（2026-01-02）的源码守卫：三处接线都是一行代码的事，丢了也不报错、只是悄悄退回卡顿——
 *   ① WebView 的离屏帧率上限：CEF 默认 30，只有浏览器实例上的 setWindowlessFrameRate 能改（真窗口 rAF 实测 30.0 → 59.7fps）；
 *   ② 命令面板 / 偏好模态的入场：首帧预热再淡入 + 上浮，遮罩跟模态一起淡入（原先面板硬蹦、模态首开被首帧吞掉）；
 *   ③ GC：默认 G1 在 8GB 堆下一次 young 回收停 15–58ms、整堆停到 163ms，落进 260ms 的动画里就是掉帧；
 *      ZGC 同一序列累计停顿 0.2ms。它写在 Gradle 的 jvmArgs 里（落进 jpackage 的 java-options 与 run 任务）。
 * 这三件事离屏都量不出来，只能钉源码；真实的数字见 docs/ui-cmp/2027-01-02-motion/ 与 client/PLAN.md。
 */
class MotionWiringGuardTest {
    private val mainRoot = File("src/jvmMain/kotlin/canopy")

    private fun codeOnly(text: String): String = text.lineSequence().joinToString("\n") { it.substringBefore("//") }

    private fun source(name: String): String {
        val f = mainRoot.walkTopDown().single { it.isFile && it.name == name }
        return codeOnly(f.readText())
    }

    @Test
    fun webViewRaisesTheOffscreenFrameRateToTheDisplayRefreshRate() {
        val code = source("HtmlWebView.kt")
        assertTrue(
            code.contains("setWindowlessFrameRate(windowlessFrameRate(displayRefreshRate()))"),
            "WebView 没把离屏帧率上限对齐显示器：CEF 默认 30，整页 rAF / CSS 过渡都钉在 30Hz",
        )
        // 浏览器在组合时创建，首次组合还是 null：必须等它出现再设，直接读一次是设不上的
        assertTrue(code.contains("snapshotFlow { webViewState.nativeWebView }"), "必须在浏览器实例出现后设帧率（首次组合时它还是 null）")
        // 窗口化渲染在 Linux 下不可用（2026-01-02 真窗口：窗口一变尺寸原生子窗口不跟随，整块黑）——只许离屏
        assertTrue(code.contains("offScreenRendering = true"), "Linux 下只能离屏渲染：窗口化模式 resize 后黑屏")
    }

    @Test
    fun paletteAndPrefsWarmUpFirstFrameThenFadeInTogetherWithTheirScrim() {
        for (name in listOf("DesktopV4Palette.kt", "DesktopV4Prefs.kt")) {
            val code = source(name)
            assertTrue(code.contains("overlayAppear(warmUp = true)"), "$name 的入场没用 overlayAppear 预热首帧：首开会被首帧吞掉")
            assertTrue(code.contains("overlayAppearLayer(appear)"), "$name 的面板没挂入场图层")
            assertTrue(code.contains("graphicsLayer { alpha = appear.value }"), "$name 的遮罩没跟模态一起淡入（遮罩先蹦出来就是卡顿的观感来源）")
            // 入场图层里不许缩放：每帧都把整块面板按新比例重新光栅化（实拍只出 5–6 帧，只淡入出 9 帧）。
            // 只盯「同一个 graphicsLayer 块里既读 appear 又写 scaleX」——主题卡的悬停抬升本来就带缩放，是另一回事
            assertTrue(!Regex("graphicsLayer\\s*\\{[^}]*appear\\.value[^}]*scaleX").containsMatchIn(code), "$name 入场图层里不许缩放")
        }
        assertTrue(!Regex("scaleX|scaleY").containsMatchIn(source("OverlayMotion.kt")), "入场图层只许淡入 + 平移")
    }

    @Test
    fun packagedAppAndDevRunBothUseZgc() {
        val gradle = File("build.gradle.kts").readText()
        // 两处：compose.desktop.application.jvmArgs（落进 jpackage 的 java-options + run 任务）与 JavaExec 的兜底
        assertEquals(2, Regex("""jvmArgs\("-XX:\+UseZGC"\)""").findAll(gradle).count(), "GC 必须是 ZGC（G1 的停顿实达 15–163ms，吃掉弹层动画）")
    }
}
