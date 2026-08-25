package com.aegis.app.core

/**
 * Wall-clock time in milliseconds since the Unix epoch.
 *
 * An interface rather than direct calls to a platform clock so that anything writing a timestamp into
 * the database can be tested with a fixed value. That is not only convenience: several timestamps in
 * the schema are inputs to security decisions later — `peerIdentity.firstSeenAt` backs "this
 * contact's key changed", `kyberPreKeyBaseKey.seenAt` will back replay-window retention — and a test
 * that cannot pin time cannot check those.
 *
 * Deliberately *not* monotonic and deliberately not used for anything that needs to be. Every current
 * caller stores a timestamp for display or retention, and none measures an interval, so the fact that
 * a user can move the device clock backwards is not exploitable here. If something later needs an
 * elapsed duration it must take a separate monotonic source rather than subtracting two of these.
 */
interface Clock {

    /** Milliseconds since 1970-01-01T00:00:00Z, as the device believes it. */
    fun nowMillis(): Long
}

/** The device's wall clock. */
expect fun systemClock(): Clock
