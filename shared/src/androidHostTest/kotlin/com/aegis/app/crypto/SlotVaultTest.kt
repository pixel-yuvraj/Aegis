package com.aegis.app.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The wrapping chain and the on-disk format.
 *
 * Everything here is the real implementation except the Keystore and Argon2id, which cannot load
 * on a host JVM — see `TestDoubles.kt`. The record codec, the AAD construction, the nesting order
 * and the AES-GCM layers are all exercised as written.
 *
 * `SlotResolverTest` covers the login-level invariant (that both slots are always attempted). This
 * file covers what each slot does on its own.
 */
class SlotVaultTest {

    // These mirror SlotRecordCodec's private layout. Duplicated deliberately: the tamper tests
    // have to reach specific bytes, and pinning the offsets here means a change to the format
    // breaks a test rather than silently altering what is on users' disks.
    private companion object {
        const val HEADER_SIZE = 8
        const val RECORD_SIZE = 176
        const val OFF_SLOT = 0
        const val OFF_KDF_ID = 1
        const val OFF_MEMORY_KIB = 2
        const val OFF_ITERATIONS = 6
        const val OFF_PARALLELISM = 10
        const val OFF_SALT = 16
        const val OFF_WRAPPED_LEN = 48
        const val OFF_WRAPPED = 50
    }

    private val storage = InMemorySlotVaultStorage()
    private val keyVault = FakeKeyVault()
    private val argon2id = FakeArgon2id()
    private val vault = SlotVault(storage, keyVault, argon2id, platformAead())

    private val real = "real-password".toCharArray()
    private val duress = "duress-password".toCharArray()

    private fun provision() = vault.provision(real, duress, FAST_PARAMS)

    @Test
    fun `provision creates both slots in one fixed-size file`() {
        assertFalse(vault.isProvisioned())
        provision().let { it.real.close(); it.decoy.close() }

        assertTrue(vault.isProvisioned())
        assertEquals(1, storage.writeCount, "provisioning must be a single atomic write")
        assertEquals(360, assertNotNull(storage.bytes).size)
        assertEquals(SlotRecordCodec.FILE_SIZE, assertNotNull(storage.bytes).size)
        assertTrue(keyVault.containsKey(SlotId.REAL.keystoreAlias))
        assertTrue(keyVault.containsKey(SlotId.DECOY.keystoreAlias))
    }

    @Test
    fun `provision rejects equal passwords`() {
        // Equal passwords would silently disable duress protection: the user would believe they
        // had a decoy and in fact have nothing.
        assertFailsWith<IllegalArgumentException> {
            vault.provision("same".toCharArray(), "same".toCharArray(), FAST_PARAMS)
        }
        assertFalse(vault.isProvisioned())
        assertEquals(0, storage.writeCount)
    }

    @Test
    fun `provision refuses to overwrite an existing vault`() {
        provision().let { it.real.close(); it.decoy.close() }
        // Overwriting would discard the only wrapped copy of the existing database key, which is
        // an unrecoverable loss of the user's entire message history.
        assertFailsWith<IllegalStateException> {
            vault.provision("other".toCharArray(), "another".toCharArray(), FAST_PARAMS)
        }
        assertEquals(1, storage.writeCount)
    }

    @Test
    fun `the real password opens only the real slot`() {
        provision().let { it.real.close(); it.decoy.close() }
        assertNotNull(vault.unlockSlot(SlotId.REAL, real)).databaseKey.close()
        assertNull(vault.unlockSlot(SlotId.DECOY, real))
    }

    @Test
    fun `the duress password opens only the decoy slot`() {
        provision().let { it.real.close(); it.decoy.close() }
        assertNull(
            vault.unlockSlot(SlotId.REAL, duress),
            "the duress password reached the real slot",
        )
        assertNotNull(vault.unlockSlot(SlotId.DECOY, duress)).databaseKey.close()
    }

    @Test
    fun `a wrong password opens nothing`() {
        provision().let { it.real.close(); it.decoy.close() }
        for (wrong in listOf("", "r", "real-passwor", "real-password ", "Real-password", "x")) {
            for (slot in SlotId.all) {
                assertNull(
                    vault.unlockSlot(slot, wrong.toCharArray()),
                    "\"$wrong\" opened $slot",
                )
            }
        }
    }

    @Test
    fun `each slot has its own database key`() {
        val keys = provision()
        val realKey = keys.real.sqlCipherKey()
        val decoyKey = keys.decoy.sqlCipherKey()
        assertFalse(
            constantTimeEquals(realKey, decoyKey),
            "the decoy database is encrypted under the real database's key",
        )
        keys.real.close()
        keys.decoy.close()
    }

