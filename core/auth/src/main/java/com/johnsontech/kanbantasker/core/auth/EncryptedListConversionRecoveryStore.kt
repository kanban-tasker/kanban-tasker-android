package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.DataStore
import com.google.protobuf.ByteString
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import com.johnsontech.kanbantasker.core.domain.ListConversionRecoveryStore
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

class EncryptedListConversionRecoveryStore(
    private val store: DataStore<SessionEnvelope>,
    private val cipher: ListConversionRecoveryCipher,
) : ListConversionRecoveryStore {
    override suspend fun read(
        backend: String,
        environment: String,
        accountId: Int,
    ): List<ListConversionRecovery> = decode(store.data.first()).filter { it.ownedBy(backend, environment, accountId) }

    override suspend fun prepare(value: ListConversionRecovery) {
        validateConversionRecovery(value)
        store.updateData { envelope ->
            val rows = decode(envelope)
            check(rows.none { it.sameSource(value) }) { "This item already needs conversion reconciliation." }
            check(rows.none { it.operationId == value.operationId }) { "The operation identity is already in use." }
            check(rows.size < MAX_ENTRIES) { "Too many unresolved conversions. Contact support before converting another item." }
            encode(rows + value)
        }
    }

    override suspend fun resolve(value: ListConversionRecovery) {
        store.updateData { envelope -> encode(decode(envelope).filterNot { it == value }) }
    }

    override suspend fun purgeDeletedAccount(
        backend: String,
        environment: String,
        accountId: Int,
    ) {
        store.updateData { envelope -> encode(decode(envelope).filterNot { it.ownedBy(backend, environment, accountId) }) }
    }

    private fun decode(envelope: SessionEnvelope): List<ListConversionRecovery> {
        if (envelope.refreshTokenCiphertext.isEmpty) {
            require(envelope.refreshTokenIv.isEmpty && envelope.keyVersion == 0) { "The conversion recovery envelope is incomplete." }
            return emptyList()
        }
        val bytes =
            cipher.decrypt(
                EncryptedValue(envelope.refreshTokenCiphertext.toByteArray(), envelope.refreshTokenIv.toByteArray(), envelope.keyVersion),
            )
        val decoded = Json.decodeFromString<StoredListConversions>(bytes.decodeToString())
        require(decoded.schemaVersion == 1 && decoded.rows.size <= MAX_ENTRIES)
        decoded.rows.forEach(::validateConversionRecovery)
        require(decoded.rows.distinctBy { it.operationId }.size == decoded.rows.size)
        return decoded.rows
    }

    private fun encode(rows: List<ListConversionRecovery>): SessionEnvelope {
        if (rows.isEmpty()) return SessionEnvelope.getDefaultInstance()
        val encrypted = cipher.encrypt(Json.encodeToString(StoredListConversions(rows = rows)).encodeToByteArray())
        return SessionEnvelope
            .newBuilder()
            .setRefreshTokenCiphertext(ByteString.copyFrom(encrypted.ciphertext))
            .setRefreshTokenIv(ByteString.copyFrom(encrypted.iv))
            .setKeyVersion(encrypted.keyVersion)
            .build()
    }
}

@Serializable
private data class StoredListConversions(
    val schemaVersion: Int = 1,
    val rows: List<ListConversionRecovery>,
)

private fun ListConversionRecovery.ownedBy(
    backend: String,
    environment: String,
    accountId: Int,
): Boolean = this.backend == backend && this.environment == environment && this.accountId == accountId

private fun ListConversionRecovery.sameSource(other: ListConversionRecovery): Boolean =
    ownedBy(other.backend, other.environment, other.accountId) &&
        workspaceId == other.workspaceId &&
        listId == other.listId &&
        itemId == other.itemId

private fun validateConversionRecovery(value: ListConversionRecovery) {
    require(UUID.fromString(value.operationId).toString() == value.operationId)
    require(value.backend.isNotBlank() && value.backend.length <= 2048 && value.environment.isNotBlank() && value.environment.length <= 100)
    require(listOf(value.accountId, value.workspaceId, value.listId, value.itemId, value.boardId, value.columnId).all { it > 0 })
    require(value.createdAtMillis >= 0)
}

private const val MAX_ENTRIES = 16
