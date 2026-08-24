package com.aegis.app.crypto

import androidx.test.platform.app.InstrumentationRegistry
import com.aegis.app.duress.SlotResolver
import com.aegis.app.duress.UnlockOutcome
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The whole hierarchy end to end with nothing faked: real Android Keystore, real Argon2id, real
 * file on real storage.
 *
 * The host tests prove the logic; this proves the assembly. It is the only place where a mistake in
 * how the three platform pieces fit together — a Keystore blob the file cannot hold, a KEK size the
 * KDF will not produce, an atomic rename that does not survive — can actually surface.
 *
 * ## Note on aliases
 *
 * This test uses [SlotId]'s production aliases, because [SlotVault] derives them from the slot and
 * that is exactly the wiring under test. It is safe here only because an instrumentation test of
 * `:shared` runs under the library's own test application id and therefore its own uid, so its
 * Keystore namespace is not the shipped app's. [cleanUp] destroys both aliases regardless, so a
 * failing test does not leave keys behind for the next run to trip over.
 */
class SlotVaultDeviceTest {

    private lateinit var directory: File
    private lateinit var vault: SlotVault

    private val real = "a-real-password-1".toCharArray()
    private val duress = "a-duress-password-2".toCharArray()

    // The production cost, deliberately: this suite is where the real Argon2id runs, and testing
    // the assembly at a cost nobody ships would leave the shipped configuration untried. Each
    // unlock therefore pays two derivations at m=64 MiB, which is the point.
    private val params = Argon2Params.DEFAULT

