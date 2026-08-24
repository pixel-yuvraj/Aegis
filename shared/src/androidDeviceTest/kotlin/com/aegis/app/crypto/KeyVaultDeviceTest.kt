package com.aegis.app.crypto

import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The real Android Keystore.
 *
 * The host tests substitute a fake key vault whose "hardware" is an in-memory AES key, which
 * verifies that [SlotVault] uses the interface correctly but says nothing about whether the
 * platform behaves as assumed. Everything specific to the Keystore is here: that the key is really
 * non-exportable, that two aliases are really independent, that destroying an alias is really
 * terminal, and that a key survives a process boundary.
 *
 * Deliberately uses its own aliases rather than [SlotId]'s. A test that generated and destroyed
 * `aegis.ks.real` would be indistinguishable from a kill switch, and the habit of pointing tests
 * at production aliases is how a test run ends up wiping an account.
 */
class KeyVaultDeviceTest {

    private val vault = platformKeyVault()

    private val aliasA = "aegis.test.vault.a"
    private val aliasB = "aegis.test.vault.b"

    private val plaintext = ByteArray(32) { (it * 7).toByte() }
    private val aad = "associated".encodeToByteArray()

    @AfterTest
    fun cleanUp() {
        vault.destroyKey(aliasA)
        vault.destroyKey(aliasB)
    }

    @Test
    fun aFreshKeyReportsItsProtectionLevel() {
        val level = vault.ensureKey(aliasA)
        assertTrue(vault.containsKey(aliasA))

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val hasStrongBox = context.packageManager
            .hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

        // The only assertion the platform actually licenses. API 28 gives us the *ability* to ask
        // for StrongBox, not the guarantee of getting it, so a device without the feature landing
        // in TRUSTED_ENVIRONMENT is correct behaviour and not a failure.
        if (hasStrongBox) {
            assertEquals(
                KeyProtectionLevel.STRONGBOX,
                level,
                "the device advertises StrongBox but the key did not land there",
            )
        }
        // SOFTWARE on a physical device would mean the key is in the app's own process memory and
        // the entire hierarchy is unprotected against a device image. It is a legitimate emulator
        // result, so it is reported rather than asserted — a fact the phase 6 threat model needs,
        // and a reason the app must surface the level to the user rather than assume it.
        println(
            "KeyProtectionLevel on ${Build.MANUFACTURER} ${Build.MODEL} " +
                "(API ${Build.VERSION.SDK_INT}, FEATURE_STRONGBOX_KEYSTORE=$hasStrongBox): $level",
        )
    }

    @Test
    fun ensureKeyDoesNotReplaceAnExistingKey() {
        // The single most damaging possible bug in this class. ensureKey runs on every launch; if
        // it regenerated the key it would orphan slots.bin and destroy the account on restart.
        vault.ensureKey(aliasA)
        val sealed = vault.wrap(aliasA, plaintext, aad)
        vault.ensureKey(aliasA)
        vault.ensureKey(aliasA)
        assertContentEquals(plaintext, vault.unwrap(aliasA, sealed, aad))
    }

