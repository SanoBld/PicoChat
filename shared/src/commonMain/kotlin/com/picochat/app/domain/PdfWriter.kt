package com.picochat.app.domain

import com.picochat.app.util.fixed
import okio.Buffer

/** Writes simple PDF files (headings, paragraphs, lists) with the fonts every PDF reader has. */
internal object PdfWriter {
    private const val WIDTH = 595 // A4, in points
    private const val HEIGHT = 842
    private const val MARGIN = 40.0

    // Widths of Helvetica for the characters 32..126, in 1/1000 of the font size.
    private val widths = (
        "278 278 355 556 556 889 667 191 333 333 389 584 278 333 278 278 556 556 556 556 556 556 556 556 556 556 278 278 584 584 584 556 " +
            "1015 667 667 722 722 667 611 778 722 278 500 667 556 833 722 778 667 778 722 667 611 722 667 944 667 667 611 278 278 278 469 556 " +
            "333 556 556 500 556 556 278 556 556 222 222 500 222 833 556 556 556 556 333 500 278 556 500 722 500 500 500 334 260 334 584"
        ).split(' ').map { it.toInt() }

    // Characters of the PDF "WinAnsi" encoding that are not at the same place in Unicode.
    private val special = mapOf(
        '€' to 0x80, '‚' to 0x82, '„' to 0x84, '…' to 0x85, 'Š' to 0x8A, 'Œ' to 0x8C, 'Ž' to 0x8E, '‘' to 0x91, '’' to 0x92,
        '“' to 0x93, '”' to 0x94, '•' to 0x95, '–' to 0x96, '—' to 0x97, '™' to 0x99, 'š' to 0x9A, 'œ' to 0x9C, 'ž' to 0x9E, 'Ÿ' to 0x9F,
    )
    private val replaced = mapOf('→' to "->", '←' to "<-", '✓' to "v", '✔' to "v", '−' to "-", '\u202F' to " ", '\t' to "    ", '≤' to "<=", '≥' to ">=")

    /** Text limited to what the standard fonts can draw ("?" for the rest). */
    private fun drawable(s: String): String {
        val b = StringBuilder()
        for (c in s) {
            val r = replaced[c]
            when {
                r != null -> b.append(r)
                c in special || c in ' '..'~' || c in '\u00A0'..'\u00FF' -> b.append(c)
                c.isLowSurrogate() || c < ' ' -> Unit
                else -> b.append('?')
            }
        }
        return b.toString()
    }

    private fun widthOf(s: String, size: Double, bold: Boolean): Double {
        val w = s.sumOf { c -> widths.getOrNull(c.code - 32) ?: if (c == '…' || c == '—') 1000 else 600 }
        return w * size / 1000 * if (bold) 1.08 else 1.0
    }

    private fun wrap(text: String, size: Double, bold: Boolean): List<String> {
        val max = WIDTH - 2 * MARGIN
        val out = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ')) {
            var w = word
            val joined = if (line.isEmpty()) w else "$line $w"
            if (widthOf(joined, size, bold) <= max) {
                line = joined
                continue
            }
            if (line.isNotEmpty()) out += line
            // A word longer than the page (a link...) is cut.
            while (widthOf(w, size, bold) > max) {
                var n = w.length
                while (n > 1 && widthOf(w.substring(0, n), size, bold) > max) n--
                out += w.substring(0, n)
                w = w.substring(n)
            }
            line = w
        }
        return out + line
    }

    private fun literal(s: String): ByteArray {
        val b = Buffer().writeByte('('.code)
        for (c in s) {
            if (c == '(' || c == ')' || c == '\\') b.writeByte('\\'.code)
            b.writeByte(special[c] ?: c.code)
        }
        return b.writeByte(')'.code).readByteArray()
    }

    fun fromMarkdown(content: String): ByteArray {
        val pages = mutableListOf<Buffer>()
        var y = 0.0
        fun newPage(): Buffer {
            y = HEIGHT - MARGIN
            return Buffer().also { pages += it }
        }
        var page = newPage()
        for (l in content.lines()) {
            if (l.isBlank()) {
                y -= 8
                continue
            }
            val (level, raw) = FileConvert.line(l)
            val size = listOf(11.0, 13.0, 16.0, 20.0)[level]
            val bold = level > 0
            for (line in wrap(drawable(raw.replace(Regex("\\*\\*|`"), "")), size, bold)) {
                val height = size * 1.25
                if (y - height < MARGIN) page = newPage()
                y -= height
                page.writeUtf8("BT /${if (bold) "F2" else "F1"} ${fixed(size, 0)} Tf ${fixed(MARGIN, 0)} ${fixed(y, 2)} Td ")
                page.write(literal(line)).writeUtf8(" Tj ET\n")
            }
            y -= if (bold) 8 else 3
        }
        return assemble(pages.map { it.readByteArray() })
    }

    private fun assemble(pages: List<ByteArray>): ByteArray {
        val out = Buffer().writeUtf8("%PDF-1.4\n")
        val offsets = mutableListOf<Long>()
        fun obj(body: Buffer.() -> Unit) {
            offsets += out.size
            out.writeUtf8("${offsets.size} 0 obj\n")
            out.body()
            out.writeUtf8("\nendobj\n")
        }
        val firstPage = 5
        obj { writeUtf8("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { writeUtf8("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${firstPage + it * 2} 0 R" }}] >>") }
        for (font in listOf("Helvetica", "Helvetica-Bold")) {
            obj { writeUtf8("<< /Type /Font /Subtype /Type1 /BaseFont /$font /Encoding /WinAnsiEncoding >>") }
        }
        pages.forEachIndexed { i, content ->
            obj {
                writeUtf8("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $WIDTH $HEIGHT] ")
                writeUtf8("/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${firstPage + i * 2 + 1} 0 R >>")
            }
            obj {
                writeUtf8("<< /Length ${content.size} >>\nstream\n")
                write(content)
                writeUtf8("\nendstream")
            }
        }
        val xref = out.size
        out.writeUtf8("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.writeUtf8("${it.toString().padStart(10, '0')} 00000 n \n") }
        out.writeUtf8("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.readByteArray()
    }
}
