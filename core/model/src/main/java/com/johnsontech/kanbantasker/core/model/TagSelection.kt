package com.johnsontech.kanbantasker.core.model

data class TagSelection(
    val collectionVersion: String,
    val items: List<SelectedTag>,
)

data class SelectedTag(
    val name: String,
    val selected: TaskTag?,
)
