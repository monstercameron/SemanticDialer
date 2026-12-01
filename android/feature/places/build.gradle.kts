plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.smartdialer.feature.places"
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
    // Resource names are shared by the whole app, so this module's names carry a prefix.
    resourcePrefix = "places_"
    testOptions {
        targetSdk = 37
        animationsDisabled = true
    }
}

// Compose's test libraries ask for newer versions of some device-test-only libraries than the
// ones approved for download (docs/planning/testing.md). These are the versions the app's device
// tests use. androidx.transition is used only by Material Views widgets, which are not used here.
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
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    androidTestImplementation(platform(libs.compose.bom))
    // An empty activity for the component tests, in the test APK. activity-compose brings the
    // downloaded version of the activity library that it needs.
    androidTestImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(project(":core:testing"))
}
