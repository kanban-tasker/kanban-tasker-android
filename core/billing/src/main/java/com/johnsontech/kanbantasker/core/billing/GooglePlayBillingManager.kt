package com.johnsontech.kanbantasker.core.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

interface PlayBillingManager {
    val state: StateFlow<PlayStoreState>
    val offers: StateFlow<List<PlayStoreOffer>>
    val events: SharedFlow<PlayPurchaseEvent>

    /** Force a fresh store query only on an explicit user refresh, without repeating purchase recovery. */
    suspend fun connect(refreshOffers: Boolean = false)

    suspend fun recoverPurchases(
        reconcileAcknowledgedSubscriptions: Boolean = false,
        refreshOverview: Boolean = false,
        retryTestAuthorization: Boolean = false,
    ): PlayPurchaseRecoveryResult

    fun launch(
        activity: Activity,
        productId: String,
    )
}

internal data class PlayCatalogQuery(
    val productType: String,
    val productIds: List<String>,
) {
    fun products(): List<QueryProductDetailsParams.Product> =
        productIds.map { id ->
            QueryProductDetailsParams.Product
                .newBuilder()
                .setProductId(id)
                .setProductType(productType)
                .build()
        }

    fun matches(details: ProductDetails): Boolean = details.productId in productIds && details.productType == productType
}

internal object PlayCatalogQueryPlanner {
    fun plan(catalog: GooglePlayCatalog): List<PlayCatalogQuery> =
        buildList {
            add(
                PlayCatalogQuery(
                    productType = BillingClient.ProductType.SUBS,
                    productIds = listOf(catalog.subscription.productId),
                ),
            )
            catalog.creditPacks
                .map { it.productId }
                .distinct()
                .takeIf(List<String>::isNotEmpty)
                ?.let { productIds ->
                    add(
                        PlayCatalogQuery(
                            productType = BillingClient.ProductType.INAPP,
                            productIds = productIds,
                        ),
                    )
                }
        }
}

