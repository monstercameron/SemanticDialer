plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.storage"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 33 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Storage uses only what Android itself provides: SQLite, SharedPreferences, org.json and the
// Keystore. Coroutines move that work off the main thread.
dependencies {
    api(project(":core:ui"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
}
