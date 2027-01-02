// Design.kt —— Fluent Design 设计系统（用户定稿：完全的 Fluent 美学；WinUI 3 暗色域）。
//
// 【分层纪律】Mica 质感不透明底 + 白 alpha 分层表面（Fluent Layer：静 4%/hover 6%/press 3% 白），
//   描边一律白 alpha hairline；不再使用多色大渐变（Fluent 不用张扬渐变）。
// 【圆角三档】chip 4 / control 4 / card 8（Fluent overlay 8）。
// 【文字】白三级：primary 100% / secondary 66% / tertiary 45%。
// 【动效】对齐 macOS SwiftUI：quick 120ms easeOut / standard 200ms easeInOut。
//   页面、列表、Tab、disclosure 与骨架不做自定义动画；层反馈走 quick，sheet 与 agent 自动滚动走 standard。
// 【姿态原语】骨架占位 / 焦点环 / 截断文本 / 徽章胶囊是三个区域共用的「姿态」层：
//   只定形状与动效，颜色一律读令牌（骨架 CardHover、焦点环 accent、悬停提亮 CardHover），
//   不出现硬编码深底色——换肤（Skins.apply 写令牌）即全量换姿态外观。

package canopy.ui

import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ── Fluent 暗色表面（SolidBackgroundFillColorBase / LayerFillColorDefault / NavigationView pane）──
object Palette {
    /** 页面底（Mica 质感不透明近似 #1F1F1F）。 */
    var BgBase by mutableStateOf(Color(0xFF1F1F1F))
    /** 卡片分层（LayerFillColorDefault 暗色近似：底上叠 ~4% 白）。 */
    var Card by mutableStateOf(Color(0xFF292929))
    /** 卡片 hover（~6% 白，Fluent reveal）。 */
    var CardHover by mutableStateOf(Color(0xFF303030))
    /** 按压缩暗（~3% 白）。 */
    var CardPressed by mutableStateOf(Color(0xFF262626))
    /** 卡内凹槽（披露条 / 疑点行 / 信号 chip 的底）：比卡再退一档。不在这里改 Card 的透明度——见 Skin.kt wellOf。 */
    var Well by mutableStateOf(Color(0xFF232323))
    /** v0.4 面板底（综合预览卡 / 偏好窗口内容底）：底与卡之间的中间层；换肤时由 Skins.apply 派生。 */
    var Panel by mutableStateOf(Color(0xFF252525))
    /** v0.4 嵌套凹槽（卡内行 / 输入框 / 权限文件行）：比 Panel 再退一档。 */
    var Inset by mutableStateOf(Color(0xFF232323))
    /** v0.4 抬升行底（画布物件内行动条 / 选中的“卡片里的卡片”）。 */
    var RowSurface by mutableStateOf(Color(0xFF343434))
    /**
     * 浮层底（菜单、弹窗、提示）：**必须不透明**——它盖在任意内容上。不透明皮肤的卡片本来就是实底（= 卡片色）；
     * 半透明卡片的皮肤（玻璃 / Aero）取「卡片落在底色上的样子」，否则菜单里的字压在底下页面的内容上。
     * [Popover] 给菜单与弹窗，[PopoverRaised] 给提示条（不透明皮肤里原先是卡片 hover 色，略亮一档）。
     */
    var Popover by mutableStateOf(Color(0xFF292929))
    var PopoverRaised by mutableStateOf(Color(0xFF303030))
    /**
     * 卡内容器底（筛选芯片组、卡内次按钮的静置底）：不透明皮肤 = 卡片色；半透明卡片的皮肤 = 透明、只留 hairline 描边。
     * 半透明卡片再叠一层卡片会一层比一层亮：aero 的筛选行是「卡 → 芯片组 Card → 选中片 CardHover」三层，
     * 选中片上的白字实拍 3.8:1。换肤时由 Skins.apply 写入。
     */
    var Inlay by mutableStateOf(Color(0xFF292929))
    /** 侧栏底（NavigationView pane：比底更暗一档）。 */
    var Sidebar by mutableStateOf(Color(0xFF191919))
    /** hairline 描边（白 8%）。 */
    var Stroke by mutableStateOf(Color(0x14FFFFFF))
    /** hover 描边（白 14%）。 */
    var StrokeHover by mutableStateOf(Color(0x24FFFFFF))
    /**
     * 中性 chip（D4Tag / CanvasTag 的 Inlay / Card / Panel / Inset 配色）的底。由 Skins.apply 派生——
     * 不透明皮肤 = 卡与悬停面之间 65%（抬一档），透光皮肤 = 卡内凹槽（压一档）。**不能在调用点 `RowSurface.copy(alpha = …)`**：
     * 那是改写透明度而不是按比例叠，liquid 的悬停面是 17% 的白，copy 成 65% 就成了一块亮板，浅色次级文字压上去 1.7:1
     * （偏好的 ACP 标签实拍）。次级文字在这块底上 ≥ 4.5 由 SkinTest 钉。
     */
    var ChipFill by mutableStateOf(Color(0xFF252525))
    /** 语言分布条底轨。 */
    var BarTrack by mutableStateOf(Color(0xFF303030))

