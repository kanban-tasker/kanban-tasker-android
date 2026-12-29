package com.johnsontech.kanbantasker.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.GoogleAuthChallenge
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)

@HiltViewModel
class AuthViewModel
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AuthUiState())
        val state: StateFlow<AuthUiState> = mutableState.asStateFlow()

        fun exchangeMicrosoftToken(
            token: String,
            deviceName: String,
        ) = exchange {
            sessionRepository.exchangeMicrosoftToken(token, deviceName)
        }

        fun exchangeBrowserCode(
            code: String,
            deviceName: String,
        ) = exchange {
            sessionRepository.exchangeBrowserCode(code, deviceName)
        }

        suspend fun googleLoginChallenge(): Outcome<GoogleAuthChallenge> = sessionRepository.googleLoginChallenge()

        fun exchangeGoogleCredential(
            challengeHandle: String,
            idToken: String,
            deviceName: String,
        ) = exchange {
            sessionRepository.exchangeGoogleCredential(challengeHandle, idToken, deviceName)
        }

        fun clearError() {
            mutableState.value = mutableState.value.copy(error = null)
        }

        fun providerSignInStarted() {
            mutableState.value = AuthUiState(loading = true)
        }

        fun providerSignInCanceled() {
            mutableState.value = AuthUiState()
        }

        fun providerSignInFailed(message: String) {
            mutableState.value = AuthUiState(error = message)
        }

        fun browserSignInFailed(message: String) {
            viewModelScope.launch {
                // A cold callback can arrive before the session is known. Only the sign-in screen owns this error.
                val restored = sessionRepository.state.first { it !is SessionState.Restoring }
                if (restored is SessionState.SignedOut) providerSignInFailed(message)
            }
        }

        fun accountDeleted(message: String) {
            mutableState.value = AuthUiState(notice = message)
        }

        private fun exchange(block: suspend () -> Outcome<*>) {
            viewModelScope.launch {
                mutableState.value = AuthUiState(loading = true)
                mutableState.value =
                    when (val result = block()) {
                        is Outcome.Success -> AuthUiState()
                        is Outcome.Failure -> {
                            // A rejected browser return can belong to an already restored account.
                            val signedOut = sessionRepository.state.value is SessionState.SignedOut
                            AuthUiState(error = result.error.message.takeIf { signedOut })
                        }
                    }
            }
        }
    }
