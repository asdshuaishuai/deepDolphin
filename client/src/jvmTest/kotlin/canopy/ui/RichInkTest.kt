// RichInkTest.kt —— 文档墨色的判据：逐皮肤量「墨 × 它实际落在的表面」的对比度，并钉住并排角色的色差。
//
// 【为什么要有它】RichInks 只取文字级令牌，SkinTest 已保证它们在「静置面」上 ≥ 4.5。但文档渲染还自己铺了几种底
// （代码块 65% 的页面底、行内代码 14% 的底片、diff 的增删色带、表头带、引用浅底），这些面不在 SkinTest 的清单里。
// 这里按同样的算法把它们算出来量一遍：换肤、调底色不透明度、改墨色表时这里先红。

package canopy.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RichInkTest {

    private fun on(fg: Color, surface: Color): Float =
        contrastOf(if (fg.alpha >= 0.999f) fg else fg.compositeOver(surface), surface)

    private fun worst(fg: Color, surfaces: List<Color>): Pair<Float, Color> =
        surfaces.minOf { on(fg, it) }.let { c -> c to surfaces.first { on(fg, it) == c } }

    private fun hex(c: Color): String = String.format("#%02x%02x%02x%02x", (c.alpha * 255f).toInt(), (c.red * 255f).toInt(), (c.green * 255f).toInt(), (c.blue * 255f).toInt())

    /** 每套皮肤里文档会落到的「面下」（页面底 / 落在各底色上的卡片）。 */
    private fun unders(skin: Skin): List<Color> =
        backdropBases(skin.backdrop, skin.bgBase).flatMap { base -> listOf(base, skin.card.compositeOver(base)) }

    @Test
    fun everyInkReadsOnTheSurfaceItIsDrawnOnInEverySkin() {
        val failures = ArrayList<String>()
        val table = StringBuilder()
        try {
            Skins.all.forEach { skin ->
                Skins.apply(skin)
                val under = unders(skin)
                val codeSurfaces = under.map { RichInks.codeSurface().compositeOver(it) }
                val checks = ArrayList<Triple<String, Color, List<Color>>>()
                // 代码正文：所有角色都可能出现在普通代码面上
                for (ink in CodeInk.entries) {
                    val own = RichInks.codeBand(ink)
                    val surfaces = codeSurfaces + if (own.alpha > 0f) under.map { own.compositeOver(it) } else emptyList()
                    checks += Triple("代码 $ink", RichInks.code(ink), surfaces)
                }
                // 行内代码底片落在页面 / 卡片上，也落在表头带上（表头里的 `cambium scan`）
                val chipGrounds = under + under.map { RichInks.codeSurface().compositeOver(it) }
                checks += Triple("行内代码", RichInks.inlineCode, chipGrounds.map { RichInks.inlineCodeChip().compositeOver(it) })
                checks += Triple("链接", RichInks.link, under)
                for (level in 1..4) checks += Triple("标题 $level", RichInks.heading(level), under)
                for (level in 0..3) checks += Triple("列表标记 $level", RichInks.bullet(level), under)
                checks += Triple("引用正文", RichInks.quoteText, under.map { RichInks.quoteFill().compositeOver(it) })
                checks += Triple("表头文字", Palette.TextPrimary, under.map { RichInks.tableHead.compositeOver(it) })
                checks += Triple("表头次级文字", Palette.TextSecondary, under.map { RichInks.tableHead.compositeOver(it) })
                checks += Triple("代码语言标签", Palette.AccentText, codeSurfaces)
                var min = Float.MAX_VALUE
                checks.forEach { (what, ink, surfaces) ->
                    val (contrast, surface) = worst(ink, surfaces)
                    min = minOf(min, contrast)
                    if (contrast < 4.5f) failures.add("${skin.id} $what 对比度 ${"%.1f".format(contrast)}：${hex(ink)} on ${hex(surface)}")
                }
                table.appendLine("RICHINK ${skin.id.padEnd(11)} 最低 ${"%.1f".format(min)}")
            }
        } finally {
            Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        }
        println(table)
        assertTrue(failures.isEmpty(), "文档墨色 × 表面对比度不到 4.5:1（${failures.size} 条）：\n" + failures.take(40).joinToString("\n"))
    }

    @Test
    fun sideBySideRolesStayApartInEverySkin() {
        // 七个色相两两都可能并排（shell 一门语言里就有关键字 / 命令 / 变量 / 选项 / 字符串 / 数值六种），
        // 所以 21 对全量钉：RGB 色距 ≥ INK_COLLIDE（纯黑到纯白是 1.73）。这是派生规则（deriveSyntaxInks）的产出
        val hues = listOf("关键字" to CodeInk.Keyword, "类型" to CodeInk.Type, "函数" to CodeInk.Function, "字符串" to CodeInk.String,
            "数值" to CodeInk.Literal, "键名" to CodeInk.Key, "注解" to CodeInk.Attribute)
        val failures = ArrayList<String>()
        val table = StringBuilder()
        try {
            Skins.all.forEach { skin ->
                Skins.apply(skin)
                var min = Float.MAX_VALUE
                var minPair = ""
                for (i in hues.indices) for (j in i + 1 until hues.size) {
                    val (na, a) = hues[i]
                    val (nb, b) = hues[j]
                    val d = inkDistance(RichInks.code(a), RichInks.code(b))
                    if (d < min) {
                        min = d
                        minPair = "$na–$nb"
                    }
                    if (d < INK_COLLIDE) failures.add("${skin.id} $na–$nb 分不开：${hex(RichInks.code(a))} / ${hex(RichInks.code(b))} 色距 ${"%.2f".format(d)}")
                }
                table.appendLine("RICHINK ${skin.id.padEnd(11)} 七色相最小色距 ${"%.2f".format(min)}（$minPair）")
            }
        } finally {
            Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        }
        println(table)
        assertTrue(failures.isEmpty(), "并排的词法角色色距不够（${failures.size} 条）：\n" + failures.joinToString("\n"))
    }

    @Test
    fun grayLevelsStayApart() {
        // 注释 / 标点 / 正文是三级灰：逐级 ≤ 0.9 的层级由 SkinTest 钉，这里只钉文档用的这三级各不相同（压在代码底上比）
        Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        try {
            val base = RichInks.codeSurface().compositeOver(Palette.BgBase)
            fun level(ink: CodeInk): Color = RichInks.code(ink).compositeOver(base)
            val plain = level(CodeInk.Plain)
            val punct = level(CodeInk.Punctuation)
            val comment = level(CodeInk.Comment)
            assertTrue(inkDistance(plain, punct) > 0.15f && inkDistance(punct, comment) > 0.10f, "三级灰要分得开：${hex(plain)} ${hex(punct)} ${hex(comment)}")
        } finally {
            Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        }
    }

    @Test
    fun derivingSeparatesCollidingRolesWithoutLosingContrast() {
        // 三个角色两个同色、一个只差一点（照 neobrutal 的样子：强调 = 黄）：派生后两两 ≥ INK_APART，且在给定的面上都 ≥ 4.5
        val dark = listOf(Color(0xFF1F1F1F), Color(0xFF292929))
        val base = listOf(
            CodeInk.Keyword to Color(0xFFFFC549), CodeInk.Function to Color(0xFFFFC549), CodeInk.Literal to Color(0xFFFFB040),
        )
        val derived = deriveSyntaxInks(base, dark) { c -> dark.map { c.copy(alpha = 0.16f).compositeOver(it) } }
        assertEquals(base[0].second, derived[CodeInk.Keyword], "排第一的角色保住自己的色相")
        val gaps = listOf(
            derived.getValue(CodeInk.Keyword) to derived.getValue(CodeInk.Function),
            derived.getValue(CodeInk.Keyword) to derived.getValue(CodeInk.Literal),
            derived.getValue(CodeInk.Function) to derived.getValue(CodeInk.Literal),
        ).map { (a, b) -> inkDistance(a, b) }
        assertTrue(gaps.all { it >= INK_APART }, "派生后两两拉开：${gaps.map { "%.2f".format(it) }}")
        derived.values.forEach { c ->
            dark.forEach { assertTrue(on(c, it) >= 4.5f, "$c on $it") }
            dark.forEach { assertTrue(on(c, c.copy(alpha = 0.16f).compositeOver(it)) >= 4.5f, "$c on 自己淡铺的底") }
        }
        // 不撞色就不动：原样返回
        val apart = listOf(CodeInk.Keyword to Color(0xFF60CDFF), CodeInk.String to Color(0xFF6CCB5F))
        assertEquals(apart.toMap(), deriveSyntaxInks(apart, dark) { c -> dark.map { c.copy(alpha = 0.16f).compositeOver(it) } })
    }

    @Test
    fun copyingTheTokenInksWouldCollideInManySkins() {
        // 对照组：皮肤自己的文字级墨里，至少有一套皮肤的两个角色撞色（这是派生存在的理由；哪天皮肤数据改得不撞了，这条可以删）
        var colliding = 0
        try {
            Skins.all.forEach { skin ->
                Skins.apply(skin)
                val inks = listOf(Palette.AccentText, Palette.ShallowText, Palette.DeepText, Palette.YellowText, Palette.AmberText, Palette.AiText, Palette.RedText)
                for (i in inks.indices) for (j in i + 1 until inks.size) if (inkDistance(inks[i], inks[j]) < INK_COLLIDE) {
                    colliding++
                    break
                }
            }
        } finally {
            Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        }
        assertTrue(colliding >= 5, "照搬令牌撞色的皮肤数 $colliding")
    }

    @Test
    fun defaultSkinUsesSevenDistinctHuesAndGraysForThirteenRoles() {
        Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        try {
            val all = CodeInk.entries.map { RichInks.code(it) }
            // 13 个角色落在 10 种墨上：标签 = 关键字、增行 = 字符串、删行 = 注解（同一色相，从不同时出现）
            assertEquals(10, all.toSet().size, "角色表展开后的墨色种数")
            assertEquals(RichInks.code(CodeInk.Keyword), RichInks.code(CodeInk.Tag))
            assertEquals(RichInks.code(CodeInk.String), RichInks.code(CodeInk.Added))
            assertEquals(RichInks.code(CodeInk.Attribute), RichInks.code(CodeInk.Removed))
            val hues = listOf(CodeInk.Keyword, CodeInk.Type, CodeInk.Function, CodeInk.String, CodeInk.Literal, CodeInk.Key, CodeInk.Attribute)
                .map { RichInks.code(it) }.toSet()
            assertEquals(7, hues.size, "七个色相各不相同")
            assertEquals(
                listOf(Palette.AccentText, Palette.DeepText, Palette.YellowText, Palette.ShallowText, Palette.AmberText, Palette.AiText, Palette.RedText),
                listOf(CodeInk.Keyword, CodeInk.Type, CodeInk.Function, CodeInk.String, CodeInk.Literal, CodeInk.Key, CodeInk.Attribute).map { RichInks.code(it) },
                "角色 → 色相的对照表",
            )
            assertEquals(
                listOf(Palette.TextPrimary, Palette.TextSecondary, Palette.TextTertiary),
                listOf(CodeInk.Plain, CodeInk.Punctuation, CodeInk.Comment).map { RichInks.code(it) },
            )
            assertEquals(listOf(Palette.AccentText, Palette.DeepText, Palette.ShallowText, Palette.AmberText, Palette.TextPrimary), (1..5).map { RichInks.heading(it) })
        } finally {
            Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        }
    }

    @Test
    fun linkAndInlineCodeUseTextLevelInkNotContainerColor() {
        // 原实现链接用的是容器色 Palette.Accent：浅色皮肤上是粉彩，读不清。文字级在每套皮肤上都被保底过。
        val aqua = Skins.byId.getValue("aqua")
        Skins.apply(aqua)
        try {
            assertEquals(Palette.AccentText, RichInks.link)
            assertEquals(RichInks.code(CodeInk.Key), RichInks.inlineCode, "行内代码与代码块里的键名是同一个墨")
            val under = unders(aqua)
            assertTrue(worst(RichInks.link, under).first >= 4.5f, "aqua 上链接对比度 ${worst(RichInks.link, under).first}")
            assertTrue(worst(RichInks.inlineCode, under.map { RichInks.inlineCodeChip().compositeOver(it) }).first >= 4.5f, "aqua 上行内代码对比度")
            assertTrue(worst(Palette.Accent, under).first < 4.5f, "对照组：容器色当墨在 aqua 上本来就不到 4.5（${worst(Palette.Accent, under).first}）")
        } finally {
            Skins.apply(Skins.byId.getValue(Skins.DEFAULT_ID))
        }
    }
}
