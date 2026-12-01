plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.platform.widget"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The device tests meet the same platform rules as the app does.
    testOptions { targetSdk = 37 }
}

// The test libraries ask for an older androidx.annotation than has been downloaded
// (docs/planning/testing.md), so the device tests use the downloaded one.
configurations.configureEach {
    if (name.contains("AndroidTest")) resolutionStrategy.force("androidx.annotation:annotation:1.9.1")
}

// Only what Android itself provides: app widgets, RemoteViews, JobScheduler, ContactsContract,
// CallLog and Telecom. platform:telecom is told of every number called, for emergency callbacks.
dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(project(":platform:telecom"))
    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
