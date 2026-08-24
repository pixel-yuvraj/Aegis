package com.aegis.app.storage

import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.JceAesGcm
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The column-level crypto, on the host JVM.
 *
 * These run for real, not against a double: [JceAesGcm] is the production Android [com.aegis.app.crypto.Aead]
 * and the JCE is part of the JDK, so AES-GCM here is the same code path a device runs. Only SQLCipher
 * and the Keystore need a device, and neither is involved in this file.
 */
class EncryptedColumnTest {

    private val aead = JceAesGcm()

    /** A fixed key, so a failure is reproducible rather than one-in-a-run. */
    private fun keyOf(byte: Byte) = ByteArray(32) { byte }

    private fun column(name: String = COLUMN, key: ByteArray = keyOf(1)) =
        EncryptedTextColumn(name, key, aead)

    @Test
    fun `round trips a value`() {
        column().use { c ->
            assertEquals(PLAINTEXT, c.decode(c.encode(PLAINTEXT)))
        }
    }

    @Test
    fun `round trips the empty string`() {
        // Not the same as absent. A nullable encrypted column stores SQL NULL for absent, and an
        // adapter that turned "" into null — or null into "" — would make "no display name" and
        // "display name deliberately blank" indistinguishable.
        column().use { c ->
            assertEquals("", c.decode(c.encode("")))
        }
    }

    @Test
    fun `round trips multi-byte text`() {
        // encodeToByteArray/decodeToString must be symmetric for text that is not ASCII, or a
        // contact name in most of the world's scripts comes back mangled.
        val value = "अजय — Ünicode ✉ 🔐"
        column().use { c ->
            assertEquals(value, c.decode(c.encode(value)))
        }
    }

    @Test
    fun `ciphertext does not contain the plaintext`() {
        column().use { c ->
            val sealed = c.encode(PLAINTEXT)
            assertFalse(
                sealed.containsSubsequence(PLAINTEXT.encodeToByteArray()),
                "plaintext bytes appear verbatim in the stored value",
            )
            // Nonce and tag, so the stored blob is meaningfully longer than the input.
            assertTrue(sealed.size > PLAINTEXT.encodeToByteArray().size)
        }
    }

    @Test
    fun `encoding the same value twice gives different ciphertext`() {
        // A deterministic encrypted column would leak equality across every row — which contact
        // sent which repeated message, which two accounts share a display name. Where equality
        // *is* needed, it is provided deliberately and separately by BlindIndex.
        column().use { c ->
            assertFalse(c.encode(PLAINTEXT).contentEquals(c.encode(PLAINTEXT)))
        }
    }

    @Test
    fun `a different key cannot decrypt`() {
        val sealed = column(key = keyOf(1)).use { it.encode(PLAINTEXT) }
        column(key = keyOf(2)).use { c ->
            assertFailsWith<ColumnDecryptionException> { c.decode(sealed) }
        }
    }

    @Test
    fun `ciphertext from another column cannot decrypt`() {
        // The AAD binds the ciphertext to its column, so a value lifted from message.body into
        // contact.displayName fails authentication instead of being silently displayed as a name.
        // Both adapters get the *same* key here, isolating the AAD as the thing doing the work —
        // in production they would also differ by DatabaseKey.columnKey, which is defence in depth
        // over this, not a substitute for it.
        val sealed = column(name = "message.body").use { it.encode(PLAINTEXT) }
        column(name = "contact.displayName").use { c ->
            assertFailsWith<ColumnDecryptionException> { c.decode(sealed) }
        }
    }

    @Test
    fun `a flipped bit anywhere in the ciphertext fails authentication`() {
        column().use { c ->
            val sealed = c.encode(PLAINTEXT)
            // Every byte, not a sampled one: nonce, body and tag all have to be covered, and a
            // test that flips only a body byte would pass even if the tag were never checked.
            for (i in sealed.indices) {
                val tampered = sealed.copyOf()
                tampered[i] = (tampered[i].toInt() xor 0x01).toByte()
                assertFailsWith<ColumnDecryptionException>("byte $i was not authenticated") {
                    c.decode(tampered)
                }
            }
        }
    }

