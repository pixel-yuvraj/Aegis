package com.aegis.app.crypto

import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM over the JCE, for keys this process holds in memory.
 *
 * Used for the password-derived inner wrapping layer and, later, for the SQLDelight column
 * adapters. Keys held by the Android Keystore never come through here — those are used through
 * [AndroidKeystoreKeyVault], which cannot expose its key material at all.
 */
internal class JceAesGcm : Aead {

    override val nonceSize: Int = NONCE_SIZE

    override val tagSize: Int = TAG_SIZE

    override fun seal(key: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == KEY_SIZE) { "AES-256-GCM needs a $KEY_SIZE byte key" }
        val nonce = secureRandomBytes(NONCE_SIZE)
        val secretKey = SecretKeySpec(key, "AES")
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_SIZE * 8, nonce))
            cipher.updateAAD(aad)
            val body = cipher.doFinal(plaintext)
            return ByteArray(nonce.size + body.size).also {
                nonce.copyInto(it)
                body.copyInto(it, nonce.size)
            }
        } finally {
            // SecretKeySpec copies the key on construction, so the copy inside it has to be
            // destroyed separately from the caller's array.
            secretKey.tryDestroy()
        }
    }

    override fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
        require(key.size == KEY_SIZE) { "AES-256-GCM needs a $KEY_SIZE byte key" }
        if (sealed.size < NONCE_SIZE + TAG_SIZE) return null
        val secretKey = SecretKeySpec(key, "AES")
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey,
                GCMParameterSpec(TAG_SIZE * 8, sealed, 0, NONCE_SIZE),
            )
            cipher.updateAAD(aad)
            cipher.doFinal(sealed, NONCE_SIZE, sealed.size - NONCE_SIZE)
        } catch (_: AEADBadTagException) {
            // The documented "not authentic" path: wrong key, tampered blob, or wrong AAD.
            null
        } catch (_: javax.crypto.BadPaddingException) {
            // Some providers report a tag mismatch as the AEADBadTagException supertype.
            null
        } catch (_: javax.crypto.IllegalBlockSizeException) {
            null
        } finally {
            secretKey.tryDestroy()
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE = 32
        const val NONCE_SIZE = 12
        const val TAG_SIZE = 16
    }
}

/**
 * Best-effort destruction of a [SecretKeySpec]'s internal copy of the key.
 *
 * `SecretKeySpec.destroy()` is specified to throw `DestroyFailedException` unless the provider
 * implements it, and the AndroidOpenSSL one does not on every release. Swallowing that is honest
 * rather than lazy: there is no other way to reach the internal array, so on those releases the
 * copy stays until it is collected. Recorded here so nobody reads the `finally` block above as a
 * guarantee that it is gone.
 */
private fun SecretKeySpec.tryDestroy() {
    try {
        destroy()
    } catch (_: Exception) {
        // Not destroyable on this platform release. See above.
    }
}

actual fun platformAead(): Aead = JceAesGcm()
