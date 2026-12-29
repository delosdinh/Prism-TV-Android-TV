plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.prismtv.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.prismtv.tv"
        // Android 11: the oldest box he tests on (the NVIDIA Shield).
        minSdk = 30
        targetSdk = 35
        // CI passes a version per build so Software Update can tell builds apart.
        versionCode = (project.findProperty("prismVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("prismVersionName") as String?) ?: "0.1.0"
        // the lyrics translator's models, on this repository's own release page (scripts/lyrics-models.py)
        buildConfigField("String", "MODELS_URL", "\"https://github.com/delosdinh/Prism-TV-Android-TV/releases/download/lyrics-models\"")
    }

    // Two editions from one codebase (docs/editions.md), as the launcher has them:
    //  - github: the APK for Trung and his friends, from this repository's "stable" release (main), or its "preview"
    //    release for boxes that ask for previews. Software Update.
    //  - play:   for Google Play later. No self-updater. Its own package name, so both can sit on one TV.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "PLAY", "false")
            val updateRepo = (project.findProperty("prismUpdateRepo") as String?) ?: "delosdinh/Prism-TV-Android-TV"
            // the channel's release tag ("stable" or "preview") goes after it
            buildConfigField("String", "UPDATE_URL", "\"https://github.com/$updateRepo/releases/download\"")
        }
        create("play") {
            dimension = "store"
            applicationIdSuffix = ".play"
            buildConfigField("boolean", "PLAY", "true")
            buildConfigField("String", "UPDATE_URL", "\"\"")
        }
    }

    // One permanent key (from CI secrets: docs/release-signing.md) lets each build install over the last one.
    // Without it, builds use the machine's debug key and can't update each other.
    val prismKeystore = System.getenv("PRISM_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    // On CI a release build without the permanent key is refused, unless asked for as a test build
    // (-PprismAllowDebugSignedRelease=true); then it is signed with the debug key and never published.
    val allowDebugSignedRelease = System.getenv("CI") != "true" ||
        (project.findProperty("prismAllowDebugSignedRelease") as String?) == "true"
    signingConfigs {
        if (prismKeystore != null) {
            create("prism") {
                storeFile = prismKeystore
                storePassword = System.getenv("PRISM_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PRISM_KEY_ALIAS") ?: "prism"
                keyPassword = System.getenv("PRISM_KEY_PASSWORD") ?: System.getenv("PRISM_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (prismKeystore != null) signingConfig = signingConfigs.getByName("prism")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                prismKeystore != null -> signingConfigs.getByName("prism")
                allowDebugSignedRelease -> signingConfigs.getByName("debug")
                else -> null
            }
        }
    }

    gradle.taskGraph.whenReady {
        if (prismKeystore != null || allowDebugSignedRelease) return@whenReady
        val release = allTasks.filter { t ->
            t.project == project && t.name.endsWith("Release") &&
                listOf("assemble", "bundle", "package", "sign").any { t.name.startsWith(it) }
        }
        if (release.isNotEmpty()) {
            throw GradleException(
                "Release build without the permanent signing key (PRISM_KEYSTORE isn't set). Set the " +
                    "PRISM_KEYSTORE_B64 and PRISM_KEYSTORE_PASSWORD secrets (docs/release-signing.md), or pass " +
                    "-PprismAllowDebugSignedRelease=true for a test build."
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
        textReport = true
        textOutput = file("build/reports/lint-results-debug.txt")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // libass brings the NDK's C++ library; one copy if anything else ever brings it too
        jniLibs.pickFirsts += "**/libc++_shared.so"
        // the native libraries packed in the APK (the second player's FFmpeg and libmpv are about 16 MB a processor,
        // three processors): the download about half the size; Android unpacks only the box's own on install
        jniLibs.useLegacyPackaging = true
    }
    // The interface sounds are lossless FLAC. SoundPool opens them straight from the APK, which only works for files
    // stored uncompressed (FLAC isn't on the build's own list): the launcher's set-up.
    androidResources {
        noCompress += "flac"
    }
}

// Robolectric's Android jars come through Gradle (and its cache), not fetched while tests run: Maven Central
// rate-limits CI runners (the launcher's set-up).
val robolectricAndroid14: Configuration by configurations.creating { isTransitive = false }
val robolectricAndroid15: Configuration by configurations.creating { isTransitive = false }
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-jars")
val syncRobolectricJars by tasks.registering(Sync::class) {
    from(robolectricAndroid14, robolectricAndroid15)
    into(robolectricJarsDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(syncRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
}

dependencies {
    implementation(project(":design"))
    implementation(project(":core"))
    implementation(project(":party"))
    implementation(project(":probe"))
    implementation(project(":player"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.profileinstaller)
    // the music player and its media session (background music, the box's media keys)
    implementation(libs.media3.exoplayer)
    // music: an add-on's link may be a playlist of parts (HLS, DASH) rather than the file itself
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.session)

    robolectricAndroid14(libs.robolectric.android14)
    robolectricAndroid15(libs.robolectric.android15)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
