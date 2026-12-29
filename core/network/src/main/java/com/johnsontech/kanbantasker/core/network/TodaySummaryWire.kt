package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.JsonDecoder
import java.time.format.DateTimeParseException

@Serializable
data class TodaySummaryWire(
    val upcoming: List<KanbanTask>,
    val highPriority: List<KanbanTask>,
    val listItemsDueToday: List<TaskListItem>,
    val dueTodayCount: Int,
    val overdueCount: Int,
    val collectionVersion: String,
    @Serializable(with = OptionalTodayBootstrapSerializer::class)
    val taskBootstrap: TodayTaskBootstrapWire? = null,
)

@Serializable
data class TodayTaskBootstrapWire(
    val dueToday: CollectionPageWire<KanbanTask>? = null,
    val overdue: CollectionPageWire<KanbanTask>? = null,
)

// Decode only the optional optimization leniently. A structurally incomplete page
// must fall back to validated paging without hiding a broken required summary.
private object OptionalTodayBootstrapSerializer : KSerializer<TodayTaskBootstrapWire?> by TodayTaskBootstrapWire.serializer().nullable {
    override fun deserialize(decoder: Decoder): TodayTaskBootstrapWire? {
        val delegate = TodayTaskBootstrapWire.serializer().nullable
        if (decoder !is JsonDecoder) return delegate.deserialize(decoder)
        val element = decoder.decodeJsonElement()
        return try {
            decoder.json.decodeFromJsonElement(delegate, element)
        } catch (_: SerializationException) {
            null
        } catch (_: DateTimeParseException) {
            // InstantValue parses API timestamps directly. Only this optional
            // snapshot is recoverable through the normal page endpoints.
            null
        }
    }
}
