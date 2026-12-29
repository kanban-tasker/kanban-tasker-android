package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.OffsetDateTime

@JvmInline
@Serializable(with = InstantValueSerializer::class)
value class InstantValue(
    val value: Instant,
) : Comparable<InstantValue> {
    override fun compareTo(other: InstantValue): Int = value.compareTo(other.value)

    override fun toString(): String = value.toString()
}

object InstantValueSerializer : KSerializer<InstantValue> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("InstantValue", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): InstantValue {
        val value = decoder.decodeString()
        // API 26's Instant.parse only accepts UTC with a Z suffix.
        return InstantValue(
            if (value.endsWith("Z", ignoreCase = true)) Instant.parse(value) else OffsetDateTime.parse(value).toInstant(),
        )
    }

    override fun serialize(
        encoder: Encoder,
        value: InstantValue,
    ) {
        encoder.encodeString(value.value.toString())
    }
}
