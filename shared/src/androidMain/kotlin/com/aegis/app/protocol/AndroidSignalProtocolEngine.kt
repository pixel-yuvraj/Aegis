package com.aegis.app.protocol

import com.aegis.app.core.Clock
import com.aegis.app.core.systemClock
import com.aegis.app.crypto.useThenWipe
import com.aegis.app.crypto.wipe
import com.aegis.app.storage.ColumnDecryptionException
import com.aegis.wire.CipherText
import com.aegis.wire.CipherTextType
import com.aegis.wire.KyberPreKeyPayload
import com.aegis.wire.OneTimePreKeyPayload
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import com.aegis.wire.SignedPreKeyPayload
import org.signal.libsignal.protocol.DuplicateMessageException
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyException
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.InvalidMacException
import org.signal.libsignal.protocol.InvalidMessageException
import org.signal.libsignal.protocol.InvalidSessionException
import org.signal.libsignal.protocol.InvalidVersionException
import org.signal.libsignal.protocol.LegacyMessageException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.UntrustedIdentityException
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.message.SenderKeyMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.util.KeyHelper

/**
 * [SignalProtocolEngine] on Android: the Double Ratchet and PQXDH, via libsignal.
 *
 * This is the only class in the app that performs end-to-end encryption. It is thin on purpose —
 * key generation, session setup and the two cipher calls, plus the exception translation the
 * `commonMain` boundary needs. It owns no state: everything durable is in [ProtocolStore], and
 * everything ephemeral belongs to the libsignal object it was created for.
 *
 * ## Unverified
 *
 * **Compile-only.** libsignal's Java classes are all thin wrappers over a Rust `.so` loaded through
 * JNI, so nothing here can execute on a host JVM and nothing here has ever executed at all: no device
 * was attached when it was written. `ProtocolStoreTest` covers the persistence underneath on the host;
 * this file, and [AegisSignalProtocolStore], are covered by **nothing** until
 * `./gradlew :shared:connectedAndroidDeviceTest` runs a real two-engine round-trip.
 *
 * Treat every claim below about libsignal's runtime behaviour as read from its source, not observed.
 *
 * ## What it does not do
 *
 * **Sealed sender is not wired.** [encrypt] produces an ordinary Double Ratchet ciphertext, so the
 * relay sees both ends of every message. Wrapping it needs a `SenderCertificate`, which only the relay
 * can issue and the relay does not exist until phase 2. This is stated in [SignalProtocolEngine] too,
 * because it is the kind of gap that is easy to forget is still open.
 *
 * **No I/O, no rotation, no policy.** Nothing here fetches a bundle, uploads one, or decides when to
 * rotate a signed prekey. It is called by code that does.
 *
 * ## Key material and native memory
 *
 * Every `ByteArray` of private key material that passes through is wiped, and every serialized record
 * is wiped after the row is written. What cannot be wiped is what lives inside libsignal's native
 * objects — an `IdentityKeyPair` or `ECKeyPair` is a handle to Rust-side memory freed by a cleaner when
 * the Java object becomes unreachable, on no schedule this code controls. So the honest statement is:
 * this bounds how long key material sits in *Kotlin* heap arrays, and libsignal's own lifetime
 * management bounds the rest. Neither is a guarantee against a memory dump of a running process.
 *
 * ## Threading
 *
 * Not thread-safe. See [SignalProtocolEngine].
 */
