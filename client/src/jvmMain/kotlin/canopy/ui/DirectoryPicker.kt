// DirectoryPicker.kt —— 目录选择对话框（纯目录模式：文件根本不可选）。
//
// 扫描单 / 单个添加的路径输入原本只有手输（2026-12-01 用户：「给一个选择目录的方式不过分吧」）。
// 第一版（2026-12-04）用 AWT FileDialog + 文件名过滤器「只显示目录」——在 Linux（GTK）上过滤器
// 只过滤**显示**，不限制**选择**：文件列表照样能点（2026-12-06 用户截图反馈「必须选择具体文件
// 才行」）。改 Swing JFileChooser 的纯目录模式：列表里只有目录，点目录即选中，文件不存在于
// 可选项里——跨平台都可靠。
//
// 【为什么全平台统一 Swing，不做「Win/Mac 用原生 FileDialog DIRECTORY」】项目 JDK
//（~/.local/jdk 的 jdk-21.0.13.1）的 java.awt.FileDialog **只有 LOAD / SAVE 两个模式常量，
// 没有 DIRECTORY**（javap 实测；2026-12-06）——原生分支在这个构建上写不出来，写了编译都过不了。
//
// 预置推导（选中的起点 = 已填的值）是纯函数 [seedFor]，判据直接钉（DirectoryPickerTest）；
// 取消 = null，调用方不动输入框。pickDirectory 在 IO 线程上阻塞等待；对话框本体经
// invokeAndWait 交给 EDT 显示（Swing 只能从 EDT 碰）。
package canopy.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

/** 预置起点（判据钉 [seedFor]）：目录 → 直接起点；文件 / 不存在 → 父目录 + 文件名；无父可落 → 家目录。 */
internal data class DirectorySeed(val directory: String?, val file: String?)

internal fun seedFor(current: String): DirectorySeed {
    val home = System.getProperty("user.home") ?: "/"
    val cur = File(current.ifBlank { home })
    return when {
        cur.isDirectory -> DirectorySeed(cur.absolutePath, null)
        cur.parentFile?.isDirectory == true -> DirectorySeed(cur.parentFile.absolutePath, cur.name)
        else -> DirectorySeed(home, null)
    }
}

/** 打开目录选择对话框；返回选中的目录绝对路径，取消 = null。 */
suspend fun pickDirectory(current: String): String? = withContext(Dispatchers.IO) {
    val seed = seedFor(current)
    var chosen: String? = null
    SwingUtilities.invokeAndWait {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            // 默认过滤器就是「全部文件」：.config / .local 这类点目录也看得见，不用改
            dialogTitle = L10n.t("cmp.scan.pickTitle")
            currentDirectory = File(seed.directory ?: "/")
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            chosen = chooser.selectedFile?.absolutePath
        }
    }
    chosen
}
