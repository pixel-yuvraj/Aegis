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

    /** The relay client, for registration, login and messaging. */
    val relayClient: RelayClient by lazy { bindings.relayClient() }

    /** The kill switch manager for duress and emergency wipes. */
    val killSwitch: com.aegis.app.duress.KillSwitch by lazy { com.aegis.app.duress.KillSwitch(keyVault, relayClient) }

    /** The open database, or `null` when locked. */
    var session: Session? = null
        private set

    /** Whether this device has an account at all. False before registration, true after. */
    fun isProvisioned(): Boolean = slotVault.isProvisioned()

    /**
     * Opens the database for a resolved slot and becomes the current [session].
     *
     * **Takes ownership of `opened.databaseKey` and closes it**, including if opening the database
     * throws. That transfer is the point: [SlotResolver] hands the caller a live root key, and the
     * root key should stop existing as soon as the subkeys derived from it are in place. A caller
     * that kept it would widen the window in which a memory dump yields everything rather than one
     * database's subkeys.
     *
     * Any previous session is closed first, so two databases are never open at once.
     *
     * **This does not fire the kill switch for [SlotId.DECOY].** A duress unlock must trigger a
     * silent, uncancellable wipe, and that is phase 5's work with its own tests; wiring it in here
     * now would mean a login path that looks complete and silently is not. Until then, callers read
     * [Session.slot] and the duress consequence is unimplemented — not implemented-and-hidden.
     */
    fun signIn(opened: UnlockOutcome.Opened): Session {
        signOut()
        val dbName = if (opened.slot == SlotId.DECOY) "aegis.decoy.db" else com.aegis.app.storage.DriverFactory.DATABASE_NAME
        val store = opened.databaseKey.use { key ->
            AegisStore.open(key, bindings.driverFactory(dbName))
        }
        // The engine is session-scoped: it wraps this store's protocol tables and holds no key of
        // its own. If building it throws, close the store rather than leak an open database that no
        // Session holds — the same ownership discipline applied to the database key just above.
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
    private fun rollbackProvisioning() {
        signOut()
        runCatching { bindings.slotVaultStorage().delete() }
        runCatching { keyVault.destroyKey(SlotId.REAL.keystoreAlias) }
        runCatching { keyVault.destroyKey(SlotId.DECOY.keystoreAlias) }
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
        // Ping relay first to ensure network connection is warm and reachable
        runCatching { relayClient.ping() }

        val provisioned = try {
            slotVault.provision(realPassword, duressPassword)
        } catch (e: IllegalStateException) {
            return RegistrationResult.AlreadyProvisioned
        } catch (e: IllegalArgumentException) {
            // Real and duress passwords equal — the scheme would be silently disabled.
            return RegistrationResult.InvalidInput
        }

        // Seed the decoy database so it presents realistic activity when opened under duress
        runCatching {
            val decoyStore = AegisStore.open(provisioned.decoy, bindings.driverFactory("aegis.decoy.db"))
            decoyStore.use { store ->
                com.aegis.app.duress.DecoySeeder.seed(store)
            }
        }
        provisioned.decoy.close()

        val session = try {
            signIn(UnlockOutcome.Opened(SlotId.REAL, provisioned.real))
        } catch (t: Throwable) {
            rollbackProvisioning()
            return RegistrationResult.Failed
        }

        val bundle = try {
            session.engine.createIdentity()
            session.engine.generatePreKeys(oneTimePreKeyCount)
        } catch (t: Throwable) {
            rollbackProvisioning()
            return RegistrationResult.Failed
        }

        val registration = try {
            relayClient.register(
                RegistrationRequest(
                    passwordAuthenticator = PasswordAuthenticator.derive(phoneNumber, realPassword),
                    phoneNumber = phoneNumber.trim(),
                    identityPublicKey = bundle.identityKey,
                ),
            )
        } catch (t: Throwable) {
            rollbackProvisioning()
            return RegistrationResult.Failed
        }

        try {
            relayClient.publishPreKeys(registration.sessionToken, bundle)
        } catch (t: Throwable) {
            rollbackProvisioning()
            return RegistrationResult.Failed
        }

        session.relayToken = registration.sessionToken
        session.store.database.accountQueries.upsert(
            accountId = registration.accountId.value,
            phoneNumber = phoneNumber.trim(),
            registeredAt = com.aegis.app.core.systemClock().nowMillis(),
        )

        return RegistrationResult.Registered(registration.accountId, registration.recoveryCode)
    }

    /**
     * Logs in: unlocks the local vault and opens the session, then (best-effort) obtains a relay
     * session token.
     */
    suspend fun login(phoneNumber: String, password: CharArray): LoginResult {
        val unlock = slotResolver.unlock(password)
        if (unlock !is UnlockOutcome.Opened) return LoginResult.Rejected

        // Phase 5 Duress Trigger: If unlocked slot is DECOY, trigger silent local kill switch on the real vault
        if (unlock.slot == SlotId.DECOY) {
            killSwitch.executeSilentDuressWipe()
        }

        val session = signIn(unlock)
        val storedAccount = session.store.database.accountQueries.select().executeAsOneOrNull()
        val phone = phoneNumber.trim().ifEmpty {
            storedAccount?.phoneNumber?.trim()?.takeIf { it.isNotEmpty() } ?: ""
        }

        if (storedAccount != null && storedAccount.phoneNumber.trim().isNotEmpty()) {
            if (phone.isNotEmpty() && storedAccount.phoneNumber.trim() != phone) {
                signOut()
                return LoginResult.Rejected
            }
        }

        val token = try {
            relayClient.login(LoginRequest(phone, PasswordAuthenticator.derive(phone, password)))
                .sessionToken
        } catch (t: Throwable) {
            null
        }
        session.relayToken = token
        return LoginResult.Opened(session, token)
    }

    /** Overload for backward compatibility. */
    suspend fun login(password: CharArray): LoginResult = login("", password)

    /**
     * User-initiated emergency wipe: destroys both real and decoy Keystore keys and signs out.
     */
    suspend fun triggerEmergencyWipe() {
        killSwitch.executeEmergencyWipe()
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
) : AutoCloseable {

    /** True when this session is the decoy account a duress password opens. */
    val isDecoy: Boolean get() = slot == SlotId.DECOY

    /**
     * Closes the database and wipes every key derived for it.
     *
     * This bounds how long key material is in the process. It is not what protects the data on a
     * seized device — that is the wrapping key in the Keystore being gone. See [DatabaseKey.close]
     * and `AegisStore.close` for the same distinction stated at each layer.
     */
    override fun close() = store.close()
}
