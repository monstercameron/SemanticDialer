plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.engine.summary"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The phones are arm64; this keeps the test build to that.
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The runtime stays inside this module (ARCHITECTURE.md section 2), hence implementation.
// What is left out, and why, is in docs/planning/inference.md sections 4 and 11.2.
dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
    // Gemma summaries. Google Play libraries are proprietary and can use the network through the
    // Play Store app. Not yet proven on a phone: that LiteRT works without the one it asks for.
    implementation(libs.litertlm.android) {
        exclude(group = "com.google.android.play")
    }
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
