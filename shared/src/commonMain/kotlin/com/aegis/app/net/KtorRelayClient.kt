package com.aegis.app.net

import com.aegis.wire.AccountId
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

    private fun checkTorRequirement() {
        if (requireTor && (torProvider == null || !torProvider.isConnected())) {
            throw RelayException(ErrorCode.SERVER_ERROR, null)
        }
    }

    private suspend inline fun <reified T> request(
        method: String,
        path: String,
        body: Any? = null,
        token: String? = null,
    ): T {
        checkTorRequirement()
        val response = when (method) {
            "GET" -> client.get("$baseUrl$path") { authorize(token) }
            "POST" -> client.post("$baseUrl$path") {
                authorize(token)
                if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            "DELETE" -> client.delete("$baseUrl$path") { authorize(token) }
            else -> error("unsupported method: $method")
        }
        if (response.status.value !in 200..299) {
            val error = runCatching { response.body<WireError>() }.getOrNull()
            throw RelayException(error?.code ?: ErrorCode.SERVER_ERROR, error?.retryAfterSeconds)
        }
        // A 204 No Content is not a JSON body; Unit methods return without deserialising.
        if (T::class == Unit::class) return Unit as T
        return response.body<T>()
    }

    private fun HttpRequestBuilder.authorize(token: String?) {
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }
}
