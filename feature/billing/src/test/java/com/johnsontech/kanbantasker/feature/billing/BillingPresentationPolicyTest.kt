package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.model.AttachmentStorageUsage
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingEntitlements
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingPlan
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.PlayProductType
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class BillingPresentationPolicyTest {
    @Test
    fun `independent server keeps its tiers and uses current entitlements without enabling hosted purchases`() {
        val starter = BillingPlan("free", "Starter", billingInterval = "free")
        val yearly =
            BillingPlan(
                "studio_yearly",
                "Studio",
                billingInterval = "year",
                currency = "USD",
                unitAmount = 7200,
                features = mapOf("max_boards" to JsonPrimitive(14)),
                entitlements = mapOf("max_boards" to JsonPrimitive(99)),
            )
        val backup =
            BillingPlan(
                "other",
                "Team monthly",
                billingInterval = "month",
                entitlements = mapOf("max_tasks" to JsonPrimitive(0)),
            )
        val bundle =
            BillingPlan(
                "credits",
                "Credits",
                billingInterval = "one_time",
                features = mapOf("usage.ai_credits.topup" to JsonPrimitive(20)),
            )
        val overview =
            BillingOverview(
                plans = listOf(starter, yearly, backup, bundle, bundle.copy(billingInterval = "usage")),
                status = BillingStatus("demo", "example", "free", "active"),
                entitlements = BillingEntitlements("demo", "example", "studio_yearly", "active"),
                billingEnabled = true,
            )
        val legacyFree = overview.copy(plans = listOf(starter.copy(billingInterval = "none")))
        assertEquals("Starter", BillingPresentationPolicy.serverPlans(legacyFree).single().name)
        val rows = BillingPresentationPolicy.serverPlans(overview, Locale.US)
        assertEquals(listOf("Starter", "Studio", "Team monthly"), rows.map { it.name })
        assertEquals("Studio", rows.single { it.current }.name)
        assertEquals("\$72.00/year", rows[1].priceLabel)
        assertEquals(listOf("Boards per account: 14"), rows[1].benefits)
        assertEquals(listOf("Tasks total per account: 0"), rows[2].benefits)
        assertTrue(BillingPresentationPolicy.entitlementFeatures(overview).isEmpty())
        assertEquals(listOf("Free Cloud"), BillingPresentationPolicy.plans(overview).map { it.name })
        assertTrue(BillingPresentationPolicy.serverPlans(overview.copy(billingEnabled = false)).isEmpty())
        val disabled = overview.copy(billingEnabled = false, status = overview.status?.copy(subscriptionStatus = "disabled"))
        assertTrue(BillingPresentationPolicy.serverPlans(disabled).isEmpty())
    }

    @Test
    fun `only explicit null means unlimited for independent plan quantities`() {
        val features =
            mapOf(
                "max_tasks" to JsonPrimitive(-1),
                "max_boards" to JsonNull,
                "max_lists" to JsonPrimitive(0),
                "max_workspaces" to JsonPrimitive("12"),
            )
        val overview =
            BillingOverview(
                plans = listOf(BillingPlan("studio", "Studio", billingInterval = "year", features = features)),
                status = BillingStatus("demo", "example", "studio", "active"),
                entitlements = BillingEntitlements("demo", "example", "studio", "active", features = features),
                billingEnabled = true,
            )
        val rows = BillingPresentationPolicy.entitlementFeatures(overview, independentServer = true)
        assertEquals(listOf("Unavailable", "Unlimited", "Unavailable", "0"), rows.map { it.value })
        assertEquals(rows.map { "${it.label}: ${it.value}" }, BillingPresentationPolicy.serverPlans(overview).single().benefits)
        assertEquals("Unlimited", BillingPresentationPolicy.entitlementFeatures(overview).single { it.key == "max_tasks" }.value)
    }

    @Test
    fun `saved credits use neutral independent messaging while hosted plans retain their exact wording`() {
        val credits = BillingAiCredits(aiEnabled = false, totalIncludedRemaining = 3)
        assertEquals("Available again when Personal is active.", BillingPresentationPolicy.refreshLabel(credits))
        assertEquals(
            "Available again when your plan includes AI.",
            BillingPresentationPolicy.refreshLabel(credits, independentServer = true),
        )
    }

    @Test
    fun `Free uses shared three board seventy five task copy and preserves explicit zero`() {
        for ((boards, tasks) in listOf(3 to 75, 0 to 0, 1 to 1)) {
            val overview =
                BillingOverview(
                    plans =
                        listOf(
                            BillingPlan(
                                planCode = if (boards == 3) " FREE " else "free",
                                displayName = "Free Cloud",
                                billingInterval = "none",
                                features = mapOf("max_boards" to JsonPrimitive(boards), "max_tasks" to JsonPrimitive(tasks)),
                            ),
                        ),
                )
            val benefits = BillingPresentationPolicy.plans(overview, Locale.US).single().benefits
            val boardText = "$boards ${if (boards == 1) "board" else "boards"}"
            val taskText = "$tasks ${if (tasks == 1) "task" else "tasks"} total"
            assertEquals("$boardText · $taskText", benefits.first())
            assertTrue(benefits.contains("Limits are shared across your account"))
            assertTrue(benefits.contains("Completed tasks count until archived"))
            assertFalse(benefits.any { it.contains("per workspace") })
        }
    }

    @Test
    fun `all content quota labels describe account scope`() {
        val overview =
            BillingOverview(
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        planCode = "free",
                        subscriptionStatus = "inactive",
                        features =
                            mapOf(
                                "max_boards" to JsonPrimitive(3),
                                "max_tasks" to JsonPrimitive(75),
                                "max_lists" to JsonPrimitive(3),
                                "max_list_items" to JsonPrimitive(30),
                            ),
                    ),
            )
        assertEquals(
            setOf("Boards per account", "Tasks total per account", "Lists per account", "List items per account"),
            BillingPresentationPolicy.entitlementFeatures(overview).map { it.label }.toSet(),
        )
    }

    @Test
    fun `twenty five GB storage uses authoritative long values without truncation`() {
        val lines =
            BillingPresentationPolicy
                .storageLines(
                    AttachmentStorageUsage(
                        usedBytes = 5_368_709_120L,
                        reservedBytes = 1_073_741_824L,
                        limitBytes = 26_843_545_600L,
                        availableBytes = 20_401_094_656L,
                        attachmentsEnabled = true,
                    ),
                ).toMap()
        assertEquals("5.0 GB", lines["Used"])
        assertEquals("1.0 GB", lines["Reserved"])
        assertEquals("25.0 GB", lines["Total"])
        assertEquals("19.0 GB", lines["Available"])
    }

    @Test
    fun `plan and entitlement details preserve authoritative limits`() {
        val overview =
            BillingOverview(
                plans =
                    listOf(
                        BillingPlan(
                            planCode = "personal_monthly",
                            displayName = "Personal",
                            billingInterval = "month",
                            currency = "USD",
                            unitAmount = 799,
                            features = mapOf("max_tasks" to JsonNull, "ai_assistant" to JsonPrimitive(true)),
                        ),
                        BillingPlan(
                            planCode = "free",
                            displayName = "Free Cloud",
                            billingInterval = "none",
                            features = mapOf("max_tasks" to JsonPrimitive(100)),
                        ),
                        BillingPlan(
                            planCode = "ai_credits_500",
                            displayName = "500 AI Credits",
                            billingInterval = "one_time",
                            features = mapOf("usage.ai_credits.topup" to JsonPrimitive(500)),
                        ),
                    ),
                status = status(planCode = "free"),
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        planCode = "free",
                        subscriptionStatus = "inactive",
                        features = mapOf("max_tasks" to JsonPrimitive(100), "attachments.enabled" to JsonPrimitive(false)),
                    ),
            )

        val plans = BillingPresentationPolicy.plans(overview, Locale.US)
        assertEquals(listOf("Free Cloud", "Personal"), plans.map(BillingPlanPresentation::name))
        assertTrue(plans.first().current)
        assertTrue(plans.last().benefits.contains("Tasks total per account: Unlimited"))
        assertTrue(plans.first().benefits.contains("Completed tasks count until archived"))
        assertEquals(listOf("\$0", "\$7.99/month"), plans.map(BillingPlanPresentation::priceLabel))
        assertEquals(
            listOf("Tasks total per account" to "100", "Attachments" to "Not included"),
            BillingPresentationPolicy.entitlementFeatures(overview).map { it.label to it.value },
        )
    }

    @Test
    fun `credit packs require authoritative Personal AI entitlement`() {
        val offer =
            PlayStoreOffer(
                productId = "ai_credits_500",
                productType = PlayProductType.ONE_TIME,
                title = "500 AI Credits",
                description = "Credit pack",
                formattedPrice = "\$4.99",
            )
        val free =
            BillingOverview(
                status = status(planCode = "free"),
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        planCode = "free",
                        subscriptionStatus = "inactive",
                        features = mapOf("ai_assistant" to JsonPrimitive(false)),
                    ),
            )
        val personal =
            free.copy(
                status = status(planCode = "personal_monthly", provider = "stripe", mode = "web"),
                entitlements =
                    free.entitlements?.copy(
                        planCode = "personal_monthly",
                        subscriptionStatus = "active",
                        features = mapOf("ai_assistant" to JsonPrimitive(true)),
                    ),
            )

        val freePresentation = BillingPresentationPolicy.aiCreditPurchases(free, PlayStoreState.Ready, listOf(offer), false)
        val personalPresentation =
            BillingPresentationPolicy.aiCreditPurchases(personal, PlayStoreState.Ready, listOf(offer), false)

        assertEquals(AiCreditPurchaseState.REQUIRES_PERSONAL, freePresentation.state)
        assertTrue(freePresentation.offers.isEmpty())
        assertEquals(AiCreditPurchaseState.ELIGIBLE_WITH_OFFERS, personalPresentation.state)
        assertEquals(listOf("ai_credits_500"), personalPresentation.offers.map(PlayStoreOffer::productId))
    }

    @Test
    fun `missing entitlement and unavailable Play fail closed`() {
        val missingEntitlement = BillingOverview(status = status(planCode = "personal_monthly"))
        assertEquals(
            AiCreditPurchaseState.UNAVAILABLE,
            BillingPresentationPolicy
                .aiCreditPurchases(missingEntitlement, PlayStoreState.Ready, emptyList(), false)
                .state,
        )

        val entitled =
            missingEntitlement.copy(
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        planCode = "personal_monthly",
                        subscriptionStatus = "active",
                        features = mapOf("ai_assistant" to JsonPrimitive(true)),
                    ),
            )
        assertEquals(
            AiCreditPurchaseState.UNAVAILABLE,
            BillingPresentationPolicy
                .aiCreditPurchases(entitled, PlayStoreState.Unavailable("Play unavailable"), emptyList(), false)
                .state,
        )
    }

    @Test
    fun `free subscription CTA requires a fresh localized Play offer`() {
        val overview = BillingOverview(status = status(planCode = "free"))
        val disabled = BillingPresentationPolicy.subscribe(overview, PlayStoreState.Disabled, emptyList())
        assertTrue(disabled.visible)
        assertFalse(disabled.enabled)
        assertEquals("Google Play purchases are disabled in development builds.", disabled.reason)

        val ready =
            BillingPresentationPolicy.subscribe(
                overview,
                PlayStoreState.Ready,
                listOf(
                    PlayStoreOffer(
                        productId = "personal_monthly",
                        productType = PlayProductType.SUBSCRIPTION,
                        title = "Personal",
                        description = "Personal plan",
                        formattedPrice = "CA$10.99",
                        basePlanId = "monthly",
                    ),
                ),
            )
        assertTrue(ready.enabled)
        assertEquals("Subscribe to Personal · CA$10.99", ready.label)
        assertEquals("personal_monthly", ready.productId)
    }

    @Test
    fun `existing provider subscription suppresses duplicate Play subscription`() {
        val overview = BillingOverview(status = status(planCode = "personal_monthly", provider = "stripe", mode = "web"))

        val presentation = BillingPresentationPolicy.subscribe(overview, PlayStoreState.Ready, emptyList())

        assertFalse(presentation.visible)
        assertFalse(presentation.enabled)
        assertEquals("Managed on the web.", presentation.reason)
    }

    @Test
    fun `authorization blocked subscription disables its offer without claiming ownership`() {
        val overview = BillingOverview(status = status(planCode = "free"))
        val offer =
            PlayStoreOffer(
                productId = "personal_monthly",
                productType = PlayProductType.SUBSCRIPTION,
                title = "Personal",
                description = "Personal plan",
                formattedPrice = "\$7.99",
                basePlanId = "monthly",
            )
        for (owned in listOf(emptySet(), setOf("personal_monthly"))) {
            val blocked =
                BillingPresentationPolicy.subscribe(
                    overview,
                    PlayStoreState.Ready,
                    listOf(offer),
                    delivery =
                        PlaySubscriptionDeliveryState(
                            ownedProductIds = owned,
                            authorizationBlockedProductIds = setOf("personal_monthly"),
                        ),
                )
            assertTrue(blocked.visible)
            assertFalse(blocked.enabled)
            assertEquals("Needs attention", blocked.label)
            assertTrue(blocked.reason.orEmpty().contains("refresh billing"))
            assertTrue(blocked.reason.orEmpty().contains("Do not purchase again"))
        }
        val unrelated =
            BillingPresentationPolicy.subscribe(
                overview,
                PlayStoreState.Ready,
                listOf(offer),
                delivery = PlaySubscriptionDeliveryState(authorizationBlockedProductIds = setOf("ai_credits_500")),
            )
        assertTrue(unrelated.enabled)
    }

    @Test
    fun `play owned subscription suppresses duplicate purchase while access synchronizes`() {
        val overview = BillingOverview(status = status(planCode = "free"))
        val offer =
            PlayStoreOffer(
                productId = "personal_monthly",
                productType = PlayProductType.SUBSCRIPTION,
                title = "Personal",
                description = "Personal plan",
                formattedPrice = "\$7.99",
                basePlanId = "monthly",
            )

        val presentation =
            BillingPresentationPolicy.subscribe(
                overview,
                PlayStoreState.Unavailable("Google Play is temporarily unavailable."),
                listOf(offer),
                delivery = PlaySubscriptionDeliveryState(ownedProductIds = setOf("personal_monthly")),
            )

        assertTrue(presentation.visible)
        assertFalse(presentation.enabled)
        assertEquals("Personal subscription owned", presentation.label)
        assertTrue(presentation.reason.orEmpty().contains("will not be charged again"))
    }

    @Test
    fun `unverified historical subscription disables purchase without claiming ownership`() {
        val overview = BillingOverview(status = status(planCode = "free"))
        val offer =
            PlayStoreOffer(
                productId = "personal_monthly",
                productType = PlayProductType.SUBSCRIPTION,
                title = "Personal",
                description = "Personal plan",
                formattedPrice = "\$7.99",
                basePlanId = "monthly",
            )

        val presentation =
            BillingPresentationPolicy.subscribe(
                overview,
                PlayStoreState.Ready,
                listOf(offer),
                delivery = PlaySubscriptionDeliveryState(unverifiedProductIds = setOf("personal_monthly")),
            )

        assertFalse(presentation.enabled)
        assertEquals("Checking Google Play", presentation.label)
        assertEquals("Google Play subscription status could not be verified yet. Retry in a moment.", presentation.reason)
    }

    @Test
    fun `only a throttled unverified subscription shows a local retry time and stays disabled`() {
        val offer = PlayStoreOffer("personal_monthly", PlayProductType.SUBSCRIPTION, "Personal", "Personal plan", "\$5.99")
        val retryAt = Instant.parse("2026-12-26T01:10:25.230Z")
        val expected = Instant.parse("2026-12-26T01:10:26Z").atZone(ZoneId.systemDefault())
        val localTime = expected.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM))

        fun presentation(productId: String) =
            BillingPresentationPolicy.subscribe(
                BillingOverview(status = status(planCode = "free")),
                PlayStoreState.Ready,
                listOf(offer),
                delivery =
                    PlaySubscriptionDeliveryState(
                        unverifiedProductIds = setOf(offer.productId),
                        verificationRetryAt = mapOf(productId to retryAt),
                    ),
            )

        val throttled = presentation(offer.productId)
        assertFalse(throttled.enabled)
        assertEquals("Checking Google Play", throttled.label)
        assertEquals("Too many verification attempts. Tap Retry after $localTime. No new purchase is needed.", throttled.reason)
        assertFalse(presentation("other").reason.orEmpty().contains(localTime))
    }

    @Test
    fun `billing period and credit pools include supplied detail`() {
        val period =
            BillingPresentationPolicy.period(
                status(planCode = "personal_monthly").copy(
                    accessSource = "provider_subscription",
                    currentPeriodStart = InstantValue(Instant.parse("2026-08-01T00:00:00Z")),
                    currentPeriodEnd = InstantValue(Instant.parse("2026-09-01T00:00:00Z")),
                ),
                ZoneId.of("UTC"),
            )
        assertEquals("Aug 1, 2026 - Sep 1, 2026", period?.period)
        assertEquals("Renews on Sep 1, 2026 unless canceled.", period?.renewal)

        val lines =
            BillingPresentationPolicy.creditLines(
                BillingAiCredits(
                    aiEnabled = true,
                    monthlyIncludedAmount = 250,
                    monthlyIncludedRemaining = 250,
                    currentPeriodIncludedGranted = 250,
                    rolledOverIncludedRemaining = 50,
                    totalIncludedRemaining = 300,
                    rolloverEnabled = true,
                    purchasedRemaining = 20,
                    bonusRemaining = 10,
                    otherRemaining = 5,
                    used = 200,
                    reserved = 2,
                    totalRemaining = 335,
                ),
            )
        assertEquals("Included balance", lines.first().first)
        assertEquals("300", lines.first().second)
        assertEquals("250 of 250", lines[1].second)
        assertEquals("50", lines[2].second)
        assertEquals("335", lines.last().second)
    }

    @Test
    fun `legacy credit payload preserves its current included balance without inventing rollover`() {
        val lines =
            BillingPresentationPolicy.creditLines(
                BillingAiCredits(
                    aiEnabled = true,
                    monthlyIncludedAmount = 250,
                    monthlyIncludedRemaining = 125,
                    totalRemaining = 125,
                ),
            )

        assertEquals("Included balance", lines.first().first)
        assertEquals("125", lines.first().second)
        assertEquals("125 of 250", lines[1].second)
        assertFalse(lines.any { it.first.trim() == "Rolled over" })
    }

    @Test
    fun `historical canceled subscription is not presented as the current Free status`() {
        val overview =
            BillingOverview(
                status =
                    status(planCode = "personal_monthly", provider = "apple", mode = "app_store").copy(
                        subscriptionStatus = "canceled",
                    ),
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        planCode = "free",
                        subscriptionStatus = "inactive",
                    ),
            )

        val presentation = BillingPresentationPolicy.currentSubscription(overview)

        assertEquals("Free Cloud", presentation.planName)
        assertEquals("No active subscription", presentation.status)
        assertEquals(null, presentation.provider)
    }

    @Test
    fun `active paid entitlement presents current provider and scheduled cancellation`() {
        val overview =
            BillingOverview(
                status =
                    status(planCode = "personal_monthly", provider = "stripe", mode = "web").copy(
                        accessSource = "provider_subscription",
                        cancelAtPeriodEnd = true,
                        currentPeriodEnd = InstantValue(Instant.parse("2026-09-01T00:00:00Z")),
                    ),
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        planCode = "personal_monthly",
                        subscriptionStatus = "active",
                    ),
            )

        val presentation = BillingPresentationPolicy.currentSubscription(overview)

        assertEquals("Personal", presentation.planName)
        assertEquals("Active", presentation.status)
        assertEquals("stripe", presentation.provider)
        assertTrue(presentation.renewal.orEmpty().startsWith("Cancels at the end of the period"))
    }

    @Test
    fun `only a matching eligible Play monthly offer overrides the hosted comparison price`() {
        val plan = BillingPlan("personal_monthly", "Personal", billingInterval = "month", currency = "USD", unitAmount = 599)
        val offer = PlayStoreOffer("local-sku", PlayProductType.SUBSCRIPTION, "Personal", "", "6,59 €", "monthly", plan.planCode)
        val overview = BillingOverview(plans = listOf(plan), status = status("free"))
        val state = BillingUiState(overview = overview, loading = false, offers = listOf(offer), playState = PlayStoreState.Ready)

        fun price(input: BillingUiState) = input.comparisonPlans(Locale.US).single().priceLabel

        assertEquals("6,59 €/month", price(state))
        assertTrue(state.playSubscription().label.contains("6,59 €"))
        assertEquals("\$5.99/month", price(state.copy(offers = listOf(offer.copy(planCode = "other")))))
        assertEquals("\$5.99/month", price(state.copy(offers = listOf(offer.copy(basePlanId = null)))))
        assertEquals("\$5.99/month", price(state.copy(offers = listOf(offer.copy(productType = PlayProductType.ONE_TIME)))))
        assertEquals("\$5.99/month", price(state.copy(playOwnedProductIds = setOf(offer.productId))))
        assertEquals("\$5.99/month", price(state.copy(playAuthorizationBlockedProductIds = setOf(offer.productId))))
        assertEquals("\$5.99/month", price(state.copy(playState = PlayStoreState.Unavailable("Offline"))))
        assertEquals("\$5.99/month", price(state.copy(overview = overview.copy(status = status(plan.planCode, "stripe")))))
        assertEquals("\$5.99/year", price(state.copy(overview = overview.copy(plans = listOf(plan.copy(billingInterval = "year"))))))
    }

    private fun status(
        planCode: String,
        provider: String? = null,
        mode: String? = null,
    ) = BillingStatus(
        productCode = "kanban_tasker",
        accountId = "account",
        planCode = planCode,
        subscriptionStatus = if (planCode == "free") "inactive" else "active",
        provider = provider,
        managementMode = mode,
    )
}