    @Test
    fun `unlocking returns the same database key that was provisioned`() {
        val keys = provision()
        val provisioned = keys.real.sqlCipherKey()
        keys.real.close()
        keys.decoy.close()

        val reopened = assertNotNull(vault.unlockSlot(SlotId.REAL, real))
        assertContentEquals(provisioned, reopened.databaseKey.sqlCipherKey())
        reopened.databaseKey.close()
    }

    @Test
    fun `the two records are structurally identical`() {
        provision().let { it.real.close(); it.decoy.close() }
        val bytes = assertNotNull(storage.bytes)
        val realBase = HEADER_SIZE
        val decoyBase = HEADER_SIZE + RECORD_SIZE

        // Nothing but the slot code, the salt and the wrapped bytes may differ. In particular the
        // declared wrapped length must match: a difference there would say the two slots were
        // provisioned by different code paths, and the whole point is that an examiner cannot tell
        // which record is the account and which is the decoy — or that the scheme exists at all.
        assertEquals(bytes[realBase + OFF_KDF_ID], bytes[decoyBase + OFF_KDF_ID])
        assertContentEquals(
            bytes.copyOfRange(realBase + OFF_MEMORY_KIB, realBase + OFF_SALT),
            bytes.copyOfRange(decoyBase + OFF_MEMORY_KIB, decoyBase + OFF_SALT),
            "the two slots declare different KDF parameters",
        )
        assertContentEquals(
            bytes.copyOfRange(realBase + OFF_WRAPPED_LEN, realBase + OFF_WRAPPED),
            bytes.copyOfRange(decoyBase + OFF_WRAPPED_LEN, decoyBase + OFF_WRAPPED),
            "the two slots declare different wrapped-key lengths",
        )
        // And the padding beyond the wrapped key must be zero in both, not left-over memory.
        val wrappedLen = ((bytes[realBase + OFF_WRAPPED_LEN].toInt() and 0xFF) shl 8) or
            (bytes[realBase + OFF_WRAPPED_LEN + 1].toInt() and 0xFF)
        for (base in intArrayOf(realBase, decoyBase)) {
            for (i in (base + OFF_WRAPPED + wrappedLen) until (base + RECORD_SIZE)) {
                assertEquals(0, bytes[i].toInt(), "non-zero padding at offset $i")
            }
        }
    }

    @Test
    fun `no plaintext key material appears in the file`() {
        val keys = provision()
        val bytes = assertNotNull(storage.bytes)
        for (raw in listOf(keys.real.exportForWrapping(), keys.decoy.exportForWrapping())) {
            assertFalse(containsSubsequence(bytes, raw), "a raw database key is on disk")
        }
        // And neither is the password, in any encoding this file could plausibly hold.
        assertFalse(containsSubsequence(bytes, encodeUtf8(real)))
        assertFalse(containsSubsequence(bytes, encodeUtf8(duress)))
        keys.real.close()
        keys.decoy.close()
    }

    @Test
    fun `downgrading the KDF parameters is rejected`() {
        // Provisioned at the production cost, so the downgrade below is a real one. The rest of
        // this file uses FAST_PARAMS; here the numbers themselves are the subject.
        vault.provision(real, duress, Argon2Params.DEFAULT).let { it.real.close(); it.decoy.close() }

        // 64 MiB down to 1 MiB, which is still a structurally valid parameter set, so the codec
        // accepts it and the rejection has to come from the authenticated data. Without that, an
        // attacker with the file could make an offline password search ~64x cheaper.
        val tampered = assertNotNull(storage.bytes)
        writeIntBe(tampered, HEADER_SIZE + OFF_MEMORY_KIB, 1024)
        storage.write(tampered)

        val decoded = assertNotNull(
            SlotRecordCodec.decode(assertNotNull(storage.bytes)),
            "the codec rejected the file, so this is not testing the associated data",
        )
        assertEquals(1024, assertNotNull(decoded[SlotId.REAL]).params.memoryKib)
        assertNull(vault.unlockSlot(SlotId.REAL, real), "a downgraded record still opened")
    }

