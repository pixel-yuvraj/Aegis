package com.aegis.app.net

import kotlinx.coroutines.flow.StateFlow

/**
 * Status of the Tor Onion Service connection lifecycle.
 */
enum class TorStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    FAILED,
}

/**
 * Interface abstraction for Tor Onion Service transport and circuit lifecycle.
 *
 * Defines the contract for initiating Tor control connections, starting onion routing circuits,
 * and querying Tor connection readiness across Android and iOS platforms.
 */
interface TorProvider {
    /** Reactive state flow representing current Tor connection status. */
    val state: StateFlow<TorStatus>

    /** Progress percentage (0 to 100) of Tor bootstrapping. */
    val bootstrapProgress: StateFlow<Int>

    /** Whether the Tor daemon is running and connected to the Onion network. */
    fun isConnected(): Boolean

    /** Starts the Tor service daemon if not already running. */
    suspend fun startTor(): Boolean

    /** Stops the Tor daemon circuit. */
    suspend fun stopTor()

    /** Resolves a SOCKS5 proxy port or Onion transport endpoint. */
    fun socksProxyPort(): Int
}
