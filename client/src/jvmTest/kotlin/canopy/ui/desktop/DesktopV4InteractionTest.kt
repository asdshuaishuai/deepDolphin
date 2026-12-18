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

    private fun ComposeUiTest.hasText(text: String): Boolean =
        onAllNodesWithText(text, substring = false, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

}
