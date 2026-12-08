package com.aegis.app.protocol

import app.cash.sqldelight.db.QueryResult
import com.aegis.app.core.Clock
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.storage.AegisStore
import com.aegis.app.storage.ColumnDecryptionException
import com.aegis.app.storage.HostDriverFactory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [ProtocolStore] against a real SQLite database on the host.
 *
 * This is the whole test coverage for the Signal Protocol's persistence, and it is deliberately the
 * *only* part of `protocol/` that has any: [SignalProtocolEngine]'s Android implementation and the
 * `SignalProtocolStore` adapter both run entirely through libsignal's JNI `.so`, which cannot load in a
 * host JVM. So the split is: every decision about what a row means, when a replay is a replay, and which
 * ids get issued lives here and is tested; the translation to libsignal's types is compile-only and
 * marked unverified in its own KDoc.
 *
 * What is **not** covered, stated plainly:
 *
 *  - **libsignal itself.** No record here is a real serialized `SessionRecord` — they are arbitrary
 *    bytes, because the store treats them as opaque and cannot tell the difference. That an actual
 *    ratchet survives a store/load cycle is a device test that has not run.
 *  - **SQLCipher.** Plain SQLite through JDBC; see `AegisStoreTest`.
 *  - **Concurrency.** The transactions in [ProtocolStore.savePeerIdentity],
 *    [ProtocolStore.markKyberPreKeyUsed] and [ProtocolStore.allocateKeyIds] exist to make
 *    check-then-write atomic, and nothing here runs two threads at once to prove it. Single-threaded
 *    tests confirm the logic, not the isolation.
 */
class ProtocolStoreTest {

    private val factory = HostDriverFactory()
    private val databaseKey = DatabaseKey(ByteArray(32) { 0x11 })
    private val clock = MutableClock(START_MILLIS)
    private val store = AegisStore.open(databaseKey, factory, clock)
    private val protocol get() = store.protocol

    @AfterTest
    fun tearDown() {
        store.close()
        databaseKey.close()
    }

    // ---------------------------------------------------------------- own identity

    @Test
    fun `own identity round trips through the encrypted column`() {
        assertFalse(protocol.hasOwnIdentity())
        assertNull(protocol.loadOwnIdentity())

        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, registrationId = 4242)

