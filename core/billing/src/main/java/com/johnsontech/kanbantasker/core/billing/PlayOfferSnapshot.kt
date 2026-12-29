package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.ProductDetails
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog

/** ProductDetails and their base plan must be used together and only in the session that requested them. */
internal class PlayOfferSnapshot(
    private val owner: PlayPurchaseSessionAuthority,
    private val loadedAtMillis: Long,
    val catalog: GooglePlayCatalog,
    val details: Map<String, ProductDetails>,
) {
    fun isCurrent(
        authority: PlayPurchaseSessionAuthority?,
        nowMillis: Long,
    ): Boolean = owner == authority && nowMillis - loadedAtMillis in 0 until OFFER_LIFETIME_MILLIS
}

private const val OFFER_LIFETIME_MILLIS = 15 * 60 * 1_000L
