// Interactions.kt —— 交互反馈与过渡的共享件：层反馈（静置 / 悬停 / 按下）、页面进入、弹层宿主。
//
// 【为什么有一节】2026-12-05 之前的现状：全应用只有一种动画——hover 换底色（150ms tween），
// 页面切换、弹窗、确认框、反馈条、页签下划线、表单展开全是硬切；交互也不成体系——
// 一部分可点元素还带着 Material 的水波纹（调用点没关 indication），侧栏导航项 / 仓库行没有 hover，
// 多数控件按下没有反馈，主按钮的「按下色」对不透明底色实际无效（只改了 alpha）。
// 这里把这些收成一套件：调用点只说「静置 / 悬停 / 按下各是什么色」，时长、曲线、
// 「按下快、松开慢」与「动画值只在绘制期读」都由这里保证。
//
// 【层反馈的纪律】按下色只有两种出处，不许裸写：
//   · 皮肤令牌 Palette.CardPressed——卡片、描边按钮、透明层（导航项 / chip / 文字动作）的按下一律用它。
//     换肤时 Skins.normalizeContrast 已按「按下面上文字 ≥ AA」保底（Skin.kt textSurfaces.lifted）；
//   · 实心色底的按钮（accent / 浅更新绿 / 深更新紫）走 [pressedOf]：朝黑压暗，但压到「底色上的字
//     对比度掉到 4.5」为止——实心按钮的按下此前根本看不出来，补上时不能把浅色皮肤的字压糊。
// 不用「整层叠一层黑罩」：它连文字一起压，对比度本来就贴着 4.5 的文字在按住的那一瞬会掉到 4.2。
//   · 静置透明的层（导航项、仓库行）落在比卡片更深 / 更浅的底上：给 subtleLayer 传 backdrop，悬停 / 按下
//     相对那块底色算（layerHover / layerPressed）——直接用 CardHover 在默认皮肤的侧栏上只差 3 个灰阶。
//
// 【动画值在绘制期读】animate*AsState 的值只在 drawBehind / graphicsLayer 的 lambda 里读（State.value），
// 不在组合期解包：颜色逐帧变化时只触发重绘，不触发重组。扫过一列可点项时不再逐帧重组整列。

package canopy.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.max

// ── 时长与曲线（派生自 Motion 令牌；调用点不裸写毫秒数）──

/** 退出时长 = 进入时长的一半，但不短于按下档 [Motion.fast]（纯函数，判据见 MotionTest）。 */
internal fun exitDurationOf(enterMillis: Int): Int = max(Motion.fast, enterMillis / 2)

/** 进入类过渡（出现 / 展开）：[millis] 毫秒、减速曲线。 */
internal fun <T> enterTween(millis: Int = Motion.normal): TweenSpec<T> =
    tween(Motion.duration(millis), easing = Motion.decelerate)

/** 退出类过渡（消失 / 收起）：时长是 [enterMillis] 的一半；曲线仍用减速，让离开的动作立刻响应。 */
internal fun <T> exitTween(enterMillis: Int = Motion.normal): TweenSpec<T> =
    tween(Motion.duration(exitDurationOf(enterMillis)), easing = Motion.decelerate)

// ── 指示（indication）──

/**
 * 「不画指示」：Material 的水波纹在这个应用里全局关掉（Main.kt 在根主题下提供本值）。
 * Fluent 的按压反馈是「层」（底色提亮 / 按下面），不扩散波纹；可点元素统一挂 [subtleLayer]。
 * Compose 1.7 的桌面 foundation 包没有公开的 NoIndication（只剩包内私有实例），这里给一个同义的：
 * create 返回一个什么都不画的节点实例；equals / hashCode 按对象身份——同一个值在各处比较相等。
 */
