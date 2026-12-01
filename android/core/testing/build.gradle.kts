import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Fakes for other modules' tests. Depend on it with testImplementation or
// androidTestImplementation only; the module dependency check enforces this.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
}
