// DirectoryPicker.kt —— 目录选择对话框：**每个平台都用那个平台的系统原生目录选择器**（纯目录：文件根本不可选）。
//
// 来历（六版；用户 2026-12-06 定调：「无论是 win，还是 mac 都要用系统原始的，linux 也是」、
// 「linux 的原生是根据系统的版本来搞的，你看 deepin，他有自己的，你用啥 gtk 的」）：
// ① AWT FileDialog + 过滤器——GTK 上过滤器只管**显示**不管**选择**，文件照样能点；
// ② Swing JFileChooser——行为对但 Swing 自绘（Metal 浅色），用户：「好丑」；
// ③ FileChooserNative + 取消落 Swing 兜底——绕 portal 且取消又弹第二层（用户：「为啥会两层打开」）；
// ④ python3 + FileChooserDialog——只在 Linux 原生，且用户明确否掉 GTK：deepin 有自己的选择器；
// ⑤ 平台分派但 Linux 固定 GTK——同上被否；
// ⑥ 本版：**Linux 走 xdg-desktop-portal 的 FileChooser 接口**（`default=dde` + 本机 xdg-desktop-portal-dde
//    在跑——deepin 上弹的就是 deepin 文管的目录选择器，即用户图 1 的样子；GNOME 上弹 GTK 的、KDE 上弹
//    KDE 的：**跟系统版本来**，这正是 portal 存在的意义）。mac / Windows 各用系统自带的：
//      macOS   → osascript `choose folder`（NSOpenPanel 原生，零依赖）；
//      Windows → PowerShell + WinForms FolderBrowserDialog（Win32 原生，零依赖）。
//    每个平台**只弹自己那一个**对话框：取消 = 直接结束（结构上不存在第二层）。只有本平台原生路
//    根本拉不起（stripped 环境，正常机器走不到）才落 Swing 纯目录最后防线保功能。
//
// 探明的事实（2026-12-06 实测，谁再动这条路先读）：
//   · AWT FileDialog 目录模式：项目 JDK 无 DIRECTORY 常量，setMode(2) 实抛 IllegalArgumentException；
//   · zenity：本机 4.0.2 阉割构建，「此对话框不支持 --directory」；
//   · portal：`gdbus introspect` 确认 org.freedesktop.portal.FileChooser.OpenFile 在；链路探针实测
//     （call → handle 返回 → 桌面弹出 deepin 目录选择 → Request.Close 可关）。
//
// 预置推导（选中的起点 = 已填的值）是纯函数 [seedFor]，平台分派是纯函数 [platformOf]，
// 判据直接钉（DirectoryPickerTest）。取消 / 不可用都返回 null（调用方不动输入框）。
// pickDirectory 在 IO 线程上阻塞等待。
package canopy.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

/** 有原生目录选择器的平台（判据钉 [platformOf]）。 */
internal enum class PickerPlatform { WINDOWS, MAC, LINUX }

/** 平台分派（纯函数）：前缀匹配——未来新系统名（Windows 12、macOS 2x）也要落在对的原生分支。 */
internal fun platformOf(osName: String): PickerPlatform {
    val n = osName.trim().lowercase()
    return when {
        n.startsWith("windows") -> PickerPlatform.WINDOWS
        n == "mac os x" -> PickerPlatform.MAC
        else -> PickerPlatform.LINUX
    }
}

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

/** 打开目录选择对话框；返回选中的目录绝对路径，取消 / 原生路拉不起（已自动落最后防线）= null。 */
suspend fun pickDirectory(current: String): String? = withContext(Dispatchers.IO) {
    val seed = seedFor(current)
    val title = L10n.t("cmp.scan.pickTitle")
    when (platformOf(System.getProperty("os.name") ?: "")) {
        PickerPlatform.MAC -> macDirectoryPicker(title, seed) ?: swingDirectoryPicker(title, seed)
        PickerPlatform.WINDOWS -> windowsDirectoryPicker(title, seed) ?: swingDirectoryPicker(title, seed)
        PickerPlatform.LINUX -> linuxDirectoryPicker(title, seed) ?: swingDirectoryPicker(title, seed)
    }
}

/**
 * macOS：osascript `choose folder`——NSOpenPanel 原生文件夹选择器（系统自带零依赖）。
 * 目录 / 提示文案走 **argv** 传（不拼进脚本字符串）。取消（-128）→ null。
 */
private fun macDirectoryPicker(title: String, seed: DirectorySeed): String? {
    val script = """
        on run argv
        set d to item 1 of argv
        set t to item 2 of argv
        POSIX path of (choose folder with prompt t default location (POSIX file d as alias))
        end run
    """.trimIndent()
    val proc = try {
        ProcessBuilder("osascript", "-e", script, "--", seed.directory ?: "/", title).start()
    } catch (e: Exception) {
        return null
    }
    return runProcess(proc) { out ->
        val p = out.trim().removeSuffix("/")
        File(p).takeIf { it.isDirectory }?.absolutePath
    }
}

/**
 * Windows：PowerShell + WinForms FolderBrowserDialog——Win32 系统目录对话框（系统自带零依赖）。
 * 目录 / 提示文案走**环境变量**传。取消 → 无输出退出 0 → null。
 */
