package com.johnsontech.kanbantasker.feature.billing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.billing.PlayBillingManager
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseDeferralReason
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseEvent
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseRecoveryResult
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.PlayProductType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

data class BillingUiState(
    val regionalAvailability: AiAvailability? = null,
    val overview: BillingOverview? = null,
    val playState: PlayStoreState = PlayStoreState.Connecting,
    val offers: List<PlayStoreOffer> = emptyList(),
    val playOwnedProductIds: Set<String> = emptySet(),
    val playUnverifiedSubscriptionProductIds: Set<String> = emptySet(),
    val playOwnershipSyncPendingIds: Set<String> = emptySet(),
    val playFinalizingConsumableProductIds: Set<String> = emptySet(),
    val playAuthorizationBlockedProductIds: Set<String> = emptySet(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val purchaseProgress: BillingPurchaseProgress? = null,
    val message: String? = null,
    val managementUrl: String? = null,
    val managementOpening: Boolean = false,
    val managementError: String? = null,
    val playVerificationRetryAt: Map<String, Instant> = emptyMap(),
)

data class BillingPurchaseProgress(
    val productId: String,
    val productType: PlayProductType,
    val stage: BillingPurchaseStage,
)

enum class BillingPurchaseStage {
    COMPLETING_WITH_PLAY,
    PENDING_PAYMENT,
    CONFIRMING_ACCESS,
}

@HiltViewModel
class BillingViewModel
    @Inject
    constructor(
        private val repository: BillingRepository,
        private val playBilling: PlayBillingManager,
        private val environment: EnvironmentConfig,
        private val availability: AiAvailabilityRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(BillingUiState())
        val region = BillingRegionalAvailability(availability, viewModelScope, mutableState)
        val state: StateFlow<BillingUiState> = mutableState.asStateFlow()
        private val portalLauncher = BillingPortalLauncher(repository, environment.billingPortalReturnUrl, viewModelScope, mutableState)
        private var refreshJob: Job? = null
        private var needsOverviewOnFirstEntry = false
        private val waitingForFirstVisit get() = !isBillingVisible && !hasBeenVisible

        // A connected client does not establish purchase ownership after a failed query.
        private var recoveryUnavailable: PlayStoreState.Unavailable? = null
        private val effectivePlayState: PlayStoreState
            get() =
                when (val state = playBilling.state.value) {
                    PlayStoreState.Ready -> recoveryUnavailable ?: state
                    else -> state
                }
        private var confirmationRetryJob: Job? = null
        private var purchaseConfirmationPending = false
        private var subscriptionConfirmationAttempts = 0
        private val deliveredProductIds = mutableSetOf<String>()
        private val deferredDeliveryProductIds = mutableSetOf<String>()
        private val blockedDeliveryMessages = mutableMapOf<String, String>()
        private val deliveryTracking =
            BillingDeliveryTracking(deliveredProductIds, deferredDeliveryProductIds, blockedDeliveryMessages)
        private val observeOverview: (BillingOverview) -> Unit = { overview ->
            val currentOverview = mutableState.value.overview
            if (!environment.playBillingEnabled) {
                mutableState.value = mutableState.value.copy(overview = overview, loading = false, message = null)
            } else if (recoveryUnavailable != null && overview.requiresGooglePlayPeriodSynchronization()) {
                // The server validated the plan and storage. An unsettled period cannot establish the credit balance.
                mutableState.value = mutableState.value.copy(overview = overview.copy(aiCredits = null), loading = false)
            } else if (BillingSubscriptionTransitionPolicy.requiresPlayReconciliation(currentOverview, overview)) {
                if (refreshJob?.isActive != true) startRefresh(subscriptionReconciliation = true)
            } else {
                val observed = BillingObservedOverviewPolicy.apply(mutableState.value, overview)
                if (
                    mutableState.value.purchaseProgress?.productType == PlayProductType.SUBSCRIPTION &&
                    observed.purchaseProgress == null
                ) {
                    subscriptionConfirmationAttempts = 0
                }
                mutableState.value = observed
            }
        }
        private val visibleOverviewRefresher =
            VisibleBillingOverviewRefresher(
                scope = viewModelScope,
                isIdle = { refreshJob?.isActive != true && mutableState.value.purchaseProgress == null },
                refresh = repository::refresh,
                onOverview = observeOverview,
            )
        private val completedConsumableReconciler =
            CompletedConsumableReconciler(
                scope = viewModelScope,
                isFinalizing = { mutableState.value.playFinalizingConsumableProductIds.isNotEmpty() },
                recover = {
                    if (playBilling.state.value !is PlayStoreState.Ready) {
                        playBilling.connect()
                    }
                    playBilling.recoverPurchases(reconcileAcknowledgedSubscriptions = false)
                },
                onRecovery = { recovery ->
                    recovery.authorizationBlockedProductIds.forEach { productId ->
                        blockedDeliveryMessages.putIfAbsent(
                            productId,
                            "This test purchase requires authorization for this Kanban account. " +
                                "After authorization is corrected, refresh billing to retry delivery. Do not purchase again.",
                        )
                    }
                    mutableState.value =
                        BillingPlayOwnershipPolicy.completedConsumableRecovery(
                            current = mutableState.value,
                            purchaseRecovery = recovery,
                            authorizationBlockedProductIds = blockedDeliveryMessages.keys,
                            authorizationBlockedMessage = blockedDeliveryMessages.blockedDeliveryMessage(),
                            oneTimeProductIds =
                                playBilling.offers.value
                                    .filter { it.productType == PlayProductType.ONE_TIME }
                                    .mapTo(mutableSetOf(), PlayStoreOffer::productId),
                        )
                },
            )
        private val deliveryRetryScheduler =
            BillingDeliveryRetryScheduler(
                scope = viewModelScope,
                isCurrent = deferredDeliveryProductIds::contains,
                retry = {
                    if (playBilling.state.value !is PlayStoreState.Ready) {
                        playBilling.connect()
                    }
                    val recovery =
                        playBilling.recoverPurchases(
                            reconcileAcknowledgedSubscriptions = false,
                            refreshOverview = true,
                        )
                    mutableState.value = BillingPlayOwnershipPolicy.recovery(mutableState.value, recovery)
                    if (!recovery.available && mutableState.value.message.isNullOrBlank()) {
                        mutableState.value =
                            mutableState.value.copy(
                                message =
                                    recovery.unavailableMessage
                                        ?: "Purchase delivery will retry when Google Play is available.",
                            )
                    }
                },
            )
        private val pendingPurchaseReconciler =
            PendingPurchaseReconciler(
                scope = viewModelScope,
                isPending = { mutableState.value.purchaseProgress?.stage == BillingPurchaseStage.PENDING_PAYMENT },
                recover = {
                    if (playBilling.state.value !is PlayStoreState.Ready) {
                        playBilling.connect()
                    }
                    playBilling.recoverPurchases(reconcileAcknowledgedSubscriptions = false)
                },
                onRecovery = { recovery ->
                    val progress = mutableState.value.purchaseProgress
                    if (progress != null && PendingPurchaseReconciliationPolicy.shouldClear(progress, recovery)) {
                        finishPurchase("Payment was declined or canceled. No credits were added.")
                    }
                },
            )

        init {
            region.refresh()
            viewModelScope.launch {
                repository.overview.collect { overview ->
                    if (overview != null) {
                        if (!visibleOverviewRefresher.isRefreshInFlight) observeOverview(overview)
                    } else {
                        mutableState.value = mutableState.value.copy(overview = null, loading = true)
                    }
                }
            }
            viewModelScope.launch {
                playBilling.state.collect { mutableState.value = mutableState.value.copy(playState = effectivePlayState) }
            }
            viewModelScope.launch { playBilling.offers.collect { mutableState.value = mutableState.value.copy(offers = it) } }
            viewModelScope.launch {
                playBilling.events.collect { event ->
                    handlePurchaseEvent(event)
                }
            }
            startRefresh(subscriptionReconciliation = true, startup = true)
        }

        fun refresh() {
            region.refresh()
            if (refreshJob?.isActive == true) return
            if (mutableState.value.purchaseProgress == null) {
                subscriptionConfirmationAttempts = 0
            }
            startRefresh(subscriptionReconciliation = true, manualRefresh = true)
        }

        private var hasBeenVisible = false
        private var isBillingVisible = false

        fun setBillingVisible(visible: Boolean) {
            if (isBillingVisible == visible) return
            isBillingVisible = visible
            pendingPurchaseReconciler.setVisible(visible)
            visibleOverviewRefresher.setVisible(visible)
            // An unrelated access refresh can supply a balance without reconciling Play.
            if (visible && (hasBeenVisible || needsOverviewOnFirstEntry)) startRefresh(subscriptionReconciliation = true)
            if (visible) hasBeenVisible = true
        }

        fun beginPurchase(productId: String): Boolean {
            if (mutableState.value.purchaseProgress != null) return false
            val offer = mutableState.value.offers.firstOrNull { it.productId == productId } ?: return false
            if (!canPurchase(offer)) return false
            deliveredProductIds -= productId
            deferredDeliveryProductIds -= productId
            blockedDeliveryMessages -= productId
            confirmationRetryJob?.cancel()
            confirmationRetryJob = null
            subscriptionConfirmationAttempts = 0
            mutableState.value =
                mutableState.value.copy(
                    purchaseProgress =
                        BillingPurchaseProgress(
                            productId = offer.productId,
                            productType = offer.productType,
                            stage = BillingPurchaseStage.COMPLETING_WITH_PLAY,
                        ),
                    message = null,
                )
            return true
        }

        private fun handlePurchaseEvent(event: PlayPurchaseEvent) {
            when (event) {
                is PlayPurchaseEvent.Pending -> {
                    mutableState.value =
                        mutableState.value.withPendingPurchase(event.productId, playBilling.offers.value, deliveredProductIds)
                    pendingPurchaseReconciler.purchasePending()
                }
                is PlayPurchaseEvent.Delivered -> {
                    pendingPurchaseReconciler.purchaseFinished()
                    deliveryRetryScheduler.clear(event.productId)
                    deliveryTracking.recordDelivered(event.productId)
                    val delivery =
                        BillingPlayOwnershipPolicy.delivered(mutableState.value, event.productId, playBilling.offers.value)
                    mutableState.value = delivery.state
                    completedConsumableReconciler.purchaseDelivered(delivery.requiresConsumableFinalization)
                    startRefresh(subscriptionReconciliation = false, purchaseConfirmation = true)
                }
                is PlayPurchaseEvent.DeliveryDeferred -> {
                    // Explicit retry failures must retain the durable block without scheduling automatic retries.
                    if (event.productId in blockedDeliveryMessages) return
                    deferredDeliveryProductIds += event.productId
                    val updated =
                        BillingDeferredDeliveryPolicy.begin(
                            current = mutableState.value,
                            productId = event.productId,
                            offers = playBilling.offers.value,
                        )
                    mutableState.value = updated
                    deliveryRetryScheduler.schedule(
                        productId = event.productId,
                        productType = updated.productTypeFor(event.productId, playBilling.offers.value),
                        reason = event.reason,
                    )
                }
                is PlayPurchaseEvent.TestPurchaseAuthorizationRequired -> {
                    pendingPurchaseReconciler.purchaseFinished()
                    deliveryRetryScheduler.clear(event.productId)
                    deferredDeliveryProductIds -= event.productId
                    blockedDeliveryMessages[event.productId] = event.message
                    confirmationRetryJob?.cancel()
                    confirmationRetryJob = null
                    purchaseConfirmationPending = false
                    subscriptionConfirmationAttempts = 0
                    mutableState.value = BillingPlayOwnershipPolicy.authorizationBlocked(mutableState.value, event)
                }
                is PlayPurchaseEvent.SubscriptionInactive -> finishPurchase(message = null, inactiveSubscriptionProductId = event.productId)
                is PlayPurchaseEvent.OwnedSubscriptionNeedsSync -> {
                    mutableState.value = BillingPlayOwnershipPolicy.owned(mutableState.value, event.productId)
                    startRefresh(subscriptionReconciliation = true, purchaseConfirmation = true)
                }
                else -> finishPurchase(event.terminalMessage(), terminalProductId = event.terminalProductId())
            }
        }

        private fun finishPurchase(
            message: String?,
            inactiveSubscriptionProductId: String? = null,
            terminalProductId: String? = null,
        ) {
            pendingPurchaseReconciler.purchaseFinished()
            val completedProductId = terminalProductId ?: inactiveSubscriptionProductId
            deliveryRetryScheduler.clear(completedProductId)
            if (completedProductId == null) {
                deferredDeliveryProductIds.clear()
            } else {
                deferredDeliveryProductIds -= completedProductId
                blockedDeliveryMessages -= completedProductId
            }
            if (completedProductId != null) {
                confirmationRetryJob?.cancel()
                confirmationRetryJob = null
                purchaseConfirmationPending = false
                subscriptionConfirmationAttempts = 0
            }
            val completedProductIds = setOfNotNull(inactiveSubscriptionProductId, terminalProductId)
            mutableState.value =
                mutableState.value.copy(
                    refreshing = if (terminalProductId != null) false else mutableState.value.refreshing,
                    playOwnedProductIds = mutableState.value.playOwnedProductIds - completedProductIds,
                    playUnverifiedSubscriptionProductIds =
                        mutableState.value.playUnverifiedSubscriptionProductIds - completedProductIds,
                    playVerificationRetryAt = mutableState.value.playVerificationRetryAt - completedProductIds,
                    playOwnershipSyncPendingIds =
                        mutableState.value.playOwnershipSyncPendingIds - completedProductIds,
                    playFinalizingConsumableProductIds = mutableState.value.playFinalizingConsumableProductIds - completedProductIds,
                    playAuthorizationBlockedProductIds = mutableState.value.playAuthorizationBlockedProductIds - completedProductIds,
                    purchaseProgress =
                        if (completedProductId == null) {
                            null
                        } else {
                            mutableState.value.purchaseProgress?.takeUnless { it.productId == completedProductId }
                        },
                    message = message,
                )
        }

        private fun startRefresh(
            subscriptionReconciliation: Boolean,
            purchaseConfirmation: Boolean = false,
            manualRefresh: Boolean = false,
            startup: Boolean = false,
        ) {
            if (refreshJob?.isActive == true) {
                purchaseConfirmationPending = purchaseConfirmationPending || purchaseConfirmation
                return
            }
            refreshJob =
                viewModelScope.launch {
                    try {
                        prepareRefresh(subscriptionReconciliation)
                        if (!environment.playBillingEnabled) {
                            refreshServerPlan()
                            return@launch
                        }
                        playBilling.connect(refreshOffers = manualRefresh)
                        val result = refreshAuthoritatively(subscriptionReconciliation, manualRefresh, startup)
                        if (result != null) applyRefreshResult(result, subscriptionReconciliation, purchaseConfirmation)
                    } finally {
                        refreshJob = null
                        if (purchaseConfirmationPending) {
                            purchaseConfirmationPending = false
                            val state = mutableState.value
                            val subscriptionReady =
                                state.overview?.isReadyGooglePlayPersonalOverview() == true &&
                                    PERSONAL_SUBSCRIPTION_PRODUCT_ID in state.playOwnedProductIds
                            val needsFollowUp =
                                state.purchaseProgress != null ||
                                    (PERSONAL_SUBSCRIPTION_PRODUCT_ID in state.playOwnedProductIds && !subscriptionReady)
                            if (needsFollowUp) {
                                startRefresh(subscriptionReconciliation = false, purchaseConfirmation = true)
                            }
                        }
                    }
                }
        }

        // A server-only installation has no Play ownership to recover. In particular, a
        // cached overview must not turn a manual refresh into a disconnected-store error.
        private suspend fun refreshServerPlan() {
            val result = repository.refresh()
            val current = mutableState.value
            mutableState.value =
                current.copy(
                    overview = repository.overview.value,
                    loading = false,
                    refreshing = false,
                    message = (result as? Outcome.Failure)?.error?.message,
                )
        }

        private fun prepareRefresh(subscriptionReconciliation: Boolean) {
            val current = mutableState.value
            val hasOverview = current.overview != null
            mutableState.value =
                current.copy(
                    loading = !hasOverview,
                    refreshing = hasOverview,
                    message =
                        blockedDeliveryMessages.blockedDeliveryMessage() ?: if (
                            current.purchaseProgress == null &&
                            subscriptionReconciliation &&
                            current.playOwnershipSyncPendingIds.isNotEmpty()
                        ) {
                            PLAY_SUBSCRIPTION_CONFIRMATION_MESSAGE
                        } else if (
                            current.purchaseProgress?.stage == BillingPurchaseStage.PENDING_PAYMENT
                        ) {
                            current.message
                        } else {
                            current.message.takeIf { current.purchaseProgress == null }
                        },
                )
        }

        private suspend fun refreshAuthoritatively(
            subscriptionReconciliation: Boolean,
            retryTestAuthorization: Boolean,
            startup: Boolean,
        ): RefreshOutcome? {
            val retainedOverview = mutableState.value.overview
            var purchaseRecovery: PlayPurchaseRecoveryResult? = null
            if (subscriptionReconciliation) {
                val recovery =
                    playBilling.recoverPurchases(
                        reconcileAcknowledgedSubscriptions =
                            shouldReconcileAcknowledgedSubscriptions(mutableState.value.purchaseProgress),
                        retryTestAuthorization = retryTestAuthorization,
                    )
                purchaseRecovery = recovery
                recoveryUnavailable = recovery.unavailableMessage?.let(PlayStoreState::Unavailable)
                mutableState.value = BillingPlayOwnershipPolicy.recovery(mutableState.value.copy(playState = effectivePlayState), recovery)
                if (mutableState.value.canDeferOverview(startup, waitingForFirstVisit, recovery, purchaseConfirmationPending)) {
                    needsOverviewOnFirstEntry = true
                    return null
                }
                if (!recovery.available) {
                    // A workspace-only grant contains no status to display when Play is offline.
                    // Keep the Play failure visible, but still load the server's plan and credits.
                    repository.refreshWithoutPlay(retainedOverview, observeOverview)
                    return RefreshOutcome(
                        Outcome.Failure(
                            com.johnsontech.kanbantasker.core.common.AppError
                                .Network(recovery.unavailableMessage.orEmpty()),
                        ),
                        confirmationTriggered = true,
                        purchaseRecovery = recovery,
                    )
                }
            }
            val firstResult = repository.refresh()
            val shouldConfirm =
                !subscriptionReconciliation &&
                    firstResult is Outcome.Success &&
                    BillingSubscriptionTransitionPolicy.requiresPlayReconciliation(retainedOverview, firstResult.value)
            if (!shouldConfirm) {
                return RefreshOutcome(
                    result = firstResult,
                    confirmationTriggered = false,
                    purchaseRecovery = purchaseRecovery,
                )
            }

            if (mutableState.value.purchaseProgress == null) {
                mutableState.value = mutableState.value.copy(message = PLAY_SUBSCRIPTION_CONFIRMATION_MESSAGE)
            }
            val recovery =
                playBilling.recoverPurchases(
                    reconcileAcknowledgedSubscriptions =
                        shouldReconcileAcknowledgedSubscriptions(mutableState.value.purchaseProgress),
                )
            purchaseRecovery = recovery
            if (recovery.available) {
                mutableState.value = BillingPlayOwnershipPolicy.recovery(mutableState.value, recovery)
            }
            return RefreshOutcome(
                result = repository.refresh(),
                confirmationTriggered = true,
                purchaseRecovery = purchaseRecovery,
            )
        }

        private fun applyRefreshResult(
            refresh: RefreshOutcome,
            subscriptionReconciliation: Boolean,
            purchaseConfirmation: Boolean,
        ) {
            needsOverviewOnFirstEntry = refresh.result is Outcome.Failure && refresh.purchaseRecovery?.available != false
            mutableState.value =
                when (val result = refresh.result) {
                    is Outcome.Success ->
                        applySuccessfulRefresh(
                            overview = result.value,
                            subscriptionReconciliation = subscriptionReconciliation,
                            purchaseConfirmation = purchaseConfirmation,
                            confirmationTriggered = refresh.confirmationTriggered,
                            purchaseRecovery = refresh.purchaseRecovery,
                        )
                    is Outcome.Failure ->
                        mutableState.value.copy(
                            loading = false,
                            refreshing = false,
                            // Transient Publisher, network, or lock contention must not erase an active
                            // purchase. The durable outbox remains authoritative until a terminal event.
                            purchaseProgress = mutableState.value.purchaseProgress,
                            message =
                                blockedDeliveryMessages.blockedDeliveryMessage()
                                    ?: if (mutableState.value.purchaseProgress != null) {
                                        mutableState.value.message.takeIf {
                                            mutableState.value.purchaseProgress?.stage == BillingPurchaseStage.PENDING_PAYMENT
                                        }
                                    } else if (mutableState.value.playOwnershipSyncPendingIds.isNotEmpty()) {
                                        PLAY_OWNERSHIP_PENDING_MESSAGE
                                    } else {
                                        result.error.message
                                    },
                        )
                }
            refresh.purchaseRecovery?.let(pendingPurchaseReconciler::reconcile)
            refresh.purchaseRecovery?.let(completedConsumableReconciler::reconcile)
        }

        private fun applySuccessfulRefresh(
            overview: BillingOverview,
            subscriptionReconciliation: Boolean,
            purchaseConfirmation: Boolean,
            confirmationTriggered: Boolean,
            purchaseRecovery: PlayPurchaseRecoveryResult?,
        ): BillingUiState {
            val decision =
                BillingRefreshPresentationPolicy.success(
                    BillingRefreshPresentationInput(
                        current = mutableState.value,
                        overview = overview,
                        subscriptionReconciliation = subscriptionReconciliation,
                        purchaseConfirmation = purchaseConfirmation,
                        confirmationTriggered = confirmationTriggered,
                        confirmationAttempt = subscriptionConfirmationAttempts,
                        purchaseRecovery = purchaseRecovery,
                    ),
                )
            subscriptionConfirmationAttempts = decision.nextConfirmationAttempt
            confirmationRetryJob?.cancel()
            confirmationRetryJob =
                decision.retryDelayMillis?.let { delayMillis ->
                    viewModelScope.launch {
                        delay(delayMillis)
                        startRefresh(subscriptionReconciliation = true, purchaseConfirmation = true)
                    }
                }
            if (overview.isReadyGooglePlayPersonalOverview()) {
                subscriptionConfirmationAttempts = 0
            }
            val presented =
                blockedDeliveryMessages.blockedDeliveryMessage()?.let { message ->
                    decision.state.copy(
                        refreshing = false,
                        purchaseProgress = null,
                        message = message,
                    )
                } ?: decision.state
            return if (overview.isPersonalOverview()) {
                presented.copy(
                    playOwnershipSyncPendingIds = emptySet(),
                    playUnverifiedSubscriptionProductIds = emptySet(),
                    playVerificationRetryAt = emptyMap(),
                )
            } else {
                presented
            }
        }

        fun requestManagement() {
            if (mutableState.value.managementOpening || mutableState.value.managementUrl != null) return
            mutableState.value = mutableState.value.copy(managementError = null)
            if (PERSONAL_SUBSCRIPTION_PRODUCT_ID in mutableState.value.playOwnedProductIds) {
                mutableState.value =
                    mutableState.value.copy(
                        managementUrl = BillingManagementPolicy.googlePlaySubscriptionsUrl(environment.applicationId),
                    )
                return
            }
            when (
                val destination =
                    BillingManagementPolicy.destination(
                        mutableState.value.overview?.status,
                        environment.applicationId,
                    )
            ) {
                is BillingManagementDestination.ExternalUrl -> {
                    mutableState.value = mutableState.value.copy(managementUrl = destination.url)
                }
                BillingManagementDestination.BackendPortal -> portalLauncher.open()
                BillingManagementDestination.Unavailable -> {
                    mutableState.value =
                        mutableState.value.copy(managementError = "Subscription management is unavailable until Billing is refreshed.")
                }
            }
        }

        private data class RefreshOutcome(
            val result: Outcome<BillingOverview>,
            val confirmationTriggered: Boolean,
            val purchaseRecovery: PlayPurchaseRecoveryResult? = null,
        )

        private companion object {
            const val PLAY_SUBSCRIPTION_CONFIRMATION_MESSAGE = "Confirming your Google Play subscription status..."
            const val PLAY_OWNERSHIP_PENDING_MESSAGE =
                "Google Play still considers this subscription owned, but Personal access is not active yet. " +
                    "You will not be charged again; manage the existing subscription or retry after Google Play finishes updating."
            const val PERSONAL_SUBSCRIPTION_PRODUCT_ID = "personal_monthly"
        }

        fun consumeManagementUrl() {
            mutableState.value = mutableState.value.copy(managementUrl = null)
        }

        fun canPurchase(offer: PlayStoreOffer): Boolean {
            if (!environment.playBillingEnabled) return false
            val current = mutableState.value
            val blocked =
                listOf(
                    current.loading,
                    current.refreshing,
                    current.purchaseProgress != null,
                    current.playState !is PlayStoreState.Ready,
                    offer.productType == PlayProductType.ONE_TIME && current.regionalAvailability?.available != true,
                    offer.productId in current.playOwnedProductIds,
                    offer.productId in current.playUnverifiedSubscriptionProductIds,
                    offer.productId in current.playFinalizingConsumableProductIds,
                    offer.productId in current.playAuthorizationBlockedProductIds,
                ).any { it }
            if (blocked) {
                return false
            }
            return BillingManagementPolicy.canPurchase(
                mutableState.value.overview?.status,
                isOneTime = offer.productType == PlayProductType.ONE_TIME,
            )
        }
    }

private fun BillingUiState.productTypeFor(
    productId: String,
    offers: List<PlayStoreOffer>,
): PlayProductType? = purchaseProgress?.productType ?: offers.firstOrNull { it.productId == productId }?.productType

private fun BillingUiState.withPendingPurchase(
    productId: String,
    offers: List<PlayStoreOffer>,
    deliveredProductIds: Set<String>,
): BillingUiState =
    PendingPurchasePresentationPolicy.apply(
        current = this,
        productId = productId,
        offers = offers,
        alreadyDelivered = productId in deliveredProductIds,
    )

private fun BillingPurchaseProgress?.withoutProduct(productId: String): BillingPurchaseProgress? =
    this?.takeUnless { it.productId == productId }

private fun Map<String, String>.blockedDeliveryMessage(): String? = values.firstOrNull()

internal object BillingPlayOwnershipPolicy {
    fun authorizationBlocked(
        current: BillingUiState,
        event: PlayPurchaseEvent.TestPurchaseAuthorizationRequired,
    ): BillingUiState =
        current.copy(
            purchaseProgress = current.purchaseProgress.withoutProduct(event.productId),
            playFinalizingConsumableProductIds = current.playFinalizingConsumableProductIds - event.productId,
            playAuthorizationBlockedProductIds = current.playAuthorizationBlockedProductIds + event.productId,
            message = event.message,
        )

    private const val PERSONAL_SUBSCRIPTION_PRODUCT_ID = "personal_monthly"

    fun delivered(
        current: BillingUiState,
        productId: String,
        offers: List<PlayStoreOffer>,
    ): BillingPlayDeliveryTransition {
        val staged = current.updatePurchaseStage(productId, BillingPurchaseStage.CONFIRMING_ACCESS)
        val productType = current.productTypeFor(productId, offers)
        val isSubscription = productType == PlayProductType.SUBSCRIPTION
        val isConsumable = productType == PlayProductType.ONE_TIME
        return BillingPlayDeliveryTransition(
            state =
                staged.copy(
                    playOwnedProductIds =
                        if (isSubscription || isConsumable) {
                            staged.playOwnedProductIds + productId
                        } else {
                            staged.playOwnedProductIds
                        },
                    playUnverifiedSubscriptionProductIds = staged.playUnverifiedSubscriptionProductIds - productId,
                    playVerificationRetryAt = staged.playVerificationRetryAt - productId,
                    playAuthorizationBlockedProductIds = staged.playAuthorizationBlockedProductIds - productId,
                    playFinalizingConsumableProductIds =
                        if (isConsumable) {
                            staged.playFinalizingConsumableProductIds + productId
                        } else {
                            staged.playFinalizingConsumableProductIds
                        },
                    message = null,
                ),
            requiresConsumableFinalization = isConsumable,
        )
    }

    fun completedConsumableRecovery(
        current: BillingUiState,
        purchaseRecovery: PlayPurchaseRecoveryResult,
        oneTimeProductIds: Set<String>,
        authorizationBlockedProductIds: Set<String> = emptySet(),
        authorizationBlockedMessage: String? = null,
    ): BillingUiState {
        if (!purchaseRecovery.available) return current
        val recovered = recovery(current, purchaseRecovery)
        val blocked = purchaseRecovery.authorizationBlockedProductIds + authorizationBlockedProductIds
        val observedFinalizing =
            (purchaseRecovery.recognizedProductIds + purchaseRecovery.stagedProductIds)
                .intersect(oneTimeProductIds)
        val finalizing =
            (recovered.playFinalizingConsumableProductIds + observedFinalizing) -
                blocked
        val completed =
            CompletedConsumableFinalizationPolicy.completedProductIds(
                finalizingProductIds = finalizing,
                recovery = purchaseRecovery,
            )
        return recovered.copy(
            playOwnedProductIds = (recovered.playOwnedProductIds + blocked) - completed,
            playFinalizingConsumableProductIds = finalizing - completed,
            playAuthorizationBlockedProductIds = blocked,
            message =
                if (blocked.isNotEmpty()) {
                    authorizationBlockedMessage ?: (
                        "This test purchase requires authorization for this Kanban account. " +
                            "After authorization is corrected, refresh billing to retry delivery. Do not purchase again."
                    )
                } else {
                    recovered.message
                },
        )
    }

    fun owned(
        current: BillingUiState,
        productId: String,
    ): BillingUiState {
        val ownership = current.playOwnedProductIds + productId
        if (current.overview?.isReadyGooglePlayPersonalOverview() == true) {
            return current.copy(playOwnedProductIds = ownership)
        }
        return current.copy(
            playOwnedProductIds = ownership,
            playOwnershipSyncPendingIds = current.playOwnershipSyncPendingIds + productId,
            purchaseProgress = subscriptionPurchaseProgress(productId),
            message = null,
        )
    }

    fun recovery(
        current: BillingUiState,
        recovery: PlayPurchaseRecoveryResult,
    ): BillingUiState {
        if (!recovery.available) return current
        val ownership =
            current.copy(
                playOwnedProductIds = recovery.recognizedProductIds + current.playOwnershipSyncPendingIds,
                playUnverifiedSubscriptionProductIds = recovery.unverifiedSubscriptionProductIds,
                playVerificationRetryAt = recovery.verificationRetryAt,
            )
        return BillingDeferredDeliveryPolicy.apply(ownership, recovery)
    }
}

internal data class BillingPlayDeliveryTransition(
    val state: BillingUiState,
    val requiresConsumableFinalization: Boolean,
)

private class BillingDeliveryTracking(
    private val deliveredProductIds: MutableSet<String>,
    private val deferredDeliveryProductIds: MutableSet<String>,
    private val blockedDeliveryMessages: MutableMap<String, String>,
) {
    fun recordDelivered(productId: String) {
        deferredDeliveryProductIds -= productId
        blockedDeliveryMessages -= productId
        deliveredProductIds += productId
    }
}

private fun PlayPurchaseEvent.terminalMessage(): String? =
    when (this) {
        is PlayPurchaseEvent.Canceled -> "Purchase canceled."
        is PlayPurchaseEvent.Failed -> message
        is PlayPurchaseEvent.NeedsSupport -> message
        is PlayPurchaseEvent.Voided -> message
        else -> null
    }

private fun PlayPurchaseEvent.terminalProductId(): String? =
    when (this) {
        is PlayPurchaseEvent.Voided -> productId
        is PlayPurchaseEvent.NeedsSupport -> productId
        else -> null
    }

private fun subscriptionPurchaseProgress(productId: String): BillingPurchaseProgress =
    BillingPurchaseProgress(
        productId = productId,
        productType = PlayProductType.SUBSCRIPTION,
        stage = BillingPurchaseStage.CONFIRMING_ACCESS,
    )

internal object BillingDeferredDeliveryPolicy {
    fun begin(
        current: BillingUiState,
        productId: String,
        offers: List<PlayStoreOffer>,
    ): BillingUiState {
        val existing = current.purchaseProgress
        if (existing != null && existing.productId != productId) return current
        val productType = existing?.productType ?: offers.firstOrNull { it.productId == productId }?.productType ?: return current
        val isSubscription = productType == PlayProductType.SUBSCRIPTION
        if (isSubscription && current.overview?.isReadyGooglePlayPersonalOverview() == true) return current
        return current.copy(
            playOwnedProductIds = if (isSubscription) current.playOwnedProductIds + productId else current.playOwnedProductIds,
            purchaseProgress =
                BillingPurchaseProgress(
                    productId = productId,
                    productType = productType,
                    stage = BillingPurchaseStage.CONFIRMING_ACCESS,
                ),
            message = null,
        )
    }

    fun apply(
        current: BillingUiState,
        recovery: PlayPurchaseRecoveryResult,
    ): BillingUiState {
        val progress = current.purchaseProgress ?: return current
        val awaitingDelivery =
            progress.productId in recovery.stagedProductIds ||
                (progress.productId in recovery.recognizedProductIds && progress.productId !in recovery.pendingProductIds)
        return if (awaitingDelivery && progress.stage == BillingPurchaseStage.COMPLETING_WITH_PLAY) {
            current.updatePurchaseStage(progress.productId, BillingPurchaseStage.CONFIRMING_ACCESS)
        } else {
            current
        }
    }
}

private fun BillingUiState.updatePurchaseStage(
    productId: String,
    stage: BillingPurchaseStage,
): BillingUiState {
    val progress = purchaseProgress
    return copy(
        purchaseProgress = if (progress?.productId == productId) progress.copy(stage = stage) else progress,
    )
}

internal object PendingPurchasePresentationPolicy {
    fun apply(
        current: BillingUiState,
        productId: String,
        offers: List<PlayStoreOffer>,
        alreadyDelivered: Boolean,
    ): BillingUiState {
        if (alreadyDelivered || current.purchaseProgress?.productId?.let { it != productId } == true) return current
        val progress =
            current.purchaseProgress?.copy(stage = BillingPurchaseStage.PENDING_PAYMENT)
                ?: offers
                    .firstOrNull { it.productId == productId }
                    ?.let { offer ->
                        BillingPurchaseProgress(
                            productId = offer.productId,
                            productType = offer.productType,
                            stage = BillingPurchaseStage.PENDING_PAYMENT,
                        )
                    }
        return current.copy(
            purchaseProgress = progress,
            message = pendingMessage(progress?.productType),
        )
    }

    private fun pendingMessage(productType: PlayProductType?): String =
        when (productType) {
            PlayProductType.SUBSCRIPTION ->
                "Subscription pending. Personal activates only after Google Play confirms payment."
            PlayProductType.ONE_TIME ->
                "Purchase pending. Credits are added only after Google Play confirms payment."
            null -> "Purchase pending. Google Play is confirming payment."
        }
}

private class PendingPurchaseReconciler(
    private val scope: CoroutineScope,
    private val isPending: () -> Boolean,
    private val recover: suspend () -> PlayPurchaseRecoveryResult,
    private val onRecovery: (PlayPurchaseRecoveryResult) -> Unit,
) {
    private var visible = false
    private var job: Job? = null
    private var generation = 0

    fun setVisible(visible: Boolean) {
        this.visible = visible
        if (visible) purchasePending() else purchaseFinished()
    }

    fun purchasePending() {
        if (!visible || !isPending() || job?.isActive == true) return
        val ownGeneration = ++generation
        job =
            scope.launch {
                try {
                    var attempt = 0
                    while (visible && isPending()) {
                        delay(PendingPurchaseReconciliationPolicy.delayForAttempt(attempt++))
                        if (!visible || !isPending()) return@launch
                        onRecovery(recover())
                    }
                } finally {
                    if (generation == ownGeneration) job = null
                }
            }
    }

    fun purchaseFinished() {
        generation += 1
        job?.cancel()
        job = null
    }

    fun reconcile(recovery: PlayPurchaseRecoveryResult) {
        onRecovery(recovery)
    }
}

private class CompletedConsumableReconciler(
    private val scope: CoroutineScope,
    private val isFinalizing: () -> Boolean,
    private val recover: suspend () -> PlayPurchaseRecoveryResult,
    private val onRecovery: (PlayPurchaseRecoveryResult) -> Unit,
) {
    private var job: Job? = null

    fun purchaseDelivered(requiresConsumableFinalization: Boolean) {
        if (!requiresConsumableFinalization) return
        job?.cancel()
        job = null
        start()
    }

    fun reconcile(recovery: PlayPurchaseRecoveryResult) {
        onRecovery(recovery)
        if (isFinalizing()) start() else stop()
    }

    private fun start() {
        if (!isFinalizing() || job?.isActive == true) return
        job =
            scope.launch {
                try {
                    var attempt = 0
                    while (isFinalizing()) {
                        delay(CompletedConsumableFinalizationPolicy.delayForAttempt(attempt++))
                        if (!isFinalizing()) return@launch
                        onRecovery(recover())
                    }
                } finally {
                    job = null
                }
            }
    }

    private fun stop() {
        job?.cancel()
        job = null
    }
}

internal object CompletedConsumableFinalizationPolicy {
    private val retryDelaysMillis = longArrayOf(2_000L, 3_000L, 5_000L, 10_000L, 15_000L, 30_000L)
    private const val STEADY_STATE_DELAY_MILLIS = 30_000L

    fun delayForAttempt(attempt: Int): Long = retryDelaysMillis.getOrElse(attempt.coerceAtLeast(0)) { STEADY_STATE_DELAY_MILLIS }

    fun completedProductIds(
        finalizingProductIds: Set<String>,
        recovery: PlayPurchaseRecoveryResult,
    ): Set<String> {
        if (!recovery.available) return emptySet()
        val stillOwned = recovery.recognizedProductIds + recovery.pendingProductIds + recovery.stagedProductIds
        return finalizingProductIds - stillOwned
    }
}

private class BillingDeliveryRetryScheduler(
    private val scope: CoroutineScope,
    private val isCurrent: (String) -> Boolean,
    private val retry: suspend (PlayProductType?) -> Unit,
) {
    private var job: Job? = null
    private var productId: String? = null
    private var attempts = 0

    fun schedule(
        productId: String,
        productType: PlayProductType?,
        reason: PlayPurchaseDeferralReason,
    ) {
        if (this.productId != productId) reset(productId)
        if (job?.isActive == true) return
        val delayMillis = BillingDeliveryRetryPolicy.delayForAttempt(attempts++, reason)
        job =
            scope.launch {
                delay(delayMillis)
                job = null
                if (isCurrent(productId)) retry(productType) else clear(productId)
            }
    }

    fun clear(productId: String? = null) {
        if (productId != null && this.productId != null && this.productId != productId) return
        reset(null)
    }

    private fun reset(productId: String?) {
        job?.cancel()
        job = null
        this.productId = productId
        attempts = 0
    }
}

internal object PendingPurchaseReconciliationPolicy {
    private val initialRetryDelaysMillis = longArrayOf(15_000L, 30_000L, 60_000L, 90_000L, 120_000L, 180_000L)
    private const val STEADY_STATE_DELAY_MILLIS = 300_000L

    fun delayForAttempt(attempt: Int): Long = initialRetryDelaysMillis.getOrElse(attempt.coerceAtLeast(0)) { STEADY_STATE_DELAY_MILLIS }

    fun shouldClear(
        progress: BillingPurchaseProgress,
        recovery: PlayPurchaseRecoveryResult,
    ): Boolean {
        if (!recovery.available || progress.stage != BillingPurchaseStage.PENDING_PAYMENT) return false
        val productId = progress.productId
        val stillKnown =
            productId in recovery.recognizedProductIds ||
                productId in recovery.pendingProductIds ||
                productId in recovery.stagedProductIds ||
                productId in recovery.deliveredProductIds
        return !stillKnown
    }
}

internal object BillingDeliveryRetryPolicy {
    private val transientRetryDelaysMillis = longArrayOf(10_000L, 20_000L, 30_000L, 60_000L, 120_000L)

    // The checkout budget allows one context request and four verifications in the first minute.
    private val serverProcessingRetryDelaysMillis = longArrayOf(2_000L, 5_000L, 20_000L, 40_000L, 60_000L)
    private const val STEADY_STATE_DELAY_MILLIS = 120_000L

    fun delayForAttempt(
        attempt: Int,
        reason: PlayPurchaseDeferralReason = PlayPurchaseDeferralReason.TRANSIENT_FAILURE,
    ): Long {
        val delays =
            when (reason) {
                PlayPurchaseDeferralReason.SERVER_PROCESSING -> serverProcessingRetryDelaysMillis
                PlayPurchaseDeferralReason.TRANSIENT_FAILURE -> transientRetryDelaysMillis
            }
        return delays.getOrElse(attempt.coerceAtLeast(0)) { STEADY_STATE_DELAY_MILLIS }
    }
}

internal data class BillingRefreshPresentationDecision(
    val state: BillingUiState,
    val nextConfirmationAttempt: Int,
    val retryDelayMillis: Long? = null,
)

internal data class BillingRefreshPresentationInput(
    val current: BillingUiState,
    val overview: BillingOverview,
    val subscriptionReconciliation: Boolean,
    val purchaseConfirmation: Boolean,
    val confirmationTriggered: Boolean,
    val confirmationAttempt: Int,
    val purchaseRecovery: PlayPurchaseRecoveryResult? = null,
)

internal object BillingRefreshPresentationPolicy {
    private const val PERSONAL_SUBSCRIPTION_PRODUCT_ID = "personal_monthly"
    private val confirmationDelays =
        longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 12_000L, 20_000L, 30_000L, 45_000L, 60_000L, 60_000L, 60_000L)

    fun success(input: BillingRefreshPresentationInput): BillingRefreshPresentationDecision {
        val current = input.current
        val overview = input.overview
        val synchronization = input.synchronizationReason()
        val waitingForPersonal = synchronization != BillingSynchronizationReason.NONE
        val retryDelay = synchronization.retryDelay(input.confirmationAttempt)
        val nextAttempt = if (retryDelay == null) input.confirmationAttempt else input.confirmationAttempt + 1
        val synchronizationTimedOut = synchronization.timedOut(retryDelay, current.purchaseProgress != null)
        val presentedOverview =
            if (waitingForPersonal && retryDelay != null) {
                current.overview?.takeUnless(BillingOverview::requiresGooglePlayPeriodSynchronization) ?: overview
            } else {
                overview
            }
        return BillingRefreshPresentationDecision(
            state =
                current.copy(
                    overview = presentedOverview,
                    loading = false,
                    refreshing = retryDelay != null,
                    purchaseProgress =
                        resolvedPurchaseProgress(
                            current = current,
                            overview = overview,
                            purchaseConfirmation = input.purchaseConfirmation,
                            synchronizationTimedOut = synchronizationTimedOut,
                        ),
                    playOwnershipSyncPendingIds = resolvedPendingIds(current, synchronizationTimedOut),
                    message =
                        message(
                            current = current.message,
                            progress = current.purchaseProgress,
                            synchronization = synchronization,
                            retrying = retryDelay != null,
                            clear = input.subscriptionReconciliation || input.confirmationTriggered,
                        ),
                ),
            nextConfirmationAttempt = nextAttempt,
            retryDelayMillis = retryDelay,
        )
    }

    private fun resolvedPurchaseProgress(
        current: BillingUiState,
        overview: BillingOverview,
        purchaseConfirmation: Boolean,
        synchronizationTimedOut: Boolean,
    ): BillingPurchaseProgress? {
        val completedOneTimePurchase =
            purchaseConfirmation && current.purchaseProgress?.productType == PlayProductType.ONE_TIME
        val readySubscription =
            overview.isReadyGooglePlayPersonalOverview() &&
                current.purchaseProgress?.productType == PlayProductType.SUBSCRIPTION
        return current.purchaseProgress.takeUnless {
            completedOneTimePurchase || readySubscription || synchronizationTimedOut
        }
    }

    private fun resolvedPendingIds(
        current: BillingUiState,
        synchronizationTimedOut: Boolean,
    ): Set<String> =
        if (
            synchronizationTimedOut &&
            current.purchaseProgress?.productType == PlayProductType.SUBSCRIPTION
        ) {
            current.playOwnershipSyncPendingIds + PERSONAL_SUBSCRIPTION_PRODUCT_ID
        } else {
            current.playOwnershipSyncPendingIds
        }

    private fun BillingRefreshPresentationInput.synchronizationReason(): BillingSynchronizationReason {
        if (isWaitingForDeferredDelivery()) return BillingSynchronizationReason.PURCHASE_DELIVERY
        if (isWaitingForOwnedRenewal()) return BillingSynchronizationReason.OWNED_RENEWAL
        val confirmingSubscription = isConfirmingSubscription()
        val planIsPending = confirmingSubscription && !overview.isPersonalOverview()
        val periodIsPending =
            (confirmingSubscription || subscriptionReconciliation) &&
                overview.requiresGooglePlayPeriodSynchronization()
        return when {
            periodIsPending -> BillingSynchronizationReason.INCLUDED_PERIOD
            planIsPending -> BillingSynchronizationReason.PERSONAL_ACTIVATION
            else -> BillingSynchronizationReason.NONE
        }
    }

    private fun BillingRefreshPresentationInput.isConfirmingSubscription(): Boolean =
        current.purchaseProgress?.productType == PlayProductType.SUBSCRIPTION &&
            (purchaseConfirmation || PERSONAL_SUBSCRIPTION_PRODUCT_ID in current.playOwnedProductIds)

    private fun BillingRefreshPresentationInput.isWaitingForDeferredDelivery(): Boolean {
        val progress = current.purchaseProgress ?: return false
        if (progress.stage != BillingPurchaseStage.CONFIRMING_ACCESS) return false
        val recovery = purchaseRecovery ?: return false
        return progress.productId in recovery.stagedProductIds && progress.productId !in recovery.deliveredProductIds
    }

    private fun BillingRefreshPresentationInput.isWaitingForOwnedRenewal(): Boolean =
        (subscriptionReconciliation || confirmationTriggered) &&
            current.overview?.isReadyGooglePlayPersonalOverview() == true &&
            !overview.isPersonalOverview() &&
            PERSONAL_SUBSCRIPTION_PRODUCT_ID in current.playOwnedProductIds

    private fun message(
        current: String?,
        progress: BillingPurchaseProgress?,
        synchronization: BillingSynchronizationReason,
        retrying: Boolean,
        clear: Boolean,
    ): String? {
        if (progress != null) {
            return current.takeIf { progress.stage == BillingPurchaseStage.PENDING_PAYMENT }
        }
        if (synchronization == BillingSynchronizationReason.NONE) return if (clear) null else current
        return if (retrying) synchronization.pendingMessage else synchronization.delayedMessage
    }

    private enum class BillingSynchronizationReason(
        val pendingMessage: String?,
        val delayedMessage: String?,
        val usesConfirmationRetry: Boolean = true,
    ) {
        NONE(null, null, usesConfirmationRetry = false),
        PERSONAL_ACTIVATION(
            "Google Play confirmed your subscription. Activating Personal...",
            "Google Play confirms that Personal is owned. Access is still synchronizing; you will not be charged again.",
        ),
        INCLUDED_PERIOD(
            "Personal is active. Synchronizing the current included-credit period...",
            "Personal is active, but the current included-credit period is still synchronizing. Retry shortly.",
        ),
        PURCHASE_DELIVERY(
            "Google Play confirmed the purchase. Completing delivery...",
            "Google Play still owns this purchase, but delivery is taking longer than expected. " +
                "Retry shortly; you will not be charged again.",
            usesConfirmationRetry = false,
        ),
        OWNED_RENEWAL(
            "Google Play is synchronizing your Personal renewal...",
            "Google Play still reports Personal as owned, but access has not synchronized yet. Retry shortly.",
        ),
        ;

        fun retryDelay(attempt: Int): Long? = confirmationDelays.getOrNull(attempt).takeIf { this != NONE && usesConfirmationRetry }

        fun timedOut(
            retryDelay: Long?,
            hasPurchaseProgress: Boolean,
        ): Boolean = this != NONE && usesConfirmationRetry && retryDelay == null && hasPurchaseProgress
    }
}

