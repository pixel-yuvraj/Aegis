package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVault
import com.aegis.app.duress.SlotResolver
import com.aegis.app.duress.UnlockOutcome
import com.aegis.app.net.PasswordAuthenticator
import com.aegis.app.net.RelayClient
import com.aegis.app.net.RelayException
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.AegisStore
import com.aegis.wire.AccountId
import com.aegis.wire.LoginRequest
import com.aegis.wire.RegistrationRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex

/**
 * The object graph (decision D6).
 *
 * Manual constructor DI: one class, built once at startup from a [PlatformBindings], holding the
 * long-lived singletons and the current [Session]. No Koin, no Hilt, no reflection and no runtime
 * graph — a phase 6 auditor can read every edge of it in this file.
 *
 * ## What it owns
 *
 * Two lifetimes, deliberately separated. The primitives and the [SlotVault] live as long as the
 * process, because they hold no plaintext and no unwrapped key. The [Session] — an open database and
 * its derived keys — lives from unlock to lock, and is the only part that holds key material.
 * [signOut] ends exactly that part.
 *
 * ## Threading
 *
 * Not thread-safe, and not made to look as though it is. [signIn] and [signOut] mutate [session] and
 * must be called from one thread; on Android that is the main thread. A lock here would suggest the
 * session can be swapped underneath a screen that is reading from it, which is not a situation this
 * app should have. Unlock itself is slow — Argon2id, twice — so a caller has to move it off the main
 * thread and hand the [UnlockOutcome] back before calling [signIn].
 */
class AppGraph(private val bindings: PlatformBindings) {

    private var lastRegisteredPhone: String? = null

    fun getLastPhoneNumber(): String? {
        if (lastRegisteredPhone != null) return lastRegisteredPhone
        val saved = runCatching { bindings.slotVaultStorage("last_phone.txt").read()?.decodeToString()?.trim() }.getOrNull()
        if (!saved.isNullOrEmpty()) {
            lastRegisteredPhone = saved
        }
        return lastRegisteredPhone
    }

    fun saveLastPhoneNumber(phone: String) {
        val trimmed = phone.trim()
        if (trimmed.isNotEmpty()) {
            lastRegisteredPhone = trimmed
            runCatching { bindings.slotVaultStorage("last_phone.txt").write(trimmed.encodeToByteArray()) }
        }
    }

    fun clearLastPhoneNumber() {
        lastRegisteredPhone = null
        runCatching { bindings.slotVaultStorage("last_phone.txt").delete() }
    }

    val keyVault: KeyVault by lazy { bindings.keyVault() }

    val argon2id: Argon2id by lazy { bindings.argon2id() }

    val aead: Aead by lazy { bindings.aead() }

    val slotVault: SlotVault by lazy {
        SlotVault(
            storage = bindings.slotVaultStorage(),
            keyVault = keyVault,
            argon2id = argon2id,
            aead = aead,
        )
    }

    /** Login. The only intended caller of `SlotVault.unlockSlot`; see its KDoc for why. */
    val slotResolver: SlotResolver by lazy { SlotResolver(slotVault) }

    /** The Tor Provider for onion service circuit management. */
    val torProvider: com.aegis.app.net.TorProvider by lazy { bindings.torProvider() }

    /** Shield Mode Policy and zero-content push manager. */
    val shieldModeManager: com.aegis.app.net.ShieldModeManager by lazy {
        com.aegis.app.net.ShieldModeManager(torProvider)
    }

    /** The relay client, for registration, login and messaging. */
    val relayClient: RelayClient by lazy { bindings.relayClient() }

    /** The kill switch manager for duress and emergency wipes. */
    val killSwitch: com.aegis.app.duress.KillSwitch by lazy { com.aegis.app.duress.KillSwitch(keyVault, relayClient) }

    /** The open database, or `null` when locked. */
    var session: Session? = null
        private set

    fun normalizePhoneNumber(phoneNumber: String): String {
        val digits = phoneNumber.filter { it.isDigit() }
        return if (digits.length >= 10) digits.takeLast(10) else digits
    }

    fun phoneStorageKey(phoneNumber: String): String {
        val normalized = normalizePhoneNumber(phoneNumber)
        return if (normalized.isNotEmpty()) normalized else "default"
    }

