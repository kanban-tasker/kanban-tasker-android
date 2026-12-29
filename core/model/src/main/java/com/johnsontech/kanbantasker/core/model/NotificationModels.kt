package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

@Serializable
data class PushConfig(
    val enabled: Boolean,
    val providers: List<String> = emptyList(),
)

@Serializable
data class PushEndpoint(
    val id: Long,
    val provider: String,
    val deviceName: String? = null,
    val createdAt: InstantValue? = null,
    val lastSeenAt: InstantValue? = null,
)

@Serializable
data class NotificationPreferences(
    val dueRemindersPushEnabled: Boolean = true,
)
