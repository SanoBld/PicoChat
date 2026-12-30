package com.picochat.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.picochat.app.platform.LaunchAction
import com.picochat.app.platform.LaunchActions
import com.picochat.app.platform.LaunchLinks
import com.picochat.app.platform.NotifIntents
import com.picochat.app.ui.App
import com.picochat.app.util.registerFileDialogs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        registerFileDialogs()
        // Not after a rotation, nor when reopened from the recent apps: the action was already done.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) handle(intent)
        AndroidPlatform.activity = this
        setContent { App() }
    }

    override fun onDestroy() {
        if (AndroidPlatform.activity === this) AndroidPlatform.activity = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /**
     * Launcher shortcuts, quick settings, widget, picochat:// links, "Share" menu and "Open with", text selection menu,
     * "Open in the app" of the assistant card, notifications.
     */
    private fun handle(intent: Intent) {
        if (NotifIntents.handle(intent)) return
        val link = intent.dataString?.let(LaunchLinks::parse)
        if (link != null) return LaunchActions.post(link)
        if (Incoming.handle(this, intent)) return
        val action = when (intent.action) {
            "com.picochat.app.NEW_CHAT" -> LaunchAction.NewChat
            "com.picochat.app.VOICE" -> LaunchAction.Voice
            "com.picochat.app.WEB" -> LaunchAction.Web
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.let { LaunchAction.Draft(it.toString()) }
            else -> intent.getStringExtra(EXTRA_CHAT)?.let { LaunchAction.OpenChat(it) }
        }
        if (action != null) LaunchActions.post(action)
    }

    companion object {
        const val EXTRA_CHAT = "chat"
    }
}
