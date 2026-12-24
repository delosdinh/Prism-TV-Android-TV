package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.prismtv.core.play.Chapters
import com.prismtv.design.components.GlassButton
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.glassFocus
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.LocalBackdrop
import com.prismtv.design.glass.glass
import com.prismtv.design.theme.LocalLook
import com.prismtv.design.theme.LocalPalette
import com.prismtv.tv.player.PlayerButton
import com.prismtv.tv.player.TrackMenu
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.design.components.PText
import com.prismtv.tv.pictures.rememberPicture
import androidx.compose.ui.graphics.ImageBitmap
import com.prismtv.tv.player.PlayerModel
import kotlinx.coroutines.delay
import com.prismtv.tv.sources.PlayItem
import com.prismtv.core.weather.WeatherWords
import com.prismtv.core.weather.Weather
import com.prismtv.core.looks.GlassLook
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn

/**
 * The player: the video full screen (the box's own surface, under the app's drawing), and over it the Kodi skin's
 * floating controls (gen_player.seek_floating, 1080p px / 2 = dp): a dark fall-off at the foot, the title's logo
 * (or its name), the episode's or film's line, a thin bar with what is loaded and what has played, and the times.
 * They show for a few seconds after a key (Settings › Playback › Hide controls after), and stay while paused. Up or
 * Down opens the skin's row of round buttons over the bar (gen_player.osd_floating): the transport in the middle,
 * Stop, Subtitles, Audio, Stream info and Streams on the right, what the focused one does written above it.
 */
