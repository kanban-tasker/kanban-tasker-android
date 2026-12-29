package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.model.AttachmentStorageUsage
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingPlan
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.PlayProductType
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

data class BillingPlanPresentation(
    val planCode: String,
    val name: String,
    val description: String?,
    val current: Boolean,
    val priceLabel: String,
    val benefits: List<String>,
)

data class BillingFeaturePresentation(
    val key: String,
    val label: String,
    val value: String,
)

data class BillingPeriodPresentation(
    val status: String,
    val period: String?,
    val renewal: String?,
)

data class BillingCurrentSubscriptionPresentation(
    val planName: String,
    val status: String,
    val provider: String? = null,
    val period: String? = null,
    val renewal: String? = null,
)

data class PlaySubscriptionDeliveryState(
    val ownedProductIds: Set<String> = emptySet(),
    val unverifiedProductIds: Set<String> = emptySet(),
    val authorizationBlockedProductIds: Set<String> = emptySet(),
    val verificationRetryAt: Map<String, Instant> = emptyMap(),
)

data class BillingSubscribePresentation(
    val visible: Boolean,
    val enabled: Boolean,
    val productId: String? = null,
    val label: String = "Subscribe to Personal",
    val reason: String? = null,
)

enum class AiCreditPurchaseState {
    CHECKING,
    UNAVAILABLE,
    REQUIRES_PERSONAL,
    ELIGIBLE_WITHOUT_OFFERS,
    ELIGIBLE_WITH_OFFERS,
}

data class AiCreditPurchasePresentation(
    val state: AiCreditPurchaseState,
    val offers: List<PlayStoreOffer> = emptyList(),
    val message: String,
)

object BillingPresentationPolicy {
    fun plans(
        overview: BillingOverview?,
        locale: Locale = Locale.getDefault(),
        eligibleOffer: PlayStoreOffer? = null,
    ): List<BillingPlanPresentation> {
        val currentPlan = (overview?.entitlements?.planCode ?: overview?.status?.planCode).normalizedPlan()
        return overview
            ?.plans
            .orEmpty()
            .mapNotNull { plan -> plan.toComparablePlan() }
            .sortedBy { it.first.order }
            .map { plan ->
                val (kind, source) = plan
                BillingPlanPresentation(
                    planCode = source.planCode,
                    name = kind.displayName,
                    description = source.description,
                    current = kind.matches(currentPlan),
                    priceLabel = source.toPriceLabel(kind, locale, eligibleOffer),
                    benefits = source.planBenefits(source.features.toFeatureRows(), locale),
                )
            }
    }

    // Catalog metadata is for comparison only. Access always comes from the current entitlements.
    fun serverPlans(
        overview: BillingOverview?,
        locale: Locale = Locale.getDefault(),
    ): List<BillingPlanPresentation> {
        if (overview == null || overview.unmetered || !overview.consistentBilling) return emptyList()
        val currentCode = overview.currentServerPlanCode
        return overview.plans.mapNotNull { source ->
            if (!source.isServerTier()) return@mapNotNull null
            BillingPlanPresentation(
                planCode = source.planCode,
                name = source.displayName.trim().ifEmpty { source.planCode.toCustomerLabel() },
                description = source.description,
                current = source.planCode == currentCode,
                priceLabel = source.formattedCatalogPrice(locale).orEmpty(),
                benefits = source.serverFeatures.toFeatureRows(independentServer = true).map { "${it.label}: ${it.value}" },
            )
        }
    }

    fun entitlementFeatures(
        overview: BillingOverview?,
        independentServer: Boolean = false,
    ): List<BillingFeaturePresentation> =
        overview
            ?.entitlements
            ?.features
            .orEmpty()
            .toFeatureRows(independentServer)

    fun period(
        status: BillingStatus?,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): BillingPeriodPresentation? {
        status ?: return null
        val start = status.currentPeriodStart.formatDate(zoneId)
        val end =
            if (status.hasComplimentaryAccess) {
                status.accessExpiresAt.formatDate(zoneId)
            } else {
                status.currentPeriodEnd.formatDate(zoneId)
            }
        return BillingPeriodPresentation(
            status = status.subscriptionStatus.toCustomerLabel(),
            period = billingPeriodLabel(start, end),
            renewal = status.renewalLabel(end),
        )
    }

    fun currentSubscription(overview: BillingOverview?): BillingCurrentSubscriptionPresentation {
        val effectivePlan = (overview?.entitlements?.planCode ?: overview?.status?.planCode).normalizedPlan()
        if (effectivePlan == "free") {
            return BillingCurrentSubscriptionPresentation(
                planName = "Free Cloud",
                status = "No active subscription",
            )
        }
        val status = overview?.status
        val period = period(status)
        return BillingCurrentSubscriptionPresentation(
            planName = effectivePlan.toPlanName(),
            status = period?.status ?: "Active",
            provider = status?.provider?.takeIf(String::isNotBlank),
            period = period?.period,
            renewal = period?.renewal,
        )
    }

