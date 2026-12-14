# Prism TV keeps no reflection-based code yet. Compose and Kotlin bring their own rules.
-dontwarn org.jetbrains.annotations.**

# YouTube's player page calls these by name (trailer/YoutubeViewAndroid.kt's bridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Prism TV's sound decoders (player/FfAudio.kt): native/ffaudio calls this by name, with Media3's buffer in its
# signature, and finds the class by name
-keep class com.prismtv.player.FfAudioDecoder {
    public java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
    native <methods>;
}
-keep class com.prismtv.player.FfNative {
    native <methods>;
}
-keepnames class androidx.media3.decoder.SimpleDecoderOutputBuffer
