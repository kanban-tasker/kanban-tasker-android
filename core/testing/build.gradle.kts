plugins {
    id("kanbantasker.android.library")
}

android { namespace = "com.johnsontech.kanbantasker.core.testing" }

dependencies {
    api(project(":core:domain"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
    api(libs.mockk)
}
