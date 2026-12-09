import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// :design's shared code (its *Android.kt files left out; ../stubs stands in for them) as its own module.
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

sourceSets {
    main {
        kotlin.srcDirs(rootDir.resolve("../../design/src/main/kotlin"), rootDir.resolve("stubs"))
        kotlin.exclude("**/*Android.kt")
    }
}

val cmp = "1.7.3"
dependencies {
    api(project(":core"))
    api("org.jetbrains.compose.runtime:runtime:$cmp")
    api("org.jetbrains.compose.ui:ui:$cmp")
    api("org.jetbrains.compose.foundation:foundation:$cmp")
    api("org.jetbrains.compose.animation:animation:$cmp")
    api("org.jetbrains.compose.material:material-icons-extended:$cmp")
    implementation(libs.kotlinx.coroutines.core)
    compileOnly("org.robolectric:android-all:15-robolectric-12650502")
}