@Composable
fun PlayerScreen(model: PlayerModel, weather: Weather? = null, fahrenheit: Boolean = false) {
    val env = LocalEnv.current
    val item = model.item
    LaunchedEffect(item) {
        while (model.item != null) {
            model.tick()
            delay(500)
        }
    }
    var wake by remember { mutableIntStateOf(0) }
    LaunchedEffect(model.controlsUntil) {
        val wait = model.controlsUntil - System.currentTimeMillis()
        if (wait > 0) delay(wait + 30)
        wake++
    }
    val shown = remember(wake, model.controlsUntil, model.playing) { model.controls }
    // the last item shown, so the loading page can fade out over the video after the player lets go of it
    var lastItem by remember { mutableStateOf(item) }
    if (item != null) lastItem = item
    // True black bars: the page under the player cleared rather than painted black, so where the video's surface isn't
    // (the bars) the app's window is empty and the screen's own black shows (Nuvio's; HDR keeps a true black)
    val bars = if (model.trueBlack && !model.sample) {
        Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) }
    } else {
        Modifier.fillMaxSize().background(Color.Black)
    }
    Box(bars) {
        if (model.sample) {
            // debug builds' made-up player: the test picture where the video would be
            env.backdrops.lastOrNull()?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        } else {
            env.video(Modifier.fillMaxSize())
        }
        // the panels' glass over the video: small copies of the picture while the controls or a panel are up
        val videoGlass = rememberVideoGlass()
        val panelOpen = model.menu != null || model.info != null || model.sourcePanel != null || model.episodesBar?.open == true
        VideoGlassSource(videoGlass, active = shown || panelOpen, sample = if (model.sample) env.backdrops.lastOrNull() else null, item = item, still = model.paused)
        val loading = model.status.isNotEmpty()
        if (model.buffering && !loading) Spinner(Modifier.align(Alignment.Center))
        // paused: the picture dimmed, the title, its synopsis and when it ends (gen_player.seek_bar), under the controls.
        // It fades in with the controls, as one (Trung, 24 Dec 2026, on the AM9 Pro: "at pause the blur glass shows up
        // first then the darkening then the pause info overlay"; the skin's 0.7 s wait before it is dropped), and the
        // title's logo is fetched as the video starts, so it is there at the first pause instead of coming in late
        val pausedLogo = rememberPicture(item?.takeIf { !it.live }?.title?.logo?.takeIf { it.isNotEmpty() }, 640)
        AnimatedVisibility(model.paused && item != null, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
            var lastPaused by remember { mutableStateOf(item) }
            if (item != null) lastPaused = item
            lastPaused?.let { PausedScreen(model, it, weather, fahrenheit, pausedLogo.takeIf { _ -> it === item }) }
        }
        val panel = model.panel
        // (the sources panel takes the controls' place: they went on under it, through it)
        val clear = model.sourcePanel == null
        AnimatedVisibility(shown && clear && item != null && !loading && !panel, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) {
            if (item != null) Controls(model)
        }
        AnimatedVisibility(shown && clear && model.buttonsOpen && !loading && !panel, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            Buttons(model)
        }
        // Settings › Playback › Player controls › Glass panel (the skin's 0.99.107 layout)
        AnimatedVisibility(shown && clear && item != null && !loading && panel, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
            if (item != null) GlassPanel(model)
        }
        // the pop-ups from the controls stand above them: over the glass panel's top, or the floating row's
        // (his word, 14 Dec 2026: "make sure it sits above the glass"; Audio's and Subtitles' list ran 19 dp into the panel)
        val foot = if (panel) P_TOP - 14.dp else ROW_Y - 4.dp
        // the panels opened from the controls stand on the long-press menu's glass over the video's copy (his ask, 16
        // Dec 2026), or on Kodi's flat fill where the box gives no copy
        val onGlass = videoGlass.shows
        CompositionLocalProvider(LocalBackdrop provides videoGlass.backdrop) {
            model.menu?.let { TrackList(it, foot, onGlass) }
            model.info?.let { StreamInfo(it, foot, onGlass) }
        }
        // Streams: the sources panel slides in from the right, over the film playing on (the next-episode card's way)
        var lastPanel by remember { mutableStateOf(model.sourcePanel) }
        model.sourcePanel?.let { lastPanel = it }
        AnimatedVisibility(
            model.sourcePanel != null && !loading,
            enter = slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(240)) { it } + fadeOut(tween(240)),
        ) {
            CompositionLocalProvider(LocalBackdrop provides videoGlass.backdrop) { lastPanel?.let { SourcePanel(model, it, onGlass) } }
        }
        // Episodes and Chapters: the show's seasons side bar over the video (the show page's own), on the menu's glass
        // as on the show's page when the video's copy is there
        CompositionLocalProvider(LocalBackdrop provides videoGlass.backdrop) {
            model.episodesBar?.let { SeasonsBarView(it, menuGlass = onGlass, follow = true, fill = if (model.overHdr) FILM_FILL_HDR else FILM_FILL) }
        }
        // Skip Intro / Recap / Credits (prismtv-skip.xml: a white pill, 240 x 60 px at 1600, 936)
        var lastSkip by remember { mutableStateOf(model.skip) }
        model.skip?.let { lastSkip = it }
        AnimatedVisibility(model.skip != null, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .offset(x = 800.dp, y = 468.dp)
                        .size(120.dp, 30.dp)
                        .shadow(8.dp, RoundedCornerShape(50), clip = false)
                        .background(Color.White.copy(alpha = 0.95f), RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center,
                ) {
                    PText(lastSkip?.label.orEmpty(), 14.sp, FontWeight.SemiBold, Color(0xFF101014))
                }
            }
        }
        // the next-episode card slides in from the right (the add-on's prismtv-upnext.xml)
        var lastCard by remember { mutableStateOf(model.upNext) }
        model.upNext?.let { lastCard = it }
        AnimatedVisibility(
            model.upNext != null,
            enter = slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(240)) { it } + fadeOut(tween(240)),
        ) {
            lastCard?.let { UpNextPanel(it, model) }
        }
        // the skin's loading page while the sources are found and the chosen one starts; it fades as the video shows
        AnimatedVisibility(loading, enter = fadeIn(tween(300)), exit = fadeOut(tween(400))) {
            lastItem?.let { LoadingPage(it, model.status.ifEmpty { "Starting…" }) }
        }
    }
}

