package com.johnsontech.kanbantasker.core.ui

/** A composed lazy boundary may request its current page once, never retry it on recomposition. */
internal class ScrollPageRequestGate {
    private var observed: String? = null
    private var requested = false

    fun claim(
        requestKey: String,
        enabled: Boolean,
    ): Boolean {
        if (observed != requestKey) {
            observed = requestKey
            requested = false
        }
        if (!enabled || requested) return false
        requested = true
        return true
    }
}
