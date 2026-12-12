package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.platformAead
import com.aegis.app.net.RelayClient
import com.aegis.wire.ContactsSyncRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class SyncContact(val accountId: String, val displayName: String?)

/**
 * Uploads the encrypted contact list to the relay server.
 * Called automatically after a successful Add Contact or Rename Contact operation.
 */
suspend fun Session.syncContactsToServer(relayClient: RelayClient, aead: Aead = platformAead()) {
    if (isDecoy || contactSyncKey == null || relayToken == null) return
    val dbContacts = store.database.contactQueries.selectAll().executeAsList()
    val syncList = dbContacts
        .filter { it.severedAt == null }
        .map { SyncContact(it.accountId, it.displayName) }

    val jsonStr = Json.encodeToString(syncList)
    val sealed = aead.seal(
        key = contactSyncKey!!,
        plaintext = jsonStr.encodeToByteArray(),
        aad = ByteArray(0),
    )

    runCatching {
        relayClient.uploadContacts(relayToken!!, ContactsSyncRequest(sealed))
    }
}

/**
 * Downloads the encrypted contact list from the relay server and populates the local database.
 * Called automatically upon login if the local database is empty.
 */
suspend fun Session.syncContactsFromServer(relayClient: RelayClient, aead: Aead = platformAead()) {
    if (isDecoy || contactSyncKey == null || relayToken == null) return

    val resp = runCatching { relayClient.downloadContacts(relayToken!!) }.getOrNull() ?: return
    val sealed = resp.encryptedBlob ?: return

    val plaintext = aead.open(
        key = contactSyncKey!!,
        sealed = sealed,
        aad = ByteArray(0),
    ) ?: return

    val jsonStr = plaintext.decodeToString()
    val syncList = runCatching { Json.decodeFromString<List<SyncContact>>(jsonStr) }.getOrNull() ?: return

    val now = com.aegis.app.core.systemClock().nowMillis()
    store.database.transaction {
        syncList.forEach { c ->
            val lookup = store.contactLookup(c.accountId)
            val existingContact = store.database.contactQueries.selectByLookup(lookup).executeAsOneOrNull()
            val contactId = existingContact?.id ?: randomHexId()
            if (existingContact == null) {
                store.database.contactQueries.insert(
                    id = contactId,
                    lookup = lookup,
                    accountId = c.accountId,
                    displayName = c.displayName,
                    addedAt = now,
                )
            } else if (c.displayName != null && c.displayName != existingContact.displayName) {
                store.database.contactQueries.setDisplayName(c.displayName, contactId)
            }

            // Ensure conversation row exists for this contact
            val existingConv = store.database.conversationQueries.selectByContact(contactId).executeAsOneOrNull()
            if (existingConv == null) {
                val convId = "conv_${c.accountId}"
                store.database.conversationQueries.insert(
                    id = convId,
                    contactId = contactId,
                    shieldMode = true,
                    createdAt = now,
                )
            }
        }
    }

    // Auto-fetch prekeys and prepare Signal Protocol sessions for synced contacts
    syncList.forEach { c ->
        runCatching {
            addOrUpdateContact(relayClient, c.accountId, displayName = c.displayName)
        }
    }
}