val NoRippleIndication: Indication = object : IndicationNodeFactory {
    // 这一版 foundation 的 create 返回的是绘制节点（DrawModifierNode）：只把内容原样画出来，不加任何效果
    private val instance = object : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() = drawContent()
    }

    override fun create(interactionSource: InteractionSource): DelegatableNode = instance
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = -1
}

// ── 层反馈 ──

/** 实心按钮按下的最大压暗量（朝黑插值）；文字对比度不够时由 [pressedOf] 自动收小。 */
internal const val SolidPressDarken = 0.18f

/** 选中色染色层（如 accent 10% 的导航项底）按下时朝黑压的量；透明度原样保留，选中态不丢。 */
internal const val TintPressDarken = 0.15f

/** 文字在其上要守住的底线（WCAG AA 正文）。 */
private const val PressTextContrast = 4.5f

/**
 * 实心色底 [idle] 的按下色（纯函数，判据见 MotionTest）：朝黑压 [SolidPressDarken]，
 * 但以「[fg] 在压暗后的底上对比度 ≥ 4.5」为界——不够就一档一档收回压暗量，收到底也不够就不动
 * （没有反馈好过把字压糊）。暗色皮肤上白字越压越清楚，一律压满；浅色皮肤上浅底深字，压暗会掉对比度，
 * 停在刚好守得住的那一档。
 */
internal fun pressedOf(idle: Color, fg: Color): Color {
    var t = SolidPressDarken
    while (t > 0f) {
        val c = lerp(idle, Color.Black, t)
        if (contrastOf(fg, c) >= PressTextContrast) return c
        t -= 0.02f
    }
    return idle
}

/**
 * 颜色动画专用的插值器：按**预乘 alpha** 插值（r·a, g·a, b·a, a），取出来时再除回去。
 *
 * 【为什么不用 animateColorAsState】它按非预乘的 RGBA 逐个分量插值。`Color.Transparent` 是「透明的黑」：
 * 从它淡到一个不透明的浅色（真实皮肤里 CardHover 就是 247 的不透明灰），中间帧全是**半透明的黑**——
 * 真窗口逐帧量到：悬停进入时导航项先暗到 178（约 90ms）再退回 247，每次进出都闪一下。
 * 离屏判据原先没抓到，是因为测试皮肤里悬停色恰好是深灰、方向一致。预乘之后，「透明 → 浅色」的中间帧是
 * 同一个浅色在不同透明度上，才是真正的淡入。两个不透明色之间的插值与原来完全一样。
 */
internal val PremultipliedColorConverter: TwoWayConverter<Color, AnimationVector4D> = TwoWayConverter(
    convertToVector = { c ->
        // 一律按 sRGB 分量算：调色板里的色都是 Color(0x…) / lerp 得来的 sRGB；别的色彩空间经 toArgb 归一到 sRGB
        val k = Color(c.toArgb())
        AnimationVector4D(k.red * k.alpha, k.green * k.alpha, k.blue * k.alpha, k.alpha)
    },
    convertFromVector = { v ->
        val a = v.v4
        if (a <= 0f) {
            Color.Transparent
        } else {
            Color(
                red = (v.v1 / a).coerceIn(0f, 1f),
                green = (v.v2 / a).coerceIn(0f, 1f),
                blue = (v.v3 / a).coerceIn(0f, 1f),
                alpha = a,
            )
        }
    },
)

/** 悬停 / 按下的底色动画；[fast] = 这一帧的目标是按下（75ms 到位），松开恢复走常规档。 */
@Composable
internal fun animateTone(target: Color, fast: Boolean = false, label: String = "tone"): State<Color> =
    animateValueAsState(target, PremultipliedColorConverter, tween(Motion.duration(if (fast) Motion.fast else Motion.normal)), label = label)

/**
 * 一般的「层色」动画（与 [animateTone] 同一个插值器）：凡是一端可能是透明的颜色动画都走它，
 * 比如 NavigationView 的选中指示条（accent ↔ 透明）——不走预乘的话它会先闪一下黑再变成 accent。
 */
