pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "SmartDialer"
include(":app", ":benchmark")
include(":core:model", ":core:domain", ":core:testing", ":core:designsystem", ":core:storage", ":core:ui")
include(":data:sample", ":data:android")
include(":feature:everyday", ":feature:calls", ":feature:records", ":feature:portraits")
include(":feature:sound", ":feature:places", ":feature:settings")
