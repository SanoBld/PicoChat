package com.picochat.app

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import com.picochat.app.domain.ChatService
import com.picochat.app.platform.AndroidPlatform

/** Process entry point: gives the shared code access to Android. */
class PicoChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this)
    }

    /** In the background and the phone is short of memory: Android would close the app, the model goes first. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) return
        val memory = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        if (memory.lowMemory || memory.availMem < memory.totalMem / 6) ChatService.freeMemory()
    }
}
