// DesktopV4Style.kt —— v0.4 桌面外壳的共享视觉原语：卡片 / 胶囊 / 头像 / 数字 / 进度环 / 画布材质。
//
// 【主题深度适配】颜色、圆角、描边、阴影、光泽、窗口材质全部取自 canopy.ui 的设计令牌（Palette / Type /
// Radius / Material / Skin），换肤时随 Skins.apply 一起变。14 套主题各有独立形态签名（Fluent 细描边、
// Glass/Liquid/Aero 透光、Neumorphism 双软阴影、Clay 鼓胀、两种粗野主义硬投影、Y2K 铬面、Frutiger 草地气泡、
// Skeuo 皮革、Vernacular 像素、Aqua 糖果、Minimal 留白），不复制色板，也不再用 OTHER 兜底。
// 【动效】KPI 数字滚动、进度环增长、卡片 hover 上浮与光扫、扫描光束、庆祝粒子；全部受 Motion.reducedMotion 控制。

package canopy.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import canopy.ui.Badge
import canopy.ui.D4Edge
import canopy.ui.d4Edge
import canopy.ui.animateTone
import canopy.ui.Emphasis
import canopy.ui.FluentIcon
import canopy.ui.IconBox
import canopy.ui.Material
import canopy.ui.Motion
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Skins
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.focusRing
import canopy.ui.ink
import canopy.ui.readableOn
import canopy.ui.skinGloss
import canopy.ui.skinShadow
import canopy.ui.standardTween
import canopy.ui.toneFill
import canopy.ui.toneStroke
import canopy.ui.quickTween
import kotlin.math.roundToLong

/** 皮肤签名：14 套主题各有独立形态分支，不共享 OTHER 兜底。 */
enum class D4SkinFlavor {
    FLUENT, GLASS, LIQUID, NEUMORPH, CLAY, NEOBRUTAL, BRUTAL,
    Y2K, FRUTIGER, AQUA, AERO, SKEUO, VERNACULAR, MINIMAL,
}

fun d4SkinFlavor(id: String = Skins.current.id): D4SkinFlavor = when (id) {
    "fluent" -> D4SkinFlavor.FLUENT
    "glass" -> D4SkinFlavor.GLASS
    "liquid" -> D4SkinFlavor.LIQUID
    "neo" -> D4SkinFlavor.NEUMORPH
    "clay" -> D4SkinFlavor.CLAY
    "neobrutal" -> D4SkinFlavor.NEOBRUTAL
    "brutal" -> D4SkinFlavor.BRUTAL
    "y2k" -> D4SkinFlavor.Y2K
    "frutiger" -> D4SkinFlavor.FRUTIGER
    "aqua" -> D4SkinFlavor.AQUA
    "aero" -> D4SkinFlavor.AERO
    "skeuo" -> D4SkinFlavor.SKEUO
    "vernacular" -> D4SkinFlavor.VERNACULAR
    "minimal" -> D4SkinFlavor.MINIMAL
    else -> D4SkinFlavor.FLUENT
}

/** 外壳页面标题：综合预览 / 里程碑共用一档（24sp / 行高 28 / Bold）。原先两页各写 22sp / 24sp，切换时页头跳字号。 */
object D4Type {
    val pageTitle = Type.title.copy(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
}

/** 粗野主义 / 铬面类的硬边皮肤：直角、粗描边、不画扫光（保持硬朗语义）。 */
fun D4SkinFlavor.isHard(): Boolean = this == D4SkinFlavor.NEOBRUTAL || this == D4SkinFlavor.BRUTAL || this == D4SkinFlavor.VERNACULAR || this == D4SkinFlavor.Y2K
fun D4SkinFlavor.isGlassy(): Boolean = this == D4SkinFlavor.GLASS || this == D4SkinFlavor.LIQUID || this == D4SkinFlavor.AERO
fun D4SkinFlavor.isSoft(): Boolean = this == D4SkinFlavor.NEUMORPH || this == D4SkinFlavor.CLAY

/** 主题签名强调条：Y2K / Aero / Aqua 走铬面渐变，粗野主义走纯色硬边，其余用双色柔和过渡。 */
@Composable
fun ThemeAccentBar(modifier: Modifier = Modifier) {
    val skin = Skins.current
    val flavor = d4SkinFlavor()
    val brush = when (flavor) {
        D4SkinFlavor.Y2K, D4SkinFlavor.AERO, D4SkinFlavor.AQUA, D4SkinFlavor.FRUTIGER -> Brush.horizontalGradient(
            listOf(skin.accentAlt, skin.accent, skin.accentAlt, skin.accent)
        )
        D4SkinFlavor.NEOBRUTAL, D4SkinFlavor.BRUTAL, D4SkinFlavor.VERNACULAR -> Brush.horizontalGradient(listOf(skin.accent, skin.accent))
        else -> Brush.horizontalGradient(listOf(skin.accent, skin.accentAlt, skin.deep))
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(Radius.chip))
            .background(brush),
    )
}

