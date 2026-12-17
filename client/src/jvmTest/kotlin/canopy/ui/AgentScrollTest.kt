package canopy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AgentScrollTest {
    @Test
    fun autoScrollMovesSmoothlyWithoutJumpingToTheEnd() = runComposeUiTest {
        mainClock.autoAdvance = false
        lateinit var state: LazyListState
        lateinit var scope: CoroutineScope
        setContent {
            state = rememberLazyListState()
            scope = rememberCoroutineScope()
            LazyColumn(state = state, modifier = Modifier.size(200.dp, 120.dp)) {
                items(50) { Box(Modifier.fillMaxWidth().height(40.dp)) }
            }
        }
        waitForIdle()
        assertEquals(0, state.firstVisibleItemIndex)
        val initialLast = state.layoutInfo.visibleItemsInfo.last().index

        runOnIdle { scope.launch { state.animateToLast(49) } }
        waitForIdle()
        mainClock.advanceTimeByFrame()
        waitForIdle()
        assertTrue(state.layoutInfo.visibleItemsInfo.last().index < 49, "测量距离不得先把列表跳到末尾")

        mainClock.advanceTimeBy(50L)
        waitForIdle()
        val middleLast = state.layoutInfo.visibleItemsInfo.last().index
        assertTrue(middleLast > initialLast && middleLast < 49, "半程应在两端之间：$initialLast → $middleLast")

        mainClock.advanceTimeBy(200L)
        waitForIdle()
        assertEquals(49, state.layoutInfo.visibleItemsInfo.last().index, "200ms 后最后一项必须可见")
    }
}
