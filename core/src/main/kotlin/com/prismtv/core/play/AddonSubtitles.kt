package com.prismtv.core.play

import com.prismtv.core.net.Http
import com.prismtv.core.net.answersWithin
import com.prismtv.core.net.str
import com.prismtv.core.sources.Languages
import com.prismtv.core.stremio.Addon
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Subtitles from your subtitle add-ons (the add-on's subtitles.py; Stremio protocol, such as OpenSubtitles v3 in a
 * Nuvio account): every add-on whose manifest offers "subtitles" for the title is asked, and the best match in each
 * of your languages (the add-ons list their best first) joins the video's own subtitles. Kodi's add-on loads one after
 * the video starts; Android's player takes them as the video opens, so they are fetched first (a few seconds at most).
 */
object AddonSubtitles {
    /** One subtitle an add-on offers: where it is, its language (ISO 639-1) and the add-on's name. */
    data class Offer(val url: String, val language: String, val addon: String)

    /** ("movie" | "series", "tt123" | "tt123:1:2"), or null without an IMDb id. */
    fun stremioId(imdb: String, season: Int?, episode: Int?): Pair<String, String>? {
        if (!imdb.startsWith("tt")) return null
        return if (season != null && episode != null) "series" to "$imdb:$season:$episode" else "movie" to imdb
    }

    /**
     * Every subtitle the add-ons at [links] offer for the title, each add-on's own order kept (at most [waitS] seconds
     * for all of them together). Network.
     */
    fun find(http: Http, links: List<String>, type: String, id: String, manifests: MutableMap<String, Addon>, waitS: Long = 8): List<Offer> {
        if (links.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(links.distinct().size.coerceIn(1, 16))
        try {
            val jobs = links.distinct().map { link ->
                pool.submit(
                    Callable {
                        val addon = synchronized(manifests) { manifests[link] }
                            ?: Addon.load(http, link)?.also { synchronized(manifests) { manifests[link] = it } }
                        if (addon == null || !addon.supports("subtitles", type, id)) {
                            emptyList()
                        } else {
                            addon.subtitles(http, type, id).mapNotNull { s ->
                                val url = s["url"].str
                                val lang = Languages.code(s["lang"].str)
                                if (url.startsWith("http") && lang.isNotEmpty()) Offer(url, lang, addon.name) else null
                            }
                        }
                    },
                )
            }
            return answersWithin(jobs, waitS * 1000).flatMap { it.orEmpty() }
        } finally {
            pool.shutdownNow()
        }
    }

    /** The first offer in each of [languages], in that order (the add-on's pick: the add-ons list their best first). */
    fun pick(offers: List<Offer>, languages: List<String>): List<Offer> =
        languages.distinct().mapNotNull { lang -> offers.firstOrNull { it.language == lang } }

    /**
     * Only my languages off (the add-on's subs_mine_only): every language the add-ons have, yours first, then the
     * rest in the add-ons' order, one each; at most [more] others, as each one is downloaded before the film starts.
     */
    fun pickAll(offers: List<Offer>, languages: List<String>, more: Int = MORE): List<Offer> {
        val mine = pick(offers, languages)
        val others = offers.filter { o -> o.language.isNotEmpty() && o.language !in languages }.distinctBy { it.language }.take(more)
        return mine + others
    }

    /** Other languages offered at most with Only my languages off. */
    const val MORE = 12

    /**
     * Subtitles › More from my add-ons, while a video plays (the add-on's subtitles.py list): every offer, each link
     * once, yours first in your order (the add-ons' best first), then the other languages by name; at most [max].
     */
    fun listed(offers: List<Offer>, languages: List<String>, max: Int = LISTED): List<Offer> {
        val once = offers.distinctBy { it.url }
        val mine = languages.distinct().flatMap { l -> once.filter { it.language == l } }
        val rest = once.filter { it.language !in languages }.sortedBy { Languages.NAMES[it.language] ?: "~${it.language}" }
        return (mine + rest).take(max)
    }

    /** At most this many in More from my add-ons (a list on a TV, not a search). */
    const val LISTED = 40

    /**
     * A downloaded subtitle as text, or null when it isn't one (an error page in HTML or JSON, or a packed file the
     * download didn't unpack).
     */
    fun asText(body: String): String? {
        val head = body.take(400).trimStart('﻿').trimStart()
        if (head.isEmpty() || head.startsWith("<") || head.startsWith("{") || head.startsWith("\u001f") || '�' in head.take(4)) return null
        return body.trimStart('﻿')
    }

    /** The subtitle's kind by its text: "vtt", "ass" or "srt". */
    fun kind(text: String): String {
        val head = text.take(200).trimStart()
        return when {
            head.startsWith("WEBVTT") -> "vtt"
            head.startsWith("[Script Info]", ignoreCase = true) -> "ass"
            else -> "srt"
        }
    }
}
