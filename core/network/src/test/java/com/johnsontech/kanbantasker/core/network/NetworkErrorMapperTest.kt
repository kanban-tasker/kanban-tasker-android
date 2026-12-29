package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.AppError
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.SocketTimeoutException

class NetworkErrorMapperTest {
    private val mapper = NetworkErrorMapper()

    @Test
    fun `only matching status and regional code prove a rejected request`() {
        val codes = listOf("ai_region_unsupported", "ai_region_unverified", "ai_region_check_unavailable")
        for (code in codes) {
            for (status in listOf(400, 401, 403, 404, 409, 429, 500, 502, 503)) {
                val error = mapper.map(httpError(status, """{"code":"$code"}"""))
                val confirmed = status == if (code == "ai_region_check_unavailable") 503 else 403

                assertEquals("$status/$code", confirmed, error is AppError.Access && error.code == code)
            }
        }
    }

    @Test
    fun `missing resource responses have safe actionable copy instead of raw HTTP titles`() {
        listOf("", "not-json", """{"title":"Not Found","status":404,"detail":"private resource details"}""").forEach { body ->
            val error = mapper.map(httpError(404, body))
            assertTrue(error is AppError.NotFound)
            assertEquals(
                "This item isn't available or you don't have access to it.",
                error.message,
            )
        }
    }

    @Test
    fun `unavailable resource mapping does not change authentication or outage categories`() {
        assertTrue(mapper.map(httpError(401, "")) is AppError.Authentication)
        assertTrue(mapper.map(httpError(403, "")) is AppError.Access)
        assertTrue(mapper.map(httpError(503, "")) is AppError.Network)
    }

    @Test
    fun `only Play operation contention on HTTP 503 preserves a retryable network code`() {
        val busy = "google_play_operation_busy"
        for (body in listOf("""{"code":"$busy"}""", """{"extensions":{"code":"$busy"}}""")) {
            val mapped = mapper.map(httpError(503, body)) as AppError.Network
            assertTrue(mapped.retryable)
            assertEquals(busy, mapped.code)
        }

        val otherFailures =
            listOf(
                500 to """{"code":"$busy"}""",
                503 to """{"detail":"$busy"}""",
                503 to """{"code":"google_play_purchase_voided"}""",
                503 to """{"code":"unrelated","extensions":{"code":"$busy"}}""",
                503 to "not-json",
            )
        for ((status, body) in otherFailures) {
            val mapped = mapper.map(httpError(status, body)) as AppError.Network
            assertTrue(mapped.retryable)
            assertEquals(null, mapped.code)
        }
        assertTrue(mapper.map(httpError(429, """{"code":"$busy"}""")) is AppError.RateLimited)
    }

    @Test
    fun socketDetailsAreNotExposedToTheUser() {
        val error =
            mapper.map(
                SocketTimeoutException(
                    "failed to connect to /127.0.0.1:5002 after 20000ms",
                ),
            )

        assertTrue(error is AppError.Network)
        assertEquals(
            "Kanban Cloud could not be reached. Check your connection and try again.",
            error.message,
        )
    }

    @Test
    fun unexpectedExceptionDetailsAreNotExposedToTheUser() {
        val error = mapper.map(IllegalStateException("internal implementation detail"))

        assertTrue(error is AppError.Unexpected)
        assertEquals(
            "Something went wrong while contacting Kanban Cloud. Please try again.",
            error.message,
        )
    }

    @Test
    fun `kanban payment-required envelope retains feature metadata`() {
        val error =
            mapper.map(
                httpError(
                    402,
                    """{"error":"Free plans support up to 3 lists.","feature":"max_lists","billingState":"active"}""",
                ),
            )

        assertEquals(
            AppError.FeatureDenied(
                message = "Free plans support up to 3 lists.",
                feature = "max_lists",
                billingState = "active",
            ),
            error,
        )
    }

    @Test
    fun `problem-details payment required supports flattened extensions`() {
        val error =
            mapper.map(
                httpError(
                    402,
                    """
                    {
                      "title":"Payment Required",
                      "detail":"Upgrade to continue.",
                      "featureKey":"max_workspaces",
                      "billingState":"required",
                      "code":"feature_denied"
                    }
                    """.trimIndent(),
                ),
            )

        assertEquals(
            AppError.FeatureDenied(
                message = "Upgrade to continue.",
                feature = "max_workspaces",
                billingState = "required",
                code = "feature_denied",
            ),
            error,
        )
    }

    @Test
    fun `legacy error envelope supplies a useful validation message`() {
        val error = mapper.map(httpError(400, """{"error":"The list name is required."}"""))

        assertTrue(error is AppError.Validation)
        assertEquals("The list name is required.", error.message)
    }

