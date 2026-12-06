// DirectoryPickerTest.kt —— 目录选择器的纯逻辑判据。
//
// pickDirectory 的对话框交互没法在离屏测试里点；这里钉住它的可测内核：
// ① 预置路径的推导 [seedFor]（「选中的起点 = 已填的值」）：目录 → 直接用作起点；文件/不存在 → 用父目录 +
//    文件名（原生对话框里会预选中它）；空 → 用户家目录。判据直接调**生产函数**——早期这文件里
//    揣着一份拷贝，生产逻辑改了这里不红（2026-12-06 顺手改掉）；
// ② 平台分派 [platformOf]（纯函数）：用户定调（2026-12-06）「无论是 win，还是 mac 都要用系统原始的，
//    linux 也是」「linux 的原生是根据系统的版本来搞的——deepin 他有自己的」——
//    Linux 走 **xdg-desktop-portal 的 FileChooser**（default=dde：deepin 上弹 deepin 文管的目录选择，
//    GNOME/KDE 各自原生——「跟系统版本来」；本机 xdg-desktop-portal-dde 在跑，链路探针实测通过）；
//    macOS 走 osascript `choose folder`（NSOpenPanel）；Windows 走 PowerShell + FolderBrowserDialog
//    （Win32）。前缀匹配：未来系统名也落对分支；
// ③ 源码守卫：三平台的原生路全部接线、每平台只挂一条 Swing 最后防线（原生命令拉不起的 stripped
//    环境才走到，正常机器只见原生对话框、且取消绝不弹第二层）、不许换回 FileDialog（此 JDK 目录
//    模式实抛）/ FileChooserNative（绕 portal）/ 自绘 GTK 对话框（用户：「你用啥 gtk 的」）。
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
    fun platformDispatchFollowsTheUserRuling() {
        // 用户定调：三平台都用系统原生目录选择器——分派不能把平台送错原生路
        assertEquals(PickerPlatform.WINDOWS, platformOf("Windows 11"))
        assertEquals(PickerPlatform.WINDOWS, platformOf("Windows Server 2022"))
        assertEquals(PickerPlatform.WINDOWS, platformOf("Windows 12"), "未来系统名：前缀匹配落对分支")
        assertEquals(PickerPlatform.MAC, platformOf("Mac OS X"))
        assertEquals(PickerPlatform.LINUX, platformOf("Linux"))
        assertEquals(PickerPlatform.LINUX, platformOf(""), "未知系统按 Linux（portal 路）处理")
    }

    @Test
    fun everyPlatformGetsItsNativeFolderPicker() {
        // 三平台的系统原生路全部接线；Swing 只允许作为每平台一条的「最后防线」（3 个分支各一处）；
        // FileDialog（此 JDK 目录模式实抛）、FileChooserNative（绕 portal）、自绘 GTK 对话框
        // （用户点名否掉）都不许回来。
        // 只查**代码行**（滤掉注释——文件头把来历写了一整段，守卫不能咬自己的说明）
        val code = java.io.File("src/jvmMain/kotlin/canopy/ui/DirectoryPicker.kt")
            .readLines().filter { it.trimStart().startsWith("//") == false }.joinToString("\n")
        assertTrue(code.contains("osascript") && code.contains("choose folder"), "macOS：osascript choose folder（NSOpenPanel 原生）")
        assertTrue(code.contains("FolderBrowserDialog"), "Windows：PowerShell + FolderBrowserDialog（Win32 原生）")
        assertTrue(
            code.contains("org.freedesktop.portal.FileChooser.OpenFile") && code.contains("'directory': <true>"),
            "Linux：portal 的 FileChooser OpenFile(directory=true)——选择器跟系统版本来（deepin 弹 deepin 的）",
        )
        assertEquals(3, Regex(Regex.escape("?: swingDirectoryPicker(")).findAll(code).count(),
            "Swing 最后防线每个平台分支只允许一条（取消/成功路径绝不落到它——「两层打开」事故）")
        assertTrue(!code.contains("FileDialog("), "AWT FileDialog 目录模式在此 JDK 实抛，不许走回头路")
        assertTrue(!code.contains("FileChooserNative"), "FileChooserNative 绕 portal 行为不受控，不许走回头路")
        assertTrue(!code.contains("Gtk.FileChooserDialog"), "自绘 GTK 对话框用户点名否掉（deepin 有自己的），不许走回头路")
    }
}