@Composable
private fun Controls(model: PlayerModel) {
    val item = model.item ?: return
    Box(Modifier.fillMaxSize()) {
        // the dark fall-off (scrim_bottom.png at 0, 620 px, 1920 x 460)
        Box(Modifier.offset(y = 310.dp).fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.8f)))))
        // the title, its line and what is playing step aside while paused: the paused screen has them (the skin's
        // group is !Player.Paused, fading over 200 ms)
        AnimatedVisibility(!model.paused, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize()) {
                val logo = rememberPicture(item.title.logo.takeIf { it.isNotEmpty() }, 600)
                if (logo != null) {
                    Canvas(Modifier.offset(x = 48.dp, y = 345.dp).size(230.dp, 56.dp)) { drawLogo(logo, size) }
                } else {
                    PText(item.heading, 23.sp, FontWeight.Bold, Color.White, Modifier.offset(x = 48.dp, y = 367.dp).width(550.dp), shadow = true)
                }
                PText(item.line, 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.offset(x = 48.dp, y = 426.dp).width(320.dp), shadow = true)
                // what is playing (resolution, codec, HDR, sound) on the right while the row of buttons is closed: its
                // right half sits where the row's right-hand buttons come (CI's picture, 9 Dec 2026)
                if (model.about.isNotEmpty() && !model.buttonsOpen) {
                    PText(model.about, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.7f), Modifier.offset(x = 432.dp, y = 427.dp).width(480.dp), align = TextAlign.End, shadow = true)
                }
            }
        }
        val d = model.durationMs.coerceAtLeast(1)
        val played = (model.positionMs.toFloat() / d).coerceIn(0f, 1f)
        val loaded = (model.bufferedMs.toFloat() / d).coerceIn(0f, 1f)
        Canvas(Modifier.offset(x = 48.dp, y = 474.dp).size(864.dp, 4.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(alpha = 0.25f), cornerRadius = r)
            if (model.durationMs > 0) {
                drawRoundRect(Color.White.copy(alpha = 0.25f), size = Size(size.width * loaded, size.height), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * played, size.height), cornerRadius = r)
                chapterMarks(model.chapters, model.durationMs)
                // the bar in focus (the buttons' Down): the skin's nub at the place
                if (model.buttonsOpen && model.onBar) drawCircle(Color.White, 9.dp.toPx(), Offset(size.width * played, size.height / 2))
            }
        }
        PText(PlayerModel.time(model.positionMs), 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), Modifier.offset(x = 48.dp, y = 483.dp).width(250.dp), shadow = true)
        if (model.durationMs > 0) {
            PText(
                "-" + PlayerModel.time(model.durationMs - model.positionMs), 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f),
                Modifier.offset(x = 662.dp, y = 483.dp).width(250.dp), align = TextAlign.End, shadow = true,
            )
        }
    }
}

/**
 * The glass panel (gen_player.seek_panel and osd_panel, on Kodi's 1920 x 1080; halved here): one glass panel across
 * the bottom (56, 788, 1808 x 244, corners 64) in the player buttons' glass, pale with dark ink in Light; the title
 * line with its tags, the bar 24 px below it, the times under the bar, and the row of buttons 20 px off the panel's
 * foot with Play / Pause, a size up, in the exact middle. The title's logo sits over the panel's top-left corner. With
 * the bar alone (the row closed) the panel is 154 high on the same foot, its contents slid down. The time and when
 * the title ends sit top right.
 */
