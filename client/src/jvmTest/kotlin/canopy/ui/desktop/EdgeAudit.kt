// EdgeAudit.kt —— 留白纪律的量法（画布与外壳各页共用，只在测试里用）。
//
// 【为什么要有它】用户三次实拍指出文字贴边。前两次都是「挑几处钉住」，漏掉的照样贴边：判据必须量**每一个**文字。
// 做法是在真实组件树上逐个文字向上找最近的边框容器（[D4Edge] 标记），量它到边框四个方向的距离：
// 外框（卡片 / 面板 / 画板 / 舞台 / 窗口条）≥ [CANVAS_FRAME_INSET]，内框（卡内带描边或底色的行 / 格子 / 信息盒）≥ [CANVAS_INNER_INSET]，
// 控件（胶囊 / 标签 / 按钮 / 输入框）不计；没挂类别本身就是违规——漏挂等于红，不靠人记得去补钉。
// 同时抓「不在滚动视口里的文字被边框裁掉」。
//
// 【两条明写的放宽】边框容器自己在滚动、或文字与它之间隔着滚动视口 → 滚动轴方向的距离不量（滚动内容本来就从
// 边框下走过，量出来的数字只取决于滚了多少），横轴照量；容差 0.75dp（按场景倍率绘制时坐标取整到像素，12 会量成 11.x）。

package canopy.ui.desktop

