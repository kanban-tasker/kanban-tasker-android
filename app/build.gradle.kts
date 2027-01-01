import VerifyDevelopmentFirebaseEnvironmentTask
import com.android.build.api.dsl.ManagedVirtualDevice
import com.android.build.api.variant.BuildConfigField
import org.gradle.api.GradleException
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    id("kanbantasker.msal-manifest-verification")
    id("kanbantasker.release-environment-verification")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.baselineprofile)
}

val studioProfile = StudioProfile.load(rootDir) { providers.environmentVariable(it).orNull }
val releaseVersion = AndroidReleaseVersion.parse(rootDir.resolve("release-versions.json").readText())
val kanbanVersionName = studioProfile?.versionName ?:
    providers
        .environmentVariable("KANBAN_VERSION_NAME")
        .orElse(releaseVersion.name)
        .get()
val kanbanVersionCode = studioProfile?.versionCode ?:
    providers
        .environmentVariable("KANBAN_VERSION_CODE")
        .map(String::toInt)
        .orElse(releaseVersion.code)
        .get()

val playLocalApiBaseUrl =
    providers
        .gradleProperty("kanban.playLocalApiBaseUrl")
        .orElse(providers.environmentVariable("KANBAN_PLAY_LOCAL_API_BASE_URL"))
        .orElse("")
        .get()

val buildInputs = AndroidBuildInputs(
    environment = { providers.environmentVariable(it).orNull },
    property = { providers.gradleProperty(it).orNull },
    studio = studioProfile,
    firebaseRegistration = { StudioProfile.firebaseRegistration(gradle.gradleUserHomeDir, it) },
)
val signingFlavor = studioProfile?.takeIf { buildInputs.studioSigning }?.signedFlavor(
    property = { providers.gradleProperty(it).orNull },
    root = rootDir,
)

fun environmentValue(name: String): String = buildInputs.managed(name)

fun independentHelpUrl(key: String): String {
    val raw = buildInputs.community(key)
    if (raw.isBlank()) return ""
    val uri = URI(raw)
    val host = uri.host?.trimEnd('.')?.lowercase()
    require(uri.scheme == "https" && !host.isNullOrEmpty() && uri.rawUserInfo == null &&
        uri.rawQuery == null && uri.rawFragment == null &&
        host != "kanbantasker.app" && !host.endsWith(".kanbantasker.app") &&
        host != "johnsontech.co" && !host.endsWith(".johnsontech.co")) { "Use an independent HTTPS $key without credentials, query or fragment" }
    return uri.toASCIIString()
}