@Composable
private fun GlassPanel(model: PlayerModel) {
    val item = model.item ?: return
    val env = LocalEnv.current
    val ink = glassText()
    val soft = ink.copy(alpha = 0.72f)
    val open = model.buttonsOpen
    val drop by animateDpAsState(if (open) 0.dp else P_DROP, tween(240, easing = FastOutSlowInEasing), label = "panel")
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.offset(y = 310.dp).fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.7f)))))
        // the time, and when the title ends (the skin's clock pill, with the controls up: osd_panel), "Ends at" in the
        // soft ink after the time (0.99.120, his "the ends at should be a bit lighter"); paused with the controls down
        // the paused screen's capsule has the time and the weather instead
        if (open) {
            val left = (model.durationMs - model.positionMs).coerceAtLeast(0)
            val ends = if (model.durationMs > 0 && !model.live) "Ends at " + env.timeAt(System.currentTimeMillis() + left) else ""
            Box(Modifier.fillMaxWidth().padding(top = 28.dp, end = 28.dp), contentAlignment = Alignment.TopEnd) {
                Row(Modifier.height(30.dp).glass(RoundedCornerShape(50)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    PText(env.clock(), 13.sp, FontWeight.SemiBold, ink)
                    if (ends.isNotEmpty()) PText(ends, 13.sp, FontWeight.SemiBold, glassSoftText(), Modifier.padding(start = 7.dp))
                }
            }
        }
        // the glass: full with the row open, short for the bar alone (the same foot)
        Box(
            Modifier
                .offset { IntOffset(28.dp.roundToPx(), (P_TOP + drop).roundToPx()) }
                .size(904.dp, P_H - drop)
                .glass(RoundedCornerShape(32.dp)),
        )
        Box(Modifier.offset { IntOffset(0, drop.roundToPx()) }.fillMaxSize()) {
            val logo = rememberPicture(item.title.logo.takeIf { it.isNotEmpty() }, 600)
            if (logo != null && model.playing) {
                Canvas(Modifier.offset(x = 56.dp, y = P_TOP - 8.dp - 60.dp).size(260.dp, 60.dp)) { drawLogo(logo, size) }
            }
            Row(Modifier.offset(x = 56.dp, y = 404.dp).width(560.dp).height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                if (logo == null) {
                    PText(item.heading, 17.sp, FontWeight.Bold, ink, Modifier.widthIn(max = 380.dp), maxLines = 1)
                    Spacer(Modifier.width(9.dp))
                }
                PText(item.line, 13.sp, FontWeight.Medium, soft, maxLines = 1)
            }
            Row(Modifier.offset(x = 344.dp, y = 406.dp).width(560.dp), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End)) {
                model.chips.forEach { c ->
                    Box(Modifier.height(18.dp).border(1.dp, ink, RoundedCornerShape(50)).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                        PText(c, 10.sp, FontWeight.Bold, ink, maxLines = 1)
                    }
                }
            }
            val d = model.durationMs.coerceAtLeast(1)
            val played = (model.positionMs.toFloat() / d).coerceIn(0f, 1f)
            val loaded = (model.bufferedMs.toFloat() / d).coerceIn(0f, 1f)
            Canvas(Modifier.offset(x = 56.dp, y = 438.dp).size(848.dp, 4.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(ink.copy(alpha = 0.22f), cornerRadius = r)
                if (model.durationMs > 0) {
                    drawRoundRect(ink.copy(alpha = 0.22f), size = Size(size.width * loaded, size.height), cornerRadius = r)
                    drawRoundRect(ink, size = Size(size.width * played, size.height), cornerRadius = r)
                    chapterMarks(model.chapters, model.durationMs)
                    if (open && model.onBar) drawCircle(ink, 9.dp.toPx(), Offset(size.width * played, size.height / 2))
                }
            }
            PText(PlayerModel.time(model.positionMs), 11.sp, FontWeight.Medium, ink, Modifier.offset(x = 56.dp, y = 443.dp).width(250.dp))
            if (model.durationMs > 0) {
                PText("-" + PlayerModel.time(model.durationMs - model.positionMs), 11.sp, FontWeight.Medium, ink, Modifier.offset(x = 654.dp, y = 443.dp).width(250.dp), align = TextAlign.End)
            }
            val centre = if (open) model.hint else if (!model.playing) "Paused" else ""
            if (centre.isNotEmpty()) {
                PText(centre, 12.sp, FontWeight.Medium, soft, Modifier.offset(x = 330.dp, y = 443.dp).width(300.dp), align = TextAlign.Center)
            }
        }
        if (open) {
            val list = model.buttons
            val focus = if (model.onBar) -1 else model.buttonAt
            val play = list.indexOf(PlayerButton.PLAY)
            Row(Modifier.offset(x = 56.dp, y = 468.dp).width(391.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                list.withIndex().filter { it.index < play }.forEach { (i, b) -> RoundButton(iconOf(b, model.playing), i == focus, tint = tintOf(b, model)) }
            }
            Box(Modifier.offset(x = 459.dp, y = 464.dp)) {
                RoundButton(iconOf(PlayerButton.PLAY, model.playing), play == focus, size = 42.dp, glyph = 21.dp)
            }
            Row(Modifier.offset(x = 513.dp, y = 468.dp).width(391.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                list.withIndex().filter { it.index > play }.forEach { (i, b) -> RoundButton(iconOf(b, model.playing), i == focus, tint = tintOf(b, model)) }
            }
        }
    }
}

private val P_TOP = 394.dp
private val P_H = 122.dp
private val P_DROP = 45.dp

/** The row of round buttons (the skin's 201 and 202: 68 px buttons at 834 px, the hint 44 px above). */
@Composable
private fun Buttons(model: PlayerModel) {
    val list = model.buttons
    val focus = if (model.onBar) -1 else model.buttonAt
    Box(Modifier.fillMaxSize()) {
        val transport = list.withIndex().filter { it.value.transport }
        val right = list.withIndex().filter { !it.value.transport }
        Row(Modifier.offset(x = 280.dp, y = ROW_Y).width(400.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            transport.forEach { (i, b) -> RoundButton(iconOf(b, model.playing), i == focus, tint = tintOf(b, model)) }
        }
        Row(Modifier.offset(x = 612.dp, y = ROW_Y).width(300.dp), horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.End)) {
            right.forEach { (i, b) -> RoundButton(iconOf(b, model.playing), i == focus, tint = tintOf(b, model)) }
        }
        val hint = model.hint
        if (hint.isNotEmpty()) {
            val onRight = !model.onBar && list.getOrNull(model.buttonAt)?.transport == false
            if (onRight) {
                PText(hint, 13.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.offset(x = 562.dp, y = ROW_Y - 22.dp).width(350.dp), align = TextAlign.End, shadow = true)
            } else {
                PText(hint, 13.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f), Modifier.offset(x = 330.dp, y = ROW_Y - 22.dp).width(300.dp), align = TextAlign.Center, shadow = true)
            }
        }
    }
}

