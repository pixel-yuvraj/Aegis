package com.aegis.server

import com.aegis.wire.ErrorCode
import com.aegis.wire.LoginRequest
import com.aegis.wire.LoginResponse
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.PreKeyBundleUpload
import com.aegis.wire.RecoveryRequest
import com.aegis.wire.RegistrationRequest
import com.aegis.wire.RegistrationResponse
import com.aegis.wire.SenderCertificateRequest
import com.aegis.wire.SenderCertificateResponse
import com.aegis.wire.WireError
import com.aegis.wire.WireJson
import com.aegis.wire.AccountId
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing

private const val SESSION_TTL_MILLIS = 24L * 60 * 60 * 1000

// A fixed, obviously-fake sender certificate for the dev relay. Real issuance — a libsignal
// `ServerCertificate` signed by a server keypair, short-lived per-user `SenderCertificate`s — is
// phase 2. This exists so the endpoint round-trips without pretending to be secure, and the client
// does not use sealed sender against it yet.
private val DEV_SENDER_CERTIFICATE: ByteArray = "dev-relay-sender-certificate-stub".encodeToByteArray()

fun main() {
    val port = System.getenv("AEGIS_RELAY_PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port) { devRelay() }.start(wait = true)
}

/**
 * The phase-1 dev relay. Plaintext HTTP, one `Store`, `:wire` DTOs over the shared `WireJson`.
 * Run with `AEGIS_RELAY_PORT` to change the port; the Android emulator reaches it via
 * `http://10.0.2.2:$port`.
 */
fun Application.devRelay() {
    val store = Store()
    install(ContentNegotiation) { json(WireJson) }
    install(CallLogging)

    routing {
        // Registration is the one endpoint that is a username-existence oracle (see the :wire
        // KDoc) — the user has to be told a name is taken — which is why it is the endpoint to
        // rate-limit hardest in production.
        post("/register") {
            val request = call.receive<RegistrationRequest>()
            val username = request.username.trim()
            if (username.isEmpty() || store.findByUsername(username) != null) {
                call.respondWire(HttpStatusCode.Conflict, ErrorCode.CONFLICT)
                return@post
            }
            if (request.passwordAuthenticator.isEmpty() || request.identityPublicKey.isEmpty()) {
                call.respondWire(HttpStatusCode.BadRequest, ErrorCode.INVALID_REQUEST)
                return@post
            }
            val registered = store.register(
                username,
                request.passwordAuthenticator,
                request.phoneNumber,
                request.identityPublicKey,
            )
            val token = store.issueToken(registered.account)
            call.respond(
                RegistrationResponse(
                    accountId = registered.account.accountId,
                    recoveryCode = registered.recoveryCode,
                    sessionToken = token,
                    expiresAtEpochMillis = System.currentTimeMillis() + SESSION_TTL_MILLIS,
                    // "Genesis" designation for the first 500 accounts (decorative per the brief).
                    genesis = store.size() <= 500,
                ),
            )
        }

        post("/login") {
            val request = call.receive<LoginRequest>()
            val account = store.findByUsername(request.username.trim())
            // One generic failure for unknown account and wrong password — never distinguish, or
            // login becomes a username-existence oracle (same rule as :wire's WireError).
            if (account == null || !account.passwordAuthenticator.contentEquals(request.passwordAuthenticator)) {
                call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
                return@post
            }
            val token = store.issueToken(account)
            call.respond(LoginResponse(account.accountId, token, System.currentTimeMillis() + SESSION_TTL_MILLIS))
        }

        post("/recovery") {
            val request = call.receive<RecoveryRequest>()
            val account = store.findByUsername(request.username.trim())
            if (account == null || !store.verifyRecoveryCode(account, request.recoveryCode)) {
                call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
                return@post
            }
            val token = store.issueToken(account)
            call.respond(LoginResponse(account.accountId, token, System.currentTimeMillis() + SESSION_TTL_MILLIS))
        }

        post("/sender-certificate") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@post call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            call.receive<SenderCertificateRequest>()
            call.respond(
                SenderCertificateResponse(DEV_SENDER_CERTIFICATE, System.currentTimeMillis() + SESSION_TTL_MILLIS),
            )
        }

        post("/prekeys") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@post call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            val bundle = call.receive<PreKeyBundleUpload>()
            store.savePrekeyBundle(account, bundle)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/prekeys/{accountId}") {
            val accountId = call.parameters["accountId"]?.takeIf { it.isNotBlank() }?.let { AccountId(it) }
            val target = accountId?.let { store.findByAccountId(it) }
                ?: return@get call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            val bundle = store.consumeBundle(target)
                ?: return@get call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            call.respond(bundle)
        }

        // Sealed-sender shape: the envelope names only the recipient; the relay must know who to
        // deliver to and never sees the sender. The sender is authenticated by token so an attacker
        // cannot spam an arbitrary recipient without an account.
        post("/envelopes") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@post call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            val envelope = call.receive<MessageEnvelope>()
            val recipient = store.findByAccountId(envelope.recipient)
                ?: return@post call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            store.saveEnvelope(recipient, envelope)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/envelopes") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@get call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            call.respond(store.takeEnvelopes(account))
        }
    }
}

private fun bearerToken(call: ApplicationCall): String? =
    call.request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotEmpty() }

private suspend fun ApplicationCall.respondWire(
    status: HttpStatusCode,
    code: ErrorCode,
    retryAfterSeconds: Int? = null,
) {
    respond(status, WireError(code, retryAfterSeconds))
}