internal object BillingObservedOverviewPolicy {
    fun apply(
        current: BillingUiState,
        overview: BillingOverview,
    ): BillingUiState {
        val completesSubscriptionPurchase =
            overview.isReadyGooglePlayPersonalOverview() &&
                current.purchaseProgress?.productType == PlayProductType.SUBSCRIPTION
        val clearsCompletedSynchronizationMessage =
            overview.isReadyGooglePlayPersonalOverview() &&
                current.purchaseProgress == null &&
                current.message.isTransientPlaySynchronizationMessage()
        return current.copy(
            overview = overview,
            loading = false,
            purchaseProgress = if (completesSubscriptionPurchase) null else current.purchaseProgress,
            playOwnershipSyncPendingIds =
                if (overview.isPersonalOverview()) emptySet() else current.playOwnershipSyncPendingIds,
            message =
                if (completesSubscriptionPurchase || clearsCompletedSynchronizationMessage) {
                    null
                } else {
                    current.message
                },
        )
    }
}

private fun String?.isTransientPlaySynchronizationMessage(): Boolean =
    this in
        setOf(
            "Confirming your Google Play subscription status...",
            "Google Play confirmed your subscription. Activating Personal...",
            "Personal is active. Synchronizing the current included-credit period...",
            "Google Play confirmed the purchase. Completing delivery...",
            "Google Play is synchronizing your Personal renewal...",
        )

