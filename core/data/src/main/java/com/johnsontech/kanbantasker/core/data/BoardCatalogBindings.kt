package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class BoardCatalogBindings {
    @Binds
    abstract fun tags(implementation: DefaultTagCatalogRepository): com.johnsontech.kanbantasker.core.domain.TagCatalogRepository

    @Binds
    abstract fun tagSelection(
        implementation: DefaultTagSelectionRepository,
    ): com.johnsontech.kanbantasker.core.domain.TagSelectionRepository

    @Binds
    abstract fun catalog(implementation: DefaultBoardCatalogRepository): BoardCatalogRepository

    @Binds
    abstract fun columns(implementation: DefaultColumnCatalogRepository): ColumnCatalogRepository

    @Binds
    abstract fun tasks(implementation: DefaultBoardTaskPageRepository): BoardTaskPageRepository

    @Binds
    abstract fun taskMoves(implementation: DefaultBoardTaskMoveRepository): BoardTaskMoveRepository

    @Binds
    abstract fun columnSummaries(implementation: DefaultBoardColumnPageRepository): BoardColumnPageRepository

    @Binds
    abstract fun columnMutations(implementation: DefaultBoardColumnMutationRepository): BoardColumnMutationRepository

    @Binds
    abstract fun taskEditor(implementation: DefaultTaskEditorRepository): TaskEditorRepository
}
