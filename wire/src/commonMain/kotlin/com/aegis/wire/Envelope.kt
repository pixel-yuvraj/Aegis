@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Which Signal Protocol message a [CipherText] holds, so the recipient can pick the right parser.
 *
 * This is genuinely a wire concern and not an implementation leak: the two message kinds deserialize
 * through different libsignal types, a recipient cannot tell them apart by inspecting the bytes
 * without already knowing, and guessing wrong is a decrypt failure. Signal's own protocol puts the
 * discriminator on the envelope for the same reason.
 *
 * @property libsignalType the constant from libsignal's `CiphertextMessage`. Mirrored rather than
 *   imported because `:wire` has no libsignal dependency and must not gain one (D7). **Do not
 *   renumber these** — they are the values libsignal reports and expects, so a mismatch would be a
 *   silent interop break rather than a compile error. The enum serializes by *name*, so the numbers
 *   are not themselves on the wire; they exist only to translate at the libsignal boundary.
 */
@Serializable
public enum class CipherTextType(public val libsignalType: Int) {

    /**
     * A `PreKeySignalMessage` — the first message of a session, which carries the handshake.
     *
     * Larger than a [MESSAGE] and repeated until the sender sees a reply, because until then the
     * sender cannot know the recipient established the session.
     */
    PREKEY(3),

    /** A `SignalMessage` — an ordinary Double Ratchet message in an established session. */
    MESSAGE(2),
}

/**
 * One encrypted message, opaque to everything that carries it.
 *
 * [body] is the serialized libsignal message. Nothing outside `protocol/` on the client may interpret
 * it, and the relay explicitly cannot: it stores this at rest and hands it over under legal process as
 * ciphertext, which is the whole compliance position in CLAUDE.md. There is deliberately no length,
 * no content type and no padding field here — every one of those would be a side channel the relay
 * could read, and any padding decision belongs inside the encrypted body where libsignal handles it.
 */
@Serializable
public data class CipherText(
    val type: CipherTextType,
    val body: ByteArray,
) {
    init {
        require(body.isNotEmpty()) { "ciphertext body must not be empty" }
    }
}

/**
 * What a client hands the relay for delivery.
 *
 * @property recipient who to deliver to. **The relay learns this, unavoidably** — it has to know
 *   where to put the message. Sealed sender hides the *sender* from the relay, not the recipient, and
 *   CLAUDE.md is explicit that describing it as "the relay never learns who is messaging whom" would
 *   be false. This field is that limitation, made visible in the type.
 * @property recipientDeviceId which of the recipient's devices. One envelope per device: the Signal
 *   Protocol has a separate session per device, so a message to a two-device account is two
 *   ciphertexts, not one broadcast.
 * @property ciphertext the message. Opaque; see [CipherText].
 * @property envelopeId a client-minted random id, for idempotency. Not optional and not decoration:
 *   all traffic is Tor by default, where a request can be accepted by the relay and *still* fail to
 *   return a response, so a retry is normal. Without a key the relay can deduplicate on, that retry
 *   delivers the message twice — and the second copy decrypts to nothing useful, because the ratchet
 *   has moved on, so the recipient sees a permanent decryption error rather than a duplicate.
 *
 * ## No sender field, and no inbound twin here
 *
 * There is no `sender` on this type. Under sealed sender the sender's identity travels *inside* the
 * encrypted content, and adding an outer sender field would defeat the feature at the exact layer it
 * exists to protect.
 *
 * What is deliberately **not** modelled is the delivery direction — what the relay hands a client when
 * it fetches waiting messages. That shape depends on two things this chunk does not have: the relay
 * itself (phase 2) and a `SenderCertificate` to wrap outgoing messages with, which only the relay can
 * issue. Until sealed sender is actually wired, a recipient has to learn the sender some other way,
 * and choosing that mechanism is a phase-2 relay decision with real privacy consequences. Guessing at
 * it here would freeze a wire format around an unmade decision — the same reason
 * `SenderCertificate.kt` declined to model the envelope before `protocol/` existed.
 */
@Serializable
public data class MessageEnvelope(
    val recipient: AccountId,
    val recipientDeviceId: Int,
    val ciphertext: CipherText,
    val envelopeId: String,
) {
    init {
        require(recipientDeviceId >= 1) { "device id must be at least 1 (got $recipientDeviceId)" }
        require(envelopeId.isNotEmpty()) { "envelope id must not be empty" }
    }
}

/**
 * The E2E-encrypted inner payload carried inside [CipherText.body].
 *
 * Never visible to the relay: this is serialized to JSON and encrypted by the Signal Protocol
 * before being placed in [MessageEnvelope.ciphertext]. Putting [senderAccountId] here rather than
 * on [MessageEnvelope] allows a recipient who has not yet added the sender to identify and
 * cryptographically verify the sender (via the PreKeySignalMessage's identity key against the
 * relay's registered identity key) without exposing the sender on the outer relay envelope.
 */
@Serializable
public data class MessageContentPayload(
    val v: Int = 1,
    val senderAccountId: String,
    val body: String,
    val kind: String = KIND_CHAT,
) {
    init {
        require(senderAccountId.isNotEmpty()) { "sender account id must not be empty" }
    }

    public companion object {
        public const val KIND_CHAT: String = "chat"
    }
}