/** 品牌树徽记：主干分两枝、顶上三圆冠（森林谱系），不引用第二份位图。 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 18.dp, tint: Color = Palette.AccentText) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.6.dp.toPx()
        val col = tint
        val stem = Offset(w * 0.5f, h * 0.94f)
        val fork = Offset(w * 0.5f, h * 0.56f)
        val left = Offset(w * 0.27f, h * 0.40f)
        val right = Offset(w * 0.73f, h * 0.40f)
        val top = Offset(w * 0.5f, h * 0.18f)
        drawLine(col, stem, fork, strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(col, fork, left, strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(col, fork, right, strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(col, fork, top, strokeWidth = sw, cap = StrokeCap.Round)
        val r = w * 0.115f
        listOf(left, right, top).forEachIndexed { i, c ->
            drawCircle(if (i == 2) Palette.Accent else col, radius = r, center = c)
            drawCircle(Palette.BgBase.copy(alpha = 0.25f), radius = r * 0.42f, center = c)
        }
    }
}

/** 仓库头像块：设计稿用仓库名首尾字母（vtest→vt、vtest2→v2）。 */
@Composable
fun D4Avatar(name: String, modifier: Modifier = Modifier, size: Dp = 28.dp, dimmed: Boolean = false) {
    val text = repoMonogram(name)
    val seed = kotlin.math.abs(name.hashCode()) % 4
    val base = when (seed) {
        0 -> Palette.Accent
        1 -> Palette.Ai
        2 -> Palette.Deep
        else -> Palette.Shallow
    }
    val tint = when {
        dimmed -> Palette.RedText
        seed == 1 -> Palette.AiText
        seed == 2 -> Palette.DeepText
        seed == 3 -> Palette.ShallowText
        else -> Palette.AccentText
    }
    val shape = RoundedCornerShape(Radius.controlLg)
    Box(
        modifier.size(size).d4Edge(D4Edge.CONTROL).clip(shape)
            .background(if (dimmed) Palette.Red.copy(alpha = 0.14f) else base.copy(alpha = 0.14f))
            .border(Material.borderWidth, if (dimmed) Palette.Red.copy(alpha = 0.35f) else base.copy(alpha = 0.28f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Type.label.copy(fontWeight = FontWeight.Bold, fontSize = if (size >= 30.dp) 12.sp else 11.sp, letterSpacing = 0.sp),
            color = tint,
            maxLines = 1,
        )
    }
}

/** 设计稿的 eyebrow：大写字母间距说明行（PROJECT GROUP PULSE · 综合预览）。 */
@Composable
fun D4Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Palette.TextTertiary) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = Type.micro.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.1.sp),
        color = color,
        maxLines = 1,
    )
}

/**
 * 主题化面板卡：阴影 / 光泽 / 描边 / 圆角跟随皮肤；可点时 hover 上浮 3dp（减少动效时不动）并提亮。
 * 交互用 hoverable + clickable(interactionSource, indication = null)：不重新引入 Material 水波纹。
 */
