package com.johnsontech.kanbantasker.feature.boards

/** A pending load or mixed revision is displayable, but cannot become a mutation baseline. */
internal object BoardReadCoherence {
    fun version(read: BoardReadState): String? {
        if (!metadataReady(read)) return null
        val headers = read.headers
        if (!headers.loaded || headers.loading || headers.error != null) return null
        val version = headers.collectionVersion ?: return null
        return version.takeIf {
            read.tasks.columns.values.all { entry ->
                matches(entry.window, version)
            }
        }
    }

    private fun metadataReady(read: BoardReadState): Boolean = read.board != null && !read.loading && read.error == null

    private fun matches(
        window: BoardTaskWindowState,
        version: String,
    ): Boolean = window.loaded && !window.loading && window.error == null && window.collectionVersion == version
}
