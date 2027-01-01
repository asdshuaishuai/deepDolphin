package canopy.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `velocity --json` 的两种形状（fixtures 是真引擎输出）：多项目回 `{results,…}` 信封、单项目回裸对象——
 * 只有 status 保证「单项目与多项目同形状」，velocity 不保证，两种都要收（引擎 README「客户端契约」）。
 */
class VelocityParseTest {
    private fun fixture(name: String): String =
        java.io.File("src/jvmTest/resources/fixtures/$name.json").readText()

    @Test
    fun multiProjectEnvelopeIsUnwrapped() {
        val reports = parseVelocity(fixture("velocity"))
        assertEquals(3, reports.size)
        assertEquals(listOf("vtest", "vtest2", "gameflow"), reports.map { it.project })
        assertTrue(reports.all { it.ok })
        val vtest = reports.first()
        assertEquals(12, vtest.weeks.size)
        assertTrue(vtest.weeks.last().partial, "本周恒标 partial")
        assertTrue(vtest.weeks.dropLast(1).none { it.partial })
        assertEquals(28, vtest.perDay.size)
        assertEquals(6, vtest.months.size)
        assertEquals("all-refs", vtest.scope)
        assertEquals(12L, vtest.windowWeeks)
    }

    @Test
    fun singleProjectBareObjectIsWrapped() {
        val reports = parseVelocity(fixture("velocity_one"))
        assertEquals(1, reports.size)
        assertEquals("vtest", reports.single().project)
        assertEquals(1L, reports.single().commits7d)
        assertEquals("up", reports.single().trend7d)
    }

    @Test
    fun unreadableProjectKeepsUnknownsAsMinusOne() {
        // 引擎对读不出的项目：ok=false、数值 -1、数组空、trend unknown、error 带原因（键一个不少）
        val raw = """
            {"project":"gone","ok":false,"branch":"","today":"","error":"not a readable git repository: /x",
             "weeks":[],"months":[],"perDay":[],"commits7d":-1,"prev7d":-1,"change7d":-1,"trend7d":"unknown",
             "commits28d":-1,"prev28d":-1,"change28d":-1,"trend28d":"unknown","perWeek":-1,"perMonth":-1,
             "activeDays28d":-1,"windowWeeks":12,"windowMonths":6,"windowDays":28,"scope":"all-refs",
             "scanned":-1,"scanLimit":20000,"truncated":false,"outsideWindow":-1}
        """.trimIndent()
        val r = parseVelocity(raw).single()
        assertEquals(false, r.ok)
        assertEquals(-1L, r.commits7d)
        assertEquals(-1.0, r.perWeek)
        assertEquals("unknown", r.trend7d)
        assertEquals("not a readable git repository: /x", r.error)
    }
}
