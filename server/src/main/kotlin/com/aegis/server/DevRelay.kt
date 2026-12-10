package com.aegis.server

import com.aegis.wire.AccountId
import com.aegis.wire.ContactsSyncRequest
import com.aegis.wire.ContactsSyncResponse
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
import io.ktor.http.ContentType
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
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val SESSION_TTL_MILLIS = 24L * 60 * 60 * 1000

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull()
        ?: System.getenv("AEGIS_RELAY_PORT")?.toIntOrNull()
        ?: 8080
    embeddedServer(Netty, port = port) { devRelay() }.start(wait = true)
}

/**
 * Phase 2 Persistent Relay Application.
 */
fun Application.devRelay() {
    val store = RelayStore()
    
    // Background Reaper Job for dormant bot accounts
    launch(Dispatchers.IO) {
        while (isActive) {
            store.pruneInactiveAccounts(30)
            delay(24L * 60 * 60 * 1000) // 24 hours
        }
    }
    
    install(ContentNegotiation) { json(WireJson) }
    install(CallLogging)

    routing {
        get("/") {
            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        get("/health") {
            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        get("/privacy") {
            call.respondText(PRIVACY_HTML, ContentType.Text.Html)
        }

        get("/terms") {
            call.respondText(TERMS_HTML, ContentType.Text.Html)
        }

        post("/register") {
            val request = call.receive<RegistrationRequest>()
            val usernameHash = request.usernameHash
            if (usernameHash.isEmpty() || store.findByUsernameHash(usernameHash) != null) {
                call.respondWire(HttpStatusCode.Conflict, ErrorCode.CONFLICT)
                return@post
            }
            if (request.passwordAuthenticator.isEmpty() || request.identityPublicKey.isEmpty()) {
                call.respondWire(HttpStatusCode.BadRequest, ErrorCode.INVALID_REQUEST)
                return@post
            }
            val registered = store.register(
                request.passwordAuthenticator,
                usernameHash,
                request.identityPublicKey,
            )
            val token = store.issueToken(registered.account)
            call.respond(
                RegistrationResponse(
                    accountId = registered.account.accountId,
                    recoveryCode = registered.recoveryCode,
                    sessionToken = token,
                    expiresAtEpochMillis = System.currentTimeMillis() + SESSION_TTL_MILLIS,
                    genesis = store.size() <= 500,
                ),
            )
        }

        post("/login") {
            val request = call.receive<LoginRequest>()
            val account = store.findByUsernameHash(request.usernameHash)
            if (account == null || !account.passwordAuthenticator.contentEquals(request.passwordAuthenticator)) {
                call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
                return@post
            }
            val token = store.issueToken(account)
            call.respond(LoginResponse(account.accountId, token, System.currentTimeMillis() + SESSION_TTL_MILLIS))
        }

        post("/recovery") {
            val request = call.receive<RecoveryRequest>()
            val account = store.findByUsernameHash(request.usernameHash)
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
            val certResponse = store.issueSenderCertificate(account)
            call.respond(certResponse)
        }

        post("/prekeys") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@post call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            val bundle = call.receive<PreKeyBundleUpload>()
            store.savePrekeyBundle(account, bundle)
            call.respond(HttpStatusCode.NoContent)
        }

        put("/contacts") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@put call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            val request = call.receive<ContactsSyncRequest>()
            store.saveEncryptedContacts(account, request.encryptedBlob)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/contacts") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@get call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            val blob = store.getEncryptedContacts(account)
            call.respond(ContactsSyncResponse(blob))
        }

        get("/prekeys/{accountId}") {
            val raw = call.parameters["accountId"]?.trim()?.takeIf { it.isNotBlank() }
                ?: return@get call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)

            val normalizedAccId = when {
                raw.startsWith("aegis:") -> AccountId(raw)
                raw.startsWith(":") -> AccountId("aegis$raw")
                else -> AccountId("aegis:$raw")
            }
            val target = store.findByAccountId(normalizedAccId)

            if (target == null) {
                return@get call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            }

            val bundle = store.consumeBundle(target)
            if (bundle != null) {
                call.respond(bundle)
            } else {
                call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            }
        }

        post("/envelopes") {
            // Unauthenticated envelope submission is supported under Sealed Sender
            // so the relay does not learn the sender's identity.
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

        delete("/envelopes/{envelopeId}") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@delete call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            val envelopeId = call.parameters["envelopeId"]
                ?: return@delete call.respondWire(HttpStatusCode.BadRequest, ErrorCode.INVALID_REQUEST)
            if (store.ackEnvelope(account, envelopeId)) {
                call.respond(HttpStatusCode.NoContent)
            } else {
                call.respondWire(HttpStatusCode.NotFound, ErrorCode.NOT_FOUND)
            }
        }

        delete("/account") {
            val account = store.accountForToken(bearerToken(call))
                ?: return@delete call.respondWire(HttpStatusCode.Unauthorized, ErrorCode.UNAUTHENTICATED)
            store.deleteAccount(account)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private const val PRIVACY_HTML = """<!DOCTYPE html>
<html>
<head>
    <meta charset="utf-8">
    <title>Privacy Policy - Aegis</title>
    <style>
        body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; line-height: 1.6; max-width: 800px; margin: 0 auto; padding: 24px; color: #2b111b; background-color: #fdfaf7; }
        h1, h2 { color: #581825; }
    </style>
</head>
<body>
    <h1>Privacy Policy for Aegis</h1>
    <p><strong>Last Updated:</strong> February 2026</p>
    <p>Aegis is committed to protecting your privacy and providing secure end-to-end encrypted messaging.</p>
    <h2>1. Information We Collect</h2>
    <p><strong>Phone Number:</strong> We collect your phone number (+91 format) solely to establish your account identifier for messaging.</p>
    <p><strong>Encrypted Messages:</strong> Messages are end-to-end encrypted on your device. We cannot read or decrypt your message contents.</p>
    <h2>2. Data Security & Storage</h2>
    <p>Local data is encrypted on-device via SQLCipher AES-256 with hardware Keystore keys. Users can trigger Emergency Wipe or Delete Account at any time.</p>
    <h2>3. Zero Third-Party Sharing</h2>
    <p>We do not share, sell, or monetize user data with third parties or ad networks.</p>
</body>
</html>"""

private const val TERMS_HTML = """<!DOCTYPE html>
<html>
<head>
    <meta charset="utf-8">
    <title>Terms & Conditions - Aegis</title>
    <style>
        body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; line-height: 1.6; max-width: 800px; margin: 0 auto; padding: 24px; color: #2b111b; background-color: #fdfaf7; }
        h1, h2 { color: #581825; }
    </style>
</head>
<body>
    <h1>Terms and Conditions for Aegis</h1>
    <p><strong>Last Updated:</strong> February 2026</p>
    <p>By registering or using Aegis, you agree to these Terms.</p>
    <h2>1. Description of Service</h2>
    <p>Aegis provides end-to-end encrypted messaging using the Signal Protocol (Double Ratchet + PQXDH).</p>
    <h2>2. User Responsibilities</h2>
    <p>You are responsible for maintaining your vault password. You agree not to use Aegis for unlawful conduct.</p>
    <h2>3. Account Deletion</h2>
    <p>You can delete your account at any time via Settings > Sign Out / Delete Account in the app.</p>
</body>
</html>"""

private fun bearerToken(call: ApplicationCall): String? =
    call.request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotEmpty() }

private suspend fun ApplicationCall.respondWire(
    status: HttpStatusCode,
    code: ErrorCode,
    retryAfterSeconds: Int? = null,
) {
    respond(status, WireError(code, retryAfterSeconds))
}
