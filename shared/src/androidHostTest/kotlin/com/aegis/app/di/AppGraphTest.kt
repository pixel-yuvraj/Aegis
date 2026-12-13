package com.aegis.app.di

import app.cash.sqldelight.db.SqlDriver
import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.FakeArgon2id
import com.aegis.app.crypto.FakeKeyVault
import com.aegis.app.crypto.InMemorySlotVaultStorage
import com.aegis.app.crypto.JceAesGcm
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.duress.UnlockOutcome
import com.aegis.app.net.RelayClient
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory
import com.aegis.app.storage.HostDriverFactory
import com.aegis.wire.AccountId
import com.aegis.wire.CipherText
import com.aegis.wire.LoginRequest
import com.aegis.wire.LoginResponse
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import com.aegis.wire.RecoveryRequest
import com.aegis.wire.RegistrationRequest
import com.aegis.wire.RegistrationResponse
import com.aegis.wire.SenderCertificateResponse
import kotlinx.coroutines.runBlocking
import kotlin.test.assertIs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * [AppGraph] on the host JVM.
 *
 * This is the reason `PlatformBindings` is an interface rather than an `expect class`: login, session
 * ownership and sign-out are security logic, and they are testable here against the same doubles the
 * `SlotVault` suite uses. What is *not* covered is [AndroidPlatformBindings] — the real Keystore, the
 * real Argon2id and the two `noBackupFilesDir` paths, which need a device.
 */
class AppGraphTest {

    private val bindings = FakeBindings()
    private val graph = AppGraph(bindings)

    /** Registers both slots and discards the keys, as registration will once it exists. */
    private fun provision() =
        graph.slotVault.provision(REAL_PASSWORD.copyOf(), DURESS_PASSWORD.copyOf())
            .also { it.real.close(); it.decoy.close() }

    private fun unlock(password: CharArray): UnlockOutcome =
        graph.slotResolver.unlock(password.copyOf())

    @Test
    fun `constructing the graph builds nothing and an unprovisioned vault reports so`() {
        // Every primitive is lazy, so a cold start reaches neither the Keystore nor slots.bin
        // before something asks a question that needs them.
        assertEquals(0, bindings.keyVaultsCreated)
        assertEquals(0, bindings.storagesCreated)
        assertEquals(0, bindings.driverFactoriesCreated)

        assertFalse(graph.isProvisioned())
        assertNull(graph.session)

        // isProvisioned does read the vault file — that is what it is for — but it opens no
        // database and derives no key, so an unregistered launch costs no Argon2id.
        assertEquals(0, bindings.driverFactoriesCreated)
        assertEquals(0, bindings.argon2id.derivations.size)
    }

    @Test
    fun `the real password opens a real session`() {
        provision()
        val outcome = unlock(REAL_PASSWORD)
        val opened = assertNotNull(outcome as? UnlockOutcome.Opened)
        assertEquals(SlotId.REAL, opened.slot)

        val session = graph.signIn(opened)
        assertSame(session, graph.session)
        assertEquals(SlotId.REAL, session.slot)
        assertFalse(session.isDecoy)
        // signIn must wire an engine onto the session, over this store's protocol tables.
        assertSame(FakeSignalProtocolEngine, session.engine)

        // The store is usable, which is the whole point of the graph existing.
        session.store.database.accountQueries.upsert("aegis:5f3a91c2", "+15550001", 1)
        assertEquals("+15550001", session.store.database.accountQueries.select().executeAsOne().phoneNumber)
    }

    @Test
    fun `the duress password opens a decoy session and triggers silent kill switch`() {
        runBlocking {
            provision()
            val result = graph.login(DURESS_PASSWORD)
            val opened = assertIs<LoginResult.Opened>(result)
            assertTrue(opened.session.isDecoy)

            // Phase 5: Real alias must be silently destroyed by the duress login
            assertFalse(graph.keyVault.containsKey(SlotId.REAL.keystoreAlias))
        }
    }

    @Test
    fun `emergency wipe destroys both real and decoy keystore aliases`() {
        runBlocking {
            provision()
            assertTrue(graph.keyVault.containsKey(SlotId.REAL.keystoreAlias))
            assertTrue(graph.keyVault.containsKey(SlotId.DECOY.keystoreAlias))

            graph.triggerEmergencyWipe()

            assertNull(graph.session)
            assertFalse(graph.keyVault.containsKey(SlotId.REAL.keystoreAlias))
            assertFalse(graph.keyVault.containsKey(SlotId.DECOY.keystoreAlias))
        }
    }

