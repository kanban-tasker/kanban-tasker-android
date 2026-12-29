package com.johnsontech.kanbantasker.work.attachment

import com.johnsontech.kanbantasker.core.domain.AttachmentWorkScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AttachmentWorkerModule {
    @Binds
    @Singleton
    abstract fun attachmentWorkScheduler(implementation: AttachmentUploadScheduler): AttachmentWorkScheduler
}
