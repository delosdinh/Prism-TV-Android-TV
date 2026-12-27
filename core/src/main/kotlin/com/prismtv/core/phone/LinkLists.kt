package com.prismtv.core.phone

import com.prismtv.core.live.LiveTv
import com.prismtv.core.music.MusicHub
import com.prismtv.core.sources.AddonLinks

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

    /**
     * The links of the list [id] kept in [stored], in the order they are asked. The extra add-ons' list as the sources
     * read it ([AddonLinks.typed]: stremio:// links too), so a change here keeps every one of them.
     */
    fun linksOf(id: String, stored: String): List<String> = if (id == AddonLinks.TYPED) AddonLinks.typed(stored).distinct() else links(stored)

    /** [stored] with [new] added after the links it has (each once). */
    fun add(stored: String, new: List<String>, id: String = ""): String = (linksOf(id, stored) + new).distinct().joinToString(" ")

    /** [stored] without its link at [at]. */
    fun remove(stored: String, at: Int, id: String = ""): String = linksOf(id, stored).filterIndexed { i, _ -> i != at }.joinToString(" ")

    /**
     * One change to a list (the Kodi add-on's linklist.py, 0.99.131; Trung, 27 Dec 2026: "Links can be reordered and
     * removed", on the TV and on the phone).
     */
    enum class Move(val words: String, val stored: String) {
        UP("Move up", "up"), DOWN("Move down", "down"), TOP("Ask this one first", "top"), REMOVE("Remove", "remove");

        companion object {
            fun of(stored: String): Move? = entries.firstOrNull { it.stored == stored }
        }
    }

    /** The list after one move; a place outside it changes nothing. */
    fun moved(found: List<String>, n: Int, how: Move): List<String> {
        if (n !in found.indices) return found
        val out = found.toMutableList()
        when (how) {
            Move.REMOVE -> out.removeAt(n)
            Move.UP -> if (n > 0) out[n - 1] = out[n].also { out[n] = out[n - 1] }
            Move.DOWN -> if (n < out.size - 1) out[n + 1] = out[n].also { out[n] = out[n + 1] }
            Move.TOP -> out.add(0, out.removeAt(n))
        }
        return out
    }

    /** [stored] of the list [id] after one move of its link at [at]. */
    fun move(stored: String, id: String, at: Int, how: Move): String = moved(linksOf(id, stored), at, how).joinToString(" ")

    /** The changes a link at [n] of [count] can take: up and down where it can go, first from the third on, remove. */
    fun moves(n: Int, count: Int): List<Move> = buildList {
        if (n > 0) add(Move.UP)
        if (n < count - 1) add(Move.DOWN)
        if (n > 1) add(Move.TOP)
        add(Move.REMOVE)
    }

    /** Where the focus goes after [how] on the link at [n] of a list of [count]. */
    fun focusAfter(how: Move, n: Int, count: Int): Int = when (how) {
        Move.UP -> n - 1
        Move.DOWN -> n + 1
        Move.TOP -> 0
        Move.REMOVE -> n.coerceAtMost((count - 2).coerceAtLeast(0))
    }.coerceAtLeast(0)

    /** A link's host, all the phone shows of it. */
    fun host(link: String): String = runCatching { java.net.URI(link).host.orEmpty() }.getOrDefault("").removePrefix("www.").ifEmpty { "link" }

    private val LINK = Regex("https?://[^\\s\"'<>,]+")
}
