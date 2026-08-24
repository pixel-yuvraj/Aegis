package com.aegis.wire

import kotlinx.serialization.Serializable

/**
 * What the relay says when it refuses a request.
 *
 * ## There is no message field, deliberately
 *
 * A free-text `message` or `detail` string is where server-side knowledge leaks. "No such user"
 * versus "wrong password" is the classic case: two different strings turn a login endpoint into a
 * username oracle, which for this app's users means a way to confirm that a specific person holds an
 * Aegis account. The same reasoning that makes the client show one generic "incorrect password"
 * regardless of which slot failed applies to the relay, so the wire format simply has nowhere to put
 * the distinction.
 *
 * [ErrorCode] is therefore coarse on purpose. If a handler ever needs to say more, that goes in the
 * server's own log, not in this object.
 *
 * @property retryAfterSeconds set only with [ErrorCode.RATE_LIMITED]. A hint for backoff; a client
 *   must treat a missing value as "back off on your own schedule" rather than "retry immediately".
 */
@Serializable
public data class WireError(
    val code: ErrorCode,
    val retryAfterSeconds: Int? = null,
)

/**
 * The complete set of reasons a request can fail.
 *
 * Coarse by design — see [WireError]. Two entries earn their existence by *merging* cases that a
 * conventional API would separate:
 *
 *  - [UNAUTHENTICATED] covers an unknown account, a wrong password, a wrong recovery code, an expired
 *    session token and a revoked one. Splitting any of those apart would answer a question an
 *    attacker is asking.
 *  - [INVALID_REQUEST] covers a malformed body, a bad base64 field, a failed signature check and a
 *    value out of range. A client that gets this has a bug; a client that gets a *breakdown* of this
 *    has a probe.
 */
@Serializable
public enum class ErrorCode {
    /** Malformed, unparseable, or semantically invalid. Nothing about *which* field. */
    INVALID_REQUEST,

    /** Credentials, token or certificate did not authenticate. Never says which, or why. */
    UNAUTHENTICATED,

    /** Authenticated, but not permitted to do this. */
    FORBIDDEN,

    /** Slow down. See [WireError.retryAfterSeconds]. */
    RATE_LIMITED,

    /**
     * The addressed thing does not exist *and saying so leaks nothing* — an already-acknowledged
     * envelope, for instance. Never returned for an account lookup; that is [UNAUTHENTICATED].
     */
    NOT_FOUND,

    /** The request conflicts with existing state, e.g. a username already taken at registration. */
    CONFLICT,

    /** The relay failed. Carries no diagnostic detail, by the same rule as everything else here. */
    SERVER_ERROR,
}
