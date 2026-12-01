import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.compiler) apply false
    jacoco
}

apply(from = "gradle/module-rules.gradle.kts")
apply(from = "gradle/translation-rules.gradle.kts")

// ---- Offline apps ------------------------------------------------------------------------------
// checkOffline<Variant> runs for every app module: :app, and the throwaway :checks:engines that
// takes in the engines before :app does. The merged manifest may not ask for the network, and
// nothing the app depends on, however indirectly, may be a library that is left out on purpose.
// It sits between the manifest merge and the packaging, so no APK or bundle is made without it.

abstract class CheckOfflineApp : DefaultTask() {
    @get:InputFile
    abstract val manifest: RegularFileProperty

    @get:Input
    abstract val forbiddenPermissions: SetProperty<String>

    /** The forbidden libraries found in the dependency graphs. */
    @get:Input
    abstract val forbiddenLibraries: SetProperty<String>

    @get:OutputFile
    abstract val checkedManifest: RegularFileProperty

    @TaskAction
    fun check() {
        val merged = manifest.get().asFile
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(merged)
        val requested = listOf("uses-permission", "uses-permission-sdk-23").flatMap { tag ->
            val found = document.getElementsByTagName(tag)
            (0 until found.length).map { found.item(it).attributes.getNamedItem("android:name")?.nodeValue }
        }
        val problems = requested.filterNotNull().filter { it in forbiddenPermissions.get() }
            .map { "the merged manifest requests $it" } +
            forbiddenLibraries.get().map { "depends on $it" }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "This app must work without the network:\n" + problems.sorted().joinToString("\n") { "  $it" },
            )
        }
        merged.copyTo(checkedManifest.get().asFile, overwrite = true)
        logger.lifecycle("$path: ${requested.size} permissions requested, none forbidden; no forbidden library.")
    }

    companion object {
        // Google's libraries that use the Play apps or report to Google, and the two that only
        // serve Moonshine's model downloader (docs/planning/inference.md section 4).
        private val GROUPS = listOf(
            "com.google.android.play",
            "com.google.android.gms",
            "com.google.firebase",
            "com.google.android.datatransport",
            "com.squareup.okhttp3",
            "androidx.work",
        )

        private fun forbidden(name: String) = GROUPS.any { name.startsWith("$it:") || name.startsWith("$it.") }

        /** Every forbidden library in the dependency graph below [root], resolved or not. */
        fun search(root: ResolvedComponentResult): List<String> {
            val matches = mutableListOf<String>()
            val seen = mutableSetOf(root)
            val waiting = ArrayDeque(listOf(root))
            while (waiting.isNotEmpty()) {
                for (dependency in waiting.removeFirst().dependencies) {
                    if (dependency is ResolvedDependencyResult) {
                        val next = dependency.selected
                        val name = next.moduleVersion?.let { "${it.group}:${it.name}:${it.version}" }
                        if (name != null && forbidden(name)) matches += name
                        if (seen.add(next)) waiting.add(next)
                    } else if (dependency is UnresolvedDependencyResult) {
                        val wanted = dependency.attempted.displayName
                        if (forbidden(wanted)) matches += wanted
                    }
                }
            }
            return matches
        }
    }
}

subprojects {
    val module = this
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants { variant ->
                val name = variant.name.replaceFirstChar { it.uppercase() }
                val offline = module.tasks.register<CheckOfflineApp>("checkOffline$name") {
                    group = "verification"
                    description = "Fails if this app can use the network or has a library left out on purpose."
                    forbiddenPermissions.addAll(
                        "android.permission.INTERNET",
                        "android.permission.ACCESS_NETWORK_STATE",
                    )
                    // The engines by themselves ask for no microphone either.
                    if (module.path == ":checks:engines") forbiddenPermissions.add("android.permission.RECORD_AUDIO")
                    // The variant itself and its test builds.
                    (listOf(variant) + variant.nestedComponents).forEach { component ->
                        listOf(component.compileConfiguration, component.runtimeConfiguration).forEach {
                            forbiddenLibraries.addAll(
                                it.incoming.resolutionResult.rootComponent.map(CheckOfflineApp::search),
                            )
                        }
                    }
                }
                variant.artifacts.use(offline)
                    .wiredWithFiles(CheckOfflineApp::manifest, CheckOfflineApp::checkedManifest)
                    .toTransform(SingleArtifact.MERGED_MANIFEST)
                module.tasks.matching { it.name == "check" }.configureEach { dependsOn(offline) }
            }
        }
    }
}

