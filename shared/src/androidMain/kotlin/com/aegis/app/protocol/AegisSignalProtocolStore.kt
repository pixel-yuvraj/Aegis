package com.aegis.app.protocol

import com.aegis.app.crypto.useThenWipe
import com.aegis.app.crypto.wipe
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.util.UUID

/**
 * libsignal's `SignalProtocolStore`, backed by [ProtocolStore].
 *
 * Pure translation: libsignal types in, `ByteArray`/`Int`/[ProtocolAddress] out, and back. There is no
 * storage logic here — no SQL, no key derivation, no caching, no decisions about what a row means. All
 * of that is in [ProtocolStore], which is `commonMain` and has host tests, so the part an auditor has
 * to reason about is not this file.
 *
 * ## One class, not six
 *
 * `docs/PLAN.md` called for six adapter classes, one per libsignal store. libsignal 0.86.5 declares
 * `SignalProtocolStore` as a single interface extending all six, and `SessionBuilder`/`SessionCipher`
 * take that composite — so six classes would have to be composed back into one anyway, adding
 * indirection without splitting any responsibility. One class it is.
 *
 * ## Every loaded record is wiped
 *
 * The `load*` methods on [ProtocolStore] return decrypted plaintext, most of it private key material —
 * identity key pairs, prekey private keys, and session records carrying ratchet root and chain keys.
 * Each one here goes through `useThenWipe`, so the array is zeroed as soon as libsignal has parsed it,
 * including if parsing throws. What remains after that is inside libsignal's own native objects, which
 * this layer cannot reach; that is the honest limit of the wiping, not a gap in it.
 *
 * The same applies on the way in: `record.serialize()` hands back a fresh array of private key
 * material, so stores wipe it after the row is written. [com.aegis.app.storage.EncryptedBlobColumn]
 * deliberately does not wipe what it encrypts, because the caller owns it — this is that caller.
 *
 * ## Unverified
 *
 * **Compile-only.** Every method here is invoked by libsignal through its JNI `.so`, so nothing in this
 * file has ever executed: no device was attached when it was written. `ProtocolStoreTest` covers the
 * storage underneath it on the host JVM; the translation in this file is covered by nothing until
 * `./gradlew :shared:connectedAndroidDeviceTest` runs.
 *
 * One specific unknown, called out because it changes error handling if it is wrong: these methods
 * throw across a Rust/JNI callback boundary, and whether libsignal preserves the exception's *type*
 * back out through `SessionCipher` — rather than wrapping it — has not been observed. The engine's
 * translator walks the cause chain for exactly this reason. See
 * [AndroidSignalProtocolEngine].
 *
 * ## Threading
 *
 * Not thread-safe, because [ProtocolStore] is not. libsignal calls these methods synchronously from
 * whichever thread invoked `encrypt`/`decrypt`, so the constraint is the caller's to keep.
 */
internal class AegisSignalProtocolStore(private val store: ProtocolStore) : SignalProtocolStore {

    // ---------------------------------------------------------------- IdentityKeyStore

    /**
     * Reads and decrypts the identity key pair on **every call**, deliberately not cached.
     *
     * A cached `IdentityKeyPair` would hold this device's long-term private key in a process-lifetime
     * object, which is the opposite of the rule the rest of the app follows (see
     * [com.aegis.app.crypto.DatabaseKey]). The cost is a database read and an AEAD open per libsignal
     * operation, which is small next to the elliptic-curve and ML-KEM work in the same operation.
     */
    override fun getIdentityKeyPair(): IdentityKeyPair {
        val identity = store.loadOwnIdentity() ?: throw ProtocolFailure.NotRegistered()
        return identity.identityKeyPair.useThenWipe { parsing { IdentityKeyPair(it) } }
    }

    override fun getLocalRegistrationId(): Int {
        val identity = store.loadOwnIdentity() ?: throw ProtocolFailure.NotRegistered()
        identity.identityKeyPair.wipeUnused()
        return identity.registrationId
    }

