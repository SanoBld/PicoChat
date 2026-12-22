package com.picochat.app

import android.app.Activity

/** The visible activity, for the screen refresh rate and the system pickers. */
object AndroidPlatform {
    /** Set by MainActivity, null when no window is open. */
    @Volatile
    var activity: Activity? = null
}
