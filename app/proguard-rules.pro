# Prism TV keeps no reflection-based code yet. Compose and Kotlin bring their own rules.
-dontwarn org.jetbrains.annotations.**

# YouTube's player page calls these by name (trailer/YoutubeViewAndroid.kt's bridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
