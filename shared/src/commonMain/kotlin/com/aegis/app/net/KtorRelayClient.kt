package com.aegis.app.net

import com.aegis.wire.AccountId
import com.aegis.wire.ContactsSyncRequest
import com.aegis.wire.ContactsSyncResponse
import com.aegis.wire.ErrorCode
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
import com.aegis.wire.WireError
import com.aegis.wire.WireJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json

/**
 * [RelayClient] over Ktor, resolving the platform engine from the classpath (okhttp on Android,
 * darwin on iOS) and talking the one shared [WireJson] on both sides of the wire.
 */
class KtorRelayClient(
    private val baseUrl: String,
    private val torProvider: TorProvider? = null,
    private val requireTor: Boolean = false,
    private val client: HttpClient = HttpClient {
        install(ContentNegotiation) { json(WireJson) }
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000L
            connectTimeoutMillis = 30_000L
            socketTimeoutMillis = 60_000L
        }
    },
) : RelayClient {

    override suspend fun ping(): Boolean = runCatching {
        checkTorRequirement()
        val response = client.get("$baseUrl/health")
        response.status.value in 200..299
    }.getOrDefault(false)

    override suspend fun register(request: RegistrationRequest): RegistrationResponse =
        request("POST", "/register", body = request)

    override suspend fun login(request: LoginRequest): LoginResponse =
        request("POST", "/login", body = request)

    override suspend fun recover(request: RecoveryRequest): LoginResponse =
        request("POST", "/recovery", body = request)

    override suspend fun senderCertificate(token: String): SenderCertificateResponse =
        request("POST", "/sender-certificate", body = SenderCertificateRequest(), token = token)

    override suspend fun publishPreKeys(token: String, bundle: PreKeyBundleUpload) {
        request<Unit>("POST", "/prekeys", body = bundle, token = token)
    }

    override suspend fun fetchPreKeys(accountId: AccountId): PreKeyBundleResponse =
        request("GET", "/prekeys/${accountId.value}")

    override suspend fun sendEnvelope(token: String?, envelope: MessageEnvelope) {
        request<Unit>("POST", "/envelopes", body = envelope, token = token)
    }

    override suspend fun fetchEnvelopes(token: String): List<MessageEnvelope> =
        request("GET", "/envelopes", token = token)

    override suspend fun ackEnvelope(token: String, envelopeId: String) {
        request<Unit>("DELETE", "/envelopes/$envelopeId", token = token)
    }

    override suspend fun deleteAccount(token: String) {
        request<Unit>("DELETE", "/account", token = token)
    }

    override suspend fun uploadContacts(token: String, request: ContactsSyncRequest) {
        request<Unit>("PUT", "/contacts", body = request, token = token)
    }

    override suspend fun downloadContacts(token: String): ContactsSyncResponse =
        request("GET", "/contacts", token = token)

    private suspend fun checkTorRequirement() {
        if (requireTor || torProvider != null) {
            if (torProvider == null) {
                throw RelayException(ErrorCode.SERVER_ERROR, null)
            }
            if (!torProvider.isConnected()) {
                val connected = torProvider.startTor()
                if (!connected) {
                    throw RelayException(ErrorCode.SERVER_ERROR, null)
                }
            }
        }
    }

    private suspend inline fun <reified T> request(
        method: String,
        path: String,
        body: Any? = null,
        token: String? = null,
    ): T {
        checkTorRequirement()
        val response = try {
            when (method) {
                "GET" -> client.get("$baseUrl$path") { authorize(token) }
                "POST" -> client.post("$baseUrl$path") {
                    authorize(token)
                    if (body != null) {
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }
                }
                "PUT" -> client.put("$baseUrl$path") {
                    authorize(token)
                    if (body != null) {
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }
                }
                "DELETE" -> client.delete("$baseUrl$path") { authorize(token) }
                else -> error("unsupported method: $method")
            }
        } catch (e: io.ktor.client.plugins.ResponseException) {
            val error = runCatching { e.response.body<WireError>() }.getOrNull()
            val code = error?.code ?: when (e.response.status.value) {
                409 -> ErrorCode.CONFLICT
                401 -> ErrorCode.UNAUTHENTICATED
                404 -> ErrorCode.NOT_FOUND
                400 -> ErrorCode.INVALID_REQUEST
                else -> ErrorCode.SERVER_ERROR
            }
            throw RelayException(code, error?.retryAfterSeconds)
        }
        if (response.status.value !in 200..299) {
            val error = runCatching { response.body<WireError>() }.getOrNull()
            val code = error?.code ?: when (response.status.value) {
                409 -> ErrorCode.CONFLICT
                401 -> ErrorCode.UNAUTHENTICATED
                404 -> ErrorCode.NOT_FOUND
                400 -> ErrorCode.INVALID_REQUEST
                else -> ErrorCode.SERVER_ERROR
            }
            throw RelayException(code, error?.retryAfterSeconds)
        }
        // A 204 No Content is not a JSON body; Unit methods return without deserialising.
        if (T::class == Unit::class) return Unit as T
        return response.body<T>()
    }

    private fun HttpRequestBuilder.authorize(token: String?) {
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }
}
