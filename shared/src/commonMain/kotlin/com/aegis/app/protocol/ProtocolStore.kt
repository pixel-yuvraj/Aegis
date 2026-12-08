package com.aegis.app.protocol

import com.aegis.app.core.Clock
import com.aegis.app.crypto.useThenWipe
import com.aegis.app.storage.BlindIndex
import com.aegis.app.storage.ProtocolRecord
import com.aegis.app.storage.db.AegisDatabase

/**
 * Durable, encrypted persistence for every Signal Protocol store, in platform-neutral terms.
 *
 * libsignal defines six stores — identity, one-time prekeys, signed prekeys, Kyber prekeys, sessions
 * and sender keys — and `SignalProtocolStore` requires all six. This class is the whole persistence
 * half of that, expressed only in `ByteArray`, `Int` and [ProtocolAddress], with **no `org.signal.*`
 * type anywhere in its signature or body**. That is what lets it live in `commonMain` and be tested on
 * the host JVM, where libsignal's JNI `.so` cannot load. The Android adapters in
 * `androidMain/protocol/` are thin translation layers over this and contain no storage logic of their
 * own, so the logic an auditor cares about is in one file that has real tests.
 *
 * ## Records are secret, and the caller wipes them
 *
 * Every `ByteArray` returned by a `load*` here is decrypted plaintext. Most of them are private key
 * material: the own-identity key pair, prekey records, and `SessionRecord`s, which carry the ratchet
 * root and chain keys plus retained skipped-message keys. Callers must wipe what they get once
 * libsignal has parsed it — `useThenWipe` exists for exactly this. The adapter cannot do it for them;
 * see [com.aegis.app.storage.EncryptedBlobColumn] for why.
 *
 * Peer identity keys are the exception: those are public, so wiping them is hygiene rather than a
 * requirement. They are stored encrypted anyway, because *which* keys are here is the social graph.
 *
 * ## Keys and lifetime
 *
 * Owns nothing it must close. The blind indexes and column adapters it uses are derived, held and
 * wiped by [com.aegis.app.storage.AegisStore], because that is where the database key's whole subkey
 * set lives and a second closer would make "when did this key stop existing" a two-file question.
 * Using a store after `AegisStore.close()` fails loudly from the index and adapter guards.
 *
 * ## Threading
 *
 * Not thread-safe, matching [com.aegis.app.di.AppGraph]. The read-then-write methods
 * ([savePeerIdentity], [markKyberPreKeyUsed]) run inside SQLDelight transactions, so they are
 * *atomic* against the database, but nothing serialises callers. libsignal calls into these stores
 * synchronously from whichever thread invoked `encrypt`/`decrypt`, so the app must not run two
 * protocol operations for one account concurrently.
 */
