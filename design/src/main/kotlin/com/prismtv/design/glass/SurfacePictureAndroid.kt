package com.prismtv.design.glass

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import kotlin.math.ceil

/**
 * Small pictures of a page for glass on Android 8 to 11, which cannot blur live: the launcher's (its PR 37,
 * ui/glass/SurfacePicture.kt), drawn through one surface kept from picture to picture.
 *
 * GraphicsLayer.toImageBitmap made Android set up a new surface for every picture and wait for the GPU while the
 * main thread waited (15 to 22 ms on the SHIELD, the launcher measured). Here the surface (an ImageReader's) stays,
 * the main thread only hands the drawing over (Android's drawing thread renders it after the window's own frame),
 * and the finished picture is read on a thread of its own. The page is drawn by reference, right after a frame of
 * the window, so nothing the window has not drawn yet is taken up here.
 */
internal class SurfacePicture {
    private val thread = HandlerThread("PrismFrost").apply { start() }
    private val reads = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val mutex = Mutex()
    private val scope = CanvasDrawScope()

    // Main thread only.
    private var reader: ImageReader? = null
    private var readerSize = IntSize.Zero

    /** The picture being waited for (set on the main thread, completed on [thread]). */
    @Volatile
    private var pending: CompletableDeferred<Bitmap?>? = null

    /** [source] drawn at [scale] of its size, as a software bitmap, or null if it could not be made in time. Main thread. */
    suspend fun render(source: GraphicsLayer, scale: Float, density: Density): Bitmap? = mutex.withLock {
        val w = ceil(source.size.width * scale).toInt()
        val h = ceil(source.size.height * scale).toInt()
        if (w <= 0 || h <= 0) return@withLock null
        val result = CompletableDeferred<Bitmap?>()
        pending = result
        val handedOver = CompletableDeferred<Boolean>()
        // In a frame's callbacks, a message put at the front of the queue runs as soon as that frame is handed over.
        Choreographer.getInstance().postFrameCallback {
            main.postAtFrontOfQueue {
                handedOver.complete(runCatching { draw(source, scale, IntSize(w, h), density) }.getOrDefault(false))
            }
        }
        var picture: Bitmap? = null
        try {
            val ok = withTimeoutOrNull(HAND_OVER_MS) { handedOver.await() } ?: false
            if (ok) picture = withTimeoutOrNull(PICTURE_MS) { result.await() }
        } finally {
            pending = null
            // A late image must not be taken for the next picture's.
            if (picture == null) dropReader()
        }
        picture
    }

    private fun draw(source: GraphicsLayer, scale: Float, size: IntSize, density: Density): Boolean {
        if (source.isReleased) return false
        var r = reader
        if (r == null || readerSize != size) {
            r?.close()
            r = ImageReader.newInstance(size.width, size.height, PixelFormat.RGBA_8888, 2)
            r.setOnImageAvailableListener({ onImage(it) }, reads)
            reader = r
            readerSize = size
        }
        val surface = r.surface
        val canvas = surface.lockHardwareCanvas()
        try {
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            scope.draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(size.width.toFloat(), size.height.toFloat())) {
                withTransform({ scale(scale, scale, pivot = Offset.Zero) }) { drawLayer(source) }
            }
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
        return true
    }

    private fun onImage(r: ImageReader) {
        val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        val bitmap = try {
            toBitmap(image)
        } catch (e: Throwable) {
            null
        } finally {
            image.close()
        }
        val waiting = pending
        if (waiting == null || !waiting.complete(bitmap)) bitmap?.recycle()
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        val stride = plane.rowStride / plane.pixelStride
        val buffer = plane.buffer
        val whole = Bitmap.createBitmap(stride, h, Bitmap.Config.ARGB_8888)
        if (buffer.remaining() >= whole.byteCount) {
            whole.copyPixelsFromBuffer(buffer)
        } else {
            // The last row may stop at the image's width.
            val padded = ByteBuffer.allocate(whole.byteCount)
            padded.put(buffer)
            padded.rewind()
            whole.copyPixelsFromBuffer(padded)
        }
        if (stride == w) return whole
        return Bitmap.createBitmap(whole, 0, 0, w, h).also { whole.recycle() }
    }

    private fun dropReader() {
        reader?.close()
        reader = null
        readerSize = IntSize.Zero
    }

    private companion object {
        /** How long a picture may wait for a frame of the window to follow. */
        const val HAND_OVER_MS = 500L

        /** How long Android's drawing thread may take to render a picture. */
        const val PICTURE_MS = 500L
    }
}
