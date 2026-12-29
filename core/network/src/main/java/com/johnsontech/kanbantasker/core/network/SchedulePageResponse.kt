package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.json.JsonElement
import retrofit2.HttpException
import retrofit2.Response

sealed interface SchedulePageResponse {
    data class Preparing(
        val value: SchedulePreparationWire,
        val retryAfterMillis: Long,
    ) : SchedulePageResponse

    data class Ready(
        val page: CollectionPageWire<ScheduleOccurrenceWire>,
    ) : SchedulePageResponse
}

fun Response<JsonElement>.decodeSchedulePage(): SchedulePageResponse {
    if (!isSuccessful) throw HttpException(this)
    val payload = requireNotNull(body()) { "Schedule response was empty." }
    return when (code()) {
        202 ->
            SchedulePageResponse.Preparing(
                NetworkJson.decodeFromJsonElement(SchedulePreparationWire.serializer(), payload),
                RetryAfterPolicy.delayMillis(headers()["Retry-After"]),
            )
        200 ->
            SchedulePageResponse.Ready(
                NetworkJson.decodeFromJsonElement(CollectionPageWire.serializer(ScheduleOccurrenceWire.serializer()), payload),
            )
        else -> error("Unexpected schedule response.")
    }
}