    @Test
    fun `a wrong password opens nothing`() {
        provision()
        val outcome = unlock("not the password".toCharArray())
        assertTrue(outcome is UnlockOutcome.Rejected)
        assertNull(graph.session)
    }

    @Test
    fun `signing in consumes the database key`() {
        provision()
        val opened = assertNotNull(unlock(REAL_PASSWORD) as? UnlockOutcome.Opened)
        graph.signIn(opened)
        // The graph took ownership and closed it, so the root of the hierarchy is gone from memory
        // while the session's derived subkeys keep working.
        assertFailsWith<IllegalStateException> { opened.databaseKey.columnKey("message.body") }
    }

    @Test
    fun `signing in twice closes the first session`() {
        provision()
        val first = graph.signIn(assertNotNull(unlock(REAL_PASSWORD) as? UnlockOutcome.Opened))
        val second = graph.signIn(assertNotNull(unlock(DURESS_PASSWORD) as? UnlockOutcome.Opened))

        assertSame(second, graph.session)
        // Two databases must never be open at once — on a duress unlock in particular, the real
        // account's store staying open would keep its keys live behind the decoy UI.
        assertFailsWith<IllegalStateException> { first.store.contactLookup("aegis:anything") }
    }

    @Test
    fun `signing out closes the session and is idempotent`() {
        provision()
        val session = graph.signIn(assertNotNull(unlock(REAL_PASSWORD) as? UnlockOutcome.Opened))

        graph.signOut()
        assertNull(graph.session)
        assertFailsWith<IllegalStateException> { session.store.contactLookup("aegis:anything") }

        // Never throws for an absent session: a kill switch calls this and must not be blocked by
        // whatever state it finds.
        graph.signOut()
        assertNull(graph.session)
    }

    @Test
    fun `a failure to open the database still consumes the key and leaves no session`() {
        provision()
        val opened = assertNotNull(unlock(REAL_PASSWORD) as? UnlockOutcome.Opened)
        bindings.failNextDriver = true

        // The message is asserted, not just the type: closing the key also throws
        // IllegalStateException, so a bare assertFailsWith here would pass even if signIn had failed
        // for the opposite reason — consuming the key before trying to open anything.
        val thrown = assertFailsWith<IllegalStateException> { graph.signIn(opened) }
        assertEquals("driver unavailable", thrown.message)
        assertNull(graph.session)
        // The key is closed even on the failure path, so a driver error cannot leave the root key
        // alive in an object nobody holds.
        assertFailsWith<IllegalStateException> { opened.databaseKey.columnKey("message.body") }
    }

    @Test
    fun `the singletons are built once`() {
        provision()
        graph.signIn(assertNotNull(unlock(REAL_PASSWORD) as? UnlockOutcome.Opened))
        graph.signOut()
        graph.signIn(assertNotNull(unlock(REAL_PASSWORD) as? UnlockOutcome.Opened))

        assertSame(graph.slotVault, graph.slotVault)
        assertSame(graph.keyVault, graph.keyVault)
        assertEquals(1, bindings.keyVaultsCreated)
        assertEquals(1, bindings.storagesCreated)
        // The driver factory is the exception, by design: it is asked for once per session, because a
        // driver is keyed by that session's database key.
        assertEquals(2, bindings.driverFactoriesCreated)
    }

    private companion object {
        val REAL_PASSWORD = "correct horse battery staple".toCharArray()
        val DURESS_PASSWORD = "a plausible second password".toCharArray()
    }
}

/**
 * [PlatformBindings] over the host doubles.
 *
 * The Keystore and Argon2id substitutes are the existing test doubles; the AEAD is the production
 * [JceAesGcm], and the driver is in-memory SQLite through JDBC. Counters, so the "built once" and
 * "nothing forced at construction" claims are asserted rather than assumed.
 */
private class FakeBindings : PlatformBindings {

    val keyVault = FakeKeyVault()
    val argon2id = FakeArgon2id()
    private val storages = mutableMapOf<String, InMemorySlotVaultStorage>()

