package com.picochat.app.domain

import com.picochat.app.ui.components.MdBlock
import com.picochat.app.util.fixed
import okio.Buffer

/** Writes PDF files (headings, styled and highlighted text, lists, tables, code) with the fonts every PDF reader has. */
internal object PdfWriter {
    private const val WIDTH = 595 // A4, in points
    private const val HEIGHT = 842
    private const val MARGIN = 48.0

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
    private val replaced = mapOf(
        '→' to "->", '←' to "<-", '✓' to "v", '✔' to "v", '−' to "-", '\u202F' to " ", '\t' to "    ", '≤' to "<=", '≥' to ">=",
        '☐' to "[ ]", '☑' to "[x]", '◦' to "-",
    )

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

    /** Fonts F1 to F5: regular, bold, italic, bold italic, typewriter. */
    private val fonts = listOf("Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique", "Courier")

    private fun font(p: Piece) = if (p.code) 5 else 1 + (if (p.bold) 1 else 0) + (if (p.italic) 2 else 0)

    private fun width(s: String, size: Double, font: Int): Double {
        if (font == 5) return s.length * 600 * size / 1000
        val w = s.sumOf { c -> widths.getOrNull(c.code - 32) ?: if (c == '…' || c == '—') 1000 else 600 }
        return w * size / 1000 * if (font == 2 || font == 4) 1.08 else 1.0
    }

    /** A word, or a part of a long one, with the style it is written in. */
    private class Word(val text: String, val piece: Piece, val spaceBefore: Boolean)

    private fun words(pieces: List<Piece>, size: Double, max: Double): List<Word> {
        val out = mutableListOf<Word>()
        var space = false
        for (p in pieces) {
            drawable(p.text).split(' ').forEachIndexed { i, part ->
                if (i > 0) space = true
                if (part.isEmpty()) return@forEachIndexed
                var rest = part
                // A word longer than the line (a link...) is cut.
                while (width(rest, size, font(p)) > max && rest.length > 1) {
                    var n = rest.length
                    while (n > 1 && width(rest.substring(0, n), size, font(p)) > max) n--
                    out += Word(rest.substring(0, n), p, space)
                    space = false
                    rest = rest.substring(n)
                }
                out += Word(rest, p, space)
                space = false
            }
        }
        return out
    }

    private fun wrap(words: List<Word>, size: Double, max: Double): List<List<Word>> {
        val lines = mutableListOf<MutableList<Word>>(mutableListOf())
        var used = 0.0
        for (w in words) {
            val gap = if (w.spaceBefore && lines.last().isNotEmpty()) width(" ", size, font(w.piece)) else 0.0
            val own = width(w.text, size, font(w.piece))
            if (lines.last().isNotEmpty() && used + gap + own > max) {
                lines.add(mutableListOf())
                used = own
            } else {
                used += gap + own
            }
            lines.last().add(w)
        }
        return lines
    }

    private fun literal(s: String): ByteArray {
        val b = Buffer().writeByte('('.code)
        for (c in s) {
            if (c == '(' || c == ')' || c == '\\') b.writeByte('\\'.code)
            b.writeByte(special[c] ?: c.code)
        }
        return b.writeByte(')'.code).readByteArray()
    }

    private class Pages {
        val all = mutableListOf<Buffer>()
        var y = 0.0
        lateinit var now: Buffer

        init {
            next()
        }

        fun next() {
            y = HEIGHT - MARGIN
            now = Buffer().also { all += it }
        }

        /** Makes room for [height] points, on a new page when needed. */
        fun room(height: Double) {
            if (y - height < MARGIN) next()
        }

        fun rect(x: Double, bottom: Double, width: Double, height: Double, gray: String) {
            now.writeUtf8("q $gray ${fixed(x, 2)} ${fixed(bottom, 2)} ${fixed(width, 2)} ${fixed(height, 2)} re f Q\n")
        }

        /** One line of words from [x], at the current height. */
        fun line(words: List<Word>, x: Double, size: Double) {
            var at = x
            words.forEachIndexed { i, w ->
                val f = font(w.piece)
                val gap = if (w.spaceBefore && i > 0) width(" ", size, f) else 0.0
                val own = width(w.text, size, f)
                val joined = i > 0 && words[i - 1].piece.mark && w.piece.mark
                if (w.piece.mark) rect(if (joined) at else at + gap, y - size * 0.25, own + if (joined) gap else 0.0, size * 1.15, "1 0.95 0 rg")
                at += gap
                if (w.piece.link != null) now.writeUtf8("0.02 0.39 0.76 rg ")
                now.writeUtf8("BT /F$f ${fixed(size, 1)} Tf ${fixed(at, 2)} ${fixed(y, 2)} Td ")
                now.write(literal(w.text)).writeUtf8(" Tj ET\n")
                if (w.piece.underline || w.piece.link != null) rect(at, y - 2, own, 0.6, "0.02 0.39 0.76 rg")
                if (w.piece.strike) rect(at, y + size * 0.3, own, 0.7, "0 0 0 rg")
                if (w.piece.link != null) now.writeUtf8("0 0 0 rg ")
                at += own
            }
        }
    }

