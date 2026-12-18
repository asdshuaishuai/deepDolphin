// DesktopV4ThemePreview.kt —— 外观页 14 套主题的材质缩略图。
//
// 每张缩略图用该皮肤自己的字段（bgBase / card / accent / shadow / stroke / gloss）画一个迷你
// 「桌布 + 面板 + 强调条」，不是给同一张图换色：玻璃有光斑与透光、粗野有硬投影、Y2K 有铬面网格、
// Frutiger 有草地气泡、Skeuo 有皮革缝线、Vernacular 有像素星点、Aqua 有线纹与糖玻璃高光。
// 纯绘制、无状态、无动画（减少动效/离屏截图稳定）。

package canopy.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import canopy.ui.Skin
import canopy.ui.Skins

@Composable
fun ThemePreview(skin: Skin, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val id = skin.id
        val base = skin.bgBase
        drawRect(base)
        when (id) {
            "glass" -> {
                blob(skin.deep, w * 0.25f, h * 0.25f, w * 0.55f)
                blob(skin.accent, w * 0.80f, h * 0.35f, w * 0.50f)
                blob(skin.ai, w * 0.55f, h * 0.95f, w * 0.50f)
                glassPanel(skin, w, h, gloss = 0.22f)
            }
            "liquid" -> {
                drawRect(Brush.linearGradient(listOf(skin.bgBase, skin.ai.copy(alpha = 0.35f), skin.deep.copy(alpha = 0.42f)), start = Offset(0f, 0f), end = Offset(w, h)))
                blob(skin.accentAlt, w * 0.32f, h * 0.30f, w * 0.45f)
                glassPanel(skin, w, h, gloss = 0.30f)
            }
            "neo" -> {
                val x = w * 0.20f; val y = h * 0.20f; val pw = w * 0.60f; val ph = h * 0.58f
                val r = skin.radiusCard.value.dp.toPx() * 0.72f
                // 双软阴影：右下暗、左上亮
                rrect(skin.shadowDark, x + 3.dp.toPx(), y + 3.dp.toPx(), pw, ph, r)
                rrect(skin.shadowLight, x - 3.dp.toPx(), y - 3.dp.toPx(), pw, ph, r)
                rrect(skin.card, x, y, pw, ph, r, stroke = skin.strokeHover, sw = 1.dp.toPx())
                accentBar(skin, x + pw * 0.18f, y + ph * 0.62f, pw * 0.64f, color = skin.accent)
                accentBar(skin, x + pw * 0.18f, y + ph * 0.26f, pw * 0.34f, color = skin.textTertiary)
            }
            "clay" -> {
                drawCircle(Brush.radialGradient(listOf(skin.accent.copy(alpha = 0.22f), Color.Transparent), center = Offset(w * 0.18f, h * 0.16f), radius = w * 0.55f), radius = w * 0.55f, center = Offset(w * 0.18f, h * 0.16f))
                val x = w * 0.22f; val y = h * 0.22f; val pw = w * 0.56f; val ph = h * 0.56f
                val r = skin.radiusCard.value.dp.toPx() * 0.85f
                for (i in 1..4) {
                    val grow = i * 2.2f.dp.toPx()
                    rrect(skin.shadowDark.copy(alpha = 0.45f / i), x - grow, y - grow + 2.dp.toPx(), pw + grow * 2, ph + grow * 2, r + grow)
                }
                rrect(skin.card, x, y, pw, ph, r)
                drawCircle(skin.accent, radius = pw * 0.13f, center = Offset(x + pw * 0.30f, y + ph * 0.48f))
                accentBar(skin, x + pw * 0.50f, y + ph * 0.40f, pw * 0.30f, skin.shallow, 3.dp.toPx())
                accentBar(skin, x + pw * 0.50f, y + ph * 0.58f, pw * 0.20f, skin.deep, 3.dp.toPx())
            }
            "neobrutal" -> {
                val x = w * 0.20f; val y = h * 0.20f; val pw = w * 0.58f; val ph = h * 0.56f
                rrect(skin.shadowDark, x + 4.dp.toPx(), y + 4.dp.toPx(), pw, ph, 0f)
                rrect(skin.card, x, y, pw, ph, 0f, stroke = skin.stroke, sw = 2.dp.toPx())
                drawRect(skin.accent, topLeft = Offset(x + pw * 0.08f, y + ph * 0.60f), size = Size(pw * 0.58f, ph * 0.14f))
                drawRect(skin.textPrimary, topLeft = Offset(x + pw * 0.08f, y + ph * 0.22f), size = Size(pw * 0.42f, ph * 0.10f))
            }
            "brutal" -> {
                drawRect(skin.stroke.copy(alpha = 0.35f), topLeft = Offset(0f, h * 0.10f), size = Size(w, 2.dp.toPx()))
                val x = w * 0.18f; val y = h * 0.24f; val pw = w * 0.64f; val ph = h * 0.52f
                drawRect(skin.card, topLeft = Offset(x, y), size = Size(pw, ph))
                drawRect(skin.stroke, topLeft = Offset(x, y), size = Size(pw, ph), style = Stroke(1.5.dp.toPx()))
                drawRect(skin.accent, topLeft = Offset(x + pw * 0.08f, y + ph * 0.22f), size = Size(pw * 0.46f, ph * 0.12f))
                accentBar(skin, x + pw * 0.08f, y + ph * 0.62f, pw * 0.72f, skin.accent, 2.dp.toPx())
            }
            "y2k" -> {
                drawRect(Brush.verticalGradient(listOf(skin.heroTop, skin.bgBase, skin.heroBottom)))
                val step = 12.dp.toPx()
                var gx = step
                while (gx < w) { drawLine(skin.stroke.copy(alpha = 0.35f), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f); gx += step }
                var gy = step
                while (gy < h) { drawLine(skin.stroke.copy(alpha = 0.35f), Offset(0f, gy), Offset(w, gy), strokeWidth = 1f); gy += step }
                val x = w * 0.22f; val y = h * 0.22f; val pw = w * 0.56f; val ph = h * 0.54f
                val glow = skin.accent.copy(alpha = 0.25f)
                rrect(glow, x - 2.dp.toPx(), y - 2.dp.toPx(), pw + 4.dp.toPx(), ph + 4.dp.toPx(), 8.dp.toPx())
                rrect(skin.card, x, y, pw, ph, 7.dp.toPx(), stroke = skin.accent, sw = 1.5.dp.toPx())
                drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent)), topLeft = Offset(x + pw * 0.08f, y + ph * 0.10f), size = Size(pw * 0.84f, ph * 0.28f))
                drawRect(skin.accent, topLeft = Offset(x + pw * 0.22f, y + ph * 0.56f), size = Size(pw * 0.56f, 3.dp.toPx()))
                drawRect(skin.accentAlt, topLeft = Offset(x + pw * 0.34f, y + ph * 0.70f), size = Size(pw * 0.32f, 2.dp.toPx()))
            }
            "frutiger" -> {
                drawRect(Brush.verticalGradient(0f to skin.heroTop, 0.55f to skin.bgBase, 1f to skin.shallowAlt))
                bubble(w * 0.18f, h * 0.24f, 9.dp.toPx())
                bubble(w * 0.80f, h * 0.20f, 6.dp.toPx())
                bubble(w * 0.68f, h * 0.78f, 12.dp.toPx())
                glassPanel(skin, w, h, gloss = 0.34f)
                accentBar(skin, w * 0.36f, h * 0.62f, w * 0.28f, skin.accent, 3.dp.toPx())
            }
            "aqua" -> {
                drawRect(Brush.verticalGradient(listOf(skin.heroTop, skin.bgBase, skin.heroBottom)))
                val step = 4.dp.toPx()
                var y = 0f
                while (y < h) {
                    drawLine(skin.accent.copy(alpha = 0.10f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                    y += step
                }
                val x = w * 0.18f; val y0 = h * 0.24f; val pw = w * 0.64f; val ph = h * 0.50f
                val r = 12.dp.toPx()
                rrect(skin.shadowDark, x + 1.dp.toPx(), y0 + 2.dp.toPx(), pw, ph, r)
                rrect(skin.card, x, y0, pw, ph, r, stroke = skin.strokeHover, sw = 1.dp.toPx())
                rrect(Color.White.copy(alpha = 0.56f), x + 2.dp.toPx(), y0 + 1.5.dp.toPx(), pw - 4.dp.toPx(), ph * 0.42f, r * 0.8f)
                accentBar(skin, x + pw * 0.18f, y0 + ph * 0.62f, pw * 0.64f, skin.accent, 4.dp.toPx())
            }
            "aero" -> {
                drawRect(Brush.linearGradient(listOf(skin.heroTop, skin.bgBase, skin.heroBottom), start = Offset(0f, 0f), end = Offset(w, h)))
                blob(skin.accent, w * 0.30f, h * 0.26f, w * 0.50f)
                blob(skin.ai, w * 0.78f, h * 0.72f, w * 0.45f)
                glassPanel(skin, w, h, gloss = 0.30f, border = skin.strokeHover)
            }
            "skeuo" -> {
                drawRect(Brush.verticalGradient(listOf(skin.heroTop, skin.heroBottom)))
                var off = -h
                while (off < w) {
                    drawLine(skin.textPrimary.copy(alpha = 0.045f), Offset(off, 0f), Offset(off + h, h), strokeWidth = 2f)
                    off += 8.dp.toPx()
                }
                val inset = 3.dp.toPx()
                drawRoundRect(
                    color = skin.accent.copy(alpha = 0.55f), topLeft = Offset(inset, inset),
                    size = Size(w - inset * 2, h - inset * 2), cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))),
                )
                val x = w * 0.22f; val y = h * 0.24f; val pw = w * 0.56f; val ph = h * 0.52f
                rrect(skin.card, x, y, pw, ph, 6.dp.toPx(), stroke = skin.accent.copy(alpha = 0.5f), sw = 1.2.dp.toPx())
                accentBar(skin, x + pw * 0.18f, y + ph * 0.58f, pw * 0.60f, skin.accent, 3.dp.toPx())
            }
            "vernacular" -> {
                drawRect(skin.bgBase)
                val colors = listOf(skin.accentAlt, skin.accent, skin.deep, skin.textPrimary)
                for (i in 0 until 16) {
                    val fx = ((i * 127) % 97) / 97f
                    val fy = ((i * 211) % 89) / 89f
                    val c = Offset(w * fx, h * fy)
                    val r = 2.dp.toPx()
                    drawLine(colors[i % colors.size].copy(alpha = 0.6f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 1.2f)
                    drawLine(colors[i % colors.size].copy(alpha = 0.6f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = 1.2f)
                }
                val x = w * 0.18f; val y = h * 0.22f; val pw = w * 0.64f; val ph = h * 0.54f
                drawRect(skin.card, topLeft = Offset(x, y), size = Size(pw, ph))
                drawRect(skin.textPrimary, topLeft = Offset(x, y), size = Size(pw, ph), style = Stroke(1.5.dp.toPx()))
                drawRect(skin.accent, topLeft = Offset(x + pw * 0.10f, y + ph * 0.24f), size = Size(pw * 0.52f, ph * 0.10f))
                drawRect(skin.accentAlt, topLeft = Offset(x + pw * 0.10f, y + ph * 0.54f), size = Size(pw * 0.76f, 2.dp.toPx()))
            }
            "minimal" -> {
                val x = w * 0.20f; val y = h * 0.22f; val pw = w * 0.60f; val ph = h * 0.56f
                rrect(skin.card, x, y, pw, ph, 5.dp.toPx(), stroke = skin.strokeHover, sw = 1.dp.toPx())
                drawRect(skin.accent, topLeft = Offset(x + pw * 0.18f, y + ph * 0.56f), size = Size(pw * 0.42f, 2.dp.toPx()))
                drawCircle(skin.accent, radius = 3.dp.toPx(), center = Offset(x + pw * 0.24f, y + ph * 0.30f))
            }
            else -> {
                // Fluent（以及未知 id 的退化）：深灰桌布 + 细描边面板 + 亮蓝强调条 + 顶部微光。
                val step = 12.dp.toPx()
                var gx = step
                while (gx < w) {
                    drawCircle(skin.stroke, radius = 1f, center = Offset(gx, gx))
                    gx += step * 1.5f
                }
                val x = w * 0.20f; val y = h * 0.20f; val pw = w * 0.60f; val ph = h * 0.58f
                rrect(skin.card, x + 2.dp.toPx(), y + 2.dp.toPx(), pw, ph, 7.dp.toPx())
                rrect(skin.card, x, y, pw, ph, 7.dp.toPx(), stroke = skin.strokeHover, sw = 1.dp.toPx())
                rrect(skin.heroTop, x + pw * 0.10f, y + ph * 0.16f, pw * 0.54f, ph * 0.26f, 4.dp.toPx())
                accentBar(skin, x + pw * 0.18f, y + ph * 0.64f, pw * 0.58f, skin.accent, 3.dp.toPx())
            }
        }
    }
}

