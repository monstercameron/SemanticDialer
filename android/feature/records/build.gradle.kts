plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.smartdialer.feature.records"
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
    resourcePrefix = "records_"
}

// Types from modules without Compose that never change once made (see the file).
composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose-stability.conf"))
}

// The same versions of device-test-only libraries as app (docs/planning/testing.md).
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
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)
    // The empty activity that component tests draw in.
    androidTestImplementation(libs.compose.ui.test.manifest)
    // The test libraries ask for an old activity library; this brings the app's version.
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(project(":core:testing"))
}
