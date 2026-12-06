// DirectoryPickerTest.kt —— 目录选择器的纯逻辑判据（对话框本体是 CMP 自绘，见 DirectoryPickerDialog.kt）。
//
// ① 预置路径的推导 [seedFor]（「选中的起点 = 已填的值」）：目录 → 直接用作起点；文件/不存在 → 父目录；
//    空 → 用户家目录。判据直接调**生产函数**——早期这文件里揣着一份拷贝，生产逻辑改了这里不红
//    （2026-12-06 顺手改掉）；
// ② 列表排序 [sortDirs]：子目录按名排序且**不区分大小写**（Finder/资源管理器同款——`.config`、
//    `Desktop`、`code` 混排按字面读序，不把大写全排前面）；
// ③ 源码守卫（用户 2026-12-06 最终定调：「采用 cmp 的原生组件，不再使用 OS 原生了，主题风格和
//    客户端统一即可」）——五版 OS 原生路（AWT FileDialog / Swing JFileChooser / Gtk.FileChooserNative /
//    自绘 GTK 对话框 / portal 经 gdbus）全部退役，任何一条字样在源码里回来即红；CMP 自绘的关键件
//    （SheetPresence 弹层、Palette 令牌、subtleLayer 行反馈、IO 线程读目录）必须在位。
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
        assertEquals(DirectorySeed(dir.absolutePath), seedFor(dir.absolutePath), "存在的目录 = 直接起点")
        val file = File(dir, "some-project")   // 不存在的路径：父目录作起点（浏览到那里）
        assertEquals(DirectorySeed(dir.absolutePath), seedFor(file.absolutePath))
        assertEquals(DirectorySeed(home()), seedFor(""), "空输入 = 家目录")
        assertEquals(DirectorySeed(home()), seedFor("/no/such/root/deep/path"), "无父目录可落 = 家目录")
    }

    @Test
    fun directoryListSortsCaseInsensitively() {
        val a = File("/x/alpha")
        val b = File("/x/.config")
        val c = File("/x/Desktop")
        val d = File("/x/code")
        // `.config` 排最前（小写 e < 大写字母的字面序），`Desktop` 与 `code` 按小写比较
        assertEquals(listOf(b, a, d, c), sortDirs(listOf(c, a, b, d)), "按名排序、不区分大小写")
        assertEquals(emptyList(), sortDirs(emptyList()), "空表 = 没有子目录")
    }

    @Test
    fun thePickerIsCmpDrawnNotOsNative() {
        // 用户定调：CMP 自绘组件、主题跟客户端统一，OS 原生一律不许回来。
        // 只查**代码行**（滤掉注释——两个文件头把五版 OS 原生的来历写了一整段，守卫不能咬自己的说明）
        val files = listOf(
            "src/jvmMain/kotlin/canopy/ui/DirectoryPicker.kt",
            "src/jvmMain/kotlin/canopy/ui/DirectoryPickerDialog.kt",
            "src/jvmMain/kotlin/canopy/ui/ScanSheet.kt",
        )
        val code = files.joinToString("\n") { f ->
            java.io.File(f).readLines().filter { it.trimStart().startsWith("//") == false }.joinToString("\n")
        }
        for (banned in listOf(
            "osascript", "powershell", "gdbus", "zenity",
            "JFileChooser", "java.awt.FileDialog", "FileDialog(",
            "FileChooserNative", "Gtk.", "ProcessBuilder",
        )) {
            assertTrue(!code.contains(banned), "OS 原生路已全部退役，字样「$banned」不许在目录选择器里回来")
        }
        for (needed in listOf("SheetPresence", "SheetSurface", "subtleLayer", "Palette.", "Dispatchers.IO", "listDirs")) {
            assertTrue(code.contains(needed), "CMP 自绘的关键件「$needed」必须在位")
        }
    }
}
