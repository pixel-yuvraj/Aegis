package com.aegis.app.storage

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.aegis.app.storage.db.AegisDatabase
import net.zetetic.database.sqlcipher.SQLiteConnection
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * The Android driver: the whole database file encrypted by SQLCipher, under a key derived from the
 * slot's database key.
 *
 * This is the *second* of the two layers in decision D3. Sensitive columns are already sealed
 * individually by [EncryptedTextColumn] on both platforms; this adds whole-file encryption, so on
 * Android even the plaintext structural columns — timestamps, message direction, foreign keys — are
 * unreadable without the key. iOS has no equivalent, which is why the column layer exists.
 *
 * ## Where the file lives
 *
 * Under `noBackupFilesDir`, matching `slots.bin`. The app manifest already sets
 * `android:allowBackup="false"`, so this is defence in depth rather than the primary control — but
 * `allowBackup` is one manifest edit away from being wrong, and the directory is free.
 *
 * SQLDelight's own `useNoBackupDirectory` flag is *not* used, because SQLCipher ignores it:
 * `net.zetetic.database.sqlcipher.SupportHelper` reads only `context`, `name` and `callback.version`
 * from the `SupportSQLiteOpenHelper.Configuration` it is handed (verified by disassembling
 * `sqlcipher-android` 4.9.0), so passing the flag would look like it worked and do nothing. An
 * absolute path in `name` is the route around it: `Context.getDatabasePath` treats a name beginning
 * with a separator as a full path, and the helper creates the parent directory.
 *
 * ## Raw key, not a passphrase
 *
 * The key is handed over in SQLCipher's raw-key form, `x'<64 hex digits>'`, rather than as a
 * passphrase. A passphrase would be run through 256,000 rounds of PBKDF2-HMAC-SHA512 on every open —
 * hundreds of milliseconds — to stretch an input that is already a uniformly random HKDF output. That
 * buys nothing: stretching defends low-entropy secrets, and the password's stretching already
 * happened once, in Argon2id, at login.
 *
 * The honest caveat: **nothing here asserts that SQLCipher took the raw-key path.** Detection is
 * SQLCipher's, in C, keyed on the exact 67-byte `x'…'` shape, and no pragma reports which path was
 * taken. If the format were ever wrong, SQLCipher would silently treat the 67 bytes as a passphrase
 * and derive from them — slower, but not weaker, and the database would still open and round-trip
 * correctly. A benign failure mode, but an unverified assumption, and it stays unverified until the
 * device suite runs.
 *
 * ## The passphrase array outlives this call
 *
 * `SQLiteOpenHelper` keeps its own `byte[] mPassword` for the lifetime of the helper — it needs it to
 * reopen the connection — and the Java layer never zeroes it. So the hex-encoded key sits on the heap
 * for as long as the driver is open. That is a limitation of `sqlcipher-android`, not something this
 * class can fix, and it is bounded: [AegisStore] holds the column keys for exactly the same window.
 * What it means is that closing the store does not zero the SQLCipher key, only ours.
 */
class SqlCipherDriverFactory(
    private val context: Context,
    private val databaseName: String = DriverFactory.DATABASE_NAME,
) : DriverFactory {

    override fun open(sqlCipherKey: ByteArray): SqlDriver {
        require(sqlCipherKey.size == RAW_KEY_BYTES) {
            "SQLCipher raw key must be $RAW_KEY_BYTES bytes"
        }
        loadNativeLibrary()

        val databaseFile = File(context.noBackupFilesDir, databaseName)

        // Deliberately not wiped: see the class comment. SupportOpenHelperFactory keeps this array,
        // does not copy it, and needs it to reopen the connection.
        val passphrase = rawKeySpec(sqlCipherKey)

        return AndroidSqliteDriver(
            schema = AegisDatabase.Schema,
            context = context,
            name = databaseFile.absolutePath,
            factory = SupportOpenHelperFactory(
                passphrase,
                PragmaHook,
                // Write-ahead logging off. WAL adds a second file holding recently written pages,
                // and the conservative choice for a database whose whole point is that deleted
                // content stays deleted is one file plus a rollback journal that secure_delete
                // covers. Revisit only with a measured need.
                false,
            ),
        )
    }

    /**
     * Per-connection pragmas, applied after keying.
     *
     * `postKey` rather than `preKey` because both statements are ordinary SQLite pragmas and the
     * database is not readable until the key is set.
     */
    private object PragmaHook : SQLiteDatabaseHook {

        override fun preKey(connection: SQLiteConnection) = Unit

        override fun postKey(connection: SQLiteConnection) {
            // Overwrite deleted content rather than just unlinking it from the b-tree. Best-effort
            // against the storage layer, not a guarantee: flash wear-levelling can leave the old
            // page physically present whatever SQLite writes. The guarantee remains key destruction.
            connection.execute("PRAGMA secure_delete = ON;", emptyArray(), null)
            // SQLite defaults foreign keys OFF, per connection, and SQLDelight's Callback does not
            // turn them on. Without this the ON DELETE CASCADE clauses in conversation and message
            // are inert, and severing a contact would leave its messages behind.
            connection.execute("PRAGMA foreign_keys = ON;", emptyArray(), null)
        }
    }

    private companion object {

        /** Bytes of key material SQLCipher's raw-key form encodes. */
        const val RAW_KEY_BYTES = 32

        private val HEX = "0123456789abcdef".encodeToByteArray()

        @Volatile
        private var nativeLibraryLoaded = false

        /**
         * `sqlcipher-android` 4.x has no static loader — its `SQLiteDatabase` class initialiser does
         * not call `System.loadLibrary` (verified by disassembly) — so the caller must, before any
         * SQLCipher class touches native code.
         */
        @Synchronized
        fun loadNativeLibrary() {
            if (nativeLibraryLoaded) return
            System.loadLibrary("sqlcipher")
            nativeLibraryLoaded = true
        }

        /**
         * `x'<hex>'` as ASCII bytes.
         *
         * Built into a [ByteArray] and never a [String] on purpose. `String.format` or a
         * `StringBuilder` would materialise the key's hex as an immutable object that cannot be
         * overwritten and survives until the collector reclaims it — reachable in a memory dump from
         * a seized, running device. An array can at least be zeroed, and the intermediate one here is.
         */
        fun rawKeySpec(key: ByteArray): ByteArray {
            // x ' <64 hex digits> '  ==  67 bytes, the exact width SQLCipher's raw-key detection
            // requires for a 32-byte key.
            val spec = ByteArray(3 + key.size * 2)
            spec[0] = 'x'.code.toByte()
            spec[1] = '\''.code.toByte()
            for (i in key.indices) {
                val b = key[i].toInt() and 0xFF
                spec[2 + i * 2] = HEX[b shr 4]
                spec[3 + i * 2] = HEX[b and 0x0F]
            }
            spec[spec.size - 1] = '\''.code.toByte()
            return spec
        }
    }
}
