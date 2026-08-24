package com.aegis.app.crypto

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Coverage for the primitives written by hand in `commonMain`.
 *
 * These exist because those implementations are ours. An `expect`/`actual` over `MessageDigest`
 * would inherit the platform's own conformance testing; a hand-written SHA-256 under HKDF is only
 * as trustworthy as what it is checked against, and every storage subkey depends on it.
 *
 * Two kinds of check, deliberately:
 *
 *  - **Published vectors**, transcribed from the standards, which catch a structurally wrong
 *    implementation.
 *  - **Differential tests against the JDK**, which catch the length-dependent and boundary bugs
 *    that a handful of fixed vectors walk straight past. The JDK's SHA-256 and HMAC are entirely
 *    separate implementations, so agreement across a few hundred input lengths is worth more than
 *    any number of vectors that happen to be memorable.
 */
class PrimitiveVectorTest {

    // FIPS 180-4, Appendix B.
    @Test
    fun `sha256 matches FIPS 180-4 vectors`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            hex(Sha256.digest(ByteArray(0))),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hex(Sha256.digest("abc".encodeToByteArray())),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            hex(
                Sha256.digest(
                    "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"
                        .encodeToByteArray(),
                ),
            ),
        )
    }

    /**
     * Every input length from 0 to 200 bytes, against the JDK.
     *
     * This is the test that actually pins the padding logic. It crosses the single-block boundary
     * at 55/56 bytes — where the length field no longer fits and a second block is forced — the
     * exact block size at 64, and the same boundaries again one and two blocks up. An off-by-one
     * in the padded-length arithmetic or in the big-endian bit count cannot survive it.
     */
    @Test
    fun `sha256 agrees with the JDK at every length across the padding boundaries`() {
        val jdk = MessageDigest.getInstance("SHA-256")
        for (length in 0..200) {
            val input = ByteArray(length) { (it * 31 + 7).toByte() }
            assertContentEquals(
                jdk.digest(input),
                Sha256.digest(input),
                "SHA-256 mismatch at length $length",
            )
        }
    }

    // RFC 4231, section 4.
    @Test
    fun `hmac sha256 matches RFC 4231 vectors`() {
        // Case 1: 20-byte key of 0x0b, data "Hi There".
        assertEquals(
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7",
            hex(HmacSha256.mac(ByteArray(20) { 0x0b }, "Hi There".encodeToByteArray())),
        )
        // Case 2: key "Jefe", data "what do ya want for nothing?".
        assertEquals(
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            hex(
                HmacSha256.mac(
                    "Jefe".encodeToByteArray(),
                    "what do ya want for nothing?".encodeToByteArray(),
                ),
            ),
        )
        // Case 3: 20-byte key of 0xaa, 50 bytes of 0xdd.
        assertEquals(
            "773ea91e36800e46854db8ebd09181a72959098b3ef8c122d9635514ced565fe",
            hex(HmacSha256.mac(ByteArray(20) { 0xaa.toByte() }, ByteArray(50) { 0xdd.toByte() })),
        )
    }

    /**
     * HMAC against the JDK across key lengths that cross the block size.
     *
     * A key longer than 64 bytes is replaced by its digest and a shorter one is zero-padded, which
     * is the branch a fixed-key vector never exercises.
     */
    @Test
    fun `hmac sha256 agrees with the JDK across the key-length boundary`() {
        val message = "the message under authentication".encodeToByteArray()
        for (keyLength in intArrayOf(1, 16, 32, 63, 64, 65, 96, 131, 200)) {
            val key = ByteArray(keyLength) { (it * 17 + 3).toByte() }
            val jdk = Mac.getInstance("HmacSHA256").apply {
                init(SecretKeySpec(key, "HmacSHA256"))
            }
            assertContentEquals(
                jdk.doFinal(message),
                HmacSha256.mac(key, message),
                "HMAC mismatch at key length $keyLength",
            )
        }
    }

    // RFC 5869, Appendix A, test case 1.
    @Test
    fun `hkdf matches RFC 5869 test case 1`() {
        val prk = Hkdf.extract(
            salt = unhex("000102030405060708090a0b0c"),
            ikm = ByteArray(22) { 0x0b },
        )
        assertEquals(
            "077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5",
            hex(prk),
        )
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a" +
                "2d2d0a90cf1a5a4c5db02d56ecc4c5bf" +
                "34007208d5b887185865",
            hex(Hkdf.expand(prk, unhex("f0f1f2f3f4f5f6f7f8f9"), 42)),
        )
    }

    /** RFC 5869 test case 3: empty salt and empty info, the degenerate path. */
    @Test
    fun `hkdf matches RFC 5869 test case 3`() {
        val prk = Hkdf.extract(salt = ByteArray(0), ikm = ByteArray(22) { 0x0b })
        assertEquals(
            "19ef24a32c717b167f33a91d6f648bdf96596776afdb6377ac434c1c293ccb04",
            hex(prk),
        )
        assertEquals(
            "8da4e775a563c18f715f802a063c5a31" +
                "b8a11f5c5ee1879ec3454e5f3c738d2d" +
                "9d201395faa4b61a96c8",
            hex(Hkdf.expand(prk, ByteArray(0), 42)),
        )
    }

    /**
     * The chaining in [Hkdf.expand]: a shorter expansion must be a prefix of a longer one.
     *
     * If T(n-1) were dropped from the input to T(n), or the counter byte misplaced, the first
     * block would still be right and only later blocks would diverge — which is what this catches
     * and a 42-byte vector does not.
     */
    @Test
    fun `hkdf expansion is a prefix of a longer expansion`() {
        val prk = Hkdf.extract(unhex("000102030405060708090a0b0c"), ByteArray(22) { 0x0b })
        val info = unhex("f0f1f2f3f4f5f6f7f8f9")
        val short = Hkdf.expand(prk, info, 42)
        val long = Hkdf.expand(prk, info, 200)
        assertContentEquals(short, long.copyOfRange(0, 42))
        for (length in 1..64) {
            assertContentEquals(
                Hkdf.expand(prk, info, length),
                long.copyOfRange(0, length),
                "expansion of $length bytes is not a prefix",
            )
        }
    }

    @Test
    fun `utf8 encoder agrees with the platform encoder`() {
        val samples = listOf(
            "",
            "password",
            "pässwörd",
            "пароль",
            // Every boundary in the encoding table: the last 1, 2 and 3 byte code points and the
            // first of each following form. Built from code points rather than literals so the
            // intent survives any re-encoding of this file.
            String(charArrayOf(Char(0x01), Char(0x7F), Char(0x80), Char(0x7FF))),
            String(charArrayOf(Char(0x800), Char(0xFFFF), Char(0x2028))),
            // U+1F511, as the surrogate pair a CharArray must hold it as.
            "key" + String(charArrayOf(Char(0xD83D), Char(0xDD11))) + "here",
            // U+10000, the first code point above the BMP.
            String(charArrayOf(Char(0xD800), Char(0xDC00))),
        )
        for (sample in samples) {
            assertContentEquals(
                sample.encodeToByteArray(),
                encodeUtf8(sample.toCharArray()),
                "mismatch for code points ${sample.map { it.code }}",
            )
        }
    }

    @Test
    fun `utf8 encoder substitutes unpaired surrogates instead of failing`() {
        // A password field can contain a lone surrogate — pasted from somewhere, or produced by a
        // keyboard. Refusing it would lock a user out of their own account, so it has to encode to
        // something deterministic. U+FFFD, per the KDoc. Note this deliberately differs from the
        // JVM encoder, which substitutes '?', so it is asserted directly rather than differentially.
        assertContentEquals(
            unhex("61efbfbd62"),
            encodeUtf8(charArrayOf('a', Char(0xD800), 'b')),
        )
        // A high surrogate at the very end of the input, where the lookahead would run off.
        assertContentEquals(
            unhex("61efbfbd"),
            encodeUtf8(charArrayOf('a', Char(0xDBFF))),
        )
        // A low surrogate with nothing before it.
        assertContentEquals(
            unhex("efbfbd61"),
            encodeUtf8(charArrayOf(Char(0xDC00), 'a')),
        )
    }

    @Test
    fun `constant time equals agrees with structural equality`() {
        assertTrue(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertTrue(!constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertTrue(!constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2)))
        assertTrue(constantTimeEquals(ByteArray(0), ByteArray(0)))
        // The sign-extension trap: 0x00 and 0x80 differ, and so do 0x7F and 0xFF.
        assertTrue(!constantTimeEquals(byteArrayOf(0), byteArrayOf(0x80.toByte())))
        assertTrue(!constantTimeEquals(byteArrayOf(0x7F), byteArrayOf(0xFF.toByte())))
        assertTrue(constantTimeEquals("abc".toCharArray(), "abc".toCharArray()))
        assertTrue(!constantTimeEquals("abc".toCharArray(), "abd".toCharArray()))
    }

    @Test
    fun `wipe clears the array`() {
        val secret = byteArrayOf(1, 2, 3, 4)
        secret.wipe()
        assertContentEquals(ByteArray(4), secret)
    }

    @Test
    fun `useThenWipe clears even when the block throws`() {
        val secret = byteArrayOf(1, 2, 3, 4)
        val thrown = runCatching { secret.useThenWipe { error("boom") } }
        assertTrue(thrown.isFailure)
        assertContentEquals(ByteArray(4), secret)
    }

    @Test
    fun `aes gcm round trips and rejects every kind of tampering`() {
        val aead = JceAesGcm()
        val key = secureRandomBytes(32)
        val plaintext = "the quick brown fox".encodeToByteArray()
        val aad = "context".encodeToByteArray()

        val sealed = aead.seal(key, plaintext, aad)
        assertContentEquals(plaintext, aead.open(key, sealed, aad))

        // Wrong associated data. This is what binds a slot record to its slot and its parameters,
        // so it has to fail as hard as a wrong key does.
        assertNull(aead.open(key, sealed, "other".encodeToByteArray()))
        assertNull(aead.open(key, sealed, ByteArray(0)))
        // Wrong key.
        assertNull(aead.open(secureRandomBytes(32), sealed, aad))
        // A flipped bit in the tag, in the ciphertext, and in the nonce.
        for (index in intArrayOf(0, aead.nonceSize, sealed.size - 1)) {
            val tampered = sealed.copyOf()
            tampered[index] = (tampered[index].toInt() xor 1).toByte()
            assertNull(aead.open(key, tampered, aad), "accepted a flipped bit at $index")
        }
        // Truncation, and a blob too short to contain a nonce and tag at all.
        assertNull(aead.open(key, sealed.copyOfRange(0, sealed.size - 1), aad))
        assertNull(aead.open(key, ByteArray(0), aad))
        assertNull(aead.open(key, ByteArray(aead.nonceSize), aad))
    }

    @Test
    fun `aes gcm never reuses a nonce`() {
        // GCM fails catastrophically on nonce reuse under one key — it leaks the authentication
        // subkey, not merely the plaintext. Sealing the same message repeatedly under one key is
        // exactly what the wrapping path does on every password change.
        val aead = JceAesGcm()
        val key = secureRandomBytes(32)
        val nonces = (1..512).map {
            aead.seal(key, "same".encodeToByteArray(), ByteArray(0))
                .copyOfRange(0, aead.nonceSize)
                .toList()
        }
        assertEquals(nonces.size, nonces.distinct().size, "a GCM nonce repeated")
    }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun unhex(value: String): ByteArray =
        ByteArray(value.length / 2) {
            value.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }
}
