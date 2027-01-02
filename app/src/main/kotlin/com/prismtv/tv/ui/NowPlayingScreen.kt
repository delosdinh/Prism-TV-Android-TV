package com.prismtv.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.music.Lrc
import com.prismtv.core.music.MusicHub
import com.prismtv.core.music.MusicQueue
import com.prismtv.core.music.MusicWords
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.design.theme.Inter
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.music.NowPlayingModel
import com.prismtv.tv.music.NowPlayingModel.Focus
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

// The skin's prismtv-nowplaying.xml (tools/gen_music.py), 1080p px halved into dp.
private val X0 = 440.dp
private val W = 445.dp
private val INK = Color(0xFF111111)
private val DIM_ON_WHITE = Color(0xFF55585F)
private val LYRIC_ROW = 75.dp
private val LYRIC_SIZE = 27.sp

/** Lines with a translation under them stand further apart (the skin's TR_ROW, 0.99.141), the translation its pt_body. */
private val SAID_ROW = 116.dp
private val SAID_SIZE = 14.5.sp
private const val SAID_SUNG = 0.784f
private const val SAID_DIM = 0.25f

/** A lyric line not being sung, and the words of the sung line still to come. */
private const val UNSUNG = 0.32f

/** The soft front of the light moving through a sung line. */
private val SUNG_EDGE = 28.dp
private val PLAIN_LINE = 20.dp

/** Now Playing: the cover, the song, the progress, the transport; Lyrics or Up Next in the middle when chosen. */
@Composable
fun NowPlayingScreen(model: NowPlayingModel) {
    val player = model.player
    val t = player.now
    val cover = rememberPicture(t?.art?.takeIf { it.isNotEmpty() }, 640)
    val mode = model.mode
    // the time follows the player twice a second; the lyrics every frame, so a line lights as it is sung (read only
    // where they are drawn: the page itself is not drawn again for it)
    val pos = remember { mutableLongStateOf(0L) }
    LaunchedEffect(t?.key) { model.follow() }
    val lyricsShown = mode == "lyrics"
    LaunchedEffect(t?.key, lyricsShown) {
        while (true) {
            if (lyricsShown) withFrameMillis { pos.longValue = player.positionMs }
            else {
                pos.longValue = player.positionMs
                delay(500)
            }
        }
    }
    val f = model.focus
    Box(Modifier.fillMaxSize()) {
        CoverColour(cover)
        CoverPicture(cover, 75.dp, 100.dp, 320.dp)
        PText(t?.title.orEmpty(), 23.sp, FontWeight.Bold, Color.White, Modifier.offset(X0, 100.dp).width(390.dp), raw = true)
        PText(t?.let { it.artist.ifEmpty { it.album } }.orEmpty(), 15.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f), Modifier.offset(X0, 131.dp).width(390.dp), raw = true)
        MusicRound(Icons.Rounded.MoreHoriz, f == Focus.MORE, 38.dp, Modifier.offset(X0 + W - 38.dp, 103.dp))
        // the song's music video, when it has one (gen_music: NP_VIDEO, icon_trailer, left of more)
        if (model.video != null) MusicRound(Icons.Rounded.Movie, f == Focus.VIDEO, 38.dp, Modifier.offset(X0 + W - 88.dp, 103.dp))

        when (mode) {
            "" -> {
                Progress(pos.longValue, player.durationMs, player.loading)
                val via = t?.via?.takeIf { it.isNotEmpty() } ?: t?.src?.takeIf { it != "catalog" && it != "library" }?.let { MusicHub.NAMES[it] }.orEmpty()
                Tags(via, player.quality(), Modifier.offset(X0 + 100.dp, 231.dp), center = true, width = W - 200.dp)
                val cx = X0 + W / 2
                Transport(Icons.Rounded.SkipPrevious, f == Focus.PREV, cx - 115.dp, 28.dp)
                Transport(if (player.playing || player.loading) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, f == Focus.PLAY, cx, 32.dp)
                Transport(Icons.Rounded.SkipNext, f == Focus.NEXT, cx + 115.dp, 28.dp)
            }
            "lyrics" -> Lyrics(model, pos)
            "queue" -> Queue(model)
        }

        MusicRound(Icons.Rounded.Lyrics, f == Focus.LYRICS, 44.dp, Modifier.offset(X0, 476.dp), on = mode == "lyrics")
        // the skin's row: Lyrics, the screensaver, Stop (112 px apart), Up Next on the right
        MusicRound(Icons.Rounded.Tv, f == Focus.SAVER, 44.dp, Modifier.offset(X0 + 56.dp, 476.dp))
        MusicRound(Icons.Rounded.Stop, f == Focus.STOP, 44.dp, Modifier.offset(X0 + 112.dp, 476.dp))
        MusicRound(Icons.Rounded.FormatListBulleted, f == Focus.QUEUE, 44.dp, Modifier.offset(X0 + W - 44.dp, 476.dp), on = mode == "queue")
    }
}