    /**
     * 模态遮罩（Fluent ContentDialog 的 smoke layer）：黑 53%，压在菜单条 / 侧栏 / 内容区**整窗**之上，
     * 弹层坐在它上面。常量不随皮肤换——浅色皮肤上同样用黑遮罩压暗（白遮罩在暗内容上会像褪色，
     * 读不出「底下那层现在不可点」）。
     */
    val Scrim: Color get() = Color(0x88000000)

    // ── 文字三级（白 100/66/53%）──
    // 三级文字按 53% 定：原来 45% 在卡片底（#292929）上只有 4.2:1，不到正文 4.5:1 的底线；
    // 提到 53% 后在底/卡片/侧栏三种底色上都 ≥ 5:1（次级 66% 约 7.9:1）。
    var TextPrimary by mutableStateOf(Color(0xFFFFFFFF))
    var TextSecondary by mutableStateOf(Color(0xA8FFFFFF))
    var TextTertiary by mutableStateOf(Color(0x87FFFFFF))

    // ── 强调与双轨（Fluent 暗色 accent 亮蓝 + 语义轨道色按暗底提亮）──
    /** Fluent 暗色主题 accent（#60CDFF）。 */
    var Accent by mutableStateOf(Color(0xFF60CDFF))
    /** accent 上的文字（Fluent 暗色 accent 亮，配近黑文字）。 */
    var OnAccent by mutableStateOf(Color(0xFF1B1B1B))
    /** accent 按钮 hover（比 accent 深一档）。 */
    var AccentHover by mutableStateOf(Color(0xFF48BDF2))
    // 绿 · 浅更新（暗底提亮）
    var Shallow by mutableStateOf(Color(0xFF6CCB5F))
    // 紫 · 深更新（暗底提亮）
    var Deep by mutableStateOf(Color(0xFFB5A6FF))
    // 青 · AI（暗底提亮）
    var Ai by mutableStateOf(Color(0xFF4CD6E8))

    // ── 状态 ──
    val Green: Color get() = Shallow
    var Yellow by mutableStateOf(Color(0xFFFFD24A))
    var Amber by mutableStateOf(Color(0xFFFFB35C))
    var Red by mutableStateOf(Color(0xFFFF99A4))

    // ── 文字级语义色（Skin.kt 在换皮肤时派生）──
    // 语义色身兼两职：当容器填充（按钮、胶囊、进度条——任何颜色都行，前景另配）与当「墨」
    // （画在页面/卡片表面上的文字、图标、徽标、细指示线——必须读得清）。为暗色皮肤挑的粉彩色
    // 在浅色皮肤上当墨只有 1–3 的对比度（Aqua 上实拍：橙字 1.4、绿字 1.9）。
    // 这组是同一色相的「文字级」：在本套皮肤的所有不透明表面上对比度 ≥ 4.5；暗色皮肤本来就达标，等于基色。
    var AccentText by mutableStateOf(Color(0xFF60CDFF))
    var ShallowText by mutableStateOf(Color(0xFF6CCB5F))
    var DeepText by mutableStateOf(Color(0xFFB5A6FF))
    var AiText by mutableStateOf(Color(0xFF4CD6E8))
    var YellowText by mutableStateOf(Color(0xFFFFD24A))
    var AmberText by mutableStateOf(Color(0xFFFFB35C))
    var RedText by mutableStateOf(Color(0xFFFF99A4))
    val GreenText: Color get() = ShallowText

