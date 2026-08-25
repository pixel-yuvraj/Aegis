package com.aegis.app.storage

import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.HmacSha256
import com.aegis.app.crypto.useThenWipe
import com.aegis.app.crypto.wipe

/**
 * A deterministic index over a value that is stored encrypted.
 *
 * `HMAC-SHA-256(indexKey, value)`. Deterministic, so the result can carry a `UNIQUE` constraint and
 * answer an equality query — which non-deterministic AEAD cannot, since two seals of the same
 * account ID differ. See `Contact.sq` for why the schema needs both columns.
 *
 * There is no domain-separating label inside the MAC because there does not need to be: the key
 * comes from [DatabaseKey.columnKey], which is already derived per column, so two indexes in the
 * schema are keyed independently and an index value from one cannot be compared against another.
 * Putting a label in the message as well would be belt-and-braces over a correct construction, and
 * would raise the question of how the label and the value are delimited, which is a real
 * ambiguity to get wrong for no gain.
 *
 * ## What it leaks
 *
 * Equality, by construction: two rows with the same index hold the same value. That is the whole
 * point, and it is also the entire leak — the index is not invertible and reveals nothing about
 * the value's content or length.
 *
 * The one caveat worth stating: an attacker who holds the index key *and* can guess a candidate
 * value can confirm the guess offline, and account IDs are low-entropy in the sense that there is
 * a finite set of real ones. This is not a weakness of the construction, because holding the index
 * key means holding the database key, and at that point the encrypted column can simply be read.
 * The index adds no exposure that the ciphertext beside it does not already have.
 *
 * ## No truncation
 *
 * The full 32 bytes are stored. Truncating to 16 would halve the column size and raise collision
 * probability, and a collision here is not a performance problem — `contact.lookup` is `UNIQUE`,
 * so a collision would reject a real new contact as one already known, or let a lookup return the
 * wrong contact. Not a trade worth making for 16 bytes a row.
 *
 * ## No normalisation
 *
 * The value is indexed exactly as given. Deliberate: normalising here would silently disagree with
 * whatever the wire layer considers canonical, and two spellings of one account ID would then
 * produce two contacts. Canonicalisation belongs where account IDs are parsed, once, and this
 * class assumes it has already happened.
 */
internal class BlindIndex(key: ByteArray) : AutoCloseable {

    private val key: ByteArray = key.copyOf()
    private var closed = false

    /** The index for [value]. Not secret — it is what goes in the column. */
    fun of(value: String): ByteArray {
        // A wiped key is thirty-two zeros, and HMAC under it still produces a plausible-looking
        // 32-byte index — one every attacker can compute. Failing loudly is the only safe answer.
        check(!closed) { "blind index is closed" }
        return value.encodeToByteArray().useThenWipe { HmacSha256.mac(key, it) }
    }

    /**
     * The index for a value that is already bytes, such as a serialized public key.
     *
     * [value] is neither copied nor wiped: this overload exists for values that are public by nature
     * (see `KyberPreKeyBaseKey.sq`), so there is nothing to protect and the caller keeps ownership.
     *
     * Not domain-separated from [of] — a `String` whose UTF-8 encoding equalled [value] would index
     * identically. That is safe here only because a given index key belongs to exactly one column and
     * every column uses exactly one of these two overloads. Mixing both against one key would need a
     * label, with all the delimiter ambiguity the class comment above declines to take on.
     */
    fun of(value: ByteArray): ByteArray {
        check(!closed) { "blind index is closed" }
        return HmacSha256.mac(key, value)
    }

    /** Wipes the index key. Idempotent; every subsequent [of] fails. */
    override fun close() {
        closed = true
        key.wipe()
    }

    companion object {
        /** Bytes stored per indexed value. */
        const val SIZE = HmacSha256.OUTPUT_SIZE
    }
}
