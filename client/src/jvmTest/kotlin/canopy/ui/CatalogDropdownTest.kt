package canopy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.assertEquals
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class CatalogDropdownTest {
    @Test
    fun largeCatalogComposesOnlyVisibleRowsAndFilters() = runComposeUiTest {
        val options = (0 until 1000).map { "id-$it" to "Option $it" }
        setContent {
            Box(Modifier.width(320.dp)) {
                FluentSearchableDropdown(
                    options = options,
                    selectedKey = null,
                    placeholder = "Choose",
                    onSelect = {},
                )
            }
        }
        onNodeWithText("Choose").performClick()
        waitForIdle()
        assertEquals(0, onAllNodesWithText("Option 500").fetchSemanticsNodes().size)
        onNode(hasSetTextAction()).performTextInput("Option 999")
        waitForIdle()
        assertEquals(2, onAllNodesWithText("Option 999").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Option 500").fetchSemanticsNodes().size)
    }
}
