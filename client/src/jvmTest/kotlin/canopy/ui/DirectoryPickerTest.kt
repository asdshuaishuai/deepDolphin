// DirectoryPickerTest.kt —— 目录选择器的纯逻辑判据。
//
// pickDirectory 的对话框交互没法在离屏测试里点；这里钉住它的可测内核：
// ① 预置路径的推导 [seedFor]（「选中的起点 = 已填的值」）：目录 → 直接用作起点；文件/不存在 → 用父目录 +
//    文件名（原生对话框里会预选中它）；空 → 用户家目录。判据直接调**生产函数**——早期这文件里
//    揣着一份拷贝，生产逻辑改了这里不红（2026-12-06 顺手改掉）；
// ② 纯目录模式不退回文件模式：AWT 的 FileDialog + 文件名过滤器只管**显示**不管**选择**（Linux 上
//    文件照样能选，2026-12-06 用户截图反馈）；项目 JDK 的 FileDialog 又没有 DIRECTORY 常量、
//    setMode(2) 实抛 IllegalArgumentException（探针实测），原生 AWT 目录模式写不出来；
//    本机 zenity 是阉割构建（「此对话框不支持 --directory」）。第三版起选择器是「原生优先」：
//    桌面系统自有的 python3 + PyGObject（GTK3）开 Gtk.FileChooserNative 的 SELECT_FOLDER——
//    跟桌面完全同主题（用户要的「图 1 那种样子」）、GTK 层面只能选目录；没有 python3 + GTK 的
//    机器退回 JFileChooser 纯目录兜底。两条路都必须保证**选不出文件**，且返回结果再过一道
//    isDirectory 守卫（源码级，防有人换成文件模式）；
package canopy.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DirectoryPickerTest {
    private fun home(): String = System.getProperty("user.home")

    @Test
    fun seedFollowsTheTypedPath() {
        val dir = File(home(), ".local").apply { assertTrue(isDirectory) }
        assertEquals(DirectorySeed(dir.absolutePath, null), seedFor(dir.absolutePath), "存在的目录 = 直接起点")
        val file = File(dir, "some-project")   // 不存在的路径：父目录 + 文件名（对话框里预选中）
        val seed = seedFor(file.absolutePath)
        assertEquals(dir.absolutePath, seed.directory)
        assertEquals("some-project", seed.file)
        assertEquals(DirectorySeed(home(), null), seedFor(""), "空输入 = 家目录")
        assertEquals(DirectorySeed(home(), null), seedFor("/no/such/root/deep/path"), "无父目录可落 = 家目录")
    }

    @Test
    fun thePickerIsDirectoryOnly() {
        // FileDialog + 文件名过滤器 = 文件可被选中的那条弯路（已出过事故）；「好丑」的 Swing 外观也是
        // 一版教训。现在：原生 python3+GTK 的 SELECT_FOLDER 目录选择器优先、JFileChooser 纯目录兜底，
        // 两条路都选不出文件。
        // 只查**代码行**（滤掉注释——文件头把 FileDialog 的来历写了一整段，守卫不能咬自己的说明）
        val code = java.io.File("src/jvmMain/kotlin/canopy/ui/DirectoryPicker.kt")
            .readLines().filter { it.trimStart().startsWith("//") == false }.joinToString("\n")
        assertTrue(
            code.contains("Gtk.FileChooserAction.SELECT_FOLDER"),
            "原生分支必须是 GTK 的 SELECT_FOLDER（桌面同主题、只能选目录）",
        )
        assertTrue(
            code.contains("JFileChooser.DIRECTORIES_ONLY"),
            "没有 python3+GTK 时兜底必须是 JFileChooser 的纯目录模式（文件不可选）",
        )
        assertTrue(
            code.contains("isDirectory"),
            "选出的结果必须再过一道 isDirectory 守卫（防哪条路漏进文件）",
        )
        assertTrue(
            !code.contains("FileDialog("),
            "AWT FileDialog 的目录模式在这个 JDK 上不存在 / 只管显示不管选择，不许再走回头路",
        )
    }
}
