package com.picochat.app.domain

import com.picochat.app.ui.components.MdBlock
import com.picochat.app.util.Zip

/** OpenDocument files (LibreOffice): text, sheet and slides. */
internal object OpenWriter {
    private const val OASIS = "urn:oasis:names:tc:opendocument:xmlns"
    private const val NS = "xmlns:office=\"$OASIS:office:1.0\" xmlns:text=\"$OASIS:text:1.0\" xmlns:table=\"$OASIS:table:1.0\" " +
        "xmlns:style=\"$OASIS:style:1.0\" xmlns:of=\"$OASIS:of:1.2\" xmlns:fo=\"$OASIS:xsl-fo-compatible:1.0\" xmlns:draw=\"$OASIS:drawing:1.0\" " +
        "xmlns:presentation=\"$OASIS:presentation:1.0\" xmlns:svg=\"$OASIS:svg-compatible:1.0\" xmlns:xlink=\"http://www.w3.org/1999/xlink\""

    private fun textStyle(name: String, properties: String) =
        "<style:style style:name=\"$name\" style:family=\"text\"><style:text-properties $properties/></style:style>"

    // One style for each combination of bold, italic, highlight and code.
    private val textStyles = (1..15).joinToString("") { n ->
        textStyle(
            "T$n",
            listOfNotNull(
                "fo:font-weight=\"bold\"".takeIf { n and 1 != 0 },
                "fo:font-style=\"italic\"".takeIf { n and 2 != 0 },
                "fo:background-color=\"#fff200\"".takeIf { n and 4 != 0 },
                "style:font-name=\"Courier New\" fo:font-family=\"'Courier New'\"".takeIf { n and 8 != 0 },
            ).joinToString(" "),
        )
    }

    /** Spaces after the first one, and tabs, are lost in XML text: the format has its own marks for them. */
    private fun spaces(s: String): String = FileConvert.escape(s)
        .replace(Regex(" {2,}")) { " <text:s text:c=\"${it.value.length - 1}\"/>" }
        .replace("\t", "<text:tab/>")

    private fun spans(line: String): String = FileConvert.pieces(line).joinToString("") { p ->
        val n = (if (p.bold) 1 else 0) or (if (p.italic) 2 else 0) or (if (p.mark) 4 else 0) or (if (p.code) 8 else 0)
        val text = if (n == 0) spaces(p.text) else "<text:span text:style-name=\"T$n\">${spaces(p.text)}</text:span>"
        if (p.link == null) text else "<text:a xlink:type=\"simple\" xlink:href=\"${FileConvert.escape(p.link)}\">$text</text:a>"
    }

