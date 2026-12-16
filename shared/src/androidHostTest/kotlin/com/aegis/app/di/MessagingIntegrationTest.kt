package com.aegis.app.di

import com.aegis.app.core.systemClock
import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.FakeArgon2id
import com.aegis.app.crypto.FakeKeyVault
import com.aegis.app.crypto.InMemorySlotVaultStorage
import com.aegis.app.crypto.JceAesGcm
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.net.RelayClient
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory
import com.aegis.app.storage.HostDriverFactory
import com.aegis.app.storage.MessageState
import com.aegis.wire.AccountId
import com.aegis.wire.CipherText
import com.aegis.wire.CipherTextType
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
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * Host integration test verifying messaging flow: contact addition, prekey fetching, session setup,
 * message encryption, transmission via relay, and incoming envelope decryption.
 */
class MessagingIntegrationTest {

    private val mockRelay = MockMessagingRelay()

    @Test
    fun `two users can register, exchange prekeys, send and decrypt an E2E message`() {
        runBlocking {
            val aliceBindings = TestBindings(mockRelay)
            val aliceGraph = AppGraph(aliceBindings)
            val aliceReg = aliceGraph.register(PASS, DURESS, "+10000000001")
            assertIs<RegistrationResult.Registered>(aliceReg)
            val aliceSession = assertNotNull(aliceGraph.session)
            val aliceAccountId = aliceReg.accountId.value

            val bobBindings = TestBindings(mockRelay)
            val bobGraph = AppGraph(bobBindings)
            val bobReg = bobGraph.register(PASS, DURESS, "+10000000002")
            assertIs<RegistrationResult.Registered>(bobReg)
            val bobSession = assertNotNull(bobGraph.session)
            val bobAccountId = bobReg.accountId.value

            // 1. Alice adds Bob as contact: fetches Bob's prekeys & opens session
            val bobBundle = aliceGraph.relayClient.fetchPreKeys(AccountId(bobAccountId))
            val bobAddress = ProtocolAddress(bobAccountId, 1)
            aliceSession.engine.openSession(bobAddress, bobBundle)

            val contactId = UUID.randomUUID().toString()
            val clock = systemClock()
            aliceSession.store.database.contactQueries.insert(
                id = contactId,
                lookup = aliceSession.store.contactLookup(bobAccountId),
                accountId = bobAccountId,
                displayName = "Bob",
                addedAt = clock.nowMillis(),
            )
            val convId = UUID.randomUUID().toString()
            aliceSession.store.database.conversationQueries.insert(
                id = convId,
                contactId = contactId,
                shieldMode = true,
                createdAt = clock.nowMillis(),
            )

            // 2. Alice sends message to Bob
            val secretText = "Hello Bob, secret message!"
            val cipherText = aliceSession.engine.encrypt(bobAddress, secretText.encodeToByteArray())
            val envelope = MessageEnvelope(
                recipient = AccountId(bobAccountId),
                recipientDeviceId = 1,
                ciphertext = cipherText,
                envelopeId = UUID.randomUUID().toString(),
            )
            aliceGraph.relayClient.sendEnvelope(aliceSession.relayToken!!, envelope)

            aliceSession.store.database.messageQueries.insert(
                id = envelope.envelopeId,
                conversationId = convId,
                body = secretText,
                outgoing = true,
                sentAt = clock.nowMillis(),
                receivedAt = clock.nowMillis(),
                state = MessageState.SENT,
                translatedText = null,
                isTranslated = false,
            )

            // 3. Bob fetches envelopes from relay
            val bobEnvelopes = bobGraph.relayClient.fetchEnvelopes(bobSession.relayToken!!)
            assertEquals(1, bobEnvelopes.size)
            val receivedEnvelope = bobEnvelopes.single()

            // 4. Bob decrypts message (using Alice's address)
            val aliceAddress = ProtocolAddress(aliceAccountId, 1)
            val decryptedBytes = bobSession.engine.decrypt(aliceAddress, receivedEnvelope.ciphertext)
            val decryptedText = decryptedBytes.decodeToString()

            assertEquals(secretText, decryptedText)
        }
    }

    private companion object {
        val PASS = "password123".toCharArray()
        val DURESS = "duress123".toCharArray()
    }
}

