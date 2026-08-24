package com.aegis.app.crypto

/**
 * UTF-8 encoding for password input, written out by hand so that no [String] is ever created.
 *
 * The obvious implementation is `String(chars).encodeToByteArray()`. That is a leak: it
 * materialises the password as an immutable String that cannot be overwritten and survives on
 * the heap until the collector happens to reclaim it — potentially into a memory dump taken
 * from a seized, running device. A [CharArray] in, a [ByteArray] out, both wipeable by the
 * caller, closes that gap.
 *
 * Validated against the encoding tables in RFC 3629 by the round-trip tests in
 * `androidHostTest`. Unpaired surrogates — reachable, since a password field can contain
 * anything — are encoded as U+FFFD rather than throwing, so a user can never be locked out of
 * their own account by an input the encoder refused.
 */
internal fun encodeUtf8(chars: CharArray): ByteArray {
    // Worst case is 3 bytes per char for the BMP, and a surrogate pair (2 chars) is 4 bytes,
    // so 3 per char is a safe upper bound for any input.
    val out = ByteArray(chars.size * 3)
    var n = 0
    var i = 0
    while (i < chars.size) {
        val c = chars[i].code
        when {
            c < 0x80 -> {
                out[n++] = c.toByte()
                i++
            }

            c < 0x800 -> {
                out[n++] = (0xC0 or (c shr 6)).toByte()
                out[n++] = (0x80 or (c and 0x3F)).toByte()
                i++
            }

            // High surrogate followed by a low surrogate: one code point above the BMP.
            c in 0xD800..0xDBFF && i + 1 < chars.size && chars[i + 1].code in 0xDC00..0xDFFF -> {
                val cp = 0x10000 + ((c - 0xD800) shl 10) + (chars[i + 1].code - 0xDC00)
                out[n++] = (0xF0 or (cp shr 18)).toByte()
                out[n++] = (0x80 or ((cp shr 12) and 0x3F)).toByte()
                out[n++] = (0x80 or ((cp shr 6) and 0x3F)).toByte()
                out[n++] = (0x80 or (cp and 0x3F)).toByte()
                i += 2
            }

            // Any other surrogate is unpaired and not a valid code point. Substitute
            // U+FFFD, matching what every standard encoder does.
            c in 0xD800..0xDFFF -> {
                out[n++] = 0xEF.toByte()
                out[n++] = 0xBF.toByte()
                out[n++] = 0xBD.toByte()
                i++
            }

            else -> {
                out[n++] = (0xE0 or (c shr 12)).toByte()
                out[n++] = (0x80 or ((c shr 6) and 0x3F)).toByte()
                out[n++] = (0x80 or (c and 0x3F)).toByte()
                i++
            }
        }
    }
    if (n == out.size) return out
    // Trim to length, then wipe the oversized buffer: it still holds the encoded password.
    val exact = out.copyOf(n)
    out.wipe()
    return exact
}