class ProtocolStore internal constructor(
    private val db: AegisDatabase,
    private val addressIndex: BlindIndex,
    private val nameIndex: BlindIndex,
    private val baseKeyIndex: BlindIndex,
    private val senderKeyIndex: BlindIndex,
    private val clock: Clock,
) {

    // ---------------------------------------------------------------- own identity

    /**
     * This device's identity, or `null` before registration has generated one.
     *
     * `null` is a real, expected state and not an error: the database exists from first unlock, the
     * identity is created at registration. Callers must not treat absence as a cue to generate one —
     * an identity minted outside registration is never published to the relay, so every session built
     * on it fails in a way that looks like a network fault. See `OwnIdentity.sq`.
     */
    fun loadOwnIdentity(): LocalIdentity? =
        db.ownIdentityQueries
            .select { _, identityKeyPair, registrationId, _ ->
                LocalIdentity(identityKeyPair.bytes, registrationId.toInt())
            }
            .executeAsOneOrNull()

    /**
     * Whether an identity exists, **without decrypting it**.
     *
     * Deliberately not `loadOwnIdentity() != null`: that would AEAD-open the private identity key into
     * the heap on every "is this device registered" check, which is a question ordinary UI asks. See
     * `OwnIdentity.sq`.
     */
    fun hasOwnIdentity(): Boolean =
        db.ownIdentityQueries.count().executeAsOne() > 0L

    /** Replaces any existing identity. Registration only. */
    fun storeOwnIdentity(identityKeyPair: ByteArray, registrationId: Int) {
        db.ownIdentityQueries.upsert(
            identityKeyPair = ProtocolRecord(identityKeyPair),
            registrationId = registrationId.toLong(),
            createdAt = clock.nowMillis(),
        )
    }

    // ---------------------------------------------------------------- peer identities

    /** The stored identity key for one peer device, or `null` if this device is unknown. */
    fun loadPeerIdentity(address: ProtocolAddress): ByteArray? =
        db.peerIdentityQueries
            .selectByAddress(addressIndex.of(address.key))
            .executeAsOneOrNull()
            ?.bytes

    /**
     * Trust-on-first-use save, reporting whether it displaced a *different* key.
     *
     * The return value is libsignal's `IdentityChange` and it drives a user-visible warning, so the
     * distinction matters: re-saving the same key is [IdentityChange.NEW_OR_UNCHANGED] and must stay
     * silent, while a genuinely different key for a known device is [IdentityChange.REPLACED_EXISTING]
     * and is what a key-substitution attack looks like from here.
     *
     * A replacement clears `verifiedAt` — see `PeerIdentity.sq`. The compare-and-write runs in one
     * transaction so a concurrent save cannot land between the read and the write and lose the change
     * signal.
     */
    fun savePeerIdentity(address: ProtocolAddress, identityKey: ByteArray): IdentityChange {
        val addressLookup = addressIndex.of(address.key)
        val nameLookup = nameIndex.of(address.name)
        return db.transactionWithResult {
            val existing = db.peerIdentityQueries.selectByAddress(addressLookup)
                .executeAsOneOrNull()
                ?.bytes
            when {
                existing == null -> {
                    db.peerIdentityQueries.insert(
                        addressLookup = addressLookup,
                        nameLookup = nameLookup,
                        identityKey = ProtocolRecord(identityKey),
                        firstSeenAt = clock.nowMillis(),
                    )
                    IdentityChange.NEW_OR_UNCHANGED
                }

                existing.contentEquals(identityKey) -> IdentityChange.NEW_OR_UNCHANGED

                else -> {
                    db.peerIdentityQueries.replaceKey(
                        identityKey = ProtocolRecord(identityKey),
                        addressLookup = addressLookup,
                    )
                    IdentityChange.REPLACED_EXISTING
                }
            }
        }
    }

    /** When the user last verified this device's key out of band, or `null` if never. */
    fun peerIdentityVerifiedAt(address: ProtocolAddress): Long? =
        db.peerIdentityQueries
            .selectVerifiedAt(addressIndex.of(address.key))
            .executeAsOneOrNull()
            ?.verifiedAt

    /**
     * Records that the user has compared safety numbers for this device.
     *
     * Silently does nothing if the device is unknown, because the only way to reach that state is a
     * verification screen for a peer whose row was deleted underneath it — a race, not an attack, and
     * one where refusing loudly would be worse than a no-op.
     */
    fun markPeerIdentityVerified(address: ProtocolAddress) {
        db.peerIdentityQueries.markVerified(
            verifiedAt = clock.nowMillis(),
            addressLookup = addressIndex.of(address.key),
        )
    }

    /**
     * Computes a deterministic, symmetric, human-comparable Safety Number fingerprint string
     * between two public identity keys.
     *
     * Symmetric guarantee: `computeSafetyNumber(A, B) == computeSafetyNumber(B, A)`
     */
    fun computeSafetyNumber(
        ownPublicKey: ByteArray,
        peerPublicKey: ByteArray,
    ): String {
        val (first, second) = if (compareByteArrays(ownPublicKey, peerPublicKey) <= 0) {
            ownPublicKey to peerPublicKey
        } else {
            peerPublicKey to ownPublicKey
        }
        val combined = first + second
        val digest = com.aegis.app.crypto.Sha256.digest(combined)
        val digits = buildString {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append((v % 10).toString())
            }
        }.take(30)
        return digits.chunked(5).joinToString(" ")
    }

    /**
     * Computes a deterministic, human-comparable Safety Number fingerprint string
     * between this device's own identity key and a peer device's identity key.
     */
    fun computeSafetyNumber(address: ProtocolAddress, ownPublicKeyInput: ByteArray? = null): String? {
        val peerKey = loadPeerIdentity(address) ?: return null
        val ownPublic = ownPublicKeyInput ?: run {
            val ownIdentity = loadOwnIdentity() ?: return null
            ownIdentity.identityKeyPair.useThenWipe { bytes ->
                bytes.copyOfRange(0, minOf(bytes.size, 33))
            }
        }
        return computeSafetyNumber(ownPublic, peerKey)
    }

    private fun compareByteArrays(a: ByteArray, b: ByteArray): Int {
        val minLen = minOf(a.size, b.size)
        for (i in 0 until minLen) {
            val ai = a[i].toInt() and 0xFF
            val bi = b[i].toInt() and 0xFF
            if (ai != bi) return ai - bi
        }
        return a.size - b.size
    }

    // ---------------------------------------------------------------- one-time prekeys

    fun loadPreKey(id: Int): ByteArray? =
        db.preKeyQueries.select(id.toLong()).executeAsOneOrNull()?.bytes

    fun storePreKey(id: Int, record: ByteArray) {
        db.preKeyQueries.upsert(id = id.toLong(), record = ProtocolRecord(record))
    }

    fun containsPreKey(id: Int): Boolean =
        db.preKeyQueries.countById(id.toLong()).executeAsOne() > 0L

    fun removePreKey(id: Int) {
        db.preKeyQueries.delete(id.toLong())
    }

    /** The ids still unclaimed, so the app can tell when the relay's supply needs replenishing. */
    fun preKeyIds(): List<Int> =
        db.preKeyQueries.selectIds().executeAsList().map { it.toInt() }

    // ---------------------------------------------------------------- signed prekeys

    fun loadSignedPreKey(id: Int): ByteArray? =
        db.signedPreKeyQueries.select(id.toLong()).executeAsOneOrNull()?.bytes

    /** Every signed prekey, current and retained. See `SignedPreKey.sq` on rotation. */
    fun loadSignedPreKeys(): List<KeyedRecord> =
        db.signedPreKeyQueries
            .selectAll { id, record -> KeyedRecord(id.toInt(), record.bytes) }
            .executeAsList()

    fun storeSignedPreKey(id: Int, record: ByteArray) {
        db.signedPreKeyQueries.upsert(id = id.toLong(), record = ProtocolRecord(record))
    }

    fun containsSignedPreKey(id: Int): Boolean =
        db.signedPreKeyQueries.countById(id.toLong()).executeAsOne() > 0L

    /** The ids in use, for allocating the next one without decrypting any private key. */
    fun signedPreKeyIds(): List<Int> =
        db.signedPreKeyQueries.selectIds().executeAsList().map { it.toInt() }

    fun removeSignedPreKey(id: Int) {
        db.signedPreKeyQueries.delete(id.toLong())
    }

    // ---------------------------------------------------------------- kyber prekeys

    fun loadKyberPreKey(id: Int): ByteArray? =
        db.kyberPreKeyQueries.select(id.toLong()).executeAsOneOrNull()?.bytes

    fun loadKyberPreKeys(): List<KeyedRecord> =
        db.kyberPreKeyQueries
            .selectAll { id, record -> KeyedRecord(id.toInt(), record.bytes) }
            .executeAsList()

    fun storeKyberPreKey(id: Int, record: ByteArray) {
        db.kyberPreKeyQueries.upsert(id = id.toLong(), record = ProtocolRecord(record))
    }

    fun containsKyberPreKey(id: Int): Boolean =
        db.kyberPreKeyQueries.countById(id.toLong()).executeAsOne() > 0L

    /** The ids in use, for allocating the next one without decrypting any private key. */
    fun kyberPreKeyIds(): List<Int> =
        db.kyberPreKeyQueries.selectIds().executeAsList().map { it.toInt() }

    /**
     * Records a used Kyber prekey and reports whether this handshake is a **replay**.
     *
     * Returns `false` when `(kyberPreKeyId, signedPreKeyId, baseKey)` has been seen before, which is
     * the condition libsignal's `KyberPreKeyStore.markKyberPreKeyUsed` must turn into
     * `ReusedBaseKeyException`. A boolean "has this prekey been used" cannot answer it: one signed
     * prekey legitimately serves many handshakes with different base keys, and each of those must
     * succeed. `KyberPreKeyBaseKey.sq` explains the construction and why the base key is blind-indexed.
     *
     * [baseKey] is the initiating peer's serialized ephemeral public key. It is neither copied nor
     * wiped — it is public, and the caller owns it.
     *
     * The whole check-and-record runs in one transaction, so two concurrent replays of the same
     * message cannot both observe "not seen" and both be accepted.
     */
    fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ByteArray): Boolean {
        val baseKeyLookup = baseKeyIndex.of(baseKey)
        val now = clock.nowMillis()
        return db.transactionWithResult {
            val seen = db.kyberPreKeyBaseKeyQueries
                .countSeen(
                    kyberPreKeyId = kyberPreKeyId.toLong(),
                    signedPreKeyId = signedPreKeyId.toLong(),
                    baseKeyLookup = baseKeyLookup,
                )
                .executeAsOne() > 0L
            if (seen) {
                false
            } else {
                db.kyberPreKeyBaseKeyQueries.insert(
                    kyberPreKeyId = kyberPreKeyId.toLong(),
                    signedPreKeyId = signedPreKeyId.toLong(),
                    baseKeyLookup = baseKeyLookup,
                    seenAt = now,
                )
                // Bookkeeping, not the control: the row above is what stops the replay. Deliberately
                // not a delete — libsignal may still need the record to finish this handshake, and
                // last-resort Kyber prekeys are reused by design.
                db.kyberPreKeyQueries.markUsed(usedAt = now, id = kyberPreKeyId.toLong())
                true
            }
        }
    }

    /** When this Kyber prekey was first used in a handshake, or `null` if unused. */
    fun kyberPreKeyUsedAt(id: Int): Long? =
        db.kyberPreKeyQueries.selectUsedAt(id.toLong()).executeAsOneOrNull()?.usedAt

    fun removeKyberPreKey(id: Int) {
        db.kyberPreKeyQueries.delete(id.toLong())
    }

    // ---------------------------------------------------------------- sessions

    fun loadSession(address: ProtocolAddress): ByteArray? =
        db.protocolSessionQueries
            .selectByAddress(addressIndex.of(address.key))
            .executeAsOneOrNull()
            ?.bytes

    fun containsSession(address: ProtocolAddress): Boolean =
        db.protocolSessionQueries
            .countByAddress(addressIndex.of(address.key))
            .executeAsOne() > 0L

    fun storeSession(address: ProtocolAddress, record: ByteArray) {
        db.protocolSessionQueries.upsert(
            addressLookup = addressIndex.of(address.key),
            nameLookup = nameIndex.of(address.name),
            deviceId = address.deviceId.toLong(),
            record = ProtocolRecord(record),
        )
    }

    /**
     * Every session this account has with one peer, keyed by device id.
     *
     * Returns *all* devices including the primary. libsignal's `getSubDeviceSessions` excludes device
     * 1; that filter belongs to libsignal's semantics and is applied in the Android adapter, not
     * baked in here, so the same call can also serve `loadExistingSessions` and the multi-device UI.
     */
    fun sessionsForName(name: String): List<DeviceRecord> =
        db.protocolSessionQueries
            .selectByName(nameIndex.of(name)) { deviceId, record ->
                DeviceRecord(deviceId.toInt(), record.bytes)
            }
            .executeAsList()

    fun deleteSession(address: ProtocolAddress) {
        db.protocolSessionQueries.deleteByAddress(addressIndex.of(address.key))
    }

    fun deleteSessionsForName(name: String) {
        db.protocolSessionQueries.deleteByName(nameIndex.of(name))
    }

    /**
     * Atomically moves a staged session and peer identity (created while decrypting an initial
     * prekey message from a previously unknown sender) to [targetAddress] and removes the staging
     * records.
     *
     * Throws [ProtocolFailure.UntrustedIdentity] if [targetAddress] already holds a different peer
     * identity key, preventing a staged handshake from silently replacing a known peer's key.
     */
    fun promoteStagingSession(stagingAddress: ProtocolAddress, targetAddress: ProtocolAddress) {
        val stagingAddrLookup = addressIndex.of(stagingAddress.key)
        val stagingNameLookup = nameIndex.of(stagingAddress.name)
        val targetAddrLookup = addressIndex.of(targetAddress.key)
        val targetNameLookup = nameIndex.of(targetAddress.name)
        db.transaction {
            val identity = db.peerIdentityQueries.selectByAddress(stagingAddrLookup)
                .executeAsOneOrNull()
            if (identity != null) {
                val existing = db.peerIdentityQueries.selectByAddress(targetAddrLookup)
                    .executeAsOneOrNull()
                if (existing != null && !existing.bytes.contentEquals(identity.bytes)) {
                    throw ProtocolFailure.UntrustedIdentity()
                }
                if (existing == null) {
                    db.peerIdentityQueries.insert(
                        addressLookup = targetAddrLookup,
                        nameLookup = targetNameLookup,
                        identityKey = identity,
                        firstSeenAt = clock.nowMillis(),
                    )
                }
                db.peerIdentityQueries.deleteByName(stagingNameLookup)
            }
            val sessionRecord = db.protocolSessionQueries.selectByAddress(stagingAddrLookup)
                .executeAsOneOrNull()
            if (sessionRecord != null) {
                db.protocolSessionQueries.upsert(
                    addressLookup = targetAddrLookup,
                    nameLookup = targetNameLookup,
                    deviceId = targetAddress.deviceId.toLong(),
                    record = sessionRecord,
                )
                db.protocolSessionQueries.deleteByAddress(stagingAddrLookup)
            }
        }
    }

    // ---------------------------------------------------------------- sender keys

    /**
     * A group sender key, or `null`.
     *
     * Groups are not a feature in this build phase; this exists because `SignalProtocolStore` requires
     * a `SenderKeyStore` and throwing from it would let any peer crash the app with a sender-key
     * message. See `SenderKey.sq`.
     */
    fun loadSenderKey(sender: ProtocolAddress, distributionId: String): ByteArray? =
        db.senderKeyQueries
            .select(senderKeyIndex.of(senderKeyInput(sender, distributionId)))
            .executeAsOneOrNull()
            ?.bytes

    fun storeSenderKey(sender: ProtocolAddress, distributionId: String, record: ByteArray) {
        db.senderKeyQueries.upsert(
            senderKeyLookup = senderKeyIndex.of(senderKeyInput(sender, distributionId)),
            nameLookup = nameIndex.of(sender.name),
            record = ProtocolRecord(record),
        )
    }

    // ---------------------------------------------------------------- key id allocation

    /**
     * Reserves [count] consecutive key ids for [scope] and advances the stored counter.
     *
     * Monotonic across the life of the installation, which is the point — see `ProtocolKeyId.sq` for
     * why `max(existing) + 1` is not good enough once one-time prekeys start being consumed. Ids start
     * at 1; `0` is never issued.
     *
     * The read and the write are one transaction, so two concurrent registrations cannot both reserve
     * the same run and then overwrite each other's private keys through the `upsert`s that follow.
     *
     * Throws [ProtocolFailure.KeyIdSpaceExhausted] rather than wrapping around. Wraparound would mean
     * reissuing an id whose old published public key may still be in circulation, and detecting *which*
     * old ids are safe to reuse needs relay state this device does not have. At the real generation
     * rates this is unreachable — [MAX_KEY_ID] is 16,777,215 — so the honest handling of an unreachable
     * state is to fail loudly, not to implement recovery that can never be tested.
     */
    fun allocateKeyIds(scope: KeyIdScope, count: Int): List<Int> {
        require(count >= 0) { "cannot allocate a negative number of key ids (got $count)" }
        if (count == 0) return emptyList()
        return db.transactionWithResult {
            val start = db.protocolKeyIdQueries.select(scope.key).executeAsOneOrNull()?.toInt() ?: 1
            val last = start.toLong() + count - 1
            if (last > MAX_KEY_ID) throw ProtocolFailure.KeyIdSpaceExhausted()
            db.protocolKeyIdQueries.upsert(scope = scope.key, nextId = last + 1)
            (start..last.toInt()).toList()
        }
    }

    // ---------------------------------------------------------------- sever

    /**
     * Drops every piece of protocol state this device holds about one peer, across all their devices.
     *
     * The storage half of "Sever" (see `CLAUDE.md`). Honest scope, and it is worth being precise
     * because the feature's name overpromises if left unqualified: this makes *our* side unable to
     * decrypt or continue any session with that account, and unable to say what their identity key
     * was. It does not un-send anything the peer already received, and it does not reach the relay's
     * per-pair state — that is a separate best-effort network call, which phase 5 owns.
     *
     * One transaction, so a crash cannot leave a session alive with its identity key gone. Sever is
     * only *complete* once the contact's own rows and messages go too; that lives with the contact
     * repository, not here.
     */
    fun sever(name: String) {
        val nameLookup = nameIndex.of(name)
        db.transaction {
            db.protocolSessionQueries.deleteByName(nameLookup)
            db.peerIdentityQueries.deleteByName(nameLookup)
            db.senderKeyQueries.deleteByName(nameLookup)
        }
    }

    /**
     * Deletes all protocol state. Best-effort cleanup for the kill switch, **not** its guarantee.
     *
     * What makes the data unrecoverable is the Keystore alias being destroyed, because deleted rows
     * can survive in freed pages and in flash the filesystem no longer addresses. See `duress/` and
     * phase 5.
     */
    fun deleteAll() {
        db.transaction {
            db.ownIdentityQueries.deleteAll()
            db.peerIdentityQueries.deleteAll()
            db.preKeyQueries.deleteAll()
            db.signedPreKeyQueries.deleteAll()
            db.kyberPreKeyQueries.deleteAll()
            db.kyberPreKeyBaseKeyQueries.deleteAll()
            db.protocolSessionQueries.deleteAll()
            db.senderKeyQueries.deleteAll()
            db.protocolKeyIdQueries.deleteAll()
        }
    }

    /**
     * The blind-index input for a sender key. A **storage format**; see [ProtocolAddress.key].
     *
     * One index over the whole triple because `SenderKeyStore` only ever addresses a record by the
     * exact `(sender, distributionId)` pair and never enumerates. Unambiguous without a length prefix
     * because a device id is an integer and a distribution id is a UUID, so neither contains a `:`
     * and the first two separators are the delimiters regardless of what `name` holds.
     */
    private fun senderKeyInput(sender: ProtocolAddress, distributionId: String): String =
        "${sender.deviceId}:$distributionId:${sender.name}"

    companion object {

        /**
         * The largest key id this device will issue.
         *
         * `0xFFFFFF`, matching the bound Signal's own clients use. The protocol field is wider, but
         * staying inside 24 bits keeps ids comfortably within every implementation's assumptions and
         * costs nothing at any plausible generation rate.
         */
        const val MAX_KEY_ID: Int = 0xFFFFFF
    }
}

