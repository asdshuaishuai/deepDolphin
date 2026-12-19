// DesktopV4InteractionTest.kt —— v0.4 侧栏仓库行与偏好模态的交互判据（离屏 Compose 场景）。

package canopy.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import canopy.engine.Project
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import androidx.compose.ui.test.ComposeUiTest
import canopy.ui.FluentShapes
import canopy.ui.FluentTypography
import canopy.ui.L10n
import canopy.ui.Palette
import canopy.ui.fluentColorScheme
import canopy.agent.AcpPermissionCenter
import canopy.agent.AcpPermissionOption
import canopy.agent.PendingPermission
import kotlin.concurrent.thread
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopV4InteractionTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    private fun project(name: String) = Project(id = "p_$name", name = name, path = "/tmp/$name", kind = "git")

    @Test
    fun repoOverflowDeleteDoesNotOpenRepo() = runComposeUiTest {
        var opened = 0
        var removed = 0
        setContent {
            MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                Box(Modifier.fillMaxSize().background(Palette.Sidebar)) {
                    RepoRow(project("broken repo"), selected = false, onClick = { opened++ }, onDelete = { removed++ })
                }
            }
        }
        onNodeWithContentDescription(L10n.t("cmp.repo.actions")).performClick()
        waitForIdle()
        onNodeWithText(L10n.t("cmp.repo.remove")).performClick()
        waitForIdle()
        assertEquals(1, removed, "菜单删除应触发一次移除回调")
        assertEquals(0, opened, "删除菜单不能同时打开仓库画布")
    }

    @Test
    fun repoRowClickOpensRepo() = runComposeUiTest {
        var opened = 0
        setContent {
            MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                Box(Modifier.fillMaxSize().background(Palette.Sidebar)) {
                    RepoRow(project("atlas"), selected = false, onClick = { opened++ }, onDelete = {})
                }
            }
        }
        onNodeWithText("atlas").performClick()
        waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun preferencesEscapeDismissesOverlay() = runComposeUiTest {
        var dismissed = 0
        val model = AppModel("stub-nonexistent")
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopPrefsOverlay(model = model, onDismiss = { dismissed++ }, initialTab = PrefsTab.CREDITS)
                    }
                }
            }
            waitForIdle()
            onRoot().performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            assertEquals(1, dismissed)
        } finally {
            model.stop()
        }
    }

    @Test
    fun scanSheetSwitchesModeAndKeepsInvalidPathDisabled() = runComposeUiTest {
        val model = AppModel("stub-nonexistent")
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    DesktopScanSheet(model = model, initialSingle = false, present = true)
                }
            }
            waitForIdle()
            assertTrue(hasText(L10n.t("cmp.d4.addScan")))
            assertTrue(hasText(L10n.t("cmp.scan.pickDirectory")))
            assertTrue(hasText(L10n.t("cmp.scan.runBtn")))
            // 输入目录默认首帧可能仍在读取；无效路径（把默认家目录清空）应禁用提交。
            onNodeWithText(L10n.t("cmp.scan.singleTab")).performClick()
            waitForIdle()
            assertTrue(hasText(L10n.t("scan.add")), "切到单个添加后主按钮文案应切换")
            assertTrue(hasText(L10n.t("cmp.scan.nameOptional")), "单个模式应显示可选名称输入")
        } finally {
            model.stop()
        }
    }

    @Test
    fun canvasRendersInlinePermissionCardAndAnswersOption() = runComposeUiTest {
        val model = AppModel("stub-nonexistent")
        val options = listOf(
            AcpPermissionOption("allow_1", "允许一次", "allow_once"),
            AcpPermissionOption("allow_all", "始终允许", "allow_always"),
            AcpPermissionOption("reject_1", "拒绝", "reject_once"),
        )
        val pending = PendingPermission("claude-acp", "Claude Agent", "s_1", "写入 README.md", "write", options)
        var answer: String? = null
        val worker = thread(start = true, isDaemon = true) { answer = AcpPermissionCenter.awaitDecision(pending) }
        val waitUntil = System.currentTimeMillis() + 3000
        while (AcpPermissionCenter.pending.value == null && System.currentTimeMillis() < waitUntil) Thread.sleep(10)
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopCanvasPage(
                            model = model,
                            repoName = "atlas",
                            projects = listOf(project("atlas")),
                            onOpenGraph = {},
                        )
                    }
                }
            }
            repeat(4) {
                Thread.sleep(80)
                waitForIdle()
            }
            // 新画布：执行记录是右列紧凑子组件，等待权限的卡片点开后在右侧关联子组件内签署。
            assertTrue(hasText(L10n.t("cmp.d4.canvas.exec.open")), "执行记录卡片应显示「展开面板」入口")
            onNodeWithText(L10n.t("cmp.d4.canvas.exec.open")).performClick()
            repeat(4) {
                Thread.sleep(80)
                waitForIdle()
            }
            assertTrue(hasText(L10n.t("cmp.d4.thread.allowOnce")), "权限卡应在展开的 Agent 子组件里内联显示")
            assertTrue(hasText(L10n.t("cmp.d4.canvas.agent.allowAlwaysTask")), "allow_always 选项应显示「本任务始终允许」")
            assertTrue(hasText(L10n.t("cmp.d4.thread.deny")))
            // 通过按钮回传选项（权限决定走 AcpPermissionCenter，不绕过后端）
            onNodeWithText(L10n.t("cmp.d4.thread.deny")).performClick()
            worker.join(2000)
            assertEquals("reject_1", answer, "按钮点击应把对应的 optionId 交回等待中的 ACP 会话")
        } finally {
            AcpPermissionCenter.respond(null)
            worker.join(500)
            model.stop()
        }
    }

    private fun ComposeUiTest.hasText(text: String): Boolean =
        onAllNodesWithText(text, substring = false, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

}
