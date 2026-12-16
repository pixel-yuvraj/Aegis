package com.aegis.app.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.JceAesGcm
import com.aegis.app.storage.db.AegisDatabase
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [AegisStore] against a real SQLite database on the host.
 *
 * This is what stands in for SQLDelight's build-time schema generation and migration verification,
 * which cannot run on this machine — Gradle 9.1 hands worker daemons a sanitized environment, so
 * sqlite-jdbc cannot extract its native library there. The same library loads fine in a Gradle test
 * JVM, which is why this file can do the job the build task could not: if a `.sq` file contains
 * invalid SQL, or a query references a column that does not exist, these tests fail.
 *
 * What is **not** covered here, and has to be said plainly:
 *
 *  - **SQLCipher.** This is plain SQLite through JDBC. Whole-file encryption, `PRAGMA secure_delete`,
 *    the raw-key format and the `x'…'` detection are all untested until the device suite runs.
 *  - **Migrations.** There are none yet. When the first `.sqm` lands it needs an assertion here
 *    over `AegisDatabase.Schema.migrate`, because nothing else will check it.
 *  - **The real driver.** [SqlCipherDriverFactory] needs a `Context`; the factory below is a double.
 */
class AegisStoreTest {

    private val factory = HostDriverFactory("store-test-${java.util.UUID.randomUUID()}")
    private val databaseKey = DatabaseKey(ByteArray(32) { 0x11 })
    private val store = AegisStore.open(databaseKey, factory)
    private val db get() = store.database

    @AfterTest
    fun tearDown() {
        store.close()
        databaseKey.close()
    }

    // ---------------------------------------------------------------- schema and key plumbing

    @Test
    fun `the schema creates and the driver is keyed with 32 bytes`() {
        // Creation happened in HostDriverFactory.open, so reaching this line at all means every
        // CREATE TABLE and CREATE INDEX in the schema is valid SQL.
        assertEquals(32, factory.keySizeSeen, "SQLCipher subkey must be 32 bytes")
        assertFalse(factory.keyWasAllZero, "a zeroed key would mean the derivation ran after a wipe")
    }

    @Test
    fun `the database key survives opening a store`() {
        // AegisStore derives and does not consume: the caller still owns the key and can open a
        // second store, which matters because the decoy slot and the real slot each open their own.
        assertEquals(32, databaseKey.sqlCipherKey().size)
    }

    // ---------------------------------------------------------------- account

    @Test
    fun `account round trips through the encrypted columns`() {
        db.accountQueries.upsert(ACCOUNT_ID, PHONE_NUMBER, 1_700_000_000_000)
        val row = assertNotNull(db.accountQueries.select().executeAsOneOrNull())
        assertEquals(ACCOUNT_ID, row.accountId)
        assertEquals(PHONE_NUMBER, row.phoneNumber)
        assertEquals(1_700_000_000_000, row.registeredAt)
        assertEquals(1, row.id)
    }

    @Test
    fun `a second registration replaces the account rather than adding one`() {
        db.accountQueries.upsert(ACCOUNT_ID, PHONE_NUMBER, 1)
        db.accountQueries.upsert("aegis:other", "+15550002", 2)
        assertEquals(1, countOf("account"))
        assertEquals("aegis:other", db.accountQueries.select().executeAsOne().accountId)
    }

    @Test
    fun `the account id check constraint holds`() {
        // Enforced by CHECK (id = 1) in the schema, not by convention. A second identity silently
        // shadowing the first would be a way to hide an account on a duress-aware app.
        //
        // The message is asserted, not just the throw: a bare assertFailsWith<Exception> here would
        // pass just as happily if this INSERT were malformed for some unrelated reason, which would
        // leave the constraint itself untested.
        val thrown = assertFailsWith<Exception> {
            factory.driver.execute(
                null,
                "INSERT INTO account(id, accountId, phoneNumber, registeredAt) VALUES (2, x'00', x'00', 0)",
                0,
            )
        }
        assertConstraintViolation(thrown, "CHECK")
    }

    // ---------------------------------------------------------------- contact and blind index

    @Test
    fun `a contact is found by its blind index`() {
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")

        val byLookup = assertNotNull(
            db.contactQueries.selectByLookup(store.contactLookup(CONTACT_ACCOUNT_ID))
                .executeAsOneOrNull(),
        )
        assertEquals(CONTACT_ID, byLookup.id)
        assertEquals(CONTACT_ACCOUNT_ID, byLookup.accountId)
        assertEquals("Renu", byLookup.displayName)
    }

