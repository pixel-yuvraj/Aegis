package com.aegis.app.crypto

/**
 * The hardware-backed outer wrapping layer of the key hierarchy (decision D5).
 *
 * Holds one non-exportable AES-256-GCM key per slot alias, generated inside the platform's
 * secure hardware and never readable by this process. Its job is to make the wrapped database
 * key on disk useless off the device: an attacker who copies `slots.bin` cannot mount an
 * offline password-guessing attack, because every guess needs a `wrap`/`unwrap` call that only
 * this device's hardware can perform. That reduces an offline attack on the password to an
 * online one, rate-limited by the hardware.
 *
 * It is also what makes the kill switch terminal. [destroyKey] removes the only copy of the
 * key that can open the real slot; after that the on-disk record is unrecoverable even by
 * someone who later learns the password. File deletion is cleanup, key destruction is the
 * guarantee.
 */
interface KeyVault {

    /**
     * Creates the key for [alias] if it does not already exist, and reports what kind of
     * hardware ended up backing it.
     *
     * Idempotent: calling it for an existing alias reports on the existing key and must not
     * replace it. Replacing a key would silently destroy the database it protects.
     */
    fun ensureKey(alias: String): KeyProtectionLevel

    /** Whether a key exists for [alias]. */
    fun containsKey(alias: String): Boolean

    /**
     * Encrypts [plaintext] under the key for [alias], authenticating [aad].
     *
     * @throws KeyVaultException if the key is missing or the hardware refuses the operation.
     */
    fun wrap(alias: String, plaintext: ByteArray, aad: ByteArray): ByteArray

    /**
     * Decrypts a blob from [wrap], or returns `null` if it is not authentic.
     *
     * Same null-instead-of-throw contract as [Aead.open], for the same timing reason.
     *
     * @throws KeyVaultException if the key is missing or unusable — a locked device, or a key
     *   the platform has permanently invalidated. That is a different situation from a wrong
     *   password and callers must be able to tell them apart, because the remedies differ:
     *   one is "try again", the other is "this device's copy of the account is gone".
     */
    fun unwrap(alias: String, sealed: ByteArray, aad: ByteArray): ByteArray?

    /**
     * Irreversibly destroys the key for [alias]. Succeeds silently if it was already absent.
     *
     * The kill switch's primary action. Must not throw for a missing alias: the switch may
     * run twice, or on a partially provisioned install, and it may never be blocked.
     */
    fun destroyKey(alias: String)
}

/**
 * Where a wrapping key actually lives.
 *
 * Recorded and reportable rather than assumed, because the phase 6 threat model has to state
 * what protection a given device really got. minSdk 28 buys the StrongBox *API*, not StrongBox
 * hardware — that is a per-device feature — so [STRONGBOX] is an outcome, never a guarantee.
 */
enum class KeyProtectionLevel {
    /** Dedicated tamper-resistant secure element. The strongest tier, and not universal. */
    STRONGBOX,

    /** Trusted execution environment. Hardware-backed and non-exportable, but shares the SoC. */
    TRUSTED_ENVIRONMENT,

    /**
     * No hardware backing available; the key is protected in software only.
     *
     * On this tier the offline-attack resistance described on [KeyVault] does not hold: an
     * attacker with the file system can extract the wrapping key and attack the password
     * offline. Surfaced rather than swallowed so the app and the threat model can say so.
     */
    SOFTWARE,
}

/** A key-vault operation failed for a reason that is not "wrong password". */
class KeyVaultException(
    message: String,
    val reason: Reason,
    cause: Throwable? = null,
) : Exception(message, cause) {

    enum class Reason {
        /** No key exists for the alias. Expected before provisioning, and after a kill switch. */
        KEY_MISSING,

        /**
         * The key exists but cannot be used until the device is unlocked.
         *
         * The intended consequence of `setUnlockedDeviceRequired(true)`: a seized device that
         * is powered on but locked cannot unwrap the database key even if this code runs.
         */
        DEVICE_LOCKED,

        /**
         * The platform has permanently invalidated the key, typically after a change to the
         * device's lock-screen credential. The data it protected is not recoverable.
         */
        KEY_INVALIDATED,

        /** The hardware or provider refused the operation for some other reason. */
        UNAVAILABLE,
    }
}

/** The platform key vault. iOS is deferred to phase 4 per D1. */
expect fun platformKeyVault(): KeyVault
