package com.prismtv.tv.ui

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.view.TextureView
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.prismtv.tv.R
import java.nio.ByteBuffer

/**
 * The start-up screen's background and travelling light. The skin shows his background and, over it, 96 pictures of
 * the light one after the other (20 a second); here the same pictures, made by the skin's own code over his
 * background, are one short silent film that loops (res/raw/boot_loop.mp4, 4.8 s), on a TextureView so it drifts with
 * the rest. His background stands under it until the film's first picture is drawn. The player is let go with the
 * screen.
 */
@OptIn(UnstableApi::class)
@Composable
fun StartUpLoop(modifier: Modifier) {
    val context = LocalContext.current
    var drawn by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(RawResourceDataSource.buildRawResourceUri(R.raw.boot_loop)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                drawn = true
            }
        }
        player.addListener(listener)
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    Box(modifier) {
        Image(painterResource(R.drawable.boot_background), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        AndroidView(
            factory = { TextureView(it).also { view -> player.setVideoTextureView(view) } },
            modifier = Modifier.fillMaxSize().alpha(if (drawn) 1f else 0f),
        )
    }
}

/** The app's launcher icon (res/mipmap ic_launcher), for the banner. */
@Composable
fun AppIcon(modifier: Modifier) {
    Image(painterResource(R.mipmap.ic_launcher), null, modifier, contentScale = ContentScale.Crop)
}

/** His mark (res/drawable-nodpi/boot_logo.webp: lifted out of his master, as the skin's boot_logo.png). */
@Composable
fun StartUpLogo(modifier: Modifier) {
    Image(painterResource(R.drawable.boot_logo), null, modifier, contentScale = ContentScale.FillBounds)
}

/**
 * The turning ribbon over the mark's play symbol: the skin's 144 pictures of the glass band going round (12 s a turn,
 * 83 ms each), as one moving WebP (res/raw/boot_ribbon.webp) that Android plays itself.
 */
@Composable
fun StartUpRibbon(modifier: Modifier) {
    AndroidView(
        factory = { RibbonView(it) },
        modifier = modifier,
        onRelease = { view -> (view.drawable as? AnimatedImageDrawable)?.stop() },
    )
}

/**
 * Plays the ribbon decoded at exactly the view's size. A moving picture decoded from a resource is drawn at its own
 * size scaled for the screen's density, whatever the view's bounds (seen on the TV emulators: 576 px in a 324 px
 * square), so it is read without density and decoded at the size it is shown at once that size is known.
 */
private class RibbonView(context: Context) : ImageView(context) {
    private var decodedAt = 0 to 0

    init {
        scaleType = ImageView.ScaleType.FIT_XY
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0 || decodedAt == (w to h)) return
        decodedAt = w to h
        (drawable as? AnimatedImageDrawable)?.stop()
        val ribbon = runCatching {
            val bytes = resources.openRawResource(R.raw.boot_ribbon).use { it.readBytes() }
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, _, _ -> decoder.setTargetSize(w, h) }
        }.getOrNull()
        setImageDrawable(ribbon)
        (ribbon as? AnimatedImageDrawable)?.apply {
            repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            start()
        }
    }
}