@Composable
fun D4Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    // 通用面板卡 = 留白纪律的外框：内容到卡边 ≥ 24（2026-12-31 从 16 抬上来，固定高度的卡随之重排，见 PLAN「留白纪律·外壳」）
    padding: PaddingValues = PaddingValues(CANVAS_FRAME_INSET.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactive = onClick != null
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val flavor = d4SkinFlavor()
    val shape = RoundedCornerShape(Radius.panel)
    // 底色 / 描边走绘制期动画（animateTone + toneFill/toneStroke）：悬停提亮时只重绘这张卡，不重组内容。
    val bg = animateTone(
        when {
            interactive && pressed -> Palette.CardPressed
            interactive && hovered -> Palette.RowSurface
            else -> Palette.Panel
        },
        label = "d4CardBg",
    )
    val stroke = animateTone(
        when {
            highlighted -> Palette.Accent.copy(alpha = 0.85f)
            interactive && hovered -> Palette.StrokeHover
            else -> Palette.Stroke
        },
        label = "d4CardStroke",
    )
    val lift = animateFloatAsState(
        targetValue = if (interactive && hovered && !Motion.reducedMotion) 1f else 0f,
        animationSpec = standardTween(), label = "d4CardLift",
    )
    val press = animateFloatAsState(
        targetValue = if (interactive && pressed && !Motion.reducedMotion) 1f else 0f,
        animationSpec = quickTween(), label = "d4CardPress",
    )
    val sheen = remember { Animatable(0f) }
    LaunchedEffect(interactive, hovered, Motion.reducedMotion) {
        if (!interactive || !hovered || Motion.reducedMotion || flavor.isHard()) {
            sheen.snapTo(0f)
        } else {
            sheen.snapTo(0f)
            sheen.animateTo(1f, tween(Motion.duration(650), easing = Motion.easeOut))
        }
    }
    val hard = flavor.isHard()
    val strokeWidth = when (flavor) {
        D4SkinFlavor.NEOBRUTAL -> 2.dp
        D4SkinFlavor.BRUTAL, D4SkinFlavor.VERNACULAR -> Material.borderWidth.coerceAtLeast(1.dp)
        else -> Material.borderWidth
    }
    Column(
        modifier
            .d4Edge(D4Edge.FRAME)
            .focusRing(enabled = interactive, radius = Radius.panel)
            .graphicsLayer {
                val liftValue = lift.value
                val pressValue = press.value
                translationY = 3.dp.toPx() * liftValue - 1.dp.toPx() * pressValue
                scaleX = 1f + 0.006f * liftValue
                scaleY = 1f + 0.006f * liftValue
            }
            .skinShadow(Radius.panel, pressedAt = pressed)
            .then(
                if (hard) Modifier
                    .toneFill(bg, Radius.panel)
                    .toneStroke(stroke, strokeWidth, Radius.panel)
                else Modifier
                    .toneFill(bg, Radius.panel)
                    .skinGloss(Radius.panel)
                    .toneStroke(stroke, Material.borderWidth, Radius.panel)
            )
            .drawWithContent {
                drawContent()
                val p = sheen.value
                if (p > 0.001f && p < 0.999f) {
                    val w = size.width
                    val x = -w * 0.35f + p * w * 1.35f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, Skins.current.accentAlt.copy(alpha = 0.16f), Color.Transparent),
                            startX = x,
                            endX = x + w * 0.42f,
                        ),
                    )
                }
            }
            .hoverable(interaction, enabled = interactive)
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                else Modifier
            )
            .padding(padding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

/** 画布里的“物件”卡：比普通面板更亮一档（Palette.Card）、独立描边与主题阴影。 */
@Composable
fun D4Object(
    modifier: Modifier = Modifier,
    accentStroke: Boolean = false,
    padding: PaddingValues = PaddingValues(CANVAS_FRAME_INSET.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.panel)
    val flavor = d4SkinFlavor()
    val strokeColor = when {
        accentStroke -> Palette.Accent.copy(alpha = 0.65f)
        flavor == D4SkinFlavor.BRUTAL || flavor == D4SkinFlavor.NEOBRUTAL -> Palette.StrokeHover
        else -> Palette.Stroke
    }
    Column(
        // d4Edge 放在 padding 之前：语义边界 = 卡片外框（含内边距），判据量的是「文字到卡片边框」
        modifier
            .d4Edge(D4Edge.FRAME)
            .skinShadow(Radius.panel)
            .clip(shape)
            .background(Palette.Card)
            .border(if (flavor == D4SkinFlavor.NEOBRUTAL) 2.dp else Material.borderWidth, strokeColor, shape)
            .padding(padding),
        content = content,
    )
}

/** 物件卡的小标题行：图标 + 标题 + 可选状态。 */
@Composable
fun D4ObjectTitle(
    title: String,
    icon: FluentIcon? = null,
    tint: Color = Palette.AccentText,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            IconBox(icon, size = 16.dp, tint = tint)
            Spacer(Modifier.width(Space.xs))
        }
        Text(title, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = Palette.TextPrimary, modifier = Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

/** 标签的三色：前景 / 底 / 描边。D4Tag（外壳）与 CanvasTag（画布）共用这一处——原来两份各写一遍。 */
internal class TagInks(val fg: Color, val bg: Color, val border: Color, val neutral: Boolean)

/** 标签配色：实底用可读前景；语义色铺 10% 底 + 42% 描边；中性（Inlay / Card / Panel / Inset / StrokeHover）用次级文字压 [Palette.ChipFill]。 */
@Composable
internal fun tagInks(color: Color, solid: Boolean): TagInks {
    val neutral = color == Palette.Inlay || color == Palette.Card || color == Palette.Panel || color == Palette.Inset || color == Palette.StrokeHover
    return when {
        solid -> TagInks(readableOn(color), color, Color.Transparent, neutral)
        neutral -> TagInks(Palette.TextSecondary, Palette.ChipFill, Color.Transparent, true)
        else -> TagInks(ink(color), color.copy(alpha = 0.10f), color.copy(alpha = 0.42f), false)
    }
}

/** 状态胶囊：默认主题化描边胶囊（填充为语义色低透明度，前景用文字级语义色）；[solid] 才用实底。 */
@Composable
fun D4Tag(text: String, color: Color, modifier: Modifier = Modifier, dot: Boolean = false, solid: Boolean = false) {
    val inks = tagInks(color, solid)
    val fg = inks.fg
    val bg = inks.bg
    val border = inks.border
    val neutral = inks.neutral
    Row(
        modifier
            .d4Edge(D4Edge.CONTROL)
            .clip(Badge.pillShape)
            .background(bg)
            .then(if (border != Color.Transparent) Modifier.border(Material.borderWidth, border, Badge.pillShape) else Modifier)
            .padding(horizontal = Badge.pillPadH, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(if (solid) readableOn(color) else if (neutral) Palette.TextSecondary else color))
            Spacer(Modifier.width(Space.xs))
        }
        Text(text, style = Type.micro.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp), color = fg, maxLines = 1)
    }
}

