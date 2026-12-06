// DirectoryPicker.kt —— 目录选择对话框（原生优先，纯目录模式：文件根本不可选）。
//
// 来历（三版）：
// ① 第一版（2026-12-04）AWT FileDialog + 文件名过滤器「只显示目录」——Linux（GTK）上过滤器
//    只过滤**显示**，不限制**选择**：文件照样能点（2026-12-06 用户截图「必须选择具体文件才行」）。
// ② 第二版（同日）Swing JFileChooser 纯目录模式——行为对了，但 Swing 自绘（Metal 浅色、跟桌面主题
//    脱节），用户对比图后反馈「好丑」，要的是第一版那种**原生**对话框的样子。
// ③ 第三版（本文件）：原生优先。桌面系统自有的 python3 + PyGObject（GTK3）能开
//    **Gtk.FileChooserNative 目录选择器**——跟桌面完全同主题的原生对话框，且 GTK 层面就只能选目录。
//    探明的事实（2026-12-06 实测）：本机能用的原生目录选择器**只有这一条**——
//      · AWT FileDialog：项目 JDK 砍掉了 DIRECTORY 常量，setMode(2) 直接抛 IllegalArgumentException
//        （探针实测「illegal file dialog mode」），目录模式写不出来；
//      · zenity：这台机器 4.0.2 是阉割构建，「此对话框不支持 --directory」（--file-selection 才有）；
//      · kdialog / yad / nautilus：本机都没有。
//    没有 python3 + GTK 的机器退回 Swing 纯目录兜底（功能对、外观 Swing 自绘，如实降级）。
//
// 预置推导（选中的起点 = 已填的值）是纯函数 [seedFor]，判据直接钉（DirectoryPickerTest）；
// 取消 / 原生选择器不可用 = null（后者自动落到兜底），调用方不动输入框。
// pickDirectory 在 IO 线程上阻塞等待。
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

/**
 * 打开目录选择对话框；返回选中的目录绝对路径，取消 / 选择器不可用 = null。
 * 原生优先（桌面同主题、只能选目录），没有 python3 + GTK 就退回 Swing 纯目录。
 */
suspend fun pickDirectory(current: String): String? = withContext(Dispatchers.IO) {
    val seed = seedFor(current)
    nativeDirectoryPicker(L10n.t("cmp.scan.pickTitle"), seed) ?: swingDirectoryPicker(L10n.t("cmp.scan.pickTitle"), seed)
}

/**
 * 原生目录选择器：python3 + PyGObject（GTK3）的 Gtk.FileChooserNative（SELECT_FOLDER 动作）。
 * 跟桌面完全同主题，GTK 层面就只能选目录。标题 / 起点目录走**环境变量**传（不进脚本字符串——
 * 路径里带引号之类不会破坏脚本）。不可用（没有 python3 / 没装 GTK / 拉不起）= null，交给兜底；
 * 用户取消 = null。选出的结果再验一道 isDirectory。
 */
private fun nativeDirectoryPicker(title: String, seed: DirectorySeed): String? {
    val script = """
        import os
        import gi
        gi.require_version('Gtk', '3.0')
        from gi.repository import Gtk
        w = Gtk.FileChooserNative(title=os.environ.get('CANOPY_PICK_TITLE', ''),
                                  action=Gtk.FileChooserAction.SELECT_FOLDER)
        d = os.environ.get('CANOPY_PICK_DIR') or '/'
        if os.path.isdir(d):
            w.set_current_folder(d)
        if w.run() == Gtk.ResponseType.OK:
            print(w.get_filename() or '')
        w.destroy()
    """.trimIndent()
    val proc = try {
        ProcessBuilder(
            System.getenv("CANOPY_DIR_PICKER_PYTHON") ?: "python3",
            "-c", script,
        ).redirectErrorStream(false).apply {
            environment()["CANOPY_PICK_TITLE"] = title
            environment()["CANOPY_PICK_DIR"] = seed.directory ?: "/"
        }.start()
    } catch (e: Exception) {
        return null                       // 没有 python3 / 拉不起 → 兜底
    }
    return try {
        // 对话框本身不设超时（选目录是用户自己的节奏）；但整个进程 10 分钟封顶——
        // 挂死（比如显示服务器断了）不能跟着把客户端拖住
        if (!proc.waitFor(600, java.util.concurrent.TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            null
        } else when (proc.exitValue()) {
            0 -> {
                val p = proc.inputStream.bufferedReader().readText().trim()
                p.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.isDirectory }?.absolutePath
            }
            else -> null                    // 脚本里 import 失败（没装 GTK）→ 非 0 退出 → 兜底
        }
    } catch (e: Exception) {
        null
    } finally {
        proc.destroy()
    }
}

/** 兜底：Swing 纯目录模式（列表里只有目录，文件不可选；外观 Swing 自绘，如实降级）。 */
private fun swingDirectoryPicker(title: String, seed: DirectorySeed): String? {
    var chosen: String? = null
    SwingUtilities.invokeAndWait {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = title
            currentDirectory = File(seed.directory ?: "/")
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            chosen = chooser.selectedFile?.absolutePath
        }
    }
    return chosen
}