    fun subscribe(
        overview: BillingOverview?,
        playState: PlayStoreState,
        offers: List<PlayStoreOffer>,
        delivery: PlaySubscriptionDeliveryState = PlaySubscriptionDeliveryState(),
    ): BillingSubscribePresentation {
        val status = overview?.status
        val isFree = status?.planCode.normalizedPlan() == "free"
        if (!isFree || !BillingManagementPolicy.canPurchase(status, isOneTime = false)) {
            return BillingSubscribePresentation(
                visible = false,
                enabled = false,
                reason = BillingManagementPolicy.presentation(status).label,
            )
        }
        val offer = offers.firstOrNull { it.productType == PlayProductType.SUBSCRIPTION }
        return when {
            offer?.productId in delivery.authorizationBlockedProductIds ->
                BillingSubscribePresentation(
                    visible = true,
                    enabled = false,
                    productId = offer?.productId,
                    label = "Needs attention",
                    reason =
                        "This test purchase requires authorization for this Kanban account. " +
                            "After authorization is corrected, refresh billing to retry delivery. Do not purchase again.",
                )
            offer?.productId in delivery.ownedProductIds ->
                BillingSubscribePresentation(
                    visible = true,
                    enabled = false,
                    productId = offer?.productId,
                    label = "Personal subscription owned",
                    reason =
                        "Google Play still considers this subscription owned, but Personal access is not active yet. " +
                            "You will not be charged again.",
                )
            offer?.productId in delivery.unverifiedProductIds ->
                BillingSubscribePresentation(
                    visible = true,
                    enabled = false,
                    productId = offer?.productId,
                    label = "Checking Google Play",
                    reason = verificationRetryMessage(delivery.verificationRetryAt[offer?.productId]),
                )
            else -> playSubscriptionOffer(playState, offer)
        }
    }

    fun aiCreditPurchases(
        overview: BillingOverview?,
        playState: PlayStoreState,
        offers: List<PlayStoreOffer>,
        loading: Boolean,
    ): AiCreditPurchasePresentation {
        aiCreditGate(overview, loading)?.let { return it }
        val creditOffers = offers.filter { it.productType == PlayProductType.ONE_TIME }
        return when {
            playState == PlayStoreState.Connecting ->
                AiCreditPurchasePresentation(AiCreditPurchaseState.CHECKING, message = "Connecting to Google Play.")
            playState == PlayStoreState.Disabled ->
                AiCreditPurchasePresentation(
                    AiCreditPurchaseState.ELIGIBLE_WITHOUT_OFFERS,
                    message = "Credit packs are disabled in development builds.",
                )
            playState is PlayStoreState.Unavailable ->
                AiCreditPurchasePresentation(AiCreditPurchaseState.UNAVAILABLE, message = playState.message)
            creditOffers.isEmpty() ->
                AiCreditPurchasePresentation(
                    AiCreditPurchaseState.ELIGIBLE_WITHOUT_OFFERS,
                    message = "Google Play has not returned current credit-pack offers.",
                )
            else ->
                AiCreditPurchasePresentation(
                    AiCreditPurchaseState.ELIGIBLE_WITH_OFFERS,
                    offers = creditOffers,
                    message = "Choose a one-time AI credit pack.",
                )
        }
    }

    fun storageLines(storage: AttachmentStorageUsage?): List<Pair<String, String>> =
        storage
            ?.let {
                listOf(
                    "Used" to formatBytes(it.usedBytes),
                    "Reserved" to formatBytes(it.reservedBytes),
                    "Total" to (it.limitBytes?.let(::formatBytes) ?: "Unlimited"),
                    "Available" to (it.availableBytes?.let(::formatBytes) ?: "Unlimited"),
                )
            }.orEmpty()

    fun creditLines(credits: BillingAiCredits?): List<Pair<String, String>> =
        credits
            ?.let {
                val currentGranted =
                    it.currentPeriodIncludedGranted.takeIf { granted -> granted > 0 }
                        ?: it.monthlyIncludedAmount
                val totalIncluded =
                    if (it.rolloverEnabled) {
                        it.totalIncludedRemaining
                    } else {
                        maxOf(it.totalIncludedRemaining, it.monthlyIncludedRemaining)
                    }
                val includedLines =
                    if (!it.aiEnabled && totalIncluded > 0) {
                        listOf("Saved included credits" to totalIncluded.toString())
                    } else {
                        listOf(
                            "Included balance" to totalIncluded.toString(),
                            "  This period" to "${it.monthlyIncludedRemaining} of $currentGranted",
                        ) +
                            listOfNotNull(
                                ("  Rolled over" to it.rolledOverIncludedRemaining.toString())
                                    .takeIf { _ -> it.rolloverEnabled },
                            )
                    }
                includedLines +
                    listOf(
                        "Purchased" to it.purchasedRemaining.toString(),
                        "Bonus" to it.bonusRemaining.toString(),
                        "Other" to it.otherRemaining.toString(),
                        "Used (all time)" to it.used.toString(),
                        "Reserved" to it.reserved.toString(),
                        "Total available" to it.totalRemaining.toString(),
                    )
            }.orEmpty()

