import com.android.build.api.artifact.SingleArtifact
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import java.util.zip.ZipFile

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
        versionName = "0.1.1"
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
    implementation(project(":platform:widget"))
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
    // The backup tests make real consent grants with the helper the unit tests use.
    androidTestImplementation(project(":core:testing"))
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

// The notices screen lists every library the released app ships (assets/notices/libraries.txt,
// written by tools/generate-notices.py). This fails when the build ships something else.
abstract class CheckNotices : DefaultTask() {
    @get:Input
    abstract val shipped: SetProperty<String>

    @get:InputFile
    abstract val listed: RegularFileProperty

    @TaskAction
    fun check() {
        val known = listed.get().asFile.readLines().filter { it.isNotBlank() }.map { it.substringBefore('\t') }.toSet()
        val missing = (shipped.get() - known).sorted()
        val gone = (known - shipped.get()).sorted()
        if (missing.isNotEmpty() || gone.isNotEmpty()) {
            throw GradleException(
                "The third-party notices are out of date. Run tools/generate-notices.py.\n" +
                    "Shipped but not listed:\n" + missing.joinToString("\n") { "  $it" } +
                    "\nListed but not shipped:\n" + gone.joinToString("\n") { "  $it" },
            )
        }
    }

    companion object {
        /** Every library in the graph below [root], but not the lists of versions ("-bom"). */
        fun search(root: ResolvedComponentResult): List<String> {
            val seen = mutableSetOf(root)
            val waiting = ArrayDeque(listOf(root))
            while (waiting.isNotEmpty()) {
                for (dependency in waiting.removeFirst().dependencies) {
                    if (dependency is ResolvedDependencyResult && !dependency.isConstraint) {
                        if (seen.add(dependency.selected)) waiting.add(dependency.selected)
                    }
                }
            }
            return seen.mapNotNull { it.id as? ModuleComponentIdentifier }
                .filterNot { it.module.endsWith("-bom") }
                .map { it.displayName }
        }
    }
}

// License texts are copied from files, never typed: every text in this repository's `licenses`
// folder, the MIT terms from its LICENSE, and LiteRT's own license and third-party notices from
// inside the downloaded libraries.
abstract class CopyLicenseTexts : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraries: ConfigurableFileCollection

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val collected: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val ownLicense: RegularFileProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        val folder = output.get().asFile.resolve("notices")
        folder.deleteRecursively()
        folder.mkdirs()
        collected.get().asFile.listFiles { file -> file.extension == "txt" }.orEmpty()
            .forEach { it.copyTo(folder.resolve(it.name)) }
        // The terms alone: the copyright line above them is this app's, not another library's.
        val own = ownLicense.get().asFile.readText()
        val terms = own.indexOf("Permission is hereby granted")
        if (terms < 0) throw GradleException("The LICENSE file no longer holds the MIT terms.")
        folder.resolve("MIT-terms.txt").writeText(own.substring(terms))
        for (library in libraries.files) {
            val name = library.name.substringBeforeLast('-')
            ZipFile(library).use { zip ->
                for (file in listOf("LICENSE", "THIRD_PARTY_NOTICE.txt")) {
                    val entry = zip.getEntry(file) ?: throw GradleException("$file is not in ${library.name}.")
                    val target = folder.resolve("$name-" + file.removeSuffix(".txt") + ".txt")
                    zip.getInputStream(entry).use { from -> target.outputStream().use(from::copyTo) }
                }
            }
        }
    }
}

/** The listed version of the library [module], whose files hold license texts. */
fun listedVersion(module: String): String =
    providers.fileContents(layout.projectDirectory.file("src/main/assets/notices/libraries.txt")).asText.get()
        .lineSequence().first { it.startsWith("$module:") }.substringBefore('\t').substringAfterLast(':')

// The notices test reads these, so a change to any of them runs the tests again.
tasks.withType<Test>().configureEach {
    inputs.files(
        rootProject.file("gradle/libs.versions.toml"),
        rootProject.fileTree("../licenses"),
        fileTree("src/main/assets/notices"),
    ).withPropertyName("noticeFiles").withPathSensitivity(PathSensitivity.RELATIVE)
}

// The files themselves, as downloaded and checksum-verified for the build.
val licensedLibraries = configurations.detachedConfiguration(
    *listOf(
        "com.google.ai.edge.litert:litert",
        "com.google.ai.edge.litertlm:litertlm-android",
    ).map { dependencies.create("$it:${listedVersion(it)}@aar") }.toTypedArray(),
)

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
        val texts = tasks.register<CopyLicenseTexts>("copyLicenseTexts$name") {
            libraries.from(licensedLibraries)
            collected.set(rootProject.layout.projectDirectory.dir("../licenses"))
            ownLicense.set(rootProject.layout.projectDirectory.file("../LICENSE"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(texts, CopyLicenseTexts::output)
        // Debug builds add tools that are never released, so only the release is compared.
        if (variant.buildType == "release") {
            val notices = tasks.register<CheckNotices>("checkNotices$name") {
                shipped.addAll(
                    variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map(CheckNotices::search),
                )
                listed.set(layout.projectDirectory.file("src/main/assets/notices/libraries.txt"))
            }
            texts.configure { dependsOn(notices) }
            tasks.matching { it.name == "check" }.configureEach { dependsOn(notices) }
        }
    }
}
