package com.picochat.app.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController

private fun topViewController(): UIViewController? {
    var vc: UIViewController? = UIApplication.sharedApplication.keyWindow?.rootViewController
    while (true) vc = vc?.presentedViewController ?: return vc
}

internal actual val shareSheet = true

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun openShareSheet(path: String?, mime: String, text: String?): Boolean = withContext(Dispatchers.Main) {
    val top = topViewController() ?: return@withContext false
    val items = listOfNotNull(path?.let { NSURL.fileURLWithPath(it) }, text)
    val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
    // On iPad the sheet needs an anchor.
    sheet.popoverPresentationController?.let {
        it.sourceView = top.view
        it.sourceRect = top.view.bounds
    }
    top.presentViewController(sheet, animated = true, completion = null)
    true
}
