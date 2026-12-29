package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.DataStore
import com.google.protobuf.ByteString
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoveryStore
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class EncryptedDeletionRecoveryStore(
    private val store: DataStore<SessionEnvelope>,
    private val cipher: DeletionRecoveryCipher,
    private val now: () -> Long = System::currentTimeMillis,
) : AccountDeletionRecoveryStore {
    override suspend fun read(
        backend: String,
        accountId: Int?,
    ): AccountDeletionRecovery? {
        val envelope =
            store.updateData { current ->
                val values = decode(current)
                if (values.any { it.statusReceipt != null && now() - it.createdAtMillis >= LIFETIME }) encode(values) else current
            }
        return decode(envelope)
            .filter { it.backend == backend && (accountId == null || it.accountId == accountId) }
            .maxByOrNull { it.createdAtMillis }
            ?.let { value ->
                AccountDeletionRecovery(
                    value.backend,
                    value.accountId,
                    value.operationId,
                    value.statusReceipt.takeUnless { now() - value.createdAtMillis >= LIFETIME },
                    value.createdAtMillis,
                    value.retryAtMillis,
                    value.completion,
                )
            }
    }

    override suspend fun write(value: AccountDeletionRecovery) {
        require(value.accountId > 0 && value.backend.length <= 2048 && (value.statusReceipt?.length ?: 0) <= 16384)
        store.updateData { envelope ->
            val rows = decode(envelope).toMutableList()
            val index = rows.indexOfFirst { it.backend == value.backend && it.accountId == value.accountId }
            val old = rows.getOrNull(index)
            require(old?.operationId == null || value.operationId == old.operationId) { "Deletion recovery ownership changed." }
            if (old?.completion?.deleted == true) return@updateData envelope
            val saved = storedRecovery(value, old)
            if (index >= 0) {
                rows[index] = saved
            } else {
                check(rows.size < MAX_ENTRIES) { "Too many unresolved deletion recovery entries. Contact support." }
                rows.add(saved)
            }
            encode(rows)
        }
    }

    private fun storedRecovery(
        value: AccountDeletionRecovery,
        old: StoredDeletionRecovery?,
    ) = StoredDeletionRecovery(
        value.backend,
        value.accountId,
        value.operationId,
        if (value.completion?.deleted == true) null else value.statusReceipt,
        old?.createdAtMillis ?: value.createdAtMillis,
        value.retryAtMillis,
        value.completion,
    )

    override suspend fun remove(
        backend: String,
        accountId: Int,
        operationId: String,
    ) {
        store.updateData { envelope ->
            encode(decode(envelope).filterNot { it.backend == backend && it.accountId == accountId && it.operationId == operationId })
        }
    }

    private fun decode(envelope: SessionEnvelope): List<StoredDeletionRecovery> {
        if (envelope.refreshTokenCiphertext.isEmpty) return emptyList()
        val bytes =
            cipher.decrypt(
                EncryptedValue(envelope.refreshTokenCiphertext.toByteArray(), envelope.refreshTokenIv.toByteArray(), envelope.keyVersion),
            )
        return Json.decodeFromString<List<StoredDeletionRecovery>>(bytes.decodeToString()).also { require(it.size <= MAX_ENTRIES) }
    }

    private fun encode(values: List<StoredDeletionRecovery>): SessionEnvelope {
        if (values.isEmpty()) return SessionEnvelope.getDefaultInstance()
        val retained = values.map { if (now() - it.createdAtMillis >= LIFETIME) it.copy(statusReceipt = null) else it }
        val encrypted = cipher.encrypt(Json.encodeToString(retained).encodeToByteArray())
        return SessionEnvelope
            .newBuilder()
            .setRefreshTokenCiphertext(ByteString.copyFrom(encrypted.ciphertext))
            .setRefreshTokenIv(ByteString.copyFrom(encrypted.iv))
            .setKeyVersion(encrypted.keyVersion)
            .build()
    }

    private companion object {
        const val LIFETIME = 7L * 24 * 60 * 60 * 1000
        const val MAX_ENTRIES = 16
    }
}

@Serializable
private data class StoredDeletionRecovery(
    val backend: String,
    val accountId: Int,
    val operationId: String?,
    val statusReceipt: String?,
    val createdAtMillis: Long,
    val retryAtMillis: Long,
    val completion: AccountDeletionResult? = null,
)
