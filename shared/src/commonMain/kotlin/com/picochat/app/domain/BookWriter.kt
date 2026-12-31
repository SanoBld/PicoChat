package com.picochat.app.domain

import com.picochat.app.ui.components.MdBlock
import com.picochat.app.util.Zip

/** Rich text (RTF) and e-books (EPUB). */
internal object BookWriter {
    fun rtf(content: String): ByteArray {
        fun escape(s: String): String = buildString {
            for (c in s) {
                when {
                    c == '\\' || c == '{' || c == '}' -> append('\\').append(c)
                    c == '\t' -> append("\\tab ")
                    c.code in 32..126 -> append(c)
                    c.code >= 127 -> append("\\u").append(c.code.toShort().toInt()).append('?')
                }
            }
        }
        fun runs(line: String): String = FileConvert.pieces(line).joinToString("") { p ->
            val start = buildString {
                if (p.bold) append("\\b")
                if (p.italic) append("\\i")
                if (p.underline) append("\\ul")
                if (p.strike) append("\\strike")
                if (p.mark) append("\\highlight1")
                if (p.code) append("\\f1")
            }
            if (start.isEmpty()) escape(p.text) else "{$start ${escape(p.text)}}"
        }
        fun paragraph(text: String, style: String = "") = "\\pard\\sa120$style ${text}\\par\n"
        val body = FileConvert.blocks(content).joinToString("") { block ->
            when (block) {
                is MdBlock.Header -> paragraph("{\\b\\fs${listOf(36, 30, 26)[(block.level - 1).coerceIn(0, 2)]} ${runs(block.text)}}")
                is MdBlock.Bullet -> paragraph("\\bullet  " + runs(block.text), "\\li${360 * (block.depth + 1)}")
                is MdBlock.Numbered -> paragraph("${block.number}. " + runs(block.text), "\\li${360 * (block.depth + 1)}")
                is MdBlock.Quote -> paragraph("{\\i ${runs(block.text)}}", "\\li720")
                is MdBlock.Code -> block.text.lines().joinToString("") { "\\pard{\\f1 ${escape(it)}}\\par\n" }
                is MdBlock.Table -> (listOf(block.header) + block.rows).joinToString("") { row ->
                    paragraph(row.joinToString("\\tab ") { runs(it) })
                }
                MdBlock.Rule -> paragraph("")
                is MdBlock.Image -> paragraph(escape(block.url))
                is MdBlock.Paragraph -> paragraph(runs(block.text))
                MdBlock.Blank -> ""
            }
        }
        return ("{\\rtf1\\ansi\\deff0{\\fonttbl{\\f0 Calibri;}{\\f1 Courier New;}}{\\colortbl;\\red255\\green242\\blue0;}\\fs22\n$body}")
            .encodeToByteArray()
    }

    /** The lines of a document as XHTML, one list after the other properly closed. */
    private fun xhtml(blocks: List<MdBlock>): String {
        fun inline(line: String): String = FileConvert.pieces(line).joinToString("") { p ->
            var out = FileConvert.escape(p.text)
            if (p.code) out = "<code>$out</code>"
            if (p.bold) out = "<strong>$out</strong>"
            if (p.italic) out = "<em>$out</em>"
            if (p.strike) out = "<del>$out</del>"
            if (p.mark) out = "<mark>$out</mark>"
            if (p.link != null) out = "<a href=\"${FileConvert.escape(p.link)}\">$out</a>"
            out
        }
        val out = StringBuilder()
        var list = ""
        fun listIs(tag: String) {
            if (list == tag) return
            if (list.isNotEmpty()) out.append("</$list>")
            if (tag.isNotEmpty()) out.append("<$tag>")
            list = tag
        }
        for (block in blocks) {
            listIs(when (block) { is MdBlock.Bullet -> "ul"; is MdBlock.Numbered -> "ol"; else -> "" })
            when (block) {
                is MdBlock.Header -> out.append("<h${block.level}>${inline(block.text)}</h${block.level}>")
                is MdBlock.Bullet -> out.append("<li>${inline(block.text)}</li>")
                is MdBlock.Numbered -> out.append("<li>${inline(block.text)}</li>")
                is MdBlock.Quote -> out.append("<blockquote><p>${inline(block.text)}</p></blockquote>")
                is MdBlock.Code -> out.append("<pre>${FileConvert.escape(block.text)}</pre>")
                is MdBlock.Table -> {
                    out.append("<table border=\"1\"><tr>")
                    block.header.forEach { out.append("<th>${inline(it)}</th>") }
                    out.append("</tr>")
                    block.rows.forEach { row -> out.append("<tr>" + row.joinToString("") { "<td>${inline(it)}</td>" } + "</tr>") }
                    out.append("</table>")
                }
                MdBlock.Rule -> out.append("<hr/>")
                is MdBlock.Image -> out.append("<p>${FileConvert.escape(block.url)}</p>")
                is MdBlock.Paragraph -> out.append("<p>${inline(block.text)}</p>")
                MdBlock.Blank -> Unit
            }
        }
        listIs("")
        return out.toString()
    }

    fun epub(title: String, content: String): ByteArray {
        // A chapter for each first level heading.
        val chapters = mutableListOf(mutableListOf<MdBlock>())
        for (block in FileConvert.blocks(content)) {
            if (block is MdBlock.Header && block.level == 1 && chapters.last().isNotEmpty()) chapters.add(mutableListOf())
            chapters.last().add(block)
        }
        val names = chapters.mapIndexed { i, blocks ->
            (blocks.firstOrNull { it is MdBlock.Header } as? MdBlock.Header)?.let { FileConvert.plain(it.text) } ?: "$title ${i + 1}"
        }
        fun page(head: String, body: String) = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><!DOCTYPE html><html xmlns=\"http://www.w3.org/1999/xhtml\" " +
            "xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>${FileConvert.escape(head)}</title></head><body>$body</body></html>"
        val opf = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"id\">" +
            "<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"id\">picochat-${content.hashCode().toUInt()}</dc:identifier>" +
            "<dc:title>${FileConvert.escape(title)}</dc:title><dc:language>und</dc:language><meta property=\"dcterms:modified\">2000-01-01T00:00:00Z</meta></metadata>" +
            "<manifest><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>" +
            chapters.indices.joinToString("") { "<item id=\"c$it\" href=\"chapter$it.xhtml\" media-type=\"application/xhtml+xml\"/>" } +
            "</manifest><spine>" + chapters.indices.joinToString("") { "<itemref idref=\"c$it\"/>" } + "</spine></package>"
        val nav = page(
            title,
            "<nav epub:type=\"toc\"><ol>" + names.mapIndexed { i, n -> "<li><a href=\"chapter$i.xhtml\">${FileConvert.escape(n)}</a></li>" }.joinToString("") + "</ol></nav>",
        )
        val container = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">" +
            "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>"
        val files = listOf("mimetype" to "application/epub+zip", "META-INF/container.xml" to container, "OEBPS/content.opf" to opf, "OEBPS/nav.xhtml" to nav) +
            chapters.mapIndexed { i, blocks -> "OEBPS/chapter$i.xhtml" to page(names[i], xhtml(blocks)) }
        return Zip.pack(files.map { it.first to it.second.encodeToByteArray() })
    }
}
