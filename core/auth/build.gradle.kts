plugins {
    id("kanbantasker.android.library")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.protobuf)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.johnsontech.kanbantasker.core.auth"
    testOptions.unitTests.isIncludeAndroidResources = false
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}" }
    generateProtoTasks {
        all().configureEach {
            builtins { create("java") { option("lite") } }
        }
    }
}

dependencies {
    api(project(":core:domain"))
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.browser)
    implementation(libs.msal)
    constraints {
        implementation(libs.httpcore5) {
            because("MSAL requests an older HTTP Core affected by GHSA-hf6x-8p5f-cgmf")
        }
        implementation(libs.opentelemetry.api) {
            because("MSAL requests an older OpenTelemetry API affected by GHSA-ccrj-gw8r-854m")
        }
    }
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.protobuf.javalite)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.coroutines.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.junit)
    androidTestRuntimeOnly(libs.androidx.test.runner)
}
