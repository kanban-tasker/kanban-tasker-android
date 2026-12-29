import org.gradle.api.GradleException
import org.w3c.dom.Element
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

internal object ReleaseEnvironmentPolicy {
    fun verifyRequiredPublicFlavors(
        configuredFlavors: Map<String, String?>,
        expectedDimension: String,
        expectedFlavorNames: Set<String>,
    ) {
        val invalidFlavors =
            expectedFlavorNames.filter { flavorName -> configuredFlavors[flavorName] != expectedDimension }
        if (invalidFlavors.isNotEmpty()) {
            throw GradleException(
                "Public release flavors must exist in the '$expectedDimension' dimension: " +
                    invalidFlavors.sorted().joinToString(),
            )
        }
    }

    fun decodeBuildConfigString(
        fieldName: String,
        literal: String,
    ): String {
        if (literal.length < 2 || literal.first() != '"' || literal.last() != '"') {
            throw GradleException("BuildConfig.$fieldName must be a string literal.")
        }
        val value = literal.substring(1, literal.lastIndex)
        if ('\\' in value || '"' in value) {
            throw GradleException("BuildConfig.$fieldName must not contain escaped or embedded values.")
        }
        return value
    }

    fun verifyEnvironment(
        configured: String,
        expected: String,
    ) {
        if (configured != expected) {
            throw GradleException("Release environment mismatch. Expected '$expected', but found '$configured'.")
        }
    }

    fun verifyApplicationId(
        configured: String,
        expected: String,
    ) {
        if (configured != expected) {
            throw GradleException("Release applicationId mismatch. Expected '$expected', but found '$configured'.")
        }
    }

    fun verifyEndpoint(
        label: String,
        configured: String,
        expected: String,
    ) {
        val uri = parseUri(label, configured)
        requireHttps(label, uri)
        requireCleanOrigin(label, uri)
        requirePublicHost(label, uri.host)
        if (configured != expected) {
            throw GradleException("$label must be exactly '$expected', but found '$configured'.")
        }
    }

    fun verifyPlayLocalEndpoint(
        label: String,
        configured: String,
    ) {
        if (configured.isBlank()) {
            throw GradleException(
                "$label is required for stagingPlayLocal. Pass -Pkanban.playLocalApiBaseUrl=<https-url> " +
                    "or set KANBAN_PLAY_LOCAL_API_BASE_URL.",
            )
        }
        val uri = parseUri(label, configured)
        requireHttps(label, uri)
        requireCleanOrigin(label, uri)
        requirePublicHost(label, uri.host)
        if (uri.host.lowercase() in RESERVED_PRODUCT_HOSTS || PRODUCT_HOST_SUFFIXES.any(uri.host.lowercase()::endsWith)) {
            throw GradleException("$label for stagingPlayLocal cannot reference a hosted staging or production service.")
        }
    }

    fun verifyPlayBillingEnabled(
        enabled: Boolean,
        environment: String,
    ) {
        if (!enabled) {
            throw GradleException("Google Play Billing must be enabled for the guarded $environment variant.")
        }
    }

    fun verifyPlayPurchaseDeliveryTestGate(
        configured: Boolean,
        expected: Boolean,
        environment: String,
    ) {
        if (configured != expected) {
            throw GradleException(
                "PLAY_PURCHASE_DELIVERY_TEST_ENABLED must be $expected for the guarded $environment variant.",
            )
        }
    }

    fun verifyGoogleConfiguration(
        enabled: Boolean,
        serverClientId: String,
        environment: String,
    ) {
        if (!enabled && environment == "staging") {
            throw GradleException("Google sign-in must be enabled for the guarded $environment variant.")
        }
        if (!enabled) return
        if (!GOOGLE_CLIENT_ID.matches(serverClientId)) {
            throw GradleException(
                "GOOGLE_SERVER_CLIENT_ID must be a non-placeholder Google web client ID when Google sign-in is enabled.",
            )
        }
        if (serverClientId.contains("localhost", ignoreCase = true) || serverClientId.contains("ngrok", ignoreCase = true)) {
            throw GradleException("$environment Google configuration cannot reference localhost or ngrok.")
        }
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
            .digest(serverClientId.toByteArray()).joinToString("") { "%02x".format(it) }
        if (environment == "community" && fingerprint in EXPECTED_CLIENT_FINGERPRINTS.values) {
            throw GradleException("An independent server requires its own Google OAuth registration.")
        }
        EXPECTED_CLIENT_FINGERPRINTS[environment]?.let { expected ->
            if (fingerprint != expected) {
                throw GradleException(
                    "$environment Google sign-in must use its environment-specific web client ID.",
                )
            }
        }
    }

