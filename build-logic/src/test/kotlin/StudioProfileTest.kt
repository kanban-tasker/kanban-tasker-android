import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioProfileTest {
    @get:Rule val tmp = TemporaryFolder()

    private val settings = buildString {
        for (target in listOf("DEVELOPMENT", "STAGING", "PRODUCTION")) {
            for (key in listOf("ENTRA_CLIENT_ID", "ENTRA_SCOPES", "ENTRA_REDIRECT_URI", "GOOGLE_SERVER_CLIENT_ID", "FIREBASE_PROJECT_ID")) {
                appendLine("KANBAN_${key}_$target=registered-$target")
            }
            appendLine("KANBAN_GOOGLE_SIGN_IN_ENABLED_$target=true")
            appendLine("KANBAN_FIREBASE_APPLICATION_ID_$target=1:123:android:456")
            appendLine("KANBAN_FIREBASE_SENDER_ID_$target=123")
        }
        appendLine("KANBAN_UPLOAD_SHA256_STAGING=" + "a".repeat(64))
        appendLine("KANBAN_UPLOAD_SHA256_PRODUCTION=" + "b".repeat(64))
        appendLine("KANBAN_LAST_CODE_STAGING=12")
        appendLine("KANBAN_LAST_CODE_PRODUCTION=11")
        appendLine("KANBAN_ENTRA_TENANT_ID=tenant")
        appendLine("KANBAN_ENTRA_REDIRECT_URI_STAGING_LOCAL=debug")
        appendLine("KANBAN_ENTRA_REDIRECT_URI_PRODUCTION_UPLOAD=upload")
    }
    private val version = """{"android": "2.1.0+13"}"""

    @Test
    fun independentDefaultsReadTheSameReleaseAsStudio() {
        val defaults = AndroidReleaseVersion.parse(version)
        val profile = StudioProfile.parse(settings, version)
        assertEquals(profile.versionName, defaults.name)
        assertEquals(profile.versionCode, defaults.code)
        assertThrows(IllegalStateException::class.java) { AndroidReleaseVersion.parse(version.replace("+13", "+0")) }
    }

    @Test
    fun onlyAnExplicitLocalCheckoutCanUseItsExternalProfile() {
        val root = tmp.newFolder()
        val profile = tmp.newFolder()
        root.resolve("release-versions.json").writeText(version)
        profile.resolve("managed.properties").writeText(settings)
        val local = root.resolve("local.properties")
        assertNull(StudioProfile.load(root) { null })
        local.writeText("kanban.managedProfileDir=" + profile.invariantSeparatorsPath)
        val source = requireNotNull(StudioProfile.load(root) { null })
        assertEquals(13, source.versionCode)
        assertEquals("2.1.0", source.versionName)
        for (flag in listOf("CI", "GITHUB_ACTIONS", "BOARDS_OFFICIAL")) {
            assertNull(StudioProfile.load(root) { if (it == flag) "true" else null })
        }
        local.writeText("kanban.managedProfileDir=.")
        assertThrows(IllegalArgumentException::class.java) { StudioProfile.load(root) { null } }
        root.resolve("managed.properties").writeText(settings)
        local.writeText("kanban.managedProfileDir=" + root.invariantSeparatorsPath)
        assertThrows(IllegalArgumentException::class.java) { StudioProfile.load(root) { null } }
    }

    @Test
    fun onlyKnownProviderFieldsAreAllowed() {
        for (candidate in listOf(
            settings + "KANBAN_FIREBASE_API_KEY_DEVELOPMENT=test",
            settings + "KANBAN_ANDROID_KEYSTORE_PATH=should-never-be-read",
            settings + "KANBAN_ENTRA_TENANT_ID=second",
            settings.replace("1:123:", "1:987:"),
            settings.replace("registered-STAGING", "unsafe\""),
            settings.lines().drop(1).joinToString("\n"),
        )) {
            assertThrows(IllegalArgumentException::class.java) { StudioProfile.parse(candidate, version) }
        }
    }

    @Test
    fun unsignedStudioIgnoresProviderAndSigningOverrides() {
        val settings = StudioProfile.parse(settings, version)
        val stale = mapOf("KANBAN_ENTRA_CLIENT_ID_STAGING" to "stale", "KANBAN_ANDROID_KEYSTORE_PATH" to "never-use")
        val input = AndroidBuildInputs(stale::get, stale::get, settings)
        assertEquals("registered-STAGING", input.managed("KANBAN_ENTRA_CLIENT_ID_STAGING"))
        assertEquals("", input.managed("KANBAN_ANDROID_KEYSTORE_PATH"))
        assertEquals("", input.community("BOARDS_API"))
        assertFalse(input.studioSigning)
        val poisoned = AndroidBuildInputs({ null }, mapOf("KANBAN_FIREBASE_API_KEY_STAGING" to "poison")::get, settings)
        assertEquals("", poisoned.managed("KANBAN_FIREBASE_API_KEY_STAGING"))
        assertThrows(IllegalArgumentException::class.java) {
            AndroidBuildInputs({ null }, mapOf("android.injected.version.code" to "444")::get, settings)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AndroidBuildInputs({ null }, { null }, settings) { "fixture" }
                .managed("KANBAN_FIREBASE_API_KEY_STAGING")
        }
    }

    @Test
    fun microsoftRedirectFollowsTheInstalledSigner() {
        val profile = StudioProfile.parse(settings, version)
        assertNull(profile.microsoftRedirectOverride("development", "debug", false))
        assertEquals("debug", profile.microsoftRedirectOverride("staging", "debug", false))
        assertEquals("", profile.microsoftRedirectOverride("production", "debug", false))
        assertNull(profile.microsoftRedirectOverride("staging", "release", false))
        assertNull(profile.microsoftRedirectOverride("production", "release", false))
        assertEquals("upload", profile.microsoftRedirectOverride("production", "release", true))
    }

    @Test
    fun requireMatchingUploadCertificateAndAnIncreasingVersion() {
        val source = StudioProfile.parse(settings, version)
        assertEquals("staging", source.authorize("a".repeat(64)))
        assertEquals("production", source.authorize("b".repeat(64)))
        assertThrows(IllegalStateException::class.java) { source.authorize("c".repeat(64)) }
        assertThrows(IllegalStateException::class.java) {
            StudioProfile.parse(settings.replace("a".repeat(64), "b".repeat(64)), version).authorize("b".repeat(64))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StudioProfile.parse(settings, version.replace("+13", "+12")).authorize("a".repeat(64))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StudioProfile.parse(settings, version.replace("+13", "+12")).authorize("b".repeat(64))
        }
        assertThrows(IllegalArgumentException::class.java) {
            StudioProfile.parse(settings.replace("PRODUCTION=11", "PRODUCTION=13"), version).authorize("a".repeat(64))
        }
        assertThrows(IllegalArgumentException::class.java) { source.signedFlavor({ null }, tmp.root) }
    }
}
