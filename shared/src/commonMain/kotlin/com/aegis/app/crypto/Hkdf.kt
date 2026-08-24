package com.aegis.app.crypto

/**
 * HKDF-SHA-256, per RFC 5869.
 *
 * Used for one job: turning the single 32-byte database key into the several independent
 * subkeys that storage needs — the SQLCipher passphrase and one AEAD key per encrypted
 * column — so that no two cryptosystems ever share key material. Reusing one key across
 * SQLCipher and the column AEADs would mean a weakness in either implicates the other.
 *
 * Verified against the RFC 5869 test vectors in `androidHostTest`.
 */
internal object Hkdf {

    /** RFC 5869 section 2.2. */
    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray = HmacSha256.mac(salt, ikm)

    /**
     * RFC 5869 section 2.3.
     *
     * @param length at most 255 * 32 bytes, the construction's ceiling.
     */
    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..(255 * HmacSha256.OUTPUT_SIZE)) {
            "HKDF output length $length out of range"
        }
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var produced = 0
        var counter = 1
        while (produced < length) {
            val input = ByteArray(previous.size + info.size + 1)
            previous.copyInto(input)
            info.copyInto(input, previous.size)
            input[input.size - 1] = counter.toByte()

            val block = HmacSha256.mac(prk, input)
            input.wipe()
            previous.wipe()

            val take = minOf(block.size, length - produced)
            block.copyInto(out, produced, 0, take)
            produced += take
            previous = block
            counter++
        }
        previous.wipe()
        return out
    }

    /** Extract-then-expand in one call, wiping the intermediate pseudorandom key. */
    fun derive(salt: ByteArray, ikm: ByteArray, info: ByteArray, length: Int): ByteArray =
        extract(salt, ikm).useThenWipe { prk -> expand(prk, info, length) }
}
