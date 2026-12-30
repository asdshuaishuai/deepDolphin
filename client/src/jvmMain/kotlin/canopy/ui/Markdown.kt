// Markdown.kt —— 原生 Markdown 渲染（mac MarkdownParser.swift + MarkdownView 的 Kotlin 对位）。
//
// 【为什么不用 WebView】用户定稿：只有热力图 / 架构图走 WebView。AI 回答、帮助与关于文档、
// 托管文档正文都在这里原生渲染——不起 JCEF（少一条独立渲染进程，也没有冷启动开销）。
// 二次验证抓到过两个极端：AI 回答走 JCEF WebView（违反定稿），帮助文档则把 Markdown
// 源码原样显示（满屏 ## 和 **）。
//
// 块级文法：ATX/Setext 标题、段落、嵌套/任务列表、有序列表、引用、围栏代码、分隔线、真表格。
// 行内：粗体、斜体、删除线、等宽、链接、图片链接与自动链接；图片只显示 alt 并可点，不擅自加载远端。

package canopy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 列表项保留缩进与任务状态；渲染时不再把子项拍平成兄弟。 */
data class MarkdownListItem(
    val text: String,
    val level: Int = 0,
    val checked: Boolean? = null,
)

/** 一个块级元素。text / lines / items 保留行内标记原样，样式在渲染时加。 */
sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val lines: List<String>) : MarkdownBlock
    data class Bullet(val items: List<MarkdownListItem>) : MarkdownBlock
    data class Numbered(val items: List<MarkdownListItem>) : MarkdownBlock
    data class Quote(val lines: List<String>) : MarkdownBlock
    data class Code(val code: String, val language: String? = null) : MarkdownBlock
    data object Divider : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
}

object MarkdownParser {

    private val bullet = Regex("^\\s*([-*+])\\s+(.*)$")
    private val ordered = Regex("^\\s*(\\d{1,4})[.)]\\s+(.*)$")
    private val tableDelimiter = Regex("^:?-{3,}:?$")

    fun blocks(text: String): List<MarkdownBlock> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<MarkdownBlock>()
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val t = raw.trim()
            if (t.isEmpty()) {
                i += 1
                continue
            }

            val fence = fenceMarker(t)
            if (fence != null) {
                val (marker, language) = fence
                val body = ArrayList<String>()
                i += 1
                while (i < lines.size && !closesFence(lines[i].trim(), marker)) {
                    body += lines[i]
                    i += 1
                }
                if (i < lines.size) i += 1
                out += MarkdownBlock.Code(body.joinToString("\n"), language.ifBlank { null })
                continue
            }

            // Setext 标题必须先于分隔线判断：`标题\n---` 是二级标题，不是段落 + 分隔线。
            if (i + 1 < lines.size && !isBlockStart(lines, i)) {
                val underline = lines[i + 1].trim()
                if (underline.isNotEmpty() && underline.all { it == '=' }) {
                    out += MarkdownBlock.Heading(1, t)
                    i += 2
                    continue
                }
                if (underline.isNotEmpty() && underline.all { it == '-' } && underline.length >= 3) {
                    out += MarkdownBlock.Heading(2, t)
                    i += 2
                    continue
                }
            }

