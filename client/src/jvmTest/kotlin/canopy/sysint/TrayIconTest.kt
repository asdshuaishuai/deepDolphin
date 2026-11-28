// TrayIconTest.kt —— 托盘图标 = 应用图标本身的判据。
//
// 托盘是窗口 / 任务栏 / 启动器之外唯一一处曾经「自成一派」的图标面：原先自画一个
// 「accent 圆 + 白点」，用户看到的就是「图标没生效」。现在 trayImage() 画的是资源里的
// 应用图标（icon/canopy.png，构建时从 assets/icon/out 并入，与窗口 / 打包器同一出处）。
// 这条判据把「托盘 = 应用图标」钉死：谁把它改回程序画的圆点，这里就红。
package canopy.sysint

import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TrayIconTest {
    @Test
    fun trayImageIsTheAppMarkScaledTo22() {
        val src = assertNotNull(
            TrayQuickView::class.java.getResourceAsStream("/icon/canopy.png")?.use { ImageIO.read(it) },
            "资源里没有 /icon/canopy.png（jvmProcessResources 没并入图标）",
        )
        assertEquals(256, src.width)
        val tray = TrayQuickView.trayImage()
        assertEquals(22, tray.width)
        assertEquals(22, tray.height)
        // 逐像素等于「资源图标按同一条绘制路径缩到 22」——托盘和窗口用的是同一张图
        val expected = TrayQuickView.testTrayIconFrom(src)
        for (y in 0 until 22) for (x in 0 until 22) {
            assertEquals(expected.getRGB(x, y), tray.getRGB(x, y), "($x, $y) 与缩放后的应用图标不一致")
        }
        // 反向守卫：不该再是旧的自画圆点（accent 圆的像素分布只有两三种颜色）
        val hues = HashSet<Int>()
        for (y in 0 until 22) for (x in 0 until 22) {
            val p = tray.getRGB(x, y)
            if (p ushr 24 != 0) hues.add(p)
        }
        assertTrue(hues.size > 32, "托盘图标应当是缩放的应用图标（多色），只有 ${hues.size} 种像素 = 可能还是自画圆点")
    }

    @Test
    fun trayImageFallsBackToCircleWithoutResource() {
        val fallback = TrayQuickView.testTrayIconFrom(null)
        // 防御路径：资源缺失时退回圆点（中心是白色圆点、圆内是 accent 底）——但正常构建不会走到
        val center = fallback.getRGB(11, 11)
        assertEquals(-1, center, "防御路径的中心应是白点")
    }
}
