package com.aegis.server

import com.aegis.wire.AccountId
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory account store for the phase-1 dev relay.
 *
 * Deliberately not durable — a restart loses everything — and not a model for phase 2's Postgres
 * schema. Its job is to let registration, login, prekey publish/fetch and envelope relay round-trip
 * against the real `:wire` DTOs without standing up a database. Everything here is single-process
 * and unsynchronised beyond the maps' own guarantees; fine for a dev relay, wrong for production.
 */
class Store {

    data class Account(
        val accountId: AccountId,
        val username: String,
        val passwordAuthenticator: ByteArray,
        val phoneNumber: String,
        val identityPublicKey: ByteArray,
        val recoveryCodeHash: String,
        var prekeyBundle: PreKeyBundleUpload? = null,
        val envelopes: MutableList<MessageEnvelope> = mutableListOf(),
        val sessionTokens: MutableSet<String> = mutableSetOf(),
    )

    data class Registered(val account: Account, val recoveryCode: String)

    private val byUsername = ConcurrentHashMap<String, Account>()
    private val byAccountId = ConcurrentHashMap<String, Account>()
    private val byToken = ConcurrentHashMap<String, Account>()

    fun size(): Int = byAccountId.size

    fun findByUsername(username: String): Account? = byUsername[username]

    fun findByAccountId(accountId: AccountId): Account? = byAccountId[accountId.value]

    /**
     * Creates an account. The plaintext recovery code is returned once, to be shown to the user and
     * never stored; only its hash is kept (SHA-256 for the dev relay — production uses a real KDF,
     * per the plan's "stored server-side only as an Argon2id hash").
     */
    fun register(
        username: String,
        passwordAuthenticator: ByteArray,
        phoneNumber: String,
        identityPublicKey: ByteArray,
    ): Registered {
        val recoveryCode = randomHex(9)
        val account = Account(
            accountId = AccountId("aegis:" + randomHex(16)),
            username = username,
            passwordAuthenticator = passwordAuthenticator,
            phoneNumber = phoneNumber,
            identityPublicKey = identityPublicKey,
            recoveryCodeHash = sha256Hex(recoveryCode),
        )
        byUsername[username] = account
        byAccountId[account.accountId.value] = account
        return Registered(account, recoveryCode)
    }

    fun issueToken(account: Account): String {
        val token = randomHex(32)
        account.sessionTokens += token
        byToken[token] = account
        return token
    }

    fun accountForToken(token: String?): Account? = token?.let { byToken[it] }

    fun verifyRecoveryCode(account: Account, candidate: String): Boolean =
        sha256Hex(candidate) == account.recoveryCodeHash

    fun savePrekeyBundle(account: Account, bundle: PreKeyBundleUpload) {
        account.prekeyBundle = bundle
    }

    /**
     * Hands back the stored bundle with exactly one one-time prekey consumed. A bundle fetch is a
     * one-shot operation in the real protocol — the used prekey is gone — so this removes the handed
     * key from the stored copy rather than returning the same one twice.
     */
    fun consumeBundle(account: Account): PreKeyBundleResponse? {
        val bundle = account.prekeyBundle ?: return null
        val oneTime = bundle.oneTimePreKeys.firstOrNull()
        if (oneTime != null) {
            account.prekeyBundle = bundle.copy(oneTimePreKeys = bundle.oneTimePreKeys - oneTime)
        }
        return PreKeyBundleResponse(
            registrationId = bundle.registrationId,
            deviceId = bundle.deviceId,
            identityKey = bundle.identityKey,
            signedPreKey = bundle.signedPreKey,
            kyberPreKey = bundle.kyberPreKey,
            oneTimePreKey = oneTime,
        )
    }

    fun saveEnvelope(recipient: Account, envelope: MessageEnvelope) {
        recipient.envelopes += envelope
    }

    /** Fetch-and-clear. Phase 2 adds ack semantics; the dev relay keeps the demo duplicate-free. */
    fun takeEnvelopes(account: Account): List<MessageEnvelope> {
        val pending = account.envelopes.toList()
        account.envelopes.clear()
        return pending
    }

    private companion object {
        private val RANDOM = SecureRandom()
        private const val HEX = "0123456789abcdef"

        fun randomHex(bytes: Int): String {
            val out = ByteArray(bytes)
            RANDOM.nextBytes(out)
            return buildString(bytes * 2) {
                for (b in out) {
                    val v = b.toInt() and 0xFF
                    append(HEX[v shr 4])
                    append(HEX[v and 0x0F])
                }
            }
        }

        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return buildString(digest.size * 2) {
                for (b in digest) {
                    val v = b.toInt() and 0xFF
                    append(HEX[v shr 4])
                    append(HEX[v and 0x0F])
                }
            }
        }
    }
}
