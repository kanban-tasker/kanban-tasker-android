package com.johnsontech.kanbantasker.feature.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.ui.InlineChecklistAction
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Owns visible agenda previews independently of task-editor drafts. */
@HiltViewModel
class InlineChecklistViewModel
    @Inject
    constructor(
        checklist: TaskChecklistRepository,
        authority: TaskEditorRepository,
        mutations: TaskMutationSignals,
    ) : ViewModel() {
        private val previews = InlineChecklistController(checklist, authority.collectionOwner, mutations, viewModelScope)
        val state = previews.state

        fun dispatch(action: InlineChecklistAction) = previews.dispatch(action)

        fun refreshVisible() = previews.refreshVisible()
    }
