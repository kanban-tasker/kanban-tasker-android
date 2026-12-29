import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

abstract class VerifyMsalRedirectManifestTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val expectedApplicationId: Property<String>

    @get:Input
    abstract val expectedScheme: Property<String>

    @get:Input
    abstract val expectedHost: Property<String>

    @get:Input
    abstract val expectedPath: Property<String>

    @TaskAction
    fun verify() {
        val expected = Redirect(expectedScheme.get(), expectedHost.get(), expectedPath.get())
        requireValidExpectedRedirect(expected)
        val redirects = browserRedirects(mergedManifest.get().asFile)
        if (expected !in redirects) {
            throw GradleException(
                "Merged manifest MSAL redirect mismatch. Expected $expected but found ${redirects.ifEmpty { listOf("none") }}.",
            )
        }
    }

    private fun requireValidExpectedRedirect(expected: Redirect) {
        if (expected.scheme != MSAL_SCHEME) {
            throw GradleException("MSAL redirect scheme must be $MSAL_SCHEME, but was ${expected.scheme}.")
        }
        if (expected.host != expectedApplicationId.get()) {
            throw GradleException(
                "MSAL redirect host ${expected.host} must match applicationId ${expectedApplicationId.get()}.",
            )
        }
        if (!expected.path.startsWith('/')) {
            throw GradleException("MSAL redirect path must be absolute, but was ${expected.path}.")
        }
    }

    private fun browserRedirects(manifest: File): List<Redirect> {
        val document = secureDocumentBuilderFactory().newDocumentBuilder().parse(manifest)
        val activities = document.getElementsByTagName("activity")
        for (index in 0 until activities.length) {
            val activity = activities.item(index) as? Element ?: continue
            if (activity.androidAttribute("name") == BROWSER_TAB_ACTIVITY) return activity.redirects()
        }
        throw GradleException("Merged manifest does not contain $BROWSER_TAB_ACTIVITY.")
    }

    private fun Element.redirects(): List<Redirect> {
        val dataElements = getElementsByTagName("data")
        return buildList {
            for (index in 0 until dataElements.length) {
                val data = dataElements.item(index) as? Element ?: continue
                add(Redirect(data.androidAttribute("scheme"), data.androidAttribute("host"), data.androidAttribute("path")))
            }
        }
    }

    private fun Element.androidAttribute(name: String): String = getAttributeNS(ANDROID_NAMESPACE, name)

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

    private data class Redirect(
        val scheme: String,
        val host: String,
        val path: String,
    )

    private companion object {
        const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
        const val BROWSER_TAB_ACTIVITY = "com.microsoft.identity.client.BrowserTabActivity"
        const val MSAL_SCHEME = "msauth"
    }
}
