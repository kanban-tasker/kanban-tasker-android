package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/** Anonymous and uncached: this path cannot refresh, invalidate or send an account session. */
fun createAiAvailabilityApi(environment: EnvironmentConfig): AiAvailabilityApi =
    Retrofit
        .Builder()
        .baseUrl(environment.apiBaseUrl)
        .client(
            OkHttpClient
                .Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build(),
        ).addConverterFactory(NetworkJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(AiAvailabilityApi::class.java)
