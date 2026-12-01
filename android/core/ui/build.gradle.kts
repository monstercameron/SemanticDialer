plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.smartdialer.ui"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 33 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Resource names are shared by the whole app, so this module's names carry a prefix.
    resourcePrefix = "ui_"
}

dependencies {
    api(project(":core:designsystem"))
    // The capability notice and the formatters take domain and model types.
    api(project(":core:domain"))
    api(libs.compose.icons)
    api(libs.compose.tooling.preview)
    // Every page may keep its state in a ViewModel.
    api(libs.androidx.lifecycle.viewmodel.compose)
    constraints {
        api(libs.androidx.core) {
            because("Library modules then use the same version as the app, not the older one lifecycle asks for.")
        }
    }
    // The fold and hinge of the activity's window.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.compose.tooling)
    testImplementation(libs.junit)
}
