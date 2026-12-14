package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVault
import com.aegis.app.crypto.wipe
import com.aegis.app.duress.SlotResolver
import com.aegis.app.duress.UnlockOutcome
import com.aegis.app.net.PasswordAuthenticator
import com.aegis.app.net.RelayClient
import com.aegis.app.net.RelayException
import com.aegis.app.translate.TranslationManager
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
import kotlinx.coroutines.launch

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

    private var lastUsername: String? = null

    fun getLastUsername(): String? {
        if (lastUsername != null) return lastUsername
        val saved = runCatching { bindings.slotVaultStorage("last_username.txt").read()?.decodeToString()?.trim() }.getOrNull()
        if (!saved.isNullOrEmpty()) {
            lastUsername = saved
        }
        return lastUsername
    }

    fun saveLastUsername(username: String) {
        val trimmed = username.trim()
        if (trimmed.isNotEmpty()) {
            lastUsername = trimmed
            runCatching { bindings.slotVaultStorage("last_username.txt").write(trimmed.encodeToByteArray()) }
        }
    }

    fun clearLastUsername() {
        lastUsername = null
        runCatching { bindings.slotVaultStorage("last_username.txt").delete() }
    }

    val keyVault: KeyVault by lazy { bindings.keyVault() }

    val argon2id: Argon2id by lazy { bindings.argon2id() }

    val aead: Aead by lazy { bindings.aead() }

    val translationManager: TranslationManager by lazy { bindings.translationManager() }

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

    private fun sha256Hex(input: String): String {
        val bytes = com.aegis.app.crypto.Sha256.digest(input.encodeToByteArray())
        return bytes.joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    }

    /**
     * Resolves the storage key for a username.
     * The file is named directly using the username.
     */
    fun resolveStorageKey(username: String): String {
        return username.trim()
    }

    fun slotVaultFor(username: String): SlotVault {
        val key = resolveStorageKey(username)
        val name = if (key == "default" || key.isEmpty()) "slots.bin" else "slots_$key.bin"
        val aliasPrefix = if (key == "default" || key.isEmpty()) "aegis.ks" else "aegis.ks.$key"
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
        val lastUser = getLastUsername() ?: ""
        if (lastUser.isNotEmpty() && slotVaultFor(lastUser).isProvisioned()) return true
        return false
    }

    /** Whether this device has an account at all or for [username]. */
    fun isProvisioned(username: String = ""): Boolean {
        if (username.isBlank()) return hasAccounts()
        return slotVaultFor(username).isProvisioned()
    }

    fun createSession(
        opened: UnlockOutcome.Opened,
        dbName: String = com.aegis.app.storage.DriverFactory.DATABASE_NAME,
    ): Session {
        val store = opened.databaseKey.use { key ->
            AegisStore.open(key, bindings.driverFactory(dbName))
        }
        val engine = try {
            bindings.signalProtocolEngine(store.protocol)
        } catch (t: Throwable) {
            store.close()
            throw t
        }
        return Session(opened.slot, store, engine)
    }

    fun attachSession(s: Session) {
        signOut()
        this.session = s
    }

    fun signIn(
        opened: UnlockOutcome.Opened,
        dbName: String = com.aegis.app.storage.DriverFactory.DATABASE_NAME,
    ): Session {
        val s = createSession(opened, dbName)
        attachSession(s)
        return s
    }

    /**
     * Closes the current session, wiping its derived keys, and leaves the graph locked.
     *
     * Idempotent, and safe to call from a wipe path: it never throws for an absent session, because
     * a kill switch must not be blocked by the state it finds.
     */
    fun signOut() {
        session?.contactSyncKey?.wipe()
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
        val key = resolveStorageKey(phoneNumber)
        val name = if (key == "default") "slots.bin" else "slots_$key.bin"
        val aliasPrefix = if (key == "default") "aegis.ks" else "aegis.ks.$key"
        val dbName = if (key == "default") com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
        val decoyDbName = if (key == "default") "aegis.decoy.db" else "aegis_decoy_$key.db"

        runCatching { bindings.slotVaultStorage(name).delete() }
        runCatching { bindings.slotVaultStorage(dbName).delete() }
        runCatching { bindings.slotVaultStorage("$dbName-journal").delete() }
        runCatching { bindings.slotVaultStorage("$dbName-wal").delete() }
        runCatching { bindings.slotVaultStorage(decoyDbName).delete() }
        runCatching { bindings.slotVaultStorage("$decoyDbName-journal").delete() }
        runCatching { bindings.slotVaultStorage("$decoyDbName-wal").delete() }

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
        username: String,
        oneTimePreKeyCount: Int = 20,
    ): RegistrationResult {
        val trimmedUser = username.trim()
        val usernameHash = sha256Hex(trimmedUser)
        val vault = slotVaultFor(trimmedUser)

        if (vault.isProvisioned()) {
            return RegistrationResult.AlreadyProvisioned
        }

        // Purge any orphaned database files left over from a previous wiped install
        rollbackProvisioning(trimmedUser)

        // Ping relay first to ensure network connection is warm and reachable
        runCatching { relayClient.ping() }

        val passAuth = PasswordAuthenticator.derive(usernameHash, realPassword)

        val provisioned = try {
            vault.provision(realPassword, duressPassword, decoyExtraPayload = passAuth)
        } catch (e: IllegalStateException) {
            return RegistrationResult.AlreadyProvisioned
        } catch (e: IllegalArgumentException) {
            return RegistrationResult.InvalidInput
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedUser)
            return RegistrationResult.Failed
        }

        val key = resolveStorageKey(trimmedUser)
        val decoyDbName = if (key == "default" || key.isEmpty()) "aegis.decoy.db" else "aegis_decoy_$key.db"
        runCatching {
            val decoyStore = AegisStore.open(provisioned.decoy, bindings.driverFactory(decoyDbName))
            decoyStore.use { store ->
                com.aegis.app.duress.DecoySeeder.seed(store)
            }
        }
        val decoySyncKey = provisioned.decoy.contactSyncKey()
        decoySyncKey.wipe()
        provisioned.decoy.close()

        val dbName = if (key == "default" || key.isEmpty()) com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
        val session = try {
            signIn(UnlockOutcome.Opened(SlotId.REAL, provisioned.real), dbName = dbName)
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedUser)
            return RegistrationResult.Failed
        }
        session.contactSyncKey = DatabaseKey.deriveContactSyncKey(usernameHash, realPassword)

        val bundle = try {
            session.engine.createIdentity()
            session.engine.generatePreKeys(oneTimePreKeyCount)
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedUser)
            return RegistrationResult.Failed
        }

        val registration = try {
            relayClient.register(
                RegistrationRequest(
                    passwordAuthenticator = passAuth,
                    usernameHash = usernameHash,
                    identityPublicKey = bundle.identityKey,
                ),
            )
        } catch (e: RelayException) {
            rollbackProvisioning(trimmedUser)
            if (e.code == com.aegis.wire.ErrorCode.CONFLICT) {
                // Account exists on relay server! Try remote login with provided password.
                val loginResult = login(trimmedUser, realPassword)
                if (loginResult is LoginResult.Opened) {
                    val s = session
                    val accId = s?.store?.database?.accountQueries?.select()?.executeAsOneOrNull()?.accountId
                    return RegistrationResult.Registered(
                        accountId = if (accId != null) AccountId(accId) else AccountId("aegis:$usernameHash"),
                        recoveryCode = "Restored existing account",
                    )
                }
                return RegistrationResult.ServerAccountExists(trimmedUser)
            }
            return RegistrationResult.Failed
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedUser)
            return RegistrationResult.NetworkError
        }

        try {
            relayClient.publishPreKeys(registration.sessionToken, bundle)
        } catch (t: Throwable) {
            rollbackProvisioning(trimmedUser)
            return RegistrationResult.NetworkError
        }

        session.phoneNumber = trimmedUser // We repurpose this field to store the local username for session tracking
        session.passwordAuthenticator = passAuth
        session.relayToken = registration.sessionToken
        runCatching { session.syncContactsFromServer(relayClient, aead) }
        session.store.database.accountQueries.upsert(
            accountId = registration.accountId.value,
            phoneNumber = trimmedUser,
            registeredAt = com.aegis.app.core.systemClock().nowMillis(),
        )
        saveLastUsername(trimmedUser)

        return RegistrationResult.Registered(registration.accountId, registration.recoveryCode)
    }

    /**
     * Logs in: unlocks the local vault and opens the session, then (best-effort) obtains a relay
     * session token.
     */
    suspend fun login(username: String, password: CharArray): LoginResult {
        val rawUsername = username.trim().ifEmpty { getLastUsername() ?: "" }
        val targetUsername = rawUsername
        val usernameHash = sha256Hex(targetUsername)
        val key = resolveStorageKey(targetUsername)
        val vault = slotVaultFor(key)

        if (!vault.isProvisioned()) {
            if (targetUsername.isNotEmpty()) {
                // Device does not have local vault for this username yet (e.g. app data wiped or new device).
                // Attempt remote authentication against the relay server.
                val passAuth = PasswordAuthenticator.derive(usernameHash, password)
                val loginResp = try {
                    relayClient.login(LoginRequest(usernameHash, passAuth))
                } catch (e: RelayException) {
                    return LoginResult.Rejected
                } catch (t: Throwable) {
                    return LoginResult.NetworkError
                }

                // Remote credentials verified! Provision local vault for this account on this device.
                val duressPass = (password.concatToString() + "_decoy").toCharArray()
                val provisioned = try {
                    vault.provision(password, duressPass, decoyExtraPayload = passAuth)
                } catch (t: Throwable) {
                    return LoginResult.Rejected
                }

                val dbName = if (key == "default" || key.isEmpty()) com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
                val session = try {
                    signIn(UnlockOutcome.Opened(SlotId.REAL, provisioned.real), dbName = dbName)
                } catch (t: Throwable) {
                    rollbackProvisioning(targetUsername)
                    return LoginResult.Rejected
                }

                session.phoneNumber = targetUsername
                session.passwordAuthenticator = passAuth
                session.relayToken = loginResp.sessionToken
                session.contactSyncKey = DatabaseKey.deriveContactSyncKey(usernameHash, password)
                session.store.database.accountQueries.upsert(
                    accountId = loginResp.accountId.value,
                    phoneNumber = targetUsername,
                    registeredAt = com.aegis.app.core.systemClock().nowMillis(),
                )

                runCatching {
                    if (!session.engine.isRegistered()) {
                        session.engine.createIdentity()
                    }
                    val bundle = session.engine.generatePreKeys(20)
                    relayClient.publishPreKeys(loginResp.sessionToken, bundle)
                }

                runCatching {
                    session.syncContactsFromServer(relayClient, aead)
                }

                saveLastUsername(targetUsername)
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
            val aliasPrefix = if (key == "default" || key.isEmpty()) "aegis.ks" else "aegis.ks.$key"
            keyVault.destroyKey("$aliasPrefix.real")
        }

        val dbName = if (opened.slot == SlotId.DECOY) {
            if (key == "default" || key.isEmpty()) "aegis.decoy.db" else "aegis_decoy_$key.db"
        } else {
            if (key == "default" || key.isEmpty()) com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
        }

        val syncKey = opened.databaseKey.contactSyncKey()
        val candidateSession = createSession(opened, dbName = dbName)
        candidateSession.contactSyncKey = syncKey
        
        // Ensure the decoy session knows the username and holds passAuth_real to wipe server account
        candidateSession.phoneNumber = targetUsername
        if (opened.extraPayload != null) {
            candidateSession.passwordAuthenticator = opened.extraPayload
        }

        if (!candidateSession.isDecoy && !candidateSession.engine.isRegistered()) {
            runCatching {
                candidateSession.engine.createIdentity()
                val bundle = candidateSession.engine.generatePreKeys(20)
                candidateSession.relayToken?.let { token ->
                    relayClient.publishPreKeys(token, bundle)
                }
            }
        }
        if (candidateSession.isDecoy) {
            attachSession(candidateSession)
            return LoginResult.Opened(candidateSession, null)
        }

        val storedAccount = candidateSession.store.database.accountQueries.select().executeAsOneOrNull()
        val storedUsername = storedAccount?.phoneNumber?.trim()?.takeIf { it.isNotEmpty() } ?: ""
        val effectiveUsername = targetUsername.ifEmpty { storedUsername }
        val userHash = sha256Hex(effectiveUsername)
        candidateSession.contactSyncKey = DatabaseKey.deriveContactSyncKey(userHash, password)

        if (storedUsername.isNotEmpty()) {
            if (targetUsername.isNotEmpty() && storedUsername != targetUsername) {
                candidateSession.close()
                return LoginResult.Rejected
            }
        }

        val passAuth = PasswordAuthenticator.derive(sha256Hex(effectiveUsername), password)
        candidateSession.phoneNumber = effectiveUsername
        candidateSession.passwordAuthenticator = passAuth
        candidateSession.relayToken = null
        
        saveLastUsername(effectiveUsername)
        attachSession(candidateSession)
        
        // Asynchronously authenticate with the relay server to avoid blocking the UI login flow.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            try {
                val token = candidateSession.ensureRelayToken(relayClient)
                if (token != null) {
                    candidateSession.syncContactsFromServer(relayClient, aead)
                }
            } catch (e: AccountUnauthorizedException) {
                handleUnauthorizedAccount("Account is not registered on this server. Local data wiped.")
            } catch (t: Throwable) {
                // Ignore network errors in background; user is already logged in locally.
            }
        }

        return LoginResult.Opened(candidateSession, null)
    }

    private val _unauthorizedAccountEvent = MutableStateFlow<String?>(null)
    val unauthorizedAccountEvent: StateFlow<String?> = _unauthorizedAccountEvent.asStateFlow()

    suspend fun handleUnauthorizedAccount(message: String = "Your account is not registered on this server. All local data for this account has been wiped.") {
        val currentUsername = session?.phoneNumber ?: getLastUsername() ?: ""
        if (currentUsername.isNotEmpty()) {
            triggerLocalWipe(currentUsername)
        }
        signOut()
        _unauthorizedAccountEvent.value = message
    }

    fun clearUnauthorizedAccountEvent() {
        _unauthorizedAccountEvent.value = null
    }

    suspend fun triggerLocalWipe(username: String) {
        val key = resolveStorageKey(username)
        val aliasPrefix = if (key == "default" || key.isEmpty()) "aegis.ks" else "aegis.ks.$key"
        val name = if (key == "default" || key.isEmpty()) "slots.bin" else "slots_$key.bin"

        runCatching { keyVault.destroyKey("$aliasPrefix.real") }
        runCatching { keyVault.destroyKey("$aliasPrefix.decoy") }

        runCatching { bindings.slotVaultStorage().delete() }
        runCatching { bindings.slotVaultStorage(name).delete() }
        val dbName = if (key == "default" || key.isEmpty()) com.aegis.app.storage.DriverFactory.DATABASE_NAME else "aegis_$key.db"
        runCatching { bindings.slotVaultStorage(dbName).delete() }
        runCatching { bindings.slotVaultStorage("$dbName-journal").delete() }
        runCatching { bindings.slotVaultStorage("$dbName-wal").delete() }
        if (username == getLastUsername()) {
            runCatching { bindings.slotVaultStorage("last_username.txt").delete() }
            lastUsername = null
        }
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
        val activeUsername = currentSession?.phoneNumber ?: getLastUsername() ?: ""
        var token = currentSession?.ensureRelayToken(relayClient) ?: currentSession?.relayToken

        if (token == null && activeUsername.isNotEmpty() && currentSession?.passwordAuthenticator != null) {
            token = runCatching {
                val resp = relayClient.login(LoginRequest(sha256Hex(activeUsername), currentSession.passwordAuthenticator!!))
                resp.sessionToken
            }.getOrNull()
        }

        if (token != null) {
            runCatching { relayClient.deleteAccount(token) }
        }

        val key = resolveStorageKey(activeUsername)
        val aliasPrefix = if (key == "default" || key.isEmpty()) "aegis.ks" else "aegis.ks.$key"
        val name = if (key == "default" || key.isEmpty()) "slots.bin" else "slots_$key.bin"

        // Destroy Keystore keys (real & decoy)
        killSwitch.executeEmergencyWipe()
        runCatching { keyVault.destroyKey("$aliasPrefix.real") }
        runCatching { keyVault.destroyKey("$aliasPrefix.decoy") }

        // Erase local vault storage files and database files
        runCatching { bindings.slotVaultStorage().delete() }
        runCatching { bindings.slotVaultStorage("slots.bin").delete() }
        runCatching { bindings.slotVaultStorage(com.aegis.app.storage.DriverFactory.DATABASE_NAME).delete() }
        runCatching { bindings.slotVaultStorage("${com.aegis.app.storage.DriverFactory.DATABASE_NAME}-journal").delete() }
        runCatching { bindings.slotVaultStorage("${com.aegis.app.storage.DriverFactory.DATABASE_NAME}-wal").delete() }
        runCatching { bindings.slotVaultStorage("aegis.decoy.db").delete() }
        runCatching { bindings.slotVaultStorage("aegis.decoy.db-journal").delete() }
        runCatching { bindings.slotVaultStorage("aegis.decoy.db-wal").delete() }
        if (key != "default" && key.isNotEmpty()) {
            runCatching { bindings.slotVaultStorage(name).delete() }
            val dbName = "aegis_$key.db"
            val decoyDbName = "aegis_decoy_$key.db"
            runCatching { bindings.slotVaultStorage(dbName).delete() }
            runCatching { bindings.slotVaultStorage("$dbName-journal").delete() }
            runCatching { bindings.slotVaultStorage("$dbName-wal").delete() }
            runCatching { bindings.slotVaultStorage(decoyDbName).delete() }
            runCatching { bindings.slotVaultStorage("$decoyDbName-journal").delete() }
            runCatching { bindings.slotVaultStorage("$decoyDbName-wal").delete() }
        }

        // Clear last phone number
        clearLastUsername()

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
    /** An account with this phone number exists on the relay server. */
    data class ServerAccountExists(val phoneNumber: String) : RegistrationResult
    /** The two passwords were equal, or another caller error made provisioning impossible. */
    data object InvalidInput : RegistrationResult
    /** Server connection timed out or network error occurred. */
    data object NetworkError : RegistrationResult
    /** Vault open, identity or relay step failed; nothing is left open. */
    data object Failed : RegistrationResult
}

/** The outcome of [AppGraph.login]. */
sealed interface LoginResult {
    /** The local session is open; [relayToken] is null only when the relay was unreachable. */
    data class Opened(val session: Session, val relayToken: String?) : LoginResult
    /** Neither slot matched the password. */
    data object Rejected : LoginResult
    /** Account does not exist on relay server (e.g. registered on previous server). */
    data class AccountUnauthorized(val message: String = "Account is not registered on this server. Local data wiped.") : LoginResult
    /** Server connection timed out or network error occurred. */
    data object NetworkError : LoginResult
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
    var contactSyncKey: ByteArray? = null,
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
