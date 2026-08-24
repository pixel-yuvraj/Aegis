package com.aegis.app.crypto

/**
 * Overwrites the array with zeros.
 *
 * This is best-effort by nature. It reliably removes the value from *this* array, which is
 * what limits how long a key sits in a long-lived object. It cannot recover copies the
 * runtime made elsewhere — a moving garbage collector may have relocated the backing store
 * and left the old bytes behind, and nothing at this layer can reach those. That is why key
 * material is passed around as [ByteArray] rather than [String]: an array can at least be
 * overwritten in place, a String never can.
 */
fun ByteArray.wipe() {
    fill(0)
}

/** Overwrites the array with NUL. Same best-effort caveats as [ByteArray.wipe]. */
fun CharArray.wipe() {
    fill(Char(0))
}

/**
 * Runs [block] with this array, then wipes it, whether or not [block] threw.
 *
 * Use for every intermediate secret — KEKs above all, since a KEK left in memory is
 * equivalent to the password that produced it.
 */
inline fun <R> ByteArray.useThenWipe(block: (ByteArray) -> R): R {
    try {
        return block(this)
    } finally {
        wipe()
    }
}

/**
 * Compares two arrays in time that depends on their lengths but not on their contents.
 *
 * Lengths are compared first and short-circuit, so this leaks whether the lengths match.
 * Every call site here compares fixed-size values, so that leaks nothing.
 */
fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) {
        diff = diff or (a[i].toInt() xor b[i].toInt())
    }
    return diff == 0
}

/** [constantTimeEquals] for the two passwords compared at provisioning time. */
fun constantTimeEquals(a: CharArray, b: CharArray): Boolean {
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) {
        diff = diff or (a[i].code xor b[i].code)
    }
    return diff == 0
}
