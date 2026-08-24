package com.aegis.app.crypto

import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import com.lambdapioneer.argon2kt.Argon2Version
import java.nio.ByteBuffer

/**
 * Argon2id via `argon2kt`, a JNI wrapper over the reference C implementation.
 *
 * ## Why the ByteBuffer overload
 *
 * `argon2kt` offers a `ByteArray` overload that is easier to call, and it is the wrong one to
 * use here. It allocates its own direct buffers internally, and — more to the point — the input
 * it wraps is a JVM-heap array the runtime may relocate without erasing the original. Driving
 * the direct-buffer overload ourselves means every buffer that touches the password or the
 * derived key is off-heap at a fixed address, so zeroing it actually zeroes the bytes.
 *
 * The library's own FAQ makes the same point about heap arrays. This class is what acts on it:
 * password, salt, and both result buffers are wiped in a `finally`, and the only value that
 * survives is the caller-owned copy of the key.
 *
 * Runs on Android only. There is no host-JVM `.so`, so `androidHostTest` cannot construct this;
 * it is covered by device tests, and host tests use a test double.
 */
internal class Argon2ktKdf : Argon2id {

    // Loads the native library on construction. Kept as one instance because there is no
    // per-call state and repeating the load on every login would be wasted work.
    private val argon2 = Argon2Kt()

    override fun deriveKey(
        password: ByteArray,
        salt: ByteArray,
        params: Argon2Params,
        outputSize: Int,
    ): ByteArray {
        require(salt.size >= 8) { "Argon2id requires a salt of at least 8 bytes" }
        require(outputSize >= 4) { "Argon2id requires an output of at least 4 bytes" }

        val passwordBuffer = ByteBuffer.allocateDirect(password.size).put(password)
        val saltBuffer = ByteBuffer.allocateDirect(salt.size).put(salt)
        try {
            val result = argon2.hash(
                mode = Argon2Mode.ARGON2_ID,
                password = passwordBuffer,
                salt = saltBuffer,
                tCostInIterations = params.iterations,
                mCostInKibibyte = params.memoryKib,
                parallelism = params.parallelism,
                hashLengthInBytes = outputSize,
                version = Argon2Version.V13,
            )
            try {
                return result.rawHashAsByteArray()
            } finally {
                // The derived key is a KEK. Leaving it in the library's buffers would defeat
                // the point of wiping it at every other layer.
                result.rawHash.wipe()
                result.encodedOutput.wipe()
            }
        } finally {
            passwordBuffer.wipe()
            saltBuffer.wipe()
        }
    }
}

/**
 * Overwrites a direct [ByteBuffer]'s contents with zeros.
 *
 * Written against absolute indices rather than the buffer's position, because these buffers are
 * handed to `argon2kt` after `put()` left the position at the limit and the JNI layer reads them
 * by address; relying on position here would zero nothing.
 */
private fun ByteBuffer.wipe() {
    for (i in 0 until capacity()) put(i, 0)
}

actual fun platformArgon2id(): Argon2id = Argon2ktKdf()
