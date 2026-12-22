package com.picochat.app

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Picture of the screen, from the session to the assistant card (same process). */
object AssistScreenshot {
    val path = MutableStateFlow<String?>(null)
    private val turn = AtomicInteger()

    /** Forgets the picture, also one that is still being saved. */
    fun clear() {
        turn.incrementAndGet()
        path.value = null
    }

    fun save(context: Context, picture: Bitmap) {
        val mine = turn.incrementAndGet()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val dir = File(context.cacheDir, "assist").apply { mkdirs() }
                val file = File(dir, "screen_$mine.jpg")
                file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
                if (turn.get() == mine) path.value = file.absolutePath else file.delete()
            }
        }
    }
}

/** Assist session (power button hold, swipe from a corner): opens the assistant card over the current app. */
class PicoSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        AssistScreenshot.clear()
        startAssistantActivity(Intent(context, AssistActivity::class.java))
        hide()
    }

    /** Android gives it when "Use screenshot" is on in its settings. Never kept on the lock screen. */
    override fun onHandleScreenshot(screenshot: Bitmap?) {
        super.onHandleScreenshot(screenshot)
        if (screenshot == null || context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        AssistScreenshot.save(context.applicationContext, screenshot)
    }
}
