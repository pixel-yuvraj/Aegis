@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * A signed prekey, as published.
 *
 * The medium-term half of the handshake: one signed prekey serves every session a peer opens with this
 * device until it is rotated, and its [signature] under the account's long-term identity key is what
 * stops the relay substituting a key of its own. A client that skipped checking that signature would
 * accept a relay-supplied key and hand the relay every session — so the check is not optional, and it
 * happens in libsignal, which owns the curve and the signature format.
 *
 * @property id libsignal's key id, echoed back by a sender so this device knows which private half to
 *   use. Not secret and not identifying — a small integer this device chose.
 * @property publicKey the serialized X25519 public key.
 * @property signature [publicKey] signed by the account's identity private key.
 */
@Serializable
public data class SignedPreKeyPayload(
    val id: Int,
    val publicKey: ByteArray,
    val signature: ByteArray,
) {
    init {
        requireKeyId(id, "signed prekey")
        require(publicKey.isNotEmpty()) { "signed prekey public key must not be empty" }
        require(signature.isNotEmpty()) { "signed prekey signature must not be empty" }
    }
}

/**
 * A Kyber (ML-KEM) prekey, as published — the post-quantum half of PQXDH.
 *
 * Present because libsignal 0.86.x builds every session with PQXDH, not because groups or some
 * optional mode need it. What it buys is specifically resistance to *harvest-now-decrypt-later*: an
 * adversary who records ciphertext today and waits for a quantum computer capable of breaking X25519.
 * For an app whose users are targeted by well-resourced adversaries that is the threat model rather
 * than a hypothetical, which is why there is no configuration here that turns it off.
 *
 * Signed by the identity key for the same reason [SignedPreKeyPayload] is.
 *
 * The publish flow uses a **last-resort** Kyber prekey — one that is deliberately reused across
 * handshakes rather than consumed. That is why replay protection cannot be "has this key been used"
 * and needs the `(kyberPreKeyId, signedPreKeyId, baseKey)` tuple the client stores; see
 * `KyberPreKeyBaseKey.sq` in `:shared`.
 */
@Serializable
public data class KyberPreKeyPayload(
    val id: Int,
    val publicKey: ByteArray,
    val signature: ByteArray,
) {
    init {
        requireKeyId(id, "kyber prekey")
        require(publicKey.isNotEmpty()) { "kyber prekey public key must not be empty" }
        require(signature.isNotEmpty()) { "kyber prekey signature must not be empty" }
    }
}

/**
 * A one-time prekey, as published.
 *
 * Unsigned, unlike the other two, and that is libsignal's design rather than an omission here: a
 * one-time prekey's authenticity comes from the signed prekey it is used alongside, so a relay that
 * swapped one could not complete a handshake. It carries no signature to check.
 *
 * "One-time" is the whole point — the relay hands each out at most once and this device deletes the
 * private half on use, which is what gives a session forward secrecy from its very first message
 * rather than only after the first ratchet step.
 */
@Serializable
public data class OneTimePreKeyPayload(
    val id: Int,
    val publicKey: ByteArray,
) {
    init {
        requireKeyId(id, "one-time prekey")
        require(publicKey.isNotEmpty()) { "one-time prekey public key must not be empty" }
    }
}

/**
 * What a device publishes so others can open sessions with it, without it being online.
 *
 * The relay stores this and serves [PreKeyBundleResponse]s out of it. Everything in it is **public**:
 * public keys, signatures over them, and two small integers. No private key material is ever in a
 * DTO in this module, and if a field here ever needs one, the design is wrong rather than the module.
 *
 * @property registrationId a random per-installation integer libsignal uses to notice that a peer
 *   reinstalled. Not an account identifier and not derived from one.
 * @property deviceId which device of this account. Multi-device is not a feature yet, so in practice
 *   this is the primary device; the field exists because libsignal addresses every session by
 *   `(name, deviceId)` and a bundle that omitted it could not be attributed to a device.
 * @property identityKey the account's long-term public identity key — the thing users compare out of
 *   band, and what the two signatures above chain back to.
 * @property oneTimePreKeys may be **empty**. An upload that only rotates the signed and Kyber prekeys
 *   is legitimate, and so is a top-up that only adds one-time keys; the relay merges rather than
 *   replaces. An empty supply is not an error, it just costs the first message of a new session its
 *   one-time-prekey contribution.
 *
 * ## What this module deliberately does not validate
 *
 * Key *lengths* and curve membership are not checked here, only non-emptiness and id ranges. That is
 * not laxness: `:wire` holds no crypto (D7) and cannot verify a signature or a point, and libsignal
 * rejects a malformed key when it deserializes one — which is the check that actually protects
 * anything. Pinning `33` and `1568` here as well would duplicate libsignal's parameters into a
 * serialization module, so a future ML-KEM parameter change would become a wire-format change for no
 * security gain.
 */
@Serializable
public data class PreKeyBundleUpload(
    val registrationId: Int,
    val deviceId: Int,
    val identityKey: ByteArray,
    val signedPreKey: SignedPreKeyPayload,
    val kyberPreKey: KyberPreKeyPayload,
    val oneTimePreKeys: List<OneTimePreKeyPayload>,
) {
    init {
        require(registrationId >= 0) { "registration id must not be negative" }
        requireDeviceId(deviceId)
        require(identityKey.isNotEmpty()) { "identity key must not be empty" }
        // A duplicate id would make "which private key does this refer to" ambiguous for the rest of
        // the key's life, and the relay cannot tell which of the two the client meant.
        require(oneTimePreKeys.distinctBy { it.id }.size == oneTimePreKeys.size) {
            "one-time prekey ids must be distinct"
        }
    }
}

/**
 * One device's bundle, as served to a peer that wants to open a session with it.
 *
 * The same public material as [PreKeyBundleUpload] with one difference that matters: at most **one**
 * one-time prekey, because the relay pops one per request rather than handing over the supply.
 *
 * @property oneTimePreKey `null` when the relay's supply for this device is exhausted. A session can
 *   still be opened without it — PQXDH does not require one — so this is a degraded case rather than
 *   a failure, and the honest consequence is worth stating: the first message of that session does not
 *   get the extra forward secrecy a fresh one-time key would have contributed. A client seeing `null`
 *   should treat it as a signal that the peer has not been online to replenish, not as an error.
 */
@Serializable
public data class PreKeyBundleResponse(
    val registrationId: Int,
    val deviceId: Int,
    val identityKey: ByteArray,
    val signedPreKey: SignedPreKeyPayload,
    val kyberPreKey: KyberPreKeyPayload,
    val oneTimePreKey: OneTimePreKeyPayload? = null,
) {
    init {
        require(registrationId >= 0) { "registration id must not be negative" }
        requireDeviceId(deviceId)
        require(identityKey.isNotEmpty()) { "identity key must not be empty" }
    }
}

/**
 * Rejects a negative key id.
 *
 * Specifically catches libsignal's `PreKeyBundle.NULL_PRE_KEY_ID` (`-1`), the in-process sentinel for
 * "this bundle has no one-time prekey". On the wire that absence is `oneTimePreKey = null`, so a `-1`
 * arriving as a real id means a client serialized the sentinel by mistake and the peer would go on to
 * request a private key that does not exist.
 */
private fun requireKeyId(id: Int, what: String) {
    require(id >= 0) { "$what id must not be negative (got $id)" }
}

/** Device ids are one-based in libsignal; `0` is not a device. */
private fun requireDeviceId(deviceId: Int) {
    require(deviceId >= 1) { "device id must be at least 1 (got $deviceId)" }
}