private val ROW_Y = 417.dp

private fun iconOf(b: PlayerButton, playing: Boolean): ImageVector = when (b) {
    PlayerButton.START_OVER -> Icons.Rounded.SkipPrevious
    PlayerButton.BACK10 -> Icons.Rounded.Replay10
    PlayerButton.PLAY -> if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    PlayerButton.FWD10 -> Icons.Rounded.Forward10
    PlayerButton.SKIP -> Icons.Rounded.SkipNext
    PlayerButton.STOP -> Icons.Rounded.Stop
    PlayerButton.SUBTITLES -> Icons.Rounded.Subtitles
    PlayerButton.AUDIO -> Icons.Rounded.Audiotrack
    PlayerButton.INFO -> Icons.Rounded.Info
    PlayerButton.STREAMS -> Icons.Rounded.Layers
    // the skin's icon_list (0.99.116)
    PlayerButton.EPISODES -> Icons.AutoMirrored.Rounded.FormatListBulleted
    PlayerButton.PARTY -> Icons.Rounded.Groups
}

/** One round button: glass at rest with its glyph; focused, the bright circle with a blue glyph, a little larger. */
@Composable
private fun RoundButton(icon: ImageVector, focused: Boolean, size: Dp = 34.dp, glyph: Dp = 18.dp, tint: Color? = null) {
    val f = glassFocus(LocalLook.current.glassLook)
    val grow by animateFloatAsState(if (focused) 1.08f else 1f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "osd")
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .then(if (focused) Modifier.shadow(8.dp, CircleShape, clip = false) else Modifier)
            .glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (focused) Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(f.top, f.bottom)), CircleShape))
        PIcon(icon, if (focused) LocalPalette.current.selection else tint ?: glassText(), glyph)
    }
}

/** Watch Party's symbol is blue while this box is in a party (the skin's PARTY_ON). */
private fun tintOf(b: PlayerButton, model: PlayerModel): Color? = if (b == PlayerButton.PARTY && model.inParty) PARTY_BLUE else null

private val PARTY_BLUE = Color(0xFF3088FF)

/** The Audio or Subtitles list: a glass panel over the right-hand buttons, the playing track ticked. */
@Composable
private fun TrackList(m: TrackMenu, foot: Dp, onGlass: Boolean) {
    // on the menu's glass: its words and its soft focus pill, as the long-press menu's rows
    val menu = if (onGlass) rememberMenuGlass(follow = true) else null
    val f = glassFocus(LocalLook.current.glassLook)
    val ink = menu?.ink ?: glassText(GlassRole.BAR)
    val focusFill = menu?.let { Brush.verticalGradient(listOf(it.focus, it.focus)) } ?: Brush.verticalGradient(listOf(f.top, f.bottom))
    val focusInk = if (menu != null) ink else f.text
    val shown = 8
    val first = (m.at - shown + 1).coerceAtLeast(0).coerceAtMost((m.tracks.size - shown).coerceAtLeast(0))
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                // its foot at [foot]: the heading's 32 dp, the rows' 30 each, the padding's 16
                .offset(x = 592.dp, y = foot - 48.dp - 30.dp * minOf(shown, m.tracks.size))
                .width(320.dp)
                .panelGlass(RoundedCornerShape(18.dp), menu)
                .padding(8.dp),
        ) {
            PText(m.title, 14.sp, FontWeight.Bold, ink, Modifier.padding(start = 10.dp, top = 4.dp, bottom = 6.dp).height(22.dp))
            m.tracks.drop(first).take(shown).forEachIndexed { j, t ->
                val on = first + j == m.at
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .then(if (on) Modifier.background(focusFill, RoundedCornerShape(10.dp)) else Modifier)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(22.dp)) { if (t.chosen) PIcon(Icons.Rounded.Check, if (on) focusInk else ink, 16.dp) }
                    PText(t.name, 13.sp, FontWeight.Medium, if (on) focusInk else ink, maxLines = 1)
                }
            }
        }
    }
}

