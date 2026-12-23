package com.prismtv.core.phone

import com.prismtv.core.live.LiveTv
import com.prismtv.core.music.MusicHub

/**
 * The lists of links kept on the box that the phone adds to and takes from (Trung, 23 Dec 2026: "Is there a way to
 * add the json for music and the other sources using the phone app?"): Eclipse Music add-ons, extra add-ons, M3U
 * playlists and programme guides. Links can be pasted or come in a file (a JSON export, a text list), each found in
 * it. On the phone a link is named by its host only: its path can hold a private key.
 */
object LinkLists {
    /** A list: the setting that keeps it (links separated by spaces), its name, a line under it, [manifests] for add-ons. */
    data class Spec(val id: String, val title: String, val note: String, val manifests: Boolean)

    val LISTS = listOf(
        Spec(
            MusicHub.ECLIPSE_LINKS, "Eclipse Music add-ons",
            "Their links, the same as in the Eclipse app (…/manifest.json). A song the first one has no stream for plays from the next.", true,
        ),
        Spec("addon_links", "Extra add-ons", "Stremio add-on links (…/manifest.json), such as AIOStreams. Your Nuvio and Stremio add-ons are used without them.", true),
        Spec(LiveTv.M3U_LINKS, "M3U playlists", "Live TV channel lists, by their links.", false),
        Spec(LiveTv.GUIDE_LINKS, "Programme guides (XMLTV)", "The guide links that go with your playlists.", false),
    )

    fun spec(id: String): Spec? = LISTS.firstOrNull { it.id == id }

    /** The links kept in [stored]. */
    fun links(stored: String): List<String> = stored.replace(',', ' ').split(Regex("\\s+")).filter { it.startsWith("http") }.distinct()

    /**
     * Every link in [text]: pasted links, or a file's (JSON's escaped slashes read as slashes). For add-ons, only the
     * manifest links when it has any (a JSON export also holds logo and page links).
     */
    fun find(text: String, manifests: Boolean): List<String> {
        val all = LINK.findAll(text.replace("\\/", "/")).map { it.value.trimEnd('.', ')', ']', '}', ';', '\\') }.distinct().toList()
        if (!manifests) return all
        return all.filter { it.substringBefore('?').endsWith("/manifest.json") }.ifEmpty { all }
    }

    /** [stored] with [new] added after the links it has (each once). */
    fun add(stored: String, new: List<String>): String = (links(stored) + new).distinct().joinToString(" ")

    /** [stored] without its link at [at]. */
    fun remove(stored: String, at: Int): String = links(stored).filterIndexed { i, _ -> i != at }.joinToString(" ")

    /** A link's host, all the phone shows of it. */
    fun host(link: String): String = runCatching { java.net.URI(link).host.orEmpty() }.getOrDefault("").removePrefix("www.").ifEmpty { "link" }

    private val LINK = Regex("https?://[^\\s\"'<>,]+")
}
