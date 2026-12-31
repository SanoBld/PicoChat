package com.picochat.app.domain

import com.picochat.app.util.Zip

/** One change asked by the AI: [old] is replaced by [new]. */
internal data class Hunk(val old: String, val new: String) {
    /** "==word==" for "word": the text stays, it is only highlighted, everywhere it appears. */
    val highlightsOnly: Boolean get() = new.trim() == "==${old.trim()}=="
}

/**
 * Changes parts of a document instead of writing it all again. In a Word, PowerPoint, Excel or OpenDocument file the
 * change is made inside the file itself, so its pictures and layout stay.
 */
internal object DocEdit {
    /** Formats whose own file can be changed. */
    val patched = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp")

    fun hunks(body: String): List<Hunk> {
        val out = mutableListOf<Hunk>()
        var old: MutableList<String>? = null
        var new: MutableList<String>? = null
        for (line in body.lines()) {
            val mark = line.trim()
            when {
                mark.startsWith("<<<") -> {
                    old = mutableListOf()
                    new = null
                }
                old != null && new == null && mark.length >= 3 && mark.all { it == '=' } -> new = mutableListOf()
                mark.startsWith(">>>") && new != null -> {
                    out += Hunk(old!!.joinToString("\n"), new.joinToString("\n"))
                    old = null
                    new = null
                }
                new != null -> new.add(line)
                old != null -> old.add(line)
            }
        }
        // The last mark is sometimes forgotten.
        if (old != null && new != null) out += Hunk(old.joinToString("\n"), new.joinToString("\n"))
        return out.filter { it.old.isNotBlank() }
    }

    // ---- In the text of a file

    /** Apostrophes and spaces that a model does not copy exactly. Same length as [s]. */
    private fun loose(s: String): String = buildString(s.length) {
        for (c in s) {
            append(when (c) { '’', '‘' -> '\''; '“', '”' -> '"'; '\u00A0', '\u202F', '\t' -> ' '; else -> c })
        }
    }

    /** [text] with the changes, and how many of them were made. */
    fun apply(text: String, hunks: List<Hunk>): Pair<String, Int> {
        var out = text
        var done = 0
        for (h in hunks) {
            var from = 0
            var found = false
            while (true) {
                var at = loose(out).indexOf(loose(h.old), from)
                if (at < 0) break
                // Already highlighted: not twice.
                if (h.highlightsOnly && out.substring(0, at).endsWith("==")) {
                    from = at + h.old.length
                    continue
                }
                out = out.substring(0, at) + h.new + out.substring(at + h.old.length)
                found = true
                if (!h.highlightsOnly) break
                from = at + h.new.length
            }
            if (found) done++
        }
        return out to done
    }

    // ---- Inside the file itself

    /** The new file, null when no change could be made in it. */
    fun patch(ext: String, bytes: ByteArray, hunks: List<Hunk>): ByteArray? = runCatching {
        val entries = Zip.open(bytes) { zip -> zip.names.map { it to (zip.bytes(it) ?: ByteArray(0)) } }
        val shared = entries.firstOrNull { it.first == "xl/sharedStrings.xml" }?.second?.decodeToString()?.let(XmlNode::parse)
        val part = Regex(
            when (ext) {
                "docx" -> "word/(document|header\\d*|footer\\d*)\\.xml"
                "pptx" -> "ppt/slides/slide\\d+\\.xml"
                "xlsx" -> "xl/worksheets/sheet\\d+\\.xml"
                else -> "content\\.xml"
            },
        )
        val trees = entries.filter { part.matches(it.first) }.sortedBy { DocRead.number(it.first) }
            .associate { it.first to XmlNode.parse(it.second.decodeToString()) }
        var done = 0
        for (h in hunks) {
            val changed = when (ext) {
                "xlsx" -> trees.values.any { excelChange(it, shared, h) }
                "ods" -> trees.values.any { openSheetChange(it, h) }
                "docx" -> word(trees.values, h)
                "pptx" -> paragraphs(trees.values, h, setOf("a:p")) { p -> p.all("a:t").map { Segment(it) } }
                else -> paragraphs(trees.values, h, setOf("text:p", "text:h"), ::openSegments)
            }
            if (changed) done++
        }
        if (done == 0) return@runCatching null
        Zip.pack(
            entries.map { (name, data) ->
                val tree = trees[name] ?: shared.takeIf { name == "xl/sharedStrings.xml" }
                name to (tree?.write()?.encodeToByteArray() ?: data)
            }.sortedBy { it.first != "mimetype" },
        )
    }.getOrNull()

