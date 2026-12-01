// Fails the build on a project dependency that docs/planning/ARCHITECTURE.md section 2 forbids,
// and on any Google Play library declared by any module. Applied by the root build file.
//   checkModuleDependencies  checks the real build; every check, assemble and bundle runs it
//   testModuleRules          proves the rules catch violations, using made-up dependencies

object ModuleRules {
    private const val TESTING = ":core:testing"
    private val shared = setOf(":core:domain", ":core:model")
    private val featureMayUse = shared + setOf(":core:ui", ":core:designsystem")

    // Temporary: these still need AppState from core:ui. Delete both entries in wave 7.
    private val temporary = setOf(":core:storage" to ":core:ui", ":data:sample" to ":core:ui")

    // A call placed from a widget has to be told to call screening, like every call the app places,
    // so that a call back after an emergency call is never blocked.
    private val exceptions = setOf(":platform:widget" to ":platform:telecom")

    private val appMayUse = listOf(":core:", ":data:", ":engine:", ":feature:", ":platform:")
    private val implementations = listOf(":data:", ":engine:", ":platform:")

    // Google's libraries that work through the Play apps or report to Google.
    private val google = listOf(
        "com.google.android.play",
        "com.google.android.gms",
        "com.google.firebase",
        "com.google.android.datatransport",
    )

    /** Why [from] may not declare [to] in [configuration], or null if it may. */
    fun problem(from: String, configuration: String, to: String): String? {
        // To Gradle an external library is "group:name"; a project path starts with a colon.
        if (!to.startsWith(":")) {
            return if (google.any(to::startsWith)) {
                "$from declares $to ($configuration): Google Play libraries are not allowed."
            } else {
                null
            }
        }
        // Android test source sets depend on their own module.
        if (from == to) return null
        val forTests = configuration.startsWith("test") || configuration.startsWith("androidTest")
        // core:model, core:designsystem and any module not listed here may depend on no module.
        val allowed = when {
            to == TESTING && !forTests -> false
            to == TESTING -> true
            from == ":app" && to == ":benchmark" -> configuration.contains("baselineProfile", ignoreCase = true)
            from == ":app" -> appMayUse.any(to::startsWith)
            from == ":benchmark" -> to == ":app"
            from == ":checks:engines" -> to.startsWith(":engine:")
            from.startsWith(":feature:") -> to in featureMayUse
            from == ":core:ui" -> to in shared || to == ":core:designsystem"
            from == ":core:domain" -> to == ":core:model"
            from == TESTING -> to in shared
            from == ":core:storage" -> to in shared || (from to to) in temporary
            implementations.any(from::startsWith) -> to in shared || (from to to) in temporary + exceptions
            else -> false
        }
        return if (allowed) null else "$from may not depend on $to ($configuration)."
    }
}

abstract class CheckModuleDependencies : DefaultTask() {
    /** One "from|configuration|to" entry for each declared dependency. */
    @get:Input
    abstract val declared: ListProperty<String>

    @TaskAction
    fun check() {
        val problems = declared.get().mapNotNull {
            val (from, configuration, to) = it.split('|')
            ModuleRules.problem(from, configuration, to)
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Forbidden dependencies (docs/planning/ARCHITECTURE.md section 2):\n" +
                    problems.distinct().sorted().joinToString("\n") { "  $it" },
            )
        }
        logger.lifecycle("Module dependencies: ${declared.get().size} declared, none forbidden.")
    }
}