import canopy.ui.D4EdgeKey
import canopy.ui.D4Edge
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.SemanticsMatcher
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class EdgeAudit {
    val violations = ArrayList<String>()

    /** 量过的文字段数：判据全绿之外还得证明没量个空。 */
    var audited = 0
        private set

    /**
     * 量 [region]（根坐标 px，null = 整个根）里的每段文字。[scale] = px / dp（含场景倍率与密度）。
     * 写成普通成员而不是 ComposeUiTest 的扩展：成员扩展只能在类内部调用，各页的用例拿不到。
     */
    fun audit(test: ComposeUiTest, scope: String, region: Rect? = null, scale: Float = test.density.density) {
        with(test) {
        val anyText = SemanticsMatcher("hasText") { it.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true }
        val nodes = onAllNodes(anyText, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { region == null || unclipped(it).overlaps(region) }
        assertTrue(nodes.isNotEmpty(), "$scope：区域 $region 里一段文字都没有——判据量了个空")
        audited += nodes.size
        for (n in nodes) {
            val text = n.config.getOrNull(SemanticsProperties.Text)!!.joinToString(" ") { it.text }.take(22)
            val box = unclipped(n)
            val visible = n.boundsInRoot
            if (visible.width < box.width - 1.5f || visible.height < box.height - 1.5f) {
                // 被裁：滚动视口里的文字被裁是正常的（懒列表滚出视口的条目可见边界是 0，也一样）；其余一律算「被边框切掉」。
                // 一路走到根：别在 FRAME 就停——卡在列表里被视口裁掉是列表的事，不是卡的边框切的。
                var a: SemanticsNode? = n.parent
                var scrollable = false
                while (a != null) {
                    if (a.config.contains(SemanticsProperties.VerticalScrollAxisRange) || a.config.contains(SemanticsProperties.HorizontalScrollAxisRange)) scrollable = true
                    a = a.parent
                }
                if (!scrollable) violations.add("$scope：被裁掉的文字「$text」排版 $box 可见 $visible")
                continue
            }
            var edge: SemanticsNode? = n.parent
            var kind: D4Edge? = null
            while (edge != null) {
                kind = edge.config.getOrNull(D4EdgeKey)
                if (kind != null) break
                edge = edge.parent
            }
            if (edge == null || kind == null) {
                violations.add("$scope：文字「$text」外面没有任何边框容器标记（D4Edge）——新画的容器忘了挂类别")
                continue
            }
            if (kind == D4Edge.CONTROL) continue
            val (scrolledV, scrolledH) = scrolledBetween(n, edge)
            // 边框容器取 boundsInRoot（= 含内边距的外框）；layoutInfo.coordinates 给的是它的内容盒（内边距之内），不能用
            val e = edge.boundsInRoot
            val gaps = listOf(
                "左" to (box.left - e.left) / scale, "右" to (e.right - box.right) / scale,
                "上" to (box.top - e.top) / scale, "下" to (e.bottom - box.bottom) / scale,
            )
            val floor = if (kind == D4Edge.FRAME) CANVAS_FRAME_INSET else CANVAS_INNER_INSET
            gaps.filter { (side, gap) ->
                gap < floor - 0.75f && !(scrolledH && (side == "左" || side == "右")) && !(scrolledV && (side == "上" || side == "下"))
            }.forEach { (side, gap) ->
                violations.add("$scope：$kind「$text」离${side}边 ${"%.1f".format(gap)}dp < $floor")
            }
        }
        }
    }

    fun report(limit: Int = 2000): String = "文字贴边 / 被裁（${violations.size} 处）：\n" + violations.distinct().take(limit).joinToString("\n")

    /**
     * 徽标文字必须完整落在它所在的每一层控件里：可见边界 = 排版边界（没被任何祖先裁掉），且不越过任一控件（CONTROL）的边界。
     * 画板「执行者 · Canopy Agent [默认]」的徽标原来被卡片圆角边裁掉一半（用户 2027-01-01 实拍圈出）。
     */
    fun assertBadgeInsideControls(test: ComposeUiTest, badgeText: String, where: String, minInsetDp: Float = 0f, ownTag: Boolean = false) {
        with(test) {
            val nodes = onAllNodesWithText(badgeText, useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(nodes.isNotEmpty(), "$where：没找到徽标「$badgeText」")
            val insetPx = minInsetDp * density.density
            for (n in nodes) {
                if (ownTag) {
                    // 徽标是独立的一片标签（自己带淡铺 + 描边的控件容器），不是直接贴在按钮里的实心块；
                    // 按钮本身是更外层那个可点的控件
                    val tag = checkNotNull(firstControlOf(n)) { "$where：徽标「$badgeText」没有控件容器" }
                    assertFalse(tag.config.contains(SemanticsActions.OnClick), "$where：徽标「$badgeText」最近的那层控件不该是可点的按钮（它应是自己的标签片）")
                    var c = tag.parent
                    while (c != null && !c.config.contains(SemanticsActions.OnClick)) c = c.parent
                    assertNotNull(c, "$where：徽标「$badgeText」外面应是一个可点的按钮")
                }
                val visible = n.boundsInRoot
                val full = unclipped(n)
                assertTrue(visible.width >= full.width - 1.5f && visible.height >= full.height - 1.5f, "$where：徽标「$badgeText」被裁：排版 $full 可见 $visible")
                var c = n.parent
                while (c != null) {
                    if (c.config.getOrNull(D4EdgeKey) == D4Edge.CONTROL) {
                        val box = c.boundsInRoot
                        assertTrue(
                            visible.left >= box.left - 0.5f && visible.right <= box.right + 0.5f && visible.top >= box.top - 0.5f && visible.bottom <= box.bottom + 0.5f,
                            "$where：徽标「$badgeText」越过控件边界：徽标 $visible 控件 $box",
                        )
                        // 最近那层控件就是徽标片本身：字到片边的左右留白（实心片原来只有 4dp，字挤在边上）
                        if (insetPx > 0f && c === firstControlOf(n)) {
                            assertTrue(
                                visible.left - box.left >= insetPx - 0.75f && box.right - visible.right >= insetPx - 0.75f,
                                "$where：徽标「$badgeText」字到片边不足 ${minInsetDp}dp：徽标 $visible 片 $box",
                            )
                        }
                    }
                    c = c.parent
                }
            }
        }
    }

    private fun firstControlOf(n: SemanticsNode): SemanticsNode? {
        var c = n.parent
        while (c != null && c.config.getOrNull(D4EdgeKey) != D4Edge.CONTROL) c = c.parent
        return c
    }

    private fun unclipped(n: SemanticsNode): Rect {
        val c = n.layoutInfo.coordinates
        return Rect(c.localToRoot(Offset.Zero), c.localToRoot(Offset(c.size.width.toFloat(), c.size.height.toFloat())))
    }

    /** 从文字往上走到 [stop]（不含）经过的滚动视口：返回（纵向, 横向）。 */
    private fun scrolledBetween(text: SemanticsNode, stop: SemanticsNode?): Pair<Boolean, Boolean> {
        var v = false
        var h = false
        var a: SemanticsNode? = text.parent
        while (a != null && a !== stop) {
            if (a.config.contains(SemanticsProperties.VerticalScrollAxisRange)) v = true
            if (a.config.contains(SemanticsProperties.HorizontalScrollAxisRange)) h = true
            a = a.parent
        }
        return v to h
    }
}
