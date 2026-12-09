import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

val root = rootDir.resolve("../..")
sourceSets {
    main {
        kotlin.srcDirs(
            root.resolve("core/src/main/kotlin"),
            root.resolve("design/src/main/kotlin"),
            root.resolve("app/src/main/kotlin"),
            file("stubs"),
        )
        kotlin.exclude("**/*Android.kt")
    }
    test {
        kotlin.srcDirs(root.resolve("app/src/test/kotlin"))
        kotlin.exclude("**/*AndroidTest.kt")
    }
}

// The desktop UI pulls Google-only lifecycle jars that the cloud cannot fetch; the tests need only Compose's state.
configurations.matching { it.name.startsWith("test") && it.name.endsWith("Classpath") }.configureEach {
    exclude(group = "androidx.lifecycle")
    exclude(group = "androidx.arch.core")
    exclude(group = "androidx.annotation")
    exclude(group = "androidx.collection")
}

// Compose Multiplatform 1.7.3 = Jetpack Compose 1.7 (the BOM's line).
val cmp = "1.7.3"
dependencies {
    implementation("org.jetbrains.compose.runtime:runtime:$cmp")
    implementation("org.jetbrains.compose.ui:ui:$cmp")
    implementation("org.jetbrains.compose.foundation:foundation:$cmp")
    implementation("org.jetbrains.compose.animation:animation:$cmp")
    implementation("org.jetbrains.compose.material:material-icons-extended:$cmp")
    implementation(libs.kotlinx.coroutines.core)
    // Android's own classes (the framework, as Robolectric ships it) for the platform calls in shared code.
    compileOnly("org.robolectric:android-all:15-robolectric-12650502")
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
