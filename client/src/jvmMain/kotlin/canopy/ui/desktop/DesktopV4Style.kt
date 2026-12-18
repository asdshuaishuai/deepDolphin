// DesktopV4Style.kt —— v0.4 桌面外壳的共享视觉原语：卡片 / 胶囊 / KPI 数字 / 进度环 / 发光圆点 / 画布材质。
//
// 【主题深度适配】颜色、圆角、描边、阴影、光泽、窗口材质全部取自 canopy.ui 的设计令牌（Palette / Type /
// Radius / Material / Skin），换肤时随 Skins.apply 一起变。这里只做“皮肤签名”组合（如 Y2K 的铬面饰条、
// 粗野主义的硬投影、玻璃的透光底），不再手写固定色值——每个皮肤卡与画布物件都跟着 14 套主题走。
// 【动效】用户批准的 v0.4 游戏感：KPI 数字滚动、进度环增长、卡片 hover 上浮、悬停光扫、按钮涟漪、
// 扫描光束、庆祝粒子；全部受 Motion.reducedMotion 与 Motion.duration 控制（系统/设置减少动效时归零或静止）。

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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import canopy.ui.Badge
import canopy.ui.animateTone
import canopy.ui.Emphasis
import canopy.ui.FluentButton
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
import canopy.ui.readableOn
import canopy.ui.skinGloss
import canopy.ui.skinShadow
import canopy.ui.standardTween
import canopy.ui.toneFill
import canopy.ui.toneStroke
import canopy.ui.quickTween
import kotlin.math.roundToLong

/** 皮肤签名：仅用于形态 / 装饰的轻量分支，不复制色板。 */
enum class D4SkinFlavor { FLUENT, GLASS, LIQUID, NEUMORPH, CLAY, BRUTAL, Y2K, AERO, AQUA, SKEUO, VERNACULAR, MINIMAL, OTHER }

fun d4SkinFlavor(id: String = Skins.current.id): D4SkinFlavor = when (id) {
    "fluent" -> D4SkinFlavor.FLUENT
    "glass" -> D4SkinFlavor.GLASS
    "liquid" -> D4SkinFlavor.LIQUID
    "neo" -> D4SkinFlavor.NEUMORPH
    "clay" -> D4SkinFlavor.CLAY
    "neobrutal", "brutal" -> D4SkinFlavor.BRUTAL
    "y2k" -> D4SkinFlavor.Y2K
    "aero" -> D4SkinFlavor.AERO
    "frutiger" -> D4SkinFlavor.AQUA
    "aqua" -> D4SkinFlavor.AQUA
    "skeuo" -> D4SkinFlavor.SKEUO
    "vernacular" -> D4SkinFlavor.VERNACULAR
    "minimal" -> D4SkinFlavor.MINIMAL
    else -> D4SkinFlavor.OTHER
}

