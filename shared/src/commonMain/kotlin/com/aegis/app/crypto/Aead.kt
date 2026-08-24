package com.aegis.app.crypto

/**
 * Authenticated encryption with associated data. AES-256-GCM everywhere it is used here.
 *
 * The output layout is `nonce || ciphertext || tag`, self-contained so a sealed blob can be
 * stored or wrapped without carrying separate framing.
 */
interface Aead {

    /** Nonce length in bytes, prefixed to every sealed blob. */
    val nonceSize: Int

    /** Authentication tag length in bytes, appended to every sealed blob. */
    val tagSize: Int

    /**
     * Encrypts [plaintext] under [key], authenticating [aad] alongside it.
     *
     * A fresh random nonce is generated per call. GCM fails catastrophically on nonce reuse
     * under the same key — reuse leaks the authentication subkey, not just the plaintext — so
     * no caller may supply one. With a 96-bit random nonce the safe bound is on the order of
     * 2^32 seals per key; every key here is either used a handful of times (key wrapping) or
     * is a per-column subkey derived fresh from the database key.
     */
    fun seal(key: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray

    /**
     * Decrypts a blob produced by [seal], or returns `null` if the tag does not verify.
     *
     * Returns `null` rather than throwing, and this matters for slot resolution. A thrown
     * exception costs a stack-trace fill whose duration varies with call depth, which would
     * make a failed unwrap measurably slower than a successful one and hand an attacker a
     * timing signal about which slot a password belongs to. A null return is a branch.
     *
     * `null` means "not authentic": wrong key, tampered blob, or wrong associated data. It
     * does not distinguish between those, and callers must not try to.
     */
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray?
}

/** AES-256-GCM from the platform's own provider. */
expect fun platformAead(): Aead
