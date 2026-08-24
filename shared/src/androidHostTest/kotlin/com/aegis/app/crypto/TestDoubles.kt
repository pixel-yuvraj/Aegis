package com.aegis.app.crypto

/**
 * Test doubles for the two boundaries a host JVM cannot cross.
 *
 * Everything else under test is the real implementation: [JceAesGcm] runs on the host because the
 * JCE is part of the JDK, and SHA-256, HMAC, HKDF, the record codec and the wrapping chain are all
 * pure common code. Only the Android Keystore and argon2kt's native library are substituted.
 *
 * These are test doubles and nothing else. They are not fallbacks, they are not registered
 * anywhere, and no production code path can reach them — a "software fallback" for either of these
 * boundaries would silently downgrade the whole hierarchy, which is the failure mode the
 * [KeyProtectionLevel.SOFTWARE] reporting exists to make visible.
 */

/**
 * A key vault backed by an in-memory map, with [Aead] standing in for the hardware.
 *
 * Reproduces the two behaviours the resolver depends on: `unwrap` returns null for a bad tag and
 * throws [KeyVaultException] for a missing key, so a destroyed alias behaves as it would after a
 * kill switch.
 */
internal class FakeKeyVault(
    private val aead: Aead = JceAesGcm(),
    var protectionLevel: KeyProtectionLevel = KeyProtectionLevel.STRONGBOX,
) : KeyVault {

    private val keys = mutableMapOf<String, ByteArray>()

    /** Counts operations, so a test can assert that both slots were really touched. */
    val unwrapCalls = mutableListOf<String>()

    override fun ensureKey(alias: String): KeyProtectionLevel {
        keys.getOrPut(alias) { secureRandomBytes(32) }
        return protectionLevel
    }

    override fun containsKey(alias: String): Boolean = keys.containsKey(alias)

    override fun wrap(alias: String, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val key = keys[alias] ?: throw KeyVaultException(
            "no key for $alias", KeyVaultException.Reason.KEY_MISSING,
        )
        return aead.seal(key, plaintext, aad)
    }

    override fun unwrap(alias: String, sealed: ByteArray, aad: ByteArray): ByteArray? {
        unwrapCalls += alias
        val key = keys[alias] ?: throw KeyVaultException(
            "no key for $alias", KeyVaultException.Reason.KEY_MISSING,
        )
        return aead.open(key, sealed, aad)
    }

    override fun destroyKey(alias: String) {
        keys.remove(alias)?.wipe()
    }
}

/**
 * A stand-in for Argon2id that is *not* a password hash.
 *
 * HKDF over the password and salt: deterministic, salt-separated, parameter-separated, and fast,
 * which is everything the tests need from it and nothing a real KDF must additionally provide. It
 * has no memory or time cost whatsoever, so it must never leave test code. The real Argon2id is
 * covered by device tests, where the `.so` loads.
 */
internal class FakeArgon2id : Argon2id {

    /** Records each derivation, so a test can count how many a login performed. */
    val derivations = mutableListOf<Argon2Params>()

    override fun deriveKey(
        password: ByteArray,
        salt: ByteArray,
        params: Argon2Params,
        outputSize: Int,
    ): ByteArray {
        derivations += params
        val info = "fake-argon2id/${params.memoryKib}/${params.iterations}/${params.parallelism}"
        return Hkdf.derive(salt, password, info.encodeToByteArray(), outputSize)
    }
}

/** In-memory [SlotVaultStorage], so codec and vault tests need no file system. */
internal class InMemorySlotVaultStorage : SlotVaultStorage {

    var bytes: ByteArray? = null
        private set

    var writeCount = 0
        private set

    override fun read(): ByteArray? = bytes?.copyOf()

    override fun write(bytes: ByteArray) {
        this.bytes = bytes.copyOf()
        writeCount++
    }

    override fun delete() {
        bytes = null
    }
}
