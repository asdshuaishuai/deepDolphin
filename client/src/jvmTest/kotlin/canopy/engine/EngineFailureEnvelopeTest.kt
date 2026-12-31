// EngineFailureEnvelopeTest.kt —— 结构化失败回执（git op / 更新）：退出码 1 时收下回执、原因不丢（/bin/sh 当假引擎）。
//
// 【为什么要有它】真机：`cambium git unstash gameflow --json` 失败回 `{"op":"unstash","ok":false,"output":"未发现贮藏条目。","project":"gameflow"}`
// + 退出码 1。客户端原来按「非 0 即异常」处理，去信封里找通用的 message 键——没有，回落到 stdout 第一行「{」，
// 界面上只剩「引擎退出码 1：{」（用户实拍：重试区的提示语也因此看不到网络原话）。
// 引擎 AGENTS.md 的口径：git op / 更新失败**不是**靠异常说的，是一份 ok=false 的回执。客户端要按契约读。

package canopy.engine

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EngineFailureEnvelopeTest {

    /** 假引擎：按第一个参数回指定的 stdout 与退出码。 */
    private fun engine(stdout: String, rc: Int): String {
        val f = File.createTempFile("canopy-envelope-engine-", ".sh").apply { deleteOnExit() }
        f.writeText("#!/bin/sh\ncat <<'EOF'\n$stdout\nEOF\nexit $rc\n")
        f.setExecutable(true, false)
        return f.absolutePath
    }

    @Test
    fun gitOpFailureKeepsTheEngineOutputInsteadOfDroppingIt() {
        val r = runBlocking {
            Engine(engine("""{"op":"unstash","ok":false,"output":"未发现贮藏条目。","project":"gameflow"}""", 1))
                .gitOp("unstash", "gameflow")
        }
        assertEquals(false, r.ok)
        assertEquals("未发现贮藏条目。", r.output, "原因原样带回，不是「引擎退出码 1：{」")
        assertEquals("unstash", r.op)
    }

    @Test
    fun gitOpNetworkFailureCarriesGitsOwnWords() {
        val text = "git pull --ff-only 失败；fatal: unable to access 'https://github.com/x/y.git/': Could not resolve host: github.com"
        val r = runBlocking {
            Engine(engine("""{"op":"pull","ok":false,"output":"$text","project":"gameflow"}""", 1)).gitOp("pull", "gameflow")
        }
        assertEquals(text, r.output)
    }

    @Test
    fun updateFailureIsAReceiptWithThePullReason() {
        val r = runBlocking {
            Engine(engine("""{"ok":false,"mode":"shallow","projectId":"p_gameflow","project":"gameflow","pull":{"attempted":true,"ok":false,"output":"git pull --ff-only 失败：连接超时"}}""", 1))
                .update("gameflow", deep = false)
        }
        assertEquals(false, r.ok)
        assertEquals("git pull --ff-only 失败：连接超时", r.pull?.output)
    }

    @Test
    fun genericErrorEnvelopeStillThrowsWithTheEngineMessage() {
        val e = assertFailsWith<EngineException> {
            runBlocking { Engine(engine("""{"code":"UNSUPPORTED","message":"unsupported: git pull gameflow"}""", 1)).gitOp("pull", "gameflow") }
        }
        assertTrue("unsupported: git pull gameflow" in e.userMessage, "通用错误信封（带 message）不能被解成一份全默认值的「回执」：${e.userMessage}")
    }

    @Test
    fun garbageOnNonZeroExitStillThrows() {
        assertFailsWith<EngineException> {
            runBlocking { Engine(engine("segmentation fault", 139)).gitOp("pull", "gameflow") }
        }
    }
}