    @Test
    fun `substituting the decoy record for the real record is rejected`() {
        provision().let { it.real.close(); it.decoy.close() }
        // The attack: copy the decoy's record over the real one so the duress password appears to
        // be the real password, and the examiner concludes the decoy account is the whole account.
        // The slot code is patched back so the codec accepts the file, exactly as an attacker
        // would have to.
        val tampered = assertNotNull(storage.bytes)
        tampered.copyInto(
            destination = tampered,
            destinationOffset = HEADER_SIZE,
            startIndex = HEADER_SIZE + RECORD_SIZE,
            endIndex = HEADER_SIZE + 2 * RECORD_SIZE,
        )
        tampered[HEADER_SIZE + OFF_SLOT] = SlotId.REAL.code.toByte()
        storage.write(tampered)

        assertNotNull(SlotRecordCodec.decode(assertNotNull(storage.bytes)), "codec rejected it")
        assertNull(vault.unlockSlot(SlotId.REAL, duress), "the substituted record opened")
        assertNull(vault.unlockSlot(SlotId.REAL, real))
    }

    @Test
    fun `flipping any bit of a load-bearing field makes the record unopenable`() {
        provision().let { it.real.close(); it.decoy.close() }
        val original = assertNotNull(storage.bytes)

        for (offset in loadBearingOffsets(assertNotNull(storage.bytes), HEADER_SIZE)) {
            val tampered = original.copyOf()
            tampered[offset] = (tampered[offset].toInt() xor 0x01).toByte()
            storage.write(tampered)
            val opened = try {
                vault.unlockSlot(SlotId.REAL, real)
            } catch (_: KeyVaultException) {
                null // A mangled record can also present as an unusable key; both are refusals.
            }
            assertNull(opened, "a bit flip at offset $offset was accepted")
        }
    }

    @Test
    fun `bytes the format does not read are not authenticated`() {
        // Stated plainly rather than left as a surprise: the record's reserved bytes (11..15) and
        // the zero padding after the wrapped key are outside both layers' associated data, so
        // editing them changes nothing and is not detected.
        //
        // This is not a weakness in the wrapping. Those bytes are never read, so no decision
        // depends on them, and every field that does feed a decision — the slot code, the KDF id,
        // the parameters, the salt and the declared length — is authenticated and covered by the
        // test above. What it does mean is that `slots.bin` is not integrity-protected as a whole
        // *file*; it is a container of two independently authenticated records. The phase 6 threat
        // model should say that, since "the file is tamper-evident" would be too strong.
        provision().let { it.real.close(); it.decoy.close() }
        val original = assertNotNull(storage.bytes)
        val loadBearing = loadBearingOffsets(original, HEADER_SIZE).toSet()

        val ignored = (HEADER_SIZE until HEADER_SIZE + RECORD_SIZE).filter { it !in loadBearing }
        assertTrue(ignored.isNotEmpty(), "the record has no unread bytes; update this test")
        for (offset in ignored) {
            val tampered = original.copyOf()
            tampered[offset] = (tampered[offset].toInt() xor 0x01).toByte()
            storage.write(tampered)
            assertNotNull(
                vault.unlockSlot(SlotId.REAL, real),
                "offset $offset turned out to be load-bearing after all",
            ).databaseKey.close()
        }
    }

    @Test
    fun `a file this version did not write yields no vault`() {
        provision().let { it.real.close(); it.decoy.close() }
        val good = assertNotNull(storage.bytes)

        // Truncated.
        assertNull(SlotRecordCodec.decode(good.copyOfRange(0, good.size - 1)))
        // Extended.
        assertNull(SlotRecordCodec.decode(good + byteArrayOf(0)))
        // Empty.
        assertNull(SlotRecordCodec.decode(ByteArray(0)))
        // All zeros: right length, no magic.
        assertNull(SlotRecordCodec.decode(ByteArray(good.size)))
        // Wrong magic.
        assertNull(SlotRecordCodec.decode(good.copyOf().also { it[0] = 0x42 }))
        // Unknown format version, which is what a future version's file looks like.
        assertNull(SlotRecordCodec.decode(good.copyOf().also { it[4] = 99 }))
        // Unknown KDF.
        assertNull(
            SlotRecordCodec.decode(good.copyOf().also { it[HEADER_SIZE + OFF_KDF_ID] = 1 }),
        )
        // A declared wrapped length of zero, and one past the field.
        assertNull(
            SlotRecordCodec.decode(
                good.copyOf().also {
                    it[HEADER_SIZE + OFF_WRAPPED_LEN] = 0
                    it[HEADER_SIZE + OFF_WRAPPED_LEN + 1] = 0
                },
            ),
        )
        assertNull(
            SlotRecordCodec.decode(
                good.copyOf().also {
                    it[HEADER_SIZE + OFF_WRAPPED_LEN] = 0
                    it[HEADER_SIZE + OFF_WRAPPED_LEN + 1] = (
                        SlotRecordCodec.WRAPPED_KEY_FIELD_SIZE + 1
                        ).toByte()
                },
            ),
        )
    }

