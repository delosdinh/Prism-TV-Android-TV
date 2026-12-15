// The player: Media3 (Apache 2.0), as the launcher uses it. Its Android side only; what it does is in :core and :app.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.prismtv.player"
    compileSdk = 35
    defaultConfig { minSdk = 30 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    // HDR to SDR on the graphics chip (Settings › Playback; OpenGL tone mapping)
    implementation(libs.media3.effect)
    // the subtitles' drawing and the frame that keeps a film's shape (not its player screen: Prism TV draws its own)
    implementation(libs.media3.ui)
    // ASS/SSA subtitles drawn by libass (AssOverlay); its Kotlin side (ass-kt) is used directly too
    implementation(libs.ass.media)
    implementation(libs.ass.kt)
    implementation(libs.androidx.annotation)
}
