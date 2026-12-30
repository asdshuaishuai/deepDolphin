// RichInks.kt —— 文档渲染的墨色表：Markdown 各构件与代码词法角色 → 皮肤令牌。**唯一出处**。
//
// 【为什么只取文字级令牌】Markdown 正文、围栏代码、整份文件预览都是「画在页面 / 卡片 / 凹槽表面上的字」。
// 语义基色（Palette.Accent / Shallow …）是为容器与图形挑的：浅色皮肤上是粉彩，当墨只有 1–3 的对比度
// （Skin.kt 开头记着 Aqua 上的实拍：橙字 1.4、绿字 1.9）。文字级（AccentText / ShallowText …）由
// Skins.normalizeContrast 逐皮肤保底到静置面 ≥ 4.5:1，换肤自动跟着走——这里不新增色值、不手调亮度。
// 原实现的链接用的就是容器色 Palette.Accent：浅色皮肤上链接读不清，是这次顺手修掉的。
//
// 【七个色相怎么分角色】分法只有一条规则：**同一段文字里会并排出现的两个角色必须分得开**——
// 关键字蓝、类型紫、函数黄、字符串绿、数值与布尔橙、键名青、注解与选项红。十种有色角色、七个色相，三处共用：
// 标签 = 关键字（标记语言里没有关键字）、增行 = 字符串、删行 = 注解（diff 里没有注解）——共用的两个角色从不同时出现。
//
// 【为什么语法墨要逐皮肤派生】皮肤的七个语义色不保证七个可辨色相（RichInkTest 逐皮肤量的）：
// neobrutal 的强调色与黄相同（关键字 = 函数）、vernacular 的强调色与绿相同（关键字 = 字符串），
// glass / liquid 的蓝与青色距只有 0.03。照搬令牌，一半以上的皮肤上代码会塌成四五种颜色。
// 派生规则见 [deriveSyntaxInks]：撞色的角色转色相，转完再按文字级保底。判据在 RichInkTest。

package canopy.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** 撞色线：色距低于它算分不开。 */
internal const val INK_COLLIDE = 0.10f

/** 拉开目标：转色相转到这个色距就停（尽量少转，保住皮肤自己的色相）。 */
internal const val INK_APART = 0.16f

/** 每次转多少度。 */
internal const val INK_HUE_STEP = 30f

object RichInks {
    /** 标题按级别取墨：一二三四级各一色，五六级回到主文字（再小就该像正文了）。 */
    fun heading(level: Int): Color = when (level) {
        1 -> Palette.AccentText
        2 -> Palette.DeepText
        3 -> Palette.ShallowText
        4 -> Palette.AmberText
        else -> Palette.TextPrimary
    }

    /** 一二级标题下的细线：跟标题同色、28% 不透明——结构感来自标题色，不另引色值。 */
    fun headingRule(level: Int): Color = heading(level).copy(alpha = 0.28f)

    /** 列表圆点 / 序号按嵌套深度换色（四色一循环）。 */
    fun bullet(level: Int): Color = when (((level % 4) + 4) % 4) {
        0 -> Palette.AccentText
        1 -> Palette.DeepText
        2 -> Palette.ShallowText
        else -> Palette.AmberText
    }

    /** 链接。 */
    val link: Color get() = Palette.AccentText

    /** 行内代码的字：与代码块里的键名同一个青色。 */
    val inlineCode: Color get() = code(CodeInk.Key)

    /** 行内代码的底片：同色 14%。 */
    fun inlineCodeChip(): Color = inlineCode.copy(alpha = 0.14f)

    val quoteBar: Color get() = Palette.Amber
    fun quoteFill(): Color = Palette.Amber.copy(alpha = 0.08f)

    /** 引用正文：次级文字色（斜体）——引用常常是整段整段的，染成橙色会盖过正文。 */
    val quoteText: Color get() = Palette.TextSecondary

