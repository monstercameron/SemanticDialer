plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.smartdialer.feature.settings"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions { animationsDisabled = true }
    // Resource names are shared by the whole app, so this module's names carry a prefix.
    resourcePrefix = "settings_"
}

// Compose's test libraries ask for newer versions of some device-test-only libraries than the
// ones approved for download. The same choice as in app/build.gradle.kts.
configurations.configureEach {
    if (name.contains("AndroidTest")) {
        exclude(group = "androidx.transition", module = "transition")
        resolutionStrategy.force(
            "com.google.guava:guava:31.0.1-android",
            "com.google.protobuf:protobuf-javalite:3.19.1",
            "com.google.j2objc:j2objc-annotations:1.3",
            "org.checkerframework:checker-qual:3.22.1",
        )
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:domain"))
    implementation(libs.kotlinx.coroutines.android)
    // The system file picker.
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    // An empty activity for component tests, in debug builds only.
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(project(":core:testing"))
}
