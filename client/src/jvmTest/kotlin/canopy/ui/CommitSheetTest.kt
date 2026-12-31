// CommitSheetTest.kt —— 提交单勾选策略判据（默认全选 / 部分勾选披露 / 提交门禁）。
//
// 默认勾选口径锚定 mac CommitSheetView.swift:196（装载后 selected = 全部条目）。
// 2026-12-31 之前本机引擎拒收 `--paths`（RC=2「未知 flag」），部分勾选只能禁用；引擎补上选文件提交
// （引擎仓 AGENTS.md 不变量 166）之后对齐：部分勾选可提交，提交永远带勾选集。判据只增不减。
// 文件名含英文逗号的路径 CLI `--paths a,b` 表达不出来——按钮禁用并说清，不替用户改选别的。

package canopy.ui

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommitSheetTest {

    @BeforeTest
    fun pinZh() {
        // 断言锚定 zh 文案：钉住语言，防宿主 locale / settings.conf 漂移翻红
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    // ── 默认勾选：对位 mac（装载即全选）──

    @Test
    fun defaultSelectionChecksEverything() {
        assertEquals(setOf("a.py", "b.txt", "old -> new"), defaultCommitSelection(listOf("a.py", "b.txt", "old -> new")))
    }

    @Test
    fun defaultSelectionOfEmptyListIsEmpty() {
        assertTrue(defaultCommitSelection(emptyList()).isEmpty(), "空清单默认勾选为空（clean 态不走提交）")
    }

    // ── 部分勾选披露：全选/空清单/没勾 = null；部分 = 说清这次只提交哪些、剩下的去哪 ──

    @Test
    fun fullSelectionProducesNoNote() {
        assertNull(partialCommitNote(listOf("a", "b"), setOf("a", "b")))
        assertNull(partialCommitNote(emptyList(), emptySet()), "空清单没有「部分」可言")
        assertNull(partialCommitNote(listOf("a", "b"), emptySet()), "没勾 = 按钮禁用，不需要「部分」披露（空话比没话说更糟）")
    }

    @Test
    fun partialSelectionNoteCountsAndSaysWhatHappensToTheRest() {
        val note = checkNotNull(partialCommitNote(listOf("a.py", "b.txt", "c.md"), setOf("a.py")))
        assertTrue("1 / 3" in note, "先给数字：$note")
        assertTrue("只提交勾选的" in note, "说清这次提交的范围就是勾选集：$note")
        assertTrue("留在工作区" in note, "说清未勾选的去向（不会被悄悄带进去）：$note")
    }

    // ── 提交门禁：至少勾一个 + 勾选都在清单里 + 没有带逗号的路径 + 信息拼得出 + 非 busy + 非空清单 + 非干净 ──

    @Test
    fun fullSelectionWithMessageSubmits() {
        assertTrue(canSubmitCommitSheet(listOf("a", "b"), setOf("a", "b"), "feat: x", busy = false, clean = false))
    }

    @Test
    fun partialSelectionSubmits() {
        // 引擎支持 --paths 之后：部分勾选就是「只提交这些」，不再禁用
        assertTrue(canSubmitCommitSheet(listOf("a", "b", "c"), setOf("a"), "feat: x", busy = false, clean = false))
        assertTrue(canSubmitCommitSheet(listOf("a", "b", "c"), setOf("a", "c"), "feat: x", busy = false, clean = false))
    }

    @Test
    fun emptySelectionNeverSubmits() {
        // 没勾任何文件却提交 = 引擎侧 --paths 为空 = add -A 整仓提交，正是这张单要防的「假勾选框」
        assertFalse(canSubmitCommitSheet(listOf("a", "b"), emptySet(), "feat: x", busy = false, clean = false))
    }

    @Test
    fun selectionOutsideTheListNeverSubmits() {
        // 清单刷新后勾选集里残留着已不在清单里的路径：不发给引擎（引擎对暂存不了的路径整次失败，但客户端先拦更清楚）
        assertFalse(canSubmitCommitSheet(listOf("a", "b"), setOf("a", "ghost"), "feat: x", busy = false, clean = false))
    }

    @Test
    fun commaInFileNameBlocksAndNamesThePath() {
        // 引擎的 --paths 以英文逗号分隔，文件名里的逗号表达不出来：拦在客户端，说清是哪一个
        val files = listOf("notes,a.md", "b.txt")
        assertEquals("notes,a.md", commitSelectionCommaProblem(files.toSet()))
        assertNull(commitSelectionCommaProblem(setOf("b.txt")))
        assertNull(commitSelectionCommaProblem(emptySet()))
        assertFalse(canSubmitCommitSheet(files, files.toSet(), "feat: x", busy = false, clean = false), "勾了带逗号的路径：整次不可提交")
        assertTrue(canSubmitCommitSheet(files, setOf("b.txt"), "feat: x", busy = false, clean = false), "取消勾选它之后照常提交其余的")
        val why = L10n.t("cmp.commit.commaInPath", "notes,a.md")
        assertTrue("notes,a.md" in why && "取消勾选" in why, "原因 + 下一步：$why")
    }

    @Test
    fun blankMessageOrBusyOrEmptyOrCleanBlocks() {
        assertFalse(canSubmitCommitSheet(listOf("a"), setOf("a"), null, busy = false, clean = false), "信息拼不出（commitMessage=null）")
        assertFalse(canSubmitCommitSheet(listOf("a"), setOf("a"), "x", busy = true, clean = false), "引擎在忙")
        assertFalse(canSubmitCommitSheet(emptyList(), emptySet(), "x", busy = false, clean = false), "没有清单（clean 态）")
        assertFalse(canSubmitCommitSheet(listOf("a"), setOf("a"), "x", busy = false, clean = true), "干净工作区引擎必拒，按钮先如实禁用")
    }
}
