package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

/** Read-only tag resolution, retained only with its owning entity/window. */
@Serializable
data class TagDisplay(
    val workspaceId: Int,
    val rawName: String,
    val tagId: Int?,
    val name: String,
    val colorHex: String?,
)