@Singleton
internal class DefaultPlayBillingManager
    @Suppress("LongParameterList")
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val environment: EnvironmentConfig,
        private val billingRepository: BillingRepository,
        private val purchaseOwnerResolver: PlayPurchaseOwnerResolver,
        private val outbox: PlayPurchaseOutbox,
        private val deliveryCoordinator: PlayPurchaseDeliveryCoordinator,
        private val clock: Clock,
        private val regionalAvailability: AiAvailabilityRepository,
    ) : PlayBillingManager {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val mutableState =
            MutableStateFlow<PlayStoreState>(
                if (environment.playBillingEnabled) PlayStoreState.Connecting else PlayStoreState.Disabled,
            )
        private val mutableOffers = MutableStateFlow<List<PlayStoreOffer>>(emptyList())
        private val mutableEvents = MutableSharedFlow<PlayPurchaseEvent>(extraBufferCapacity = 8)

        // Recovery still needs the server product IDs when Play cannot supply fresh offers.
        @Volatile private var catalog: GooglePlayCatalog? = null

        @Volatile private var snapshot: PlayOfferSnapshot? = null

        private val connectionMutex = Mutex()
        private val purchaseRecoveryMutex = Mutex()
        private val completedPurchaseFingerprints = mutableSetOf<String>()
        private val subscriptionReconciledAtMillis = mutableMapOf<String, Long>()
        private val purchaseRecoveryCoalescer = PlayPurchaseRecoveryCoalescer(clock)

        private val billingClient =
            BillingClient
                .newBuilder(context)
                .setListener { result, purchases ->
                    if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
                        scope.launch {
                            purchaseRecoveryMutex.withLock {
                                purchaseRecoveryCoalescer.clear()
                                handlePurchases(purchases)
                            }
                        }
                    } else if (result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
                        mutableEvents.tryEmit(PlayPurchaseEvent.Canceled())
                    } else if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                        scope.launch { reconcileAlreadyOwnedSubscription() }
                    } else if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                        mutableEvents.tryEmit(PlayPurchaseEvent.Failed(PlayBillingFailureMessages.purchase(result)))
                    }
                }.enablePendingPurchases(
                    PendingPurchasesParams.newBuilder().enableOneTimeProducts().build(),
                ).enableAutoServiceReconnection()
                .build()

        override val state: StateFlow<PlayStoreState> = mutableState
        override val offers: StateFlow<List<PlayStoreOffer>> = mutableOffers
        override val events: SharedFlow<PlayPurchaseEvent> = mutableEvents

        override suspend fun connect(refreshOffers: Boolean) =
            connectionMutex.withLock {
                if (!environment.playBillingEnabled) return@withLock
                if (!refreshOffers && billingClient.isReady && currentOffers != null) {
                    mutableState.value = PlayStoreState.Ready
                    return@withLock
                }
                invalidateOffers()
                if (!billingClient.isReady) {
                    val result = startConnection()
                    if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                        mutableState.value = PlayStoreState.Unavailable(PlayBillingFailureMessages.service(result))
                        return@withLock
                    }
                }
                val owner = purchaseOwnerResolver.currentAuthority()
                if (owner == null) {
                    mutableState.value = PlayStoreState.Unavailable(ACCOUNT_CHANGED_MESSAGE)
                    return@withLock
                }
                loadOffers(owner)
            }

        private val currentOffers: PlayOfferSnapshot?
            get() = snapshot?.takeIf { it.isCurrent(purchaseOwnerResolver.currentAuthority(), clock.millis()) }

        private fun invalidateOffers() {
            snapshot = null
            mutableState.value = PlayStoreState.Connecting
            mutableOffers.value = emptyList()
        }

        private suspend fun loadOffers(owner: PlayPurchaseSessionAuthority) {
            val canonical =
                when (val result = billingRepository.playCatalog()) {
                    is Outcome.Success -> result.value
                    is Outcome.Failure -> {
                        mutableState.value = PlayStoreState.Unavailable(result.error.message)
                        return
                    }
                }
            catalog = canonical
            val details = mutableListOf<ProductDetails>()
            try {
                for (query in PlayCatalogQueryPlanner.plan(canonical)) {
                    val result =
                        billingClient.queryProductDetails(
                            QueryProductDetailsParams.newBuilder().setProductList(query.products()).build(),
                        )
                    if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                        mutableState.value = PlayStoreState.Unavailable(PlayBillingFailureMessages.service(result.billingResult))
                        return
                    }
                    details += result.productDetailsList.orEmpty().filter(query::matches)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                mutableState.value = PlayStoreState.Unavailable("The Google Play catalog could not be loaded.")
                return
            }
            if (!billingClient.isReady || owner != purchaseOwnerResolver.currentAuthority()) {
                mutableState.value = PlayStoreState.Unavailable("Google Play changed. Refresh Billing for current prices.")
                return
            }
            val offers = details.mapNotNull { it.toOffer(canonical) }
            snapshot = PlayOfferSnapshot(owner, clock.millis(), canonical, details.associateBy(ProductDetails::getProductId))
            mutableOffers.value = offers
            mutableState.value = PlayStoreState.Ready
        }

        override suspend fun recoverPurchases(
            reconcileAcknowledgedSubscriptions: Boolean,
            refreshOverview: Boolean,
            retryTestAuthorization: Boolean,
        ): PlayPurchaseRecoveryResult =
            purchaseRecoveryMutex.withLock {
                val authority = purchaseOwnerResolver.currentAuthority()
                val work = RecoveryWork(reconcileAcknowledgedSubscriptions, refreshOverview)
                if (!retryTestAuthorization) purchaseRecoveryCoalescer.recent(authority, work)?.let { return@withLock it }
                purchaseRecoveryCoalescer.clear()
                if (!environment.playBillingEnabled || !billingClient.isReady) {
                    return@withLock PlayPurchaseRecoveryResult(unavailableMessage = "Google Play is not connected.")
                }
                val subscriptions =
                    billingClient.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
                    )
                val oneTime =
                    billingClient.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                    )
                val unavailable =
                    listOf(subscriptions.billingResult, oneTime.billingResult)
                        .firstOrNull { it.responseCode != BillingClient.BillingResponseCode.OK }
                if (unavailable != null) {
                    val message = PlayBillingFailureMessages.service(unavailable)
                    mutableState.value = PlayStoreState.Unavailable(message)
                    return@withLock PlayPurchaseRecoveryResult(unavailableMessage = message)
                }
                val recovered =
                    handlePurchases(
                        purchases = subscriptions.purchasesList + oneTime.purchasesList,
                        reconcileAcknowledgedSubscriptions = reconcileAcknowledgedSubscriptions,
                        refreshOverview = refreshOverview,
                        retryTestAuthorization = retryTestAuthorization,
                    )
                if (currentOffers != null) mutableState.value = PlayStoreState.Ready
                purchaseRecoveryCoalescer.record(recovered, authority, work)
            }

        override fun launch(
            activity: Activity,
            productId: String,
        ) {
            val selected = currentOffers
            scope.launch {
                val details = selected?.details?.get(productId)
                if (details == null || selected !== currentOffers) {
                    mutableEvents.emit(PlayPurchaseEvent.Failed(REFRESH_OFFERS_MESSAGE))
                    return@launch
                }
                val owner =
                    purchaseOwnerResolver.capture().valueOrReportPurchaseFailure {
                        mutableEvents.emit(PlayPurchaseEvent.Failed(it))
                    } ?: return@launch
                val regionalDenial = newPlayPurchaseRegionDenial(details.productType, regionalAvailability)
                if (regionalDenial != null) {
                    mutableEvents.emit(PlayPurchaseEvent.Failed(regionalDenial))
                    return@launch
                }
                val product =
                    preparePlayProduct(details, selected.catalog).valueOrReportPurchaseFailure {
                        mutableEvents.emit(PlayPurchaseEvent.Failed(it))
                    } ?: return@launch
                if (!purchaseOwnerResolver.owns(owner)) {
                    mutableEvents.emit(PlayPurchaseEvent.Failed(ACCOUNT_CHANGED_MESSAGE))
                    return@launch
                }
                if (selected !== currentOffers) {
                    mutableEvents.emit(PlayPurchaseEvent.Failed(REFRESH_OFFERS_MESSAGE))
                    return@launch
                }
                val flow =
                    BillingFlowParams
                        .newBuilder()
                        .setProductDetailsParamsList(listOf(product))
                        .setObfuscatedAccountId(owner.obfuscatedAccountId)
                        .build()
                val result = billingClient.launchBillingFlow(activity, flow)
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    mutableEvents.emit(PlayPurchaseEvent.Failed(PlayBillingFailureMessages.service(result)))
                }
            }
        }

        private suspend fun handlePurchases(
            purchases: List<com.android.billingclient.api.Purchase>,
            reconcileAcknowledgedSubscriptions: Boolean = false,
            refreshOverview: Boolean = false,
            retryTestAuthorization: Boolean = false,
        ): PlayPurchaseRecoveryResult {
            val currentCatalog = catalog
            // Outbox proofs are already scoped. They remain deliverable if the catalog is unavailable.
            val capture =
                if (currentCatalog == null) {
                    PlayPurchaseOwnerCapture(null, "The Play catalog is not ready.")
                } else {
                    purchaseOwnerResolver.captureForRecovery(purchases.isNotEmpty())?.toOwnerCapture()
                }
            val recovery = PlayPurchaseRecoveryAccumulator(capture?.unavailableMessage, clock)
            val owner = capture?.owner
            if (owner != null && currentCatalog != null) {
                selectRelevantPurchases(purchases, currentCatalog, owner).forEach { purchase ->
                    handlePurchase(
                        purchase = purchase,
                        currentCatalog = currentCatalog,
                        owner = owner,
                        reconcileAcknowledgedSubscriptions = reconcileAcknowledgedSubscriptions,
                    )?.let(recovery::record)
                }
            }
            val hadPendingDelivery =
                deliveryCoordinator.deliverPending(
                    refreshOverview = refreshOverview,
                    retryTestAuthorization = retryTestAuthorization,
                    callbacks =
                        PlayPurchaseDeliveryCallbacks(
                            onDelivered = { purchase ->
                                recordCompletedPurchase(purchase)
                                recovery.delivered += purchase.productId
                                mutableEvents.emit(PlayPurchaseEvent.Delivered(purchase.productId))
                            },
                            onSubscriptionInactive = { purchase ->
                                recordCompletedPurchase(purchase)
                                recovery.inactiveSubscriptions += purchase.productId
                            },
                            onReconciliationThrottled = recovery::recordVerificationDelay,
                            onDeferred = { purchase, reason ->
                                recordDeferredPurchase(purchase, reason, recovery.unverifiedSubscriptions, mutableEvents)
                            },
                            onTestAuthorizationRequired = { purchase, message ->
                                recovery.authorizationBlocked += purchase.productId
                                mutableEvents.emit(
                                    PlayPurchaseEvent.TestPurchaseAuthorizationRequired(
                                        productId = purchase.productId,
                                        message = message,
                                    ),
                                )
                            },
                            onNeedsSupport = { mutableEvents.emit(PlayPurchaseEvent.NeedsSupport(it)) },
                            onVoided = { mutableEvents.emit(PlayPurchaseEvent.Voided(it)) },
                        ),
                )
            val inactiveOnly = recovery.inactiveOnly()
            inactiveOnly.forEach { productId ->
                mutableEvents.emit(PlayPurchaseEvent.SubscriptionInactive(productId))
            }
            return recovery.result(inactiveOnly, hadPendingDelivery)
        }

        private suspend fun handlePurchase(
            purchase: com.android.billingclient.api.Purchase,
            currentCatalog: GooglePlayCatalog,
            owner: PlayPurchaseOwner,
            reconcileAcknowledgedSubscriptions: Boolean,
        ): HandledPurchase? {
            val matchesOwner = purchase.accountIdentifiers?.obfuscatedAccountId == owner.obfuscatedAccountId
            val productId = purchase.products.singleOrNull().takeIf { matchesOwner } ?: return null
            val type = currentCatalog.productType(productId) ?: return null
            return when (purchase.purchaseState) {
                com.android.billingclient.api.Purchase.PurchaseState.PENDING -> {
                    mutableEvents.emit(PlayPurchaseEvent.Pending(productId))
                    HandledPurchase(productId, pending = true, staged = false, ownershipEvidence = true)
                }
                com.android.billingclient.api.Purchase.PurchaseState.PURCHASED -> {
                    val shouldStage = shouldStage(purchase, type, reconcileAcknowledgedSubscriptions)
                    val reconciliationOnly =
                        type == PlayProductType.SUBSCRIPTION && purchase.isAcknowledged && reconcileAcknowledgedSubscriptions
                    if (shouldStage) storePurchased(purchase, productId, type, owner, reconciliationOnly)
                    HandledPurchase(
                        productId,
                        pending = false,
                        staged = shouldStage,
                        ownershipEvidence = !reconciliationOnly,
                    )
                }
                else -> null
            }
        }

        private fun shouldStage(
            purchase: com.android.billingclient.api.Purchase,
            type: PlayProductType,
            reconcileAcknowledgedSubscriptions: Boolean,
        ): Boolean {
            val fingerprint = purchase.purchaseToken.fingerprint()
            return PlayPurchaseStagingPolicy.shouldStage(
                productType = type,
                acknowledged = purchase.isAcknowledged,
                completedLocally = fingerprint in completedPurchaseFingerprints,
                reconcileAcknowledgedSubscription = reconcileAcknowledgedSubscriptions,
                reconciliationThrottled =
                    subscriptionReconciledAtMillis[fingerprint]?.let { reconciledAt ->
                        clock.millis() - reconciledAt < SUBSCRIPTION_RECONCILIATION_COOLDOWN_MILLIS
                    } == true,
            )
        }

        private fun recordCompletedPurchase(purchase: PendingPlayPurchase) {
            val fingerprint = purchase.purchaseToken.fingerprint()
            completedPurchaseFingerprints += fingerprint
            if (purchase.productType == PlayProductType.SUBSCRIPTION && purchase.reconciliationOnly) {
                subscriptionReconciledAtMillis[fingerprint] = clock.millis()
            }
        }

        private suspend fun reconcileAlreadyOwnedSubscription() {
            val subscriptionProductId = catalog?.subscription?.productId ?: return
            val recovery = recoverPurchases(reconcileAcknowledgedSubscriptions = true)
            when {
                subscriptionProductId in recovery.deliveredProductIds -> Unit
                subscriptionProductId in recovery.inactiveSubscriptionProductIds -> Unit
                else ->
                    mutableEvents.emit(
                        PlayPurchaseEvent.OwnedSubscriptionNeedsSync(subscriptionProductId),
                    )
            }
        }

        private suspend fun storePurchased(
            purchase: com.android.billingclient.api.Purchase,
            productId: String,
            type: PlayProductType,
            owner: PlayPurchaseOwner,
            reconciliationOnly: Boolean,
        ) {
            if (!purchaseOwnerResolver.owns(owner)) {
                mutableEvents.emit(PlayPurchaseEvent.Failed(ACCOUNT_CHANGED_MESSAGE))
                return
            }
            val entry =
                PendingPlayPurchase(
                    environment = environment.name,
                    accountId = owner.accountId,
                    purchaseToken = purchase.purchaseToken,
                    productId = productId,
                    productType = type,
                    createdAtEpochMillis = clock.millis(),
                    reconciliationOnly = reconciliationOnly,
                )
            if (reconciliationOnly) {
                outbox.replaceReconciliationSubscription(entry)
            } else {
                outbox.putIfAbsent(entry)
            }
        }

        private suspend fun startConnection(): BillingResult =
            suspendCancellableCoroutine { continuation ->
                billingClient.startConnection(
                    object : BillingClientStateListener {
                        override fun onBillingSetupFinished(result: BillingResult) {
                            if (continuation.isActive) continuation.resume(result)
                        }

                        override fun onBillingServiceDisconnected() {
                            invalidateOffers()
                            purchaseRecoveryCoalescer.clear()
                        }
                    },
                )
            }

        private fun ProductDetails.toOffer(canonical: GooglePlayCatalog): PlayStoreOffer? =
            when (productType) {
                BillingClient.ProductType.SUBS -> {
                    val configured =
                        subscriptionOfferDetails.orEmpty().firstOrNull {
                            it.basePlanId == canonical.subscription.basePlanId
                        } ?: return null
                    val phase = configured.pricingPhases.pricingPhaseList.lastOrNull() ?: return null
                    PlayStoreOffer(
                        productId,
                        PlayProductType.SUBSCRIPTION,
                        title,
                        description,
                        phase.formattedPrice,
                        configured.basePlanId,
                        canonical.subscription.planCode,
                    )
                }
                BillingClient.ProductType.INAPP -> {
                    val price = oneTimePurchaseOfferDetails?.formattedPrice ?: return null
                    PlayStoreOffer(productId, PlayProductType.ONE_TIME, title, description, price)
                }
                else -> null
            }

        private companion object {
            const val SUBSCRIPTION_RECONCILIATION_COOLDOWN_MILLIS = 30_000L
            const val ACCOUNT_CHANGED_MESSAGE = "Your account changed before Google Play could start the purchase. Try again."
        }
    }

