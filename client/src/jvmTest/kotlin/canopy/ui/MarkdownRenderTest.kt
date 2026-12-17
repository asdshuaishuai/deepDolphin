package canopy.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class MarkdownRenderTest {
    @Test
    fun managedMarkdownRendersStructureInsteadOfSource() = runComposeUiTest {
        setContent {
            MarkdownText(
                "# Title\n\n**bold**\n\n- [x] done\n\n| a | b |\n|---|---|\n| 1 | 2 |",
            )
        }
        onNodeWithText("Title").assertExists()
        onNodeWithText("bold").assertExists()
        onNodeWithText("done").assertExists()
        onNodeWithText("a").assertExists()
        onNodeWithText("1").assertExists()
        onNodeWithText("# Title").assertDoesNotExist()
        onNodeWithText("**bold**").assertDoesNotExist()
        onNodeWithText("---").assertDoesNotExist()
    }
}