/**
 * Which counter [ProtocolStore.allocateKeyIds] advances.
 *
 * An enum and not a raw string because [key] is a **storage format**: a typo would silently address a
 * counter that has never been allocated, restart it at 1, and reissue ids that are still published —
 * exactly the failure `ProtocolKeyId.sq` exists to prevent, and one nothing would report.
 *
 * The three counters are independent on purpose. libsignal's id spaces are per-store, so a signed
 * prekey and a one-time prekey may both be id 7 without ambiguity, and sharing one counter would burn
 * through the id space three times as fast for no benefit.
 */
enum class KeyIdScope(internal val key: String) {
    ONE_TIME_PRE_KEY("preKey"),
    SIGNED_PRE_KEY("signedPreKey"),
    KYBER_PRE_KEY("kyberPreKey"),
}

/**
 * This device's own identity, as stored. [identityKeyPair] is a **private** key — wipe it.
 *
 * Named `LocalIdentity` rather than `OwnIdentity` so it cannot be confused with, or accidentally
 * imported in place of, SQLDelight's generated `com.aegis.app.storage.db.OwnIdentity` row class.
 */
class LocalIdentity(val identityKeyPair: ByteArray, val registrationId: Int)

/** A record addressed by its libsignal key id. [record] is secret — wipe it after parsing. */
class KeyedRecord(val id: Int, val record: ByteArray)

/** A session record addressed by peer device number. [record] is secret — wipe it after parsing. */
class DeviceRecord(val deviceId: Int, val record: ByteArray)

/**
 * Whether a [ProtocolStore.savePeerIdentity] displaced a different key.
 *
 * Mirrors libsignal's `IdentityKeyStore.IdentityChange` so the Android adapter is a one-line
 * translation. Declared here because `commonMain` cannot see libsignal's copy, and the host tests
 * need to assert on it.
 */
enum class IdentityChange {
    /** First time this device was seen, or the same key again. No user-visible consequence. */
    NEW_OR_UNCHANGED,

    /** A *different* key for a device already known — what key substitution looks like from here. */
    REPLACED_EXISTING,
}
