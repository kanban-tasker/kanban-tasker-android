import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import com.android.build.api.variant.BuildConfigField
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import java.io.Serializable

class ReleaseEnvironmentVerificationPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.withPlugin("com.android.application") {
            val aggregate =
                tasks.register("verifyPublicReleaseEnvironments") {
                    group = "verification"
                    description = "Verifies staging-local, staging, and production identities, endpoints, and cleartext policy."
                }
            val androidComponents = extensions.getByType<ApplicationAndroidComponentsExtension>()
            androidComponents.finalizeDsl { extension ->
                ReleaseEnvironmentPolicy.verifyRequiredPublicFlavors(
                    configuredFlavors = extension.productFlavors.associate { it.name to it.dimension },
                    expectedDimension = ENVIRONMENT_DIMENSION,
                    expectedFlavorNames = GUARDED_ENVIRONMENTS.keys,
                )
            }
            androidComponents.onVariants(androidComponents.selector().all()) { variant ->
                val environment = variant.guardedEnvironment() ?: return@onVariants
                val verification = registerVerification(variant, environment)
                aggregate.configure { dependsOn(verification) }
                attachToBuildAndPublish(variant, verification)
            }
            tasks.matching { it.name == "check" }.configureEach { dependsOn(aggregate) }
        }
    }

    private fun Project.registerVerification(
        variant: ApplicationVariant,
        environment: GuardedEnvironment,
    ) =
        tasks.register<VerifyReleaseEnvironmentTask>(variant.computeTaskName("verify", "ReleaseEnvironment")) {
            group = "verification"
            description = "Verifies the ${variant.name} public release environment."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            expectedEnvironment.set(environment.name)
            configuredEnvironmentLiteral.set(variant.buildConfigStringLiteral("ENVIRONMENT"))
            expectedApplicationId.set(environment.applicationId)
            configuredApplicationId.set(variant.applicationId)
            expectedApiBaseUrl.set(environment.apiBaseUrl)
            configuredApiBaseUrlLiteral.set(variant.buildConfigStringLiteral("API_BASE_URL"))
            expectedWebBaseUrl.set(environment.webBaseUrl)
            configuredWebBaseUrlLiteral.set(variant.buildConfigStringLiteral("WEB_BASE_URL"))
            endpointPolicy.set(environment.endpointPolicy)
            playBillingEnabled.set(variant.buildConfigBoolean("PLAY_BILLING_ENABLED"))
            playPurchaseDeliveryTestEnabled.set(variant.buildConfigBoolean("PLAY_PURCHASE_DELIVERY_TEST_ENABLED"))
            expectedPlayPurchaseDeliveryTestEnabled.set(environment.playPurchaseDeliveryTestEnabled)
            googleSignInEnabled.set(variant.buildConfigBoolean("GOOGLE_SIGN_IN_ENABLED"))
            googleServerClientIdLiteral.set(variant.buildConfigStringLiteral("GOOGLE_SERVER_CLIENT_ID"))
            expectedFirebaseProject.set(environment.firebaseProject)
            configuredFirebaseProjectLiteral.set(variant.buildConfigStringLiteral("FIREBASE_PROJECT_ID"))
            verificationMarker.set(
                layout.buildDirectory.file(
                    "intermediates/release_environment_verification/${variant.name}/verified.txt",
                ),
            )
        }

    private fun ApplicationVariant.guardedEnvironment(): GuardedEnvironment? {
        val environmentName = productFlavors.firstOrNull { it.first == ENVIRONMENT_DIMENSION }?.second
        return GUARDED_ENVIRONMENTS[environmentName]
    }

    private fun ApplicationVariant.buildConfigStringLiteral(name: String): Provider<String> {
        val fields = buildConfigFields ?: error("BuildConfig generation is disabled for variant ${this.name}.")
        return fields.map { values -> values.requiredStringLiteral(name, this.name) }
    }

    private fun ApplicationVariant.buildConfigBoolean(name: String): Provider<Boolean> {
        val fields = buildConfigFields ?: error("BuildConfig generation is disabled for variant ${this.name}.")
        return fields.map { values ->
            val field = values[name] ?: error("Missing BuildConfig.$name for variant ${this.name}.")
            require(field.type == "boolean") { "BuildConfig.$name must be a boolean for variant ${this.name}." }
            field.value.toString().toBooleanStrict()
        }
    }

    private fun Map<String, BuildConfigField<out Serializable>>.requiredStringLiteral(
        name: String,
        variantName: String,
    ): String {
        val field = this[name] ?: error("Missing BuildConfig.$name for variant $variantName.")
        require(field.type == "String") { "BuildConfig.$name must be a String for variant $variantName." }
        return field.value.toString()
    }

    private fun Project.attachToBuildAndPublish(
        variant: ApplicationVariant,
        verification: TaskProvider<VerifyReleaseEnvironmentTask>,
    ) {
        val variantName = variant.name.replaceFirstChar(Char::uppercaseChar)
        val guardedTasks =
            setOf(
                "assemble$variantName",
                "bundle$variantName",
                "publish${variantName}Apk",
                "publish${variantName}Bundle",
            )
        tasks.matching { it.name in guardedTasks }.configureEach { dependsOn(verification) }
    }

    private data class GuardedEnvironment(
        val name: String,
        val applicationId: String,
        val apiBaseUrl: String,
        val webBaseUrl: String,
        val endpointPolicy: String = "exact",
        val playPurchaseDeliveryTestEnabled: Boolean = false,
        val firebaseProject: String,
    )

    private companion object {
        const val ENVIRONMENT_DIMENSION = "environment"
        val GUARDED_ENVIRONMENTS =
            listOf(
                GuardedEnvironment(
                    name = "staging",
                    applicationId = "com.johnsontech.kanbantasker.staging",
                    apiBaseUrl = "",
                    webBaseUrl = "https://staging.kanbantasker.app/",
                    endpointPolicy = "play-local",
                    playPurchaseDeliveryTestEnabled = true,
                    firebaseProject = "johnsontech-kanban-staging",
                ).let { "stagingPlayLocal" to it },
                GuardedEnvironment(
                    name = "staging",
                    applicationId = "com.johnsontech.kanbantasker.staging",
                    apiBaseUrl = "https://api-staging.kanbantasker.app/",
                    webBaseUrl = "https://staging.kanbantasker.app/",
                    firebaseProject = "johnsontech-kanban-staging",
                ).let { "staging" to it },
                GuardedEnvironment(
                    name = "production",
                    applicationId = "com.johnsontech.kanbantasker",
                    apiBaseUrl = "https://api.kanbantasker.app/",
                    webBaseUrl = "https://cloud.kanbantasker.app/",
                    firebaseProject = "johnsontech-kanban-prod",
                ).let { "production" to it },
            ).toMap()
    }
}
