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
        val request = LoginRequest(phoneNumber = "+15551234567", passwordAuthenticator = sampleBytes)
        assertRoundTrips(request)
        assertEncodedAsBase64(WireJson.encodeToString(request))
    }

    @Test
    fun `login and recovery responses round-trip`() {
        assertRoundTrips(
            LoginResponse(AccountId("acct_1"), sessionToken = "tok", expiresAtEpochMillis = 1_700_000_000_000),
        )
        assertRoundTrips(RecoveryRequest(phoneNumber = "+15551234567", recoveryCode = "AAAA-BBBB-CCCC-DDDD"))
    }

    @Test
    fun `registration request round-trips and encodes both binary fields as base64`() {
        val request = RegistrationRequest(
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
    fun `a prekey bundle upload round-trips and encodes every binary field as base64`() {
        val upload = PreKeyBundleUpload(
            registrationId = 4242,
            deviceId = 1,
            identityKey = sampleBytes,
            signedPreKey = SignedPreKeyPayload(id = 7, publicKey = sampleBytes, signature = sampleBytes),
            kyberPreKey = KyberPreKeyPayload(id = 9, publicKey = sampleBytes, signature = sampleBytes),
            oneTimePreKeys = listOf(
                OneTimePreKeyPayload(id = 1, publicKey = sampleBytes),
                OneTimePreKeyPayload(id = 2, publicKey = sampleBytes),
            ),
        )
        assertRoundTrips(upload)
        // Every binary field, including the ones nested in the payloads, must be base64 not a number
        // array — the whole point of the file-level UseSerializers annotation on PreKeys.kt.
        assertEncodedAsBase64(WireJson.encodeToString(upload))
    }

    @Test
    fun `a prekey bundle upload tolerates an empty one-time prekey list`() {
        // A rotation that only refreshes the signed and Kyber prekeys is legitimate; see the DTO KDoc.
        assertRoundTrips(
            PreKeyBundleUpload(
                registrationId = 0,
                deviceId = 1,
                identityKey = sampleBytes,
                signedPreKey = SignedPreKeyPayload(1, sampleBytes, sampleBytes),
                kyberPreKey = KyberPreKeyPayload(1, sampleBytes, sampleBytes),
                oneTimePreKeys = emptyList(),
            ),
        )
    }

    @Test
    fun `a prekey bundle response round-trips with and without a one-time prekey`() {
        val exhausted = PreKeyBundleResponse(
            registrationId = 4242,
            deviceId = 1,
            identityKey = sampleBytes,
            signedPreKey = SignedPreKeyPayload(7, sampleBytes, sampleBytes),
            kyberPreKey = KyberPreKeyPayload(9, sampleBytes, sampleBytes),
        )
        assertRoundTrips(exhausted)
        assertRoundTrips(exhausted.copy(oneTimePreKey = OneTimePreKeyPayload(1, sampleBytes)))
        assertEncodedAsBase64(WireJson.encodeToString(exhausted))
    }

    @Test
    fun `a ciphertext round-trips, names its type, and encodes its body as base64`() {
        val ciphertext = CipherText(CipherTextType.PREKEY, sampleBytes)
        assertRoundTrips(ciphertext)
        val json = WireJson.encodeToString(ciphertext)
        assertEncodedAsBase64(json)
        // The enum is on the wire by name, not by its libsignal number: the numbers translate only at
        // the libsignal boundary, so a name change here would be a silent interop break.
        assertTrue("\"type\":\"PREKEY\"" in json, "ciphertext type must serialize by name: $json")
    }

    @Test
    fun `a message envelope round-trips and carries no outer sender field`() {
        val envelope = MessageEnvelope(
            recipient = AccountId("acct_1"),
            recipientDeviceId = 1,
            ciphertext = CipherText(CipherTextType.MESSAGE, sampleBytes),
            envelopeId = "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
        )
        assertRoundTrips(envelope)
        // Sealed sender puts the sender inside the encrypted body; an outer sender field would defeat it
        // at the exact layer it exists to protect. Guarded like WireError's no-free-text rule.
        val fields = (0 until MessageEnvelope.serializer().descriptor.elementsCount)
            .map { MessageEnvelope.serializer().descriptor.getElementName(it) }
        assertFalse("sender" in fields, "MessageEnvelope must not carry an outer sender: $fields")
    }

    @Test
    fun `prekey payloads reject a negative id`() {
        // -1 is libsignal's NULL_PRE_KEY_ID sentinel; on the wire "no one-time prekey" is null, so a -1
        // arriving as a real id means the sentinel was serialized by mistake.
        assertFailsWith<IllegalArgumentException> { SignedPreKeyPayload(-1, sampleBytes, sampleBytes) }
        assertFailsWith<IllegalArgumentException> { KyberPreKeyPayload(-1, sampleBytes, sampleBytes) }
        assertFailsWith<IllegalArgumentException> { OneTimePreKeyPayload(-1, sampleBytes) }
    }

    @Test
    fun `a prekey bundle rejects duplicate one-time prekey ids`() {
        assertFailsWith<IllegalArgumentException> {
            PreKeyBundleUpload(
                registrationId = 0,
                deviceId = 1,
                identityKey = sampleBytes,
                signedPreKey = SignedPreKeyPayload(1, sampleBytes, sampleBytes),
                kyberPreKey = KyberPreKeyPayload(1, sampleBytes, sampleBytes),
                oneTimePreKeys = listOf(
                    OneTimePreKeyPayload(5, sampleBytes),
                    OneTimePreKeyPayload(5, sampleBytes),
                ),
            )
        }
    }

    @Test
    fun `a bundle rejects a device id below one`() {
        assertFailsWith<IllegalArgumentException> {
            PreKeyBundleResponse(
                registrationId = 0,
                deviceId = 0,
                identityKey = sampleBytes,
                signedPreKey = SignedPreKeyPayload(1, sampleBytes, sampleBytes),
                kyberPreKey = KyberPreKeyPayload(1, sampleBytes, sampleBytes),
            )
        }
    }

    @Test
    fun `an empty ciphertext body is rejected`() {
        // A zero-length body is never a real message and would let a caller smuggle a routing-only
        // envelope past the type; rejecting it keeps CipherText meaning what it says.
        assertFailsWith<IllegalArgumentException> { CipherText(CipherTextType.MESSAGE, ByteArray(0)) }
    }

    @Test
    fun `a message envelope rejects a device id below one and an empty envelope id`() {
        val ciphertext = CipherText(CipherTextType.MESSAGE, sampleBytes)
        assertFailsWith<IllegalArgumentException> {
            MessageEnvelope(AccountId("acct_1"), 0, ciphertext, "e")
        }
        assertFailsWith<IllegalArgumentException> {
            MessageEnvelope(AccountId("acct_1"), 1, ciphertext, "")
        }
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

    @Test
    fun `message content payload round-trips`() {
        val payload = MessageContentPayload(senderAccountId = "aegis:abc123", body = "Hello!")
        assertRoundTrips(payload)
    }
}
