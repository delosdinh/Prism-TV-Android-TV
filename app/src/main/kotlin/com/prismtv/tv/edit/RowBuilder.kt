package com.prismtv.tv.edit

import com.prismtv.core.browse.CustomRows
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.RowQuery
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.menu.PopRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What Make Your Own asks TMDb and the lists for (blocking: asked on a worker). Empty without a TMDb key. */
interface RowFinder {
    fun genres(kind: Kind): List<Pair<Int, String>> = emptyList()
    fun providers(kind: Kind): List<Pair<Int, String>> = emptyList()
    /** (id, name, what they are known for). */
    fun people(text: String): List<Triple<Int, String, String>> = emptyList()
    /** (id, name, country). */
    fun studios(text: String): List<Triple<Int, String, String>> = emptyList()
    fun listName(url: String): String = ""
}

/** One of the builder's fields on Add a Row's page: its name, its value on the right, a line under it, or a button. */
data class BuilderRow(val label: String, val value: String = "", val sub: String = "", val action: Boolean = false, val run: () -> Unit)

/**
 * Make Your Own (the add-on's addrow.py builder): a row from filters (genre, streaming service, original language,
 * decade, rating, order), a person, a studio or a list link (MDBList, Trakt, TMDb); its name, cards and Top 10; then
 * Add This Row (or Save Changes for a made row being edited). Its fields are Add a Row's Make Your Own tab ([page]),
 * or a list of their own; each field opens its choices and comes back.
 */
