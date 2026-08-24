package com.aegis.app.crypto

/**
 * HMAC-SHA-256, per RFC 2104.
 *
 * Verified against the RFC 4231 test vectors in `androidHostTest`.
 */
internal object HmacSha256 {

    const val OUTPUT_SIZE = Sha256.DIGEST_SIZE

    fun mac(key: ByteArray, message: ByteArray): ByteArray {
        // A key longer than the block size is replaced by its digest; a shorter one is
        // zero-padded. RFC 2104 section 2.
        val block = ByteArray(Sha256.BLOCK_SIZE)
        if (key.size > Sha256.BLOCK_SIZE) {
            Sha256.digest(key).useThenWipe { it.copyInto(block) }
        } else {
            key.copyInto(block)
        }

        val inner = ByteArray(Sha256.BLOCK_SIZE + message.size)
        val outer = ByteArray(Sha256.BLOCK_SIZE + Sha256.DIGEST_SIZE)
        try {
            for (i in 0 until Sha256.BLOCK_SIZE) {
                inner[i] = (block[i].toInt() xor 0x36).toByte()
                outer[i] = (block[i].toInt() xor 0x5C).toByte()
            }
            message.copyInto(inner, Sha256.BLOCK_SIZE)
            Sha256.digest(inner).useThenWipe { it.copyInto(outer, Sha256.BLOCK_SIZE) }
            return Sha256.digest(outer)
        } finally {
            // All three buffers are keyed. Leaving any of them holding key ^ ipad would give
            // an attacker with a heap dump everything needed to forge tags.
            block.wipe()
            inner.wipe()
            outer.wipe()
        }
    }
}
