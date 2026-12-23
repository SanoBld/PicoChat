package com.picochat.app.platform

import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.picochat.app.core.AppVisibility
import com.picochat.app.util.AndroidContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/** Gives the shared code the app context, the visible activity and the permission dialogs. */
object AndroidPlatform : Application.ActivityLifecycleCallbacks {
    private var visible = WeakReference<ComponentActivity>(null)
    private val requests = AtomicInteger()
    private var started = 0 // windows on screen: the app and the assistant card

    /** The activity in front, or the last one that was. */
    val activity: ComponentActivity? get() = visible.get()?.takeUnless { it.isDestroyed }

    /** Called by the application class, before anything else. */
    fun init(app: Application) {
        AndroidContext.app = app
        AppVisibility.set(false) // a notification button can start the app without any window
        app.registerActivityLifecycleCallbacks(this)
    }

    fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(AndroidContext.app, permission) == PackageManager.PERMISSION_GRANTED

    /** Shows the Android dialog for what is not granted yet. True when at least one is granted at the end. */
    suspend fun request(vararg permissions: String): Boolean {
        if (permissions.any(::granted)) return true
        val host = activity ?: return false
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val launcher = host.activityResultRegistry.register(
                    "pico_permission_${requests.incrementAndGet()}",
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { if (cont.isActive) cont.resume(Unit) }
                launcher.launch(arrayOf(*permissions))
            }
        }
        return permissions.any(::granted)
    }

    private fun remember(a: Activity) {
        if (a is ComponentActivity) visible = WeakReference(a)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = remember(activity)
    override fun onActivityStarted(activity: Activity) {
        remember(activity)
        AppVisibility.set(++started > 0)
    }

    override fun onActivityResumed(activity: Activity) = remember(activity)
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = AppVisibility.set(--started > 0)
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        if (visible.get() === activity) visible.clear()
    }
}