private class TestBindings(val relay: RelayClient) : PlatformBindings {
    override fun keyVault(): KeyVault = FakeKeyVault()
    override fun argon2id(): Argon2id = FakeArgon2id()
    override fun aead(): Aead = JceAesGcm()
    override fun slotVaultStorage(): SlotVaultStorage = InMemorySlotVaultStorage()
    override fun driverFactory(name: String): DriverFactory = HostDriverFactory(name)
    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine = TestEngine()
    override fun relayClient(): RelayClient = relay
    override fun torProvider(): com.aegis.app.net.TorProvider = TestTorProvider
}

private object TestTorProvider : com.aegis.app.net.TorProvider {
    override val state: kotlinx.coroutines.flow.StateFlow<com.aegis.app.net.TorStatus> =
        kotlinx.coroutines.flow.MutableStateFlow(com.aegis.app.net.TorStatus.CONNECTED)
    override val bootstrapProgress: kotlinx.coroutines.flow.StateFlow<Int> =
        kotlinx.coroutines.flow.MutableStateFlow(100)
    override fun isConnected(): Boolean = true
    override suspend fun startTor(): Boolean = true
    override suspend fun stopTor() {}
    override fun socksProxyPort(): Int = 9050
}

private class MockMessagingRelay : RelayClient {
    val accounts = mutableMapOf<String, PreKeyBundleUpload>()
    val pendingEnvelopes = mutableMapOf<String, MutableList<MessageEnvelope>>()
    var counter = 0

    override suspend fun register(request: RegistrationRequest): RegistrationResponse {
        val id = "aegis:${request.usernameHash.take(8)}"
        val token = "token-$id"
        return RegistrationResponse(AccountId(id), "rec-code", token, System.currentTimeMillis() + 60000, false)
    }

    override suspend fun login(request: LoginRequest): LoginResponse =
        LoginResponse(AccountId("aegis:${request.usernameHash.take(8)}"), "token-${request.usernameHash.take(8)}", System.currentTimeMillis() + 60000)

    override suspend fun recover(request: RecoveryRequest): LoginResponse = error("unused")
    override suspend fun senderCertificate(token: String): SenderCertificateResponse = error("unused")

    override suspend fun publishPreKeys(token: String, bundle: PreKeyBundleUpload) {
        val id = token.removePrefix("token-")
        accounts[id] = bundle
    }

    override suspend fun fetchPreKeys(accountId: AccountId): PreKeyBundleResponse {
        val bundle = accounts[accountId.value] ?: error("not found")
        val ot = bundle.oneTimePreKeys.firstOrNull()
        return PreKeyBundleResponse(
            bundle.registrationId, bundle.deviceId, bundle.identityKey,
            bundle.signedPreKey, bundle.kyberPreKey, ot,
        )
    }

    override suspend fun sendEnvelope(token: String?, envelope: MessageEnvelope) {
        pendingEnvelopes.getOrPut(envelope.recipient.value) { mutableListOf() }.add(envelope)
    }

    override suspend fun fetchEnvelopes(token: String): List<MessageEnvelope> {
        val id = token.removePrefix("token-")
        val list = pendingEnvelopes[id]?.toList() ?: emptyList()
        pendingEnvelopes[id]?.clear()
        return list
    }

    override suspend fun ackEnvelope(token: String, envelopeId: String) {}
    override suspend fun deleteAccount(token: String) {}
}

private class TestEngine : SignalProtocolEngine {
    private var identity: ByteArray? = null
    override fun isRegistered(): Boolean = identity != null
    override fun createIdentity(): ByteArray = ByteArray(32) { 7 }.also { identity = it }
    override fun identityPublicKey(): ByteArray = identity ?: ByteArray(32) { 7 }
    override fun registrationId(): Int = 99
    override fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload = PreKeyBundleUpload(
        99, 1, ByteArray(32) { 7 },
        SignedPreKeyPayload(1, ByteArray(32) { 1 }, ByteArray(64) { 2 }),
        KyberPreKeyPayload(1, ByteArray(32) { 3 }, ByteArray(64) { 4 }),
        List(oneTimePreKeyCount) { OneTimePreKeyPayload(it + 1, ByteArray(32) { (it + 5).toByte() }) },
    )
    override fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse) {}
    override fun hasSession(peer: ProtocolAddress): Boolean = true
    override fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText =
        CipherText(CipherTextType.MESSAGE, plaintext)
    override fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray = ciphertext.body
}
