package com.aegis.app.crypto

/**
 * `java.security.SecureRandom` with no seeding of our own.
 *
 * On Android this is backed by the AndroidOpenSSL provider reading the kernel CSPRNG. Nothing
 * here calls `setSeed`: supplying application seed material to this implementation supplements
 * rather than replaces the system entropy, so it cannot help, and code that appears to seed a
 * CSPRNG invites the reader to assume the seed matters.
 */
actual fun secureRandomBytes(count: Int): ByteArray {
    require(count > 0) { "count must be positive" }
    return ByteArray(count).also { java.security.SecureRandom().nextBytes(it) }
}
