package com.johnsontech.kanbantasker.core.model

data class CollectionOwner(
    val environment: String,
    val accountId: Int,
    val sessionGeneration: Long,
    val accessGeneration: Long,
)
