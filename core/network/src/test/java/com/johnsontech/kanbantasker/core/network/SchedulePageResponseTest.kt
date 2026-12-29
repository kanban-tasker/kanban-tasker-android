package com.johnsontech.kanbantasker.core.network

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class SchedulePageResponseTest {
    @Test
    fun `preparation honors retry after and ignores untrusted status URL`() {
        val body =
            NetworkJson.parseToJsonElement(
                """{"projectionId":"33333333-2222-1111-aaaa-777777777777","status":"queued",
                "processedTaskCount":0,"occurrenceCount":0,"statusUrl":"https://untrusted.invalid/"}""",
            )
        val raw =
            okhttp3.Response
                .Builder()
                .request(Request.Builder().url("https://kanban.invalid/api/v1/agenda/schedule").build())
                .protocol(Protocol.HTTP_1_1)
                .code(202)
                .message("Accepted")
                .header("Retry-After", "2")
                .build()
        val result = Response.success(body, raw).decodeSchedulePage() as SchedulePageResponse.Preparing
        assertEquals(2_000L, result.retryAfterMillis)
        assertEquals("queued", result.value.status)
    }

    @Test
    fun `failed projection remains HTTP failure and unexpected success cannot mean empty`() {
        val failed = Response.error<kotlinx.serialization.json.JsonElement>(422, "{}".toResponseBody())
        assertEquals(422, (runCatching { failed.decodeSchedulePage() }.exceptionOrNull() as HttpException).code())
        val unexpected = Response.success(206, NetworkJson.parseToJsonElement("{}"))
        assertTrue(runCatching { unexpected.decodeSchedulePage() }.isFailure)
    }
}
