@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.billing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import java.util.Locale

internal fun BillingUiState.playSubscription(): BillingSubscribePresentation =
    BillingPresentationPolicy.subscribe(
        overview,
        playState,
        offers,
        PlaySubscriptionDeliveryState(
            ownedProductIds = playOwnedProductIds,
            unverifiedProductIds = playUnverifiedSubscriptionProductIds,
            verificationRetryAt = playVerificationRetryAt,
            authorizationBlockedProductIds = playAuthorizationBlockedProductIds,
        ),
    )

internal fun BillingUiState.comparisonPlans(locale: Locale = Locale.getDefault()): List<BillingPlanPresentation> {
    val subscription = playSubscription()
    val offer =
        offers.singleOrNull {
            it.productType == PlayProductType.SUBSCRIPTION &&
                it.productId == subscription.productId &&
                !it.basePlanId.isNullOrBlank() &&
                it.formattedPrice.isNotBlank()
        }
    val eligible = subscription.enabled && !loading && !refreshing && purchaseProgress == null
    return BillingPresentationPolicy.plans(overview, locale, offer.takeIf { eligible })
}

@Composable
internal fun PlaySubscriptionSection(
    state: BillingUiState,
    onPurchase: (String) -> Unit,
    onRefresh: () -> Unit,
    onManage: () -> Unit,
) {
    val subscriptionProgress =
        state.purchaseProgress
            ?.takeIf { it.productType == PlayProductType.SUBSCRIPTION }
    val subscribe = state.playSubscription()
    BillingCard("Personal subscription") {
        if (PlaySubscriptionContentPolicy.showOffer(subscriptionProgress)) {
            PlaySubscriptionOffer(subscribe, state, onPurchase, onRefresh, onManage)
        }
        subscriptionProgress?.let { PurchaseProgressRow(it) }
    }
}

internal object PlaySubscriptionContentPolicy {
    fun showOffer(progress: BillingPurchaseProgress?): Boolean = progress == null
}

@Composable
internal fun AiCreditPackSection(
    state: BillingUiState,
    canPurchase: (PlayStoreOffer) -> Boolean,
    onPurchase: (String) -> Unit,
    onRefresh: () -> Unit,
    onViewPersonal: () -> Unit,
) {
    BillingCard("AI credit packs") {
        state.purchaseProgress
            ?.takeIf { it.productType == PlayProductType.ONE_TIME }
            ?.let { PurchaseProgressRow(it) }
        if (state.regionalAvailability?.available != true) {
            Text(
                state.regionalAvailability?.message ?: "Checking Kora regional availability…",
                style = MaterialTheme.typography.bodySmall,
            )
            return@BillingCard
        }
        AvailableCreditOffers(state, canPurchase, onPurchase, onRefresh, onViewPersonal)
    }
}

@Composable
private fun AvailableCreditOffers(
    state: BillingUiState,
    canPurchase: (PlayStoreOffer) -> Boolean,
    onPurchase: (String) -> Unit,
    onRefresh: () -> Unit,
    onViewPersonal: () -> Unit,
) {
    val presentation =
        BillingPresentationPolicy.aiCreditPurchases(
            overview = state.overview,
            playState = state.playState,
            offers = state.offers,
            loading = state.loading || state.refreshing,
        )
    Text(presentation.message, style = MaterialTheme.typography.bodySmall)
    when (presentation.state) {
        AiCreditPurchaseState.CHECKING -> Unit
        AiCreditPurchaseState.REQUIRES_PERSONAL ->
            Button(onClick = onViewPersonal, Modifier.fillMaxWidth()) { Text("View Personal plan") }
        AiCreditPurchaseState.UNAVAILABLE,
        AiCreditPurchaseState.ELIGIBLE_WITHOUT_OFFERS,
        -> OutlinedButton(onClick = onRefresh, enabled = !state.loading && !state.refreshing) { RecoveryActionLabel("Retry") }
        AiCreditPurchaseState.ELIGIBLE_WITH_OFFERS ->
            presentation.offers.forEach { offer ->
                PlayOfferRow(
                    offer = offer,
                    enabled = canPurchase(offer),
                    finalizing = offer.productId in state.playFinalizingConsumableProductIds,
                    authorizationBlocked = offer.productId in state.playAuthorizationBlockedProductIds,
                    onPurchase = onPurchase,
                )
            }
    }
}

@Composable
private fun PurchaseProgressRow(progress: BillingPurchaseProgress) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (progress.stage != BillingPurchaseStage.PENDING_PAYMENT) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = progress.label(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun BillingPurchaseProgress.label(): String =
    when (stage) {
        BillingPurchaseStage.COMPLETING_WITH_PLAY -> "Completing your Google Play purchase..."
        BillingPurchaseStage.PENDING_PAYMENT -> "Waiting for Google Play to confirm payment."
        BillingPurchaseStage.CONFIRMING_ACCESS ->
            if (productType == PlayProductType.SUBSCRIPTION) {
                "Activating Personal..."
            } else {
                "Updating your AI credit balance..."
            }
    }

@Composable
private fun PlaySubscriptionOffer(
    subscribe: BillingSubscribePresentation,
    state: BillingUiState,
    onPurchase: (String) -> Unit,
    onRefresh: () -> Unit,
    onManage: () -> Unit,
) {
    if (!subscribe.visible) {
        Text(
            BillingManagementPolicy.presentation(state.overview?.status).label,
            style = MaterialTheme.typography.bodySmall,
        )
        return
    }
    Button(
        onClick = { subscribe.productId?.let(onPurchase) },
        enabled = subscribe.enabled && !state.loading && !state.refreshing,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(subscribe.label)
    }
    subscribe.reason?.let { reason ->
        Text(reason, style = MaterialTheme.typography.bodySmall)
        if (state.playOwnershipSyncPendingIds.isNotEmpty()) {
            OutlinedButton(onClick = onManage) { Text("Manage in Google Play") }
        }
        OutlinedButton(onClick = onRefresh, enabled = !state.loading && !state.refreshing) { RecoveryActionLabel("Retry") }
    }
}

@Composable
private fun PlayOfferRow(
    offer: PlayStoreOffer,
    enabled: Boolean,
    finalizing: Boolean,
    authorizationBlocked: Boolean,
    onPurchase: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(offer.title, style = MaterialTheme.typography.titleSmall)
            Text(offer.formattedPrice, style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = { onPurchase(offer.productId) }, enabled = enabled) {
            if (finalizing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                when {
                    authorizationBlocked -> "Needs attention"
                    finalizing -> "Finalizing"
                    else -> "Buy"
                },
            )
        }
    }
}
