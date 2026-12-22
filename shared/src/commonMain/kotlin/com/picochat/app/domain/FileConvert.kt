package com.picochat.app.domain

import com.picochat.app.util.Zip

/** Turns the text written by the AI into real docx / xlsx / pdf files. */
object FileConvert {
    /** File bytes for docx, xlsx and pdf. Null for everything else (saved as text). */
    fun build(name: String, content: String): ByteArray? = when (name.substringAfterLast('.', "").lowercase()) {
        "docx" -> docx(content)
        "xlsx" -> xlsx(content)
        "pdf" -> PdfWriter.fromMarkdown(content)
        else -> null
    }

    /** Characters that XML 1.0 forbids would make the file unreadable. */
    private fun escape(s: String): String = s.filter { it >= ' ' || it == '\t' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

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
                c == '"' -> quoted = !quoted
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

    /** Heading level (0 = text, 3 = "#", 2 = "##", 1 = "###") and the text of a Markdown line. */
    internal fun line(l: String): Pair<Int, String> {
        val t = l.trimEnd()
        val bullet = Regex("^\\s*[-*] ").find(t)
        return when {
            t.startsWith("### ") -> 1 to t.substring(4)
            t.startsWith("## ") -> 2 to t.substring(3)
            t.startsWith("# ") -> 3 to t.substring(2)
            bullet != null -> 0 to "• " + t.substring(bullet.range.last + 1)
            else -> 0 to t
        }
    }

    private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private fun contentTypes(vararg parts: Pair<String, String>): String =
        "$XML<Types xmlns=\"$PACKAGE/content-types\"><Default Extension=\"rels\" " +
            "ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            parts.joinToString("") { (name, type) ->
                "<Override PartName=\"$name\" ContentType=\"application/vnd.openxmlformats-officedocument.$type+xml\"/>"
            } + "</Types>"

    private fun relationship(type: String, target: String): String =
        "$XML<Relationships xmlns=\"$PACKAGE/relationships\"><Relationship Id=\"rId1\" Type=\"$OFFICE/$type\" Target=\"$target\"/></Relationships>"

    private fun runs(text: String, bold: Boolean, size: Int): String =
        text.replace("`", "").split("**").mapIndexed { i, part ->
            if (part.isEmpty()) return@mapIndexed ""
            val b = if (bold || i % 2 == 1) "<w:b/>" else ""
            "<w:r><w:rPr>$b<w:sz w:val=\"$size\"/></w:rPr><w:t xml:space=\"preserve\">${escape(part)}</w:t></w:r>"
        }.joinToString("")

    private fun docx(content: String): ByteArray {
        val body = content.lines().joinToString("") { l ->
            if (l.isBlank()) return@joinToString "<w:p/>"
            val (level, text) = line(l)
            val size = listOf(22, 26, 32, 40)[level]
            val space = if (level > 0) 120 else 60
            "<w:p><w:pPr><w:spacing w:after=\"$space\"/></w:pPr>${runs(text, level > 0, size)}</w:p>"
        }
        return Zip.build(
            linkedMapOf(
                "[Content_Types].xml" to contentTypes("/word/document.xml" to "wordprocessingml.document.main"),
                "_rels/.rels" to relationship("officeDocument", "word/document.xml"),
                "word/document.xml" to
                    "$XML<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body</w:body></w:document>",
            ),
        )
    }

    /** 0 -> "A", 26 -> "AA". */
    internal fun columnName(index: Int): String {
        var n = index + 1
        var s = ""
        while (n > 0) {
            s = 'A' + (n - 1) % 26 + s
            n = (n - 1) / 26
        }
        return s
    }

    private operator fun Char.plus(s: String): String = this.toString() + s

    private val plainNumber = Regex("-?(0|[1-9]\\d{0,14})(\\.\\d+)?")

    private fun xlsx(content: String): ByteArray {
        val rows = parseCsv(content).mapIndexed { r, row ->
            val cells = row.mapIndexed { c, v ->
                val ref = columnName(c) + "${r + 1}"
                if (plainNumber.matches(v.trim())) {
                    "<c r=\"$ref\"><v>${v.trim()}</v></c>"
                } else {
                    "<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escape(v)}</t></is></c>"
                }
            }
            "<row r=\"${r + 1}\">${cells.joinToString("")}</row>"
        }
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        return Zip.build(
            linkedMapOf(
                "[Content_Types].xml" to
                    contentTypes("/xl/workbook.xml" to "spreadsheetml.sheet.main", "/xl/worksheets/sheet1.xml" to "spreadsheetml.worksheet"),
                "_rels/.rels" to relationship("officeDocument", "xl/workbook.xml"),
                "xl/workbook.xml" to
                    "$XML<workbook xmlns=\"$main\" xmlns:r=\"$OFFICE\"><sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels" to relationship("worksheet", "worksheets/sheet1.xml"),
                "xl/worksheets/sheet1.xml" to "$XML<worksheet xmlns=\"$main\"><sheetData>${rows.joinToString("")}</sheetData></worksheet>",
            ),
        )
    }
}