    // ── hero（安静 Fluent 头：分层底纵向微渐变，无多色）──
    var HeroTop by mutableStateOf(Color(0xFF2E2E2E))
    var HeroBottom by mutableStateOf(Color(0xFF262626))
    var ShallowAlt by mutableStateOf(Color(0xFF9FE2A0))
    var DeepAlt by mutableStateOf(Color(0xFFD0C8FF))
    var AccentAlt by mutableStateOf(Color(0xFF9BDFFF))

    // ── 旧引用兼容（视图用名 → Fluent 语义）──
    val BgDeep: Color get() = Sidebar
    val GreenTextDark: Color get() = Shallow
    val AmberTextDark: Color get() = Amber
    val RedTextDark: Color get() = Red
    val Purple: Color get() = Deep
    val HeroIndigo: Color get() = HeroTop
    val HeroViolet: Color get() = HeroTop
    val HeroCyan: Color get() = HeroBottom
    val StrokeHoverLegacy: Color get() = StrokeHover
}

/** 字号档位（Fluent ramp：caption 12 / body 14 / subtitle 16 / title 20 / display 28）。 */
object Type {
    // 行高按 Fluent 2 排版（Body 14/20、Caption 12/16、Subtitle 16/22、Title 20/28）：
    // 多行正文与说明文字靠它拉开行距；此前不带行高，密排的说明读起来糊成一片
    // display 档是 KPI 数字与总分（2 / 12 / 25）：等宽数字（tnum）让同一列里的数在刷新时不对不齐地跳——
    // 「1」与「8」在比例数字下宽度不同（ui-ux-pro-max 规则 number-tabular）。
    var display by mutableStateOf(TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary, fontFeatureSettings = "tnum"))
    var title by mutableStateOf(TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary))
    var section by mutableStateOf(TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary))
    var card by mutableStateOf(TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary))
    var body by mutableStateOf(TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = Palette.TextPrimary))
    var label by mutableStateOf(TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = Palette.TextSecondary))
    // 12sp 起（原 11sp）：ui-ux-pro-max 的规则集把「正文 < 12px」列为反模式——caption 级的小字
    // 再叠上第三级文字色，行高 14px 在高分屏上发虚。字号 +1、行高 +1，层级关系不变。
    var micro by mutableStateOf(TextStyle(fontSize = 12.sp, lineHeight = 15.sp, color = Palette.TextTertiary))
}

/**
 * 边框容器的类别——**只给判据用**：`EdgeAudit`（jvmTest，画布与外壳各页共用）在真实组件树上逐个文字找最近的
 * 边框容器，量它到边框的距离。外框 FRAME = 卡片 / 面板 / 画板 / 舞台 / 页面容器（≥ 24dp）；内框 INNER = 卡内带边框或
 * 底色的行 / 格子 / 信息盒、以及顶栏 / 侧栏 / 内容条这类「条」（≥ 12dp）；控件 CONTROL = 胶囊 / 标签 / 按钮 /
 * 输入框 / 导航项——自带描边或底色、字在形里居中，它的形就是它的留白，不计。
 * **没有描边底色的文字链接不算控件**：它是躺在卡片上的文字，照外框量（用户 2026-12-31 红框圈的正是这种链接贴着卡片底边）。
 * 新画一种带边框的容器时在这里挂一个类别——不挂就等于对这条纪律说「我没想清楚」，判据会把它报出来。
 * 留白档位的数值在 `canopy.ui.desktop`（`CANVAS_FRAME_INSET` / `CANVAS_INNER_INSET`），判据与画布布局共用同一处。
 */
