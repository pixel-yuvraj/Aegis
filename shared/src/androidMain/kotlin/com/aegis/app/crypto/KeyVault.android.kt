package com.aegis.app.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.security.keystore.UserNotAuthenticatedException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * [KeyVault] over the Android Keystore.
 *
 * ## The key
 *
 * One AES-256-GCM key per slot alias, generated inside the Keystore and never extractable — this
 * process holds a handle, not key material. Two properties are set that need explaining, both of
 * which are why phase 1 raised `minSdk` to 28:
 *
 * **`setUnlockedDeviceRequired(true)`.** The key cannot be used while the screen is locked. A
 * phone seized powered-on but locked cannot have its database key unwrapped even by this app's
 * own code. The functional consequence, which is acceptable: after a reboot or a process death
 * the app cannot open the database until the device is unlocked *and* the password is entered.
 * Background polling (phase 3) is unaffected once unlocked, because the restriction applies to
 * Keystore operations and not to the unwrapped key the process already holds.
 *
 * **`setIsStrongBoxBacked(true)`, attempted then abandoned.** API 28 provides the call; it does
 * not provide the hardware. StrongBox is a per-device feature and many API 28+ devices have none,
 * so generation is retried without it and the achieved tier is reported through
 * [KeyProtectionLevel] rather than assumed. Anything that claims this app guarantees StrongBox is
 * wrong.
 *
 * No `setUserAuthenticationRequired`: the account password is the authentication factor, and
 * requiring a biometric in front of the unlock screen would add a prompt the duress path would
 * have to reproduce identically or else become distinguishable.
 *
 * ## Nonces
 *
 * `setRandomizedEncryptionRequired` is left at its default of true, so the Keystore generates the
 * GCM IV itself and refuses a caller-supplied one. That removes nonce management from this layer
 * entirely. The IV length is stored alongside the ciphertext rather than assumed to be 12.
 *
 * ## Verification status
 *
 * Not yet exercised on a device or emulator. Key generation, the StrongBox fallback, and the
 * exception mapping below are written from the platform documentation and are **unverified**
 * until the phase 1 device tests run.
 */
internal class AndroidKeystoreKeyVault : KeyVault {

    private val keyStore: KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    override fun ensureKey(alias: String): KeyProtectionLevel =
        protectionLevelOf(loadKey(alias) ?: generateKey(alias))

    override fun containsKey(alias: String): Boolean =
        try {
            keyStore.containsAlias(alias)
        } catch (_: KeyStoreException) {
            false
        }

