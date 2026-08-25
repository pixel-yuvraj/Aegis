package com.aegis.app.protocol

/**
 * A peer device: an account id plus a device number.
 *
 * The platform-neutral twin of libsignal's `SignalProtocolAddress`. It exists so that [ProtocolStore]
 * and [SignalProtocolEngine] can be declared in `commonMain` — which cannot see `org.signal.*` types
 * — and so that the host tests exercise the same addressing the Android binding does rather than an
 * approximation of it.
 *
 * ## Why the string form is fixed here
 *
 * [key] is what gets blind-indexed into `peerIdentity.addressLookup` and
 * `protocolSession.addressLookup`. That makes it a **storage format**: changing the separator or the
 * ordering would leave every existing row unfindable, and — because a blind index is one-way — with
 * no way to detect that it happened. It is `"<name>:<deviceId>"`, and it stays that way.
 *
 * `:` is safe as a separator because libsignal's own `SignalProtocolAddress.toString()` uses it and
 * because a device id is always a non-negative integer, so the last `:` unambiguously ends the name
 * even if the name contains one. Nothing here parses [key] back apart — `protocolSession` stores
 * `deviceId` as its own plaintext column precisely so it never has to.
 *
 * ## No validation
 *
 * [name] is not checked against any account-id format, for the same reason [com.aegis.app.storage.BlindIndex]
 * does not normalise: two components disagreeing about what is canonical would silently produce two
 * different index values for one peer. Canonicalisation happens once, where account ids are parsed.
 */
data class ProtocolAddress(val name: String, val deviceId: Int) {

    /** The value that gets blind-indexed. A storage format; see the class comment. */
    val key: String get() = "$name:$deviceId"

    companion object {

        /**
         * This device's own device number.
         *
         * Multi-device is not a feature in this build, so there is exactly one device per account and
         * it is the primary. Device ids are one-based in libsignal — `0` is not a device — and the
         * primary is `1`.
         *
         * A constant rather than a hardcoded `1` at each call site so that adding multi-device is a
         * search for this name, not a search for the digit. It is **not** a claim that multi-device
         * works: the relay would have to assign these, and it does not exist yet.
         */
        const val LOCAL_DEVICE_ID: Int = 1
    }
}
