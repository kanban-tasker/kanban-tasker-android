import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import io.gitlab.arturbosch.detekt.Detekt
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.tasks.JavaExec

plugins {
    id("kanbantasker.module-boundaries")
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.protobuf) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.play.publisher) apply false
}

subprojects {
    pluginManager.withPlugin("io.gitlab.arturbosch.detekt") {
        extensions.configure<DetektExtension> {
            buildUponDefaultConfig = true
            allRules = false
            config.setFrom(rootProject.file("config/detekt/detekt.yml"))
            basePath = rootProject.projectDir.absolutePath
        }
        tasks.withType<Detekt>().configureEach {
            jvmTarget = "17"
        }
    }
    pluginManager.withPlugin("com.google.devtools.ksp") {
        dependencies.constraints.add("ksp", "com.google.guava:guava:33.7.2-jre")
    }
    pluginManager.withPlugin("org.jlleitschuh.gradle.ktlint") {
        dependencies.constraints.add("ktlint", "ch.qos.logback:logback-classic:1.5.34")
        dependencies.constraints.add("ktlint", "ch.qos.logback:logback-core:1.5.34")
        val ktlintClasspath = configurations.named("ktlint") {
            attributes {
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            }
        }
        val kotlinSources = fileTree("src") {
            include("**/*.kt")
            exclude("**/build/**", "**/generated/**")
        }
        val sourceCheck = tasks.register<JavaExec>("ktlintKotlinSourceCheck") {
            group = "verification"
            description = "Checks Kotlin production and test sources with Ktlint."
            classpath = ktlintClasspath.get()
            mainClass.set("com.pinterest.ktlint.Main")
            args("src/**/*.kt")
            workingDir(projectDir)
            inputs.files(kotlinSources)
            outputs.upToDateWhen { false }
            onlyIf { !kotlinSources.isEmpty }
        }
        val sourceFormat = tasks.register<JavaExec>("ktlintKotlinSourceFormat") {
            group = "formatting"
            description = "Formats Kotlin production and test sources with Ktlint."
            classpath = ktlintClasspath.get()
            mainClass.set("com.pinterest.ktlint.Main")
            args("-F", "src/**/*.kt")
            workingDir(projectDir)
            inputs.files(kotlinSources)
            outputs.upToDateWhen { false }
            onlyIf { !kotlinSources.isEmpty }
        }
        tasks.named("ktlintCheck").configure { dependsOn(sourceCheck) }
        tasks.named("ktlintFormat").configure { dependsOn(sourceFormat) }
    }
}
