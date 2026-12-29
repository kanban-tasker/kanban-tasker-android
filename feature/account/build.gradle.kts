plugins {
    id("kanbantasker.android.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}
android {
    namespace = "com.johnsontech.kanbantasker.feature.account"
    buildFeatures.compose = true
}
dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(project(":core:designsystem"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
}

/** Package only the reviewed documents, without adding the checkout to the asset search path. */
abstract class PackageAttributions : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val documents: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun packageDocuments() {
        documents.forEach { check(it.isFile && it.length() > 0) { "Missing attribution file: " + it.name } }
        files.sync {
            from(documents)
            into(output)
            eachFile { path = "notices/" + name }
        }
    }
}

androidComponents.onVariants { variant ->
    val suffix = variant.name.replaceFirstChar { it.uppercase() }
    val prepare =
        tasks.register<PackageAttributions>("package" + suffix + "Attributions") {
            documents.from(
                rootProject.file("LICENSE.txt"),
                rootProject.file("THIRD_PARTY_NOTICES.md"),
                rootProject.file("THIRD_PARTY_LICENSES.txt"),
            )
        }
    variant.sources.assets?.addGeneratedSourceDirectory(prepare, PackageAttributions::output)
}
