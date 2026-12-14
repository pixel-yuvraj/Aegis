package com.aegis.app.di

import com.aegis.app.core.Clock
import com.aegis.app.core.systemClock
import com.aegis.app.crypto.secureRandomBytes
import com.aegis.app.net.RelayClient
import com.aegis.app.net.RelayException
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.protocol.ProtocolFailure
import com.aegis.app.storage.MessageState
import com.aegis.wire.AccountId
import com.aegis.wire.CipherTextType
import com.aegis.wire.ErrorCode
import com.aegis.wire.LoginRequest
import com.aegis.wire.MessageContentPayload
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.WireJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

internal class PendingPreKeyVerification(
    val envelopeId: String,
    val stagingAddress: ProtocolAddress,
    val senderIdentityKey: ByteArray,
    val payload: MessageContentPayload,
)

sealed interface AddContactOutcome {
    data class Ready(
        val contactId: String,
        val conversationId: String,
        val displayName: String,
    ) : AddContactOutcome

    data class Error(val message: String) : AddContactOutcome
}

private sealed interface BundleLookupResult {
    data class Found(val bundle: PreKeyBundleResponse) : BundleLookupResult
    data object NotFound : BundleLookupResult
    data object TransientFailure : BundleLookupResult
}

private sealed interface PreKeyStepResult {
    data class Completed(val ack: Boolean, val stored: Boolean) : PreKeyStepResult
    data class NeedsRelayVerification(val pending: PendingPreKeyVerification) : PreKeyStepResult
}

internal fun randomHexId(): String {
    val bytes = secureRandomBytes(16)
    val hex = "0123456789abcdef"
    return buildString(32) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(hex[v shr 4])
            append(hex[v and 0x0F])
        }
    }
}

private fun encodePayload(senderAccountId: String, body: String): ByteArray =
    WireJson.encodeToString(
        MessageContentPayload(senderAccountId = senderAccountId, body = body),
    ).encodeToByteArray()

private fun decodePayload(
    bytes: ByteArray,
    fallbackSenderAccountId: String?,
): MessageContentPayload? {
    val text = bytes.decodeToString()
    if (text.startsWith("{")) {
        runCatching {
            return WireJson.decodeFromString<MessageContentPayload>(text)
        }
    }
    val fallback = fallbackSenderAccountId ?: return null
    return MessageContentPayload(senderAccountId = fallback, body = text)
}

/**
 * Adds a contact (or updates an existing contact's display name) and establishes a Signal Protocol
 * session if one does not already exist.
 */
suspend fun Session.addOrUpdateContact(
    relayClient: RelayClient,
    targetAccountId: String,
    displayName: String? = null,
    clock: Clock = systemClock(),
): AddContactOutcome {
    val accId = targetAccountId.trim()
    if (accId.isBlank()) {
        return AddContactOutcome.Error("Account ID cannot be blank.")
    }
    val ownId = store.database.accountQueries.select().executeAsOneOrNull()?.accountId
    if (ownId != null && ownId == accId) {
        return AddContactOutcome.Error("You cannot add your own Account ID.")
    }

    return try {
        val peerAddress = ProtocolAddress(accId, ProtocolAddress.LOCAL_DEVICE_ID)
        val needsSession = protocolMutex.withLock { !engine.hasSession(peerAddress) }
        val bundle = if (needsSession) {
            relayClient.fetchPreKeys(AccountId(accId))
        } else {
            null
        }

        val outcome = protocolMutex.withLock {
            if (bundle != null) {
                val existingKey = store.protocol.loadPeerIdentity(peerAddress)
                if (existingKey == null || !existingKey.contentEquals(bundle.identityKey) || !engine.hasSession(peerAddress)) {
                    store.protocol.savePeerIdentity(peerAddress, bundle.identityKey)
                    engine.openSession(peerAddress, bundle)
                }
            }
            val now = clock.nowMillis()
            val lookup = store.contactLookup(accId)
            val trimmedName = displayName?.trim()?.takeIf { it.isNotEmpty() }

            var outContactId = ""
            var outConvId = ""
            var outDisplayName = accId
            store.database.transaction {
                val existingContact = store.database.contactQueries
                    .selectByLookup(lookup)
                    .executeAsOneOrNull()
                outContactId = existingContact?.id ?: randomHexId()
                outDisplayName = trimmedName ?: existingContact?.displayName ?: accId

                if (existingContact == null) {
                    store.database.contactQueries.insert(
                        id = outContactId,
                        lookup = lookup,
                        accountId = accId,
                        displayName = outDisplayName,
                        addedAt = now,
                    )
                } else if (trimmedName != null) {
                    store.database.contactQueries.setDisplayName(trimmedName, outContactId)
                }

                val existingConv = store.database.conversationQueries
                    .selectByContact(outContactId)
                    .executeAsOneOrNull()
                outConvId = existingConv?.id ?: randomHexId()
                if (existingConv == null) {
                    store.database.conversationQueries.insert(
                        id = outConvId,
                        contactId = outContactId,
                        shieldMode = true,
                        createdAt = now,
                    )
                }
            }
            AddContactOutcome.Ready(outContactId, outConvId, outDisplayName)
        }
        runCatching { syncContactsToServer(relayClient) }
        notifyChanged()
        outcome
    } catch (e: RelayException) {
        if (e.code == ErrorCode.NOT_FOUND) {
            AddContactOutcome.Error("User not found on relay. Check the Account ID or Phone Number.")
        } else {
            AddContactOutcome.Error("Relay connection error: ${e.code}")
        }
    } catch (t: Throwable) {
        AddContactOutcome.Error("Failed to add contact: ${t.message ?: "Prekey fetch error"}")
    }
}

