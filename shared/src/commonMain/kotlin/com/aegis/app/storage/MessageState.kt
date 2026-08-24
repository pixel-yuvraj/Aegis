package com.aegis.app.storage

import app.cash.sqldelight.ColumnAdapter

/**
 * Delivery state of a message, as this device understands it.
 *
 * Stored as plaintext `TEXT`, deliberately: it carries no content and no identity, it has to be
 * queried and updated, and the alternative — an encrypted state column — would make "show me
 * everything still unsent" impossible to express in SQL.
 *
 * Stored as the enum *name* rather than an ordinal so that inserting a new state later cannot
 * silently reinterpret existing rows.
 */
enum class MessageState {
    /** Composed locally, not yet handed to the relay. */
    PENDING,

    /** Accepted by the relay. Says nothing about whether the recipient has it. */
    SENT,

    /** The relay reported delivery to the recipient's device. */
    DELIVERED,

    /** Received from the relay and decrypted successfully. Incoming messages only. */
    RECEIVED,

    /**
     * Sending failed, or an incoming message would not decrypt.
     *
     * The two are one state on purpose at this layer: the UI needs to know the message is not
     * usable, and the distinction belongs in a diagnostic that does not persist.
     */
    FAILED,
}

/**
 * Stores [MessageState] as its enum name.
 *
 * An unrecognised name throws rather than falling back to [MessageState.FAILED]. A silent fallback
 * would turn a downgrade — an older build reading a database written by a newer one — into messages
 * that appear to have failed when they were delivered, and the user would act on that. Loud is
 * correct; the migration to write is a real one.
 */
internal object MessageStateAdapter : ColumnAdapter<MessageState, String> {

    override fun decode(databaseValue: String): MessageState =
        MessageState.entries.firstOrNull { it.name == databaseValue }
            ?: throw IllegalStateException("unknown message state in database")

    override fun encode(value: MessageState): String = value.name
}
