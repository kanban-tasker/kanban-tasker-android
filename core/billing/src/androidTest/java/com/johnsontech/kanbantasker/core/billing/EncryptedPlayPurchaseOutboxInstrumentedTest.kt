package com.johnsontech.kanbantasker.core.billing

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.core.model.PlayProductType
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey

@RunWith(AndroidJUnit4::class)
class EncryptedPlayPurchaseOutboxInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = context.getSharedPreferences("play_delivery_outbox", Context.MODE_PRIVATE)

    @Before
    @After
    fun resetIsolatedStorage() {
        // Library instrumentation runs in its own package, never an installed Kanban app profile.
        check(context.packageName == "com.johnsontech.kanbantasker.core.billing.test")
        assertTrue(preferences.edit().clear().commit())
    }

    @Test
    fun markedAuthorizationSurvivesEncryptedStorageAndNewInstance() =
        runBlocking {
            val original = pending()
            val outbox = EncryptedPlayPurchaseOutbox(context)
            assertTrue(outbox.putIfAbsent(original))
            outbox.markTestAuthorizationRequired(original.purchaseToken)
            outbox.incrementAttempt(original.purchaseToken)
            assertFalse(outbox.putIfAbsent(original))

            val persisted = EncryptedPlayPurchaseOutbox(context).entries().single()
            assertEquals(original.copy(attempts = 1, testAuthorizationRequired = true), persisted)
            assertFalse(preferences.getString("encrypted_entries_v2", "").orEmpty().contains(original.purchaseToken))
        }

    @Test
    fun legacyEncryptedEntryWithoutAuthorizationFieldRemainsUnblocked() =
        runBlocking {
            val original = pending()
            // Create the same package-owned Android Keystore key through the production writer.
            assertTrue(EncryptedPlayPurchaseOutbox(context).putIfAbsent(original))
            val legacy =
                JSONObject()
                    .put("environment", original.environment)
                    .put("accountId", original.accountId)
                    .put("purchaseToken", original.purchaseToken)
                    .put("productId", original.productId)
                    .put("productType", original.productType.name)
                    .put("createdAtEpochMillis", original.createdAtEpochMillis)
                    .put("attempts", original.attempts)
                    .put("reconciliationOnly", original.reconciliationOnly)
            assertTrue(preferences.edit().putString("encrypted_entries_v2", encryptFixture(JSONArray().put(legacy).toString())).commit())

            val restored = EncryptedPlayPurchaseOutbox(context).entries().single()
            assertEquals(original, restored)
            assertFalse(restored.testAuthorizationRequired)
        }

    private fun pending() =
        PendingPlayPurchase(
            environment = "staging",
            accountId = 123,
            purchaseToken = "synthetic-persistence-test-token",
            productId = "ai_credits_500",
            productType = PlayProductType.ONE_TIME,
            createdAtEpochMillis = 1L,
        )

    private fun encryptFixture(value: String): String {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey("kanban_tasker_play_delivery_v1", null) as SecretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload =
            ByteBuffer
                .allocate(1 + cipher.iv.size + ciphertext.size)
                .put(cipher.iv.size.toByte())
                .put(cipher.iv)
                .put(ciphertext)
        return Base64.encodeToString(payload.array(), Base64.NO_WRAP)
    }
}