        assertTrue(protocol.hasOwnIdentity())
        val loaded = assertNotNull(protocol.loadOwnIdentity())
        assertContentEquals(IDENTITY_KEY_PAIR, loaded.identityKeyPair)
        assertEquals(4242, loaded.registrationId)
    }

    @Test
    fun `storing an identity twice replaces the single row`() {
        // CHECK (id = 1) in the schema is what enforces this. A second identity row shadowing the
        // first would be a way to hide an account from a device that only ever reads the first.
        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, registrationId = 1)
        protocol.storeOwnIdentity(ByteArray(64) { 0x7f }, registrationId = 2)

        assertEquals(1, countOf("ownIdentity"))
        assertEquals(2, assertNotNull(protocol.loadOwnIdentity()).registrationId)
    }

    @Test
    fun `hasOwnIdentity answers without decrypting the private key`() {
        // The security property `ownIdentity.count` exists for, made falsifiable: the ciphertext is
        // replaced with bytes that cannot authenticate, so anything that decrypts to answer will throw.
        // "Is this device registered" is asked on ordinary UI paths and must not open the long-term
        // private identity key into the heap to answer.
        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, registrationId = 1)
        execute("UPDATE ownIdentity SET identityKeyPair = x'00010203' WHERE id = 1")

        assertTrue(protocol.hasOwnIdentity())
        assertFailsWith<ColumnDecryptionException> { protocol.loadOwnIdentity() }
    }

    // ---------------------------------------------------------------- peer identities

    @Test
    fun `a peer identity is found by its blind index`() {
        assertEquals(IdentityChange.NEW_OR_UNCHANGED, protocol.savePeerIdentity(ALICE, PEER_KEY))

        assertContentEquals(PEER_KEY, protocol.loadPeerIdentity(ALICE))
        assertNull(protocol.loadPeerIdentity(ALICE.copy(deviceId = 2)))
        assertNull(protocol.loadPeerIdentity(BOB))
    }

    @Test
    fun `re-saving the same key is not a change`() {
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        // Must stay silent: this happens on every inbound message, and reporting it as a change would
        // make the real key-substitution warning noise the user learns to dismiss.
        assertEquals(IdentityChange.NEW_OR_UNCHANGED, protocol.savePeerIdentity(ALICE, PEER_KEY))
        assertEquals(1, countOf("peerIdentity"))
    }

    @Test
    fun `a different key for a known device is reported as a replacement`() {
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        assertEquals(IdentityChange.REPLACED_EXISTING, protocol.savePeerIdentity(ALICE, OTHER_PEER_KEY))
        assertContentEquals(OTHER_PEER_KEY, protocol.loadPeerIdentity(ALICE))
        assertEquals(1, countOf("peerIdentity"))
    }

    @Test
    fun `replacing a key clears an out-of-band verification`() {
        // The whole point of recording verifiedAt. A key that changed is not the key the user compared
        // safety numbers for, so keeping the flag would show a "verified" badge over an unverified key.
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        clock.now = START_MILLIS + 500
        protocol.markPeerIdentityVerified(ALICE)
        assertEquals(START_MILLIS + 500, protocol.peerIdentityVerifiedAt(ALICE))

        protocol.savePeerIdentity(ALICE, OTHER_PEER_KEY)

        assertNull(protocol.peerIdentityVerifiedAt(ALICE))
    }

    @Test
    fun `verifying an unknown device is a no-op`() {
        protocol.markPeerIdentityVerified(ALICE)
        assertEquals(0, countOf("peerIdentity"))
        assertNull(protocol.peerIdentityVerifiedAt(ALICE))
    }

    @Test
    fun `the same key for two peers is stored as different ciphertext`() {
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        protocol.savePeerIdentity(BOB, PEER_KEY)
        val stored = rawBlobs("SELECT identityKey FROM peerIdentity ORDER BY firstSeenAt, rowid")
        assertEquals(2, stored.size)
        assertFalse(stored[0].contentEquals(stored[1]), "AEAD must not be deterministic")
    }

    @Test
    fun `computeSafetyNumber is symmetric regardless of caller order`() {
        val alicePubKey = ByteArray(33) { (it + 1).toByte() }
        val bobPubKey = ByteArray(33) { (it + 50).toByte() }

        val numberAliceComputesForBob = protocol.computeSafetyNumber(alicePubKey, bobPubKey)
        val numberBobComputesForAlice = protocol.computeSafetyNumber(bobPubKey, alicePubKey)

        assertEquals(numberAliceComputesForBob, numberBobComputesForAlice)
    }

    // ---------------------------------------------------------------- prekeys

    @Test
    fun `one-time prekeys round trip and are removable`() {
        protocol.storePreKey(7, PRE_KEY_RECORD)
        protocol.storePreKey(9, OTHER_RECORD)

        assertContentEquals(PRE_KEY_RECORD, protocol.loadPreKey(7))
        assertTrue(protocol.containsPreKey(7))
        assertEquals(listOf(7, 9), protocol.preKeyIds())

        protocol.removePreKey(7)

        assertNull(protocol.loadPreKey(7))
        assertFalse(protocol.containsPreKey(7))
        assertEquals(listOf(9), protocol.preKeyIds())
    }

    @Test
    fun `signed prekeys round trip and can be listed`() {
        protocol.storeSignedPreKey(1, PRE_KEY_RECORD)
        protocol.storeSignedPreKey(2, OTHER_RECORD)

        assertContentEquals(PRE_KEY_RECORD, protocol.loadSignedPreKey(1))
        assertTrue(protocol.containsSignedPreKey(2))
        assertEquals(listOf(1, 2), protocol.signedPreKeyIds())
        assertEquals(
            listOf(1 to PRE_KEY_RECORD.toList(), 2 to OTHER_RECORD.toList()),
            protocol.loadSignedPreKeys().map { it.id to it.record.toList() },
        )

        protocol.removeSignedPreKey(1)
        assertEquals(listOf(2), protocol.signedPreKeyIds())
    }

    @Test
    fun `kyber prekeys round trip and can be listed`() {
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        assertContentEquals(PRE_KEY_RECORD, protocol.loadKyberPreKey(1))
        assertTrue(protocol.containsKyberPreKey(1))
        assertEquals(listOf(1), protocol.kyberPreKeyIds())
        assertEquals(listOf(1), protocol.loadKyberPreKeys().map { it.id })
        assertNull(protocol.kyberPreKeyUsedAt(1))

        protocol.removeKyberPreKey(1)
        assertNull(protocol.loadKyberPreKey(1))
    }

    @Test
    fun `storing a prekey id twice replaces the record`() {
        protocol.storePreKey(3, PRE_KEY_RECORD)
        protocol.storePreKey(3, OTHER_RECORD)
        assertEquals(1, countOf("preKey"))
        assertContentEquals(OTHER_RECORD, protocol.loadPreKey(3))
    }

    @Test
    fun `listing prekey ids does not decrypt any private key`() {
        // Same property as `hasOwnIdentity`, for the queries the id allocator and the replenishment
        // check use: reading the integer next to a private key must not open the private key.
        protocol.storePreKey(3, PRE_KEY_RECORD)
        protocol.storeSignedPreKey(4, PRE_KEY_RECORD)
        protocol.storeKyberPreKey(5, PRE_KEY_RECORD)
        execute("UPDATE preKey SET record = x'00'")
        execute("UPDATE signedPreKey SET record = x'00'")
        execute("UPDATE kyberPreKey SET record = x'00'")

        assertEquals(listOf(3), protocol.preKeyIds())
        assertEquals(listOf(4), protocol.signedPreKeyIds())
        assertEquals(listOf(5), protocol.kyberPreKeyIds())

        // And the corruption is real, so the assertions above are not passing for the wrong reason.
        assertFailsWith<ColumnDecryptionException> { protocol.loadPreKey(3) }
    }

    // ---------------------------------------------------------------- kyber replay detection

    @Test
    fun `the first handshake against a kyber prekey is accepted and timestamped`() {
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        clock.now = START_MILLIS + 90

        assertTrue(protocol.markKyberPreKeyUsed(1, signedPreKeyId = 2, baseKey = BASE_KEY))

        assertEquals(START_MILLIS + 90, protocol.kyberPreKeyUsedAt(1))
        // Not deleted: a last-resort Kyber prekey serves many handshakes by design, and libsignal may
        // still need the record to finish this one.
        assertTrue(protocol.containsKyberPreKey(1))
    }

    @Test
    fun `replaying the same base key against the same prekeys is rejected`() {
        // This is the whole reason `KyberPreKeyBaseKey.sq` exists rather than a `used` boolean, and it
        // is what libsignal turns into ReusedBaseKeyException.
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        assertTrue(protocol.markKyberPreKeyUsed(1, 2, BASE_KEY))
        assertFalse(protocol.markKyberPreKeyUsed(1, 2, BASE_KEY))
        assertEquals(1, countOf("kyberPreKeyBaseKey"))
    }

    @Test
    fun `a different base key against the same prekeys is accepted`() {
        // The case a `used` boolean would break: one last-resort prekey legitimately serves many peers,
        // and rejecting the second would make every conversation after the first fail to open.
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        assertTrue(protocol.markKyberPreKeyUsed(1, 2, BASE_KEY))
        assertTrue(protocol.markKyberPreKeyUsed(1, 2, OTHER_BASE_KEY))
        assertEquals(2, countOf("kyberPreKeyBaseKey"))
    }

    @Test
    fun `the same base key against a different signed prekey is accepted`() {
        // The tuple is the key, not the base key alone: after a signed-prekey rotation the same peer
        // ephemeral is a new handshake, not a replay.
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        assertTrue(protocol.markKyberPreKeyUsed(1, signedPreKeyId = 2, baseKey = BASE_KEY))
        assertTrue(protocol.markKyberPreKeyUsed(1, signedPreKeyId = 3, baseKey = BASE_KEY))
    }

    @Test
    fun `the base key is stored only as a blind index`() {
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        protocol.markKyberPreKeyUsed(1, 2, BASE_KEY)
        val lookups = rawBlobs("SELECT baseKeyLookup FROM kyberPreKeyBaseKey")
        assertEquals(1, lookups.size)
        assertFalse(lookups.single().containsSubsequence(BASE_KEY), "the raw base key is in the file")
    }

    // ---------------------------------------------------------------- sessions

    @Test
    fun `a session round trips and is found by its blind index`() {
        protocol.storeSession(ALICE, SESSION_RECORD)

        assertContentEquals(SESSION_RECORD, protocol.loadSession(ALICE))
        assertTrue(protocol.containsSession(ALICE))
        assertFalse(protocol.containsSession(BOB))
        assertNull(protocol.loadSession(ALICE.copy(deviceId = 2)))
    }

    @Test
    fun `storing a session twice replaces it`() {
        protocol.storeSession(ALICE, SESSION_RECORD)
        protocol.storeSession(ALICE, OTHER_RECORD)
        assertEquals(1, countOf("protocolSession"))
        assertContentEquals(OTHER_RECORD, protocol.loadSession(ALICE))
    }

    @Test
    fun `sessionsForName returns every device of one peer and nobody else`() {
        protocol.storeSession(ALICE, SESSION_RECORD)
        protocol.storeSession(ALICE.copy(deviceId = 4), OTHER_RECORD)
        protocol.storeSession(BOB, SESSION_RECORD)

        val devices = protocol.sessionsForName(ALICE.name)
        // Includes the primary. libsignal's getSubDeviceSessions excludes device 1; that filter belongs
        // to the Android adapter, not here.
        assertEquals(setOf(1, 4), devices.map { it.deviceId }.toSet())
        assertContentEquals(
            SESSION_RECORD,
            devices.single { it.deviceId == ProtocolAddress.LOCAL_DEVICE_ID }.record,
        )
    }

    @Test
    fun `containsSession answers without decrypting the record`() {
        // Session records carry the ratchet root and chain keys. "Do I have a session" is asked before
        // every send and must not open them.
        protocol.storeSession(ALICE, SESSION_RECORD)
        execute("UPDATE protocolSession SET record = x'00'")

        assertTrue(protocol.containsSession(ALICE))
        assertFailsWith<ColumnDecryptionException> { protocol.loadSession(ALICE) }
    }

    @Test
    fun `sessions are deleted by address and by name`() {
        protocol.storeSession(ALICE, SESSION_RECORD)
        protocol.storeSession(ALICE.copy(deviceId = 4), SESSION_RECORD)
        protocol.storeSession(BOB, SESSION_RECORD)

        protocol.deleteSession(ALICE)
        assertFalse(protocol.containsSession(ALICE))
        assertTrue(protocol.containsSession(ALICE.copy(deviceId = 4)))

        protocol.deleteSessionsForName(ALICE.name)
        assertFalse(protocol.containsSession(ALICE.copy(deviceId = 4)))
        assertTrue(protocol.containsSession(BOB))
    }

    // ---------------------------------------------------------------- sender keys

    @Test
    fun `a sender key round trips per sender and distribution id`() {
        protocol.storeSenderKey(ALICE, DISTRIBUTION_ID, SENDER_KEY_RECORD)

        assertContentEquals(SENDER_KEY_RECORD, protocol.loadSenderKey(ALICE, DISTRIBUTION_ID))
        assertNull(protocol.loadSenderKey(ALICE, OTHER_DISTRIBUTION_ID))
        assertNull(protocol.loadSenderKey(BOB, DISTRIBUTION_ID))
        assertNull(protocol.loadSenderKey(ALICE.copy(deviceId = 2), DISTRIBUTION_ID))
    }

    // ---------------------------------------------------------------- key id allocation

    @Test
    fun `key ids start at one and run consecutively`() {
        // Zero is never issued, because a 0 in a published bundle should always read as a bug rather
        // than as a legitimate first key.
        assertEquals(listOf(1, 2, 3), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 3))
        assertEquals(listOf(4, 5), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 2))
    }

    @Test
    fun `the three counters are independent`() {
        assertEquals(listOf(1), protocol.allocateKeyIds(KeyIdScope.SIGNED_PRE_KEY, 1))
        assertEquals(listOf(1), protocol.allocateKeyIds(KeyIdScope.KYBER_PRE_KEY, 1))
        assertEquals(listOf(1, 2), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 2))
        assertEquals(listOf(2), protocol.allocateKeyIds(KeyIdScope.SIGNED_PRE_KEY, 1))
    }

    @Test
    fun `ids are never reissued after the prekeys holding them are consumed`() {
        // The bug `ProtocolKeyId.sq` exists to prevent. `max(existing id) + 1` would restart at 1 here,
        // reissuing ids the relay may still be serving in an already-published bundle — and the peer
        // that fetched it would fail to handshake in a way that reads as a network fault.
        val first = protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 3)
        first.forEach { protocol.storePreKey(it, PRE_KEY_RECORD) }
        first.forEach { protocol.removePreKey(it) }
        assertEquals(emptyList(), protocol.preKeyIds())

        val second = protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 3)

        assertEquals(listOf(4, 5, 6), second)
        assertTrue(first.intersect(second.toSet()).isEmpty())
    }

    @Test
    fun `allocating zero ids reserves nothing`() {
        assertEquals(emptyList(), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 0))
        assertEquals(0, countOf("protocolKeyId"))
        assertEquals(listOf(1), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 1))
    }

    @Test
    fun `allocating a negative count is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, -1)
        }
    }

    @Test
    fun `exhausting the id space fails rather than wrapping around`() {
        // Unreachable at any real rate; asserted because the alternative to failing loudly is silently
        // reissuing an id whose old public key may still be published.
        execute(
            "INSERT INTO protocolKeyId(scope, nextId) VALUES ('preKey', ${ProtocolStore.MAX_KEY_ID})",
        )

        assertEquals(listOf(ProtocolStore.MAX_KEY_ID), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 1))
        assertFailsWith<ProtocolFailure.KeyIdSpaceExhausted> {
            protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 1)
        }
    }

    @Test
    fun `a rejected allocation does not advance the counter`() {
        execute(
            "INSERT INTO protocolKeyId(scope, nextId) VALUES ('preKey', ${ProtocolStore.MAX_KEY_ID})",
        )
        assertFailsWith<ProtocolFailure.KeyIdSpaceExhausted> {
            protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 2)
        }
        // The transaction rolled back, so the last id is still available. Losing it to a failed
        // allocation would be harmless; silently consuming ids on failure would not be.
        assertEquals(listOf(ProtocolStore.MAX_KEY_ID), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 1))
    }

    // ---------------------------------------------------------------- sever

    @Test
    fun `sever drops every trace of one peer and leaves the others`() {
        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, 1)
        protocol.storePreKey(1, PRE_KEY_RECORD)
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        protocol.storeSession(ALICE, SESSION_RECORD)
        protocol.storeSession(ALICE.copy(deviceId = 4), SESSION_RECORD)
        protocol.storeSenderKey(ALICE, DISTRIBUTION_ID, SENDER_KEY_RECORD)
        protocol.savePeerIdentity(BOB, PEER_KEY)
        protocol.storeSession(BOB, SESSION_RECORD)

        protocol.sever(ALICE.name)

        assertNull(protocol.loadPeerIdentity(ALICE))
        assertFalse(protocol.containsSession(ALICE))
        assertFalse(protocol.containsSession(ALICE.copy(deviceId = 4)))
        assertNull(protocol.loadSenderKey(ALICE, DISTRIBUTION_ID))

        assertContentEquals(PEER_KEY, protocol.loadPeerIdentity(BOB))
        assertTrue(protocol.containsSession(BOB))
        // Sever is per-peer: this device's own keys are not collateral.
        assertTrue(protocol.hasOwnIdentity())
        assertEquals(listOf(1), protocol.preKeyIds())
    }

    @Test
    fun `severing an unknown peer changes nothing`() {
        protocol.savePeerIdentity(BOB, PEER_KEY)
        protocol.sever("aegis:nobody")
        assertEquals(1, countOf("peerIdentity"))
    }

    // ---------------------------------------------------------------- deleteAll

    @Test
    fun `deleteAll empties every protocol table including the id counters`() {
        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, 1)
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        protocol.storePreKey(1, PRE_KEY_RECORD)
        protocol.storeSignedPreKey(1, PRE_KEY_RECORD)
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        protocol.markKyberPreKeyUsed(1, 1, BASE_KEY)
        protocol.storeSession(ALICE, SESSION_RECORD)
        protocol.storeSenderKey(ALICE, DISTRIBUTION_ID, SENDER_KEY_RECORD)
        protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 5)

        protocol.deleteAll()

        for (table in PROTOCOL_TABLES) {
            assertEquals(0, countOf(table), "$table still has rows")
        }
        // Deliberately asserted: the counter is one of the tables cleared, so a wiped installation
        // starts its ids over at 1. That is correct only because every key it ever published is gone
        // too — the guarantee being that the Keystore alias was destroyed, not that these rows were.
        assertEquals(listOf(1), protocol.allocateKeyIds(KeyIdScope.ONE_TIME_PRE_KEY, 1))
    }

    // ---------------------------------------------------------------- what reaches the file

    @Test
    fun `no protocol secret reaches the database file in plaintext`() {
        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, 1)
        protocol.savePeerIdentity(ALICE, PEER_KEY)
        protocol.storePreKey(1, PRE_KEY_RECORD)
        protocol.storeSignedPreKey(1, PRE_KEY_RECORD)
        protocol.storeKyberPreKey(1, PRE_KEY_RECORD)
        protocol.storeSession(ALICE, SESSION_RECORD)
        protocol.storeSenderKey(ALICE, DISTRIBUTION_ID, SENDER_KEY_RECORD)

        // Checked against the bytes actually stored, not against what the adapters claim to have done.
        val secrets = listOf(
            IDENTITY_KEY_PAIR,
            PEER_KEY,
            PRE_KEY_RECORD,
            SESSION_RECORD,
            SENDER_KEY_RECORD,
            ALICE.name.encodeToByteArray(),
            ALICE.key.encodeToByteArray(),
            DISTRIBUTION_ID.encodeToByteArray(),
        )
        val stored = rawBlobs("SELECT identityKeyPair FROM ownIdentity") +
            rawBlobs("SELECT identityKey FROM peerIdentity") +
            rawBlobs("SELECT addressLookup FROM peerIdentity") +
            rawBlobs("SELECT nameLookup FROM peerIdentity") +
            rawBlobs("SELECT record FROM preKey") +
            rawBlobs("SELECT record FROM signedPreKey") +
            rawBlobs("SELECT record FROM kyberPreKey") +
            rawBlobs("SELECT record FROM protocolSession") +
            rawBlobs("SELECT addressLookup FROM protocolSession") +
            rawBlobs("SELECT nameLookup FROM protocolSession") +
            rawBlobs("SELECT record FROM senderKey") +
            rawBlobs("SELECT senderKeyLookup FROM senderKey")

        for (blob in stored) {
            for (secret in secrets) {
                assertFalse(blob.containsSubsequence(secret), "a secret appears in stored bytes")
            }
        }
    }

    @Test
    fun `another slot's key cannot read this store's protocol rows`() {
        // The property the duress design depends on, applied to the protocol tables: the decoy slot's
        // database key opens none of the real slot's sessions or identity keys.
        protocol.storeOwnIdentity(IDENTITY_KEY_PAIR, 1)
        protocol.storeSession(ALICE, SESSION_RECORD)

        DatabaseKey(ByteArray(32) { 0x22 }).use { otherKey ->
            AegisStore.open(otherKey, HostDriverFactory()).use { otherStore ->
                // A fresh in-memory database, so the rows must be moved across by hand to be sure the
                // failure below is about the key and not about an empty table.
                copyRow("ownIdentity", otherStore)
                copyRow("protocolSession", otherStore)

                assertTrue(otherStore.protocol.hasOwnIdentity())
                assertFailsWith<ColumnDecryptionException> { otherStore.protocol.loadOwnIdentity() }
                // The blind index differs too, so the row is not even addressable under the other key.
                assertNull(otherStore.protocol.loadSession(ALICE))
            }
        }

        // And the right key still reads both, so the assertions above are not passing for the wrong
        // reason.
        assertContentEquals(IDENTITY_KEY_PAIR, assertNotNull(protocol.loadOwnIdentity()).identityKeyPair)
        assertContentEquals(SESSION_RECORD, protocol.loadSession(ALICE))
    }

    @Test
    fun `the protocol blind index is stable across stores opened from the same key`() {
        // Otherwise a session opened in one app launch would be invisible in the next.
        protocol.storeSession(ALICE, SESSION_RECORD)
        val lookup = assertNotNull(rawBlobOrNull("SELECT addressLookup FROM protocolSession"))

        AegisStore.open(databaseKey, HostDriverFactory()).use { second ->
            second.protocol.storeSession(ALICE, SESSION_RECORD)
            assertContentEquals(
                lookup,
                assertNotNull(rawBlobOrNull("SELECT addressLookup FROM protocolSession", second)),
            )
        }
    }

    @Test
    fun `the protocol store is unusable once its keys are closed`() {
        val closing = AegisStore.open(databaseKey, HostDriverFactory())
        closing.close()
        // The adapter and index guards, not the driver: a closed key is 32 zeros and AES-GCM under it
        // encrypts perfectly happily, so without the guards a use-after-close would silently write
        // rows sealed under a key of zeros.
        assertFailsWith<IllegalStateException> { closing.protocol.containsSession(ALICE) }
    }

    // ---------------------------------------------------------------- helpers

    private fun execute(sql: String, target: AegisStore? = null) {
        driverOf(target).execute(null, sql, 0)
    }

    private fun countOf(table: String, target: AegisStore? = null): Long =
        driverOf(target).executeQuery(
            null,
            "SELECT COUNT(*) FROM $table",
            { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0) ?: 0L)
            },
            0,
        ).value

    /** Raw column bytes, read past the adapters, which is the only way to see what was stored. */
    private fun rawBlobs(sql: String, target: AegisStore? = null): List<ByteArray> =
        driverOf(target).executeQuery(
            null,
            sql,
            { cursor ->
                val out = mutableListOf<ByteArray>()
                while (cursor.next().value) {
                    cursor.getBytes(0)?.let(out::add)
                }
                QueryResult.Value(out.toList())
            },
            0,
        ).value

    private fun rawBlobOrNull(sql: String, target: AegisStore? = null): ByteArray? =
        rawBlobs(sql, target).firstOrNull()

    /**
     * Copies every row of one table into another store's database, ciphertext and all.
     *
     * Stands in for handing a seized database file to a different key. The two stores here are separate
     * in-memory databases, so without this the "other key reads nothing" assertions would pass simply
     * because the table was empty.
     */
    private fun copyRow(table: String, target: AegisStore) {
        val columns = columnsOf(table)
        val names = columns.map { it.name }
        val values = driverOf(null).executeQuery(
            null,
            "SELECT ${names.joinToString(", ")} FROM $table",
            { cursor ->
                val rows = mutableListOf<List<String>>()
                while (cursor.next().value) {
                    rows += columns.indices.map { i ->
                        // Emit each value as a literal of its declared SQLite type. The type has to
                        // drive this: xerial's getBytes coerces an INTEGER to bytes rather than
                        // returning null, so a getBytes-first probe would turn `id` into a blob
                        // literal and inserting that into an INTEGER PRIMARY KEY throws SQLITE_MISMATCH.
                        when (columns[i].affinity) {
                            ColumnAffinity.INTEGER -> cursor.getLong(i)?.toString() ?: "NULL"
                            ColumnAffinity.BLOB ->
                                cursor.getBytes(i)?.let { bytes -> "x'" + bytes.toHex() + "'" } ?: "NULL"
                            ColumnAffinity.TEXT -> cursor.getString(i)?.let { "'$it'" } ?: "NULL"
                        }
                    }
                }
                QueryResult.Value(rows.toList())
            },
            0,
        ).value
        for (row in values) {
            execute(
                "INSERT INTO $table(${names.joinToString(", ")}) VALUES (${row.joinToString(", ")})",
                target,
            )
        }
    }

    private fun columnsOf(table: String): List<ColumnInfo> =
        driverOf(null).executeQuery(
            null,
            "SELECT name, type FROM pragma_table_info('$table')",
            { cursor ->
                val out = mutableListOf<ColumnInfo>()
                while (cursor.next().value) {
                    val name = cursor.getString(0) ?: continue
                    out += ColumnInfo(name, ColumnAffinity.of(cursor.getString(1)))
                }
                QueryResult.Value(out.toList())
            },
            0,
        ).value

    private fun driverOf(target: AegisStore?) =
        if (target == null) factory.driver else (target.driverForTest)

    private companion object {
        const val START_MILLIS = 1_700_000_000_000L
        val ALICE = ProtocolAddress("aegis:8f2c1d04", ProtocolAddress.LOCAL_DEVICE_ID)
        val BOB = ProtocolAddress("aegis:11223344", ProtocolAddress.LOCAL_DEVICE_ID)
        const val DISTRIBUTION_ID = "3f2504e0-4f89-11d3-9a0c-0305e82c3301"
        const val OTHER_DISTRIBUTION_ID = "8ab3060e-2cba-4f23-b74c-b52db3bdfb46"

        val IDENTITY_KEY_PAIR = ByteArray(64) { it.toByte() }
        val PEER_KEY = ByteArray(33) { (it + 1).toByte() }
        val OTHER_PEER_KEY = ByteArray(33) { (it + 100).toByte() }
        val PRE_KEY_RECORD = ByteArray(48) { (it * 3).toByte() }
        val OTHER_RECORD = ByteArray(48) { (it * 5).toByte() }
        val SESSION_RECORD = ByteArray(200) { (it * 7).toByte() }
        val SENDER_KEY_RECORD = ByteArray(96) { (it * 11).toByte() }
        val BASE_KEY = ByteArray(33) { (it + 40).toByte() }
        val OTHER_BASE_KEY = ByteArray(33) { (it + 41).toByte() }

        val PROTOCOL_TABLES = listOf(
            "ownIdentity",
            "peerIdentity",
            "preKey",
            "signedPreKey",
            "kyberPreKey",
            "kyberPreKeyBaseKey",
            "protocolSession",
            "senderKey",
            "protocolKeyId",
        )
    }
}

/** A [Clock] whose reading the test sets, so timestamp columns can be asserted exactly. */
internal class MutableClock(var now: Long) : Clock {
    override fun nowMillis(): Long = now
}

/**
 * Whether [this] contains [needle] anywhere in it.
 *
 * A naive scan, which is the point: it makes no assumption about where a plaintext leak would appear.
 */
internal fun ByteArray.containsSubsequence(needle: ByteArray): Boolean {
    if (needle.isEmpty() || needle.size > size) return false
    outer@ for (start in 0..size - needle.size) {
        for (i in needle.indices) {
            if (this[start + i] != needle[i]) continue@outer
        }
        return true
    }
    return false
}

private fun ByteArray.toHex(): String = joinToString("") { byte ->
    val v = byte.toInt() and 0xff
    HEX[v shr 4].toString() + HEX[v and 0x0f]
}

private const val HEX = "0123456789abcdef"

/** A column name paired with the affinity that decides how [ProtocolStoreTest.copyRow] emits it. */
private data class ColumnInfo(val name: String, val affinity: ColumnAffinity)

/**
 * The three declared SQLite types this schema uses, following SQLite's own affinity rules.
 *
 * Needed because the raw cursor getters coerce rather than report a stored type — `getBytes` on an
 * INTEGER returns bytes, not null — so the declared type is the only reliable way to reproduce a
 * value as a literal of the right kind when copying ciphertext between stores.
 */
private enum class ColumnAffinity {
    INTEGER, TEXT, BLOB;

    companion object {
        fun of(declaredType: String?): ColumnAffinity {
            val t = declaredType?.uppercase() ?: ""
            return when {
                t.contains("INT") -> INTEGER
                t.contains("CHAR") || t.contains("TEXT") || t.contains("CLOB") -> TEXT
                else -> BLOB
            }
        }
    }
}
