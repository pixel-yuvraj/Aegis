package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.FakeArgon2id
import com.aegis.app.crypto.FakeKeyVault
import com.aegis.app.crypto.InMemorySlotVaultStorage
import com.aegis.app.crypto.JceAesGcm
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.net.RelayClient
import com.aegis.app.net.RelayException
import com.aegis.app.net.TorProvider
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.protocol.ProtocolFailure
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory
import com.aegis.app.storage.HostDriverFactory
import com.aegis.wire.AccountId
import com.aegis.wire.CipherText
import com.aegis.wire.CipherTextType
import com.aegis.wire.ErrorCode
import com.aegis.wire.KyberPreKeyPayload
import com.aegis.wire.LoginRequest
import com.aegis.wire.LoginResponse
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.OneTimePreKeyPayload
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import com.aegis.wire.RecoveryRequest
import com.aegis.wire.RegistrationRequest
import com.aegis.wire.RegistrationResponse
import com.aegis.wire.SenderCertificateResponse
import com.aegis.wire.SignedPreKeyPayload
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Host integration tests for first-time contact messaging, unknown-sender verification,
 * staging-session promotion, anti-spoofing, and bidirectional reply without requiring the
 * receiver to add the sender first.
 */
class FirstContactMessagingTest {

    @Test
    fun `receiver receives first message and can reply before manually adding sender`() = runBlocking {
        val relay = InMemoryRelay()
        val aliceGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x11))
        val bobGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x22))

        val aliceReg = assertIs<RegistrationResult.Registered>(
            aliceGraph.register(PASS, DURESS, "+10000000001"),
        )
        val bobReg = assertIs<RegistrationResult.Registered>(
            bobGraph.register(PASS, DURESS, "+10000000002"),
        )
        val aliceSession = assertNotNull(aliceGraph.session)
        val bobSession = assertNotNull(bobGraph.session)

        // Alice adds Bob; Bob has NOT added Alice yet.
        val addOutcome = aliceSession.addOrUpdateContact(relay, bobReg.accountId.value, "Bob")
        val ready = assertIs<AddContactOutcome.Ready>(addOutcome)
        assertEquals("Bob", ready.displayName)

        // Alice sends a message to Bob.
        aliceSession.sendMessage(relay, ready.conversationId, "Hey Bob, first message!")

        // Bob syncs without having added Alice.
        val received = bobSession.syncMessages(relay)
        assertEquals(1, received)

        // Bob now has Alice in contacts + conversation + the decrypted message, and the envelope is acked.
        val bobContacts = bobSession.store.database.contactQueries.selectAll().executeAsList()
        assertEquals(1, bobContacts.size)
        val aliceOnBob = bobContacts.single()
        assertEquals(aliceReg.accountId.value, aliceOnBob.accountId)

        val bobConv = assertNotNull(
            bobSession.store.database.conversationQueries.selectByContact(aliceOnBob.id).executeAsOneOrNull(),
        )
        val bobMsgs = bobSession.store.database.messageQueries.selectByConversation(bobConv.id).executeAsList()
        assertEquals(1, bobMsgs.size)
        assertEquals("Hey Bob, first message!", bobMsgs.single().body)
        assertFalse(bobMsgs.single().outgoing)

        // Staging session was promoted cleanly and no staging residue remains.
        assertTrue(bobSession.engine.hasSession(ProtocolAddress(aliceReg.accountId.value, 1)))
        assertEquals(0, relay.pendingCount(bobReg.accountId.value))

        // Bob can immediately reply to Alice without scanning Alice's QR code.
        bobSession.sendMessage(relay, bobConv.id, "Got it loud and clear, Alice!")
        val aliceReceived = aliceSession.syncMessages(relay)
        assertEquals(1, aliceReceived)

        val aliceMsgs = aliceSession.store.database.messageQueries
            .selectByConversation(ready.conversationId)
            .executeAsList()
        assertEquals(2, aliceMsgs.size)
        assertEquals("Got it loud and clear, Alice!", aliceMsgs[1].body)
        assertFalse(aliceMsgs[1].outgoing)
    }

    @Test
    fun `multiple pre-reply messages from unknown sender are all delivered in one sync`() = runBlocking {
        val relay = InMemoryRelay()
        val aliceGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x11))
        val bobGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x22))

        assertIs<RegistrationResult.Registered>(aliceGraph.register(PASS, DURESS, "+10000000001"))
        val bobReg = assertIs<RegistrationResult.Registered>(bobGraph.register(PASS, DURESS, "+10000000002"))
        val aliceSession = assertNotNull(aliceGraph.session)
        val bobSession = assertNotNull(bobGraph.session)

        val ready = assertIs<AddContactOutcome.Ready>(
            aliceSession.addOrUpdateContact(relay, bobReg.accountId.value, "Bob"),
        )
        aliceSession.sendMessage(relay, ready.conversationId, "First")
        aliceSession.sendMessage(relay, ready.conversationId, "Second")

        assertEquals(2, bobSession.syncMessages(relay))

        val bobConv = bobSession.store.database.conversationQueries.selectAll().executeAsList().single()
        val msgs = bobSession.store.database.messageQueries.selectByConversation(bobConv.id).executeAsList()
        assertEquals(listOf("First", "Second"), msgs.map { it.body })
    }

    @Test
    fun `spoofed senderAccountId with mismatched relay identity key is rejected and cleaned up`() = runBlocking {
        val relay = InMemoryRelay()
        val aliceGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x11))
        val bobGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x22))
        val eveGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x33))

        val aliceReg = assertIs<RegistrationResult.Registered>(aliceGraph.register(PASS, DURESS, "+10000000001"))
        val bobReg = assertIs<RegistrationResult.Registered>(bobGraph.register(PASS, DURESS, "+10000000002"))
        assertIs<RegistrationResult.Registered>(eveGraph.register(PASS, DURESS, "+10000000003"))

        val bobSession = assertNotNull(bobGraph.session)
        val eveSession = assertNotNull(eveGraph.session)

        // Eve adds Bob, then manually crafts a ciphertext encrypted with Eve's key that claims to be Alice.
        eveSession.addOrUpdateContact(relay, bobReg.accountId.value, "Bob")
        val forgedPayload = """{"v":1,"senderAccountId":"${aliceReg.accountId.value}","body":"I am Alice!","kind":"chat"}"""
            .encodeToByteArray()
        val forgedCipher = eveSession.engine.encrypt(ProtocolAddress(bobReg.accountId.value, 1), forgedPayload)
        relay.sendEnvelope(
            eveSession.relayToken!!,
            MessageEnvelope(bobReg.accountId, 1, forgedCipher, "forged-env-1"),
        )

        val received = bobSession.syncMessages(relay)
        assertEquals(0, received)
        assertEquals(0, bobSession.store.database.contactQueries.selectAll().executeAsList().size)
        assertNull(bobSession.store.protocol.loadPeerIdentity(ProtocolAddress(aliceReg.accountId.value, 1)))
        assertEquals(0, relay.pendingCount(bobReg.accountId.value))
    }

    @Test
    fun `spoofed senderAccountId against an already-known contact is rejected even if relay lies`() = runBlocking {
        val relay = InMemoryRelay()
        val aliceGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x11))
        val bobGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x22))
        val eveGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x33))

        val aliceReg = assertIs<RegistrationResult.Registered>(aliceGraph.register(PASS, DURESS, "+10000000001"))
        val bobReg = assertIs<RegistrationResult.Registered>(bobGraph.register(PASS, DURESS, "+10000000002"))
        val eveReg = assertIs<RegistrationResult.Registered>(eveGraph.register(PASS, DURESS, "+10000000003"))

        val bobSession = assertNotNull(bobGraph.session)
        val eveSession = assertNotNull(eveGraph.session)

        // Bob already added Alice (pinned Alice's real IK = 0x11).
        val bobAlice = assertIs<AddContactOutcome.Ready>(
            bobSession.addOrUpdateContact(relay, aliceReg.accountId.value, "Alice"),
        )
        val alicePinnedKey = assertNotNull(
            bobSession.store.protocol.loadPeerIdentity(ProtocolAddress(aliceReg.accountId.value, 1)),
        )

        // Even if the relay were compromised and swapped Alice's published key to Eve's key,
        // Bob must reject Eve's forged message claiming to be Alice.
        relay.bundles[aliceReg.accountId.value] = relay.bundles[eveReg.accountId.value]!!
        eveSession.addOrUpdateContact(relay, bobReg.accountId.value, "Bob")
        val forgedPayload = """{"v":1,"senderAccountId":"${aliceReg.accountId.value}","body":"Key swap!","kind":"chat"}"""
            .encodeToByteArray()
        val forgedCipher = eveSession.engine.encrypt(ProtocolAddress(bobReg.accountId.value, 1), forgedPayload)
        relay.sendEnvelope(
            eveSession.relayToken!!,
            MessageEnvelope(bobReg.accountId, 1, forgedCipher, "forged-env-2"),
        )

        assertEquals(0, bobSession.syncMessages(relay))
        assertEquals(
            0,
            bobSession.store.database.messageQueries.selectByConversation(bobAlice.conversationId).executeAsList().size,
        )
        assertContentEquals(
            alicePinnedKey,
            bobSession.store.protocol.loadPeerIdentity(ProtocolAddress(aliceReg.accountId.value, 1)),
        )
    }

    @Test
    fun `adding own account is rejected and adding an already-auto-created contact preserves session and updates name`() = runBlocking {
        val relay = InMemoryRelay()
        val aliceGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x11))
        val bobGraph = AppGraph(SimulatedBindings(relay, seedByte = 0x22))

        val aliceReg = assertIs<RegistrationResult.Registered>(aliceGraph.register(PASS, DURESS, "+10000000001"))
        val bobReg = assertIs<RegistrationResult.Registered>(bobGraph.register(PASS, DURESS, "+10000000002"))
        val aliceSession = assertNotNull(aliceGraph.session)
        val bobSession = assertNotNull(bobGraph.session)

        // Self-add rejected.
        assertIs<AddContactOutcome.Error>(bobSession.addOrUpdateContact(relay, bobReg.accountId.value))

        // Alice messages Bob first -> Bob auto-creates Alice with accountId as display name.
        val aliceReady = assertIs<AddContactOutcome.Ready>(aliceSession.addOrUpdateContact(relay, bobReg.accountId.value))
        aliceSession.sendMessage(relay, aliceReady.conversationId, "Hi!")
        assertEquals(1, bobSession.syncMessages(relay))

        // Bob then scans/adds Alice with a friendly displayName; existing session & messages remain intact.
        val bobUpdated = assertIs<AddContactOutcome.Ready>(
            bobSession.addOrUpdateContact(relay, aliceReg.accountId.value, "Alice"),
        )
        assertEquals("Alice", bobUpdated.displayName)
        val msgs = bobSession.store.database.messageQueries
            .selectByConversation(bobUpdated.conversationId)
            .executeAsList()
        assertEquals(listOf("Hi!"), msgs.map { it.body })
    }

    private companion object {
        val PASS = "password123".toCharArray()
        val DURESS = "duress123".toCharArray()
    }
}

