package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.DataStore
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class EncryptedListConversionRecoveryStoreTest {
    @Test fun `atomic preparation rejects a competing unresolved source without eviction`() =
        runTest {
            val fixture = Fixture()
            val first = async { runCatching { fixture.store.prepare(value()) } }
            val second = async { runCatching { fixture.store.prepare(value()) } }
            assertEquals(1, listOf(first.await(), second.await()).count { it.isSuccess })
            assertEquals(1, fixture.store.read(BACKEND, "development", 7).size)
        }

    @Test fun `fresh adapter restores encrypted identifiers and account environment isolation`() =
        runTest {
            val fixture = Fixture()
            val record = value()
            fixture.store.prepare(record)
            assertFalse(
                fixture.data.data.value
                    .toByteArray()
                    .decodeToString()
                    .contains(record.operationId),
            )
            val recreated = EncryptedListConversionRecoveryStore(fixture.data, fixture.cipher)
            assertEquals(listOf(record), recreated.read(BACKEND, "development", 7))
            assertTrue(recreated.read(BACKEND, "development", 8).isEmpty())
            assertTrue(recreated.read(BACKEND, "staging", 7).isEmpty())
            assertTrue(recreated.read("https://other.test", "development", 7).isEmpty())
        }

    @Test fun `stale resolution and aging cannot remove unresolved markers`() =
        runTest {
            val fixture = Fixture()
            val record = value().copy(createdAtMillis = 0)
            fixture.store.prepare(record)
            fixture.store.resolve(record.copy(operationId = UUID.randomUUID().toString()))
            fixture.store.resolve(record.copy(accountId = 8))
            assertEquals(listOf(record), fixture.store.read(BACKEND, "development", 7))
            fixture.store.resolve(record)
            assertTrue(fixture.store.read(BACKEND, "development", 7).isEmpty())
        }

    @Test fun `full store refuses new attempts and confirmed deletion purges only its account`() =
        runTest {
            val fixture = Fixture()
            repeat(16) { fixture.store.prepare(value().copy(itemId = it + 1, accountId = if (it == 0) 8 else 7)) }
            assertTrue(runCatching { fixture.store.prepare(value().copy(itemId = 99)) }.isFailure)
            fixture.store.purgeDeletedAccount(BACKEND, "development", 7)
            assertEquals(1, fixture.store.read(BACKEND, "development", 8).size)
            assertTrue(fixture.store.read(BACKEND, "development", 7).isEmpty())
        }

    @Test fun `key loss and write failure cannot pretend recovery is empty`() =
        runTest {
            val fixture = Fixture()
            fixture.store.prepare(value())
            every { fixture.cipher.decrypt(any()) } throws IllegalStateException("Unavailable key")
            assertTrue(runCatching { fixture.store.read(BACKEND, "development", 7) }.isFailure)
            assertTrue(runCatching { fixture.store.prepare(value().copy(itemId = 2)) }.isFailure)
            val failed = Fixture()
            failed.data.fail = true
            assertTrue(runCatching { failed.store.prepare(value()) }.isFailure)
            assertTrue(failed.data.data.value.refreshTokenCiphertext.isEmpty)
        }

    private class Fixture {
        val data = MemoryStore()
        val cipher =
            mockk<ListConversionRecoveryCipher> {
                every { encrypt(any()) } answers
                    { EncryptedValue(firstArg<ByteArray>().map { (it.toInt() xor 85).toByte() }.toByteArray(), byteArrayOf(1)) }
                every { decrypt(any()) } answers
                    { firstArg<EncryptedValue>().ciphertext.map { (it.toInt() xor 85).toByte() }.toByteArray() }
            }
        val store = EncryptedListConversionRecoveryStore(data, cipher)
    }

    private class MemoryStore : DataStore<SessionEnvelope> {
        override val data = MutableStateFlow(SessionEnvelope.getDefaultInstance())
        private val mutex = Mutex()
        var fail = false

        override suspend fun updateData(transform: suspend (SessionEnvelope) -> SessionEnvelope): SessionEnvelope =
            mutex.withLock {
                check(!fail) { "Storage write failed" }
                transform(data.value).also { data.value = it }
            }
    }

    private companion object {
        const val BACKEND = "https://api.test"

        fun value() = ListConversionRecovery(UUID.randomUUID().toString(), BACKEND, "development", 7, 1, 2, 3, 4, 5, 1)
    }
}
