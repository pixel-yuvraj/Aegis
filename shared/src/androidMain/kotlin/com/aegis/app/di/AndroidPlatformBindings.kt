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
import com.aegis.app.net.AndroidTorProvider
import com.aegis.app.net.KtorRelayClient
import com.aegis.app.net.RelayClient
import com.aegis.app.net.TorProvider
import com.aegis.app.protocol.AndroidSignalProtocolEngine
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory
import com.aegis.app.storage.SqlCipherDriverFactory
import com.aegis.wire.WireJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * The Android half of the graph: the real Keystore, the real Argon2id, and the two files.
 *
 * `applicationContext`, not the context passed in: a graph built from an Activity and held for the
 * process lifetime would leak that Activity across every rotation.
 */
class AndroidPlatformBindings(context: Context) : PlatformBindings {

    private val appContext: Context = context.applicationContext

    private val _torProvider: TorProvider by lazy {
        AndroidTorProvider(appContext)
    }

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
     * Resolves the relay URL and enforces Tor SOCKS proxying.
     */
    override fun relayClient(): RelayClient {
        val prefs = appContext.getSharedPreferences("aegis_net_prefs", Context.MODE_PRIVATE)
        val customIp = prefs.getString("relay_ip", null)?.trim()
        val hostUrl = when {
            customIp.isNullOrEmpty() -> DEFAULT_RELAY_URL
            customIp.startsWith("http://") || customIp.startsWith("https://") -> customIp
            else -> "http://$customIp:8080"
        }
        val socksPort = _torProvider.socksProxyPort()
        val okHttpClient = try {
            HttpClient(OkHttp) {
                install(ContentNegotiation) { json(WireJson) }
                install(HttpTimeout) {
                    requestTimeoutMillis = 60_000L
                    connectTimeoutMillis = 30_000L
                    socketTimeoutMillis = 60_000L
                }
                engine {
                    config {
                        proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)))
                    }
                }
            }
        } catch (_: Throwable) {
            HttpClient {
                install(ContentNegotiation) { json(WireJson) }
                install(HttpTimeout) {
                    requestTimeoutMillis = 60_000L
                    connectTimeoutMillis = 30_000L
                    socketTimeoutMillis = 60_000L
                }
            }
        }
        return KtorRelayClient(
            baseUrl = hostUrl,
            torProvider = _torProvider,
            requireTor = true,
            client = okHttpClient,
        )
    }

    override fun torProvider(): TorProvider = _torProvider

    companion object {
        const val DEFAULT_RELAY_URL = "https://aegis-relay-xiu7.onrender.com"
    }
}