enum class D4Edge { FRAME, INNER, CONTROL }

val D4EdgeKey = SemanticsPropertyKey<D4Edge>("D4Edge")

fun Modifier.d4Edge(edge: D4Edge): Modifier = semantics { this[D4EdgeKey] = edge }

/** 间距刻度 4/8/12/16/20/24（8 网格）。 */
object Space {
    val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val xl = 20.dp; val xxl = 24.dp
}

/** 圆角三档（Fluent：control 4 / card 8 / overlay 8）。 */
object Radius {
    var chip by mutableStateOf(4.dp)
    var control by mutableStateOf(4.dp)
    var card by mutableStateOf(8.dp)
    /** v0.4 面板圆角（加强圆角）：Fluent 14dp；换肤时由 Skins.apply 从皮肤派生。 */
    var panel by mutableStateOf(10.dp)
    /** v0.4 模态圆角（偏好窗口 / 对话框）：加强圆角后 Fluent 20dp。 */
    var overlay by mutableStateOf(16.dp)
    /** v0.4 胶囊控件圆角（内容条按钮 / 输入框）：加强圆角后 Fluent 12dp。 */
    var controlLg by mutableStateOf(12.dp)
    /** v0.4 小块圆角（头像 / 图标块 / 任务条 / 小按钮内元素）：加强圆角后 Fluent 8dp。 */
    var tile by mutableStateOf(8.dp)
}

/**
 * 动效令牌（对齐 macOS SwiftUI 的 DSMotion）：quick = 120ms easeOut，standard = 200ms easeInOut。
 *
 * 只保留两档：hover / press / 焦点环等即时反馈走 quick；sheet 与 agent transcript 自动滚动走 standard。
 * 2027-01-02 起桌面外壳的页面切换只做「新内容入场」（180ms easeOut 淡入 + 12dp 方向位移，图谱页因 WebView
 * 互操作节点保持瞬时；见 `canopy.ui.desktop.DesktopMotion`），偏好页签 / 里程碑详情 120ms 淡入；旧能力页、
 * 列表、disclosure、骨架仍不做自定义动画。所有一次性动效都经 [duration] 尊重减少动态效果。
 */
object Motion {
    const val quick = 120
    const val standard = 200

    /** 标准 easeOut：立即响应、收尾轻。 */
    val easeOut: Easing = CubicBezierEasing(0f, 0f, 0.58f, 1f)

    /** 标准 easeInOut：连续运动 / 模态出现。 */
    val easeInOut: Easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    /** 减少动态效果：颜色反馈仍即时发生，位移与过渡时长归零。 */
    var reducedMotion by mutableStateOf(false)

    /** 所有一次性动画的统一时长出口；设置页开关与启动配置共同驱动。 */
    fun duration(millis: Int): Int = if (reducedMotion) 0 else millis
}

// ── 皮肤/材质令牌（Skin.kt 定义 Skin 与 Skins；这里的取值辅助供页面与卡片统一走）──

/** 页面底的填充：带背景装饰的皮肤返回透明（让窗口层的装饰露出来），其余实色 BgBase。 */
fun pageFill(): Brush = if (Material.backdrop == BackdropKind.NONE) Brush.horizontalGradient(listOf(Palette.BgBase, Palette.BgBase)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))

/** 卡片表面：底 + 皮肤描边宽度（链上用于 .background(...) 之后的 .border(...)）。 */
fun cardBorder(): androidx.compose.foundation.BorderStroke =
    androidx.compose.foundation.BorderStroke(Material.borderWidth, Palette.Stroke)

/**
 * 提交构成序列色（12 类穷举、不取模；Fluent 暗底域）的**原始值**。界面读 [Composition12]：换肤时按皮肤保底
 * （Skins.apply）——这组粉彩是为暗底挑的，浅色皮肤上当归档与图例点几乎看不见；保底后对底与卡 ≥ 3:1
 * （非文字图形的 WCAG 1.4.11），暗色皮肤本来就达标、等于原值。
 */
