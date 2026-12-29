package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.FeedbackDraft
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotSelection
import com.johnsontech.kanbantasker.core.model.FeedbackUploadProgress
import com.johnsontech.kanbantasker.core.model.IdentityLinkOutcome
import com.johnsontech.kanbantasker.core.model.IdentityLinkResult
import com.johnsontech.kanbantasker.core.model.IdentityReauthorizationGrant
import com.johnsontech.kanbantasker.core.model.UserFeedback
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.network.AccountDeletionRequest
import com.johnsontech.kanbantasker.core.network.BillingContactUpdateRequest
import com.johnsontech.kanbantasker.core.network.GoogleChallengeRequest
import com.johnsontech.kanbantasker.core.network.GoogleCredentialRequest
import com.johnsontech.kanbantasker.core.network.IdentityReauthorizationRequest
import com.johnsontech.kanbantasker.core.network.IdentityUnlinkRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.MicrosoftIdentityLinkRequest
import com.johnsontech.kanbantasker.core.network.ProviderConnectRequest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@Suppress("TooManyFunctions") // The repository is the single transport adapter for the cohesive account port.
class DefaultAccountRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
        private val feedback: FeedbackSubmissionCoordinator,
    ) : AccountRepository {
        override suspend fun currentUser(): Outcome<AuthUser> = support.call { api.authUser() }

        override suspend fun identities(): Outcome<List<UserIdentity>> = support.call { api.identities() }

        override suspend fun linkMicrosoft(accessToken: String): Outcome<IdentityLinkOutcome> =
            support.call {
                val response =
                    api.linkMicrosoft(
                        MicrosoftIdentityLinkRequest(accessToken, clientKind = "android", deviceName = "Android"),
                    )
                IdentityLinkOutcome(response.user, IdentityLinkResult.fromWireValue(response.result))
            }

        override suspend fun googleLinkChallenge() =
            support.call {
                api.googleLinkChallenge(GoogleChallengeRequest(purpose = "link", clientKind = "android"))
            }

        override suspend fun linkGoogle(
            challengeHandle: String,
            idToken: String,
        ): Outcome<IdentityLinkOutcome> =
            support.call {
                val response =
                    api.linkGoogle(
                        GoogleCredentialRequest(
                            challengeHandle = challengeHandle,
                            idToken = idToken,
                            clientKind = "android",
                            deviceName = "Android",
                        ),
                    )
                IdentityLinkOutcome(response.user, IdentityLinkResult.fromWireValue(response.result))
            }

        override suspend fun appleLinkUrl(returnUrl: String): Outcome<String> =
            support.call {
                api.linkApple(ProviderConnectRequest(returnUrl, clientKind = "android")).authorizeUrl
            }

        override suspend fun appleDeletionReauthorizationUrl(returnUrl: String): Outcome<String> =
            support.call(requireAccess = false) {
                api.appleDeletionReauthorization(ProviderConnectRequest(returnUrl, clientKind = "android")).authorizeUrl
            }

        override suspend fun reauthorizeIdentityUnlinkWithMicrosoft(
            identityId: Int,
            accessToken: String,
        ): Outcome<IdentityReauthorizationGrant> =
            support.call {
                api.reauthorizeIdentityUnlinkWithMicrosoft(
                    identityId,
                    IdentityReauthorizationRequest(accessToken, clientKind = "android", deviceName = "Android"),
                )
            }

        override suspend fun googleIdentityUnlinkReauthorizationChallenge(identityId: Int) =
            support.call {
                api.googleIdentityUnlinkReauthorizationChallenge(
                    identityId,
                    GoogleChallengeRequest(
                        purpose = "identity_reauthorization",
                        clientKind = "android",
                        targetIdentityId = identityId,
                    ),
                )
            }

        override suspend fun reauthorizeIdentityUnlinkWithGoogle(
            identityId: Int,
            challengeHandle: String,
            idToken: String,
        ): Outcome<IdentityReauthorizationGrant> =
            support.call {
                api.reauthorizeIdentityUnlinkWithGoogle(
                    identityId,
                    GoogleCredentialRequest(
                        challengeHandle = challengeHandle,
                        idToken = idToken,
                        clientKind = "android",
                        deviceName = "Android",
                    ),
                )
            }

        override suspend fun appleIdentityUnlinkReauthorizationUrl(
            identityId: Int,
            returnUrl: String,
        ): Outcome<String> =
            support.call {
                val response =
                    api.startIdentityUnlinkWithApple(
                        identityId,
                        ProviderConnectRequest(returnUrl, clientKind = "android"),
                    )
                response.authorizeUrl
            }

        override suspend fun unlinkIdentity(
            identityId: Int,
            reauthorizationGrant: String,
        ): Outcome<AuthSession> =
            support.call {
                api.unlinkIdentity(
                    identityId,
                    IdentityUnlinkRequest(reauthorizationGrant, clientKind = "android", deviceName = "Android"),
                )
            }

        override suspend fun updateBillingContact(email: String): Outcome<AuthUser> =
            support.call {
                api.updateBillingContact(BillingContactUpdateRequest(email))
            }

        override suspend fun deletionSummary(): Outcome<AccountDeletionSummary> =
            support.call {
                api.accountDeletionSummary()
            }

        override suspend fun deleteAccount(
            confirmation: String,
            appleReauthorizationGrant: String?,
        ): Outcome<AccountDeletionResult> =
            support.call { api.deleteAccount(AccountDeletionRequest(confirmation, appleReauthorizationGrant)) }

        override suspend fun announcements(): Outcome<List<AppAnnouncement>> = support.call { api.announcements() }

        override suspend fun dismissAnnouncement(id: Long): Outcome<Unit> = support.call { api.dismissAnnouncement(id) }

        override suspend fun feedbackConfig(): Outcome<FeedbackScreenshotConfig> =
            support.call {
                feedback.config()
            }

        override suspend fun submitFeedback(
            draft: FeedbackDraft,
            screenshots: List<FeedbackScreenshotSelection>,
            onUploadProgress: (FeedbackUploadProgress) -> Unit,
        ): Outcome<UserFeedback> =
            support.call {
                feedback.submit(draft, screenshots, onUploadProgress)
            }
    }