    @Test
    fun `voided Google Play purchase remains a typed terminal conflict with safe copy`() {
        val error =
            mapper.map(
                httpError(
                    409,
                    """{"title":"Conflict","code":"google_play_purchase_voided"}""",
                ),
            )

        assertEquals(
            AppError.Conflict(
                message = "Google Play canceled this purchase. No credits were added.",
                code = "google_play_purchase_voided",
            ),
            error,
        )
    }

    @Test
    fun `test purchase denial uses environment-neutral reviewer guidance`() {
        val error =
            mapper.map(
                httpError(
                    403,
                    """{"title":"Forbidden","code":"test_purchase_not_authorized"}""",
                ),
            )

        assertEquals(
            AppError.Access(
                message =
                    "This Google Play test purchase is not enabled for the signed-in Kanban review account. " +
                        "Use the supplied review account or contact support.",
                code = "test_purchase_not_authorized",
            ),
            error,
        )
    }

    @Test
    fun `problem-details nested extensions retain feature denial metadata`() {
        val error =
            mapper.map(
                httpError(
                    402,
                    """
                    {
                      "title":"Payment Required",
                      "extensions":{
                        "feature":"max_tasks",
                        "billingState":"limited",
                        "code":"feature_denied"
                      }
                    }
                    """.trimIndent(),
                ),
            )

        assertEquals(
            AppError.FeatureDenied(
                message = "Payment Required",
                feature = "max_tasks",
                billingState = "limited",
                code = "feature_denied",
            ),
            error,
        )
    }

    @Test
    fun `malformed payment-required response remains typed with no invented metadata`() {
        val error = mapper.map(httpError(402, "not-json"))

        assertEquals(
            AppError.FeatureDenied(message = "Request failed (402)."),
            error,
        )
    }

    @Test
    fun `identity-link conflict keeps its code and uses app-owned guidance`() {
        val error =
            mapper.map(
                httpError(
                    409,
                    """{"code":"identity_link_conflict","message":"Provider detail must not leak."}""",
                ),
            )

        assertEquals(
            AppError.Conflict(
                message =
                    "That sign-in method is already linked to another Kanban account. " +
                        "Sign in with that account, or unlink it there before linking it here.",
                code = "identity_link_conflict",
            ),
            error,
        )
    }

    @Test
    fun `account-link-required keeps its code and uses explicit linking guidance`() {
        val error =
            mapper.map(
                httpError(
                    409,
                    """{"code":"account_link_required","message":"Provider detail must not leak."}""",
                ),
            )

        assertEquals(
            AppError.Conflict(
                message =
                    "An account already uses this email. " +
                        "Sign in with Microsoft or Apple, then link Google in Account settings.",
                code = "account_link_required",
            ),
            error,
        )
    }

    @Test
    fun `invalid Google credential uses safe actionable guidance`() {
        val error =
            mapper.map(
                httpError(
                    401,
                    """{"code":"google_credential_invalid","message":"Internal validation detail."}""",
                ),
            )

        assertEquals(
            AppError.Authentication(
                message = "Google could not verify this sign-in. Choose the account again and retry.",
                terminal = true,
            ),
            error,
        )
    }

    @Test
    fun `last-identity conflict keeps its code and actionable message`() {
        val error =
            mapper.map(
                httpError(
                    409,
                    """{"code":"last_identity","message":"Cannot unlink."}""",
                ),
            )

        assertEquals(
            AppError.Conflict(
                message = "Link another sign-in method before removing this one.",
                code = "last_identity",
            ),
            error,
        )
    }

    @Test
    fun `identity reauthorization precondition uses bounded client copy`() {
        val error =
            mapper.map(
                httpError(
                    428,
                    """{"code":"identity_reauthentication_required","message":"Provider detail must not leak."}""",
                ),
            )

        assertEquals(
            AppError.Conflict(
                message = "Verify with another linked sign-in method before removing this one.",
                code = "identity_reauthentication_required",
            ),
            error,
        )
    }

    @Test
    fun `rate limiting has a distinct bounded cooldown instead of immediate network retry`() {
        val error = mapper.map(httpError(429, """{"message":"Try again later."}"""))

        assertEquals(
            AppError.RateLimited(retryAfterMillis = 60_000),
            error,
        )
    }

    private fun httpError(
        status: Int,
        body: String,
    ): HttpException =
        HttpException(
            Response.error<Unit>(
                status,
                body.toResponseBody("application/problem+json".toMediaType()),
            ),
        )
}