    /**
     * Resolves the storage key for a phone number by checking existing provisioned vaults in candidate order:
     * 1. Normalized 10-digit phone number (e.g. "9876543210")
     * 2. Raw digits (e.g. "919876543210" for legacy data)
     * 3. "default" (for legacy data)
     */
    fun resolveStorageKey(phoneNumber: String): String {
        val normalizedKey = phoneStorageKey(phoneNumber)
        if (normalizedKey != "default") {
            val normalizedVault = slotVaultFor(normalizedKey)
            if (normalizedVault.isProvisioned()) return normalizedKey

            val digits = phoneNumber.filter { it.isDigit() }
            if (digits.isNotEmpty() && digits != normalizedKey) {
                val digitsVault = slotVaultFor(digits)
                if (digitsVault.isProvisioned()) return digits

                val altDigits = if (digits.length == 12 && digits.startsWith("91")) digits.substring(2) else if (digits.length == 10) "91$digits" else digits
                if (altDigits != digits && altDigits != normalizedKey) {
                    val altVault = slotVaultFor(altDigits)
                    if (altVault.isProvisioned()) return altDigits
                }
            }
        }
        val defaultVault = slotVaultFor("default")
        if (defaultVault.isProvisioned() && phoneNumber.isEmpty()) return "default"
        return normalizedKey
    }

    fun isSamePhoneNumber(p1: String, p2: String): Boolean {
        if (p1 == p2) return true
        val n1 = normalizePhoneNumber(p1)
        val n2 = normalizePhoneNumber(p2)
        if (n1.isEmpty() || n2.isEmpty()) return p1.trim() == p2.trim()
        return n1 == n2
    }

    fun slotVaultFor(phoneNumber: String): SlotVault {
        val key = phoneStorageKey(phoneNumber)
        val name = if (key == "default") "slots.bin" else "slots_$key.bin"
        val aliasPrefix = if (key == "default") "aegis.ks" else "aegis.ks.$key"
        return SlotVault(
            storage = bindings.slotVaultStorage(name),
            keyVault = keyVault,
            argon2id = argon2id,
            aead = aead,
            keystoreAliasPrefix = aliasPrefix,
        )
    }

    fun hasAccounts(): Boolean {
        if (slotVault.isProvisioned()) return true
        val defaultVault = slotVaultFor("")
        if (defaultVault.isProvisioned()) return true
        return false
    }

    /** Whether this device has an account at all or for [phoneNumber]. */
    fun isProvisioned(phoneNumber: String = ""): Boolean {
        if (phoneNumber.isBlank()) return hasAccounts()
        return slotVaultFor(phoneNumber).isProvisioned()
    }

    fun signIn(
        opened: UnlockOutcome.Opened,
        dbName: String = com.aegis.app.storage.DriverFactory.DATABASE_NAME,
    ): Session {
        signOut()
        val store = opened.databaseKey.use { key ->
            AegisStore.open(key, bindings.driverFactory(dbName))
        }
        val engine = try {
            bindings.signalProtocolEngine(store.protocol)
        } catch (t: Throwable) {
            store.close()
            throw t
        }
        return Session(opened.slot, store, engine).also { session = it }
    }

    /**
     * Closes the current session, wiping its derived keys, and leaves the graph locked.
     *
     * Idempotent, and safe to call from a wipe path: it never throws for an absent session, because
     * a kill switch must not be blocked by the state it finds.
     */
    fun signOut() {
        session?.close()
        session = null
    }

    /**
     * Registers a new account end-to-end and opens its session.
     *
     * Order matters: the vault is provisioned first because the identity key sent to the relay is
     * minted by the just-opened session's engine (it writes to the session's encrypted protocol
     * tables). The decoy key is closed immediately — phase 5 seeds the decoy database, and until
     * then holding it is a live root key protecting nothing.
     *
     * **Dev-relay caveat, stated honestly:** if the relay steps fail, the vault is already
     * provisioned and the session is signed out, so the local half exists without a server account.
     * Production registration (phase 2) must make this transactional; the dev relay is not worth
     * that complexity. On success the relay token is *not* retained — the caller shows the recovery
     * code and the user then logs in through [login].
     *
     * Callers must run this off the main thread (Argon2id + the relay round-trip).
     */
    private fun rollbackProvisioning(phoneNumber: String = "") {
        signOut()
        val key = phoneStorageKey(phoneNumber)
        val name = if (key == "default") "slots.bin" else "slots_$key.bin"
        val aliasPrefix = if (key == "default") "aegis.ks" else "aegis.ks.$key"
        runCatching { bindings.slotVaultStorage(name).delete() }
        runCatching { keyVault.destroyKey("$aliasPrefix.real") }
        runCatching { keyVault.destroyKey("$aliasPrefix.decoy") }
    }

