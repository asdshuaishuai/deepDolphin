// DirectoryPicker.kt —— 目录选择的纯逻辑层（对话框本体在 DirectoryPickerDialog.kt，CMP 自绘）。
//
// 来历（七版；最终由用户 2026-12-06 定调收束：「选择文件目录这个统一一下，采用 cmp 的原生组件，
// 不再使用 OS 原生了，主题风格和客户端统一即可」）：
// ① AWT FileDialog + 文件名过滤器——GTK 上过滤器只管**显示**不管**选择**，文件照样能点；
// ② Swing JFileChooser——行为对但 Metal 自绘，用户：「好丑」；
// ③ FileChooserNative + 取消落 Swing 兜底——绕 portal 且取消又弹第二层（用户：「为啥会两层打开」）；
// ④ python3 + 自绘 GTK 对话框——用户：「deepin 他有自己的，你用啥 gtk 的」；
// ⑤ 平台分派三原生（osascript / PowerShell / portal 经 gdbus）——mac/win 的路没法在开发机上验证，
//    且 portal 版栽在 gdbus monitor 的 stdout 块缓冲上（Response 读不到 = 「选不上」）；
// ⑥⑥b portal 版两轮迭代——同上被「统一自绘」一锤定音；
// ⑦ 本版：**全部 OS 原生路退场**，对话框用 CMP 组件自绘（SheetPresence 弹层、Palette 令牌、
//    subtleLayer 行反馈）——跨平台一致、纯目录、主题统一。这里只剩可测的纯逻辑。
//
// 判据：DirectoryPickerTest 钉 [seedFor] 预置推导与 [sortDirs] 排序，源码守卫钉
// 「OS 原生命令不许回来」（osascript / powershell / gdbus / JFileChooser / FileDialog 全禁字样）。
package canopy.ui

import java.io.File

/** 预置起点（判据钉 [seedFor]）：目录 → 直接起点；文件 / 不存在 → 父目录；无父可落 → 家目录。 */
internal data class DirectorySeed(val directory: String?)

internal fun seedFor(current: String): DirectorySeed {
    val home = System.getProperty("user.home") ?: "/"
    val cur = File(current.ifBlank { home })
    return when {
        cur.isDirectory -> DirectorySeed(cur.absolutePath)
        cur.parentFile?.isDirectory == true -> DirectorySeed(cur.parentFile.absolutePath)
        else -> DirectorySeed(home)
    }
}

/**
 * 排序（纯函数，判据钉）：子目录按名字排序——**不区分大小写**（Finder/资源管理器同款：
 * `.config`、`Desktop`、`code` 混排时按字面读序而不是把大写全排前面）。
 */
internal fun sortDirs(entries: List<File>): List<File> = entries.sortedBy { it.name.lowercase() }

/**
 * 当前目录下的子目录。null = **读不出来**（IO 错 / 无权限）——与「没有子目录」（空列表）分开说
 * （诚实降级纪律：读不出来不许冒充空）。只读浏览，不写盘（客户端零业务数据写入纪律）。
 * IO 线程调。
 */
internal fun listDirs(dir: File): List<File>? {
    val entries = try {
        dir.listFiles() ?: return null        // IO / 权限问题：listFiles 给 null
    } catch (e: Exception) {
        return null
    }
    return sortDirs(entries.filter { it.isDirectory })
}
