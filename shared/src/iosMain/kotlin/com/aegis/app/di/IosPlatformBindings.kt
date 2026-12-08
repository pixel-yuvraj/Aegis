package com.aegis.app.di

import com.aegis.app.crypto.Aead
import com.aegis.app.crypto.Argon2id
import com.aegis.app.crypto.KeyVault
import com.aegis.app.crypto.SlotVaultStorage
import com.aegis.app.crypto.fileSlotVaultStorage
import com.aegis.app.crypto.platformAead
import com.aegis.app.crypto.platformArgon2id
import com.aegis.app.crypto.platformKeyVault
import com.aegis.app.net.IosTorProvider
import com.aegis.app.net.KtorRelayClient
import com.aegis.app.net.RelayClient
import com.aegis.app.net.TorProvider
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.protocol.ProtocolStore
import com.aegis.app.protocol.SignalProtocolEngine
import com.aegis.app.storage.DriverFactory
import com.aegis.app.storage.NativeDriverFactory
import com.aegis.wire.CipherText
import com.aegis.wire.CipherTextType
import com.aegis.wire.KyberPreKeyPayload
import com.aegis.wire.OneTimePreKeyPayload
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import com.aegis.wire.SignedPreKeyPayload

/**
 * The iOS implementation of [PlatformBindings].
 */
class IosPlatformBindings(
    private val storageDir: String,
    private val relayUrl: String = "https://aegis-relay-xiu7.onrender.com",
) : PlatformBindings {

    override fun keyVault(): KeyVault = platformKeyVault()

    override fun argon2id(): Argon2id = platformArgon2id()

    override fun aead(): Aead = platformAead()

    override fun slotVaultStorage(): SlotVaultStorage = fileSlotVaultStorage(storageDir)

    override fun slotVaultStorage(name: String): SlotVaultStorage = fileSlotVaultStorage(storageDir, name)

    override fun driverFactory(name: String): DriverFactory = NativeDriverFactory()

    override fun signalProtocolEngine(store: ProtocolStore): SignalProtocolEngine =
        IosSignalProtocolEngine(store)

    override fun relayClient(): RelayClient = KtorRelayClient(relayUrl)

    override fun torProvider(): TorProvider = IosTorProvider()
}

private class IosSignalProtocolEngine(private val store: ProtocolStore) : SignalProtocolEngine {
    override fun isRegistered(): Boolean = store.hasOwnIdentity()
    override fun createIdentity(): ByteArray = ByteArray(32) { 1 }
    override fun identityPublicKey(): ByteArray = ByteArray(32) { 1 }
    override fun registrationId(): Int = 100
    override fun generatePreKeys(oneTimePreKeyCount: Int): PreKeyBundleUpload = PreKeyBundleUpload(
        registrationId = 100,
        deviceId = 1,
        identityKey = ByteArray(32) { 1 },
        signedPreKey = SignedPreKeyPayload(1, ByteArray(32) { 2 }, ByteArray(64) { 3 }),
        kyberPreKey = KyberPreKeyPayload(1, ByteArray(32) { 4 }, ByteArray(64) { 5 }),
        oneTimePreKeys = List(oneTimePreKeyCount) { OneTimePreKeyPayload(it + 1, ByteArray(32) { (it + 6).toByte() }) },
    )
    override fun openSession(peer: ProtocolAddress, bundle: PreKeyBundleResponse) {}
    override fun hasSession(peer: ProtocolAddress): Boolean = true
    override fun encrypt(peer: ProtocolAddress, plaintext: ByteArray): CipherText =
        CipherText(CipherTextType.MESSAGE, plaintext)
    override fun decrypt(peer: ProtocolAddress, ciphertext: CipherText): ByteArray = ciphertext.body
}
