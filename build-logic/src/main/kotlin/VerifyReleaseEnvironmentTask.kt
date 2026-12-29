import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class VerifyReleaseEnvironmentTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val expectedEnvironment: Property<String>

    @get:Input
    abstract val configuredEnvironmentLiteral: Property<String>

    @get:Input
    abstract val expectedApplicationId: Property<String>

    @get:Input
    abstract val configuredApplicationId: Property<String>

    @get:Input
    abstract val expectedApiBaseUrl: Property<String>

    @get:Input
    abstract val configuredApiBaseUrlLiteral: Property<String>

    @get:Input
    abstract val expectedWebBaseUrl: Property<String>

    @get:Input
    abstract val configuredWebBaseUrlLiteral: Property<String>

    @get:Input
    abstract val endpointPolicy: Property<String>

    @get:Input
    abstract val playBillingEnabled: Property<Boolean>

    @get:Input
    abstract val playPurchaseDeliveryTestEnabled: Property<Boolean>

    @get:Input
    abstract val expectedPlayPurchaseDeliveryTestEnabled: Property<Boolean>

    @get:Input
    abstract val googleSignInEnabled: Property<Boolean>

    @get:Input
    abstract val googleServerClientIdLiteral: Property<String>

    @get:Input
    abstract val expectedFirebaseProject: Property<String>

    @get:Input
    abstract val configuredFirebaseProjectLiteral: Property<String>

    @get:OutputFile
    abstract val verificationMarker: RegularFileProperty

    @TaskAction
    fun verify() {
        val environment = decode("ENVIRONMENT", configuredEnvironmentLiteral.get())
        val apiBaseUrl = decode("API_BASE_URL", configuredApiBaseUrlLiteral.get())
        val webBaseUrl = decode("WEB_BASE_URL", configuredWebBaseUrlLiteral.get())
        ReleaseEnvironmentPolicy.verifyEnvironment(environment, expectedEnvironment.get())
        ReleaseEnvironmentPolicy.verifyApplicationId(configuredApplicationId.get(), expectedApplicationId.get())
        when (endpointPolicy.get()) {
            "exact" -> ReleaseEnvironmentPolicy.verifyEndpoint("API_BASE_URL", apiBaseUrl, expectedApiBaseUrl.get())
            "play-local" -> ReleaseEnvironmentPolicy.verifyPlayLocalEndpoint("API_BASE_URL", apiBaseUrl)
            else -> error("Unknown endpoint policy '${endpointPolicy.get()}'.")
        }
        ReleaseEnvironmentPolicy.verifyEndpoint("WEB_BASE_URL", webBaseUrl, expectedWebBaseUrl.get())
        ReleaseEnvironmentPolicy.verifyPlayBillingEnabled(playBillingEnabled.get(), expectedEnvironment.get())
        ReleaseEnvironmentPolicy.verifyPlayPurchaseDeliveryTestGate(
            configured = playPurchaseDeliveryTestEnabled.get(),
            expected = expectedPlayPurchaseDeliveryTestEnabled.get(),
            environment = expectedEnvironment.get(),
        )
        ReleaseEnvironmentPolicy.verifyGoogleConfiguration(
            enabled = googleSignInEnabled.get(),
            serverClientId = decode("GOOGLE_SERVER_CLIENT_ID", googleServerClientIdLiteral.get()),
            environment = expectedEnvironment.get(),
        )
        ReleaseEnvironmentPolicy.verifyFirebaseProject(
            configured = decode("FIREBASE_PROJECT_ID", configuredFirebaseProjectLiteral.get()),
            expected = expectedFirebaseProject.get(),
            environment = expectedEnvironment.get(),
        )
        ReleaseEnvironmentPolicy.verifyMergedManifest(mergedManifest.get().asFile, expectedApplicationId.get())
        writeVerificationMarker()
    }

    private fun decode(
        fieldName: String,
        literal: String,
    ): String = ReleaseEnvironmentPolicy.decodeBuildConfigString(fieldName, literal)

    private fun writeVerificationMarker() {
        verificationMarker.get().asFile.apply {
            parentFile.mkdirs()
            writeText("${expectedEnvironment.get()}:${expectedApplicationId.get()}:verified\n")
        }
    }
}
