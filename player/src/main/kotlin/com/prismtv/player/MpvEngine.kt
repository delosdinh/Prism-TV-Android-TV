package com.prismtv.player

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.prismtv.core.play.Engine
import com.prismtv.core.play.MpvLink
import com.prismtv.core.play.MpvPlayer
import java.io.File

/**
 * The second player on the box: [MpvPlayer] (core) on libmpv through [MpvNative], drawing with OpenGL ES on a
 * SurfaceView, decoding with MediaCodec where the box can (FFmpeg in software where it can't), its sound through
 * AudioTrack. [TwoEngines][com.prismtv.core.play.TwoEngines] hands it a video Media3 couldn't play.
 *
 * Differs from Media3 here: the picture is drawn by mpv on an 8-bit surface, so HDR is turned into SDR and Dolby Vision
 * isn't sent to the TV; the subtitles are mpv's own (libass, with the Roboto font the box has); no tunnelled playback.
 */
class MpvEngine private constructor(private val mpv: MpvPlayer) : Engine by mpv, VideoEngine {
    override var listener: Engine.Listener? = null

    /** The outer view [videoView] made last, and whether it was for behind the pages. */
    private var shownIn: View? = null

    /** The surface view mpv draws on now, and the reference the glue keeps to its surface. */
    private var drawingOn: SurfaceView? = null
    private var surfaceRef = 0L
    private var awake = false

    /** Paused by the viewer (mpv's buffering words also come while paused, when a seek loads). */
    private var paused = false

    init {
        mpv.listener = object : Engine.Listener {
            override fun state(playing: Boolean, buffering: Boolean, ended: Boolean) {
                // the screen stays on while the film plays or loads to play (as ExoEngine; paused, the box's timers run)
                awake = (playing || buffering) && !ended && !paused
                drawingOn?.keepScreenOn = awake
                listener?.state(playing, buffering, ended)
            }

            override fun failed(why: String, unreachable: Boolean) {
                awake = false
                drawingOn?.keepScreenOn = false
                listener?.failed(why, unreachable)
            }

            override fun videoShape(shape: Engine.Shape) {
                listener?.videoShape(shape)
            }
        }
    }

    override fun play() {
        paused = false
        mpv.play()
    }

    override fun pause() {
        paused = true
        drawingOn?.keepScreenOn = false
        mpv.pause()
    }

    override fun open(url: String, headers: Map<String, String>, startMs: Long) {
        paused = false
        mpv.open(url, headers, startMs)
    }

