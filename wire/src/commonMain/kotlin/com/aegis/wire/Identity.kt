package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

/**
 * An account's public, opaque identifier — the only name a peer or the relay ever uses for it.
 *
 * "Opaque and random" is a security property, not an implementation detail. Contact discovery is
 * account-ID/QR only (no server-side username search), so this string must carry no structure a
 * third party could enumerate or correlate: not a phone number, not a hash of one, not a counter.
 * It is a random identifier minted at registration and nothing else. The decorative **Seal** shown
 * in the UI is derived on the client from the identity public key — it is *not* this value and does
 * not travel on the wire, so it is not modelled here.
 *
 * A value class, so it costs nothing over the `String` at runtime while still making
 * `fun deliver(to: AccountId)` impossible to call with a username, a device id or a raw envelope
 * blob by mistake.
 */
@Serializable
@JvmInline
public value class AccountId(public val value: String) {
    init {
        require(value.isNotEmpty()) { "account id must not be empty" }
    }

    override fun toString(): String = value
}
