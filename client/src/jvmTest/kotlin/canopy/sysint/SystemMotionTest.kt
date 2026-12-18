// SystemMotionTest.kt —— 系统「减少动效」探测的纯解析判据。

package canopy.sysint

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SystemMotionTest {
    @Test
    fun envOverrideWinsOnEveryPlatform() {
        assertTrue(SystemMotion.interprets("Linux", mapOf("CANOPY_REDUCED_MOTION" to "1")) { null })
        assertTrue(SystemMotion.interprets("Mac OS X", mapOf("PREFERS_REDUCED_MOTION" to "1")) { null })
        assertFalse(SystemMotion.interprets("Linux", mapOf("CANOPY_REDUCED_MOTION" to "0")) { "true" })
    }

    @Test
    fun readsGnomeEnableAnimations() {
        var asked: List<String>? = null
        val on = SystemMotion.interprets("Linux", emptyMap()) { cmd -> asked = cmd; "false\n" }
        assertTrue(on)
        assertTrue(asked?.contains("org.gnome.desktop.interface") == true)
        assertFalse(SystemMotion.interprets("Linux", emptyMap()) { "true\n" })
        assertFalse(SystemMotion.interprets("Linux", emptyMap()) { null }, "命令缺席不阻塞、按不减少处理")
    }

    @Test
    fun readsMacUniversalAccess() {
        var asked: List<String>? = null
        val on = SystemMotion.interprets("Mac OS X", emptyMap()) { cmd -> asked = cmd; "1\n" }
        assertTrue(on)
        assertTrue(asked?.contains("com.apple.universalaccess") == true)
        assertFalse(SystemMotion.interprets("Mac OS X", emptyMap()) { "0\n" })
        assertFalse(SystemMotion.interprets("Windows 11", emptyMap()) { "1" })
    }
}