    fun verifyFirebaseProject(
        configured: String,
        expected: String,
        environment: String,
    ) {
        if (configured != expected) {
            throw GradleException(
                "$environment Firebase configuration must use project '$expected', but found '$configured'.",
            )
        }
    }

    fun verifyMergedManifest(
        manifest: File,
        expectedApplicationId: String,
    ) {
        val document = secureDocumentBuilderFactory().newDocumentBuilder().parse(manifest)
        val manifestApplicationId = document.documentElement.getAttribute("package")
        verifyApplicationId(manifestApplicationId, expectedApplicationId)
        val applications = document.getElementsByTagName("application")
        if (applications.length != 1) {
            throw GradleException("Merged manifest must contain exactly one application element.")
        }
        val application = applications.item(0) as? Element
            ?: throw GradleException("Merged manifest application element is invalid.")
        val cleartext = application.getAttributeNS(ANDROID_NAMESPACE, "usesCleartextTraffic")
        if (cleartext != "false") {
            throw GradleException(
                "Merged manifest for $expectedApplicationId must set android:usesCleartextTraffic=\"false\".",
            )
        }
    }

    private fun parseUri(
        label: String,
        value: String,
    ): URI =
        runCatching { URI(value) }
            .getOrElse { throw GradleException("$label is not a valid URI.", it) }

    private fun requireHttps(
        label: String,
        uri: URI,
    ) {
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            throw GradleException("$label must use HTTPS.")
        }
    }

    private fun requireCleanOrigin(
        label: String,
        uri: URI,
    ) {
        val hasInvalidPath = uri.path.isNotEmpty() && uri.path != "/"
        if (
            uri.isOpaque ||
            uri.userInfo != null ||
            uri.host.isNullOrBlank() ||
            uri.port != -1 ||
            uri.query != null ||
            uri.fragment != null ||
            hasInvalidPath
        ) {
            throw GradleException(
                "$label must be a clean HTTPS origin without credentials, custom ports, paths, queries, or fragments.",
            )
        }
    }

    private fun requirePublicHost(
        label: String,
        host: String,
    ) {
        if (isForbiddenHost(host)) {
            throw GradleException("$label cannot use a loopback, emulator, private-network, or local host.")
        }
    }

    private fun isForbiddenHost(host: String): Boolean {
        val normalized = host.trim('[', ']').lowercase()
        if (normalized in LOCAL_HOSTS || LOCAL_SUFFIXES.any(normalized::endsWith)) return true
        val address = parseLiteralAddress(normalized) ?: return false
        return address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isSiteLocalAddress ||
            address.isLinkLocalAddress ||
            address.isUniqueLocalIpv6()
    }

    private fun parseLiteralAddress(host: String): InetAddress? {
        val isIpLiteral = IPV4_LITERAL.matches(host) || ':' in host
        if (!isIpLiteral) return null
        return runCatching { InetAddress.getByName(host) }.getOrNull()
    }

    private fun InetAddress.isUniqueLocalIpv6(): Boolean {
        if (this !is Inet6Address) return false
        return address.first().toInt() and IPV6_UNIQUE_LOCAL_MASK == IPV6_UNIQUE_LOCAL_PREFIX
    }

    private fun secureDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isXIncludeAware = false
            isExpandEntityReferences = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }

    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    private const val IPV6_UNIQUE_LOCAL_MASK = 0xfe
    private const val IPV6_UNIQUE_LOCAL_PREFIX = 0xfc
    private val IPV4_LITERAL = Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")
    private val LOCAL_HOSTS = setOf("localhost", "host.docker.internal")
    private val LOCAL_SUFFIXES = setOf(".localhost", ".local", ".internal", ".lan", ".home")
    private val RESERVED_PRODUCT_HOSTS =
        setOf(
            "api.kanbantasker.app",
            "api-staging.kanbantasker.app",
            "billing.johnsontech.co",
            "billing-staging.johnsontech.co",
        )
    private val PRODUCT_HOST_SUFFIXES = setOf(".kanbantasker.app", ".johnsontech.co")
    private val GOOGLE_CLIENT_ID = Regex("[0-9]+-[a-z0-9_-]+\\.apps\\.googleusercontent\\.com")
    private val EXPECTED_CLIENT_FINGERPRINTS =
        mapOf(
            "staging" to "6bc03013a8c8b1558a2c70ec9e986b846772f7496260f4d6d0274b04bc5c8591",
            "production" to "5709b7eb6f2554e87c9b525e1f10f22c36feb369ddb9ee09f5b828f5643e404c",
        )
}