/**
 * Severs a contact.
 *
 * This cryptographically cuts ties with the contact by:
 * 1. Destroying the Signal Protocol session records and Identity Keys.
 * 2. Purging the local message history and conversation row.
 * 3. Marking the contact as severed (tombstone) locally.
 * 4. Removing the contact from the encrypted cloud backup blob.
 *
 * Honest scope: this makes *our* side unable to reconstruct the relationship;
 * it cannot un-send what the contact already holds on their device.
 */
suspend fun Session.severContact(
    relayClient: RelayClient,
    targetAccountId: String,
    clock: Clock = systemClock(),
) {
    val accId = targetAccountId.trim()
    val lookup = store.contactLookup(accId)
    val contact = store.database.contactQueries.selectByLookup(lookup).executeAsOneOrNull()
        ?: return // Contact doesn't exist

    protocolMutex.withLock {
        store.database.transaction {
            // Mark contact as severed locally
            store.database.contactQueries.markSevered(
                severedAt = clock.nowMillis(),
                id = contact.id
            )

            // Cascade delete message history and conversation row
            val conv = store.database.conversationQueries.selectByContact(contact.id).executeAsOneOrNull()
            if (conv != null) {
                store.database.messageQueries.deleteByConversation(conv.id)
                store.database.conversationQueries.delete(conv.id)
            }
        }
        // Destroy Signal protocol session state and Identity Keys (unrecoverable)
        store.protocol.sever(accId)
    }

    // Re-sync encrypted contact list to cloud (will exclude severed contacts)
    runCatching { syncContactsToServer(relayClient) }
    notifyChanged()
}

class AccountUnauthorizedException(message: String = "Account is not authorized on this relay server.") : Exception(message)

/**
 * Ensures an active relay session token exists, attempting a transparent re-authentication
 * using stored credentials if the token is null or expired.
 */
