package com.picochat.app.domain

import com.picochat.app.ui.components.MdBlock
import com.picochat.app.util.Zip

internal const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
internal const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
internal const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

internal fun contentTypes(vararg parts: Pair<String, String>): String =
    "$XML<Types xmlns=\"$PACKAGE/content-types\"><Default Extension=\"rels\" " +
        "ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        parts.joinToString("") { (name, type) ->
            "<Override PartName=\"$name\" ContentType=\"application/vnd.openxmlformats-officedocument.$type+xml\"/>"
        } + "</Types>"

/** A relationships part: ids are rId1, rId2... in the order of [targets]. A target that is a web address is external. */
internal fun relationships(vararg targets: Pair<String, String>): String =
    "$XML<Relationships xmlns=\"$PACKAGE/relationships\">" + targets.mapIndexed { i, (type, target) ->
        val external = if (type == "hyperlink") " TargetMode=\"External\"" else ""
        "<Relationship Id=\"rId${i + 1}\" Type=\"$OFFICE/$type\" Target=\"${FileConvert.escape(target)}\"$external/>"
    }.joinToString("") + "</Relationships>"

/** Word documents and Excel workbooks. */
internal object OfficeWriter {
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    fun docx(content: String): ByteArray {
        val links = mutableListOf<String>()

        fun run(p: Piece, bold: Boolean): String {
            val style = buildString {
                if (p.code) append("<w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\"/>")
                if (p.bold || bold) append("<w:b/>")
                if (p.italic) append("<w:i/>")
                if (p.strike) append("<w:strike/>")
                if (p.link != null) append("<w:color w:val=\"0563C1\"/>")
                if (p.mark) append("<w:highlight w:val=\"yellow\"/>")
                if (p.underline || p.link != null) append("<w:u w:val=\"single\"/>")
            }
            return "<w:r><w:rPr>$style</w:rPr><w:t xml:space=\"preserve\">${FileConvert.escape(p.text)}</w:t></w:r>"
        }

        fun runs(line: String, bold: Boolean = false): String = FileConvert.pieces(line).joinToString("") { p ->
            val url = p.link ?: return@joinToString run(p, bold)
            links += url
            "<w:hyperlink r:id=\"rId${links.size + 2}\">${run(p, bold)}</w:hyperlink>"
        }

        fun paragraph(line: String, properties: String = "", bold: Boolean = false) =
            "<w:p>${if (properties.isEmpty()) "" else "<w:pPr>$properties</w:pPr>"}${runs(line, bold)}</w:p>"

        fun style(name: String) = "<w:pStyle w:val=\"$name\"/>"

        fun table(t: MdBlock.Table): String {
            val columns = maxOf(1, t.header.size)
            val width = 9000 / columns
            val border = "w:val=\"single\" w:sz=\"4\" w:color=\"A0A0A0\""
            val rows = (listOf(t.header) + t.rows).mapIndexed { r, row ->
                "<w:tr>" + (0 until columns).joinToString("") { c ->
                    val fill = if (r == 0) "<w:shd w:val=\"clear\" w:fill=\"E8EEF7\"/>" else ""
                    "<w:tc><w:tcPr><w:tcW w:w=\"$width\" w:type=\"dxa\"/>$fill</w:tcPr>${paragraph(row.getOrElse(c) { "" }, bold = r == 0)}</w:tc>"
                } + "</w:tr>"
            }.joinToString("")
            return "<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/><w:tblBorders><w:top $border/><w:left $border/><w:bottom $border/>" +
                "<w:right $border/><w:insideH $border/><w:insideV $border/></w:tblBorders></w:tblPr><w:tblGrid>" +
                "<w:gridCol w:w=\"$width\"/>".repeat(columns) + "</w:tblGrid>$rows</w:tbl><w:p/>"
        }

        val body = FileConvert.blocks(content).joinToString("") { block ->
            when (block) {
                is MdBlock.Header -> paragraph(block.text, style("Heading${block.level.coerceAtMost(3)}"))
                is MdBlock.Bullet -> paragraph(
                    (when (block.checked) { true -> "☑ "; false -> "☐ "; null -> "" }) + block.text,
                    style("ListParagraph") + "<w:numPr><w:ilvl w:val=\"${block.depth}\"/><w:numId w:val=\"1\"/></w:numPr>",
                )
                // The number is written as text: several lists then keep their own numbering.
                is MdBlock.Numbered -> paragraph(
                    "${block.number}. ${block.text}",
                    style("ListParagraph") + "<w:ind w:left=\"${720 + 360 * block.depth}\" w:hanging=\"360\"/>",
                )
                is MdBlock.Quote -> paragraph(block.text, style("Quote"))
                is MdBlock.Code -> block.text.lines().joinToString("") {
                    "<w:p><w:pPr>${style("Code")}</w:pPr><w:r><w:t xml:space=\"preserve\">${FileConvert.escape(it)}</w:t></w:r></w:p>"
                }
                is MdBlock.Table -> table(block)
                MdBlock.Rule -> "<w:p><w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:color=\"A0A0A0\"/></w:pBdr></w:pPr></w:p>"
                is MdBlock.Image -> paragraph(block.url)
                is MdBlock.Paragraph -> paragraph(block.text)
                MdBlock.Blank -> ""
            }
        }

        val styles = buildString {
            append("$XML<w:styles xmlns:w=\"$W\"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\"/>")
            append("<w:sz w:val=\"22\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"120\"/></w:pPr></w:pPrDefault></w:docDefaults>")
            append("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>")
            for ((level, size) in listOf(1 to 36, 2 to 30, 3 to 26)) {
                append("<w:style w:type=\"paragraph\" w:styleId=\"Heading$level\"><w:name w:val=\"heading $level\"/><w:basedOn w:val=\"Normal\"/>")
                append("<w:next w:val=\"Normal\"/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/><w:outlineLvl w:val=\"${level - 1}\"/></w:pPr>")
                append("<w:rPr><w:b/><w:color w:val=\"1F3864\"/><w:sz w:val=\"$size\"/></w:rPr></w:style>")
            }
            append("<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/>")
            append("<w:pPr><w:spacing w:after=\"60\"/></w:pPr></w:style>")
            append("<w:style w:type=\"paragraph\" w:styleId=\"Quote\"><w:name w:val=\"Quote\"/><w:basedOn w:val=\"Normal\"/>")
            append("<w:pPr><w:ind w:left=\"567\"/></w:pPr><w:rPr><w:i/><w:color w:val=\"555555\"/></w:rPr></w:style>")
            append("<w:style w:type=\"paragraph\" w:styleId=\"Code\"><w:name w:val=\"Code\"/><w:basedOn w:val=\"Normal\"/>")
            append("<w:pPr><w:shd w:val=\"clear\" w:fill=\"F2F2F2\"/><w:spacing w:after=\"0\"/></w:pPr>")
            append("<w:rPr><w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\"/><w:sz w:val=\"19\"/></w:rPr></w:style></w:styles>")
        }
        val numbering = "$XML<w:numbering xmlns:w=\"$W\"><w:abstractNum w:abstractNumId=\"0\">" + (0..4).joinToString("") { level ->
            "<w:lvl w:ilvl=\"$level\"><w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"${if (level % 2 == 0) "•" else "◦"}\"/>" +
                "<w:pPr><w:ind w:left=\"${720 * (level + 1)}\" w:hanging=\"360\"/></w:pPr></w:lvl>"
        } + "</w:abstractNum><w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num></w:numbering>"

        return Zip.build(
            linkedMapOf(
                "[Content_Types].xml" to contentTypes(
                    "/word/document.xml" to "wordprocessingml.document.main",
                    "/word/styles.xml" to "wordprocessingml.styles",
                    "/word/numbering.xml" to "wordprocessingml.numbering",
                ),
                "_rels/.rels" to relationships("officeDocument" to "word/document.xml"),
                "word/styles.xml" to styles,
                "word/numbering.xml" to numbering,
                "word/_rels/document.xml.rels" to relationships(
                    "styles" to "styles.xml", "numbering" to "numbering.xml", *links.map { "hyperlink" to it }.toTypedArray(),
                ),
                "word/document.xml" to "$XML<w:document xmlns:w=\"$W\" xmlns:r=\"$OFFICE\"><w:body>$body<w:sectPr>" +
                    "<w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" " +
                    "w:header=\"709\" w:footer=\"709\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>",
            ),
        )
    }