val Composition12Base = listOf(
    Color(0xFF60CDFF), // accent blue
    Color(0xFFFF99A4), // red
    Color(0xFFFFB35C), // orange
    Color(0xFFB5A6FF), // purple
    Color(0xFF4DD0C4), // teal
    Color(0xFF9AA8FF), // indigo
    Color(0xFF6CCB5F), // green
    Color(0xFFFF9FD6), // pink
    Color(0xFFC99A6B), // brown
    Color(0xFFFFD24A), // yellow
    Color(0xFF4CD6E8), // cyan
    Color(0xFF9E9E9E), // gray
)

/** 当前皮肤的提交构成序列色（Compose 状态，换肤时 Skins.apply 重算）。 */
var Composition12 by mutableStateOf(Composition12Base)

// ── 渐变：只做安静分层（hero 纵向微渐变）与同语义深→亮 ──

/** hero 端点（安静 Fluent 头：分层底顶 → 底）。 */
fun heroStops(): List<Color> = listOf(Palette.HeroTop, Palette.HeroBottom)

/** hero 页头纵向微渐变（纯函数可单测）。 */
fun heroBrushDiagonal(): Brush = Brush.verticalGradient(heroStops())

/** 语义色内部深→亮（同语义 Alt，不拼第二种语义）。 */
fun semanticBrush(head: Color, alt: Color): Brush = Brush.linearGradient(listOf(head, alt))

fun shallowBrush(): Brush = semanticBrush(Palette.Shallow, Palette.ShallowAlt)
fun deepBrush(): Brush = semanticBrush(Palette.Deep, Palette.DeepAlt)
fun aiBrush(): Brush = semanticBrush(Palette.Ai, Palette.AccentAlt)
fun accentBrush(): Brush = semanticBrush(Palette.Accent, Palette.AccentAlt)

// ── Material 根主题（所有没显式配色的 Material 组件的唯一缺省来源）──
// 二次验证抓到：应用根上没包 MaterialTheme，Switch / 输入框描边 / 菜单等回落到 M3 默认**浅色**方案，
// 在暗色界面上突兀。暗色方案从上面的 Fluent 令牌派生，组件不内联色值。

/** Fluent 暗色方案（Material3 组件缺省配色的唯一来源）。 */
fun fluentColorScheme(): androidx.compose.material3.ColorScheme =
    androidx.compose.material3.darkColorScheme(
        primary = Palette.Accent, onPrimary = Palette.OnAccent,
        primaryContainer = Palette.Accent.copy(alpha = 0.16f), onPrimaryContainer = Palette.AccentText,
        inversePrimary = Palette.AccentAlt,
        secondary = Palette.Deep, onSecondary = readableOn(Palette.Deep),
        secondaryContainer = Palette.Deep.copy(alpha = 0.16f), onSecondaryContainer = Palette.DeepText,
        tertiary = Palette.Ai, onTertiary = readableOn(Palette.Ai),
        tertiaryContainer = Palette.Ai.copy(alpha = 0.16f), onTertiaryContainer = Palette.AiText,
        background = Palette.BgBase, onBackground = Palette.TextPrimary,
        surface = Palette.Card, onSurface = Palette.TextPrimary,
        surfaceVariant = Palette.CardHover, onSurfaceVariant = Palette.TextSecondary,
        surfaceTint = Color.Transparent,
        inverseSurface = Palette.TextPrimary, inverseOnSurface = Palette.BgBase,
        outline = Palette.StrokeHover, outlineVariant = Palette.Stroke,
        error = Palette.Red, onError = readableOn(Palette.Red),
        errorContainer = Palette.Red.copy(alpha = 0.16f), onErrorContainer = Palette.RedText,
        surfaceBright = Palette.CardHover, surfaceDim = Palette.BgBase,
        surfaceContainerLowest = Palette.Sidebar, surfaceContainerLow = Palette.BgBase,
        surfaceContainer = Palette.Card, surfaceContainerHigh = Palette.CardHover,
        surfaceContainerHighest = Palette.CardHover,
    )

