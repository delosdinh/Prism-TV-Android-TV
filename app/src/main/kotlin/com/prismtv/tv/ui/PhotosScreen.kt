package com.prismtv.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.prismtv.core.photos.Photo
import com.prismtv.core.photos.Photos
import com.prismtv.design.components.PText
import com.prismtv.design.motion.growSpec
import com.prismtv.design.theme.LocalLook
import com.prismtv.tv.photos.PhotosModel
import com.prismtv.tv.pictures.rememberPicture
import kotlinx.coroutines.delay

// The skin's prismtv-photos.xml and prismtv-photoview.xml (tools/gen_music.py), 1080p px halved into dp.
private val PAGE = Color(0xFF0E0F13)
private val TILE = Color(0xFF20232B)
private val GRID_X = 50.dp
private val GRID_Y = 80.dp
private val STEP = 107.dp
private val SQUARE = 103.dp
/** The focused photo's size: Home's grow and shrink to 135 % (Kodi 0.99.139 PHOTO_GROW, his "not very noticeable"). */
private const val ZOOM = 1.35f

/**
 * Room round the squares (Kodi 0.99.139 PH_EDGE / PH_RIGHT, 56 px): the grid's box reaches this far past them left,
 * above and right, so a grown photo at an edge is not cut. The row above the first one shown is still cut at the
 * old line (it slides away under the tabs as the grid scrolls), so none of it shows in that room.
 */
private val EDGE = 28.dp

/**
 * The focused photo's shadow: the Music page's cards' (25 dp of lift) at 60 % of their strength (Kodi 0.99.139
 * PHOTO_SHADOW; Trung: "just expand if focus with a slight shadow around it").
 */
private const val PHOTO_LIFT = 25f
private const val PHOTO_SHADOW = 0.6f

/** The Photos page: Library or Albums in a grid of squares, and a photo on the whole screen. */
@Composable
fun PhotosScreen(model: PhotosModel) {
    Box(Modifier.fillMaxSize().background(PAGE)) {
        PText(model.heading, 23.sp, FontWeight.Bold, Color.White, Modifier.offset(50.dp, 20.dp).width(320.dp))
        PText(model.sub, 11.sp, FontWeight.Normal, Color.White.copy(alpha = 0.6f), Modifier.offset(50.dp, 50.dp).width(320.dp))
        Tab("Library", 0, model, Modifier.offset(380.dp, 26.dp))
        Tab("Albums", 1, model, Modifier.offset(485.dp, 26.dp))
        PhotoClock(Modifier.offset(750.dp, 26.dp).width(100.dp))
        PText("Photos", 15.5.sp, FontWeight.Medium, Color.White, Modifier.offset(850.dp, 33.dp).width(80.dp), align = TextAlign.End)
        Grid(model)
        val words = if (model.loading) "Finding your photos…" else model.empty
        if (words.isNotEmpty()) PText(
            words, 13.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.7f), Modifier.offset(230.dp, 240.dp).width(500.dp),
            maxLines = 4, align = TextAlign.Center,
        )
        AnimatedVisibility(model.viewing, enter = fadeIn(tween(240)), exit = fadeOut(tween(200))) {
            Viewer(model)
        }
    }
}

@Composable
private fun PhotoClock(modifier: Modifier) {
    val env = LocalEnv.current
    var time by remember { mutableStateOf(env.clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            time = env.clock()
        }
    }
    PText(time, 13.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.7f), modifier.padding(top = 7.dp), align = TextAlign.End)
}

