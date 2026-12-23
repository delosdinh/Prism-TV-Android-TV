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
        // Robolectric (unit tests only) comes from Google's mirror of Maven Central: its jars are large,
        // and Maven Central itself rate-limits CI runners (HTTP 429). Same set-up as the launcher.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content { includeGroup("org.robolectric") }
        }
        mavenCentral()
    }
}

rootProject.name = "PrismTV"

// :app      screens and navigation
// :design   the launcher's design system: palettes, the five Material design steps, glass, focus motion
// :core     plain Kotlin, unit-tested: settings catalogue and store, looks, (later) Stremio, TMDb, sources, sync
// :party    Watch Party client (protocol v1, as the Kodi add-on's relay/PROTOCOL.md)
// :player   Media3 and its pieces
// :probe    what this box can do (memory, Android version, codecs, display)
include(":app", ":design", ":core", ":party", ":player", ":probe")
