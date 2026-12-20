package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.looks.GlassRole
import com.prismtv.core.looks.MaterialDesign
import com.prismtv.design.components.PText
import com.prismtv.design.components.glassText
import com.prismtv.design.glass.glass
import com.prismtv.design.glass.LocalHomeScene
import com.prismtv.design.glass.backdropSource
import com.prismtv.design.glass.rememberBackdrop
import com.prismtv.design.motion.LocalFocusMotion
import com.prismtv.design.theme.LocalPalette
import com.prismtv.design.theme.PrismTheme
import com.prismtv.tv.AppGraph
import com.prismtv.tv.Screen
import com.prismtv.tv.UpdateOffer
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * Prism TV's screen: Home underneath, Settings or the samples over it. Home stays put under Settings, so the
 * Settings background can be Home's picture blurred and Back finds Home as it was.
 */
@Composable
fun PrismRoot(graph: AppGraph) = DesignCanvas {
    val look = graph.looks.look
    PrismTheme(look) {
        CompositionLocalProvider(LocalFocusMotion provides graph.motion, LocalCardSpot provides graph.cardSpot) {
            val home = rememberBackdrop(look.blurLevel)
            // the whole Home screen, for the launcher's Settings background (Settings › System › Design choices)
            val sceneWanted = look.choices.launcher(com.prismtv.core.looks.DesignChoice.SETTINGS_BACKDROP)
            val scene = rememberBackdrop(look.settingsBackground.blurLevel ?: look.blurLevel, launcher = true)
            remember(scene) { scene.hasPicture = true }
            var noticeShown by remember { mutableStateOf(false) }
            LaunchedEffect(graph.noticeTick) {
                if (graph.notice == null) return@LaunchedEffect
                noticeShown = true
                delay(4_000)
                noticeShown = false
            }
            val cc = graph.screen == Screen.CONTROL_CENTRE
            // The Control Centre, the keyboard, the notice and the pop-up see the page really behind them, blurred.
            // a film playing on behind the pages (Back from the player): its surface under everything, Home see-through
            // over it where its picture was (the skin's videowindow); glass over it is tinted only
            val filmBehind = graph.filmBehind
            SideEffect {
                home.overVideo = filmBehind
                scene.overVideo = filmBehind
            }
            Box(Modifier.fillMaxSize()) {
                if (filmBehind) LocalEnv.current.videoBehind(Modifier.fillMaxSize())
                CompositionLocalProvider(LocalHomeScene provides if (sceneWanted) scene else null) {
                // Two levels of glass, each blurring what is really behind it (Trung, 14 Dec 2026, of the weather's
                // Highlights pop-up showing Home's picture: "these type of popups should be the live blur of what's
                // behind it"): the Control Centre sees the pages; the pop-ups, the keyboard and the notice see the
                // pages with the Control Centre and the Weather page on them.
                GlassOver(
                    open = graph.keyboard.isOpen || noticeShown || graph.offer != null || graph.pop.isOpen,
                    overVideo = filmBehind,
                    page = {
                GlassOver(
                    open = cc,
                    overVideo = filmBehind,
                    page = {
                        Box(if (sceneWanted) Modifier.fillMaxSize().backdropSource(scene) else Modifier.fillMaxSize()) {
                            HomeScreen(graph.home, active = graph.screen == Screen.HOME, backdrop = home, ccOpen = cc, party = graph.party.room?.members?.size ?: 0, trailer = graph.homeTrailer, avatar = graph.profiles.avatar, who = graph.profiles.active.shownName, weather = graph.weatherNow, fahrenheit = graph.fahrenheit, alerts = graph.alertsShown.size, filmBehind = filmBehind)
                        }
                        AnimatedVisibility(graph.screen == Screen.SETTINGS, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                            SettingsScreen(graph.settings, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.SAMPLES, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                            SamplesScreen(graph.samples)
                        }
                        AnimatedVisibility(graph.screen == Screen.SEARCH, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
                            if (graph.search.sideMode) SideSearchScreen(graph.search, home) else SearchScreen(graph.search, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.FOLDER || graph.stageOverFolder, enter = fadeIn(tween(260)), exit = fadeOut(tween(220))) {
                            FolderScreen(graph.folder)
                        }
                        // a card stage grows out of its card: no fade over it (only the picture travels)
                        AnimatedVisibility(
                            graph.screen == Screen.TITLE,
                            enter = if (graph.title.staged) fadeIn(tween(1)) else fadeIn(tween(260)),
                            exit = fadeOut(tween(220)),
                        ) {
                            TitleScreen(graph.title, trailer = graph.cardTrailer)
                        }
                        // a card stage closing: the card's picture goes back into its card
                        if (graph.screen != Screen.TITLE) StageShrink(graph.title)
                        AnimatedVisibility(graph.screen == Screen.ACCOUNTS, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
                            AccountsScreen(graph.accounts, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.SOURCES, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                            SourcesScreen(graph.sources, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.EDIT_HOME, enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) {
                            EditHomeScreen(graph.editHome, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.UPCOMING, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) {
                            UpcomingScreen(graph.upcoming, home)
                        }
                        // Live TV (the skin's guide page: it fades in 300 ms and out 220 ms)
                        AnimatedVisibility(graph.screen == Screen.LIVE, enter = fadeIn(tween(300)), exit = fadeOut(tween(220))) {
                            LiveScreen(graph.live, home, graph.livePreview)
                        }
                        // the guide's Sport page (the add-on's: it fades in 260 ms and out 200 ms)
                        AnimatedVisibility(graph.screen == Screen.SPORT, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                            SportScreen(graph.sport, home)
                        }
                        // Photos (the skin's photos page: it fades in 280 ms and out 200 ms)
                        AnimatedVisibility(graph.screen == Screen.PHOTOS, enter = fadeIn(tween(280)), exit = fadeOut(tween(200))) {
                            PhotosScreen(graph.photosPage)
                        }
                        // Viewing stats (the add-on's stats page: it fades in 260 ms and out 200 ms)
                        AnimatedVisibility(graph.screen == Screen.STATS, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                            StatsScreen(graph.stats)
                        }
                        // Prism TV on your phone (the add-on's link page: the sign-in page's layout)
                        AnimatedVisibility(graph.screen == Screen.PHONE, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
                            PhoneScreen(graph.phone, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.PARTY && !graph.partyOverPlayer, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
                            PartyScreen(graph.party, home)
                        }
                        // the Music hub (the skin's music pages: they fade in 280 ms and out 200 ms)
                        AnimatedVisibility(graph.screen == Screen.MUSIC, enter = fadeIn(tween(280)), exit = fadeOut(tween(200))) {
                            MusicScreen(graph.music.page, home)
                        }
                        AnimatedVisibility(graph.screen == Screen.ALBUM, enter = fadeIn(tween(280)), exit = fadeOut(tween(200))) {
                            AlbumScreen(graph.music.album)
                        }
                        AnimatedVisibility(graph.screen == Screen.NOW_PLAYING, enter = fadeIn(tween(280)), exit = fadeOut(tween(200))) {
                            NowPlayingScreen(graph.music.nowPlaying)
                        }
                    },
                    over = {
                        AnimatedVisibility(cc, enter = fadeIn(tween(240)), exit = fadeOut(tween(180))) {
                            ControlCentreScreen(graph.cc, LocalEnv.current.clock)
                        }
                        // the Weather page (the skin's: it fades in 300 ms and out 220 ms), over Home and the Control Centre
                        AnimatedVisibility(graph.screen == Screen.WEATHER, enter = fadeIn(tween(300)), exit = fadeOut(tween(220))) {
                            WeatherScreen(graph.weatherPage)
                        }
                    },
                )
                    },
                    over = {
                        // the Spotlight's whole synopsis (MORE)
                        val full = graph.fullText
                        AnimatedVisibility(full != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                            val shown = remember { androidx.compose.runtime.mutableStateOf(full) }
                            if (full != null) shown.value = full
                            shown.value?.let { FullTextScreen(it) }
                        }
                        // music's Play from… page (prismtv-musicsources.xml: it fades in 260 ms and out 200 ms)
                        AnimatedVisibility(graph.music.sources.isOpen, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                            MusicSourcesScreen(graph.music.sources, home)
                        }
                        // a card's long-press menu, and the lists it leads to (the skin's: it fades in and out in place)
                        AnimatedVisibility(graph.pop.isOpen, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
                            PopMenuView(graph.pop)
                        }
                        AnimatedVisibility(graph.keyboard.isOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                            // with ABC every ask is on the side keyboard, full screen as the skin's (its fade: 220 in, 200 out)
                            // (Compact keyboard outside Search: the same keys on the launcher's small card at the bottom)
                            when {
                                graph.keyboard.sideOn && graph.keyboard.card -> CompactKeyboard(graph.keyboard)
                                graph.keyboard.sideOn -> SideKeyboardScreen(graph.keyboard, home)
                                else -> KeyboardOverlay(graph.keyboard)
                            }
                        }
                        Notice(graph.notice, noticeShown)
                        // the update: the normal pop-up, fading in and out as the menus do
                        val offer = graph.offer
                        AnimatedVisibility(offer != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
                            val last = remember { androidx.compose.runtime.mutableStateOf(offer) }
                            if (offer != null) last.value = offer
                            last.value?.let { UpdatePopup(it, graph.offerAt) }
                        }
                    },
                )
                }
                // the player above everything, outside the glass's picture-taking: the video's surface shows through a
                // hole the app's drawing leaves, which a layer would fill (no fade on it for the same reason)
                if (graph.screen == Screen.PLAYER || graph.partyOverPlayer) {
                    PlayerScreen(graph.player, weather = graph.weatherNow, fahrenheit = graph.fahrenheit)
                    // Watch Party's page opened from the player: over it, the video playing on underneath
                    if (graph.partyOverPlayer) PartyScreen(graph.party, home)
                    Notice(graph.notice, noticeShown)
                }
                // a YouTube trailer: YouTube's own player (a WebView), also outside the glass's picture-taking, with
                // nothing drawn over it (YouTube's rule)
                if (graph.screen == Screen.YOUTUBE) YoutubeScreen(graph.youtube)
                // the start-up screen over everything while Home loads under it (the skin's), asked a few times a
                // second whether Watch Now is ready
                StartUpScreen(graph.startingUp)
                LaunchedEffect(graph.startingUp) {
                    while (graph.startingUp) {
                        graph.startUpCheck()
                        delay(200)
                    }
                }
                // the screensaver while music plays, over everything (true black; any key closes it)
                AnimatedVisibility(graph.musicSaver.open, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                    MusicSaverScreen(graph.musicSaver)
                }
            }
        }
    }
}

/**
 * Every page is laid out on the skin's 960 x 540 dp screen (1080p px / 2), so it must fill the TV whatever density
 * Android reports, as the launcher does it. The Shield says 960 dp across; the AM9 Pro's Android side says 1280, so
 * without this the pages sat in its top-left three-quarters and the Control Centre short of the right edge (his
 * photo, 9 Dec 2026). The size is the window Prism TV really has (tablet-style firmware counts hidden bars out of
 * Android's own figures). The system's font size still applies on top.
 */
@Composable
fun DesignCanvas(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
        val px = if (w > 0 && h > 0) min(w / DESIGN_W, h / DESIGN_H) else base.density
        CompositionLocalProvider(LocalDensity provides Density(px, base.fontScale)) { content() }
    }
}

private const val DESIGN_W = 960f
private const val DESIGN_H = 540f

/** A short line at the foot of the screen, gone after four seconds. */
@Composable
private fun Notice(text: String?, shown: Boolean) {
    Box(Modifier.fillMaxSize().padding(bottom = 34.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(shown && text != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) {
            Box(
                Modifier
                    .widthIn(max = 640.dp)
                    .glass(RoundedCornerShape(50), role = GlassRole.BAR, material = MaterialDesign.FROSTED, shadow = true)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                PText(text.orEmpty(), 14.sp, FontWeight.Medium, glassText(GlassRole.BAR), maxLines = 2, align = TextAlign.Center)
            }
        }
    }
}

/**
 * Software update found a newer Prism TV: the normal pop-up (Trung, 15 Dec 2026: "the update pop up should look like
 * the normal popups"). Install now / Not now; Back is Not now.
 */
@Composable
private fun UpdatePopup(offer: UpdateOffer, at: Int) {
    // Android closes an app that updates itself: the launcher shows until Prism TV is opened again
    val closes = "Prism TV closes while it installs. Open it again from Home."
    val note = if (offer.notes.isBlank()) closes else offer.notes.trim() + "\n" + closes
    SheetPanel("Prism TV ${offer.versionName} is ready", note, UpdateOffer.WORDS, at, noteLines = 6)
}
