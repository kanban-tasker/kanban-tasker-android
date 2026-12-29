package com.johnsontech.kanbantasker.core.notifications

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PushRegistrationModule {
    @Binds
    abstract fun bindPushRegistrationScheduler(scheduler: WorkManagerPushRegistrationScheduler): PushRegistrationScheduler
}
