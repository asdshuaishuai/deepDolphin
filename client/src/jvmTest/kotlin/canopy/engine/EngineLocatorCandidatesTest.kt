// EngineLocatorCandidatesTest.kt —— 引擎发现顺序的判据（桌面会话 PATH 缺 ~/.local/bin 的教训）。
//
// EngineLocator.candidates() 的候选里「字符串路径」（用户级 / 系统级已知位置）必须恒在：
// 它们在 resolve() 里做 canExecute 校验，不存在就自动跳过——恒在无害、缺席有害
// （桌面会话的 PATH 没有 ~/.local/bin，从菜单启动的客户端此前就因此「检测不到引擎」）。
// 环境变量与仓内构建候选受环境影响，不在此钉。
package canopy.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EngineLocatorCandidatesTest {
    @Test
    fun knownUserAndSystemLocationsAreAlwaysCandidates() {
        val candidates = EngineLocator.candidates()
        val home = System.getProperty("user.home")
        // 尾部四个已知位置，顺序固定（捆绑 → 用户级 → 系统级 → 家目录入口）
        assertEquals(
            listOf(
                "$home/.local/opt/canopy/engine/bin/cambium-engine",
                "/opt/canopy/engine/bin/cambium-engine",
                "$home/.local/bin/cambium",
            ),
            candidates.takeLast(3).map { it },
            "已知位置候选恒在（resolve 时做存在性校验）——缺席 = 菜单启动检测不到引擎",
        )
        assertTrue(candidates.contains("cambium"), "PATH 候选仍在（显式安装优先于已知位置）")
        // 本机当前（安装了用户级捆绑引擎）：第一个能 resolve 的必须是它
        val resolved = candidates.mapNotNull { EngineLocator.forTestResolve(it) }
        assertTrue(
            resolved.first().startsWith("$home/.local/opt/canopy/engine") || resolved.first() == "$home/.local/bin/cambium",
            "本机（用户级安装）应解析到用户级引擎，实际：${resolved.firstOrNull()}",
        )
    }
}
