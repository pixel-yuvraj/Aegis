package com.aegis.wire

import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The wire format's own contract, tested against [WireJson] rather than a fresh `Json` — the whole
 * point of a shared configuration is defeated if the tests exercise a different one.
 *
 * Three properties are load-bearing here and each has a test that fails loudly if it regresses:
 *
 *  1. **Every DTO round-trips through [WireJson] byte-for-byte.** Checked by re-encoding the decoded
 *     value and comparing JSON strings, not by `==` on the object — several DTOs hold `ByteArray`,
 *     whose `data class` equality is by reference and would make an object comparison meaningless.
 *  2. **Every `ByteArray` field is base64, not a JSON number array.** This is the test the KDoc on
 *     [Base64ByteArraySerializer] promises: a DTO file that forgets
 *     `@file:UseSerializers(Base64ByteArraySerializer::class)` still compiles and still round-trips
 *     against itself, and *only* a cross-check like this catches it. There is one assertion per DTO
 *     file that has a binary field; when a new such file is added, add a case here.
 *  3. **Unknown keys are rejected.** [WireJson] sets `ignoreUnknownKeys = false` as input validation;
 *     a test guards it because it is one property away from silently flipping.
 */
class WireFormatTest {

    /** Re-encode the decoded value and compare JSON, sidestepping `ByteArray` reference equality. */
    private inline fun <reified T> assertRoundTrips(value: T) {
        val json = WireJson.encodeToString(value)
        val decoded = WireJson.decodeFromString<T>(json)
        assertEquals(json, WireJson.encodeToString(decoded), "round-trip changed the encoding")
    }

    /** Distinctive bytes: base64 is `AQIDBP8=`, a number array would contain `[1,2,3,4,-1]`. */
    private val sampleBytes = byteArrayOf(1, 2, 3, 4, -1)
    private val sampleBase64 = Base64.encode(sampleBytes) // "AQIDBP8="

    private fun assertEncodedAsBase64(json: String) {
        assertTrue(sampleBase64 in json, "expected base64 '$sampleBase64' in: $json")
        assertFalse("[1,2,3,4,-1]" in json, "binary field encoded as a JSON number array: $json")
    }

    @Test
    fun `account id round-trips`() {
        assertRoundTrips(AccountId("acct_7f3a9c"))
    }

    @Test
    fun `wire error round-trips with and without the retry hint`() {
        assertRoundTrips(WireError(ErrorCode.UNAUTHENTICATED))
        assertRoundTrips(WireError(ErrorCode.RATE_LIMITED, retryAfterSeconds = 30))
    }

    @Test
    fun `every error code round-trips`() {
        for (code in ErrorCode.entries) assertRoundTrips(WireError(code))
    }

    @Test
    fun `login request round-trips and encodes its authenticator as base64`() {
        val request = LoginRequest(username = "wren", passwordAuthenticator = sampleBytes)
        assertRoundTrips(request)
        assertEncodedAsBase64(WireJson.encodeToString(request))
    }

    @Test
    fun `login and recovery responses round-trip`() {
        assertRoundTrips(
            LoginResponse(AccountId("acct_1"), sessionToken = "tok", expiresAtEpochMillis = 1_700_000_000_000),
        )
        assertRoundTrips(RecoveryRequest(username = "wren", recoveryCode = "AAAA-BBBB-CCCC-DDDD"))
    }

    @Test
    fun `registration request round-trips and encodes both binary fields as base64`() {
        val request = RegistrationRequest(
            username = "wren",
            passwordAuthenticator = sampleBytes,
            phoneNumber = "+15551234567",
            identityPublicKey = sampleBytes,
        )
        assertRoundTrips(request)
        assertEncodedAsBase64(WireJson.encodeToString(request))
    }

    @Test
    fun `registration response round-trips and defaults genesis to false`() {
        val response = RegistrationResponse(
            accountId = AccountId("acct_1"),
            recoveryCode = "AAAA-BBBB-CCCC-DDDD",
            sessionToken = "tok",
            expiresAtEpochMillis = 1_700_000_000_000,
        )
        assertRoundTrips(response)
        // encodeDefaults = true, so the default must be present on the wire, not omitted.
        assertTrue("\"genesis\":false" in WireJson.encodeToString(response))
    }

    @Test
    fun `sender certificate request and response round-trip and encode the certificate as base64`() {
        assertRoundTrips(SenderCertificateRequest())
        val response = SenderCertificateResponse(
            senderCertificate = sampleBytes,
            expiresAtEpochMillis = 1_700_000_000_000,
        )
        assertRoundTrips(response)
        assertEncodedAsBase64(WireJson.encodeToString(response))
    }

    @Test
    fun `id document submission round-trips and encodes its image as base64`() {
        val submission = IdDocumentSubmission(
            accountId = AccountId("acct_1"),
            documentType = IdDocumentType.PASSPORT,
            documentNumber = "X1234567",
            imageBytes = sampleBytes,
            imageMimeType = "image/jpeg",
        )
        assertRoundTrips(submission)
        assertEncodedAsBase64(WireJson.encodeToString(submission))
    }

    @Test
    fun `an unknown key is rejected rather than ignored`() {
        val withExtra = """{"code":"UNAUTHENTICATED","retryAfterSeconds":null,"leak":"x"}"""
        assertFailsWith<SerializationException> { WireJson.decodeFromString<WireError>(withExtra) }
    }

    @Test
    fun `a malformed base64 field is rejected at the parser`() {
        // '!' is not in the base64 alphabet; strict decoding must throw rather than truncate.
        val bad = """{"username":"wren","passwordAuthenticator":"not base64!!"}"""
        assertFailsWith<IllegalArgumentException> { WireJson.decodeFromString<LoginRequest>(bad) }
    }

    @Test
    fun `WireError has no free-text field`() {
        // A guard against the single most tempting regression: adding a `message`/`detail` string to
        // the error envelope, which would reverse the deliberate no-leak decision in WireError's KDoc.
        // The serial descriptor names every property; assert none of them is a human-readable string.
        val fields = (0 until WireError.serializer().descriptor.elementsCount)
            .map { WireError.serializer().descriptor.getElementName(it) }
        assertEquals(setOf("code", "retryAfterSeconds"), fields.toSet(), "unexpected field on WireError: $fields")
    }
}