internal object PlayPurchaseRecoveryCoalescingPolicy {
    private const val WINDOW_MILLIS = 1_500L

    fun isFresh(
        completedAtMillis: Long,
        nowMillis: Long,
    ): Boolean = nowMillis >= completedAtMillis && nowMillis - completedAtMillis < WINDOW_MILLIS
}

internal data class RecoveryWork(
    val reconcileAcknowledgedSubscriptions: Boolean = false,
    val refreshOverview: Boolean = false,
)

internal class PlayPurchaseRecoveryCoalescer(
    private val clock: Clock,
) {
    private var lastAuthority: PlayPurchaseSessionAuthority? = null
    private var lastCompletedAtMillis: Long? = null
    private var lastResult: PlayPurchaseRecoveryResult? = null

    private var lastWork: RecoveryWork? = null

    fun recent(
        authority: PlayPurchaseSessionAuthority?,
        work: RecoveryWork = RecoveryWork(),
    ): PlayPurchaseRecoveryResult? {
        if (authority == null || authority != lastAuthority || work != lastWork) return null
        val completedAt = lastCompletedAtMillis ?: return null
        return lastResult.takeIf {
            PlayPurchaseRecoveryCoalescingPolicy.isFresh(completedAt, clock.millis())
        }
    }

    fun record(
        result: PlayPurchaseRecoveryResult,
        authority: PlayPurchaseSessionAuthority?,
        work: RecoveryWork = RecoveryWork(),
    ): PlayPurchaseRecoveryResult {
        clear()
        if (authority != null && result.available) {
            lastWork = work
            lastAuthority = authority
            lastCompletedAtMillis = clock.millis()
            lastResult = result
        }
        return result
    }

    fun clear() {
        lastAuthority = null
        lastWork = null
        lastCompletedAtMillis = null
        lastResult = null
    }
}