    fun refreshLabel(
        credits: BillingAiCredits?,
        zoneId: ZoneId = ZoneId.systemDefault(),
        independentServer: Boolean = false,
    ): String? {
        credits ?: return null
        if (!credits.aiEnabled && maxOf(credits.totalIncludedRemaining, credits.monthlyIncludedRemaining) > 0) {
            return if (independentServer) {
                "Available again when your plan includes AI."
            } else {
                "Available again when Personal is active."
            }
        }
        val date = (credits.nextIncludedGrantAt ?: credits.refreshesAt).formatDate(zoneId)
        val next = date?.let { "Next ${credits.monthlyIncludedAmount} credits on $it." }
        val rollover = "Unused included credits roll over."
        return listOfNotNull(next, rollover.takeIf { credits.rolloverEnabled }).joinToString("\n").ifBlank { null }
    }

    private fun Map<String, JsonElement>.toFeatureRows(independentServer: Boolean = false): List<BillingFeaturePresentation> =
        entries
            .sortedWith(compareBy({ FEATURE_ORDER.indexOf(it.key).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }, { it.key }))
            .map { (key, value) ->
                BillingFeaturePresentation(
                    key = key,
                    label = FEATURE_LABELS[key] ?: key.toCustomerLabel(),
                    value = if (independentServer) value.serverLimitLabel(key) ?: value.toCustomerValue() else value.toCustomerValue(),
                )
            }

    private fun JsonElement.toCustomerValue(): String =
        when (this) {
            is JsonNull -> "Unlimited"
            is JsonPrimitive -> toPrimitiveCustomerValue()
            else -> toString()
        }

    private fun JsonPrimitive.toPrimitiveCustomerValue(): String =
        booleanOrNull?.let { if (it) "Included" else "Not included" }
            ?: longOrNull?.let(::formatCustomerLimit)
            ?: content.toCustomerLabel()

    private val FEATURE_ORDER =
        listOf(
            "workspace_access",
            "max_workspaces",
            "max_boards",
            "max_tasks",
            "max_lists",
            "max_list_items",
            "attachments.enabled",
            "attachments.storage_bytes",
            "ai_assistant",
            "usage.ai_credits.monthly",
            "usage.ai_credits.rollover",
            "integrations.microsoft_todo",
        )

    private val FEATURE_LABELS =
        mapOf(
            "workspace_access" to "Cloud workspace access",
            "max_workspaces" to "Workspaces",
            "max_boards" to "Boards per account",
            "max_tasks" to "Tasks total per account",
            "max_lists" to "Lists per account",
            "max_list_items" to "List items per account",
            "attachments.enabled" to "Attachments",
            "attachments.storage_bytes" to "Attachment storage",
            "ai_assistant" to "Kora AI",
            "usage.ai_credits.monthly" to "Included AI credits per billing period",
            "usage.ai_credits.rollover" to "Unused credits roll over",
            "integrations.microsoft_todo" to "Microsoft To Do import",
        )
}

private fun playSubscriptionOffer(
    playState: PlayStoreState,
    offer: PlayStoreOffer?,
): BillingSubscribePresentation =
    when {
        playState == PlayStoreState.Ready && offer != null ->
            BillingSubscribePresentation(
                visible = true,
                enabled = true,
                productId = offer.productId,
                label = "Subscribe to Personal · ${offer.formattedPrice}",
            )
        playState == PlayStoreState.Disabled ->
            BillingSubscribePresentation(
                visible = true,
                enabled = false,
                reason = "Google Play purchases are disabled in development builds.",
            )
        playState == PlayStoreState.Connecting ->
            BillingSubscribePresentation(
                visible = true,
                enabled = false,
                reason = "Connecting to Google Play.",
            )
        playState is PlayStoreState.Unavailable ->
            BillingSubscribePresentation(
                visible = true,
                enabled = false,
                reason = playState.message,
            )
        else ->
            BillingSubscribePresentation(
                visible = true,
                enabled = false,
                reason = "Google Play has not returned a current Personal subscription price. Retry.",
            )
    }

