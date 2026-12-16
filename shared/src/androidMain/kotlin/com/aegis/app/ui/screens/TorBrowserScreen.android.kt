package com.aegis.app.ui.screens

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.aegis.app.ui.components.TorBrowserState
import kotlinx.coroutines.yield
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import java.io.File

/**
 * Singleton holder for the active [GeckoSession] instance.
 *
 * Uses Mozilla GeckoView engine for true browser security, completely isolated from
 * the system WebView. This avoids WebRTC leaks, DNS leaks, and correctly proxies
 * all traffic through the Tor SOCKS5 proxy via Gecko's low-level network preferences.
 * 
 * We only cache the Session (the engine state), NOT the GeckoView (the UI component).
 * This completely prevents IllegalStateExceptions when expanding/minimizing the browser in Compose.
 */
object TorGeckoViewHolder {
    var activeSession: GeckoSession? = null
        private set
    private var activeRuntime: GeckoRuntime? = null
    
    // Track if a page was ever loaded to avoid duplicate initial loads
    private var hasLoadedInitial = false

    fun getOrCreateSession(context: Context, socksPort: Int): GeckoSession? {
        return runCatching {
            if (activeRuntime == null) {
                val appCtx = context.applicationContext
                
                // Create config file for GeckoView to enforce proxy and privacy
                val configFile = File(appCtx.cacheDir, "geckoview-config.yaml")
                runCatching {
                    configFile.writeText("""
                        prefs:
                          network.proxy.type: 1
                          network.proxy.socks: "127.0.0.1"
                          network.proxy.socks_port: $socksPort
                          network.proxy.socks_remote_dns: true
                          media.peerconnection.enabled: false
                          dom.webaudio.enabled: false
                          network.dns.disablePrefetch: true
                          network.http.speculative-parallel-limit: 0
                          browser.cache.disk.enable: false
                          browser.cache.memory.enable: false
                          network.cookie.cookieBehavior: 2
                    """.trimIndent())
                }
                
                val runtimeSettings = GeckoRuntimeSettings.Builder()
                    .configFilePath(configFile.absolutePath)
                    .consoleOutput(false)
                    .javaScriptEnabled(TorBrowserState.isJsEnabled)
                    .build()

                activeRuntime = GeckoRuntime.create(appCtx, runtimeSettings)
            }

            if (activeSession == null) {
                val sessionSettings = GeckoSessionSettings.Builder()
                    .usePrivateMode(true)
                    .suspendMediaWhenInactive(true)
                    .build()
                    
                activeSession = GeckoSession(sessionSettings).apply {
                    progressDelegate = object : GeckoSession.ProgressDelegate {
                        override fun onPageStart(session: GeckoSession, url: String) {
                            TorBrowserState.isLoading = true
                            TorBrowserState.updateUrl(url)
                        }
                        override fun onPageStop(session: GeckoSession, success: Boolean) {
                            TorBrowserState.isLoading = false
                        }
                    }
                    
                    navigationDelegate = object : GeckoSession.NavigationDelegate {
                        override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>) {
                            url?.let { TorBrowserState.updateUrl(it) }
                        }
                        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                            TorBrowserState.canGoBack = canGoBack
                        }
                        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                            TorBrowserState.canGoForward = canGoForward
                        }
                    }
                    open(activeRuntime!!)
                }
                hasLoadedInitial = false
            }
            activeSession
        }.onFailure { e ->
            Log.e("TorGeckoViewHolder", "Failed to initialize GeckoView engine", e)
        }.getOrNull()
    }
    
    fun loadUrl(url: String) {
        activeSession?.loadUri(url)
        hasLoadedInitial = true
    }

    fun goBack(): Boolean {
        return if (TorBrowserState.canGoBack) {
            activeSession?.goBack()
            true
        } else false
    }

    fun goForward() {
        if (TorBrowserState.canGoForward) {
            activeSession?.goForward()
        }
    }

    fun setJsEnabled(enabled: Boolean) {
        activeRuntime?.settings?.javaScriptEnabled = enabled
    }

    fun destroy() {
        activeSession?.close()
        activeSession = null
        hasLoadedInitial = false
        // The runtime stays resident in the process, which is fine for GeckoView.
    }
    
    fun hasLoadedInitialUrl() = hasLoadedInitial
}

/**
 * Android platform implementation of [TorBrowserPlatformView] using Mozilla GeckoView.
 */
@Composable
actual fun TorBrowserPlatformView(
    url: String,
    torSocksPort: Int,
    modifier: Modifier,
) {
    val context = LocalContext.current
    var isMounted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // Yield execution so the Top Header renders and paints instantly on frame 0
        yield()
        isMounted = true
    }

    androidx.compose.foundation.layout.Box(modifier = modifier) {
        if (isMounted) {
            val session = remember(context, torSocksPort) {
                TorGeckoViewHolder.getOrCreateSession(context, torSocksPort)
            }

            // Attach back navigation action
            LaunchedEffect(Unit) {
                TorBrowserState.goBackAction = { TorGeckoViewHolder.goBack() }
            }

            // Handle incoming loadUrl requests from TorBrowserState
            val requestedUrl = TorBrowserState.requestedUrl
            LaunchedEffect(requestedUrl) {
                if (!requestedUrl.isNullOrBlank()) {
                    TorGeckoViewHolder.loadUrl(requestedUrl)
                    TorBrowserState.requestedUrl = null
                }
            }
            
            // First time load if no page was requested yet
            LaunchedEffect(session) {
                if (TorBrowserState.currentUrl.isNotBlank() && !TorGeckoViewHolder.hasLoadedInitialUrl()) {
                    TorGeckoViewHolder.loadUrl(TorBrowserState.currentUrl)
                }
            }

            // Dynamic JS Toggle Effect
            val isJsEnabled = TorBrowserState.isJsEnabled
            LaunchedEffect(isJsEnabled) {
                TorGeckoViewHolder.setJsEnabled(isJsEnabled)
            }

            // Teardown cleanup only when closed completely
            DisposableEffect(Unit) {
                onDispose {
                    if (!TorBrowserState.isOpen) {
                        TorGeckoViewHolder.destroy()
                    }
                }
            }

            if (session != null) {
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).apply {
                            setSession(session)
                        }
                    },
                    onRelease = { view ->
                        view.releaseSession()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}



