package com.johnsontech.kanbantasker.core.network

import retrofit2.http.GET
import retrofit2.http.Headers

interface AiAvailabilityApi {
    @GET("api/v1/ai/availability")
    @Headers("Cache-Control: no-store")
    suspend fun check(): AiAvailabilityDto
}