    /** The lines of a change without their markdown signs, a table row becoming one line for each cell. */
    private fun lines(text: String): List<String> = text.lines().flatMap { line ->
        val t = line.trim()
        if (t.startsWith("|")) {
            t.trim('|').split('|').map { it.trim() }
        } else {
            listOf(t.replaceFirst(Regex("^(#{1,6}|[-*+]|>)\\s+"), ""))
        }
    }.filter { it.isNotEmpty() && !it.all { c -> c == '-' || c == ':' || c == ' ' } }

    /** Old line and new line, one by one. */
    private fun pairs(h: Hunk): List<Pair<String, String>> {
        val old = lines(h.old)
        val new = lines(h.new)
        return old.indices.map { i ->
            old[i] to when {
                i >= new.size -> ""
                i == old.lastIndex -> new.drop(i).joinToString("\n")
                else -> new[i]
            }
        }.filter { it.first != it.second }
    }

    private class Segment(val node: XmlNode) {
        val text: String get() = node.text
        fun set(value: String) = if (node.name.isEmpty()) node.raw = FileConvert.escape(value) else node.setText(value)
    }

    private fun openSegments(p: XmlNode): List<Segment> = buildList { p.visit { if (it.name.isEmpty() && !it.raw.startsWith("<")) add(Segment(it)) } }

    /** Replaces text that may be written in several pieces: the new one takes the style of the first. */
    private fun paragraphs(trees: Collection<XmlNode>, h: Hunk, names: Set<String>, segments: (XmlNode) -> List<Segment>): Boolean {
        var any = false
        for ((old, new) in pairs(h)) {
            val wanted = loose(FileConvert.plain(old))
            val value = new.lines().joinToString(" ") { FileConvert.plain(it) }
            if (wanted.isEmpty()) continue
            var found = false
            for (tree in trees) {
                tree.visit { p ->
                    if (p.name !in names || (found && !h.highlightsOnly)) return@visit
                    val parts = segments(p)
                    val at = loose(parts.joinToString("") { it.text }).indexOf(wanted)
                    if (at < 0) return@visit
                    val end = at + wanted.length
                    var start = 0
                    var written = false
                    for (s in parts) {
                        val text = s.text
                        val stop = start + text.length
                        if (stop > at && start < end) {
                            val before = text.take((at - start).coerceAtLeast(0))
                            val after = if (stop > end) text.substring(end - start) else ""
                            s.set(before + (if (written) "" else value) + after)
                            written = true
                        }
                        start = stop
                    }
                    found = true
                }
            }
            any = any || found
        }
        return any
    }

    // ---- Word: runs are cut, so that only the changed words get a new style

    private fun runText(r: XmlNode): String = r.children.joinToString("") {
        when (it.name) {
            "w:t" -> it.text
            "w:tab" -> "\t"
            else -> ""
        }
    }

