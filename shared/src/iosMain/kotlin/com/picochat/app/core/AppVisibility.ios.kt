package com.picochat.app.core

import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIApplicationWillResignActiveNotification

/**
 * Tells [AppVisibility] when iOS sends the app to the background or brings it back,
 * so polling, loops and videos pause there like on Android and desktop. No Swift code needed.
 */
object IosAppVisibility {
    private var installed = false
    private val _active = MutableStateFlow(true)

    /** False a moment before the app leaves the screen: iOS refuses the graphics chip to an app in the background. */
    val active: StateFlow<Boolean> = _active

    /** How many times the app stopped being active. */
    @Volatile
    var pauses = 0
        private set

    fun install() {
        if (installed) return
        installed = true
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, main) { _ -> AppVisibility.set(false) }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, main) { _ -> AppVisibility.set(true) }
        center.addObserverForName(UIApplicationWillResignActiveNotification, null, main) { _ ->
            pauses++
            _active.value = false
        }
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ ->
            _active.value = true
            AppVisibility.set(true)
        }
    }
}