/** 主题签名强调条：Y2K / Aero 走铬面渐变，粗野主义走纯色硬边，其余用双色柔和过渡。 */
@Composable
fun ThemeAccentBar(modifier: Modifier = Modifier) {
    val skin = Skins.current
    val flavor = d4SkinFlavor()
    val brush = when (flavor) {
        D4SkinFlavor.Y2K, D4SkinFlavor.AERO, D4SkinFlavor.AQUA -> Brush.horizontalGradient(
            listOf(skin.accentAlt, skin.accent, skin.accentAlt, skin.accent)
        )
        D4SkinFlavor.BRUTAL -> Brush.horizontalGradient(listOf(skin.accent, skin.accent))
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

/**
 * 主题化卡片：阴影 / 光泽 / 描边 / 圆角跟随皮肤；可点时 hover 上浮 3dp（减少动效时不动）并提亮。
 * 交互用 hoverable + clickable(interactionSource, indication = null)：不重新引入 Material 水波纹。
 */
@Composable
fun D4Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(Space.lg),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactive = onClick != null
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(Radius.card)
    // 底色 / 描边走绘制期动画（animateTone + toneFill/toneStroke）：悬停提亮时只重绘这张卡，不重组内容。
    val bg = animateTone(
        when {
            interactive && pressed -> Palette.CardPressed
            interactive && hovered -> Palette.CardHover
            else -> Palette.Card
        },
        label = "d4CardBg",
    )
    val stroke = animateTone(
        if (interactive && hovered) Palette.StrokeHover else Palette.Stroke,
        label = "d4CardStroke",
    )
    // lift / press 只在 graphicsLayer 绘制期读取，避免逐帧重组卡片。
    val lift = animateFloatAsState(
        targetValue = if (interactive && hovered && !Motion.reducedMotion) 1f else 0f,
        animationSpec = standardTween(), label = "d4CardLift",
    )
    val press = animateFloatAsState(
        targetValue = if (interactive && pressed && !Motion.reducedMotion) 1f else 0f,
        animationSpec = quickTween(), label = "d4CardPress",
    )
    // 悬停光扫：悬停一次扫一遍；减少动效时归零不画。进度在绘制期读取。
    val sheen = remember { Animatable(0f) }
    LaunchedEffect(interactive, hovered, Motion.reducedMotion) {
        if (!interactive || !hovered || Motion.reducedMotion) {
            sheen.snapTo(0f)
        } else {
            sheen.snapTo(0f)
            sheen.animateTo(1f, tween(Motion.duration(650), easing = Motion.easeOut))
        }
    }
    val flavor = d4SkinFlavor()
    val hard = flavor == D4SkinFlavor.BRUTAL || flavor == D4SkinFlavor.Y2K
    Column(
        modifier
            .focusRing(enabled = interactive, radius = Radius.card)
            .graphicsLayer {
                val liftValue = lift.value
                val pressValue = press.value
                translationY = 3.dp.toPx() * liftValue - 1.dp.toPx() * pressValue
                scaleX = 1f + 0.006f * liftValue
                scaleY = 1f + 0.006f * liftValue
            }
            .skinShadow(Radius.card, pressedAt = pressed)
            .then(
                if (hard) Modifier
                    .toneFill(bg, Radius.card)
                    .toneStroke(stroke, Material.borderWidth.coerceAtLeast(2.dp), Radius.card)
                else Modifier
                    .toneFill(bg, Radius.card)
                    .skinGloss(Radius.card)
                    .toneStroke(stroke, Material.borderWidth, Radius.card)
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

/** 画布里的“物件”卡：比普通卡片多一圈描边强调与轻微投影，保持主题材质。 */
@Composable
fun D4Object(
    modifier: Modifier = Modifier,
    accentStroke: Boolean = false,
    padding: PaddingValues = PaddingValues(Space.md),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.card)
    val strokeColor = if (accentStroke) Palette.Accent.copy(alpha = 0.45f) else Palette.Stroke
    Column(
        modifier
            .skinShadow(Radius.card)
            .clip(shape)
            .background(Palette.Card)
            .skinGloss(Radius.card)
            .border(Material.borderWidth, strokeColor, shape)
            .padding(padding),
        content = content,
    )
}

/** 物件卡的小标题行：彩色图标点 + 标题 + 可选状态。 */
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

/** 状态胶囊：色彩来自语义色，前景走 readableOn 保底对比度。 */
@Composable
fun D4Tag(text: String, color: Color, modifier: Modifier = Modifier, dot: Boolean = false) {
    Row(
        modifier.clip(Badge.pillShape).background(color).padding(horizontal = Badge.pillPadH, vertical = Badge.pillPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(readableOn(color)))
            Spacer(Modifier.width(Space.xs))
        }
        Text(text, style = Type.micro.copy(fontWeight = FontWeight.SemiBold), color = readableOn(color), maxLines = 1)
    }
}

/** 可点击的小工具条按钮（画布工具栏 / 图标钮）。 */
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
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val bg = animateTone(
        when {
            active -> Palette.Accent.copy(alpha = 0.20f)
            pressed -> Palette.CardPressed
            hovered -> Palette.CardHover
            else -> Color.Transparent
        },
        label = "d4ToolBg",
    )
    Row(
        modifier
            .focusRing(enabled = enabled)
            .then(
                if (description.isNotBlank()) Modifier.semantics { contentDescription = description }
                else Modifier
            )
            .toneFill(bg, Radius.control)
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (label.isBlank()) Space.sm else Space.md, vertical = Space.sm),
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

/** KPI 进度环：animated sweep，中心显示整数百分比。 */
@Composable
fun D4ProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    stroke: Dp = 8.dp,
    color: Color = Palette.Accent,
) {
    val target = (progress ?: 0f).coerceIn(0f, 1f)
    val sweep by animateFloatAsState(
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
                color = Palette.BarTrack,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            if (sweep > 0.001f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(color, Skins.current.accentAlt, color)),
                    startAngle = -90f,
                    sweepAngle = 360f * sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            if (progress == null) "?" else "${(sweep * 100).roundToLong()}%",
            style = Type.section.copy(fontWeight = FontWeight.SemiBold),
            color = Palette.TextPrimary,
        )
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
    // 动画值只在 graphicsLayer 绘制期读取：脉冲不触发逐帧重组（侧栏/顶栏可同时有多个活点）。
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

/** 渐变描边的主操作按钮（FluentButton + 主题化包裹），保留统一按压层。 */
@Composable
fun D4PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: FluentIcon? = null,
    enabled: Boolean = true,
) {
    FluentButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        icon = icon,
        emphasis = Emphasis.Primary,
        enabled = enabled,
    )
}

