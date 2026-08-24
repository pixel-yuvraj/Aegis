package com.aegis.app.crypto

/**
 * Argon2id cost parameters, stored per slot in `slots.bin`.
 *
 * They are persisted rather than compiled in so the cost can be raised for new accounts, or
 * for an existing account on the next password change, without stranding installs provisioned
 * under the old figures. They are also authenticated: the record's associated data covers
 * them, so an attacker who edits the file down to a trivial cost invalidates the GCM tag and
 * gets nothing rather than a cheaper guessing target.
 */
data class Argon2Params(
    val memoryKib: Int,
    val iterations: Int,
    val parallelism: Int,
) {
    init {
        require(memoryKib >= 8 * parallelism) { "Argon2id requires m >= 8*p" }
        require(iterations >= 1) { "Argon2id requires t >= 1" }
        require(parallelism >= 1) { "Argon2id requires p >= 1" }
    }

    companion object {
        /**
         * The figures from the plan: m=64 MiB, t=3, p=4.
         *
         * Comfortably above the OWASP floor for Argon2id and affordable at unlock time, which
         * is the only time it runs — twice, because login always tries both slots. Budget
         * roughly double a single derivation for the login path.
         */
        val DEFAULT = Argon2Params(memoryKib = 65536, iterations = 3, parallelism = 4)
    }
}

/** Password-based key derivation. Argon2id only; no other mode is offered or accepted. */
interface Argon2id {

    /**
     * Derives [outputSize] bytes from [password] and [salt].
     *
     * [password] is a UTF-8 encoded byte array, not a String, so the caller can wipe it. The
     * implementation must not retain it. The caller owns and must wipe the returned array.
     */
    fun deriveKey(
        password: ByteArray,
        salt: ByteArray,
        params: Argon2Params,
        outputSize: Int,
    ): ByteArray
}

/**
 * The platform Argon2id.
 *
 * Android: `argon2kt`, a JNI wrapper over the reference C implementation. It cannot load in
 * `androidHostTest` — there is no `.so` for the host JVM — so host tests inject a test double
 * and the real binding is covered by device tests. iOS is deferred to phase 4 per D1.
 */
expect fun platformArgon2id(): Argon2id
