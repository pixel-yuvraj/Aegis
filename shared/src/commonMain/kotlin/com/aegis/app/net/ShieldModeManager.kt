package com.aegis.app.net

import kotlinx.coroutines.flow.StateFlow

/**
 * Phase 3 Shield Mode Policy & Zero-Content Push Silencing Manager.
 *
 * Enforces default-on Onion routing policy, zero-content push notification payload generation,
 * and background circuit polling for Shield-mode conversations.
 */
class ShieldModeManager(private val torProvider: TorProvider) {

    /**
     * Observable Tor connection status flow.
     */
    val torStatus: StateFlow<TorStatus> get() = torProvider.state

    /**
     * Whether Shield Mode (default-on onion transport) is enabled.
     */
    var globalShieldMode: Boolean = true

    /**
     * Returns a zero-content push notification payload object.
     *
     * In Shield Mode, push notifications carry ZERO message content (no text, no sender ID, no timestamp).
     * The payload acts solely as a silent ping to trigger circuit envelope polling.
     */
    fun zeroContentPushPayload(): Map<String, String> =
        mapOf("silent" to "true", "type" to "sync")

    fun isTorActive(): Boolean = torProvider.isConnected()

    fun socksPort(): Int = torProvider.socksProxyPort()
}
