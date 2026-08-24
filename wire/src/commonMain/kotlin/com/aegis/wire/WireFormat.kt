package com.aegis.wire

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/**
 * How Aegis DTOs are encoded, and the two decisions behind it.
 *
 * ## Binary fields are base64 strings
 *
 * kotlinx.serialization's built-in `ByteArray` serializer emits a JSON array of signed numbers —
 * `[104,101,...]` — which costs three to four bytes on the wire per byte of payload. Every
 * interesting field in this module is a key, a signature or a ciphertext, and the largest of them is
 * a sealed-sender envelope travelling over Tor, where bandwidth is genuinely scarce. So `ByteArray`
 * is redirected to [Base64ByteArraySerializer] through a file-level `@UseSerializers` on each DTO
 * file.
 *
 * > ⚠️ **A new DTO file must carry `@file:UseSerializers(Base64ByteArraySerializer::class)`.**
 * > Forgetting it is silent: the class still serialises, still round-trips against itself, and only
 * > fails against a peer that got the annotation right. `WireFormatTest` asserts base64 encoding for
 * > a field in every DTO file for exactly this reason — extend it when you add a file.
 *
 * ## The JSON reader is strict
 *
 * See [WireJson]. Strictness is not tidiness here; it is the parser's share of input validation.
 */
public object Base64ByteArraySerializer : KSerializer<ByteArray> {

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.aegis.wire.Base64", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ByteArray) {
        encoder.encodeString(Base64.encode(value))
    }

    /**
     * Decodes strict RFC 4648 base64.
     *
     * [Base64.Default] rejects line breaks, non-alphabet characters and bad padding by throwing
     * `IllegalArgumentException`, which is the behaviour we want: a malformed key or ciphertext must
     * fail at the parser rather than arriving downstream as a truncated `ByteArray` that some
     * crypto call then treats as valid input. Do not switch this to `Base64.Mime`, which silently
     * skips characters it does not recognise.
     */
    override fun deserialize(decoder: Decoder): ByteArray = Base64.decode(decoder.decodeString())
}

/**
 * The one JSON configuration both the client and the relay use.
 *
 * Shared rather than configured at each call site, because a client that tolerates a field the
 * server rejects — or the reverse — is a bug that only shows up between two versions in production.
 *
 * The settings, and why each is what it is:
 *
 *  - **`ignoreUnknownKeys = false`.** An unknown field is a rejected request, not a shrug. On the
 *    relay this is input validation: it makes "the server ignored a field I sent" impossible, so a
 *    client cannot smuggle data past a handler that never looks at it. The cost is real and
 *    accepted — adding a field to a request is a breaking change for older servers, so new fields
 *    must be added with a default *and* the server rolled out first.
 *  - **`encodeDefaults = true`.** What is on the wire is exactly what the sender meant. With
 *    defaults omitted, the receiver fills them in from *its* copy of the class, so two versions that
 *    disagree about a default silently disagree about the message — the kind of divergence that is
 *    invisible in tests where both sides share one source tree.
 *  - **`isLenient = false`** (the default, stated here because it matters): no unquoted strings, no
 *    unquoted keys. There is one encoder and it is this one; anything a hand-written client sends
 *    that a strict parser rejects is a request we do not want to guess at.
 *  - **`allowStructuredMapKeys = false`** and **`allowSpecialFloatingPointValues = false`** (both
 *    defaults): no `NaN`, no `Infinity`, no object keys. Nothing here has a floating-point field and
 *    nothing should.
 */
public val WireJson: Json = Json {
    ignoreUnknownKeys = false
    encodeDefaults = true
    isLenient = false
    prettyPrint = false
}