    @Test
    fun `changing a password preserves the database key and revokes the old password`() {
        val keys = provision()
        val before = keys.real.sqlCipherKey()
        keys.real.close()
        keys.decoy.close()

        val newPassword = "a-new-real-password".toCharArray()
        assertTrue(vault.changePassword(SlotId.REAL, real, newPassword, FAST_PARAMS))

        // The database itself is never re-encrypted — the whole point of keeping the password out
        // of the database key (D5) — so the derived SQLCipher key must be byte-identical.
        val after = assertNotNull(vault.unlockSlot(SlotId.REAL, newPassword))
        assertContentEquals(before, after.databaseKey.sqlCipherKey())
        after.databaseKey.close()

        assertNull(vault.unlockSlot(SlotId.REAL, real), "the old password still works")
        // The file stays the same size, and the decoy is untouched.
        assertEquals(SlotRecordCodec.FILE_SIZE, assertNotNull(storage.bytes).size)
        assertNotNull(vault.unlockSlot(SlotId.DECOY, duress)).databaseKey.close()
    }

    @Test
    fun `changing a password rewraps under a fresh salt`() {
        provision().let { it.real.close(); it.decoy.close() }
        val saltBefore = saltOf(SlotId.REAL)
        assertTrue(vault.changePassword(SlotId.REAL, real, "next".toCharArray(), FAST_PARAMS))
        assertFalse(
            constantTimeEquals(saltBefore, saltOf(SlotId.REAL)),
            "the salt was reused across a password change",
        )
    }

    @Test
    fun `a wrong current password changes nothing`() {
        provision().let { it.real.close(); it.decoy.close() }
        val before = assertNotNull(storage.bytes)

        assertFalse(
            vault.changePassword(SlotId.REAL, duress, "attacker".toCharArray(), FAST_PARAMS),
            "the duress password was accepted as the real slot's current password",
        )
        assertFalse(vault.changePassword(SlotId.REAL, "wrong".toCharArray(), "x".toCharArray()))

        assertEquals(1, storage.writeCount, "a failed password change wrote to the file")
        assertContentEquals(before, storage.bytes)
        assertNotNull(vault.unlockSlot(SlotId.REAL, real)).databaseKey.close()
    }

    @Test
    fun `destroying the real key leaves the decoy working and the file unchanged`() {
        provision().let { it.real.close(); it.decoy.close() }
        val before = assertNotNull(storage.bytes)

        vault.destroySlotKey(SlotId.REAL)

        // The kill switch's actual guarantee: the correct password no longer helps, because the
        // hardware key that formed the outer wrap is gone.
        assertFailsWith<KeyVaultException> { vault.unlockSlot(SlotId.REAL, real) }
        // The decoy must survive — a duress password that suddenly opens nothing is the most
        // conspicuous possible failure, at the worst possible moment.
        assertNotNull(vault.unlockSlot(SlotId.DECOY, duress)).databaseKey.close()
        // And the file is byte-identical, so it does not advertise that a wipe happened.
        assertContentEquals(before, storage.bytes)
        assertEquals(1, storage.writeCount)
    }

    @Test
    fun `an unprovisioned vault opens nothing`() {
        assertFalse(vault.isProvisioned())
        for (slot in SlotId.all) {
            assertNull(vault.unlockSlot(slot, real))
        }
        assertFalse(vault.changePassword(SlotId.REAL, real, duress))
    }

    @Test
    fun `the record codec round trips`() {
        val records = SlotId.all.associateWith { slot ->
            SlotRecord(
                slot = slot,
                params = Argon2Params(memoryKib = 65536, iterations = 3, parallelism = 4),
                salt = ByteArray(SlotRecordCodec.SALT_SIZE) { (it + slot.code).toByte() },
                wrappedKey = ByteArray(88) { (it * 3 + slot.code).toByte() },
            )
        }
        val decoded = assertNotNull(SlotRecordCodec.decode(SlotRecordCodec.encode(records)))
        assertEquals(SlotId.all.toSet(), decoded.keys)
        for (slot in SlotId.all) {
            val original = assertNotNull(records[slot])
            val round = assertNotNull(decoded[slot])
            assertEquals(original.slot, round.slot)
            assertEquals(original.params, round.params)
            assertContentEquals(original.salt, round.salt)
            assertContentEquals(original.wrappedKey, round.wrappedKey)
        }
    }

