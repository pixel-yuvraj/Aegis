@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Create an account.
 *
 * ## What this does not model yet, and why
 *
 * Two flows the brief calls for are absent, not forgotten:
 *
 *  - **Phone-number verification.** There is no OTP challenge/response pair here, so as written a
 *    caller asserts a phone number rather than proving it. That is a real gap, tracked as such; the
 *    challenge round trip is one more request/response pair and lands with the registration handler.
 *  - **Invite and approval gating.** Aegis targets a small verified user base, and whether that is an
 *    invite code, a manual review of [IdDocumentSubmission], or both is open decision #1 in
 *    CLAUDE.md. Rather than invent a state machine, this request grants a session immediately on
 *    success. When the decision lands it adds a field here and a pending state to the response.
 *
 * @property username the chosen login name. [ErrorCode.CONFLICT] if taken. Note that this makes
 *   registration a username-existence oracle by construction — unavoidable, since the user has to be
 *   told to pick another. It is the reason *login* does not distinguish an unknown account from a bad
 *   password: the oracle is confined to the one endpoint that cannot avoid it, and that endpoint is
 *   worth rate-limiting hard.
 * @property passwordAuthenticator the derived authenticator, never the password. The invariant is
 *   documented on [LoginRequest.passwordAuthenticator] and applies identically here.
 * @property phoneNumber E.164, with the leading `+`. Collected for legal compliance only; per
 *   CLAUDE.md it is disclosed to no one absent valid legal process, and is never used for discovery,
 *   analytics, or linking to messaging activity.
 * @property identityPublicKey the account's long-term Signal identity public key, as libsignal
 *   serialises it. Opaque bytes to this module by design — :wire holds no crypto, so it neither
 *   validates the encoding nor knows the curve. The relay parses it with libsignal and answers
 *   [ErrorCode.INVALID_REQUEST] if that fails. It is here because sealed sender's
 *   [SenderCertificate][SenderCertificateResponse] binds the sender's identity key, so the relay must
 *   have it before it can issue one.
 */
@Serializable
public data class RegistrationRequest(
    val username: String,
    val passwordAuthenticator: ByteArray,
    val phoneNumber: String,
    val identityPublicKey: ByteArray,
)

/**
 * A created account, and the one chance to save the recovery code.
 *
 * @property accountId the new opaque account id. This, or a QR code carrying it, is how a peer adds
 *   this account.
 * @property recoveryCode the single-use recovery code from CLAUDE.md, issued exactly once, here.
 *   The relay keeps only a verifier for it and cannot reissue it, so a client that loses this value
 *   before the user records it has permanently lost the recovery path — the registration screen must
 *   treat displaying it as a required step, not a dismissible notice.
 * @property sessionToken and @property expiresAtEpochMillis as in [LoginResponse]; registration signs
 *   the caller in rather than making it immediately log in with credentials it just chose.
 * @property genesis true if this account is inside the first 500 and carries the decorative "Genesis"
 *   designation. Purely cosmetic — no entitlement, no capability, no security meaning. It is on the
 *   wire because only the relay can count.
 */
@Serializable
public data class RegistrationResponse(
    val accountId: AccountId,
    val recoveryCode: String,
    val sessionToken: String,
    val expiresAtEpochMillis: Long,
    val genesis: Boolean = false,
)