/**
 * v0.4 内容条 / 页头胶囊按钮：高 30dp、圆角 controlLg、细描边；[primary] 走实底 accent。
 * 支持尾部徽标 / 箭头 / 键帽，保持设计稿的“控件内分组”。
 */
@Composable
fun D4PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: FluentIcon? = null,
    iconTint: Color? = null,
    iconTile: Boolean = false,
    badge: String? = null,
    badgeColor: Color = Palette.Accent,
    chevron: Boolean = false,
    keycap: String? = null,
    height: Dp = 30.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(Radius.controlLg)
    val idle = if (primary) Palette.Accent else Palette.Panel
    val fgIdle = if (primary) Palette.OnAccent else Palette.TextPrimary
    val bg = animateTone(
        when {
            !enabled -> idle.copy(alpha = 0.45f)
            primary && pressed -> Palette.AccentHover
            primary && hovered -> Palette.AccentHover
            pressed -> Palette.CardPressed
            hovered -> Palette.RowSurface
            else -> idle
        },
        label = "d4PillBg",
    )
    Row(
        modifier
            .d4Edge(D4Edge.CONTROL)
            .height(height)
            .focusRing(enabled = enabled, radius = Radius.controlLg)
            .toneFill(bg, Radius.controlLg)
            .then(
                if (!primary && enabled) Modifier.border(
                    Material.borderWidth,
                    if (hovered) Palette.StrokeHover else Palette.Stroke,
                    shape,
                ) else Modifier
            )
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        if (icon != null) {
            val tint = if (enabled) (iconTint ?: if (primary) Palette.OnAccent else Palette.TextSecondary) else Palette.TextTertiary
            if (iconTile) {
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(Radius.tile))
                        .background(if (primary) Palette.OnAccent.copy(alpha = 0.16f) else Palette.Accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { IconBox(icon, size = 13.dp, tint = tint) }
            } else {
                IconBox(icon, size = 15.dp, tint = tint)
            }
        }
        // 文字可被压缩（weight + fill = false：不挤的时候仍是内容宽度）：按钮放不下时先省略文字，
        // 徽标 / 箭头 / 键帽完整保留——画板「执行者 · Canopy Agent [默认]」原来整体溢出，徽标被卡片圆角边裁掉一半
        Text(
            text,
            style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp),
            color = if (enabled) fgIdle else Palette.TextTertiary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (badge != null) {
            if (primary) {
                Box(Modifier.clip(Badge.pillShape).background(Palette.OnAccent.copy(alpha = 0.22f)).padding(horizontal = Badge.pillPadH, vertical = 1.dp)) {
                    Text(badge, style = Type.label.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp), color = Palette.OnAccent, maxLines = 1)
                }
            } else {
                // 徽标与界面里其它标签同一套墨（淡铺 + 细描边 + 墨色字），不做实心高亮：顶栏那枚实心 accent 的「默认」太重，
                // 字到片边只有 4dp 还显得挤（用户 2027-01-01 实拍圈出）
                D4Tag(badge, badgeColor)
            }
        }
        if (chevron) IconBox(FluentIcon.ChevronDown, size = 12.dp, tint = if (enabled) (if (primary) Palette.OnAccent else Palette.TextSecondary) else Palette.TextTertiary)
        if (keycap != null) {
            Box(
                Modifier.clip(RoundedCornerShape(Radius.tile)).background(Palette.Inset)
                    .padding(horizontal = Space.xs, vertical = 1.dp),
            ) {
                Text(keycap, style = Type.micro.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1)
            }
        }
    }
}

