// DesktopV4PrefsUiTest.kt —— 偏好窗口四个分类的语义判据与可选离屏截图（CANOPY_V4_CAPTURE=<dir>）。
//
// 不点任何会写配置的控件：外观页只断言 14 张材质卡存在；通用/开源感谢只断言文案与内容。
// Agent 与执行页的「默认 Canopy Agent + ACP 单列表」由 AcpAgentTest / DesktopV4Test 纯函数判据钉住，
// 真窗口实拍归档在 docs/ui-cmp/。

package canopy.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import canopy.ui.AppLanguage
import canopy.ui.AppModel
import canopy.ui.FluentShapes
import canopy.ui.FluentTypography
import canopy.ui.L10n
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Skins
import canopy.ui.fluentColorScheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopV4PrefsUiTest {
    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    private fun ComposeUiTest.hasAnyText(text: String): Boolean =
        onAllNodesWithText(text, substring = false, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun appearanceGeneralAndCreditsTabsRenderAndCanBeCaptured() = runComposeUiTest {
        val captureDir = System.getenv("CANOPY_V4_CAPTURE")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val model = AppModel("stub-nonexistent")
        val priorSkin = Skins.current
        val priorMotion = Motion.reducedMotion
        Skins.apply(Skins.byId.getValue("fluent"))
        var tab by mutableStateOf(PrefsTab.APPEARANCE)
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopPrefsOverlay(model = model, onDismiss = {}, initialTab = tab)
                    }
                }
            }
            fun settle() {
                repeat(4) {
                    Thread.sleep(100)
                    waitForIdle()
                }
            }
            settle()
            // 外观：标题改名「外观」，14 张主题材质卡全部渲染（不点击换肤，避免写配置）。
            assertTrue(hasAnyText(L10n.t("cmp.d4.appearance.title")))
            Skins.all.forEach { skin ->
                assertTrue(hasAnyText(skin.titleZh), "外观页缺主题卡：${skin.titleZh}")
            }
            assertEquals(0, onAllNodesWithText("外观与 14 主题", useUnmergedTree = true).fetchSemanticsNodes().size, "旧分类名不得回归")
            capture(captureDir, "prefs-appearance")
            // 通用：语言、减少动效、自启动、平台说明。
            tab = PrefsTab.GENERAL
            settle()
            assertTrue(hasAnyText(L10n.t("settings.language")))
            assertTrue(hasAnyText(L10n.t("cmp.settings.reducedMotion")))
            assertTrue(hasAnyText(L10n.t("cmp.settings.autostartShort")))
            assertTrue(hasAnyText(AppLanguage.JA.label))
            capture(captureDir, "prefs-general")
            // 开源感谢：原生 Markdown 文档，许可归属含 Koog（只在此处出现，不在 Agent 列表）。
            tab = PrefsTab.CREDITS
            settle()
            assertTrue(hasAnyText(L10n.t("settings.openSource")))
            assertTrue(onAllNodes(hasText("Kotlin", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "开源感谢应渲染完整文档")
            assertTrue(onAllNodes(hasText("Koog", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "Koog 许可证归属只在开源感谢文档出现")
            capture(captureDir, "prefs-credits")
        } finally {
            model.stop()
            Skins.apply(priorSkin)
            Motion.reducedMotion = priorMotion
        }
    }

    @Test
    fun tabRailSwitchesFromGeneralToAppearance() = runComposeUiTest {
        val model = AppModel("stub-nonexistent")
        try {
            setContent {
                MaterialTheme(colorScheme = fluentColorScheme(), typography = FluentTypography, shapes = FluentShapes) {
                    Box(Modifier.fillMaxSize().background(Palette.BgBase)) {
                        DesktopPrefsOverlay(model = model, onDismiss = {}, initialTab = PrefsTab.GENERAL)
                    }
                }
            }
            waitForIdle()
            // 分类行合并语义（Role.Tab + 选中态 + 文字），用合并树按文字点击。
            onNodeWithText(L10n.t("cmp.d4.prefs.appearance")).performClick()
            waitForIdle()
            assertTrue(hasAnyText(L10n.t("cmp.d4.appearance.title")), "切到外观分类后应显示 14 套主题材质")
        } finally {
            model.stop()
        }
    }

    private fun ComposeUiTest.capture(dir: File?, name: String) {
        if (dir == null) return
        val root = onAllNodes(isRoot(), useUnmergedTree = true)[0]
        val bitmap = root.captureToImage().asSkiaBitmap()
        val bytes = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)?.bytes ?: return
        File(dir, "$name.png").writeBytes(bytes)
    }
}
