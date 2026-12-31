package com.picochat.app.domain

/**
 * A small XML tree, enough for the parts of office documents: what it does not understand is kept as written, so a
 * document that was read and changed can be written again without losing anything.
 */
internal class XmlNode(
    /** "" for text and for what is kept as written (declarations, comments). */
    val name: String,
    /** The attributes as written, with their leading space. */
    var attributes: String = "",
    val children: MutableList<XmlNode> = mutableListOf(),
    /** Set for a text node: still escaped. */
    var raw: String = "",
) {
    fun attribute(key: String): String? {
        var from = 0
        while (true) {
            val at = attributes.indexOf("$key=", from)
            if (at < 0) return null
            val quote = attributes.getOrNull(at + key.length + 1)
            if (at > 0 && attributes[at - 1].isWhitespace() && (quote == '"' || quote == '\'')) {
                val start = at + key.length + 2
                val end = attributes.indexOf(quote, start)
                return if (end < 0) null else unescape(attributes.substring(start, end))
            }
            from = at + 1
        }
    }

    fun child(name: String): XmlNode? = children.firstOrNull { it.name == name }

    fun all(name: String): List<XmlNode> = buildList { visit { if (it.name == name) add(it) } }

    fun first(name: String): XmlNode? {
        if (this.name == name) return this
        for (c in children) return c.first(name) ?: continue
        return null
    }

    fun visit(block: (XmlNode) -> Unit) {
        block(this)
        children.forEach { it.visit(block) }
    }

    /** All the text inside. */
    val text: String
        get() = if (name.isEmpty() && children.isEmpty()) {
            if (raw.startsWith("<![CDATA[")) raw.removePrefix("<![CDATA[").removeSuffix("]]>") else if (raw.startsWith("<")) "" else unescape(raw)
        } else {
            children.joinToString("") { it.text }
        }

    fun setText(value: String) {
        children.clear()
        children.add(XmlNode("", raw = FileConvert.escape(value)))
    }

    fun write(out: StringBuilder = StringBuilder()): String {
        if (name.isEmpty()) {
            out.append(raw)
            children.forEach { it.write(out) }
        } else {
            out.append('<').append(name).append(attributes)
            if (children.isEmpty()) {
                out.append("/>")
            } else {
                out.append('>')
                children.forEach { it.write(out) }
                out.append("</").append(name).append('>')
            }
        }
        return out.toString()
    }

    companion object {
        private val entity = Regex("&(#x?[0-9a-fA-F]+|\\w+);")

        fun unescape(s: String): String {
            if ('&' !in s) return s
            return entity.replace(s) { m ->
                val e = m.groupValues[1]
                when {
                    e == "amp" -> "&"
                    e == "lt" -> "<"
                    e == "gt" -> ">"
                    e == "quot" -> "\""
                    e == "apos" -> "'"
                    e == "nbsp" -> "\u00A0"
                    e.startsWith("#") -> {
                        val code = if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull()
                        when {
                            code == null || code !in 0..0x10FFFF -> m.value
                            code < 0x10000 -> code.toChar().toString()
                            else -> charArrayOf((0xD7C0 + (code shr 10)).toChar(), (0xDC00 + (code and 0x3FF)).toChar()).concatToString()
                        }
                    }
                    else -> m.value
                }
            }
        }

        /** Deeper elements are attached to the last level: a hostile file cannot overflow the stack. */
        private const val MAX_DEPTH = 200

        /** The document as a node without name whose children are its parts. Never fails: what is broken stays text. */
        fun parse(xml: String): XmlNode {
            val root = XmlNode("")
            val open = mutableListOf(root)
            var i = 0
            while (i < xml.length) {
                val top = open.last()
                if (xml[i] != '<') {
                    val end = xml.indexOf('<', i).let { if (it < 0) xml.length else it }
                    top.children += XmlNode("", raw = xml.substring(i, end))
                    i = end
                    continue
                }
                val special = when {
                    xml.startsWith("<!--", i) -> "-->"
                    xml.startsWith("<![CDATA[", i) -> "]]>"
                    xml.startsWith("<?", i) -> "?>"
                    xml.startsWith("<!", i) -> ">"
                    else -> null
                }
                if (special != null) {
                    val end = xml.indexOf(special, i).let { if (it < 0) xml.length else it + special.length }
                    top.children += XmlNode("", raw = xml.substring(i, end))
                    i = end
                    continue
                }
                // A ">" may be written inside an attribute.
                var end = i + 1
                var quote = ' '
                while (end < xml.length && (quote != ' ' || xml[end] != '>')) {
                    val c = xml[end]
                    if (quote == ' ' && (c == '"' || c == '\'')) quote = c else if (c == quote) quote = ' '
                    end++
                }
                if (end >= xml.length) {
                    top.children += XmlNode("", raw = xml.substring(i))
                    break
                }
                var tag = xml.substring(i + 1, end)
                i = end + 1
                if (tag.startsWith("/")) {
                    val name = tag.drop(1).trim()
                    val at = open.indexOfLast { it.name == name }
                    if (at > 0) while (open.size > at) open.removeAt(open.lastIndex)
                    continue
                }
                val closed = tag.endsWith("/")
                if (closed) tag = tag.dropLast(1)
                val cut = tag.indexOfFirst { it.isWhitespace() }.let { if (it < 0) tag.length else it }
                val node = XmlNode(tag.substring(0, cut), tag.substring(cut))
                top.children += node
                if (!closed && open.size < MAX_DEPTH) open += node
            }
            return root
        }
    }
}
