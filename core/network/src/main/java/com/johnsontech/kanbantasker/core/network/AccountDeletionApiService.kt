package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

interface AccountDeletionApiService {
    @GET("api/v1/account/deletion/capabilities")
    suspend fun deletionCapabilities(): Response<AccountDeletionCapabilitiesWire>

    @GET("api/v1/account/deletion/operations/current")
    suspend fun currentDeletion(): Response<AccountDeletionOperationWire>

    @POST("api/v1/account/deletion/operations")
    suspend fun beginDeletion(
        @Body request: AccountDeletionRequest,
        @Header("Authorization") initiatingAuthorization: String? = null,
    ): AccountDeletionOperationWire

    @POST("api/v1/account/deletion/operations/status")
    suspend fun deletionStatus(
        @Body request: AccountDeletionStatusRequest,
    ): AccountDeletionOperationWire

    @POST("api/v1/account/deletion/operations/reauthorize")
    suspend fun resumeDeletion(
        @Body request: AccountDeletionResumeRequest,
        @Header("Authorization") initiatingAuthorization: String? = null,
    ): AccountDeletionOperationWire

    @POST("api/v1/account/deletion/operations/acknowledge")
    suspend fun acknowledgeDeletion(
        @Body request: AccountDeletionStatusRequest,
        @Header("Authorization") initiatingAuthorization: String? = null,
    ): AccountDeletionOperationWire
}

@Serializable
data class AccountDeletionCapabilitiesWire(
    val version: Int,
    val durableDeletion: Boolean,
)

@Serializable
data class AccountDeletionOperationWire(
    val operationId: String,
    val state: String,
    val deleted: Boolean,
    val failureCode: String? = null,
    val retryAfterSeconds: Int,
    val statusReceipt: String?,
    val warnings: List<String> = emptyList(),
    val warningCodes: List<String> = emptyList(),
)

@Serializable
data class AccountDeletionStatusRequest(
    val statusReceipt: String,
)

@Serializable
data class AccountDeletionResumeRequest(
    val appleReauthorizationGrant: String,
)
