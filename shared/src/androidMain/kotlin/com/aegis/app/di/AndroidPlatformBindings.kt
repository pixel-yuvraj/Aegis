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

    override fun slotVaultStorage(name: String): SlotVaultStorage =
        fileSlotVaultStorage(appContext.noBackupFilesDir.absolutePath, name)

    override fun driverFactory(name: String): DriverFactory = SqlCipherDriverFactory(appContext, name)

    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine =
        AndroidSignalProtocolEngine(store)

    /**
     * Resolves the relay URL.
     * Checks SharedPreferences for a custom relay URL/IP configured by the user,
     * or defaults to the production cloud relay URL (`https://aegis-relay.koyeb.app`).
     */
    override fun relayClient(): RelayClient {
        val prefs = appContext.getSharedPreferences("aegis_net_prefs", Context.MODE_PRIVATE)
        val customIp = prefs.getString("relay_ip", null)?.trim()
        val hostUrl = when {
            customIp.isNullOrEmpty() -> DEFAULT_RELAY_URL
            customIp.startsWith("http://") || customIp.startsWith("https://") -> customIp
            else -> "http://$customIp:8080"
        }
        return KtorRelayClient(hostUrl)
    }

    override fun torProvider(): com.aegis.app.net.TorProvider =
        com.aegis.app.net.AndroidTorProvider(appContext)

    companion object {
        const val DEFAULT_RELAY_URL = "https://aegis-relay-xiu7.onrender.com"
    }
}
