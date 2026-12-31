import org.jetbrains.kotlin.compose.compiler.gradle.ComposeFeatureFlag

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("app.cash.paparazzi")
}

android {
    namespace = "com.pocketcoach.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pocketcoach.cfb"
        minSdk = 26
        targetSdk = 35
        // Every build from GitHub Actions gets a higher versionCode than the one before it (100 + the run number),
        // so the phone always sees a new APK as an update of the installed one. Local builds stay at 3.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.let { 100 + it } ?: 3
        // The version people see. Raising it on main (with a docs/releases/<version>.md) publishes a new official release.
        versionName = "1.0.0"
    }

    // The fixed debug key. CI decodes the DEBUG_KEYSTORE_B64 repository secret to a file and passes its path in
    // POCKETCOACH_DEBUG_KEYSTORE, so every build is signed with the same key and installs over the last one,
    // keeping saves. Without it (local builds, forks) Gradle's own per-machine debug key is used.
    // The key itself is never in the repo.
    val fixedDebugKeystore = System.getenv("POCKETCOACH_DEBUG_KEYSTORE")?.let { file(it) }?.takeIf { it.isFile }
    signingConfigs {
        getByName("debug") {
            if (fixedDebugKeystore != null) {
                storeFile = fixedDebugKeystore
                storePassword = "android"
                keyAlias = System.getenv("POCKETCOACH_DEBUG_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // The build friends install. NEVER change its application id (the odd ".debug" ending included) or its signing
        // key: Android only installs an update over the old app, keeping saves, when both are the same as before.
        // They match the test builds on purpose, so either kind installs over the other.
        release {
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Screens redraw from one counter (AppViewModel.version) because the career is changed in place. Strong skipping
// would let a child screen part skip when it gets the same Career/Player object back, so a tap saved but the screen
// kept showing the old choice until you left and came back (December 2026 injury report bug). Keep it off.
composeCompiler {
    featureFlags = setOf(ComposeFeatureFlag.StrongSkipping.disabled())
}

dependencies {
    implementation(project(":engine"))

    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    testImplementation("junit:junit:4.13.2")
}

// Failed app tests print their full message in the build log (the call-screen fit test says what would scroll).
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
