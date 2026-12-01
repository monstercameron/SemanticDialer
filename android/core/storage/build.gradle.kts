plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.storage"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The database's behaviour tests run on the computer and, against real SQLite, on a phone.
    sourceSets {
        getByName("test") { kotlin.directories.add("src/sharedTest/kotlin") }
        getByName("androidTest") { kotlin.directories.add("src/sharedTest/kotlin") }
    }
}

// Storage uses only what Android itself provides: SQLite, SharedPreferences, org.json and the
// Keystore. Coroutines move that work off the main thread.
dependencies {
    api(project(":core:ui"))
    api(project(":core:domain"))
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(project(":core:testing"))
}
