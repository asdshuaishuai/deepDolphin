package canopy.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import java.awt.AWTException
import java.awt.Component
import java.awt.Container
import java.awt.IllegalComponentStateException
import java.awt.Rectangle
import java.awt.Robot
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities

/**
 * 场景内叠加层的登记处。
 *
 * 【为什么要有它】图谱两页的 WebView 走 SwingPanel 互操作——它是一个重量级的原生窗口（JOGL 的 GLCanvas，
 * 浏览器画面由 OpenGL 直接画上去），叠在宿主窗口的场景画布之上；Compose 渲染时还会把它的矩形从场景里
 * **挖空**（底下是原生窗口，挖空省得白画）。而命令面板、偏好设置、模态遮罩是画在 Compose 场景里的叠加层
 * （它们要跟着窗口走、不另开系统窗口），于是凡是压到 WebView 矩形上的部分都看不见：2027-01-01 真窗口实拍，
 * Ctrl+K 的面板只剩露出 WebView 上沿的那一截，遮罩也只压暗了 WebView 以外的区域。
 *
 * 【修法】叠加层打开期间把 WebView 的互操作节点整个挪到屏幕外（停放），原位画它被挪走前的最后一帧
 * （静帧）——叠加层盖在静帧上，观感与盖在图上一致；关掉即放回。浏览器不重建、不重载，缩放平移原样。
 * 停放而不是藏它的 AWT 组件，是因为挖空那块不由 AWT 管：藏组件 / 改不透明 / 让父容器重画都试过，
 * 露出来的都是更底下的 Swing 面板底色；挖空跟着节点的摆放位置走，挪出屏幕就没有挖空了。
 * 这里只做登记：叠加层打开时 [OverlayOpen]，WebView 那边看 [covered]（停放与静帧都在 HtmlWebView）。
 *
 * 为什么不把叠加层改成独立窗口（Compose Dialog 那样）：系统窗口的定位、焦点、透明都交给窗口管理器，
 * 不同桌面各有一套脾气；停放方案全部发生在本窗口内，行为确定。
 *
 * M3 的下拉菜单不受影响：它是 focusable 弹层，Compose Desktop 把这种弹层直接开成独立窗口。
 * **气泡提示（Tooltip）仍会被盖住**（非 focusable 弹层是场景内图层）——图谱页上会压进 WebView 的
 * 提示只有页头那几枚按钮的，暂记为已知残留。
 */
object SceneOverlays {
    private val _count = mutableIntStateOf(0)

    /** 有没有场景内叠加层开着。 */
    val covered: Boolean get() = _count.intValue > 0

    fun inc() {
        _count.intValue++
    }

    fun dec() {
        _count.intValue = (_count.intValue - 1).coerceAtLeast(0)
    }

    /** 测试复位。 */
    internal fun reset() {
        _count.intValue = 0
    }
}

/** 叠加层打开期间登记自己；[open] 变 false 或离开组合时注销。 */
@Composable
fun OverlayOpen(open: Boolean = true) {
    DisposableEffect(open) {
        if (open) SceneOverlays.inc()
        onDispose { if (open) SceneOverlays.dec() }
    }
}

/** 组件树里按谓词收集组件（深度优先）。 */
internal fun findComponents(
    root: Component?,
    out: MutableList<Component> = mutableListOf(),
    matches: (Component) -> Boolean,
): List<Component> {
    if (root == null) return out
    if (matches(root)) out.add(root)
    if (root is Container) for (child in root.components) findComponents(child, out, matches)
    return out
}

/**
 * WebView 的 AWT 组件的辨认：KCEF 把浏览器包成 java-cef 的 uiComponent——离屏渲染时它是 JOGL 的
 * `GLCanvas`（`org.cef.browser.CefBrowserOsr$1`），浏览器画面由 OpenGL 直接画到它的原生窗口上。
 * 库没有把它公开出来（WebViewState.webView 是库的 internal），所以按类名在宿主窗口的组件树里找
 * （取静帧要知道它在屏上的矩形）。
 */
internal fun isWebViewComponent(c: Component): Boolean = isWebViewClassName(c.javaClass.name)

/** 类名是否落在 java-cef / KCEF 的包里（带点：`org.cef.` 而不是 `org.cef` 前缀，免得误中 `org.cefxyz` 之类）。 */
internal fun isWebViewClassName(name: String): Boolean =
    name.startsWith("org.cef.") || name.startsWith("dev.datlag.kcef.")

/**
 * 取组件当前的画面当静帧，给 [SceneOverlays] 的停放用。
 *
 * 两条路：先让组件把自己 paint 进一张图（普通 Swing 组件走这条就够了，也不依赖它在屏上）；
 * 拿到的是一张空图（GLCanvas 的画面在 OpenGL 那边，paint 到 Graphics2D 里什么都没有——真窗口实测
 * 全透明）就退回屏幕取色：在 EDT 上、按组件在屏上的矩形取。那块矩形在屏上永远只有 WebView 自己
 * （它压着一切），所以取到的就是它的末帧；取的时候叠加层还没画出来（停放发生在叠加层组合的下一帧，
 * 那一帧才渲染），静帧里不会带着遮罩。两条都拿不到（没在屏上、取色不被允许）返回 null，只藏不画。
 */
internal fun captureStill(c: Component): BufferedImage? =
    captureComponent(c)?.takeIf(::hasVisiblePixels) ?: captureOnScreen(c)

/** 图里有没有不透明的点（抽样，够判断「全透明」就行）。 */
internal fun hasVisiblePixels(img: BufferedImage): Boolean {
    var x = 0
    while (x < img.width) {
        var y = 0
        while (y < img.height) {
            if (img.getRGB(x, y) ushr 24 != 0) return true
            y += 4
        }
        x += 4
    }
    return false
}

/** 把组件当前的画面画进一张图（ paint 到 BufferedImage）。尺寸为 0（还没布局）返回 null；必须在 EDT 上做。 */
internal fun captureComponent(c: Component): BufferedImage? {
    var img: BufferedImage? = null
    val capture = {
        val w = c.width
        val h = c.height
        if (w > 0 && h > 0) {
            val buf = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = buf.createGraphics()
            try {
                c.paint(g)
            } finally {
                g.dispose()
            }
            img = buf
        }
    }
    if (SwingUtilities.isEventDispatchThread()) capture() else SwingUtilities.invokeAndWait(capture)
    return img
}

/** 屏幕取色：按组件在屏上的矩形取。没在屏上 / 取色不被允许 / 无桌面环境都返回 null。 */
internal fun captureOnScreen(c: Component): BufferedImage? {
    var img: BufferedImage? = null
    val capture = {
        img = try {
            val loc = c.locationOnScreen
            if (c.width > 0 && c.height > 0) Robot().createScreenCapture(Rectangle(loc.x, loc.y, c.width, c.height)) else null
        } catch (e: IllegalComponentStateException) {
            null
        } catch (e: AWTException) {
            null
        } catch (e: UnsupportedOperationException) {
            null   // 无桌面环境（headless）
        }
    }
    if (SwingUtilities.isEventDispatchThread()) capture() else SwingUtilities.invokeAndWait(capture)
    return img
}
