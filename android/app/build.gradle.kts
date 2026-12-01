import com.android.build.api.artifact.SingleArtifact
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.androidx.baselineprofile)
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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The phones are arm64, and so are the virtual ones. The speech runtimes are large.
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        // Offers the pseudolocales en-XA (longer text) and ar-XB (right to left) on the device.
        debug { isPseudoLocalesEnabled = true }
        // NOT FOR DISTRIBUTION. This is for testing the shrunk app and for benchmarks. It is
        // signed with this computer's debug key, which is not secret, and the version name says so.
        // A build that other people install needs its own signing key first.
        release {
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-NOT-FOR-DISTRIBUTION"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        // BuildConfig.DEBUG keeps the screenshot extras out of other builds.
        buildConfig = true
    }
    testOptions { animationsDisabled = true }
    // One lint report covers the app and every Android module it uses.
    lint { checkDependencies = true }
}

// The mapping of Compose group keys only helps to read crash reports from shrunk builds, and
// making it needs further libraries.
composeCompiler { includeComposeMappingFile.set(false) }

// Compose's test libraries ask for newer versions of some device-test-only libraries than the
// ones approved for download (docs/planning/testing.md). These are the versions Google's
// accessibility checks were built with. androidx.transition is used only by Material Views
// widgets, which this app and its tests do not have.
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
    implementation(project(":core:domain"))
    implementation(project(":core:storage"))
    implementation(project(":core:ui"))
    implementation(project(":data:android"))
    implementation(project(":data:sample"))
    implementation(project(":platform:telecom"))
    implementation(project(":engine:speech"))
    implementation(project(":engine:summary"))
    implementation(project(":platform:audio"))
    implementation(project(":feature:everyday"))
    implementation(project(":feature:calls"))
    implementation(project(":feature:records"))
    implementation(project(":feature:portraits"))
    implementation(project(":feature:sound"))
    implementation(project(":feature:places"))
    implementation(project(":feature:settings"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    // Installs the baseline profile that ships with the app.
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":benchmark"))
    constraints {
        implementation(libs.androidx.navigationevent.compose) {
            because("Release builds then use the same version as debug builds.")
        }
    }
    debugImplementation(libs.compose.tooling)
    // An empty activity for component tests, in debug builds only.
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:testing"))
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.uiautomator)
}

// The app must never be able to reach the internet (feature F102). A library could add the
// permission through manifest merging, so check each variant's merged manifest and fail the build.
// The check sits between the merge and the packaging, so no APK or bundle can be made without it.
abstract class ForbidInternetPermission : DefaultTask() {
    @get:InputFile
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val checkedManifest: RegularFileProperty

    @TaskAction
    fun check() {
        val merged = manifest.get().asFile
        if (merged.readText().contains("android.permission.INTERNET")) {
            throw GradleException("The merged manifest requests the INTERNET permission.")
        }
        merged.copyTo(checkedManifest.get().asFile, overwrite = true)
    }
}

// Google Play libraries work through the Play Store app, which can use the network for them. The
// module rules reject a declared one; this also finds one that arrives through another library.
abstract class ForbidPlayDependencies : DefaultTask() {
    @get:Input
    abstract val found: SetProperty<String>

    @TaskAction
    fun check() {
        if (found.get().isNotEmpty()) {
            throw GradleException(
                "Google Play libraries are not allowed:\n" + found.get().sorted().joinToString("\n") { "  $it" },
            )
        }
    }

    companion object {
        private const val FORBIDDEN = "com.google.android.play"

        /** Every forbidden library in the dependency graph below [root], resolved or not. */
        fun search(root: ResolvedComponentResult): List<String> {
            val matches = mutableListOf<String>()
            val seen = mutableSetOf(root)
            val waiting = ArrayDeque(listOf(root))
            while (waiting.isNotEmpty()) {
                for (dependency in waiting.removeFirst().dependencies) {
                    if (dependency is ResolvedDependencyResult) {
                        val next = dependency.selected
                        if (next.moduleVersion?.group.orEmpty().startsWith(FORBIDDEN)) matches += next.id.displayName
                        if (seen.add(next)) waiting.add(next)
                    } else if (dependency is UnresolvedDependencyResult) {
                        val wanted = dependency.attempted.displayName
                        if (wanted.startsWith(FORBIDDEN)) matches += wanted
                    }
                }
            }
            return matches
        }
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        // Benchmarks reinstall and reset the app they measure. A separate application id keeps
        // them away from the real app's saved data and its default-phone-app role.
        if (variant.buildType == "benchmarkRelease" || variant.buildType == "nonMinifiedRelease") {
            variant.applicationId.set("dev.smartdialer.bench")
        }
        // The variant itself and its test builds.
        val components = listOf(variant) + variant.nestedComponents
        val play = tasks.register<ForbidPlayDependencies>("forbidPlay$name") {
            components.forEach { component ->
                listOf(component.compileConfiguration, component.runtimeConfiguration).forEach { classpath ->
                    found.addAll(classpath.incoming.resolutionResult.rootComponent.map(ForbidPlayDependencies::search))
                }
            }
        }
        val internet = tasks.register<ForbidInternetPermission>("forbidInternet$name") { dependsOn(play) }
        variant.artifacts.use(internet)
            .wiredWithFiles(ForbidInternetPermission::manifest, ForbidInternetPermission::checkedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
        tasks.matching { it.name == "check" }.configureEach { dependsOn(internet) }
    }
}
