package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVault
import com.aegis.app.duress.SlotResolver
import com.aegis.app.duress.UnlockOutcome
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.AegisStore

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
        val store = opened.databaseKey.use { key ->
            AegisStore.open(key, bindings.driverFactory())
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
