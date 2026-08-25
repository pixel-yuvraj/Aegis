package com.aegis.app.storage

import app.cash.sqldelight.ColumnAdapter
import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.useThenWipe
import com.aegis.app.crypto.wipe

/**
 * A sensitive column would not decrypt.
 *
 * Thrown, not returned as null, and that is the opposite of what [Aead.open] does for slot
 * resolution. The reasoning differs because the threat differs. At login, a failed unwrap is an
 * *expected* outcome — a wrong password — and throwing would leak, through the cost of filling a
 * stack trace, which slot a password belongs to. Here a failed decrypt is never expected: the key
 * is already correct by the time any query runs, so the only causes are file corruption or
 * tampering. Both must stop the read loudly rather than surface as a blank message body that a
 * user could mistake for real data.
 *
 * The message names the column, which is a schema constant, and never the value or the ciphertext.
 */
class ColumnDecryptionException internal constructor(column: String) :
    IllegalStateException("column '$column' failed authentication")

/**
 * A SQLDelight adapter that stores a [String] column as an AEAD-sealed `BLOB`.
 *
 * This is the layer that protects sensitive columns on **both** platforms (decision D3). Android
 * also runs the whole file through SQLCipher, but iOS has no SQLCipher, so this adapter — not
 * whole-file encryption — is what stands between an imaged iOS device and the user's messages.
 *
 * ## What the associated data does and does not cover
 *
 * The AAD is a fixed label naming the format version and the column, so a ciphertext from
 * `contact.displayName` cannot be replayed into `message.body`. It cannot bind the ciphertext to
 * its *row*: [ColumnAdapter.decode] receives only the database value, never the primary key, so
 * there is nothing row-specific to authenticate. An attacker with write access to the raw file
 * could therefore move a sealed value from one row of a column to another row of the same column
 * and it would decrypt. On Android, SQLCipher HMACs each page along with its page number, which
 * makes that rewrite detectable; on iOS nothing does. Named in the phase 6 threat model, not
 * papered over here.
 *
 * ## The plaintext becomes a String
 *
 * [decode] has to return a `String`, and a `String` is immutable and cannot be wiped. The decrypted
 * `ByteArray` is wiped immediately, so this class adds no *extra* lifetime, but a decrypted message
 * body does live on the heap until the collector reclaims it. Anything that must be wipeable —
 * passwords, key material — is a `ByteArray` or `CharArray` end to end and never goes through here.
 */
internal class EncryptedTextColumn(
    private val column: String,
    key: ByteArray,
    private val aead: Aead,
) : ColumnAdapter<String, ByteArray>, AutoCloseable {

    private val key: ByteArray = key.copyOf()
    private var closed = false

    /**
     * Versioned so a future format change is a new label rather than a silent reinterpretation of
     * existing rows: bumping `v1` makes every old ciphertext fail authentication, which is a
     * migration to write, not a bug to discover.
     */
    private val aad: ByteArray = "$AAD_PREFIX$column".encodeToByteArray()

    override fun decode(databaseValue: ByteArray): String {
        check(!closed) { "column '$column' adapter is closed" }
        val plaintext = aead.open(key, databaseValue, aad)
            ?: throw ColumnDecryptionException(column)
        return plaintext.useThenWipe { it.decodeToString() }
    }

    override fun encode(value: String): ByteArray {
        // Not merely hygiene. A wiped key is thirty-two zero bytes, and AES-GCM under a key of
        // zeros encrypts perfectly happily — so without this check, a use-after-close would write
        // rows sealed under a key any attacker can guess, and nothing would look wrong.
        check(!closed) { "column '$column' adapter is closed" }
        return value.encodeToByteArray().useThenWipe { aead.seal(key, it, aad) }
    }

    /** Wipes the column key. Idempotent; every subsequent [encode] or [decode] fails. */
    override fun close() {
        closed = true
        key.wipe()
    }

    private companion object {
        const val AAD_PREFIX = "aegis.col.v1/"
    }
}

/**
 * A SQLDelight adapter that stores a [ProtocolRecord] column as an AEAD-sealed `BLOB`.
 *
 * The binary sibling of [EncryptedTextColumn], for the `protocol/` tables: libsignal records
 * (identity key pairs, prekeys, `SessionRecord`s) serialize to bytes, not text, and putting them
 * through a `String` round trip would corrupt them. Everything [EncryptedTextColumn] documents about
 * the AAD applies unchanged — **including the same AAD prefix and format version**, deliberately, so
 * the two adapters share one column-label namespace and a `message.body` ciphertext still cannot be
 * replayed into `protocolSession.record` or vice versa. Column labels are a storage format: renaming
 * one makes existing rows fail authentication.
 *
 * ## The one difference that matters: decode cannot wipe
 *
 * [EncryptedTextColumn.decode] wipes the decrypted array because it copies out of it into a `String`.
 * Here the decrypted array *is* the return value, so wiping it would hand back zeros. That moves the
 * responsibility to the caller, and the values in question are private keys and ratchet state — the
 * most sensitive plaintext in the app.
 *
 * So every read path in `protocol/` must wipe [ProtocolRecord.bytes] once libsignal has parsed it,
 * typically via `useThenWipe`. libsignal's record constructors copy what they need, so wiping
 * immediately after construction is safe. This is a convention the type system does not enforce; it
 * is checked by review and by the "no plaintext outlives the read" tests, and it is the reason
 * [ProtocolRecord] exists as a named type rather than a bare `ByteArray` that would be easy to leak
 * without noticing.
 */
internal class EncryptedBlobColumn(
    private val column: String,
    key: ByteArray,
    private val aead: Aead,
) : ColumnAdapter<ProtocolRecord, ByteArray>, AutoCloseable {

    private val key: ByteArray = key.copyOf()
    private var closed = false

    /** Same prefix and version as [EncryptedTextColumn]; see the note on the class. */
    private val aad: ByteArray = "$AAD_PREFIX$column".encodeToByteArray()

    override fun decode(databaseValue: ByteArray): ProtocolRecord {
        check(!closed) { "column '$column' adapter is closed" }
        val plaintext = aead.open(key, databaseValue, aad)
            ?: throw ColumnDecryptionException(column)
        return ProtocolRecord(plaintext)
    }

    /**
     * Does **not** wipe [value]. The caller owns the plaintext — it usually came from libsignal's
     * `serialize()` and the caller is mid-way through a store operation that may still need it — so
     * wiping here would be a surprise mutation of someone else's array.
     */
    override fun encode(value: ProtocolRecord): ByteArray {
        // See EncryptedTextColumn.encode: a wiped key is thirty-two zeros, and AES-GCM under it
        // still produces valid-looking ciphertext, so a use-after-close would silently write
        // records anyone can open.
        check(!closed) { "column '$column' adapter is closed" }
        return aead.seal(key, value.bytes, aad)
    }

    /** Wipes the column key. Idempotent; every subsequent [encode] or [decode] fails. */
    override fun close() {
        closed = true
        key.wipe()
    }

    private companion object {
        const val AAD_PREFIX = "aegis.col.v1/"
    }
}
