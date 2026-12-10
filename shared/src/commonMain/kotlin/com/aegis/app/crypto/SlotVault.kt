package com.aegis.app.crypto

/**
 * The key hierarchy (decision D5).
 *
 * ```
 * password ──Argon2id(salt_slot, m=64MiB, t=3, p=4)──▶ KEK_slot
 * DBK_slot  (32 bytes from the CSPRNG, once, at registration)
 *     ──AES-256-GCM(KEK_slot)──────────────────────▶ inner
 *     ──AES-256-GCM(Keystore key, hardware-backed)─▶ outer  ──▶ slots.bin
 * ```
 *
 * The two wrapping layers are **nested, not parallel**. Only the doubly-wrapped blob reaches
 * disk, so opening a slot needs the password *and* this device's non-exportable hardware key.
 * The plan's diagram can be read as wrapping the database key twice independently; that reading
 * would put a password-only-openable blob on disk, and destroying the Keystore alias would then
 * leave the real database still recoverable by anyone who later learned the password — which
 * would make the kill switch's central claim false. Nesting is what makes alias destruction
 * terminal.
 *
 * The password never keys the database. The database key is random and independent, so a
 * password change rewraps 32 bytes ([changePassword]) instead of re-encrypting the whole
 * database through `PRAGMA rekey`.
 *
 * This class handles a *single* slot at a time and knows nothing about duress. The rule that
 * login always attempts both slots lives in `duress.SlotResolver`, which is the only intended
 * caller of [unlockSlot].
 */