private data class PlayPurchaseOwnerCapture(
    val owner: PlayPurchaseOwner?,
    val unavailableMessage: String?,
)

private fun Outcome<PlayPurchaseOwner>.toOwnerCapture(): PlayPurchaseOwnerCapture =
    when (this) {
        is Outcome.Success -> PlayPurchaseOwnerCapture(value, null)
        is Outcome.Failure -> PlayPurchaseOwnerCapture(null, error.message)
    }

private class PlayPurchaseRecoveryAccumulator(
    private val unavailableMessage: String?,
    private val clock: Clock,
) {
    private val recognized = mutableSetOf<String>()
    private val pending = mutableSetOf<String>()
    private val staged = mutableSetOf<String>()
    val delivered = mutableSetOf<String>()
    val inactiveSubscriptions = mutableSetOf<String>()
    val unverifiedSubscriptions = mutableSetOf<String>()
    private val verificationRetryAt = mutableMapOf<String, Instant>()
    val authorizationBlocked = mutableSetOf<String>()

    fun recordVerificationDelay(
        productId: String,
        retryAfterMillis: Long,
    ) {
        verificationRetryAt[productId] = clock.instant().plusMillis(retryAfterMillis)
    }

    fun record(purchase: HandledPurchase) {
        if (purchase.ownershipEvidence) recognized += purchase.productId
        if (purchase.pending) pending += purchase.productId
        if (purchase.staged) staged += purchase.productId
    }

    fun inactiveOnly(): Set<String> =
        PlayPurchaseRecoveryOwnershipPolicy.inactiveOnly(
            inactiveSubscriptions = inactiveSubscriptions,
            deliveredProducts = delivered,
        )

    fun result(
        inactiveOnly: Set<String>,
        hadPendingDelivery: Boolean,
    ): PlayPurchaseRecoveryResult =
        PlayPurchaseRecoveryResult(
            recognizedProductIds = recognized - inactiveOnly,
            pendingProductIds = pending,
            stagedProductIds = staged,
            deliveredProductIds = delivered,
            inactiveSubscriptionProductIds = inactiveOnly,
            unverifiedSubscriptionProductIds = unverifiedSubscriptions - inactiveOnly - delivered,
            verificationRetryAt = verificationRetryAt - inactiveOnly - delivered,
            unavailableMessage = unavailableMessage,
            authorizationBlockedProductIds = authorizationBlocked,
            hadPendingDelivery = hadPendingDelivery,
        )
}

