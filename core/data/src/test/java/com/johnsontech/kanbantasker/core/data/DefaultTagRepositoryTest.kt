package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CacheScope
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TaskTagDraft
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.TaskTagWriteRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class DefaultTagRepositoryTest {
    @Test
    fun `create invalidates workspace tag dependent caches after server success`() =
        runTest {
            val fixture = Fixture()
            val draft = TaskTagDraft(name = "Release", colorHex = "#2563EB")
            coEvery { fixture.api.createTag(WORKSPACE_ID, TaskTagWriteRequest("Release", "#2563EB")) } returns tag()

            val result = fixture.repository.save(WORKSPACE_ID, draft)

            assertTrue(result is Outcome.Success)
            coVerifyOrder {
                fixture.api.createTag(WORKSPACE_ID, TaskTagWriteRequest("Release", "#2563EB"))
                fixture.cache.clear(SCOPE, CachedDocumentType.BOARD_SNAPSHOT)
                fixture.cache.clear(SCOPE, CachedDocumentType.LIST)
                fixture.cache.clear(SCOPE, CachedDocumentType.TAG)
            }
        }

    @Test
    fun `rename and delete each invalidate board list and tag documents`() =
        runTest {
            val fixture = Fixture()
            val renamed = TaskTagDraft(id = 4, name = "Ready", colorHex = "#22C55E")
            coEvery { fixture.api.updateTag(WORKSPACE_ID, 4, any()) } returns tag().copy(name = "Ready")
            coEvery { fixture.api.deleteTag(WORKSPACE_ID, 4, true) } returns Response.success(Unit)

            assertTrue(fixture.repository.save(WORKSPACE_ID, renamed) is Outcome.Success)
            assertTrue(fixture.repository.delete(WORKSPACE_ID, 4) is Outcome.Success)

            CachedDocumentType.entries.forEach { type ->
                val expected = if (type in INVALIDATED_TYPES) 2 else 0
                coVerify(exactly = expected) { fixture.cache.clear(SCOPE, type) }
            }
        }

    @Test
    fun `failed server mutation leaves loaded caches intact`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.createTag(WORKSPACE_ID, any()) } throws IOException("offline")

            val result = fixture.repository.save(WORKSPACE_ID, TaskTagDraft(name = "Release", colorHex = "#2563EB"))

            assertTrue(result is Outcome.Failure)
            coVerify(exactly = 0) { fixture.cache.clear(any(), any()) }
        }

    private class Fixture {
        private val sessionState =
            MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(ACCOUNT_ID, "Tester", "tester@example.com")))
        private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } returns 1L
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns accessState
                every { generation } returns 1L
            }
        val api = mockk<KanbanApiService>()
        val cache = mockk<DocumentCache>()
        private val support = RepositorySupport(session, access, environment(), NetworkErrorMapper())
        val repository = DefaultTagRepository(api, support, cache)

        init {
            coEvery { cache.clear(any(), any()) } returns Unit
        }
    }

    private companion object {
        const val ACCOUNT_ID = 7
        const val WORKSPACE_ID = 9
        val SCOPE = CacheScope("development", ACCOUNT_ID.toString(), WORKSPACE_ID)
        val INVALIDATED_TYPES =
            setOf(
                CachedDocumentType.BOARD_SNAPSHOT,
                CachedDocumentType.LIST,
                CachedDocumentType.TAG,
            )

        fun tag() = TaskTag(4, WORKSPACE_ID, "Release", colorHex = "#2563EB")

        fun environment() =
            EnvironmentConfig(
                name = "development",
                apiBaseUrl = "http://10.0.2.2:5002/",
                webBaseUrl = "http://10.0.2.2:5173/",
                applicationId = "test",
                versionName = "test",
                playBillingEnabled = false,
            )
    }
}