    /**
     * Registers a new account end-to-end and opens its session.
     *
     * Callers must run this off the main thread (Argon2id + the relay round-trip).
     */
    suspend fun register(
        realPassword: CharArray,
        duressPassword: CharArray,
        phoneNumber: String,
        oneTimePreKeyCount: Int = 20,
    ): RegistrationResult {
        val trimmedPhone = normalizePhoneNumber(phoneNumber)
        val vault = slotVaultFor(trimmedPhone)

        if (vault.isProvisioned()) {
            return RegistrationResult.AlreadyProvisioned
        }

        // Ping relay first to ensure network connection is warm and reachable
        runCatching { relayClient.ping() }

        val provisioned = try {
            vault.provision(realPassword, duressPassword)
        } catch (e: IllegalStateException) {
            return RegistrationResult.AlreadyProvisioned
        } catch (e: IllegalArgumentException) {
            return RegistrationResult.InvalidInput
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedPhone)
            return RegistrationResult.Failed
        }

        val key = phoneStorageKey(trimmedPhone)
        val decoyDbName = if (key == "default") "aegis.decoy.db" else "aegis_decoy_$key.db"
        runCatching {
            val decoyStore = AegisStore.open(provisioned.decoy, bindings.driverFactory(decoyDbName))
            decoyStore.use { store ->
                com.aegis.app.duress.DecoySeeder.seed(store)
            }
        }
        provisioned.decoy.close()

