// DesktopCanvasUiTest.kt —— v0.5 画布子组件语义判据与可选取证截图（CANOPY_CANVAS_CAPTURE=<dir>）。
//
// 引擎换成临时 Python stub：只回 status/docs/git log/milestone 的固定样本，不碰真实仓库与配置。
// 覆盖真实引擎样本里不好造的多文档同步（README + AGENTS + CLAUDE 缺失）与 Agent 等待权限/运行态；
// 真实窗口实拍与其余子组件（Git Tree / Git 操作 / 操作详情 / 项目说明）归档在 docs/ui-cmp/。

package canopy.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import canopy.ui.Type
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.style.TextOverflow
import canopy.agent.AcpPermissionCenter
import canopy.agent.AcpPermissionOption
import canopy.agent.PendingPermission
import canopy.ai.AiEvent
import canopy.ai.AiEventKind
import canopy.ai.AiOperationKind
import canopy.ai.AiOperationStatus
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import canopy.ui.FluentShapes
import canopy.ui.FluentTypography
import canopy.ui.L10n
import canopy.ui.LoadState
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Skins
import canopy.ui.fluentColorScheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.concurrent.thread
import kotlin.test.BeforeTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopCanvasUiTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    /** [dirtyModified] / [dirtyUntracked]：项目 dirty 节里的原始计数（默认与 userDirtyCount / untrackedCount 相同）——两者是引擎的两个口径，拆开才能钉住界面跟的是哪个。 */
    private fun fakeEngine(
        currentBranch: String = "main",
        headRef: String = "HEAD -> main",
        dirtyModified: Long = 2,
        dirtyUntracked: Long = 1,
        recordTo: String? = null,
    ): File {
        val f = File.createTempFile("canopy-v5-fake-engine-", ".py").apply { deleteOnExit() }
        f.writeText(
            """
            #!/usr/bin/env python3
            import sys, json
            args = sys.argv[1:]
            if "${recordTo ?: ""}":
                open("${recordTo ?: ""}", "a", encoding="utf-8").write(" ".join(args) + "\n")
            def emit(o):
                print(json.dumps(o, ensure_ascii=False))
            branch_main = {
                "name": "main", "status": "active", "statusLabel": "活跃",
                "head": "77c25c8f00112233445566778899aabbccddeeff", "headShort": "77c25c8f",
                "headDate": "2026-12-19T00:50:00+08:00", "headAgo": "刚刚",
                "headSubject": "docs: 提交单对位实测", "isCurrent": True, "pendingCommits": 1,
                "summary": "", "highlights": [], "nextSteps": [], "isDefault": True,
            }
            branch_feat = {
                "name": "feat/unified-login", "status": "active", "statusLabel": "活跃",
                "head": "9b2d1c4a00112233445566778899aabbccddeeff", "headShort": "9b2d1c4a",
                "headDate": "2026-12-18T18:00:00+08:00", "headAgo": "6 小时前",
                "headSubject": "refactor: 分离会话模型", "isCurrent": False, "pendingCommits": 0,
                "summary": "", "highlights": [], "nextSteps": [], "isDefault": False,
            }
            journal = [
                {
                    "id": "j1", "at": "2026-12-19T00:46:00+08:00", "project": "gameflow", "projectId": "p_gameflow",
                    "branch": "main", "mode": "deep", "source": "cli", "provider": "rules", "providerLabel": "规则引擎",
                    "commitCount": 1, "commitCountScope": "new", "summary": "文档 2 份变更",
                    "highlights": ["同步 README / AGENTS"], "docs": ["README.md", "AGENTS.md"],
                },
                {
                    "id": "j2", "at": "2026-12-19T00:53:00+08:00", "project": "gameflow", "projectId": "p_gameflow",
                    "branch": "main", "mode": "shallow", "source": "cli", "provider": "rules", "providerLabel": "规则引擎",
                    "commitCount": 0, "commitCountScope": "new", "summary": "已是最新代码",
                    "highlights": ["拉取代码，0 个待记录提交"], "docs": ["README.md"],
                },
            ]
            project = {
                "id": "p_gameflow", "name": "gameflow", "path": "/tmp/gameflow", "kind": "git",
                "currentBranch": "$currentBranch", "defaultBranch": "main",
                "userDirtyCount": 2, "untrackedCount": 1,
                "dirty": {"ok": True, "clean": False, "staged": 0, "modified": $dirtyModified, "untracked": $dirtyUntracked, "conflicts": 0, "total": 3,
                          "files": ["README.md", "notes.md", "todo.txt"]},
                "repoBranchCount": 2, "commitCount": 4, "lastCommitAt": "2026-12-19T00:50:00+08:00",
                "lastCommitAgo": "刚刚", "branches": [branch_main, branch_feat], "journal": journal,
                "docs": [{"file": "README.md", "exists": True}, {"file": "AGENTS.md", "exists": True}, {"file": "CLAUDE.md", "exists": False}],
                "commitTypes": [{"type": "docs", "count": 2}, {"type": "fix", "count": 1}],
                "progress": {"entryCount": 2},
            }
            if args and args[0] == "status":
                emit({"projects": [project], "summary": {"projectCount": 1, "activeProjects": 1}, "language": "zh"})
            elif args and args[0] == "docs":
                emit({
                    "project": "gameflow",
                    "docs": [
                        {"project": "gameflow", "file": "README.md",
                         "content": "# GameFlow\n\n把任务流、看板与 Agent 执行记录放进同一张白板的桌面工具。项目群看进度，仓库画板看行动。\n\n## 核心概念\n- 仓库画板：内容都在画板上展开，不弹窗。\n- 操作记录：更新 / Git / 文档 / AI 全部留痕。\n- 关联子组件：右侧展开，连线指向来源。\n"},
                        {"project": "gameflow", "file": "AGENTS.md",
                         "content": "# AGENTS.md\n\n只读检查 · 写入前请求权限 · 失败说清类别。\n\n- 客户端零写入；文档与进度全经引擎子进程。\n- ACP 权限默认只读；写入在子组件内逐次批准。\n"},
                    ],
                    "unreadable": [],
                })
            elif args and args[0] == "git" and len(args) > 1 and args[1] == "log":
                emit({
                    "project": "gameflow", "ok": True, "branch": "main",
                    "branches": [{"name": "main", "current": True, "head": "77c25c8f"}, {"name": "feat/unified-login", "current": False, "head": "9b2d1c4a"}],
                    "commits": [
                        {"hash": "77c25c8f0011", "short": "77c25c8f", "author": "gw", "date": "2026-12-19T00:50:00+08:00",
                         "subject": "docs: 提交单对位实测", "parents": ["a13f0e2b0011"], "refs": ["$headRef", "origin/main"]},
                        {"hash": "a13f0e2b0011", "short": "a13f0e2", "author": "gw", "date": "2026-12-19T00:34:00+08:00",
                         "subject": "feat: 接入统一登录", "parents": ["6fe2b0a00011", "9b2d1c4a0011"], "refs": ["tag: v0.2.0"]},
                        {"hash": "9b2d1c4a0011", "short": "9b2d1c4", "author": "gw", "date": "2026-12-18T18:00:00+08:00",
                         "subject": "refactor: 分离会话模型", "parents": ["6fe2b0a00011"], "refs": ["feat/unified-login"]},
                        {"hash": "6fe2b0a00011", "short": "6fe2b0a", "author": "gw", "date": "2026-12-18T12:00:00+08:00",
                         "subject": "docs: 更新 README 托管文档", "parents": [], "refs": []},
                    ],
                    "truncated": False,
                })
            elif args and args[0] == "milestone":
                emit({"milestones": [], "unreadable": 0, "total": 0})
            else:
                emit({"code": "UNSUPPORTED", "message": "unsupported: " + " ".join(args)})
                sys.exit(1)
            """.trimIndent(),
        )
        f.setExecutable(true, false)
        return f
    }

    private fun waitFor(timeoutMs: Long = 5000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(40)
        assertTrue(cond(), "条件在 ${timeoutMs}ms 内未满足")
    }

    private fun loadProject(model: AppModel) {
        model.goRoute(AppModel.Route.PROJECT, "gameflow")
        waitFor {
            model.detailState.value is LoadState.Loaded &&
                model.detail.value?.projects?.firstOrNull { it.name == "gameflow" } != null &&
                model.docs.value != null
        }
    }

    private fun ComposeUiTest.hasAnyText(text: String): Boolean =
        onAllNodesWithText(text, substring = false, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.settle() {
        repeat(5) {
            Thread.sleep(80)
            waitForIdle()
        }
    }

    private fun ComposeUiTest.capture(dir: File?, name: String) {
        if (dir == null) return
        val root = onAllNodes(isRoot(), useUnmergedTree = true)[0]
        val bitmap = root.captureToImage().asSkiaBitmap()
        val bytes = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)?.bytes ?: return
        File(dir, "$name.png").writeBytes(bytes)
    }

    private fun textOverflowMode(node: androidx.compose.ui.semantics.SemanticsNode): TextOverflow? {
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        action.invoke(results)
        return results.firstOrNull()?.layoutInput?.overflow
    }

    /** 画板上的 Git 胶囊必须与 Git 面板头 / 内联表单的文件数同源：真窗口里胶囊写「0 修改」、面板写「1 修改」，两个出处。 */
    @Test
    fun gitPillReadsTheSameDirtySourceAsTheGitPanel() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val priorSkin = Skins.current
        // userDirtyCount=2 / untrackedCount=1 不动，dirty 节给 5 / 7：胶囊跟哪个口径一眼见分晓
        val model = AppModel(fakeEngine(dirtyModified = 5, dirtyUntracked = 7).absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val p = model.detail.value!!.projects.first { it.name == "gameflow" }
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = listOf(p), onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            assertEquals(canvasGitStatus(p).let { it.modified to it.untracked }, 5L to 7L, "前提：面板口径 = dirty 节的原始计数")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.gitPill", 5L, 7L)), "胶囊应与 Git 面板同源（canvasGitStatus：托管文档的改动也算）")
            assertFalse(hasAnyText(L10n.t("cmp.d4.canvas.gitPill", 2L, 1L)), "胶囊不该再单读 userDirtyCount / untrackedCount")
        } finally {
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    @Test
    fun docSyncAndGitPanelsRenderAndCapture() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            // 脉搏四格等宽且行列对齐：weight 只分高度，PulseCell 必须 fillMaxWidth，否则宽度跟文字长短走
            val pulseCells = listOf("branches", "commits", "dirty", "coverage").map { tag ->
                onNodeWithTag("pulse-cell-$tag", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            }
            val cellWidths = pulseCells.map { it.width }
            assertTrue(
                cellWidths.max() - cellWidths.min() <= 1f,
                "四个脉搏格应等宽铺满各自半列，实际宽度=$cellWidths",
            )
            assertEquals(pulseCells[0].left, pulseCells[1].left, 1f, "左列两格左缘应对齐")
            assertEquals(pulseCells[2].left, pulseCells[3].left, 1f, "右列两格左缘应对齐")
            assertEquals(pulseCells[0].top, pulseCells[2].top, 1f, "上排两格顶缘应对齐")
            assertEquals(pulseCells[1].top, pulseCells[3].top, 1f, "下排两格顶缘应对齐")
            assertEquals(pulseCells[0].height, pulseCells[1].height, 1f, "左列两格高度应一致")
            assertEquals(pulseCells[2].height, pulseCells[3].height, 1f, "右列两格高度应一致")
            // 画板「执行者 · Canopy Agent [默认]」的徽标完整落在胶囊里（原来整体溢出、被 RAIL 卡圆角边裁掉一半）；
            // 要在画板还在视口里时量——后面开了几扇窗画板就平移出去了
            edgeAudit.assertBadgeInsideControls(this, L10n.t("cmp.d4.agent.defaultTag"), "画板执行者")
            // 名字不该被省略成「Canopy Ag…」：这一行去掉装饰图标后名字 + 标签放得下（真窗口实拍抓到省略）
            onNodeWithText("Canopy Agent", useUnmergedTree = true).fetchSemanticsNode().let { n ->
                val action = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
                val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                action?.invoke(results)
                assertTrue(results.firstOrNull()?.multiParagraph?.didExceedMaxLines == false, "执行者的 Agent 名字在标准面板里应完整显示")
            }
            // 主画板：操作记录里应有 文档同步 README.md 行 + Git 胶囊（2 修改 / 1 未跟踪）
            assertTrue(hasAnyText("README.md"))
            val gitPill = L10n.t("cmp.d4.canvas.gitPill", 2L, 1L)
            assertTrue(hasAnyText(gitPill), "Git 胶囊应显示 2 修改 / 1 未跟踪：$gitPill")

            // 一窗一份文档：点 README 行只开 README 这一扇窗，窗里不堆别的文档
            onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performClick()
            settle()
            val readmePanel = onNodeWithTag("canvas-panel-doc:README.md", useUnmergedTree = true)
            assertTrue(readmePanel.fetchSemanticsNode().let { true }, "应展开 README.md 文档窗")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.doc.syncMeta", 3)), "窗顶应有「共 3 份受管文档」总览")
            assertTrue(onAllNodesWithTag("doc-section-AGENTS.md", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "README 窗里不该堆着 AGENTS.md 的章节")
            assertTrue(onAllNodesWithTag("doc-section-CLAUDE.md", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "README 窗里不该堆着 CLAUDE.md 的章节")
            capture(captureDir, "ui-doc-sync")
            // 再点 CLAUDE.md 行：第二扇窗（缺失占位在这扇窗里）
            onNodeWithTag("doc-row-CLAUDE.md", useUnmergedTree = true).performClick()
            settle()
            onNodeWithTag("canvas-panel-doc:CLAUDE.md", useUnmergedTree = true).fetchSemanticsNode()
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.doc.missingPlaceholder")), "缺失文档应显示明确占位，不是空文件")
            capture(captureDir, "ui-doc-sync-claude")

            // 不关文档面板，直接点 Git 胶囊：同一仓库同时打开多个子面板（并排、各自连线）。
            // 两扇窗放不进视口时 AGENTS 窗被单独定位、画板移出视口——先「适配」把画板收回来再点（真实使用里就是平移回来）
            onNodeWithText(L10n.t("cmp.d4.canvas.fit"), useUnmergedTree = true).performClick()
            settle()
            onNodeWithText(gitPill, useUnmergedTree = true).performClick()
            settle()
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.doc.syncMeta", 3)), "打开 Git 面板后文档窗应仍然保留")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.git.ops")), "应新增 Git 操作子组件并与文档窗并排")
            fun closeCount() = onAllNodesWithContentDescription(L10n.t("common.close"), useUnmergedTree = true).fetchSemanticsNodes().size
            assertEquals(3, closeCount(), "应有三扇窗各自的关闭按钮（README 窗 / CLAUDE 窗 / Git）")
            capture(captureDir, "ui-multi-panel")
            // 只关两扇文档窗，Git 面板保留
            onAllNodesWithContentDescription(L10n.t("common.close"), useUnmergedTree = true)[0].performClick()
            settle()
            onAllNodesWithContentDescription(L10n.t("common.close"), useUnmergedTree = true)[0].performClick()
            settle()
            assertFalse(hasAnyText(L10n.t("cmp.d4.canvas.doc.syncMeta", 3)), "关闭文档窗后不应残留")
            assertEquals(1, closeCount(), "只剩 Git 面板")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.git.ops")), "关闭文档窗不应影响同时打开的 Git 面板")
            capture(captureDir, "ui-git")
            onNodeWithText(L10n.t("cmp.d4.canvas.git.commitEntry"), useUnmergedTree = true).performClick()
            settle()
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.git.commitSubmit")), "提交表单应内联在 Git 子组件里")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.git.commitType")), "提交表单应显示类型 chips")
            // 内联表单是整仓提交：说明（带文件数 2 修改 + 1 未跟踪）在上、「只提交部分文件…」入口在下，不并排——
            // 英文说明约 330dp 宽，和按钮挤同一行会被压成四五行（判据钉住上下关系，换语言也不会回到并排）
            val allNote = onAllNodesWithText(L10n.t("cmp.d4.canvas.git.commitAllNote", "3"), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(1, allNote.size, "内联表单应有一行整仓说明（含文件数 3）")
            val entry = onAllNodesWithText(L10n.t("cmp.d4.canvas.git.commitSelective"), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(1, entry.size, "内联表单应有「只提交部分文件…」入口")
            val noteBox = allNote.single().boundsInRoot
            val entryBox = entry.single().boundsInRoot
            assertTrue(noteBox.bottom <= entryBox.top + 1f, "整仓说明应整行在上、入口在下：说明 $noteBox，入口 $entryBox")
            assertTrue(entryBox.height <= 40f * density.density, "入口是一枚 28 高的小按钮，不是被挤高的文字块：$entryBox")
            capture(captureDir, "ui-commit-form")
            // 不实际提交（避免写仓库）：关闭 Git 子组件，再从 Git 最新提交小栏目打开 Git Tree
            onNodeWithContentDescription(L10n.t("common.close")).performClick()
            settle()
            onNodeWithText(L10n.t("cmp.d4.canvas.git.fullTree"), useUnmergedTree = true).performClick()
            settle()
            assertTrue(hasAnyText("Git Tree"), "应展开 Git Tree 子组件")
            assertTrue(hasAnyText("feat: 接入统一登录"), "合并提交应出现在提交树列表中")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.tree.commits", 4)), "提交数量应与 git log 返回一致")
            capture(captureDir, "ui-git-tree")
            onNodeWithContentDescription(L10n.t("common.close")).performClick()
            settle()
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    @Test
    fun longBranchAndRefLabelsDoNotOverflowChildSummaryRows() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val branch = "feat/unified-login-with-an-extremely-long-branch-name"
        val ref = "HEAD -> feat/unified-login-with-an-extremely-long-branch-name"
        val model = AppModel(fakeEngine(currentBranch = branch, headRef = ref).absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        L10n.applyLanguage(AppLanguage.EN)
        try {
            loadProject(model)
            val op = model.aiOperations.begin(AiOperationKind.AGENT, "gameflow", "README docs sync", "Claude Agent")
            model.aiOperations.record(op, AiEvent(AiEventKind.PROGRESS, "Read context; draft README; waiting for permission"))
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            // 执行轨道标题行（英文）：“Derived from the operation log” 靠右并省略，不越出轨道卡
            val execRow = onNodeWithTag("exec-header-row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val execDerivedNode = onNodeWithTag("exec-header-derived", useUnmergedTree = true).fetchSemanticsNode()
            val execDerived = execDerivedNode.boundsInRoot
            assertTrue(execDerived.left >= execRow.left - 0.5f && execDerived.right <= execRow.right + 0.5f, "执行轨道派生说明应落在标题行内：$execDerived vs $execRow")
            assertTrue(execDerived.width >= 80f, "英文派生说明应拿到剩余宽度：$execDerived")
            assertEquals(TextOverflow.Ellipsis, textOverflowMode(execDerivedNode), "英文派生说明超过剩余宽度时应有省略号而不是静默裁切")
            onNodeWithText(L10n.t("cmp.d4.canvas.gitPill", 2L, 1L), useUnmergedTree = true).performClick()
            settle()
            // 英文计数比中文长：分支组必须让位，计数完整且不越出摘要卡
            val gitSummary = onNodeWithTag("git-summary-row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val gitCountsNode = onNodeWithTag("git-summary-counts", useUnmergedTree = true).fetchSemanticsNode()
            val gitCounts = gitCountsNode.boundsInRoot
            assertTrue(gitCounts.left >= gitSummary.left - 0.5f && gitCounts.right <= gitSummary.right + 0.5f, "Git 计数应完整落在摘要卡内：counts=$gitCounts summary=$gitSummary")
            // 英文计数整串约 136dp（屏幕像素随场景倍率走）；被分支/状态挤出时会缩到 30 左右（旧写法实测截断），按 dp 守住完整宽度。
            val gitCountsDp = gitCounts.width / sceneScale()
            assertTrue(gitCountsDp >= 128f, "Git 计数标签不应被长分支名/英文文案截断：bounds=$gitCounts（${gitCountsDp}dp，倍率 ${sceneScale()}）")
            val gitBranch = onNodeWithTag("git-summary-branch", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(gitBranch.right <= gitSummary.right, "分支名过长时应省略而不是越界：$gitBranch")
            assertTrue(gitBranch.width >= 35f, "分支名即使超长也应保留可见的一段，不能被状态标签挤成 0 宽：$gitBranch")

            // 同时打开 Git Tree（多面板）：排序文案完整，长分支名省略，长 ref 标签限宽
            onNodeWithText(L10n.t("cmp.d4.canvas.git.fullTree"), useUnmergedTree = true).performClick()
            settle()
            val treeSummary = onNodeWithTag("tree-summary-row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val treeOrder = onNodeWithTag("tree-summary-order", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(treeOrder.right <= treeSummary.right + 0.5f, "排序文案应落在摘要行内：$treeOrder vs $treeSummary")
            assertTrue(treeOrder.width >= 50f, "英文排序文案不应被长分支/标签挤窄截断：$treeOrder")
            val treeBranch = onNodeWithTag("tree-summary-branch", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(treeBranch.right <= treeSummary.right + 0.5f, "Git Tree 长分支名应省略而不是越界")
            assertTrue(treeBranch.width >= 35f, "Git Tree 分支名应保留可见的一段，不能被标签挤成 0 宽：$treeBranch")
            val chips = onAllNodesWithTag("git-ref-chip", useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(chips.isNotEmpty(), "Git Tree 提交行应有 ref 标签")
            assertTrue(chips.all { it.boundsInRoot.width <= 90f }, "长 ref 标签应限宽省略：${chips.map { it.boundsInRoot.width }}")
            capture(captureDir, "ui-long-labels-en")
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            L10n.applyLanguage(AppLanguage.ZH_CN)
            model.stop()
        }
    }

    @Test
    fun docPanelOpensMaxFitAndPanelsResizeByDrag() = runDesktopComposeUiTest(width = 1600, height = 1000) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performClick()
            settle()
            // 文档面板按「最大适配」默认 584×920（比画板高一截；density 缩放到语义 px）
            val d = density.density
            fun panelSize(): androidx.compose.ui.unit.IntSize =
                onNodeWithTag("canvas-panel-doc:README.md", useUnmergedTree = true).fetchSemanticsNode().size
            // SemanticsNode.size / boundsInRoot 是「取用时现读」的——必须立刻拷成值，否则拖完再读前后都一样大。
            data class PanelMeasure(val size: androidx.compose.ui.unit.IntSize, val onScreenWidth: Float)
            fun measure(): PanelMeasure {
                val n = onNodeWithTag("canvas-panel-doc:README.md", useUnmergedTree = true).fetchSemanticsNode()
                return PanelMeasure(n.size, n.boundsInRoot.width)
            }
            val before = measure()
            assertTrue(abs(before.size.width - (CANVAS_DOC_CHILD_W * d).toInt()) <= 2, "文档面板应默认 ${CANVAS_DOC_CHILD_W}dp 宽（最大适配）：${before.size} density=$d")
            assertTrue(abs(before.size.height - (CANVAS_DOC_CHILD_H * d).toInt()) <= 2, "文档面板应默认 ${CANVAS_DOC_CHILD_H}dp 高：${before.size} density=$d")
            // 1) 小幅拖拽（面板仍在视口内，boundsInRoot 不被裁）：屏幕宽度必须跟鼠标 1:1 变大。
            //    若拖拽时缩放没锁死（走按内容适配），跨度变大、适配比例同步变小，屏幕宽度几乎不动——
            //    这就是用户说的「原地颤动」。
            //    真实鼠标一次拖动是几十个细小移动事件——这里逐事件发 20 步（每步 3×2px），
            //    守住「增量必须累计」：若每帧只写「起点 + 本帧增量」，最终只会长最后一两像素。
            onNodeWithTag("canvas-panel-resize-corner", useUnmergedTree = true).performMouseInput {
                moveTo(center)
                press(MouseButton.Primary)
                repeat(20) { moveBy(Offset(3f, 2f)) }
                release()
            }
            settle()
            val small = measure()
            assertTrue(small.size.width > before.size.width, "拖拽角点应加宽面板：${before.size} -> ${small.size}")
            assertTrue(
                small.onScreenWidth - before.onScreenWidth >= 50f,
                "面板屏幕宽度应随鼠标 1:1 变大（拖 60px 屏幕至少长 50px）：${before.onScreenWidth} -> ${small.onScreenWidth}",
            )
            // 2) 继续大幅拖拽：本地跨度继续增长（长出视口的部分由画布裁切，可平移查看）。
            //    高度只加 60：文档窗默认就比画板高（920），再加高定位后角点会落到舞台外，下一步点不到
            onNodeWithTag("canvas-panel-resize-corner", useUnmergedTree = true).performMouseInput {
                moveTo(center)
                press(MouseButton.Primary)
                moveBy(Offset(200f, 60f), 20)
                release()
            }
            settle()
            val after = measure()
            assertTrue(after.size.width - small.size.width >= (150 * d).toInt(), "继续拖拽应继续加宽：${small.size} -> ${after.size}")
            assertTrue(after.size.height - small.size.height >= (40 * d).toInt(), "继续拖拽应继续加高：${small.size} -> ${after.size}")
            // 3) 面板长出窗口后角点会被裁到窗口外：先点「适配」（画板回到视口），再点 README 行——
            //    点击 = 定位，面板被平移到视口里，角点才点得到；然后反方向拖验证可收缩
            onNodeWithText(L10n.t("cmp.d4.canvas.fit"), useUnmergedTree = true).performClick()
            settle()
            onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performClick()
            settle()
            onNodeWithTag("canvas-panel-resize-corner", useUnmergedTree = true).performMouseInput {
                moveTo(center)
                press(MouseButton.Primary)
                moveBy(Offset(-360f, -240f), 20)
                release()
            }
            settle()
            val shrunk = measure()
            assertTrue(shrunk.size.width < after.size.width, "反方向拖拽应收窄面板：${after.size} -> ${shrunk.size}")
            assertTrue(shrunk.size.width >= (CANVAS_CHILD_MIN_W * d).toInt() - 2, "收窄不得低于最小宽：${shrunk.size}")
            capture(captureDir, "ui-resize-doc")
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    @Test
    fun sheetResizesByDragLikePanelsKeepingAspectRatio() = runDesktopComposeUiTest(width = 1600, height = 1000) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            // boundsInRoot 会被窗口裁切（画板长出窗口底部时量到的高度偏小）；宽高比一律用布局尺寸 size 量
            // （size = 920×倍率 × 密度，不含场景缩放，不受裁切影响）。
            data class SheetMeasure(val bounds: androidx.compose.ui.geometry.Rect, val size: androidx.compose.ui.unit.IntSize)
            fun sheet(): SheetMeasure {
                val n = onNodeWithTag("canvas-sheet", useUnmergedTree = true).fetchSemanticsNode()
                return SheetMeasure(n.boundsInRoot, n.size)
            }
            fun zoomLabel(): String = onNodeWithTag("canvas-zoom-label", useUnmergedTree = true)
                .fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text ?: ""
            // 先缩两档，给画板留出放大的空间（角点不能被拖出窗口，否则事件丢失）
            repeat(2) { onNodeWithContentDescription(L10n.t("cmp.d4.canvas.zoomOut"), useUnmergedTree = true).performClick() }
            settle()
            val before = sheet()
            val zoomBefore = zoomLabel()
            val aspect = CANVAS_H / CANVAS_W
            // 1) 拖角点：画板屏幕尺寸 1:1 跟手（拖 160×100px → 宽至少长 120px），高按 920:620 锁死，
            //    左上角钉在起拖位置（与子面板同一把绝对缩放锁 + 锚点）。
            onNodeWithTag("canvas-sheet-resize-corner", useUnmergedTree = true).performMouseInput {
                moveTo(center)
                press(MouseButton.Primary)
                repeat(20) { moveBy(Offset(8f, 5f)) }
                release()
            }
            settle()
            val grown = sheet()
            assertTrue(grown.bounds.width - before.bounds.width >= 120f, "拖角点应让画板屏幕宽度 1:1 变大（拖 160px 至少长 120px）：${before.bounds} -> ${grown.bounds}")
            val dw = (grown.size.width - before.size.width).toFloat()
            val dh = (grown.size.height - before.size.height).toFloat()
            assertTrue(abs(dh / dw - aspect) < 0.04f, "画板宽高应锁定 920:620（实测 dh/dw=${dh / dw}，期望 $aspect）")
            assertTrue(abs(grown.bounds.left - before.bounds.left) <= 1.5f && abs(grown.bounds.top - before.bounds.top) <= 1.5f, "画板左上角应钉在起拖位置：${before.bounds} -> ${grown.bounds}")
            assertEquals(zoomBefore, zoomLabel(), "拖画板只改画板倍率，不改场景缩放")
            // 2) 拖右缘：只有宽跟鼠标走，高仍按比例跟着长（等比、不拉伸）。拖 40px 就够：画板再大，
            //    下一步「适配」会撞上可读下限 0.85、底缘手柄出窗口
            onNodeWithTag("canvas-sheet-resize-east", useUnmergedTree = true).performMouseInput {
                moveTo(center)
                press(MouseButton.Primary)
                repeat(10) { moveBy(Offset(4f, 0f)) }
                release()
            }
            settle()
            val wider = sheet()
            val dw2 = (wider.size.width - grown.size.width).toFloat()
            val dh2 = (wider.size.height - grown.size.height).toFloat()
            assertTrue(dw2 > 0f, "拖右缘应让画板变宽：${grown.size} -> ${wider.size}")
            assertTrue(abs(dh2 / dw2 - aspect) < 0.06f, "拖右缘时高应按 920:620 同步变化（实测 dh/dw=${dh2 / dw2}）")
            assertEquals(zoomBefore, zoomLabel(), "拖右缘同样不改场景缩放")
            capture(captureDir, "ui-sheet-resized")
            // 3) 画板长大后底缘可能已出窗口：先「适配」收回视口——整块画板重新完整落在窗口内
            //    （初始适配被 1.15 上限截住，放大后的适配比例不同，所以不拿初始宽度比）。
            onNodeWithText(L10n.t("cmp.d4.canvas.fit"), useUnmergedTree = true).performClick()
            settle()
            val fitted = sheet().bounds
            assertTrue(fitted.top >= 0f && fitted.bottom <= 1000f && fitted.left >= 0f && fitted.right <= 1600f, "适配后画板应完整落在窗口内：$fitted")
            onNodeWithTag("canvas-sheet-resize-south", useUnmergedTree = true).performMouseInput {
                moveTo(center)
                press(MouseButton.Primary)
                repeat(20) { moveBy(Offset(0f, -6f)) }
                release()
            }
            settle()
            val shrunk = sheet()
            assertTrue(shrunk.size.height < wider.size.height && shrunk.size.width < wider.size.width, "反向拖底缘应等比缩小画板：${wider.size} -> ${shrunk.size}")
            // 4) 再「适配」：同样完整落回窗口内
            onNodeWithText(L10n.t("cmp.d4.canvas.fit"), useUnmergedTree = true).performClick()
            settle()
            val refitted = sheet().bounds
            assertTrue(refitted.top >= 0f && refitted.bottom <= 1000f && refitted.left >= 0f && refitted.right <= 1600f, "缩小后再适配应完整落在窗口内：$refitted")
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    @Test
    fun edgeTextKeepsTheFrameInsetFromCardBorders() = runDesktopComposeUiTest(width = 1440, height = 900) {
        // 用户 2026-12-31 第三次实拍（红框圈的是 PORTAL 卡的「打开全页 / 架构图」链接行与卡片底边）：「三个单位」
        // 是 8dp 网格的 24dp，上一轮按 4dp 网格读成 12 仍然贴边。通用判据 textKeepsItsDistanceFromEdges 量的是全部文字；
        // 这里把用户圈过、以及历史上贴过边的几处按名字再钉一遍——通用判据若因容器漏挂类别而漏量，这几处仍然红。
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            fun bounds(tag: String): androidx.compose.ui.geometry.Rect =
                onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            // 场景缩放（含密度）：用中列卡片实测宽度反推
            val opsCard = bounds("ops-card")
            val scale = opsCard.width / (canvasLayout().getValue(CanvasObjectId.OPS).w * density.density)
            val frame = CANVAS_FRAME_INSET * scale
            val inner = CANVAS_INNER_INSET * scale
            // PORTAL 卡：两条链接是没有描边的文字，到卡片底边 / 左边 ≥ 24（实拍时离底边只有 15）
            val portal = bounds("portal-card")
            listOf(L10n.t("cmp.d4.canvas.openFull"), L10n.t("cmp.d4.canvas.archLink")).forEach { t ->
                val link = onNodeWithText(t, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertTrue(portal.bottom - link.bottom >= frame - 1f, "「$t」离 PORTAL 卡底边应 ≥ 24dp：${portal.bottom - link.bottom}（unit=$frame）")
                assertTrue(portal.right - link.right >= frame - 1f, "「$t」离 PORTAL 卡右边应 ≥ 24dp：${portal.right - link.right}")
            }
            assertTrue(onNodeWithText(L10n.t("cmp.d4.canvas.openFull"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left - portal.left >= frame - 1f,
                "PORTAL 链接离卡片左边应 ≥ 24dp")
            // Git 小栏目是内框：标题到顶边 / 右边 ≥ 12（右侧链接在其右）
            val mini = bounds("git-mini")
            val miniTitle = bounds("git-mini-title")
            assertTrue(miniTitle.top - mini.top >= inner - 1f, "Git 小栏目标题离顶边应 ≥ 12dp：${miniTitle.top - mini.top}（unit=$inner）")
            assertTrue(mini.right - miniTitle.right >= inner - 1f, "Git 小栏目标题离右边应 ≥ 12dp（右侧链接在其右）：${mini.right - miniTitle.right}")
            // 操作记录底栏：文字到卡片底边 ≥ 外框 24（再加底栏自己的行内留白），到卡片左边 ≥ 24
            val foot = bounds("ops-foot-left")
            assertTrue(opsCard.bottom - foot.bottom >= frame + 8f * scale - 1f, "操作记录底栏文字离卡片底边应 ≥ 24dp：${opsCard.bottom - foot.bottom}")
            assertTrue(foot.left - opsCard.left >= frame - 1f, "操作记录底栏文字离卡片左边应 ≥ 24dp：${foot.left - opsCard.left}")
            // NOTE 眉标到卡片顶边 / 左边 ≥ 24
            val note = bounds("note-card")
            val eyebrow = bounds("note-eyebrow")
            assertTrue(eyebrow.top - note.top >= frame - 1f, "NOTE 眉标离卡片顶边应 ≥ 24dp：${eyebrow.top - note.top}")
            assertTrue(eyebrow.left - note.left >= frame - 1f, "NOTE 眉标离卡片左边应 ≥ 24dp：${eyebrow.left - note.left}")
            // 脉搏格是内框：格内文字到格子四边 ≥ 12
            listOf("branches", "commits", "dirty", "coverage").forEach { tag ->
                val cell = onNodeWithTag("pulse-cell-$tag", useUnmergedTree = true).fetchSemanticsNode()
                val cb = cell.boundsInRoot
                val texts = cell.children.filter { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text) }
                assertTrue(texts.isNotEmpty(), "脉搏格 $tag 应有文字")
                texts.forEach { t ->
                    val tb = t.boundsInRoot
                    assertTrue(tb.left - cb.left >= inner - 1f && cb.right - tb.right >= inner - 1f, "脉搏格 $tag 文字离格子左右边应 ≥ 12dp：cell=$cb text=$tb")
                    assertTrue(tb.top - cb.top >= inner - 1.5f && cb.bottom - tb.bottom >= inner - 1.5f, "脉搏格 $tag 文字离格子上下边应 ≥ 12dp：cell=$cb text=$tb")
                }
            }
            capture(captureDir, "ui-edge-insets")
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    @Test
    fun clickLocatesOpenPanelAndMaximizeFillsStage() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            fun zoomLabel(): Int = onNodeWithTag("canvas-zoom-label", useUnmergedTree = true)
                .fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text
                ?.trimEnd('%')?.toIntOrNull() ?: -1
            fun panelBounds(key: String): androidx.compose.ui.geometry.Rect =
                onNodeWithTag("canvas-panel-$key", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            // 开两扇文档窗
            onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performClick()
            settle()
            onNodeWithTag("doc-row-AGENTS.md", useUnmergedTree = true).performClick()
            settle()
            val closeDesc = L10n.t("common.close")
            fun openPanels(): Int = onAllNodesWithContentDescription(closeDesc, useUnmergedTree = true).fetchSemanticsNodes().size
            assertEquals(2, openPanels(), "两份文档 = 两扇窗")
            // 适配有可读下限：开了两扇窗也不许把画布缩到看不清
            assertTrue(zoomLabel() >= 85, "适配/定位后的缩放不得低于可读下限 85%：${zoomLabel()}%")
            // 点击定位：AGENTS 窗刚被单独定位（两扇窗和画板放不进一行），画板被移出视口——先「适配」把画板收回来
            // （真实使用里就是平移回来），再点 README 行 = 跳到那扇窗（这次画板 + README 窗放得下，整段并排）
            onNodeWithText(L10n.t("cmp.d4.canvas.fit"), useUnmergedTree = true).performClick()
            settle()
            // 场景比视口宽时「适配」贴左上角：主画板完整回到视口里（居中会把画板左半边切掉）
            val sheetAfterFit = onNodeWithTag("canvas-sheet", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            // boundsInRoot 会被根裁切（左缘出界时量到 left=0），所以量宽度：完整可见 = 992 × 85% ≈ 843px
            assertTrue(sheetAfterFit.width >= CANVAS_W * 0.85f * density.density - 8f && sheetAfterFit.left >= 0f, "适配后主画板应完整在视口里：$sheetAfterFit")
            onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performClick()
            settle()
            assertEquals(2, openPanels(), "点已打开的元素不再开新窗")
            val located = panelBounds("doc:README.md")
            capture(captureDir, "ui-locate")
            assertTrue(located.left >= -1f && located.right <= 1441f && located.top >= -1f && located.bottom <= 901f,
                "点击主画板元素应把对应窗定位进视口：$located")
            // 定位的是「画板 + 这扇窗」整段：窗贴在右侧、画板在左边还在眼前（不定位时场景居中，窗的右缘只在 ~1090）
            assertTrue(located.right > 1250f, "定位后窗应与画板并排贴到视口右侧：$located")
            val widthBefore = located.width
            // 放大：面板头部的「放大」标记 → 铺满舞台（100% 重排），其余窗不渲染
            assertEquals(1, onAllNodesWithTag("canvas-maximize", useUnmergedTree = true).fetchSemanticsNodes().count { b -> b.boundsInRoot.left >= located.left && b.boundsInRoot.right <= located.right }, "每扇窗一枚放大标记")
            onAllNodesWithTag("canvas-maximize", useUnmergedTree = true)[onAllNodesWithTag("canvas-maximize", useUnmergedTree = true).fetchSemanticsNodes()
                .indexOfFirst { b -> b.boundsInRoot.left >= located.left && b.boundsInRoot.right <= located.right }].performClick()
            settle()
            onNodeWithTag("canvas-maximized", useUnmergedTree = true).fetchSemanticsNode()
            val maxed = panelBounds("doc:README.md")
            assertTrue(maxed.width > widthBefore * 1.3f, "放大后应铺满舞台、比场景里宽得多：$widthBefore -> ${maxed.width}")
            assertTrue(maxed.left >= 0f && maxed.right <= 1440f && maxed.top >= 0f && maxed.bottom <= 900f, "放大窗应落在舞台内：$maxed")
            assertEquals(1, openPanels(), "放大态下其余窗不渲染")
            assertEquals(1, onAllNodesWithTag("canvas-restore", useUnmergedTree = true).fetchSemanticsNodes().size, "放大态头部变成「还原」")
            capture(captureDir, "ui-maximized-doc")
            // 还原：回到场景里的跨度，另一扇窗回来
            onNodeWithTag("canvas-restore", useUnmergedTree = true).performClick()
            settle()
            assertEquals(2, openPanels(), "还原后两扇窗都在")
            val restored = panelBounds("doc:README.md")
            assertTrue(kotlin.math.abs(restored.width - widthBefore) <= 2f, "还原后应回到场景里的宽度：$restored")
            // 主画板的放大：缩放百分比变大（画板铺满舞台），面板不渲染；还原后回来。
            // 先「适配」让画板回到视口里（上一步 README 窗被单独定位，画板在视口外）
            onNodeWithText(L10n.t("cmp.d4.canvas.fit"), useUnmergedTree = true).performClick()
            settle()
            val zoomBefore = zoomLabel()
            onNodeWithTag("canvas-board-maximize", useUnmergedTree = true).performClick()
            settle()
            assertTrue(zoomLabel() > zoomBefore, "主画板放大后倍率应变大：$zoomBefore -> ${zoomLabel()}")
            assertEquals(0, openPanels(), "主画板放大态下子面板不渲染")
            capture(captureDir, "ui-maximized-board")
            // 主画板头部是同一枚开关：放大态下它的语义是「还原」（contentDescription 随状态换），再点一下还原
            assertEquals(L10n.t("cmp.d4.canvas.restore"), onNodeWithTag("canvas-board-maximize", useUnmergedTree = true)
                .fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull())
            onNodeWithTag("canvas-board-maximize", useUnmergedTree = true).performClick()
            settle()
            assertEquals(2, openPanels(), "主画板还原后子面板回来")
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    @Test
    fun escapeStillReachesTheCanvasAfterMaximizingWithTheMouse() = runDesktopComposeUiTest(width = 1440, height = 900) {
        // 真窗口实拍抓到的回归：鼠标点「放大」标记后，那枚按钮随场景里的窗一起离开组合树，焦点丢失，Esc 再也送不到
        // 画布（onPreviewKeyEvent 只在子树里有焦点节点时触发）。语义点击 performClick 不动焦点，必须真指针点击 + 真按键
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performMouseInput { click(center) }
            settle()
            onAllNodesWithTag("canvas-maximize", useUnmergedTree = true)[0].performMouseInput { click(center) }
            settle()
            onNodeWithTag("canvas-maximized", useUnmergedTree = true).assertExists()
            onNode(isRoot(), useUnmergedTree = true).performKeyInput { pressKey(Key.Escape) }
            settle()
            onNodeWithTag("canvas-maximized", useUnmergedTree = true).assertDoesNotExist()
            onNodeWithTag("canvas-panel-doc:README.md", useUnmergedTree = true).assertExists()
            // 还原之后再按一次：关掉焦点窗（还原时放大浮层里的「还原」按钮同样会离开组合树，焦点不能跟着丢）
            onNode(isRoot(), useUnmergedTree = true).performKeyInput { pressKey(Key.Escape) }
            settle()
            onNodeWithTag("canvas-panel-doc:README.md", useUnmergedTree = true).assertDoesNotExist()
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    // 量法抽成了共享的 EdgeAudit（外壳各页的 ShellSpacingTest 用同一把尺）；这里留薄包装，用例体不动
    private val edgeAudit = EdgeAudit()
    private val edgeViolations get() = edgeAudit.violations
    private fun ComposeUiTest.auditTextEdges(scope: String, region: Rect, scale: Float) = edgeAudit.audit(this, scope, region, scale)

    /** 当前场景倍率（px / dp，含密度）：开一扇面板场景就变大、适配倍率随之变小，所以每开一扇都要重取。 */
    private fun ComposeUiTest.sceneScale(): Float =
        onNodeWithTag("canvas-sheet", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width / CANVAS_W

    /** 区域内唯一的子面板节点（testTag 形如 canvas-panel-<键>）。 */
    private fun ComposeUiTest.onlyOpenPanel(): SemanticsNode {
        // 面板里的调尺寸角点 testTag 是 canvas-panel-resize-corner，不算一扇窗
        val panels = onAllNodes(
            SemanticsMatcher("isPanel") {
                val tag = it.config.getOrNull(SemanticsProperties.TestTag)
                tag != null && tag.startsWith("canvas-panel-") && !tag.startsWith("canvas-panel-resize")
            },
            useUnmergedTree = true,
        )
            .fetchSemanticsNodes()
        assertEquals(1, panels.size, "此刻应当只开着一扇面板，实际 ${panels.size} 扇")
        return panels[0]
    }

    private fun ComposeUiTest.closeOnlyPanel() {
        onNodeWithContentDescription(L10n.t("common.close"), useUnmergedTree = true).performClick()
        settle()
    }

    @Test
    fun textKeepsItsDistanceFromEdges() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            val sheet = onNodeWithTag("canvas-sheet", useUnmergedTree = true).fetchSemanticsNode()
            auditTextEdges("主画板", sheet.boundsInRoot, sceneScale())
            // 主画板放大态：同一棵树、同一个量法（放大态不随场景缩放，px/dp = 密度）
            onNodeWithTag("canvas-board-maximize", useUnmergedTree = true).performClick()
            settle()
            val maxed = onNodeWithTag("canvas-sheet", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            auditTextEdges("主画板放大", maxed, maxed.width / CANVAS_W)
            onNodeWithTag("canvas-board-maximize", useUnmergedTree = true).performClick()
            settle()

            // 子面板：一次只开一扇（画板始终留在视口里）→ 量常态 → 量放大态 → 还原 → 关。
            // [body] 在面板打开后、放大之前执行（Git 窗的提交表单是它的二级）。
            fun panelPass(label: String, open: () -> Unit, body: () -> Unit = {}) {
                open()
                settle()
                val panel = onlyOpenPanel()
                auditTextEdges(label, panel.boundsInRoot, sceneScale())
                body()
                onNodeWithTag("canvas-maximize", useUnmergedTree = true).performClick()
                settle()
                val maxPanel = onNodeWithTag("canvas-maximized", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                auditTextEdges("$label·放大", maxPanel, density.density)
                onNodeWithTag("canvas-restore", useUnmergedTree = true).performClick()
                settle()
                closeOnlyPanel()
            }
            panelPass("文档窗·README", { onNodeWithTag("doc-row-README.md", useUnmergedTree = true).performClick() })
            // 缺失文档：占位盒是另一种内框
            panelPass("文档窗·缺失", { onNodeWithTag("doc-row-CLAUDE.md", useUnmergedTree = true).performClick() })
            val gitPill = L10n.t("cmp.d4.canvas.gitPill", 2L, 1L)
            panelPass("Git 窗", { onNodeWithText(gitPill, useUnmergedTree = true).performClick() })
            panelPass("Git 窗·提交表单", { onNodeWithText(gitPill, useUnmergedTree = true).performClick() }) {
                onNodeWithText(L10n.t("cmp.d4.canvas.git.commitEntry"), useUnmergedTree = true).performClick()
                settle()
                auditTextEdges("Git 提交表单", onlyOpenPanel().boundsInRoot, sceneScale())
            }
            panelPass("Git Tree 窗", { onNodeWithText(L10n.t("cmp.d4.canvas.git.fullTree"), useUnmergedTree = true).performClick() })
            panelPass("操作详情窗", {
                onAllNodesWithText(L10n.t("cmp.d4.canvas.op.shallowTitle", "main"), useUnmergedTree = true)[0].performClick()
            })
            panelPass("项目说明窗", { onNodeWithText(L10n.t("cmp.d4.canvas.generateBrief"), useUnmergedTree = true).performClick() })
            assertTrue(edgeViolations.isEmpty(), "文字贴边 / 被裁（${edgeViolations.size} 处）：\n" + edgeViolations.distinct().take(60).joinToString("\n"))
        } finally {
            AcpPermissionCenter.respond(null)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    /** 有 AI 执行记录时的构图：执行轨道是两张执行卡、文档堆 3 行；Agent 窗里还有内联权限盒。 */
    @Test
    fun textKeepsItsDistanceFromEdgesWithAgentRuns() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        val options = listOf(
            AcpPermissionOption("allow_1", "允许一次", "allow_once"),
            AcpPermissionOption("allow_all", "始终允许", "allow_always"),
            AcpPermissionOption("reject_1", "拒绝", "reject_once"),
        )
        val pending = PendingPermission("claude-acp", "Claude Agent", "sess_9f2c", "写入 README.md 与 AGENTS.md", "write", options)
        val worker = thread(start = true, isDaemon = true) { AcpPermissionCenter.awaitDecision(pending) }
        waitFor { AcpPermissionCenter.pending.value != null }
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            val archOp = model.aiOperations.begin(AiOperationKind.CODEGRAPH, "gameflow", "架构图重绘", "OpenCode")
            model.aiOperations.record(archOp, AiEvent(AiEventKind.PROGRESS, "收集模块清单；解析依赖；重绘架构图"))
            Thread.sleep(20)
            val readmeOp = model.aiOperations.begin(AiOperationKind.AGENT, "gameflow", "README 文档同步", "Claude Agent")
            model.aiOperations.record(readmeOp, AiEvent(AiEventKind.PROGRESS, "读取上下文；起草 README；等待权限"))
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            auditTextEdges("主画板·有执行记录", onNodeWithTag("canvas-sheet", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot, sceneScale())
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.exec.open")), "前提：执行轨道里应有两张执行卡")
            // 第一张卡 = 等待权限的 README 线程（更新时间最新）：Agent 窗里有内联权限盒
            onAllNodesWithText(L10n.t("cmp.d4.canvas.exec.open"), useUnmergedTree = true)[0].performClick()
            settle()
            val panel = onlyOpenPanel()
            auditTextEdges("Agent 窗·等待权限", panel.boundsInRoot, sceneScale())
            assertTrue(hasAnyText(L10n.t("cmp.d4.thread.allowOnce")), "前提：Agent 窗里应有内联权限盒")
            onNodeWithTag("canvas-maximize", useUnmergedTree = true).performClick()
            settle()
            val maxPanel = onNodeWithTag("canvas-maximized", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            auditTextEdges("Agent 窗·等待权限·放大", maxPanel, density.density)
            assertTrue(edgeViolations.isEmpty(), "文字贴边 / 被裁（${edgeViolations.size} 处）：\n" + edgeViolations.distinct().take(60).joinToString("\n"))
        } finally {
            AcpPermissionCenter.respond(null)
            worker.join(500)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    /**
     * 通用判据自己的对照：同一套量法喂给三张卡——外框只有 4dp 的、带描边却没挂类别的，必须报出来；
     * 按纪律画的（外框 24 + 内框 12）必须一段都不报。「判据全绿」本身不构成证据，这条证明它红得了。
     */
    @Test
    fun edgeAuditReportsHuggingAndUntaggedContainers() = runDesktopComposeUiTest(width = 600, height = 400) {
        val priorSkin = Skins.current
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        Column(Modifier.padding(40.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            D4Object(Modifier.size(260.dp, 60.dp), padding = PaddingValues(4.dp)) { Text("贴边", style = Type.label) }
                            Box(
                                Modifier.size(260.dp, 60.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Inset)
                                    .border(1.dp, Palette.Stroke, RoundedCornerShape(8.dp)).padding(4.dp),
                            ) { Text("没挂类别", style = Type.label) }
                            D4Object(Modifier.size(260.dp, 96.dp)) {
                                D4Inset(Modifier.fillMaxWidth()) { Text("达标", style = Type.label) }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val d = density.density
            auditTextEdges("对照", Rect(0f, 0f, 600f * d, 400f * d), d)
            assertTrue(edgeViolations.any { it.contains("FRAME「贴边」离左边") && it.contains("< 24.0") }, "4dp 外框必须报贴边：$edgeViolations")
            assertTrue(edgeViolations.any { it.contains("「没挂类别」外面没有任何边框容器标记") }, "没挂类别的描边容器必须报：$edgeViolations")
            assertTrue(edgeViolations.none { it.contains("达标") }, "按纪律画的卡不该有违规：$edgeViolations")
        } finally {
            Skins.apply(priorSkin)
        }
    }

    @Test
    fun agentPanelShowsInlinePermissionAndRunningState() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        val options = listOf(
            AcpPermissionOption("allow_1", "允许一次", "allow_once"),
            AcpPermissionOption("allow_all", "始终允许", "allow_always"),
            AcpPermissionOption("reject_1", "拒绝", "reject_once"),
        )
        val pending = PendingPermission("claude-acp", "Claude Agent", "sess_9f2c", "写入 README.md 与 AGENTS.md", "write", options)
        var answer: String? = null
        val worker = thread(start = true, isDaemon = true) { answer = AcpPermissionCenter.awaitDecision(pending) }
        waitFor { AcpPermissionCenter.pending.value != null }
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            // 架构图线程先建、README 线程后建 → README 更新时间更新、排在前面并接上 pending
            val archOp = model.aiOperations.begin(AiOperationKind.CODEGRAPH, "gameflow", "架构图重绘", "OpenCode")
            model.aiOperations.record(archOp, AiEvent(AiEventKind.PROGRESS, "收集模块清单；解析依赖；重绘架构图"))
            Thread.sleep(20)
            val readmeOp = model.aiOperations.begin(AiOperationKind.AGENT, "gameflow", "README 文档同步", "Claude Agent")
            model.aiOperations.record(readmeOp, AiEvent(AiEventKind.PROGRESS, "读取上下文；起草 README；等待权限"))
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            // 右列执行记录轨道：两张紧凑卡 + 展开面板
            assertEquals(2, onAllNodesWithText(L10n.t("cmp.d4.canvas.exec.open"), useUnmergedTree = true).fetchSemanticsNodes().size)
            assertTrue(hasAnyText("README 文档同步"), "运行中的 AI 行为应作为执行记录卡片出现")
            assertTrue(hasAnyText("架构图重绘"))
            onAllNodesWithText(L10n.t("cmp.d4.canvas.exec.open"), useUnmergedTree = true)[0].performClick()
            settle()
            assertTrue(hasAnyText(L10n.t("cmp.d4.thread.allowOnce")), "权限按钮应在展开的 Agent 子组件里内联显示")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.agent.allowAlwaysTask")), "应显示「本任务始终允许」")
            assertTrue(hasAnyText(L10n.t("cmp.d4.thread.deny")))
            capture(captureDir, "ui-agent-waiting")
            onNodeWithText(L10n.t("cmp.d4.thread.allowOnce"), useUnmergedTree = true).performClick()
            worker.join(2000)
            assertEquals("allow_1", answer, "允许一次按钮应把 optionId 回传给 ACP 会话")
            model.aiOperations.record(readmeOp, AiEvent(AiEventKind.PROGRESS, "读取上下文；起草 README；写入文档"))
            settle()
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.agent.approvedOnce")), "决策后子组件应显示已允许结果")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.agent.summaryRunning")), "允许后应进入运行中摘要")
            capture(captureDir, "ui-agent-running")
        } finally {
            AcpPermissionCenter.respond(null)
            worker.join(500)
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    /** 执行中把这次执行的完整日志铺出来、结束即收拢、点标题再展开（用户 2026-12-31）。 */
    @Test
    fun agentPanelStreamsTheFullLogWhileRunningAndFoldsWhenDone() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            val op = model.aiOperations.begin(AiOperationKind.AGENT, "gameflow", "深度更新 · gameflow", "Claude Agent")
            model.aiOperations.record(op, AiEvent(AiEventKind.TOOL_STARTED, "读取 README.md", toolName = "read_file"))
            model.aiOperations.record(op, AiEvent(AiEventKind.TOOL_FINISHED, "写入 AGENTS.md", detail = "+ 规约一\n+ 规约二", toolName = "write_file"))
            model.aiOperations.record(op, AiEvent(AiEventKind.ASSISTANT_TEXT, "文档已同步，准备提交"))
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            onAllNodesWithText(L10n.t("cmp.d4.canvas.exec.open"), useUnmergedTree = true)[0].performClick()
            settle()
            fun hasText(part: String) = onAllNodesWithText(part, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            // begin() 自己记一条 STARTED，加这里三条 = 4
            assertTrue(hasText("读取 README.md") && hasText("写入 AGENTS.md") && hasText("文档已同步，准备提交"), "执行中应把这次执行的完整日志铺出来")
            assertTrue(hasText("read_file") && hasText("write_file"), "工具名随行走")
            assertTrue(hasText(L10n.t("cmp.ai.event.toolStarted")) && hasText(L10n.t("cmp.ai.event.toolFinished")), "事件类别随行走（entry.event）")
            assertTrue(hasText("+ 规约一"), "detail 也要出来（等宽块）")
            assertTrue(hasText(L10n.t("cmp.d4.canvas.agent.logLive")), "执行中标「实时」")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.agent.logCount", 4)), "条数 = 这次执行的全部事件（含 STARTED）")
            capture(captureDir, "ui-agent-log-live")
            // 结束：自动收拢，只留最近一条
            model.aiOperations.finish(op, AiOperationStatus.SUCCEEDED, "完成")
            settle()
            assertFalse(hasText("读取 README.md"), "执行完成应自动收拢日志")
            assertTrue(hasText(L10n.t("cmp.d4.canvas.agent.logFolded")), "收拢后标「已收拢」")
            assertTrue(hasAnyText("完成"), "收拢后留最近一条消息")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.agent.logCount", 5)), "条数照常计数（含 FINISHED）")
            capture(captureDir, "ui-agent-log-folded")
            // 点标题再展开
            onNodeWithText(L10n.t("cmp.d4.canvas.agent.logTitle"), useUnmergedTree = true).performClick()
            settle()
            assertTrue(hasText("读取 README.md"), "点开后日志重新展开")
            assertTrue(hasText(L10n.t("cmp.d4.canvas.agent.logOpen")), "展开后标「已展开」")
            capture(captureDir, "ui-agent-log-open")
        } finally {
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    /** D4PillButton 被挤窄时守得住宽度：省略的是文字，徽标与箭头完整保留（画板执行者那枚「默认」原来被卡片圆角边裁掉一半）。 */
    @Test
    fun pillButtonKeepsItsBadgeWhenSqueezed() = runDesktopComposeUiTest(width = 400, height = 200) {
        val priorSkin = Skins.current
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.size(140.dp, 60.dp)) {
                        D4PillButton("Canopy Agent Canopy Agent Canopy Agent", {}, badge = "默认", chevron = true)
                    }
                }
            }
            settle()
            val badge = onNodeWithText("默认", useUnmergedTree = true).fetchSemanticsNode()
            var button = badge.parent
            while (button != null && !button.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)) button = button.parent
            val box = checkNotNull(button).boundsInRoot
            assertTrue(box.width <= 140.5f * density.density, "按钮要守得上限宽度 140dp：$box")
            edgeAudit.assertBadgeInsideControls(this, "默认", "挤窄的胶囊按钮", ownTag = true)
            val label = onNodeWithText("Canopy Agent Canopy Agent Canopy Agent", useUnmergedTree = true).fetchSemanticsNode()
            val action = label.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            action?.invoke(results)
            assertTrue(results.firstOrNull()?.multiParagraph?.didExceedMaxLines == true, "挤不下时省略的应该是文字")
        } finally {
            Skins.apply(priorSkin)
        }
    }

    /** 执行中途打开面板：日志已经很长，也要落在最新一条上（只按条数触发滚动会在第一帧 maxValue=0 时停在顶部）。 */
    @Test
    fun agentLogOpenedMidRunLandsOnTheLatestEntry() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine().absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            val op = model.aiOperations.begin(AiOperationKind.AGENT, "gameflow", "长任务", "Claude Agent")
            repeat(40) { i -> model.aiOperations.record(op, AiEvent(AiEventKind.PROGRESS, "第 ${i + 1} 条进度记录")) }
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            onAllNodesWithText(L10n.t("cmp.d4.canvas.exec.open"), useUnmergedTree = true)[0].performClick()
            val rootH = onAllNodes(isRoot(), useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot.height
            // 可见边界是裁剪后的：滚出视口的条目高度为 0
            fun latestVisible() = onAllNodesWithText("第 40 条进度记录", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.let { it.height > 10f && it.bottom <= rootH + 1f } == true
            waitFor { latestVisible() }
            assertTrue(latestVisible(), "执行中途打开面板应落在最新一条（第 40 条）上")
            assertFalse(
                onAllNodesWithText("第 1 条进度记录", substring = true, useUnmergedTree = true).fetchSemanticsNodes()
                    .firstOrNull()?.boundsInRoot?.let { it.height > 10f } == true,
                "第 1 条应已滚出视口",
            )
        } finally {
            Skins.apply(priorSkin)
            model.stop()
        }
    }

    /** 失败态给重试区：深更新失败的 Agent 面板「重试深更新」、Git 面板失败的 pull「重试 pull」——点下去按同样的命令再跑一次（用户 2026-12-31）。 */
    @Test
    fun failedRunsAndGitOpsOfferARetryThatReplaysTheSameCommand() = runDesktopComposeUiTest(width = 1440, height = 900) {
        val captureDir = System.getenv("CANOPY_CANVAS_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val record = File.createTempFile("canopy-retry-argv-", ".txt").apply { deleteOnExit(); writeText("") }
        val priorSkin = Skins.current
        val model = AppModel(fakeEngine(recordTo = record.absolutePath).absolutePath)
        Skins.apply(Skins.byId.getValue("fluent"))
        fun calls(prefix: String) = record.readLines().count { it.startsWith(prefix) }
        try {
            loadProject(model)
            val projects = listOfNotNull(model.detail.value?.projects?.firstOrNull { it.name == "gameflow" })
            // 深更新失败：网络错误原样进日志
            val op = model.aiOperations.begin(AiOperationKind.DEEP_UPDATE, "gameflow", "深度更新 · gameflow", "Claude Agent")
            model.aiOperations.record(op, AiEvent(AiEventKind.ERROR, "gameflow 深度更新失败：git pull --ff-only 失败；致命错误：无法访问 'https://github.com/x/y.git/'：Error in the HTTP2 framing layer"))
            model.aiOperations.finish(op, AiOperationStatus.FAILED, "git pull --ff-only 失败")
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(model = model, repoName = "gameflow", projects = projects, onOpenGraph = {})
                    }
                }
            }
            waitFor { model.gitLogState.value !is LoadState.Loading }
            settle()
            onAllNodesWithText(L10n.t("cmp.d4.canvas.exec.open"), useUnmergedTree = true)[0].performClick()
            settle()
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.retry.deepUpdate")), "深更新失败的 Agent 面板应给「重试深更新」")
            assertTrue(hasAnyText(L10n.t("cmp.d4.canvas.retry.hintNetwork")), "失败文案是网络问题 → 提示语说网络")
            assertFalse(hasAnyText(L10n.t("cmp.d4.canvas.retry.hintPlain")))
            capture(captureDir, "ui-retry-deep")
            val deepBefore = calls("deep gameflow")
            onNodeWithText(L10n.t("cmp.d4.canvas.retry.deepUpdate"), useUnmergedTree = true).performClick()
            waitFor { calls("deep gameflow") > deepBefore }
            waitFor { !model.busyAction.value }
            assertTrue(calls("deep gameflow") >= 1, "点重试应按同样的仓库再发起深更新：${record.readText()}")
            // Git 面板：pull 失败 → 「重试 pull」→ 再来一条同样的命令
            model.gitOp("pull", "gameflow")
            waitFor { model.gitFeedback.value?.let { it.op == "pull" && !it.ok } == true }
            onAllNodesWithContentDescription(L10n.t("common.close"), useUnmergedTree = true)[0].performClick()
            settle()
            onNodeWithText(L10n.t("cmp.d4.canvas.gitPill", 2L, 1L), useUnmergedTree = true).performClick()
            settle()
            assertTrue(hasAnyText(canvasRetryLabel(CanvasRetry.Git("pull"))), "Git 面板里失败的 pull 应给「重试 拉取」")
            capture(captureDir, "ui-retry-pull")
            // 回执在 finally 之前写、按钮按 busy 禁用：等 busy 落下再点，否则点在禁用态上什么都不发生
            waitFor { !model.busyAction.value }
            settle()
            val pullBefore = calls("git pull gameflow")
            onNodeWithText(canvasRetryLabel(CanvasRetry.Git("pull")), useUnmergedTree = true).performClick()
            waitFor { calls("git pull gameflow") > pullBefore }
            assertEquals(pullBefore + 1, calls("git pull gameflow"), "重试按同一条命令行再跑一次")
        } finally {
            Skins.apply(priorSkin)
            model.stop()
        }
    }
}
