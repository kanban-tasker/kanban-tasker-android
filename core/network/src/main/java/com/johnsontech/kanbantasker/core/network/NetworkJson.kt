package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.json.Json

val NetworkJson =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
        isLenient = false
        coerceInputValues = true
    }
