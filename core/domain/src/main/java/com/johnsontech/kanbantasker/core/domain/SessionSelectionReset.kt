package com.johnsontech.kanbantasker.core.domain

/** Drop session-scoped selection synchronously before publishing a replacement identity. */
fun interface SessionSelectionReset {
    fun reset()
}