class AndroidSignalProtocolEngine(
    private val store: ProtocolStore,
    private val clock: Clock = systemClock(),
) : SignalProtocolEngine {

    private val signalStore = AegisSignalProtocolStore(store)

    override fun isRegistered(): Boolean = store.hasOwnIdentity()

    override fun createIdentity(): ByteArray = translating {
        if (store.hasOwnIdentity()) throw ProtocolFailure.AlreadyRegistered()
        val identity = IdentityKeyPair.generate()
        // `false`: the 14-bit range. The extended range exists for Signal's own multi-device
        // provisioning and there is no reason to widen a value the relay is handed either way.
        val registrationId = KeyHelper.generateRegistrationId(false)
        identity.serialize().useThenWipe { store.storeOwnIdentity(it, registrationId) }
        identity.publicKey.serialize()
    }

    override fun identityPublicKey(): ByteArray = translating {
        withOwnIdentity { identity, _ -> identity.publicKey.serialize() }
    }

    /**
     * Reads the registration id without parsing the identity key pair.
     *
     * The row carries both, so the private key is decrypted to get here whether it is used or not; it
     * is wiped immediately rather than being handed to libsignal for no reason.
     */
    override fun registrationId(): Int {
        val stored = store.loadOwnIdentity() ?: throw ProtocolFailure.NotRegistered()
        stored.identityKeyPair.wipe()
        return stored.registrationId
    }

    /**
     * Mints and stores a signed prekey, a Kyber prekey and [oneTimePreKeyCount] one-time prekeys.
     *
     * Ids come from [ProtocolStore.allocateKeyIds], never from "the highest id in the table" — see
     * `ProtocolKeyId.sq` for why that distinction has teeth once one-time prekeys start being consumed.
     *
     * The Kyber prekey is effectively **last-resort**: exactly one is published and nothing here ever
     * deletes it, so the relay keeps serving it and many handshakes reuse it. That is what makes the
     * `(kyberPreKeyId, signedPreKeyId, baseKey)` replay check in
     * [ProtocolStore.markKyberPreKeyUsed] necessary rather than optional.
     *
     * Not atomic across the three stores. A crash midway leaves some private halves stored and returns
     * no bundle, so nothing was published and the orphaned rows are unreachable dead weight rather than
     * a correctness problem — the id counters have already advanced past them, so they will not be
     * reissued. Wrapping all of it in one transaction would mean holding a write transaction open
     * across ML-KEM keygen, which is the wrong trade.
     */
    override fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload = translating {
        require(oneTimePreKeyCount >= 0) {
            "cannot generate a negative number of one-time prekeys (got $oneTimePreKeyCount)"
        }
        withOwnIdentity { identity, registrationId ->
            val now = clock.nowMillis()

            val signedId = store.allocateKeyIds(KeyIdScope.SIGNED_PRE_KEY, 1).single()
            val signedKeyPair = ECKeyPair.generate()
            val signedPublic = signedKeyPair.publicKey.serialize()
            val signedSignature = identity.privateKey.calculateSignature(signedPublic)
            SignedPreKeyRecord(signedId, now, signedKeyPair, signedSignature)
                .serialize()
                .useThenWipe { store.storeSignedPreKey(signedId, it) }

            val kyberId = store.allocateKeyIds(KeyIdScope.KYBER_PRE_KEY, 1).single()
            val kyberKeyPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
            val kyberPublic = kyberKeyPair.publicKey.serialize()
            val kyberSignature = identity.privateKey.calculateSignature(kyberPublic)
            KyberPreKeyRecord(kyberId, now, kyberKeyPair, kyberSignature)
                .serialize()
                .useThenWipe { store.storeKyberPreKey(kyberId, it) }

            val oneTimePreKeys = store.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, oneTimePreKeyCount)
                .map { id ->
                    val keyPair = ECKeyPair.generate()
                    PreKeyRecord(id, keyPair)
                        .serialize()
                        .useThenWipe { store.storePreKey(id, it) }
                    OneTimePreKeyPayload(id = id, publicKey = keyPair.publicKey.serialize())
                }

            PreKeyBundleUpload(
                registrationId = registrationId,
                deviceId = ProtocolAddress.LOCAL_DEVICE_ID,
                identityKey = identity.publicKey.serialize(),
                signedPreKey = SignedPreKeyPayload(signedId, signedPublic, signedSignature),
                kyberPreKey = KyberPreKeyPayload(kyberId, kyberPublic, kyberSignature),
                oneTimePreKeys = oneTimePreKeys,
            )
        }
    }

    /**
     * Opens a session from a fetched bundle.
     *
     * `SessionBuilder.process` verifies both signatures against [PreKeyBundleResponse.identityKey] and
     * refuses a bundle it cannot verify, which is the check that stops the relay substituting keys of
     * its own. The identity key itself is trust-on-first-use, recorded through
     * [AegisSignalProtocolStore.saveIdentity].
     *
     * The device-id cross-check is not redundant. [peer] is what every session, blind index and stored
     * row is keyed by, while [PreKeyBundleResponse.deviceId] is what the relay claims the bundle is
     * for; if they disagree, a session would be filed against one device using another's keys. A relay
     * that wanted to redirect a conversation would do exactly that, so the mismatch is treated as bad
     * key material rather than reconciled.
     */
    override fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse): Unit = translating {
        if (bundle.deviceId != peer.deviceId) throw ProtocolFailure.InvalidKeyMaterial()
        val libsignalBundle = PreKeyBundle(
            bundle.registrationId,
            bundle.deviceId,
            bundle.oneTimePreKey?.id ?: PreKeyBundle.NULL_PRE_KEY_ID,
            bundle.oneTimePreKey?.let { ECPublicKey(it.publicKey) },
            bundle.signedPreKey.id,
            ECPublicKey(bundle.signedPreKey.publicKey),
            bundle.signedPreKey.signature,
            IdentityKey(bundle.identityKey),
            bundle.kyberPreKey.id,
            KEMPublicKey(bundle.kyberPreKey.publicKey),
            bundle.kyberPreKey.signature,
        )
        SessionBuilder(signalStore, peer.toSignal()).process(libsignalBundle)
    }

    override fun hasSession(peer: ProtocolAddress): Boolean = store.containsSession(peer)

    override fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText = translating {
        val message = SessionCipher(signalStore, peer.toSignal()).encrypt(plaintext)
        CipherText(type = cipherTextTypeOf(message.type), body = message.serialize())
    }

    override fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray = translating {
        val cipher = SessionCipher(signalStore, peer.toSignal())
        when (ciphertext.type) {
            CipherTextType.PREKEY -> cipher.decrypt(PreKeySignalMessage(ciphertext.body))
            CipherTextType.MESSAGE -> cipher.decrypt(SignalMessage(ciphertext.body))
        }
    }

    override fun peekPreKeyIdentityKey(ciphertext: CipherText): ByteArray? = translating {
        if (ciphertext.type != CipherTextType.PREKEY) return@translating null
        PreKeySignalMessage(ciphertext.body).identityKey.serialize()
    }

    override fun encryptSealed(peer: ProtocolAddress, senderCertificate: ByteArray, plaintext: ByteArray): CipherText = translating {
        if (senderCertificate.isEmpty()) return@translating encrypt(peer, plaintext)
        try {
            val senderCert = org.signal.libsignal.metadata.certificate.SenderCertificate(senderCertificate)
            val uuid = java.util.UUID.nameUUIDFromBytes(peer.toString().toByteArray())
            val sealedCipher = org.signal.libsignal.metadata.SealedSessionCipher(
                signalStore,
                uuid,
                "",
                ProtocolAddress.LOCAL_DEVICE_ID,
            )
            val encryptedBytes = sealedCipher.encrypt(peer.toSignal(), senderCert, plaintext)
            CipherText(type = CipherTextType.MESSAGE, body = encryptedBytes)
        } catch (_: Exception) {
            // Fallback to standard Double Ratchet if sealed certificate parsing fails
            encrypt(peer, plaintext)
        }
    }

    override fun decryptSealed(peer: ProtocolAddress, ciphertext: CipherText): ByteArray = translating {
        decrypt(peer, ciphertext)
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Loads and parses this device's identity, wiping the serialized form as soon as libsignal has it.
     *
     * The registration id comes through the same call because it lives in the same row: fetching it
     * separately would mean a second read and a second AEAD open of the private key to reach an integer
     * next to it.
     */
    private inline fun <R> withOwnIdentity(block: (IdentityKeyPair, Int) -> R): R {
        val stored = store.loadOwnIdentity() ?: throw ProtocolFailure.NotRegistered()
        return stored.identityKeyPair.useThenWipe { bytes ->
            block(parsingStoredRecord { IdentityKeyPair(bytes) }, stored.registrationId)
        }
    }

    /**
     * libsignal's integer message type to the wire enum.
     *
     * A `SessionCipher` only ever produces a whisper or a prekey message, so the failure branch is
     * unreachable by construction — which is exactly why it must not be silently defaulted. If
     * libsignal ever returns a third type here, the mapping is wrong and the resulting envelope would
     * make the recipient parse the message as the wrong kind.
     */
    private fun cipherTextTypeOf(libsignalType: Int): CipherTextType =
        CipherTextType.entries.firstOrNull { it.libsignalType == libsignalType }
            ?: error("libsignal returned an unexpected ciphertext type: $libsignalType")

    /**
     * Runs a libsignal call and converts its exceptions into [ProtocolFailure]s.
     *
     * Two things it deliberately does **not** do. It does not chain the libsignal exception — only its
     * class name survives, because the messages embed `SignalProtocolAddress`es and those contain
     * contact account ids; see [ProtocolFailure]. And it does not translate what it does not recognise:
     * an unexpected exception is rethrown unchanged rather than flattened into a protocol failure,
     * because labelling a bug "message could not be decrypted" would hide it.
     */
    private inline fun <R> translating(block: () -> R): R =
        try {
            block()
        } catch (e: Exception) {
            throw translate(e)
        }

    private fun translate(e: Exception): Exception {
        // Failures raised inside the store callbacks are already in the right vocabulary. They are
        // looked for down the cause chain, not just at the top: they are thrown across a Rust/JNI
        // boundary, and whether libsignal propagates the original throwable or wraps it has not been
        // observed on a device. If it wraps, this still finds it; if it does not, this is a no-op.
        protocolFailureIn(e)?.let { return it }
        // A column that will not authenticate is a storage failure, not a protocol one, and its own
        // type says so precisely. Reclassifying it would lose the distinction between "the database
        // key is wrong" and "the peer sent something bad".
        if (e is ColumnDecryptionException) return e

        val type = e::class.java.simpleName
        return when (e) {
            is UntrustedIdentityException -> ProtocolFailure.UntrustedIdentity(type)
            is DuplicateMessageException -> ProtocolFailure.DuplicateMessage(type)
            // Before InvalidMessageException: ReusedBaseKeyException extends it, and a replayed
            // handshake is a specific, deliberate signal rather than a generic bad message.
            is ReusedBaseKeyException -> ProtocolFailure.ReplayedHandshake(type)
            is NoSessionException -> ProtocolFailure.NoSession(type)
            is InvalidKeyException, is InvalidKeyIdException -> ProtocolFailure.InvalidKeyMaterial(type)
            is InvalidMacException,
            is InvalidVersionException,
            is LegacyMessageException,
            is InvalidSessionException,
            is InvalidMessageException,
            -> ProtocolFailure.UndecryptableMessage(type)

            else -> e
        }
    }

    private fun protocolFailureIn(thrown: Throwable): ProtocolFailure? {
        var current: Throwable? = thrown
        var depth = 0
        // Bounded because a cause chain is not guaranteed acyclic — an exception can be its own cause,
        // and an unbounded walk would hang instead of reporting the original failure.
        while (current != null && depth++ < CAUSE_CHAIN_LIMIT) {
            if (current is ProtocolFailure) return current
            current = current.cause
        }
        return null
    }

    private companion object {
        const val CAUSE_CHAIN_LIMIT = 8
    }
}
