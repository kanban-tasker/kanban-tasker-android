package com.johnsontech.kanbantasker.core.model

/** Discovery totals refer to the complete authorized catalog, never just loaded rows. */
data class WorkspaceCatalogPage(
    val page: CollectionPage<Workspace>,
    val activeCount: Int?,
    val archivedCount: Int?,
    val isAnchoredWindow: Boolean = false,
)

enum class WorkspaceArchiveFilter(
    val wireValue: String,
) {
    ACTIVE("active"),
    ARCHIVED("archived"),
    ALL("all"),
}
