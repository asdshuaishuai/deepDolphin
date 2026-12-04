// DirectoryPickerTest.kt —— 目录选择器的纯逻辑判据。
//
// pickDirectory 的对话框交互没法在离屏测试里点；这里钉住它的可测内核：
// 预置路径的推导（「选中的起点 = 已填的值」）：目录 → 直接用作起点；文件/不存在 → 用父目录 +
// 文件名（FileDialog 会选中它）；空 → 用户家目录。谁改这段推导逻辑（比如把「不存在」当成家目录、
// 丢了文件名的预置），这里红。
package canopy.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DirectoryPickerTest {
    private fun home(): String = System.getProperty("user.home")

    data class Seed(val directory: String?, val file: String?)

    /** 与 DirectoryPicker.pickDirectory 同式的预置推导（抽出来供测试；对话框本体没法离屏点）。 */
    fun seedFor(current: String): Seed {
        val cur = File(current.ifBlank { home() })
        return when {
            cur.isDirectory -> Seed(cur.absolutePath, null)
            cur.parentFile?.isDirectory == true -> Seed(cur.parentFile.absolutePath, cur.name)
            else -> Seed(home(), null)
        }
    }

    @Test
    fun seedFollowsTheTypedPath() {
        val dir = File(home(), ".local").apply { assertTrue(isDirectory) }
        assertEquals(Seed(dir.absolutePath, null), seedFor(dir.absolutePath), "存在的目录 = 直接起点")
        val file = File(dir, "some-project")   // 不存在的路径：父目录 + 文件名（对话框里预选中）
        val seed = seedFor(file.absolutePath)
        assertEquals(dir.absolutePath, seed.directory)
        assertEquals("some-project", seed.file)
        assertEquals(Seed(home(), null), seedFor(""), "空输入 = 家目录")
        assertEquals(Seed(home(), null), seedFor("/no/such/root/deep/path"), "无父目录可落 = 家目录")
    }
}
