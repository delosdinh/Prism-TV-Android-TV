package com.prismtv.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.prismtv.core.weather.WeatherKind
import com.prismtv.design.components.PIcon

/**
 * A weather symbol in one colour, [ink] (the skin draws its wx_* pictures in the glass's ink: $VAR[DSGInk]); the
 * launcher's symbols (Material's), the sun peeking out from behind the cloud by day when it is partly cloudy.
 */
@Composable
fun WeatherGlyph(kind: WeatherKind, isDay: Boolean, size: Dp, ink: Color, modifier: Modifier = Modifier) {
    val icon = when (kind) {
        WeatherKind.CLEAR -> if (isDay) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay
        WeatherKind.PARTLY -> if (isDay) Icons.Rounded.WbCloudy else Icons.Rounded.NightsStay
        WeatherKind.CLOUDY -> Icons.Rounded.Cloud
        WeatherKind.FOG -> Icons.Rounded.Dehaze
        WeatherKind.DRIZZLE -> Icons.Rounded.Grain
        WeatherKind.RAIN -> Icons.Rounded.Umbrella
        WeatherKind.SNOW -> Icons.Rounded.AcUnit
        WeatherKind.STORM -> Icons.Rounded.FlashOn
    }
    val peek = kind == WeatherKind.PARTLY && isDay
    Box(modifier.size(size)) {
        if (peek) PIcon(Icons.Rounded.WbSunny, ink, size * 0.72f, Modifier.align(Alignment.TopEnd))
        PIcon(icon, ink, if (peek) size * 0.8f else size, Modifier.align(Alignment.BottomStart))
    }
}