private fun String.toCustomerLabel(): String =
    trim()
        .replace('.', ' ')
        .replace('_', ' ')
        .replace('-', ' ')
        .split(Regex("\\s+"))
        .filter(String::isNotBlank)
        .joinToString(" ") { word -> word.replaceFirstChar(Char::uppercase) }

private fun String?.normalizedPlan(): String = orEmpty().trim().lowercase().ifBlank { "free" }

private fun String.toPlanName(): String =
    when (this) {
        "personal", "personal_monthly" -> "Personal"
        else ->
            replace('_', ' ')
                .split(Regex("\\s+"))
                .filter(String::isNotBlank)
                .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    }

private fun verificationRetryMessage(retryAt: Instant?): String {
    if (retryAt == null) return "Google Play subscription status could not be verified yet. Retry in a moment."
    // An absolute time stays useful on an open screen. Round up to avoid retrying before the deadline.
    val localTime = retryAt.plusMillis(999).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM))
    return "Too many verification attempts. Tap Retry after $localTime. No new purchase is needed."
}

private fun InstantValue?.formatDate(zoneId: ZoneId): String? =
    this
        ?.value
        ?.atZone(zoneId)
        ?.toLocalDate()
        ?.format(DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.getDefault()))

private fun aiCreditGate(
    overview: BillingOverview?,
    loading: Boolean,
): AiCreditPurchasePresentation? {
    val aiEnabled =
        (overview?.entitlements?.features?.get("ai_assistant") as? JsonPrimitive)
            ?.booleanOrNull
    return when {
        overview == null && loading ->
            AiCreditPurchasePresentation(AiCreditPurchaseState.CHECKING, message = "Checking AI credit access.")
        overview == null || aiEnabled == null ->
            AiCreditPurchasePresentation(
                AiCreditPurchaseState.UNAVAILABLE,
                message = "AI credit access could not be verified. Retry Billing before purchasing.",
            )
        !aiEnabled ->
            AiCreditPurchasePresentation(
                AiCreditPurchaseState.REQUIRES_PERSONAL,
                message = "AI credit packs require the Personal plan.",
            )
        else -> null
    }
}

private fun formatCustomerLimit(number: Long): String =
    when {
        number < 0 -> "Unlimited"
        number >= 1_048_576 && number % 1_048_576 == 0L -> formatBytes(number)
        else -> number.toString()
    }

private fun billingPeriodLabel(
    start: String?,
    end: String?,
): String? =
    when {
        start != null && end != null -> "$start - $end"
        end != null -> "Through $end"
        start != null -> "Started $start"
        else -> null
    }

private enum class ComparablePlanKind(
    val order: Int,
    val displayName: String,
    val codes: Set<String>,
) {
    FREE(0, "Free Cloud", setOf("free")),
    PERSONAL(1, "Personal", setOf("personal", "personal_monthly")),
    ;

    fun matches(planCode: String): Boolean = planCode in codes
}

private fun BillingPlan.toComparablePlan(): Pair<ComparablePlanKind, BillingPlan>? {
    val normalized = planCode.trim().lowercase()
    val kind = ComparablePlanKind.entries.firstOrNull { normalized in it.codes } ?: return null
    return kind to this
}

private fun BillingPlan.toPriceLabel(
    kind: ComparablePlanKind,
    locale: Locale,
    eligibleOffer: PlayStoreOffer?,
): String =
    when (kind) {
        ComparablePlanKind.FREE -> "\$0"
        ComparablePlanKind.PERSONAL ->
            if (eligibleOffer?.planCode == planCode && billingInterval.trim().lowercase() in setOf("month", "monthly")) {
                "${eligibleOffer.formattedPrice}/month"
            } else {
                formattedCatalogPrice(locale) ?: "Monthly"
            }
    }

private fun BillingPlan.formattedCatalogPrice(locale: Locale): String? {
    val amount = unitAmount
    val currencyCode = currency?.trim()?.uppercase()?.takeIf(String::isNotBlank)
    if (amount == null || currencyCode == null) return null
    val price =
        runCatching {
            NumberFormat
                .getCurrencyInstance(locale)
                .apply { currency = Currency.getInstance(currencyCode) }
                .format(amount / 100.0)
        }.getOrNull() ?: return null
    val interval =
        when (billingInterval.trim().lowercase()) {
            "month", "monthly" -> "/month"
            "year", "yearly", "annual" -> "/year"
            else -> ""
        }
    return "$price$interval"
}

private fun formatBytes(value: Long): String =
    when {
        value >= 1_073_741_824 -> "%.1f GB".format(Locale.US, value / 1_073_741_824.0)
        value >= 1_048_576 -> "%.1f MB".format(Locale.US, value / 1_048_576.0)
        value >= 1024 -> "%.1f KB".format(Locale.US, value / 1024.0)
        else -> "$value B"
    }