/** Library or Albums: white with dark words in focus, a faint pill when it is the section shown. */
@Composable
private fun Tab(label: String, index: Int, model: PhotosModel, modifier: Modifier) {
    val focused = model.area == PhotosModel.Area.TABS && model.tabAt == index && !model.viewing
    val shown = model.sectionTab == index
    val pill = RoundedCornerShape(50)
    Box(
        modifier.size(95.dp, 32.dp).clip(pill)
            .background(if (focused) Color.White else if (shown) Color.White.copy(alpha = 0.25f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        PText(label, 14.sp, FontWeight.Medium, if (focused) Color(0xFF111111) else Color.White.copy(alpha = 0.85f))
    }
}

/** The squares, eight across, scrolled a row at a time (240 ms, cubic out). */
@Composable
private fun Grid(model: PhotosModel) {
    val scroll by animateDpAsState(-STEP * model.firstRow, tween(240, easing = FastOutSlowInEasing), label = "photoRows")
    val lit = model.area == PhotosModel.Area.GRID && !model.viewing
    Box(Modifier.offset(GRID_X - 8.dp - EDGE, GRID_Y - 8.dp - EDGE).size(876.dp + EDGE * 2, 468.dp + EDGE).clip(RoundedCornerShape(0.dp))) {
        val first = (model.firstRow - 1).coerceAtLeast(0) * PhotosModel.COLUMNS
        val last = minOf(model.items.size, (model.firstRow + PhotosModel.ROWS + 1) * PhotosModel.COLUMNS)
        for (i in first until last) key(i) {
            val p = model.items[i]
            val col = i % PhotosModel.COLUMNS
            val row = i / PhotosModel.COLUMNS
            val top = 8.dp + EDGE + STEP * row + 2.dp
            val gone = row < model.firstRow
            Square(
                p, lit && i == model.at,
                Modifier
                    .offset { IntOffset((8.dp + EDGE + STEP * col + 2.dp).roundToPx(), (top + scroll).roundToPx()) }
                    .then(
                        // the row above the first one shown: cut where the grid used to end, never in the room above
                        if (gone) Modifier.drawWithContent {
                            clipRect(-size.width, (EDGE - top - scroll).toPx(), size.width * 2, size.height * 2) { this@drawWithContent.drawContent() }
                        } else Modifier,
                    ),
            )
        }
    }
}

/**
 * A photo or an album. Focused it only grows, with a soft shadow round it, as Apple's Photos does (Trung, 28 Dec
 * 2026: "the photos app which should just expand if focus with a slight shadow around it"): no lean, shine or glow;
 * a white border only with Settings › Appearance › Focus border, as Kodi 0.99.139. A grown one is drawn over its
 * neighbours, also as it shrinks back.
 */
@Composable
private fun Square(p: Photo, focused: Boolean, modifier: Modifier) {
    val look = LocalLook.current
    val grow by animateFloatAsState(if (focused) ZOOM else 1f, growSpec(focused, look.focusSway && !look.lite), label = "photoGrow")
    val lift = ((grow - 1f) / (ZOOM - 1f)).coerceIn(0f, 1f)
    val round = RoundedCornerShape(6.dp)
    Box(
        modifier.zIndex(if (focused) 2f else lift).size(SQUARE)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
                shadowElevation = (PHOTO_LIFT * lift).dp.toPx()
                ambientShadowColor = Color.Black.copy(alpha = PHOTO_SHADOW)
                spotShadowColor = Color.Black.copy(alpha = PHOTO_SHADOW)
                shape = round
                clip = false
            }
            .clip(round).background(TILE)
            .then(if (focused && look.cardRing && !look.lite) Modifier.border(1.5.dp, Color.White.copy(alpha = 0.9f * lift), round) else Modifier),
    ) {
        SamplePicture(p.thumb, Modifier.fillMaxSize()) {
            val picture = rememberPicture(p.thumb.ifEmpty { null }, 300)
            if (picture != null) Canvas(Modifier.fillMaxSize()) { drawCover(picture, size) }
        }
        if (p.album) {
            Box(Modifier.offset(y = 58.dp).size(SQUARE, 45.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
            if (p.folder) {
                // a folder on the box or a USB drive (pick E4): a folder sign, and where it is under its name
                FolderSign(Modifier.offset(7.dp, 7.dp))
                PText(p.title, 11.sp, FontWeight.Medium, Color.White, Modifier.offset(7.dp, 75.dp).width(89.dp), raw = true)
                PText(p.place, 9.sp, FontWeight.Normal, Color.White.copy(alpha = 0.85f), Modifier.offset(7.dp, 89.dp).width(89.dp))
            } else {
                PText(p.title, 11.sp, FontWeight.Medium, Color.White, Modifier.offset(7.dp, 82.dp).width(89.dp), raw = true)
            }
        }
    }
}

/** A white folder on a dark rounded plate: an album that is a folder of the box's own photos. */
@Composable
private fun FolderSign(modifier: Modifier) {
    Canvas(modifier.size(22.dp, 16.dp)) {
        val u = size.width / 22f
        drawRoundRect(Color.Black.copy(alpha = 0.78f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4 * u))
        // the tab, then the folder's body over it
        drawRoundRect(Color.White, Offset(5 * u, 3.6f * u), Size(5.5f * u, 3 * u), androidx.compose.ui.geometry.CornerRadius(0.8f * u))
        drawRoundRect(Color.White, Offset(5 * u, 5 * u), Size(12 * u, 7.5f * u), androidx.compose.ui.geometry.CornerRadius(1 * u))
    }
}

/**
 * A debug build's made-up photo ("sample:<hue>"): a soft two-colour gradient, so CI's pictures show the grid
 * without pictures of unknown origin. Anything else: [real].
 */
@Composable
internal fun SamplePicture(link: String, modifier: Modifier, real: @Composable () -> Unit) {
    val hue = link.removePrefix("sample:").toFloatOrNull()
    if (!link.startsWith("sample:") || hue == null) {
        real()
        return
    }
    val a = Color.hsv(hue % 360f, 0.55f, 0.85f)
    val b = Color.hsv((hue + 40f) % 360f, 0.7f, 0.45f)
    Box(modifier.background(Brush.linearGradient(listOf(a, b))))
}

/** One photo over black, kept whole (the black hides the photo before it as this one comes in over it). */
@Composable
private fun ViewedPhoto(photo: Photo, modifier: Modifier) {
    Box(modifier.background(Color.Black)) {
        SamplePicture(photo.full.ifEmpty { photo.thumb }, Modifier.fillMaxSize()) {
            val picture = rememberPicture(photo.full.ifEmpty { photo.thumb }.ifEmpty { null }, 1920)
            if (picture != null) Canvas(Modifier.fillMaxSize()) {
                val k = minOf(size.width / picture.width, size.height / picture.height)
                val w = picture.width * k
                val h = picture.height * k
                drawPicture(picture, Rect(Offset((size.width - w) / 2f, (size.height - h) / 2f), Size(w, h)))
            }
        }
    }
}

/** A photo on the whole screen, kept whole; its month and place in the list for three seconds after a change. */
@Composable
private fun Viewer(model: PhotosModel) {
    var info by remember { mutableStateOf(true) }
    LaunchedEffect(model.infoTick) {
        info = true
        delay(3_000)
        info = false
    }
    LaunchedEffect(model.slideshow, model.viewAt) {
        if (!model.slideshow) return@LaunchedEffect
        delay(Photos.SLIDE_MS)
        model.slide()
    }
    val lite = LocalLook.current.lite
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val p = model.viewed
        // Left and Right push the next photo in from that side while the one before drifts a little the other way
        // under it, as Home's pictures turn (SWEEP_MS); the slideshow and a photo opened cross-fade (400 ms)
        var shown by remember { mutableStateOf(p) }
        var before by remember { mutableStateOf<Photo?>(null) }
        var way by remember { mutableIntStateOf(0) }
        val t = remember { Animatable(1f) }
        LaunchedEffect(p) {
            if (p == shown) return@LaunchedEffect
            before = shown
            shown = p
            way = if (before != null && p != null && !lite) model.viewWay else 0
            t.snapTo(0f)
            t.animateTo(1f, if (way != 0) tween(SWEEP_MS, easing = EaseOutCubic) else tween(400))
            before = null
            way = 0
        }
        // the same photo keeps its picture as it goes from new to old (keyed), the new one drawn last, over the old
        for (ph in listOfNotNull(before, shown).distinct()) key(ph) {
            val new = ph == shown
            ViewedPhoto(
                ph,
                Modifier.fillMaxSize().graphicsLayer {
                    when {
                        way != 0 && new -> translationX = way * size.width * (1f - t.value)
                        way != 0 -> translationX = -way * size.width * SWEEP_DRIFT * t.value
                        new && before != null -> alpha = t.value
                    }
                },
            )
        }
        AnimatedVisibility(info && p != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(400))) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(y = 440.dp).size(960.dp, 100.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
                PText(p?.let { Photos.monthOf(it.date).ifEmpty { it.title } }.orEmpty(), 15.5.sp, FontWeight.Medium, Color.White, Modifier.offset(50.dp, 482.dp).width(600.dp))
                PText(model.viewCount, 13.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0.7f), Modifier.offset(610.dp, 484.dp).width(300.dp).height(26.dp), align = TextAlign.End)
            }
        }
    }
}
