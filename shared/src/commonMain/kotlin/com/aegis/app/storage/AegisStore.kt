package com.aegis.app.storage

import app.cash.sqldelight.db.SqlDriver
import com.aegis.app.core.Clock
import com.aegis.app.core.systemClock
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.platformAead
import com.aegis.app.crypto.useThenWipe
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.storage.db.Account
import com.aegis.app.storage.db.AegisDatabase
import com.aegis.app.storage.db.Contact
import com.aegis.app.storage.db.KyberPreKey
import com.aegis.app.storage.db.Message
import com.aegis.app.storage.db.OwnIdentity
import com.aegis.app.storage.db.PeerIdentity
import com.aegis.app.storage.db.PreKey
import com.aegis.app.storage.db.ProtocolSession
import com.aegis.app.storage.db.SenderKey
import com.aegis.app.storage.db.SignedPreKey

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
    private val closeables: List<AutoCloseable>,
    private val contactLookupIndex: BlindIndex,
    /** The generated SQLDelight API. Every sensitive column is transparently sealed and opened. */
    val database: AegisDatabase,
    /**
     * Signal Protocol persistence over the same file and the same key hierarchy.
     *
     * Deliberately not a separate database. The protocol tables hold the identity private key and the
     * ratchet state, which are at least as sensitive as message bodies, so a second file would mean a
     * second key to wrap, a second thing for the kill switch to reach and a second chance to get one
     * of those wrong — for no gain, since both would be openable by the same unlocked session.
     *
     * Holds no keys of its own; the adapters and indexes it uses are in [closeables] and are wiped by
     * [close] with everything else.
     */
    val protocol: ProtocolStore,
) : AutoCloseable {

    /**
     * The value to store in, or query against, `contact.lookup` for an account ID.
     *
     * Exposed here rather than inside a repository because the index key must not leave this object;
     * callers get the derived index, never the means to compute arbitrary ones after [close].
     */
    fun contactLookup(accountId: String): ByteArray = contactLookupIndex.of(accountId)

    /**
     * The raw driver, for tests that read past the adapters or move ciphertext between stores.
     *
     * `internal`, so it is invisible to app code and to `:androidApp`; only this module's own tests
     * — which share the module's `internal` visibility — can reach it. Production code has no
     * business with the unadapted driver: every sensitive column must go through its [ColumnAdapter],
     * and bypassing that is exactly what these tests assert *cannot* happen by accident. This exists
     * only so `AegisStoreTest`/`ProtocolStoreTest` can see the bytes that actually reached the file.
     */
    internal val driverForTest: SqlDriver get() = driver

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
        closeables.forEach { it.close() }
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
        private const val ACCOUNT_PHONE_NUMBER = "account.phoneNumber"
        private const val CONTACT_ACCOUNT_ID = "contact.accountId"
        private const val CONTACT_DISPLAY_NAME = "contact.displayName"
        private const val CONTACT_LOOKUP = "contact.lookup"
        private const val MESSAGE_BODY = "message.body"

        /**
         * The `protocol/` tables. Same rule as above, and the same consequence for renaming one.
         *
         * The four `*.index` labels key blind indexes rather than AEAD columns. They are deliberately
         * *not* the `contact.lookup` key: nothing joins a protocol row to a contact row on an index
         * (any caller holding an account id can compute both), so sharing a key would buy nothing and
         * would tie two subsystems' identifier spaces together.
         */
        private const val OWN_IDENTITY_KEY_PAIR = "ownIdentity.identityKeyPair"
        private const val PEER_IDENTITY_KEY = "peerIdentity.identityKey"
        private const val PRE_KEY_RECORD = "preKey.record"
        private const val SIGNED_PRE_KEY_RECORD = "signedPreKey.record"
        private const val KYBER_PRE_KEY_RECORD = "kyberPreKey.record"
        private const val PROTOCOL_SESSION_RECORD = "protocolSession.record"
        private const val SENDER_KEY_RECORD = "senderKey.record"
        private const val PROTOCOL_ADDRESS_INDEX = "protocol.address.index"
        private const val PROTOCOL_NAME_INDEX = "protocol.name.index"
        private const val PROTOCOL_BASE_KEY_INDEX = "protocol.baseKey.index"
        private const val PROTOCOL_SENDER_KEY_INDEX = "protocol.senderKey.index"

        /**
         * Derives the storage subkeys, opens the driver and wires the adapters.
         *
         * The SQLCipher key is wiped as soon as [DriverFactory.open] returns. That bounds our copy
         * only: on Android the SQLCipher `SupportSQLiteOpenHelper` keeps its own copy of the
         * passphrase for the helper's lifetime and the Java layer never zeroes it, which is a
         * limitation of that library recorded in `SqlCipherDriverFactory`, not something this call
         * can fix.
         *
         * [clock] is a parameter only so tests can assert what [protocol] writes into its timestamp
         * columns — `peerIdentity.firstSeenAt`, `protocolSession.seenAt`, `kyberPreKey.usedAt`. With a
         * hardcoded system clock those assertions could only check "not zero", which would pass just as
         * well if the wrong column were being written. Production callers use the default.
         */
        fun open(
            databaseKey: DatabaseKey,
            driverFactory: DriverFactory,
            clock: Clock = systemClock(),
        ): AegisStore {
            val aead = platformAead()

            // useThenWipe on every derivation: columnKey hands out a fresh array the caller owns,
            // and both EncryptedTextColumn and BlindIndex copy what they are given, so the array
            // returned here is a duplicate of a live key that nothing else will ever zero.
            fun column(name: String) =
                databaseKey.columnKey(name).useThenWipe { EncryptedTextColumn(name, it, aead) }

            fun blob(name: String) =
                databaseKey.columnKey(name).useThenWipe { EncryptedBlobColumn(name, it, aead) }

            fun index(name: String) =
                databaseKey.columnKey(name).useThenWipe { BlindIndex(it) }

            val accountAccountId = column(ACCOUNT_ACCOUNT_ID)
            val accountPhoneNumber = column(ACCOUNT_PHONE_NUMBER)
            val contactAccountId = column(CONTACT_ACCOUNT_ID)
            val contactDisplayName = column(CONTACT_DISPLAY_NAME)
            val messageBody = column(MESSAGE_BODY)

            val ownIdentityKeyPair = blob(OWN_IDENTITY_KEY_PAIR)
            val peerIdentityKey = blob(PEER_IDENTITY_KEY)
            val preKeyRecord = blob(PRE_KEY_RECORD)
            val signedPreKeyRecord = blob(SIGNED_PRE_KEY_RECORD)
            val kyberPreKeyRecord = blob(KYBER_PRE_KEY_RECORD)
            val protocolSessionRecord = blob(PROTOCOL_SESSION_RECORD)
            val senderKeyRecord = blob(SENDER_KEY_RECORD)

            val protocolAddressIndex = index(PROTOCOL_ADDRESS_INDEX)
            val protocolNameIndex = index(PROTOCOL_NAME_INDEX)
            val protocolBaseKeyIndex = index(PROTOCOL_BASE_KEY_INDEX)
            val protocolSenderKeyIndex = index(PROTOCOL_SENDER_KEY_INDEX)

            val closeables = listOf<AutoCloseable>(
                accountAccountId,
                accountPhoneNumber,
                contactAccountId,
                contactDisplayName,
                messageBody,
                ownIdentityKeyPair,
                peerIdentityKey,
                preKeyRecord,
                signedPreKeyRecord,
                kyberPreKeyRecord,
                protocolSessionRecord,
                senderKeyRecord,
                protocolAddressIndex,
                protocolNameIndex,
                protocolBaseKeyIndex,
                protocolSenderKeyIndex,
            )

            val lookupIndex = index(CONTACT_LOOKUP)

            val driver = try {
                databaseKey.sqlCipherKey().useThenWipe { driverFactory.open(it) }
            } catch (t: Throwable) {
                // A half-opened store would otherwise leave every derived key live in an object
                // nobody holds a reference to, so nobody can close them.
                closeables.forEach { it.close() }
                lookupIndex.close()
                throw t
            }

            val database = AegisDatabase(
                driver = driver,
                accountAdapter = Account.Adapter(
                    accountIdAdapter = accountAccountId,
                    phoneNumberAdapter = accountPhoneNumber,
                ),
                contactAdapter = Contact.Adapter(
                    accountIdAdapter = contactAccountId,
                    displayNameAdapter = contactDisplayName,
                ),
                messageAdapter = Message.Adapter(
                    bodyAdapter = messageBody,
                    stateAdapter = MessageStateAdapter,
                ),
                ownIdentityAdapter = OwnIdentity.Adapter(
                    identityKeyPairAdapter = ownIdentityKeyPair,
                ),
                peerIdentityAdapter = PeerIdentity.Adapter(
                    identityKeyAdapter = peerIdentityKey,
                ),
                preKeyAdapter = PreKey.Adapter(
                    recordAdapter = preKeyRecord,
                ),
                signedPreKeyAdapter = SignedPreKey.Adapter(
                    recordAdapter = signedPreKeyRecord,
                ),
                kyberPreKeyAdapter = KyberPreKey.Adapter(
                    recordAdapter = kyberPreKeyRecord,
                ),
                protocolSessionAdapter = ProtocolSession.Adapter(
                    recordAdapter = protocolSessionRecord,
                ),
                senderKeyAdapter = SenderKey.Adapter(
                    recordAdapter = senderKeyRecord,
                ),
            )

            val protocol = ProtocolStore(
                db = database,
                addressIndex = protocolAddressIndex,
                nameIndex = protocolNameIndex,
                baseKeyIndex = protocolBaseKeyIndex,
                senderKeyIndex = protocolSenderKeyIndex,
                clock = clock,
            )

            return AegisStore(driver, closeables, lookupIndex, database, protocol)
        }
    }
}