suspend fun Session.ensureRelayToken(relayClient: RelayClient): String? {
    relayToken?.let { return it }
    val phone = phoneNumber ?: return null
    val passAuth = passwordAuthenticator ?: return null
    return try {
        val userHash = com.aegis.app.crypto.Sha256.digest(phone.encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        val resp = relayClient.login(LoginRequest(userHash, passAuth))
        relayToken = resp.sessionToken
        
        val storedAccount = store.database.accountQueries.select().executeAsOneOrNull()
        if (storedAccount == null) {
            store.database.accountQueries.upsert(
                accountId = resp.accountId.value,
                phoneNumber = phone,
                registeredAt = com.aegis.app.core.systemClock().nowMillis(),
            )
        }
        
        resp.sessionToken
    } catch (e: RelayException) {
        if (e.code == ErrorCode.UNAUTHENTICATED) {
            throw AccountUnauthorizedException("Account is not authorized or registered on this relay server.")
        }
        null
    } catch (t: Throwable) {
        null
    }
}

/**
 * Encrypts and sends a chat message to the contact in [conversationId], automatically establishing a
 * Signal session if none exists yet, and persists the outgoing message locally.
 */
suspend fun Session.sendMessage(
    relayClient: RelayClient,
    conversationId: String,
    text: String,
    clock: Clock = systemClock(),
) {
    val trimmed = text.trim()
    if (trimmed.isBlank()) return

    val now = clock.nowMillis()
    val msgId = randomHexId()

    // Optimistic local insertion: message appears immediately in UI as PENDING (Traveling)
    store.database.messageQueries.insert(
        id = msgId,
        conversationId = conversationId,
        body = trimmed,
        outgoing = true,
        sentAt = now,
        receivedAt = now,
        state = MessageState.PENDING,
        translatedText = null,
        isTranslated = false
    )
    notifyChanged()

    withContext(NonCancellable) {
        try {
            var activeToken = ensureRelayToken(relayClient)
                ?: throw IllegalStateException("Not signed in to relay. Relay server unreachable. Check connection.")

    val conv = store.database.conversationQueries.selectById(conversationId).executeAsOneOrNull()
        ?: throw IllegalStateException("Conversation not found")
    val contact = store.database.contactQueries.selectById(conv.contactId).executeAsOneOrNull()
        ?: throw IllegalStateException("Contact not found")
    val ownId = store.database.accountQueries.select().executeAsOneOrNull()?.accountId

    val peerAddress = ProtocolAddress(contact.accountId, ProtocolAddress.LOCAL_DEVICE_ID)
    val existingKey = protocolMutex.withLock { store.protocol.loadPeerIdentity(peerAddress) }
    val needsSession = protocolMutex.withLock { !engine.hasSession(peerAddress) }
    val bundle = runCatching { relayClient.fetchPreKeys(AccountId(contact.accountId)) }.getOrNull()

    val payloadBytes = if (ownId != null) {
        encodePayload(ownId, trimmed)
    } else {
        trimmed.encodeToByteArray()
    }

    var senderCertBytes = try {
        relayClient.senderCertificate(activeToken).senderCertificate
    } catch (e: RelayException) {
        if (e.code == ErrorCode.UNAUTHENTICATED) {
            relayToken = null
            activeToken = ensureRelayToken(relayClient)
                ?: throw IllegalStateException("Not signed in to relay. Re-authentication failed.")
            runCatching { relayClient.senderCertificate(activeToken).senderCertificate }.getOrNull()
        } else {
            null
        }
    } catch (t: Throwable) {
        null
    }

    val cipherText = protocolMutex.withLock {
        if (bundle != null) {
            val isNewIdentity = existingKey == null || !existingKey.contentEquals(bundle.identityKey)
            if (needsSession || isNewIdentity) {
                store.protocol.savePeerIdentity(peerAddress, bundle.identityKey)
                engine.openSession(peerAddress, bundle)
            }
        }
        if (senderCertBytes != null && senderCertBytes.isNotEmpty()) {
            try {
                engine.encryptSealed(peerAddress, senderCertBytes, payloadBytes)
            } catch (_: Throwable) {
                if (bundle != null) {
                    store.protocol.savePeerIdentity(peerAddress, bundle.identityKey)
                    engine.openSession(peerAddress, bundle)
                    engine.encryptSealed(peerAddress, senderCertBytes, payloadBytes)
                } else {
                    engine.encrypt(peerAddress, payloadBytes)
                }
            }
        } else {
            try {
                engine.encrypt(peerAddress, payloadBytes)
            } catch (_: Throwable) {
                if (bundle != null) {
                    store.protocol.savePeerIdentity(peerAddress, bundle.identityKey)
                    engine.openSession(peerAddress, bundle)
                    engine.encrypt(peerAddress, payloadBytes)
                } else {
                    throw IllegalStateException("Failed to encrypt message")
                }
            }
        }
    }

    val envelope = MessageEnvelope(
        recipient = AccountId(contact.accountId),
        recipientDeviceId = ProtocolAddress.LOCAL_DEVICE_ID,
        ciphertext = cipherText,
        envelopeId = msgId,
    )
    // Send envelope unauthenticated if sealed sender certificate is used
    val sendToken = if (senderCertBytes != null && senderCertBytes.isNotEmpty()) null else activeToken
    try {
        relayClient.sendEnvelope(sendToken, envelope)
    } catch (e: RelayException) {
        if (e.code == ErrorCode.UNAUTHENTICATED && sendToken != null) {
            relayToken = null
            activeToken = ensureRelayToken(relayClient)
                ?: throw IllegalStateException("Not signed in to relay. Re-authentication failed.")
            relayClient.sendEnvelope(activeToken, envelope)
        } else {
            throw e
        }
    }

    // Relay acknowledged delivery: update state to SENT (Single Tick ✓)
    store.database.messageQueries.setState(MessageState.SENT, msgId)
    notifyChanged()
    } catch (t: Throwable) {
        if (t is RelayException && t.code == ErrorCode.NOT_FOUND) {
            val conv = store.database.conversationQueries.selectById(conversationId).executeAsOneOrNull()
            if (conv != null) {
                store.database.contactQueries.markSevered(clock.nowMillis(), conv.contactId)
            }
        }
        store.database.messageQueries.setState(MessageState.FAILED, msgId)
        notifyChanged()
        throw t
    }
    }
}

/**
 * Fetches waiting envelopes from the relay, decrypts messages from both known contacts and verified
 * first-time senders (auto-creating their contact & conversation), persists them locally, and
 * acknowledges handled envelopes on the relay.
 */
suspend fun Session.syncMessages(
    relayClient: RelayClient,
    clock: Clock = systemClock(),
): Int {
    val token = ensureRelayToken(relayClient) ?: return 0
    return syncMutex.withLock {
        var receivedCount = 0

        // 1. Retry any staged unknown-sender handshakes whose relay verification failed transiently.
        val pendingSnapshot = protocolMutex.withLock { pendingVerifications.values.toList() }
        for (pending in pendingSnapshot) {
            if (completePendingVerification(relayClient, token, pending, clock)) {
                receivedCount++
            }
        }

        // 2. Fetch envelopes from relay (outside protocolMutex).
        val envelopes = relayClient.fetchEnvelopes(token)
        for (env in envelopes) {
            val alreadyPending = protocolMutex.withLock {
                pendingVerifications.containsKey(env.envelopeId)
            }
            if (alreadyPending) continue

            val alreadyStored = store.database.messageQueries
                .selectById(env.envelopeId)
                .executeAsOneOrNull() != null
            if (alreadyStored) {
                runCatching { relayClient.ackEnvelope(token, env.envelopeId) }
                continue
            }

            when (env.ciphertext.type) {
                CipherTextType.PREKEY -> {
                    when (val step = processPreKeyEnvelope(env, clock)) {
                        is PreKeyStepResult.Completed -> {
                            if (step.stored) receivedCount++
                            if (step.ack) runCatching { relayClient.ackEnvelope(token, env.envelopeId) }
                        }
                        is PreKeyStepResult.NeedsRelayVerification -> {
                            if (completePendingVerification(relayClient, token, step.pending, clock)) {
                                receivedCount++
                            }
                        }
                    }
                }
                CipherTextType.MESSAGE -> {
                    val (ack, stored) = processWhisperEnvelope(env, clock)
                    if (stored) receivedCount++
                    if (ack) runCatching { relayClient.ackEnvelope(token, env.envelopeId) }
                }
            }
        }

        // 3. Replenish prekeys if remaining one-time supply is low (< 10)
        val remainingPreKeys = store.protocol.preKeyIds().size
        if (remainingPreKeys < 10) {
            runCatching {
                val newBundle = protocolMutex.withLock { engine.generatePreKeys(100) }
                relayClient.publishPreKeys(token, newBundle)
            }
        }

        receivedCount
    }
}

/**
 * Updates a contact's display name and notifies observers.
 */
suspend fun Session.renameContact(contactId: String, newDisplayName: String, relayClient: RelayClient? = null) {
    val trimmed = newDisplayName.trim()
    if (trimmed.isEmpty()) return
    protocolMutex.withLock {
        store.database.contactQueries.setDisplayName(trimmed, contactId)
    }
    if (relayClient != null) {
        runCatching { syncContactsToServer(relayClient) }
    }
    notifyChanged()
}

suspend fun Session.sendSeverSignal(relayClient: RelayClient, targetAccountId: String) {
    runCatching {
        val ownId = store.database.accountQueries.select().executeAsOneOrNull()?.accountId ?: return@runCatching
        val payloadBytes = encodePayload(ownId, "[SEVERED]")
        val peerAddress = ProtocolAddress(targetAccountId, ProtocolAddress.LOCAL_DEVICE_ID)
        val token = ensureRelayToken(relayClient) ?: return@runCatching
        val bundle = runCatching { relayClient.fetchPreKeys(AccountId(targetAccountId)) }.getOrNull()
        if (bundle != null && !engine.hasSession(peerAddress)) {
            store.protocol.savePeerIdentity(peerAddress, bundle.identityKey)
            engine.openSession(peerAddress, bundle)
        }
        if (engine.hasSession(peerAddress)) {
            val cert = runCatching { relayClient.senderCertificate(token).senderCertificate }.getOrNull()
            val cipherText = if (cert != null && cert.isNotEmpty()) {
                engine.encryptSealed(peerAddress, cert, payloadBytes)
            } else {
                engine.encrypt(peerAddress, payloadBytes)
            }
            val env = MessageEnvelope(
                recipient = AccountId(targetAccountId),
                recipientDeviceId = ProtocolAddress.LOCAL_DEVICE_ID,
                ciphertext = cipherText,
                envelopeId = randomHexId(),
            )
            val sendToken = if (cert != null && cert.isNotEmpty()) null else token
            relayClient.sendEnvelope(sendToken, env)
        }
    }
}

/**
 * Cryptographically severs a contact: deletes all Signal Protocol sessions, peer identity keys,
 * sender keys, message history, conversation, and contact record.
 */
suspend fun Session.severContact(contactId: String, conversationId: String, relayClient: RelayClient? = null) {
    val contact = store.database.contactQueries.selectById(contactId).executeAsOneOrNull()
    if (contact != null && relayClient != null) {
        sendSeverSignal(relayClient, contact.accountId)
    }
    protocolMutex.withLock {
        if (contact != null) {
            store.protocol.sever(contact.accountId)
        }
        store.database.transaction {
            store.database.messageQueries.deleteByConversation(conversationId)
            store.database.conversationQueries.delete(conversationId)
            store.database.contactQueries.delete(contactId)
        }
    }
    if (relayClient != null) {
        runCatching { syncContactsToServer(relayClient) }
    }
    notifyChanged()
}

private suspend fun Session.processPreKeyEnvelope(
    env: MessageEnvelope,
    clock: Clock,
): PreKeyStepResult = protocolMutex.withLock {
    val peekKey = try {
        engine.peekPreKeyIdentityKey(env.ciphertext)
    } catch (_: ProtocolFailure) {
        return@withLock PreKeyStepResult.Completed(ack = true, stored = false)
    }

    val contacts = store.database.contactQueries.selectAll().executeAsList()
    if (peekKey != null) {
        // First, check if any known contact already holds this exact IdentityKey.
        val matchedContact = contacts.firstOrNull { c ->
            val knownKey = store.protocol.loadPeerIdentity(
                ProtocolAddress(c.accountId, ProtocolAddress.LOCAL_DEVICE_ID),
            )
            knownKey != null && knownKey.contentEquals(peekKey)
        }

        if (matchedContact != null) {
            val peerAddress = ProtocolAddress(matchedContact.accountId, ProtocolAddress.LOCAL_DEVICE_ID)
            return@withLock try {
                val decrypted = engine.decrypt(peerAddress, env.ciphertext)
                val payload = decodePayload(decrypted, fallbackSenderAccountId = matchedContact.accountId)
                if (payload != null && payload.senderAccountId == matchedContact.accountId) {
                    val inserted = saveIncomingMessage(
                        senderAccountId = matchedContact.accountId,
                        envelopeId = env.envelopeId,
                        body = payload.body,
                        now = clock.nowMillis(),
                    )
                    PreKeyStepResult.Completed(ack = true, stored = inserted)
                } else {
                    PreKeyStepResult.Completed(ack = true, stored = false)
                }
            } catch (_: ProtocolFailure) {
                PreKeyStepResult.Completed(ack = true, stored = false)
            }
        }

        // Unknown sender: decrypt into a temporary staging address, then verify senderAccountId
        // against the PreKeySignalMessage's authenticated IdentityKey before promoting.
        val stagingAddress = ProtocolAddress(
            "__staging__:${randomHexId()}",
            ProtocolAddress.LOCAL_DEVICE_ID,
        )
        val decrypted = try {
            engine.decrypt(stagingAddress, env.ciphertext)
        } catch (_: ProtocolFailure) {
            return@withLock PreKeyStepResult.Completed(ack = true, stored = false)
        }

        val payload = decodePayload(decrypted, fallbackSenderAccountId = null)
        val ownId = store.database.accountQueries.select().executeAsOneOrNull()?.accountId
        if (payload == null || payload.senderAccountId.isBlank() || payload.senderAccountId.trim() == ownId) {
            store.protocol.sever(stagingAddress.name)
            return@withLock PreKeyStepResult.Completed(ack = true, stored = false)
        }

        val claimedId = payload.senderAccountId.trim()
        val claimAddress = ProtocolAddress(claimedId, ProtocolAddress.LOCAL_DEVICE_ID)
        val existingKey = store.protocol.loadPeerIdentity(claimAddress)

        if (existingKey != null) {
            if (!existingKey.contentEquals(peekKey)) {
                // Identity key mismatch against an already-known peer: reject spoofing attempt.
                store.protocol.sever(stagingAddress.name)
                return@withLock PreKeyStepResult.Completed(ack = true, stored = false)
            }
            store.protocol.promoteStagingSession(
                stagingAddress,
                claimAddress,
            )
            val inserted = saveIncomingMessage(
                senderAccountId = claimedId,
                envelopeId = env.envelopeId,
                body = payload.body,
                now = clock.nowMillis(),
            )
            return@withLock PreKeyStepResult.Completed(ack = true, stored = inserted)
        }

        val pending = PendingPreKeyVerification(
            envelopeId = env.envelopeId,
            stagingAddress = stagingAddress,
            senderIdentityKey = peekKey,
            payload = payload.copy(senderAccountId = claimedId),
        )
        pendingVerifications[env.envelopeId] = pending
        return@withLock PreKeyStepResult.NeedsRelayVerification(pending)
    }

    // Fallback when engine does not implement peekPreKeyIdentityKey (e.g. test doubles).
    for (c in contacts) {
        val address = ProtocolAddress(c.accountId, ProtocolAddress.LOCAL_DEVICE_ID)
        try {
            val decrypted = engine.decrypt(address, env.ciphertext)
            val payload = decodePayload(decrypted, fallbackSenderAccountId = c.accountId)
            if (payload != null && payload.senderAccountId == c.accountId) {
                val inserted = saveIncomingMessage(
                    senderAccountId = c.accountId,
                    envelopeId = env.envelopeId,
                    body = payload.body,
                    now = clock.nowMillis(),
                )
                return@withLock PreKeyStepResult.Completed(ack = true, stored = inserted)
            }
            return@withLock PreKeyStepResult.Completed(ack = true, stored = false)
        } catch (_: ProtocolFailure.DuplicateMessage) {
            return@withLock PreKeyStepResult.Completed(ack = true, stored = false)
        } catch (_: ProtocolFailure) {
            // Try next contact
        }
    }
    PreKeyStepResult.Completed(ack = false, stored = false)
}

private suspend fun Session.completePendingVerification(
    relayClient: RelayClient,
    token: String,
    pending: PendingPreKeyVerification,
    clock: Clock,
): Boolean {
    val claimedId = pending.payload.senderAccountId
    val targetAddress = ProtocolAddress(claimedId, ProtocolAddress.LOCAL_DEVICE_ID)

    return when (val lookup = fetchBundleWithRetry(relayClient, AccountId(claimedId))) {
        is BundleLookupResult.Found -> {
            val stored = protocolMutex.withLock {
                pendingVerifications.remove(pending.envelopeId)
                val existingKey = store.protocol.loadPeerIdentity(targetAddress)
                val keyMatchesRelay = lookup.bundle.identityKey.contentEquals(pending.senderIdentityKey)
                val keyMatchesLocal = existingKey == null || existingKey.contentEquals(pending.senderIdentityKey)
                if (keyMatchesRelay && keyMatchesLocal) {
                    store.protocol.promoteStagingSession(pending.stagingAddress, targetAddress)
                    saveIncomingMessage(
                        senderAccountId = claimedId,
                        envelopeId = pending.envelopeId,
                        body = pending.payload.body,
                        now = clock.nowMillis(),
                    )
                } else {
                    store.protocol.sever(pending.stagingAddress.name)
                    false
                }
            }
            runCatching { relayClient.ackEnvelope(token, pending.envelopeId) }
            stored
        }
        BundleLookupResult.NotFound -> {
            protocolMutex.withLock {
                pendingVerifications.remove(pending.envelopeId)
                store.protocol.sever(pending.stagingAddress.name)
            }
            runCatching { relayClient.ackEnvelope(token, pending.envelopeId) }
            false
        }
        BundleLookupResult.TransientFailure -> false
    }
}

private suspend fun Session.processWhisperEnvelope(
    env: MessageEnvelope,
    clock: Clock,
): Pair<Boolean, Boolean> = protocolMutex.withLock {
    val contacts = store.database.contactQueries.selectAll().executeAsList()
    for (c in contacts) {
        val address = ProtocolAddress(c.accountId, ProtocolAddress.LOCAL_DEVICE_ID)
        if (!engine.hasSession(address)) continue
        try {
            val decrypted = engine.decrypt(address, env.ciphertext)
            val payload = decodePayload(decrypted, fallbackSenderAccountId = c.accountId)
            if (payload != null && payload.senderAccountId == c.accountId) {
                val inserted = saveIncomingMessage(
                    senderAccountId = c.accountId,
                    envelopeId = env.envelopeId,
                    body = payload.body,
                    now = clock.nowMillis(),
                )
                return@withLock true to inserted
            }
            return@withLock true to false
        } catch (_: ProtocolFailure.DuplicateMessage) {
            return@withLock true to false
        } catch (_: ProtocolFailure) {
            // Ciphertext belongs to another contact's session.
        }
    }
    // No established session could decrypt this SignalMessage.
    true to false
}

private suspend fun fetchBundleWithRetry(
    relayClient: RelayClient,
    accountId: AccountId,
): BundleLookupResult {
    repeat(2) { attempt ->
        try {
            return BundleLookupResult.Found(relayClient.fetchPreKeys(accountId))
        } catch (e: RelayException) {
            return if (e.code == ErrorCode.NOT_FOUND) {
                BundleLookupResult.NotFound
            } else {
                BundleLookupResult.TransientFailure
            }
        } catch (_: Throwable) {
            if (attempt == 0) delay(250.milliseconds)
        }
    }
    return BundleLookupResult.TransientFailure
}

private fun Session.saveIncomingMessage(
    senderAccountId: String,
    envelopeId: String,
    body: String,
    now: Long,
): Boolean {
    var inserted = false
    store.database.transaction {
        if (store.database.messageQueries.selectById(envelopeId).executeAsOneOrNull() != null) {
            return@transaction
        }
        val lookup = store.contactLookup(senderAccountId)
        val existingContact = store.database.contactQueries.selectByLookup(lookup).executeAsOneOrNull()
        val contactId = existingContact?.id ?: randomHexId()
        if (existingContact == null) {
            store.database.contactQueries.insert(
                id = contactId,
                lookup = lookup,
                accountId = senderAccountId,
                displayName = senderAccountId,
                addedAt = now,
            )
        }
        if (body == "[SEVERED]") {
            store.database.contactQueries.markSevered(now, contactId)
        }
        val existingConv = store.database.conversationQueries.selectByContact(contactId).executeAsOneOrNull()
        val convId = existingConv?.id ?: randomHexId()
        if (existingConv == null) {
            store.database.conversationQueries.insert(
                id = convId,
                contactId = contactId,
                shieldMode = true,
                createdAt = now,
            )
        }
        if (body != "[SEVERED]") {
            store.database.messageQueries.insert(
                id = envelopeId,
                conversationId = convId,
                body = body,
                outgoing = false,
                sentAt = now,
                receivedAt = now,
                state = MessageState.RECEIVED,
                translatedText = null,
                isTranslated = false
            )
        }
        inserted = true
    }
    if (inserted) notifyChanged()
    return inserted
}
