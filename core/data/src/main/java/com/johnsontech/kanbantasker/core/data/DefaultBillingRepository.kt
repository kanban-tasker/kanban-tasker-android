package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog
import com.johnsontech.kanbantasker.core.model.GooglePlayCreditPack
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult
import com.johnsontech.kanbantasker.core.model.GooglePlaySubscriptionProduct
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.network.BillingPortalRequest
import com.johnsontech.kanbantasker.core.network.GooglePlayPurchaseVerifyRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultBillingRepository
    @Inject
    constructor(
        private val accessRepository: AccessRepository,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
        private val playCheckout: PlayCheckoutRequests,
        @ApplicationScope scope: CoroutineScope,
    ) : BillingRepository {
        private val mutableOverview = MutableStateFlow<BillingOverview?>(null)
        override val overview: StateFlow<BillingOverview?> = mutableOverview.asStateFlow()

        init {
            scope.launch {
                accessRepository.state.collect { access ->
                    when (access) {
                        is AccessState.Granted -> mutableOverview.value = access.overview
                        AccessState.Loading -> Unit
                        is AccessState.Denied,
                        is AccessState.Unavailable,
                        -> mutableOverview.value = null
                    }
                }
            }
        }

        override suspend fun refresh(): Outcome<BillingOverview> =
            accessRepository.refresh().also { outcome ->
                if (outcome is Outcome.Success) mutableOverview.value = outcome.value
            }

        override suspend fun playCatalog(): Outcome<GooglePlayCatalog> =
            support.call {
                val wire = api.googlePlayCatalog()
                val subscription = wire.items.single { it.productType == PlayProductType.SUBSCRIPTION.wireValue }
                GooglePlayCatalog(
                    packageName = wire.packageName,
                    subscription =
                        GooglePlaySubscriptionProduct(
                            planCode = subscription.planCode,
                            productId = subscription.productId,
                            basePlanId = requireNotNull(subscription.basePlanId),
                        ),
                    creditPacks =
                        wire.items.filter { it.productType == PlayProductType.ONE_TIME.wireValue }.map { item ->
                            GooglePlayCreditPack(
                                packCode = item.planCode,
                                productId = item.productId,
                                credits = requireNotNull(item.creditAmount),
                            )
                        },
                )
            }

        override suspend fun purchaseContext(): Outcome<GooglePlayPurchaseContext> =
            playCheckout.call {
                api.googlePlayPurchaseContext()
            }

        override suspend fun verifyPurchase(
            token: String,
            productId: String,
            type: PlayProductType,
        ): Outcome<GooglePlayPurchaseResult> =
            playCheckout.call {
                val wire = api.verifyGooglePlayPurchase(GooglePlayPurchaseVerifyRequest(token, productId, type.wireValue))
                GooglePlayPurchaseResult(
                    verificationStatus = wire.status,
                    fulfilled = wire.fulfilled,
                    finalizationStatus = wire.finalizationStatus,
                    subscriptionEntitled = wire.subscriptionEntitled == true,
                    creditsGranted = wire.creditGrant?.creditsGranted ?: 0,
                )
            }

        override suspend fun managementUrl(returnUrl: String): Outcome<String?> =
            support.call {
                api.billingPortal(BillingPortalRequest(returnUrl)).portalUrl
            }
    }
