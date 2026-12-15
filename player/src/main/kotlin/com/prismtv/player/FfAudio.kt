package com.prismtv.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.prismtv.core.play.SoundDecoding
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/*
 * Prism TV's own sound decoders: FFmpeg's (an LGPL build, scripts/build-ac3.sh; the glue is native/ffaudio) for the
 * sound the box can neither decode nor send on as it is: TrueHD and DTS on most boxes, Dolby Digital (Plus) on a box
 * without Dolby's decoders, with Settings › Playback's switches saying which may go out as they are. Kodi decodes all
 * of these itself; Android's players leave them silent or pick another track.
 *
 * The renderer comes after Media3's own (the box's decoders and sending as it is stay first), so it only fills the
 * gaps. What it gives is plain sound (16-bit, or float where the output takes it as it is), which then goes the way any
 * decoded sound goes: mixed to stereo, or made Dolby again by Surround AAC for soundbars (ConvertSink).
 *
 * Adapted from Media3's decoder_ffmpeg (FfmpegLibrary, FfmpegAudioDecoder, FfmpegAudioRenderer; Media3 1.5.1, the same in 1.8.0 and 1.12.0):
 * Copyright (C) 2016 The Android Open Source Project, Licensed under the Apache License, Version 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0). Changed for Prism TV: Kotlin, its own native glue and names, only
 * the decoders above, the formats' details in :core (SoundDecoding).
 */

/** The native side: FFmpeg's libraries and Prism TV's glue. Missing (a build without them), nothing changes. */
internal object FfNative {
    val ready: Boolean = runCatching {
        System.loadLibrary("avutil")
        System.loadLibrary("swresample")
        System.loadLibrary("avcodec")
        System.loadLibrary("prismff")
    }.isSuccess

    /** The bytes FFmpeg reads past an input's end (the input buffers leave that much room). */
    val inputPadding: Int by lazy { if (ready) runCatching { padding() }.getOrDefault(64) else 64 }

    /** FFmpeg's version, for the decoder's name. */
    val ffmpeg: String by lazy { if (ready) runCatching { version() }.getOrDefault("") else "" }

    private val has = ConcurrentHashMap<String, Boolean>()

    /** Whether this build decodes [mime] (Media3's name). */
    fun decodes(mime: String?): Boolean {
        if (!ready) return false
        val name = SoundDecoding.codecOf(mime) ?: return false
        return has.getOrPut(name) { runCatching { hasDecoder(name) }.getOrDefault(false) }
    }

    external fun version(): String

    external fun padding(): Int

    external fun hasDecoder(name: String): Boolean
}

internal class FfDecoderException(message: String, cause: Throwable? = null) : DecoderException(message, cause)

/**
 * One sound track's decoder: compressed frames in, plain sound out. (Media3 fills the two arrays it is given with its
 * buffers; Kotlin sees them as arrays of non-null buffers, hence the casts.)
 */
@OptIn(UnstableApi::class)
@Suppress("UNCHECKED_CAST")
internal class FfAudioDecoder(format: Format, buffers: Int, inputSize: Int, outputFloat: Boolean) :
    SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, FfDecoderException>(
        arrayOfNulls<DecoderInputBuffer>(buffers) as Array<DecoderInputBuffer>,
        arrayOfNulls<SimpleDecoderOutputBuffer>(buffers) as Array<SimpleDecoderOutputBuffer>,
    ) {
    private val codec: String
    private val extra: ByteArray?
    val encoding: Int = if (outputFloat) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
    private var outputSize = if (outputFloat) FIRST_OUTPUT * 2 else FIRST_OUTPUT

    /** FFmpeg's decoder (it may be made again on a seek: TrueHD does not start over cleanly). */
    private var context = 0L
    private var hasFormat = false

    @Volatile var channels = 0
        private set

    @Volatile var rate = 0
        private set

    init {
        if (!FfNative.ready) throw FfDecoderException("The sound decoders are not in this build.")
        codec = SoundDecoding.codecOf(format.sampleMimeType) ?: throw FfDecoderException("No decoder for ${format.sampleMimeType}")
        extra = SoundDecoding.extraData(format.sampleMimeType, format.initializationData)
        context = ffOpen(codec, extra, outputFloat)
        if (context == 0L) throw FfDecoderException("The $codec decoder did not start.")
        setInitialInputBufferSize(inputSize)
    }

    override fun getName(): String = NAME + FfNative.ffmpeg + "-" + codec

    override fun createInputBuffer(): DecoderInputBuffer =
        DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT, FfNative.inputPadding)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer = SimpleDecoderOutputBuffer { releaseOutputBuffer(it) }

    override fun createUnexpectedDecodeException(error: Throwable): FfDecoderException =
        FfDecoderException("The sound could not be decoded.", error)

    override fun decode(inputBuffer: DecoderInputBuffer, outputBuffer: SimpleDecoderOutputBuffer, reset: Boolean): FfDecoderException? {
        if (reset) {
            context = ffReset(context, extra)
            if (context == 0L) return FfDecoderException("The $codec decoder did not start again.")
        }
        val input = inputBuffer.data ?: return null
        val out = outputBuffer.init(inputBuffer.timeUs, outputSize)
        val result = ffDecode(context, input, input.limit(), outputBuffer, out, outputSize)
        when {
            result == ERROR_OTHER -> return FfDecoderException("The $codec decoder failed.")
            // damaged data is skipped, as the box's decoders do; nothing to send for an empty result either
            result == ERROR_INVALID_DATA || result == 0 -> {
                outputBuffer.shouldBeSkipped = true
                return null
            }
        }
        if (!hasFormat) {
            channels = ffChannels(context)
            rate = ffRate(context)
            // older FFmpegs' ALAC decoder did not say its rate (trac.ffmpeg.org ticket 6096)
            if (rate == 0 && codec == "alac" && extra != null) rate = SoundDecoding.alacRate(extra)
            hasFormat = true
        }
        // the native side may have grown the buffer: the new one is in outputBuffer.data
        val data = outputBuffer.data ?: return FfDecoderException("The $codec decoder lost its output.")
        data.position(0)
        data.limit(result)
        return null
    }

    /** Called from the native side when a packet's sound does not fit (named in native/ffaudio's JNI_OnLoad). */
    fun growOutputBuffer(outputBuffer: SimpleDecoderOutputBuffer, requiredSize: Int): ByteBuffer {
        outputSize = requiredSize
        return outputBuffer.grow(requiredSize)
    }

    override fun release() {
        super.release()
        ffClose(context)
        context = 0L
    }

    private external fun ffOpen(name: String, extra: ByteArray?, outFloat: Boolean): Long

    private external fun ffDecode(context: Long, input: ByteBuffer, inputSize: Int, outputBuffer: SimpleDecoderOutputBuffer, output: ByteBuffer, outputSize: Int): Int

    private external fun ffChannels(context: Long): Int

    private external fun ffRate(context: Long): Int

    private external fun ffReset(context: Long, extra: ByteArray?): Long

    private external fun ffClose(context: Long)

    companion object {
        /** The start of every name these decoders give (Stream info says "decoded by Prism TV" for it). */
        const val NAME = "prism-ffmpeg"
        private const val FIRST_OUTPUT = 65_535
        private const val ERROR_INVALID_DATA = -1
        private const val ERROR_OTHER = -2
    }
}

