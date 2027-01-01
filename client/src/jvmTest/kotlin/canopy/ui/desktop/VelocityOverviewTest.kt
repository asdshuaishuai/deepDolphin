package canopy.ui.desktop

import canopy.engine.VelocityReport
import canopy.engine.VelocityWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 综合预览「提交速度」卡的聚合（纯函数）：按周键对齐求和、未知不回落成 0、读不出的仓库单独计数。 */
class VelocityOverviewTest {
    private fun week(key: String, commits: Long, partial: Boolean = false) = VelocityWeek(key = key, commits = commits, partial = partial)

    private fun report(name: String, weeks: List<VelocityWeek>, c7: Long = 0, p7: Long = 0, ok: Boolean = true) =
        VelocityReport(project = name, ok = ok, weeks = weeks, commits7d = c7, prev7d = p7)

    @Test
    fun sumsByWeekKeyAndAveragesCompleteWeeksOnly() {
        val a = report("a", listOf(week("W1", 3), week("W2", 5), week("W3", 10, partial = true)), c7 = 4, p7 = 4)
        val b = report("b", listOf(week("W1", 1), week("W2", 0), week("W3", 2, partial = true)), c7 = 2, p7 = 2)
        val o = velocityOverview(listOf(a, b))!!
        assertEquals(listOf(4L, 5L, 12L), o.weeks.map { it.commits })
        assertEquals(listOf(false, false, true), o.weeks.map { it.partial })
        assertEquals(4.5, o.perWeek, "(4+5)/2：未完的那周不进均值")
        assertEquals(0L, o.change7d, "(4+2)-(4+2)：环比按仓库求和再比，不是把各仓库的环比相加")
        assertEquals("flat", o.trend7d)
        assertEquals(2, o.readable)
        assertEquals(0, o.unreadable)
    }

    @Test
    fun alignsReportsWithDifferentWindowsByKey() {
        val long = report("long", listOf(week("W1", 1), week("W2", 2), week("W3", 4, partial = true)))
        val short = report("short", listOf(week("W2", 100), week("W3", 8, partial = true)))
        val o = velocityOverview(listOf(long, short))!!
        assertEquals(listOf(1L, 102L, 12L), o.weeks.map { it.commits }, "短窗口没有的周按 0，不丢行、不错位")
    }

    @Test
    fun unreadableReportsAreCountedNotSummed() {
        val ok = report("a", listOf(week("W1", 2), week("W2", 0, partial = true)))
        val bad = VelocityReport(project = "gone", ok = false, commits7d = -1, prev7d = -1)
        val o = velocityOverview(listOf(ok, bad))!!
        assertEquals(listOf(2L, 0L), o.weeks.map { it.commits }, "-1 不进柱子")
        assertEquals(1, o.unreadable)
        assertEquals(1, o.readable)
    }

    @Test
    fun noReadableReportIsNullNotZeros() {
        assertNull(velocityOverview(emptyList()))
        assertNull(velocityOverview(listOf(VelocityReport(project = "gone", ok = false))))
        assertNull(velocityOverview(listOf(VelocityReport(project = "empty", ok = true, weeks = emptyList()))), "ok 但没有周：也不编一张全 0 的图")
    }

    @Test
    fun trendFollowsTheEngineRule() {
        assertEquals("up", velocityTrend(5, 4))
        assertEquals("up", velocityTrend(11, 10))
        assertEquals("flat", velocityTrend(10, 10))
        assertEquals("flat", velocityTrend(10, 11))
        assertEquals("down", velocityTrend(4, 5))
        assertEquals("up", velocityTrend(3, 0))
        assertEquals("down", velocityTrend(0, 3))
        assertEquals("flat", velocityTrend(0, 0))
    }

    @Test
    fun unknownNumbersShowQuestionMarkNotZero() {
        assertEquals("?", velocityPerWeekText(-1.0))
        assertEquals("4.5", velocityPerWeekText(4.5))
        assertEquals("2.0", velocityPerWeekText(2.04))
        assertEquals("?", velocityTrendMark("unknown"))
        assertEquals("^", velocityTrendMark("up"))
        assertEquals("v", velocityTrendMark("down"))
        assertEquals("=", velocityTrendMark("flat"))
    }
}
