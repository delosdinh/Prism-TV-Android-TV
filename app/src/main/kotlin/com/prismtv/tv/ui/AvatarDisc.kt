package com.prismtv.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.prismtv.core.profiles.Profiles
import com.prismtv.design.components.PIcon

/** A profile's avatar is one of the launcher's Prism avatars (not the plain picture). */
fun hasAvatar(avatar: String): Boolean = Profiles.preset(avatar) != null

/**
 * A profile's picture as the launcher draws its Prism avatars (ui/components/Primitives.kt Avatar): the symbol, white
 * at 95 %, 58 % of the circle, on a gradient from the preset's top colour to its bottom one, corner to corner. The
 * plain picture (no preset) draws nothing: the caller keeps its own.
 */
@Composable
fun AvatarDisc(avatar: String, size: Dp, modifier: Modifier = Modifier) {
    val preset = Profiles.preset(avatar) ?: return
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF000000 or preset.top.toLong()), Color(0xFF000000 or preset.bottom.toLong())))),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(avatarSymbol(preset.symbol), Color.White.copy(alpha = 0.95f), size * 0.58f)
    }
}

private fun avatarSymbol(name: String): ImageVector = when (name) {
    "diamond" -> Icons.Rounded.Diamond
    "emoji_emotions" -> Icons.Rounded.EmojiEmotions
    "pets" -> Icons.Rounded.Pets
    "sports_esports" -> Icons.Rounded.SportsEsports
    "music_note" -> Icons.Rounded.MusicNote
    "movie" -> Icons.Rounded.Movie
    "rocket_launch" -> Icons.Rounded.RocketLaunch
    "local_florist" -> Icons.Rounded.LocalFlorist
    "star" -> Icons.Rounded.Star
    "local_cafe" -> Icons.Rounded.LocalCafe
    "bolt" -> Icons.Rounded.Bolt
    else -> Icons.Rounded.Person
}