/** Fluent 圆角档映射到 Material 形状档。 */
val FluentShapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip),
    small = androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(Radius.control),
    large = androidx.compose.foundation.shape.RoundedCornerShape(Radius.card),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(Radius.card),
)

/**
 * Fluent 字阶映射到 Material 字体档（与 Type 的字号一致）。**不带颜色**——这是刻意的：
 * 全应用用的是 Material3 的 `Text`，它的取色顺序是「显式参数 → 样式里的颜色 → 容器给的内容色」。
 * 这里原先每档都写了 `color = Palette.TextPrimary`：实心按钮给的 contentColor 永远轮不到，主按钮上是
 * 白字压亮蓝（Fluent 实拍 1.7:1）；而且这个对象是启动时建一次的常量，颜色冻在默认皮肤的白字上，
 * 浅色皮肤里按钮的字也是白的（Aqua 实拍：白字压白底 1.1:1）。
 * 文字颜色只从两处来：界面自己传的 `Type.*`（换肤时重算），或容器的 `LocalContentColor`。
 */
val FluentTypography = androidx.compose.material3.Typography(
    labelSmall = androidx.compose.ui.text.TextStyle(fontSize = 11.sp),
    labelMedium = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
    labelLarge = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
    bodySmall = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
    bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
    bodyLarge = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
    titleMedium = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
)

/** Fluent 开关配色（开 = accent 轨 + 近黑钮；关 = hairline 轨）。 */
@androidx.compose.runtime.Composable
fun fluentSwitchColors() = androidx.compose.material3.SwitchDefaults.colors(
    checkedTrackColor = Palette.Accent,
    checkedThumbColor = Palette.OnAccent,
    checkedBorderColor = Color.Transparent,
    uncheckedTrackColor = Palette.StrokeHover,
    uncheckedThumbColor = Palette.TextSecondary,
    uncheckedBorderColor = Color.Transparent,
)

/** Fluent 文本框配色（hairline 描边，聚焦 accent）。 */
@androidx.compose.runtime.Composable
fun fluentTextFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.AccentText,
    unfocusedBorderColor = Palette.StrokeHover,
    errorBorderColor = Palette.RedText,
    focusedLabelColor = Palette.AccentText,
    unfocusedLabelColor = Palette.TextSecondary,
    cursorColor = Palette.AccentText,
    focusedTextColor = Palette.TextPrimary,
    unfocusedTextColor = Palette.TextPrimary,
    focusedPlaceholderColor = Palette.TextTertiary,
    unfocusedPlaceholderColor = Palette.TextTertiary,
)

/** 悬停提示（mac .help 的对位）：把口径/帮助文案挂在控件上，不占版面。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@androidx.compose.runtime.Composable
fun HelpTooltip(text: String, content: @androidx.compose.runtime.Composable () -> Unit) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            // PlainTooltip / RichTooltip 是 TooltipBoxScope 的成员（material3 1.3）
            PlainTooltip(containerColor = Palette.PopoverRaised, contentColor = Palette.TextPrimary) {
                androidx.compose.material3.Text(text, style = Type.label)
            }
        },
        state = androidx.compose.material3.rememberTooltipState(),
        content = { content() },
    )
}

// ── 通用姿态原语（loading / keyboardFocus / hover / truncation / badge）──
//
// 【为什么有一节】三个区域（仪表盘 / 置信度 / 图谱）接线时要的是同一批「姿态」：
// 加载占位、键盘焦点环、可点容器悬停抬升、截断文本、徽章形状。姿态是皮肤的「形」而非「色」：
// 这里只定形状与动效，配色全从 Palette / Material 令牌读，任何调用点重造一遍都会在某张浅色皮肤上破。

/**
 * 骨架底（loading 姿态的公共画法）：macOS 基准没有骨架微光，这里只保留静态占位色，
 * 避免无限循环动画持续占用主线程，也让加载状态在减少动态效果下保持一致。
 */
