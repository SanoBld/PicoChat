package com.picochat.app.platform

/**
 * What the system can ask PicoChat in words: a picochat:// link (home screen actions, Siri, widgets, other apps)
 * or an option of the command line (menus of the taskbar and the Dock, start with the session).
 */
object LaunchLinks {
    const val SCHEME = "picochat"

    /** Null when the text is not one of these requests. A link never sends anything: at most it fills the field. */
    fun parse(text: String): LaunchAction? = when (text) {
        "--new-chat" -> LaunchAction.NewChat
        "--voice" -> LaunchAction.Voice
        "--web" -> LaunchAction.Web
        else -> fromLink(text)
    }

    private fun fromLink(link: String): LaunchAction? {
        if (!link.startsWith("$SCHEME:", ignoreCase = true)) return null
        val rest = link.substring(SCHEME.length + 1).removePrefix("//")
        val host = rest.substringBefore('?').trim('/').lowercase()
        val question = rest.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("q=") }?.removePrefix("q=")?.let(::decode).orEmpty()
        return when (host) {
            "new", "" -> LaunchAction.NewChat
            "voice" -> LaunchAction.Voice
            "web" -> LaunchAction.Web
            "ask" -> if (question.isBlank()) LaunchAction.NewChat else LaunchAction.Draft(question.take(MAX_QUESTION))
            else -> null
        }
    }

    /** Percent-encoding of a query. Broken sequences stay as they are. */
    private fun decode(value: String): String {
        val bytes = value.replace('+', ' ').encodeToByteArray()
        val out = ByteArray(bytes.size)
        var n = 0
        var i = 0
        while (i < bytes.size) {
            val code = if (bytes[i] == '%'.code.toByte() && i + 2 < bytes.size) {
                bytes.decodeToString(i + 1, i + 3).toIntOrNull(16)
            } else {
                null
            }
            if (code != null) {
                out[n++] = code.toByte()
                i += 3
            } else {
                out[n++] = bytes[i++]
            }
        }
        return out.decodeToString(0, n)
    }

    private const val MAX_QUESTION = 20_000
}
