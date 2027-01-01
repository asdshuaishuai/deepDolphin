package canopy.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 捆绑引擎的启动器必须给仓颉运行时一个够用的堆（`cjHeapSize`）。
 *
 * 2027-01-01 真窗口核验抓到：gameflow（18MB payload）在客户端里出不来图谱，CLI 复跑只报一句「内部错误」，
 * `--verbose` 才看得到 `OutOfMemoryError`——旧引擎同样崩。默认堆偏小是引擎的已知边界（引擎 AGENTS.md
 * 「cjHeapSize」一节），引擎自己的 `scripts/cambium.sh` / `install.sh` 启动器都注入 1gb，捆绑启动器漏了这一行。
 * `cjHeapSize` 只在进程启动前生效，程序自己改不了——所以钉的是启动器脚本的文本，不是运行期行为。
 */
class EngineLauncherScriptTest {
    private fun launcherBody(): String {
        val script = File("scripts/package-device.sh")
        assertTrue(script.isFile, "找不到 scripts/package-device.sh（工作目录应是 client/）")
        val text = script.readText()
        val marker = "<<'LAUNCH'"
        val start = text.indexOf(marker)
        assertTrue(start >= 0, "启动器 heredoc 的起点没了")
        val body = text.substring(start + marker.length)
        val end = body.indexOf("\nLAUNCH\n")
        assertTrue(end >= 0, "启动器 heredoc 没有收尾")
        return body.substring(0, end)
    }

    @Test
    fun bundledEngineLauncherSetsRuntimeHeapWithoutOverridingTheCaller() {
        val body = launcherBody()
        val line = body.lineSequence().singleOrNull { it.contains("cjHeapSize") && !it.trimStart().startsWith("#") }
        assertNotNull(line, "启动器里没有设置 cjHeapSize——大仓库的图谱渲染会在默认堆下 OutOfMemoryError")
        assertTrue(line.contains("\${cjHeapSize:-"), "必须带默认值而不是覆盖：调用方显式设置时要原样保留")
        val m = Regex("""\$\{cjHeapSize:-([0-9]+)([kmg]b)}""").find(line)
            ?: fail("cjHeapSize 的默认值要带单位 kb / mb / gb（引擎 AGENTS.md：不带单位会被静默忽略）：$line")
        val (n, unit) = m.destructured
        val mb = when (unit) {
            "kb" -> n.toLong() / 1024
            "mb" -> n.toLong()
            else -> n.toLong() * 1024
        }
        assertTrue(mb in 512..2048, "默认堆应在 512mb–2gb（引擎实测大仓库的最小可用值是 512mb）：$line")
        // 必须在 exec 之前导出——cjHeapSize 只在进程启动前生效
        assertTrue(body.indexOf("cjHeapSize") < body.indexOf("exec env"), "cjHeapSize 要在 exec 之前 export")
    }

    @Test
    fun bundledEngineLauncherStillPointsOcrAtTheBundledSidecar() {
        // 同一个启动器里的另一条既有约定：sidecar 给绝对路径，PATH 上另一份不顶替（引擎 AGENTS.md「OCR 委托 sidecar」）
        val body = launcherBody()
        // 原始字符串里的 $ 也是模板前缀：字面量美元符要写成 ${'$'}
        val dollar = "${'$'}"
        assertTrue(body.contains("export CAMBIUM_OCR_BIN=\"${dollar}{CAMBIUM_OCR_BIN:-${dollar}DIR/opencodereview}\""), body)
    }
}
