package com.johnsontech.kanbantasker

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.core.model.AuthSession
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class SessionTimestampInstrumentedTest {
    @Test
    fun exchangeResponseAcceptsUtcAndNumericOffsetsOnDevice() {
        val expected = Instant.parse("2026-11-27T18:57:06.1234567Z")
        val timestamps =
            listOf(
                "2026-11-27T18:57:06.1234567Z",
                "2026-11-27T18:57:06.1234567+00:00",
                "2026-11-28T00:27:06.1234567+05:30",
                "2026-11-27T13:57:06.1234567-05:00",
            )
        for (timestamp in timestamps) {
            val response =
                """
                {
                  "accessToken": "test-access", "accessTokenExpiresAt": "$timestamp",
                  "refreshToken": "test-refresh", "refreshTokenExpiresAt": "$timestamp",
                  "user": {"id": 1, "displayName": "Test", "email": "user@example.test"}
                }
                """.trimIndent()
            val session = Json.decodeFromString<AuthSession>(response)
            assertEquals(timestamp, expected, session.accessTokenExpiresAt.value)
            assertEquals(timestamp, expected, session.refreshTokenExpiresAt.value)
        }
    }
}
