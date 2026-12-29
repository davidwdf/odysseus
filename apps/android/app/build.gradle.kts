plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "hk.nextbus.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "hk.nextbus.app"
        minSdk = 30 // Android 10 lacks the root certificate KMB uses.
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        // Every phone on Android 11 or later, and the emulators.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // For sideloading. A store build needs a key of its own.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    androidResources {
        localeFilters += listOf("en", "b+zh+Hant", "b+zh+Hans", "zh-rHK", "zh-rTW", "zh-rCN")
    }

    testOptions { unitTests.all { it.useJUnitPlatform() } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    // Strings and tokens are the generated artefacts, compiled in place rather than copied.
    sourceSets.named("main") {
        res.directories.add("../../../packages/i18n/generated/android")
        kotlin.directories.add("../../../packages/ui/generated")
    }
}

dependencies {
    implementation(project(":kernel"))
    implementation(project(":data"))
    implementation(libs.sqlite.bundled)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    debugImplementation(libs.compose.tooling)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.launcher)
}
