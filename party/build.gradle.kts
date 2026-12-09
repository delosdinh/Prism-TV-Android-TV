import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Watch Party client: plain Kotlin, so its sync rules are tested on the JVM (PartyTest = the add-on's test_party.py).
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
    api(project(":core"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}