        val dbName = if (key == "default") com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
        val session = try {
            signIn(UnlockOutcome.Opened(SlotId.REAL, provisioned.real), dbName = dbName)
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedPhone)
            return RegistrationResult.Failed
        }

        val bundle = try {
            session.engine.createIdentity()
            session.engine.generatePreKeys(oneTimePreKeyCount)
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedPhone)
            return RegistrationResult.Failed
        }

        val passAuth = PasswordAuthenticator.derive(trimmedPhone, realPassword)
        val registration = try {
            relayClient.register(
                RegistrationRequest(
                    passwordAuthenticator = passAuth,
                    phoneNumber = trimmedPhone,
                    identityPublicKey = bundle.identityKey,
                ),
            )
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedPhone)
            return RegistrationResult.Failed
        }

        try {
            relayClient.publishPreKeys(registration.sessionToken, bundle)
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedPhone)
            return RegistrationResult.Failed
        }

        session.phoneNumber = trimmedPhone
        session.passwordAuthenticator = passAuth
        session.relayToken = registration.sessionToken
        session.store.database.accountQueries.upsert(
            accountId = registration.accountId.value,
            phoneNumber = trimmedPhone,
            registeredAt = com.aegis.app.core.systemClock().nowMillis(),
        )
        saveLastPhoneNumber(trimmedPhone)

        return RegistrationResult.Registered(registration.accountId, registration.recoveryCode)
    }

    /**
     * Logs in: unlocks the local vault and opens the session, then (best-effort) obtains a relay
     * session token.
     */
    suspend fun login(phoneNumber: String, password: CharArray): LoginResult {
        val rawPhone = phoneNumber.trim().ifEmpty { getLastPhoneNumber() ?: "" }
        val targetPhone = normalizePhoneNumber(rawPhone)
        val key = resolveStorageKey(targetPhone)
        val vault = slotVaultFor(key)

        if (!vault.isProvisioned()) {
            if (targetPhone.isNotEmpty()) {
                // Device does not have local vault for this phone number yet (e.g. app data wiped or new device).
                // Attempt remote authentication against the relay server.
                val passAuth = PasswordAuthenticator.derive(targetPhone, password)
                val loginResp = try {
                    relayClient.login(LoginRequest(targetPhone, passAuth))
                } catch (t: Throwable) {
                    return LoginResult.Rejected
                }

                // Remote credentials verified! Provision local vault for this account on this device.
                val duressPass = (password.concatToString() + "_decoy").toCharArray()
                val provisioned = try {
                    vault.provision(password, duressPass)
                } catch (t: Throwable) {
                    return LoginResult.Rejected
                }

                val dbName = if (key == "default") com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
                val session = try {
                    signIn(UnlockOutcome.Opened(SlotId.REAL, provisioned.real), dbName = dbName)
                } catch (t: Throwable) {
                    rollbackProvisioning(targetPhone)
                    return LoginResult.Rejected
                }

                session.phoneNumber = targetPhone
                session.passwordAuthenticator = passAuth
                session.relayToken = loginResp.sessionToken
                session.store.database.accountQueries.upsert(
                    accountId = loginResp.accountId.value,
                    phoneNumber = targetPhone,
                    registeredAt = com.aegis.app.core.systemClock().nowMillis(),
                )

                runCatching {
                    if (!session.engine.isRegistered()) {
                        session.engine.createIdentity()
                    }
                    val bundle = session.engine.generatePreKeys(20)
                    relayClient.publishPreKeys(loginResp.sessionToken, bundle)
                }

                saveLastPhoneNumber(targetPhone)
                return LoginResult.Opened(session, loginResp.sessionToken)
            } else {
                return LoginResult.Rejected
            }
        }

        val resolver = SlotResolver(vault)
        val opened = when (val unlock = resolver.unlock(password)) {
            is UnlockOutcome.Opened -> unlock
            is UnlockOutcome.Unavailable -> return LoginResult.Unavailable(unlock.cause)
            UnlockOutcome.Rejected -> return LoginResult.Rejected
        }

        if (opened.slot == SlotId.DECOY) {
            val aliasPrefix = if (key == "default") "aegis.ks" else "aegis.ks.$key"
            keyVault.destroyKey("$aliasPrefix.real")
        }

        val dbName = if (opened.slot == SlotId.DECOY) {
            if (key == "default") "aegis.decoy.db" else "aegis_decoy_$key.db"
        } else {
            if (key == "default") com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
        }

        val session = signIn(opened, dbName = dbName)
        if (!session.isDecoy && !session.engine.isRegistered()) {
            runCatching {
                session.engine.createIdentity()
                val bundle = session.engine.generatePreKeys(20)
                session.relayToken?.let { token ->
                    relayClient.publishPreKeys(token, bundle)
                }
            }
        }
        if (session.isDecoy) {
            return LoginResult.Opened(session, null)
        }

        val storedAccount = session.store.database.accountQueries.select().executeAsOneOrNull()
        val storedPhone = storedAccount?.phoneNumber?.trim()?.takeIf { it.isNotEmpty() } ?: ""
        val phone = targetPhone.ifEmpty { storedPhone }

        if (storedPhone.isNotEmpty()) {
            if (targetPhone.isNotEmpty() && !isSamePhoneNumber(storedPhone, targetPhone)) {
                signOut()
                return LoginResult.Rejected
            }
        }

        val passAuth = PasswordAuthenticator.derive(phone, password)
        val loginResp = try {
            relayClient.login(LoginRequest(phone, passAuth))
        } catch (t: Throwable) {
            null
        }
        val token = loginResp?.sessionToken
        session.phoneNumber = phone
        session.passwordAuthenticator = passAuth
        session.relayToken = token
        if (loginResp != null && storedAccount == null) {
            session.store.database.accountQueries.upsert(
                accountId = loginResp.accountId.value,
                phoneNumber = phone,
                registeredAt = com.aegis.app.core.systemClock().nowMillis(),
            )
        }
        saveLastPhoneNumber(phone)
        return LoginResult.Opened(session, token)
    }

    /** Overload for backward compatibility. */
    suspend fun login(password: CharArray): LoginResult = login("", password)

    /**
     * User-initiated emergency wipe:
     * 1. Deletes the account and all server-side records from the relay.
     * 2. Destroys hardware Keystore key aliases (real & decoy).
     * 3. Erases local vault storage files and saved phone number preferences.
     * 4. Closes active sessions and wipes in-memory credentials.
     */
    suspend fun triggerEmergencyWipe() {
        val currentSession = session
        val token = currentSession?.ensureRelayToken(relayClient) ?: currentSession?.relayToken
        if (token != null) {
            runCatching { relayClient.deleteAccount(token) }
        }

        val activePhone = currentSession?.phoneNumber ?: getLastPhoneNumber() ?: ""
        val key = phoneStorageKey(activePhone)
        val aliasPrefix = if (key == "default") "aegis.ks" else "aegis.ks.$key"
        val name = if (key == "default") "slots.bin" else "slots_$key.bin"

        // Destroy Keystore keys (real & decoy)
        killSwitch.executeEmergencyWipe()
        runCatching { keyVault.destroyKey("$aliasPrefix.real") }
        runCatching { keyVault.destroyKey("$aliasPrefix.decoy") }

        // Erase local vault storage files
        runCatching { bindings.slotVaultStorage().delete() }
        runCatching { bindings.slotVaultStorage("slots.bin").delete() }
        if (key != "default" && key.isNotEmpty()) {
            runCatching { bindings.slotVaultStorage(name).delete() }
        }

        // Clear last phone number
        clearLastPhoneNumber()

        // Close active session and wipe in-memory keys
        signOut()
    }
}

