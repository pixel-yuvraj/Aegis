package com.aegis.app.di

import android.content.Context
import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.crypto.fileSlotVaultStorage
import com.aegis.app.crypto.platformAead
import com.aegis.app.crypto.platformArgon2id
import com.aegis.app.crypto.platformKeyVault
import com.aegis.app.net.KtorRelayClient
import com.aegis.app.net.RelayClient
import com.aegis.app.protocol.AndroidSignalProtocolEngine
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory
import com.aegis.app.storage.SqlCipherDriverFactory

/**
 * The Android half of the graph: the real Keystore, the real Argon2id, and the two files.
 *
 * This is the **only** place in the app that decides where `slots.bin` and the database live, and it
 * puts both in `noBackupFilesDir`. `slots.bin` holds the only wrapped copy of the database key and
 * the database holds everything else, so a backup carrying either is a copy of the account that
 * outlives the device — and outlives a kill switch. `allowBackup="false"` in the manifest already
 * prevents that; this is the second control, so that one manifest edit cannot undo it silently.
 *
 * `applicationContext`, not the context passed in: a graph built from an Activity and held for the
 * process lifetime would leak that Activity across every rotation.
 */
class AndroidPlatformBindings(context: Context) : PlatformBindings {

    private val appContext: Context = context.applicationContext

    override fun keyVault(): KeyVault = platformKeyVault()

    override fun argon2id(): Argon2id = platformArgon2id()

    override fun aead(): Aead = platformAead()

    override fun slotVaultStorage(): SlotVaultStorage =
        fileSlotVaultStorage(appContext.noBackupFilesDir.absolutePath)

    // SqlCipherDriverFactory resolves the file inside noBackupFilesDir itself, from the name; see
    // its KDoc for why SQLDelight's own useNoBackupDirectory flag cannot be used for this.
    override fun driverFactory(): DriverFactory = SqlCipherDriverFactory(appContext)

    // The libsignal-backed engine over this session's protocol tables. Compile-only until a device
    // runs it: the crypto is entirely inside libsignal's JNI .so — see AndroidSignalProtocolEngine.
    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine =
        AndroidSignalProtocolEngine(store)

    // The dev relay for the phase-1 demo. The emulator reaches the dev host's loopback at 10.0.2.2;
    // a physical device needs this host's LAN IP, and phase 2 replaces the whole URL with the
    // relay's .onion address. 10.11.17.32 is the dev host's Wi-Fi address (2026-08-30) — a one-off
    // demo override; the emulator value is below in the comment for the next session.
    override fun relayClient(): RelayClient = KtorRelayClient("http://10.11.17.32:8080")
}
