package com.picochat.app.domain

import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.l10n.tr
import com.picochat.app.platform.AppShare
import com.picochat.app.util.FilePick
import com.picochat.app.util.text

/** A chat as a readable text, to share it or keep it outside the app. */
object ChatExport {
    fun markdown(c: Conversation): String = buildString {
        append("# ").append(c.title.ifBlank { tr("new_chat") }).append("\n\n")
        for (m in c.messages) {
            val body = withoutThoughts(m.text).trim()
            if (m.role == ChatRole.SYSTEM || (body.isEmpty() && m.files.isEmpty())) continue
            append("**").append(if (m.role == ChatRole.USER) tr("export_me") else "Pico").append("**\n\n")
            if (m.files.isNotEmpty()) append("_").append(m.files.joinToString()).append("_\n\n")
            if (body.isNotEmpty()) append(body).append("\n\n")
            if (m.sources.isNotEmpty()) {
                m.sources.forEach { append("- [").append(it["title"].text().orEmpty()).append("](").append(it["url"].text().orEmpty()).append(")\n") }
                append("\n")
            }
        }
    }.trimEnd() + "\n"

    private fun fileName(c: Conversation) = c.title.ifBlank { "chat" }.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(60) + ".md"

    /** Share sheet on phones, "save as" on computers. False when cancelled. */
    suspend fun send(c: Conversation): Boolean {
        val bytes = markdown(c).encodeToByteArray()
        return if (AppShare.supported) AppShare.file(fileName(c), bytes) else FilePick.save(fileName(c), bytes)
    }
}
