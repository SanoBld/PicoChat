// What an AI can and cannot do, as groups: it can, it can a little, it cannot.
package com.picochat.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.domain.Ability
import com.picochat.app.domain.Can
import com.picochat.app.domain.Skill
import com.picochat.app.l10n.tr

val Skill.icon: ImageVector
    get() = when (this) {
        Skill.CHAT -> Icons.AutoMirrored.Rounded.Chat
        Skill.DOCS -> Icons.Rounded.Description
        Skill.FILES -> Icons.Rounded.NoteAdd
        Skill.EDIT -> Icons.Rounded.EditNote
        Skill.CODE -> Icons.Rounded.Code
        Skill.REASON -> Icons.Rounded.Psychology
        Skill.SEE -> Icons.Rounded.Image
        Skill.DRAW -> Icons.Rounded.Brush
        Skill.OBJECTS_3D -> Icons.Rounded.ViewInAr
        Skill.VOICE -> Icons.Rounded.Mic
        Skill.WEB -> Icons.Rounded.Public
        Skill.OFFLINE -> Icons.Rounded.WifiOff
    }

@Composable
fun AbilityList(abilities: List<Ability>, modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        Group("picker_yes", abilities.filter { it.can == Can.YES }, s.primary, s.onSurface)
        Group("picker_some", abilities.filter { it.can == Can.SOME }, s.tertiary, s.onSurface)
        Group("picker_no", abilities.filter { it.can == Can.NO }, s.outline, s.onSurfaceVariant)
    }
}

@Composable
private fun Group(title: String, abilities: List<Ability>, tint: Color, text: Color) {
    if (abilities.isEmpty()) return
    val t = MaterialTheme.typography
    Text(tr(title), Modifier.padding(top = 6.dp).semantics { heading() }, style = t.labelLarge, fontWeight = FontWeight.Bold, color = tint)
    abilities.forEach { a ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(a.skill.icon, null, Modifier.size(18.dp), tint = tint)
            Column(Modifier.weight(1f)) {
                Text(tr(a.skill.key), style = t.bodyMedium, color = text)
                if (a.note.isNotEmpty()) Text(tr(a.note, mapOf("name" to a.name)), style = t.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
