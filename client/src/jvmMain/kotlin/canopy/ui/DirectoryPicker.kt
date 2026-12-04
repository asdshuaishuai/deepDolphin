// DirectoryPicker.kt —— 目录选择对话框（AWT FileDialog，DIRECTORY 模式）。
//
// 扫描单 / 单个添加的路径输入原本只有手输（2026-12-01 用户：「给一个选择目录的方式不过分吧」）。
// 用 AWT FileDialog 而不是 JFileChooser：前者是系统原生对话框（深游桌面上外观与行为都对），
// 后者是 Swing 画的。setDirectory + setFile 预置当前输入框里的路径（选中的起点 = 已填的值）；
// 取消 = null，调用方不动输入框。阻塞式（setVisible(true)）——必须在 IO 线程调，别卡界面。
package canopy.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.io.File

/** 打开目录选择对话框；返回选中的目录绝对路径，取消 = null。frame = 父窗口（置前用）。 */
suspend fun pickDirectory(current: String): String? = withContext(Dispatchers.IO) {
    val dialog = FileDialog(java.awt.Frame(), L10n.t("cmp.scan.pickTitle"), FileDialog.LOAD)
    dialog.setFilenameFilter { dir, name -> File(dir, name).isDirectory }
    val cur = File(current.ifBlank { System.getProperty("user.home") ?: "/" })
    if (cur.isDirectory) {
        dialog.setDirectory(cur.absolutePath)
    } else if (cur.parentFile?.isDirectory == true) {
        dialog.setDirectory(cur.parentFile.absolutePath)
        dialog.setFile(cur.name)
    } else {
        dialog.setDirectory(File(System.getProperty("user.home") ?: "/").absolutePath)
    }
    dialog.isVisible = true
    val dir = dialog.directory
    val file = dialog.file
    when {
        dir == null -> null
        file == null -> dir                       // 只选了目录（部分平台不给 file）
        else -> File(dir, file).takeIf { it.isDirectory }?.absolutePath ?: dir
    }
}
