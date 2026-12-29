package com.johnsontech.kanbantasker.di

import com.johnsontech.kanbantasker.BuildConfig
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import com.johnsontech.kanbantasker.core.network.AiAvailabilityApi
import com.johnsontech.kanbantasker.core.network.AuthTokenCoordinator
import com.johnsontech.kanbantasker.core.network.KanbanApiFactory
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiFactory
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.KanbanTransport
import com.johnsontech.kanbantasker.core.network.createAiAvailabilityApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun aiAvailability(environment: EnvironmentConfig): AiAvailabilityApi = createAiAvailabilityApi(environment)

    @Provides
    @Singleton
    fun environment(): EnvironmentConfig =
        EnvironmentConfig(
            name = BuildConfig.ENVIRONMENT,
            apiBaseUrl = BuildConfig.API_BASE_URL,
            webBaseUrl = BuildConfig.WEB_BASE_URL,
            applicationId = BuildConfig.APPLICATION_ID,
            versionName = BuildConfig.VERSION_NAME,
            playBillingEnabled = BuildConfig.PLAY_BILLING_ENABLED,
            entraClientId = BuildConfig.ENTRA_CLIENT_ID,
            entraTenantId = BuildConfig.ENTRA_TENANT_ID,
            entraRedirectUri = BuildConfig.ENTRA_REDIRECT_URI,
            entraScopes =
                BuildConfig.ENTRA_SCOPES
                    .split(Regex("[,\\s]+"))
                    .map(String::trim)
                    .filter(String::isNotEmpty),
            googleSignInEnabled = BuildConfig.GOOGLE_SIGN_IN_ENABLED,
            googleServerClientId = BuildConfig.GOOGLE_SERVER_CLIENT_ID,
            playPurchaseDeliveryTestEnabled = BuildConfig.PLAY_PURCHASE_DELIVERY_TEST_ENABLED,
        )

    @Provides
    @Singleton
    fun kanbanTransport(): KanbanTransport = KanbanTransport()

    @Provides
    @Singleton
    fun api(
        transport: KanbanTransport,
        environment: EnvironmentConfig,
        coordinator: AuthTokenCoordinator,
        deletionSignals: AccountDeletionRecoverySignals,
    ): KanbanApiService = KanbanApiFactory(environment, coordinator, deletionSignals, transport).create()

    @Provides
    @Singleton
    fun sessionApi(
        environment: EnvironmentConfig,
        transport: KanbanTransport,
    ): KanbanSessionApiService = KanbanSessionApiFactory(environment, transport).create()
}