    /**
     * 表头带：与代码块同一个凹面（[codeSurface]）。不用抬升行底 RowSurface——它是「悬停面」，语义墨在悬停面上
     * 只保 3:1：表头里的行内代码（`cambium scan`）在 neo / skeuo / minimal 上离屏实拍只有 4.0–4.4；
     * 也不拿主文字色淡铺——半透明卡的皮肤（glass / aero）上「文字色底 + 墨自己的底片」凑不出 4.5，派生会把七个色相全推成白。
     * 凹面落在页面底与卡片之间，是文字级墨本来就保底的范围。
     */
    val tableHead: Color get() = codeSurface()

    /**
     * 表格不做斑马纹。斑马纹是「朝主文字色淡铺一层」：行内代码的底片落在它上面时，半透明卡的皮肤（glass / aero / y2k）
     * 凑不出 4.5:1，派生会把七个色相全推成白（RichInkTest 实测）。行与行靠 hairline 分隔，表头靠凹面。
     */
    val tableRule: Color get() = Palette.Stroke
    val divider: Color get() = Palette.StrokeHover

    /**
     * 代码块 / 文件正文的底：页面底以 65% 压在所在表面上（与画布文档面板同款）。不透明皮肤上它落在
     * 「页面底」与「卡片」两个保底面之间——同一极性的墨，对比度随表面亮度单调，两端都 ≥ 4.5 时中间也 ≥ 4.5。
     */
    fun codeSurface(): Color = Palette.BgBase.copy(alpha = 0.65f)

    // ── 语法墨：七个有色角色，换肤时派生 ──

    private var syntax: Map<CodeInk, Color> by mutableStateOf(emptyMap())

    /** 还没换过肤时（进程启动的第一帧、不换肤的单测）按当时的令牌现算的那份。普通变量：在组合里读它不会触发重组循环。 */
    private var unapplied: Map<CodeInk, Color>? = null

    private fun inks(): Map<CodeInk, Color> = syntax.ifEmpty { unapplied ?: derive(Skins.current).also { unapplied = it } }

    /** 派生的起点（也是换肤之前的兜底）：角色 → 皮肤的文字级墨。顺序即优先级——排前面的保住皮肤自己的色相。 */
    private fun baseRoles(): List<Pair<CodeInk, Color>> = listOf(
        CodeInk.Keyword to Palette.AccentText,
        CodeInk.String to Palette.ShallowText,
        CodeInk.Type to Palette.DeepText,
        CodeInk.Function to Palette.YellowText,
        CodeInk.Literal to Palette.AmberText,
        CodeInk.Key to Palette.AiText,
        CodeInk.Attribute to Palette.RedText,
    )

    /** 由 Skins.apply 在文字级墨保底之后调用：重算语法墨。 */
    fun apply(skin: Skin) {
        syntax = derive(skin)
        unapplied = null
    }

    private fun derive(skin: Skin): Map<CodeInk, Color> {
        val under = backdropBases(skin.backdrop, skin.bgBase).flatMap { b -> listOf(b, skin.card.compositeOver(b)) }
        val codeSurfaces = under.map { codeSurface().compositeOver(it) }
        // 行内代码底片（14%）、diff 色带（12% / 10%）都是「自己的墨淡铺一层」：按 16% 算进去留余量。
        // 底片还会落在表头带上（表头里的行内代码；表头带 = 代码凹面，就是 codeSurfaces）：那也要算
        val grounds = under + codeSurfaces
        return deriveSyntaxInks(baseRoles(), textSurfaces(skin).resting + grounds) { ink ->
            grounds.map { ink.copy(alpha = 0.16f).compositeOver(it) }
        }
    }

    /** 词法角色 → 墨。 */
    fun code(ink: CodeInk): Color = when (ink) {
        CodeInk.Plain -> Palette.TextPrimary
        CodeInk.Punctuation -> Palette.TextSecondary
        CodeInk.Comment -> Palette.TextTertiary
        CodeInk.Tag -> inks()[CodeInk.Keyword] ?: Palette.AccentText
        CodeInk.Added -> inks()[CodeInk.String] ?: Palette.ShallowText
        CodeInk.Removed -> inks()[CodeInk.Attribute] ?: Palette.RedText
        else -> inks()[ink] ?: Palette.AccentText
    }

