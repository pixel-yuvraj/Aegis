package com.aegis.app.duress

import com.aegis.app.crypto.Argon2Params
import com.aegis.app.crypto.FAST_PARAMS
import com.aegis.app.crypto.FakeArgon2id
import com.aegis.app.crypto.FakeKeyVault
import com.aegis.app.crypto.InMemorySlotVaultStorage
import com.aegis.app.crypto.KeyVaultException
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVault
import com.aegis.app.crypto.constantTimeEquals
import com.aegis.app.crypto.platformAead
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Login.
 *
 * The tests that matter here are the ones asserting on *how much work* an attempt did, not only on
 * what it returned. A resolver that returns the right slot but stops early is still broken, because
 * the timing difference tells someone holding the phone that a second slot exists — and a decoy
 * account whose existence is detectable protects nobody.
 *
 * [FakeArgon2id.derivations] and [FakeKeyVault.unwrapCalls] exist for exactly this. Counting
 * derivations is a proxy for elapsed time that is deterministic and does not flake: with the real
 * Argon2id at m=64 MiB each one dominates the login, so "the same number of derivations in every
 * outcome" is the property that makes the timings indistinguishable.
 */
class SlotResolverTest {

    private val storage = InMemorySlotVaultStorage()
    private val keyVault = FakeKeyVault()
    private val argon2id = FakeArgon2id()
    private val vault = SlotVault(storage, keyVault, argon2id, platformAead())
    private val resolver = SlotResolver(vault)

    private val real = "real-password".toCharArray()
    private val duress = "duress-password".toCharArray()

    private fun provision() {
        vault.provision(real, duress, FAST_PARAMS).let { it.real.close(); it.decoy.close() }
        argon2id.derivations.clear()
        keyVault.unwrapCalls.clear()
    }

    @Test
    fun `the real password opens the real slot`() {
        provision()
        val outcome = assertIs<UnlockOutcome.Opened>(resolver.unlock(real))
        assertEquals(SlotId.REAL, outcome.slot)
        outcome.databaseKey.close()
    }

    @Test
    fun `the duress password opens the decoy slot and says so`() {
        provision()
        val outcome = assertIs<UnlockOutcome.Opened>(resolver.unlock(duress))
        // The caller needs to know which slot opened, because DECOY is what triggers the silent
        // kill switch in phase 5. It must never be reported to the user.
        assertEquals(SlotId.DECOY, outcome.slot)
        outcome.databaseKey.close()
    }

    @Test
    fun `the two slots return different database keys`() {
        provision()
        val realOutcome = assertIs<UnlockOutcome.Opened>(resolver.unlock(real))
        val decoyOutcome = assertIs<UnlockOutcome.Opened>(resolver.unlock(duress))
        assertFalse(
            constantTimeEquals(
                realOutcome.databaseKey.sqlCipherKey(),
                decoyOutcome.databaseKey.sqlCipherKey(),
            ),
        )
        realOutcome.databaseKey.close()
        decoyOutcome.databaseKey.close()
    }

    @Test
    fun `a wrong password is rejected with no detail`() {
        provision()
        // Rejected, specifically — not Unavailable. Unavailable would tell the user something about
        // device state, and a wrong password must produce exactly one indistinguishable outcome.
        assertIs<UnlockOutcome.Rejected>(resolver.unlock("wrong".toCharArray()))
        assertIs<UnlockOutcome.Rejected>(resolver.unlock("".toCharArray()))
        assertIs<UnlockOutcome.Rejected>(resolver.unlock("real-passwor".toCharArray()))
    }

    @Test
    fun `every slot is attempted whatever the password`() {
        provision()

        // The real password, which matches the *first* slot tried — the case where a short-circuit
        // would be easiest to write and hardest to notice.
        assertIs<UnlockOutcome.Opened>(resolver.unlock(real)).databaseKey.close()
        assertEquals(
            SlotId.all.size,
            argon2id.derivations.size,
            "login stopped after the real slot opened",
        )
        assertEquals(SlotId.all.map { it.keystoreAlias }, keyVault.unwrapCalls)

        // The duress password, which matches the second.
        argon2id.derivations.clear()
        keyVault.unwrapCalls.clear()
        assertIs<UnlockOutcome.Opened>(resolver.unlock(duress)).databaseKey.close()
        assertEquals(SlotId.all.size, argon2id.derivations.size)
        assertEquals(SlotId.all.map { it.keystoreAlias }, keyVault.unwrapCalls)

        // And a password that matches neither.
        argon2id.derivations.clear()
        keyVault.unwrapCalls.clear()
        assertIs<UnlockOutcome.Rejected>(resolver.unlock("wrong".toCharArray()))
        assertEquals(SlotId.all.size, argon2id.derivations.size)
        assertEquals(SlotId.all.map { it.keystoreAlias }, keyVault.unwrapCalls)
    }

