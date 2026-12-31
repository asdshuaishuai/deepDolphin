// GitOpArgsTest.kt —— git op 命令行拼装判据（提交对齐引擎的选文件提交）。
//
// 【为什么要有它】2026-12-31 之前本机引擎拒收 --paths（RC=2「未知 flag」），提交单只能「全选才可提交」。
// 引擎补上选文件提交之后（引擎仓 AGENTS.md 不变量 166：--paths a,b 逗号分隔、:(literal) 字面量匹配、
// 勾了却暂存不了的路径整次失败），客户端要把勾选集真发过去。这里钉四件事：
// ① 没给路径不带 flag（整仓提交仍是整仓提交）；② 给了路径 flag 跟在 --message 后面；
// ③ 传了却全是空白直接拒——滤成空串发过去，引擎那边等同于「没给 paths」= add -A 整仓提交悄悄发生；
// ④ 文件名含英文逗号的路径在拼命令行之前就被点名（CLI 表达不出来，让引擎去撞只会得到一句更难懂的错误）。
// 接线单独量：用 /bin/sh 当假引擎把真实 argv 落盘，证明 Engine.gitOp 把 paths 交到了子进程——纯函数绿不等于接上了。

package canopy.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitOpArgsTest {

    @Test
    fun noPathsKeepsTheFullCommitCommandLine() {
        assertEquals(
            listOf("git", "commit", "atlas", "--message", "feat: x"),
            gitOpArgs("commit", "atlas", "feat: x"),
            "没给路径 = 引擎 add -A 全量提交，命令行不变",
        )
        assertEquals(listOf("git", "push", "atlas"), gitOpArgs("push", "atlas", null, emptyList()))
    }

    @Test
    fun pathsAppendOneCommaSeparatedFlag() {
        assertEquals(
            listOf("git", "commit", "atlas", "--message", "feat: x", "--paths", "a.py,b.txt"),
            gitOpArgs("commit", "atlas", "feat: x", listOf("a.py", "b.txt")),
        )
    }

    @Test
    fun pathsAreTrimmedAndBlanksAmongRealOnesDropped() {
        assertEquals(
            listOf("git", "commit", "atlas", "--paths", "b.txt"),
            gitOpArgs("commit", "atlas", null, listOf(" b.txt ", "")),
        )
    }

    @Test
    fun allBlankPathsAreRejectedInsteadOfFallingBackToFullCommit() {
        val e = assertFailsWith<IllegalStateException> { gitOpArgs("commit", "atlas", "m", listOf(" ", "")) }
        assertTrue("整仓" in e.message.orEmpty(), "拒绝的理由要写清后果：${e.message}")
    }

    @Test
    fun commaInFileNameIsNamedBeforeTheCli() {
        assertEquals("x,y.md", gitOpPathsProblem(listOf("a.md", "x,y.md")))
        assertNull(gitOpPathsProblem(listOf("a b.md", "文档/说明.md", "src/dir/b.md")), "空格 / 非 ASCII / 多级目录都表达得了，只有英文逗号不行")
        assertEquals("notes,a.md", gitOpPathsProblem(listOf("notes,a.md", "b.txt")), "点名的是第一个出问题的，方便用户在清单里找到")
        assertNull(gitOpPathsProblem(emptyList()), "没勾东西不是「路径有问题」——那是另一道门（空勾选不可提交）")
    }

    /** 假引擎：把每次调用的 argv 原样落盘（一行一个参数，调用之间空行），再回一份 commit 成功回执。 */
    private fun recordingEngine(record: File): String {
        val f = File.createTempFile("canopy-gitop-engine-", ".sh").apply { deleteOnExit() }
        f.writeText(
            """
            #!/bin/sh
            { printf '%s\n' "$@"; echo; } >> '${record.absolutePath}'
            printf '%s\n' '{"op":"commit","ok":true,"project":"atlas","output":"ok"}'
            """.trimIndent(),
        )
        f.setExecutable(true, false)
        return f.absolutePath
    }

    /** 落盘文件里的第一通调用（一行一个参数，调用之间空行）。 */
    private fun firstCall(record: File): List<String> = record.readText().split("\n\n").first().split("\n")

    @Test
    fun engineHandsThePathsToTheSubprocess() {
        val record = File.createTempFile("canopy-gitop-argv-", ".txt").apply { deleteOnExit(); writeText("") }
        val engine = Engine(recordingEngine(record))
        val r = kotlinx.coroutines.runBlocking { engine.gitOp("commit", "atlas", "feat: x", listOf("a.py", "b.txt")) }
        assertTrue(r.ok)
        assertEquals(listOf("git", "commit", "atlas", "--message", "feat: x", "--paths", "a.py,b.txt", "--json"), firstCall(record))

        record.writeText("")
        kotlinx.coroutines.runBlocking { engine.gitOp("commit", "atlas", "feat: x") }
        assertEquals(listOf("git", "commit", "atlas", "--message", "feat: x", "--json"), firstCall(record), "没给路径就不该有 --paths")
    }
}