/** The progress line and the time gone and left (Kodi's MusicPlayer.Time and -Player.TimeRemaining). */
@Composable
private fun Progress(pos: Long, length: Long, loading: Boolean) {
    val bar = RoundedCornerShape(50)
    val part = if (length > 0) (pos.toFloat() / length).coerceIn(0f, 1f) else 0f
    Box(Modifier.offset(X0, 220.dp).size(W, 5.dp).clip(bar).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(bar).background(Color.White.copy(alpha = 0.9f)))
    }
    val dim = Color.White.copy(alpha = 0.6f)
    val gone = if (loading) "" else MusicWords.length((pos / 1000).toInt()).ifEmpty { "0:00" }
    val left = if (loading || length <= 0) "" else "-" + MusicWords.length(((length - pos).coerceAtLeast(0) / 1000).toInt()).ifEmpty { "0:00" }
    PText(gone, 11.sp, FontWeight.Medium, dim, Modifier.offset(X0, 231.dp).width(150.dp))
    PText(left, 11.sp, FontWeight.Medium, dim, Modifier.offset(X0 + W - 150.dp, 231.dp).width(150.dp), align = TextAlign.End)
}

/** Back, play / pause, next: a white symbol; focused, on a bright disc with a dark symbol. */
@Composable
private fun Transport(icon: ImageVector, focused: Boolean, centre: Dp, glyph: Dp) {
    val grow by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "npTransport")
    val back by animateColorAsState(if (focused) Color.White.copy(alpha = 0.9f) else Color.Transparent, tween(120), label = "npTransportBack")
    Box(
        Modifier.offset(centre - 30.dp, 280.dp).size(60.dp).graphicsLayer { scaleX = grow; scaleY = grow }.clip(CircleShape).background(back),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(icon, if (focused) INK else Color.White, glyph)
    }
}

/**
 * Lyrics: the line being sung bright and second from the top, the rest dim; lyrics with no times as text, scrolled a
 * line at a time from the bar at their right.
 */
