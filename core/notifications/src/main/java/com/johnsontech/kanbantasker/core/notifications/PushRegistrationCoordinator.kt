package com.johnsontech.kanbantasker.core.notifications

import android.content.Context
import android.os.Build
import com.google.firebase.messaging.FirebaseMessaging
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.NotificationsRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PushRegistrationCoordinator
    @Inject
    @Suppress("LongParameterList") // Include the environment in the same ownership check as account, session and access.
    constructor(
        @ApplicationContext private val context: Context,
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
        private val notificationsRepository: NotificationsRepository,
        private val registrationScheduler: PushRegistrationScheduler,
        notificationScope: NotificationCoroutineScope,
        private val environment: EnvironmentConfig,
    ) {
        private val applicationScope = notificationScope.value
        private val accessGate = PushRegistrationAccessGate(sessionRepository, accessRepository)
        private val preferences = context.getSharedPreferences("push_registration", Context.MODE_PRIVATE)

        @Volatile private var started = false
        private val installationId: String
            get() =
                preferences.getString(INSTALLATION_ID_KEY, null) ?: UUID.randomUUID().toString().also {
                    preferences.edit().putString(INSTALLATION_ID_KEY, it).apply()
                }

        @Synchronized
        fun start() {
            if (started) return
            NotificationPresenter.createChannels(context)
            started = true
            applicationScope.launch {
                var startupOwner: PushRegistrationAuthority? = null
                combine(sessionRepository.state, accessRepository.state, ::Pair).collectLatest { (session, access) ->
                    updateDisplayedReminders { reconcileDisplayedReminders() }
                    val owner = accessGate.capture()
                    if (session is SessionState.Authenticated && access is AccessState.Granted && owner != null) {
                        // Adding plan details to the same grant must not repeat registration.
                        if (owner != startupOwner || access.overview == null) registrationScheduler.enqueue()
                        startupOwner = owner.takeIf { access.overview == null }
                    } else {
                        startupOwner = null
                    }
                }
            }
        }

        private fun reconcileDisplayedReminders() {
            val session = sessionRepository.state.value as? SessionState.Authenticated
            val access = accessRepository.state.value
            val revalidating = access is AccessState.Unavailable || access is AccessState.Loading
            if (revalidating && session != null && accessGate.isActiveGeneration(session.generation)) {
                NotificationPresenter.redactForRevalidation(context, ReminderOwner(session.user.id, session.generation))
            } else {
                val owner = accessGate.capture()?.let { ReminderOwner(it.accountId, it.sessionGeneration) }
                NotificationPresenter.retainOwner(context, owner)
            }
        }

        fun scheduleRegistration() {
            if (accessGate.isActiveGeneration(sessionRepository.generation)) registrationScheduler.enqueue(tokenChanged = true)
        }

        fun onForeground() {
            // Application startup only starts this coordinator when Firebase is configured.
            if (started && accessGate.capture() != null) registrationScheduler.enqueue()
        }

        internal suspend fun register(token: String): PushRegistrationAttempt =
            if (token.isBlank()) PushRegistrationAttempt.NotEligible else registerToken { token }

        internal suspend fun registerCurrentToken(): PushRegistrationAttempt = registerFromWorker { firebaseToken().first() }

        internal suspend fun registerFromWorker(loadToken: suspend () -> String): PushRegistrationAttempt {
            // A Firebase token change can start the process without ever starting the activity.
            val generation = sessionRepository.generation
            return try {
                if (accessGate.canRegister(generation)) {
                    registerToken(generation, loadToken)
                } else {
                    accessGate.unavailableRegistration(generation)
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                accessGate.unavailableRegistration(generation)
            }
        }

        internal suspend fun registerToken(
            expectedGeneration: Long = sessionRepository.generation,
            loadToken: suspend () -> String,
        ): PushRegistrationAttempt {
            val authority = accessGate.capture()
            if (authority?.sessionGeneration != expectedGeneration) return accessGate.unavailableRegistration(expectedGeneration)
            return try {
                registrationBlocker(authority)?.let { return it }
                val token = loadToken()
                if (token.isBlank() || !accessGate.owns(authority)) return accessGate.unavailableRegistration(expectedGeneration)
                registerReadyToken(token, authority)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                // Genuine config/token/registration failures retain WorkManager's existing backoff.
                accessGate.unavailableRegistration(expectedGeneration)
            }
        }

        private suspend fun registrationBlocker(authority: PushRegistrationAuthority): PushRegistrationAttempt? {
            val result = notificationsRepository.config()
            if (!accessGate.owns(authority)) return accessGate.unavailableRegistration(authority.sessionGeneration)
            return when (result) {
                is Outcome.Failure -> PushRegistrationAttempt.RetryableFailure
                is Outcome.Success ->
                    when {
                        "fcm" !in result.value.providers -> PushRegistrationAttempt.NotEligible
                        !result.value.enabled -> PushRegistrationAttempt.RetryableFailure
                        else -> null
                    }
            }
        }

        private suspend fun registerReadyToken(
            token: String,
            authority: PushRegistrationAuthority,
        ): PushRegistrationAttempt {
            val deviceId = installationId
            if (!accessGate.owns(authority)) return accessGate.unavailableRegistration(authority.sessionGeneration)
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(120)
            val result = notificationsRepository.registerFcm(token, deviceId, deviceName, authority.owner(environment.name))
            return synchronized(preferences) {
                if (result is Outcome.Success && accessGate.owns(authority)) {
                    preferences.edit().putString(TOKEN_KEY, token).apply()
                    PushRegistrationAttempt.Succeeded
                } else {
                    // A transient loss of access can race a token rotation. Retry from scratch for the same live session.
                    accessGate.unavailableRegistration(authority.sessionGeneration)
                }
            }
        }

        suspend fun unregisterBeforeLogout(expectedGeneration: Long) {
            if (sessionRepository.generation != expectedGeneration) return
            val authority = accessGate.captureForUnregister()
            updateDisplayedReminders {
                if (sessionRepository.generation == expectedGeneration) NotificationPresenter.retainOwner(context, null)
            }
            if (sessionRepository.generation != expectedGeneration) return
            registrationScheduler.cancel()
            synchronized(preferences) {
                if (preferences.getString(TOKEN_KEY, null) == null || sessionRepository.generation != expectedGeneration) return
                preferences.edit().remove(TOKEN_KEY).apply()
            }
            if (authority?.sessionGeneration != expectedGeneration) return
            val deviceId = installationId
            if (accessGate.captureForUnregister() == authority) {
                notificationsRepository.unregisterFcm(deviceId, authority.owner(environment.name))
            }
        }

        private fun firebaseToken() =
            callbackFlow {
                FirebaseMessaging
                    .getInstance()
                    .token
                    .addOnSuccessListener {
                        trySend(it)
                        close()
                    }.addOnFailureListener { close(it) }
                awaitClose()
            }

        private companion object {
            const val TOKEN_KEY = "registered_fcm_token"
            const val INSTALLATION_ID_KEY = "installation_id"
        }
    }

// A transient NotificationManager failure must not terminate the observer or prevent unregistration.
private suspend fun updateDisplayedReminders(update: () -> Unit) {
    repeat(2) { attempt ->
        try {
            update()
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            if (attempt == 0) delay(NOTIFICATION_RETRY_MILLIS)
        }
    }
}

private const val NOTIFICATION_RETRY_MILLIS = 250L

internal enum class PushRegistrationAttempt {
    Succeeded,
    RetryableFailure,
    NotEligible,
}

internal data class PushRegistrationAuthority(
    val accountId: Int,
    val sessionGeneration: Long,
    val accessGeneration: Long,
) {
    fun owner(environment: String) = CollectionOwner(environment, accountId, sessionGeneration, accessGeneration)
}

internal class PushRegistrationAccessGate(
    private val sessionRepository: SessionRepository,
    private val accessRepository: AccessRepository,
) {
    private suspend fun restoreForRegistration(generation: Long) {
        when (val current = sessionRepository.state.value) {
            SessionState.Restoring -> sessionRepository.restore(generation)
            is SessionState.Locked -> if (!current.signOutPending) sessionRepository.refresh(generation)
            else -> Unit
        }
    }

    suspend fun canRegister(generation: Long): Boolean {
        if (!isActiveGeneration(generation)) return false
        restoreForRegistration(generation)
        val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
        if (session.generation != generation || !isActiveGeneration(generation)) return false
        when (accessRepository.state.value) {
            AccessState.Loading, is AccessState.Unavailable -> accessRepository.refreshForSession(session.user.id, generation)
            else -> Unit
        }
        return capture()?.sessionGeneration == generation
    }

    fun unavailableRegistration(generation: Long): PushRegistrationAttempt {
        val state = sessionRepository.state.value
        val ineligible =
            !isActiveGeneration(generation) ||
                state is SessionState.SignedOut ||
                (state is SessionState.Authenticated && state.generation != generation) ||
                (state is SessionState.Locked && state.signOutPending) ||
                accessRepository.state.value is AccessState.Denied
        return if (ineligible) PushRegistrationAttempt.NotEligible else PushRegistrationAttempt.RetryableFailure
    }

    fun isActiveGeneration(generation: Long): Boolean =
        sessionRepository.generation == generation && sessionRepository.retiringGeneration != generation

    fun capture(): PushRegistrationAuthority? = captureForUnregister()?.takeIf { isActiveGeneration(it.sessionGeneration) }

    // Only removing the existing endpoint may use the outgoing session during sign-out.
    fun captureForUnregister(): PushRegistrationAuthority? {
        val sessionGenerationBefore = sessionRepository.generation
        val accessGenerationBefore = accessRepository.generation
        val session = sessionRepository.state.value as? SessionState.Authenticated ?: return null
        // Sign-out retires a generation before disk cleanup can publish the signed-out state.
        if (session.generation != sessionGenerationBefore) return null
        if (accessRepository.state.value !is AccessState.Granted) return null
        val sessionGenerationAfter = sessionRepository.generation
        val accessGenerationAfter = accessRepository.generation
        return if (
            sessionGenerationBefore == sessionGenerationAfter &&
            accessGenerationBefore == accessGenerationAfter
        ) {
            PushRegistrationAuthority(session.user.id, sessionGenerationAfter, accessGenerationAfter)
        } else {
            null
        }
    }

    fun owns(authority: PushRegistrationAuthority): Boolean = capture() == authority
}
