// CodeBlock.kt —— 代码块（Markdown 围栏）与整份文件预览的渲染；按文件格式分派在 [DocumentText]。
//
// 【为什么按行分块而不是一行一个 Text】整份文件预览面对的是 package-lock.json 这种上万行的文件：一行一个
// Composable 会建上万个节点。分块（每块 ≤ 200 行、行底色带相同的行连在一块）后节点数是行数 / 200，
// 换行 / 选中 / 横向滚动仍由 Text 自己处理。
// 【为什么不做行号】行号列要和代码行逐行对齐，CJK 回退字体会把个别行撑高，错位比没有更糟；文件预览不是编辑器。
// 【为什么不折行】代码折行后缩进结构就没了；长行横向滚动（softWrap = false + horizontalScroll），与原实现一致。
// 【表格为什么自己排】原实现每格 widthIn(min = 120dp) 各行各排，列对不齐。TableLayout 量一遍取列宽行高，
// 再按列宽定量量一遍——底色带、行线才连成整条。

package canopy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 调用方给的字号样式没带颜色时补上主文字色：不补就会落到 Material 的默认黑，暗色皮肤上表格正文看不见。 */
internal fun withBodyInk(style: TextStyle): TextStyle =
    style.copy(color = style.color.takeIf { it != Color.Unspecified } ?: Palette.TextPrimary)

/** 代码字号：跟随正文字号，但不低于 12sp（画布文档面板正文 12sp，原实现再乘 0.92 = 11sp，破了字号下限）。 */
internal fun codeStyle(base: TextStyle): TextStyle {
    val size = base.fontSize.takeIf { it.isSp } ?: 12.sp
    val line = base.lineHeight.takeIf { it.isSp } ?: size * 1.4f
    return base.copy(
        fontFamily = FontFamily.Monospace,
        fontSize = if (size < 12.sp) 12.sp else size,
        lineHeight = if (line < 16.sp) 16.sp else line,
        color = RichInks.code(CodeInk.Plain),
    )
}

/** 一块连续的行：同一个行底色带（diff 的增删 / 块头；普通代码没有色带）。 */
internal class CodeChunk(val band: CodeInk?, val lines: ArrayList<List<CodeToken>> = ArrayList())

internal fun chunkCode(lines: List<List<CodeToken>>, maxLines: Int = 200): List<CodeChunk> {
    val chunks = ArrayList<CodeChunk>()
    for (line in lines) {
        val band = line.firstOrNull()?.ink?.takeIf { it == CodeInk.Added || it == CodeInk.Removed || it == CodeInk.Tag }
        val last = chunks.lastOrNull()
        if (last == null || last.band != band || last.lines.size >= maxLines) {
            chunks += CodeChunk(band).also { it.lines += line }
        } else {
            last.lines += line
        }
    }
    return chunks
}

/** 一块行的富文本：每个词一个样式段（Plain 不加段，继承正文的颜色）。 */
internal fun chunkText(chunk: CodeChunk): AnnotatedString = buildAnnotatedString {
    chunk.lines.forEachIndexed { index, line ->
        if (index > 0) append("\n")
        for (t in line) {
            val span = RichInks.span(t.ink)
            if (span == null) append(t.text) else withStyle(span) { append(t.text) }
        }
    }
}

