package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.FakeArgon2id
import com.aegis.app.crypto.FakeKeyVault
import com.aegis.app.crypto.InMemorySlotVaultStorage
import com.aegis.app.crypto.JceAesGcm
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.net.RelayClient
import com.aegis.app.net.RelayException
import com.aegis.app.protocol.ProtocolAddress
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
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [AppGraph.register] and [AppGraph.login] against recording fakes — the orchestration, not the
 * platform halves. The relay and the engine are substitutes (like every other host test), so what is
 * covered is the *flow*: provision the vault, open the session, send the right request to the relay,
 * publish the prekeys, and return the recovery code without retaining it.
 *
 * Test methods are block-bodied (not `= runBlocking { ... }`) because JUnit4 rejects a `@Test`
 * method whose JVM return type is not `void` — an expression body that ends in `assertIs` infers a
 * value return type.
 */
class RegistrationFlowTest {

    private val bindings = FlowBindings()
    private val graph = AppGraph(bindings)

    @Test
    fun `register provisions the vault, opens a session, and publishes prekeys`() {
        runBlocking {
            val result = graph.register("alice", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000")

            assertIs<RegistrationResult.Registered>(result)
            assertEquals("aegis:test", result.accountId.value)
            assertEquals("recovery-code", result.recoveryCode)

            // A session is open over the real slot, and the engine is the one bindings provided.
            val session = assertNotNull(graph.session)
            assertEquals(SlotId.REAL, session.slot)
            assertEquals(WorkingEngine, session.engine)

            // The relay saw exactly one register carrying the minted identity key, and one publish.
            assertEquals(1, bindings.relay.registered.size)
            val request = bindings.relay.registered.single()
            assertEquals("alice", request.username)
            assertEquals("+919000000000", request.phoneNumber)
            assertTrue(request.identityPublicKey.isNotEmpty())
            assertTrue(request.passwordAuthenticator.isNotEmpty())
            assertEquals(1, bindings.relay.published.size)
            assertEquals(20, bindings.relay.published.single().oneTimePreKeys.size)
        }
    }

    @Test
    fun `register refuses a second local account`() {
        runBlocking {
            assertIs<RegistrationResult.Registered>(graph.register("alice", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000"))
            val second = graph.register("bob", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000")
            assertIs<RegistrationResult.AlreadyProvisioned>(second)
            // Nothing on the wire for the refused attempt.
            assertEquals(1, bindings.relay.registered.size)
        }
    }

    @Test
    fun `register rejects equal real and duress passwords`() {
        runBlocking {
            val result = graph.register("alice", REAL_PASSWORD, REAL_PASSWORD, "+919000000000")
            assertIs<RegistrationResult.InvalidInput>(result)
            assertNull(graph.session)
        }
    }

    @Test
    fun `register failure leaves nothing open`() {
        runBlocking {
            bindings.relay.failRegister = true
            val result = graph.register("alice", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000")
            assertIs<RegistrationResult.Failed>(result)
            assertNull(graph.session)
        }
    }

    @Test
    fun `login opens the local session and fetches a relay token`() {
        runBlocking {
            assertIs<RegistrationResult.Registered>(graph.register("alice", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000"))
            graph.signOut()

            val result = graph.login("alice", REAL_PASSWORD)
            val opened = assertIs<LoginResult.Opened>(result)
            assertNotNull(graph.session)
            assertEquals("token-1", opened.relayToken)
            assertEquals(1, bindings.relay.logins.size)
            assertEquals("alice", bindings.relay.logins.single().username)
        }
    }

    @Test
    fun `login with the wrong password is rejected and touches the relay`() {
        runBlocking {
            assertIs<RegistrationResult.Registered>(graph.register("alice", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000"))
            graph.signOut()

            val result = graph.login("alice", "wrong password".toCharArray())
            assertIs<LoginResult.Rejected>(result)
            assertNull(graph.session)
            // The relay must not see a login the device already rejected.
            assertEquals(0, bindings.relay.logins.size)
        }
    }

    @Test
    fun `login still opens when the relay is unreachable`() {
        runBlocking {
            assertIs<RegistrationResult.Registered>(graph.register("alice", REAL_PASSWORD, DURESS_PASSWORD, "+919000000000"))
            graph.signOut()
            bindings.relay.failLogin = true

            val result = graph.login("alice", REAL_PASSWORD)
            val opened = assertIs<LoginResult.Opened>(result)
            assertNull(opened.relayToken) // null, not an exception — the local account must stay usable.
            assertNotNull(graph.session)
        }
    }

    private companion object {
        val REAL_PASSWORD = "correct horse battery staple".toCharArray()
        val DURESS_PASSWORD = "a plausible second password".toCharArray()
    }
}

/** [PlatformBindings] over recording host doubles; the relay and engine do real-shaped work. */
private class FlowBindings : PlatformBindings {
    val relay = RecordingRelayClient()

    override fun keyVault(): KeyVault = FakeKeyVault()
    override fun argon2id(): Argon2id = FakeArgon2id()
    override fun aead(): Aead = JceAesGcm()
    override fun slotVaultStorage(): SlotVaultStorage = InMemorySlotVaultStorage()
    override fun driverFactory(name: String): DriverFactory = HostDriverFactory(name)
    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine = WorkingEngine
    override fun relayClient(): RelayClient = relay
    override fun torProvider(): com.aegis.app.net.TorProvider = FlowTorProvider
}

private object FlowTorProvider : com.aegis.app.net.TorProvider {
    override fun isConnected(): Boolean = true
    override suspend fun startTor(): Boolean = true
    override suspend fun stopTor() {}
    override fun socksProxyPort(): Int = 9050
}

/** Records what the relay was asked, and answers with fixed values; flags force failures. */
private class RecordingRelayClient : RelayClient {
    val registered = mutableListOf<RegistrationRequest>()
    val logins = mutableListOf<LoginRequest>()
    val published = mutableListOf<PreKeyBundleUpload>()
    var failRegister = false
    var failLogin = false

    override suspend fun register(request: RegistrationRequest): RegistrationResponse {
        if (failRegister) throw RelayException(ErrorCode.SERVER_ERROR, null)
        registered += request
        return RegistrationResponse(
            accountId = AccountId("aegis:test"),
            recoveryCode = "recovery-code",
            sessionToken = "token-1",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            genesis = false,
        )
    }

    override suspend fun login(request: LoginRequest): LoginResponse {
        if (failLogin) throw RelayException(ErrorCode.SERVER_ERROR, null)
        logins += request
        return LoginResponse(AccountId("aegis:test"), "token-1", System.currentTimeMillis() + 60_000)
    }

    override suspend fun recover(request: RecoveryRequest): LoginResponse = error("unused")
    override suspend fun senderCertificate(token: String): SenderCertificateResponse = error("unused")
    override suspend fun publishPreKeys(token: String, bundle: PreKeyBundleUpload) { published += bundle }
    override suspend fun fetchPreKeys(accountId: AccountId): PreKeyBundleResponse = error("unused")
    override suspend fun sendEnvelope(token: String, envelope: MessageEnvelope) = error("unused")
    override suspend fun fetchEnvelopes(token: String): List<MessageEnvelope> = error("unused")
    override suspend fun ackEnvelope(token: String, envelopeId: String) = error("unused")
    override suspend fun deleteAccount(token: String) = error("unused")
}

/** A [SignalProtocolEngine] that mints real-shaped keys, so registration can publish them. */
private object WorkingEngine : SignalProtocolEngine {
    override fun isRegistered(): Boolean = true
    override fun createIdentity(): ByteArray = ByteArray(32) { 1 }
    override fun identityPublicKey(): ByteArray = ByteArray(32) { 1 }
    override fun registrationId(): Int = 42
    override fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload = PreKeyBundleUpload(
        registrationId = 42,
        deviceId = 1,
        identityKey = ByteArray(32) { 1 },
        signedPreKey = SignedPreKeyPayload(1, ByteArray(32) { 2 }, ByteArray(64) { 3 }),
        kyberPreKey = KyberPreKeyPayload(1, ByteArray(32) { 4 }, ByteArray(64) { 5 }),
        oneTimePreKeys = List(oneTimePreKeyCount) { OneTimePreKeyPayload(it + 1, ByteArray(32) { (it + 6).toByte() }) },
    )
    override fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse) = error("unused")
    override fun hasSession(peer: ProtocolAddress): Boolean = error("unused")
    override fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText =
        CipherText(CipherTextType.MESSAGE, plaintext)
    override fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray = ciphertext.body
}
