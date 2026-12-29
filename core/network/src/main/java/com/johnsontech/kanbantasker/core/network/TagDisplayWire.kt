package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class TagDisplayWire(
    val workspaceId: Int,
    val rawName: String,
    val tagId: Int?,
    val name: String,
    val colorHex: String?,
)
