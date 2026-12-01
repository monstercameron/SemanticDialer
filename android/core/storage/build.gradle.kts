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

// Only what Android itself provides: SQLite, SharedPreferences, org.json and the Keystore.
dependencies {
    api(project(":core:ui"))
    testImplementation(libs.junit)
}
