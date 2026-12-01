pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// One library is not in any package repository: the sherpa-onnx file in the git-ignored `models`
// folder (docs/planning/inference.md section 11.1). The Gradle property smartdialer.modelsDir names
// that folder, absolute or relative to this one. By default it is the nearest `models` folder
// above this one that holds the file, so the main checkout and a git worktree inside it both work.
val sherpaFile = "runtimes/sherpa-onnx-2.0.3/sherpa-onnx-static-link-onnxruntime-2.0.3.aar"
val modelsDir: File = providers.gradleProperty("smartdialer.modelsDir").orNull?.let { rootDir.resolve(it) }
    ?: generateSequence(rootDir.parentFile) { it.parentFile }
        .map { it.resolve("models") }
        .firstOrNull { it.resolve(sherpaFile).isFile }
    ?: rootDir.parentFile.resolve("models")
gradle.extra["smartdialer.modelsDir"] = modelsDir

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // The only source of that library. Its SHA-256 is in gradle/verification-metadata.xml.
        exclusiveContent {
            forRepository {
                ivy {
                    name = "downloadedRuntimes"
                    url = modelsDir.resolve("runtimes").toURI()
                    patternLayout { artifact("sherpa-onnx-[revision]/[artifact]-[revision].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("local.k2fsa") }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "SmartDialer"
include(":app", ":benchmark")
include(":core:model", ":core:domain", ":core:testing", ":core:designsystem", ":core:storage", ":core:ui")
include(":data:sample", ":data:android")
include(":platform:telecom")
include(":engine:speech", ":engine:summary")
include(":platform:audio")
include(":platform:widget")
// An empty app that shows what the engines bring into an app's manifest and dependencies.
include(":checks:engines")
include(":feature:everyday", ":feature:calls", ":feature:records", ":feature:portraits")
include(":feature:sound", ":feature:places", ":feature:settings")
