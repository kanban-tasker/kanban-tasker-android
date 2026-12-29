package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DeletionBindings {
    @Binds
    abstract fun accountDeletion(implementation: DefaultAccountDeletionRepository): AccountDeletionRepository

    @Binds
    abstract fun recoverySignals(implementation: DefaultDeletionRecoverySignals): AccountDeletionRecoverySignals
}
