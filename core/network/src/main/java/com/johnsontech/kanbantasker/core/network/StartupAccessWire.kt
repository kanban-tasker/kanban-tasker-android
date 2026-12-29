package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException

/** Both fields are mandatory. A missing decision must never authorize cached cloud content. */
@Serializable
data class StartupAccessWire(
    val workspaceAccess: Boolean,
    val billingEnabled: Boolean,
)

/** Only a plain route miss permits the legacy full check, never a Billing or account error. */
fun HttpException.isMissingStartupRoute(): Boolean {
    if (code() != 404) return false
    val raw = response()?.errorBody()?.string()
    val body = raw?.trim().orEmpty()
    return body.isEmpty() || body.equals("Not Found", ignoreCase = true) || plainRouteProblem(body)
}

private val routeProblemFields = setOf("title", "type", "status", "instance", "traceId")

private fun plainRouteProblem(body: String): Boolean {
    val fields =
        try {
            NetworkJson.parseToJsonElement(body) as? JsonObject ?: return false
        } catch (_: SerializationException) {
            return false
        }
    if (fields.isEmpty()) return true
    val title = (fields["title"] as? JsonPrimitive)?.content
    return title.equals("Not Found", ignoreCase = true) &&
        fields.keys.all { it in routeProblemFields }
}
