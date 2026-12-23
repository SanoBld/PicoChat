// Ported from LastStats: iosMain/.../system/IosSystem.kt (IosNotifications).
package com.picochat.app.platform

import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationAction
import platform.UserNotifications.UNNotificationActionOptionForeground
import platform.UserNotifications.UNNotificationActionOptionNone
import platform.UserNotifications.UNNotificationCategory
import platform.UserNotifications.UNNotificationCategoryOptionNone
import platform.UserNotifications.UNNotificationDefaultActionIdentifier
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

private const val TARGET = "target"
private const val TAP = "tap"

/** Shows banners while the app is open and sends taps and buttons to the app. */
private class NotificationDelegate(private val scope: CoroutineScope) : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) {
        withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionSound)
    }

    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        val info = didReceiveNotificationResponse.notification.request.content.userInfo
        val pressed = didReceiveNotificationResponse.actionIdentifier
        val id = if (pressed == UNNotificationDefaultActionIdentifier) info[TAP] as? String else pressed
        val action = NotifAction.of(id)
        if (action != null) scope.launch { NotifService.handle(action, info[TARGET] as? String ?: "") }
        withCompletionHandler()
    }
}

/**
 * Local notifications on iPhone. A progress bar cannot be updated in a notification there: only the results are
 * shown. The app gets about 30 more seconds in the background to finish a download or an answer.
 */
actual object SystemNotifications {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val center = UNUserNotificationCenter.currentNotificationCenter()
    private val delegate = NotificationDelegate(scope) // the system does not keep it alive

    @Volatile
    private var allowed = false
    private var background: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid // main thread only

    /** Called before the first screen, or the tap that opened the app is lost. */
    fun install() {
        center.delegate = delegate
        refreshPermission()
    }

    private fun refreshPermission() {
        center.getNotificationSettingsWithCompletionHandler { settings ->
            val s = settings?.authorizationStatus
            allowed = s == UNAuthorizationStatusAuthorized || s == UNAuthorizationStatusProvisional
        }
    }

    actual val supported = true
    actual val keepsAlive = false
    actual val showsProgress = false

    actual fun hasPermission(): Boolean {
        refreshPermission() // it can change in the settings of the iPhone: right at the next call
        return allowed
    }

    actual suspend fun requestPermission(): Boolean = suspendCancellableCoroutine { cont ->
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ ->
            allowed = granted
            if (cont.isActive) cont.resume(granted)
        }
    }

    actual fun openSettings(): Boolean {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return false
        scope.launch(Dispatchers.Main) {
            UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
        }
        return true
    }

    private fun label(a: NotifAction) = when (a) {
        NotifAction.Pause -> tr("pause")
        NotifAction.Resume -> tr("resume")
        NotifAction.Retry -> tr("retry")
        NotifAction.Cancel -> tr("cancel")
        NotifAction.Stop -> tr("stop")
        NotifAction.Chat, NotifAction.OpenChat -> tr("n_act_chat")
    }

    /** Sets of buttons are declared by name before a notification uses one. */
    private fun category(actions: List<NotifAction>): UNNotificationCategory = UNNotificationCategory.categoryWithIdentifier(
        categoryId(actions),
        actions = actions.map { a ->
            // Resume and retry need the app too: iOS would suspend the download right away.
            val options = if (a == NotifAction.Cancel || a == NotifAction.Pause) UNNotificationActionOptionNone else UNNotificationActionOptionForeground
            UNNotificationAction.actionWithIdentifier(a.id, label(a), options)
        },
        intentIdentifiers = emptyList<String>(),
        options = UNNotificationCategoryOptionNone,
    )

    private fun categoryId(actions: List<NotifAction>) = actions.joinToString("_") { it.id }

    private val buttons = listOf(
        listOf(NotifAction.Chat),
        listOf(NotifAction.Retry),
        listOf(NotifAction.Resume, NotifAction.Cancel),
    )

    actual fun post(spec: NotificationSpec) {
        if (!allowed || spec.hasProgress) return
        center.setNotificationCategories(buttons.map(::category).toSet()) // again each time: the language can change
        val content = UNMutableNotificationContent()
        content.setTitle(spec.title)
        content.setBody(spec.body)
        content.setUserInfo(mapOf(TARGET to spec.target, TAP to spec.tap?.id.orEmpty()))
        // Grouped by kind in the notification centre
        content.setThreadIdentifier(spec.channel.id)
        if (spec.actions.isNotEmpty()) content.setCategoryIdentifier(categoryId(spec.actions))
        content.setSound(UNNotificationSound.defaultSound())
        val request = UNNotificationRequest.requestWithIdentifier(spec.id.toString(), content, null)
        center.addNotificationRequest(request, withCompletionHandler = null)
    }

    actual fun cancel(id: Int) {
        center.removePendingNotificationRequestsWithIdentifiers(listOf(id.toString()))
        center.removeDeliveredNotificationsWithIdentifiers(listOf(id.toString()))
    }

    actual fun showRunning(spec: NotificationSpec) {
        scope.launch(Dispatchers.Main) {
            if (background != UIBackgroundTaskInvalid) return@launch
            // iOS closes an app that does not give the task back when its time is over
            background = UIApplication.sharedApplication.beginBackgroundTaskWithName("PicoChat") { endBackground() }
        }
    }

    actual fun stopRunning() {
        scope.launch(Dispatchers.Main) { endBackground() }
    }

    private fun endBackground() {
        if (background == UIBackgroundTaskInvalid) return
        UIApplication.sharedApplication.endBackgroundTask(background)
        background = UIBackgroundTaskInvalid
    }
}
