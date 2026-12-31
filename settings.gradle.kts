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
        exclusiveContent {
            forRepository { maven { url = uri("https://jitpack.io") } }
            filter { includeModule("com.github.davidliu", "audioswitch") }
        }
    }
}

rootProject.name = "GAIA"

include(":app")
include(":sdk:code")
include(":core:common")
include(":core:model")
include(":core:domain")
include(":core:network")
include(":core:data")
include(":core:auth")
include(":core:notifications")
include(":core:realtime")
include(":core:designsystem")
include(":core:ui")
include(":core:testing")
include(":feature:shell")
include(":feature:auth")
include(":feature:home")
include(":feature:chats")
include(":feature:computers")
include(":feature:voice")
include(":feature:assistants")
include(":feature:prompts")
include(":feature:speech")
include(":feature:media")
include(":feature:notifications")
include(":feature:integrations")
include(":feature:devices")
include(":feature:memory")
include(":feature:insights")
include(":feature:activity")
include(":feature:account")
include(":feature:settings")
include(":widget")
include(":benchmark")

include(":feature:transcription")
include(":feature:tasks")
include(":feature:projects")
include(":feature:code")
