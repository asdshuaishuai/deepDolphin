package canopy.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 「场景内叠加层必须登记、WebView 必须让位」的源码守卫。
 *
 * 缺陷（2027-01-01 真窗口实拍）：Ctrl+K 的命令面板被图谱页的 WebView 盖住——SwingPanel 互操作组件是宿主
 * 窗口的 AWT 子组件，永远画在 Compose 场景之上；面板是场景内叠加层。这个层级离屏证不了（离屏没有 AWT 窗口），
 * 只能钉源码：① 凡是画模态遮罩（Palette.Scrim）的场景内叠加层都要登记（OverlayOpen），② WebView 那边
 * 真的看登记、藏组件、取静帧。新增一个遮罩叠加层而忘了登记，这里先红。
 */
class OverlayOverWebViewGuardTest {
    private val mainRoot = File("src/jvmMain/kotlin/canopy")
    private val mainSources: List<File> by lazy {
        assertTrue(mainRoot.isDirectory, "找不到 ${mainRoot.path}（工作目录应是 client/）")
        mainRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun everyScrimOverlayRegistersItself() {
        val offenders = mainSources.filter { f ->
            val text = f.readText()
            codeOnly(text).contains("Palette.Scrim") && !codeOnly(text).contains("OverlayOpen(")
        }
        assertTrue(offenders.isEmpty(), "画了模态遮罩却没登记为场景内叠加层（图谱页的 WebView 会盖住它）：\n" +
            offenders.joinToString("\n") { "  ${it.path}" })
    }

    @Test
    fun webViewYieldsToOverlaysByParkingItsInteropNodeAndShowingAStill() {
        val code = codeOnly(mainSources.single { it.name == "HtmlWebView.kt" }.readText())
        assertTrue(code.contains("SceneOverlays.covered"), "WebView 没看登记：叠加层开着它也不让位")
        assertTrue(code.contains("captureStill"), "没取静帧：叠加层底下是一块空底，不是被压暗的图")
        // 停放的三个要素：按 covered 切换摆放位置、停到屏幕外、回来时放回原位
        assertTrue(Regex("if \\(covered\\) placeable\\.place\\(-PARK_OFFSCREEN").containsMatchIn(code), "让位期间没有把互操作节点停到屏幕外")
        assertTrue(code.contains("else placeable.place(0, 0)"), "叠加层关掉后没放回原位：图谱回不来")
        // 静帧要在挪走之前取：挪走再取只能取到别的
        // （比的是停放那一处，不是常量定义——定义在文件头）
        assertTrue(code.indexOf("captureStill") < code.indexOf("-PARK_OFFSCREEN"), "先取静帧再停放")
    }

    @Test
    fun theOverlaysWeKnowAboutAreAllThere() {
        // 前提守卫：上面那条不是靠「一个遮罩都没有」空转通过的
        val scrimUsers = mainSources.filter { codeOnly(it.readText()).contains("Palette.Scrim") }.map { it.name }.toSet()
        assertEquals(setOf("DesktopV4Palette.kt", "DesktopV4Prefs.kt", "ConfirmDialog.kt"), scrimUsers)
    }

    /**
     * 只看代码：逐行丢掉 `//` 之后的注释，免得解释性注释里的词假通过（第一版用正则剥字符串字面量，
     * 在长文件上栈溢出，还被一个字符字面量 `'"'` 带偏吞掉半份源码——剥注释不需要那么聪明）。
     * 代价：同一行里位于 `http://…` 之后的代码也会被截掉，只会假红、不会假绿。
     */
    private fun codeOnly(text: String): String = text.lineSequence().joinToString("\n") { it.substringBefore("//") }
}
