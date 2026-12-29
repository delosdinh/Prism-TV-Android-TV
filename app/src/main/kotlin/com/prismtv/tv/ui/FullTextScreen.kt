package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.design.components.PText
import com.prismtv.tv.home.FullText

/**
 * A whole synopsis over the dimmed screen (the skin's prismtv-fulltext.xml, 1080p px / 2): near-black at 94 %, the
 * title centred at 85 dp, its facts under it, then the text in a column 600 dp wide. OK or Back closes it.
 */
@Composable
fun FullTextScreen(full: FullText) {
    Box(Modifier.fillMaxSize().background(Color(0xF0050608))) {
        val column = Modifier.align(Alignment.TopCenter).width(600.dp)
        PText(full.title, 23.sp, FontWeight.Bold, Color.White, column.offset(y = 85.dp).height(32.dp), align = TextAlign.Center, raw = true)
        if (full.sub.isNotEmpty()) {
            PText(full.sub, 11.sp, FontWeight.Medium, Color.White.copy(alpha = 0xA6 / 255f), column.offset(y = 118.dp).height(18.dp), align = TextAlign.Center)
        }
        PText(full.text, 14.5.sp, FontWeight.Normal, Color.White.copy(alpha = 0xF2 / 255f), column.offset(y = 150.dp).height(320.dp), maxLines = 16, lineHeight = 21.sp, raw = true)
    }
}