/** 方形图标按钮：内容条刷新 / 顶栏齿轮 / 画布工具条；[bordered] 时画设计稿的细描边方钮。 */
@Composable
fun D4ToolButton(
    icon: FluentIcon,
    onClick: () -> Unit,
    label: String = "",
    enabled: Boolean = true,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    tint: Color = Palette.TextSecondary,
    description: String = label,
    bordered: Boolean = false,
    size: Dp = 30.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val bg = animateTone(
        when {
            active -> Palette.Accent.copy(alpha = 0.20f)
            pressed -> Palette.CardPressed
            hovered -> Palette.RowSurface
            else -> if (bordered) Palette.Panel else Color.Transparent
        },
        label = "d4ToolBg",
    )
    Row(
        modifier
            .d4Edge(D4Edge.CONTROL)
            .height(size)
            .focusRing(enabled = enabled, radius = Radius.controlLg)
            .then(if (description.isNotBlank()) Modifier.semantics { contentDescription = description } else Modifier)
            .toneFill(bg, Radius.controlLg)
            .then(if (bordered) Modifier.border(Material.borderWidth, if (hovered) Palette.StrokeHover else Palette.Stroke, RoundedCornerShape(Radius.controlLg)) else Modifier)
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (label.isBlank()) Space.sm else Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        IconBox(icon, size = 16.dp, tint = if (enabled) (if (active) Palette.AccentText else tint) else Palette.TextTertiary)
        if (label.isNotBlank()) {
            Text(label, style = Type.label, color = if (enabled) Palette.TextPrimary else Palette.TextTertiary, maxLines = 1)
        }
    }
}

/** KPI 数字滚动（减少动效直接落终值）。 */
@Composable
fun rememberCountUp(target: Long, durationMs: Int = 700): Long {
    var shown by remember { mutableStateOf(if (Motion.reducedMotion) target else 0L) }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        if (Motion.reducedMotion) {
            shown = target
            return@LaunchedEffect
        }
        anim.snapTo(0f)
        shown = 0L
        anim.animateTo(1f, tween(Motion.duration(durationMs), easing = Motion.easeOut)) {
            shown = (target * value).roundToLong()
        }
        shown = target
    }
    return shown
}

/** KPI 进度环：animated sweep（设计稿环内不压字，百分比直接读 KPI 大数字；[showText] 仅旧调用保留）。 */
@Composable
fun D4ProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    stroke: Dp = 4.dp,
    color: Color = Palette.Accent,
    track: Color = Palette.BarTrack,
    showText: Boolean = false,
) {
    val target = (progress ?: 0f).coerceIn(0f, 1f)
    val sweep = animateFloatAsState(
        targetValue = target,
        animationSpec = tween(Motion.duration(700), easing = Motion.easeInOut),
        label = "d4RingSweep",
    )
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val sw = stroke.toPx()
            val inset = sw / 2f
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            val swv = sweep.value
            if (swv > 0.001f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(color, Skins.current.accentAlt, color)),
                    startAngle = -90f,
                    sweepAngle = 360f * swv,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
            }
        }
        if (showText) {
            Text(
                if (progress == null) "?" else "${(sweep.value * 100).roundToLong()}%",
                style = Type.section.copy(fontWeight = FontWeight.SemiBold),
                color = Palette.TextPrimary,
            )
        }
    }
}