@Composable
fun animateLayerColor(target: Color, millis: Int = Motion.normal, label: String = "layerColor"): State<Color> =
    animateValueAsState(target, PremultipliedColorConverter, tween(Motion.duration(millis)), label = label)

/** 圆角填充，颜色在绘制期读（配合 [animateTone]：逐帧只重绘）。 */
internal fun Modifier.toneFill(color: State<Color>, radius: Dp): Modifier =
    clip(RoundedCornerShape(radius)).drawBehind { drawRect(color.value) }

/** 圆角 hairline 描边（与 Modifier.border 同位：描边内缩半个线宽），颜色在绘制期读。 */
internal fun Modifier.toneStroke(color: State<Color>, width: Dp, radius: Dp): Modifier = drawBehind {
    val w = width.toPx()
    val half = w / 2f
    drawRoundRect(
        color = color.value,
        topLeft = Offset(half, half),
        size = Size(this.size.width - w, this.size.height - w),
        cornerRadius = CornerRadius((radius.toPx() - half).coerceAtLeast(0f)),
        style = Stroke(width = w),
    )
}

/**
 * 可点表面的「层」（Fluent Layer：静置 → 悬停提亮 → 按下）：圆角 + 动画底色，挂在 clickable 上游——
 * `Modifier.focusRing().subtleLayer(interaction).clickable(interactionSource = interaction, indication = null) { … }`。
 * 透明底（[idle] = Transparent）的元素 hover 才出底色；[pressed] 缺省是皮肤令牌 CardPressed
 * （透明层在侧栏 / 凹槽 / 卡上都落在保底过的按下面上）。实心选中色（accent 胶囊）调用点自己传
 * `[pressedOf](accent, onAccent)`；染色选中层传 [tintPressed] 的结果。
 */
@Composable
fun Modifier.subtleLayer(
    interaction: MutableInteractionSource,
    radius: Dp = Radius.control,
    idle: Color = Color.Transparent,
    hover: Color = Palette.CardHover,
    pressed: Color = Palette.CardPressed,
    enabled: Boolean = true,
    backdrop: Color? = null,
): Modifier {
    val hovered by interaction.collectIsHoveredAsState()
    val pressedNow by interaction.collectIsPressedAsState()
    // 静置透明 + 给了底色：悬停 / 按下相对这块底色来算（调用点没显式给的话）。
    // 侧栏这类比卡片更深 / 更浅的底上，卡片的悬停色要么看不见、要么过头
    val hoverHere = if (backdrop != null && hover == Palette.CardHover) layerHover(backdrop, Palette.TextPrimary) else hover
    val pressedHere = if (backdrop != null && pressed == Palette.CardPressed) layerPressed(backdrop, Palette.TextPrimary) else pressed
    val tone = animateTone(
        when {
            enabled && pressedNow -> pressedHere
            enabled && hovered -> hoverHere
            else -> idle
        },
        fast = enabled && pressedNow,
    )
    return toneFill(tone, radius)
}

/** 「静置 = 底色」的层（导航项、仓库行）悬停时朝底色反方向压的量。 */
internal const val LayerHoverStrength = 0.06f

/** 同上，按下。 */
internal const val LayerPressStrength = 0.12f

private fun layerTint(backdrop: Color, fg: Color, strength: Float): Color {
    val base = if (backdrop.alpha < 1f) backdrop.compositeOver(Palette.BgBase) else backdrop
    // 按字的极性定方向：浅底深字朝黑压、深底浅字朝白提（与 Skin.kt 的 veil 同一条规矩）
    return lerp(base, if (fg.luminance() < 0.5f) Color.Black else Color.White, strength)
}

