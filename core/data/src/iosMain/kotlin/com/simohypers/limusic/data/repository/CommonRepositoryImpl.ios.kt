package com.simohypers.limusic.data.repository

import com.simohypers.limusic.domain.data.model.cookie.CookieItem
import com.simohypers.limusic.logger.Logger
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPCookieStorage
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSince1970

actual fun setProxyAuthenticator(username: String, password: String) {
    // NSURLSession has no process-wide proxy authenticator hook; proxy credentials are not wired on iOS yet.
    Logger.d("CommonRepositoryImpl", "setProxyAuthenticator ignored on iOS")
}

actual fun clearProxyAuthenticator() = Unit

actual fun getCookies(url: String, packageName: String): CookieItem =
    try {
        val nsUrl = NSURL.URLWithString(url)
        val cookies = nsUrl?.let { NSHTTPCookieStorage.sharedHTTPCookieStorage.cookiesForURL(it) }.orEmpty()
        val list = cookies.mapNotNull { raw ->
            val c = raw as? NSHTTPCookie ?: return@mapNotNull null
            CookieItem.Content(
                domain = c.domain,
                name = c.name,
                value = c.value,
                isSecure = c.secure,
                expiresUtc = ((c.expiresDate?.timeIntervalSince1970 ?: 0.0) * 1000.0).toLong(),
                hostKey = c.domain.removePrefix("."),
                path = c.path,
            )
        }
        CookieItem(url, list)
    } catch (e: Exception) {
        Logger.w("CommonRepositoryImpl", "getCookies: $e")
        CookieItem(url, emptyList())
    }
