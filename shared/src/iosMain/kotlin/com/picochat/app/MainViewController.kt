package com.picochat.app

import androidx.compose.ui.window.ComposeUIViewController
import com.picochat.app.core.IosAppVisibility
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.ui.App
import platform.UIKit.UIViewController

/** Called from iosApp/ContentView.swift. */
@Suppress("FunctionNaming")
fun MainViewController(): UIViewController {
    IosAppVisibility.install()
    SystemNotifications.install()
    return ComposeUIViewController { App() }
}
