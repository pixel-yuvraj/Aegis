package com.aegis.app.crypto

/**
 * Persistence for `slots.bin`, abstracted so [SlotVault] holds no file-system code and can be
 * tested against an in-memory implementation.
 *
 * Implementations must write atomically: a torn write to this file would leave the account
 * unopenable, since it holds the only wrapped copy of the database key.
 */
interface SlotVaultStorage {

    /** The stored bytes, or `null` if nothing has been written yet. */
    fun read(): ByteArray?

    /** Replaces the stored bytes. Must be atomic with respect to concurrent or crashed writes. */
    fun write(bytes: ByteArray)

    /**
     * Deletes the stored bytes. Best-effort, and never the security boundary.
     *
     * On flash storage a delete does not reliably erase anything — wear levelling can leave the
     * old blocks readable. The kill switch's guarantee comes from destroying the Keystore alias,
     * which makes any surviving copy of this file undecryptable. This call is cleanup.
     */
    fun delete()
}

/** File-backed storage under [directoryPath], typically the app's private data directory. */
expect fun fileSlotVaultStorage(directoryPath: String, name: String = "slots.bin"): SlotVaultStorage
