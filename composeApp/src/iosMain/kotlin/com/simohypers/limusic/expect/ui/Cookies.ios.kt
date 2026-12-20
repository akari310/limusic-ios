@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.simohypers.limusic.expect.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import com.simohypers.limusic.common.Config
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.darwin.NSObject
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.WebKit.WKWebsiteDataTypeCookies

// WKWebView keeps its cookies in its own store; the manager snapshots that store whenever a page
// finishes and answers getCookie from the snapshot (the login flow retries getCookie right after
// onPageFinished, so the snapshot is already warm by then).
private object IosWebViewCookieManager : WebViewCookieManager {
    private var snapshot: List<NSHTTPCookie> = emptyList()

    fun update(cookies: List<*>?) {
        snapshot = cookies?.filterIsInstance<NSHTTPCookie>().orEmpty()
    }

    override fun getCookie(url: String): String {
        val nsUrl = NSURL.URLWithString(url) ?: return ""
        val host = nsUrl.host?.lowercase() ?: return ""
        val urlPath = nsUrl.path ?: "/"
        val matched = LinkedHashMap<String, NSHTTPCookie>()
        for (cookie in snapshot) {
            val domain = cookie.domain.removePrefix(".").lowercase()
            if (host != domain && !host.endsWith(".$domain")) continue
            val path = cookie.path.ifEmpty { "/" }
            if (!urlPath.startsWith(path)) continue
            matched[cookie.name] = cookie
        }
        return matched.values.joinToString("; ") { "${it.name}=${it.value}" }
    }

    override fun removeAllCookies(done: () -> Unit) {
        snapshot = emptyList()
        WKWebsiteDataStore.defaultDataStore().removeDataOfTypes(
            setOf(WKWebsiteDataTypeCookies),
            NSDate.dateWithTimeIntervalSince1970(0.0),
        ) { done() }
    }
}

actual fun createWebViewCookieManager(): WebViewCookieManager = IosWebViewCookieManager

@Composable
actual fun PlatformWebView(
    state: MutableState<WebViewState>,
    initUrl: String,
    aboveContent: @Composable (BoxScope.() -> Unit),
    onPageFinished: (String) -> Unit,
) {
    val currentOnPageFinished = rememberUpdatedState(onPageFinished)
    val currentState = rememberUpdatedState(state)
    val delegate = remember {
        object : NSObject(), WKNavigationDelegateProtocol {
            // Reaching music.youtube.com is the finish line: SetSID has already set the YouTube
            // cookies on its redirect here. Cancel the load so the player page never renders and
            // report the URL at once; the login screen retries getCookie while the snapshot fills.
            override fun webView(
                webView: WKWebView,
                decidePolicyForNavigationAction: WKNavigationAction,
                decisionHandler: (WKNavigationActionPolicy) -> Unit,
            ) {
                val url = decidePolicyForNavigationAction.request.URL?.absoluteString ?: ""
                if (url.startsWith(Config.YOUTUBE_MUSIC_MAIN_URL)) {
                    decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
                    webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies ->
                        IosWebViewCookieManager.update(cookies)
                    }
                    currentState.value.value = WebViewState.Finished
                    currentOnPageFinished.value(url)
                    return
                }
                decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyAllow)
            }

            override fun webView(
                webView: WKWebView,
                didFinishNavigation: WKNavigation?,
            ) {
                currentState.value.value = WebViewState.Finished
                webView.configuration.websiteDataStore.httpCookieStore.getAllCookies { cookies ->
                    IosWebViewCookieManager.update(cookies)
                }
                currentOnPageFinished.value(webView.URL?.absoluteString ?: "")
            }
        }
    }
    val webView = remember {
        WKWebView(
            frame = CGRectMake(0.0, 0.0, 0.0, 0.0),
            configuration = WKWebViewConfiguration(),
        ).apply {
            navigationDelegate = delegate
            NSURL.URLWithString(initUrl)?.let { loadRequest(NSURLRequest.requestWithURL(it)) }
        }
    }
    Box {
        UIKitView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
        )
        aboveContent()
    }
}