    var keyVaultsCreated = 0
        private set
    var storagesCreated = 0
        private set
    var driverFactoriesCreated = 0
        private set

    /** Makes the next [driverFactory] result throw, to exercise signIn's failure path. */
    var failNextDriver = false

    override fun keyVault(): KeyVault = keyVault.also { keyVaultsCreated++ }

    override fun argon2id(): Argon2id = argon2id

    override fun aead(): Aead = JceAesGcm()

    override fun slotVaultStorage(): SlotVaultStorage = slotVaultStorage("slots.bin")

    override fun slotVaultStorage(name: String): SlotVaultStorage =
        storages.getOrPut(name) { InMemorySlotVaultStorage().also { storagesCreated++ } }

    override fun driverFactory(name: String): DriverFactory {
        driverFactoriesCreated++
        if (failNextDriver) {
            failNextDriver = false
            return FailingDriverFactory
        }
        return HostDriverFactory(name)
    }

    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine =
        FakeSignalProtocolEngine

    override fun relayClient(): RelayClient = FakeRelayClient

    override fun torProvider(): com.aegis.app.net.TorProvider = FakeTorProvider
}

private object FakeTorProvider : com.aegis.app.net.TorProvider {
    override val state: kotlinx.coroutines.flow.StateFlow<com.aegis.app.net.TorStatus> =
        kotlinx.coroutines.flow.MutableStateFlow(com.aegis.app.net.TorStatus.CONNECTED)
    override val bootstrapProgress: kotlinx.coroutines.flow.StateFlow<Int> =
        kotlinx.coroutines.flow.MutableStateFlow(100)
    override fun isConnected(): Boolean = true
    override suspend fun startTor(): Boolean = true
    override suspend fun stopTor() {}
    override fun socksProxyPort(): Int = 9050
}

/**
 * A [RelayClient] that refuses to run, mirroring [FakeSignalProtocolEngine]: the graph's tests are
 * about session lifetime, and the relay is exercised where the network actually happens.
 */
private object FakeRelayClient : RelayClient {
    private fun unused(): Nothing = error("RelayClient is not exercised in AppGraphTest")
    override suspend fun register(request: RegistrationRequest): RegistrationResponse = unused()
    override suspend fun login(request: LoginRequest): LoginResponse = unused()
    override suspend fun recover(request: RecoveryRequest): LoginResponse = unused()
    override suspend fun senderCertificate(token: String): SenderCertificateResponse = unused()
    override suspend fun publishPreKeys(token: String, bundle: PreKeyBundleUpload) = unused()
    override suspend fun fetchPreKeys(accountId: AccountId): PreKeyBundleResponse = unused()
    override suspend fun sendEnvelope(token: String?, envelope: MessageEnvelope) = unused()
    override suspend fun fetchEnvelopes(token: String): List<MessageEnvelope> = unused()
    override suspend fun ackEnvelope(token: String, envelopeId: String) = unused()
    override suspend fun deleteAccount(token: String) = unused()
}

/**
 * A [SignalProtocolEngine] that refuses to run.
 *
 * [AppGraph]'s tests are about session lifetime — open, close, and ownership of the database key — and
 * never drive the protocol, whose real behaviour is libsignal's and belongs to a device test. So the
 * graph needs an engine only to *exist*, to prove `signIn` wires one onto the [Session]; every method
 * throws so that a protocol call slipping into a future lifetime test is loud rather than silently green.
 */
private object FakeSignalProtocolEngine : SignalProtocolEngine {
    private fun unused(): Nothing = error("SignalProtocolEngine is not exercised in AppGraphTest")
    override fun isRegistered(): Boolean = unused()
    override fun createIdentity(): ByteArray = unused()
    override fun identityPublicKey(): ByteArray = unused()
    override fun registrationId(): Int = unused()
    override fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload = unused()
    override fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse) = unused()
    override fun hasSession(peer: ProtocolAddress): Boolean = unused()
    override fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText = unused()
    override fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray = unused()
}

/** Stands in for a device that cannot open the database at all — a corrupt file, or a missing `.so`. */
private object FailingDriverFactory : DriverFactory {
    override fun open(sqlCipherKey: ByteArray): SqlDriver = error("driver unavailable")
}