/** 代码块：按 [language] 着色；[label] 是围栏信息串 / 文件名（认不出的语言标签用三级文字色）。 */
@Composable
fun CodeBlock(
    code: String,
    language: CodeLanguage,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.body,
    label: String? = null,
) {
    val lines = remember(code, language) { SyntaxHighlighter.lines(code, language) }
    val chunks = remember(lines) { chunkCode(lines) }
    // 墨色写进了 SpanStyle：换肤要重算——remember 不追踪在计算里读到的状态，Skins.current 当钥匙
    val skin = Skins.current
    val texts = remember(chunks, skin) { chunks.map { chunkText(it) } }
    val mono = codeStyle(style)
    val shape = RoundedCornerShape(Radius.control)
    Column(
        modifier.fillMaxWidth().clip(shape).background(RichInks.codeSurface()).border(Material.borderWidth, Palette.Stroke, shape),
    ) {
        val tag = label?.trim()
        if (!tag.isNullOrEmpty()) {
            Text(
                tag,
                style = Type.micro.copy(color = if (language == CodeLanguage.PLAIN) Palette.TextTertiary else Palette.AccentText),
                maxLines = 1,
                modifier = Modifier.padding(start = Space.md, end = Space.md, top = Space.xs),
            )
        }
        // 横向滚动层的子节点拿不到视口宽度（最大宽度是无穷）：在有界的 BoxWithConstraints 里取到宽度再带进去，
        // 短代码的色带也铺满整块。BoxWithConstraints 自己是 Box：块必须再包一层 Column，否则 diff 的几个色带块会叠在同一行
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val minWidth = maxWidth
            Column(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = Space.sm)) {
                texts.forEachIndexed { index, text ->
                    Box(
                        Modifier.widthIn(min = minWidth).background(RichInks.codeBand(chunks[index].band)).padding(horizontal = Space.md),
                    ) {
                        Text(text, style = mono, softWrap = false)
                    }
                }
            }
        }
    }
}

/**
 * 一份文件正文：Markdown 走富排版；CSV / TSV 走表格；其余按扩展名挑语言着色（认不出的语言原样等宽，不着色）。
 * 没有文件名（AI 回答等）按 Markdown。
 */
@Composable
fun DocumentText(file: String?, content: String, modifier: Modifier = Modifier, style: TextStyle = Type.body) {
    val body = withBodyInk(style)
    when (FileFormats.of(file)) {
        FileFormat.MARKDOWN -> MarkdownText(content, modifier, body)
        FileFormat.CSV -> CsvTable(content, FileFormats.csvDelimiter(file, content.lineSequence().firstOrNull().orEmpty()), modifier, body)
        FileFormat.CODE -> CodeBlock(
            content.trimEnd('\n'),
            FileFormats.languageOf(file),
            modifier,
            body,
            label = file?.substringAfterLast('/'),
        )
    }
}

// ── 表格（Markdown 表格与 CSV 共用）──

