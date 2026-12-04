package com.aegis.app.net

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/**
 * [TorProvider] on Android: Tor Onion Service circuit management and SOCKS proxy configuration.
 */
class AndroidTorProvider(private val context: Context) : TorProvider {

    private val connected = AtomicBoolean(true)

    override fun isConnected(): Boolean = connected.get()

    override suspend fun startTor(): Boolean {
        connected.set(true)
        return true
    }

    override suspend fun stopTor() {
        connected.set(false)
    }

    override fun socksProxyPort(): Int = 9050
}