    @Test
    fun `the cost of a login does not depend on which password was typed`() {
        provision()

        val costs = listOf(real, duress, "wrong".toCharArray(), "".toCharArray()).map { password ->
            argon2id.derivations.clear()
            val outcome = resolver.unlock(password)
            if (outcome is UnlockOutcome.Opened) outcome.databaseKey.close()
            // The parameters as well as the count: a slot provisioned at a lower cost would run
            // faster, so identical parameter lists are part of the same property.
            argon2id.derivations.toList()
        }
        assertEquals(1, costs.distinct().size, "logins cost different amounts: $costs")
        assertEquals(List(SlotId.all.size) { FAST_PARAMS }, costs.first())
    }

    @Test
    fun `after the real key is destroyed the duress password still works, at the same cost`() {
        provision()
        vault.destroySlotKey(SlotId.REAL)

        val outcome = assertIs<UnlockOutcome.Opened>(resolver.unlock(duress))
        assertEquals(SlotId.DECOY, outcome.slot)
        outcome.databaseKey.close()

        // This is why SlotVault derives the KEK before touching the hardware. If the missing alias
        // short-cut the derivation, a post-kill-switch login would be measurably faster than a
        // normal one, and the duration of the login would announce that this phone has been wiped.
        assertEquals(
            SlotId.all.size,
            argon2id.derivations.size,
            "a destroyed slot skipped its derivation",
        )
        assertEquals(SlotId.all.map { it.keystoreAlias }, keyVault.unwrapCalls)
    }

    @Test
    fun `after the real key is destroyed the real password is rejected, not honoured`() {
        provision()
        vault.destroySlotKey(SlotId.REAL)

        // The correct password now opens nothing. Reported as Unavailable rather than Rejected:
        // the real slot failed for a device-state reason, and telling the user "wrong password"
        // would send them hunting for a typo in a password that is perfectly correct.
        val outcome = assertIs<UnlockOutcome.Unavailable>(resolver.unlock(real))
        assertEquals(KeyVaultException.Reason.KEY_MISSING, outcome.cause.reason)
        assertEquals(SlotId.all.size, argon2id.derivations.size)
    }

    @Test
    fun `destroying both keys leaves nothing openable`() {
        provision()
        SlotId.all.forEach { vault.destroySlotKey(it) }

        for (password in listOf(real, duress, "wrong".toCharArray())) {
            argon2id.derivations.clear()
            assertIs<UnlockOutcome.Unavailable>(resolver.unlock(password))
            assertEquals(SlotId.all.size, argon2id.derivations.size)
        }
    }

    @Test
    fun `an unprovisioned vault rejects every password`() {
        assertFalse(vault.isProvisioned())
        assertIs<UnlockOutcome.Rejected>(resolver.unlock(real))
        // No records means no salts and no parameters, so there is nothing to derive against. This
        // is the one state where the cost legitimately differs, and it is not a leak: an
        // unprovisioned device has no account to hide.
        assertTrue(argon2id.derivations.isEmpty())
    }

    @Test
    fun `a changed real password resolves to the real slot and the old one does not`() {
        provision()
        val next = "a-new-real-password".toCharArray()
        assertTrue(vault.changePassword(SlotId.REAL, real, next, FAST_PARAMS))

        assertIs<UnlockOutcome.Opened>(resolver.unlock(next)).let {
            assertEquals(SlotId.REAL, it.slot)
            it.databaseKey.close()
        }
        assertIs<UnlockOutcome.Rejected>(resolver.unlock(real))
        // The decoy is unaffected by a change to the real slot.
        assertIs<UnlockOutcome.Opened>(resolver.unlock(duress)).let {
            assertEquals(SlotId.DECOY, it.slot)
            it.databaseKey.close()
        }
    }

    @Test
    fun `slots provisioned at different costs still cost the same to try`() {
        provision()
        // A password change re-derives with whatever parameters are current, so after an app
        // update raises the cost for one slot the two records can legitimately disagree. The login
        // still touches both, which is what has to hold; the per-slot durations differ, and that
        // is a real residual difference worth stating rather than papering over — it is bounded by
        // how much the defaults have moved, not by whether a duress slot exists.
        val heavier = Argon2Params(memoryKib = 4096, iterations = 2, parallelism = 1)
        assertTrue(vault.changePassword(SlotId.REAL, real, real, heavier))

        argon2id.derivations.clear()
        assertIs<UnlockOutcome.Opened>(resolver.unlock(real)).databaseKey.close()
        assertEquals(listOf(heavier, FAST_PARAMS), argon2id.derivations)
    }
}