    @Test
    fun `the codec refuses to write a partial file`() {
        // A file with one record would disclose that no duress slot exists.
        assertFailsWith<IllegalArgumentException> {
            SlotRecordCodec.encode(
                mapOf(
                    SlotId.REAL to SlotRecord(
                        slot = SlotId.REAL,
                        params = Argon2Params.DEFAULT,
                        salt = ByteArray(SlotRecordCodec.SALT_SIZE),
                        wrappedKey = ByteArray(88),
                    ),
                ),
            )
        }
    }

    @Test
    fun `database subkeys are domain separated`() {
        val keys = provision()
        keys.decoy.close()
        keys.real.use { key ->
            val derived = listOf(
                key.sqlCipherKey(),
                key.columnKey("message.body"),
                key.columnKey("contact.name"),
                key.columnKey("attachment.meta"),
                key.exportForWrapping(),
            )
            for (i in derived.indices) {
                for (j in i + 1 until derived.size) {
                    assertFalse(
                        constantTimeEquals(derived[i], derived[j]),
                        "subkeys $i and $j are equal",
                    )
                }
            }
            // Deterministic: the same purpose must give the same key on every call, or a column
            // written today could not be read tomorrow.
            assertContentEquals(key.columnKey("message.body"), key.columnKey("message.body"))
        }
    }

    @Test
    fun `a closed database key cannot derive anything`() {
        val keys = provision()
        keys.decoy.close()
        keys.real.close()
        keys.real.close() // Idempotent.
        assertFailsWith<IllegalStateException> { keys.real.sqlCipherKey() }
        assertFailsWith<IllegalStateException> { keys.real.columnKey("message.body") }
        assertFailsWith<IllegalStateException> { keys.real.exportForWrapping() }
    }

    /**
     * Every byte of the record at [base] that the codec actually reads.
     *
     * Exhaustive over the fields rather than sampled at a stride, and derived from the declared
     * wrapped length rather than assumed, so it stays correct if the AEAD's overhead changes.
     */
    private fun loadBearingOffsets(bytes: ByteArray, base: Int): List<Int> {
        val wrappedLen = ((bytes[base + OFF_WRAPPED_LEN].toInt() and 0xFF) shl 8) or
            (bytes[base + OFF_WRAPPED_LEN + 1].toInt() and 0xFF)
        return buildList {
            add(base + OFF_SLOT)
            add(base + OFF_KDF_ID)
            addAll(base + OFF_MEMORY_KIB until base + OFF_MEMORY_KIB + 4) // memoryKib
            addAll(base + OFF_ITERATIONS until base + OFF_ITERATIONS + 4) // iterations
            add(base + OFF_PARALLELISM)
            addAll(base + OFF_SALT until base + OFF_SALT + SlotRecordCodec.SALT_SIZE)
            addAll(base + OFF_WRAPPED_LEN until base + OFF_WRAPPED_LEN + 2)
            addAll(base + OFF_WRAPPED until base + OFF_WRAPPED + wrappedLen)
        }
    }

    private fun saltOf(slot: SlotId): ByteArray {
        val records = assertNotNull(SlotRecordCodec.decode(assertNotNull(storage.bytes)))
        return assertNotNull(records[slot]).salt
    }

    private fun writeIntBe(out: ByteArray, offset: Int, value: Int) {
        out[offset] = (value ushr 24).toByte()
        out[offset + 1] = (value ushr 16).toByte()
        out[offset + 2] = (value ushr 8).toByte()
        out[offset + 3] = value.toByte()
    }

    private fun containsSubsequence(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (start in 0..haystack.size - needle.size) {
            for (i in needle.indices) {
                if (haystack[start + i] != needle[i]) continue@outer
            }
            return true
        }
        return false
    }
}

/**
 * Argon2id parameters for tests only.
 *
 * [FakeArgon2id] ignores the cost entirely, but these values are carried through the record and
 * the associated data, so they must be a set the codec and [Argon2Params] both accept. They are
 * deliberately not [Argon2Params.DEFAULT], so that a test asserting on parameters cannot pass by
 * accidentally matching the production default.
 */
internal val FAST_PARAMS = Argon2Params(memoryKib = 1024, iterations = 1, parallelism = 1)
