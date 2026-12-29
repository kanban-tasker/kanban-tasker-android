package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AccountDataCleaner
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.domain.MicrosoftTodoRepository
import com.johnsontech.kanbantasker.core.domain.NotificationsRepository
import com.johnsontech.kanbantasker.core.domain.TagRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.annotation.AnnotationRetention.BINARY

@Qualifier
@Retention(BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindings {
    @Binds @Singleton
    abstract fun access(implementation: DefaultAccessRepository): AccessRepository

    @Binds @Singleton
    abstract fun workspaces(implementation: DefaultWorkspaceRepository): WorkspaceRepository

    @Binds @Singleton
    abstract fun boards(implementation: DefaultBoardRepository): BoardRepository

    @Binds
    abstract fun boardReads(implementation: DefaultBoardRepository): BoardReadRepository

    @Binds @Singleton
    abstract fun attachmentTransfers(implementation: DefaultAttachmentTransferRepository): AttachmentTransferRepository

    @Binds @Singleton
    abstract fun tags(implementation: DefaultTagRepository): TagRepository

    @Binds @Singleton
    abstract fun lists(implementation: DefaultListsRepository): ListsRepository

    @Binds @Singleton
    abstract fun agenda(implementation: DefaultAgendaRepository): AgendaRepository

    @Binds @Singleton
    abstract fun microsoftTodo(implementation: DefaultMicrosoftTodoRepository): MicrosoftTodoRepository

    @Binds @Singleton
    abstract fun billing(implementation: DefaultBillingRepository): BillingRepository

    @Binds @Singleton
    abstract fun account(implementation: DefaultAccountRepository): AccountRepository

    @Binds @Singleton
    abstract fun notifications(implementation: DefaultNotificationsRepository): NotificationsRepository

    @Binds @Singleton
    abstract fun accountDataCleaner(implementation: DefaultAccountDataCleaner): AccountDataCleaner
}

@Module
@InstallIn(SingletonComponent::class)
object DataProviders {
    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
