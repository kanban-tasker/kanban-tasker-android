@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.johnsontech.kanbantasker.core.domain.TaskDisplayPreferencesRepository
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences

val LocalTaskDisplayPreferences = staticCompositionLocalOf { TaskDisplayPreferences() }
val LocalTaskDisplayActions = staticCompositionLocalOf { TaskDisplayActions() }
val LocalAgendaDisplayPage = staticCompositionLocalOf<AgendaDisplayPage?> { null }
val LocalBoardTaskWorkspace = staticCompositionLocalOf<Int?> { null }

class TaskDisplayActions(
    val setLines: (Boolean, Int) -> Unit = { _, _ -> },
    val setDetailed: (AgendaDisplayPage, Boolean) -> Unit = { _, _ -> },
    val setBoardDetailed: (Boolean) -> Unit = {},
    val setBoardLayout: (BoardLayout) -> Unit = {},
)

@Composable
fun TaskDisplayPreferencesHost(
    repository: TaskDisplayPreferencesRepository,
    content: @Composable () -> Unit,
) {
    val preferences by repository.preferences.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalTaskDisplayPreferences provides preferences,
        LocalTaskDisplayActions provides
            TaskDisplayActions(
                repository::setDescriptionLines,
                repository::setDetailed,
                repository::setBoardDetailed,
                repository::setBoardLayout,
            ),
        content = content,
    )
}

@Composable
fun AgendaDisplayScope(
    page: AgendaDisplayPage,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAgendaDisplayPage provides page, content = content)
}

@Composable
fun BoardTaskDisplayScope(
    workspaceId: Int?,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalBoardTaskWorkspace provides workspaceId, content = content)
}
