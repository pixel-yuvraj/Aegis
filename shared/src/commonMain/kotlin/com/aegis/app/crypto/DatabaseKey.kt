package com.aegis.app.crypto

/**
 * An unwrapped database key, and the only route to the subkeys derived from it.
 *
 * ## Why this is a class and not a `ByteArray`
 *
 * The raw 32 bytes are private and never handed out. Callers ask for the subkey they need for a
 * specific job, and get a fresh array they own and must wipe. That gives three properties worth
 * the wrapper:
 *
 *  - **Domain separation is not optional.** SQLCipher and each encrypted column get keys that
 *    are computationally unrelated, so a weakness in one cryptosystem does not implicate the
 *    others. The plan's phrasing has the database key feeding SQLCipher directly; deriving it
 *    instead costs one HKDF call and removes that coupling.
 *  - **Lifetime is explicit.** [close] wipes the key, and use after that fails loudly instead
 *    of quietly encrypting under zeros.
 *  - **There is one place to audit** for how long the key lives, rather than every call site
 *    that happens to hold a `ByteArray`.
 */
class DatabaseKey internal constructor(key: ByteArray) : AutoCloseable {

    init {
        require(key.size == SIZE) { "database key must be $SIZE bytes" }
    }

    private val key: ByteArray = key.copyOf()
    private var closed = false

    /**
     * The SQLCipher passphrase for this database. Android only; iOS has no SQLCipher (D3).
     *
     * The caller owns the returned array and must wipe it once the driver has been opened.
     */
    fun sqlCipherKey(): ByteArray = subKey("sqlcipher", 32)

    /**
     * The AEAD key for one encrypted column, e.g. `message.body`.
     *
     * Per-column rather than per-database so that the GCM nonce budget is spent per column
     * instead of shared across every encrypted value in the schema, and so that a nonce-reuse
     * mistake in one adapter cannot affect another.
     */
    fun columnKey(column: String): ByteArray = subKey("column:$column", 32)

    /**
     * The AES-GCM key used to encrypt the user's contact list before syncing it to the server.
     * Derived locally to ensure the server never possesses the key to decrypt the contacts.
     */
    fun contactSyncKey(): ByteArray = subKey("contact_sync", 32)

    private fun subKey(purpose: String, size: Int): ByteArray {
        check(!closed) { "database key already closed" }
        return Hkdf.derive(
            salt = HKDF_SALT,
            ikm = key,
            info = "aegis.dbk.v1/$purpose".encodeToByteArray(),
            length = size,
        )
    }

    /** Wipes the key. Idempotent; every subsequent [subKey] call fails. */
    override fun close() {
        closed = true
        key.wipe()
    }

    /**
     * A copy of the raw key, for the wrapping path only.
     *
     * The single place the raw bytes leave this object, and it exists because [SlotVault] has to
     * encrypt them to put them on disk. Nothing else may call it; storage and protocol code use
     * [sqlCipherKey] and [columnKey] so they never hold the root of the hierarchy. The caller
     * owns the copy and must wipe it.
     */
    internal fun exportForWrapping(): ByteArray {
        check(!closed) { "database key already closed" }
        return key.copyOf()
    }

    companion object {
        const val SIZE = 32

        /**
         * Derives a deterministic contact sync key from the user's usernameHash and password.
         * Identical across all devices logged into by the same account.
         */
        fun deriveContactSyncKey(usernameHash: String, password: CharArray): ByteArray {
            val authBytes = com.aegis.app.net.PasswordAuthenticator.derive(usernameHash, password)
            return try {
                Hkdf.derive(
                    salt = "aegis.contact_sync.hkdf.v1".encodeToByteArray(),
                    ikm = authBytes,
                    info = "aegis.contact_sync.key.v1".encodeToByteArray(),
                    length = 32,
                )
            } finally {
                authBytes.fill(0)
            }
        }

        /**
         * A fixed, non-secret HKDF salt.
         *
         * RFC 5869 allows an empty salt when the input keying material is already uniformly
         * random, which a CSPRNG-generated database key is. A constant application label is used
         * anyway: it separates this key schedule from any other that might later derive from the
         * same input, and it costs nothing.
         */
        private val HKDF_SALT = "aegis.dbk.hkdf.v1".encodeToByteArray()

        /** A fresh random database key. Created once per slot, at registration. */
        internal fun generate(): DatabaseKey =
            secureRandomBytes(SIZE).useThenWipe { DatabaseKey(it) }
    }
}
