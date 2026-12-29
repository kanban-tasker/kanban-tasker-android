package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeletionAuthenticationTest {
    @Test fun `queued deletion retains initiating token after ambient account changes`() {
        val coordinator = mockk<AuthTokenCoordinator> { every { accessToken() } returns "account-two" }
        val request =
            Request
                .Builder()
                .url("https://api.example.test/api/v1/account/deletion/operations")
                .header("Authorization", "Bearer account-one")
                .build()
        val chain =
            mockk<Interceptor.Chain> {
                every { request() } returns request
                every { proceed(any()) } answers {
                    assertEquals("Bearer account-one", firstArg<Request>().header("Authorization"))
                    response(firstArg())
                }
            }
        BearerTokenInterceptor(coordinator).intercept(chain)
        verify(exactly = 0) { coordinator.accessToken() }
    }

    @Test fun `pending deletion conflict signals recovery without consuming response`() {
        val signals = mockk<AccountDeletionRecoverySignals>(relaxed = true)
        val request = Request.Builder().url("https://api.example.test/api/v1/workspaces").build()
        val payload = "{\"code\":\"account_deletion_in_progress\"}"
        val blocked =
            response(request)
                .newBuilder()
                .code(409)
                .body(payload.toResponseBody())
                .build()
        val chain =
            mockk<Interceptor.Chain> {
                every { request() } returns request
                every { proceed(request) } returns blocked
            }
        assertEquals(payload, DeletionRecoveryInterceptor(signals).intercept(chain).body.string())
        verify(exactly = 1) { signals.requestCheck() }
    }

    @Test fun `receipt status does not attach a bearer or refresh session`() {
        val coordinator = mockk<AuthTokenCoordinator>()
        val request =
            Request
                .Builder()
                .url("https://api.example.test/api/v1/account/deletion/operations/status")
                .header("Authorization", "Bearer stale-token")
                .build()
        val chain =
            mockk<Interceptor.Chain> {
                every { request() } returns request
                every { proceed(any()) } answers {
                    assertNull(firstArg<Request>().header("Authorization"))
                    response(firstArg())
                }
            }
        BearerTokenInterceptor(coordinator).intercept(chain)
        assertNull(SessionAuthenticator(coordinator).authenticate(null, response(request)))
        verify(exactly = 0) { coordinator.accessToken() }
        coVerify(exactly = 0) { coordinator.refreshAfterUnauthorized(any()) }
    }

    @Test fun `unauthorized destructive request is not automatically replayed`() {
        val coordinator = mockk<AuthTokenCoordinator>()
        for (path in listOf("operations", "operations/acknowledge", "operations/reauthorize")) {
            val request = Request.Builder().url("https://api.example.test/api/v1/account/deletion/$path").build()
            assertNull(SessionAuthenticator(coordinator).authenticate(null, response(request)))
        }
        coVerify(exactly = 0) { coordinator.refreshAfterUnauthorized(any()) }
    }

    private fun response(request: Request) =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()
}
