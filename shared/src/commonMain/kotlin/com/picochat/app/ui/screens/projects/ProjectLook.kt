// How a project looks: its emoji on its colour, and the choice of both.
package com.picochat.app.ui.screens.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.picochat.app.data.store.Project
import com.picochat.app.l10n.tr
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.firstSymbol

private val COLORS = listOf(0xFFE5534B, 0xFFF0883E, 0xFFD9B116, 0xFF46A758, 0xFF12A594, 0xFF3E8EDE, 0xFF8E6FE0, 0xFFD6589F).map(::Color)

/** Suggestions only: any emoji can be typed in the field below them. */
private val EMOJIS = (
    "📁 📚 📖 🎓 ✏️ 📝 💻 🖥️ 📱 🤖 🔧 ⚙️ 🧪 🔬 🧮 📐 💼 📊 📈 💰 🏦 ⚖️ 🗂️ 📅 ✈️ 🧳 🗺️ 🚗 🚲 🏠 🛠️ 🌱 " +
        "🍳 🥗 🍰 ☕ 💪 🏃 ⚽ 🏀 🎮 🎲 🎨 🖌️ 📷 🎬 🎵 🎸 ✍️ 💡 ❤️ ⭐ 🔥 🚀 🌍 🐶 🐱 🦊 🐼 🌸 🌙 ☀️ 🎁"
    ).split(' ')

/** The project's colour, or the colour of the theme when it has none. */
@Composable
internal fun projectColor(color: Int): Color = COLORS.getOrNull(color - 1) ?: MaterialTheme.colorScheme.primary

/** The emoji of a project on a tint of its colour. */
@Composable
internal fun ProjectBadge(project: Project, size: Dp = 40.dp, modifier: Modifier = Modifier) = Badge(project.icon, project.color, size, modifier)

@Composable
private fun Badge(icon: String, color: Int, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.34f)).background(projectColor(color).copy(alpha = 0.24f)),
        contentAlignment = Alignment.Center,
    ) { Text(icon, fontSize = (size.value * 0.52f).sp, maxLines = 1) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookPicker(icon: String, color: Int, onIcon: (String) -> Unit, onColor: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var typed by remember { mutableStateOf("") }
    Badge(icon, color, 64.dp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (i in 0..COLORS.size) {
            val label = tr("proj_color", mapOf("n" to "${i + 1}"))
            Box(
                Modifier.size(32.dp).clip(CircleShape).m3Clickable(onClick = { onColor(i) }, shape = CircleShape).background(projectColor(i))
                    .border(if (i == color) 3.dp else 0.dp, if (i == color) scheme.onSurface else Color.Transparent, CircleShape)
                    .semantics { contentDescription = label },
            )
        }
    }
    OutlinedTextField(
        typed,
        { text ->
            typed = firstSymbol(text.removePrefix(typed).ifEmpty { text })
            if (typed.isNotEmpty()) onIcon(typed)
        },
        Modifier.fillMaxWidth(),
        label = { Text(tr("proj_any_emoji")) },
        singleLine = true,
        shape = RoundedCornerShape(20.dp),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (e in EMOJIS) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).m3Clickable(onClick = { onIcon(e) }, shape = CircleShape)
                    .background(if (e == icon) scheme.primaryContainer else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) { Text(e, fontSize = 22.sp) }
        }
    }
}