    @BeforeTest
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // noBackupFilesDir, matching where production must put it — see FileSlotVaultStorage.
        directory = File(context.noBackupFilesDir, "slot-vault-device-test").apply {
            deleteRecursively()
            mkdirs()
        }
        // Any alias left by a previous run would let a stale key open a fresh file, or block
        // provisioning that should have succeeded.
        SlotId.all.forEach { platformKeyVault().destroyKey(it.keystoreAlias) }
        vault = newVault()
    }

    @AfterTest
    fun cleanUp() {
        SlotId.all.forEach { platformKeyVault().destroyKey(it.keystoreAlias) }
        directory.deleteRecursively()
    }

    private fun newVault() = SlotVault(
        storage = fileSlotVaultStorage(directory.path),
        keyVault = platformKeyVault(),
        argon2id = platformArgon2id(),
        aead = platformAead(),
    )

    private fun provision() =
        vault.provision(real, duress, params).also { it.real.close(); it.decoy.close() }

    @Test
    fun provisioningWritesOneFixedSizeFile() {
        assertFalse(vault.isProvisioned())
        provision()

        val file = File(directory, "slots.bin")
        assertTrue(file.isFile, "slots.bin was not written")
        assertEquals(
            SlotRecordCodec.FILE_SIZE,
            file.length().toInt(),
            "the real Keystore's wrapped blob does not fit the fixed record",
        )
        assertFalse(File(directory, "slots.bin.tmp").exists(), "the temp file was left behind")
        assertTrue(vault.isProvisioned())
    }

    @Test
    fun eachPasswordOpensOnlyItsOwnSlot() {
        provision()
        assertNotNull(vault.unlockSlot(SlotId.REAL, real)).close()
        assertNotNull(vault.unlockSlot(SlotId.DECOY, duress)).close()
        assertNull(vault.unlockSlot(SlotId.DECOY, real))
        assertNull(vault.unlockSlot(SlotId.REAL, duress))
        assertNull(vault.unlockSlot(SlotId.REAL, "wrong".toCharArray()))
    }

    @Test
    fun theAccountSurvivesAProcessBoundary() {
        val keys = vault.provision(real, duress, params)
        val expected = keys.real.sqlCipherKey()
        keys.real.close()
        keys.decoy.close()

        // A brand-new vault over the same directory, holding no state: the same path an app restart
        // takes. Nothing but slots.bin and the Keystore carries the account forward.
        val reopened = assertNotNull(newVault().unlockSlot(SlotId.REAL, real))
        assertContentEquals(expected, reopened.sqlCipherKey())
        reopened.close()
    }

    @Test
    fun noPlaintextKeyMaterialReachesDisk() {
        val keys = vault.provision(real, duress, params)
        val onDisk = File(directory, "slots.bin").readBytes()
        for (raw in listOf(keys.real.exportForWrapping(), keys.decoy.exportForWrapping())) {
            assertFalse(contains(onDisk, raw), "a raw database key is on disk")
        }
        for (derived in listOf(keys.real.sqlCipherKey(), keys.decoy.sqlCipherKey())) {
            assertFalse(contains(onDisk, derived), "a derived SQLCipher key is on disk")
        }
        assertFalse(contains(onDisk, encodeUtf8(real)), "the password is on disk")
        assertFalse(contains(onDisk, encodeUtf8(duress)), "the duress password is on disk")
        keys.real.close()
        keys.decoy.close()
    }

    @Test
    fun loginResolvesBothSlotsThroughTheRealStack() {
        provision()
        val resolver = SlotResolver(newVault())

        assertIs<UnlockOutcome.Opened>(resolver.unlock(real)).let {
            assertEquals(SlotId.REAL, it.slot)
            it.databaseKey.close()
        }
        assertIs<UnlockOutcome.Opened>(resolver.unlock(duress)).let {
            assertEquals(SlotId.DECOY, it.slot)
            it.databaseKey.close()
        }
        assertIs<UnlockOutcome.Rejected>(resolver.unlock("neither".toCharArray()))
    }

    @Test
    fun theKillSwitchLeavesTheRealSlotUnrecoverableAndTheDecoyIntact() {
        provision()
        val before = File(directory, "slots.bin").readBytes()

        vault.destroySlotKey(SlotId.REAL)

        // The correct password no longer helps, on real hardware, because the outer wrapping key is
        // gone from the Keystore and cannot be reconstructed from anything on the device.
        assertFailsWith<KeyVaultException> { newVault().unlockSlot(SlotId.REAL, real) }
        // Even after the alias is regenerated — which is what a re-registration on the same device
        // would do — the old record stays shut.
        platformKeyVault().ensureKey(SlotId.REAL.keystoreAlias)
        assertNull(
            newVault().unlockSlot(SlotId.REAL, real),
            "the real slot reopened under a regenerated alias",
        )

        // And the decoy is untouched, which is what makes the duress path survive its own wipe.
        assertNotNull(newVault().unlockSlot(SlotId.DECOY, duress)).close()
        // The file is byte-identical: nothing about it says a wipe happened.
        assertContentEquals(before, File(directory, "slots.bin").readBytes())
    }

    @Test
    fun aPasswordChangePreservesTheDatabaseKey() {
        val keys = vault.provision(real, duress, params)
        val before = keys.real.sqlCipherKey()
        keys.real.close()
        keys.decoy.close()

        val next = "a-different-real-password-3".toCharArray()
        assertTrue(vault.changePassword(SlotId.REAL, real, next, params))

        val after = assertNotNull(newVault().unlockSlot(SlotId.REAL, next))
        assertContentEquals(before, after.sqlCipherKey())
        after.close()
        assertNull(newVault().unlockSlot(SlotId.REAL, real))
        assertEquals(SlotRecordCodec.FILE_SIZE, File(directory, "slots.bin").length().toInt())
    }

    @Test
    fun theFileIsReplacedAtomicallyRatherThanEditedInPlace() {
        provision()
        val file = File(directory, "slots.bin")
        val firstModified = file.lastModified()

        assertTrue(vault.changePassword(SlotId.DECOY, duress, "another-duress-4".toCharArray(), params))

        // Same length, no temp file left, still decodable. A partial in-place edit would show up as
        // any of the three going wrong.
        assertEquals(SlotRecordCodec.FILE_SIZE, file.length().toInt())
        assertFalse(File(directory, "slots.bin.tmp").exists())
        assertNotNull(SlotRecordCodec.decode(file.readBytes()))
        assertTrue(file.lastModified() >= firstModified)
    }

    @Test
    fun anEmptyDirectoryIsNotAnAccount() {
        assertFalse(vault.isProvisioned())
        assertNull(vault.unlockSlot(SlotId.REAL, real))
        assertIs<UnlockOutcome.Rejected>(SlotResolver(vault).unlock(real))
    }

    @Test
    fun aCorruptFileIsNotAnAccount() {
        provision()
        val file = File(directory, "slots.bin")
        file.writeBytes(file.readBytes().copyOfRange(0, 100))

        assertFalse(newVault().isProvisioned())
        assertNull(newVault().unlockSlot(SlotId.REAL, real))
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (start in 0..haystack.size - needle.size) {
            for (i in needle.indices) {
                if (haystack[start + i] != needle[i]) continue@outer
            }
            return true
        }
        return false
    }
}