            val level = headingLevel(t)
            if (level != null) {
                out += MarkdownBlock.Heading(level, t.drop(level).trim())
                i += 1
                continue
            }
            if (t == "---" || t == "***" || t == "___") {
                out += MarkdownBlock.Divider
                i += 1
                continue
            }
            if (isTableStart(lines, i)) {
                val headers = splitTableRow(t)
                val body = ArrayList<List<String>>()
                i += 2 // 表头 + 分隔行
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    body += normalizeTableRow(splitTableRow(lines[i]), headers.size)
                    i += 1
                }
                out += MarkdownBlock.Table(headers, body)
                continue
            }
            if (t.startsWith(">")) {
                val body = ArrayList<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    body += lines[i].trim().drop(1).trim()
                    i += 1
                }
                out += MarkdownBlock.Quote(body)
                continue
            }

            val firstBullet = bullet.matchEntire(raw)
            if (firstBullet != null) {
                val (items, next) = parseList(lines, i, orderedList = false)
                out += MarkdownBlock.Bullet(items)
                i = next
                continue
            }
            val firstOrdered = ordered.matchEntire(raw)
            if (firstOrdered != null) {
                val (items, next) = parseList(lines, i, orderedList = true)
                out += MarkdownBlock.Numbered(items)
                i = next
                continue
            }

            val para = ArrayList<String>()
            while (i < lines.size) {
                val x = lines[i].trim()
                if (x.isEmpty() || isBlockStart(lines, i)) break
                para += x
                i += 1
            }
            if (para.isNotEmpty()) out += MarkdownBlock.Paragraph(para)
        }
        return out
    }

    private fun parseList(lines: List<String>, start: Int, orderedList: Boolean): Pair<List<MarkdownListItem>, Int> {
        val items = ArrayList<MarkdownListItem>()
        var i = start
        while (i < lines.size) {
            val raw = lines[i]
            if (raw.isBlank()) break
            val marker = if (orderedList) ordered.matchEntire(raw) else bullet.matchEntire(raw)
            val content = marker?.groupValues?.get(2)
            if (marker == null || content == null) {
                // 缩进的续行并入上一项；遇到别的块级开头就结束列表。
                if (raw.startsWith(" ") || raw.startsWith("\t")) {
                    if (items.isNotEmpty() && !isBlockStart(lines, i)) {
                        val last = items.removeAt(items.size - 1)
                        items += last.copy(text = last.text + " " + raw.trim())
                        i += 1
                        continue
                    }
                }
                break
            }
            val indent = raw.takeWhile { it == ' ' || it == '\t' }.let { leading ->
                leading.count { it == ' ' } + leading.count { it == '\t' } * 4
            }
            val level = indent / 2
            val (body, checked) = taskContent(content)
            val text = if (orderedList) "${marker.groupValues[1]}. $body" else body
            items += MarkdownListItem(text, level, checked)
            i += 1
        }
        return items to i
    }

    private fun taskContent(raw: String): Pair<String, Boolean?> = when {
        raw.startsWith("[ ] ") -> raw.drop(4) to false
        raw.length >= 4 && raw.startsWith("[") && raw[1].equals('x', ignoreCase = true) && raw[2] == ']' && raw[3] == ' ' ->
            raw.drop(4) to true
        else -> raw to null
    }

    private fun fenceMarker(line: String): Pair<Char, String>? {
        for (ch in listOf('`', '~')) {
            if (line.startsWith(ch.toString().repeat(3))) {
                val run = line.takeWhile { it == ch }.length
                if (run >= 3) return ch to line.drop(run).trim()
            }
        }
        return null
    }

    private fun closesFence(line: String, marker: Char): Boolean =
        line.isNotEmpty() && line.all { it == marker } && line.length >= 3

    private fun isTableStart(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val header = lines[index].trim()
        val delimiter = lines[index + 1].trim()
        if (!header.contains('|') || !delimiter.contains('-')) return false
        val cells = splitTableRow(delimiter)
        return cells.isNotEmpty() && cells.all { tableDelimiter.matches(it.trim()) }
    }

    private fun splitTableRow(line: String): List<String> {
        val text = line.trim()
        val cells = ArrayList<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in text) {
            if (escaped) {
                current.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '|') {
                cells += current.toString().trim()
                current.clear()
            } else {
                current.append(ch)
            }
        }
        cells += current.toString().trim()
        if (text.startsWith("|")) cells.removeAt(0)
        if (text.endsWith("|") && cells.isNotEmpty()) cells.removeAt(cells.size - 1)
        return cells
    }

    private fun normalizeTableRow(cells: List<String>, width: Int): List<String> =
        List(width) { index -> cells.getOrElse(index) { "" } }

    private fun isBlockStart(lines: List<String>, index: Int): Boolean {
        val t = lines[index].trim()
        if (t.isEmpty()) return true
        if (fenceMarker(t) != null || headingLevel(t) != null || t.startsWith(">")) return true
        if (t == "---" || t == "***" || t == "___") return true
        if (bullet.matches(t) || ordered.matches(t)) return true
        return isTableStart(lines, index)
    }

    private fun isBullet(t: String): Boolean = bullet.matches(t)

    fun headingLevel(s: String): Int? {
        var n = 0
        for (ch in s) {
            if (ch == '#') n += 1 else break
        }
        return if (n in 1..6 && s.length > n && s[n] == ' ') n else null
    }

    fun numberedPrefix(s: String): Int? {
        var n = 0
        for (ch in s) {
            if (ch.isDigit()) n += 1 else break
        }
        if (n in 1..4) {
            val rest = s.drop(n)
            if (rest.startsWith(". ") || rest.startsWith(") ")) return s.take(n).toIntOrNull()
        }
        return null
    }

    /** 去掉行内标记只留文字：链接/图片留标签，粗体/斜体/删除线/等宽标记去掉。 */
    fun stripInline(s: String): String {
        val sb = StringBuilder()
        var i = 0
        for (m in INLINE.findAll(s)) {
            if (m.range.first > i) sb.append(s.substring(i, m.range.first))
            val g = m.groups
            when {
                g["alt"] != null -> sb.append(g["alt"]!!.value)
                g["image"] != null -> sb.append(g["alt"]!!.value)
                g["label"] != null -> sb.append(g["label"]!!.value)
                g["url"] != null -> Unit
                g["auto"] != null -> sb.append(g["auto"]!!.value)
                g["bold"] != null -> sb.append(g["bold"]!!.value)
                g["bold2"] != null -> sb.append(g["bold2"]!!.value)
                g["strike"] != null -> sb.append(g["strike"]!!.value)
                g["code"] != null -> sb.append(g["code"]!!.value)
                g["it"] != null -> sb.append(g["it"]!!.value)
                g["it2"] != null -> sb.append(g["it2"]!!.value)
                else -> Unit
            }
            i = m.range.last + 1
        }
        if (i < s.length) sb.append(s.substring(i))
        return sb.toString()
    }
}

