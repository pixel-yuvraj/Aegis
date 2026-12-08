package com.aegis.app.protocol

import com.aegis.wire.CipherText
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload

/**
 * End-to-end encryption for one account: the Signal Protocol, behind a platform-neutral API.
 *
 * Everything in `crypto/` and `storage/` protects data **at rest**. This is what protects it **in
 * transit**, and it is the only place in the app where a message body is turned into something safe to
 * hand a relay.
 *
 * ## Why a plain interface and not `expect`
 *
 * `docs/PLAN.md` originally called for `expect interface SignalProtocolEngine`. The codebase moved
 * away from that shape and this follows the codebase: `PlatformBindings`, [com.aegis.app.crypto.Aead]
 * and [com.aegis.app.storage.DriverFactory] are all plain interfaces with platform implementations
 * injected at startup (D6). The concrete payoff here is that a plain interface needs **no `iosMain`
 * code at all**, where an `expect` would force an `actual` — and per D1 there is no iOS libsignal
 * route chosen until phase 4, so that `actual` could only be a `TODO()` that makes iOS look wired
 * when it is not.
 *
 * ## The boundary is the point
 *
 * No `org.signal.*` type appears in any signature here, including the exceptions. That is not
 * tidiness: libsignal has no Kotlin/Native build, so a leaked type would make `commonMain` fail to
 * compile for iOS, and a leaked *exception* type would be worse — a `commonMain` caller could not
 * write a `catch` for it, so error handling would silently have to live in Android code. Hence
 * [ProtocolFailure] below.
 *
 * ## What is not here, deliberately
 *
 * - **Sever.** [ProtocolStore.sever] is the whole implementation — libsignal keeps no state of its own
 *   between calls, so there is nothing for an engine method to add. A second entry point would be a
 *   second thing to keep correct for no gain.
 * - **Sealed sender.** Wrapping a message so the relay cannot see who sent it needs a
 *   `SenderCertificate`, which only the relay can issue, and the relay does not exist until phase 2.
 *   [encrypt] therefore produces an ordinary Double Ratchet ciphertext today. This is a real gap, not
 *   a detail: until it closes, the relay sees both ends of every message.
 * - **Groups.** A UI placeholder in this build phase. The sender-key store exists because libsignal
 *   requires it (see [ProtocolStore.loadSenderKey]), and no engine method drives it.
 *
 * ## Threading
 *
 * Not thread-safe, and cannot be made so from here: implementations call synchronously into
 * [ProtocolStore], which is not thread-safe either, and libsignal mutates session state as a side
 * effect of both [encrypt] and [decrypt]. Two concurrent operations on one peer would interleave
 * ratchet steps. Callers must serialise per account — see [com.aegis.app.di.AppGraph] on the same
 * point.
 */
interface SignalProtocolEngine {

    /** Whether this device has an identity yet. False until [createIdentity] has run. */
    fun isRegistered(): Boolean

    /**
     * Generates and stores this device's long-term identity. **Registration only.**
     *
     * Returns the serialized **public** identity key, which is what goes in the registration request
     * and what the decorative Seal is derived from. The private half never leaves storage.
     *
     * Calling this on a provisioned device would orphan every existing session — the peers all hold
     * the old public key — so implementations must reject it rather than quietly re-key. An identity
     * generated outside registration is never published, which makes every session built on it fail
     * in a way that looks like a network fault.
     */
    fun createIdentity(): ByteArray

    /** The serialized public identity key. Throws [ProtocolFailure.NotRegistered] before registration. */
    fun identityPublicKey(): ByteArray

    /** libsignal's per-installation registration id. See `PreKeyBundleUpload.registrationId`. */
    fun registrationId(): Int

