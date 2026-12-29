package com.johnsontech.kanbantasker.core.billing

import android.content.Context
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PlayBillingBindings {
    @Binds @Singleton
    abstract fun manager(implementation: DefaultPlayBillingManager): PlayBillingManager

    @Binds @Singleton
    abstract fun outbox(implementation: EncryptedPlayPurchaseOutbox): PlayPurchaseOutbox
}

@Module
@InstallIn(SingletonComponent::class)
internal object PlayBillingProviders {
    @Provides @Singleton
    fun clock(): Clock = Clock.systemUTC()

    @Provides @Singleton
    fun deliveryTestGate(
        @ApplicationContext context: Context,
        environment: EnvironmentConfig,
    ): PlayPurchaseDeliveryTestGate =
        if (environment.playPurchaseDeliveryTestEnabled) {
            FilePlayPurchaseDeliveryTestGate(context)
        } else {
            NoOpPlayPurchaseDeliveryTestGate
        }
}
