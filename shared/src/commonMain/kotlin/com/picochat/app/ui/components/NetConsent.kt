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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.picochat.app.l10n.tr
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Lets a service ask the person before it goes online. [NetConsentHost] draws the question. */
object NetConsent {
    internal class Ask(val what: String, val answer: CompletableDeferred<Boolean>)

    internal val pending = MutableStateFlow<Ask?>(null)
    internal var hosts = 0
    private val oneAtATime = Mutex()

    /** [what] will be sent or looked up. False when it is refused, or when no window can ask: stay offline. */
    suspend fun ask(what: String): Boolean = oneAtATime.withLock {
        if (hosts == 0) return false
        val ask = Ask(what, CompletableDeferred())
        pending.value = ask
        try {
            ask.answer.await()
        } finally {
            pending.value = null
        }
    }
}

/** Put it once above every page. */
@Composable
fun NetConsentHost() {
    DisposableEffect(Unit) {
        NetConsent.hosts++
        onDispose {
            NetConsent.hosts--
            if (NetConsent.hosts == 0) NetConsent.pending.value?.answer?.complete(false)
        }
    }
    val pending by NetConsent.pending.collectAsState()
    val ask = pending ?: return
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
                    ask.what,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(s.surfaceContainerHighest).padding(12.dp),
                    style = t.bodyMedium,
                )
                Text(tr("net_note"), style = t.bodySmall)
            }
        },
        confirmButton = {
            M3DialogButtons(
                dismissLabel = tr("net_deny"),
                onDismiss = { ask.answer.complete(false) },
                confirmLabel = tr("net_allow"),
                onConfirm = { ask.answer.complete(true) },
            )
        },
    )
}
