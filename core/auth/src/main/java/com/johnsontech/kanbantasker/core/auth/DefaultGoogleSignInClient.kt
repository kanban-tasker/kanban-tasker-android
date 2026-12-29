package com.johnsontech.kanbantasker.core.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultGoogleSignInClient
    @Inject
    constructor(
        @param:ApplicationContext context: Context,
        private val environment: EnvironmentConfig,
        private val diagnostics: AuthDiagnostics,
    ) : GoogleSignInClient {
        private val credentialManager = CredentialManager.create(context)

        override suspend fun acquireIdToken(
            activity: Activity,
            nonce: String,
        ): String {
            check(environment.googleSignInEnabled && environment.googleServerClientId.isNotBlank()) {
                "Google sign-in is not configured for ${environment.name}."
            }
            return try {
                requestCredential(activity, nonce)
            } catch (error: GetCredentialCancellationException) {
                throw GoogleSignInCanceledException(error)
            } catch (error: GetCredentialException) {
                diagnostics.providerFailure("google_sign_in", error)
                throw GoogleSignInUnavailableException("Google credential could not be retrieved.", error)
            } catch (error: GoogleIdTokenParsingException) {
                diagnostics.providerFailure("google_sign_in", error)
                throw GoogleSignInUnavailableException("Google returned an invalid identity credential.", error)
            }
        }

        override suspend fun clearCredentialState() {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        }

        private suspend fun requestCredential(
            activity: Activity,
            nonce: String,
        ): String {
            val option =
                GetSignInWithGoogleOption
                    .Builder(environment.googleServerClientId)
                    .setNonce(nonce)
                    .build()
            val result =
                credentialManager.getCredential(
                    context = activity,
                    request = GetCredentialRequest.Builder().addCredentialOption(option).build(),
                )
            val credential =
                result.credential as? CustomCredential
                    ?: throw GoogleSignInUnavailableException("Google did not return an ID credential.")
            if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                throw GoogleSignInUnavailableException("Google returned an unsupported credential type.")
            }
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
    }