abstract class TestModuleRules : DefaultTask() {
    @TaskAction
    fun test() {
        val allowed = listOf(
            Triple(":app", "implementation", ":feature:calls"),
            Triple(":app", "implementation", ":data:sample"),
            Triple(":app", "implementation", ":platform:telecom"),
            Triple(":app", "baselineProfile", ":benchmark"),
            Triple(":benchmark", "implementation", ":app"),
            Triple(":feature:calls", "implementation", ":core:ui"),
            Triple(":feature:calls", "implementation", ":core:domain"),
            Triple(":feature:calls", "testImplementation", ":core:testing"),
            Triple(":feature:calls", "androidTestImplementation", ":core:testing"),
            Triple(":feature:calls", "androidTestImplementation", ":feature:calls"),
            Triple(":core:ui", "api", ":core:designsystem"),
            Triple(":core:domain", "api", ":core:model"),
            Triple(":core:testing", "api", ":core:domain"),
            Triple(":core:storage", "api", ":core:ui"),
            Triple(":data:sample", "implementation", ":core:ui"),
            Triple(":data:android", "implementation", ":core:domain"),
            Triple(":platform:telecom", "api", ":core:domain"),
            Triple(":platform:telecom", "testImplementation", ":core:testing"),
            Triple(":engine:speech", "implementation", ":core:model"),
            Triple(":engine:summary", "api", ":core:domain"),
            Triple(":engine:speech", "testImplementation", ":core:testing"),
            Triple(":checks:engines", "implementation", ":engine:speech"),
            Triple(":engine:speech", "implementation", "ai.moonshine:moonshine-voice"),
            Triple(":feature:calls", "implementation", "androidx.core:core-ktx"),
            Triple(":platform:audio", "api", ":core:domain"),
            Triple(":platform:audio", "testImplementation", ":core:testing"),
            Triple(":app", "implementation", ":platform:widget"),
            Triple(":platform:widget", "implementation", ":core:domain"),
            Triple(":platform:widget", "implementation", ":platform:telecom"),
        )
        val forbidden = listOf(
            Triple(":feature:calls", "implementation", ":feature:records"),
            Triple(":feature:calls", "implementation", ":core:storage"),
            Triple(":feature:calls", "implementation", ":data:sample"),
            Triple(":feature:calls", "testImplementation", ":data:sample"),
            Triple(":feature:calls", "implementation", ":platform:telecom"),
            Triple(":feature:calls", "implementation", ":core:testing"),
            Triple(":app", "implementation", ":core:testing"),
            Triple(":app", "implementation", ":benchmark"),
            Triple(":core:model", "api", ":core:domain"),
            Triple(":core:domain", "api", ":core:ui"),
            Triple(":core:ui", "api", ":core:storage"),
            Triple(":core:designsystem", "api", ":core:model"),
            Triple(":core:storage", "api", ":data:sample"),
            Triple(":data:android", "implementation", ":core:ui"),
            Triple(":data:android", "implementation", ":data:sample"),
            Triple(":platform:telecom", "implementation", ":data:sample"),
            Triple(":platform:telecom", "implementation", ":core:storage"),
            Triple(":platform:telecom", "implementation", ":platform:audio"),
            Triple(":engine:speech", "implementation", ":platform:audio"),
            Triple(":unknown", "implementation", ":core:model"),
            Triple(":engine:speech", "implementation", ":engine:summary"),
            Triple(":feature:records", "implementation", ":engine:summary"),
            Triple(":checks:engines", "implementation", ":app"),
            Triple(":engine:summary", "implementation", "com.google.android.gms:play-services-base"),
            Triple(":engine:summary", "implementation", "com.google.firebase:firebase-common"),
            Triple(":feature:calls", "implementation", "com.google.android.play:review"),
            Triple(":app", "testImplementation", "com.google.android.play:core"),
            Triple(":platform:audio", "implementation", ":platform:telecom"),
            Triple(":platform:audio", "implementation", ":core:storage"),
            Triple(":platform:telecom", "implementation", ":platform:widget"),
            Triple(":platform:widget", "implementation", ":platform:audio"),
            Triple(":platform:widget", "implementation", ":data:android"),
            Triple(":platform:widget", "implementation", ":core:ui"),
        )
        val wrong = allowed.filter { ModuleRules.problem(it.first, it.second, it.third) != null }
            .map { "rejected but allowed: $it" } +
            forbidden.filter { ModuleRules.problem(it.first, it.second, it.third) == null }
                .map { "allowed but forbidden: $it" }
        if (wrong.isNotEmpty()) throw GradleException("Module rules are wrong:\n" + wrong.joinToString("\n"))
        logger.lifecycle("Module rules: ${allowed.size} allowed and ${forbidden.size} forbidden cases are correct.")
    }
}

val testModuleRules = tasks.register<TestModuleRules>("testModuleRules") {
    group = "verification"
    description = "Tests the module dependency rules."
}

val checkModuleDependencies = tasks.register<CheckModuleDependencies>("checkModuleDependencies") {
    group = "verification"
    description = "Fails on a forbidden dependency between modules."
    dependsOn(testModuleRules)
    // Read late, when every module has been configured.
    declared.set(
        provider {
            allprojects.flatMap { module ->
                module.configurations.flatMap { configuration ->
                    configuration.dependencies.mapNotNull { dependency ->
                        val target = when (dependency) {
                            is ProjectDependency -> dependency.path
                            is ExternalModuleDependency -> "${dependency.group}:${dependency.name}"
                            else -> null
                        }
                        target?.let { "${module.path}|${configuration.name}|$it" }
                    }
                }
            }
        },
    )
}

subprojects {
    tasks.matching { it.name == "check" || it.name.startsWith("assemble") || it.name.startsWith("bundle") }
        .configureEach { dependsOn(checkModuleDependencies) }
}