@Composable
private fun Lyrics(model: NowPlayingModel, pos: LongState) {
    val l = model.lyrics
    val lines = l?.lines.orEmpty()
    if (lines.isNotEmpty()) {
        // Settings › Music › Lyrics timing moves every line earlier (or later) by the same time
        val lead = model.lead
        fun sec() = pos.longValue / 1000.0 + lead
        // the page is drawn again only when the line changes; the light within a line follows in the drawing
        val now by remember(lines, lead) { derivedStateOf { Lrc.lineAt(lines, sec()).coerceAtLeast(0) } }
        val said = model.said
        val row = if (said.isEmpty()) LYRIC_ROW else SAID_ROW
        val scroll by animateDpAsState(-row * (now - 1), tween(450, easing = FastOutSlowInEasing), label = "npLyrics")
        Box(Modifier.offset(X0, 175.dp).size(W, 290.dp).clipToBounds()) {
            // Each line in its own key, and no return@ out of the loop: with one way out before anything was drawn and
            // another after the dots, Compose lost count of the lines once they had a translation under them, and the app
            // closed as the song moved on a line (both his boxes, 2 Jan 2027; tools/composecheck/render plays songs through)
            for (i in (now - 2).coerceAtLeast(0)..(now + 4).coerceAtMost(lines.size - 1)) key(i) {
                val line = lines[i]
                val at = Modifier.offset { IntOffset(0, (row * i + scroll).roundToPx()) }.width(W)
                if (line.words.isNotEmpty()) {
                    val under = said.getOrNull(i).orEmpty()
                    Column(at) {
                        if (i == now) SungLine(line.words, Modifier.width(W)) { Lrc.sung(lines, i, sec()).toFloat() }
                        else PText(line.words, LYRIC_SIZE, FontWeight.Bold, Color.White.copy(alpha = UNSUNG), Modifier.width(W), maxLines = 2, raw = true)
                        if (under.isNotEmpty()) {
                            PText(under, SAID_SIZE, FontWeight.Normal, Color.White.copy(alpha = if (i == now) SAID_SUNG else SAID_DIM), Modifier.width(W), maxLines = 2, raw = true)
                        }
                    }
                } else if (i == now) {
                    PauseDots(at) { pauseGone(lines, i, sec()) }
                }
            }
        }
        return
    }
    val words = model.plainLines
    val total = words.size
    Box(Modifier.offset(X0, 180.dp).size(W - 20.dp, 280.dp).clipToBounds()) {
        Column(Modifier.offset(y = -PLAIN_LINE * model.scroll).width(W - 20.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
            // the words in one piece while there is no translation, else each line and its translation, dimmer
            val parts = if (words.none { it.second }) listOf(words.joinToString("\n") { it.first } to false) else words
            parts.forEach { (text, said) ->
                PText(
                    text, 15.5.sp, if (said) FontWeight.Normal else FontWeight.Medium, Color.White.copy(alpha = if (said) 0.5f else 0.85f),
                    Modifier.width(W - 20.dp), maxLines = Int.MAX_VALUE, lineHeight = 20.sp, raw = model.ownWords,
                )
            }
        }
    }
    if (total > NowPlayingModel.PLAIN_LINES) {
        val on = model.focus == Focus.SCROLL
        val bar = RoundedCornerShape(50)
        Box(Modifier.offset(X0 + W - 4.dp, 180.dp).size(4.dp, 280.dp).clip(bar).background(Color.White.copy(alpha = 0.12f))) {
            val shown = NowPlayingModel.PLAIN_LINES.toFloat() / total
            val at = model.scroll.toFloat() / total
            Box(
                Modifier.offset(y = 280.dp * at).size(4.dp, 280.dp * shown).clip(bar)
                    .background(Color.White.copy(alpha = if (on) 1f else 0.4f)),
            )
        }
    }
}

/** How far through a pause (Apple's three dots) the song is, 0..1. */
private fun pauseGone(lines: List<com.prismtv.core.music.LyricLine>, i: Int, seconds: Double): Float {
    val from = lines[i].at
    val to = lines.getOrNull(i + 1)?.at ?: (from + Lrc.GAP)
    return if (to <= from) 1f else ((seconds - from) / (to - from)).toFloat().coerceIn(0f, 1f)
}

/**
 * The line being sung, as Apple Music shows it: dim as it waits, then bright from the left as it is sung, the
 * front a soft edge. The bright copy is laid over the dim one and kept only left of the front, line by line when
 * the words take two lines.
 */
@Composable
private fun SungLine(words: String, modifier: Modifier, sung: () -> Float) {
    val k = LocalLook.current.textSize.scale
    val style = TextStyle(fontFamily = Inter, fontSize = LYRIC_SIZE * k, fontWeight = FontWeight.Bold, color = Color.White)
    var layout by remember(words) { mutableStateOf<TextLayoutResult?>(null) }
    Box(modifier) {
        BasicText(words, style = style.copy(color = Color.White.copy(alpha = UNSUNG)), maxLines = 2, overflow = TextOverflow.Ellipsis)
        BasicText(
            words, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { layout = it },
            modifier = Modifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    val l = layout ?: return@drawWithContent
                    drawContent()
                    val lit = sung().coerceIn(0f, 1f) * words.length
                    val edge = SUNG_EDGE.toPx()
                    for (line in 0 until l.lineCount) {
                        val start = l.getLineStart(line)
                        val end = l.getLineEnd(line)
                        val left = l.getLineLeft(line)
                        val right = l.getLineRight(line)
                        val x = when {
                            lit >= end -> right + edge
                            lit <= start -> left - edge
                            else -> {
                                val c = lit.toInt()
                                val x0 = l.getHorizontalPosition(c, true)
                                val x1 = if (c + 1 < end) l.getHorizontalPosition(c + 1, true) else right
                                x0 + (x1 - x0) * (lit - c)
                            }
                        }
                        val top = l.getLineTop(line)
                        drawRect(
                            Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = x - edge / 2, endX = x + edge / 2),
                            topLeft = Offset(0f, top), size = Size(size.width, l.getLineBottom(line) - top), blendMode = BlendMode.DstIn,
                        )
                    }
                },
        )
    }
}