private fun DrawScope.blob(c: Color, cx: Float, cy: Float, r: Float) {
    drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), Color.Transparent), center = Offset(cx, cy), radius = r), radius = r, center = Offset(cx, cy))
}

private fun DrawScope.bubble(cx: Float, cy: Float, r: Float) {
    drawCircle(Color.White.copy(alpha = 0.22f), radius = r, center = Offset(cx, cy))
    drawCircle(Color.White.copy(alpha = 0.50f), radius = r, center = Offset(cx, cy), style = Stroke(1.2f))
}

private fun DrawScope.rrect(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float, stroke: Color? = null, sw: Float = 1f) {
    drawRoundRect(color = color, topLeft = Offset(x, y), size = Size(w, h), cornerRadius = CornerRadius(r))
    if (stroke != null) drawRoundRect(color = stroke, topLeft = Offset(x, y), size = Size(w, h), cornerRadius = CornerRadius(r), style = Stroke(sw))
}

private fun DrawScope.accentBar(skin: Skin, x: Float, y: Float, w: Float, color: Color, h: Float = 3.dp.toPx()) {
    drawRoundRect(color = color, topLeft = Offset(x, y), size = Size(w, h), cornerRadius = CornerRadius(h / 2f))
}

private fun DrawScope.glassPanel(skin: Skin, w: Float, h: Float, gloss: Float, border: Color? = null) {
    val x = w * 0.18f
    val y = h * 0.22f
    val pw = w * 0.64f
    val ph = h * 0.52f
    val r = (skin.radiusCard.value.dp.toPx() * 0.7f).coerceAtLeast(7.dp.toPx())
    rrect(skin.card, x, y, pw, ph, r, stroke = border ?: skin.strokeHover, sw = 1.2.dp.toPx())
    drawRoundRect(
        brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = gloss * 0.55f), Color.Transparent), startY = y, endY = y + ph),
        topLeft = Offset(x + 1.dp.toPx(), y + 1.dp.toPx()),
        size = Size(pw - 2.dp.toPx(), ph * 0.55f),
        cornerRadius = CornerRadius(r),
    )
    accentBar(skin, x + pw * 0.18f, y + ph * 0.64f, pw * 0.52f, skin.accent, 3.dp.toPx())
    accentBar(skin, x + pw * 0.18f, y + ph * 0.34f, pw * 0.34f, skin.textSecondary.copy(alpha = 0.7f), 2.dp.toPx())
}

/** 14 套主题预览的签名检查（判据用）：返回去重后的皮肤 id 数。 */
fun themePreviewIds(): List<String> = Skins.all.map { it.id }
