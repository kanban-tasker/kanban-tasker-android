package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.AppError
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.Instant

class RetryAfterPolicyTest {
    @Test
    fun `typed rate limit closes discarded response without exposing body`() {
        var closed = false
        val bodySource =
            object : ForwardingSource(Buffer().writeUtf8("private response")) {
                override fun close() {
                    closed = true
                    super.close()
                }
            }.buffer()
        val body =
            object : ResponseBody() {
                override fun contentType() = "text/plain".toMediaType()

                override fun contentLength() = 16L

                override fun source() = bodySource
            }
        val mapped = NetworkErrorMapper().map(HttpException(Response.error<Unit>(429, body)))
        assertEquals(AppError.RateLimited(60_000), mapped)
        assertTrue(closed)
    }

    @Test
    fun `delta seconds are bounded and invalid values use a safe default`() {
        assertEquals(17_000, RetryAfterPolicy.delayMillis(" 17 "))
        assertEquals(1_000, RetryAfterPolicy.delayMillis("0"))
        assertEquals(300_000, RetryAfterPolicy.delayMillis("999999"))
        listOf(null, "", "nope", "-3", "92233720368547758070").forEach {
            assertEquals(60_000, RetryAfterPolicy.delayMillis(it))
        }
    }

    @Test
    fun `HTTP dates round up and past dates do not busy loop`() {
        val now = Instant.parse("2026-09-13T17:33:00.500Z")
        assertEquals(20_000, RetryAfterPolicy.delayMillis("Sun, 13 Sep 2026 17:33:20 GMT", now))
        assertEquals(1_000, RetryAfterPolicy.delayMillis("Sun, 13 Sep 2026 17:32:00 GMT", now))
    }

    @Test
    fun `mapper preserves retry header without trusting response details`() {
        val raw =
            okhttp3.Response
                .Builder()
                .request(Request.Builder().url("https://api.example.test/").build())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too many requests")
                .header("Retry-After", "23")
                .build()
        val error = HttpException(Response.error<Unit>("private detail".toResponseBody("text/plain".toMediaType()), raw))
        assertEquals(AppError.RateLimited(23_000), NetworkErrorMapper().map(error))
    }
}
