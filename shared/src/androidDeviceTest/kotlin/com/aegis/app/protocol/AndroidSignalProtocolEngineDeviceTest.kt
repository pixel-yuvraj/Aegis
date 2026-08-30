package com.aegis.app.protocol

import androidx.test.platform.app.InstrumentationRegistry
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.storage.AegisStore
import com.aegis.app.storage.SqlCipherDriverFactory
import com.aegis.wire.CipherTextType
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The real Signal Protocol, end to end, on a device.
 *
 * Everything under [AndroidSignalProtocolEngine] and [AegisSignalProtocolStore] is a thin Kotlin
 * wrapper over libsignal's Rust `.so`, loaded through JNI. None of it can run on a host JVM, and until
 * this suite runs, none of it has run at all — `ProtocolStoreTest` covers only the persistence
 * underneath, against plain SQLite. This is the first thing that actually turns a plaintext into a
 * ciphertext and back, so it is the first thing that can catch:
 *
 *  - the libsignal native library loading and the two `SessionCipher` calls executing at all;
 *  - a full PQXDH handshake completing between two independent identities from a published bundle;
 *  - the [AegisSignalProtocolStore] translation layer round-tripping every record kind libsignal
 *    reads and writes during a handshake and a ratchet — identity, signed/kyber/one-time prekeys,
 *    and the session itself — through the encrypted SQLCipher store;
 *  - the [com.aegis.wire.CipherText] type discriminator ([CipherTextType]) matching what a recipient
 *    must feed back to the right parser.
 *
 * ## Two engines, two stores, one process
 *
 * A and B are separate accounts: each gets its own [DatabaseKey], its own SQLCipher database file, and
 * therefore its own `ProtocolStore`. That is what makes this a real round-trip rather than one engine
 * talking to itself — A's identity and A's view of the session live in A's file, B's in B's, and the
 * only things that cross between them are the published bundle and the ciphertexts, exactly as they
 * would cross a relay. Both run on the test thread, serially, which is the threading contract
 * [SignalProtocolEngine] requires.
 *
 * Test-only database file names, never a real slot's, for the same reason the other device suites use
 * their own: a test that opened a production database would be a bug pointed at an account.
 */
class AndroidSignalProtocolEngineDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Test-only file names, so a run can never touch a real slot's database. */
    private val databaseNameA = "aegis.test.protocol.a.db"
    private val databaseNameB = "aegis.test.protocol.b.db"

    // Distinct account ids: sessions are keyed by (name, deviceId), so two accounts on the primary
    // device must differ in the name. The format mirrors the account ids the storage suite uses.
    private val addressA = ProtocolAddress("aegis:a11ce001", ProtocolAddress.LOCAL_DEVICE_ID)
    private val addressB = ProtocolAddress("aegis:b0bb0002", ProtocolAddress.LOCAL_DEVICE_ID)

    @BeforeTest
    fun clean() = deleteDatabaseFiles()

    @AfterTest
    fun cleanUp() = deleteDatabaseFiles()

    @Test
    fun twoEnginesHandshakeAndRatchetInBothDirections() {
        // Distinct database keys, so the two stores are genuinely independent SQLCipher files and not
        // two handles on one. `use` on each key and each store: the keys are wiped and the drivers
        // closed even if an assertion below throws.
        DatabaseKey(ByteArray(32) { 0x0A }).use { keyA ->
            DatabaseKey(ByteArray(32) { 0x0B }).use { keyB ->
                AegisStore.open(keyA, SqlCipherDriverFactory(context, databaseNameA)).use { storeA ->
                    AegisStore.open(keyB, SqlCipherDriverFactory(context, databaseNameB)).use { storeB ->
                        val engineA = AndroidSignalProtocolEngine(storeA.protocol)
                        val engineB = AndroidSignalProtocolEngine(storeB.protocol)

                        // Both mint a long-term identity. This is the first native call in the suite:
                        // if the libsignal .so is missing or the store translation is wrong, it fails
                        // here rather than in a later, harder-to-read assertion.
                        engineA.createIdentity()
                        engineB.createIdentity()
                        assertTrue(engineA.isRegistered(), "A has no identity after createIdentity()")
                        assertTrue(engineB.isRegistered(), "B has no identity after createIdentity()")

                        // B publishes a bundle; A fetches it (via the relay's response shape) and opens
                        // an outgoing session. openSession verifies both prekey signatures against B's
                        // identity key, so reaching hasSession()==true means PQXDH accepted the bundle.
                        val bundleB = engineB.generatePreKeys(oneTimePreKeyCount = 4)
                        assertFalse(engineA.hasSession(addressB), "A had a session before opening one")
                        engineA.openSession(addressB, bundleB.toResponse())
                        assertTrue(engineA.hasSession(addressB), "A has no session after openSession()")

                        // First A -> B: a PreKeySignalMessage carrying the handshake. It also opens B's
                        // inbound session as a side effect, so B needs no openSession of its own.
                        val first = "the first message, carrying the handshake".encodeToByteArray()
                        val ct1 = engineA.encrypt(addressB, first)
                        assertEquals(CipherTextType.PREKEY, ct1.type, "the first message must carry the handshake")
                        assertFalse(ct1.body.contentEquals(first), "ciphertext body equals the plaintext")
                        assertFalse(
                            ct1.body.containsSubsequence(first),
                            "the plaintext appears verbatim inside the ciphertext",
                        )
                        assertContentEquals(first, engineB.decrypt(addressA, ct1), "B did not recover A's first message")
                        assertTrue(engineB.hasSession(addressA), "decrypting the prekey message did not open B's session")

                        // Second A -> B, before A has heard back: still a PreKeySignalMessage (the sender
                        // repeats the handshake until it sees a reply), but a new ratchet step — so this
                        // exercises the chain beyond the single initial message.
                        val second = "a second message, still pre-reply".encodeToByteArray()
                        val ct2 = engineA.encrypt(addressB, second)
                        assertEquals(CipherTextType.PREKEY, ct2.type, "A should repeat the handshake until B replies")
                        assertContentEquals(second, engineB.decrypt(addressA, ct2), "B did not recover A's second message")

                        // B -> A reply. B is the responder and its session is fully established, so this
                        // is a plain SignalMessage, not another handshake — and it ratchets the other
                        // direction, which the two A -> B messages did not.
                        val reply = "a reply from B, ratcheting the other way".encodeToByteArray()
                        val ct3 = engineB.encrypt(addressA, reply)
                        assertEquals(CipherTextType.MESSAGE, ct3.type, "an established session must not re-handshake")
                        assertFalse(
                            ct3.body.containsSubsequence(reply),
                            "the plaintext appears verbatim inside the reply ciphertext",
                        )
                        assertContentEquals(reply, engineA.decrypt(addressB, ct3), "A did not recover B's reply")
                    }
                }
            }
        }
    }

    /**
     * The bundle a relay would serve, from the bundle a device uploads.
     *
     * The upload carries the whole one-time-prekey supply; the relay pops exactly one per request. Four
     * were generated above, so `first()` always has one to hand back.
     */
    private fun PreKeyBundleUpload.toResponse(): PreKeyBundleResponse = PreKeyBundleResponse(
        registrationId = registrationId,
        deviceId = deviceId,
        identityKey = identityKey,
        signedPreKey = signedPreKey,
        kyberPreKey = kyberPreKey,
        oneTimePreKey = oneTimePreKeys.first(),
    )

    private fun deleteDatabaseFiles() {
        // -journal/-wal/-shm siblings too: a leftover from a crashed run would make the next open a
        // file it did not create, under a key that would not match.
        context.noBackupFilesDir.listFiles()
            ?.filter { it.name.startsWith(databaseNameA) || it.name.startsWith(databaseNameB) }
            ?.forEach { it.delete() }
    }
}

/** Naive substring search, so the plaintext-in-ciphertext assertions need no library. */
private fun ByteArray.containsSubsequence(needle: ByteArray): Boolean {
    if (needle.isEmpty() || needle.size > size) return false
    outer@ for (start in 0..size - needle.size) {
        for (i in needle.indices) {
            if (this[start + i] != needle[i]) continue@outer
        }
        return true
    }
    return false
}
