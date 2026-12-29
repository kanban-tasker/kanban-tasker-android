package com.johnsontech.kanbantasker.feature.account

internal data class AndroidReleaseHighlight(
    val title: String,
    val message: String,
)

/** Update alongside the next Android release; do not copy another platform's version or features. */
internal object AndroidReleaseHighlights {
    val current =
        listOf(
            AndroidReleaseHighlight(
                "Choose how much detail you see",
                "Switch Board, Today, My Plate and Calendar cards between Compact and Detailed. " +
                    "Each view remembers your choice on this device.",
            ),
            AndroidReleaseHighlight(
                "Check off steps where you work",
                "Complete checklist steps directly on Detailed cards. Updates preserve changes made from your other devices.",
            ),
            AndroidReleaseHighlight(
                "More control over Kora responses",
                "Report a specific response, review what will be shared and send it through Feedback. " +
                    "Interrupted requests keep their recovery options.",
            ),
            AndroidReleaseHighlight(
                "A clearer Android experience",
                "Refined phone and tablet controls, improved keyboard layouts, and updated launcher and notification icons.",
            ),
        )
}
