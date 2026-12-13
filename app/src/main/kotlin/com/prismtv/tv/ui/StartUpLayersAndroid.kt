package com.prismtv.tv.ui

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
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                val ribbon = runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.resources, R.raw.boot_ribbon)) }.getOrNull()
                setImageDrawable(ribbon)
                (ribbon as? AnimatedImageDrawable)?.apply {
                    repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    start()
                }
            }
        },
        modifier = modifier,
        onRelease = { view -> (view.drawable as? AnimatedImageDrawable)?.stop() },
    )
}
