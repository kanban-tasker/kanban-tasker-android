package com.johnsontech.kanbantasker.core.auth

import android.app.Activity
import android.content.Context
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.microsoft.identity.client.AuthenticationCallback
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.Prompt
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.SignInParameters
import com.microsoft.identity.client.exception.MsalException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class DefaultMicrosoftSignInClient
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val environment: EnvironmentConfig,
        private val diagnostics: AuthDiagnostics,
    ) : MicrosoftSignInClient {
        private val creationMutex = Mutex()
        private var application: ISingleAccountPublicClientApplication? = null

        override suspend fun acquireAccessToken(
            activity: Activity,
            selectAccount: Boolean,
        ): String {
            try {
                val app = application()
                if (selectAccount) clearAccountBeforeSelection(app)
                val prompt = if (selectAccount) Prompt.SELECT_ACCOUNT else Prompt.WHEN_REQUIRED
                val accessToken =
                    suspendCancellableCoroutine { continuation ->
                        app.signIn(
                            SignInParameters
                                .builder()
                                .withActivity(activity)
                                .withScopes(environment.entraScopes)
                                .withPrompt(prompt)
                                .withCallback(authenticationCallback(continuation))
                                .build(),
                        )
                    }
                clearCachedAccount(app)
                return accessToken
            } catch (error: CancellationException) {
                throw error
            } catch (error: MicrosoftSignInCanceledException) {
                throw error
            } catch (error: MsalException) {
                diagnostics.providerFailure("microsoft_sign_in", error)
                throw error
            } catch (error: IOException) {
                diagnostics.providerFailure("microsoft_sign_in", error)
                throw error
            } catch (error: JSONException) {
                diagnostics.providerFailure("microsoft_sign_in", error)
                throw error
            } catch (error: IllegalStateException) {
                diagnostics.providerFailure("microsoft_sign_in", error)
                throw error
            }
        }

        override suspend fun signOut() {
            val app = application ?: return
            try {
                clearCachedAccount(app)
            } catch (error: CancellationException) {
                throw error
            } catch (error: MsalException) {
                diagnostics.providerFailure("microsoft_sign_out", error)
                throw error
            }
        }

        private suspend fun clearAccountBeforeSelection(app: ISingleAccountPublicClientApplication) {
            try {
                clearCachedAccount(app)
            } catch (error: CancellationException) {
                throw error
            } catch (error: MsalException) {
                diagnostics.providerFailure("microsoft_account_reset", error)
            }
        }

        private fun authenticationCallback(continuation: CancellableContinuation<String>): AuthenticationCallback =
            object : AuthenticationCallback {
                override fun onSuccess(authenticationResult: IAuthenticationResult) {
                    if (continuation.isActive) continuation.resume(authenticationResult.accessToken)
                }

                override fun onError(exception: MsalException) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }

                override fun onCancel() {
                    if (continuation.isActive) continuation.resumeWithException(MicrosoftSignInCanceledException())
                }
            }

        private suspend fun clearCachedAccount(app: ISingleAccountPublicClientApplication) {
            suspendCancellableCoroutine { continuation ->
                app.signOut(
                    object : ISingleAccountPublicClientApplication.SignOutCallback {
                        override fun onSignOut() {
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onError(exception: MsalException) {
                            if (continuation.isActive) continuation.resumeWithException(exception)
                        }
                    },
                )
            }
        }

        private suspend fun application(): ISingleAccountPublicClientApplication =
            creationMutex.withLock {
                application?.let { return@withLock it }
                check(
                    environment.entraClientId.isNotBlank() &&
                        environment.entraRedirectUri.isNotBlank() &&
                        environment.entraScopes.isNotEmpty(),
                ) {
                    "Microsoft sign-in is not configured for ${environment.name}."
                }
                val created = createApplication(configurationFile())
                application = created
                created
            }

        private suspend fun createApplication(config: File): ISingleAccountPublicClientApplication =
            suspendCancellableCoroutine { continuation ->
                PublicClientApplication.createSingleAccountPublicClientApplication(
                    context,
                    config,
                    object : IPublicClientApplication.ISingleAccountApplicationCreatedListener {
                        override fun onCreated(application: ISingleAccountPublicClientApplication) {
                            if (continuation.isActive) continuation.resume(application)
                        }

                        override fun onError(exception: MsalException) {
                            if (continuation.isActive) continuation.resumeWithException(exception)
                        }
                    },
                )
            }

        private fun configurationFile(): File {
            val authority = MicrosoftSignInAuthority.from(environment)
            val config =
                JSONObject()
                    .put("client_id", environment.entraClientId)
                    .put("authorization_user_agent", "DEFAULT")
                    .put("redirect_uri", environment.entraRedirectUri)
                    .put("account_mode", "SINGLE")
                    .put("broker_redirect_uri_registered", true)
                    .put(
                        "authorities",
                        JSONArray().put(
                            JSONObject()
                                .put("type", "AAD")
                                .put(
                                    "audience",
                                    JSONObject()
                                        .put("type", authority.audienceType)
                                        .put("tenant_id", authority.tenantId),
                                ),
                        ),
                    )
            return File(context.noBackupFilesDir, "msal_${environment.name}.json").apply { writeText(config.toString()) }
        }
    }

class MicrosoftSignInCanceledException : RuntimeException("Microsoft sign-in was canceled.")
