// A throwaway consumer: an app with no code that takes in the engines as the real app will. The
// root build file checks every app's merged manifest and dependencies, so building this one shows
// what the engines bring along. Its release build also tries their shrinker rules. It is never
// installed. Delete it once the real app depends on both engines.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.smartdialer.checks.engines"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.smartdialer.checks.engines"
        minSdk = 33
        targetSdk = 37
        // The phones are arm64. The real app should filter the same way.
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":engine:speech"))
    implementation(project(":engine:summary"))
    // Some of what the app also uses, so that shared libraries resolve to the app's versions.
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
}