    private fun paragraph(line: String, style: String = "") =
        "<text:p${if (style.isEmpty()) "" else " text:style-name=\"$style\""}>${spans(line)}</text:p>"

    private fun pack(kind: String, content: String, styles: String? = null): ByteArray {
        val type = "application/vnd.oasis.opendocument.$kind"
        val parts = listOfNotNull("content.xml" to content, styles?.let { "styles.xml" to it })
        val manifest = "$XML<manifest:manifest xmlns:manifest=\"$OASIS:manifest:1.0\" manifest:version=\"1.2\">" +
            "<manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"$type\"/>" +
            parts.joinToString("") { "<manifest:file-entry manifest:full-path=\"${it.first}\" manifest:media-type=\"text/xml\"/>" } +
            "</manifest:manifest>"
        // "mimetype" must be the first file of the archive, stored as it is.
        return Zip.pack(
            (listOf("mimetype" to type) + parts + ("META-INF/manifest.xml" to manifest)).map { it.first to it.second.encodeToByteArray() },
        )
    }

    private fun document(automatic: String, body: String) =
        "$XML<office:document-content $NS office:version=\"1.2\"><office:automatic-styles>$automatic</office:automatic-styles>" +
            "<office:body>$body</office:body></office:document-content>"

    private fun table(name: String, rows: List<List<String>>, cell: (String, Int) -> String): String {
        val columns = maxOf(1, rows.maxOfOrNull { it.size } ?: 0)
        return "<table:table table:name=\"${FileConvert.escape(name)}\"><table:table-column table:number-columns-repeated=\"$columns\"/>" +
            rows.mapIndexed { r, row ->
                "<table:table-row>" + (0 until columns).joinToString("") { cell(row.getOrElse(it) { "" }, r) } + "</table:table-row>"
            }.joinToString("") + "</table:table>"
    }

    fun odt(content: String): ByteArray {
        val heading = listOf(1 to "18pt", 2 to "15pt", 3 to "13pt").joinToString("") { (level, size) ->
            "<style:style style:name=\"H$level\" style:family=\"paragraph\"><style:paragraph-properties fo:margin-top=\"0.4cm\" fo:margin-bottom=\"0.2cm\"/>" +
                "<style:text-properties fo:font-size=\"$size\" fo:font-weight=\"bold\" fo:color=\"#1f3864\"/></style:style>"
        }
        val other = "<style:style style:name=\"Code\" style:family=\"paragraph\"><style:paragraph-properties fo:background-color=\"#f2f2f2\"/>" +
            "<style:text-properties style:font-name=\"Courier New\" fo:font-family=\"'Courier New'\" fo:font-size=\"10pt\"/></style:style>" +
            "<style:style style:name=\"Quote\" style:family=\"paragraph\"><style:paragraph-properties fo:margin-left=\"1cm\"/>" +
            "<style:text-properties fo:font-style=\"italic\"/></style:style>" +
            "<style:style style:name=\"Cell\" style:family=\"table-cell\"><style:table-cell-properties fo:border=\"0.5pt solid #a0a0a0\" fo:padding=\"0.1cm\"/></style:style>"
        var tables = 0
        val body = FileConvert.blocks(content).joinToString("") { block ->
            when (block) {
                is MdBlock.Header -> "<text:h text:style-name=\"H${block.level.coerceAtMost(3)}\" text:outline-level=\"${block.level}\">${spans(block.text)}</text:h>"
                is MdBlock.Bullet -> paragraph("    ".repeat(block.depth) + "•  " + block.text)
                is MdBlock.Numbered -> paragraph("    ".repeat(block.depth) + "${block.number}. " + block.text)
                is MdBlock.Quote -> paragraph(block.text, "Quote")
                is MdBlock.Code -> block.text.lines().joinToString("") { "<text:p text:style-name=\"Code\">${spaces(it)}</text:p>" }
                is MdBlock.Table -> table("Table${++tables}", listOf(block.header) + block.rows) { value, r ->
                    "<table:table-cell table:style-name=\"Cell\">${paragraph(if (r == 0 && value.isNotBlank()) "**$value**" else value)}</table:table-cell>"
                }
                MdBlock.Rule -> "<text:p/>"
                is MdBlock.Image -> paragraph(block.url)
                is MdBlock.Paragraph -> paragraph(block.text)
                MdBlock.Blank -> ""
            }
        }
        return pack("text", document(textStyles + heading + other, "<office:text>$body</office:text>"))
    }

    private val reference = Regex("(?<![A-Za-z])\\$?[A-Z]{1,3}\\$?\\d+(?::\\$?[A-Z]{1,3}\\$?\\d+)?")

    fun ods(sheets: List<Sheet>): ByteArray {
        val marked = "<style:style style:name=\"Mark\" style:family=\"table-cell\"><style:table-cell-properties fo:background-color=\"#fff200\"/></style:style>"
        val body = sheets.joinToString("") { sheet ->
            table(sheet.name, sheet.rows) { raw, _ ->
                val highlighted = raw.startsWith("==") && raw.endsWith("==") && raw.length > 4
                val v = if (highlighted || "**" in raw) FileConvert.plain(raw) else raw
                val style = if (highlighted) " table:style-name=\"Mark\"" else ""
                if (v.length > 1 && v.startsWith("=") && !v.startsWith("==")) {
                    // OpenDocument writes a reference "[.A1]" and a range "[.A1:.B2]".
                    val formula = v.drop(1).replace(reference) { m -> "[." + m.value.replace(":", ":.") + "]" }
                    return@table "<table:table-cell$style table:formula=\"of:=${FileConvert.escape(formula)}\"/>"
                }
                val value = if (OfficeWriter.plainNumber.matches(v.trim())) " office:value-type=\"float\" office:value=\"${v.trim()}\"" else " office:value-type=\"string\""
                "<table:table-cell$style$value><text:p>${spaces(v)}</text:p></table:table-cell>"
            }
        }
        return pack("spreadsheet", document(marked, "<office:spreadsheet>$body</office:spreadsheet>"))
    }

    fun odp(slides: List<Slide>): ByteArray {
        val automatic = textStyles +
            "<style:style style:name=\"Title\" style:family=\"paragraph\"><style:text-properties fo:font-size=\"32pt\" fo:font-weight=\"bold\" fo:color=\"#1f3864\"/></style:style>" +
            "<style:style style:name=\"Body\" style:family=\"paragraph\"><style:text-properties fo:font-size=\"20pt\"/></style:style>" +
            "<style:style style:name=\"Frame\" style:family=\"graphic\"><style:graphic-properties draw:fill=\"none\" draw:stroke=\"none\"/></style:style>"
        fun frame(y: String, height: String, text: String) =
            "<draw:frame draw:style-name=\"Frame\" svg:x=\"2cm\" svg:y=\"$y\" svg:width=\"24cm\" svg:height=\"$height\"><draw:text-box>$text</draw:text-box></draw:frame>"
        val body = slides.mapIndexed { i, slide ->
            val lines = slide.lines.joinToString("") { paragraph("    ".repeat(it.depth) + (if (it.bullet) "•  " else "") + it.text, "Body") }
            "<draw:page draw:name=\"page${i + 1}\" draw:master-page-name=\"Default\">" + frame("1cm", "2.5cm", paragraph(slide.title, "Title")) +
                (if (lines.isEmpty()) "" else frame("4cm", "10cm", lines)) + "</draw:page>"
        }.joinToString("")
        val styles = "$XML<office:document-styles $NS office:version=\"1.2\"><office:automatic-styles><style:page-layout style:name=\"Wide\">" +
            "<style:page-layout-properties fo:page-width=\"28cm\" fo:page-height=\"15.75cm\" style:print-orientation=\"landscape\"/></style:page-layout>" +
            "</office:automatic-styles><office:master-styles><style:master-page style:name=\"Default\" style:page-layout-name=\"Wide\"/>" +
            "</office:master-styles></office:document-styles>"
        return pack("presentation", document(automatic, "<office:presentation>$body</office:presentation>"), styles)
    }
}
