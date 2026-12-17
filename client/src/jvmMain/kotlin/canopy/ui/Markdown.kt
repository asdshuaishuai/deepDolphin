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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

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

/** 行内富文本：链接/图片链接、粗体、斜体、删除线与等宽。 */
fun markdownInline(
    raw: String,
    base: TextStyle,
    linkColor: Color = Palette.Accent,
    codeColor: Color = Palette.Ai,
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
            g["code"] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor)) { append(g["code"]!!.value) }
            g["it"] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g["it"]!!.value) }
            g["it2"] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g["it2"]!!.value) }
            else -> Unit // 落单标记不原样显示
        }
        i = m.range.last + 1
    }
    if (i < raw.length) append(raw.substring(i))
}

private val Mono = FontFamily.Monospace

/** 原生 Markdown 正文；标题按基准字号放大，代码/表格可横向滚动。 */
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
                    Text(
                        markdownInline(b.text, body.copy(fontSize = body.fontSize * scale)),
                        style = body.copy(fontSize = body.fontSize * scale, fontWeight = FontWeight.SemiBold),
                        color = Palette.TextPrimary,
                    )
                }
                is MarkdownBlock.Paragraph -> Text(
                    markdownInline(b.lines.joinToString("\n"), body), style = body,
                )
                is MarkdownBlock.Bullet -> b.items.forEach { item ->
                    Row(Modifier.fillMaxWidth().padding(start = (item.level * 16).dp)) {
                        Text(item.checked?.let { if (it) "☑" else "☐" } ?: "•", style = body.copy(color = Palette.TextSecondary))
                        Spacer(Modifier.width(Space.sm))
                        Text(markdownInline(item.text, body), style = body, modifier = Modifier.weight(1f))
                    }
                }
                is MarkdownBlock.Numbered -> b.items.forEach { item ->
                    Text(
                        markdownInline(item.text, body),
                        style = body,
                        modifier = Modifier.fillMaxWidth().padding(start = (item.level * 16).dp),
                    )
                }
                is MarkdownBlock.Quote -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(Palette.StrokeHover))
                    Spacer(Modifier.width(Space.sm))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        b.lines.forEach { Text(markdownInline(it, body.copy(color = Palette.TextSecondary)), style = body.copy(color = Palette.TextSecondary)) }
                    }
                }
                is MarkdownBlock.Code -> Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(pageFill())
                        .border(Material.borderWidth, Palette.Stroke, RoundedCornerShape(Radius.control)).padding(Space.sm),
                ) {
                    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        b.language?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = Type.micro.copy(color = Palette.TextTertiary))
                            Spacer(Modifier.height(Space.xs))
                        }
                        Text(b.code, style = body.copy(fontFamily = Mono, fontSize = body.fontSize * 0.92f), color = Palette.TextPrimary)
                    }
                }
                MarkdownBlock.Divider -> HorizontalDivider(color = Palette.Stroke)
                is MarkdownBlock.Table -> Column(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(Modifier.background(Palette.Inlay).padding(Space.xs)) {
                        b.headers.forEach { header ->
                            Text(
                                markdownInline(header, body.copy(fontWeight = FontWeight.SemiBold)),
                                style = body.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.widthIn(min = 120.dp).padding(horizontal = Space.xs),
                            )
                        }
                    }
                    b.rows.forEach { row ->
                        Row(Modifier.padding(vertical = 2.dp)) {
                            row.forEach { cell ->
                                Text(
                                    markdownInline(cell, body),
                                    style = body,
                                    modifier = Modifier.widthIn(min = 120.dp).padding(horizontal = Space.xs),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
