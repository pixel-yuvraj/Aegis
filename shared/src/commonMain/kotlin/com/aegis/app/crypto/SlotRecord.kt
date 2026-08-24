package com.aegis.app.crypto

/**
 * One slot's persisted state: the KDF parameters, the salt, and the doubly-wrapped database key.
 *
 * Contains no plaintext key material. The `wrappedKey` field is the output of
 * `KeyVault.wrap(alias, Aead.seal(KEK, DBK))` — see [SlotVault] for the chain — so opening it
 * needs both the password and this device's non-exportable hardware key.
 */
internal class SlotRecord(
    val slot: SlotId,
    val params: Argon2Params,
    val salt: ByteArray,
    val wrappedKey: ByteArray,
)

/**
 * Codec for `slots.bin`.
 *
 * ## Why the layout is rigid
 *
 * Every record is exactly [RECORD_SIZE] bytes and the file is always exactly [FILE_SIZE], with
 * one record per [SlotId] in declaration order, whatever the contents. Nothing about the file's
 * length, its record count, or the position of any field tells an examiner whether a duress
 * slot is configured, which slot is which, or how either was provisioned. The variable-length
 * wrapped blob sits in a fixed, zero-padded field with an explicit length, rather than the file
 * growing to fit it.
 *
 * ## What authenticates it
 *
 * There is no separate MAC over the file, because the associated data of both encryption layers
 * already covers everything that matters: the format version, the slot identity, the Argon2id
 * parameters, and the salt (see [associatedData]). Editing any of those makes the GCM tag fail.
 * Two attacks this specifically defeats:
 *
 *  - **Cost downgrade.** Rewriting m=64MiB,t=3,p=4 down to m=8KiB,t=1 would make on-device
 *    password guessing far cheaper. The parameters are authenticated, so it fails instead.
 *  - **Cross-slot substitution.** Copying the decoy record over the real one — to make the
 *    duress password appear to be the real password — fails because the slot identity is in
 *    the associated data of the record it authenticates.
 *
 * Truncation, corruption and byte-flipping all surface as a failed unwrap rather than as a
 * partially trusted record.
 */
internal object SlotRecordCodec {

    private val MAGIC = byteArrayOf(0x41, 0x47, 0x53, 0x4B) // "AGSK"

    const val FORMAT_VERSION = 1

    const val SALT_SIZE = 32

    /**
     * Fixed field width for the wrapped key.
     *
     * The real value is 88 bytes with the 12-byte GCM nonce both layers use: the hardware layer
     * wraps (12 nonce + 32 key + 16 tag), adding another 12 and 16. The field is wider than
     * that so a provider that returns a longer nonce does not force a format change, and so the
     * padding is not a tell about what the platform did.
     */
    const val WRAPPED_KEY_FIELD_SIZE = 126

    private const val HEADER_SIZE = 8
    private const val OFF_SLOT = 0
    private const val OFF_KDF_ID = 1
    private const val OFF_MEMORY_KIB = 2
    private const val OFF_ITERATIONS = 6
    private const val OFF_PARALLELISM = 10
    private const val OFF_SALT = 16
    private const val OFF_WRAPPED_LEN = OFF_SALT + SALT_SIZE
    private const val OFF_WRAPPED = OFF_WRAPPED_LEN + 2

    const val RECORD_SIZE = OFF_WRAPPED + WRAPPED_KEY_FIELD_SIZE // 176

    val FILE_SIZE = HEADER_SIZE + RECORD_SIZE * SlotId.all.size // 360

    /** Argon2id. No other KDF identifier is accepted on read. */
    private const val KDF_ID_ARGON2ID = 2

    /**
     * The associated data binding a record to its slot, its parameters and its salt.
     *
     * @param layer distinguishes the password-derived layer from the hardware layer, so a blob
     *   from one can never be verified as a blob from the other.
     */
    fun associatedData(slot: SlotId, params: Argon2Params, salt: ByteArray, layer: Int): ByteArray {
        val label = "aegis.slot".encodeToByteArray()
        val out = ByteArray(label.size + 4 + 4 + 4 + 1 + salt.size)
        var p = 0
        label.copyInto(out, p); p += label.size
        out[p++] = FORMAT_VERSION.toByte()
        out[p++] = layer.toByte()
        out[p++] = slot.code.toByte()
        out[p++] = KDF_ID_ARGON2ID.toByte()
        p = writeIntBe(out, p, params.memoryKib)
        p = writeIntBe(out, p, params.iterations)
        out[p++] = params.parallelism.toByte()
        salt.copyInto(out, p)
        return out
    }

