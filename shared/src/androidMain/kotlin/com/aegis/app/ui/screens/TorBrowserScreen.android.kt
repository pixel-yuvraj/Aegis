package com.aegis.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.aegis.app.ui.components.TorBrowserState

/**
 * Singleton holder for the active [WebView] instance.
 *
 * Ensures that minimizing and expanding the browser preserves the exact page scroll,
 * active DOM state, and prevents blank screen glitches on re-expand.
 */
object TorWebViewHolder {
    private var activeWebView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreate(context: Context, socksPort: Int): WebView {
        if (activeWebView == null) {
            activeWebView = WebView(context.applicationContext).apply {
                configureTorProxy(this, socksPort)
                applyPrivacySettings(settings)

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        TorBrowserState.isLoading = true
                        if (url != null) {
                            TorBrowserState.updateUrl(url)
                        }
                        injectWebRtcBlocker(view)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        TorBrowserState.isLoading = false
                        if (url != null) {
                            TorBrowserState.updateUrl(url)
                        }
                        TorBrowserState.canGoBack = view?.canGoBack() ?: false
                        TorBrowserState.canGoForward = view?.canGoForward() ?: false
                        injectWebRtcBlocker(view)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        return false
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        super.onReceivedTitle(view, title)
                    }
                }
            }
        } else {
            configureTorProxy(activeWebView!!, socksPort)
        }
        return activeWebView!!
    }

    fun destroy() {
        activeWebView?.let { webView ->
            try {
                webView.stopLoading()
                webView.clearCache(true)
                webView.clearHistory()
                CookieManager.getInstance().removeAllCookies(null)
                webView.destroy()
            } catch (e: Exception) {
                Log.e("TorBrowser", "Error destroying WebView", e)
            }
        }
        activeWebView = null
    }

    fun goBack(): Boolean {
        return if (activeWebView?.canGoBack() == true) {
            activeWebView?.goBack()
            true
        } else {
            false
        }
    }

    fun goForward() {
        if (activeWebView?.canGoForward() == true) {
            activeWebView?.goForward()
        }
    }
}

/**
 * Android platform implementation of [TorBrowserPlatformView].
 */
@Composable
actual fun TorBrowserPlatformView(
    url: String,
    torSocksPort: Int,
    modifier: Modifier,
) {
    val context = LocalContext.current

    val webView = remember(context, torSocksPort) {
        TorWebViewHolder.getOrCreate(context, torSocksPort)
    }

    // Attach back navigation action
    LaunchedEffect(Unit) {
        TorBrowserState.goBackAction = { TorWebViewHolder.goBack() }
    }

    // Handle incoming loadUrl requests from TorBrowserState
    val requestedUrl = TorBrowserState.requestedUrl
    LaunchedEffect(requestedUrl) {
        if (!requestedUrl.isNullOrBlank()) {
            webView.loadUrl(requestedUrl)
            TorBrowserState.requestedUrl = null
        } else if (webView.url.isNullOrBlank()) {
            webView.loadUrl(TorBrowserState.currentUrl)
        }
    }

    // Teardown cleanup only when closed completely
    DisposableEffect(Unit) {
        onDispose {
            if (!TorBrowserState.isOpen) {
                TorWebViewHolder.destroy()
            }
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun applyPrivacySettings(settings: WebSettings) {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = false
    @Suppress("DEPRECATION")
    settings.databaseEnabled = false
    settings.setGeolocationEnabled(false)
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mediaPlaybackRequiresUserGesture = true
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true

    // Tor Browser Spoofed User-Agent
    settings.userAgentString = "Mozilla/5.0 (Android 13; Mobile; rv:109.0) Gecko/114.0 Firefox/114.0"
}

private fun configureTorProxy(webView: WebView, socksPort: Int) {
    val host = "127.0.0.1"
    try {
        System.setProperty("socksProxyHost", host)
        System.setProperty("socksProxyPort", socksPort.toString())
        System.setProperty("http.proxyHost", host)
        System.setProperty("http.proxyPort", socksPort.toString())
        System.setProperty("https.proxyHost", host)
        System.setProperty("https.proxyPort", socksPort.toString())

        val proxyControllerClass = Class.forName("androidx.webkit.ProxyController")
        val getInstanceMethod = proxyControllerClass.getMethod("getInstance")
        val instance = getInstanceMethod.invoke(null)

        val builderClass = Class.forName("androidx.webkit.ProxyConfig${'$'}Builder")
        val builder = builderClass.newInstance()
        val addProxyRuleMethod = builderClass.getMethod("addProxyRule", String::class.java)
        addProxyRuleMethod.invoke(builder, "socks://$host:$socksPort")

        val buildMethod = builderClass.getMethod("build")
        val proxyConfig = buildMethod.invoke(builder)

        val executorClass = Class.forName("java.util.concurrent.Executor")
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

        val setProxyOverrideMethod = proxyControllerClass.getMethod(
            "setProxyOverride",
            Class.forName("androidx.webkit.ProxyConfig"),
            executorClass,
            Runnable::class.java
        )
        setProxyOverrideMethod.invoke(instance, proxyConfig, executor, Runnable {
            Log.i("TorBrowser", "ProxyController SOCKS5 proxy override successfully applied!")
        })
    } catch (t: Throwable) {
        Log.w("TorBrowser", "ProxyController setup note: ${t.message}")
    }
}

/**
 * Injects a WebRTC kill switch into the page window context to prevent local IP leaks via STUN/TURN.
 */
private fun injectWebRtcBlocker(view: WebView?) {
    val jsBlocker = """
        (function() {
            window.RTCPeerConnection = undefined;
            window.webkitRTCPeerConnection = undefined;
            window.mozRTCPeerConnection = undefined;
            if (navigator.mediaDevices) {
                navigator.mediaDevices.getUserMedia = undefined;
            }
        })();
    """.trimIndent()
    view?.evaluateJavascript(jsBlocker, null)
}
