package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SessionPlatformTransportTest {
    private val environment =
        EnvironmentConfig(
            name = "test",
            apiBaseUrl = "https://api.example.test/",
            webBaseUrl = "https://cloud.example.test/",
            applicationId = "com.example.app",
            versionName = "1.0.0",
            playBillingEnabled = false,
        )

    @Test fun `all sign-in exchanges challenge and refresh report Android without changing auth payloads`() =
        runTest {
            val requests = mutableListOf<Request>()
            val api =
                Retrofit
                    .Builder()
                    .baseUrl(environment.apiBaseUrl)
                    .client(fixtureClient(requests))
                    .addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
                    .build()
                    .create(KanbanSessionApiService::class.java)

            expectFixtureRejection { api.exchangeMicrosoft("Bearer fixture", AuthSessionRequest("android", "device")) }
            expectFixtureRejection { api.googleLoginChallenge(GoogleChallengeRequest("login", "android")) }
            expectFixtureRejection {
                api.exchangeGoogle(GoogleCredentialRequest("challenge", idToken = "fixture", clientKind = "android", deviceName = "device"))
            }
            expectFixtureRejection { api.exchangeSessionCode(SessionCodeExchangeRequest("code", "android", "device")) }
            expectFixtureRejection { api.refreshSession(AuthRefreshRequest("fixture", "android", "device")) }

            assertEquals(5, requests.size)
            requests.forEach { request ->
                assertEquals(listOf("android"), request.headers("X-Kanban-Platform"))
                val buffer = Buffer()
                requireNotNull(request.body).writeTo(buffer)
                val body = NetworkJson.parseToJsonElement(buffer.readUtf8()).jsonObject
                assertEquals("android", body.getValue("clientKind").jsonPrimitive.content)
            }
            assertEquals("Bearer fixture", requests.first().header("Authorization"))
            api.logout(AuthLogoutRequest("fixture"))
            assertNull(requests.last().header("X-Kanban-Platform"))
        }

    @Test fun `session requests reject a foreign host scheme or port before sending`() {
        val requests = mutableListOf<Request>()
        val client = fixtureClient(requests)
        val destinations = listOf("https://provider.example.test/", "http://api.example.test/", "https://api.example.test:8443/")
        destinations.forEach { url ->
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("X-Kanban-Platform", "android")
                    .build()
            assertThrows(ProtocolException::class.java) { client.newCall(request).execute().close() }
        }
        assertTrue(requests.isEmpty())
    }

    @Test fun `307 and 308 can only replay a refresh POST on the original origin`() =
        runTest {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val foreign = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val status = AtomicInteger()
            val location = AtomicReference<String>()
            val received = AtomicReference<String>()
            val foreignCalls = AtomicInteger()
            server.createContext("/api/v1/auth/session/refresh") { exchange ->
                exchange.requestBody.use { it.readBytes() }
                exchange.responseHeaders.add("Location", location.get())
                exchange.sendResponseHeaders(status.get(), -1)
                exchange.close()
            }
            server.createContext("/internal") { exchange ->
                val body = exchange.requestBody.bufferedReader().use { it.readText() }
                val payload = NetworkJson.parseToJsonElement(body).jsonObject
                val token = payload.getValue("refreshToken").jsonPrimitive.content
                received.set("${exchange.requestMethod} ${exchange.requestHeaders.getFirst("X-Kanban-Platform")} $token")
                exchange.sendResponseHeaders(400, -1)
                exchange.close()
            }
            foreign.createContext("/") { exchange ->
                foreignCalls.incrementAndGet()
                exchange.sendResponseHeaders(400, -1)
                exchange.close()
            }
            server.start()
            foreign.start()
            try {
                val local = environment.copy(apiBaseUrl = "http://127.0.0.1:${server.address.port}/")
                val api = KanbanSessionApiFactory(local).create()
                for (code in listOf(307, 308)) {
                    val request = AuthRefreshRequest("fixture-$code", "android", "device")
                    status.set(code)
                    location.set("/internal")
                    expectFixtureRejection { api.refreshSession(request) }
                    assertEquals("POST android fixture-$code", received.get())
                    location.set("http://127.0.0.1:${foreign.address.port}/")
                    val failure = runCatching { api.refreshSession(request) }.exceptionOrNull()
                    assertTrue(failure is ProtocolException)
                    assertEquals(0, foreignCalls.get())
                }
            } finally {
                server.stop(0)
                foreign.stop(0)
            }
        }

    private suspend fun expectFixtureRejection(call: suspend () -> Unit) {
        assertTrue(runCatching { call() }.exceptionOrNull() is HttpException)
    }

    private fun fixtureClient(requests: MutableList<Request>): OkHttpClient =
        OkHttpClient
            .Builder()
            // Exercise the real per-hop policy before the in-memory response without opening a socket.
            .apply { sessionHttpClient(environment).networkInterceptors.forEach { addInterceptor(it) } }
            .addInterceptor { chain ->
                requests += chain.request()
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(400)
                    .message("Fixture")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()
}