    @Test
    fun `a truncated ciphertext fails rather than returning a prefix`() {
        column().use { c ->
            val sealed = c.encode(PLAINTEXT)
            assertFailsWith<ColumnDecryptionException> { c.decode(sealed.copyOf(sealed.size - 1)) }
            assertFailsWith<ColumnDecryptionException> { c.decode(ByteArray(0)) }
        }
    }

    @Test
    fun `using a closed adapter fails loudly instead of encrypting under zeros`() {
        // The point of the check. A wiped key is thirty-two zero bytes and AES-GCM under it works
        // perfectly well, so a use-after-close would write rows sealed under a key anyone can
        // guess and nothing would look wrong at the call site.
        val c = column()
        val sealed = c.encode(PLAINTEXT)
        c.close()
        assertFailsWith<IllegalStateException> { c.encode(PLAINTEXT) }
        assertFailsWith<IllegalStateException> { c.decode(sealed) }
        c.close() // idempotent
    }

    @Test
    fun `closing does not disturb the caller's key array`() {
        // The adapter copies what it is given, so wiping its copy must not zero a key the caller
        // is still using for another column.
        val key = keyOf(3)
        column(key = key).close()
        assertContentEquals(keyOf(3), key)
    }

    @Test
    fun `keys from a real DatabaseKey differ per column`() {
        DatabaseKey(keyOf(9)).use { dbk ->
            val body = dbk.columnKey("message.body")
            val name = dbk.columnKey("contact.displayName")
            assertFalse(body.contentEquals(name))
            // And derivation is stable: the same label must produce the same key or every existing
            // row in that column becomes unreadable.
            assertContentEquals(body, dbk.columnKey("message.body"))
        }
    }

    @Test
    fun `blind index is deterministic and key-separated`() {
        val value = "aegis:8f2c1d"
        BlindIndex(keyOf(1)).use { a ->
            assertContentEquals(a.of(value), a.of(value))
            assertEquals(BlindIndex.SIZE, a.of(value).size)
            assertFalse(a.of(value).contentEquals(a.of("aegis:8f2c1e")))
            BlindIndex(keyOf(2)).use { b ->
                assertFalse(a.of(value).contentEquals(b.of(value)))
            }
        }
    }

    @Test
    fun `blind index does not contain the indexed value`() {
        BlindIndex(keyOf(1)).use { index ->
            assertFalse(index.of(PLAINTEXT).containsSubsequence(PLAINTEXT.encodeToByteArray()))
        }
    }

    @Test
    fun `a closed blind index fails loudly`() {
        // Same reasoning as the adapter: HMAC under a zeroed key returns a plausible 32 bytes that
        // any attacker can recompute, and it would be written straight into a UNIQUE column.
        val index = BlindIndex(keyOf(1))
        index.close()
        assertFailsWith<IllegalStateException> { index.of("anything") }
    }

    @Test
    fun `message state round trips by name`() {
        for (state in MessageState.entries) {
            assertEquals(state, MessageStateAdapter.decode(MessageStateAdapter.encode(state)))
            assertEquals(state.name, MessageStateAdapter.encode(state))
        }
    }

    @Test
    fun `an unknown message state throws`() {
        // A downgrade reading a newer database must not silently report delivered messages as
        // failed; the user would act on that.
        assertFailsWith<IllegalStateException> { MessageStateAdapter.decode("TELEPORTED") }
        assertFailsWith<IllegalStateException> { MessageStateAdapter.decode("") }
        assertFailsWith<IllegalStateException> { MessageStateAdapter.decode("pending") }
    }

    @Test
    fun `column decryption exception names the column but not the value`() {
        // It ends up in logs. The column name is fine; anything derived from the row is not.
        val sealed = column(key = keyOf(1)).use { it.encode(PLAINTEXT) }
        val thrown = assertFailsWith<ColumnDecryptionException> {
            column(key = keyOf(2)).use { it.decode(sealed) }
        }
        val message = thrown.message.orEmpty()
        assertTrue(message.contains(COLUMN), "message should name the column: $message")
        assertFalse(message.contains(PLAINTEXT))
    }

    private companion object {
        const val COLUMN = "message.body"
        const val PLAINTEXT = "meet at the usual place, 19:00"
    }
}

/** Naive substring search, so a plaintext-on-disk assertion does not depend on a library. */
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