class RowBuilder(
    private val menu: (List<PopRow>, String, Int) -> Unit,
    private val ask: (TextAsk) -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    private val notice: (String) -> Unit,
    private val finder: () -> RowFinder,
) {
    private var q = RowQuery("filters")
    private var name = ""
    private var shape = Shape.POSTER
    private var top10 = false
    private var editing = false
    private var hubName = ""
    /** The row made: true when it was taken (a row already there is not). */
    private var done: (RowSpec) -> Boolean = { true }

    /** Add a Row's page shows the fields (its Make Your Own tab); null: they are a list of their own. */
    private var page: ((List<BuilderRow>, Int) -> Unit)? = null

    /** The row as the choices make it now (Add a Row's preview); null until it can make one. */
    fun current(): RowSpec? = RowSpec.custom(q, name, shape, top10)

    /** The preview's name and the line under it (addrow._preview's for Make Your Own). */
    fun previewWords(): Pair<String, String> {
        val ready = CustomRows.clean(q)
        return name.ifEmpty { if (ready != null) CustomRows.describe(ready) else "Your Row" } to
            if (ready != null) CustomRows.sourceLabel(ready) else "Choose what the row shows"
    }

    /** Opens the builder for [hub] (a new row), or for [edit] (a made row: its choices filled in). */
    fun start(hub: String, edit: RowSpec?, page: ((List<BuilderRow>, Int) -> Unit)? = null, done: (RowSpec) -> Boolean) {
        this.done = done
        this.page = page
        hubName = HomeLayout.HUB_NAMES[hub].orEmpty()
        editing = edit?.q != null
        if (edit?.q != null) {
            q = edit.q!!
            name = if (edit.name != CustomRows.describe(edit.q)) edit.name else ""
            shape = edit.shape
            top10 = edit.top10
        } else {
            q = RowQuery("filters", media = if (hub == "tv") "tv" else "movie")
            name = ""
            shape = Shape.POSTER
            top10 = false
        }
        show(0)
    }

    private fun label(pairs: List<Pair<String, String>>, key: String) = pairs.firstOrNull { it.first == key }?.second.orEmpty()

    /** The fields again (the page asks after a choice elsewhere). */
    fun refresh(at: Int) = show(at)

    private fun show(at: Int) {
        val rows = ArrayList<BuilderRow>()
        rows += field("Make a row from", label(CustomRows.KINDS, q.type)) { pickType() }
        when (q.type) {
            "filters" -> {
                rows += field("Show", if (q.media == "tv") "Shows" else "Movies") { pickMedia(1) }
                rows += field("Genre", q.genreName.ifEmpty { "Any" }) { pickGenre() }
                rows += field("Streaming service", q.providerName.ifEmpty { "Any" }) { pickProvider() }
                rows += field("Original language", CustomRows.LANG_NAMES[q.lang] ?: "Any") { pickLanguage() }
                rows += field("Released", if (q.decade > 0) "The ${q.decade}s" else "Any time") { pickDecade() }
                rows += field("Rating", if (q.rating > 0) "${q.rating} and up" else "Any") { pickRating() }
                rows += field("Order", label(CustomRows.SORTS, q.sort)) { pickSort() }
            }
            "person" -> {
                rows += field("Person", q.name.ifEmpty { "Choose…" }) { find(true) }
                rows += field("Show", PERSON_MEDIA.first { it.first == q.media.ifEmpty { "all" } }.second) { pickPersonMedia() }
            }
            "studio" -> {
                rows += field("Studio", q.name.ifEmpty { "Choose…" }) { find(false) }
                rows += field("Show", if (q.media == "tv") "Shows" else "Movies") { pickMedia(2) }
                rows += field("Order", label(CustomRows.SORTS, q.sort)) { pickSort() }
            }
            else -> rows += field("List link", if (q.url.isEmpty()) "Type a link…" else shortLink(q.url),
                "MDBList, Trakt or TMDb list. Easier from the phone app (Rows › Add a Row).") { typeLink() }
        }
        val ready = CustomRows.clean(q)
        val title = name.ifEmpty { if (ready != null) CustomRows.describe(ready) else "" }
        val nameAt = rows.size
        rows += field("Name", title.ifEmpty { "Made from your choices" }) { typeName(nameAt) }
        val shapeAt = rows.size
        rows += field("Cards", HomeLayout.SHAPE_NAMES[shape].orEmpty()) {
            shape = Shape.entries[(shape.ordinal + 1) % Shape.entries.size]
            show(shapeAt)
        }
        val topAt = rows.size
        rows += field("Show as Top 10", if (top10) "On" else "Off", "The first ten as posters with big rank numbers") {
            top10 = !top10
            show(topAt)
        }
        val page = page
        if (page != null) {
            rows += BuilderRow(if (editing) "Save Changes" else "Add This Row", action = true) { finish() }
            page(rows, at.coerceIn(0, rows.size - 1))
            return
        }
        val list = rows.map { PopRow("${it.label}  ·  ${it.value}", null, run = it.run) } +
            PopRow(if (editing) "Save changes" else "Add this row", if (editing) "check_circle" else "add_circle") { finish() }
        menu(list, if (editing) "Edit row" else "Make your own row", at.coerceIn(0, list.size - 1))
    }

    private fun field(words: String, value: String, sub: String = "", run: () -> Unit) = BuilderRow(words, value, sub, run = run)

    private fun shortLink(url: String): String {
        val bare = url.substringAfter("://")
        return if (bare.length > 40) bare.take(34) + "…" else bare
    }

    /** A list of choices; the one picked runs [set] and the builder comes back on the same field. */
    private fun choose(heading: String, words: List<String>, now: Int, back: Int, set: (Int) -> Unit) {
        menu(words.mapIndexed { i, w -> PopRow(w, if (i == now) "check_circle" else null) { set(i); show(back) } }, heading, now.coerceAtLeast(0))
    }

    private fun pickType() {
        val now = CustomRows.KINDS.indexOfFirst { it.first == q.type }
        choose("Make a row from", CustomRows.KINDS.map { it.second }, now, 0) { i ->
            val type = CustomRows.KINDS[i].first
            if (type != q.type) {
                q = RowQuery(type, media = if (type == "person") "all" else q.media.takeIf { it == "tv" || it == "movie" } ?: "movie")
                name = ""
            }
        }
    }

    private fun pickMedia(back: Int) {
        choose("Show", listOf("Movies", "Shows"), if (q.media == "tv") 1 else 0, back) { i ->
            val media = if (i == 1) "tv" else "movie"
            if (media != q.media) q = q.copy(media = media, genre = 0, genreName = "")
        }
    }

    private fun pickPersonMedia() {
        choose("Show", PERSON_MEDIA.map { it.second }, PERSON_MEDIA.indexOfFirst { it.first == q.media }, 2) { i -> q = q.copy(media = PERSON_MEDIA[i].first) }
    }

    private fun kind() = if (q.media == "tv") Kind.TV else Kind.MOVIE

    /** Choices asked of TMDb (genres, services): on a worker, then the list. */
    private fun fromTmdb(heading: String, load: (RowFinder) -> List<Pair<Int, String>>, now: Int, back: Int, set: (Pair<Int, String>?) -> Unit) {
        background {
            val list = withContext(Dispatchers.IO) { runCatching { load(finder()) }.getOrDefault(emptyList()) }
            if (list.isEmpty()) {
                notice("TMDb didn’t answer: check your TMDb key in Settings › Accounts")
                show(back)
                return@background
            }
            choose(heading, listOf("Any") + list.map { it.second }, list.indexOfFirst { it.first == now } + 1, back) { i -> set(list.getOrNull(i - 1)) }
        }
    }

    private fun pickGenre() = fromTmdb("Genre", { it.genres(kind()) }, q.genre, 2) { g -> q = q.copy(genre = g?.first ?: 0, genreName = g?.second.orEmpty()) }

    private fun pickProvider() = fromTmdb("Streaming service", { it.providers(kind()).take(40) }, q.provider, 3) { p ->
        q = q.copy(provider = p?.first ?: 0, providerName = p?.second.orEmpty())
    }

    private fun pickLanguage() {
        choose("Original language", listOf("Any") + CustomRows.LANGUAGES.map { it.second }, CustomRows.LANGUAGES.indexOfFirst { it.first == q.lang } + 1, 4) { i ->
            q = q.copy(lang = CustomRows.LANGUAGES.getOrNull(i - 1)?.first.orEmpty())
        }
    }

    private fun pickDecade() {
        choose("Released", listOf("Any time") + CustomRows.DECADES.map { "The ${it}s" }, CustomRows.DECADES.indexOf(q.decade) + 1, 5) { i ->
            q = q.copy(decade = CustomRows.DECADES.getOrNull(i - 1) ?: 0)
        }
    }

    private fun pickRating() {
        choose("Rating (TMDb)", listOf("Any") + CustomRows.RATINGS.map { "$it and up" }, CustomRows.RATINGS.indexOf(q.rating) + 1, 6) { i ->
            q = q.copy(rating = CustomRows.RATINGS.getOrNull(i - 1) ?: 0)
        }
    }

    private fun pickSort() {
        val back = if (q.type == "studio") 3 else 7
        choose("Order", CustomRows.SORTS.map { it.second }, CustomRows.SORTS.indexOfFirst { it.first == q.sort }, back) { i -> q = q.copy(sort = CustomRows.SORTS[i].first) }
    }

    /** A person or a studio: typed, found on TMDb, picked from a list. */
    private fun find(person: Boolean) {
        ask(TextAsk(
            if (person) "Search for a person" else "Search for a studio", doneLabel = "Search",
            recent = if (person) com.prismtv.core.keyboard.RecentSearches.PERSON else com.prismtv.core.keyboard.RecentSearches.STUDIO,
        ) { typed ->
            val text = typed.trim()
            if (text.isEmpty()) {
                show(1)
                return@TextAsk
            }
            background {
                val found = withContext(Dispatchers.IO) { runCatching { if (person) finder().people(text) else finder().studios(text) }.getOrDefault(emptyList()) }
                if (found.isEmpty()) {
                    notice(if (person) "No one found for “$text”" else "No studio found for “$text”")
                    show(1)
                    return@background
                }
                menu(found.map { (id, n, sub) ->
                    PopRow(n + if (sub.isNotEmpty()) "  ·  $sub" else "", null) {
                        q = q.copy(id = id, name = n)
                        show(1)
                    }
                }, if (person) "Person" else "Studio", 0)
            }
        })
    }

    private fun typeLink() {
        ask(TextAsk("List link (MDBList, Trakt or TMDb)", text = q.url, hint = "mdblist.com/lists/user/list") { typed ->
            val text = typed.trim()
            if (text.isEmpty()) {
                show(1)
                return@TextAsk
            }
            if (CustomRows.parseListUrl(text) == null) {
                notice("That isn’t an MDBList, Trakt or TMDb list link")
                show(1)
                return@TextAsk
            }
            val url = if ("://" in text) text else "https://$text"
            q = q.copy(url = url, name = "")
            background {
                val found = withContext(Dispatchers.IO) { runCatching { finder().listName(url) }.getOrDefault("") }
                if (q.url == url) q = q.copy(name = found)
                show(1)
            }
        })
    }

    private fun typeName(back: Int) {
        val ready = CustomRows.clean(q)
        ask(TextAsk("Row name", text = name.ifEmpty { if (ready != null) CustomRows.describe(ready) else "" }) { typed ->
            val text = typed.trim()
            name = if (text.isEmpty() || (ready != null && text == CustomRows.describe(ready))) "" else text
            show(back)
        })
    }

    private fun finish() {
        val row = RowSpec.custom(q, name, shape, top10)
        if (row == null) {
            notice(when (q.type) {
                "person" -> "Choose a person first"
                "studio" -> "Choose a studio first"
                "list" -> "Type a list link first"
                else -> "Choose what the row shows first"
            })
            if (page == null) show(0)
            return
        }
        if (!done(row)) return
        if (!editing) notice("Added to $hubName: ${row.title}")
        // on the page: a fresh row of the same kind, ready for the next one (addrow._add_custom)
        if (page != null && !editing) {
            q = RowQuery(q.type, media = q.media.ifEmpty { "movie" })
            name = ""
            show(0)
        }
    }

    private companion object {
        val PERSON_MEDIA = listOf("all" to "Movies and shows", "movie" to "Movies", "tv" to "Shows")
    }
}
