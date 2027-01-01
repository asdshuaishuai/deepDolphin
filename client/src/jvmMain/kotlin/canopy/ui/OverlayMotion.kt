// OverlayMotion.kt —— 场景内弹层的入场动画：命令面板 / 偏好共用一处。
//
// 【为什么要有它】两处弹层原先各写一套：命令面板根本没有入场（硬蹦出来），偏好是淡入 + 缩放。2026-01-02 逐帧量过
// （ffmpeg 60fps 抓窗）：偏好的 260ms 淡入在**首开**时一帧不剩——首帧把模态真画出来之前（字形、渲染管线都是冷的，
// 约 150–270ms），动画时钟已经走完，用户看到的是「遮罩先出、隔半秒模态硬蹦出来」；缩放还让每一帧都把整块模态按新
// 比例重新光栅化（只淡入能出 9 帧，带缩放只出 5–6 帧）。
//
// 现在的节奏（Fluent 的内容对话框 / 浮出层就是这个节奏）：
//   ① 首帧以近乎透明的 alpha **真画一遍**——字形与管线在这一帧里预热，肉眼不可见；
//   ② 等这一帧上屏（两次 withFrameNanos）；
//   ③ 再淡入 + 上浮 8dp（平移只是图层偏移，不重光栅化）。
// 没有这一步时首开永远是硬蹦，之后的开合才平滑——而用户对「卡顿」的印象正是首开给的。

package canopy.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collect
import java.io.File

/** 预热帧的 alpha：必须大于 0 Compose 才会真画（0 会整层跳过）；取 8 位 alpha 的最小一档（1/255），肉眼不可见。 */
internal const val OVERLAY_WARM_ALPHA = 1f / 255f

/** 入场上浮的距离（dp）：Fluent 浮出层的 8px 滑入距离。 */
internal const val OVERLAY_RISE_DP = 8

/** 入场时长（ms）；经 [Motion.duration] 尊重减少动效。 */
internal const val OVERLAY_APPEAR_MS = 260

/**
 * 弹层入场进度 0..1。`progress <= [OVERLAY_WARM_ALPHA]` 的那一帧是预热帧（画面上什么都没有）。
 * [warmUp]：内容重、首帧贵的弹层（偏好模态、命令面板）传 true；减少动效时直接给 1。
 */
/**
 * 入场帧节奏探针（只诊断用）：设了 `CANOPY_FRAME_TRACE=<文件>` 就把进度每次变化的纳秒时间戳与值追加进去，
 * 不设一行都不写。为什么要它：弹层动画「卡不卡」有两个可能的来源——应用没按时出帧，还是出了帧没按时上屏
 * （窗口合成器 / 截屏工具）；只有应用自己的帧时间戳能把两者分开。
 */
internal object OverlayFrameTrace {
    private val out: java.io.PrintWriter? = System.getenv("CANOPY_FRAME_TRACE")?.takeIf { it.isNotBlank() }?.let { path ->
        runCatching { java.io.PrintWriter(java.io.FileOutputStream(File(path), true).bufferedWriter(), false) }.getOrNull()
    }
    fun log(what: String, nanos: Long = System.nanoTime()) {
        out?.println("$nanos\t$what"); out?.flush()
    }
}

@Composable
fun overlayAppear(warmUp: Boolean): State<Float> {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(appear) {
        snapshotFlow { appear.value }.collect { v -> OverlayFrameTrace.log("appear=$v") }
    }
    LaunchedEffect(Unit) {
        OverlayFrameTrace.log("start warmUp=$warmUp reduced=${Motion.reducedMotion}")
        if (Motion.reducedMotion) {
            appear.snapTo(1f)
            return@LaunchedEffect
        }
        if (warmUp) {
            appear.snapTo(OVERLAY_WARM_ALPHA)
            // 第一拍：预热帧画完上屏；第二拍：确认合成器没有积压。此后每一帧都是热的。
            withFrameNanos { }
            withFrameNanos { }
        }
        appear.snapTo(0f)
        OverlayFrameTrace.log("animate begin")
        appear.animateTo(1f, tween(Motion.duration(OVERLAY_APPEAR_MS), easing = Motion.easeOut))
        OverlayFrameTrace.log("animate end")
    }
    return appear.asState()
}

/** 入场期间的图层属性：淡入 + 上浮（不触发布局、不重光栅化）。进度到 1 后平移为 0。 */
fun Modifier.overlayAppearLayer(progress: State<Float>): Modifier = graphicsLayer {
    val p = progress.value
    alpha = p
    translationY = (1f - p) * OVERLAY_RISE_DP.dp.toPx()
}