    /**
     * Mints a fresh signed prekey, a last-resort Kyber prekey and [oneTimePreKeyCount] one-time
     * prekeys, stores their private halves, and returns the public bundle to publish.
     *
     * Nothing is published by this call — it does not touch the network. The caller uploads the result
     * and must treat a failed upload as "these keys exist locally and no peer can use them", which is
     * harmless but wasteful, rather than as a reason to regenerate.
     *
     * Rotation policy — how often to call this, and when to delete the previous signed prekey — is
     * **not** decided here and is not implemented anywhere yet. It belongs with the relay, because
     * only the relay knows when the one-time supply is running low.
     */
    fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload

    /**
     * Opens an outgoing session with one peer device from its published bundle.
     *
     * This is trust-on-first-use: the identity key in [bundle] is recorded as this peer's, and every
     * later message is checked against it. A bundle whose signatures do not verify is rejected
     * ([ProtocolFailure.InvalidKeyMaterial]); a bundle carrying a *different* identity key for a peer
     * already known is rejected as [ProtocolFailure.UntrustedIdentity] rather than accepted, which is
     * the conservative choice and has a cost — see that exception's KDoc.
     *
     * Idempotent in effect but not free: calling it again for a peer that already has a session
     * archives the current session and starts a new one, so a caller that runs it on every send would
     * throw away the ratchet on every message. Check [hasSession] first.
     */
    fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse)

    /** Whether a session already exists with this peer device. */
    fun hasSession(peer: ProtocolAddress): Boolean

    /**
     * Encrypts one message for one peer device, advancing the ratchet.
     *
     * [plaintext] is **not** wiped — the caller owns it, and it usually came from a UI layer that still
     * holds the same `String` anyway. Callers holding genuinely sensitive bytes should wipe after this
     * returns.
     *
     * Requires an existing session; there is no implicit [openSession], because that would need a
     * network fetch and this method must not do I/O. Without one, [ProtocolFailure.NoSession].
     */
    fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText

    /**
     * Decrypts one message from one peer device, advancing the ratchet.
     *
     * A [com.aegis.wire.CipherTextType.PREKEY] message establishes the session as a side effect, so
     * this is also the inbound half of session setup — no [openSession] is needed for a peer that
     * writes first.
     *
     * Every failure mode here is reachable by a remote peer sending whatever it likes, so all of them
     * are [ProtocolFailure]s to be handled rather than crashes: a replayed message, a corrupted one, a
     * peer whose identity key changed, a handshake replayed against a last-resort Kyber prekey.
     */
    fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray

    /**
     * Extracts the sender's serialized public `IdentityKey` from a [com.aegis.wire.CipherTextType.PREKEY]
     * message without mutating any store or consuming any prekey. Returns `null` for non-prekey
     * messages or engines that do not expose it.
     */
    fun peekPreKeyIdentityKey(ciphertext: CipherText): ByteArray? = null

    /**
     * Encrypts a message for a peer device using a Sealed Sender certificate.
     */
    fun encryptSealed(peer: ProtocolAddress, senderCertificate: ByteArray, plaintext: ByteArray): CipherText =
        encrypt(peer, plaintext)

    /**
     * Decrypts a Sealed Sender message from a peer device.
     */
    fun decryptSealed(peer: ProtocolAddress, ciphertext: CipherText): ByteArray =
        decrypt(peer, ciphertext)
}

/**
 * Why a protocol operation failed, in terms `commonMain` can catch.
 *
 * A translation of libsignal's exception hierarchy, and it exists because of the boundary: libsignal's
 * exceptions live in `org.signal.libsignal.protocol`, which does not exist on iOS and which
 * `commonMain` cannot name, so without this every `catch` would have to be written in Android code.
 *
 * ## Messages never carry the cause
 *
 * The libsignal exception is deliberately **not** chained. Its message embeds the
 * `SignalProtocolAddress`, and the address name is a contact's account id — the one value the whole
 * storage layer refuses to write in plaintext. Chaining it would put it into every stack trace and
 * every crash report. [causeType] keeps the *class name*, which is what a diagnosis actually needs,
 * and nothing else.
 *
 * A consequence worth knowing when reading a device-test failure: the underlying message is gone, so
 * `UndecryptableMessage(causeType = "InvalidMessageException")` is as specific as it gets.
 */
