package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ScheduleCollectionTransportTest {
    @Test
    fun `canonical schedule query preserves display offsets opaque cursor and typed preparation`() =
        runTest {
            val requests = mutableListOf<Request>()
            val id = "33333333-2222-1111-aaaa-777777777777"
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        requests += chain.request()
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(202)
                            .message("Accepted")
                            .header("Retry-After", "3")
                            .body(
                                """{"projectionId":"$id","status":"processing","processedTaskCount":2,"occurrenceCount":3}"""
                                    .toResponseBody("application/json".toMediaType()),
                            ).build()
                    }.build()
            val api =
                Retrofit
                    .Builder()
                    .baseUrl("https://fixture.invalid/")
                    .client(client)
                    .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                    .build()
                    .create(SchedulePagingApiService::class.java)
            val result =
                api
                    .schedulePage(
                        mapOf(
                            "pageSize" to "50",
                            "workspaceId" to "1",
                            "cursor" to "opaque+/=",
                            "projectionId" to id,
                            "from" to "2026-03-08T00:00:00-05:00",
                            "to" to "2026-03-09T00:00:00-04:00",
                        ),
                    ).decodeSchedulePage()
            val request = requests.single()
            assertEquals("/api/v1/agenda/schedule", request.url.encodedPath)
            assertEquals("opaque+/=", request.url.queryParameter("cursor"))
            assertEquals("2026-03-08T00:00:00-05:00", request.url.queryParameter("from"))
            assertTrue(result is SchedulePageResponse.Preparing)
            result as SchedulePageResponse.Preparing
            assertEquals(id, result.value.projectionId)
            assertEquals(3000L, result.retryAfterMillis)
        }
}
