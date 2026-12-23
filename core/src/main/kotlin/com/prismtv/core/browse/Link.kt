package com.prismtv.core.browse

/**
 * Prism TV's own links, which the launcher's cards (Android TV's Watch Next and channels) open: play a film or an
 * episode from a place, or open a title's page.
 *
 * - `prismtv://play/movie/603?pct=40.5`, `prismtv://play/episode/1396/2/3?pct=12`
 * - `prismtv://title/movie/603`, `prismtv://title/tv/1396`
 */
data class Link(val play: Boolean, val kind: Kind, val tmdb: Int, val season: Int? = null, val episode: Int? = null, val percent: Double = 0.0) {
    val text: String
        get() = buildString {
            append("$SCHEME://")
            append(if (play) "play/" else "title/")
            append(kind.path).append('/').append(tmdb)
            if (kind == Kind.EPISODE) append('/').append(season).append('/').append(episode)
            if (play && percent > 0) append("?pct=").append(Math.round(percent * 10) / 10.0)
        }

    companion object {
        const val SCHEME = "prismtv"

        /** Plays [t] (a film or an episode), from where it was stopped. */
        fun play(t: Title): Link? = when {
            t.tmdb <= 0 -> null
            t.kind == Kind.MOVIE -> Link(true, Kind.MOVIE, t.tmdb, percent = t.progress.toDouble())
            t.kind == Kind.EPISODE && t.season != null && t.episode != null -> Link(true, Kind.EPISODE, t.tmdb, t.season, t.episode, t.progress.toDouble())
            else -> null
        }

        /** [t]'s page (an episode's show's). */
        fun page(t: Title): Link? = when {
            t.tmdb <= 0 -> null
            t.kind == Kind.MOVIE -> Link(false, Kind.MOVIE, t.tmdb)
            t.kind == Kind.TV || t.kind == Kind.EPISODE -> Link(false, Kind.TV, t.tmdb)
            else -> null
        }

        fun parse(text: String?): Link? {
            val rest = text?.trim()?.removePrefix("$SCHEME://") ?: return null
            if (rest == text.trim()) return null
            val path = rest.substringBefore('?').trim('/').split('/')
            val query = rest.substringAfter('?', "").split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val play = when (path.getOrNull(0)) {
                "play" -> true
                "title" -> false
                else -> return null
            }
            val kind = Kind.entries.firstOrNull { it.path == path.getOrNull(1) && it in setOf(Kind.MOVIE, Kind.TV, Kind.EPISODE) } ?: return null
            val tmdb = path.getOrNull(2)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val pct = query["pct"]?.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
            return when (kind) {
                Kind.EPISODE -> {
                    val s = path.getOrNull(3)?.toIntOrNull() ?: return null
                    val e = path.getOrNull(4)?.toIntOrNull() ?: return null
                    if (play) Link(true, kind, tmdb, s, e, pct) else Link(false, Kind.TV, tmdb)
                }
                Kind.TV -> if (play) null else Link(false, kind, tmdb)
                else -> Link(play, kind, tmdb, percent = if (play) pct else 0.0)
            }
        }
    }
}
