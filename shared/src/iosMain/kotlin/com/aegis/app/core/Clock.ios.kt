package com.aegis.app.core

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * `NSDate`, and — unlike the rest of `iosMain` — a real implementation rather than a `TODO()`.
 *
 * Reading the clock needs nothing from the Secure Enclave, no third-party binding and no decision
 * deferred to phase 4 (D1), so stubbing it would only mean writing it twice. This being real does not
 * make iOS runnable: everything in `crypto/Crypto.ios.kt` is still deferred, so no account can be
 * opened and nothing ever calls this on iOS today.
 */
actual fun systemClock(): Clock = IosClock

private object IosClock : Clock {
    override fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
}
