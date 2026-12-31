package com.picochat.app.util

private const val JOINER = 0x200D

/**
 * The first character a person sees in [text]: one emoji can be made of several code points (skin tone, flag,
 * family joined together, keycap). "" when [text] is blank.
 */
fun firstSymbol(text: String): String {
    val s = text.trim()
    if (s.isEmpty()) return ""
    fun codeAt(i: Int): Int {
        val c = s[i]
        val next = s.getOrNull(i + 1)
        return if (c.isHighSurrogate() && next != null && next.isLowSurrogate()) 0x10000 + ((c.code - 0xD800) shl 10) + (next.code - 0xDC00) else c.code
    }
    fun width(code: Int) = if (code > 0xFFFF) 2 else 1
    fun flag(code: Int) = code in 0x1F1E6..0x1F1FF
    // Variation selector, skin tones, keycap, tags of regional flags
    fun extends(code: Int) = code == 0xFE0F || code == 0xFE0E || code == 0x20E3 || code in 0x1F3FB..0x1F3FF || code in 0xE0020..0xE007F

    val first = codeAt(0)
    var end = width(first)
    if (flag(first) && end < s.length && flag(codeAt(end))) end += 2
    while (end < s.length) {
        val code = codeAt(end)
        end += when {
            extends(code) -> width(code)
            code == JOINER && end + 1 < s.length -> 1 + width(codeAt(end + 1))
            else -> break
        }
    }
    return s.substring(0, end)
}
