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
import io.ktor.server.response.respondBytes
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

        get("/models/{languageCode}.bin") {
            val languageCode = call.parameters["languageCode"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val file = listOf(
                java.io.File("models/$languageCode.bin"),
                java.io.File("server/models/$languageCode.bin")
            ).firstOrNull { it.exists() }
            
            if (file != null) {
                call.respondBytes(file.readBytes(), ContentType.Application.OctetStream)
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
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
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Privacy Policy - Aegis E2EE Network</title>
    <style>
        :root {
            --bg-color: #fcf9f5;
            --card-bg: #ffffff;
            --primary: #581825;
            --primary-accent: #8c2838;
            --text-main: #2b111b;
            --text-muted: #614a52;
            --border-color: #ebdcd3;
            --badge-bg: #f3e6de;
        }
        @media (prefers-color-scheme: dark) {
            :root {
                --bg-color: #1a080c;
                --card-bg: #280d14;
                --primary: #f5d6dc;
                --primary-accent: #e28898;
                --text-main: #f5ebec;
                --text-muted: #d4b8be;
                --border-color: #4a1924;
                --badge-bg: #38101a;
            }
        }
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
            background-color: var(--bg-color);
            color: var(--text-main);
            line-height: 1.6;
            padding: 40px 20px;
        }
        .container {
            max-width: 820px;
            margin: 0 auto;
        }
        .header {
            margin-bottom: 32px;
            text-align: left;
        }
        .badge {
            display: inline-block;
            padding: 6px 14px;
            background-color: var(--badge-bg);
            color: var(--primary-accent);
            font-size: 12px;
            font-weight: 700;
            letter-spacing: 1px;
            border-radius: 100px;
            margin-bottom: 12px;
            text-transform: uppercase;
        }
        h1 {
            font-size: 32px;
            color: var(--primary);
            font-weight: 800;
            margin-bottom: 8px;
            letter-spacing: -0.5px;
        }
        .subtitle {
            color: var(--text-muted);
            font-size: 15px;
        }
        .card {
            background-color: var(--card-bg);
            border: 1px solid var(--border-color);
            border-radius: 20px;
            padding: 32px;
            margin-bottom: 24px;
            box-shadow: 0 4px 20px rgba(0,0,0,0.03);
        }
        h2 {
            font-size: 20px;
            color: var(--primary);
            margin-bottom: 12px;
            font-weight: 700;
        }
        p {
            color: var(--text-main);
            font-size: 15px;
            margin-bottom: 14px;
        }
        p:last-child { margin-bottom: 0; }
        ul {
            margin-left: 20px;
            margin-bottom: 14px;
            color: var(--text-main);
            font-size: 15px;
        }
        li { margin-bottom: 6px; }
        .highlight {
            font-weight: 600;
            color: var(--primary-accent);
        }
        .footer {
            text-align: center;
            font-size: 13px;
            color: var(--text-muted);
            margin-top: 40px;
            padding-top: 20px;
            border-top: 1px solid var(--border-color);
        }
    </style>
</head>
<body>
    <div class="container">
        <div class="header">
            <div class="badge">Shield Protection</div>
            <h1>Privacy Policy</h1>
            <div class="subtitle">Effective Date: February 2026 &bull; Aegis Ghost Network</div>
        </div>

        <div class="card">
            <h2>1. Our Zero-Knowledge Guarantee</h2>
            <p>Aegis is engineered on a strict zero-knowledge architecture designed to safeguard journalists, activists, and privacy-conscious users against surveillance and data breaches.</p>
            <ul>
                <li><span class="highlight">No Phone Numbers or Identity Data:</span> Aegis requires zero personal identifiers. We do not collect phone numbers, email addresses, SMS OTPs, or government IDs.</li>
                <li><span class="highlight">Client-Side Blind Indexing:</span> Account usernames are hashed locally on your device using <code>SHA-256</code> before contacting the server. Our relay never sees, logs, or stores your plaintext username.</li>
                <li><span class="highlight">End-to-End Encryption (E2EE):</span> All message contents are encrypted on your device using the Signal Protocol (PQXDH + Double Ratchet). We possess zero technical ability to read or decrypt your conversations.</li>
            </ul>
        </div>

        <div class="card">
            <h2>2. Information Handling & Zero-Knowledge Sync</h2>
            <p><strong>Public Prekeys:</strong> Your device generates anonymous public identity keys and prekey bundles which are stored on the relay solely to allow contacts to establish E2EE sessions with you.</p>
            <p><strong>Sealed Sender Metadata Protection:</strong> Delivery envelopes conceal sender identity from relay transport servers using cryptographically signed Sealed Sender certificates.</p>
            <p><strong>Encrypted Contact Sync:</strong> Contact lists are encrypted locally on your phone using an AEAD key derived from your master vault key. The server holds only an unreadable <code>BLOB</code> payload to allow cross-device backup.</p>
        </div>

        <div class="card">
            <h2>3. Local Vault & Emergency Wiping</h2>
            <p>Local data on your phone is secured using <strong>SQLCipher 256-bit AES database encryption</strong> with active page memory security (<code>PRAGMA cipher_memory_security = ON</code>) and hardware-backed Android Keystore aliases requiring active device unlock.</p>
            <p>Executing an <strong>Emergency Wipe</strong> or entering a <strong>Duress Password</strong> instantly obliterates local hardware encryption keys, purges local SQLite databases, and authenticates remotely to delete your account record and encrypted contact BLOB from the server.</p>
        </div>

        <div class="card">
            <h2>4. Zero Commercial Tracking</h2>
            <p>Aegis contains zero third-party analytics SDKs, zero ad networks, zero behavioral trackers, and zero cloud telemetry. We do not sell, rent, monetize, or disclose user data to any third party.</p>
        </div>

        <div class="footer">
            &copy; 2026 Aegis Privacy Initiative &bull; High-Assurance E2EE Network
        </div>
    </div>
</body>
</html>"""

private const val TERMS_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Terms & Conditions - Aegis E2EE Network</title>
    <style>
        :root {
            --bg-color: #fcf9f5;
            --card-bg: #ffffff;
            --primary: #581825;
            --primary-accent: #8c2838;
            --text-main: #2b111b;
            --text-muted: #614a52;
            --border-color: #ebdcd3;
            --badge-bg: #f3e6de;
        }
        @media (prefers-color-scheme: dark) {
            :root {
                --bg-color: #1a080c;
                --card-bg: #280d14;
                --primary: #f5d6dc;
                --primary-accent: #e28898;
                --text-main: #f5ebec;
                --text-muted: #d4b8be;
                --border-color: #4a1924;
                --badge-bg: #38101a;
            }
        }
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
            background-color: var(--bg-color);
            color: var(--text-main);
            line-height: 1.6;
            padding: 40px 20px;
        }
        .container {
            max-width: 820px;
            margin: 0 auto;
        }
        .header {
            margin-bottom: 32px;
            text-align: left;
        }
        .badge {
            display: inline-block;
            padding: 6px 14px;
            background-color: var(--badge-bg);
            color: var(--primary-accent);
            font-size: 12px;
            font-weight: 700;
            letter-spacing: 1px;
            border-radius: 100px;
            margin-bottom: 12px;
            text-transform: uppercase;
        }
        h1 {
            font-size: 32px;
            color: var(--primary);
            font-weight: 800;
            margin-bottom: 8px;
            letter-spacing: -0.5px;
        }
        .subtitle {
            color: var(--text-muted);
            font-size: 15px;
        }
        .card {
            background-color: var(--card-bg);
            border: 1px solid var(--border-color);
            border-radius: 20px;
            padding: 32px;
            margin-bottom: 24px;
            box-shadow: 0 4px 20px rgba(0,0,0,0.03);
        }
        h2 {
            font-size: 20px;
            color: var(--primary);
            margin-bottom: 12px;
            font-weight: 700;
        }
        p {
            color: var(--text-main);
            font-size: 15px;
            margin-bottom: 14px;
        }
        p:last-child { margin-bottom: 0; }
        ul {
            margin-left: 20px;
            margin-bottom: 14px;
            color: var(--text-main);
            font-size: 15px;
        }
        li { margin-bottom: 6px; }
        .highlight {
            font-weight: 600;
            color: var(--primary-accent);
        }
        .footer {
            text-align: center;
            font-size: 13px;
            color: var(--text-muted);
            margin-top: 40px;
            padding-top: 20px;
            border-top: 1px solid var(--border-color);
        }
    </style>
</head>
<body>
    <div class="container">
        <div class="header">
            <div class="badge">Legal Terms</div>
            <h1>Terms and Conditions</h1>
            <div class="subtitle">Effective Date: February 2026 &bull; Aegis Platform</div>
        </div>

        <div class="card">
            <h2>1. Agreement to Terms</h2>
            <p>By creating a vault, accessing, or using the Aegis application or relay infrastructure, you agree to be bound by these Terms and Conditions. Aegis operates as an end-to-end encrypted zero-trust communication platform.</p>
        </div>

        <div class="card">
            <h2>2. Zero-Trust Service Model</h2>
            <p>Aegis provides end-to-end encrypted messaging via the Signal Protocol (PQXDH + Double Ratchet). The relay server acts solely as a transient router for encrypted ciphertext envelopes. We cannot read, decrypt, modify, or restore your conversation contents or cryptographic key material.</p>
        </div>

        <div class="card">
            <h2>3. User Responsibilities & Cryptographic Keys</h2>
            <ul>
                <li><span class="highlight">Vault Password Ownership:</span> Encryption keys are generated and stored exclusively on your device within hardware-backed secure enclaves. Aegis has no access to your vault password.</li>
                <li><span class="highlight">Account Recovery:</span> If you lose both your vault password and your single-use recovery key, your encrypted local vault cannot be recovered by anyone, including Aegis.</li>
                <li><span class="highlight">Acceptable Use:</span> You agree not to attempt to disrupt, overload, reverse-engineer, or compromise the relay network or other users' cryptographic sessions.</li>
            </ul>
        </div>

        <div class="card">
            <h2>4. Account Termination & Self-Service Data Deletion</h2>
            <p>You maintain full control over your account. You can permanently delete your server account, prekey bundles, session tokens, and encrypted contact backups at any time directly in the app via <strong>Settings &gt; Emergency Wipe / Delete Account</strong>.</p>
        </div>

        <div class="card">
            <h2>5. Disclaimer & Limitation of Liability</h2>
            <p>Aegis is provided "AS IS" and "AS AVAILABLE" without warranties of any kind. Aegis shall not be liable for any indirect, incidental, or consequential damages resulting from device seizure, loss of unbacked key material, or network interruptions.</p>
        </div>

        <div class="footer">
            &copy; 2026 Aegis Privacy Initiative &bull; High-Assurance E2EE Network
        </div>
    </div>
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
