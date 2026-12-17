package com.prismtv.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.prismtv.core.play.AudioConvert
import com.prismtv.core.play.SurroundFrames
import java.nio.ByteBuffer

/**
 * Settings › Playback › Surround AAC for soundbars (Trung, 14 Dec 2026): plain surround sound (5.1 or 7.1 PCM, as the
 * box's decoders give AAC and the like) made Dolby Digital Plus, or Dolby Digital, on its way to the HDMI, which then
 * sends it as it is: a soundbar on the TV's ARC takes Dolby in full but plain sound only as stereo. Kodi does the same
 * with its AC-3 transcoding.
 *
 * The decoded sound is cut into frames ([SurroundFrames]), each made one syncframe by FFmpeg's encoder ([Ac3Native]),
 * and the syncframes go to Media3's own sink set up for Dolby as it is, each with the time of its first sample. Stereo,
 * other channel counts, sound that is already Dolby or DTS, and a TV or amplifier that takes neither Dolby format go
 * through untouched. [told] hears what is done ("" when nothing is converted), for Stream info.
 */
internal class ConvertSink(
    private val inner: AudioSink,
    private val want: AudioConvert,
    private val told: (String) -> Unit,
) : ForwardingAudioSink(inner) {
    private var handle = 0L
    private var frames: SurroundFrames? = null
    private var float = false
    private val out = ByteArray(OUT_BYTES)

    /** Syncframes made but not yet taken by the sink (at most one input buffer's worth). */
    private val waiting = ArrayDeque<Pair<ByteBuffer, Long>>()

    private val converting: Boolean get() = handle != 0L

    // (Media3 1.11: a sink is configured with one AudioSinkConfig; the old three-argument form is final and calls this)
    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        stop()
        // (a decoder that asks for its channels to be reordered is left alone: the frames take Android's 5.1 order)
        if (audioSinkConfig.outputChannelMapping == null && start(audioSinkConfig)) return
        told("")
        super.configure(audioSinkConfig)
    }

    /** Sets the sink up for Dolby as it is and opens the encoder, when [config]'s sound is sound this can convert. */
    private fun start(config: AudioSink.AudioSinkConfig): Boolean {
        val f = config.format
        if (want == AudioConvert.OFF || !Ac3Native.ready) return false
        if (f.sampleMimeType != MimeTypes.AUDIO_RAW || !SurroundFrames.takes(f.channelCount, f.sampleRate)) return false
        val isFloat = f.pcmEncoding == C.ENCODING_PCM_FLOAT
        if (!isFloat && f.pcmEncoding != C.ENCODING_PCM_16BIT) return false
        // the format chosen, else Dolby Digital, which every Dolby soundbar takes
        for (kind in listOf(want, AudioConvert.AC3).distinct()) {
            val target = Format.Builder()
                .setSampleMimeType(kind.mime)
                .setChannelCount(SurroundFrames.OUT)
                .setSampleRate(f.sampleRate)
                .setAverageBitrate(AudioConvert.BITRATE)
                .build()
            if (!inner.supportsFormat(target)) continue
            val h = Ac3Native.open(kind == AudioConvert.EAC3, f.sampleRate, AudioConvert.BITRATE)
            if (h == 0L) continue
            if (Ac3Native.frameSize(h) != SurroundFrames.FRAME) {
                Ac3Native.close(h)
                continue
            }
            try {
                inner.configure(
                    AudioSink.AudioSinkConfig.Builder(target).setTimeline(config.timeline).setMediaPeriodId(config.mediaPeriodId).build(),
                )
            } catch (e: AudioSink.ConfigurationException) {
                Ac3Native.close(h)
                continue
            }
            handle = h
            float = isFloat
            frames = SurroundFrames(f.channelCount, f.sampleRate)
            val from = if (f.channelCount == 8) "7.1 (as 5.1)" else "5.1"
            told("$from converted to ${kind.title} at ${AudioConvert.BITRATE / 1000} kb/s")
            return true
        }
        return false
    }

    private fun stop() {
        waiting.clear()
        frames = null
        if (handle != 0L) Ac3Native.close(handle)
        handle = 0L
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!converting) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        // the last buffer's syncframes first: until they are taken this buffer is left as it is
        if (!drain()) return false
        val f = frames ?: return true
        f.add(buffer, float, presentationTimeUs) { planar, timeUs ->
            val n = Ac3Native.encode(handle, planar, out)
            if (n > 0) {
                val frame = ByteBuffer.allocateDirect(n)
                frame.put(out, 0, n)
                frame.flip()
                waiting.addLast(frame to timeUs)
            }
        }
        buffer.position(buffer.limit())
        drain()
        return true
    }

    /** Hands the waiting syncframes to the sink; false when it can take no more now. */
    private fun drain(): Boolean {
        while (waiting.isNotEmpty()) {
            val (frame, timeUs) = waiting.first()
            if (!inner.handleBuffer(frame, timeUs, 1)) return false
            waiting.removeFirst()
        }
        return true
    }

    override fun playToEndOfStream() {
        if (converting && !drain()) return
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean = super.isEnded() && waiting.isEmpty()

    override fun hasPendingData(): Boolean = super.hasPendingData() || waiting.isNotEmpty()

    override fun flush() {
        waiting.clear()
        frames?.clear()
        super.flush()
    }

    override fun reset() {
        stop()
        told("")
        super.reset()
    }

    override fun release() {
        stop()
        super.release()
    }

    private companion object {
        /** Room for the longest syncframe (AC-3 at 640 kb/s and 32 kHz: 3840 bytes). */
        const val OUT_BYTES = 8192
    }
}
