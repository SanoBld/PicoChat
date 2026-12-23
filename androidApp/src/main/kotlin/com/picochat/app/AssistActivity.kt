package com.picochat.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.picochat.app.domain.DeviceData
import com.picochat.app.platform.AssistHost
import com.picochat.app.ui.screens.assist.AssistApp
import kotlinx.coroutines.flow.MutableStateFlow

/** See-through window with the assistant card. It also works on the lock screen. The card draws its own animations. */
class AssistActivity : ComponentActivity(), AssistHost {
    override val screenshot = AssistScreenshot.path
    override val locked = MutableStateFlow(false)
    private var unlocking = false // the code of the phone is being asked

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        super.onCreate(savedInstanceState)
        noAnimation(opening = true)
        enableEdgeToEdge()
        checkLock()
        setContent { AssistApp(this) }
    }

    override fun onResume() {
        super.onResume()
        checkLock()
    }

    /** Another app or the home screen is in front: an assistant that nobody sees must not keep the microphone. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing && !unlocking) finish()
    }

    private fun checkLock() {
        val isLocked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        locked.value = isLocked
        DeviceData.locked = isLocked
        if (isLocked) AssistScreenshot.clear()
    }

    override fun close() = finish()

    // Here and not in onDestroy: that one can come after the next card is already open.
    override fun finish() {
        AssistScreenshot.clear()
        DeviceData.locked = false
        super.finish()
        noAnimation(opening = false)
    }

    override fun openApp(chatId: String?) {
        fun open() {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_CHAT, chatId),
            )
            finish()
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return open()
        // asks for the PIN or the fingerprint first
        unlocking = true
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = open()
            override fun onDismissCancelled() = finish()
            override fun onDismissError() = finish()
        })
    }

    private fun noAnimation(opening: Boolean) {
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(if (opening) OVERRIDE_TRANSITION_OPEN else OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
