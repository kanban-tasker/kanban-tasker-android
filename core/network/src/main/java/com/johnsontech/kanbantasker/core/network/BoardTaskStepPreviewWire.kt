package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class BoardTaskStepPreviewWire(
    val id: Int,
    val title: String,
    val isComplete: Boolean,
    val position: Int,
)
