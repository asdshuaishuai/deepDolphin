// SystemMotion.kt —— 桌面系统的「减少动效」偏好探测（对应 Web 的 prefers-reduced-motion）。
//
// 用户设置页显式选择（app.reducedMotion）优先；未配置时按平台系统偏好：
// Linux GNOME 的 enable-animations=false、macOS 的 universalaccess reduceMotion=1。
// 另支持 CANOPY_REDUCED_MOTION=1 环境变量（自动化 / 远程环境显式覆盖）。探测失败一律按「不减少」，
// 绝不因为探测命令超时阻塞启动（看门狗 500ms 必杀）。
package canopy.sysint

import java.util.concurrent.TimeUnit

object SystemMotion {
    /** 纯解析层：测试注入命令输出，不依赖本机装了 gsettings / defaults。 */
    fun interprets(osName: String, env: Map<String, String>, query: (List<String>) -> String?): Boolean {
        if (env["CANOPY_REDUCED_MOTION"] == "1" || env["PREFERS_REDUCED_MOTION"] == "1") return true
        val os = osName.lowercase()
        return when {
            os.contains("mac") || os.contains("darwin") -> {
                val out = query(listOf("defaults", "read", "com.apple.universalaccess", "reduceMotion"))
                out?.trim()?.lowercase() in setOf("1", "true", "yes")
            }
            os.contains("linux") -> {
                val out = query(listOf("gsettings", "get", "org.gnome.desktop.interface", "enable-animations"))
                out?.trim()?.lowercase() == "false"
            }
            else -> false
        }
    }

    fun current(): Boolean = interprets(System.getProperty("os.name").orEmpty(), System.getenv()) { cmd ->
        try {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            if (!p.waitFor(500, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly()
                return@interprets null
            }
            p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().take(256) }
        } catch (_: Exception) {
            null
        }
    }
}
