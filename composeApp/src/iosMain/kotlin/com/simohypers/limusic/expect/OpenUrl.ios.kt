package com.simohypers.limusic.expect

import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication

actual fun openUrl(url: String) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    UIApplication.sharedApplication.openURL(nsUrl)
}

actual fun shareUrl(
    title: String,
    url: String,
) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    val controller = UIActivityViewController(activityItems = listOf(title, nsUrl), applicationActivities = null)
    topViewController()?.presentViewController(controller, animated = true, completion = null)
}

internal fun topViewController(): platform.UIKit.UIViewController? {
    var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (top.presentedViewController != null) {
        top = top.presentedViewController!!
    }
    return top
}

internal fun presentActivity(items: List<Any>) {
    val top = topViewController() ?: return
    val controller = UIActivityViewController(activityItems = items, applicationActivities = null)
    top.presentViewController(controller, animated = true, completion = null)
}