    /** Associated data for the inner, password-derived layer. */
    const val LAYER_PASSWORD = 1

    /** Associated data for the outer, hardware-backed layer. */
    const val LAYER_HARDWARE = 2

    fun encode(records: Map<SlotId, SlotRecord>): ByteArray {
        require(records.keys.containsAll(SlotId.all)) {
            "every slot must be present; a missing record would disclose the scheme"
        }
        val out = ByteArray(FILE_SIZE)
        MAGIC.copyInto(out)
        out[4] = FORMAT_VERSION.toByte()
        out[5] = SlotId.all.size.toByte()
        // out[6..7] stay zero: reserved.

        SlotId.all.forEachIndexed { index, slot ->
            val record = requireNotNull(records[slot])
            require(record.salt.size == SALT_SIZE) { "salt must be $SALT_SIZE bytes" }
            require(record.wrappedKey.size <= WRAPPED_KEY_FIELD_SIZE) {
                "wrapped key of ${record.wrappedKey.size} bytes exceeds the " +
                    "$WRAPPED_KEY_FIELD_SIZE byte field"
            }
            val base = HEADER_SIZE + index * RECORD_SIZE
            out[base + OFF_SLOT] = slot.code.toByte()
            out[base + OFF_KDF_ID] = KDF_ID_ARGON2ID.toByte()
            writeIntBe(out, base + OFF_MEMORY_KIB, record.params.memoryKib)
            writeIntBe(out, base + OFF_ITERATIONS, record.params.iterations)
            out[base + OFF_PARALLELISM] = record.params.parallelism.toByte()
            record.salt.copyInto(out, base + OFF_SALT)
            out[base + OFF_WRAPPED_LEN] = (record.wrappedKey.size ushr 8).toByte()
            out[base + OFF_WRAPPED_LEN + 1] = record.wrappedKey.size.toByte()
            record.wrappedKey.copyInto(out, base + OFF_WRAPPED)
        }
        return out
    }

    /**
     * Parses `slots.bin`, or returns `null` if it is not a file this version wrote.
     *
     * Null covers a missing magic, an unknown format version, a wrong length and a bad slot
     * table. All are treated identically as "no usable vault", because the caller's response is
     * the same in every case and distinguishing them would only add ways to be wrong.
     */
    fun decode(bytes: ByteArray): Map<SlotId, SlotRecord>? {
        if (bytes.size != FILE_SIZE) return null
        for (i in MAGIC.indices) if (bytes[i] != MAGIC[i]) return null
        if (bytes[4].toInt() != FORMAT_VERSION) return null
        if (bytes[5].toInt() != SlotId.all.size) return null

        val records = mutableMapOf<SlotId, SlotRecord>()
        SlotId.all.forEachIndexed { index, expected ->
            val base = HEADER_SIZE + index * RECORD_SIZE
            val slot = SlotId.fromCode(bytes[base + OFF_SLOT].toInt()) ?: return null
            if (slot != expected) return null
            if (bytes[base + OFF_KDF_ID].toInt() != KDF_ID_ARGON2ID) return null

            val memoryKib = readIntBe(bytes, base + OFF_MEMORY_KIB)
            val iterations = readIntBe(bytes, base + OFF_ITERATIONS)
            val parallelism = bytes[base + OFF_PARALLELISM].toInt() and 0xFF
            val params = try {
                Argon2Params(memoryKib, iterations, parallelism)
            } catch (_: IllegalArgumentException) {
                // Parameters outside what Argon2id accepts at all. The associated data would
                // reject them anyway; failing here avoids handing the KDF a bad configuration.
                return null
            }

            val wrappedLen = ((bytes[base + OFF_WRAPPED_LEN].toInt() and 0xFF) shl 8) or
                (bytes[base + OFF_WRAPPED_LEN + 1].toInt() and 0xFF)
            if (wrappedLen !in 1..WRAPPED_KEY_FIELD_SIZE) return null

            records[slot] = SlotRecord(
                slot = slot,
                params = params,
                salt = bytes.copyOfRange(base + OFF_SALT, base + OFF_SALT + SALT_SIZE),
                wrappedKey = bytes.copyOfRange(
                    base + OFF_WRAPPED,
                    base + OFF_WRAPPED + wrappedLen,
                ),
            )
        }
        return records
    }

    private fun writeIntBe(out: ByteArray, offset: Int, value: Int): Int {
        out[offset] = (value ushr 24).toByte()
        out[offset + 1] = (value ushr 16).toByte()
        out[offset + 2] = (value ushr 8).toByte()
        out[offset + 3] = value.toByte()
        return offset + 4
    }

    private fun readIntBe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
}