fun independentOrigin(key: String, port: Int): String {
    val origin = buildInputs.community(key).ifBlank { "http://127.0.0.1:$port" }.trimEnd('/')
    val uri = URI(origin)
    require(uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null &&
        uri.rawFragment == null && uri.rawPath.isEmpty() &&
        (uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1"))) { "Invalid $key origin" }
    val host = uri.host.lowercase().trimEnd('.')
    require(listOf("kanbantasker.app", "johnsontech.co").none { host == it || host.endsWith(".$it") }) {
        "Use an independent installation"
    }
    return origin
}

val boardsApi = independentOrigin("BOARDS_API", 51470)
val boardsWeb = independentOrigin("BOARDS_WEB", 51472)
val independentAuth = IndependentAuth.resolve(boardsApi, boardsWeb, buildInputs::community)

tasks.register("printProviderPackage") {
    description = "Print the package ID used to register providers for the configured BOARDS_API"
    val id = IndependentAuth.providerApplicationId(boardsApi)
    doLast { println(id) }
}

data class MsalRedirect(
    val scheme: String,
    val host: String,
    val path: String,
)

fun msalRedirect(
    value: String,
    expectedHost: String,
): MsalRedirect {
    if (value.isBlank()) return MsalRedirect("msauth", expectedHost, "/not-configured")
    val uri = runCatching { URI(value) }.getOrElse { throw GradleException("Invalid MSAL redirect URI for $expectedHost.", it) }
    val redirect = MsalRedirect(uri.scheme.orEmpty(), uri.host.orEmpty(), uri.path.orEmpty())
    if (
        redirect.scheme != "msauth" ||
        redirect.host != expectedHost ||
        redirect.path.isBlank() ||
        redirect.path == "/" ||
        uri.query != null ||
        uri.fragment != null
    ) {
        throw GradleException("MSAL redirect must be msauth://$expectedHost/<signature-hash>.")
    }
    return redirect
}

android {
    namespace = "com.johnsontech.kanbantasker"
    compileSdk = 37
    ndkVersion = "27.2.12479018"

    val uploadSigningConfig =
        environmentValue("KANBAN_ANDROID_KEYSTORE_PATH")
            .takeIf { it.isNotBlank() }
            ?.let { keyStorePath ->
                signingConfigs.create("upload") {
                    storeFile = file(keyStorePath)
                    storePassword = environmentValue("KANBAN_ANDROID_KEYSTORE_PASSWORD")
                    keyAlias = environmentValue("KANBAN_ANDROID_KEY_ALIAS")
                    keyPassword = environmentValue("KANBAN_ANDROID_KEY_PASSWORD")
                }
            }

    defaultConfig {
        applicationId = "com.johnsontech.kanbantasker"
        minSdk = 26
        targetSdk = 37
        versionCode = kanbanVersionCode
        versionName = kanbanVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        buildConfigField("String", "PRIVACY_URL", "\"https://kanbantasker.app/privacy\"")
        buildConfigField("String", "SUPPORT_URL", "\"https://kanbantasker.app/support\"")
        buildConfigField("String", "ENTRA_TENANT_ID", "\"\"")
        buildConfigField("boolean", "SERVER_OIDC", "false")
        buildConfigField("boolean", "APPLE_SIGN_IN_ENABLED", "true")
    }

    flavorDimensions += "environment"
    productFlavors {
        create("development") {
            dimension = "environment"
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            buildConfigField("String", "ENVIRONMENT", "\"development\"")
            buildConfigField("String", "API_BASE_URL", "\"http://127.0.0.1:5002/\"")
            buildConfigField("String", "WEB_BASE_URL", "\"http://127.0.0.1:5173/\"")
            buildConfigField("boolean", "PLAY_BILLING_ENABLED", "false")
            buildConfigField("boolean", "PLAY_PURCHASE_DELIVERY_TEST_ENABLED", "false")
            buildConfigField(
                "boolean",
                "GOOGLE_SIGN_IN_ENABLED",
                environmentValue("KANBAN_GOOGLE_SIGN_IN_ENABLED_DEVELOPMENT").ifBlank { "true" },
            )
            val googleServerClientId =
                environmentValue("KANBAN_GOOGLE_SERVER_CLIENT_ID_DEVELOPMENT")
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"$googleServerClientId\"")
            buildConfigField("String", "ENTRA_CLIENT_ID", "\"${environmentValue("KANBAN_ENTRA_CLIENT_ID_DEVELOPMENT")}\"")
            val entraRedirect = environmentValue("KANBAN_ENTRA_REDIRECT_URI_DEVELOPMENT")
            val msalRedirect = msalRedirect(entraRedirect, "com.johnsontech.kanbantasker.debug")
            buildConfigField("String", "ENTRA_REDIRECT_URI", "\"$entraRedirect\"")
            buildConfigField("String", "ENTRA_SCOPES", "\"${environmentValue("KANBAN_ENTRA_SCOPES_DEVELOPMENT")}\"")
            buildConfigField("String", "FIREBASE_APPLICATION_ID", "\"${environmentValue("KANBAN_FIREBASE_APPLICATION_ID_DEVELOPMENT")}\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"${environmentValue("KANBAN_FIREBASE_API_KEY_DEVELOPMENT")}\"")
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${environmentValue("KANBAN_FIREBASE_PROJECT_ID_DEVELOPMENT")}\"")
            buildConfigField("String", "FIREBASE_SENDER_ID", "\"${environmentValue("KANBAN_FIREBASE_SENDER_ID_DEVELOPMENT")}\"")
            manifestPlaceholders["usesCleartextTraffic"] = "true"
            manifestPlaceholders["msalRedirectScheme"] = msalRedirect.scheme
            manifestPlaceholders["msalRedirectHost"] = msalRedirect.host
            manifestPlaceholders["msalRedirectPath"] = msalRedirect.path
        }
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField("String", "ENVIRONMENT", "\"staging\"")
            buildConfigField("String", "ENTRA_TENANT_ID", "\"${environmentValue("KANBAN_ENTRA_TENANT_ID")}\"")
            buildConfigField("String", "API_BASE_URL", "\"https://api-staging.kanbantasker.app/\"")
            buildConfigField("String", "WEB_BASE_URL", "\"https://staging.kanbantasker.app/\"")
            buildConfigField("boolean", "PLAY_BILLING_ENABLED", "true")
            buildConfigField("boolean", "PLAY_PURCHASE_DELIVERY_TEST_ENABLED", "false")
            buildConfigField(
                "boolean",
                "GOOGLE_SIGN_IN_ENABLED",
                environmentValue("KANBAN_GOOGLE_SIGN_IN_ENABLED_STAGING").ifBlank { "true" },
            )
            val googleServerClientId =
                environmentValue("KANBAN_GOOGLE_SERVER_CLIENT_ID_STAGING")
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"$googleServerClientId\"")
            buildConfigField("String", "ENTRA_CLIENT_ID", "\"${environmentValue("KANBAN_ENTRA_CLIENT_ID_STAGING")}\"")
            val entraRedirect = environmentValue("KANBAN_ENTRA_REDIRECT_URI_STAGING")
            val msalRedirect = msalRedirect(entraRedirect, "com.johnsontech.kanbantasker.staging")
            buildConfigField("String", "ENTRA_REDIRECT_URI", "\"$entraRedirect\"")
            buildConfigField("String", "ENTRA_SCOPES", "\"${environmentValue("KANBAN_ENTRA_SCOPES_STAGING")}\"")
            buildConfigField("String", "FIREBASE_APPLICATION_ID", "\"${environmentValue("KANBAN_FIREBASE_APPLICATION_ID_STAGING")}\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"${environmentValue("KANBAN_FIREBASE_API_KEY_STAGING")}\"")
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${environmentValue("KANBAN_FIREBASE_PROJECT_ID_STAGING")}\"")
            buildConfigField("String", "FIREBASE_SENDER_ID", "\"${environmentValue("KANBAN_FIREBASE_SENDER_ID_STAGING")}\"")
            manifestPlaceholders["usesCleartextTraffic"] = "false"
            manifestPlaceholders["msalRedirectScheme"] = msalRedirect.scheme
            manifestPlaceholders["msalRedirectHost"] = msalRedirect.host
            manifestPlaceholders["msalRedirectPath"] = msalRedirect.path
        }
        create("stagingPlayLocal") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging-local"
            buildConfigField("String", "ENTRA_TENANT_ID", "\"${environmentValue("KANBAN_ENTRA_TENANT_ID")}\"")
            resValue("string", "app_name", "Kanban Tasker Staging Local")
            buildConfigField("String", "ENVIRONMENT", "\"staging\"")
            buildConfigField("String", "API_BASE_URL", "\"$playLocalApiBaseUrl\"")
            buildConfigField("String", "WEB_BASE_URL", "\"https://staging.kanbantasker.app/\"")
            buildConfigField("boolean", "PLAY_BILLING_ENABLED", "true")
            buildConfigField("boolean", "PLAY_PURCHASE_DELIVERY_TEST_ENABLED", "true")
            buildConfigField(
                "boolean",
                "GOOGLE_SIGN_IN_ENABLED",
                environmentValue("KANBAN_GOOGLE_SIGN_IN_ENABLED_STAGING").ifBlank { "true" },
            )
            val googleServerClientId =
                environmentValue("KANBAN_GOOGLE_SERVER_CLIENT_ID_STAGING")
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"$googleServerClientId\"")
            buildConfigField("String", "ENTRA_CLIENT_ID", "\"${environmentValue("KANBAN_ENTRA_CLIENT_ID_STAGING")}\"")
            val entraRedirect =
                environmentValue("KANBAN_ENTRA_REDIRECT_URI_STAGING_LOCAL")
                    .ifBlank { environmentValue("KANBAN_ENTRA_REDIRECT_URI_STAGING") }
            val msalRedirect = msalRedirect(entraRedirect, "com.johnsontech.kanbantasker.staging")
            buildConfigField("String", "ENTRA_REDIRECT_URI", "\"$entraRedirect\"")
            buildConfigField("String", "ENTRA_SCOPES", "\"${environmentValue("KANBAN_ENTRA_SCOPES_STAGING")}\"")
            buildConfigField("String", "FIREBASE_APPLICATION_ID", "\"${environmentValue("KANBAN_FIREBASE_APPLICATION_ID_STAGING")}\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"${environmentValue("KANBAN_FIREBASE_API_KEY_STAGING")}\"")
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${environmentValue("KANBAN_FIREBASE_PROJECT_ID_STAGING")}\"")
            buildConfigField("String", "FIREBASE_SENDER_ID", "\"${environmentValue("KANBAN_FIREBASE_SENDER_ID_STAGING")}\"")
            manifestPlaceholders["usesCleartextTraffic"] = "false"
            manifestPlaceholders["msalRedirectScheme"] = msalRedirect.scheme
            manifestPlaceholders["msalRedirectHost"] = msalRedirect.host
            manifestPlaceholders["msalRedirectPath"] = msalRedirect.path
        }
        create("storeScreenshot") {
            dimension = "environment"
            applicationIdSuffix = ".screenshots"
            versionNameSuffix = "-store-screenshot"
            resValue("string", "app_name", "Kanban Tasker Store Preview")
            buildConfigField("String", "ENVIRONMENT", "\"store-screenshot\"")
            buildConfigField("String", "API_BASE_URL", "\"https://invalid.invalid/\"")
            buildConfigField("String", "WEB_BASE_URL", "\"https://invalid.invalid/\"")
            buildConfigField("boolean", "PLAY_BILLING_ENABLED", "false")
            buildConfigField("boolean", "PLAY_PURCHASE_DELIVERY_TEST_ENABLED", "false")
            buildConfigField("boolean", "GOOGLE_SIGN_IN_ENABLED", "false")
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"\"")
            buildConfigField("String", "ENTRA_CLIENT_ID", "\"\"")
            buildConfigField(
                "String",
                "ENTRA_REDIRECT_URI",
                "\"msauth://com.johnsontech.kanbantasker.screenshots/store-preview\"",
            )
            buildConfigField("String", "ENTRA_SCOPES", "\"\"")
            buildConfigField("String", "FIREBASE_APPLICATION_ID", "\"\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"\"")
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"\"")
            buildConfigField("String", "FIREBASE_SENDER_ID", "\"\"")
            manifestPlaceholders["usesCleartextTraffic"] = "false"
            manifestPlaceholders["msalRedirectScheme"] = "msauth"
            manifestPlaceholders["msalRedirectHost"] = "com.johnsontech.kanbantasker.screenshots"
            manifestPlaceholders["msalRedirectPath"] = "/store-preview"
        }
        create("community") {
            dimension = "environment"
            // A build for a different server must never inherit a previous server's tokens or queued writes.
            applicationId = independentAuth.applicationId
            versionNameSuffix = "-community"
            buildConfigField("String", "PRIVACY_URL", "\"${independentHelpUrl("BOARDS_PRIVACY_URL")}\"")
            buildConfigField("String", "SUPPORT_URL", "\"${independentHelpUrl("BOARDS_SUPPORT_URL")}\"")
            resValue("string", "app_name", "Boards (Self-hosted)")
            buildConfigField("String", "ENVIRONMENT", "\"community\"")
            buildConfigField("boolean", "SERVER_OIDC", (!independentAuth.providers).toString())
            buildConfigField("boolean", "APPLE_SIGN_IN_ENABLED", independentAuth.appleEnabled.toString())
            buildConfigField("String", "API_BASE_URL", "\"$boardsApi/\"")
            buildConfigField("String", "WEB_BASE_URL", "\"$boardsWeb/\"")
            buildConfigField("boolean", "PLAY_BILLING_ENABLED", "false")
            buildConfigField("boolean", "PLAY_PURCHASE_DELIVERY_TEST_ENABLED", "false")
            val redirect = msalRedirect(independentAuth.microsoftRedirect, independentAuth.applicationId)
            buildConfigField("boolean", "GOOGLE_SIGN_IN_ENABLED", independentAuth.googleClient.isNotEmpty().toString())
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"${independentAuth.googleClient}\"")
            buildConfigField("String", "ENTRA_CLIENT_ID", "\"${independentAuth.microsoftClient}\"")
            buildConfigField("String", "ENTRA_TENANT_ID", "\"${independentAuth.microsoftTenant}\"")
            buildConfigField("String", "ENTRA_REDIRECT_URI", "\"${independentAuth.microsoftRedirect}\"")
            buildConfigField("String", "ENTRA_SCOPES", "\"${independentAuth.microsoftScope}\"")
            buildConfigField("String", "FIREBASE_APPLICATION_ID", "\"\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"\"")
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"\"")
            buildConfigField("String", "FIREBASE_SENDER_ID", "\"\"")
            manifestPlaceholders["usesCleartextTraffic"] = boardsApi.startsWith("http://").toString()
            manifestPlaceholders["msalRedirectScheme"] = "msauth"
            manifestPlaceholders["msalRedirectHost"] = redirect.host
            manifestPlaceholders["msalRedirectPath"] = redirect.path
            manifestPlaceholders["mobileCallbackHost"] = independentAuth.mobileCallbackHost
        }
        create("production") {
            signingConfig = uploadSigningConfig
            dimension = "environment"
            buildConfigField("String", "ENVIRONMENT", "\"production\"")
            buildConfigField("String", "API_BASE_URL", "\"https://api.kanbantasker.app/\"")
            buildConfigField("String", "WEB_BASE_URL", "\"https://cloud.kanbantasker.app/\"")
            buildConfigField("boolean", "PLAY_BILLING_ENABLED", "true")
            buildConfigField("boolean", "PLAY_PURCHASE_DELIVERY_TEST_ENABLED", "false")
            buildConfigField(
                "boolean",
                "GOOGLE_SIGN_IN_ENABLED",
                environmentValue("KANBAN_GOOGLE_SIGN_IN_ENABLED_PRODUCTION").ifBlank { "false" },
            )
            val googleServerClientId =
                environmentValue("KANBAN_GOOGLE_SERVER_CLIENT_ID_PRODUCTION")
            buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"$googleServerClientId\"")
            buildConfigField("String", "ENTRA_CLIENT_ID", "\"${environmentValue("KANBAN_ENTRA_CLIENT_ID_PRODUCTION")}\"")
            val entraRedirect = environmentValue("KANBAN_ENTRA_REDIRECT_URI_PRODUCTION")
            val msalRedirect = msalRedirect(entraRedirect, "com.johnsontech.kanbantasker")
            buildConfigField("String", "ENTRA_REDIRECT_URI", "\"$entraRedirect\"")
            buildConfigField("String", "ENTRA_SCOPES", "\"${environmentValue("KANBAN_ENTRA_SCOPES_PRODUCTION")}\"")
            buildConfigField("String", "FIREBASE_APPLICATION_ID", "\"${environmentValue("KANBAN_FIREBASE_APPLICATION_ID_PRODUCTION")}\"")
            buildConfigField("String", "FIREBASE_API_KEY", "\"${environmentValue("KANBAN_FIREBASE_API_KEY_PRODUCTION")}\"")
            buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${environmentValue("KANBAN_FIREBASE_PROJECT_ID_PRODUCTION")}\"")
            buildConfigField("String", "FIREBASE_SENDER_ID", "\"${environmentValue("KANBAN_FIREBASE_SENDER_ID_PRODUCTION")}\"")
            manifestPlaceholders["usesCleartextTraffic"] = "false"
            manifestPlaceholders["msalRedirectScheme"] = msalRedirect.scheme
            manifestPlaceholders["msalRedirectHost"] = msalRedirect.host
            manifestPlaceholders["msalRedirectPath"] = msalRedirect.path
        }
    }

    if (independentAuth.providers) {
        val overlay = if (independentAuth.mobileCallbackHost.isEmpty()) "providers" else "providersLinked"
        sourceSets.getByName("community").manifest.srcFile("src/$overlay/AndroidManifest.xml")
    }

    buildTypes {
        debug { }
        release {
            ndk.debugSymbolLevel = "SYMBOL_TABLE"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    testOptions.managedDevices.localDevices {
        create("pixel6Api33") {
            device = "Pixel 6"
            apiLevel = 33
            systemImageSource = "aosp-atd"
            testedAbi = "x86_64"
        }
        create("pixel8Api37") {
            device = "Pixel 8"
            apiLevel = 37
            systemImageSource = "google"
            testedAbi = "x86_64"
            pageAlignment = ManagedVirtualDevice.PageAlignment.FORCE_16KB_PAGES
        }
        create("pixelTabletApi37") {
            device = "Pixel Tablet"
            apiLevel = 37
            systemImageSource = "google"
            testedAbi = "x86_64"
            pageAlignment = ManagedVirtualDevice.PageAlignment.FORCE_16KB_PAGES
        }
    }
}

androidComponents {
    beforeVariants(selector().all()) { variant ->
        val flavor = variant.productFlavors.first { it.first == "environment" }.second
        val managedVariant = flavor != "community"
        if (managedVariant != buildInputs.official) variant.enable = false
        if (signingFlavor != null && (variant.buildType != "release" || flavor != signingFlavor)) {
            // A wizard invocation can only package the application whose upload key was selected.
            variant.enable = false
        }
        if (flavor == "community" && variant.buildType == "release" &&
            (!boardsApi.startsWith("https://") || !boardsWeb.startsWith("https://"))) variant.enable = false
    }
    onVariants(selector().all()) { variant ->
        if (studioProfile != null) {
            val flavor = variant.productFlavors.first { it.first == "environment" }.second
            val isApk = signingFlavor != null && gradle.startParameter.taskNames.any {
                it.substringAfterLast(':').startsWith("assemble") || it.substringAfterLast(':').startsWith("package")
            }
            if (isApk) require(flavor == "production" &&
                gradle.startParameter.taskNames.none { it.contains("bundle", ignoreCase = true) }
            ) { "Use an app bundle for Play. Staging APK tests use stagingDebug." }
            val value = studioProfile.microsoftRedirectOverride(flavor, variant.buildType, isApk)
            if (value != null) {
                val host = if (flavor == "staging") "com.johnsontech.kanbantasker.staging" else "com.johnsontech.kanbantasker"
                val redirect = msalRedirect(value, host)
                variant.manifestPlaceholders.put("msalRedirectPath", redirect.path)
                variant.buildConfigFields?.put("ENTRA_REDIRECT_URI", BuildConfigField("String", "\"$value\"", null))
                if (value.isEmpty()) {
                    for (field in listOf("ENTRA_CLIENT_ID", "ENTRA_SCOPES")) {
                        variant.buildConfigFields?.put(field, BuildConfigField("String", "\"\"", null))
                    }
                }
            }
            if (variant.buildType == "release" && flavor in setOf("staging", "production")) {
                val key = "KANBAN_FIREBASE_API_KEY_${flavor.uppercase()}"
                val complete = environmentValue(key).isNotBlank()
                val suffix = variant.name.replaceFirstChar(Char::uppercaseChar)
                tasks.matching { it.name == "pre${suffix}Build" }.configureEach {
                    doFirst { require(complete) { "Set $key outside Git before preparing a managed release." } }
                }
            }
        }
    }
    beforeVariants(
        selector()
            .withFlavor("environment" to "stagingPlayLocal")
            .withBuildType("release"),
    ) { variant ->
        variant.enable = false
    }
    beforeVariants(
        selector()
            .withFlavor("environment" to "storeScreenshot")
            .withBuildType("release"),
    ) { variant ->
        variant.enable = false
    }
}

val verifyDevelopmentFirebaseEnvironment =
    tasks.register<VerifyDevelopmentFirebaseEnvironmentTask>("verifyDevelopmentFirebaseEnvironment") {
        group = "verification"
        description = "Rejects missing or cross-environment Firebase values in Development builds."
        expectedProject.set("johnsontech-kanban-dev")
        configuredProject.set(environmentValue("KANBAN_FIREBASE_PROJECT_ID_DEVELOPMENT"))
        applicationId.set(environmentValue("KANBAN_FIREBASE_APPLICATION_ID_DEVELOPMENT"))
        apiKeyConfigured.set(environmentValue("KANBAN_FIREBASE_API_KEY_DEVELOPMENT").isNotBlank())
        senderId.set(environmentValue("KANBAN_FIREBASE_SENDER_ID_DEVELOPMENT"))
        stagingProject.set(environmentValue("KANBAN_FIREBASE_PROJECT_ID_STAGING"))
        productionProject.set(environmentValue("KANBAN_FIREBASE_PROJECT_ID_PRODUCTION"))
    }

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(project(":core:common"))
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(project(":core:ui"))
    implementation(project(":core:auth"))
    implementation(project(":core:data"))
    implementation(project(":core:billing"))
    implementation(project(":core:notifications"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:shell"))
    implementation(project(":feature:workspaces"))
    implementation(project(":feature:boards"))
    implementation(project(":feature:agenda"))
    implementation(project(":feature:lists"))
    implementation(project(":feature:integrations"))
    implementation(project(":feature:ai"))
    implementation(project(":feature:billing"))
    implementation(project(":feature:account"))
    implementation(project(":widget"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":benchmark"))
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(project(":core:database"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
}