private val INLINE = Regex(
    """!\[(?<alt>[^\]]*)]\((?<image>[^)\s]+)\)|\[(?<label>[^\]]+)]\((?<url>[^)\s]+)\)|<(?<auto>https?://[^>\s]+)>|\*\*(?<bold>[^*]+)\*\*|__(?<bold2>[^_]+)__|~~(?<strike>[^~]+)~~|`(?<code>[^`]+)`|(?<![*\w])_(?=\S)(?<it2>[^_\n]+?)(?<=\S)_(?!_)|(?<![*\w])\*(?=\S)(?<it>[^*\n]+?)(?<=\S)\*(?!\*)|\*\*(?<stray>)|__(?<stray2>)""",
)

/** 行内富文本：链接/图片链接、粗体、斜体、删除线与等宽。链接与等宽取文字级墨（RichInks）；等宽段另挂一个 [TAG_CODE] 串注解，渲染侧 [DocLine] 据此画底片。 */
fun markdownInline(
    raw: String,
    base: TextStyle,
    linkColor: Color = RichInks.link,
    codeColor: Color = RichInks.inlineCode,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    for (m in INLINE.findAll(raw)) {
        if (m.range.first > i) append(raw.substring(i, m.range.first))
        val g = m.groups
        when {
            g["alt"] != null -> withLink(
                LinkAnnotation.Url(g["image"]!!.value, TextLinkStyles(style = SpanStyle(color = linkColor))),
            ) { append(g["alt"]!!.value.ifBlank { "图片" }) }
            g["label"] != null -> withLink(
                LinkAnnotation.Url(g["url"]!!.value, TextLinkStyles(style = SpanStyle(color = linkColor))),
            ) { append(g["label"]!!.value) }
            g["auto"] != null -> withLink(
                LinkAnnotation.Url(g["auto"]!!.value, TextLinkStyles(style = SpanStyle(color = linkColor))),
            ) { append(g["auto"]!!.value) }
            g["bold"] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g["bold"]!!.value) }
            g["bold2"] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g["bold2"]!!.value) }
            g["strike"] != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(g["strike"]!!.value) }
            g["code"] != null -> {
                pushStringAnnotation(TAG_CODE, "")
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor)) { append(g["code"]!!.value) }
                pop()
            }
            g["it"] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g["it"]!!.value) }
            g["it2"] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g["it2"]!!.value) }
            else -> Unit // 落单标记不原样显示
        }
        i = m.range.last + 1
    }
    if (i < raw.length) append(raw.substring(i))
}