/** The outcome of [AppGraph.register]. */
sealed interface RegistrationResult {
    /** The relay account exists and the session is open. [recoveryCode] is shown once and never stored. */
    data class Registered(val accountId: AccountId, val recoveryCode: String) : RegistrationResult
    /** The device already has a provisioned vault — a second local account would destroy the first. */
    data object AlreadyProvisioned : RegistrationResult
    /** The two passwords were equal, or another caller error made provisioning impossible. */
    data object InvalidInput : RegistrationResult
    /** Vault open, identity or relay step failed; nothing is left open. */
    data object Failed : RegistrationResult
}

/** The outcome of [AppGraph.login]. */
sealed interface LoginResult {
    /** The local session is open; [relayToken] is null only when the relay was unreachable. */
    data class Opened(val session: Session, val relayToken: String?) : LoginResult
    /** Neither slot matched the password. */
    data object Rejected : LoginResult
    /** Keystore or device state issue (e.g. device locked). */
    data class Unavailable(val cause: Exception) : LoginResult
}

/**
 * One unlocked account: which slot opened, the database it opened, and the protocol engine over it.
 *
 * [slot] is not decoration. It is what tells the app whether it is showing the real account or the
 * decoy, and phase 5's kill switch keys off exactly this value, so it travels with the store rather
 * than being re-derived or inferred later.
 */
class Session internal constructor(
    val slot: SlotId,
    val store: AegisStore,
    /**
     * The Signal Protocol engine for this session. Reads and writes [store]'s encrypted protocol
     * tables, so [close] ends its usefulness too: a call after close reaches a closed adapter and
     * throws, which is the intended fail-loud behaviour rather than a silent write under a wiped key.
     */
    val engine: SignalProtocolEngine,
    var relayToken: String? = null,
    var phoneNumber: String? = null,
    var passwordAuthenticator: ByteArray? = null,
) : AutoCloseable {

    /** Serialises all Signal Protocol / store mutations for this account. */
    internal val protocolMutex: Mutex = Mutex()

    /** Serialises relay envelope fetch/ack cycles so concurrent UI refreshes cannot race. */
    internal val syncMutex: Mutex = Mutex()

    /** Staged unknown-sender handshakes waiting on relay identity verification after a transient error. */
    internal val pendingVerifications: MutableMap<String, PendingPreKeyVerification> = mutableMapOf()

    private val _syncVersion = MutableStateFlow(0L)

    /** Increments whenever contacts, conversations, or messages change in [store]. */
    val syncVersion: StateFlow<Long> = _syncVersion.asStateFlow()

    internal fun notifyChanged() {
        _syncVersion.update { it + 1 }
    }

    /** True when this session is the decoy account a duress password opens. */
    val isDecoy: Boolean get() = slot == SlotId.DECOY

    /**
     * Closes the database and wipes every key derived for it.
     *
     * This bounds how long key material is in the process. It is not what protects the data on a
     * seized device — that is the wrapping key in the Keystore being gone. See [DatabaseKey.close]
     * and `AegisStore.close` for the same distinction stated at each layer.
     */
    override fun close() {
        passwordAuthenticator?.fill(0)
        passwordAuthenticator = null
        store.close()
    }
}
