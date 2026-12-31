package com.picochat.app.domain

import com.picochat.app.util.Zip

/**
 * Reads office documents and books back into what the AI writes: markdown for text, "# Sheet:" then tab separated rows
 * for workbooks, "# Slide n" for presentations. The viewer and the AI read the same thing.
 */
internal object DocRead {
    /** Formats made of zipped XML. */
    val zipped = listOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "epub")

    fun read(ext: String, zip: Zip.Archive): String = when (ext) {
        "docx" -> docx(zip)
        "pptx" -> pptx(zip)
        "xlsx" -> xlsx(zip)
        "odt" -> openText(zip)
        "ods" -> openSheets(zip)
        "odp" -> openSlides(zip)
        "epub" -> epub(zip)
        else -> ""
    }

    fun xml(zip: Zip.Archive, name: String): XmlNode = XmlNode.parse(zip.text(name).orEmpty())

    fun number(name: String): Int = Regex("\\d+").find(name.substringAfterLast('/'))?.value?.toIntOrNull() ?: 0

    fun numbered(names: List<String>, pattern: String): List<String> {
        val re = Regex(pattern)
        return names.filter { re.matches(it) }.sortedBy(::number)
    }

    // ---- Styled text

    private data class Run(val text: String, val bold: Boolean, val italic: Boolean, val mark: Boolean, val strike: Boolean = false)

    /** Runs of the same style are one piece of markdown: "**Hel****lo**" would not be read. */
    private fun markdown(runs: List<Run>): String {
        val merged = mutableListOf<Run>()
        for (r in runs) {
            if (r.text.isEmpty()) continue
            val last = merged.lastOrNull()
            if (last != null && last.copy(text = "") == r.copy(text = "")) merged[merged.lastIndex] = last.copy(text = last.text + r.text) else merged += r
        }
        return merged.joinToString("") { r ->
            val inner = r.text.trim()
            if (inner.isEmpty()) return@joinToString r.text
            var out = inner
            if (r.italic) out = "*$out*"
            if (r.bold) out = "**$out**"
            if (r.strike) out = "~~$out~~"
            if (r.mark) out = "==$out=="
            r.text.takeWhile { it.isWhitespace() } + out + r.text.takeLastWhile { it.isWhitespace() }
        }
    }

    private fun table(rows: List<List<String>>): String {
        val columns = rows.maxOfOrNull { it.size } ?: return ""
        fun line(row: List<String>) = "| " + (0 until columns).joinToString(" | ") { row.getOrElse(it) { "" }.replace("|", "/").replace('\n', ' ') } + " |"
        return (listOf(line(rows[0]), "|" + " --- |".repeat(columns)) + rows.drop(1).map(::line)).joinToString("\n")
    }

    // ---- Word

    private fun on(properties: XmlNode?, tag: String): Boolean {
        val node = properties?.child(tag) ?: return false
        val value = node.attribute("w:val") ?: return true
        return value != "false" && value != "0" && value != "none"
    }

    private fun wordRuns(node: XmlNode, out: MutableList<Run>) {
        for (child in node.children) {
            if (child.name != "w:r") {
                if (child.name != "w:pPr" && child.name != "w:del") wordRuns(child, out)
                continue
            }
            val properties = child.child("w:rPr")
            val text = StringBuilder()
            for (part in child.children) {
                when (part.name) {
                    "w:t" -> text.append(part.text)
                    "w:tab" -> text.append('\t')
                    "w:br", "w:cr" -> text.append('\n')
                    "w:drawing", "w:pict" -> wordRuns(part, out) // text boxes
                }
            }
            val fill = properties?.child("w:shd")?.attribute("w:fill")?.uppercase()
            out += Run(
                text.toString(), on(properties, "w:b"), on(properties, "w:i"),
                on(properties, "w:highlight") || fill == "FFFF00" || fill == "FFF200", on(properties, "w:strike"),
            )
        }
    }

    private val headingStyle = Regex("(?:Heading|Titre|Ttulo|berschrift)\\s*(\\d)", RegexOption.IGNORE_CASE)

    private fun wordParagraph(p: XmlNode): String {
        val properties = p.child("w:pPr")
        val style = properties?.child("w:pStyle")?.attribute("w:val").orEmpty()
        val level = headingStyle.find(style)?.groupValues?.get(1)?.toIntOrNull() ?: if (style == "Title" || style == "Titre") 1 else 0
        val runs = mutableListOf<Run>()
        wordRuns(p, runs)
        // A heading is bold already.
        val text = markdown(if (level > 0) runs.map { it.copy(bold = false) } else runs)
        if (text.isBlank()) return ""
        if (level > 0) return "#".repeat(level.coerceAtMost(6)) + " " + text.trim()
        val numbering = properties?.child("w:numPr")
        if (numbering != null) {
            val depth = numbering.child("w:ilvl")?.attribute("w:val")?.toIntOrNull() ?: 0
            return "  ".repeat(depth.coerceIn(0, 4)) + "- " + text.trim()
        }
        return when (style) {
            "Quote" -> "> $text"
            else -> text
        }
    }

    private fun docx(zip: Zip.Archive): String {
        val body = xml(zip, "word/document.xml").first("w:body") ?: return ""
        val out = StringBuilder()
        var code = false
        fun fence(now: Boolean) {
            if (now != code) out.append(if (now) "```text\n" else "```\n")
            code = now
        }
        fun walk(node: XmlNode) {
            for (child in node.children) {
                when (child.name) {
                    "w:p" -> {
                        if (child.child("w:pPr")?.child("w:pStyle")?.attribute("w:val") == "Code") {
                            fence(true)
                            out.append(child.all("w:t").joinToString("") { it.text }).append('\n')
                        } else {
                            fence(false)
                            out.append(wordParagraph(child)).append('\n')
                        }
                    }
                    "w:tbl" -> {
                        fence(false)
                        val rows = child.children.filter { it.name == "w:tr" }.map { row ->
                            row.children.filter { it.name == "w:tc" }.mapIndexed { _, cell ->
                                cell.all("w:p").joinToString(" ") { p ->
                                    val runs = mutableListOf<Run>()
                                    wordRuns(p, runs)
                                    markdown(runs.map { it.copy(bold = false) })
                                }.trim()
                            }
                        }
                        out.append('\n').append(table(rows)).append("\n\n")
                    }
                    else -> walk(child)
                }
            }
        }
        walk(body)
        fence(false)
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim('\n')
    }

    // ---- Presentations

    private fun slideText(slides: List<List<String>>): String =
        slides.mapIndexed { i, lines -> "# Slide ${i + 1}\n" + lines.joinToString("\n") }.joinToString("\n\n")

    private fun pptx(zip: Zip.Archive): String = slideText(
        numbered(zip.names, "ppt/slides/slide\\d+\\.xml").map { name ->
            xml(zip, name).all("a:p").mapNotNull { p ->
                p.all("a:t").joinToString("") { it.text }.takeIf { it.isNotBlank() }
            }
        },
    )

    // ---- Workbooks

    /** "BC12" -> 55 (columns count from 1). */
    fun columnIndex(ref: String): Int = ref.takeWhile { it in 'A'..'Z' }.fold(0) { n, c -> n * 26 + (c - 'A' + 1) }

    private const val MAX_COLUMNS = 500
    private const val MAX_ROWS = 20_000

    private fun sheetText(sheets: List<Pair<String, List<String>>>): String =
        sheets.joinToString("") { (name, rows) -> "# Sheet: $name\n" + rows.joinToString("") { "$it\n" } }

    private fun cellText(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    private fun xlsx(zip: Zip.Archive): String {
        val shared = xml(zip, "xl/sharedStrings.xml").all("si").map { si -> si.all("t").joinToString("") { it.text } }
        val titles = xml(zip, "xl/workbook.xml").all("sheet").map { it.attribute("name").orEmpty() }
        return sheetText(
            numbered(zip.names, "xl/worksheets/sheet\\d+\\.xml").mapIndexed { i, name ->
                val rows = xml(zip, name).all("row").take(MAX_ROWS).map { row ->
                    val cells = mutableListOf<String>()
                    for (c in row.children.filter { it.name == "c" }) {
                        val value = c.child("v")?.text.orEmpty()
                        val shown = when (c.attribute("t")) {
                            "s" -> value.toIntOrNull()?.let(shared::getOrNull).orEmpty()
                            "inlineStr" -> c.all("t").joinToString("") { it.text }
                            else -> value
                        }
                        val formula = c.child("f")?.text?.takeIf { it.isNotEmpty() }?.let { if (shown.isEmpty()) "=$it" else "$shown (=$it)" }
                        val column = columnIndex(c.attribute("r").orEmpty())
                        while (cells.size < minOf(column, MAX_COLUMNS) - 1) cells += ""
                        cells += cellText(formula ?: shown)
                    }
                    cells.joinToString("\t")
                }
                (titles.getOrNull(i) ?: "Sheet${i + 1}") to rows
            },
        )
    }

    // ---- OpenDocument

    private class OpenStyle(val bold: Boolean, val italic: Boolean, val mark: Boolean)

    private fun openStyles(root: XmlNode): Map<String, OpenStyle> = root.all("style:style").associate { style ->
        val p = style.child("style:text-properties")
        val background = p?.attribute("fo:background-color")?.lowercase()
        style.attribute("style:name").orEmpty() to OpenStyle(
            p?.attribute("fo:font-weight") == "bold", p?.attribute("fo:font-style") == "italic",
            background != null && background != "transparent" && background != "#ffffff",
        )
    }

    private fun openRuns(node: XmlNode, styles: Map<String, OpenStyle>, style: OpenStyle?, out: MutableList<Run>) {
        for (child in node.children) {
            fun add(text: String) {
                out += Run(text, style?.bold == true, style?.italic == true, style?.mark == true)
            }
            when (child.name) {
                "" -> add(child.text)
                "text:s" -> add(" ".repeat((child.attribute("text:c")?.toIntOrNull() ?: 1).coerceIn(1, 200)))
                "text:tab" -> add("\t")
                "text:line-break" -> add("\n")
                "text:span" -> openRuns(child, styles, styles[child.attribute("text:style-name")] ?: style, out)
                "office:annotation" -> Unit
                else -> openRuns(child, styles, style, out)
            }
        }
    }

    private fun openLine(node: XmlNode, styles: Map<String, OpenStyle>): String {
        val runs = mutableListOf<Run>()
        openRuns(node, styles, null, runs)
        return markdown(runs)
    }

    private fun openText(zip: Zip.Archive): String {
        val root = xml(zip, "content.xml")
        val styles = openStyles(root)
        val body = root.first("office:text") ?: return ""
        val out = StringBuilder()
        fun walk(node: XmlNode, depth: Int) {
            for (child in node.children) {
                when (child.name) {
                    "text:h" -> {
                        val level = child.attribute("text:outline-level")?.toIntOrNull() ?: 1
                        out.append("#".repeat(level.coerceIn(1, 6))).append(' ').append(openLine(child, styles)).append('\n')
                    }
                    "text:p" -> {
                        val line = openLine(child, styles)
                        if (depth > 0) out.append("  ".repeat((depth - 1).coerceAtMost(4))).append("- ")
                        out.append(line).append('\n')
                    }
                    "text:list" -> walk(child, depth + 1)
                    "table:table" -> out.append('\n').append(table(openRows(child, styles))).append("\n\n")
                    else -> walk(child, depth)
                }
            }
        }
        walk(body, 0)
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim('\n')
    }

    private fun openRows(table: XmlNode, styles: Map<String, OpenStyle>): List<List<String>> =
        table.all("table:table-row").take(MAX_ROWS).map { row ->
            val cells = mutableListOf<String>()
            for (cell in row.children.filter { it.name == "table:table-cell" || it.name == "table:covered-table-cell" }) {
                val shown = cell.children.filter { it.name == "text:p" }.joinToString(" ") { openLine(it, styles) }
                // "of:=SUM([.A1:.A3])" -> "=SUM(A1:A3)"
                val formula = cell.attribute("table:formula")?.substringAfter(':')?.replace("[.", "")?.replace(":.", ":")?.replace("]", "")
                val text = when {
                    formula == null -> shown
                    shown.isEmpty() -> formula
                    else -> "$shown ($formula)"
                }
                val repeat = (cell.attribute("table:number-columns-repeated")?.toIntOrNull() ?: 1).coerceAtLeast(1)
                repeat(minOf(repeat, MAX_COLUMNS - cells.size)) { cells += cellText(text) }
            }
            while (cells.isNotEmpty() && cells.last().isEmpty()) cells.removeAt(cells.lastIndex)
            cells
        }.dropLastWhile { it.isEmpty() }

    private fun openSheets(zip: Zip.Archive): String {
        val root = xml(zip, "content.xml")
        val styles = openStyles(root)
        return sheetText(
            root.all("table:table").map { t -> t.attribute("table:name").orEmpty() to openRows(t, styles).map { it.joinToString("\t") } },
        )
    }

    private fun openSlides(zip: Zip.Archive): String {
        val root = xml(zip, "content.xml")
        val styles = openStyles(root)
        return slideText(
            root.all("draw:page").map { page -> page.all("text:p").map { openLine(it, styles) }.filter { it.isNotBlank() } },
        )
    }

    // ---- Books

    private fun inline(node: XmlNode): String = buildString {
        for (child in node.children) {
            val tag = child.name.substringAfterLast(':')
            when (tag) {
                "" -> append(child.text.replace(Regex("\\s+"), " "))
                "br" -> append('\n')
                "b", "strong" -> append(wrap("**", inline(child)))
                "i", "em" -> append(wrap("*", inline(child)))
                "mark" -> append(wrap("==", inline(child)))
                "script", "style" -> Unit
                else -> append(inline(child))
            }
        }
    }

    private fun wrap(sign: String, text: String) = if (text.isBlank()) text else "$sign${text.trim()}$sign"

    private val headingTag = Regex("h([1-6])")
    private val blockTags = setOf("p", "div", "li", "blockquote", "pre", "table", "ul", "ol", "section", "article", "body", "nav", "figure", "header")

    private fun page(node: XmlNode, out: StringBuilder, depth: Int) {
        for (child in node.children) {
            val tag = child.name.substringAfterLast(':')
            val heading = headingTag.matchEntire(tag)
            val nested = child.children.any { it.name.substringAfterLast(':') in blockTags || headingTag.matches(it.name.substringAfterLast(':')) }
            when {
                heading != null -> out.append("\n").append("#".repeat(heading.groupValues[1].toInt())).append(' ').append(inline(child).trim()).append("\n\n")
                tag == "pre" -> out.append("```\n").append(child.text.trim('\n')).append("\n```\n\n")
                tag == "table" -> out.append(table(child.all("tr").map { row -> row.children.filter { it.name.endsWith("th") || it.name.endsWith("td") }.map { inline(it).trim() } }))
                    .append("\n\n")
                tag == "ul" || tag == "ol" || tag == "nav" -> page(child, out, depth + 1)
                tag == "li" -> {
                    val text = if (nested) child.children.filter { it.name.substringAfterLast(':') !in setOf("ul", "ol") }.joinToString("") { inline(XmlNode("x", children = mutableListOf(it))) } else inline(child)
                    out.append("  ".repeat((depth - 1).coerceIn(0, 4))).append("- ").append(text.trim()).append('\n')
                    child.children.filter { it.name.substringAfterLast(':') in setOf("ul", "ol") }.forEach { page(it, out, depth + 1) }
                }
                tag == "head" || tag == "script" || tag == "style" -> Unit
                nested || child.name.isNotEmpty() && tag in setOf("html", "body", "section", "article", "div") && nested -> page(child, out, depth)
                tag == "p" || tag == "blockquote" || tag == "div" -> inline(child).trim().takeIf { it.isNotEmpty() }?.let {
                    out.append(if (tag == "blockquote") "> $it" else it).append("\n\n")
                }
                child.name.isEmpty() -> child.text.trim().takeIf { it.isNotEmpty() }?.let { out.append(it).append("\n\n") }
                else -> page(child, out, depth)
            }
        }
    }

    private const val MAX_BOOK = 1_500_000

    private fun epub(zip: Zip.Archive): String {
        val rootFile = xml(zip, "META-INF/container.xml").first("rootfile")?.attribute("full-path") ?: return ""
        val folder = rootFile.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val opf = xml(zip, rootFile)
        val items = opf.all("item").associate { it.attribute("id").orEmpty() to it.attribute("href").orEmpty() }
        val out = StringBuilder()
        for (ref in opf.all("itemref")) {
            val href = items[ref.attribute("idref")] ?: continue
            val chapter = xml(zip, folder + href.substringBefore('#'))
            page(chapter.first("body") ?: chapter, out, 0)
            out.append('\n')
            if (out.length > MAX_BOOK) break
        }
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim('\n')
    }

    // ---- Rich text

    private val rtfToken = Regex("\\\\([a-z]+)(-?\\d+)? ?|\\\\'([0-9a-fA-F]{2})|\\\\(.)|([{}])|([^\\\\{}]+)", RegexOption.DOT_MATCHES_ALL)
    private val rtfSkipped = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "object", "themedata", "listtable", "rsidtbl")

    /** The words and paragraphs of an RTF file, with what is bold, italic or highlighted. */
    fun rtf(source: String): String {
        data class State(var bold: Boolean = false, var italic: Boolean = false, var mark: Boolean = false, var skip: Boolean = false)
        val stack = mutableListOf(State())
        val out = StringBuilder()
        var runs = mutableListOf<Run>()
        var fallback = 0
        fun add(text: String) {
            val s = stack.last()
            if (!s.skip && text.isNotEmpty()) runs += Run(text, s.bold, s.italic, s.mark)
        }
        fun paragraph() {
            out.append(markdown(runs)).append("\n\n")
            runs = mutableListOf()
        }
        for (m in rtfToken.findAll(source)) {
            val (word, argument, hex, symbol, brace, text) = m.destructured
            val s = stack.last()
            when {
                brace == "{" -> stack += s.copy()
                brace == "}" -> if (stack.size > 1) stack.removeAt(stack.lastIndex)
                word.isNotEmpty() -> when (word) {
                    "par" -> if (!s.skip) paragraph()
                    "line" -> add("\n")
                    "tab" -> add("\t")
                    "b" -> s.bold = argument != "0"
                    "i" -> s.italic = argument != "0"
                    "highlight" -> s.mark = argument != "0"
                    "bullet" -> add("•")
                    "u" -> argument.toIntOrNull()?.let {
                        add(it.toChar().toString())
                        fallback = 1 // the "?" written for old readers
                    }
                    in rtfSkipped -> s.skip = true
                }
                hex.isNotEmpty() -> if (fallback > 0) fallback-- else add(hex.toInt(16).toChar().toString())
                symbol == "*" -> s.skip = true
                symbol.isNotEmpty() -> if (symbol == "\\" || symbol == "{" || symbol == "}") add(symbol)
                else -> {
                    var t = text.replace("\r", "").replace("\n", "")
                    if (fallback > 0 && t.isNotEmpty()) {
                        t = t.drop(1)
                        fallback = 0
                    }
                    add(t)
                }
            }
        }
        if (runs.isNotEmpty()) paragraph()
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
