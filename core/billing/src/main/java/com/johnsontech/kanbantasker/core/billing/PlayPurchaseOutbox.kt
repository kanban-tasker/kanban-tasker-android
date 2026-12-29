package com.johnsontech.kanbantasker.core.billing

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.johnsontech.kanbantasker.core.model.PlayProductType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

internal interface PlayPurchaseOutbox {
    suspend fun entries(): List<PendingPlayPurchase>

    suspend fun putIfAbsent(entry: PendingPlayPurchase): Boolean

    suspend fun replaceReconciliationSubscription(entry: PendingPlayPurchase): Boolean

    suspend fun remove(purchaseToken: String)

    suspend fun incrementAttempt(purchaseToken: String)

    suspend fun markTestAuthorizationRequired(purchaseToken: String)

    suspend fun clear()
}

@Singleton
internal class EncryptedPlayPurchaseOutbox
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : PlayPurchaseOutbox {
        private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        private val mutex = Mutex()

        override suspend fun entries(): List<PendingPlayPurchase> =
            mutex.withLock {
                val values = readUnsafe()
                val compacted = PlayPurchaseOutboxCompactionPolicy.compactReconciliationSubscriptions(values)
                if (compacted.size != values.size) writeUnsafe(compacted)
                compacted
            }

        override suspend fun putIfAbsent(entry: PendingPlayPurchase): Boolean =
            mutex.withLock {
                val values = readUnsafe()
                if (values.any { it.purchaseToken == entry.purchaseToken }) return@withLock false
                writeUnsafe(values + entry)
                true
            }

        override suspend fun replaceReconciliationSubscription(entry: PendingPlayPurchase): Boolean =
            mutex.withLock {
                require(entry.productType == PlayProductType.SUBSCRIPTION && entry.reconciliationOnly)
                val values = readUnsafe()
                val alreadyPresent = values.any { it.purchaseToken == entry.purchaseToken }
                writeUnsafe(PlayPurchaseOutboxCompactionPolicy.replaceReconciliationSubscription(values, entry))
                !alreadyPresent
            }

        override suspend fun remove(purchaseToken: String) =
            mutex.withLock {
                writeUnsafe(readUnsafe().filterNot { it.purchaseToken == purchaseToken })
            }

        override suspend fun incrementAttempt(purchaseToken: String) =
            mutex.withLock {
                writeUnsafe(
                    readUnsafe().map { value ->
                        if (value.purchaseToken == purchaseToken) value.copy(attempts = value.attempts + 1) else value
                    },
                )
            }

        override suspend fun clear() {
            mutex.withLock {
                preferences.edit().remove(OUTBOX_KEY).commit()
            }
        }

        override suspend fun markTestAuthorizationRequired(purchaseToken: String) =
            mutex.withLock {
                writeUnsafe(
                    readUnsafe().map { value ->
                        if (value.purchaseToken == purchaseToken) value.copy(testAuthorizationRequired = true) else value
                    },
                )
            }

        private fun readUnsafe(): List<PendingPlayPurchase> {
            val encrypted =
                preferences.getString(OUTBOX_KEY, null) ?: run {
                    preferences.edit().remove(LEGACY_OUTBOX_KEY).commit()
                    return emptyList()
                }
            return runCatching {
                val array = JSONArray(decrypt(encrypted))
                buildList {
                    repeat(array.length()) { index ->
                        val item = array.getJSONObject(index)
                        add(
                            PendingPlayPurchase(
                                environment = item.getString("environment"),
                                accountId = item.getInt("accountId"),
                                purchaseToken = item.getString("purchaseToken"),
                                productId = item.getString("productId"),
                                productType = PlayProductType.valueOf(item.getString("productType")),
                                createdAtEpochMillis = item.getLong("createdAtEpochMillis"),
                                attempts = item.optInt("attempts"),
                                testAuthorizationRequired = item.optBoolean("testAuthorizationRequired"),
                                reconciliationOnly =
                                    if (item.has("reconciliationOnly")) {
                                        item.optBoolean("reconciliationOnly")
                                    } else {
                                        // Surviving subscription entries predate explicit recovery provenance.
                                        // They remain verifiable, but must not be treated as fresh ownership proof.
                                        PlayProductType.valueOf(item.getString("productType")) == PlayProductType.SUBSCRIPTION
                                    },
                            ),
                        )
                    }
                }
            }.getOrElse {
                preferences.edit().remove(OUTBOX_KEY).commit()
                emptyList()
            }
        }

        private fun writeUnsafe(entries: List<PendingPlayPurchase>) {
            if (entries.isEmpty()) {
                preferences.edit().remove(OUTBOX_KEY).commit()
                return
            }
            val array = JSONArray()
            entries.forEach { entry ->
                array.put(
                    JSONObject()
                        .put("environment", entry.environment)
                        .put("accountId", entry.accountId)
                        .put("purchaseToken", entry.purchaseToken)
                        .put("productId", entry.productId)
                        .put("productType", entry.productType.name)
                        .put("createdAtEpochMillis", entry.createdAtEpochMillis)
                        .put("attempts", entry.attempts)
                        .put("testAuthorizationRequired", entry.testAuthorizationRequired)
                        .put("reconciliationOnly", entry.reconciliationOnly),
                )
            }
            check(preferences.edit().putString(OUTBOX_KEY, encrypt(array.toString())).commit()) {
                "Unable to persist the Play purchase delivery outbox."
            }
        }

        private fun encrypt(value: String): String {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val payload =
                ByteBuffer
                    .allocate(1 + cipher.iv.size + ciphertext.size)
                    .put(cipher.iv.size.toByte())
                    .put(cipher.iv)
                    .put(ciphertext)
                    .array()
            return Base64.encodeToString(payload, Base64.NO_WRAP)
        }

        private fun decrypt(value: String): String {
            val payload = ByteBuffer.wrap(Base64.decode(value, Base64.NO_WRAP))
            val iv = ByteArray(payload.get().toInt() and 0xff).also(payload::get)
            val ciphertext = ByteArray(payload.remaining()).also(payload::get)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, iv))
            return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }

        private fun key(): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec
                        .Builder(
                            KEY_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build(),
                )
                generateKey()
            }
        }

        private companion object {
            const val PREFERENCES_NAME = "play_delivery_outbox"
            const val LEGACY_OUTBOX_KEY = "encrypted_entries_v1"
            const val OUTBOX_KEY = "encrypted_entries_v2"
            const val KEY_ALIAS = "kanban_tasker_play_delivery_v1"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
        }
    }

