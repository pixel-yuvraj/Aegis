package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.net.RelayClient
import com.aegis.app.net.TorProvider
import com.aegis.app.translate.TranslationManager
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory

/**
 * Everything [AppGraph] cannot build without platform state.
 *
 * A plain interface rather than an `expect class`, for two reasons. It keeps [AppGraph] itself in
 * `commonMain` with no platform dependency, so the graph — including slot resolution and session
 * lifetime, which are security logic — is testable on the host JVM against the same doubles the
 * `SlotVault` tests use. And it matches D6: manual constructor DI, one object handed in at startup,
 * no reflection and no runtime graph for a phase 6 auditor to reason about.
 *
 * Each method is called at most once per graph; [AppGraph] holds the results. Implementations should
 * still be cheap and side-effect-free, because "at most once" is a property of the current graph and
 * not a contract this interface can enforce.
 *
 * There is deliberately **no iOS implementation yet.** iOS Argon2id and the iOS Secure Enclave land
 * in phase 4 per D1, and a `TODO()`-stubbed bindings object would be a working-looking startup path
 * that fails at first use. The shape is declared here so phase 4 has a target; the absence of the
 * implementation is the honest signal that iOS does not start yet.
 */
interface PlatformBindings {

    /** The hardware-backed wrapping keys. Android Keystore; Secure Enclave at phase 4. */
    fun keyVault(): KeyVault

    /** The password KDF. Real Argon2id — never a stand-in, on any platform. */
    fun argon2id(): Argon2id

    /** AES-256-GCM from the platform provider. */
    fun aead(): Aead

    /**
     * Where `slots.bin` lives.
     *
     * On Android this must resolve to `Context.noBackupFilesDir`. The manifest already sets
     * `allowBackup="false"`, so the two are equivalent today; the point is that a later manifest
     * edit cannot quietly start shipping the wrapped database key to a cloud backup.
     */
    fun slotVaultStorage(): SlotVaultStorage
    fun slotVaultStorage(name: String): SlotVaultStorage = slotVaultStorage()

    /**
     * The database driver factory. SQLCipher on Android, plain SQLite on iOS (D3).
     *
     * Returned rather than used directly because a driver is opened per session, keyed by that
     * session's database key, and the factory outlives any one session.
     */
    fun driverFactory(name: String = DriverFactory.DATABASE_NAME): DriverFactory

    /**
     * The Signal Protocol engine for one open session, bound to that session's [ProtocolStore].
     *
     * Unlike every other method here this is **per-session, not per-graph**: it is called once per
     * [AppGraph.signIn] with the store just opened, because the engine holds no key material of its
     * own but reads and writes the session's encrypted protocol tables, and those live only while the
     * session is unlocked. The "at most once per graph" note above does not apply to it.
     *
     * It exists on this seam rather than being built by [AppGraph] directly because the only
     * implementation is Android's, over libsignal's JNI types, which `commonMain` cannot name. There
     * is still no iOS implementation — the same honest gap D1 leaves everywhere else.
     */
    fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine

    /**
     * The relay client.
     *
     * The implementation is common code (`KtorRelayClient`); what is platform-dependent is the base
     * URL — the Android emulator reaches the phase-1 dev relay at `http://10.0.2.2:8080`, a physical
     * device needs the dev host's LAN IP, and phase 2's relay is a `.onion` address. That choice
     * lives here so common code never hardcodes a host.
     */
    fun relayClient(): RelayClient

    /**
     * The Tor Provider for onion service transport (Phase 3).
     */
    fun torProvider(): TorProvider

    /**
     * On-device neural translation manager.
     */
    fun translationManager(): TranslationManager
}
