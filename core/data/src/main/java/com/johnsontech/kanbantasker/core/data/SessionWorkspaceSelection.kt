package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.domain.SessionSelectionReset
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Shared by auth and workspace operations. Never depend on a UI collector seeing SignedOut. */
@Singleton
class SessionWorkspaceSelection
    @Inject
    constructor() : SessionSelectionReset {
        internal val selectedId = MutableStateFlow<Int?>(null)
        internal val generation = GenerationGuard()
        internal val lock = Any()

        override fun reset() {
            synchronized(lock) {
                generation.advance()
                selectedId.value = null
            }
        }
    }