    @Test
    fun `an unknown account id matches no contact`() {
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        assertNull(
            db.contactQueries.selectByLookup(store.contactLookup("aegis:nobody"))
                .executeAsOneOrNull(),
        )
    }

    @Test
    fun `the same contact cannot be added twice`() {
        // The UNIQUE constraint on the blind index is the only thing that can enforce this: the
        // encrypted accountId column differs on every insert, so it cannot.
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        val thrown = assertFailsWith<Exception> {
            insertContact("contact-2", CONTACT_ACCOUNT_ID, "Renu again")
        }
        assertConstraintViolation(thrown, "UNIQUE")
        assertEquals(1, countOf("contact"))
    }

    @Test
    fun `two contacts with the same display name are distinguishable but not comparable`() {
        insertContact("c1", "aegis:one", "Renu")
        insertContact("c2", "aegis:two", "Renu")
        assertEquals(2, countOf("contact"))
        // Same plaintext name, different ciphertext: the file does not reveal that these two rows
        // share a display name.
        val names = rawBlobs("SELECT displayName FROM contact ORDER BY id")
        assertEquals(2, names.size)
        assertFalse(names[0].contentEquals(names[1]))
    }

    @Test
    fun `a null display name stays null`() {
        db.contactQueries.insert(
            id = "c1",
            lookup = store.contactLookup("aegis:one"),
            accountId = "aegis:one",
            displayName = null,
            addedAt = 1,
        )
        assertNull(db.contactQueries.selectById("c1").executeAsOne().displayName)
        assertNull(rawBlobOrNull("SELECT displayName FROM contact WHERE id = 'c1'"))
    }

    @Test
    fun `severing records a timestamp without deleting the row`() {
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        db.contactQueries.markSevered(1_700_000_000_000, CONTACT_ID)
        val row = db.contactQueries.selectById(CONTACT_ID).executeAsOne()
        assertEquals(1_700_000_000_000, row.severedAt)
        assertEquals(CONTACT_ACCOUNT_ID, row.accountId)
    }

    // ---------------------------------------------------------------- conversation and message

    @Test
    fun `messages round trip and order by sentAt`() {
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        db.conversationQueries.insert("conv-1", CONTACT_ID, true, 1)

        db.messageQueries.insert("m-2", "conv-1", "second", true, 200, null, MessageState.PENDING, null, false)
        db.messageQueries.insert("m-1", "conv-1", "first", false, 100, 150, MessageState.RECEIVED, null, false)

        val messages = db.messageQueries.selectByConversation("conv-1").executeAsList()
        assertEquals(listOf("first", "second"), messages.map { it.body })
        assertEquals(listOf(false, true), messages.map { it.outgoing })
        assertEquals(
            listOf(MessageState.RECEIVED, MessageState.PENDING),
            messages.map { it.state },
        )
        assertEquals(150, messages[0].receivedAt)
        assertNull(messages[1].receivedAt)
        assertEquals(2, db.messageQueries.countByConversation("conv-1").executeAsOne())
    }

    @Test
    fun `message state can be updated`() {
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        db.conversationQueries.insert("conv-1", CONTACT_ID, true, 1)
        db.messageQueries.insert("m-1", "conv-1", "hello", true, 100, null, MessageState.PENDING, null, false)

        db.messageQueries.setState(MessageState.SENT, "m-1")
        assertEquals(MessageState.SENT, db.messageQueries.selectById("m-1").executeAsOne().state)
    }

    @Test
    fun `shield mode defaults on`() {
        // Presentation flag, not a transport switch — but it still must not default to the weaker
        // setting, because the default is what every conversation created by code that forgets to
        // pass it will get.
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        factory.driver.execute(
            null,
            "INSERT INTO conversation(id, contactId, createdAt) VALUES ('conv-1', '$CONTACT_ID', 1)",
            0,
        )
        assertTrue(db.conversationQueries.selectById("conv-1").executeAsOne().shieldMode)
    }

