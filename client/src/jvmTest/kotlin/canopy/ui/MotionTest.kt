// MotionTest.kt —— 动效令牌与层反馈的判据（纯函数层，不起界面）。
//
// 【为什么要有它】Interactions.kt 把时长、曲线、按下色收成一处，界面只说「静置 / 悬停 / 按下各是什么色」。
// 收口之后「按住那一瞬字还读不读得清」就不再是十几个调用点各自的运气，而是 pressedOf 一个函数的责任——
// 这里逐套皮肤把它钉住。macOS 两档令牌、曲线方向、页签下划线的目标区间、骨架静态、时间串解析缓存、
// 确认框的「只有点了确认才执行」、页面舞台不做过渡、颜色动画按预乘插值（不经过半透明黑）、
// 侧栏层的悬停 / 按下色、动画层上不许再叠静态底色（同链的 .background 会把层反馈整个盖住）也各有一条。
// 界面级的判据（像素量）在 InteractionUiTest。

package canopy.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MotionTest {

    @BeforeTest
    fun pinDefaultSkin() {
        Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
    }

    @AfterTest
    fun restoreDefaultSkin() {
        // 逐皮肤那条会一路换到最后一套：跑完换回默认，别把后面的判据留在别的皮肤上
        Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
    }

    @Test
    fun tokensMatchMacOsAndCurvesLandOnTheirEndpoints() {
        assertEquals(120, Motion.quick, "macOS DSMotion.quick = easeOut 0.12s")
        assertEquals(200, Motion.standard, "macOS DSMotion.standard = easeInOut 0.20s")
        assertTrue(Motion.quick < Motion.standard, "即时反馈必须短于连续/模态动画")
        for (easing in listOf(Motion.easeOut, Motion.easeInOut)) {
            assertEquals(0f, easing.transform(0f), 0.001f)
            assertEquals(1f, easing.transform(1f), 0.001f)
            var last = -1f
            for (i in 0..20) {
                val v = easing.transform(i / 20f)
                assertTrue(v >= last, "曲线必须单调：$easing 在 ${i / 20f} 回退")
                last = v
            }
        }
        assertTrue(Motion.easeOut.transform(0.25f) > Motion.easeInOut.transform(0.25f), "easeOut 在前段应比 easeInOut 响应更快")
        assertTrue(Motion.easeOut.transform(0.5f) > 0.5f, "easeOut 半程应已走过一半")
        assertTrue(Motion.easeInOut.transform(0.25f) < 0.5f, "easeInOut 前段应缓慢加速")
        assertTrue(Motion.easeInOut.transform(0.75f) > 0.5f, "easeInOut 后段应缓慢减速")
    }

    @Test
    fun specsCarryTheMacOsTokens() {
        val standard = standardTween<Float>()
        assertEquals(Motion.standard, standard.durationMillis)
        assertSame(Motion.easeInOut, standard.easing)
        val quick = quickTween<Float>()
        assertEquals(Motion.quick, quick.durationMillis)
        assertSame(Motion.easeOut, quick.easing)
    }

    @Test
    fun reducedMotionCollapsesDurationButKeepsFeedback() {
        val oldReduced = Motion.reducedMotion
        try {
            Motion.reducedMotion = true
            assertEquals(0, Motion.duration(Motion.quick))
            assertEquals(0, standardTween<Float>().durationMillis)
            assertEquals(0, quickTween<Float>().durationMillis)
            assertEquals(Motion.quick, Motion.quick, "令牌基线不被设置改写")
        } finally {
            Motion.reducedMotion = oldReduced
        }
    }

    @Test
    fun pageStageSwitchesRoutesWithoutAnimation() {
        val main = java.io.File("src/jvmMain/kotlin/canopy/Main.kt").readText()
        val stage = main.substringAfter("private fun PageStage(").substringBefore("/** 导航文字左缘")
        assertTrue(stage.contains("when (route)"), "普通页面必须像 macOS switch 一样直接切换")
        assertFalse(stage.contains("AnimatedContent"), "页面舞台不得再做交叉淡入淡出")
        assertFalse(stage.contains("slideInVertically"), "页面切换不得上浮")
        assertFalse(stage.contains("fadeIn") || stage.contains("fadeOut"), "页面切换不得淡入淡出")
    }

    @Test
    fun premultipliedColourTweenDoesNotPassThroughBlack() {
        // 透明黑 → 不透明的浅灰（真实皮肤里 CardHover 就是这种色）：非预乘插值的中点是「半透明的黑」，
        // 画出来先暗一下；预乘之后的中点是「半透明的同一个浅灰」
        val light = Color(247, 247, 247)
        fun midpoint(x: Color, y: Color): Color {
            val vx = PremultipliedColorConverter.convertToVector(x)
            val vy = PremultipliedColorConverter.convertToVector(y)
            return PremultipliedColorConverter.convertFromVector(
                AnimationVector4D((vx.v1 + vy.v1) / 2, (vx.v2 + vy.v2) / 2, (vx.v3 + vy.v3) / 2, (vx.v4 + vy.v4) / 2),
            )
        }
        val mid = midpoint(Color.Transparent, light)
        // Compose 的 sRGB 颜色按 8 位存：0.5 落到 128/255，容差给一个量化步长
        assertEquals(0.5f, mid.alpha, 0.004f, "中点的透明度是一半")
        assertTrue(mid.red > 0.95f && mid.green > 0.95f && mid.blue > 0.95f, "中点仍是那个浅灰，不是黑：$mid")
        val overSidebar = mid.compositeOver(Color(250, 250, 250))
        assertTrue(overSidebar.red > 0.96f, "中点画在侧栏上不该发暗：${overSidebar.red}")

        // 两个不透明色之间：预乘与逐分量插值完全一样
        val a = Color(0xFF10642B)
        val b = Color(0xFF5A2D82)
        val half = midpoint(a, b)
        // 参照是 animateColorAsState 的做法：逐分量插值（Compose 的 Color.lerp 走 OkLab，不是同一个东西）
        val plain = Color((a.red + b.red) / 2, (a.green + b.green) / 2, (a.blue + b.blue) / 2, 1f)
        assertTrue(
            kotlin.math.abs(half.red - plain.red) < 0.004f && kotlin.math.abs(half.green - plain.green) < 0.004f && kotlin.math.abs(half.blue - plain.blue) < 0.004f,
            "不透明色之间与逐分量插值一致：$half vs $plain",
        )

        // 来回一圈不丢信息：透明、半透明染色、不透明深色
        for (c in listOf(Color.Transparent, Palette.Accent.copy(alpha = 0.10f), Color.Black, Color.White, Color(0x80FF00FF))) {
            val back = PremultipliedColorConverter.convertFromVector(PremultipliedColorConverter.convertToVector(c))
            assertTrue(kotlin.math.abs(back.alpha - c.alpha) < 0.002f && back.toArgb() ushr 24 == c.toArgb() ushr 24, "往返后还是同一个色：$c -> $back")
        }
    }

    @Test
    fun layerHoverIsVisibleOnEverySkinsSidebarAndPressedKeepsTextReadable() {
        // 「静置 = 底色」的层（侧栏导航项、仓库行）：悬停相对侧栏底色算，每套皮肤上都看得出来；
        // 按下更远一档，且主文字在上面仍是 AA
        var checked = 0
        for (skin in Skins.all) {
            Skins.apply(skin)
            val backdrop = if (Palette.Sidebar.alpha < 1f) Palette.Sidebar.compositeOver(Palette.BgBase) else Palette.Sidebar
            val fg = Palette.TextPrimary
            val hover = layerHover(backdrop, fg)
            val pressed = layerPressed(backdrop, fg)
            val hoverContrast = contrastOf(backdrop, hover)
            assertTrue(hoverContrast >= 1.08f, "${skin.id}：悬停色与侧栏只差 ${"%.3f".format(hoverContrast)}，看不出来")
            // 按下比悬停离底色更远（浅底更暗、深底更亮）
            assertTrue(contrastOf(backdrop, pressed) > hoverContrast, "${skin.id}：按下应比悬停更明显")
            assertTrue(contrastOf(fg, pressed) >= 4.5f, "${skin.id}：按下面上主文字对比度 ${"%.2f".format(contrastOf(fg, pressed))} < 4.5")
            checked++
        }
        assertTrue(checked == Skins.all.size)

        // 保底分支的夹具：亮度 0.2 的中灰底 + 黑字，静置对比度约 5.0——压满 12% 会破 4.5，压暗量要自己收
        val grey = grayWithLuminance(0.20f)
        val guarded = layerPressed(grey, Color.Black)
        assertTrue(contrastOf(Color.Black, lerp(grey, Color.Black, LayerPressStrength)) < 4.5f, "夹具本身：压满会破 4.5")
        assertTrue(contrastOf(Color.Black, guarded) >= 4.5f, "按下面上的字破了 4.5：${"%.2f".format(contrastOf(Color.Black, guarded))}")
        assertTrue(guarded.luminance() < grey.luminance(), "收了压暗量，但仍然比底色暗")
    }

    @Test
    fun solidPressedIsDarkerAndKeepsItsTextReadableInEverySkin() {
        // 实心按钮的 (底, 字) 组合：accent 配皮肤自带的 OnAccent，语义色配 readableOn（与 FluentButton 同一取法）
        var checked = 0
        for (skin in Skins.all) {
            Skins.apply(skin)
            val pairs = listOf(
                Palette.Accent to Palette.OnAccent,
                Palette.Shallow to readableOn(Palette.Shallow),
                Palette.Deep to readableOn(Palette.Deep),
                Palette.Red to readableOn(Palette.Red),
            )
            for ((idle, fg) in pairs) {
                val pressed = pressedOf(idle, fg)
                val contrast = contrastOf(fg, pressed)
                assertTrue(contrast >= 4.5f, "${skin.id}：按下面上的字对比度 ${"%.2f".format(contrast)} < 4.5")
                // 「按下看得见」：压暗量没被完全收回。只有连压 2% 都会破 4.5 的极端组合才允许原地不动
                if (contrastOf(fg, lerp(idle, Color.Black, 0.02f)) >= 4.5f) {
                    assertTrue(pressed.luminance() < idle.luminance(), "${skin.id}：按下面应比静置暗")
                }
                checked++
            }
        }
        assertTrue(checked >= Skins.all.size * 4, "逐皮肤逐组合都量到了")
    }

    @Test
    fun solidPressedBacksOffWhenDarkTextWouldFade() {
        // 亮度 0.2 左右的中灰底 + 黑字：静置对比度约 5.0，按 Fluent 的最大压暗量（18%）会掉到 4.5 以下。
        // 浅色皮肤上「浅底深字」就是这种局面——压暗量要自己收，收完仍要比静置暗（有反馈）。
        val idle = grayWithLuminance(0.20f)
        val fg = Color.Black
        assertTrue(contrastOf(fg, idle) in 4.8f..5.2f, "夹具本身应贴近 AA 线")
        val pressed = pressedOf(idle, fg)
        assertTrue(contrastOf(fg, pressed) >= 4.5f, "按下面上的字破了 4.5：${"%.2f".format(contrastOf(fg, pressed))}")
        assertTrue(pressed.luminance() < idle.luminance(), "压暗量收小了，但仍应比静置暗")
    }

    @Test
    fun tintedLayerPressedKeepsAlphaSoTheSelectionStays() {
        val tint = Palette.Accent.copy(alpha = 0.10f)
        val pressed = tintPressed(tint)
        assertEquals(tint.alpha, pressed.alpha, 0.001f, "透明度原样保留——导航项按下时不丢「选中」的染色")
        assertTrue(pressed.luminance() < tint.luminance(), "同透明度朝黑压")
    }

    @Test
    fun underlineTargetIsNullUntilMeasuredOrWhenOutOfBounds() {
        val r = Rect(10f, 0f, 50f, 40f)
        assertEquals(r, indicatorTrack(listOf(null, r), 1), "量到了就给区间")
        assertNull(indicatorTrack(listOf(null, r), 0), "这一格还没量到")
        assertNull(indicatorTrack(listOf(null, r), 2), "越界")
        assertNull(indicatorTrack(listOf(null, r), -1), "负索引")
        assertNull(indicatorTrack(listOf(Rect(3f, 0f, 3f, 40f)), 0), "零宽（还没布局出来）")
    }

    @Test
    fun skeletonIsStaticAndHasNoInfiniteAnimation() {
        val design = java.io.File("src/jvmMain/kotlin/canopy/ui/Design.kt").readText()
        val skeleton = design.substringAfter("private fun Modifier.skeletonSurface").substringBefore("/** 单行文字占位")
        assertTrue(skeleton.contains("clip(shape).background(Palette.CardHover)"), "骨架只能是静态占位色")
        assertFalse(design.contains("rememberInfiniteTransition"), "客户端不得保留无限骨架微光")
        assertFalse(design.contains("sweepLeft"), "微光几何应随动画一起退役")
    }

    @Test
    fun timestampIsParsedOncePerDistinctString() {
        // 两个串都必须是这条判据独占的：缓存是进程级的，Gradle 把全部判据类放在同一个 JVM 里跑。
        // 原先用 "not-a-time"——BoardContractTest 已经拿它问过一次，全量跑时这里断言的其实是
        // 「别人的第二次」，单跑本类绿、全量红（2026-12-05 门禁抓到）。
        val iso = "1997-03-04T05:06:07+08:00"
        val before = epochParseCount.get()
        val first = epochMillisOf(iso)
        assertEquals(java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli(), first)
        assertEquals(first, epochMillisOf(iso))
        assertEquals(before + 1, epochParseCount.get(), "同一个串第二次不再解析")

        val bad = "motion-not-a-time"
        val beforeBad = epochParseCount.get()
        assertNull(epochMillisOf(bad))
        assertNull(epochMillisOf(bad))
        assertEquals(beforeBad + 1, epochParseCount.get(), "解析不了的结论同样记住")
    }

    @Test
    fun noRippleIndicationIsOneIdentityThatOnlyDrawsContent() {
        assertSame(NoRippleIndication, NoRippleIndication)
        assertEquals(NoRippleIndication, NoRippleIndication, "按对象身份比较（判据里可以拿 LocalIndication.current 对它）")
        val factory = NoRippleIndication as IndicationNodeFactory
        val a = factory.create(MutableInteractionSource())
        val b = factory.create(MutableInteractionSource())
        assertSame(a, b, "每次 create 给同一个什么都不画的节点")
    }

    @Test
    fun rootThemeProvidesTheNoRippleIndication() {
        // 全局关水波纹只有这一处接线：根主题下把 LocalIndication 换成 NoRippleIndication。
        // 摘了它，任何一处没写 indication = null 的 clickable 都会把 Material 水波纹带回来
        val main = java.io.File("src/jvmMain/kotlin/canopy/Main.kt").readText()
        assertTrue(
            Regex("""LocalIndication provides (canopy\.ui\.)?NoRippleIndication""").containsMatchIn(main),
            "Main.kt 的根主题没有提供 NoRippleIndication",
        )
    }

    @Test
    fun noClickableCallSiteLeavesItsIndicationToMaterial() {
        // 每一处 clickable 都显式写 indication：根主题的全局 NoRipple 是第一道，这里是第二道——
        // 哪天有人动了根上那一行，也不会有哪个调用点悄悄冒回水波纹
        val dir = java.io.File("src/jvmMain/kotlin/canopy")
        val files = dir.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(files.size > 20, "源码目录没找到（${dir.absolutePath}）")
        val bare = files.flatMap { f ->
            val text = f.readText()
            Regex("""\.clickable\(""").findAll(text).filter { m ->
                // 取到与左括号配对的右括号为止，看这段调用里有没有 indication 这个实参
                var depth = 0
                var end = text.lastIndex
                for (i in m.range.last..text.lastIndex) {
                    when (text[i]) {
                        '(' -> depth++
                        ')' -> { depth--; if (depth == 0) { end = i; break } }
                    }
                }
                !text.substring(m.range.first, end + 1).contains("indication")
            }.map { "${f.name}:${text.substring(0, it.range.first).count { c -> c == '\n' } + 1}" }
        }
        assertTrue(bare.isEmpty(), "这些 clickable 没写 indication（会回落到 Material 水波纹）：$bare")
    }

    @Test
    fun noStaticFillIsPaintedOverAnAnimatedLayer() {
        // 同一条修饰符链里，动画层（subtleLayer / toneFill）后面不许再挂 .background(...)：
        // 链上靠后的画在靠前的上面，一层不透明的静态底会把动画层整个盖住——悬停 / 按下全看不见，
        // 而代码读起来像是接了线的。2026-12-05 扫描单的模式页签就出过（选中那颗的 accent 底盖住自己的层）。
        val dir = java.io.File("src/jvmMain/kotlin/canopy")
        val masked = dir.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            val text = f.readText()
            Regex("""\.(subtleLayer|toneFill)\(""").findAll(text).filter { m -> staticFillFollows(text, m.range.last) }
                .map { "${f.name}:${text.substring(0, it.range.first).count { c -> c == '\n' } + 1}" }
        }.toList()
        assertTrue(masked.isEmpty(), "这些动画层被同一条链上靠后的静态 background 盖住了：$masked")
    }

    /**
     * 从 [openParen]（层调用的左括号）起，看完这次调用与它后面的链上成员：有没有 `background`。
     * 调用收口之后，同一行里紧跟的、以及之后每个以「.name(」开头的续行，都还算同一条链。
     */
    private fun staticFillFollows(text: String, openParen: Int): Boolean {
        var depth = 0
        var i = openParen
        while (i < text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> depth--
            }
            if (depth == 0) break
            i++
        }
        val lineEnd = text.indexOf('\n', i).let { if (it < 0) text.length else it }
        if (Regex("""\.background\(""").containsMatchIn(text.substring(i, lineEnd))) return true
        // 从换行符**之后**起：从 lineEnd 起的话第一个元素是空串，循环第一圈就当作「链结束了」（第一版就这么漏过一次）
        for (line in text.substring(minOf(lineEnd + 1, text.length)).lines()) {
            val member = Regex("""^\s*\.(\w+)\(""").find(line) ?: break
            if (member.groupValues[1] == "background") return true
        }
        return false
    }

    @Test
    fun confirmRunsOnlyOnYesAndOnlyOnce() {
        val model = AppModel("stub-nonexistent")
        try {
            var ran = 0
            model.askConfirm(ConfirmRequest("删掉？", "引擎不留备份", "删除") { ran++ })
            assertNotNull(model.confirm.value, "有请求就挂着")

            model.resolveConfirm(false)
            assertNull(model.confirm.value, "取消 = 请求清掉")
            assertEquals(0, ran, "取消不执行")

            model.resolveConfirm(true)
            assertEquals(0, ran, "没有待答的请求时，再点确认也什么都不做")

            model.askConfirm(ConfirmRequest("删掉？", "引擎不留备份", "删除") { ran++ })
            model.resolveConfirm(true)
            model.resolveConfirm(true)
            assertEquals(1, ran, "同一次请求只执行一次")
        } finally {
            model.stop()
        }
    }

    @Test
    fun confirmCallbackMayRaiseTheNextConfirm() {
        // 「确认 = 先清请求再执行回调」：回调里再弹下一层确认，不会被这一下误清
        val model = AppModel("stub-nonexistent")
        try {
            val second = ConfirmRequest("第二步", "…", "继续") {}
            model.askConfirm(ConfirmRequest("第一步", "…", "下一步") { model.askConfirm(second) })
            model.resolveConfirm(true)
            assertSame(second, model.confirm.value, "回调里弹出的新确认要留得住")
        } finally {
            model.stop()
        }
    }

    /** 亮度落在 [target]（±0.005）的中灰：给「贴近对比度底线」的夹具。 */
    private fun grayWithLuminance(target: Float): Color {
        var lo = 0f
        var hi = 1f
        repeat(40) {
            val mid = (lo + hi) / 2f
            if (Color(mid, mid, mid).luminance() < target) lo = mid else hi = mid
        }
        val v = (lo + hi) / 2f
        assertTrue(abs(Color(v, v, v).luminance() - target) < 0.005f)
        return Color(v, v, v)
    }
}