private const val TAG_CODE = "code"

/** 行内代码片段在文字里的范围（[markdownInline] 挂的串注解）。 */
internal fun codeChipRanges(a: AnnotatedString): List<AnnotatedString.Range<String>> =
    a.getStringAnnotations(TAG_CODE, 0, a.length)

/**
 * 版面结果 → 每个代码底片的矩形：按实际换行逐行取（一个片段折成两行就是两片），横向外扩 [padH]、
 * 纵向从行盒上下各收 [padV]（不比整行矮的方块就是 SpanStyle.background 的样子）。文字仍是一段连排的 Text——
 * 换行、选中、链接点击都走 Text 自己的，底片只是画在它后面。
 */
internal fun codeChipRects(layout: TextLayoutResult, padH: Float, padV: Float): List<Rect> {
    val out = ArrayList<Rect>()
    val text = layout.layoutInput.text
    for (r in codeChipRanges(text)) {
        val end = minOf(r.end, text.length)
        if (r.start >= end || r.start >= text.length) continue
        val firstLine = layout.getLineForOffset(r.start)
        val lastLine = layout.getLineForOffset(maxOf(r.start, end - 1))
        for (line in firstLine..lastLine) {
            val a = maxOf(r.start, layout.getLineStart(line))
            val b = minOf(end, layout.getLineEnd(line, visibleEnd = false))
            if (b <= a) continue
            val left = layout.getHorizontalPosition(a, usePrimaryDirection = true)
            val right = layout.getHorizontalPosition(b, usePrimaryDirection = true)
            val top = layout.getLineTop(line) + padV
            val bottom = layout.getLineBottom(line) - padV
            if (right > left && bottom > top) out += Rect(left - padH, top, right + padH, bottom)
        }
    }
    return out
}

/**
 * 一行富文本（Markdown 的标题 / 段落 / 列表项 / 引用 / 表格单元都走它）：在 [markdownInline] 的结果上给行内代码
 * 画底片。底片用版面结果在 drawBehind 里画——不用 SpanStyle.background：那一层是整行高的方块、贴着笔画没有留白，
 * 小字正文里一片代码就是一排色块。版面结果要首帧之后才有：读不到就什么都不画，不会画错位置。
 */
@Composable
internal fun DocLine(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val chip = RichInks.inlineCodeChip()
    val radius = Radius.chip
    Text(
        text = text,
        style = style,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val l = layout
            if (l != null && codeChipRanges(l.layoutInput.text).isNotEmpty()) {
                val r = radius.toPx()
                for (rect in codeChipRects(l, padH = 4.dp.toPx(), padV = 1.dp.toPx())) {
                    drawRoundRect(
                        chip,
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.width, rect.height),
                        cornerRadius = CornerRadius(r, r),
                    )
                }
            }
        },
    )
}

/** 列表标记格的高度 = 正文行高（至少 16dp）：圆点和勾选框在第一行文字里垂直居中。 */
@Composable
private fun markerHeight(style: TextStyle): Dp {
    val density = LocalDensity.current
    val line = if (style.lineHeight.isSp) style.lineHeight else 20.sp
    return with(density) { (if (line < 16.sp) 16.sp else line).toDp() }
}

/** 任务列表的勾选框：自绘（不拿 Unicode 字形当图标）。选中 = accent 底 + OnAccent 的勾；未选 = 三级文字色的空框。 */
@Composable
private fun TaskGlyph(checked: Boolean) {
    val fill = if (checked) Palette.Accent else Color.Transparent
    val border = if (checked) Palette.Accent else Palette.TextTertiary
    val tick = if (checked) Palette.OnAccent else Color.Transparent
    Canvas(Modifier.size(14.dp)) {
        val inset = 0.75.dp.toPx() // 描边的一半：贴边画会被自己的边界裁掉半根线
        val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        val box = Size(size.width - inset * 2, size.height - inset * 2)
        drawRoundRect(fill, topLeft = Offset(inset, inset), size = box, cornerRadius = corner)
        drawRoundRect(border, topLeft = Offset(inset, inset), size = box, cornerRadius = corner, style = Stroke(1.5.dp.toPx()))
        if (checked) {
            val w = 2.dp.toPx()
            drawLine(tick, Offset(size.width * 0.27f, size.height * 0.54f), Offset(size.width * 0.44f, size.height * 0.71f), strokeWidth = w, cap = StrokeCap.Round)
            drawLine(tick, Offset(size.width * 0.44f, size.height * 0.71f), Offset(size.width * 0.74f, size.height * 0.33f), strokeWidth = w, cap = StrokeCap.Round)
        }
    }
}