    /** 注释斜体，其余只换色；Plain 不加样式（继承正文的颜色）。 */
    fun span(ink: CodeInk): SpanStyle? = when (ink) {
        CodeInk.Plain -> null
        CodeInk.Comment -> SpanStyle(color = code(ink), fontStyle = FontStyle.Italic)
        else -> SpanStyle(color = code(ink))
    }

    /** diff 的行底色带：增删行是它们自己的墨 12%，块头是关键字的墨 10%。 */
    fun codeBand(ink: CodeInk?): Color = when (ink) {
        CodeInk.Added, CodeInk.Removed -> code(ink).copy(alpha = 0.12f)
        CodeInk.Tag -> code(CodeInk.Keyword).copy(alpha = 0.10f)
        else -> Color.Transparent
    }
}

/** 两个不透明颜色的 RGB 色距（纯黑到纯白是 1.73）。 */
internal fun inkDistance(a: Color, b: Color): Float {
    val dr = a.red - b.red
    val dg = a.green - b.green
    val db = a.blue - b.blue
    return sqrt(dr * dr + dg * dg + db * db)
}

/** 色相转 [degrees] 度（HSV），饱和度与明度不动。 */
internal fun rotateHue(c: Color, degrees: Float): Color {
    val top = max(c.red, max(c.green, c.blue))
    val bottom = min(c.red, min(c.green, c.blue))
    val delta = top - bottom
    if (delta < 1e-4f) return c // 灰没有色相
    var hue = when (top) {
        c.red -> 60f * ((c.green - c.blue) / delta)
        c.green -> 60f * ((c.blue - c.red) / delta + 2f)
        else -> 60f * ((c.red - c.green) / delta + 4f)
    }
    hue = ((hue + degrees) % 360f + 360f) % 360f
    val h = hue / 60f
    val x = top * (1f - abs(h % 2f - 1f))
    return when {
        h < 1f -> Color(top, x, bottom)
        h < 2f -> Color(x, top, bottom)
        h < 3f -> Color(bottom, top, x)
        h < 4f -> Color(bottom, x, top)
        h < 5f -> Color(x, bottom, top)
        else -> Color(top, bottom, x)
    }
}

/**
 * 语法墨的派生。每个角色先「落定」：在 [guarantee] 与它自己淡铺的底（[tinted]）上按 4.5:1 保底——保底只朝黑 / 白
 * 推明度，色相不变，但推过之后颜色会变，所以**后面的比较都用落定之后的颜色**。
 * 然后按优先级逐个角色看：它到前面任何一个角色的色距 < [INK_COLLIDE] 就是撞色——转色相（每次 [INK_HUE_STEP] 度，
 * 转一整圈为止），每个候选同样先落定，取第一个把「到前面所有角色的最小色距」拉到 [INK_APART] 的；拉不到就取拉得最开的。
 * [guarantee] 是语法墨要读得清的面：皮肤的静置面 + 代码块自己的底。
 */
internal fun deriveSyntaxInks(base: List<Pair<CodeInk, Color>>, guarantee: List<Color>, tinted: (Color) -> List<Color>): Map<CodeInk, Color> {
    // 保底会动颜色、颜色又决定淡铺的底：迭代到不再变（保底只会越推越远，三轮足够收敛）
    fun settle(raw: Color): Color {
        var c = raw
        repeat(3) { c = ensureContrast(c, guarantee + tinted(c), 4.5f) }
        return c
    }
    val out = LinkedHashMap<CodeInk, Color>()
    for ((role, ink) in base) {
        fun minGap(c: Color): Float = if (out.isEmpty()) INK_APART else out.values.minOf { inkDistance(c, it) }
        var chosen = settle(ink)
        if (minGap(chosen) < INK_COLLIDE) {
            var best = chosen
            var bestGap = minGap(chosen)
            for (k in 1..(360f / INK_HUE_STEP).toInt()) {
                val candidate = settle(rotateHue(ink, INK_HUE_STEP * k))
                val gap = minGap(candidate)
                if (gap > bestGap) {
                    bestGap = gap
                    best = candidate
                }
                if (gap >= INK_APART) break
            }
            chosen = best
        }
        out[role] = chosen
    }
    return out
}
