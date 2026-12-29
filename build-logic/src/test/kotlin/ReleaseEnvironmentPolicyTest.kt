import org.gradle.api.GradleException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReleaseEnvironmentPolicyTest {
    @Test
    fun `firebase project must match its environment`() {
        ReleaseEnvironmentPolicy.verifyFirebaseProject(
            configured = "johnsontech-kanban-dev",
            expected = "johnsontech-kanban-dev",
            environment = "development",
        )
        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyFirebaseProject(
                configured = "johnsontech-kanban-staging",
                expected = "johnsontech-kanban-dev",
                environment = "development",
            )
        }
    }
    @Test
    fun guardedReleaseRejectsDisabledGoogleSignIn() {
        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyGoogleConfiguration(
                false,
                "123456789012-exampleclient.apps.googleusercontent.com",
                "staging",
            )
        }
    }

    @Test
    fun enabledGoogleSignInRequiresRealWebClientId() {
        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyGoogleConfiguration(true, "placeholder", "production")
        }
        ReleaseEnvironmentPolicy.verifyGoogleConfiguration(
            true,
            "123456789012-exampleclient.apps.googleusercontent.com",
            "development",
        )
    }

    @Test
    fun enabledGoogleSignInRejectsCrossEnvironmentClientId() {
        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyGoogleConfiguration(
                true,
                "123456789012-exampleclient.apps.googleusercontent.com",
                "production",
            )
        }
    }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `requires staging and production in the environment dimension`() {
        ReleaseEnvironmentPolicy.verifyRequiredPublicFlavors(
            configuredFlavors = mapOf("development" to "environment", "staging" to "environment", "production" to "environment"),
            expectedDimension = "environment",
            expectedFlavorNames = setOf("staging", "production"),
        )

        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyRequiredPublicFlavors(
                configuredFlavors = mapOf("staging" to "deployment", "production" to "deployment"),
                expectedDimension = "environment",
                expectedFlavorNames = setOf("staging", "production"),
            )
        }
    }

    @Test
    fun `accepts exact public https origins`() {
        val endpoint = "https://api-staging.kanbantasker.app/"

        ReleaseEnvironmentPolicy.verifyEndpoint("API_BASE_URL", endpoint, endpoint)
    }

    @Test
    fun `accepts an explicit https tunnel for staging play local`() {
        ReleaseEnvironmentPolicy.verifyPlayLocalEndpoint(
            "API_BASE_URL",
            "https://kanban-tasker.ngrok.dev/",
        )
    }

    @Test
    fun `rejects missing hosted and production endpoints for staging play local`() {
        val invalid =
            listOf(
                "",
                "http://kanban-tasker.ngrok.dev/",
                "https://api-staging.kanbantasker.app/",
                "https://api.kanbantasker.app/",
                "https://billing-staging.johnsontech.co/",
            )

        invalid.forEach { endpoint ->
            assertThrows(GradleException::class.java) {
                ReleaseEnvironmentPolicy.verifyPlayLocalEndpoint("API_BASE_URL", endpoint)
            }
        }
    }

    @Test
    fun `guarded environments require play billing`() {
        ReleaseEnvironmentPolicy.verifyPlayBillingEnabled(true, "staging")

        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyPlayBillingEnabled(false, "staging")
        }
    }

    @Test
    fun `purchase delivery test gate is limited to play local`() {
        ReleaseEnvironmentPolicy.verifyPlayPurchaseDeliveryTestGate(true, true, "staging")
        ReleaseEnvironmentPolicy.verifyPlayPurchaseDeliveryTestGate(false, false, "production")

        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyPlayPurchaseDeliveryTestGate(true, false, "production")
        }
        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyPlayPurchaseDeliveryTestGate(true, false, "staging")
        }
    }

    @Test
    fun `decodes a generated BuildConfig string literal`() {
        val decoded = ReleaseEnvironmentPolicy.decodeBuildConfigString("API_BASE_URL", "\"https://example.com/\"")

        assertEquals("https://example.com/", decoded)
    }

    @Test
    fun `rejects loopback emulator private and local hosts`() {
        val forbidden =
            listOf(
                "https://localhost/",
                "https://127.0.0.1/",
                "https://10.0.2.2/",
                "https://172.16.1.5/",
                "https://192.168.1.5/",
                "https://[::1]/",
                "https://service.local/",
                "https://host.docker.internal/",
            )

        forbidden.forEach { endpoint ->
            assertThrows(GradleException::class.java) {
                ReleaseEnvironmentPolicy.verifyEndpoint("API_BASE_URL", endpoint, endpoint)
            }
        }
    }

    @Test
    fun `rejects non https wrong hosts and non origin uri features`() {
        val expected = "https://api.kanbantasker.app/"
        val invalid =
            listOf(
                "http://api.kanbantasker.app/",
                "https://example.com/",
                "https://api.kanbantasker.app:443/",
                "https://api.kanbantasker.app/path",
                "https://api.kanbantasker.app/?query=true",
                "https://api.kanbantasker.app/#fragment",
                "https://user@api.kanbantasker.app/",
            )

        invalid.forEach { endpoint ->
            assertThrows(GradleException::class.java) {
                ReleaseEnvironmentPolicy.verifyEndpoint("API_BASE_URL", endpoint, expected)
            }
        }
    }

    @Test
    fun `accepts a matching non cleartext merged manifest`() {
        val manifest = manifest("com.johnsontech.kanbantasker", cleartext = false)

        ReleaseEnvironmentPolicy.verifyMergedManifest(manifest, "com.johnsontech.kanbantasker")
    }

    @Test
    fun `rejects a cleartext merged manifest`() {
        val manifest = manifest("com.johnsontech.kanbantasker", cleartext = true)

        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyMergedManifest(manifest, "com.johnsontech.kanbantasker")
        }
    }

    @Test
    fun `rejects a mismatched merged manifest application id`() {
        val manifest = manifest("com.johnsontech.kanbantasker.debug", cleartext = false)

        assertThrows(GradleException::class.java) {
            ReleaseEnvironmentPolicy.verifyMergedManifest(manifest, "com.johnsontech.kanbantasker")
        }
    }

    private fun manifest(
        applicationId: String,
        cleartext: Boolean,
    ) =
        temporaryFolder.newFile("AndroidManifest-${temporaryFolder.root.listFiles().orEmpty().size}.xml").apply {
            writeText(
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$applicationId">
                    <application android:usesCleartextTraffic="$cleartext" />
                </manifest>
                """.trimIndent(),
            )
        }
}
