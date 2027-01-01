package com.johnsontech.kanbantasker.feature.account

internal const val ANDROID_SOURCE_URL = "https://github.com/kanban-tasker/kanban-tasker-android"

internal data class AndroidReleaseHighlight(
    val title: String,
    val message: String,
)

/** Update alongside the next Android release; do not copy another platform's version or features. */
internal object AndroidReleaseHighlights {
    // Change with the notes so rebuilding the same release never repeats the announcement.
    const val ID = "android-open-source"

    fun shouldShowAfterUpgrade(seen: String?, firstInstallTime: Long, lastUpdateTime: Long): Boolean =
        seen != ID && firstInstallTime > 0 && lastUpdateTime > firstInstallTime

    val current =
        listOf(
            AndroidReleaseHighlight(
                "Kanban Tasker is now open source",
                "Explore the Android code, report an issue or contribute a change on GitHub. " +
                    "You can always find the link under More → Account settings → About → Source code.",
            ),
        )
}
