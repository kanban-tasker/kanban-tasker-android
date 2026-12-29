package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class TaskStepMutationTransportTest {
    @Test
    fun `completion patch sends no stale title or position and preserves server rename`() =
        runTest {
            val fixture = Fixture("Renamed elsewhere", false)
            val result = fixture.api.setTaskStepCompletion(9, 41, 8, TaskStepCompletionWire(true))
            assertEquals("Renamed elsewhere", result.title)
            assertEquals(true, result.isComplete)
            assertEquals(700, result.position)
            assertEquals("PATCH", fixture.request.method)
            assertEquals("/api/v1/workspaces/9/tasks/41/steps/8/completion", fixture.request.url.encodedPath)
            assertEquals(setOf("isComplete"), fixture.body.keys)
        }

    @Test
    fun `title patch carries original title and preserves server completion`() =
        runTest {
            val fixture = Fixture("Original title", true)
            val result = fixture.api.renameTaskStep(9, 41, 8, TaskStepTitleWire("New title", "Original title"))
            assertEquals("New title", result.title)
            assertEquals(true, result.isComplete)
            assertEquals(700, result.position)
            assertEquals("PATCH", fixture.request.method)
            assertEquals("/api/v1/workspaces/9/tasks/41/steps/8/title", fixture.request.url.encodedPath)
            assertEquals(setOf("title", "expectedTitle"), fixture.body.keys)
            assertEquals(
                "Original title",
                fixture.body
                    .getValue("expectedTitle")
                    .jsonPrimitive.content,
            )
        }

    private class Fixture(
        private var title: String,
        private var completed: Boolean,
    ) {
        lateinit var request: Request
        lateinit var body: kotlinx.serialization.json.JsonObject
        val api: TaskChecklistApi =
            Retrofit
                .Builder()
                .baseUrl("https://fixture.invalid/")
                .client(
                    OkHttpClient
                        .Builder()
                        .addInterceptor { chain ->
                            request = chain.request()
                            val buffer = Buffer()
                            requireNotNull(request.body).writeTo(buffer)
                            body = NetworkJson.parseToJsonElement(buffer.readUtf8()).jsonObject
                            body["isComplete"]?.let { completed = it.jsonPrimitive.boolean }
                            body["title"]?.let { title = it.jsonPrimitive.content }
                            Response
                                .Builder()
                                .request(request)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(
                                    """{"id":8,"taskId":41,"title":"$title","isComplete":$completed,"position":700}"""
                                        .toResponseBody("application/json".toMediaType()),
                                ).build()
                        }.build(),
                ).addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(TaskChecklistApi::class.java)
    }
}