    @Test
    fun theKeyIsNotExportable() {
        vault.ensureKey(aliasA)
        // Read back through the platform API rather than through our own class, so this is a check
        // on the Keystore and not on our wrapper.
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = assertNotNull(keyStore.getKey(aliasA, null) as? SecretKey)
        assertNull(key.encoded, "the Keystore handed out raw key bytes")

        val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        @Suppress("NewApi", "DEPRECATION")
        val inHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            info.securityLevel != KeyProperties.SECURITY_LEVEL_SOFTWARE
        } else {
            info.isInsideSecureHardware
        }
        println("KeyInfo: inHardware=$inHardware, origin=${info.origin}, size=${info.keySize}")
        // Not asserted: emulators legitimately report software-backed keys. Note also that KeyInfo
        // exposes no accessor for setUnlockedDeviceRequired, so that flag cannot be read back and
        // verified here — it is evidenced only by generation succeeding with it set. Confirming it
        // takes a manual check: lock the screen and observe unwrap failing.
    }

    @Test
    fun wrapAndUnwrapRoundTrip() {
        vault.ensureKey(aliasA)
        val sealed = vault.wrap(aliasA, plaintext, aad)
        assertFalse(
            sealed.contentEquals(plaintext),
            "wrap returned something containing the plaintext verbatim",
        )
        assertContentEquals(plaintext, vault.unwrap(aliasA, sealed, aad))
        // Two wraps of the same input must differ: the Keystore generates the IV, and a repeated
        // IV under one AES-GCM key is a total break, not a degradation.
        assertFalse(sealed.contentEquals(vault.wrap(aliasA, plaintext, aad)))
    }

    @Test
    fun theWrongAssociatedDataIsRejected() {
        vault.ensureKey(aliasA)
        val sealed = vault.wrap(aliasA, plaintext, aad)
        assertNull(vault.unwrap(aliasA, sealed, "different".encodeToByteArray()))
        assertNull(vault.unwrap(aliasA, sealed, ByteArray(0)))
        // Still fine afterwards: a rejected unwrap must not leave the key unusable.
        assertContentEquals(plaintext, vault.unwrap(aliasA, sealed, aad))
    }

    @Test
    fun tamperedCiphertextIsRejected() {
        vault.ensureKey(aliasA)
        val sealed = vault.wrap(aliasA, plaintext, aad)
        for (index in intArrayOf(1, sealed.size / 2, sealed.size - 1)) {
            val tampered = sealed.copyOf()
            tampered[index] = (tampered[index].toInt() xor 0x01).toByte()
            assertNull(
                runCatching { vault.unwrap(aliasA, tampered, aad) }.getOrNull(),
                "a flipped bit at $index was accepted",
            )
        }
        assertNull(runCatching { vault.unwrap(aliasA, ByteArray(0), aad) }.getOrNull())
    }

    @Test
    fun twoAliasesAreIndependentKeys() {
        vault.ensureKey(aliasA)
        vault.ensureKey(aliasB)
        val sealedByA = vault.wrap(aliasA, plaintext, aad)

        // The premise of the whole two-slot design: the decoy's record must be meaningless to the
        // real slot's key and vice versa. If the Keystore ever aliased these, the kill switch would
        // take the decoy down with the account.
        assertNull(vault.unwrap(aliasB, sealedByA, aad), "alias B opened alias A's blob")
        assertContentEquals(plaintext, vault.unwrap(aliasA, sealedByA, aad))
    }

    @Test
    fun destroyingAKeyIsTerminal() {
        vault.ensureKey(aliasA)
        val sealed = vault.wrap(aliasA, plaintext, aad)

        vault.destroyKey(aliasA)

        assertFalse(vault.containsKey(aliasA))
        val failure = assertFailsWith<KeyVaultException> { vault.unwrap(aliasA, sealed, aad) }
        assertEquals(KeyVaultException.Reason.KEY_MISSING, failure.reason)

        // And regenerating under the same alias does not resurrect the old blob. This is what makes
        // the kill switch a cryptographic guarantee rather than a file deletion: the bytes may
        // survive on flash, but nothing on the device can decrypt them again.
        vault.ensureKey(aliasA)
        assertNull(
            vault.unwrap(aliasA, sealed, aad),
            "a blob from a destroyed key opened under its replacement",
        )
    }

    @Test
    fun destroyingOneAliasLeavesTheOtherWorking() {
        vault.ensureKey(aliasA)
        vault.ensureKey(aliasB)
        val sealedByB = vault.wrap(aliasB, plaintext, aad)

        vault.destroyKey(aliasA)

        assertFalse(vault.containsKey(aliasA))
        assertTrue(vault.containsKey(aliasB))
        assertContentEquals(plaintext, vault.unwrap(aliasB, sealedByB, aad))
    }

    @Test
    fun destroyingAMissingKeyIsSilent() {
        // The kill switch must never fail, and must never throw on a path that has already run.
        vault.destroyKey("aegis.test.vault.never-created")
        vault.destroyKey(aliasA)
        vault.destroyKey(aliasA)
    }

    @Test
    fun aMissingKeyIsDistinguishedFromAnUnusableOne() {
        assertFalse(vault.containsKey(aliasA))
        val failure = assertFailsWith<KeyVaultException> { vault.wrap(aliasA, plaintext, aad) }
        // KEY_MISSING specifically. Conflating "never provisioned" with "present but broken" would
        // make an unprovisioned device look like a wiped one to the login screen.
        assertEquals(KeyVaultException.Reason.KEY_MISSING, failure.reason)
    }

    @Test
    fun keysSurviveANewVaultInstance() {
        vault.ensureKey(aliasA)
        val sealed = vault.wrap(aliasA, plaintext, aad)
        // A new instance holds no state of its own; the key lives in the Keystore, which is what
        // makes this survive a process death and an app restart.
        assertContentEquals(plaintext, platformKeyVault().unwrap(aliasA, sealed, aad))
    }
}