    override fun saveIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
    ): IdentityKeyStore.IdentityChange =
        when (store.savePeerIdentity(address.toAegis(), identityKey.serialize())) {
            IdentityChange.NEW_OR_UNCHANGED -> IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
            IdentityChange.REPLACED_EXISTING -> IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        }

    /**
     * Trust-on-first-use, and **reject** on change.
     *
     * An unknown device is trusted, which is what makes first contact possible at all and is why
     * comparing safety numbers out of band matters. A known device presenting a *different* key is
     * refused rather than accepted-with-a-warning; see [ProtocolFailure.UntrustedIdentity] for the
     * reasoning and for the real cost of that choice.
     *
     * [direction] is ignored on purpose. libsignal offers it so an app can be lenient about sending to
     * a changed key while still flagging receipt, and being lenient in either direction is what this
     * build declines to be.
     */
    override fun isTrustedIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
        direction: IdentityKeyStore.Direction,
    ): Boolean {
        val known = store.loadPeerIdentity(address.toAegis()) ?: return true
        return known.contentEquals(identityKey.serialize())
    }

    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? =
        store.loadPeerIdentity(address.toAegis())?.let { parsing { IdentityKey(it) } }

    // ---------------------------------------------------------------- PreKeyStore

    override fun loadPreKey(preKeyId: Int): PreKeyRecord {
        val record = store.loadPreKey(preKeyId) ?: throw noSuchKey("prekey", preKeyId)
        return record.useThenWipe { parsing { PreKeyRecord(it) } }
    }

    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) {
        record.serialize().useThenWipe { store.storePreKey(preKeyId, it) }
    }

    override fun containsPreKey(preKeyId: Int): Boolean = store.containsPreKey(preKeyId)

    override fun removePreKey(preKeyId: Int) = store.removePreKey(preKeyId)

    // ---------------------------------------------------------------- SignedPreKeyStore

    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord {
        val record = store.loadSignedPreKey(signedPreKeyId)
            ?: throw noSuchKey("signed prekey", signedPreKeyId)
        return record.useThenWipe { parsing { SignedPreKeyRecord(it) } }
    }

    override fun loadSignedPreKeys(): List<SignedPreKeyRecord> =
        store.loadSignedPreKeys().map { keyed ->
            keyed.record.useThenWipe { parsing { SignedPreKeyRecord(it) } }
        }

    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) {
        record.serialize().useThenWipe { store.storeSignedPreKey(signedPreKeyId, it) }
    }

    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean =
        store.containsSignedPreKey(signedPreKeyId)

    override fun removeSignedPreKey(signedPreKeyId: Int) = store.removeSignedPreKey(signedPreKeyId)

    // ---------------------------------------------------------------- KyberPreKeyStore

    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord {
        val record = store.loadKyberPreKey(kyberPreKeyId)
            ?: throw noSuchKey("kyber prekey", kyberPreKeyId)
        return record.useThenWipe { parsing { KyberPreKeyRecord(it) } }
    }

    override fun loadKyberPreKeys(): List<KyberPreKeyRecord> =
        store.loadKyberPreKeys().map { keyed ->
            keyed.record.useThenWipe { parsing { KyberPreKeyRecord(it) } }
        }

    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) {
        record.serialize().useThenWipe { store.storeKyberPreKey(kyberPreKeyId, it) }
    }

    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean =
        store.containsKyberPreKey(kyberPreKeyId)

    /**
     * The replay check libsignal requires, translated from a boolean to an exception.
     *
     * [ProtocolStore.markKyberPreKeyUsed] returns `false` when this exact
     * `(kyberPreKeyId, signedPreKeyId, baseKey)` triple has been recorded before, which is precisely
     * the condition this interface documents as `ReusedBaseKeyException`. The message carries only the
     * two integer ids — both of this device's own choosing and both already public in its published
     * bundle — and never the base key or any address.
     */
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val accepted = store.markKyberPreKeyUsed(kyberPreKeyId, signedPreKeyId, baseKey.serialize())
        if (!accepted) {
            throw ReusedBaseKeyException(
                "base key already seen for kyber prekey $kyberPreKeyId / signed prekey $signedPreKeyId",
            )
        }
    }

    // ---------------------------------------------------------------- SessionStore

    override fun loadSession(address: SignalProtocolAddress): SessionRecord? =
        store.loadSession(address.toAegis())?.useThenWipe { parsing { SessionRecord(it) } }

    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> =
        addresses.map { address ->
            val record = store.loadSession(address.toAegis())
                // The one place a peer address legitimately appears in an exception message — but this
                // one is thrown *into* libsignal, which has the address already, and is never surfaced
                // as a ProtocolFailure. Only the device id is included; the name is not.
                ?: throw NoSessionException(address, "no session for device ${address.deviceId}")
            record.useThenWipe { parsing { SessionRecord(it) } }
        }

    /**
     * Device ids this account has sessions with, **excluding the primary**.
     *
     * The exclusion is libsignal's semantics — "sub-device" means every device but device 1 — and it is
     * applied here rather than in [ProtocolStore.sessionsForName] so the store's own query stays a
     * plain "all devices" and can serve [loadExistingSessions] and any future multi-device UI unchanged.
     *
     * Multi-device is not a feature in this build, so in practice this returns an empty list.
     */
    override fun getSubDeviceSessions(name: String): List<Int> =
        store.sessionsForName(name)
            .onEach { it.record.wipeUnused() }
            .map { it.deviceId }
            .filter { it != ProtocolAddress.LOCAL_DEVICE_ID }

    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) {
        record.serialize().useThenWipe { store.storeSession(address.toAegis(), it) }
    }

    /**
     * Whether a session row exists — no decryption, and no inspection of the record.
     *
     * Matches libsignal 0.86.5's own `InMemorySessionStore`, which is a plain map-contains. Worth
     * knowing what that does *not* check: an archived session, one with no sender chain, still counts
     * as present. Nothing in this build archives a session except `SessionBuilder.process`, which
     * immediately replaces it, so the two readings coincide today.
     */
    override fun containsSession(address: SignalProtocolAddress): Boolean =
        store.containsSession(address.toAegis())

    override fun deleteSession(address: SignalProtocolAddress) =
        store.deleteSession(address.toAegis())

    override fun deleteAllSessions(name: String) = store.deleteSessionsForName(name)

    // ---------------------------------------------------------------- SenderKeyStore

    override fun storeSenderKey(
        sender: SignalProtocolAddress,
        distributionId: UUID,
        record: SenderKeyRecord,
    ) {
        record.serialize().useThenWipe {
            store.storeSenderKey(sender.toAegis(), distributionId.toString(), it)
        }
    }

    override fun loadSenderKey(sender: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? =
        store.loadSenderKey(sender.toAegis(), distributionId.toString())
            ?.useThenWipe { parsing { SenderKeyRecord(it) } }

    // ---------------------------------------------------------------- helpers

    /** Local shorthand for [parsingStoredRecord], which carries the reasoning. */
    private inline fun <R> parsing(block: () -> R): R = parsingStoredRecord(block)

    /**
     * Zeroes a decrypted record this method has no use for.
     *
     * Named apart from a bare `wipe()` so that "loaded a secret and threw it away" reads differently
     * from "finished with a secret", and so the call sites where a record is deliberately not parsed
     * are searchable.
     */
    private fun ByteArray.wipeUnused() {
        wipe()
    }

    /**
     * The absence libsignal's `*Store` interfaces document as `InvalidKeyIdException`.
     *
     * The message carries the id, which is safe: prekey ids are small integers this device chose and
     * published in its own bundle, so they identify nothing.
     */
    private fun noSuchKey(what: String, id: Int) = InvalidKeyIdException("no stored $what with id $id")
}