/**
 * The Streams button's panel (Trung, 13 Dec 2026: "a floating thing from the right", showing "which source is
 * playing"): a Frosted glass panel 472 x 508 dp, 16 dp in from the right, top and foot, 28 dp corners; "Sources" and
 * how many, then the source list's own rows (the one playing tagged PLAYING), seven in view, and All sources… last.
 */
@Composable
private fun SourcePanel(model: PlayerModel, at: Int, onGlass: Boolean) {
    // on the menu's glass over the video's copy the words take the menu's row colours (as the side bar's); else the
    // source list's own colours on the palette's panel, filled as Kodi fills a pop-up over a film
    val menu = if (onGlass) rememberMenuGlass(follow = true) else null
    val page = LocalPalette.current
    val p = if (menu != null) page.copy(text = menu.text, textSecondary = menu.text2) else page
    CompositionLocalProvider(LocalPalette provides p) { SourcePanelBody(model, at, menu) }
}

@Composable
private fun SourcePanelBody(model: PlayerModel, at: Int, menu: MenuGlassLook?) {
    val p = LocalPalette.current
    val ink = p.text
    val f = glassFocus(LocalLook.current.glassLook)
    val rows = model.sourceRows
    val count = rows.size + 1
    val first = (at - PANEL_ROWS + 1).coerceAtLeast(0).coerceAtMost((count - PANEL_ROWS).coerceAtLeast(0))
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .offset(x = 472.dp, y = 16.dp)
                .size(472.dp, 508.dp)
                .then(
                    if (menu != null) {
                        Modifier.panelGlass(RoundedCornerShape(28.dp), menu)
                    } else {
                        Modifier
                            .glass(RoundedCornerShape(28.dp), role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                            .background(
                                Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)),
                                RoundedCornerShape(28.dp),
                                // Kodi's film fill: a pop-up over the video 95 % filled, 98 % over HDR
                                alpha = if (model.overHdr) FILM_FILL_HDR else FILM_FILL,
                            )
                    },
                ),
        ) {
            PText("Sources", 19.sp, FontWeight.SemiBold, ink, Modifier.offset(x = 20.dp, y = 14.dp))
            PText(
                if (rows.size == 1) "1 source" else "${rows.size} sources", 12.sp, FontWeight.Medium, ink.copy(alpha = 0.65f),
                Modifier.offset(x = 20.dp, y = 40.dp),
            )
            (first until minOf(count, first + PANEL_ROWS)).forEachIndexed { j, i ->
                val y = (64 + 57 * j).dp
                val s = rows.getOrNull(i)
                if (s != null) {
                    SourceRow(s, focused = i == at, Modifier.offset(x = 16.dp, y = y), playing = i == model.playingAt)
                } else {
                    // All sources…: the whole list, with its tabs and filters
                    val on = i == at
                    Row(
                        Modifier
                            .offset(x = 16.dp, y = y + 5.dp)
                            .size(440.dp, 44.dp)
                            .then(if (on) Modifier.background(Brush.verticalGradient(listOf(f.top, f.bottom)), RoundedCornerShape(12.dp)) else Modifier)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PIcon(Icons.Rounded.Layers, if (on) f.text else ink, 18.dp)
                        Spacer(Modifier.width(10.dp))
                        PText("All sources…", 14.5.sp, FontWeight.Medium, if (on) f.text else ink)
                    }
                }
            }
        }
    }
}

private const val PANEL_ROWS = 7

