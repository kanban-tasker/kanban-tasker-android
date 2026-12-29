package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.DataStore
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedDeletionRecoveryStoreTest {
    @Test fun `confirmed completion atomically rejects stale pending write and survives receipt expiry`() =
        runTest {
            val fixture = Fixture()
            val completed =
                com.johnsontech.kanbantasker.core.model
                    .AccountDeletionResult(true, warnings = listOf("Cancel subscription"))
            fixture.store.write(value().copy(completion = completed))
            fixture.store.write(value())
            fixture.now = LIFETIME + 1
            val restored = fixture.store.read(value().backend, 1)
            assertNull(restored?.statusReceipt)
            assertEquals(completed, restored?.completion)
        }

    @Test fun `recovery is scoped encrypted and cannot replace operation ownership`() =
        runTest {
            val fixture = Fixture()
            fixture.store.write(value())
            assertFalse(
                fixture.data.data.value
                    .toByteArray()
                    .decodeToString()
                    .contains("private-receipt"),
            )
            assertEquals("private-receipt", fixture.store.read("https://api.example.test", 1)?.statusReceipt)
            assertNull(fixture.store.read("https://other.example.test", 1))
            assertNull(fixture.store.read("https://api.example.test", 2))
            assertTrue(runCatching { fixture.store.write(value().copy(operationId = "other")) }.isFailure)
        }

    @Test fun `expiry is fixed across rewrites and removes receipt not recovery marker`() =
        runTest {
            val fixture = Fixture()
            fixture.store.write(value())
            fixture.now = LIFETIME - 1
            fixture.store.write(value().copy(createdAtMillis = fixture.now))
            assertEquals(0L, fixture.store.read(value().backend, 1)?.createdAtMillis)
            fixture.now = LIFETIME
            assertNull(fixture.store.read(value().backend, 1)?.statusReceipt)
            assertEquals("operation", fixture.store.read(value().backend, 1)?.operationId)
        }

    @Test fun `completion removes only matching account environment and operation`() =
        runTest {
            val fixture = Fixture()
            fixture.store.write(value())
            fixture.store.remove(value().backend, 2, "operation")
            fixture.store.remove(value().backend, 1, "other")
            assertEquals("operation", fixture.store.read(value().backend, 1)?.operationId)
            fixture.store.remove(value().backend, 1, "operation")
            assertNull(fixture.store.read(value().backend, 1))
        }

    private class Fixture {
        val data = MemoryDataStore()
        var now = 0L
        private val cipher =
            mockk<DeletionRecoveryCipher> {
                every { encrypt(any()) } answers {
                    val encrypted = firstArg<ByteArray>().map { (it.toInt() xor 85).toByte() }.toByteArray()
                    EncryptedValue(encrypted, byteArrayOf(1))
                }
                every { decrypt(any()) } answers
                    { firstArg<EncryptedValue>().ciphertext.map { (it.toInt() xor 85).toByte() }.toByteArray() }
            }
        val store = EncryptedDeletionRecoveryStore(data, cipher) { now }
    }

    private class MemoryDataStore : DataStore<SessionEnvelope> {
        override val data = MutableStateFlow(SessionEnvelope.getDefaultInstance())

        override suspend fun updateData(transform: suspend (SessionEnvelope) -> SessionEnvelope): SessionEnvelope =
            transform(data.value).also {
                data.value =
                    it
            }
    }

    private companion object {
        const val LIFETIME = 7 * 24 * 60 * 60 * 1000L

        fun value() = AccountDeletionRecovery("https://api.example.test", 1, "operation", "private-receipt", 0, 0)
    }
}
