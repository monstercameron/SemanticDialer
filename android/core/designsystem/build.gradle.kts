plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.smartdialer.designsystem"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 33 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Resource names are shared by the whole app, so this module's names carry a prefix.
    resourcePrefix = "designsystem_"
}

dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.material3)
    api(libs.compose.ui)
    api(libs.compose.foundation)
    testImplementation(libs.junit)
}