private fun selectRelevantPurchases(
    purchases: List<com.android.billingclient.api.Purchase>,
    catalog: GooglePlayCatalog,
    owner: PlayPurchaseOwner,
): List<com.android.billingclient.api.Purchase> =
    PlayPurchaseSelectionPolicy.select(
        purchases.mapNotNull { purchase ->
            val matchesOwner = purchase.accountIdentifiers?.obfuscatedAccountId == owner.obfuscatedAccountId
            val productId = purchase.products.singleOrNull().takeIf { matchesOwner } ?: return@mapNotNull null
            val type = catalog.productType(productId) ?: return@mapNotNull null
            PlayPurchaseSelectionCandidate(purchase, productId, type, purchase.purchaseTime)
        },
    )

private fun GooglePlayCatalog.productType(productId: String): PlayProductType? =
    when {
        productId == subscription.productId -> PlayProductType.SUBSCRIPTION
        creditPacks.any { it.productId == productId } -> PlayProductType.ONE_TIME
        else -> null
    }

private suspend fun recordDeferredPurchase(
    purchase: PendingPlayPurchase,
    reason: PlayPurchaseDeferralReason,
    unverifiedSubscriptions: MutableSet<String>,
    events: MutableSharedFlow<PlayPurchaseEvent>,
) {
    if (purchase.productType == PlayProductType.SUBSCRIPTION && purchase.reconciliationOnly) {
        unverifiedSubscriptions += purchase.productId
    } else {
        events.emit(PlayPurchaseEvent.DeliveryDeferred(purchase.productId, reason))
    }
}