sealed class ProtocolFailure(
    private val summary: String,
    /** The libsignal exception class this came from, or `null` when it originated here. */
    val causeType: String?,
) : Exception() {

    override val message: String
        get() = if (causeType == null) summary else "$summary [$causeType]"

    /** An operation needing an identity ran before registration created one. */
    class NotRegistered : ProtocolFailure("this device has no identity yet", null)

    /** [SignalProtocolEngine.createIdentity] was called on a device that already has one. */
    class AlreadyRegistered : ProtocolFailure("this device already has an identity", null)

    /** Encrypting to a peer with no session. Fetch and [SignalProtocolEngine.openSession] first. */
    class NoSession(causeType: String? = null) :
        ProtocolFailure("no session with this peer device", causeType)

    /**
     * The peer's identity key is not the one on record.
     *
     * Either the peer reinstalled — the common, innocent cause — or someone substituted a key, which
     * is the attack this check exists for. The two are indistinguishable from here; only comparing
     * safety numbers out of band tells them apart.
     *
     * **This build rejects rather than warns**, which is the conservative reading of a threat model
     * built around targeted adversaries, and the honest cost is that a peer who reinstalls becomes
     * undecryptable. There is currently **no in-app way to accept a changed key**, because the
     * verification UI does not exist yet — so today this state ends a conversation. Closing that gap
     * is UI work, not protocol work, and it is not done.
     */
    class UntrustedIdentity(causeType: String? = null) :
        ProtocolFailure("peer identity key does not match the one on record", causeType)

    /** A message already decrypted once. Ordinary on a flaky Tor circuit; not an attack by itself. */
    class DuplicateMessage(causeType: String? = null) :
        ProtocolFailure("message was already decrypted", causeType)

    /**
     * A handshake replayed against a last-resort Kyber prekey.
     *
     * The `(kyberPreKeyId, signedPreKeyId, baseKey)` tuple has been seen before — see
     * [ProtocolStore.markKyberPreKeyUsed]. Unlike [DuplicateMessage] this is not something a healthy
     * network produces.
     */
    class ReplayedHandshake(causeType: String? = null) :
        ProtocolFailure("handshake reuses a base key already seen", causeType)

    /** A public key, signature or bundle libsignal would not accept. */
    class InvalidKeyMaterial(causeType: String? = null) :
        ProtocolFailure("key material was rejected", causeType)

    /** Malformed, truncated, wrong-version or MAC-failing ciphertext. */
    class UndecryptableMessage(causeType: String? = null) :
        ProtocolFailure("message could not be decrypted", causeType)

    /**
     * A record that *this device* stored will no longer parse.
     *
     * Distinct from [UndecryptableMessage] on purpose, and the distinction is diagnostic rather than
     * cosmetic: that one is a remote peer sending something bad, which is expected and unavoidable,
     * while this one means our own database is damaged. Reaching it implies the row decrypted
     * correctly — a wrong or wiped column key fails earlier, as
     * [com.aegis.app.storage.ColumnDecryptionException] — and then failed to deserialize, so the
     * plaintext itself is wrong. That is storage corruption, a libsignal record-format change across
     * an app upgrade, or a bug here; it is not something a peer can cause.
     *
     * There is no recovery path implemented. A corrupt session record could in principle be dropped to
     * force a fresh handshake, but silently deleting session state is exactly what an attacker who can
     * corrupt one row would want, so it is not done automatically.
     */
    class CorruptStoredRecord(causeType: String? = null) :
        ProtocolFailure("a stored protocol record could not be parsed", causeType)

    /**
     * This installation has issued every key id it is willing to issue.
     *
     * See [ProtocolStore.allocateKeyIds]. Unreachable at any real generation rate — the bound is
     * 16,777,215 ids per store — and deliberately not recovered from, because reusing an id whose old
     * public key may still be published at the relay would produce handshake failures that look like
     * network faults.
     */
    class KeyIdSpaceExhausted : ProtocolFailure("no key ids left to issue", null)
}