    /** 0 -> "A", 26 -> "AA". */
    fun columnName(index: Int): String {
        var n = index + 1
        var s = ""
        while (n > 0) {
            s = ('A' + (n - 1) % 26).toString() + s
            n = (n - 1) / 26
        }
        return s
    }

    val plainNumber = Regex("-?(0|[1-9]\\d{0,14})(\\.\\d+)?")

    /** Excel refuses these characters in a sheet name, two sheets with the same name, and more than 31 characters. */
    private fun sheetNames(sheets: List<Sheet>): List<String> {
        val used = mutableSetOf<String>()
        return sheets.mapIndexed { i, sheet ->
            var name = sheet.name.replace(Regex("[\\\\/*?:\\[\\]]"), " ").trim().take(28).ifEmpty { "Sheet${i + 1}" }
            if (!used.add(name.lowercase())) name = "$name ${i + 1}".also { used.add(it.lowercase()) }
            name
        }
    }

    fun xlsx(sheets: List<Sheet>): ByteArray {
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        // Styles: 0 usual, 1 first row, 2 highlighted.
        val styles = "$XML<styleSheet xmlns=\"$main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
            "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill>" +
            "<fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFF200\"/></patternFill></fill></fills>" +
            "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf/></cellStyleXfs>" +
            "<cellXfs count=\"3\"><xf xfId=\"0\"/><xf xfId=\"0\" fontId=\"1\" applyFont=\"1\"/><xf xfId=\"0\" fillId=\"2\" applyFill=\"1\"/></cellXfs></styleSheet>"

        fun sheet(rows: List<List<String>>): String {
            val columns = rows.maxOfOrNull { it.size } ?: 0
            val widths = (0 until columns).joinToString("") { c ->
                val longest = rows.maxOf { FileConvert.plain(it.getOrElse(c) { "" }).length }
                "<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"${(longest + 3).coerceIn(9, 60)}\" customWidth=\"1\"/>"
            }
            val data = rows.mapIndexed { r, row ->
                val cells = row.mapIndexed { c, raw ->
                    val ref = columnName(c) + "${r + 1}"
                    val marked = raw.startsWith("==") && raw.endsWith("==") && raw.length > 4
                    val v = if (marked || "**" in raw) FileConvert.plain(raw) else raw
                    val style = if (marked) " s=\"2\"" else if (r == 0 && rows.size > 1) " s=\"1\"" else ""
                    when {
                        plainNumber.matches(v.trim()) -> "<c r=\"$ref\"$style><v>${v.trim()}</v></c>"
                        // "=SUM(B2:B9)" is a formula: the spreadsheet computes it.
                        v.length > 1 && v.startsWith("=") && !v.startsWith("==") -> "<c r=\"$ref\"$style><f>${FileConvert.escape(v.drop(1))}</f></c>"
                        else -> "<c r=\"$ref\"$style t=\"inlineStr\"><is><t xml:space=\"preserve\">${FileConvert.escape(v)}</t></is></c>"
                    }
                }
                "<row r=\"${r + 1}\">${cells.joinToString("")}</row>"
            }
            val cols = if (widths.isEmpty()) "" else "<cols>$widths</cols>"
            return "$XML<worksheet xmlns=\"$main\">$cols<sheetData>${data.joinToString("")}</sheetData></worksheet>"
        }

        val names = sheetNames(sheets)
        val files = linkedMapOf(
            "[Content_Types].xml" to contentTypes(
                "/xl/workbook.xml" to "spreadsheetml.sheet.main",
                "/xl/styles.xml" to "spreadsheetml.styles",
                *sheets.indices.map { "/xl/worksheets/sheet${it + 1}.xml" to "spreadsheetml.worksheet" }.toTypedArray(),
            ),
            "_rels/.rels" to relationships("officeDocument" to "xl/workbook.xml"),
            "xl/workbook.xml" to "$XML<workbook xmlns=\"$main\" xmlns:r=\"$OFFICE\"><sheets>" + names.mapIndexed { i, name ->
                "<sheet name=\"${FileConvert.escape(name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>"
            }.joinToString("") + "</sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to relationships(
                *sheets.indices.map { "worksheet" to "worksheets/sheet${it + 1}.xml" }.toTypedArray(), "styles" to "styles.xml",
            ),
            "xl/styles.xml" to styles,
        )
        sheets.forEachIndexed { i, s -> files["xl/worksheets/sheet${i + 1}.xml"] = sheet(s.rows) }
        return Zip.build(files)
    }
}