private fun String.fingerprint(): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(byte) }

private const val REFRESH_OFFERS_MESSAGE = "Google Play offers changed. Refresh Billing to review current prices."

private data class HandledPurchase(
    val productId: String,
    val pending: Boolean,
    val staged: Boolean,
    val ownershipEvidence: Boolean,
)

internal data class PlayPurchaseOwner(
    val accountId: Int,
    val sessionGeneration: Long,
    val obfuscatedAccountId: String,
)

internal data class PlayPurchaseSessionAuthority(
    val accountId: Int,
    val sessionGeneration: Long,
)

@Singleton
internal class PlayPurchaseOwnerResolver
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val billingRepository: BillingRepository,
    ) {
        private val captureMutex = Mutex()
        private var cachedOwner: PlayPurchaseOwner? = null

        suspend fun captureForRecovery(hasPurchases: Boolean): Outcome<PlayPurchaseOwner>? = if (hasPurchases) capture() else null

        suspend fun capture(): Outcome<PlayPurchaseOwner> =
            captureMutex.withLock {
                val authority = currentAuthority() ?: return@withLock accountChanged()
                cachedOwner?.takeIf(::owns)?.let { return@withLock Outcome.Success(it) }
                val context =
                    when (val result = billingRepository.purchaseContext()) {
                        is Outcome.Success -> result.value
                        is Outcome.Failure -> return@withLock result
                    }
                val owner = PlayPurchaseOwner(authority.accountId, authority.sessionGeneration, context.obfuscatedAccountId)
                return if (owns(owner)) {
                    cachedOwner = owner
                    Outcome.Success(owner)
                } else {
                    accountChanged()
                }
            }

        fun owns(owner: PlayPurchaseOwner): Boolean =
            currentAuthority()?.let { authority ->
                authority.accountId == owner.accountId && authority.sessionGeneration == owner.sessionGeneration
            } == true

        fun currentAuthority(): PlayPurchaseSessionAuthority? {
            val generationBefore = sessionRepository.generation
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return null
            val generationAfter = sessionRepository.generation
            return if (generationBefore == generationAfter) {
                PlayPurchaseSessionAuthority(session.user.id, generationAfter)
            } else {
                null
            }
        }

        private fun accountChanged(): Outcome.Failure =
            Outcome.Failure(
                AppError.Authentication(ACCOUNT_CHANGED_MESSAGE, terminal = false),
            )

        private companion object {
            const val ACCOUNT_CHANGED_MESSAGE = "Your account changed before Google Play could start the purchase. Try again."
        }
    }