@Composable
private fun Modifier.skeletonSurface(shape: Shape): Modifier =
    clip(shape).background(Palette.CardHover)

/** 指针按下之后多久内落上的焦点算「鼠标取焦」（focus-visible 语义：按下与取焦同窗即指针会话）。 */
private const val PointerFocusWindowMillis = 500L

/**
 * 单行文字占位（loading 姿态）。圆角走 Radius.chip 令牌——粗野皮肤 radius=0 时骨架自然变方块，
 * 占位件跟着皮肤走。[width] 缺省（null）铺满 [modifier] 给出的宽度，给 Dp 就是定宽短行。
 * （宽度用可空不用 Dp.Unspecified：Unspecified 的值是 NaN，而 Dp.equals 走浮点比较，
 * NaN != NaN，哨兵相等判断在它身上不成立。）
 */
@Composable
fun SkeletonLine(
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp = 12.dp,
) {
    Box(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .height(height)
            .skeletonSurface(RoundedCornerShape(Radius.chip)),
    )
}

/** 卡片 / 横幅占位（loading 姿态）：整块圆角 Radius.card 占位，替换转圈或干等的空档。 */
@Composable
fun SkeletonCard(
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
) {
    Box(modifier.height(height).skeletonSurface(RoundedCornerShape(Radius.card)))
}

/**
 * 键盘焦点环（keyboardFocus 姿态）：accent 色 outline 环，2dp 描边外扩 1dp 画在界外
 * （drawBehind 叠加，不挤动布局）。只在**键盘**焦点出现——focus-visible 语义：
 * 指针按下后半秒内落上的焦点视为鼠标取焦，整段会话抑制环；焦点离开即复位，
 * 下一段 Tab 导航不受牵连。链上挂在 clickable / focusable 的**上游**：
 * 环要画在底色之外（下游 clip/背景盖不到界外的环），且要先于它们看到按下事件。
 * 本修饰符不制造焦点：可点容器用 clickable 自带的焦点节点，纯展示容器自己另挂 focusable()。
 */
fun Modifier.focusRing(
    enabled: Boolean = true,
    color: Color = Palette.AccentText,
    radius: Dp = Radius.control,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    var pointerSession by remember { mutableStateOf(false) }
    var lastPointerDownAt by remember { mutableStateOf(0L) }
    val ringAlpha by animateFloatAsState(
        if (enabled && focused && !pointerSession) 1f else 0f,
        tween(Motion.duration(Motion.quick), easing = Motion.easeOut),
        label = "focusRingAlpha",
    )
    onFocusEvent { state ->
        // ⚠ 只认**自身**焦点（isFocused），不含后代：容器挂环 + 行内控件挂环时（仪表盘卡与它的
        // detail chip、里程碑行与它的 ActionText），Tab 到内层若用 hasFocus 会出现整卡环与
        // 控件环两道同亮——焦点环的语义是「环在 Tab 落到的那一个元素上」。
        if (state.isFocused && !focused) {
            // 焦点刚落上：看它是不是指针按出来的（按下与取焦同在半秒内 → 鼠标会话，压环）
            pointerSession = System.currentTimeMillis() - lastPointerDownAt <= PointerFocusWindowMillis
        }
        if (!state.isFocused) pointerSession = false // 会话结束复位，别把下一段键盘导航也压掉
        focused = state.isFocused
    }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    // 只旁听按下、不消费：clickable / focusable 的手势照常工作
                    awaitFirstDown(requireUnconsumed = false)
                    lastPointerDownAt = System.currentTimeMillis()
                }
            }
        }
        .drawBehind {
            if (ringAlpha > 0.01f) {
                val strokeW = 2.dp.toPx()
                val gap = 1.dp.toPx()
                drawRoundRect(
                    color = color.copy(alpha = ringAlpha),
                    topLeft = Offset(-gap, -gap),
                    size = Size(size.width + gap * 2, size.height + gap * 2),
                    cornerRadius = CornerRadius(radius.toPx() + gap, radius.toPx() + gap),
                    style = Stroke(width = strokeW),
                )
            }
        }
}

