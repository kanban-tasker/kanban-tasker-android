package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.DataStore
import com.google.protobuf.ByteString
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class StoredSession(
    val refreshToken: String,
)

class EncryptedSessionStore
    @Inject
    constructor(
        private val dataStore: DataStore<SessionEnvelope>,
        private val cipher: SessionCipher,
    ) {
        suspend fun refreshCooldown(refreshToken: String): Long =
            withContext(Dispatchers.IO) {
                val envelope = dataStore.data.first()
                if (decodeToken(envelope) == refreshToken) envelope.refreshNotBeforeEpochMillis else 0L
            }

        suspend fun recordRefreshCooldown(
            refreshToken: String,
            deadline: Long,
        ): Unit =
            withContext(Dispatchers.IO) {
                dataStore.updateData { envelope ->
                    if (decodeToken(envelope) == refreshToken) {
                        envelope.toBuilder().setRefreshNotBeforeEpochMillis(deadline).build()
                    } else {
                        envelope
                    }
                }
            }

        suspend fun read(): StoredSession? =
            withContext(Dispatchers.IO) {
                val envelope = dataStore.data.first()
                val token = decodeToken(envelope) ?: return@withContext null
                StoredSession(refreshToken = token)
            }

        private fun decodeToken(envelope: SessionEnvelope): String? {
            if (envelope.refreshTokenCiphertext.isEmpty || envelope.refreshTokenIv.isEmpty) return null
            return cipher
                .decrypt(
                    EncryptedValue(
                        ciphertext = envelope.refreshTokenCiphertext.toByteArray(),
                        iv = envelope.refreshTokenIv.toByteArray(),
                        keyVersion = envelope.keyVersion,
                    ),
                ).decodeToString()
        }

        suspend fun write(refreshToken: String): Unit =
            withContext(Dispatchers.IO) {
                val encrypted = cipher.encrypt(refreshToken.encodeToByteArray())
                dataStore.updateData {
                    SessionEnvelope
                        .newBuilder()
                        .setRefreshTokenCiphertext(ByteString.copyFrom(encrypted.ciphertext))
                        .setRefreshTokenIv(ByteString.copyFrom(encrypted.iv))
                        .setKeyVersion(encrypted.keyVersion)
                        .build()
                }
            }

        suspend fun clear(deleteKey: Boolean = false): Unit =
            withContext(Dispatchers.IO) {
                dataStore.updateData { SessionEnvelope.getDefaultInstance() }
                if (deleteKey) cipher.deleteKey()
            }

        // Independent of a failed DataStore transaction. No other encrypted store uses this alias.
        internal suspend fun invalidateSessionKey(): Unit = withContext(Dispatchers.IO) { cipher.deleteKey() }
    }