    /**
     * The picture's view: black, with mpv's surface filling it (mpv keeps the film's own shape and draws its bars). The
     * newest view wins: its surface is given to mpv as soon as Android makes it, and the one before is let go then.
     */
    override fun videoView(context: Context, behind: Boolean): View {
        val outer = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        val view = SurfaceView(context)
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        outer.addView(view, FrameLayout.LayoutParams(fill, fill, Gravity.CENTER))
        shownIn = outer
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (shownIn === outer) attach(view, holder, behind)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (drawingOn === view) mpv.surfaceSize(width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (drawingOn === view) detach()
            }
        })
        // a view made again over a surface Android already has (it is told surfaceCreated only once)
        if (view.holder.surface?.isValid == true) attach(view, view.holder, behind)
        return outer
    }

    private fun attach(view: SurfaceView, holder: SurfaceHolder, behind: Boolean) {
        if (drawingOn === view) return
        if (!mpv.usable) return
        if (drawingOn != null) detach()
        val ref = runCatching { MpvNative.attachSurface(mpv.handle, holder.surface) }.getOrDefault(0L)
        if (ref == 0L) return
        surfaceRef = ref
        drawingOn = view
        val frame = holder.surfaceFrame
        mpv.surfaceSize(frame.width(), frame.height())
        mpv.behind(behind)
        mpv.surface(true)
        view.keepScreenOn = awake
    }

    /** mpv stops drawing (its picture output closed first, so it is done with the surface), then lets the surface go. */
    private fun detach() {
        val view = drawingOn ?: return
        view.keepScreenOn = false
        mpv.surface(false)
        runCatching { MpvNative.detachSurface(mpv.handle, surfaceRef) }
        surfaceRef = 0L
        drawingOn = null
    }

    override fun detachVideo(view: View?) {
        if (view != null && view !== shownIn) return
        detach()
        shownIn = null
    }

    private val copies = arrayOfNulls<Bitmap>(2)
    private var copyNext = 0
    private val main = Handler(Looper.getMainLooper())

    /** As ExoEngine's: Android copies the surface's last picture ([PixelCopy]); null where it gives none. */
    override fun copyPicture(width: Int, done: (Bitmap?, Rect?) -> Unit) {
        val view = drawingOn
        if (view == null || !view.holder.surface.isValid || view.width <= 0 || view.height <= 0 || width <= 0) {
            done(null, null)
            return
        }
        val height = (width.toLong() * view.height / view.width).toInt().coerceIn(1, width * 4)
        val k = copyNext
        copyNext = 1 - k
        val bitmap = copies[k]?.takeIf { it.width == width && it.height == height && !it.isRecycled }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { copies[k] = it }
        val loc = IntArray(2)
        view.getLocationInWindow(loc)
        val at = Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
        try {
            PixelCopy.request(view, bitmap, { result -> done(if (result == PixelCopy.SUCCESS) bitmap else null, at) }, main)
        } catch (e: Exception) {
            done(null, null)
        }
    }

    override fun release() {
        detach()
        shownIn = null
        mpv.release()
    }

    /** [MpvNative]'s calls as core's [MpvLink]. */
    private class NativeLink(private val context: Context) : MpvLink {
        override fun create(logLevel: String) = MpvNative.create(context, logLevel)
        override fun initialize(handle: Long) = MpvNative.initialize(handle)
        override fun destroy(handle: Long) = MpvNative.destroy(handle)
        override fun wakeup(handle: Long) = MpvNative.wakeup(handle)
        override fun setOption(handle: Long, name: String, value: String) = MpvNative.setOption(handle, name, value)
        override fun setProperty(handle: Long, name: String, value: String) = MpvNative.setProperty(handle, name, value)
        override fun getProperty(handle: Long, name: String) = MpvNative.getProperty(handle, name)
        override fun command(handle: Long, args: Array<String>) = MpvNative.command(handle, args)
        override fun observe(handle: Long, name: String, id: Long) = MpvNative.observe(handle, name, id)
        override fun waitEvent(handle: Long, timeout: Double) = MpvNative.waitEvent(handle, timeout)
        override fun errorWords(code: Int) = MpvNative.errorWords(code)
    }

    companion object {
        private const val TAG = "PrismMpv"

        /** The mpv player, or null where this build has no mpv for the box's processor. */
        fun make(context: Context): MpvEngine? {
            if (!MpvNative.ready) return null
            val app = context.applicationContext
            val main = Handler(Looper.getMainLooper())
            val trace = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (trace) logDecoders()
            val player = MpvPlayer(
                link = NativeLink(app),
                post = { f -> main.post(f) },
                fixed = boxOptions(app),
                files = File(app.cacheDir, "mpv-subtitles").apply { mkdirs() },
                // mpv's own error lines, every link already taken out (MpvPlayer.maskLinks)
                log = { line -> Log.w(TAG, line) },
                trace = trace,
                asIs = !AMLOGIC,
            )
            return MpvEngine(player)
        }

        /**
         * Debug builds: the box's video decoders as Android lists them, the way FFmpeg picks one (it passes over any
         * that is software only), so CI's log says why mpv's hardware decoding did or didn't start.
         */
        private fun logDecoders() {
            runCatching {
                for (info in MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos) {
                    if (info.isEncoder) continue
                    val types = info.supportedTypes.filter { it.startsWith("video/") }
                    if (types.isEmpty()) continue
                    val how = if (Build.VERSION.SDK_INT >= 29) {
                        " software-only=${info.isSoftwareOnly} hardware=${info.isHardwareAccelerated} vendor=${info.isVendor}"
                    } else ""
                    Log.w(TAG, "decoder ${info.name} ${types.joinToString(",")}$how")
                }
            }
        }

        /** The box's own options: picture and sound outputs, decoders, the certificates and the subtitle font. */
        private fun boxOptions(context: Context): List<Pair<String, String>> {
            val dir = File(context.filesDir, "mpv").apply { mkdirs() }
            val cache = File(context.cacheDir, "mpv").apply { mkdirs() }
            val o = mutableListOf(
                "gpu-context" to "android",
                "opengl-es" to "yes",
                // MediaCodec straight to the picture where the box can, else copied back; FFmpeg in software for the rest
                "hwdec" to "mediacodec,mediacodec-copy",
                "hwdec-codecs" to "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1",
                "ao" to "audiotrack,opensles",
                "audio-set-media-role" to "yes",
                "gpu-shader-cache-dir" to cache.path,
            )
            certificates(dir)?.let { o += "tls-ca-file" to it.path }
            font(dir)?.let { o += "sub-fonts-dir" to it.path; o += "sub-font" to "Roboto" }
            return o
        }

        /**
         * The box's trusted certificates in one file, as mpv's TLS (mbedtls) reads them: Android's own store (the
         * updatable one first, from Android 14), made again once a week. Null when the box has none to read.
         */
        private fun certificates(dir: File): File? {
            val out = File(dir, "cacert.pem")
            val week = 7L * 24 * 3600 * 1000
            if (out.length() > 0 && System.currentTimeMillis() - out.lastModified() < week) return out
            val found = linkedMapOf<String, File>()
            for (where in listOf("/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts")) {
                File(where).listFiles()?.forEach { f -> if (f.isFile && f.name !in found) found[f.name] = f }
            }
            if (found.isEmpty()) return out.takeIf { it.length() > 0 }
            return runCatching {
                val text = StringBuilder()
                for (f in found.values) {
                    val pem = runCatching { f.readText() }.getOrNull() ?: continue
                    val start = pem.indexOf("-----BEGIN CERTIFICATE-----")
                    val end = pem.indexOf("-----END CERTIFICATE-----")
                    if (start < 0 || end < start) continue
                    text.append(pem, start, end + "-----END CERTIFICATE-----".length).append('\n')
                }
                val temp = File(dir, "cacert.pem.new")
                temp.writeText(text.toString())
                if (!temp.renameTo(out)) temp.delete()
                out.takeIf { it.length() > 0 }
            }.getOrNull()
        }

        /** The box's Roboto copied to a folder of its own for libass (which would read every font in a folder). */
        private fun font(dir: File): File? = runCatching {
            val fonts = File(dir, "fonts").apply { mkdirs() }
            var any = false
            for (name in listOf("Roboto-Regular.ttf", "Roboto-Bold.ttf")) {
                val from = File("/system/fonts", name)
                if (!from.isFile) continue
                val to = File(fonts, name)
                if (to.length() != from.length()) from.copyTo(to, overwrite = true)
                any = true
            }
            fonts.takeIf { any }
        }.getOrNull()
    }
}
