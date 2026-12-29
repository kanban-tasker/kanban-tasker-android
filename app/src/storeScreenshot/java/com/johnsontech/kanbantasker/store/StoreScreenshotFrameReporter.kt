package com.johnsontech.kanbantasker.store

import android.util.Log
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Screenshot-only geometry, never account data; this source set has no release variant. */
internal fun reportStoreScreenshotFrame(
    view: View,
    story: StoreScreenshotStory,
    captureId: String?,
) {
    if (!validCaptureId(captureId)) return
    view.viewTreeObserver.addOnGlobalLayoutListener {
        val insets = ViewCompat.getRootWindowInsets(view) ?: return@addOnGlobalLayoutListener
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val record =
            formatStoreScreenshotFrame(
                captureId,
                story,
                view.width,
                view.height,
                location,
                listOf(bars.left, bars.top, bars.right, bars.bottom),
            ) ?: return@addOnGlobalLayoutListener
        Log.i("KanbanStoreCapture", record)
    }
}

/** Pure validation/formatting of the two Android geometry arrays; no UI or logging dependency. */
internal fun formatStoreScreenshotFrame(
    captureId: String?,
    story: StoreScreenshotStory,
    width: Int,
    height: Int,
    location: IntArray,
    insets: List<Int>,
): String? {
    if (!validCaptureId(captureId) || width <= 0 || height <= 0) return null
    // A full-display PNG cannot be cropped using coordinates from an offset/multi-window root.
    if (location.size != 2 || location.any { it != 0 }) return null
    if (insets.size != 4 || insets.any { it < 0 }) return null
    if (insets[0].toLong() + insets[2] >= width || insets[1].toLong() + insets[3] >= height) return null
    return "capture-v1 id=$captureId story=${story.wireValue} " +
        "width=$width height=$height insets=${insets.joinToString(",")}"
}

private fun validCaptureId(captureId: String?): Boolean = captureId?.matches(Regex("[a-f0-9]{32}")) == true
