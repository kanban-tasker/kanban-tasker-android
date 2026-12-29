package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.TaskDisplayPreferencesRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class TaskDisplayBindings {
    @Binds
    abstract fun preferences(implementation: LocalTaskDisplayPreferences): TaskDisplayPreferencesRepository
}
