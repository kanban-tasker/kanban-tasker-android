pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            name = "MicrosoftDuoSdk"
            url = uri("https://pkgs.dev.azure.com/MicrosoftDeviceSDK/DuoSDK-Public/_packaging/Duo-SDK-Feed/maven/v1")
        }
    }
}

rootProject.name = "Kanban Tasker"
include(":app")
include(":core:common")
include(":core:model")
include(":core:domain")
include(":core:network")
include(":core:database")
include(":core:data")
include(":core:auth")
include(":core:billing")
include(":core:notifications")
include(":core:designsystem")
include(":core:ui")
include(":core:testing")
include(":feature:auth")
include(":feature:shell")
include(":feature:workspaces")
include(":feature:boards")
include(":feature:agenda")
include(":feature:lists")
include(":feature:integrations")
include(":feature:ai")
include(":feature:billing")
include(":feature:account")
include(":widget")
include(":benchmark")
