package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class AgendaPagingTransportTest {
    @Test
    fun `inherited agenda transport retains query encoding and summary page deserialization`() =
        runTest {
            val paths = mutableListOf<String>()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        paths += request.url.encodedPath
                        assertEquals("2026-03-08T00:00:00-05:00", request.url.queryParameter("date"))
                        val body =
                            if (request.url.encodedPath.endsWith("summary")) {
                                """{"upcoming":[],"highPriority":[],"listItemsDueToday":[],"dueTodayCount":12,""" +
                                    """"overdueCount":0,"collectionVersion":"v1"}"""
                            } else {
                                """{"items":[],"nextCursor":"opaque","collectionVersion":"v1","totalCount":12}"""
                            }
                        Response
                            .Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
                    }.build()
            val service =
                Retrofit
                    .Builder()
                    .baseUrl("https://fixture.invalid/")
                    .client(client)
                    .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                    .build()
                    .create(KanbanApiService::class.java)
            val query = mapOf("date" to "2026-03-08T00:00:00-05:00", "workspaceId" to "1", "scope" to "current")
            assertEquals(12, service.todaySummary(query).dueTodayCount)
            assertEquals("opaque", service.agendaTasksPage("today-due", query).nextCursor)
            assertEquals(listOf("/api/v1/agenda/today/summary", "/api/v1/agenda/today-due/tasks"), paths)
        }
}