/** 原生 Markdown 正文。墨色见 RichInks：标题分级配色、行内代码带底片、引用有竖线与浅底、表格有表头带与斑马纹、围栏代码按语言着色。 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body) {
    val blocks = remember(text) { MarkdownParser.blocks(text) }
    val base = style.copy(color = style.color.takeIf { it != Color.Unspecified } ?: Palette.TextPrimary)
    val line = base.lineHeight.takeIf { it != androidx.compose.ui.unit.TextUnit.Unspecified } ?: (base.fontSize * 1.5f)
    val body = base.copy(lineHeight = line)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        blocks.forEachIndexed { idx, b ->
            when (b) {
                is MarkdownBlock.Heading -> {
                    if (idx > 0) Spacer(Modifier.height(Space.xs))
                    val scale = when (b.level) { 1 -> 1.6f; 2 -> 1.35f; 3 -> 1.15f; else -> 1f }
                    val headingStyle = body.copy(
                        fontSize = body.fontSize * scale,
                        lineHeight = line * scale,
                        fontWeight = FontWeight.SemiBold,
                        color = RichInks.heading(b.level),
                    )
                    Column {
                        DocLine(markdownInline(b.text, headingStyle), style = headingStyle)
                        if (b.level <= 2) {
                            Spacer(Modifier.height(Space.xs))
                            HorizontalDivider(color = RichInks.headingRule(b.level))
                        }
                    }
                }
                is MarkdownBlock.Paragraph -> DocLine(markdownInline(b.lines.joinToString("\n"), body), style = body)
                is MarkdownBlock.Bullet -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val marker = Modifier.width(16.dp).height(markerHeight(body))
                    b.items.forEach { item ->
                        Row(Modifier.fillMaxWidth().padding(start = (item.level * 16).dp)) {
                            val color = RichInks.bullet(item.level)
                            Box(marker, contentAlignment = Alignment.Center) {
                                if (item.checked != null) TaskGlyph(item.checked) else Text("•", style = body.copy(color = color))
                            }
                            Text(markdownInline(item.text, body), style = body, modifier = Modifier.weight(1f).padding(start = Space.xs))
                        }
                    }
                }
                is MarkdownBlock.Numbered -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    b.items.forEach { item ->
                        // 序号单独一列染色，正文去掉解析时并进去的「n. 」
                        val n = MarkdownParser.numberedPrefix(item.text)
                        val content = if (n != null) item.text.drop(n.toString().length + 2) else item.text
                        Row(Modifier.fillMaxWidth().padding(start = (item.level * 16).dp)) {
                            Text(
                                if (n != null) "$n." else "",
                                style = body.copy(color = RichInks.bullet(item.level)),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.width(24.dp).height(markerHeight(body)),
                            )
                            DocLine(markdownInline(content, body), style = body, modifier = Modifier.weight(1f))
                        }
                    }
                }
                is MarkdownBlock.Quote -> Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(RichInks.quoteFill())
                        .height(IntrinsicSize.Min),
                ) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(RichInks.quoteBar))
                    Spacer(Modifier.width(Space.md))
                    Column(Modifier.weight(1f).padding(vertical = Space.sm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        b.lines.forEach {
                            DocLine(markdownInline(it, body), style = body.copy(color = RichInks.quoteText, fontStyle = FontStyle.Italic))
                        }
                    }
                }
                is MarkdownBlock.Code -> CodeBlock(b.code, SyntaxHighlighter.languageFor(b.language), style = body, label = b.language)
                MarkdownBlock.Divider -> HorizontalDivider(color = RichInks.divider)
                is MarkdownBlock.Table -> DocTable(
                    headers = b.headers.map { markdownInline(it, body) },
                    rows = b.rows.map { row -> row.map { markdownInline(it, body) } },
                    style = body,
                )
            }
        }
    }
}