/**
 * 「静置 = 底色」的层（侧栏导航项、仓库行）的悬停色（纯函数，判据见 MotionTest）：在真正落着的 [backdrop] 上
 * 朝反方向压 [LayerHoverStrength]。
 * 【为什么不直接用皮肤令牌 CardHover】那是相对**卡片**调的。默认皮肤里卡是 255、CardHover 是 247（差 8 个灰阶），
 * 侧栏却是 250——真窗口量到导航项悬停 250→247，只差 3 个灰阶，几乎看不见。
 */
internal fun layerHover(backdrop: Color, fg: Color): Color = layerTint(backdrop, fg, LayerHoverStrength)

/**
 * 同上的按下色：压 [LayerPressStrength]，但以「[fg] 在压完的底上对比度 ≥ 4.5」为界——不够就一档一档收
 * （与实心按钮的 [pressedOf] 同一条规矩）。
 */
internal fun layerPressed(backdrop: Color, fg: Color): Color {
    var t = LayerPressStrength
    while (t > 0f) {
        val c = layerTint(backdrop, fg, t)
        if (contrastOf(fg, c) >= PressTextContrast) return c
        t -= 0.02f
    }
    return layerTint(backdrop, fg, 0f)
}

/** 染色选中层（半透明 accent）的按下色：同透明度朝黑压 [TintPressDarken]——按下不丢选中态。 */
internal fun tintPressed(tint: Color): Color =
    lerp(tint, Color.Black.copy(alpha = tint.alpha), TintPressDarken)

// ── 页面进入 ──

/**
 * 页面切换要不要播过渡（Main.PageStage 用）：两端都是普通页面才播；有一端是图谱页（在舞台里用 null 表示）
 * 就瞬时——图谱页的 WebView 在 Linux 上是真实的子窗口，淡入淡出的那几帧压在它上面会画出垃圾帧，
 * 而它自己也不能挂透明度（Interactions.kt 文件头与 PageStage 的说明有实测数据）。
 */
internal fun pageTransitionIsAnimated(initial: AppModel.Route?, target: AppModel.Route?): Boolean =
    initial != null && target != null

/** 页面 / 分页面板进入时从下方浮起的距离（Main.kt 的 AnimatedContent 在用）。 */
val PageRise = 6.dp

// 【为什么没有 enterMotion（单页自己的进入过渡）】2026-12-05 写过一版：graphicsLayer 只改层属性、
// 判据证明不重组内容。但真窗口与离屏体检都稳定复现：设置页内容包上它之后**两棵内容树叠印**——
// 自启动卡画到页面顶部、外观卡的前两行被盖住，几分钟不消（与「骨架→内容」Crossfade 的冻结叠印同族：
// Animatable 驱动的图形层过渡在本环境的合成器上会画出过期层缓冲）。分页内容的进入已由
// Main.kt 的 AnimatedContent（页间）承担，单页内部的段落切换保持硬切；已用像素判据
//（enterMotionStartsTransparentAndReplaysOnKeyChange 随功能一起退役）钉过的行为不再存在。

// ── 弹层 ──

/** 弹层 / 确认框出现时从下方浮起的距离：Fluent ContentDialog 的进入幅度，收到 12dp——再大像「弹」。 */
val SheetRise = 12.dp

/**
 * 「在场」逻辑（不建窗口，判据可离屏直测）：[present] = true → 立刻在场，[motion] 从 0 淡到 1
 * （[enterMillis] 毫秒、减速）；[present] = false → [motion] 淡回 0（时长是进入的一半、加速），
 * **播完才不在场**。[motion] 是只读视图，表面在 graphicsLayer 里读它——逐帧只重绘、不重组内容。
 * 中途反悔（退出播到一半又打开）接着淡回来：同一个动画值，不闪。
 */
