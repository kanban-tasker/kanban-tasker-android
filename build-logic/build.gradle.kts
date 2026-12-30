plugins {
    `java-gradle-plugin`
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.sam.with.receiver") version "2.4.21"
}

samWithReceiver {
    annotation("org.gradle.api.HasImplicitReceiver")
}

group = "com.johnsontech.kanbantasker.buildlogic"

repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    compileOnly(gradleKotlinDsl())
    implementation("com.android.tools.build:gradle:9.3.1")
    runtimeOnly("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    testImplementation("junit:junit:4.13.2")
    constraints {
        // Patch the Android Gradle plugin's tooling without adding libraries to the app.
        runtimeOnly("com.google.guava:guava:33.7.2-jre")
        // Guava no longer requests Checker Qual. Keep the existing annotation floor.
        runtimeOnly("org.checkerframework:checker-qual:3.43.0")
        runtimeOnly("org.apache.commons:commons-lang3:3.18.0")
        runtimeOnly("org.bitbucket.b_c:jose4j:0.9.6")
        runtimeOnly("org.bouncycastle:bcpkix-jdk18on:1.85")
        runtimeOnly("org.bouncycastle:bcprov-jdk18on:1.85")
        runtimeOnly("org.bouncycastle:bcutil-jdk18on:1.85")
        runtimeOnly("org.jdom:jdom2:2.0.6.1")
    }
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
