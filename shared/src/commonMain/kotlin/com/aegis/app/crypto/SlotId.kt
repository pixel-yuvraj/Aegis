package com.aegis.app.crypto

/**
 * The two key slots. Both are provisioned at registration and both always exist on disk.
 *
 * That both always exist is a security requirement, not an implementation convenience. If the
 * decoy slot were created only when the user opted into duress protection, then the presence
 * of a second record would itself disclose that a duress password exists — which is precisely
 * the fact the scheme has to hide from someone holding the phone and the file.
 *
 * The declaration order is the order login attempts them, and it is fixed. See `SlotResolver`.
 *
 * @property code the value written to the slot record. Stable across releases; the enum's own
 *   `ordinal` is not, since it moves if a slot is ever inserted or reordered.
 */
enum class SlotId(val code: Int, val keystoreAlias: String) {

    /** The user's real account. The kill switch destroys this slot's key and only this one. */
    REAL(0, "aegis.ks.real"),

    /**
     * The decoy account the duress password opens.
     *
     * A separate Keystore alias from [REAL] is mandatory. The kill switch destroys the real
     * alias; a shared alias would take the decoy down at the same moment, leaving a duress
     * password that opens nothing — the most conspicuous possible failure, at the worst
     * possible time.
     */
    DECOY(1, "aegis.ks.decoy");

    companion object {
        /** In declaration order. Login must iterate this and never a subset. */
        val all: List<SlotId> = listOf(REAL, DECOY)

        fun fromCode(value: Int): SlotId? = all.firstOrNull { it.code == value }
    }
}
