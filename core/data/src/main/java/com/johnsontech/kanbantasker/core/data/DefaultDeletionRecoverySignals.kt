package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultDeletionRecoverySignals
    @Inject
    constructor() : AccountDeletionRecoverySignals {
        private val pending = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        override val events = pending.asSharedFlow()

        override fun requestCheck() {
            pending.tryEmit(Unit)
        }
    }