/** 活着的光点：运行中的 Agent / 引擎在线状态的小脉冲。减少动效或非活动态完全静止。 */
@Composable
fun D4LiveDot(color: Color = Palette.Green, size: Dp = 8.dp, active: Boolean = true) {
    if (!active || Motion.reducedMotion) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(999.dp))
                .background(color.copy(alpha = if (active) 1f else 0.6f)),
        )
        return
    }
    val pulse = rememberInfiniteTransition(label = "d4Live")
    val alphaState = pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "d4LiveAlpha",
    )
    val scaleState = pulse.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "d4LiveScale",
    )
    Box(
        Modifier.size(size)
            .graphicsLayer {
                scaleX = scaleState.value
                scaleY = scaleState.value
                alpha = alphaState.value
            }
            .clip(RoundedCornerShape(999.dp))
            .background(color),
    )
}

/** 主操作按钮（设计稿 30dp 胶囊，accent 实底 + 近黑字，可带图标）。 */
@Composable
fun D4PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: FluentIcon? = null,
    enabled: Boolean = true,
) {
    D4PillButton(text, onClick, modifier, primary = true, enabled = enabled, icon = icon, iconTint = Palette.OnAccent)
}

/** 画布底纹：设计稿是细点阵，再按 14 套主题签名叠材质（铬面 / 气泡 / 皮革 / 像素 / 纸张）。 */
@Composable
fun CanvasMatBackdrop(modifier: Modifier = Modifier) {
    val skin = Skins.current
    val flavor = d4SkinFlavor()
    Canvas(modifier) {
        // 细点阵（22dp 间距；透明皮肤只留很浅的点，避免盖住壁纸）。
        val step = 22.dp.toPx()
        val dotColor = when (flavor) {
            D4SkinFlavor.NEOBRUTAL, D4SkinFlavor.BRUTAL, D4SkinFlavor.VERNACULAR -> Palette.StrokeHover
            D4SkinFlavor.GLASS, D4SkinFlavor.LIQUID, D4SkinFlavor.AERO -> skin.textPrimary.copy(alpha = 0.10f)
            else -> Palette.Stroke
        }
        var gx = step / 2f
        while (gx <= size.width) {
            var gy = step / 2f
            while (gy <= size.height) {
                drawCircle(dotColor, radius = 1.1f, center = Offset(gx, gy))
                gy += step
            }
            gx += step
        }
        when (flavor) {
            D4SkinFlavor.Y2K -> {
                // 铬面高光带 + 细网格（千禧感）。
                val stepPx = 28.dp.toPx()
                var x = stepPx
                while (x <= size.width) {
                    drawLine(Palette.Stroke, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += stepPx
                }
                var y = stepPx
                while (y <= size.height) {
                    drawLine(Palette.Stroke, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += stepPx
                }
                drawRect(
                    Brush.linearGradient(
                        listOf(skin.accentAlt.copy(alpha = 0.12f), Color.Transparent),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height * 0.45f),
                    ),
                )
            }
            D4SkinFlavor.SKEUO -> {
                // 皮革纹理：细斜向压纹。
                val grain = skin.textPrimary.copy(alpha = 0.045f)
                var off = -size.height
                while (off < size.width) {
                    drawLine(grain, Offset(off, 0f), Offset(off + size.height, size.height), strokeWidth = 2f)
                    off += 9.dp.toPx()
                }
            }
            D4SkinFlavor.FRUTIGER, D4SkinFlavor.AQUA -> {
                // 气泡 / 细横纹（Aero 玻璃质感）。
                val bubble = skin.textPrimary.copy(alpha = 0.10f)
                val list = listOf(0.18f to 0.24f, 0.68f to 0.62f, 0.40f to 0.82f, 0.86f to 0.30f)
                list.forEachIndexed { i, (fx, fy) ->
                    val r = (10 + i * 6) * 1f.dp.toPx()
                    drawCircle(bubble, radius = r, center = Offset(size.width * fx, size.height * fy))
                    drawCircle(bubble.copy(alpha = 0.22f), radius = r, center = Offset(size.width * fx, size.height * fy), style = Stroke(1.2f))
                }
                if (flavor == D4SkinFlavor.AQUA) {
                    var y = 6.dp.toPx()
                    while (y < size.height) {
                        drawLine(skin.accent.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += 5.dp.toPx()
                    }
                }
            }
            D4SkinFlavor.VERNACULAR -> {
                // 像素星点。
                val colors = listOf(skin.accentAlt, skin.accent, skin.deep, skin.textPrimary)
                for (i in 0 until 42) {
                    val fx = ((i * 127) % 97) / 97f
                    val fy = ((i * 211) % 89) / 89f
                    val c = Offset(size.width * fx, size.height * fy)
                    val r = 1.6.dp.toPx()
                    val col = colors[i % colors.size].copy(alpha = 0.45f)
                    drawLine(col, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 1.4f)
                    drawLine(col, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = 1.4f)
                }
            }
            D4SkinFlavor.CLAY -> {
                // 柔软大光斑。
                drawCircle(
                    brush = Brush.radialGradient(listOf(skin.accent.copy(alpha = 0.10f), Color.Transparent), center = Offset(size.width * 0.8f, size.height * 0.1f), radius = size.width * 0.5f),
                    radius = size.width * 0.5f, center = Offset(size.width * 0.8f, size.height * 0.1f),
                )
            }
            D4SkinFlavor.GLASS, D4SkinFlavor.LIQUID, D4SkinFlavor.AERO -> {
                // 玻璃斜向高光。
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, skin.textPrimary.copy(alpha = 0.05f), Color.Transparent),
                        start = Offset(0f, size.height * 0.1f),
                        end = Offset(size.width, size.height * 0.55f),
                    ),
                )
            }
            else -> Unit
        }
    }
}

