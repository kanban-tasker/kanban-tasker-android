package com.johnsontech.kanbantasker.core.network

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SafeHttpLoggingInterceptorTest {
    @Test fun `success logs only route status and timing not private query header or body`() {
        val messages = mutableListOf<String>()
        val client = client(messages) { chain -> response(chain).newBuilder().message("sensitive-message").build() }
        client.newCall(request()).execute().close()
        val logged = messages.joinToString()
        assertTrue(logged.contains("GET /api/v1/workspaces/1/lists/5/item-tag-groups/items"))
        assertTrue(logged.contains("200"))
        listOf("opaque-handle", "private-search", "new-secret", "private-token", "private-body", "sensitive-message").forEach {
            assertFalse(logged.contains(it))
        }
        assertFalse(logged.contains("groupHandle"))
        assertFalse(logged.contains("fixture.invalid"))
    }

    @Test fun `failure never logs exception messages which may contain full URL and protected values`() {
        val messages = mutableListOf<String>()
        val client = client(messages) { throw IOException("failed https://fixture.invalid/?cursor=private-token") }
        assertTrue(runCatching { client.newCall(request()).execute() }.exceptionOrNull() is IOException)
        assertTrue(messages.last().contains("IOException"))
        assertFalse(messages.joinToString().contains("private-token"))
    }

    @Test fun `non development logging remains disabled`() {
        val messages = mutableListOf<String>()
        client(messages, enabled = false, ::response).newCall(request()).execute().close()
        assertEquals(emptyList<String>(), messages)
    }

    private fun request() =
        Request
            .Builder()
            .url(
                "https://fixture.invalid/api/v1/workspaces/1/lists/5/item-tag-groups/items" +
                    "?groupHandle=opaque-handle&query=private-search&future=new-secret",
            ).header("Authorization", "Bearer private-token")
            .build()

    private fun response(chain: Interceptor.Chain) =
        Response
            .Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("private-body".toResponseBody())
            .build()

    private fun client(
        messages: MutableList<String>,
        enabled: Boolean = true,
        response: (Interceptor.Chain) -> Response,
    ) = OkHttpClient
        .Builder()
        .addInterceptor(SafeHttpLoggingInterceptor(enabled, messages::add))
        .addInterceptor(response)
        .build()
}
