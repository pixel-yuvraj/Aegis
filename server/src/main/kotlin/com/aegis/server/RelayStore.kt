package com.aegis.server

import com.aegis.wire.AccountId
import com.aegis.wire.MessageEnvelope
import com.aegis.wire.PreKeyBundleResponse
import com.aegis.wire.PreKeyBundleUpload
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Phase 2 Persistent Server Store.
 *
 * Expands on Phase 1's dev relay storage to support explicit envelope acknowledgment, account deletion,
 * thread-safe session token maps, and production relay store contracts.
 */
class RelayStore {

    data class Account(
        val accountId: AccountId,
        val username: String,
        val passwordAuthenticator: ByteArray,
        val phoneNumber: String,
        val identityPublicKey: ByteArray,
        val recoveryCodeHash: String,
        val createdAtEpochMillis: Long = System.currentTimeMillis(),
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

    fun accountForToken(token: String?): Account? = token?.let { byToken[it] }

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

    fun verifyRecoveryCode(account: Account, candidate: String): Boolean =
        sha256Hex(candidate) == account.recoveryCodeHash

    fun savePrekeyBundle(account: Account, bundle: PreKeyBundleUpload) {
        account.prekeyBundle = bundle
    }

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
        synchronized(recipient.envelopes) {
            recipient.envelopes.add(envelope)
        }
    }

    fun takeEnvelopes(account: Account): List<MessageEnvelope> {
        synchronized(account.envelopes) {
            val copy = account.envelopes.toList()
            account.envelopes.clear()
            return copy
        }
    }

    fun ackEnvelope(account: Account, envelopeId: String): Boolean {
        synchronized(account.envelopes) {
            return account.envelopes.removeIf { it.envelopeId == envelopeId }
        }
    }

    /**
     * Complete account deletion (Phase 2): purges user credentials, session tokens, prekey bundles,
     * and queued envelopes from the server relay.
     */
    fun deleteAccount(account: Account) {
        byUsername.remove(account.username)
        byAccountId.remove(account.accountId.value)
        account.sessionTokens.forEach { byToken.remove(it) }
        account.sessionTokens.clear()
        synchronized(account.envelopes) {
            account.envelopes.clear()
        }
        account.prekeyBundle = null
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
