import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.smartdialer"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.smartdialer"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:storage"))
    implementation(project(":core:ui"))
    implementation(project(":feature:everyday"))
    implementation(project(":feature:calls"))
    implementation(project(":feature:records"))
    implementation(project(":feature:portraits"))
    implementation(project(":feature:sound"))
    implementation(project(":feature:places"))
    implementation(project(":feature:settings"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    debugImplementation(libs.compose.tooling)
    testImplementation(libs.junit)
}

// The app must never be able to reach the internet (feature F102). A library could add the
// permission through manifest merging, so check the merged result and fail the build.
abstract class ForbidInternetPermission : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty
    @get:OutputFile abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        if (manifest.get().asFile.readText().contains("android.permission.INTERNET")) {
            throw GradleException("The merged manifest requests the INTERNET permission.")
        }
        marker.get().asFile.writeText("no internet permission")
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val check = tasks.register<ForbidInternetPermission>("forbidInternet$name") {
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            marker.set(layout.buildDirectory.file("checks/internet-${variant.name}.txt"))
        }
        tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(check) }
    }
}