/** Media3's renderer for decoders of its own, on [FfAudioDecoder]. */
@OptIn(UnstableApi::class)
internal class FfAudioRenderer(handler: Handler?, listener: AudioRendererEventListener?, sink: AudioSink) :
    DecoderAudioRenderer<FfAudioDecoder>(handler, listener, sink) {
    override fun getName(): String = "PrismSound"

    override fun supportsFormatInternal(format: Format): Int {
        val mime = format.sampleMimeType
        return when {
            !FfNative.ready || !MimeTypes.isAudio(mime) -> C.FORMAT_UNSUPPORTED_TYPE
            !FfNative.decodes(mime) || (!sinkTakes(format, C.ENCODING_PCM_16BIT) && !sinkTakes(format, C.ENCODING_PCM_FLOAT)) ->
                C.FORMAT_UNSUPPORTED_SUBTYPE
            format.cryptoType != C.CRYPTO_TYPE_NONE -> C.FORMAT_UNSUPPORTED_DRM
            else -> C.FORMAT_HANDLED
        }
    }

    override fun supportsMixedMimeTypeAdaptation(): Int = RendererCapabilities.ADAPTIVE_NOT_SEAMLESS

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): FfAudioDecoder {
        val inputSize = if (format.maxInputSize != Format.NO_VALUE) format.maxInputSize else DEFAULT_INPUT
        return FfAudioDecoder(format, BUFFERS, inputSize, outputFloat(format))
    }

    override fun getOutputFormat(decoder: FfAudioDecoder): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(decoder.channels)
            .setSampleRate(decoder.rate)
            .setPcmEncoding(decoder.encoding)
            .build()

    private fun sinkTakes(input: Format, encoding: Int): Boolean =
        sinkSupportsFormat(Util.getPcmFormat(encoding, input.channelCount, input.sampleRate))

    /** Float where the output takes it as it is (16-bit for AC-3, which is 16-bit anyway), else 16-bit. */
    private fun outputFloat(input: Format): Boolean {
        if (!sinkTakes(input, C.ENCODING_PCM_16BIT)) return true
        return when (getSinkFormatSupport(Util.getPcmFormat(C.ENCODING_PCM_FLOAT, input.channelCount, input.sampleRate))) {
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY -> input.sampleMimeType != MimeTypes.AUDIO_AC3
            else -> false
        }
    }

    private companion object {
        const val BUFFERS = 16
        const val DEFAULT_INPUT = 960 * 6
    }
}

/** Adds Prism TV's sound decoders after Media3's own audio renderer in [out], when this build has them. */
@OptIn(UnstableApi::class)
internal fun addSoundDecoders(out: ArrayList<Renderer>, handler: Handler, listener: AudioRendererEventListener, sink: AudioSink) {
    if (!FfNative.ready) return
    val at = out.indexOfFirst { it is MediaCodecAudioRenderer }
    out.add(if (at < 0) out.size else at + 1, FfAudioRenderer(handler, listener, sink))
}

/**
 * Media3's renderers with Prism TV's sound decoders after the box's own, for players other than the film player
 * (music: an Atmos song on a box with no Dolby decoder and no Dolby out plays decoded rather than not at all).
 */
@OptIn(UnstableApi::class)
class SoundRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
        addSoundDecoders(out, eventHandler, eventListener, audioSink)
    }
}
