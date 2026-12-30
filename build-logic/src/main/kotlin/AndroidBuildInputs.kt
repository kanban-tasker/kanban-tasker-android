/** Choose one edition before reading any provider or signing settings. */
class AndroidBuildInputs(
    private val environment: (String) -> String?,
    private val property: (String) -> String?,
    private val studio: StudioProfile? = null,
    private val firebaseRegistration: (String) -> String? = { null },
) {
    val official = studio != null || environment("BOARDS_OFFICIAL") == "true"
    val studioSigning = studio != null && injectedOverrides.any { it.contains(".signing.") && property(it) != null }

    init {
        // The Android plugin also has a direct Gradle route to replace signing or version settings.
        if (studio != null) {
            require(environment("BOARDS_OFFICIAL") == null)
            require(injectedOverrides.none { it.contains(".version.") && property(it) != null }) {
                "Use release-versions.json to change the official version."
            }
        } else if (official) {
            require(injectedOverrides.none { property(it) != null }) {
                "Remove injected Android signing and version properties from the official build."
            }
        }
    }

    fun managed(name: String): String {
        require(name.startsWith("KANBAN_"))
        if (studio != null) {
            if (name in firebaseKeys) {
                return (environment(name) ?: firebaseRegistration(name)).orEmpty().also {
                    require(it.isEmpty() || it.matches(Regex("AIza[0-9A-Za-z_-]{35}"))) {
                        "Invalid client registration for $name."
                    }
                }
            }
            return studio.value(name)
        }
        return if (official) environment(name).orEmpty() else ""
    }

    fun community(name: String): String {
        require(name.startsWith("BOARDS_") && name != "BOARDS_OFFICIAL")
        if (official) return ""
        return property(name) ?: environment(name).orEmpty()
    }

    private companion object {
        val firebaseKeys = setOf(
            "KANBAN_FIREBASE_API_KEY_DEVELOPMENT",
            "KANBAN_FIREBASE_API_KEY_STAGING",
            "KANBAN_FIREBASE_API_KEY_PRODUCTION",
        )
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