/** 画布底纹：主题签名背景（网格 / 扫描线 / 铬面反光 / 纸张斑点），颜色只从 Palette 取。 */
@Composable
fun CanvasMatBackdrop(modifier: Modifier = Modifier) {
    val skin = Skins.current
    val flavor = d4SkinFlavor()
    val grid = when (flavor) {
        D4SkinFlavor.BRUTAL, D4SkinFlavor.NEUMORPH, D4SkinFlavor.CLAY -> Palette.StrokeHover
        else -> Palette.Stroke
    }
    Canvas(modifier) {
        // 主网格（96px 一格，随皮肤强调色）。
        val step = 96f
        var x = 0f
        while (x <= size.width) {
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
        // 点阵交点。
        val dot = skin.accent.copy(alpha = 0.22f)
        var gx = 0f
        while (gx <= size.width) {
            var gy = 0f
            while (gy <= size.height) {
                drawCircle(dot, radius = 2f, center = Offset(gx, gy))
                gy += step
            }
            gx += step
        }
        when (flavor) {
            D4SkinFlavor.Y2K, D4SkinFlavor.AERO, D4SkinFlavor.AQUA -> {
                // 斜向铬面高光带。
                val band = Brush.linearGradient(
                    listOf(Color.Transparent, skin.accentAlt.copy(alpha = 0.10f), Color.Transparent),
                    start = Offset(0f, size.height * 0.15f),
                    end = Offset(size.width, size.height * 0.55f),
                )
                drawRect(band)
            }
            D4SkinFlavor.SKEUO, D4SkinFlavor.VERNACULAR -> {
                // 纸张颗粒感用稀疏小点模拟，不叠固定颜色。
                val grain = skin.textPrimary.copy(alpha = 0.08f)
                var i = 0
                while (i < 140) {
                    val px = ((i * 197) % 1000) / 1000f * size.width
                    val py = ((i * 379) % 1000) / 1000f * size.height
                    drawCircle(grain, radius = 1.2f, center = Offset(px, py))
                    i++
                }
            }
            else -> {
                // 右上角柔光。
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(skin.accent.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.05f),
                        radius = size.width * 0.5f,
                    ),
                    radius = size.width * 0.5f,
                    center = Offset(size.width * 0.85f, size.height * 0.05f),
                )
            }
        }
    }
}

/** 内嵌凹槽（文档行 / 日志行 / 输入区）：不透明肤色的 Inlay，半透明肤色的 Well 由令牌自带。 */
@Composable
fun D4Inset(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = Space.md, vertical = Space.sm),
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier
            .clip(shape)
            .background(Palette.Inlay)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 圆角描边小按钮（画布物件上的即时动作，如“允许一次/拒绝”）。 */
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
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(Radius.control)
    val idle = container ?: Palette.Inlay
    val fg = onContainer ?: Palette.TextSecondary
    val bg = animateTone(
        when {
            !enabled -> idle.copy(alpha = 0.5f)
            pressed -> Palette.CardPressed
            hovered -> Palette.CardHover
            else -> idle
        },
        label = "d4MiniBg",
    )
    Row(
        modifier
            .focusRing(enabled = enabled)
            .toneFill(bg, Radius.control)
            .border(Material.borderWidth, if (hovered) Palette.StrokeHover else Palette.Stroke, shape)
            .hoverable(interaction, enabled = enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.sm, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            IconBox(icon, size = 16.dp, tint = if (enabled) (iconTint ?: fg) else Palette.TextTertiary)
            Spacer(Modifier.width(Space.xs))
        }
        Text(text, style = Type.label.copy(fontWeight = FontWeight.SemiBold), color = if (enabled) fg else Palette.TextTertiary)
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
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Radius.control)
    val borderColor = if (hovered && enabled) Palette.StrokeHover else Palette.Stroke
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .clip(shape)
            .background(if (enabled) Palette.Inlay else Palette.Card)
            .border(Material.borderWidth, borderColor, shape)
            .hoverable(interaction, enabled = enabled)
            .padding(horizontal = Space.md, vertical = Space.sm),
        enabled = enabled,
        singleLine = singleLine,
        textStyle = Type.body.copy(color = if (enabled) Palette.TextPrimary else Palette.TextTertiary),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Accent),
        visualTransformation = visualTransformation,
        decorationBox = { inner ->
            Box(
                Modifier.then(if (singleLine) Modifier else Modifier.fillMaxWidth().heightIn(min = 64.dp)),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty()) Text(placeholder, style = Type.body, color = Palette.TextTertiary)
                inner()
            }
        },
    )
}
