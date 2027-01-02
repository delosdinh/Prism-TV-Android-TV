// Compiles the shared Compose code (:design, :app) against Compose for Desktop from Maven Central, for sessions
// that cannot reach Google's Maven (Android builds run on CI). Files named *Android.kt hold Android-only code and
// are left out; stubs/ stands in for them. A check only: nothing here ships.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        // the tests in render/ only (build.gradle.kts)
        if (providers.gradleProperty("render").isPresent) google()
    }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
rootProject.name = "composecheck"
// The same module borders as the real build (a smart cast across modules fails there, not in one module).
include(":core", ":design", ":party")
project(":core").projectDir = file("../../core")
project(":party").projectDir = file("../../party")
project(":design").projectDir = file("design")
