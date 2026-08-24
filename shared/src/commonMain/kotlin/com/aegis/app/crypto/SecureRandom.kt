package com.aegis.app.crypto

/**
 * Cryptographically secure random bytes from the platform CSPRNG.
 *
 * A plain `expect fun` rather than an injectable interface, on purpose: there is no legitimate
 * reason for any part of this app to substitute its own randomness, and a seam here would be a
 * seam an attacker — or a careless refactor — could use to make salts and database keys
 * predictable. Tests that need determinism inject fixed byte arrays at the call site instead.
 */
expect fun secureRandomBytes(count: Int): ByteArray
