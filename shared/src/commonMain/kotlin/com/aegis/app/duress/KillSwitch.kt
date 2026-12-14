package com.aegis.app.duress

import com.aegis.app.crypto.KeyVault
import com.aegis.app.net.RelayClient

import com.aegis.app.translate.TranslationManager

/**
 * Manages silent duress wipes and user-initiated emergency wipes.
 *
 * Primary security guarantee: [KeyVault.destroyKey] destroys the non-exportable hardware Keystore
 * wrapping key for the target alias. Once destroyed, the on-disk encrypted database is permanently
 * unrecoverable.
 */
class KillSwitch(
    private val keyVault: KeyVault,
    private val relayClient: RelayClient? = null,
    private val translationManager: TranslationManager? = null,
) {

    /**
     * Executes a silent local kill switch when a duress password is used.
     *
     * Destroys the real Keystore alias (`aegis.ks.real`) immediately.
     * If a real relay token is available, fires a best-effort remote account deletion.
     * Operates silently without showing any UI dialog, toast, or warning.
     */
    suspend fun executeSilentDuressWipe(realToken: String? = null) {
        keyVault.destroyKey(REAL_ALIAS)
        translationManager?.wipeAllModels()
        if (realToken != null && relayClient != null) {
            try {
                relayClient.deleteAccount(realToken)
            } catch (_: Throwable) {
                // Network failure must never block or delay local destruction
            }
        }
    }

    /**
     * Executes an emergency manual wipe, destroying both real and decoy Keystore aliases.
     */
    suspend fun executeEmergencyWipe() {
        keyVault.destroyKey(REAL_ALIAS)
        keyVault.destroyKey(DECOY_ALIAS)
        translationManager?.wipeAllModels()
    }

    companion object {
        const val REAL_ALIAS = "aegis.ks.real"
        const val DECOY_ALIAS = "aegis.ks.decoy"
    }
}
