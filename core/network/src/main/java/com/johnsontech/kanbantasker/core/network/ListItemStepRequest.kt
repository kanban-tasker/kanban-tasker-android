package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class ListItemStepRequest(
    val direction: Int,
    val collectionVersion: String,
)
