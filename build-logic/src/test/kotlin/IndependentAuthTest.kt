import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class IndependentAuthTest {
    private val microsoft = mapOf(
        "BOARDS_ENTRA_CLIENT_ID" to "11111111-1111-1111-1111-111111111111",
        "BOARDS_ENTRA_TENANT_ID" to "22222222-2222-2222-2222-222222222222",
        "BOARDS_ENTRA_SIGNATURE_HASH" to java.util.Base64.getEncoder().encodeToString(ByteArray(20) { -1 }),
        "BOARDS_ENTRA_SCOPE" to "api://33333333-3333-3333-3333-333333333333/access_as_user",
    )
    private val google = mapOf("BOARDS_GOOGLE_SERVER_CLIENT_ID" to "123456789012-example.apps.googleusercontent.com")
    private val apple = mapOf("BOARDS_APPLE_ENABLED" to "true")

    private fun resolve(
        settings: Map<String, String>,
        api: String = "https://api.example.invalid",
        web: String = "https://boards.example.invalid",
        mode: String = "providers",
    ) = IndependentAuth.resolve(api, web) { if (it == "BOARDS_AUTH_MODE") mode else settings[it].orEmpty() }

    @Test
    fun oidcIgnoresDirectSettingsAndKeepsItsPackage() {
        val api = "http://127.0.0.1:51470"
        val result = resolve(microsoft + google + apple, api, mode = "")
        assertEquals(IndependentAuth("org.example.boards.community", false), result)
        assertFalse(resolve(emptyMap(), mode = "oidc").providers)
        assertTrue(resolve(google, api).applicationId != result.applicationId)
        assertTrue(resolve(google).applicationId != resolve(google, api).applicationId)
    }

    @Test
    fun updatesKeepTheirPackageButDistinctInstallationsCannotShareOne() {
        // A change to this mapping would install a separate app instead of upgrading in place.
        val api = "https://api.example.invalid"
        val oidc = resolve(emptyMap(), api, mode = "oidc")
        val providers = resolve(microsoft, api)
        assertEquals("org.example.boards.community.h118061a2e18268e186e30991", oidc.applicationId)
        assertEquals("org.example.boards.providers.h118061a2e18268e186e30991", providers.applicationId)
        assertEquals(providers.applicationId, resolve(google + apple, api).applicationId)
        assertEquals(oidc.applicationId, resolve(google, api, mode = "oidc").applicationId)
        assertTrue(resolve(emptyMap(), "$api:8443", mode = "oidc").applicationId != oidc.applicationId)
        assertTrue(resolve(google, "$api:8443").applicationId != providers.applicationId)
    }

    @Test
    fun allThreeCanBeEnabledSeparately() {
        val ms = resolve(microsoft)
        assertTrue(ms.googleClient.isBlank() && !ms.appleEnabled)
        assertTrue(ms.microsoftRedirect.startsWith("msauth://${ms.applicationId}/%2F"))
        assertEquals("/" + microsoft["BOARDS_ENTRA_SIGNATURE_HASH"], URI(ms.microsoftRedirect).path)
        assertTrue(ms.microsoftRedirect.endsWith("%3D"))
        assertEquals(microsoft["BOARDS_ENTRA_TENANT_ID"], ms.microsoftTenant)
        assertEquals("", resolve(microsoft + ("BOARDS_ENTRA_TENANT_ID" to "common")).microsoftTenant)
        assertEquals("", resolve(google).microsoftClient)
        assertTrue(resolve(apple).appleEnabled)
        assertEquals(google.values.single(), resolve(microsoft + google + apple).googleClient)
    }

    @Test
    fun onlyDirectProvidersWithEligibleOriginsGetMobileLinksRegardlessOfApple() {
        listOf(microsoft, google, apple).forEach {
            assertEquals("boards.example.invalid", resolve(it).mobileCallbackHost)
        }
        assertEquals("", resolve(microsoft, mode = "oidc").mobileCallbackHost)
        assertEquals("", resolve(microsoft, api = "http://127.0.0.1:51470").mobileCallbackHost)
        assertEquals("", resolve(microsoft, web = "https://boards.example.invalid:8443").mobileCallbackHost)
        assertEquals("", resolve(microsoft, web = "https://127.0.0.1").mobileCallbackHost)
    }

    @Test
    fun rejectsInvalidOrIncompleteSettingsEvenWithOtherProviders() {
        assertThrows(IllegalArgumentException::class.java) { resolve(emptyMap()) }
        assertThrows(IllegalArgumentException::class.java) { resolve(google, mode = "typo") }
        assertThrows(IllegalArgumentException::class.java) { resolve(google + ("BOARDS_APPLE_ENABLED" to "yes")) }
        assertThrows(IllegalArgumentException::class.java) { resolve(apple, web = "https://boards.example.invalid:444") }
        assertThrows(IllegalArgumentException::class.java) { resolve(apple, api = "http://127.0.0.1:51470") }
        assertThrows(IllegalArgumentException::class.java) { resolve(apple, web = "http://127.0.0.1:51472") }
        microsoft.keys.forEach {
            assertThrows(IllegalArgumentException::class.java) { resolve(microsoft - it + google) }
            assertThrows(IllegalArgumentException::class.java) { resolve(microsoft + google + (it to "invalid")) }
        }
        assertThrows(org.gradle.api.GradleException::class.java) {
            resolve(microsoft + ("BOARDS_GOOGLE_SERVER_CLIENT_ID" to "invalid"))
        }
    }
}
