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

# The second player's glue (native/mpv): its functions are found by the class's own name
-keep class com.prismtv.player.MpvNative {
    native <methods>;
}

# libass's subtitles (ass-media): its Matroska reader reads two of Media3's own fields by name, and libass's Kotlin
# side is called from its native library
-keepclassmembers class androidx.media3.extractor.mkv.MatroskaExtractor {
    androidx.media3.extractor.ExtractorOutput extractorOutput;
    androidx.media3.common.util.ParsableByteArray subtitleSample;
}
-keep class io.github.peerless2012.ass.** { *; }