internal object PlayPurchaseOutboxCompactionPolicy {
    fun compactReconciliationSubscriptions(values: List<PendingPlayPurchase>): List<PendingPlayPurchase> {
        val newestTokens =
            values
                .asSequence()
                .filter { it.productType == PlayProductType.SUBSCRIPTION && it.reconciliationOnly }
                .groupBy { Triple(it.environment, it.accountId, it.productId) }
                .values
                .mapNotNull { entries -> entries.maxByOrNull(PendingPlayPurchase::createdAtEpochMillis)?.purchaseToken }
                .toSet()
        return values.filter { value ->
            value.productType != PlayProductType.SUBSCRIPTION ||
                !value.reconciliationOnly ||
                value.purchaseToken in newestTokens
        }
    }

    fun replaceReconciliationSubscription(
        values: List<PendingPlayPurchase>,
        entry: PendingPlayPurchase,
    ): List<PendingPlayPurchase> {
        require(entry.productType == PlayProductType.SUBSCRIPTION && entry.reconciliationOnly)
        val retained =
            values.filterNot { value ->
                value.environment == entry.environment &&
                    value.accountId == entry.accountId &&
                    value.productId == entry.productId &&
                    value.productType == PlayProductType.SUBSCRIPTION &&
                    value.reconciliationOnly &&
                    value.purchaseToken != entry.purchaseToken
            }
        return if (retained.any { it.purchaseToken == entry.purchaseToken }) retained else retained + entry
    }
}
