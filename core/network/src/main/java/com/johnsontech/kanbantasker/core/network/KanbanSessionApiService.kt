package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.GoogleAuthChallenge
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST

private const val ANDROID_PLATFORM = "X-Kanban-Platform: android"

/**
 * Session bootstrap and refresh calls use an independent HTTP dispatcher.
 * This prevents authenticated 401 bursts from occupying every dispatcher slot
 * while the authenticator waits for the refresh request that would release them.
 */
interface KanbanSessionApiService {
    @Headers(ANDROID_PLATFORM)
    @POST("api/v1/auth/microsoft/exchange")
    suspend fun exchangeMicrosoft(
        @Header("Authorization") providerBearer: String,
        @Body request: AuthSessionRequest,
    ): AuthSession

    @Headers(ANDROID_PLATFORM)
    @POST("api/v1/auth/google/challenge")
    suspend fun googleLoginChallenge(
        @Body request: GoogleChallengeRequest,
    ): GoogleAuthChallenge

    @Headers(ANDROID_PLATFORM)
    @POST("api/v1/auth/google/exchange")
    suspend fun exchangeGoogle(
        @Body request: GoogleCredentialRequest,
    ): AuthSession

    @Headers(ANDROID_PLATFORM)
    @POST("api/v1/auth/session/exchange-code")
    suspend fun exchangeSessionCode(
        @Body request: SessionCodeExchangeRequest,
    ): AuthSession

    @Headers(ANDROID_PLATFORM)
    @POST("api/v1/auth/session/refresh")
    suspend fun refreshSession(
        @Body request: AuthRefreshRequest,
    ): AuthSession

    @POST("api/v1/auth/session/logout")
    suspend fun logout(
        @Body request: AuthLogoutRequest,
    ): Response<Unit>
}
