import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

class MsalManifestVerificationPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.withPlugin("com.android.application") {
            val aggregate =
                tasks.register("verifyMsalRedirectManifests") {
                    group = "verification"
                    description = "Verifies every app variant's packaged MSAL redirect."
                }
            val androidComponents = extensions.getByType<ApplicationAndroidComponentsExtension>()
            androidComponents.onVariants(androidComponents.selector().all()) { variant ->
                val verification = registerVerification(variant)
                aggregate.configure { dependsOn(verification) }
                attachToPackaging(variant, verification)
            }
            tasks.matching { it.name == "check" }.configureEach { dependsOn(aggregate) }
        }
    }

    private fun Project.registerVerification(variant: ApplicationVariant) =
        tasks.register<VerifyMsalRedirectManifestTask>(variant.computeTaskName("verify", "MsalRedirectManifest")) {
            group = "verification"
            description = "Verifies the ${variant.name} merged-manifest MSAL redirect."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            expectedApplicationId.set(variant.applicationId)
            expectedScheme.set(variant.manifestPlaceholder("msalRedirectScheme"))
            expectedHost.set(variant.manifestPlaceholder("msalRedirectHost"))
            expectedPath.set(variant.manifestPlaceholder("msalRedirectPath"))
        }

    private fun ApplicationVariant.manifestPlaceholder(name: String) =
        manifestPlaceholders.map { placeholders ->
            placeholders[name] ?: error("Missing $name for variant ${this.name}.")
        }

    private fun Project.attachToPackaging(
        variant: ApplicationVariant,
        verification: Any,
    ) {
        val variantName = variant.name.replaceFirstChar(Char::uppercaseChar)
        val assembleTask = "assemble$variantName"
        val bundleTask = "bundle$variantName"
        tasks.matching { it.name == assembleTask || it.name == bundleTask }.configureEach {
            dependsOn(verification)
        }
    }
}
