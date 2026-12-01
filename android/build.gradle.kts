import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension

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