private class SimulatedBindings(
    private val relay: RelayClient,
    private val seedByte: Byte,
) : PlatformBindings {
    private val storeRef = mutableListOf<ProtocolStore>()
    override fun keyVault(): KeyVault = FakeKeyVault()
    override fun argon2id(): Argon2id = FakeArgon2id()
    override fun aead(): Aead = JceAesGcm()
    override fun slotVaultStorage(): SlotVaultStorage = InMemorySlotVaultStorage()
    override fun driverFactory(name: String): DriverFactory = HostDriverFactory(name)
    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine {
        storeRef += store
        return SimulatedSignalEngine(store, seedByte)
    }
    override fun relayClient(): RelayClient = relay
    override fun torProvider(): TorProvider = object : TorProvider {
        override val state: kotlinx.coroutines.flow.StateFlow<com.aegis.app.net.TorStatus> =
            kotlinx.coroutines.flow.MutableStateFlow(com.aegis.app.net.TorStatus.CONNECTED)
        override val bootstrapProgress: kotlinx.coroutines.flow.StateFlow<Int> =
            kotlinx.coroutines.flow.MutableStateFlow(100)
        override fun isConnected(): Boolean = true
        override suspend fun startTor(): Boolean = true
        override suspend fun stopTor() {}
        override fun socksProxyPort(): Int = 9050
    }
}

