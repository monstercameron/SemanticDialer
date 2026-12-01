plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.platform.audio"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // The one binder interface of the Shizuku user service.
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { targetSdk = 37 }
}

// The test libraries ask for an older androidx.annotation than has been downloaded
// (docs/planning/testing.md), so the device tests use the downloaded one.
configurations.configureEach {
    if (name.contains("AndroidTest")) resolutionStrategy.force("androidx.annotation:annotation:1.9.1")
}

// Shizuku stays inside this module, hence implementation (docs/planning/call-audio.md, Libraries).
dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    androidTestImplementation(project(":core:testing"))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