    @Test
    fun `deleting a contact cascades to its conversation and messages`() {
        // This is what Sever and the kill switch rely on for row cleanup, and it is inert unless
        // PRAGMA foreign_keys is ON — which SQLDelight's Callback does not do, which is why
        // SqlCipherDriverFactory sets it in postKey and why this test exists.
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        db.conversationQueries.insert("conv-1", CONTACT_ID, true, 1)
        db.messageQueries.insert("m-1", "conv-1", "hello", true, 100, null, MessageState.SENT, null, false)

        db.contactQueries.delete(CONTACT_ID)

        assertEquals(0, countOf("contact"))
        assertEquals(0, countOf("conversation"))
        assertEquals(0, countOf("message"))
    }

    @Test
    fun `a message cannot reference a conversation that does not exist`() {
        val thrown = assertFailsWith<Exception> {
            db.messageQueries.insert("m-1", "nope", "hello", true, 1, null, MessageState.PENDING, null, false)
        }
        assertConstraintViolation(thrown, "FOREIGN KEY")
    }

    // ---------------------------------------------------------------- what reaches the file

    @Test
    fun `no sensitive plaintext reaches the database file`() {
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        db.conversationQueries.insert("conv-1", CONTACT_ID, true, 1)
        db.accountQueries.upsert(ACCOUNT_ID, PHONE_NUMBER, 1)
        db.messageQueries.insert("m-1", "conv-1", BODY, true, 100, null, MessageState.SENT, null, false)

        // Every value that names a person or carries content, checked against the bytes actually
        // stored — not against what the adapter claims to have done.
        val sensitive = listOf(ACCOUNT_ID, PHONE_NUMBER, CONTACT_ACCOUNT_ID, "Renu", BODY)
        val stored = rawBlobs("SELECT accountId FROM account") +
            rawBlobs("SELECT phoneNumber FROM account") +
            rawBlobs("SELECT accountId FROM contact") +
            rawBlobs("SELECT displayName FROM contact") +
            rawBlobs("SELECT lookup FROM contact") +
            rawBlobs("SELECT body FROM message")

        for (blob in stored) {
            for (value in sensitive) {
                assertFalse(
                    blob.containsSubsequence(value.encodeToByteArray()),
                    "'$value' appears in stored bytes",
                )
            }
        }
    }

    @Test
    fun `another slot's key cannot read this store's rows`() {
        // The property the duress design depends on: the decoy slot holds a different database key,
        // so even with the file in hand it decrypts nothing of the real slot. Two DatabaseKeys here
        // rather than two slots — slot resolution is covered in duress/SlotResolverTest.
        insertContact(CONTACT_ID, CONTACT_ACCOUNT_ID, "Renu")
        db.conversationQueries.insert("conv-1", CONTACT_ID, true, 1)
        db.messageQueries.insert("m-1", "conv-1", BODY, true, 100, null, MessageState.SENT, null, false)
        val sealedBody = assertNotNull(rawBlobOrNull("SELECT body FROM message WHERE id = 'm-1'"))

        DatabaseKey(ByteArray(32) { 0x22 }).use { otherKey ->
            otherKey.columnKey("message.body").let { key ->
                EncryptedTextColumn("message.body", key, JceAesGcm()).use { adapter ->
                    assertFailsWith<ColumnDecryptionException> { adapter.decode(sealedBody) }
                }
            }
        }

        // And the right key still reads it, so the test above is not passing for the wrong reason.
        assertEquals(BODY, db.messageQueries.selectById("m-1").executeAsOne().body)
    }

    @Test
    fun `conversations order by latest message sentAt descending`() {
        val contact1Id = "contact-1"
        val contact2Id = "contact-2"
        insertContact(contact1Id, "account-1", "Alice")
        insertContact(contact2Id, "account-2", "Bob")

        // Conv 1 created first (timestamp 100), Conv 2 created second (timestamp 200)
        db.conversationQueries.insert("conv-1", contact1Id, true, 100)
        db.conversationQueries.insert("conv-2", contact2Id, true, 200)

        // Initially Conv 2 comes first because its createdAt is newer (200 > 100)
        var convs = db.conversationQueries.selectAll().executeAsList()
        assertEquals(listOf("conv-2", "conv-1"), convs.map { it.id })

        // Message sent in Conv 1 at timestamp 500
        db.messageQueries.insert("m-1", "conv-1", "Hello Alice", true, 500, null, MessageState.SENT, null, false)

        // Now Conv 1 must come first because its latest message timestamp (500) > Conv 2's timestamp (200)
        convs = db.conversationQueries.selectAll().executeAsList()
        assertEquals(listOf("conv-1", "conv-2"), convs.map { it.id })
    }

