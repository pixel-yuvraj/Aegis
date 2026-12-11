package com.aegis.app.net

import com.aegis.app.crypto.Sha256
import com.aegis.app.crypto.encodeUtf8
import com.aegis.app.crypto.useThenWipe
import com.aegis.wire.AccountId
import com.aegis.wire.ErrorCode
import com.aegis.wire.ContactsSyncRequest
import com.aegis.wire.ContactsSyncResponse
import com.aegis.wire.LoginRequest
import com.aegis.wire.LoginResponse
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import com.aegis.wire.RecoveryRequest
import com.aegis.wire.RegistrationRequest
import com.aegis.wire.RegistrationResponse
import com.aegis.wire.SenderCertificateRequest
import com.aegis.wire.SenderCertificateResponse

/**
 * The relay's client side, speaking the `:wire` DTOs over the one shared [com.aegis.wire.WireJson].
 *
 * Stateless: session ownership lives with the caller (the screens / `AppGraph`), and each method
 * takes the bearer token explicitly. A `null` token means an unauthenticated call, which only the
 * prekey *fetch* is.
 *
 * Every non-2xx response is surfaced as a [RelayException] carrying the relay's [WireError] fields
 * (`ErrorCode` and optional `retryAfterSeconds`) — never a raw HTTP status, so callers react to the
 * contract's vocabulary, not transport details.
 */
interface RelayClient {
    suspend fun ping(): Boolean = true
    suspend fun register(request: RegistrationRequest): RegistrationResponse
    suspend fun login(request: LoginRequest): LoginResponse
    suspend fun recover(request: RecoveryRequest): LoginResponse
    suspend fun senderCertificate(token: String): SenderCertificateResponse
    suspend fun publishPreKeys(token: String, bundle: PreKeyBundleUpload)
    suspend fun fetchPreKeys(accountId: AccountId): PreKeyBundleResponse
    suspend fun sendEnvelope(token: String?, envelope: MessageEnvelope)
    suspend fun fetchEnvelopes(token: String): List<MessageEnvelope>
    suspend fun ackEnvelope(token: String, envelopeId: String)
    suspend fun deleteAccount(token: String)
    suspend fun uploadContacts(token: String, request: ContactsSyncRequest) {}
    suspend fun downloadContacts(token: String): ContactsSyncResponse = ContactsSyncResponse(null)
}

/** What the relay answered when a request failed. */
class RelayException(val code: ErrorCode, val retryAfterSeconds: Int?) :
    Exception("relay error: $code")

/**
 * The value sent as `RegistrationRequest.passwordAuthenticator` / `LoginRequest.passwordAuthenticator`.
 *
 * **PLACEHOLDER for open decision #4** (CLAUDE.md / PROGRESS.md "Open decisions"). The wire
 * invariant is settled — the server must receive nothing from which the local D5 KEK can be
 * recomputed — but the derivation itself is deliberately unspecified until `crypto/` pins it. This
 * SHA-256(username ":" password) satisfies "not the KEK" and keeps the dev relay + demo honest, but
 * it is **not** the production derivation and must not be described as one. Server-side Argon2id
 * over the raw password (the alternative in decision #4) would replace this wholesale.
 */
object PasswordAuthenticator {
    fun derive(username: String, password: CharArray): ByteArray =
        encodeUtf8(password).useThenWipe { passwordBytes ->
            val digits = username.filter { it.isDigit() }
            val normalizedUser = if (digits.length >= 10) digits.takeLast(10) else username.trim()
            val combined = ("$normalizedUser:").encodeToByteArray() + passwordBytes
            try {
                Sha256.digest(combined)
            } finally {
                combined.fill(0)
            }
        }
}