class SlotVault(
    private val storage: SlotVaultStorage,
    private val keyVault: KeyVault,
    private val argon2id: Argon2id,
    private val aead: Aead,
    val keystoreAliasPrefix: String = "aegis.ks",
) {

    fun aliasFor(slot: SlotId): String = when (slot) {
        SlotId.REAL -> "$keystoreAliasPrefix.real"
        SlotId.DECOY -> "$keystoreAliasPrefix.decoy"
    }

    /** Whether both slots have been provisioned. */
    fun isProvisioned(): Boolean = readRecords() != null

    /**
     * Creates both slots and returns their database keys.
     *
     * Both are created together and unconditionally, at registration, whether or not the user
     * has thought about duress yet — see [SlotId] for why a lazily created decoy slot would give
     * the scheme away.
     *
     * The caller owns both returned keys and must close them. The decoy key is needed
     * immediately to seed the decoy database (phase 5); until that exists it should be closed
     * straight away rather than held.
     *
     * @throws IllegalArgumentException if the two passwords are equal, which would make the
     *   duress password indistinguishable from the real one and silently disable the scheme.
     * @throws IllegalStateException if a vault already exists. Overwriting it would destroy the
     *   only wrapped copy of the existing database key.
     */
    fun provision(
        realPassword: CharArray,
        duressPassword: CharArray,
        params: Argon2Params = Argon2Params.DEFAULT,
        decoyExtraPayload: ByteArray? = null,
    ): ProvisionedKeys {
        check(!isProvisioned()) { "slot vault already provisioned" }
        require(!constantTimeEquals(realPassword, duressPassword)) {
            "the duress password must differ from the real password"
        }

        val keys = mutableMapOf<SlotId, DatabaseKey>()
        val records = mutableMapOf<SlotId, SlotRecord>()
        try {
            for (slot in SlotId.all) {
                keyVault.ensureKey(aliasFor(slot))
                val password = if (slot == SlotId.REAL) realPassword else duressPassword
                val databaseKey = DatabaseKey.generate()
                keys[slot] = databaseKey
                val extra = if (slot == SlotId.DECOY) decoyExtraPayload else null
                records[slot] = seal(slot, password, params, databaseKey, extra)
            }
            storage.write(SlotRecordCodec.encode(records))
        } catch (t: Throwable) {
            // A half-provisioned vault is worse than none: the keys just created protect
            // nothing, and a partial file would fail to decode on the next launch anyway.
            keys.values.forEach { it.close() }
            throw t
        }
        return ProvisionedKeys(
            real = requireNotNull(keys[SlotId.REAL]),
            decoy = requireNotNull(keys[SlotId.DECOY]),
        )
    }

    /**
     * Attempts to open one slot with [password].
     *
     * Returns `null` if the password does not match that slot. **Callers must not treat a
     * non-null result as a reason to stop trying other slots** — that short-circuit is the
     * timing oracle the whole duress design exists to avoid. Use `duress.SlotResolver`.
     *
     * The Argon2id derivation happens *before* the hardware unwrap, which is the opposite of the
     * order the data flows. That is deliberate: the hardware call can fail fast when the alias is
     * gone, and after a kill switch the real alias is gone. Unwrapping first would make a login
     * on a wiped device cost one derivation instead of two, so the duration of a rejected login
     * would quietly announce that this phone has had its real slot destroyed. Deriving first
     * fixes the cost at one derivation per existing record, in every state.
     *
     * @throws KeyVaultException if the hardware key is missing or unusable, which is a device
     *   state problem rather than a wrong password.
     */
    internal fun unlockSlot(slot: SlotId, password: CharArray): UnlockedSlot? {
        val record = readRecords()?.get(slot) ?: return null
        return deriveKek(password, record.salt, record.params).useThenWipe { kek ->
            val outer = try {
                keyVault.unwrap(
                    alias = aliasFor(slot),
                    sealed = record.wrappedKey,
                    aad = SlotRecordCodec.associatedData(
                        slot, record.params, record.salt, SlotRecordCodec.LAYER_HARDWARE,
                    ),
                )
            } catch (e: KeyVaultException) {
                if (e.reason == KeyVaultException.Reason.DEVICE_LOCKED || e.reason == KeyVaultException.Reason.UNAVAILABLE) {
                    runCatching {
                        keyVault.ensureKey(aliasFor(slot))
                        keyVault.unwrap(
                            alias = aliasFor(slot),
                            sealed = record.wrappedKey,
                            aad = SlotRecordCodec.associatedData(
                                slot, record.params, record.salt, SlotRecordCodec.LAYER_HARDWARE,
                            ),
                        )
                    }.getOrNull()
                } else {
                    throw e
                }
            }
            outer?.useThenWipe { inner ->
                val raw = aead.open(
                    key = kek,
                    sealed = inner,
                    aad = SlotRecordCodec.associatedData(
                        slot, record.params, record.salt, SlotRecordCodec.LAYER_PASSWORD,
                    ),
                )
                raw?.useThenWipe { bytes ->
                    if (bytes.size >= DatabaseKey.SIZE) {
                        val keyBytes = bytes.copyOfRange(0, DatabaseKey.SIZE)
                        val extra = if (bytes.size > DatabaseKey.SIZE) {
                            bytes.copyOfRange(DatabaseKey.SIZE, bytes.size)
                        } else null
                        UnlockedSlot(DatabaseKey(keyBytes), extra)
                    } else null
                }
            }
        }
    }

    /**
     * Rewraps one slot's database key under a new password.
     *
     * This is the payoff of keeping the password out of the database key: 32 bytes are rewrapped
     * and the database itself is untouched. The old record is replaced in a single atomic write,
     * so an interruption leaves either the old password or the new one working, never neither.
     *
     * @return false if [currentPassword] does not open the slot. The vault is left unchanged.
     */
    fun changePassword(
        slot: SlotId,
        currentPassword: CharArray,
        newPassword: CharArray,
        params: Argon2Params = Argon2Params.DEFAULT,
    ): Boolean {
        val records = readRecords() ?: return false
        val unlocked = unlockSlot(slot, currentPassword) ?: return false
        unlocked.databaseKey.use { dbKey ->
            val updated = records.toMutableMap()
            updated[slot] = seal(slot, newPassword, params, dbKey, unlocked.extraPayload)
            storage.write(SlotRecordCodec.encode(updated))
        }
        return true
    }

    /**
     * Destroys one slot's hardware key, making that slot's record permanently unopenable.
     *
     * The kill switch's primary action, called with [SlotId.REAL]. Leaves the record on disk and
     * leaves the other slot untouched: after this, `slots.bin` still contains two fixed-size
     * records and still looks exactly as it did, but one of them can no longer be opened by
     * anyone, including the user, including with the correct password.
     */
    fun destroySlotKey(slot: SlotId) {
        keyVault.destroyKey(aliasFor(slot))
    }

    private fun seal(
        slot: SlotId,
        password: CharArray,
        params: Argon2Params,
        databaseKey: DatabaseKey,
        extraPayload: ByteArray? = null,
    ): SlotRecord {
        val salt = secureRandomBytes(SlotRecordCodec.SALT_SIZE)
        val dbKeyBytes = databaseKey.exportForWrapping()
        val raw = if (extraPayload != null && extraPayload.isNotEmpty()) {
            dbKeyBytes + extraPayload
        } else {
            dbKeyBytes
        }
        val wrapped = try {
            deriveKek(password, salt, params).useThenWipe { kek ->
                val inner = aead.seal(
                    key = kek,
                    plaintext = raw,
                    aad = SlotRecordCodec.associatedData(
                        slot, params, salt, SlotRecordCodec.LAYER_PASSWORD,
                    ),
                )
                inner.useThenWipe {
                    keyVault.wrap(
                        alias = aliasFor(slot),
                        plaintext = it,
                        aad = SlotRecordCodec.associatedData(
                            slot, params, salt, SlotRecordCodec.LAYER_HARDWARE,
                        ),
                    )
                }
            }
        } finally {
            dbKeyBytes.wipe()
            if (raw !== dbKeyBytes) raw.wipe()
        }
        return SlotRecord(slot = slot, params = params, salt = salt, wrappedKey = wrapped)
    }

    private fun deriveKek(password: CharArray, salt: ByteArray, params: Argon2Params): ByteArray =
        encodeUtf8(password).useThenWipe { encoded ->
            argon2id.deriveKey(encoded, salt, params, KEK_SIZE)
        }

    private fun readRecords(): Map<SlotId, SlotRecord>? =
        storage.read()?.let { SlotRecordCodec.decode(it) }

    /** The database keys created by [provision]. The caller owns and must close both. */
    class ProvisionedKeys(val real: DatabaseKey, val decoy: DatabaseKey)

    private companion object {
        const val KEK_SIZE = 32
    }
}

internal data class UnlockedSlot(
    val databaseKey: DatabaseKey,
    val extraPayload: ByteArray? = null,
)