private fun windowsDirectoryPicker(title: String, seed: DirectorySeed): String? {
    val ps = """
        Add-Type -AssemblyName System.Windows.Forms | Out-Null
        ${'$'}f = New-Object System.Windows.Forms.FolderBrowserDialog
        ${'$'}f.SelectedPath = ${'$'}env:CANOPY_PICK_DIR
        ${'$'}f.Description = ${'$'}env:CANOPY_PICK_TITLE
        if (${'$'}f.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output ${'$'}f.SelectedPath }
    """.trimIndent()
    val proc = try {
        ProcessBuilder(
            "powershell", "-NoProfile", "-NonInteractive", "-STA", "-Command", ps,
        ).redirectErrorStream(false).apply {
            environment()["CANOPY_PICK_TITLE"] = title
            environment()["CANOPY_PICK_DIR"] = seed.directory ?: "/"
        }.start()
    } catch (e: Exception) {
        return null
    }
    return runProcess(proc) { out ->
        val p = out.trim()
        if (p.isEmpty()) null else File(p).takeIf { it.isDirectory }?.absolutePath
    }
}

/**
 * Linux：**xdg-desktop-portal 的 FileChooser 接口**（`gdbus` 编排，系统自带零额外依赖）。
 * default portal 在 deepin 上是 dde → 弹 deepin 文管的目录选择器（用户图 1 的样子）；GNOME/KDE 各自
 * 的 portal 后端弹各自的原生选择器——**跟系统版本来**。`directory=true` 保证只能选目录。
 * 编排：后台 `gdbus monitor` 等该服务的 Response 信号（结果在里面，file:// 列表），前台 call 发起；
 * 取消（response=1 或无 uris）→ null；选完 → file:// 解码 + isDirectory 验证。
 */
private fun linuxDirectoryPicker(title: String, seed: DirectorySeed): String? {
    val dirBytes = (seed.directory ?: "/").toByteArray(Charsets.UTF_8) + 0
    val options = "{'handle_token': <'canopy_pick'>, 'directory': <true>, " +
        "'current_folder': <[${dirBytes.joinToString(",")}]>}"
    val monitor = try {
        ProcessBuilder("gdbus", "monitor", "--session", "--dest", "org.freedesktop.portal.Desktop")
            .redirectErrorStream(false)
            .start()
    } catch (e: Exception) {
        return null
    }
    return try {
        val call = try {
            ProcessBuilder(
                "gdbus", "call", "--session",
                "--dest", "org.freedesktop.portal.Desktop",
                "--object-path", "/org/freedesktop/portal/desktop",
                "--method", "org.freedesktop.portal.FileChooser.OpenFile",
                "", title, options,
            ).redirectErrorStream(false).start()
        } catch (e: Exception) {
            return null
        }
        // call 是同步的（返回 handle 即对话框已起）
        val callOut = call.inputStream.bufferedReader().readText()
        if (!call.waitFor(30, java.util.concurrent.TimeUnit.SECONDS) || call.exitValue() != 0) {
            call.destroyForcibly()
            return null                              // portal 不在 / 拉不起 → 最后防线
        }
        val handle = Regex("/org/freedesktop/portal/desktop/request/[^'\"]+")
            .find(callOut)?.value ?: return null     // 没有 handle = 没弹出来 → 最后防线
        // 等 Response 信号（用户选择 / 取消）；600s 封顶——挂死不拖住客户端
        val deadline = System.currentTimeMillis() + 600_000L
        val reader = monitor.inputStream.bufferedReader()
        var seenResponse = false
        var line: String?
        while (System.currentTimeMillis() < deadline) {
            line = reader.readLine() ?: break        // monitor 死了 → null
            if ("Response" in line) seenResponse = true
            if (seenResponse) {
                val m = Regex("\"file://[^\"]*\"|'file://[^']*'|file://[^\\s,)]+").find(line)
                if (m != null) {
                    val uri = m.value.trim('"', '\'').removePrefix("file://")
                    val p = try {
                        java.net.URI("file://$uri").path ?: uri
                    } catch (e: Exception) {
                        java.net.URLDecoder.decode(uri, Charsets.UTF_8)
                    }
                    File(p).takeIf { it.isDirectory }?.absolutePath?.let {
                        return it                     // 选到了
                    }
                }
                // Response 里没有 file:// = 用户取消（response=1）→ null（绝不再弹第二层）
                if (line.contains("uint32 1")) return null
            }
        }
        null                                      // 超时：用户没选完
    } catch (e: Exception) {
        null
    } finally {
        try {
            monitor.destroyForcibly()
        } catch (e: Exception) {
        }
    }
}

/** 原生子进程的公共收尾：限时等退出 → 读 stdout 交 [use] 解析 → 读掉 stderr 防管道塞住。 */
private inline fun runProcess(proc: Process, use: (stdout: String) -> String?): String? {
    return try {
        if (!proc.waitFor(600, java.util.concurrent.TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            null                                   // 挂死：不拖住客户端
        } else if (proc.exitValue() != 0) {
            proc.errorStream.bufferedReader().readText()  // 读掉 stderr 防管道塞住
            null                                   // 用户取消 / 脚本失败 → 结束
        } else {
            use(proc.inputStream.bufferedReader().readText())
        }
    } catch (e: Exception) {
        null
    } finally {
        proc.destroy()
    }
}

/**
 * 最后防线：本平台的原生路根本拉不起（stripped 环境，正常机器永远走不到）时保功能——
 * Swing 纯目录模式（列表里只有目录，文件不可选）。外观是 Swing 自绘，用户已否过两次；
 * 放这里的唯一理由是「选不了目录」比「样子降级」更糟。真走到这一步要在反馈里如实说。
 */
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