// ---- Lint --------------------------------------------------------------------------------------
// Android lint crashes inside its opt-in check (ExperimentalDetector) on engine:speech's
// Recordings.kt, so that one check is off for that module. Try without this after upgrading.
project(":engine:speech") {
    plugins.withId("com.android.library") {
        extensions.configure<LibraryExtension> {
            lint { disable += setOf("UnsafeOptInUsageError", "UnsafeOptInUsageWarning") }
        }
    }
}

// ---- ktlint ------------------------------------------------------------------------------------
// Run directly, without a third-party Gradle plugin. The style is set in .editorconfig.
//   ktlintCheck   lists violations and fails if there are any (report: build/reports/ktlint)
//   ktlintFormat  rewrites files to fix what it can

val ktlint = configurations.create("ktlint") {
    // Since Kotlin 1.8 these classes are inside kotlin-stdlib, so the old extra jars add nothing.
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
}

dependencies {
    "ktlint"(libs.ktlint.cli) {
        attributes { attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL)) }
    }
}

fun ktlintTask(name: String, summary: String, vararg options: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = summary
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    workingDir = layout.projectDirectory.asFile
    args(*options)
    // Generated files are left out.
    args("**/src/**/*.kt", "**/*.kts", "!**/build/**", "!**/GeneratedColors.kt", "!**/RegionTable.kt")
}

ktlintTask(
    "ktlintCheck",
    "Checks Kotlin style.",
    "--relative",
    "--reporter=plain",
    "--reporter=json,output=build/reports/ktlint/ktlint.json",
)
ktlintTask("ktlintFormat", "Fixes Kotlin style where it can.", "--relative", "--format")

// ---- Coverage ----------------------------------------------------------------------------------
// coverageReport runs the debug unit tests of every module and merges the results into
// build/reports/coverage (HTML and XML). Device tests are not included.

// The Android plugin applies Gradle's jacoco plugin too, so the version is set wherever it appears.
allprojects {
    plugins.withId("jacoco") {
        extensions.configure<JacocoPluginExtension> { toolVersion = rootProject.libs.versions.jacoco.get() }
    }
}

val coverageReport = tasks.register<JacocoReport>("coverageReport") {
    group = "verification"
    description = "One coverage report for the debug unit tests of all modules."
    reports {
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/coverage/html"))
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/coverage/coverage.xml"))
    }
}

/** Adds one module's tests, classes and sources to the merged report. */
fun Project.addToCoverage(testTask: String, classes: String, execution: String) {
    val module = this
    coverageReport.configure {
        dependsOn("${module.path}:$testTask")
        sourceDirectories.from(module.layout.projectDirectory.dir("src/main/kotlin"))
        classDirectories.from(
            module.fileTree(module.layout.buildDirectory.dir(classes)) { exclude("**/R.class", "**/R$*.class") },
        )
        // A module without tests writes no execution file; its classes then count as not covered.
        executionData.from(module.fileTree(module.layout.buildDirectory) { include(execution) })
    }
}

// The Android plugin does not publish these two paths; check the report after upgrading it.
val androidClasses = "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
val androidExecution = "outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec"

subprojects {
    val module = this
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            buildTypes.getByName("debug") { enableUnitTestCoverage = true }
            testCoverage { jacocoVersion = rootProject.libs.versions.jacoco.get() }
        }
        module.addToCoverage("testDebugUnitTest", androidClasses, androidExecution)
    }
    plugins.withId("com.android.library") {
        extensions.configure<LibraryExtension> {
            buildTypes.getByName("debug") { enableUnitTestCoverage = true }
            testCoverage { jacocoVersion = rootProject.libs.versions.jacoco.get() }
        }
        module.addToCoverage("testDebugUnitTest", androidClasses, androidExecution)
    }
    plugins.withId("org.jetbrains.kotlin.jvm") {
        apply(plugin = "jacoco")
        // These modules have no Kotlin scripts, so the compiler needs no scripting support.
        configurations.configureEach {
            if (name.startsWith("kotlinCompilerPluginClasspath")) {
                exclude(group = "org.jetbrains.kotlin", module = "kotlin-scripting-compiler-embeddable")
            }
        }
        // The same task name as in the Android modules, so one command runs every unit test.
        tasks.register("testDebugUnitTest") {
            group = "verification"
            description = "Runs this pure Kotlin module's tests."
            dependsOn("test")
        }
        module.addToCoverage("test", "classes/kotlin/main", "jacoco/test.exec")
    }
}
