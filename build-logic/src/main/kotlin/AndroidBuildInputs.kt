/** Choose one edition before reading any provider or signing settings. */
class AndroidBuildInputs(
    private val environment: (String) -> String?,
    private val property: (String) -> String?,
) {
    val official = environment("BOARDS_OFFICIAL") == "true"

    init {
        // The Android plugin also has a direct Gradle route to replace signing or version settings.
        if (official) {
            require(injectedOverrides.none { property(it) != null }) {
                "Remove injected Android signing and version properties from the official build."
            }
        }
    }

    fun managed(name: String): String {
        require(name.startsWith("KANBAN_"))
        return if (official) environment(name).orEmpty() else ""
    }

    fun community(name: String): String {
        require(name.startsWith("BOARDS_") && name != "BOARDS_OFFICIAL")
        if (official) return ""
        return property(name) ?: environment(name).orEmpty()
    }

    private companion object {
        val injectedOverrides = listOf(
            "android.injected.signing.store.type",
            "android.injected.signing.store.file",
            "android.injected.signing.store.password",
            "android.injected.signing.key.alias",
            "android.injected.signing.key.password",
            "android.injected.signing.v1-enabled",
            "android.injected.signing.v2-enabled",
            "android.injected.version.code",
            "android.injected.version.name",
        )
    }
}