    override fun wrap(alias: String, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val key = requireKey(alias)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad)
            val body = cipher.doFinal(plaintext)
            val iv = cipher.iv
            ByteArray(1 + iv.size + body.size).also {
                it[0] = iv.size.toByte()
                iv.copyInto(it, 1)
                body.copyInto(it, 1 + iv.size)
            }
        } catch (e: Exception) {
            throw e.asKeyVaultException("wrap failed for $alias")
        }
    }

    override fun unwrap(alias: String, sealed: ByteArray, aad: ByteArray): ByteArray? {
        val key = requireKey(alias)
        if (sealed.isEmpty()) return null
        val ivSize = sealed[0].toInt() and 0xFF
        if (ivSize == 0 || sealed.size < 1 + ivSize + TAG_SIZE) return null

        var attempts = 0
        while (true) {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(TAG_SIZE * 8, sealed, 1, ivSize),
                )
                cipher.updateAAD(aad)
                return cipher.doFinal(sealed, 1 + ivSize, sealed.size - 1 - ivSize)
            } catch (_: AEADBadTagException) {
                return null
            } catch (_: BadPaddingException) {
                // Some providers report a tag mismatch as the supertype.
                return null
            } catch (e: Exception) {
                attempts++
                if (attempts < 3 && isTransientKeystoreException(e)) {
                    try { Thread.sleep(50) } catch (_: InterruptedException) {}
                    continue
                }
                if (e is UserNotAuthenticatedException || e.message?.contains("locked", ignoreCase = true) == true) {
                    return null
                }
                throw e.asKeyVaultException("unwrap failed for $alias")
            }
        }
    }

    override fun destroyKey(alias: String) {
        try {
            keyStore.deleteEntry(alias)
        } catch (_: Exception) {
            // Must never throw. The kill switch may run more than once, or on a partially
            // provisioned install, and nothing may stop or delay it. A failure here leaves the
            // key in place, which is why the switch also deletes the local files — but note
            // honestly that in that case the wipe has not achieved its primary guarantee.
        }
    }

    /**
     * The key for [alias], distinguishing "never provisioned" from "present but unusable".
     *
     * The distinction matters at login: [KeyVaultException.Reason.KEY_MISSING] on the real slot
     * is the expected state after a kill switch, whereas an unusable key is a device problem the
     * user can act on.
     */
    private fun requireKey(alias: String): SecretKey {
        loadKey(alias)?.let { return it }
        throw if (containsKey(alias)) {
            KeyVaultException(
                "key for $alias exists but could not be loaded",
                KeyVaultException.Reason.UNAVAILABLE,
            )
        } else {
            KeyVaultException("no key for $alias", KeyVaultException.Reason.KEY_MISSING)
        }
    }

    private fun loadKey(alias: String): SecretKey? =
        try {
            keyStore.getKey(alias, null) as? SecretKey
        } catch (_: Exception) {
            // Includes UnrecoverableKeyException. Callers go through requireKey, which uses
            // containsKey to tell an absent key from one that failed to load.
            null
        }

    private fun generateKey(alias: String): SecretKey =
        try {
            generateKey(alias, strongBox = true)
        } catch (_: Throwable) {
            generateKey(alias, strongBox = false)
        }

    private fun generateKey(alias: String, strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(KEY_SIZE_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            .apply { init(spec) }
            .generateKey()
    }

    private fun isTransientKeystoreException(e: Exception): Boolean =
        e is UserNotAuthenticatedException ||
            e is KeyStoreException ||
            e.message?.contains("locked", ignoreCase = true) == true ||
            e.message?.contains("busy", ignoreCase = true) == true

    /**
     * Reports where the key actually ended up, rather than where it was asked to go.
     *
     * `KeyInfo.getSecurityLevel()` arrived in API 31 and is the only API that separates StrongBox
     * from the TEE. Below that `isInsideSecureHardware` can only say hardware or not, so an
     * API 28-30 device with StrongBox is reported as [KeyProtectionLevel.TRUSTED_ENVIRONMENT].
     * Under-reporting is the right direction for a threat model to err in.
     */
    private fun protectionLevelOf(key: SecretKey): KeyProtectionLevel {
        val info = try {
            SecretKeyFactory.getInstance(key.algorithm, PROVIDER)
                .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        } catch (_: Exception) {
            // Cannot establish that the key is hardware-backed, so do not claim that it is.
            return KeyProtectionLevel.SOFTWARE
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            securityLevelOf(info)
        } else {
            @Suppress("DEPRECATION")
            if (info.isInsideSecureHardware) {
                KeyProtectionLevel.TRUSTED_ENVIRONMENT
            } else {
                KeyProtectionLevel.SOFTWARE
            }
        }
    }

    @Suppress("NewApi") // Guarded by the SDK_INT check in protectionLevelOf.
    private fun securityLevelOf(info: KeyInfo): KeyProtectionLevel = when (info.securityLevel) {
        KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeyProtectionLevel.STRONGBOX
        KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeyProtectionLevel.TRUSTED_ENVIRONMENT
        // SECURITY_LEVEL_SOFTWARE, and the UNKNOWN values, which promise nothing.
        else -> KeyProtectionLevel.SOFTWARE
    }

    /**
     * Maps a platform exception onto a [KeyVaultException.Reason].
     *
     * The [UserNotAuthenticatedException] branch is the documented signal for an unmet
     * authentication requirement, and is the most likely way an `setUnlockedDeviceRequired` key
     * reports being used on a locked device. That specific mapping is **unverified** — it has not
     * been observed on a device — so anything unrecognised falls through to
     * [KeyVaultException.Reason.UNAVAILABLE] rather than being guessed at.
     */
    private fun Exception.asKeyVaultException(context: String): KeyVaultException = when (this) {
        is KeyVaultException -> this
        is KeyPermanentlyInvalidatedException -> KeyVaultException(
            "$context: key invalidated", KeyVaultException.Reason.KEY_INVALIDATED, this,
        )
        is UserNotAuthenticatedException -> KeyVaultException(
            "$context: device locked", KeyVaultException.Reason.DEVICE_LOCKED, this,
        )
        else -> KeyVaultException(
            "$context: $message", KeyVaultException.Reason.UNAVAILABLE, this,
        )
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val TAG_SIZE = 16
    }
}

actual fun platformKeyVault(): KeyVault = AndroidKeystoreKeyVault()