/** libsignal's address to ours. See [ProtocolAddress] on why the two exist. */
internal fun SignalProtocolAddress.toAegis(): ProtocolAddress =
    ProtocolAddress(name = name, deviceId = deviceId)

/** Ours to libsignal's. */
internal fun ProtocolAddress.toSignal(): SignalProtocolAddress =
    SignalProtocolAddress(name, deviceId)

/**
 * Runs a libsignal deserialization and reports a failure as [ProtocolFailure.CorruptStoredRecord].
 *
 * Only ever wraps parsing of bytes *this device* wrote and that already decrypted successfully — a
 * wrong or wiped column key fails earlier and differently, as
 * [com.aegis.app.storage.ColumnDecryptionException]. So a failure here is our own corruption, never
 * remote input, which is why it does not map to [ProtocolFailure.UndecryptableMessage].
 *
 * Only the exception's class name is kept. libsignal's messages can embed key and address detail, and
 * this exception may reach a log or a crash report.
 *
 * File-level rather than a member because [AndroidSignalProtocolEngine] parses a stored identity key
 * pair too, and the two must classify a corrupt record identically — the engine's translator treats
 * [ProtocolFailure.CorruptStoredRecord] as already-translated and passes it through, so a second,
 * subtly different wrapper would surface our own corruption as a remote peer's fault.
 */
internal inline fun <R> parsingStoredRecord(block: () -> R): R =
    try {
        block()
    } catch (e: Exception) {
        throw ProtocolFailure.CorruptStoredRecord(e::class.java.simpleName)
    }
