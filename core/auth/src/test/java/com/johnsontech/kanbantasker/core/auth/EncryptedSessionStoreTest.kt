package com.johnsontech.kanbantasker.core.auth

import androidx.datastore.core.DataStore
import com.johnsontech.kanbantasker.core.auth.proto.SessionEnvelope
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException

class EncryptedSessionStoreTest {
    private val data = MemoryStore()
    private val cryptoThreads = ConcurrentHashMap.newKeySet<Thread>()
    private val cipher =
        mockk<SessionCipher> {
            every { encrypt(any()) } answers {
                cryptoThreads.add(Thread.currentThread())
                EncryptedValue(firstArg<ByteArray>().map { (it.toInt() xor 85).toByte() }.toByteArray(), byteArrayOf(1))
            }
            every { decrypt(any()) } answers {
                cryptoThreads.add(Thread.currentThread())
                firstArg<EncryptedValue>().ciphertext.map { (it.toInt() xor 85).toByte() }.toByteArray()
            }
        }
    private val store = EncryptedSessionStore(data, cipher)

    @Test fun restartAfterFailedLogoutWriteCannotRefreshTheSurvivingCiphertext() =
        runTest {
            val api = mockk<KanbanSessionApiService>()
            val first = repository(api)
            val old = session(7)
            first.replaceSession(old)
            val original = data.data.value
            var previousKeyDeleted = false
            every { cipher.deleteKey() } answers { previousKeyDeleted = true }
            every { cipher.decrypt(any()) } answers {
                val value = firstArg<EncryptedValue>()
                if (previousKeyDeleted && value.ciphertext.contentEquals(original.refreshTokenCiphertext.toByteArray())) {
                    throw AEADBadTagException()
                }
                value.ciphertext.map { (it.toInt() xor 85).toByte() }.toByteArray()
            }
            coEvery { api.logout(any()) } throws IOException("offline")
            data.failWrites = true
            first.logout()
            assertEquals(SessionState.SignedOut, first.state.value)
            assertEquals(original, data.data.value)

            val restarted = repository(api)
            restarted.restore()
            assertEquals(SessionState.SignedOut, restarted.state.value)
            coVerify(exactly = 0) { api.refreshSession(any()) }
            data.failWrites = false
            val replacement = session(8)
            coEvery { api.exchangeMicrosoft(any(), any()) } returns replacement
            assertEquals(Outcome.Success(replacement.user), restarted.exchangeMicrosoftToken("provider", "device"))
            assertEquals(StoredSession(replacement.refreshToken), store.read())
        }

    private fun repository(api: KanbanSessionApiService) =
        DefaultSessionRepository(
            api,
            SessionPersistence(EncryptedSessionStore(data, cipher), Clock.systemUTC()),
            NetworkErrorMapper(),
            mockk(relaxed = true),
            mockk(relaxed = true),
            {},
        )

    private fun session(id: Int) =
        AuthSession(
            accessToken = "access-$id",
            accessTokenExpiresAt = InstantValue(Instant.now().plusSeconds(3_600)),
            refreshToken = "refresh-$id",
            refreshTokenExpiresAt = InstantValue(Instant.now().plusSeconds(86_400)),
            user = AuthUser(id, "Android User", "android@example.test"),
        )

    @Test fun cooldownSurvivesStoreRecreationWithEncryptedTokenOwnership() =
        runTest {
            val callerThread = Thread.currentThread()
            store.write("private-token")
            assertEquals(0, store.refreshCooldown("private-token"))
            store.recordRefreshCooldown("private-token", 61_000)
            val recreated = EncryptedSessionStore(data, cipher)
            assertEquals(61_000, recreated.refreshCooldown("private-token"))
            assertEquals(0, recreated.refreshCooldown("other-token"))
            assertFalse(
                data.data.value
                    .toByteArray()
                    .decodeToString()
                    .contains("private-token"),
            )
            assertEquals(StoredSession("private-token"), recreated.read())
            assertFalse(cryptoThreads.contains(callerThread))
        }

    @Test fun replacementAndClearRemoveCooldownAndRejectLateOldSessionWrite() =
        runTest {
            store.write("old")
            store.recordRefreshCooldown("old", 61_000)
            store.write("new")
            store.recordRefreshCooldown("old", 99_000)
            assertEquals(0, store.refreshCooldown("new"))
            store.recordRefreshCooldown("new", 62_000)
            store.clear()
            assertEquals(0, store.refreshCooldown("new"))
            assertEquals(null, store.read())
        }

    private class MemoryStore : DataStore<SessionEnvelope> {
        override val data = MutableStateFlow(SessionEnvelope.getDefaultInstance())
        var failWrites = false

        override suspend fun updateData(transform: suspend (SessionEnvelope) -> SessionEnvelope): SessionEnvelope {
            if (failWrites) throw IOException("disk unavailable")
            return transform(data.value).also { data.value = it }
        }
    }
}
