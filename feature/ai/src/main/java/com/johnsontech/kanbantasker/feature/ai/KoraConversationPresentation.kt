package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.Workspace

enum class KoraQuotePurpose {
    Estimate,
    SendAuthorization,
}

data class KoraWorkspaceSummary(
    val id: Int,
    val name: String,
    val boardCount: Int,
    val listCount: Int,
)

internal fun Workspace.toKoraWorkspaceSummary(): KoraWorkspaceSummary =
    KoraWorkspaceSummary(
        id = id,
        name = name,
        boardCount = boardCount,
        listCount = listCount,
    )
