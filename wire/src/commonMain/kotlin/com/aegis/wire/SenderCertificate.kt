@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Ask the relay for a fresh sealed-sender certificate.
 *
 * Sealed sender (CLAUDE.md) lets the relay deliver an envelope without the *sender* proving who they
 * are on that request — the proof is a short-lived [SenderCertificate][SenderCertificateResponse] the
 * sender obtained earlier, over an authenticated channel, and embedded in the envelope. This is that
 * earlier, authenticated request: the caller is identified by its session token in the header, so the
 * body carries no identity of its own.
 *
 * Issuing this in phase 1 is deliberate — CLAUDE.md: "Build the issuance endpoint in phase 1, not
 * phase 2." A certificate the client cannot obtain is a sealed-sender path that looks finished and
 * is not.
 *
 * The body is intentionally empty. It exists as a named type rather than "no body" so the endpoint
 * has somewhere to grow — a device id when multi-device lands, a requested validity window — without
 * a wire-breaking change from bodyless to bodied. Everything the relay needs to mint the certificate
 * (the account id, the registered identity key) it already holds against the authenticated session.
 */
@Serializable
public class SenderCertificateRequest

/**
 * A minted sealed-sender certificate.
 *
 * @property senderCertificate the certificate exactly as libsignal serialises it — the server signed
 *   it with its `ServerCertificate` key, and it binds the sender's identity key and an expiry. Opaque
 *   bytes here: :wire parses no crypto (it does not even hold the server's public key to check the
 *   signature). The client hands this to libsignal, which validates it against the pinned server
 *   certificate before use.
 * @property expiresAtEpochMillis when the certificate stops being valid, Unix milliseconds UTC.
 *   Short-lived by design so a leaked certificate is a bounded exposure; the client refreshes before
 *   expiry. Redundant with the expiry libsignal encodes inside the blob, and surfaced here only so a
 *   client can schedule a refresh without deserialising through libsignal on every check.
 *
 * ## Not modelled here: the envelope itself
 *
 * The sealed-sender *envelope* — the encrypted, sender-hidden message the certificate travels inside —
 * has no DTO in this module yet, on purpose. Its shape is libsignal's `UnidentifiedSenderMessage`,
 * not ours to define, and it belongs with the `protocol/` chunk where libsignal is actually wired in.
 * Modelling it here would be guessing at a structure another library owns.
 */
@Serializable
public data class SenderCertificateResponse(
    val senderCertificate: ByteArray,
    val expiresAtEpochMillis: Long,
)
