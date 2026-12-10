@file:UseSerializers(Base64ByteArraySerializer::class)

package com.aegis.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/**
 * Upload the user's encrypted contact list blob to the server.
 * The server treats this blob as completely opaque.
 *
 * @property encryptedBlob The locally AES-GCM encrypted JSON list of contacts.
 */
@Serializable
public data class ContactsSyncRequest(
    val encryptedBlob: ByteArray
)

/**
 * Download the user's encrypted contact list blob from the server.
 *
 * @property encryptedBlob The previously uploaded blob, or null if none exists.
 */
@Serializable
public data class ContactsSyncResponse(
    val encryptedBlob: ByteArray? = null
)
