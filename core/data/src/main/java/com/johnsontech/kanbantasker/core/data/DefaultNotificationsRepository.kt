package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.NotificationsRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.NotificationPreferences
import com.johnsontech.kanbantasker.core.model.PushConfig
import com.johnsontech.kanbantasker.core.model.PushEndpoint
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.RegisterPushEndpointRequest
import com.johnsontech.kanbantasker.core.network.UnregisterPushEndpointRequest
import com.johnsontech.kanbantasker.core.network.UpdateNotificationPreferencesRequest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultNotificationsRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : NotificationsRepository {
        override suspend fun config(): Outcome<PushConfig> =
            support.call {
                val wire = api.pushConfig()
                // Preserve configured-vs-ready: disabled FCM is ineligible; enabled but unready can recover.
                PushConfig(enabled = wire.fcmReady, providers = if (wire.fcmEnabled) listOf("fcm") else emptyList())
            }

        override suspend fun registerFcm(
            token: String,
            deviceId: String,
            deviceName: String,
            expectedOwner: CollectionOwner,
        ): Outcome<PushEndpoint> =
            support.call(expectedOwner = expectedOwner) {
                val wire =
                    api.registerPushEndpoint(
                        RegisterPushEndpointRequest(
                            provider = "fcm",
                            deviceType = "android",
                            deviceId = deviceId,
                            token = token,
                            userAgent = deviceName,
                        ),
                    )
                PushEndpoint(
                    id = wire.id,
                    provider = wire.provider,
                    deviceName = wire.deviceId,
                    createdAt = wire.createdAt,
                    lastSeenAt = wire.updatedAt,
                )
            }

        override suspend fun unregisterFcm(
            deviceId: String,
            expectedOwner: CollectionOwner,
        ): Outcome<Unit> =
            support.call(expectedOwner = expectedOwner) {
                api.unregisterPushEndpoint(UnregisterPushEndpointRequest(provider = "fcm", deviceId = deviceId))
            }

        override suspend fun preferences(): Outcome<NotificationPreferences> =
            support.call {
                NotificationPreferences(api.notificationPreferences().dueRemindersPushEnabled)
            }

        override suspend fun updatePreferences(preferences: NotificationPreferences): Outcome<NotificationPreferences> =
            support.call {
                NotificationPreferences(
                    api
                        .updateNotificationPreferences(
                            UpdateNotificationPreferencesRequest(preferences.dueRemindersPushEnabled),
                        ).dueRemindersPushEnabled,
                )
            }
    }