/** 细点阵页面底（综合预览 / 里程碑 / 仓库页面背景；设计稿的 24dp 点阵）。 */
@Composable
fun D4DotGrid(modifier: Modifier = Modifier) {
    val flavor = d4SkinFlavor()
    Canvas(modifier) {
        val step = 24.dp.toPx()
        val col = when (flavor) {
            D4SkinFlavor.GLASS, D4SkinFlavor.LIQUID, D4SkinFlavor.AERO -> Palette.TextPrimary.copy(alpha = 0.07f)
            else -> Palette.Stroke
        }
        var x = step
        while (x < size.width) {
            var y = step
            while (y < size.height) {
                drawCircle(col, radius = 1.0f, center = Offset(x, y))
                y += step
            }
            x += step
        }
    }
}

/** 内嵌凹槽（文档行 / 日志行 / 输入区）：比面板再退一档的 Inset，带细描边。 */
@Composable
fun D4Inset(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(CANVAS_INNER_INSET.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.controlLg)
    Row(
        modifier
            .d4Edge(D4Edge.INNER)
            .clip(shape)
            .background(Palette.Inset)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 小胶囊按钮（画布物件上的即时动作 / 里程碑动作）。 */
@Composable
fun D4MiniButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    container: Color? = null,
    onContainer: Color? = null,
    icon: FluentIcon? = null,
    iconTint: Color? = null,
    primary: Boolean = false,
    height: Dp = 26.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(Radius.controlLg)
    val idle = container ?: if (primary) Palette.Accent else Palette.Panel
    val fg = onContainer ?: if (primary) Palette.OnAccent else Palette.TextSecondary
    val bg = animateTone(
        when {
            !enabled -> idle.copy(alpha = 0.45f)
            primary && (pressed || hovered) -> Palette.AccentHover
            container != null && (pressed || hovered) -> container.copy(alpha = 0.85f)
            pressed -> Palette.CardPressed
            hovered -> Palette.RowSurface
            else -> idle
        },
        label = "d4MiniBg",
    )
    Row(
        modifier
            .d4Edge(D4Edge.CONTROL)
            .height(height)
            .focusRing(enabled = enabled, radius = Radius.controlLg)
            .toneFill(bg, Radius.controlLg)
            .then(
                if (container == null && !primary) Modifier.border(
                    Material.borderWidth,
                    if (hovered) Palette.StrokeHover else Palette.Stroke,
                    shape,
                ) else Modifier.border(
                    Material.borderWidth,
                    if (container != null) container.copy(alpha = 0.30f) else Color.Transparent,
                    shape,
                )
            )
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        if (icon != null) {
            IconBox(icon, size = 14.dp, tint = if (enabled) (iconTint ?: fg) else Palette.TextTertiary)
        }
        Text(
            text,
            style = Type.label.copy(fontWeight = FontWeight.SemiBold, lineHeight = 16.sp),
            color = if (enabled) fg else Palette.TextTertiary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 空态提示块（不是错，也不假装有内容）。 */
@Composable
fun D4EmptyNote(text: String, modifier: Modifier = Modifier) {
    D4Inset(modifier.fillMaxWidth(), PaddingValues(horizontal = Space.md, vertical = Space.md)) {
        Text(text, style = Type.label, color = Palette.TextSecondary)
    }
}

/** 统一的自绘输入框（搜索 / 表单 / API Key）；描边与文字走主题令牌，焦点时 accent 边框。 */
@Composable
fun D4TextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    singleLine: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Radius.controlLg)
    val borderColor = if (hovered && enabled) Palette.StrokeHover else Palette.Stroke
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .d4Edge(D4Edge.CONTROL)
            .clip(shape)
            .background(if (enabled) Palette.Inset else Palette.Panel)
            .border(Material.borderWidth, borderColor, shape)
            .hoverable(interaction, enabled = enabled)
            .padding(horizontal = Space.md, vertical = if (singleLine) Space.sm else Space.md),
        enabled = enabled,
        singleLine = singleLine,
        textStyle = Type.label.copy(color = if (enabled) Palette.TextPrimary else Palette.TextTertiary),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Accent),
        visualTransformation = visualTransformation,
        decorationBox = { inner ->
            Row(
                Modifier.then(if (singleLine) Modifier else Modifier.fillMaxWidth().heightIn(min = 64.dp)),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                if (leading != null) {
                    leading()
                    Spacer(Modifier.width(Space.xs))
                }
                Box(
                    Modifier.weight(1f),
                    contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
                ) {
                    if (value.isEmpty()) Text(placeholder, style = Type.label, color = Palette.TextTertiary, maxLines = 1)
                    inner()
                }
                if (trailing != null) {
                    Spacer(Modifier.width(Space.xs))
                    trailing()
                }
            }
        },
    )
}

