package com.johnsontech.kanbantasker.core.model

data class WorkspaceCatalogQuery(
    val query: String = "",
    val archive: WorkspaceArchiveFilter = WorkspaceArchiveFilter.ALL,
    val cursor: String? = null,
    val anchorWorkspaceId: Int? = null,
    val beforeWorkspaceId: Int? = null,
)
