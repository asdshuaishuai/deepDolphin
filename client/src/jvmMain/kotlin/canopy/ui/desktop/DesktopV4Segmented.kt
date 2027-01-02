// DesktopV4Segmented.kt —— 外壳的分段筛选控件（综合预览的时间跨度 / 里程碑状态桶共用一处）。
//
// 【为什么收成一处】两页原先各写一份（SpanTabs / MilestoneBuckets）：尺寸都是 26dp 页签 + 2dp 内边距、圆角
// controlLg / tile，但一边底色动画、一边瞬时切换，改一处漏另一处。现在尺寸与反馈只在这里定义：
//   · 容器高 30 = 页签 26 + 上下 2；页签左右 8、圆角 tile；
//   · 选中 / 悬停底色走 animateTone + toneFill（120ms easeOut，只在绘制期读色，逐帧不重组）；
//   · 可选计数跟在标签后 4dp（里程碑桶的条数），颜色随选中态走 AccentText / TextTertiary。

package canopy.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import canopy.ui.D4Edge
import canopy.ui.d4Edge
import canopy.ui.Material
import canopy.ui.Palette
import canopy.ui.Radius
import canopy.ui.Space
import canopy.ui.Type
import canopy.ui.animateTone
import canopy.ui.toneFill

/** 分段控件的一个选项；[count] 为 null 时不画计数。 */
internal data class SegmentOption(val id: String, val label: String, val count: Int? = null)

/** 分段控件尺寸（外壳共享，判据见 DesktopV4Test.designDraftDimensionsStayPinned 的延伸检查）。 */
internal object SegmentDims {
    const val TabHeight = 26
    const val BarHeight = 30
    const val BarPadding = 2
}

@Composable
internal fun D4Segmented(
    options: List<SegmentOption>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 分段筛选是控件（带描边的切换条）：里面的页签盒各自也是控件
    Row(
        modifier.d4Edge(D4Edge.CONTROL).testTag("d4-segmented").height(SegmentDims.BarHeight.dp)
            .clip(RoundedCornerShape(Radius.controlLg)).background(Palette.Panel)
            .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.controlLg))
            .padding(SegmentDims.BarPadding.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isSelected = option.id == selected
            val interaction = remember(option.id) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg = animateTone(
                when {
                    isSelected -> Palette.RowSurface
                    hovered -> Palette.CardHover
                    else -> Color.Transparent
                },
                label = "segmentBg",
            )
            Row(
                Modifier.d4Edge(D4Edge.CONTROL).testTag("d4-segment-${option.id}").height(SegmentDims.TabHeight.dp)
                    .toneFill(bg, Radius.tile)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) { onSelect(option.id) }
                    .padding(horizontal = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
            ) {
                Text(
                    option.label,
                    style = Type.label.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (isSelected) Palette.TextPrimary else Palette.TextSecondary,
                    maxLines = 1,
                )
                if (option.count != null) {
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        "${option.count}",
                        style = Type.label.copy(fontWeight = FontWeight.Medium),
                        color = if (isSelected) Palette.AccentText else Palette.TextTertiary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
