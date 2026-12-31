package com.picochat.app.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.M3BarAction
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3Overlay
import com.picochat.app.ui.theme.m3Clickable
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

private fun ChatMessage.number(key: String): Double = (stats[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0
private fun ChatMessage.count(key: String): Int = number(key).toInt()
private fun ChatMessage.text(key: String): String = (stats[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun ChatMessage.flag(key: String): Boolean = (stats[key] as? JsonPrimitive)?.booleanOrNull == true

private fun tenth(v: Double) = "${(v * 10).roundToInt() / 10.0}"
private fun seconds(ms: Double) = "${tenth(ms / 1000)} s"
private fun amount(n: Int, exact: Boolean) = if (exact) "$n" else "~$n"

/** "Advanced information" under an answer: the essential on one line, a press shows all the rest. */
@Composable
internal fun AnswerDetails(chatId: String, m: ChatMessage) {
    var open by remember { mutableStateOf(false) }
    val s = MaterialTheme.colorScheme
    val line = listOfNotNull(
        m.count("tokens").takeIf { it > 0 }?.let { "${amount(it, m.flag("exact"))} ${tr("dev_tokens")}" },
        m.number("tps").takeIf { it > 0 }?.let { "${tenth(it)} ${tr("dev_tps")}" },
        m.number("ms").takeIf { it > 0 }?.let(::seconds),
    ).joinToString(" · ")
    if (line.isEmpty()) return
    Row(
        Modifier.padding(top = 2.dp).m3Clickable(onClick = { open = true }, shape = RoundedCornerShape(12.dp)).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.QueryStats, contentDescription = tr("dev_title"), Modifier.size(15.dp), tint = s.onSurfaceVariant)
        Text(line, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant)
    }
    if (open) DetailsSheet(chatId, m) { open = false }
}

private fun answerRows(m: ChatMessage): List<Pair<String, String>> = buildList {
    fun add(label: String, value: String) {
        // "Top-p" and "Top-k" are the same in every language
        if (value.isNotEmpty()) add((if (label.startsWith("Top-")) label else tr(label)) to value)
    }
    val exact = m.flag("exact")
    val inExact = m.flag("promptExact")
    val read = m.count("promptTok")
    val written = m.count("tokens")
    add("dev_model", m.text("model"))
    if (m.stats.containsKey("cloud")) add("dev_where", tr(if (m.flag("cloud")) "dev_online" else "dev_local"))
    if (read > 0) add("dev_in", amount(read, inExact))
    if (written > 0) add("dev_out", amount(written, exact))
    if (m.count("reasoningTok") > 0) add("dev_reasoning", "${m.count("reasoningTok")}")
    if (read > 0 && written > 0) add("dev_total", amount(read + written, exact && inExact))
    val context = m.count("ctx")
    if (context > 0 && read > 0) {
        val percent = ((read + written) * 100.0 / context).roundToInt()
        add("dev_context", "${if (percent < 1) "< 1" else "$percent"} % / $context")
    }
    if (m.number("tps") > 0) add("dev_speed", "${tenth(m.number("tps"))} ${tr("dev_tps")}")
    if (m.number("firstMs") > 0) add("dev_first_long", seconds(m.number("firstMs")))
    if (m.number("ms") > 0) add("dev_duration", seconds(m.number("ms")))
    if (m.count("requests") > 1) add("dev_requests", "${m.count("requests")} · ${m.count("spentIn") + m.count("spentOut")} ${tr("dev_tokens")}")
    add("dev_temperature", m.text("temperature"))
    add("Top-p", m.text("topP"))
    add("Top-k", m.text("topK"))
    add("dev_max", m.text("maxTok"))
}

/** The tokens of all the answers of a chat. Each one reads the conversation again: the sum is what a service counts. */
private fun chatRows(answers: List<ChatMessage>): List<Pair<String, String>> {
    val counted = answers.filter { it.count("tokens") > 0 }
    if (counted.isEmpty()) return emptyList()
    fun read(m: ChatMessage) = if (m.count("requests") > 1) m.count("spentIn") else m.count("promptTok")
    fun written(m: ChatMessage) = if (m.count("requests") > 1) m.count("spentOut") else m.count("tokens")
    val exact = counted.all { it.flag("exact") && it.flag("promptExact") }
    val read = counted.sumOf(::read)
    val written = counted.sumOf(::written)
    return listOf(
        tr("dev_answers") to "${counted.size}",
        tr("dev_in") to amount(read, exact),
        tr("dev_out") to amount(written, exact),
        tr("dev_total") to amount(read + written, exact),
    )
}

@Composable
private fun DetailsSheet(chatId: String, m: ChatMessage, onDismiss: () -> Unit) {
    val s = MaterialTheme.colorScheme
    var prompt by remember { mutableStateOf(false) }
    val answer = answerRows(m)
    val chat = chatRows(ChatStore.get(chatId)?.messages.orEmpty().filter { it.role == ChatRole.ASSISTANT })
    if (prompt) return PromptSheet(m.prompt) { prompt = false }
    ChatSheet(onDismiss) {
        SheetTitle(tr("dev_title")) {
            M3BarAction(
                Icons.Rounded.ContentCopy, tr("copy"),
                onClick = { M3Overlay.copy((answer + chat).joinToString("\n") { "${it.first}: ${it.second}" }, tr("copied")) },
                index = 0, groupSize = 1,
            )
        }
        SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Rows(tr("dev_answer"), answer)
                if (chat.isNotEmpty()) Rows(tr("dev_chat"), chat)
                if ((answer + chat).any { it.second.startsWith("~") }) {
                    Text(tr("dev_estimate"), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
                }
            }
        }
        if (m.prompt.isNotEmpty()) {
            M3Chip(tr("dev_view_prompt"), selected = false, onSelected = { prompt = true }, icon = Icons.Rounded.Terminal)
        }
    }
}

@Composable
private fun Rows(title: String, rows: List<Pair<String, String>>) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Column {
        Text(title, Modifier.padding(start = 6.dp, bottom = 6.dp), style = t.labelLarge, fontWeight = FontWeight.ExtraBold, color = s.primary)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(s.surfaceContainerHigh).padding(vertical = 6.dp)) {
            for ((label, value) in rows) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, style = t.bodyMedium, color = s.onSurfaceVariant)
                    Text(value, Modifier.weight(1f), style = t.bodyMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                }
            }
        }
    }
}