/** Apple Music's three dots in a pause: each brightens and swells in turn as the pause goes by. */
@Composable
private fun PauseDots(modifier: Modifier, gone: () -> Float) {
    Canvas(modifier.size(60.dp, 34.dp)) {
        val r = 5.dp.toPx()
        val g = gone()
        for (d in 0 until 3) {
            val part = ((g * 3f) - d).coerceIn(0f, 1f)
            val grow = 1f + 0.25f * part
            drawCircle(Color.White.copy(alpha = UNSUNG + (1f - UNSUNG) * part), r * grow, Offset(r + d * 20.dp.toPx(), size.height / 2))
        }
    }
}

/** Up Next: shuffle, repeat, autoplay, then the songs that come next. */
@Composable
private fun Queue(model: NowPlayingModel) {
    val player = model.player
    @Suppress("UNUSED_VARIABLE") val changes = player.changes
    val q = player.queue
    Toggle(Icons.Rounded.Shuffle, q.shuffled, model.focus == Focus.SHUFFLE, 0)
    Toggle(if (q.repeat == MusicQueue.Repeat.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, q.repeat != MusicQueue.Repeat.OFF, model.focus == Focus.REPEAT, 1)
    Toggle(Icons.Rounded.AllInclusive, model.autoOn, model.focus == Focus.AUTO, 2)
    val songs = q.upNext
    PText(if (songs.isEmpty()) "Nothing up next" else "Up Next", 15.sp, FontWeight.SemiBold, Color.White, Modifier.offset(X0, 233.dp))
    val lit = model.focus == Focus.LIST
    val scroll by animateDpAsState(-50.dp * model.listFirst, tween(200, easing = FastOutSlowInEasing), label = "npQueue")
    // (the Kodi skin's 0.99.140; Trung, 29 Dec 2026: "Focus of up next looks odd") the song in focus: a white rounded
    // box the same distance round the square cover on every side (it was a pill from 7 dp left of the cover); the list
    // starts that far left of the covers
    Box(Modifier.offset(X0 - UP_INSET, 260.dp).size(W + UP_INSET * 2, 200.dp).clipToBounds()) {
        songs.forEachIndexed { i, s ->
            if (i < model.listFirst - 1 || i > model.listFirst + NowPlayingModel.LIST_SHOWN) return@forEachIndexed
            val on = lit && model.listAt == i
            Box(Modifier.offset { IntOffset(0, (50.dp * i + scroll).roundToPx()) }.size(W + UP_INSET * 2, 50.dp)) {
                if (on) Box(Modifier.offset(0.dp, 3.dp - UP_INSET).size(W + UP_INSET * 2, 44.dp + UP_INSET * 2).clip(RoundedCornerShape(UP_CORNER)).background(Color.White))
                val art = rememberPicture(s.art.takeIf { it.isNotEmpty() }, 120)
                Box(Modifier.offset(UP_INSET, 3.dp).size(44.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF262A35))) {
                    if (art != null) Canvas(Modifier.fillMaxSize()) { drawCover(art, this.size) }
                }
                PText(s.title, 15.5.sp, FontWeight.Medium, if (on) INK else Color.White.copy(alpha = 0.95f), Modifier.offset(56.dp + UP_INSET, 5.dp).width(370.dp), raw = true)
                PText(s.artist, 13.5.sp, FontWeight.Normal, if (on) DIM_ON_WHITE else Color.White.copy(alpha = 0.6f), Modifier.offset(56.dp + UP_INSET, 27.dp).width(370.dp), raw = true)
            }
        }
    }
}

/** A toggle pill: bright with a dark symbol when on (or focused), faint with a white symbol when off. */
@Composable
private fun Toggle(icon: ImageVector, on: Boolean, focused: Boolean, i: Int) {
    val grow by animateFloatAsState(if (focused) 1.05f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "npToggle")
    val back = when {
        focused -> Color.White
        on -> Color.White.copy(alpha = 0.9f)
        else -> Color.White.copy(alpha = 0.15f)
    }
    Box(
        Modifier.offset(X0 + 150.dp * i, 176.dp).size(140.dp, 42.dp).graphicsLayer { scaleX = grow; scaleY = grow }
            .clip(RoundedCornerShape(50)).background(back),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(icon, if (on || focused) INK else Color.White, 20.dp)
    }
}
