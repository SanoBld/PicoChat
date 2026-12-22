// A failed answer: round badge, short title, one clear sentence, Retry, and the technical detail on demand.
// Ported from Flutter: lib/widgets/error_card.dart
package com.picochat.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SpeakerNotesOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.l10n.tr

private fun iconOf(kind: String): ImageVector? = when (kind) {
    "auth" -> Icons.Rounded.Lock
    "rateLimit" -> Icons.Rounded.HourglassTop
    "notFound" -> Icons.Rounded.SearchOff
    "badRequest" -> Icons.Rounded.ReportProblem
    "server" -> Icons.Rounded.CloudOff
    "network" -> Icons.Rounded.WifiOff
    "blocked" -> Icons.Rounded.Block
    "empty" -> Icons.Rounded.SpeakerNotesOff
    "local", "other" -> Icons.Rounded.ErrorOutline
    else -> null
}

/**
 * [kind] is the name of the cloud error, "local" for the model of the device, or "" for a message saved before
 * error kinds existed. [detail] is the raw message. A null [onRetry] hides the button (not the last answer).
 */
@Composable
fun ErrorCard(kind: String, detail: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val icon = iconOf(kind)
    val legacy = icon == null
    val k = if (legacy) "other" else kind
    val body = if (legacy) detail.ifEmpty { tr("gen_failed") } else tr("err_b_$k")
    val more = if (legacy) "" else detail.trim()
    var open by remember { mutableStateOf(false) }

    Column(
        modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(s.errorContainer)
            .padding(start = 14.dp, top = 14.dp, end = 16.dp, bottom = 12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            M3CookieBadge(s.error) { Icon(icon ?: Icons.Rounded.ErrorOutline, null, Modifier.size(22.dp), tint = s.onError) }
            Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tr("err_t_$k"), style = t.titleSmall, fontWeight = FontWeight.ExtraBold, color = s.onErrorContainer)
                Text(body, style = t.bodyMedium, color = s.onErrorContainer.copy(alpha = 0.85f))
            }
        }
        AnimatedVisibility(open && more.isNotEmpty()) {
            SelectionContainer {
                Text(
                    more,
                    Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(s.onErrorContainer.copy(alpha = 0.08f))
                        .padding(12.dp),
                    style = t.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = s.onErrorContainer,
                )
            }
        }
        if (onRetry != null || more.isNotEmpty()) {
            FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onRetry != null) TintPill(tr("retry"), Icons.Rounded.Refresh, s.error, s.onError, onRetry)
                if (more.isNotEmpty()) {
                    val soft = s.onErrorContainer.copy(alpha = 0.1f)
                    TintPill(
                        tr(if (open) "err_hide" else "err_details"),
                        if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        soft, s.onErrorContainer,
                    ) { open = !open }
                    if (open) TintPill(tr("copy"), Icons.Rounded.ContentCopy, soft, s.onErrorContainer) {
                        M3Overlay.copy(more, tr("copied"))
                    }
                }
            }
        }
    }
}

/** A pill button in the colours of the card it sits on; its corners tighten when pressed, like every other button. */
@Composable
internal fun TintPill(label: String, icon: ImageVector, color: Color, content: Color, onClick: () -> Unit) {
    M3MorphSurface(
        rest = M3Corners.all(20.dp),
        pressed = M3Corners.all(12.dp),
        color = color,
        height = 40.dp,
        padding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 18.dp),
        onClick = onClick,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = content)
            Text(label, style = MaterialTheme.typography.labelLarge, color = content)
        }
    }
}
