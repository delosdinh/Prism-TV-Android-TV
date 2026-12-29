package com.prismtv.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.core.keyboard.RecentSearches
import com.prismtv.design.components.PIcon
import com.prismtv.design.components.PText
import com.prismtv.tv.keyboard.RecentList

// The Kodi skin's recent searches beside the side keyboard (tools/sidekb.py recent_list, 0.99.140; 1080p px / 2 = dp):
// rows 32 high and 380 wide, a clock 16 dp square 12 in from the row's end, the words from 36; the row in focus a pill
// 28 high in the focused chip's colours, a little larger, as a chip grows. The last row, Clear Recent Searches, its
// words alone in the soft ink.
private val ROW_H = 32.dp
private val PILL_H = 28.dp
private val ROW_W = 380.dp
private val CLOCK = 16.dp
private val CLOCK_X = 12.dp
private val WORDS_X = 36.dp

/**
 * "Recent Searches" at ([x] + [CLOCK_X], [headY]) and the rows from ([x], [y]): [x] is the pill's end, so the clock
 * stands under the heading's first letter.
 */
@Composable
internal fun RecentSearchesList(list: RecentList, c: KeyColours, ink: Color, soft: Color, x: Dp, y: Dp, headY: Dp) {
    val rows = list.rows
    if (rows.isEmpty()) return
    PText(RecentSearches.HEADING, 13.5.sp, FontWeight.Medium, soft, Modifier.offset(x + CLOCK_X + 2.dp, headY).width(ROW_W))
    rows.forEachIndexed { i, words ->
        val focused = list.lit && list.at == i
        val clear = i == rows.size - 1
        val grow by animateFloatAsState(if (focused) 1.04f else 1f, tween(200), label = "recentRow")
        Box(
            Modifier.offset(x, y + ROW_H * i).size(ROW_W, ROW_H).graphicsLayer {
                scaleX = grow
                scaleY = grow
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            if (focused) Box(Modifier.size(ROW_W, PILL_H).background(c.focus, RoundedCornerShape(50)))
            if (!clear) PIcon(Icons.Rounded.Schedule, if (focused) c.focusInk else soft, CLOCK, Modifier.offset(CLOCK_X))
            PText(
                words, 15.sp, FontWeight.Medium, if (focused) c.focusInk else if (clear) soft else ink,
                Modifier.offset(if (clear) CLOCK_X + 2.dp else WORDS_X).width(ROW_W - WORDS_X - CLOCK_X), maxLines = 1, raw = !clear,
            )
        }
    }
}

// Over the bottom (QWERTY) keyboard: a bar as wide as the keys, four searches in view (the Kodi skin's word bar, 415 px
// each), a clock 15 dp square 14 in, the words after it; Clear Recent Searches its words alone, soft, in the middle.
private val BAR_H = 40.dp
private val BAR_PAD = 4.dp

/** The recent searches' bar ([RecentList.across]), [w] wide, in the field's glass. */
@Composable
internal fun RecentSearchesBar(list: RecentList, c: KeyColours, w: Dp, glassBox: Modifier) {
    val rows = list.rows
    if (rows.isEmpty()) return
    val cell = (w - BAR_PAD * 2) / RecentList.IN_BAR
    Row(glassBox.width(w).height(BAR_H).padding(horizontal = BAR_PAD), verticalAlignment = Alignment.CenterVertically) {
        rows.drop(list.first).take(RecentList.IN_BAR).forEachIndexed { n, words ->
            val i = list.first + n
            val focused = list.lit && list.at == i
            val clear = i == rows.size - 1
            val grow by animateFloatAsState(if (focused) 1.04f else 1f, tween(200), label = "recentCell")
            Box(
                Modifier.size(cell, BAR_H).graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                },
                contentAlignment = if (clear) Alignment.Center else Alignment.CenterStart,
            ) {
                if (focused) Box(Modifier.size(cell - 4.dp, BAR_H - 8.dp).align(Alignment.Center).background(c.focus, RoundedCornerShape(50)))
                if (!clear) PIcon(Icons.Rounded.Schedule, if (focused) c.focusInk else c.fieldInk.copy(alpha = 0.6f), 15.dp, Modifier.offset(14.dp))
                PText(
                    words, 15.sp, FontWeight.Medium,
                    if (focused) c.focusInk else c.fieldInk.copy(alpha = if (clear) 0.6f else 1f),
                    if (clear) Modifier.padding(horizontal = 12.dp) else Modifier.offset(37.dp).width(cell - 37.dp - 12.dp),
                    maxLines = 1, raw = !clear,
                )
            }
            // a thin line between two searches, as the skin's bar
            if (n < RecentList.IN_BAR - 1 && i < rows.size - 1) {
                Box(Modifier.size(1.dp, 15.dp).background(c.fieldInk.copy(alpha = 0.18f)))
            }
        }
    }
}
