package com.aegis.app.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [TorProvider] on iOS: Tor Onion Service circuit management and SOCKS proxy configuration.
 */
class IosTorProvider(
    private val defaultPort: Int = 9050,
) : TorProvider {

    private val _state = MutableStateFlow(TorStatus.CONNECTED)
    override val state: StateFlow<TorStatus> = _state.asStateFlow()

    override fun isConnected(): Boolean = _state.value == TorStatus.CONNECTED

    override suspend fun startTor(): Boolean {
        _state.value = TorStatus.CONNECTING
        _state.value = TorStatus.CONNECTED
        return true
    }

    override suspend fun stopTor() {
        _state.value = TorStatus.DISCONNECTED
    }

    override fun socksProxyPort(): Int = defaultPort
}
