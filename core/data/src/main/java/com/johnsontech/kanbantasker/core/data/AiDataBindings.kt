package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.domain.AiWorkspaceContextRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AiDataBindings {
    @Binds @Singleton
    abstract fun availability(implementation: DefaultAiAvailabilityRepository): AiAvailabilityRepository

    @Binds @Singleton
    abstract fun ai(implementation: DefaultAiRepository): AiRepository

    @Binds @Singleton
    abstract fun workspaceContext(implementation: DefaultAiWorkspaceContextRepository): AiWorkspaceContextRepository
}
