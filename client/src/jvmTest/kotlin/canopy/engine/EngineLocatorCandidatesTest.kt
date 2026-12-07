// EngineLocatorCandidatesTest.kt —— 引擎发现顺序与捆绑包完整性的判据。
//
// 两条教训钉在这里：
//   ① 桌面会话（dde-shell → 菜单启动的客户端）的 PATH 没有 ~/.local/bin；
//      已知位置不能缺席，否则从菜单启动就「检测不到引擎」。
//   ② 客户端自带的引擎包必须完整（启动器 + 真实二进制 + OCR sidecar）。
//      缺 sidecar 的半残包若被当成可用引擎，`dendro delegate` 必然失败，
//      而用户看到的是「找到引擎」——不如跳过它继续找下一份。
package canopy.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EngineLocatorCandidatesTest {

    @Test
    fun packagedRunPrefersItsOwnBundleOverRepoBuildAndPath() {
        val order = EngineLocator.candidateOrder(
            explicit = listOf("/opt/env/cambium"),
            bundled = listOf("/opt/canopy/engine/bin/cambium-engine"),
            repoBuilds = listOf("/repo/cambium/target/release/bin/main"),
            pathNames = listOf("cambium", "moongit", "deepgit"),
            homeLauncher = "/home/u/.local/bin/cambium",
            packaged = true,
        )
        assertEquals(
            listOf(
                "/opt/env/cambium",                                   // 显式覆盖永远第一
                "/opt/canopy/engine/bin/cambium-engine",              // 打包态：自带完整引擎先于 PATH
                "/repo/cambium/target/release/bin/main",
                "cambium", "moongit", "deepgit",
                "/home/u/.local/bin/cambium",                         // 最后兜底（桌面会话 PATH 缺 ~/.local/bin）
            ),
            order,
        )
    }

    @Test
    fun devRunKeepsRepoBuildAheadOfInstalledBundles() {
        val order = EngineLocator.candidateOrder(
            explicit = emptyList(),
            bundled = listOf("/home/u/.local/opt/canopy/engine/bin/cambium-engine"),
            repoBuilds = listOf("/repo/cambium/target/release/bin/main"),
            pathNames = listOf("cambium", "moongit", "deepgit"),
            homeLauncher = "/home/u/.local/bin/cambium",
            packaged = false,
        )
        assertEquals(
            listOf(
                "/repo/cambium/target/release/bin/main",              // gradle run 调试的是仓内构建
                "cambium", "moongit", "deepgit",
                "/home/u/.local/opt/canopy/engine/bin/cambium-engine", // 本机旧安装只作兜底
                "/home/u/.local/bin/cambium",
            ),
            order,
        )
    }

    @Test
    fun onlyCompleteBundlesPassTheFilter() {
        val root = File(System.getProperty("java.io.tmpdir"), "canopy-filter-${System.nanoTime()}")
        fun bundle(name: String, withSidecar: Boolean): File {
            val engine = File(root, name).apply { mkdirs() }
            File(engine, "bin").mkdirs()
            File(engine, "bin/cambium-engine").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
            File(engine, "cambium.bin").apply { writeText("bin"); setExecutable(true) }
            if (withSidecar) File(engine, "opencodereview").apply { writeText("ocr"); setExecutable(true) }
            return File(engine, "bin/cambium-engine")
        }
        val incomplete = bundle("incomplete", withSidecar = false)
        val complete = bundle("complete", withSidecar = true)
        try {
            assertEquals(
                listOf(complete.absolutePath),
                EngineLocator.completeBundles(listOf(incomplete, complete)),
                "半残包必须被过滤掉——留下它 = 选了一个 delegate 必然失败的引擎",
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completeBundleRequiresLauncherBinaryAndSidecar() {
        val root = File(System.getProperty("java.io.tmpdir"), "canopy-bundle-${System.nanoTime()}")
        val engine = File(root, "engine")
        val binDir = File(engine, "bin")
        binDir.mkdirs()
        val launcher = File(binDir, "cambium-engine").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        val binary = File(engine, "cambium.bin").apply { writeText("bin"); setExecutable(true) }
        try {
            assertFalse(EngineLocator.isCompleteEngineBundle(launcher), "缺 sidecar = 不完整（本机旧安装的形态）")
            val sidecar = File(engine, "opencodereview").apply { writeText("ocr"); setExecutable(true) }
            assertTrue(EngineLocator.isCompleteEngineBundle(launcher), "三件套齐全才是完整包")
            sidecar.setExecutable(false)
            assertFalse(EngineLocator.isCompleteEngineBundle(launcher), "sidecar 不可执行不算数")
            sidecar.delete()
            // 隐藏名与 .exe 名是引擎同目录探测接受的形态，完整性判断必须同口径
            File(engine, ".opencodereview").apply { writeText("ocr"); setExecutable(true) }
            assertTrue(EngineLocator.isCompleteEngineBundle(launcher))
            File(engine, ".opencodereview").delete()
            binary.setExecutable(false)
            assertFalse(EngineLocator.isCompleteEngineBundle(launcher), "真实二进制不可执行不算数")
        } finally {
            root.deleteRecursively()
        }
    }
}
