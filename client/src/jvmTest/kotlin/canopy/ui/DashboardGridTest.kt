// DashboardGridTest.kt —— 逐项目进度卡判定层的判据（里程碑完成率口径）。

package canopy.ui

import canopy.engine.Milestone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DashboardGridTest {

    private fun ms(status: String?) = Milestone(name = "m", projectId = "p", status = status)

    @Test
    fun milestoneRatioIsDoneOverDonePlusOpen() {
        val r = milestoneRatioOf(listOf(ms("done"), ms("done"), ms("open")))
        assertEquals(2, r.done)
        assertEquals(1, r.open)
        assertEquals(2f / 3f, r.ratio!!, 0.001f)
    }

    @Test
    fun unknownStatusDoesNotCountIntoRatio() {
        // unknown 不计入分母（对位 mac milestoneRatio：unknown 单独披露）；
        // [done, unknown, null] → done=1, open=0, unknown=1, ratio=1.0
        val r = milestoneRatioOf(listOf(ms("done"), ms("unknown"), ms(null)))
        assertEquals(1, r.done)
        assertEquals(0, r.open)
        assertEquals(1, r.unknown)
        assertEquals(1.0f, r.ratio!!, 0.001f)
    }

    @Test
    fun emptyMilestonesHasNoProgressBar() {
        val r = milestoneRatioOf(emptyList())
        assertNull(r.ratio)
    }

    @Test
    fun milestonesAreGroupedByProjectWithoutReordering() {
        val a1 = Milestone(name = "a-1", projectId = "a", status = "open")
        val b1 = Milestone(name = "b-1", projectId = "b", status = "done")
        val a2 = Milestone(name = "a-2", projectId = "a", status = "done")

        val grouped = groupMilestonesByProject(listOf(a1, b1, a2))

        assertEquals(listOf(a1, a2), grouped["a"], "同一项目的里程碑保持引擎顺序")
        assertEquals(listOf(b1), grouped["b"])
        assertNull(grouped["missing"], "没有里程碑的项目不应被造出空事实")
    }
}