/** 设计稿小键帽（⌘F / Ctrl+K / 快捷键提示）。 */
@Composable
fun D4Keycap(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.d4Edge(D4Edge.CONTROL).clip(RoundedCornerShape(Radius.tile)).background(Palette.Inset)
            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.tile))
            .padding(horizontal = Space.xs, vertical = 1.dp),
    ) {
        Text(text, style = Type.micro.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Palette.TextTertiary, maxLines = 1)
    }
}

/** 小进度条（里程碑卡 / 线程卡）：动画填充只在绘制期读值。 */
@Composable
fun D4ProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    color: Color = Palette.Accent,
    track: Color = Palette.BarTrack,
    indeterminate: Boolean = false,
) {
    val target = progress?.coerceIn(0f, 1f)
    val animated = animateFloatAsState(target ?: 0f, tween(Motion.duration(500), easing = Motion.easeOut), label = "d4Bar")
    val phase = if (indeterminate && !Motion.reducedMotion) {
        val t = rememberInfiniteTransition(label = "d4BarPhase")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), androidx.compose.animation.core.RepeatMode.Restart), label = "d4BarPhaseV")
    } else null
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = this.size.height / 2f
        drawRoundRect(color = track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        if (target != null) {
            val av = animated.value
            if (av > 0.001f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset.Zero,
                    size = Size(this.size.width * av, this.size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                )
            }
        } else if (phase != null) {
            val p = phase.value
            val w = this.size.width * 0.32f
            val x = -w + p * (this.size.width + w)
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, color, Color.Transparent), startX = x, endX = x + w),
                topLeft = Offset(x.coerceAtLeast(0f), 0f),
                size = Size((x + w).coerceAtMost(this.size.width) - x.coerceAtLeast(0f), this.size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
            )
        }
    }
}
