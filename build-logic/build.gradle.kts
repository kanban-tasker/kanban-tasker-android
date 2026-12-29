plugins {
    `kotlin-dsl`
}

group = "com.johnsontech.kanbantasker.buildlogic"

repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation("com.android.tools.build:gradle:9.3.1")
    testImplementation("junit:junit:4.13.2")
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "kanbantasker.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("moduleBoundaries") {
            id = "kanbantasker.module-boundaries"
            implementationClass = "ModuleBoundaryConventionPlugin"
        }
        register("msalManifestVerification") {
            id = "kanbantasker.msal-manifest-verification"
            implementationClass = "MsalManifestVerificationPlugin"
        }
        register("releaseEnvironmentVerification") {
            id = "kanbantasker.release-environment-verification"
            implementationClass = "ReleaseEnvironmentVerificationPlugin"
        }
    }
}