    fun fromMarkdown(content: String): ByteArray {
        val pages = Pages()
        val full = WIDTH - 2 * MARGIN

        fun text(line: String, size: Double, indent: Double = 0.0, lead: String = "", bold: Boolean = false, italic: Boolean = false, after: Double = 5.0) {
            val pieces = FileConvert.pieces(line).map { it.copy(bold = it.bold || bold, italic = it.italic || italic) }
            val height = size * 1.35
            val lines = wrap(words(pieces, size, full - indent), size, full - indent)
            lines.forEachIndexed { i, words ->
                pages.room(height)
                pages.y -= height
                if (i == 0 && lead.isNotEmpty()) {
                    val mark = drawable(lead)
                    pages.line(listOf(Word(mark, Piece(mark), false)), MARGIN + indent - width(mark, size, 1) - 5, size)
                }
                pages.line(words, MARGIN + indent, size)
            }
            pages.y -= after
        }

        fun table(t: MdBlock.Table) {
            val columns = maxOf(1, t.header.size)
            val size = if (columns > 5) 8.0 else 10.0
            val rows = listOf(t.header) + t.rows
            // Each column as wide as its longest text, then all of them fitted to the page.
            val wanted = (0 until columns).map { c ->
                rows.maxOf { width(drawable(FileConvert.plain(it.getOrElse(c) { "" })), size, 2) }.coerceIn(24.0, full * 0.6) + 10
            }
            val scale = full / wanted.sum()
            val cols = wanted.map { it * scale }
            val height = size * 1.35
            pages.y -= 5
            rows.forEachIndexed { r, row ->
                val cells = (0 until columns).map { c ->
                    val pieces = FileConvert.pieces(row.getOrElse(c) { "" }).map { it.copy(bold = it.bold || r == 0) }
                    wrap(words(pieces, size, cols[c] - 10), size, cols[c] - 10)
                }
                // A row taller than a page is cut: its text would otherwise leave the sheet.
                val count = cells.maxOf { it.size }.coerceAtMost(((HEIGHT - 2 * MARGIN) / height).toInt() - 1)
                val rowHeight = count * height + 6
                pages.room(rowHeight)
                val top = pages.y
                if (r == 0) pages.rect(MARGIN, top - rowHeight, full, rowHeight, "0.91 0.93 0.97 rg")
                var x = MARGIN
                cells.forEachIndexed { c, lines ->
                    lines.take(count).forEachIndexed { i, words ->
                        pages.y = top - (i + 1) * height
                        pages.line(words, x + 5, size)
                    }
                    pages.rect(x, top - rowHeight, 0.5, rowHeight, "0.65 g")
                    x += cols[c]
                }
                pages.rect(x, top - rowHeight, 0.5, rowHeight, "0.65 g")
                pages.rect(MARGIN, top, full, 0.5, "0.65 g")
                pages.rect(MARGIN, top - rowHeight, full, 0.5, "0.65 g")
                pages.y = top - rowHeight
            }
            pages.y -= 10
        }

        for (block in FileConvert.blocks(content)) {
            when (block) {
                is MdBlock.Header -> {
                    pages.y -= 8
                    // A heading is not left alone at the bottom of a page.
                    pages.room(70.0)
                    text(block.text, listOf(20.0, 16.0, 13.0)[(block.level - 1).coerceIn(0, 2)], bold = true, after = 6.0)
                }
                is MdBlock.Bullet -> text(
                    block.text, 11.0, indent = 18.0 + 16 * block.depth,
                    lead = when (block.checked) { true -> "☑"; false -> "☐"; null -> "•" }, after = 2.0,
                )
                is MdBlock.Numbered -> text(block.text, 11.0, indent = 20.0 + 16 * block.depth, lead = "${block.number}.", after = 2.0)
                is MdBlock.Quote -> text(block.text, 11.0, indent = 24.0, italic = true)
                is MdBlock.Code -> {
                    val size = 9.0
                    for (line in block.text.lines()) {
                        val chunk = (full / (size * 0.6)).toInt() - 2
                        for (part in drawable(line).chunked(chunk).ifEmpty { listOf("") }) {
                            pages.room(size * 1.35)
                            pages.y -= size * 1.35
                            pages.rect(MARGIN, pages.y - size * 0.35, full, size * 1.35, "0.95 g")
                            if (part.isNotEmpty()) pages.line(listOf(Word(part, Piece(part, code = true), false)), MARGIN + 6, size)
                        }
                    }
                    pages.y -= 8
                }
                is MdBlock.Table -> table(block)
                MdBlock.Rule -> {
                    pages.room(14.0)
                    pages.y -= 7
                    pages.rect(MARGIN, pages.y, full, 0.7, "0.65 g")
                    pages.y -= 7
                }
                is MdBlock.Image -> text(block.url, 11.0)
                is MdBlock.Paragraph -> text(block.text, 11.0)
                MdBlock.Blank -> Unit
            }
        }
        return assemble(pages.all.map { it.readByteArray() })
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
        val firstPage = 3 + fonts.size
        val resources = fonts.indices.joinToString(" ") { "/F${it + 1} ${3 + it} 0 R" }
        obj { writeUtf8("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { writeUtf8("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${firstPage + it * 2} 0 R" }}] >>") }
        for (font in fonts) {
            obj { writeUtf8("<< /Type /Font /Subtype /Type1 /BaseFont /$font /Encoding /WinAnsiEncoding >>") }
        }
        pages.forEachIndexed { i, content ->
            obj {
                writeUtf8("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $WIDTH $HEIGHT] ")
                writeUtf8("/Resources << /Font << $resources >> >> /Contents ${firstPage + i * 2 + 1} 0 R >>")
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
