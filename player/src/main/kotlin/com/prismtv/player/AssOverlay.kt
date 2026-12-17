package com.prismtv.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import io.github.peerless2012.ass.AssFrame
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.executor.AssExecutor

/**
 * ASS/SSA subtitles as the file draws them (fonts, colours, places, karaoke, moves), drawn by libass over the picture
 * as Kodi draws them: each moment of the film is drawn off the screen's thread and laid over the video.
 *
 * Like ass-media's canvas overlay (MIT), with one difference: the full-screen video and the one behind the pages swap
 * views, the new one made before the old one goes, so a view lets go of the player's callbacks only when they are
 * still its own.
 */
@OptIn(markerClass = [UnstableApi::class])
internal class AssOverlay(context: Context, private val ass: AssHandler) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    @Volatile private var executor: AssExecutor? = null
    @Volatile private var frame: AssFrame? = null
    private var drawSize = Size.ZERO

    private val redraw = Runnable { if (isAttachedToWindow) invalidate() }

    /** A moment drawn (null: nothing on screen); a frame that hasn't changed is left as it is. */
    private val drawn: (AssFrame?) -> Unit = { f ->
        if (f == null || f.changed != 0) {
            f?.images?.forEach { it.bitmap?.prepareToDraw() }
            frame = f
            post(redraw)
        }
    }

    /** The film's time (microseconds), from the player's thread. */
    // the colours made for the video's own colour matrix (BT.601 / 709 / 2020, as VSFilter's: ass-media 0.6)
    private val onTime: (Long) -> Unit = { us -> executor?.asyncRenderFrame(us, AssTexType.BITMAP_ALPHA, ass.videoColorSpace, drawn) }

    /** libass's renderer made (a video with ASS subtitles) or let go (a new video). */
    private val onRender: (AssRender?) -> Unit = { r ->
        executor?.shutdown()
        executor = r?.let { AssExecutor(it) }
        if (r == null) {
            frame = null
            post(redraw)
        } else if (drawSize.width > 0) {
            r.setFrameSize(drawSize.width, drawSize.height)
        }
    }

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            drawSize = ass.computeRenderSize(w, h)
            ass.render?.setFrameSize(drawSize.width, drawSize.height)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        executor = ass.render?.let { AssExecutor(it) }
        ass.renderCallback = onRender
        ass.videoTimeCallback = onTime
    }

    override fun onDetachedFromWindow() {
        if (ass.renderCallback === onRender) ass.renderCallback = null
        if (ass.videoTimeCallback === onTime) ass.videoTimeCallback = null
        executor?.shutdown()
        executor = null
        removeCallbacks(redraw)
        frame = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val images = frame?.images ?: return
        val sx = if (drawSize.width > 0) width.toFloat() / drawSize.width else 1f
        val sy = if (drawSize.height > 0) height.toFloat() / drawSize.height else 1f
        for (tex in images) {
            val bitmap = tex.bitmap ?: continue
            // libass's colour is RGBA with the alpha turned over (0 is solid)
            val c = tex.color
            val a = 0xFF - (c and 0xFF)
            paint.color = (a shl 24) or (((c ushr 24) and 0xFF) shl 16) or (((c ushr 16) and 0xFF) shl 8) or ((c ushr 8) and 0xFF)
            if (sx == 1f && sy == 1f) {
                canvas.drawBitmap(bitmap, tex.x.toFloat(), tex.y.toFloat(), paint)
            } else {
                dst.set(tex.x * sx, tex.y * sy, (tex.x + bitmap.width) * sx, (tex.y + bitmap.height) * sy)
                canvas.drawBitmap(bitmap, null, dst, paint)
            }
        }
    }
}
