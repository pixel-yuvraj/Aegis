package com.aegis.app.duress

import com.aegis.app.core.Clock
import com.aegis.app.core.systemClock
import com.aegis.app.crypto.secureRandomBytes
import com.aegis.app.storage.AegisStore
import com.aegis.app.storage.MessageState

/**
 * Seeds plausible synthetic contacts and message history into a decoy database upon registration.
 *
 * This ensures that when a user unlocks the decoy account under duress, the decoy interface presents
 * realistic, active usage rather than an unnaturally blank screen.
 */
object DecoySeeder {

    fun seed(store: AegisStore, clock: Clock = systemClock()) {
        val existingContacts = store.database.contactQueries.selectAll().executeAsList()
        if (existingContacts.isNotEmpty()) return

        val now = clock.nowMillis()
        val dayMillis = 24L * 60 * 60 * 1000

        // Contact 1: Tech Digest
        val contact1AccId = "aegis:c1" + randomHex(8)
        val contact1Id = randomHex(16)
        val lookup1 = store.contactLookup(contact1AccId)
        store.database.contactQueries.insert(
            id = contact1Id,
            lookup = lookup1,
            accountId = contact1AccId,
            displayName = "Tech & Security News",
            addedAt = now - 5 * dayMillis,
        )

        val conv1Id = randomHex(16)
        store.database.conversationQueries.insert(
            id = conv1Id,
            contactId = contact1Id,
            shieldMode = true,
            createdAt = now - 5 * dayMillis,
        )

        store.database.messageQueries.insert(
            id = randomHex(16),
            conversationId = conv1Id,
            body = "Welcome to Tech Digest. Here are your daily encryption updates.",
            outgoing = false,
            sentAt = now - 5 * dayMillis,
            receivedAt = now - 5 * dayMillis,
            state = MessageState.DELIVERED,
            translatedText = null,
            isTranslated = false
        )
        store.database.messageQueries.insert(
            id = randomHex(16),
            conversationId = conv1Id,
            body = "Thanks, got it!",
            outgoing = true,
            sentAt = now - 4 * dayMillis,
            receivedAt = now - 4 * dayMillis,
            state = MessageState.SENT,
            translatedText = null,
            isTranslated = false
        )

        // Contact 2: Community Forum
        val contact2AccId = "aegis:c2" + randomHex(8)
        val contact2Id = randomHex(16)
        val lookup2 = store.contactLookup(contact2AccId)
        store.database.contactQueries.insert(
            id = contact2Id,
            lookup = lookup2,
            accountId = contact2AccId,
            displayName = "Community Forum",
            addedAt = now - 2 * dayMillis,
        )

        val conv2Id = randomHex(16)
        store.database.conversationQueries.insert(
            id = conv2Id,
            contactId = contact2Id,
            shieldMode = true,
            createdAt = now - 2 * dayMillis,
        )

        store.database.messageQueries.insert(
            id = randomHex(16),
            conversationId = conv2Id,
            body = "Weekly book club discussion starts tomorrow at 6 PM.",
            outgoing = false,
            sentAt = now - 1 * dayMillis,
            receivedAt = now - 1 * dayMillis,
            state = MessageState.DELIVERED,
            translatedText = null,
            isTranslated = false
        )
    }

    private fun randomHex(bytes: Int): String {
        val b = secureRandomBytes(bytes)
        val hex = "0123456789abcdef"
        return buildString(bytes * 2) {
            for (v in b) {
                val i = v.toInt() and 0xFF
                append(hex[i shr 4])
                append(hex[i and 0x0F])
            }
        }
    }
}
