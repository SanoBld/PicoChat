// "PicoChat wants to use the internet: allow?" Shown before a web search, the weather, scores or a map
// (can be turned off in the settings).
// Ported from Flutter: lib/widgets/net_consent.dart
package com.picochat.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.NetGate
import com.picochat.app.l10n.tr

/** Put it once above every page. While it is shown nowhere, the services stay offline. */
@Composable
fun NetConsentHost() {
    val request by NetGate.request.collectAsState()
    val what = request ?: return
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        icon = { Icon(Icons.Rounded.Public, null) },
        title = { Text(tr("net_title")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("net_body"))
                Text(
                    what,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(s.surfaceContainerHighest).padding(12.dp),
                    style = t.bodyMedium,
                )
                Text(tr("net_note"), style = t.bodySmall)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                M3DialogButtons(
                    dismissLabel = tr("net_deny"),
                    onDismiss = { NetGate.answer(false) },
                    confirmLabel = tr("net_allow"),
                    onConfirm = { NetGate.answer(true) },
                )
                TextButton(onClick = {
                    Prefs.webAsk.set(false)
                    NetGate.answer(true)
                }) { Text(tr("net_always")) }
            }
        },
    )
}
