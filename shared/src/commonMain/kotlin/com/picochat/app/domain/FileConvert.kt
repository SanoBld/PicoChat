package com.picochat.app.domain

import com.picochat.app.ui.components.MarkdownParser
import com.picochat.app.ui.components.MdBlock
import com.picochat.app.ui.components.MdInline
import com.picochat.app.ui.components.MdInlineType

/**
 * Turns the text written by the AI into real files. The AI writes markdown for documents and slides, CSV for sheets;
 * ==text== is highlighted.
 */
object FileConvert {
    /** Formats that are not saved as the text itself. */
    val built = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "pdf", "rtf", "epub")

    /** File bytes for [built] formats. Null for everything else (saved as text). */
    fun build(name: String, content: String): ByteArray? {
        val title = name.substringBeforeLast('.')
        return when (name.substringAfterLast('.', "").lowercase()) {
            "docx" -> OfficeWriter.docx(content)
            "xlsx" -> OfficeWriter.xlsx(sheets(content))
            "pptx" -> SlideWriter.pptx(slides(content, title))
            "odt" -> OpenWriter.odt(content)
            "ods" -> OpenWriter.ods(sheets(content))
            "odp" -> OpenWriter.odp(slides(content, title))
            "pdf" -> PdfWriter.fromMarkdown(content)
            "rtf" -> BookWriter.rtf(content)
            "epub" -> BookWriter.epub(title, content)
            else -> null
        }
    }

    /** Characters that XML 1.0 forbids would make the file unreadable. */
    internal fun escape(s: String): String {
        val b = StringBuilder(s.length)
        for (c in s) {
            when {
                c == '&' -> b.append("&amp;")
                c == '<' -> b.append("&lt;")
                c == '>' -> b.append("&gt;")
                c == '"' -> b.append("&quot;")
                c >= ' ' && c != '\uFFFE' && c != '\uFFFF' -> b.append(c)
                c == '\t' || c == '\n' -> b.append(c)
            }
        }
        return b.toString()
    }

    /** The blocks of a document, without the empty lines. */
    internal fun blocks(content: String): List<MdBlock> = MarkdownParser.parse(content).filter { it != MdBlock.Blank }

    /** The styled pieces of one line. A bold or highlighted piece may hold other styles: they are kept too. */
    internal fun pieces(line: String): List<Piece> {
        fun walk(text: String, style: Piece): List<Piece> = MarkdownParser.inline(text).flatMap { part: MdInline ->
            val next = when (part.type) {
                MdInlineType.Bold -> style.copy(bold = true)
                MdInlineType.Italic -> style.copy(italic = true)
                MdInlineType.Underline -> style.copy(underline = true)
                MdInlineType.Strike -> style.copy(strike = true)
                MdInlineType.Mark -> style.copy(mark = true)
                MdInlineType.Code -> style.copy(code = true)
                MdInlineType.Url -> style.copy(link = part.url ?: MarkdownParser.cleanUrl(part.text))
                MdInlineType.Plain -> style
            }
            if (part.type == MdInlineType.Plain || part.type == MdInlineType.Code || part.text == text) {
                listOf(next.copy(text = part.text))
            } else {
                walk(part.text, next)
            }
        }
        return walk(line, Piece("")).filter { it.text.isNotEmpty() }
    }

    /** The line without its markdown signs. */
    internal fun plain(line: String): String = pieces(line).joinToString("") { it.text }

    /** Separator found on the first line: tab, ";" or ",". */
    fun parseCsv(src: String): List<List<String>> {
        val first = src.substringBefore('\n')
        val sep = if ('\t' in first) '\t' else if (';' in first && ',' !in first) ';' else ','
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        fun endCell() {
            row += cell.toString()
            cell.clear()
        }
        fun endRow() {
            endCell()
            if (row.any { it.isNotEmpty() }) rows += row
            row = mutableListOf()
        }
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                quoted && c == '"' && src.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                quoted -> cell.append(c)
                c == sep -> endCell()
                c == '\n' -> endRow()
                c != '\r' -> cell.append(c)
            }
            i++
        }
        endRow()
        return rows
    }

    private val computed = Regex("^[^=]* \\((=[A-Z]+\\(.*\\)|=[A-Z]+\\d+[-+*/].*)\\)$")

    private val sheetTitle = Regex("^#{1,3}\\s*(?:Sheet|Feuille|Hoja|Blatt)?\\s*:?\\s*(.+)$")

    /**
     * The sheets of a workbook: CSV text, or several of them each under a "# Sheet: name" line. A markdown table, which
     * models often write instead of CSV, is read too.
     */
    fun sheets(content: String): List<Sheet> {
        val out = mutableListOf<Sheet>()
        var name = ""
        val lines = mutableListOf<String>()
        fun end() {
            val text = lines.joinToString("\n").trim('\n')
            lines.clear()
            if (text.isBlank()) return
            val table = MarkdownParser.parse(text).filterIsInstance<MdBlock.Table>().firstOrNull()
            val read = if (table != null && text.trimStart().startsWith("|")) listOf(table.header) + table.rows else parseCsv(text)
            // A sheet that was read back shows "12 (=SUM(A1:A3))": the formula is what goes in the cell.
            val rows = read.map { row -> row.map { cell -> computed.find(cell)?.groupValues?.get(1) ?: cell } }
            out += Sheet(name.ifEmpty { "Sheet${out.size + 1}" }, rows)
        }
        for (line in content.lines()) {
            val title = if (line.startsWith("#")) sheetTitle.find(line.trim()) else null
            if (title != null) {
                end()
                name = title.groupValues[1].trim()
            } else {
                lines += line
            }
        }
        end()
        return out.ifEmpty { listOf(Sheet("Sheet1", emptyList())) }
    }

    /** Lines on one slide before it goes on to the next one. */
    private const val SLIDE_LINES = 9

    private val slideNumber = Regex("^(?:Slide|Diapo(?:sitive)?|Diapositiva|Folie)\\s*\\d+\\s*(?:[:–-]\\s*|$)", RegexOption.IGNORE_CASE)

    /** A new slide at each "#" or "##" heading and at each "---" line. */
    fun slides(content: String, title: String): List<Slide> {
        val out = mutableListOf<Slide>()
        var head: String? = null
        val body = mutableListOf<SlideLine>()
        fun end() {
            if (head == null && body.isEmpty()) return
            val name = head?.takeIf { it.isNotBlank() } ?: title
            body.chunked(SLIDE_LINES).ifEmpty { listOf(emptyList()) }.forEach { out += Slide(name, it) }
            head = null
            body.clear()
        }
        for (block in blocks(content)) {
            when (block) {
                MdBlock.Rule -> end()
                is MdBlock.Header -> if (block.level <= 2) {
                    end()
                    head = block.text.replace(slideNumber, "")
                } else {
                    body += SlideLine("**${block.text}**", bullet = false)
                }
                is MdBlock.Bullet -> body += SlideLine(block.text, depth = block.depth)
                is MdBlock.Numbered -> body += SlideLine("${block.number}. ${block.text}", depth = block.depth, bullet = false)
                is MdBlock.Table -> (listOf(block.header) + block.rows).forEach { body += SlideLine(it.joinToString("  |  "), bullet = false) }
                is MdBlock.Code -> block.text.lines().forEach { body += SlideLine("`$it`", bullet = false) }
                is MdBlock.Quote -> body += SlideLine(block.text, bullet = false)
                is MdBlock.Paragraph -> body += SlideLine(block.text, bullet = false)
                is MdBlock.Image, MdBlock.Blank -> Unit
            }
        }
        end()
        return out.ifEmpty { listOf(Slide(title, emptyList())) }
    }
}

/** A piece of a line with its style. */
internal data class Piece(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val mark: Boolean = false,
    val code: Boolean = false,
    val link: String? = null,
)

/** One sheet of a workbook. */
data class Sheet(val name: String, val rows: List<List<String>>)

/** One slide: its title and its lines (markdown inside each). */
data class Slide(val title: String, val lines: List<SlideLine>)

data class SlideLine(val text: String, val depth: Int = 0, val bullet: Boolean = true)