/**
 * 截断文本（truncation 姿态）：ellipsis 截断；**真截到**（hasVisualOverflow）才包 [HelpTooltip]
 * 悬停给全文（语义 title）。没截断不包 tooltip——满屏悬停提示比截断本身更吵。
 * Row 里要 weight(1f) 的调用点：weight 是 RowScope 修饰符，外包一层 Box(Modifier.weight(1f))
 * 再把本组件放进去。
 */
@Composable
fun TruncatedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.label,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
) {
    var overflowed by remember(text) { mutableStateOf(false) }
    val line: @Composable () -> Unit = {
        Text(
            text,
            modifier = modifier,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { overflowed = it.hasVisualOverflow },
        )
    }
    if (overflowed) HelpTooltip(text) { line() } else line()
}

/**
 * 徽章 / 胶囊 / 碎片姿态令牌（badge / pill / chip）：形状与内边距**成对**取，不许各用各的——
 * 现状三套并存（DashboardView.Pill h8/v2、Buttons badge h5/v1、ChoicePill h12/v6、
 * detail.enter chip h8/v3），各差一点又都差一点。收敛成两档：
 *   · pill：999dp 全圆 + h8/v2（状态徽章一类，DashboardView.Pill 一族）；
 *   · chip：Radius.control（跟皮肤圆角）+ h12/v6（可点选胶囊一类，ChoicePill 一族）。
 * 用法：`Modifier.clip(Badge.pillShape).background(...).padding(horizontal = Badge.pillPadH, vertical = Badge.pillPadV)`。
 */
object Badge {
    /** pill 形状：全圆胶囊（姿态常量，不随皮肤变；状态徽章在所有皮肤里都是胶囊）。 */
    val pillShape = RoundedCornerShape(999.dp)
    val pillPadH = 8.dp
    val pillPadV = 2.dp

    /** chip 形状：控制圆角——get() 每次读令牌，换肤即换形；val 初始化会把它冻在启动时的皮肤上。 */
    val chipShape: RoundedCornerShape get() = RoundedCornerShape(Radius.control)
    val chipPadH = 12.dp
    val chipPadV = 6.dp
}

// ── 滚动条（Fluent：细、贴右缘、静止低对比、hover 提亮）──
//
// 【为什么要有滚动条】原来所有可滚动区都是「裸滚」：内容超出视口时界面上没有任何提示，
// 用户不知道下面还有东西，也不知道自己在长页面的什么位置。Compose Desktop 的滚动条
// 需要显式挂——这里给两套容器把它收进来，页面代码只换一个函数名。

/** 滚动条样式。 */
@Composable
private fun scrollbarLook() = ScrollbarStyle(
    minimalHeight = 24.dp,
    thickness = 6.dp,
    shape = RoundedCornerShape(3.dp),
    hoverDurationMillis = Motion.duration(Motion.quick),
    unhoverColor = Palette.Stroke,
    hoverColor = Palette.StrokeHover,
)

/**
 * 带滚动条的纵向滚动列。[modifier] 给外层容器（weight / fillMaxSize 这类），
 * [contentPadding] 是内容内边距（滚动条贴在内容区的最右缘，不被内边距挤进来）。
 */
@Composable
fun ScrollColumn(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberScrollState()
    Box(modifier) {
        Column(
            Modifier.fillMaxSize().verticalScroll(state).padding(contentPadding),
            verticalArrangement = verticalArrangement,
            content = content,
        )
        VerticalScrollbar(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            adapter = rememberScrollbarAdapter(state),
            style = scrollbarLook(),
        )
    }
}

/** 带滚动条的 LazyColumn（语义同 [ScrollColumn]；list 的内容用 LazyListScope 发条目）。 */
@Composable
fun ScrollLazyColumn(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    Box(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        VerticalScrollbar(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            adapter = rememberScrollbarAdapter(state),
            style = scrollbarLook(),
        )
    }
}
