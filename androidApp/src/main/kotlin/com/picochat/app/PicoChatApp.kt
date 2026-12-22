package com.picochat.app

import android.app.Application
import com.picochat.app.platform.AndroidPlatform

/** Process entry point: gives the shared code access to Android. */
class PicoChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this)
    }
}
