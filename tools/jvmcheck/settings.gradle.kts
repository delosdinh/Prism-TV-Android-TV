// The plain Kotlin modules (:core, :party) alone, without the Android Gradle plugin: for checking them where Google's
// Maven can't be reached (a cloud session). CI builds everything from the root.
//   gradle -p tools/jvmcheck test
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
rootProject.name = "PrismTVJvmCheck"
include(":core", ":party")
project(":core").projectDir = file("../../core")
project(":party").projectDir = file("../../party")
