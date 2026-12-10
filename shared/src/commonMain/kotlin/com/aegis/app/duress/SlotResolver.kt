package com.aegis.app.duress

import com.aegis.app.crypto.DatabaseKey
import com.aegis.app.crypto.KeyVaultException
import com.aegis.app.crypto.SlotId
import com.aegis.app.crypto.SlotVault

/**
 * Login. Resolves a password to a slot, or to a generic failure.
 *
 * ## The invariant
 *
 * **Every unlock attempt tries every slot, in [SlotId.all] order, regardless of outcome.** No
 * early exit on the first match, no reordering, no skipping a slot because the previous one
 * worked. This is not defensive tidiness; it is the property the duress scheme rests on.
 *
 * If login returned as soon as the real slot opened, then a real password would take one
 * Argon2id derivation and a duress password would take two. At m=64 MiB, t=3, that difference is
 * hundreds of milliseconds — trivially measurable by someone who can watch the screen, and
 * enough to reveal that a second slot exists at all. Since the entire value of a decoy account
 * is that the person holding the phone believes they have seen everything, a measurable
 * "there is more here" signal defeats it completely.
 *
 * So the cost of a login is fixed at one derivation per slot, whichever password was typed and
 * whether or not any of them matched. [SlotVault.unlockSlot] is deliberately `internal` and this
 * class is the only intended caller.
 *
 * ## What a failure says
 *
 * Both slots failing produces one [UnlockOutcome.Rejected] with no detail. The UI must render a
 * single generic message — never "wrong real password", never a hint that a duress slot exists,
 * never a count of remaining attempts that differs between slots.
 *
 * ## Precedence
 *
 * If more than one slot were to open with the same password, [SlotId.all] order decides and
 * [SlotId.REAL] wins. Provisioning rejects equal passwords so this should be unreachable; it is
 * defined anyway, because leaving it undefined would mean the outcome depended on iteration
 * order somewhere further down.
 */
class SlotResolver(private val vault: SlotVault) {

    /**
     * Attempts [password] against every slot.
     *
     * The caller owns the returned [DatabaseKey] and must close it. [password] is not wiped here
     * — the caller may still need it, for instance to register the same password server-side —
     * so the caller must wipe it.
     */
    fun unlock(password: CharArray): UnlockOutcome {
        // Materialised eagerly, one entry per slot. Every slot is attempted before anything is
        // inspected: there is no point in this function at which an earlier result can influence
        // whether a later attempt runs.
        val attempts: List<Attempt> = SlotId.all.map { slot ->
            try {
                Attempt(slot, vault.unlockSlot(slot, password), null)
            } catch (e: KeyVaultException) {
                // A hardware-key problem in one slot must not abort the others. After a kill
                // switch, exactly this happens: the real alias is gone (KEY_MISSING) while the
                // decoy alias still opens normally, and the duress password has to keep working.
                Attempt(slot, null, e)
            }
        }

        val opened = attempts.filter { it.unlocked != null }
        if (opened.isEmpty()) {
            val failure = attempts.firstNotNullOfOrNull { it.failure }
            return if (failure != null) UnlockOutcome.Unavailable(failure) else UnlockOutcome.Rejected
        }

        // Close every extra key before returning, so a hypothetical second match does not leave
        // an unwrapped database key alive with no owner.
        val winner = opened.first()
        opened.drop(1).forEach { it.unlocked?.databaseKey?.close() }
        val unlocked = requireNotNull(winner.unlocked)
        return UnlockOutcome.Opened(winner.slot, unlocked.databaseKey, unlocked.extraPayload)
    }

    private class Attempt(
        val slot: SlotId,
        val unlocked: com.aegis.app.crypto.UnlockedSlot?,
        val failure: KeyVaultException?,
    )
}

/** The result of an unlock attempt. */
sealed interface UnlockOutcome {

    /**
     * A slot opened.
     *
     * [slot] tells the caller which mode to enter. When it is [SlotId.DECOY] the caller must
     * also fire the kill switch, silently and without any cancel affordance — see phase 5. That
     * coupling is deliberately *not* done here: this class resolves keys and nothing else, so
     * that the wipe path is one obvious call site rather than a side effect buried in login.
     */
    class Opened(
        val slot: SlotId,
        val databaseKey: DatabaseKey,
        val extraPayload: ByteArray? = null,
    ) : UnlockOutcome

    /**
     * No slot opened. Carries no detail, by design.
     *
     * The UI renders exactly one message for this, identical in wording and in timing whatever
     * the user typed.
     */
    data object Rejected : UnlockOutcome

    /**
     * No slot opened, and at least one failed for a device-state reason rather than a wrong
     * password — a locked device, or a key the platform invalidated.
     *
     * Distinct from [Rejected] because the remedies differ: "try again" versus "this device can
     * no longer open this account". Reporting it as a wrong password would send a user hunting
     * for a typo in a password that is perfectly correct.
     */
    class Unavailable(val cause: KeyVaultException) : UnlockOutcome
}
