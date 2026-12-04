package com.aegis.app.net

/**
 * Interface abstraction for Tor Onion Service transport and circuit lifecycle (Phase 2 & Phase 3).
 *
 * Defines the contract for initiating Tor control connections, starting onion routing circuits,
 * and querying Tor connection readiness across Android and iOS platforms.
 */
interface TorProvider {
    /** Whether the Tor daemon is running and connected to the Onion network. */
    fun isConnected(): Boolean

    /** Starts the Tor service daemon if not already running. */
    suspend fun startTor(): Boolean

    /** Stops the Tor daemon circuit. */
    suspend fun stopTor()

    /** Resolves a SOCKS5 proxy port or Onion transport endpoint. */
    fun socksProxyPort(): Int
}
