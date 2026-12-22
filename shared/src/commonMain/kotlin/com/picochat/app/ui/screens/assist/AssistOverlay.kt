package com.picochat.app.ui.screens.assist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.picochat.app.domain.AppServices
import com.picochat.app.platform.AssistHost
import com.picochat.app.ui.theme.PicoTheme

/** Root of the assistant window: loads the app data, then shows the card over the current app. */
@Composable
fun AssistApp(host: AssistHost) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        AppServices.load()
        ready = true
    }
    if (ready) PicoTheme { AssistOverlay(host) }
}

/** Placeholder of the assistant card. */
@Composable
fun AssistOverlay(host: AssistHost) {
    Box(Modifier.fillMaxSize().clickable { host.close() }, contentAlignment = Alignment.BottomCenter) {
        Surface(Modifier.padding(16.dp), tonalElevation = 3.dp) {
            Text("PicoChat", Modifier.clickable { host.openApp() }.padding(24.dp))
        }
    }
}
