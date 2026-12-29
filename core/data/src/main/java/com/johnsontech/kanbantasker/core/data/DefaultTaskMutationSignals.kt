package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTaskMutationSignals
    @Inject
    constructor() : TaskMutationSignals {
        private val mutableEvents = MutableSharedFlow<TaskMutationSignal>(extraBufferCapacity = EVENT_BUFFER_CAPACITY)

        override val events: Flow<TaskMutationSignal> = mutableEvents.asSharedFlow()

        override suspend fun publish(signal: TaskMutationSignal) {
            mutableEvents.emit(signal)
        }

        private companion object {
            const val EVENT_BUFFER_CAPACITY = 32
        }
    }
