package com.prismtv.core.settings

/**
 * The welcome (the add-on's actions.first_run and link.phone_setup): once each time Prism TV starts while no TMDb key
 * is set, the phone app's setup page headed "Welcome to Prism TV", which says what has been saved as it comes; then,
 * once a key is in and no watch history source is picked, the question that leads to it.
 */
object FirstRun {
    const val HEADING = "Welcome to Prism TV"

    const val TMDB_TOKEN = "tmdb_token"
    const val TMDB_KEY = "tmdb_api_key"
    const val MAIN = "sync_main"

    /**
     * Check this TV and box has come up at the first start, before the welcome (Trung, 25 Dec 2026: it "pops up upon
     * the first time using the app and then it opens the rest of the welcome screen"): only once.
     */
    const val CHECKED = "first_caps_check"

    /** The keys and links the page watches, and the name it says once one is saved (link.NAMES). */
    val NAMES: Map<String, String> = linkedMapOf(
        TMDB_TOKEN to "TMDb", TMDB_KEY to "TMDb", "mdblist_api_key" to "MDBList", "fanart_api_key" to "Fanart.tv",
        "omdb_api_key" to "OMDb", "simkl_client_id" to "Simkl", "trakt_client_id" to "Trakt", "trakt_client_secret" to "Trakt",
        "addon_links" to "add-on links", "eclipse_links" to "Eclipse add-ons", "m3u_url" to "M3U", "xmltv_url" to "XMLTV",
    )

    /** What can be typed with the remote (link.type_keys: the one-line keys, and an add-on link). */
    val TYPED: List<Pair<String, String>> = listOf(
        "tmdb" to "TMDb API key or Read Access Token",
        "mdblist_api_key" to "MDBList API key",
        "fanart_api_key" to "Fanart.tv API key",
        "omdb_api_key" to "OMDb API key (awards on cards)",
        "simkl_client_id" to "Simkl client ID (one time)",
        "trakt_client_id" to "Trakt client ID (one time, only if you use Trakt)",
        "addon_links" to "An add-on link (ends in /manifest.json)",
    )

    /** No TMDb key yet: the welcome is due. */
    fun due(read: (String) -> String): Boolean = read(TMDB_TOKEN).isBlank() && read(TMDB_KEY).isBlank()

    /** What the page watches, as it is now (to tell later what was saved). */
    fun snapshot(read: (String) -> String): Map<String, String> = NAMES.keys.associateWith(read)

    /** The names of what was saved since [before], each once, in the page's order. */
    fun saved(before: Map<String, String>, read: (String) -> String): List<String> =
        NAMES.filterKeys { before[it] != read(it) }.values.distinct()

    /**
     * A typed value's settings: TMDb's long token (it starts "eyJ") or its short key, each in its own setting with the
     * other cleared; an add-on link added to the ones already there (one a line, each once); the rest as typed.
     */
    fun store(field: String, typed: String, read: (String) -> String): Map<String, String> {
        val v = typed.trim()
        if (v.isEmpty()) return emptyMap()
        return when (field) {
            "tmdb" -> if (v.startsWith("eyJ") || v.length > 40) mapOf(TMDB_TOKEN to v, TMDB_KEY to "") else mapOf(TMDB_KEY to v, TMDB_TOKEN to "")
            "addon_links" -> {
                val had = read(field).split(Regex("[\\s,|]+")).filter { it.isNotBlank() }
                if (v in had) emptyMap() else mapOf(field to (had + v).joinToString("\n"))
            }
            else -> mapOf(field to v)
        }
    }

    /** After the welcome: a key is in and no source for the watch history is picked (actions.first_run's question). */
    fun askMain(read: (String) -> String): Boolean = !due(read) && read(MAIN).ifEmpty { "none" } == "none"

    const val MAIN_NOTE = "Choose where your watch history comes from (Accounts › Sync › Main source)."
}
