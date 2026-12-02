plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.smartdialer.engine.speech"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 33
        consumerProguardFiles("consumer-rules.pro")
        consumerProguardFiles("src/main/kotlin/dev/smartdialer/engine/speech/tts/consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The tests compare the built-in model catalog with the downloaded files, where they are present.
// '-Psmartdialer.verifyModels=true' also computes every checksum, which takes a while. PowerShell
// needs the quotes.
val modelsDir = gradle.extra["smartdialer.modelsDir"] as File
val verifyModels = providers.gradleProperty("smartdialer.verifyModels").getOrElse("false")
tasks.withType<Test>().configureEach {
    systemProperty("smartdialer.modelsDir", modelsDir.absolutePath)
    systemProperty("smartdialer.verifyModels", verifyModels)
}

// The runtimes stay inside this module (ARCHITECTURE.md section 2), hence implementation.
// What is left out, and why, is in docs/planning/inference.md sections 4 and 11.2.
dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    implementation(libs.kotlinx.coroutines.android)
    // sherpa-onnx with ONNX Runtime linked in: Parakeet, Kokoro and voice activity detection.
    implementation(libs.sherpa.onnx) { artifact { type = "aar" } }
    // Live transcription. OkHttp and WorkManager only serve its model downloader, which must never
    // be called: this app imports its models.
    implementation(libs.moonshine.voice) {
        exclude(group = "com.squareup.okhttp3")
        exclude(group = "androidx.work")
    }
    // LiteRT / MediaPipe GPU-accelerated speech (Parakeet TDT .litertlm and Kokoro-82M .litertlm).
    // Exclude Google's telemetry transport library so the app remains strictly offline.
    implementation(libs.mediapipe.tasks.audio) {
        exclude(group = "com.google.android.datatransport")
    }
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    // Neither is used. The test libraries alone settle on androidx.annotation 1.7.0, which an
    // offline build does not have: these raise it, one when running and one when compiling.
    androidTestRuntimeOnly(libs.androidx.uiautomator)
    androidTestCompileOnly(libs.androidx.core)
}