private fun shouldReconcileAcknowledgedSubscriptions(purchaseProgress: BillingPurchaseProgress?): Boolean = purchaseProgress == null

internal object BillingSubscriptionTransitionPolicy {
    fun requiresPlayReconciliation(
        current: BillingOverview?,
        candidate: BillingOverview,
    ): Boolean =
        (current.isGooglePlayPersonal() && !candidate.isPersonal()) ||
            candidate.requiresGooglePlayPeriodSynchronization()

    private fun BillingOverview?.isGooglePlayPersonal(): Boolean =
        this?.isPersonal() == true && status?.provider.normalized() == "google_play"

    private fun BillingOverview.isPersonal(): Boolean = status?.planCode.normalized() in setOf("personal", "personal_monthly")

    private fun String?.normalized(): String = orEmpty().trim().lowercase().replace('-', '_')
}

private fun BillingOverview.isPersonalOverview(): Boolean =
    (entitlements?.planCode ?: status?.planCode)
        .orEmpty()
        .trim()
        .lowercase()
        .replace('-', '_') in setOf("personal", "personal_monthly")

private fun BillingOverview.isReadyGooglePlayPersonalOverview(): Boolean =
    isPersonalOverview() && !requiresGooglePlayPeriodSynchronization()

private fun BillingOverview.requiresGooglePlayPeriodSynchronization(): Boolean {
    val googlePlayPersonal =
        isPersonalOverview() &&
            status
                ?.provider
                .orEmpty()
                .trim()
                .lowercase()
                .replace('-', '_') == "google_play"
    if (!googlePlayPersonal) return false
    val credits = aiCredits ?: return true
    return if (credits.rolloverEnabled) {
        credits.currentPeriodIncludedGranted < credits.monthlyIncludedAmount
    } else {
        credits.refreshesAt == null
    }
}
