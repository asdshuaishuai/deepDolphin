// MarkdownRenderTest.kt —— 文档渲染的判据：结构照旧（源码标记不进正文）+ 多色是真的画出来了。
//
// 【为什么量像素】语义树里只有文字，没有颜色——「标题染色了」「代码按语言着色了」在语义层证明不了。
// 这里把样板页画成位图数色相：全主文字色的单色渲染是 0 段，彩色渲染必须 ≥ 5 段（对照：同一份样板改成纯文本）。
// 逐皮肤的对比度另由 RichInkTest（令牌级）与 SkinContrastAudit 的 richtext 页（像素级）守。

package canopy.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class MarkdownRenderTest {
    @Test
    fun managedMarkdownRendersStructureInsteadOfSource() = runComposeUiTest {
        setContent {
            MarkdownText(
                "# Title\n\n**bold**\n\n- [x] done\n\n| a | b |\n|---|---|\n| 1 | 2 |",
            )
        }
        onNodeWithText("Title").assertExists()
        onNodeWithText("bold").assertExists()
        onNodeWithText("done").assertExists()
        onNodeWithText("a").assertExists()
        onNodeWithText("1").assertExists()
        onNodeWithText("# Title").assertDoesNotExist()
        onNodeWithText("**bold**").assertDoesNotExist()
        onNodeWithText("---").assertDoesNotExist()
        // 任务框自绘：不拿 Unicode 勾选框字形当图标
        onNodeWithText("☑").assertDoesNotExist()
        onNodeWithText("☐").assertDoesNotExist()
    }

    @Test
    fun documentRendersStructureWithSyntaxHighlightedCode() = runComposeUiTest {
        setContent { RichTextFixture() }
        onNodeWithText("项目说明").assertExists()
        onNodeWithText("架构").assertExists()
        onNodeWithText("判据先行").assertExists()
        onNodeWithText("负控必须真红").assertExists()
        onNodeWithText("门禁禁用缓存").assertExists()
        onNodeWithText("缺字段不回落成 0：引擎没说 ≠ 没有。").assertExists()
        onNodeWithText("# 项目说明").assertDoesNotExist()
        onNodeWithText("```kotlin").assertDoesNotExist()
        onNodeWithText("kotlin").assertExists()
        onNodeWithText("json").assertExists()
        onNodeWithText("val n = 42", substring = true).assertExists()
        onNodeWithText("\"version\": \"0.1.0\"", substring = true).assertExists()
        onNodeWithText("-old line").assertExists()
        onNodeWithText("+new line").assertExists()
        onNodeWithText("```").assertDoesNotExist()
        // Markdown 里的围栏：文字是代码本身
        onNodeWithText("cambium scan").assertExists()
    }

    @Test
    fun documentRendersWithSeveralDistinctInks() = runComposeUiTest {
        setContent { RichTextFixture() }
        waitForIdle()
        val hues = distinctInkHues(onRoot().captureToImage())
        assertTrue(hues >= 5, "样板页画出来的墨色色相段数 $hues，不到 5：多色没有真的画出来")
        // 对照：同一张卡只放纯文本，一段有色度的墨都没有——计数器不会把抗锯齿的灰边当成颜色
        setContent {
            GlassCard { Text("plain words only, nothing colored here", style = RICH_FIXTURE_STYLE) }
        }
        waitForIdle()
        assertEquals(0, distinctInkHues(onRoot().captureToImage()), "单色渲染必须是 0 段")
    }

    @Test
    fun documentTextDispatchesByFileFormat() = runComposeUiTest {
        setContent {
            Column {
                DocumentText(file = "a.csv", content = "a,b\n1,2\n", style = RICH_FIXTURE_STYLE)
                DocumentText(file = "x.md", content = "# 标题\n\n正文", style = RICH_FIXTURE_STYLE)
                DocumentText(file = "n.txt", content = "plain text", style = RICH_FIXTURE_STYLE)
                DocumentText(file = "conf.yml", content = "name: canopy\n", style = RICH_FIXTURE_STYLE)
            }
        }
        onNodeWithText("a").assertExists()
        onNodeWithText("b").assertExists()
        onNodeWithText("1").assertExists()
        onNodeWithText("2").assertExists()
        onNodeWithText("a,b").assertDoesNotExist()
        onNodeWithText("标题").assertExists()
        onNodeWithText("# 标题").assertDoesNotExist()
        onNodeWithText("正文").assertExists()
        onNodeWithText("plain text").assertExists()
        onNodeWithText("name: canopy").assertExists()
        onNodeWithText("x.md").assertDoesNotExist()
        onNodeWithText("conf.yml").assertExists()
    }

    @Test
    fun diffChunksEachOwnTheirOwnLine() = runComposeUiTest {
        // 回归：色带块曾放进 BoxWithConstraints（它自己就是 Box）而漏了 Column，diff 的四行叠在同一行——语义树里文字都在，
        // 只有量位置才抓得到（离屏实拍先看出来的）
        setContent {
            DocumentText(
                file = "x.diff",
                content = "@@ -1,2 +1,3 @@\n context\n-old line\n+new line\n",
                style = RICH_FIXTURE_STYLE,
            )
        }
        val hunk = onNodeWithText("@@ -1,2 +1,3 @@").fetchSemanticsNode().boundsInRoot
        val context = onNodeWithText(" context").fetchSemanticsNode().boundsInRoot
        val removed = onNodeWithText("-old line").fetchSemanticsNode().boundsInRoot
        val added = onNodeWithText("+new line").fetchSemanticsNode().boundsInRoot
        assertTrue(hunk.bottom <= context.top && context.bottom <= removed.top && removed.bottom <= added.top, "四行自上而下各占一行：$hunk $context $removed $added")
        assertTrue(added.height >= 12f, "每行至少一行高：$added")
    }

    @Test
    fun csvBeyondTheCapSaysSoInsteadOfHidingRows() = runComposeUiTest {
        val rows = (1..CSV_MAX_ROWS + 5).joinToString("\n") { "$it,x" }
        setContent { DocumentText(file = "big.csv", content = rows, style = RICH_FIXTURE_STYLE) }
        onNodeWithText(L10n.t("cmp.doc.csvTruncated", CSV_MAX_ROWS)).assertExists()
        // 首行是表头，正文画 300 行：第 301 个数据行还在，第 302 个不在
        onNodeWithText("${CSV_MAX_ROWS + 1}").assertExists()
        onNodeWithText("${CSV_MAX_ROWS + 2}").assertDoesNotExist()
    }

    @Test
    fun codeChipRectsFollowTheLaidOutText() = runComposeUiTest {
        val annotated = markdownInline("前 `code` 后", Type.body)
        assertEquals(listOf(2 to 6), codeChipRanges(annotated).map { it.start to it.end }, "底片范围 = 等宽段")
        var layout: TextLayoutResult? = null
        setContent { Text(annotated, style = Type.body, onTextLayout = { layout = it }) }
        waitForIdle()
        val l = layout!!
        val rects = codeChipRects(l, padH = 4f, padV = 1f)
        assertEquals(1, rects.size)
        val first = l.getBoundingBox(2)
        val last = l.getBoundingBox(5)
        assertTrue(rects[0].left <= first.left - 4f + 0.5f && rects[0].right >= last.right + 4f - 0.5f, "底片横向包住整段并外扩：${rects[0]} / $first .. $last")
        assertTrue(rects[0].top >= l.getLineTop(0) + 0.5f && rects[0].bottom <= l.getLineBottom(0) - 0.5f, "底片落在行内、上下各收一点：${rects[0]}")
        // 对照：没有行内代码的文字没有底片
        var plain: TextLayoutResult? = null
        setContent { Text(markdownInline("没有代码的文字", Type.body), style = Type.body, onTextLayout = { plain = it }) }
        waitForIdle()
        assertTrue(codeChipRects(plain!!, 4f, 1f).isEmpty())
    }
}

/** 画面里「有彩度的墨」占了几段色相（15° 一段、每段至少 [minPixels] 像素）。全主文字色的单色渲染是 0。 */
internal fun distinctInkHues(bitmap: ImageBitmap, minPixels: Int = 8): Int {
    val pm = bitmap.toPixelMap()
    val bins = IntArray(24)
    for (y in 0 until pm.height) {
        for (x in 0 until pm.width) {
            val c = pm[x, y]
            val hi = max(c.red, max(c.green, c.blue))
            val lo = min(c.red, min(c.green, c.blue))
            if (hi < 0.45f || hi <= 0f || (hi - lo) / hi < 0.35f) continue
            val hue = when (hi) {
                c.red -> 60f * ((c.green - c.blue) / (hi - lo))
                c.green -> 60f * ((c.blue - c.red) / (hi - lo) + 2f)
                else -> 60f * ((c.red - c.green) / (hi - lo) + 4f)
            }
            bins[(((hue % 360f) + 360f) % 360f / 15f).toInt().coerceIn(0, 23)]++
        }
    }
    return bins.count { it >= minPixels }
}
