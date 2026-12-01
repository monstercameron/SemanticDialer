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
include(":app", ":core:designsystem", ":core:storage", ":core:ui")
include(":feature:everyday", ":feature:calls", ":feature:records", ":feature:portraits", ":feature:sound", ":feature:places", ":feature:settings")