@Composable
internal fun DocTable(headers: List<AnnotatedString>, rows: List<List<AnnotatedString>>, style: TextStyle, modifier: Modifier = Modifier) {
    val columns = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    val body = withBodyInk(style)
    val shape = RoundedCornerShape(Radius.control)
    val rule = RichInks.tableRule
    TableLayout(
        columns = columns,
        modifier = modifier.clip(shape).border(Material.borderWidth, rule, shape),
    ) {
        val headStyle = body.copy(fontWeight = FontWeight.SemiBold)
        // 表头比正文行窄的表：补空格，格子数必须是列数的整数倍
        for (c in 0 until columns) {
            Box(Modifier.background(RichInks.tableHead).padding(horizontal = Space.sm, vertical = Space.xs)) {
                headers.getOrNull(c)?.let { DocLine(it, style = headStyle, modifier = Modifier.widthIn(min = 24.dp)) }
            }
        }
        rows.forEach { cells ->
            for (c in 0 until columns) {
                Box(
                    Modifier.drawBehind { drawLine(rule, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
                        .padding(horizontal = Space.sm, vertical = Space.xs),
                ) {
                    cells.getOrNull(c)?.let { DocLine(it, style = body, modifier = Modifier.widthIn(min = 24.dp)) }
                }
            }
        }
    }
}

/**
 * 行优先的网格：格子不折行，列取最宽、行取最高；比视口窄时撑满视口（多出来的给最后一列）。
 * 列宽行高走 intrinsic（同一遍测量里一个 Measurable 只许 measure 一次），然后每格只按定下的列宽行高量一次——
 * 底色带、行线要连成整条，格子必须铺满它所在的格。
 */
@Composable
private fun TableLayout(columns: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(modifier = modifier, content = content) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(0, 0) {}
        val rows = (measurables.size + columns - 1) / columns
        val colWidths = IntArray(columns) { 48.dp.roundToPx() }
        measurables.forEachIndexed { index, m -> colWidths[index % columns] = maxOf(colWidths[index % columns], m.maxIntrinsicWidth(Constraints.Infinity)) }
        val rowHeights = IntArray(rows)
        measurables.forEachIndexed { index, m ->
            val r = index / columns
            rowHeights[r] = maxOf(rowHeights[r], m.maxIntrinsicHeight(colWidths[index % columns]))
        }
        var total = colWidths.sum()
        if (total < constraints.minWidth) {
            colWidths[columns - 1] += constraints.minWidth - total
            total = constraints.minWidth
        }
        // 按列宽 / 行高定量量：格子铺满它所在的格
        val placeables = measurables.mapIndexed { index, m ->
            m.measure(Constraints.fixed(colWidths[index % columns], rowHeights[index / columns]))
        }
        val xs = IntArray(columns)
        for (c in 1 until columns) xs[c] = xs[c - 1] + colWidths[c - 1]
        val ys = IntArray(rows)
        for (r in 1 until rows) ys[r] = ys[r - 1] + rowHeights[r - 1]
        layout(total, rowHeights.sum()) {
            placeables.forEachIndexed { index, p -> p.placeRelative(xs[index % columns], ys[index / columns]) }
        }
    }
}

// ── CSV / TSV ─

/** 表格最多画这么多行：CSV 动辄上万行，表格是一格一个节点。超出时如实说只画了前多少行。 */
internal const val CSV_MAX_ROWS = 300

internal class CsvTable(val rows: List<List<String>>, val truncated: Boolean)

/**
 * RFC 4180：带引号的字段里分隔符、换行都算内容，`""` 是转义的引号；空白行跳过。
 * 首行是表头；正文最多 [maxRows] 行——多读一行才知道要不要报截断。
 */
internal fun parseCsv(text: String, delimiter: Char, maxRows: Int = CSV_MAX_ROWS): CsvTable {
    val rows = ArrayList<List<String>>()
    val n = text.length
    var i = 0
    while (i < n && rows.size <= maxRows + 1) {
        val row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        fun endField() {
            row += field.toString()
            field.setLength(0)
            quoted = true
        }
        while (i < n) {
            val c = text[i]
            when {
                c == '"' && field.isEmpty() -> {
                    quoted = true
                    i++
                    while (i < n) {
                        if (text[i] == '"') {
                            if (i + 1 < n && text[i + 1] == '"') {
                                field.append('"')
                                i += 2
                            } else {
                                i++
                                break
                            }
                        } else {
                            field.append(text[i])
                            i++
                        }
                    }
                }
                c == delimiter -> {
                    endField()
                    i++
                }
                c == '\n' -> {
                    i++
                    break
                }
                c == '\r' -> i++
                else -> {
                    field.append(c)
                    i++
                }
            }
        }
        if (field.isNotEmpty() || quoted) endField()
        if (row.any { it.isNotBlank() }) rows += row
    }
    return if (rows.size > maxRows + 1) CsvTable(rows.subList(0, maxRows + 1), truncated = true) else CsvTable(rows, truncated = false)
}

@Composable
private fun CsvTable(content: String, delimiter: Char, modifier: Modifier, style: TextStyle) {
    val table = remember(content, delimiter) { parseCsv(content, delimiter) }
    Column(modifier) {
        if (table.rows.isEmpty()) {
            Text(L10n.t("cmp.detail.emptyFile"), style = Type.label, color = Palette.TextTertiary)
        } else {
            val header = table.rows.first().map { AnnotatedString(it) }
            val body = remember(table.rows) { table.rows.drop(1).map { r -> r.map { AnnotatedString(it) } } }
            DocTable(header, body, style)
            if (table.truncated) {
                Text(
                    L10n.t("cmp.doc.csvTruncated", CSV_MAX_ROWS),
                    style = Type.micro.copy(color = Palette.AmberText),
                    modifier = Modifier.padding(top = Space.xs),
                )
            }
        }
    }
}
