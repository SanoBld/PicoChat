package com.picochat.app.domain

import com.picochat.app.util.Disk
import com.picochat.app.util.FilePick
import com.picochat.app.util.Zip
import com.picochat.app.util.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath

data class Attachment(
    val name: String,
    /** Text read from the file ("" for an image). */
    val text: String,
    /** Set for images: the file the vision model reads. */
    val imagePath: String? = null,
) {
    val isImage: Boolean get() = imagePath != null
}

/** Reads the files added to a message. Documents become text, images go to vision models. */
object Attachments {
    private val textTypes = (
        "txt md csv tsv json xml html htm yaml yml toml log ini cfg conf env sh bat ps1 dart py js jsx ts tsx java kt kts swift " +
            "c cpp cc h hpp cs go rs rb php lua r sql css scss vue svelte gradle tex rtf srt gitignore"
        ).split(' ')
    private val zipTypes = listOf("docx", "xlsx", "pptx", "odt", "ods", "odp")
    private val imageTypes = listOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

    /** Every extension that can be read. */
    val extensions: List<String> = textTypes + zipTypes + "pdf" + imageTypes

    /** Opens the file dialog. Files that cannot be read are left out. */
    suspend fun pick(): List<Attachment> = withContext(Dispatchers.IO) {
        FilePick.open(extensions, multiple = true).mapNotNull { f ->
            runCatching { f.bytes() }.getOrNull()?.let { fromBytes(f.name, it) }
        }
    }

    /** Reads one file (picked, dropped or pasted). Null when the format is not supported or holds no text. */
    fun fromBytes(name: String, bytes: ByteArray): Attachment? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return runCatching {
            when {
                ext in imageTypes -> Attachment(name, "", saveImage(ext, bytes))
                ext == "pdf" -> withText(name, pdfText(bytes))
                ext in zipTypes -> withText(name, Zip.read(bytes) { names, text -> readDocument(ext, names, text) })
                ext in textTypes || '.' !in name -> Attachment(name, bytes.decodeToString())
                else -> null
            }
        }.getOrNull()
    }

    /** A scanned PDF or an empty document has nothing to read. */
    private fun withText(name: String, text: String): Attachment? = if (text.isBlank()) null else Attachment(name, text)

    private fun dir() = Disk.dir("cache/images")

    /** The engine reads images from a path. */
    private fun saveImage(ext: String, bytes: ByteArray): String {
        val path = "${dir()}/${newId()}.$ext"
        Disk.fs.write(path.toPath()) { write(bytes) }
        return path
    }

    /** Images are only needed while the app runs: called at startup. */
    fun clearCache() {
        Disk.listNames(dir()).forEach { runCatching { Disk.delete("${dir()}/$it") } }
    }

    // ---- Office documents (zipped XML)

    private val anyTag = Regex("<[^>]+>")

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&amp;", "&")

    private fun strip(xml: String) = unescape(xml.replace(anyTag, ""))

    private fun number(name: String): Int = Regex("\\d+").find(name.substringAfterLast('/'))?.value?.toIntOrNull() ?: 0

    private fun numbered(names: List<String>, pattern: String): List<String> {
        val re = Regex(pattern)
        return names.filter { re.matches(it) }.sortedBy(::number)
    }

    internal fun readDocument(ext: String, names: List<String>, text: (String) -> String?): String = when (ext) {
        "docx" -> strip(text("word/document.xml").orEmpty().replace("</w:p>", "\n").replace(Regex("<w:tab ?/>"), "\t"))
        "pptx" -> numbered(names, "ppt/slides/slide\\d+\\.xml").mapIndexed { i, name ->
            "# Slide ${i + 1}\n" + elements(text(name).orEmpty(), "a:t").joinToString("\n") { unescape(it.body) }
        }.joinToString("\n")
        "xlsx" -> readSheets(names, text)
        else -> strip(
            text("content.xml").orEmpty()
                .replace("</text:p></table:table-cell>", "\t").replace("</table:table-cell>", "\t")
                .replace("</text:p>", "\n").replace("</table:table-row>", "\n"),
        )
    }

    internal class Element(val attributes: String, val body: String)

    /** Every <[tag] ...>...</[tag]> of [xml] (not nested), also the empty <[tag] .../>. */
    internal fun elements(xml: String, tag: String): List<Element> {
        val out = mutableListOf<Element>()
        var i = 0
        while (true) {
            val open = xml.indexOf("<$tag", i)
            if (open < 0) return out
            val afterName = open + tag.length + 1
            val close = xml.indexOf('>', afterName)
            if (close < 0) return out
            i = close + 1
            if (xml[afterName] !in " />\n\r\t") continue // <c> is not <col>
            if (xml[close - 1] == '/') {
                out += Element(xml.substring(afterName, close - 1), "")
                continue
            }
            val end = xml.indexOf("</$tag>", close)
            if (end < 0) return out
            out += Element(xml.substring(afterName, close), xml.substring(close + 1, end))
            i = end
        }
    }

    private fun attribute(attributes: String, name: String): String? = Regex("(?:^|\\s)$name=\"([^\"]*)\"").find(attributes)?.groupValues?.get(1)

    /** "BC12" -> 55 (columns count from 1). */
    internal fun columnIndex(ref: String): Int = ref.takeWhile { it in 'A'..'Z' }.fold(0) { n, c -> n * 26 + (c - 'A' + 1) }

    private const val MAX_COLUMNS = 2000

    private fun readSheets(names: List<String>, text: (String) -> String?): String {
        val shared = elements(text("xl/sharedStrings.xml").orEmpty(), "si").map { si -> elements(si.body, "t").joinToString("") { unescape(it.body) } }
        val titles = elements(text("xl/workbook.xml").orEmpty(), "sheet").map { unescape(attribute(it.attributes, "name").orEmpty()) }
        return numbered(names, "xl/worksheets/sheet\\d+\\.xml").joinToString("") { name ->
            val rows = elements(text(name).orEmpty(), "row").joinToString("") { row -> readRow(row.body, shared) + "\n" }
            "# Sheet: ${titles.getOrNull(number(name) - 1) ?: name}\n$rows"
        }
    }

    private fun readRow(xml: String, shared: List<String>): String {
        val cells = mutableListOf<String>()
        for (c in elements(xml, "c")) {
            val value = elements(c.body, "v").firstOrNull()?.body.orEmpty()
            val shown = when (attribute(c.attributes, "t")) {
                "s" -> value.toIntOrNull()?.let(shared::getOrNull).orEmpty()
                "inlineStr" -> elements(c.body, "t").joinToString("") { unescape(it.body) }
                else -> unescape(value)
            }
            val formula = elements(c.body, "f").firstOrNull()?.body?.takeIf { it.isNotEmpty() }?.let { " (=${unescape(it)})" }.orEmpty()
            val column = columnIndex(attribute(c.attributes, "r").orEmpty())
            while (cells.size < minOf(column, MAX_COLUMNS) - 1) cells += ""
            cells += (shown + formula).replace('\t', ' ').replace('\n', ' ')
        }
        return cells.joinToString("\t")
    }
}
