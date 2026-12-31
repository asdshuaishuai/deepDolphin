// CommitPathsWiringTest.kt —— 提交单的勾选集真的交到引擎（AppModel → Engine → 子进程 argv）。
//
// 【为什么要有它】GitOpArgsTest 量的是命令行纯函数；但用户点的是提交单上的按钮，中间隔着 AppModel.gitOp。
// 这里用假引擎把每次调用的 argv 落盘，钉两件事：
// ① 勾了子集 → argv 带 `--paths a.py,b.txt`（只提交勾选的），回执 ok；
// ② 勾了文件名含英文逗号的路径 → 引擎**没有被调用**，回执就地说清是哪个路径、怎么办——不替用户改选别的文件。
// 假引擎对 status 回引擎仓契约 fixture（refreshAll 在成功后会跑），别的命令回 UNSUPPORTED。

package canopy.ui

import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommitPathsWiringTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    private fun waitFor(timeoutMs: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(40)
        assertTrue(cond(), "条件在 ${timeoutMs}ms 内未满足")
    }

    private fun calls(record: File): List<List<String>> =
        record.readText().split("\n\n").filter { it.isNotBlank() }.map { it.split("\n") }

    @Test
    fun checkedSubsetReachesTheEngineAsPaths() {
        val fixtures = File("src/jvmTest/resources/fixtures").absoluteFile
        val record = File.createTempFile("canopy-commit-argv-", ".txt").apply { deleteOnExit(); writeText("") }
        val engine = File.createTempFile("canopy-commit-engine-", ".sh").apply { deleteOnExit() }
        engine.writeText(
            """
            #!/bin/sh
            { printf '%s\n' "$@"; echo; } >> '${record.absolutePath}'
            if [ "$1" = "git" ] && [ "$2" = "commit" ]; then
                printf '%s\n' '{"op":"commit","ok":true,"project":"atlas","output":"ok"}'
            elif [ "$1" = "status" ]; then
                cat '${File(fixtures, "status.json").absolutePath}'
            else
                printf '%s\n' '{"code":"UNSUPPORTED","message":"unsupported"}'
                exit 1
            fi
            """.trimIndent(),
        )
        engine.setExecutable(true, false)
        val model = AppModel(engine.absolutePath)
        try {
            model.gitOp("commit", "atlas", "feat: x", listOf("a.py", "b.txt"))
            waitFor { model.gitFeedback.value != null }
            val fb = model.gitFeedback.value!!
            assertTrue(fb.ok, "回执：${fb.text}")
            val argv = calls(record).single { it.firstOrNull() == "git" }
            assertEquals(listOf("git", "commit", "atlas", "--message", "feat: x", "--paths", "a.py,b.txt", "--json"), argv)

            // 带逗号的路径：引擎一次都不该被叫到
            model.gitOp("commit", "atlas", "feat: y", listOf("x,y.md", "b.txt"))
            waitFor { model.gitFeedback.value?.message == "feat: y" }
            val bad = model.gitFeedback.value!!
            assertFalse(bad.ok)
            assertTrue("x,y.md" in bad.text && "取消勾选" in bad.text, "原因 + 下一步：${bad.text}")
            assertEquals(1, calls(record).count { "commit" in it }, "带逗号的那次不该到引擎")
        } finally {
            model.stop()
        }
    }
}
