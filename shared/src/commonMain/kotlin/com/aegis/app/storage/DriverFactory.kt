package com.aegis.app.storage

import app.cash.sqldelight.db.SqlDriver

/**
 * Opens the platform's SQLite driver for the Aegis database.
 *
 * A plain interface rather than an `expect fun`, for two reasons. The Android implementation needs
 * an `android.content.Context`, which `commonMain` must not know about and which an `expect`
 * signature would have to smuggle through as an untyped handle. And an `expect` declaration forces
 * an `actual` on every target, which for iOS would be a `TODO()` stub — but iOS has a perfectly
 * good native driver *today*, so a stub would misrepresent the state of the port. The implementation
 * is chosen once, in `AppGraph` (decision D6).
 *
 * ## The key parameter is Android-only, by design
 *
 * [open] takes the SQLCipher passphrase, and the iOS implementation ignores it. That asymmetry is
 * decision D3 and it is the single most important thing to understand about this layer: on Android
 * the whole file is encrypted, on iOS it is not, and the protection on iOS comes entirely from the
 * per-column AEAD in [EncryptedTextColumn]. An iOS implementation that quietly ignored the key
 * without that being written down would be exactly the kind of gap an audit should catch, so it is
 * written down here, in `Message.sq`, and owed a section in the phase 6 threat model.
 *
 * Only the SQLCipher subkey is passed, never the [com.aegis.app.crypto.DatabaseKey] itself: a driver
 * factory has no business being able to derive column keys.
 *
 * ## Ownership of the key bytes
 *
 * The caller owns [sqlCipherKey] and wipes it once [open] returns — [AegisStore.open] does exactly
 * that. An implementation must not retain the array it was handed; if the underlying library needs
 * the bytes for the lifetime of the connection it must take its own copy, and say so where it does.
 */
interface DriverFactory {

    /**
     * Opens the database, creating and migrating the schema if needed.
     *
     * @param sqlCipherKey 32 bytes from [com.aegis.app.crypto.DatabaseKey.sqlCipherKey]. Used on
     *   Android; ignored on iOS.
     */
    fun open(sqlCipherKey: ByteArray): SqlDriver

    companion object {
        /**
         * Default database file name.
         *
         * A constructor parameter on each implementation rather than a hard-coded string, because
         * there is one database per *slot*: the decoy slot must be a separate file, or the kill
         * switch destroying the real database would take the decoy down with it and give the whole
         * scheme away at the worst possible moment. Phase 5 passes a second name; this is the real
         * slot's.
         */
        const val DATABASE_NAME = "aegis.db"
    }
}
