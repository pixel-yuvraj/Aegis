package com.aegis.app.storage

import app.cash.sqldelight.db.SqlDriver
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.platformAead
import com.aegis.app.crypto.useThenWipe
import com.aegis.app.storage.db.Account
import com.aegis.app.storage.db.AegisDatabase
import com.aegis.app.storage.db.Contact
import com.aegis.app.storage.db.Message

/**
 * The open, unlocked local database and everything keyed from the same [DatabaseKey].
 *
 * One object owns the driver, the per-column AEAD keys and the blind-index key, so there is exactly
 * one place that decides how long any of them live and exactly one call — [close] — that ends them.
 * The alternative, handing keys to whoever needs one, spreads that decision across the app and makes
 * "is the database key still in memory?" unanswerable by reading any single file.
 *
 * ## Lifetime
 *
 * A store is opened after a successful login and closed on lock, background, or wipe. [close] wipes
 * every derived key and closes the driver; the database instance is unusable afterwards, loudly —
 * see [EncryptedTextColumn.close] for why silence would be dangerous rather than merely untidy.
 *
 * The [DatabaseKey] passed to [open] is **not** consumed: this class derives what it needs and never
 * takes ownership. The caller closes it, and should do so as soon as the store is open, because the
 * database key is the root of the hierarchy and the subkeys here are all that is needed from then on.
 */
class AegisStore private constructor(
    private val driver: SqlDriver,
    private val columns: List<EncryptedTextColumn>,
    private val contactLookupIndex: BlindIndex,
    /** The generated SQLDelight API. Every sensitive column is transparently sealed and opened. */
    val database: AegisDatabase,
) : AutoCloseable {

    /**
     * The value to store in, or query against, `contact.lookup` for an account ID.
     *
     * Exposed here rather than inside a repository because the index key must not leave this object;
     * callers get the derived index, never the means to compute arbitrary ones after [close].
     */
    fun contactLookup(accountId: String): ByteArray = contactLookupIndex.of(accountId)

    /**
     * Closes the driver and wipes every derived key.
     *
     * Not a security boundary on its own. It bounds how long key material sits in this process, which
     * is worth doing, but the guarantee against a seized device is that the wrapping key in the
     * Keystore is gone — see `duress/` and phase 5. Wiping here narrows a memory-dump window; it does
     * not close it, because a moving collector may have left copies this code cannot reach.
     */
    override fun close() {
        driver.close()
        columns.forEach { it.close() }
        contactLookupIndex.close()
    }

    companion object {

        /**
         * Names of the encrypted columns, and so of their key-derivation labels.
         *
         * `table.column` and nothing else: the label is baked into both the derived key and the AEAD
         * associated data, so renaming one of these strings makes every existing row in that column
         * fail to decrypt. Treat them as a storage format, not as documentation of the schema.
         */
        private const val ACCOUNT_ACCOUNT_ID = "account.accountId"
        private const val ACCOUNT_USERNAME = "account.username"
        private const val CONTACT_ACCOUNT_ID = "contact.accountId"
        private const val CONTACT_DISPLAY_NAME = "contact.displayName"
        private const val CONTACT_LOOKUP = "contact.lookup"
        private const val MESSAGE_BODY = "message.body"

        /**
         * Derives the storage subkeys, opens the driver and wires the adapters.
         *
         * The SQLCipher key is wiped as soon as [DriverFactory.open] returns. That bounds our copy
         * only: on Android the SQLCipher `SupportSQLiteOpenHelper` keeps its own copy of the
         * passphrase for the helper's lifetime and the Java layer never zeroes it, which is a
         * limitation of that library recorded in `SqlCipherDriverFactory`, not something this call
         * can fix.
         */
        fun open(databaseKey: DatabaseKey, driverFactory: DriverFactory): AegisStore {
            val aead = platformAead()

            // useThenWipe on every derivation: columnKey hands out a fresh array the caller owns,
            // and both EncryptedTextColumn and BlindIndex copy what they are given, so the array
            // returned here is a duplicate of a live key that nothing else will ever zero.
            fun column(name: String) =
                databaseKey.columnKey(name).useThenWipe { EncryptedTextColumn(name, it, aead) }

            val accountAccountId = column(ACCOUNT_ACCOUNT_ID)
            val accountUsername = column(ACCOUNT_USERNAME)
            val contactAccountId = column(CONTACT_ACCOUNT_ID)
            val contactDisplayName = column(CONTACT_DISPLAY_NAME)
            val messageBody = column(MESSAGE_BODY)
            val columns = listOf(
                accountAccountId,
                accountUsername,
                contactAccountId,
                contactDisplayName,
                messageBody,
            )

            val lookupIndex = databaseKey.columnKey(CONTACT_LOOKUP).useThenWipe { BlindIndex(it) }

            val driver = try {
                databaseKey.sqlCipherKey().useThenWipe { driverFactory.open(it) }
            } catch (t: Throwable) {
                // A half-opened store would otherwise leave five column keys and an index key live
                // in an object nobody holds a reference to, so nobody can close them.
                columns.forEach { it.close() }
                lookupIndex.close()
                throw t
            }

            val database = AegisDatabase(
                driver = driver,
                accountAdapter = Account.Adapter(
                    accountIdAdapter = accountAccountId,
                    usernameAdapter = accountUsername,
                ),
                contactAdapter = Contact.Adapter(
                    accountIdAdapter = contactAccountId,
                    displayNameAdapter = contactDisplayName,
                ),
                messageAdapter = Message.Adapter(
                    bodyAdapter = messageBody,
                    stateAdapter = MessageStateAdapter,
                ),
            )

            return AegisStore(driver, columns, lookupIndex, database)
        }
    }
}
