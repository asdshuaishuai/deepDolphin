// DesktopMotion.kt —— 桌面外壳的跳转与内容切换动效：页面级「新内容淡入 + 方向位移」与局部淡入上浮。
//
// 【为什么有它】2026-12-17 macOS 对齐批把页面 / Tab 的结构动画全关掉了（见 MotionTest / PLAN）；2027-01-02 用户
// 要求把「跳转和一些细节尺寸」做细节优化。折中是只做**新内容入场**，不做旧内容退场、不做交叉淡入：
//   · 不做双组合 / AnimatedContent：图谱页的 WebView 是 Swing 互操作节点，双组合会双建浏览器，且 graphicsLayer
//     变换过不了 AWT 子组件（图谱页因此保持瞬时切换，延续 2026-12-17 记下的边界）；
//   · 只动图层属性（alpha + translation）：平移是图层偏移，不逐帧重排、不重光栅化；进度只在 graphicsLayer 块里读，
//     逐帧不触发整页重组；
//   · 方向按侧栏顺序定：综合预览(0) → 里程碑(1) → 仓库画布(2) → 图谱(3)。前进时新页从右侧滑入（初移 +12dp），
//     后退从左侧滑入（初移 -12dp）；同级切换（仓库甲 → 仓库乙、代码图谱 ↔ 架构图）只淡入不平移；
//   · 首次组合不做动画（冷启动第一屏不该先空一下）；Motion.reducedMotion 下直接落终态。
//
// 局部内容（偏好页签、里程碑详情）复用 ContentFadeEnter：120ms easeOut 淡入 + 4dp 上浮，key 变化才播。

package canopy.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import canopy.ui.GraphKind
import canopy.ui.Motion

/** 页面层级（数值 = 侧栏 / 导航顺序，决定入场位移方向）。 */
internal enum class DeskPage(val rank: Int) {
    OVERVIEW(0),
    MILESTONES(1),
    CANVAS(2),
    GRAPH(3),
}

/**
 * 内容区当前页面的身份：页面层级 + 同级细节（选中的仓库 / 图谱种类）。
 * 同级细节不同 → 触发淡入但不平移。
 */
internal data class DeskPageKey(val page: DeskPage, val detail: String? = null)

/**
 * 从壳状态推出页面身份（纯函数，判据见 DesktopMotionTest）。分支顺序与 DesktopV4App 内容区一致：
 * 图谱（有图谱种类且有仓库）优先；其次 section；其余落仓库画布。
 */
internal fun deskPageKey(section: DeskSection, graphKind: GraphKind?, selectedRepo: String?): DeskPageKey {
    if (graphKind != null && selectedRepo != null) return DeskPageKey(DeskPage.GRAPH, "${graphKind.name}:$selectedRepo")
    return when (section) {
        DeskSection.OVERVIEW -> DeskPageKey(DeskPage.OVERVIEW)
        DeskSection.MILESTONES -> DeskPageKey(DeskPage.MILESTONES)
        DeskSection.CANVAS -> DeskPageKey(DeskPage.CANVAS, selectedRepo.orEmpty())
    }
}

/**
 * 新页入场的水平初移方向：+1 = 从右滑入（前进），-1 = 从左滑入（后退），0 = 只淡入（同级 / 同页）。
 * 用 compareTo 而不是差值：只要方向，距离恒为一个 [DESK_PAGE_ENTER_SHIFT]。
 */
internal fun deskPageShift(from: DeskPageKey, to: DeskPageKey): Int {
    if (from == to) return 0
    return to.page.rank.compareTo(from.page.rank)
}

/**
 * 哪些页面允许做入场位移。图谱页不含在内：WebView 是 AWT 互操作节点，Compose 的图层变换不会作用到它，
 * 平移上半页文字、下半页 WebView 不动还会错位；双组合交叉淡入更会双建浏览器。维持瞬时切换。
 */
internal fun deskPageEntersWithMotion(to: DeskPageKey): Boolean = to.page != DeskPage.GRAPH

/** 页面入场时长（ms）：短于 Modal 的 260ms，只够看清「从哪边来」。 */
internal const val DESK_PAGE_ENTER_MS = 180

/** 页面入场水平位移（dp）：小位移，方向信息为主。 */
internal val DESK_PAGE_ENTER_SHIFT = 12.dp

/** 页面入场状态的只读视图（供 [DeskPageEnter] 绘制、供判据量节奏）。 */
internal data class DeskPageEnterState(
    val progress: State<Float>,
    val shift: Int,
    val animate: Boolean,
)

/**
 * 页面切换的入场进度（0..1，单调到 1）。首帧 / 减少动效 / 图谱页直接给 1；只有「换到另一个可动页面」才从 0 起步。
 * 进度用 Animatable 承载、包成 State 交给 graphicsLayer 在绘制期读：逐帧不重组页面内容。
 */
@Composable
internal fun rememberDeskPageEnter(key: DeskPageKey): DeskPageEnterState {
    val previous = remember { mutableStateOf<DeskPageKey?>(null) }
    val from = previous.value
    val changed = from != null && from != key
    val animate = changed && !Motion.reducedMotion && deskPageEntersWithMotion(key)
    // 以 key 为 remember 键：切换页面时同步建出新的进度值（首帧就是 0，不会先闪一帧 alpha=1 的旧状态）
    val shift = remember(key) { if (changed && from != null) deskPageShift(from, key) else 0 }
    val anim = remember(key) { Animatable(if (animate) 0f else 1f) }
    val progress = remember(key) { anim.asState() }
    LaunchedEffect(key) {
        previous.value = key
        if (animate) {
            anim.animateTo(1f, tween(Motion.duration(DESK_PAGE_ENTER_MS), easing = Motion.easeOut))
        }
    }
    return remember(key) { DeskPageEnterState(progress = progress, shift = shift, animate = animate) }
}

/** 页面容器：给 `when` 里的整页内容套一层入场图层（alpha + 水平平移，绘制期读进度）。 */
@Composable
internal fun DeskPageEnter(key: DeskPageKey, content: @Composable () -> Unit) {
    val enter = rememberDeskPageEnter(key)
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val p = enter.progress.value
            alpha = p
            translationX = (1f - p) * DESK_PAGE_ENTER_SHIFT.toPx() * enter.shift
            clip = true
        },
    ) { content() }
}

/**
 * 局部内容切换（偏好页签 / 里程碑详情）的入场进度：key 变化时从 0 淡入到 1（120ms easeOut）；
 * 首次组合、减少动效直接到位。进度在绘制期读（见 [ContentFadeEnter]）。
 */
@Composable
internal fun rememberContentFadeEnter(key: Any): State<Float> {
    val previous = remember { mutableStateOf<Any?>(null) }
    val from = previous.value
    val animate = from != null && from != key && !Motion.reducedMotion
    val anim = remember(key) { Animatable(if (animate) 0f else 1f) }
    val progress = remember(key) { anim.asState() }
    LaunchedEffect(key) {
        previous.value = key
        if (animate) anim.animateTo(1f, tween(Motion.duration(Motion.quick), easing = Motion.easeOut))
    }
    return progress
}

/** 局部内容切换外壳：给内容套一层淡入 + 4dp 上浮的入场图层（不重排、不重光栅化）。 */
@Composable
internal fun ContentFadeEnter(
    key: Any,
    modifier: Modifier = Modifier,
    rise: Dp = 4.dp,
    content: @Composable () -> Unit,
) {
    val progress = rememberContentFadeEnter(key)
    Box(
        modifier.graphicsLayer {
            val p = progress.value
            alpha = p
            translationY = (1f - p) * rise.toPx()
        },
    ) { content() }
}
