pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "8.9.1"
        id("org.jetbrains.kotlin.android") version "2.1.20"
        id("org.jetbrains.kotlin.jvm") version "2.1.20"
        id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.1.20"
        id("app.cash.paparazzi") version "1.3.5"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PocketCoachCFB"

// The game engine (rules, simulation, season, saves) is plain Kotlin and builds anywhere.
include(":engine")

// The Android app needs the Android SDK. Pass -PengineOnly=true to skip it
// on machines without the SDK (for example the cloud sandbox).
if (!providers.gradleProperty("engineOnly").isPresent) {
    include(":app")
}
