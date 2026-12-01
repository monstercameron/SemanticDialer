plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.sample"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 33 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    // Temporary, until wave 7: the sample repositories adapt AppState, which lives in core:ui.
    implementation(project(":core:ui"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
}
