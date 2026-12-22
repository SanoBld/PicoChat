package com.picochat.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.picochat.app.core.AppVisibility
import com.picochat.app.ui.App
import com.picochat.app.util.registerFileDialogs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        registerFileDialogs()
        AndroidPlatform.activity = this
        setContent { App() }
    }

    override fun onStart() {
        super.onStart()
        AppVisibility.set(true)
    }

    override fun onStop() {
        AppVisibility.set(false)
        super.onStop()
    }

    override fun onDestroy() {
        if (AndroidPlatform.activity === this) AndroidPlatform.activity = null
        super.onDestroy()
    }
}
