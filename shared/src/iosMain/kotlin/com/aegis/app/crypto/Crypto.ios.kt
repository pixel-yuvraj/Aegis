package com.aegis.app.crypto

/**
 * iOS actuals for the key hierarchy, deferred to phase 4 per decision D1.
 *
 * These are not partial implementations to be finished off — each one needs a route chosen with
 * real information in hand, and phase 4 is where that happens:
 *
 *  - [secureRandomBytes] → `SecRandomCopyBytes`. The only one of the four with an obvious answer.
 *  - [platformAead] → CryptoKit's `AES.GCM` through a Swift adapter, or CommonCrypto via
 *    cinterop.
 *  - [platformArgon2id] → no Kotlin/Native klib exists. Either libsodium through CocoaPods or a
 *    pure-Kotlin Argon2id validated against the RFC 9106 vectors.
 *  - [platformKeyVault] → Keychain with `kSecAttrTokenIDSecureEnclave`. The Secure Enclave only
 *    holds P-256 keys, not AES keys, so the wrapping construction differs from Android's and is
 *    not a line-for-line port: it needs ECIES-style wrapping rather than a symmetric wrap.
 *  - [fileSlotVaultStorage] → `NSFileManager`, with the same atomic-rename discipline.
 *
 * Until then the iOS target compiles but cannot run an account. That is the accepted cost of D1.
 * Everything above this boundary — the record format, the wrapping chain, HKDF, SHA-256, and slot
 * resolution — is already shared and will not need an iOS variant.
 */

private const val DEFERRED = "iOS crypto lands in phase 4 (decision D1)"

actual fun secureRandomBytes(count: Int): ByteArray = TODO(DEFERRED)

actual fun platformAead(): Aead = TODO(DEFERRED)

actual fun platformArgon2id(): Argon2id = TODO(DEFERRED)

actual fun platformKeyVault(): KeyVault = TODO(DEFERRED)

actual fun fileSlotVaultStorage(directoryPath: String): SlotVaultStorage = TODO(DEFERRED)