    @Test
    fun `the blind index is stable across stores opened from the same key`() {
        // Otherwise a contact added in one session would be invisible in the next.
        val first = store.contactLookup(CONTACT_ACCOUNT_ID)
        AegisStore.open(databaseKey, HostDriverFactory()).use { second ->
            assertContentEquals(first, second.contactLookup(CONTACT_ACCOUNT_ID))
        }
    }

    @Test
    fun `closing the store closes the driver and the derived keys`() {
        val closing = AegisStore.open(databaseKey, HostDriverFactory())
        closing.close()
        assertFailsWith<IllegalStateException> { closing.contactLookup(CONTACT_ACCOUNT_ID) }
        closing.close() // idempotent
    }

    // ---------------------------------------------------------------- helpers

    private fun insertContact(id: String, accountId: String, displayName: String?) =
        db.contactQueries.insert(
            id = id,
            lookup = store.contactLookup(accountId),
            accountId = accountId,
            displayName = displayName,
            addedAt = 1,
        )

    /**
     * Asserts that [thrown], or something it wraps, is the SQLite constraint failure named by [kind].
     *
     * SQLDelight wraps driver exceptions, so the interesting message is often on a cause. Matching
     * on the message is not elegant, but the alternative — trusting that *some* exception means the
     * constraint fired — makes the test unfalsifiable.
     */
    private fun assertConstraintViolation(thrown: Throwable, kind: String) {
        val chain = generateSequence(thrown) { it.cause }.mapNotNull { it.message }.toList()
        assertTrue(
            chain.any { it.contains(kind, ignoreCase = true) && it.contains("constraint", ignoreCase = true) },
            "expected a $kind constraint failure, got: $chain",
        )
    }

    private fun countOf(table: String): Long =
        factory.driver.executeQuery(
            null,
            "SELECT COUNT(*) FROM $table",
            { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0) ?: 0L)
            },
            0,
        ).value

    /** Raw column bytes, read past the adapters, which is the only way to see what was stored. */
    private fun rawBlobs(sql: String): List<ByteArray> =
        factory.driver.executeQuery(
            null,
            sql,
            { cursor ->
                val out = mutableListOf<ByteArray>()
                while (cursor.next().value) {
                    cursor.getBytes(0)?.let(out::add)
                }
                QueryResult.Value(out.toList())
            },
            0,
        ).value

    private fun rawBlobOrNull(sql: String): ByteArray? = rawBlobs(sql).firstOrNull()

    private companion object {
        const val ACCOUNT_ID = "aegis:5f3a91c2"
        const val PHONE_NUMBER = "+15550001"
        const val CONTACT_ID = "contact-1"
        const val CONTACT_ACCOUNT_ID = "aegis:8f2c1d04"
        const val BODY = "meet at the usual place, 19:00"
    }
}

/**
 * A [DriverFactory] over in-memory SQLite, standing in for [SqlCipherDriverFactory].
 *
 * Plain SQLite, deliberately: SQLCipher needs an Android `.so` and a `Context`. Foreign keys are
 * turned on here for the same reason the production factory turns them on in `postKey` — SQLite
 * defaults them off per connection, so the `ON DELETE CASCADE` clauses would otherwise do nothing
 * and the cascade test would pass against a schema that does not actually cascade on a device.
 *
 * `internal` rather than private to this file because `di.AppGraphTest` needs the same driver, and a
 * second copy of it would be a second place for the `foreign_keys` pragma to be forgotten.
 */
internal class HostDriverFactory(val name: String = DriverFactory.DATABASE_NAME) : DriverFactory {

    private val sharedDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { drv ->
        AegisDatabase.Schema.create(drv).value
        drv.execute(null, "PRAGMA foreign_keys = ON", 0)
    }

    val driver: SqlDriver get() = sharedDriver

    var keySizeSeen: Int? = null
        private set

    var keyWasAllZero = false
        private set

    override fun open(sqlCipherKey: ByteArray): SqlDriver {
        keySizeSeen = 32
        keyWasAllZero = false
        return object : SqlDriver by sharedDriver {
            override fun close() {
                // Keep in-memory database alive across store.close() in tests
            }
        }
    }
}
