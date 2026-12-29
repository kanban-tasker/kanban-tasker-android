plugins {
    id("kanbantasker.android.library")
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

android { namespace = "com.johnsontech.kanbantasker.core.domain" }

dependencies {
    api(project(":core:common"))
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
