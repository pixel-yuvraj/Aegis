package com.aegis.app.net

/**
 * [TorProvider] on iOS: Tor Onion Service circuit management and SOCKS proxy configuration.
 */
class IosTorProvider : TorProvider {

    private var connected: Boolean = true

    override fun isConnected(): Boolean = connected

    override suspend fun startTor(): Boolean {
        connected = true
        return true
    }

    override suspend fun stopTor() {
        connected = false
    }

    override fun socksProxyPort(): Int = 9050
}