/** Stream info: what plays and how (the skin's playerprocessinfo, in short), over the middle of the picture. */
@Composable
private fun StreamInfo(lines: List<Pair<String, String>>, foot: Dp, onGlass: Boolean) {
    val menu = if (onGlass) rememberMenuGlass(follow = true) else null
    val ink = menu?.ink ?: glassText(GlassRole.BAR)
    // in the middle of the screen above the controls
    Box(Modifier.fillMaxWidth().height(foot), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(560.dp)
                .panelGlass(RoundedCornerShape(22.dp), menu)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PText("Stream info", 17.sp, FontWeight.Bold, ink, Modifier.padding(bottom = 4.dp))
            lines.forEach { (name, value) ->
                Row {
                    PText(name, 13.sp, FontWeight.Medium, ink.copy(alpha = 0.65f), Modifier.width(130.dp))
                    PText(value, 13.sp, FontWeight.Medium, ink, maxLines = 2)
                }
            }
        }
    }
}

/**
 * The next-episode card (prismtv-upnext.xml, 1080p px / 2): a 270 x 200 glass panel at 650, 310 over the foot's
 * fall-off; the countdown, the episode's still, "S1 E2 · its name", Play Now and Keep Watching ("Not Now" once the
 * episode has ended under it, 0.99.122).
 */
@Composable
private fun UpNextPanel(card: com.prismtv.tv.player.UpNextCard, model: PlayerModel) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(card) {
        while (true) {
            delay(250)
            tick++
        }
    }
    val line = remember(tick, card) { model.upNextLine }
    val ink = glassText(GlassRole.BAR)
    val still = rememberPicture(card.next.still.ifEmpty { card.next.title.landscape }, 480)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.offset(y = 290.dp).fillMaxWidth().height(250.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))))
        Column(
            Modifier
                .offset(x = 650.dp, y = 310.dp)
                .size(270.dp, 200.dp)
                .glass(RoundedCornerShape(20.dp), role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                .padding(start = 15.dp, end = 15.dp, top = 11.dp),
        ) {
            PText(line, 13.sp, FontWeight.Medium, ink.copy(alpha = 0.8f), Modifier.height(17.dp))
            Box(
                Modifier.padding(top = 5.dp).size(240.dp, 98.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A2233)),
            ) {
                if (still != null) Canvas(Modifier.fillMaxSize()) { drawCover(still, size) }
            }
            val ep = card.next
            PText("S${ep.season} E${ep.episode}  ·  ${ep.episodeName}", 15.sp, FontWeight.SemiBold, ink, Modifier.padding(top = 4.dp).height(20.dp), maxLines = 1)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                GlassButton("Play Now", null, card.at == 0, Modifier.width(115.dp), height = 30.dp, textSize = 13.sp)
                GlassButton(card.keep, null, card.at == 1, Modifier.width(115.dp), height = 30.dp, textSize = 13.sp)
            }
        }
    }
}

/**
 * A panel's glass over the video: the long-press menu's ([menu]: the video's copy blurred, dimmed and tinted in the
 * Menu colour, a flat Frosted base under it, no lens) or, with no copy, the Frosted glass tinted only.
 */
private fun Modifier.panelGlass(shape: androidx.compose.ui.graphics.Shape, menu: MenuGlassLook?): Modifier =
    if (menu != null) {
        this.then(menu.place).glass(shape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true, tint = menu.tint, veil = menu.veil)
    } else {
        this.glass(shape, role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
    }

/** Loading: a ring turning once a second. */
@Composable
private fun Spinner(modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "spinTurn")
    Canvas(modifier.size(36.dp)) {
        val w = 3.dp.toPx()
        drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w))
        drawArc(Color.White, turn, 90f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/**
 * The chapters' marks on the bar (the skin's ranges control on Player.Chapters: its right texture, white.png 8 px at
 * 99000000, centred on each chapter's start but the first): a square of 60 % black as tall as the bar.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.chapterMarks(chapters: List<Long>, durationMs: Long) {
    val w = 4.dp.toPx()
    for (f in Chapters.marks(chapters, durationMs)) {
        drawRect(Color.Black.copy(alpha = 0.6f), topLeft = Offset(size.width * f - w / 2, 0f), size = Size(w, size.height))
    }
}

/** The skin's DSGInkSoft: the soft words on glass (dark at 60 % on Light's pale glass, else white at 70 %). */
@Composable
private fun glassSoftText(): Color = if (LocalLook.current.glassLook == GlassLook.LIGHT) Color(0x99161923) else Color(0xB3FFFFFF)

/** The left shade (the skin's scrim_left.png, 1200 px wide: black 92 % at the edge, 53 % at 56 %, none at its end). */
private val PausedScrim = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.92f), 0.5625f to Color.Black.copy(alpha = 0.53f), 0.98f to Color.Transparent,
    endX = 1200f,
)

