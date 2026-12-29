package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.serialization.Serializable

@Serializable
data class TagSelectionRequestWire(
    val tags: String,
)

@Serializable
data class TagSelectionWire(
    val collectionVersion: String,
    val items: List<SelectedTagWire>,
)

@Serializable
data class SelectedTagWire(
    val name: String,
    val selected: TaskTag?,
)