@Composable
internal fun PresentRetainer(
    present: Boolean,
    enterMillis: Int = Motion.slow,
    content: @Composable (shown: Boolean, motion: State<Float>) -> Unit,
) {
    val motion = remember { Animatable(0f) }
    // 这一版的 Animatable 不是 State：包一层只读视图交给表面去读（读取发生在绘制期）
    val motionState = remember { derivedStateOf { motion.value } }
    var retained by remember { mutableStateOf(present) }
    LaunchedEffect(present) {
        if (present) {
            retained = true
            motion.animateTo(1f, enterTween(enterMillis))
        } else if (motion.value > 0f && !Motion.reducedMotion) {
            motion.animateTo(0f, exitTween(enterMillis))
            retained = false
        } else {
            retained = false
            if (motion.value != 0f) motion.snapTo(0f)
        }
    }
    // 只在动画结束把 retained 翻 false；组合期不读 motion.value，避免 60/120fps 重组弹层内容。
    val shown = present || retained
    if (shown) content(true, motionState)
}

/**
 * 弹层的出现与退出（宿主）：[PresentRetainer] 管在场与淡入淡出，这里只负责窗口。
 * 原来的弹窗是「业务状态一变窗口就没」，没有任何退场——Fluent 的 ContentDialog 是有退场的。
 * 关闭路径不变：调用点照旧把业务状态置空，「多留 150ms 播完退场」是这里的事。
 */
@Composable
fun SheetPresence(
    present: Boolean,
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    content: @Composable (motion: State<Float>) -> Unit,
) = PresentRetainer(present) { _, motion ->
    Dialog(onDismissRequest = onDismissRequest, properties = properties) { content(motion) }
}

/**
 * 弹层表面：圆角卡 + 投影 + 浮层底 + hairline 描边，随 [motion]（0 隐藏 → 1 就位，[SheetPresence] 给）淡入上浮。
 * 各弹窗原先各写一遍这串修饰符，这里收成一处；动效只改 graphicsLayer 的属性，内容不逐帧重组。
 */
@Composable
fun SheetSurface(
    modifier: Modifier = Modifier,
    motion: State<Float>,
    contentPadding: PaddingValues = PaddingValues(Space.lg),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape: Shape = RoundedCornerShape(Radius.card)
    Column(
        modifier
            .graphicsLayer {
                alpha = motion.value
                translationY = (SheetRise * (1f - motion.value)).toPx()
            }
            .clip(shape)
            .shadow(12.dp, shape)
            .background(Palette.Popover)
            .border(Material.borderWidth, Palette.Stroke, shape)
            .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

/** 弹层退出期间业务值已清空、内容还在播退场：留住最后一个非空值给退场的那几帧用。 */
@Composable
internal fun <T> retainLast(value: T?): T? {
    var last by remember { mutableStateOf(value) }
    value?.let { last = it }
    return last
}

// ── 页签下划线 ──

/**
 * 选中页签下划线该滑到的横向区间（纯函数，判据见 MotionTest）：[tracks] 是各页签在页签行里的位置，
 * 没量到的为 null；越界 / 没量到 = null（下划线不动，不画到 0 宽）。
 */
internal fun indicatorTrack(tracks: List<Rect?>, selected: Int): Rect? =
    tracks.getOrNull(selected)?.takeIf { it.width > 0f }

// ── 导航打点 ──

/**
 * 导航计时（CANOPY_NAV_TRACE=1 时打到 stdout）：路由切换 → 新页首帧 → WebView 就绪。
 * 「进一页要多久」是量出来的，不是感觉出来的——图谱页常驻槽前后的差别靠它说话。
 */
object NavTrace {
    private val on = System.getenv("CANOPY_NAV_TRACE") != null
    private var t0 = 0L

    /** 以 [what] 为起点重新计时（一次路由切换）。 */
    fun start(what: String) {
        if (!on) return
        t0 = System.currentTimeMillis()
        mark(what)
    }

    fun mark(event: String) {
        // 带绝对时间戳：真窗口录帧、键鼠驱动各记各的墙钟，事后按它对齐（只有相对毫秒对不上）
        if (on) println("NAVTRACE t=${System.currentTimeMillis()} +${System.currentTimeMillis() - t0}ms $event")
    }
}