/**
 * The paused screen (gen_player.seek_bar, both layouts; 1080p px / 2): the picture dimmed by half and shaded from the
 * left, the title's logo (or its name), then "S1 E3 · The episode", the year, genres and length, the synopsis, and
 * (0.99.120, his "I kinda like the ends at time where it was below the synopsis when paused") "Ends at" on a glass
 * pill under it in the soft ink; on the glass panel not while its controls are up (their capsule has it). The glass
 * panel's capsule top right then holds the time and the weather (0.99.120: "the actual clock on the top right capsule
 * should just show you the current time and weather"), or the time alone with no weather.
 */
@Composable
private fun PausedScreen(model: PlayerModel, item: PlayItem, weather: Weather?, fahrenheit: Boolean, early: ImageBitmap?) {
    val env = LocalEnv.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0x80 / 255f)))
        Box(Modifier.size(600.dp, 540.dp).drawBehind { drawRect(PausedScrim, size = Size(size.width, size.height)) })
        val logo = early ?: rememberPicture(item.title.logo.takeIf { it.isNotEmpty() && !item.live }, 640)
        if (logo != null) {
            Canvas(Modifier.offset(x = 48.dp, y = 125.dp).size(320.dp, 90.dp)) { drawLogo(logo, size) }
        } else {
            Box(Modifier.offset(x = 48.dp, y = 135.dp).size(500.dp, 80.dp), contentAlignment = Alignment.BottomStart) {
                PText(item.heading, 48.sp, FontWeight.Bold, Color.White, shadow = true)
            }
        }
        Column(Modifier.offset(x = 48.dp, y = 228.dp).width(460.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (item.isEpisode) {
                PText(item.line, 15.5.sp, FontWeight.SemiBold, Color.White, Modifier.height(20.dp))
            }
            val length = if (model.durationMs > 0 && !model.live) PlayerModel.kodiLength(model.durationMs) else ""
            val meta = listOf(item.title.year?.toString().orEmpty(), item.title.genres.joinToString(" / "), length)
                .filter { it.isNotEmpty() }.joinToString("  ·  ")
            if (meta.isNotEmpty()) PText(meta, 11.sp, FontWeight.Medium, Color(0xB3FFFFFF), Modifier.height(16.dp))
            if (item.plot.isNotEmpty()) {
                PText(item.plot, 11.5.sp, FontWeight.Normal, Color(0xE6FFFFFF), Modifier.width(440.dp).heightIn(min = 15.dp, max = 102.dp), maxLines = 6, lineHeight = 16.5.sp)
            }
            AnimatedVisibility(model.durationMs > 0 && !model.live && (!model.panel || !model.buttonsOpen), enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                val left = (model.durationMs - model.positionMs).coerceAtLeast(0)
                Box(Modifier.padding(top = 2.dp, bottom = 2.dp).size(135.dp, 25.dp).glass(RoundedCornerShape(12.5.dp)), contentAlignment = Alignment.Center) {
                    PText("Ends at " + env.timeAt(System.currentTimeMillis() + left), 13.5.sp, FontWeight.SemiBold, glassSoftText())
                }
            }
        }
        // the glass panel's capsule, paused with its controls down: the time and the weather (gen_player.weather_pill)
        AnimatedVisibility(model.panel && !model.buttonsOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            var time by remember { mutableStateOf(env.clock()) }
            LaunchedEffect(Unit) {
                while (true) {
                    time = env.clock()
                    delay(5_000)
                }
            }
            val ink = glassText()
            Box(Modifier.fillMaxWidth().padding(top = 28.dp, end = 28.dp), contentAlignment = Alignment.TopEnd) {
                Row(Modifier.height(30.dp).glass(RoundedCornerShape(50)).padding(start = 13.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    PText(time, 13.5.sp, FontWeight.Medium, ink)
                    if (weather != null) {
                        Spacer(Modifier.width(6.dp))
                        WeatherGlyph(weather.kind, weather.isDay, 18.dp, ink)
                        PText(WeatherWords.degrees(weather.tempC, fahrenheit), 13.5.sp, FontWeight.Medium, ink, Modifier.padding(start = 3.dp).widthIn(min = 28.dp), align = TextAlign.Center)
                    } else {
                        Spacer(Modifier.width(4.dp))
                    }
                }
            }
        }
    }
}