    private fun run(model: XmlNode, text: String, extra: List<String> = emptyList()): XmlNode {
        val properties = model.child("w:rPr")?.let { p -> XmlNode("w:rPr", p.attributes, p.children.filter { it.name !in extra }.toMutableList()) }
            ?: XmlNode("w:rPr")
        // Word wants these children in a fixed order.
        for (name in extra) {
            val node = XmlNode(name, if (name == "w:highlight") " w:val=\"yellow\"" else "")
            val order = listOf("w:rStyle", "w:rFonts", "w:b", "w:bCs", "w:i", "w:iCs", "w:strike", "w:color", "w:sz", "w:szCs", "w:highlight", "w:u")
            val rank = order.indexOf(name)
            val at = properties.children.indexOfFirst { order.indexOf(it.name).let { r -> r > rank || r < 0 } }
            properties.children.add(if (at < 0) properties.children.size else at, node)
        }
        val t = XmlNode("w:t", " xml:space=\"preserve\"").apply { setText(text) }
        return XmlNode("w:r", model.attributes, mutableListOf(properties, t))
    }

    private fun styled(model: XmlNode, value: String): List<XmlNode> = FileConvert.pieces(value).map { p ->
        run(
            model, p.text,
            listOfNotNull("w:b".takeIf { p.bold }, "w:i".takeIf { p.italic }, "w:strike".takeIf { p.strike }, "w:highlight".takeIf { p.mark }),
        )
    }

    private fun parentOf(root: XmlNode, child: XmlNode): XmlNode? {
        var found: XmlNode? = null
        root.visit { if (found == null && it.children.any { c -> c === child }) found = it }
        return found
    }

    /** Replaces the first [wanted] of the paragraph [p], after [from]. Returns where to go on, -1 when not found. */
    private fun replaceInRuns(p: XmlNode, wanted: String, value: String, from: Int): Int {
        val runs = p.all("w:r")
        val joined = runs.joinToString("") { runText(it) }
        val at = loose(joined).indexOf(wanted, from)
        if (at < 0) return -1
        val end = at + wanted.length
        var start = 0
        var written = false
        for (r in runs) {
            val text = runText(r)
            val stop = start + text.length
            if (stop > at && start < end) {
                val replacement = mutableListOf<XmlNode>()
                // Pictures and breaks of the run stay where they are.
                val other = r.children.filter { it.name != "w:rPr" && it.name != "w:t" && it.name != "w:tab" }
                val before = text.take((at - start).coerceAtLeast(0))
                if (before.isNotEmpty()) replacement += run(r, before)
                if (!written) replacement += styled(r, value)
                written = true
                if (stop > end) replacement += run(r, text.substring(end - start))
                if (other.isNotEmpty()) replacement += XmlNode("w:r", r.attributes, (listOfNotNull(r.child("w:rPr")) + other).toMutableList())
                val parent = parentOf(p, r) ?: return -1
                val index = parent.children.indexOfFirst { it === r }
                parent.children.removeAt(index)
                parent.children.addAll(index, replacement)
            }
            start = stop
        }
        return at + FileConvert.plain(value).length
    }

    private fun word(trees: Collection<XmlNode>, h: Hunk): Boolean {
        var any = false
        for ((old, new) in pairs(h)) {
            val wanted = loose(FileConvert.plain(old))
            if (wanted.isEmpty()) continue
            var found = false
            for (tree in trees) {
                for (p in tree.all("w:p")) {
                    if (found && !h.highlightsOnly) break
                    val lines = new.split('\n')
                    var next = replaceInRuns(p, wanted, lines[0], 0)
                    if (next < 0) continue
                    found = true
                    if (h.highlightsOnly) {
                        while (next >= 0) next = replaceInRuns(p, wanted, lines[0], next)
                    } else if (lines.size > 1) {
                        // Lines added by the change become paragraphs like this one.
                        val parent = parentOf(tree, p) ?: continue
                        val model = p.all("w:r").firstOrNull() ?: XmlNode("w:r")
                        val added = lines.drop(1).map { line ->
                            XmlNode("w:p", "", (listOfNotNull(p.child("w:pPr")) + styled(model, line.replaceFirst(Regex("^(#{1,6}|[-*+]|>)\\s+"), ""))).toMutableList())
                        }
                        parent.children.addAll(parent.children.indexOfFirst { it === p } + 1, added)
                    }
                }
            }
            any = any || found
        }
        return any
    }

