@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.billing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.ui.LoadingState
import kotlinx.coroutines.launch

@Composable
@Suppress("LongParameterList")
fun BillingScreen(
    state: BillingUiState,
    canPurchase: (PlayStoreOffer) -> Boolean,
    onPurchase: (String) -> Unit,
    onManage: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    independentServer: Boolean = false,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Scaffold(
        modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { BillingTopBar(onBack) },
    ) { padding ->
        if (state.loading && state.overview == null) {
            LoadingState("Loading billing", Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "loading") {
                if (state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(0.dp))
            }
            if (independentServer) {
                item(key = "server-plan") { ServerPlanCard(state) }
            } else {
                item(key = "subscription") { SubscriptionCard(state, onManage) }
                item(key = "plans") { PlanComparisonSection(state) }
            }
            item(key = "entitlements") { EntitlementsCard(state, independentServer) }
            item(key = "credits") { CreditsCard(state, independentServer) }
            item(key = "storage") { StorageCard(state) }
            if (!independentServer) {
                item(key = "play-subscription") { PlaySubscriptionSection(state, onPurchase, onRefresh, onManage) }
                item(key = "credit-packs") {
                    AiCreditPackSection(
                        state = state,
                        canPurchase = canPurchase,
                        onPurchase = onPurchase,
                        onRefresh = onRefresh,
                        onViewPersonal = { scope.launch { listState.animateScrollToItem(PLAN_COMPARISON_INDEX) } },
                    )
                }
            }
            state.message?.let { message ->
                item { Text(message, color = MaterialTheme.colorScheme.primary) }
            }
            item {
                OutlinedButton(onClick = onRefresh, Modifier.fillMaxWidth(), enabled = !state.loading && !state.refreshing) {
                    Text("Refresh billing")
                }
            }
            item {
                Spacer(Modifier.padding(bottom = 4.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BillingTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text("Billing") },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
        },
    )
}

// Independent catalogs need not have the hosted Personal tier or Google Play products.
@Composable
private fun ServerPlanCard(state: BillingUiState) {
    val overview = state.overview
    val code = overview?.currentServerPlanCode
    val tiers = BillingPresentationPolicy.serverPlans(overview)
    val current = tiers.firstOrNull { it.current }
    val status = overview?.status
    val period = BillingPresentationPolicy.period(status)
    BillingCard("Current plan") {
        KeyValueRow("Plan", current?.name ?: serverPlanLabel(code))
        current?.priceLabel?.takeIf(String::isNotBlank)?.let { KeyValueRow("Catalog price", it) }
        period?.let {
            KeyValueRow("Status", if (status?.subscriptionStatus == "none") "No active subscription" else it.status)
        }
        period?.period?.let { KeyValueRow("Current period", it) }
        period?.renewal?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("Contact your server administrator to manage your plan.", style = MaterialTheme.typography.bodySmall)
    }
    OtherServerPlans(tiers.filterNot { it.current })
}

private fun serverPlanLabel(code: String?): String = code?.takeIf(String::isNotBlank)?.replaceFirstChar { it.titlecase() } ?: "Unavailable"

@Composable
private fun OtherServerPlans(others: List<BillingPlanPresentation>) {
    if (others.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        BillingCard("Other server plans") {
            others.forEachIndexed { index, plan ->
                if (index > 0) HorizontalDivider()
                Text(plan.name, style = MaterialTheme.typography.titleSmall)
                if (plan.priceLabel.isNotBlank()) Text(plan.priceLabel, style = MaterialTheme.typography.labelMedium)
                plan.description?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                plan.benefits.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun SubscriptionCard(
    state: BillingUiState,
    onManage: () -> Unit,
) {
    val status = state.overview?.status
    val management = BillingManagementPolicy.presentation(status)
    val subscription = BillingPresentationPolicy.currentSubscription(state.overview)
    BillingCard("Current subscription") {
        KeyValueRow("Plan", subscription.planName)
        KeyValueRow("Status", subscription.status)
        subscription.provider?.let { KeyValueRow("Provider", it.toProviderLabel()) }
        subscription.period?.let { KeyValueRow("Current period", it) }
        subscription.renewal?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text(management.label, style = MaterialTheme.typography.bodySmall)
        management.actionLabel?.let { label ->
            OutlinedButton(onClick = onManage, enabled = !state.managementOpening && state.managementUrl == null) {
                Text(if (state.managementOpening) "Opening billing…" else label)
            }
            state.managementError?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PlanComparisonSection(state: BillingUiState) {
    val plans = state.comparisonPlans()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BillingCard("Compare plans") {
            if (plans.isEmpty()) {
                Text("Plan details are unavailable until Billing is refreshed.")
            } else {
                plans.forEachIndexed { index, plan ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(plan.name, style = MaterialTheme.typography.titleSmall)
                            Text(plan.priceLabel, style = MaterialTheme.typography.labelMedium)
                        }
                        if (plan.current) AssistChip(onClick = {}, label = { Text("Current") })
                    }
                    plan.description?.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    plan.benefits.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    if (index != plans.lastIndex) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
            }
        }
        if (plans.isNotEmpty()) {
            Text(
                text =
                    "Built independently. Supported by subscribers.\n" +
                        "Choosing Personal helps support ongoing development and improvements to Kanban Tasker.",
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EntitlementsCard(
    state: BillingUiState,
    independentServer: Boolean,
) {
    val rows = BillingPresentationPolicy.entitlementFeatures(state.overview, independentServer)
    BillingCard("Features and limits") {
        if (rows.isEmpty()) {
            Text("Feature limits are unavailable until Billing is refreshed.")
        } else {
            rows.forEach { KeyValueRow(it.label, it.value) }
        }
    }
}

@Composable
private fun CreditsCard(
    state: BillingUiState,
    independentServer: Boolean,
) {
    val credits = state.overview?.aiCredits
    BillingCard("AI credits") {
        BillingPresentationPolicy.creditLines(credits).forEach { (label, value) -> KeyValueRow(label, value) }
        BillingPresentationPolicy.refreshLabel(credits, independentServer = independentServer)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        if (credits == null) Text("Credit details are unavailable until Billing is refreshed.")
    }
}

@Composable
private fun StorageCard(state: BillingUiState) {
    val storage = state.overview?.storageUsage
    BillingCard("Attachment storage") {
        if (storage?.attachmentsEnabled == false) {
            Text("Attachment uploads are not included in the current plan.")
        }
        BillingPresentationPolicy.storageLines(storage).forEach { (label, value) -> KeyValueRow(label, value) }
        storage?.percentUsed?.let {
            LinearProgressIndicator(
                progress = { (it / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (storage == null) Text("Storage details are unavailable until Billing is refreshed.")
    }
}

@Composable
internal fun BillingCard(
    title: String,
    content: @Composable () -> Unit,
) {
    OutlinedCard(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun KeyValueRow(
    label: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun String.toProviderLabel(): String =
    when (trim().lowercase()) {
        "google_play" -> "Google Play"
        "apple" -> "Apple App Store"
        "stripe" -> "Stripe"
        "paypal" -> "PayPal"
        else -> replace('_', ' ').replaceFirstChar(Char::uppercase)
    }

private const val PLAN_COMPARISON_INDEX = 2
