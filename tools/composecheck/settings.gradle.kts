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
    repositories { mavenCentral() }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
rootProject.name = "composecheck"