/**
 * Simulates libsignal's PQXDH PreKeySignalMessage + Double Ratchet behavior over [ProtocolStore]
 * so host tests exercise staging decryption, `peekPreKeyIdentityKey`, `promoteStagingSession`,
 * `savePeerIdentity`, and `SignalMessage` decryption without native JNI libs.
 */
private class SimulatedSignalEngine(
    private val store: ProtocolStore,
    private val seedByte: Byte,
) : SignalProtocolEngine {

    private val ownPubKey = ByteArray(33) { idx -> if (idx == 0) 0x05 else seedByte }

    override fun isRegistered(): Boolean = store.hasOwnIdentity()

    override fun createIdentity(): ByteArray {
        if (store.hasOwnIdentity()) throw ProtocolFailure.AlreadyRegistered()
        store.storeOwnIdentity(ownPubKey.copyOf(), 100 + seedByte.toInt())
        return ownPubKey.copyOf()
    }

    override fun identityPublicKey(): ByteArray {
        if (!store.hasOwnIdentity()) throw ProtocolFailure.NotRegistered()
        return ownPubKey.copyOf()
    }

    override fun registrationId(): Int = 100 + seedByte.toInt()

    override fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload = PreKeyBundleUpload(
        registrationId = registrationId(),
        deviceId = ProtocolAddress.LOCAL_DEVICE_ID,
        identityKey = ownPubKey.copyOf(),
        signedPreKey = SignedPreKeyPayload(1, ByteArray(33) { seedByte }, ByteArray(64) { seedByte }),
        kyberPreKey = KyberPreKeyPayload(1, ByteArray(32) { seedByte }, ByteArray(64) { seedByte }),
        oneTimePreKeys = List(oneTimePreKeyCount) { OneTimePreKeyPayload(it + 1, ByteArray(33) { seedByte }) },
    )

    override fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse) {
        store.savePeerIdentity(peer, bundle.identityKey)
        // Session state: "OUTGOING:<peerPubKey>" (has not received reply yet)
        store.storeSession(peer, byteArrayOf(MODE_PREKEY) + bundle.identityKey)
    }

    override fun hasSession(peer: ProtocolAddress): Boolean = store.containsSession(peer)

    override fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText {
        val session = store.loadSession(peer) ?: throw ProtocolFailure.NoSession()
        val mode = session[0]
        return if (mode == MODE_PREKEY) {
            // Wire layout: [ownIdentityKey (33 bytes)] + plaintext
            CipherText(CipherTextType.PREKEY, ownPubKey + plaintext)
        } else {
            // Wire layout: [ownIdentityKey (33 bytes)] + plaintext
            CipherText(CipherTextType.MESSAGE, ownPubKey + plaintext)
        }
    }

    override fun peekPreKeyIdentityKey(ciphertext: CipherText): ByteArray? {
        if (ciphertext.type != CipherTextType.PREKEY) return null
        if (ciphertext.body.size < 33) throw ProtocolFailure.UndecryptableMessage()
        return ciphertext.body.copyOfRange(0, 33)
    }

    override fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray {
        if (ciphertext.body.size < 33) throw ProtocolFailure.UndecryptableMessage()
        val senderKey = ciphertext.body.copyOfRange(0, 33)
        val payload = ciphertext.body.copyOfRange(33, ciphertext.body.size)
        val known = store.loadPeerIdentity(peer)
        if (known != null && !known.contentEquals(senderKey)) {
            throw ProtocolFailure.UntrustedIdentity()
        }
        return when (ciphertext.type) {
            CipherTextType.PREKEY -> {
                store.savePeerIdentity(peer, senderKey)
                store.storeSession(peer, byteArrayOf(MODE_ESTABLISHED) + senderKey)
                payload
            }
            CipherTextType.MESSAGE -> {
                if (!store.containsSession(peer)) throw ProtocolFailure.NoSession()
                store.storeSession(peer, byteArrayOf(MODE_ESTABLISHED) + senderKey)
                payload
            }
        }
    }

    private companion object {
        const val MODE_PREKEY: Byte = 1
        const val MODE_ESTABLISHED: Byte = 2
    }
}

