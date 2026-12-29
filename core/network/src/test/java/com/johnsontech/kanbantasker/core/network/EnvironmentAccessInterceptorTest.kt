package com.johnsontech.kanbantasker.core.network

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class EnvironmentAccessInterceptorTest {
    private val owner = AuthenticatedSessionSnapshot(7, 1, "test-token")
    private val request =
        Request
            .Builder()
            .url("https://api.example.test/api/v1/workspaces")
            .tag(PinnedRequestAuthentication::class.java, PinnedRequestAuthentication(owner, null))
            .build()

    @Test
    fun `terminal environment denial clears the owning session`() {
        val coordinator = mockk<AuthTokenCoordinator>(relaxed = true)
        val response = response(403, """{"code":"environment_access_denied"}""")

        val intercepted = EnvironmentAccessInterceptor(coordinator).intercept(chain(response))

        assertEquals(403, intercepted.code)
        coVerify(exactly = 1) { coordinator.onEnvironmentAccessDenied(owner) }
        intercepted.close()
    }

    @Test
    fun `unrelated forbidden response does not clear the session`() {
        val coordinator = mockk<AuthTokenCoordinator>(relaxed = true)
        val response = response(403, """{"code":"workspace_access"}""")

        val intercepted = EnvironmentAccessInterceptor(coordinator).intercept(chain(response))

        assertEquals(403, intercepted.code)
        coVerify(exactly = 0) { coordinator.onEnvironmentAccessDenied(any()) }
        intercepted.close()
    }

    private fun chain(response: Response): Interceptor.Chain =
        mockk {
            every { request() } returns request
            every { proceed(request) } returns response
        }

    private fun response(
        code: Int,
        body: String,
    ): Response =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body(body.toResponseBody("application/problem+json".toMediaType()))
            .build()
}
