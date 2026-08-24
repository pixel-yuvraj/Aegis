@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Sign in with a username and a password.
 *
 * @property username the login name. Not a discovery key — the relay has no username *search*
 *   endpoint (contact discovery is [AccountId]/QR only), so this is usable for authentication and
 *   nothing else. Case handling is the server's business, not the wire format's.
 * @property passwordAuthenticator see the invariant below. **Not the password.**
 *
 * ## The password-authenticator invariant
 *
 * The relay must be able to check a password without ever holding material the local key hierarchy
 * depends on. D5 derives the local KEK as `Argon2id(password, localSalt)`; if the same password — or
 * anything the KEK can be recomputed from — also reaches the server, then a compromised relay plus a
 * seized device is full plaintext recovery, and the whole point of keeping the database key off the
 * network is gone.
 *
 * So this field is **opaque bytes** with two rules, and the wire format enforces neither of them —
 * only names them, so a reviewer can check the crypto layer against something written down:
 *
 *  1. A client **must not** put the password here.
 *  2. A client **must not** put anything here from which the local KEK is derivable. Distinct
 *     domain-separated derivations from the same password are the intended shape; reusing one
 *     derivation for both purposes is not.
 *
 * The derivation itself is deliberately unspecified here. That belongs to `crypto/`, is not built
 * yet, and pinning it in the DTO would make this module carry a crypto decision it has no business
 * carrying. The server-side Argon2id that CLAUDE.md calls for is applied to *this* value, which is
 * why it can be a slow hash without the client ever shipping the secret it protects.
 */
@Serializable
public data class LoginRequest(
    val username: String,
    val passwordAuthenticator: ByteArray,
)

/**
 * A granted session.
 *
 * @property accountId the caller's own opaque id — echoed back because a client recovering onto a new
 *   device knows its username and password but not necessarily this.
 * @property sessionToken bearer credential for subsequent authenticated calls, carried in an
 *   `Authorization: Bearer` header rather than in request bodies. Opaque to the client: it is the
 *   relay's to mint, rotate and revoke, and nothing on the device should parse it.
 * @property expiresAtEpochMillis when the token stops working, in Unix milliseconds UTC. A client
 *   should treat this as advisory and still handle [ErrorCode.UNAUTHENTICATED] at any time; the
 *   relay can revoke early.
 */
@Serializable
public data class LoginResponse(
    val accountId: AccountId,
    val sessionToken: String,
    val expiresAtEpochMillis: Long,
)

/**
 * Sign in with the one-time recovery code issued at registration, when the password is gone.
 *
 * Deliberately shaped as its own request rather than a variant of [LoginRequest], so a handler can
 * never confuse one credential for the other, and so the two can be rate-limited on different
 * budgets — a recovery code is single-use and worth far more per guess.
 *
 * A successful recovery returns a [LoginResponse] like any other sign-in. What it does **not** do is
 * recover local data: the on-device database is unlocked by the password through Argon2id (D5), so a
 * user who has genuinely lost the password gets their account back and their local history stays
 * unreadable. That is the design working as intended, and the UI has to say so plainly before the
 * user relies on it.
 *
 * @property recoveryCode the code as issued, in [RegistrationResponse.recoveryCode]'s format.
 */
@Serializable
public data class RecoveryRequest(
    val username: String,
    val recoveryCode: String,
)