private class InMemoryRelay : RelayClient {
    val bundles = mutableMapOf<String, PreKeyBundleUpload>()
    private val envelopes = mutableMapOf<String, MutableList<MessageEnvelope>>()
    private var counter = 0

    fun pendingCount(accountId: String): Int = envelopes[accountId]?.size ?: 0

    override suspend fun register(request: RegistrationRequest): RegistrationResponse {
        val id = "aegis:${++counter}_${request.usernameHash.take(8)}"
        val token = "tok-$id"
        return RegistrationResponse(AccountId(id), "rec-$counter", token, Long.MAX_VALUE, false)
    }

    override suspend fun login(request: LoginRequest): LoginResponse = error("unused")
    override suspend fun recover(request: RecoveryRequest): LoginResponse = error("unused")
    override suspend fun senderCertificate(token: String): SenderCertificateResponse = error("unused")

    override suspend fun publishPreKeys(token: String, bundle: PreKeyBundleUpload) {
        val id = token.removePrefix("tok-")
        bundles[id] = bundle
    }

    override suspend fun fetchPreKeys(accountId: AccountId): PreKeyBundleResponse {
        val bundle = bundles[accountId.value] ?: throw RelayException(ErrorCode.NOT_FOUND, null)
        val ot = bundle.oneTimePreKeys.firstOrNull()
        if (ot != null) {
            bundles[accountId.value] = bundle.copy(oneTimePreKeys = bundle.oneTimePreKeys - ot)
        }
        return PreKeyBundleResponse(
            bundle.registrationId,
            bundle.deviceId,
            bundle.identityKey,
            bundle.signedPreKey,
            bundle.kyberPreKey,
            ot,
        )
    }

    override suspend fun sendEnvelope(token: String?, envelope: MessageEnvelope) {
        val list = envelopes.getOrPut(envelope.recipient.value) { mutableListOf() }
        if (list.none { it.envelopeId == envelope.envelopeId }) {
            list.add(envelope)
        }
    }

    override suspend fun fetchEnvelopes(token: String): List<MessageEnvelope> {
        val id = token.removePrefix("tok-")
        return envelopes[id]?.toList() ?: emptyList()
    }

    override suspend fun ackEnvelope(token: String, envelopeId: String) {
        val id = token.removePrefix("tok-")
        envelopes[id]?.removeAll { it.envelopeId == envelopeId }
    }

    override suspend fun deleteAccount(token: String) {}
}
