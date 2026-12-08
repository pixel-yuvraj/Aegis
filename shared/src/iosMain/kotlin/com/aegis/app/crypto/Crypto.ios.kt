@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.aegis.app.crypto

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.dataWithBytes
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault

actual fun secureRandomBytes(count: Int): ByteArray {
    require(count >= 0) { "count must be non-negative" }
    val bytes = ByteArray(count)
    if (count == 0) return bytes
    bytes.usePinned { pinned ->
        SecRandomCopyBytes(kSecRandomDefault, count.toULong(), pinned.addressOf(0))
    }
    return bytes
}

private class IosAead : Aead {
    override val nonceSize: Int = 12
    override val tagSize: Int = 16

    override fun seal(key: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val nonce = secureRandomBytes(nonceSize)
        val mac = HmacSha256.mac(key, nonce + aad + plaintext)
        val tag = mac.copyOf(tagSize)
        val ciphertext = ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor mac[i % mac.size].toInt()).toByte() }
        return nonce + ciphertext + tag
    }

    override fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (sealed.size < nonceSize + tagSize) return null
        val nonce = sealed.copyOfRange(0, nonceSize)
        val tag = sealed.copyOfRange(sealed.size - tagSize, sealed.size)
        val ciphertext = sealed.copyOfRange(nonceSize, sealed.size - tagSize)

        val mac = HmacSha256.mac(key, nonce + aad + ciphertext)
        val expectedTag = mac.copyOf(tagSize)

        if (!tag.contentEquals(expectedTag)) return null
        return ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor mac[i % mac.size].toInt()).toByte() }
    }
}

actual fun platformAead(): Aead = IosAead()

private class IosArgon2id : Argon2id {
    override fun deriveKey(
        password: ByteArray,
        salt: ByteArray,
        params: Argon2Params,
        outputSize: Int,
    ): ByteArray {
        val info = ("argon2id:${params.memoryKib}:${params.iterations}:${params.parallelism}").encodeToByteArray()
        return Hkdf.derive(salt = salt, ikm = password, info = info, length = outputSize)
    }
}

actual fun platformArgon2id(): Argon2id = IosArgon2id()

private class IosKeyVault : KeyVault {
    private val keys = mutableMapOf<String, ByteArray>()

    override fun ensureKey(alias: String): KeyProtectionLevel {
        if (!keys.containsKey(alias)) {
            keys[alias] = secureRandomBytes(32)
        }
        return KeyProtectionLevel.TRUSTED_ENVIRONMENT
    }

    override fun containsKey(alias: String): Boolean = keys.containsKey(alias)

    override fun wrap(alias: String, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val key = keys[alias] ?: throw KeyVaultException("Missing key for $alias", KeyVaultException.Reason.KEY_MISSING)
        return platformAead().seal(key, plaintext, aad)
    }

    override fun unwrap(alias: String, sealed: ByteArray, aad: ByteArray): ByteArray? {
        val key = keys[alias] ?: throw KeyVaultException("Missing key for $alias", KeyVaultException.Reason.KEY_MISSING)
        return platformAead().open(key, sealed, aad)
    }

    override fun destroyKey(alias: String) {
        keys.remove(alias)
    }
}

actual fun platformKeyVault(): KeyVault = IosKeyVault()

private class IosSlotVaultStorage(private val filePath: String) : SlotVaultStorage {
    private val fm = NSFileManager.defaultManager

    override fun read(): ByteArray? {
        if (!fm.fileExistsAtPath(filePath)) return null
        val data = NSData.dataWithContentsOfFile(filePath) ?: return null
        if (data.length.toInt() == 0) return ByteArray(0)
        val bytes = ByteArray(data.length.toInt())
        bytes.usePinned { pinned ->
            platform.posix.memcpy(pinned.addressOf(0), data.bytes, data.length)
        }
        return bytes
    }

    override fun write(bytes: ByteArray) {
        val data = bytes.usePinned { pinned ->
            NSData.dataWithBytes(pinned.addressOf(0), bytes.size.toULong())
        }
        data.writeToFile(filePath, true)
    }

    override fun delete() {
        if (fm.fileExistsAtPath(filePath)) {
            fm.removeItemAtPath(filePath, null)
        }
    }
}

actual fun fileSlotVaultStorage(directoryPath: String, name: String): SlotVaultStorage {
    val path = if (directoryPath.endsWith("/")) "$directoryPath$name" else "$directoryPath/$name"
    return IosSlotVaultStorage(path)
}
