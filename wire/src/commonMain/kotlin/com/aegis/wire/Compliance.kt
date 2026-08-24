@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Submit the government-issued identification document that registration requires.
 *
 * ## Why this is its own request, and its own file
 *
 * CLAUDE.md: ID documents "live in a separate compliance vault with its own encryption key, never
 * touched by any messaging code path". A separate endpoint with a separate DTO is what makes that
 * boundary something a reviewer can see rather than something a comment claims. Nothing in this file
 * is referenced by any messaging DTO, and nothing here carries a message, a key, or a certificate.
 *
 * The data collected here is disclosed to no party except in response to a valid FIR or equivalent
 * legal process, and is used for nothing else — no marketing, no analytics, no linking to messaging
 * activity.
 *
 * ## An unresolved weakness, stated rather than hidden
 *
 * As modelled, [imageBytes] reaches the relay as plaintext (inside the onion service's transport
 * encryption) and the *relay process* encrypts it into the compliance vault. So there is a moment
 * where the messaging server holds a decrypted identity document in memory. The strictly better shape
 * is for the client to encrypt to a compliance-vault public key that the messaging server does not
 * hold the private half of, making the relay a courier for a blob it cannot open. That needs the
 * vault's key management designed first (a phase-2 concern, since the vault does not exist yet), and
 * it is a wire change to this one request when it lands. Recorded in `docs/PROGRESS.md`; not silently
 * assumed to be already true.
 *
 * @property accountId the account the document belongs to. Present even though the session token
 *   already identifies the caller, because the compliance vault is not the messaging store and should
 *   not have to reach into session state to know what it is filing.
 * @property documentType which kind of document this is, as [IdDocumentType].
 * @property documentNumber the identifying number as printed on the document. Free text: formats vary
 *   per document type and per jurisdiction, and normalising it is the compliance side's problem.
 * @property imageBytes a single scan or photograph of the document. One image per request; a document
 *   needing a front and a back is two requests, which keeps a single request bounded in size — this
 *   travels over Tor.
 * @property imageMimeType the image's media type, e.g. `image/jpeg`. Asserted by the client and
 *   therefore not trusted: the relay must sniff the content itself and reject a mismatch with
 *   [ErrorCode.INVALID_REQUEST].
 */
@Serializable
public data class IdDocumentSubmission(
    val accountId: AccountId,
    val documentType: IdDocumentType,
    val documentNumber: String,
    val imageBytes: ByteArray,
    val imageMimeType: String,
)

/**
 * The kinds of government-issued document accepted at registration.
 *
 * An enum rather than free text so the compliance vault's retention and review rules can be written
 * against a closed set. [OTHER] exists because a closed set that cannot be extended without a client
 * release would block a legitimate user on a document nobody thought of; the compliance side decides
 * what to do with one.
 */
@Serializable
public enum class IdDocumentType {
    PASSPORT,
    NATIONAL_ID,
    DRIVING_LICENCE,
    OTHER,
}
