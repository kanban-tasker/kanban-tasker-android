package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

@Serializable
data class AuthSession(
    val accessToken: String,
    val accessTokenExpiresAt: InstantValue,
    val refreshToken: String,
    val refreshTokenExpiresAt: InstantValue,
    val user: AuthUser,
)

@Serializable
data class AuthUser(
    val id: Int,
    val displayName: String,
    val email: String,
    val billingEmail: String? = null,
    val billingDisplayName: String? = null,
    val billingEmailUpdatedAt: InstantValue? = null,
    val identities: List<UserIdentity> = emptyList(),
    val currentIdentityId: Int? = null,
)

@Serializable
data class IdentityReauthorizationGrant(
    val reauthorizationGrant: String,
    val expiresAt: InstantValue,
)

@Serializable
data class GoogleAuthChallenge(
    val handle: String,
    val nonce: String,
    val purpose: String,
    val expiresAt: InstantValue,
)

@Serializable
data class UserIdentity(
    val id: Int,
    val provider: String,
    val issuer: String,
    val subject: String,
    val tenantId: String? = null,
    val email: String? = null,
    val emailVerified: Boolean = false,
    val displayName: String? = null,
    val createdAt: InstantValue? = null,
    val lastUsedAt: InstantValue? = null,
)

data class IdentityLinkOutcome(
    val user: AuthUser,
    val result: IdentityLinkResult,
)

enum class IdentityLinkResult {
    LINKED,
    ALREADY_LINKED,
    UNKNOWN,
    ;

    companion object {
        fun fromWireValue(value: String?): IdentityLinkResult =
            when (value?.trim()?.lowercase()) {
                "linked" -> LINKED
                "already_linked" -> ALREADY_LINKED
                else -> UNKNOWN
            }
    }
}

sealed interface SessionState {
    data object Restoring : SessionState

    data object SignedOut : SessionState

    data class Authenticated(
        val user: AuthUser,
        val generation: Long = 0,
    ) : SessionState

    data class Locked(
        val user: AuthUser?,
        val reason: String,
        val signOutPending: Boolean = false,
    ) : SessionState
}

@Serializable
data class AccountDeletionSummary(
    val canDelete: Boolean,
    val confirmationText: String,
    val linkedIdentityCount: Int = 0,
    val connectedMicrosoftTodoCount: Int = 0,
    val workspaceCount: Int = 0,
    val soleMemberWorkspaceCount: Int = 0,
    val sharedWorkspaceCount: Int = 0,
    val boardCount: Int = 0,
    val taskCount: Int = 0,
    val listCount: Int = 0,
    val billingProvider: String? = null,
    val billingManagementMode: String? = null,
    val billingSubscriptionStatus: String? = null,
    val billingCanCancelSubscription: Boolean = false,
    val billingRequiresExternalSubscriptionManagement: Boolean = false,
    val externalSubscriptionManagementMessage: String? = null,
    val deletedData: List<String> = emptyList(),
    val retainedData: List<String> = emptyList(),
)

@Serializable
data class AccountDeletionResult(
    val deleted: Boolean,
    val message: String? = null,
    val warnings: List<String> = emptyList(),
    val warningCodes: List<String> = emptyList(),
)
