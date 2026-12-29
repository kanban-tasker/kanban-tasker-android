package com.johnsontech.kanbantasker.announcements

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.data.ApplicationScope
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.model.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

data class GlobalAnnouncementState(
    val announcements: List<AppAnnouncement> = emptyList(),
    val refreshing: Boolean = false,
    val error: AppError? = null,
) {
    val current: AppAnnouncement?
        get() = announcements.sortedWith(GlobalAnnouncementPolicy.order).firstOrNull()
}

@Singleton
class GlobalAnnouncementCoordinator
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
        private val accountRepository: AccountRepository,
        @param:ApplicationScope private val scope: CoroutineScope,
    ) {
        private val mutableState = MutableStateFlow(GlobalAnnouncementState())
        val state: StateFlow<GlobalAnnouncementState> = mutableState.asStateFlow()
        private var authority: AnnouncementAuthority? = null
        private var refreshJob: Job? = null
        private var periodicJob: Job? = null
        private val pendingDismissalIds = mutableSetOf<Long>()
        private var foreground = false
        private var lastRefreshMillis = 0L
        private var contentRevision = 0L

        init {
            observeAuthority()
        }

        fun onForeground() {
            foreground = true
            refreshIfDue(force = false)
            startPeriodicRefresh()
        }

        fun onBackground() {
            foreground = false
            periodicJob?.cancel()
            periodicJob = null
        }

        fun refresh() {
            refreshIfDue(force = true)
        }

        fun dismiss(announcementId: Long) {
            val currentAuthority = authority ?: return
            val announcement = mutableState.value.announcements.firstOrNull { it.id == announcementId } ?: return
            if (!announcement.dismissible) return
            invalidateRefreshForMutation()
            mutableState.value =
                mutableState.value.copy(
                    announcements = mutableState.value.announcements.filterNot { it.id == announcementId },
                    error = null,
                )
            pendingDismissalIds += announcementId
            scope.launch {
                when (val result = accountRepository.dismissAnnouncement(announcementId)) {
                    is Outcome.Success ->
                        if (currentAuthority == authority) {
                            pendingDismissalIds -= announcementId
                            mutableState.value =
                                mutableState.value.copy(
                                    announcements = mutableState.value.announcements.filterNot { it.id == announcementId },
                                )
                        }
                    is Outcome.Failure ->
                        if (currentAuthority == authority) {
                            pendingDismissalIds -= announcementId
                            mutableState.value =
                                mutableState.value.copy(
                                    announcements =
                                        (mutableState.value.announcements + announcement)
                                            .distinctBy(AppAnnouncement::id),
                                    error = result.error,
                                )
                        }
                }
            }
        }

        fun consumeError() {
            mutableState.value = mutableState.value.copy(error = null)
        }

        private fun observeAuthority() {
            scope.launch {
                combine(sessionRepository.state, accessRepository.state) { session, access ->
                    val user = (session as? SessionState.Authenticated)?.user
                    if (user != null && access is AccessState.Granted) {
                        AnnouncementAuthority(user.id, sessionRepository.generation)
                    } else {
                        null
                    }
                }.collect(::onAuthorityChanged)
            }
        }

        private fun onAuthorityChanged(next: AnnouncementAuthority?) {
            if (next == authority) return
            authority = next
            contentRevision += 1
            refreshJob?.cancel()
            refreshJob = null
            periodicJob?.cancel()
            periodicJob = null
            pendingDismissalIds.clear()
            lastRefreshMillis = 0L
            mutableState.value = GlobalAnnouncementState()
            if (next != null) {
                refreshIfDue(force = true)
                startPeriodicRefresh()
            }
        }

        private fun startPeriodicRefresh() {
            val currentAuthority = authority ?: return
            if (!foreground || periodicJob?.isActive == true) return
            periodicJob =
                scope.launch {
                    while (foreground && authority == currentAuthority) {
                        delay(REFRESH_INTERVAL_MILLIS)
                        refreshIfDue(force = false)
                    }
                }
        }

        private fun refreshIfDue(force: Boolean) {
            val currentAuthority = authority ?: return
            if (refreshJob?.isActive == true) return
            val now = System.currentTimeMillis()
            if (!force && now - lastRefreshMillis < REFRESH_INTERVAL_MILLIS) return
            val refreshRevision = contentRevision
            mutableState.value = mutableState.value.copy(refreshing = true, error = null)
            refreshJob =
                scope.launch {
                    applyRefreshResult(
                        currentAuthority,
                        refreshRevision,
                        accountRepository.announcements(),
                    )
                }
        }

        private fun applyRefreshResult(
            expectedAuthority: AnnouncementAuthority,
            expectedRevision: Long,
            result: Outcome<List<AppAnnouncement>>,
        ) {
            if (expectedAuthority != authority || expectedRevision != contentRevision) return
            mutableState.value =
                when (result) {
                    is Outcome.Success -> {
                        lastRefreshMillis = System.currentTimeMillis()
                        mutableState.value.copy(
                            announcements =
                                result.value
                                    .distinctBy(AppAnnouncement::id)
                                    .filterNot { it.id in pendingDismissalIds },
                            refreshing = false,
                        )
                    }
                    is Outcome.Failure ->
                        // Optional background discovery must not display a second
                        // outage above the current screen's own recovery state.
                        // Failed user-initiated dismissals still report feedback.
                        mutableState.value.copy(
                            refreshing = false,
                        )
                }
        }

        private fun invalidateRefreshForMutation() {
            contentRevision += 1
            refreshJob?.cancel()
            refreshJob = null
            mutableState.value = mutableState.value.copy(refreshing = false)
        }

        private data class AnnouncementAuthority(
            val accountId: Int,
            val sessionGeneration: Long,
        )

        private companion object {
            const val REFRESH_INTERVAL_MILLIS = 10 * 60 * 1000L
        }
    }

object GlobalAnnouncementPolicy {
    val order: Comparator<AppAnnouncement> =
        compareBy<AppAnnouncement> { severityRank(it.severity) }.thenByDescending { it.startsAt }

    fun safeActionUrl(value: String?): String? {
        val uri = runCatching { URI(value?.trim().orEmpty()) }.getOrNull() ?: return null
        return value?.trim()?.takeIf {
            uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
        }
    }

    private fun severityRank(value: String): Int =
        when (value.trim().lowercase()) {
            "critical" -> 0
            "warning" -> 1
            "info" -> 2
            else -> 3
        }
}
