import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidBuildInputsTest {
    private val managedSettings = listOf(
        "KANBAN_ANDROID_KEYSTORE_PATH",
        "KANBAN_ANDROID_KEYSTORE_PASSWORD",
        "KANBAN_ANDROID_KEY_ALIAS",
        "KANBAN_ANDROID_KEY_PASSWORD",
        "KANBAN_ENTRA_TENANT_ID",
        "KANBAN_ENTRA_REDIRECT_URI_STAGING",
        "KANBAN_GOOGLE_SERVER_CLIENT_ID_PRODUCTION",
        "KANBAN_FIREBASE_PROJECT_ID_DEVELOPMENT",
    )

    @Test
    fun aGradlePropertyCannotOptIntoOfficialBuildsOrReadManagedInputs() {
        for (flag in listOf(null, "", "false", "TRUE")) {
            val inputs = AndroidBuildInputs(
                environment = { if (it == "BOARDS_OFFICIAL") flag else error("Unexpected environment lookup for $it") },
                property = { "true" },
            )
            assertFalse(inputs.official)
            managedSettings.forEach { assertEquals("", inputs.managed(it)) }
        }
    }

    @Test
    fun officialInputsNeverFallBackToPropertiesEvenWhenTheEnvironmentIsIncomplete() {
        val settings = managedSettings.associateWith { "operator-$it" } + ("BOARDS_OFFICIAL" to "true")
        val properties = managedSettings.associateWith { "local-$it" } + mapOf(
            "BOARDS_OFFICIAL" to "false",
            "KANBAN_FIREBASE_PROJECT_ID_STAGING" to "local-project",
            "KANBAN_ENTRA_CLIENT_ID_STAGING" to "local-client",
        )
        val inputs = AndroidBuildInputs(settings::get, properties::get)
        assertTrue(inputs.official)
        managedSettings.forEach { assertEquals("operator-$it", inputs.managed(it)) }
        assertEquals("", inputs.managed("KANBAN_FIREBASE_PROJECT_ID_STAGING"))
        assertEquals("", inputs.managed("KANBAN_ENTRA_CLIENT_ID_STAGING"))
    }

    @Test
    fun officialBuildsIgnoreInvalidCommunityProfilesAndLocalSigningKeys() {
        val settings = mapOf("BOARDS_OFFICIAL" to "true", "BOARDS_AUTH_MODE" to "unknown")
        val properties = mapOf(
            "BOARDS_API" to "malformed",
            "BOARDS_PRIVACY_URL" to "malformed",
            "BOARDS_AUTH_MODE" to "providers",
            "KANBAN_ANDROID_KEYSTORE_PATH" to "local.jks",
        )
        val inputs = AndroidBuildInputs(settings::get, properties::get)
        assertEquals("", inputs.managed("KANBAN_ANDROID_KEYSTORE_PATH"))
        assertEquals("", inputs.community("BOARDS_API"))
        assertEquals("", inputs.community("BOARDS_PRIVACY_URL"))
        assertEquals("", inputs.community("BOARDS_AUTH_MODE"))
    }

    @Test
    fun rejectDirectSigningAndVersionInjectionInOfficialBuilds() {
        val settings = mapOf("BOARDS_OFFICIAL" to "true")
        for (name in listOf(
            "android.injected.signing.store.file",
            "android.injected.signing.v2-enabled",
            "android.injected.version.code",
            "android.injected.version.name",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                AndroidBuildInputs(settings::get, mapOf(name to "override")::get)
            }
        }
    }

    @Test
    fun selfHostedPropertiesStillTakePrecedenceAndCannotReadOfficialInputs() {
        val settings = mapOf("BOARDS_API" to "https://api.example.org", "BOARDS_WEB" to "https://web.example.org")
        val properties = mapOf("BOARDS_API" to "https://test.example.org", "BOARDS_OFFICIAL" to "true")
        val inputs = AndroidBuildInputs(settings::get, properties::get)
        assertEquals("https://test.example.org", inputs.community("BOARDS_API"))
        assertEquals("https://web.example.org", inputs.community("BOARDS_WEB"))
        assertThrows(IllegalArgumentException::class.java) { inputs.community("KANBAN_ANDROID_KEYSTORE_PATH") }
        assertThrows(IllegalArgumentException::class.java) { inputs.community("BOARDS_OFFICIAL") }
    }
}
