package com.aegis.app.core

/**
 * `System.currentTimeMillis()`. Not `SystemClock.elapsedRealtime()` — see [Clock] on why monotonicity
 * is deliberately not offered here.
 */
actual fun systemClock(): Clock = AndroidClock

private object AndroidClock : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}
