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

// -Prender: the tests in render/, which really draw the app's pages on this computer (Linux only). Kept apart, as they
// need Google's Maven, which not every cloud session reaches:
//   gradle -p tools/composecheck :test -Prender
val render = providers.gradleProperty("render").isPresent

val root = rootDir.resolve("../..")
sourceSets {
    main {
        kotlin.srcDirs(root.resolve("app/src/main/kotlin"))
        kotlin.exclude("**/*Android.kt")
    }
    test {
        kotlin.srcDirs(if (render) "render" else root.resolve("app/src/test/kotlin"))
        kotlin.exclude("**/*AndroidTest.kt")
    }
}

// The desktop UI pulls Google-only lifecycle jars that the cloud cannot fetch; the tests need only Compose's state.
if (!render) configurations.matching { it.name.startsWith("test") && it.name.endsWith("Classpath") }.configureEach {
    exclude(group = "androidx.lifecycle")
    exclude(group = "androidx.arch.core")
    exclude(group = "androidx.annotation")
    exclude(group = "androidx.collection")
}

// Compose Multiplatform 1.7.3 = Jetpack Compose 1.7 (the BOM's line).
val cmp = "1.7.3"
dependencies {
    implementation(project(":core"))
    implementation(project(":party"))
    implementation(project(":design"))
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
    if (render) {
        testImplementation("org.jetbrains.compose.desktop:desktop-jvm-linux-x64:$cmp")
        testRuntimeOnly("org.robolectric:android-all:15-robolectric-12650502")
    }
}