    // ---- Excel

    private fun cellText(c: XmlNode, shared: List<XmlNode>): String {
        val value = c.child("v")?.text.orEmpty()
        return when (c.attribute("t")) {
            "s" -> value.toIntOrNull()?.let(shared::getOrNull)?.all("t")?.joinToString("") { it.text }.orEmpty()
            "inlineStr" -> c.all("t").joinToString("") { it.text }
            else -> value
        }
    }

    private fun setCell(c: XmlNode, value: String) {
        val v = FileConvert.plain(value).trim()
        val style = Regex("\\s+t=\"[^\"]*\"")
        c.attributes = c.attributes.replace(style, "")
        c.children.clear()
        when {
            OfficeWriter.plainNumber.matches(v) -> c.children += XmlNode("v").apply { setText(v) }
            v.length > 1 && v.startsWith("=") && !v.startsWith("==") -> c.children += XmlNode("f").apply { setText(v.drop(1)) }
            else -> {
                c.attributes += " t=\"inlineStr\""
                c.children += XmlNode("is", "", mutableListOf(XmlNode("t").apply { setText(v) }))
            }
        }
    }

    private fun excelChange(sheet: XmlNode, sharedTree: XmlNode?, h: Hunk): Boolean {
        val shared = sharedTree?.all("si").orEmpty()
        val rows = sheet.all("row").map { row -> row.children.filter { it.name == "c" } }
        return rowChange(rows, h, { cellText(it, shared) }, { it.attribute("t") != null }, ::setCell)
    }

    private fun openSheetChange(document: XmlNode, h: Hunk): Boolean {
        val rows = document.all("table:table-row").map { row -> row.children.filter { it.name == "table:table-cell" } }
        fun text(c: XmlNode) = c.children.filter { it.name == "text:p" }.joinToString(" ") { it.text }
        return rowChange(rows, h, ::text, { it.attribute("office:value-type") != "float" }) { c, value ->
            val v = FileConvert.plain(value).trim()
            c.attributes = c.attributes.replace(Regex("\\s+(office:value-type|office:value|table:formula|calcext:value-type)=\"[^\"]*\""), "") +
                if (OfficeWriter.plainNumber.matches(v)) " office:value-type=\"float\" office:value=\"$v\"" else " office:value-type=\"string\""
            c.children.clear()
            c.children += XmlNode("text:p").apply { setText(v) }
        }
    }

    /** A whole row ("a⇥b⇥c") changes the cells that differ in that row; one value changes the first cell that holds it. */
    private fun rowChange(
        rows: List<List<XmlNode>>, h: Hunk, text: (XmlNode) -> String, isText: (XmlNode) -> Boolean, set: (XmlNode, String) -> Unit,
    ): Boolean {
        fun split(line: String) = when {
            '\t' in line -> line.split('\t')
            line.trim().startsWith("|") -> line.trim().trim('|').split('|')
            else -> FileConvert.parseCsv(line).firstOrNull() ?: listOf(line)
        }.map { it.trim() }
        val old = split(h.old.trim('\n'))
        val new = split(h.new.trim('\n'))
        if (old.size > 1) {
            for (cells in rows) {
                if (cells.size < old.size || cells.take(old.size).map(text) != old) continue
                old.indices.forEach { if (it < new.size && old[it] != new[it]) set(cells[it], new[it]) }
                return true
            }
            return false
        }
        val cells = rows.flatten()
        val cell = cells.firstOrNull { text(it).trim() == old[0] }
            ?: cells.firstOrNull { isText(it) && old[0] in text(it) }
            ?: return false
        val value = text(cell).trim()
        set(cell, if (value == old[0]) new.joinToString(" ") else value.replace(old[0], new.joinToString(" ")))
        return true
    }
}
