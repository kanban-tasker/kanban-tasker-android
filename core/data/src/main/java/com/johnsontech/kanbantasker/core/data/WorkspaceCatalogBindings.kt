package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.SessionSelectionReset
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkspaceCatalogBindings {
    @Binds
    abstract fun selectionReset(implementation: SessionWorkspaceSelection): SessionSelectionReset

    @Binds
    @Singleton
    abstract fun catalog(implementation: DefaultWorkspaceCatalogRepository): WorkspaceCatalogRepository
}
