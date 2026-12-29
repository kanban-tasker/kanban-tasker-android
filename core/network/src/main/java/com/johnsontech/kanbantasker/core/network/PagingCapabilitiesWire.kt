package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class PagingCapabilitiesWire(
    val version: Int,
    val defaultPageSize: Int,
    val maxPageSize: Int,
    val collections: List<String>,
)
