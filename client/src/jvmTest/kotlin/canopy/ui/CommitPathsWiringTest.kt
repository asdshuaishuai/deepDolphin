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

    private var lastDiag: () -> String = { "" }
    private fun waitFor(timeoutMs: Long = 8000, diag: () -> String = lastDiag, cond: () -> Boolean) {
        lastDiag = diag
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(40)
        assertTrue(cond(), "条件在 ${timeoutMs}ms 内未满足；现场：${diag()}")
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
            elif [ "$1" = "git" ] && [ "$2" = "pull" ]; then
                printf '%s\n' '{"op":"pull","ok":false,"output":"git pull --ff-only 失败：Could not resolve host: github.com","project":"atlas"}'
                exit 1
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
            waitFor(diag = { "busy=${model.busyAction.value} fb=${model.gitFeedback.value} argv=${record.readText()}" }) { model.gitFeedback.value != null }
            // 回执在 finally 之前写：等 busy 落下再发下一条，否则下一条被 busy 挡掉（原先这里偶发 8 秒超时就是这个）
            waitFor { !model.busyAction.value }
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
            waitFor { !model.busyAction.value }

            // 引擎的结构化失败回执（退出码 1 + ok=false）：原因原话进回执与反馈条，不再丢成「引擎退出码 1」。
            // 先等上一步的 busy 落下：回执是在 finally 之前写的，紧接着发起下一个会被 busy 挡掉
            waitFor { !model.busyAction.value }
            model.gitOp("pull", "atlas")
            waitFor(diag = { "busy=${model.busyAction.value} fb=${model.gitFeedback.value} last=${model.lastResult.value} argv=${record.readText()}" }) {
                model.gitFeedback.value?.let { it.op == "pull" } == true
            }
            val pull = model.gitFeedback.value!!
            assertFalse(pull.ok)
            assertEquals("git pull --ff-only 失败：Could not resolve host: github.com", pull.text)
            assertTrue("Could not resolve host" in (model.lastResult.value ?: ""), "反馈条要带引擎原话：${model.lastResult.value}")
        } finally {
            model.stop()
        }
    }
}
