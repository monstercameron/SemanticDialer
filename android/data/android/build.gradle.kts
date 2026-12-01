plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.androiddata"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The device tests meet the same provider rules as the app does.
    testOptions { targetSdk = 37 }
}

// The test libraries ask for an older androidx.annotation than has been downloaded
// (docs/planning/testing.md), so the device tests use the downloaded one.
configurations.configureEach {
    if (name.contains("AndroidTest")) resolutionStrategy.force("androidx.annotation:annotation:1.9.1")
}

// Only what Android itself provides: ContactsContract, CallLog and Telecom. Coroutines move that
// work off the main thread.
dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
