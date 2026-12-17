// MarkdownTest.kt —— 原生 Markdown 解析与行内样式判据（mac MarkdownParser.swift 的断言对位）。
//
// 用户定稿：只有热力图 / 架构图走 WebView；AI 回答、帮助与关于文档、托管文档正文都原生渲染。
// 二次验证抓到过：帮助文档把 Markdown 源码原样显示（满屏 ## 和 **）。

package canopy.ui

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownTest {

    @BeforeTest
    fun pinZh() {
        L10n.applyLanguage(AppLanguage.ZH_CN)
    }

    // ── 块级 ──

    @Test
    fun headingAndParagraph() {
        assertEquals(
            listOf(MarkdownBlock.Heading(1, "标题"), MarkdownBlock.Paragraph(listOf("正文"))),
            MarkdownParser.blocks("# 标题\n正文"),
        )
        assertEquals(3, MarkdownParser.headingLevel("### 小节"))
        assertNull(MarkdownParser.headingLevel("#hashtag"), "# 后面必须是空格")
        assertNull(MarkdownParser.headingLevel("####### 七级"), "只到六级")
        assertNull(MarkdownParser.headingLevel("#"), "光杆 # 不算标题")
    }

    @Test
    fun setextHeadingsAreNotParagraphs() {
        assertEquals(
            listOf(MarkdownBlock.Heading(1, "标题"), MarkdownBlock.Heading(2, "小节")),
            MarkdownParser.blocks("标题\n===\n\n小节\n---"),
        )
    }

    @Test
    fun fencedCodeKeepsBodyVerbatimAndLanguage() {
        assertEquals(listOf(MarkdownBlock.Code("1\n2", "js")), MarkdownParser.blocks("```js\n1\n2\n```\n"))
        assertEquals(listOf(MarkdownBlock.Code("x")), MarkdownParser.blocks("```\nx"))
        assertEquals(listOf(MarkdownBlock.Code("# not heading\n* not bullet")), MarkdownParser.blocks("```\n# not heading\n* not bullet\n```"))
        assertEquals(listOf(MarkdownBlock.Code("a\nb", "txt")), MarkdownParser.blocks("~~~txt\na\nb\n~~~"))
    }

    @Test
    fun bulletsWithContinuationLines() {
        val b = MarkdownParser.blocks("- 一\n- 二\n  续行\n+ 三")
        assertEquals(
            listOf(MarkdownBlock.Bullet(listOf(MarkdownListItem("一"), MarkdownListItem("二 续行"), MarkdownListItem("三")))),
            b,
        )
    }

    @Test
    fun nestedBulletsAndTaskStatesArePreserved() {
        val b = MarkdownParser.blocks("- 父\n  - 子\n    - 孙\n- [x] 完成\n- [ ] 未完成")
        val items = (b[0] as MarkdownBlock.Bullet).items
        assertEquals(5, items.size)
        assertEquals(0, items[0].level)
        assertEquals(1, items[1].level)
        assertEquals(2, items[2].level)
        assertEquals(true, items[3].checked)
        assertEquals(false, items[4].checked)
    }

    @Test
    fun numberedListsKeepTheirOwnNumbersAndContinuation() {
        assertEquals(
            listOf(MarkdownBlock.Numbered(listOf(MarkdownListItem("1. 一"), MarkdownListItem("2. 二")))),
            MarkdownParser.blocks("1. 一\n2) 二"),
        )
        assertEquals(12, MarkdownParser.numberedPrefix("12. x"))
        assertNull(MarkdownParser.numberedPrefix("12345. x"), "五位数不算有序列表（mac 同款上限）")
        assertNull(MarkdownParser.numberedPrefix("1.x"), "数字后必须是「. 」或「) 」")
        val continued = MarkdownParser.blocks("1. 一\n   续行")[0] as MarkdownBlock.Numbered
        assertEquals("1. 一 续行", continued.items.single().text)
    }

    @Test
    fun quoteDividerAndRealTable() {
        assertEquals(listOf(MarkdownBlock.Quote(listOf("一", "二"))), MarkdownParser.blocks("> 一\n> 二"))
        assertEquals(listOf(MarkdownBlock.Divider), MarkdownParser.blocks("---"))
        val table = MarkdownParser.blocks("| a | b |\n|---|---|\n| 1 | 2 |")[0] as MarkdownBlock.Table
        assertEquals(listOf("a", "b"), table.headers)
        assertEquals(listOf(listOf("1", "2")), table.rows)
        assertTrue(table.rows.none { it.contains("---") }, "分隔行不能渲染进正文")
    }

    @Test
    fun tableWithoutOuterPipesAndEscapedPipe() {
        val table = MarkdownParser.blocks("a | b\n--- | ---\n1 | x\\|y")[0] as MarkdownBlock.Table
        assertEquals(listOf("a", "b"), table.headers)
        assertEquals(listOf(listOf("1", "x|y")), table.rows)
    }

    @Test
    fun paragraphStopsAtEveryBlockStart() {
        assertEquals(
            listOf(MarkdownBlock.Paragraph(listOf("第一行", "第二行")), MarkdownBlock.Bullet(listOf(MarkdownListItem("项")))),
            MarkdownParser.blocks("第一行\n第二行\n- 项"),
        )
        val ordered = MarkdownParser.blocks("正文\n1. 项")
        assertEquals(listOf(MarkdownBlock.Paragraph(listOf("正文")), MarkdownBlock.Numbered(listOf(MarkdownListItem("1. 项")))), ordered)
        val table = MarkdownParser.blocks("正文\na | b\n--- | ---\n1 | 2")
        assertTrue(table[0] is MarkdownBlock.Paragraph)
        assertTrue(table[1] is MarkdownBlock.Table)
    }

    @Test
    fun crlfIsNormalized() {
        assertEquals(MarkdownParser.blocks("# 标题\n\n正文"), MarkdownParser.blocks("# 标题\r\n\r\n正文"))
    }

    // ── 行内 ──

    @Test
    fun stripInlineKeepsOnlyWords() {
        assertEquals("看 加粗、代码 与 链接", MarkdownParser.stripInline("看 **加粗**、`代码` 与 [链接](https://a.b/c?x=1)"))
        assertEquals("斜体 删除 图片", MarkdownParser.stripInline("_斜体_ ~~删除~~ ![图片](https://a.b/i.png)"))
    }

    @Test
    fun inlineStylesBoldCodeAndLink() {
        val a = markdownInline("看 **加粗** 与 `代码`", Type.body)
        assertEquals("看 加粗 与 代码", a.text, "标记符不进正文")
        assertTrue(a.spanStyles.any { it.item.fontWeight == FontWeight.Bold }, "粗体要有粗体样式")
        assertTrue(a.spanStyles.any { it.item.fontFamily == FontFamily.Monospace }, "等宽要有等宽字体")
    }

    @Test
    fun inlineLinkIsClickableAndCarriesUrl() {
        val a = markdownInline("[链接](https://a.b/c?x=1)", Type.body)
        assertEquals("链接", a.text)
        val links = a.getLinkAnnotations(0, a.length)
        assertEquals(1, links.size)
        assertEquals("https://a.b/c?x=1", (links[0].item as LinkAnnotation.Url).url)
    }

    @Test
    fun inlineImageStrikeUnderscoreItalicAndAutolink() {
        val image = markdownInline("![图](https://a.b/i.png)", Type.body)
        assertEquals("图", image.text)
        assertEquals("https://a.b/i.png", (image.getLinkAnnotations(0, image.length).single().item as LinkAnnotation.Url).url)

        val styled = markdownInline("_斜体_ ~~删除~~ <https://a.b>", Type.body)
        assertEquals("斜体 删除 https://a.b", styled.text)
        assertTrue(styled.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(styled.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
        assertEquals("https://a.b", (styled.getLinkAnnotations(0, styled.length).single().item as LinkAnnotation.Url).url)
    }

    @Test
    fun inlineLeavesPlainTextAlone() {
        val a = markdownInline("client/PLAN.md 与 2 * 3 * 4", Type.body)
        assertEquals("client/PLAN.md 与 2 * 3 * 4", a.text)
        assertTrue(a.spanStyles.isEmpty(), "没有成对标记就不该加样式")
    }

    @Test
    fun blankInputHasNoBlocks() {
        assertTrue(MarkdownParser.blocks("").isEmpty())
        assertTrue(MarkdownParser.blocks("\n\n  \n").isEmpty())
    }

    @Test
    fun strayBoldMarkersAreDroppedNotShown() {
        assertEquals("点击 \"\"+\" 新建里程碑", markdownInline("点击 \"**\"+\" 新建里程碑", Type.body).text)
        assertTrue(markdownInline("a ** b", Type.body).spanStyles.isEmpty(), "落单标记不算粗体")
    }
}
