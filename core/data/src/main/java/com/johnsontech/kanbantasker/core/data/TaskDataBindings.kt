package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.domain.TaskChecklistOrderRepository
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TaskDataBindings {
    @Binds
    @Singleton
    abstract fun taskActivity(implementation: DefaultTaskActivityRepository): TaskActivityRepository

    @Binds
    @Singleton
    abstract fun taskChecklist(implementation: DefaultTaskChecklistRepository): TaskChecklistRepository

    @Binds
    @Singleton
    abstract fun taskChecklistOrder(implementation: DefaultTaskChecklistOrderRepository): TaskChecklistOrderRepository

    @Binds
    @Singleton
    abstract fun taskMutationSignals(implementation: DefaultTaskMutationSignals): TaskMutationSignals
}
