package com.prismtv.core.sources

import com.prismtv.core.accounts.Accounts

/**
 * The add-ons asked for streams (the add-on's kodi_env.addon_links): the links typed on the Add-ons card, then the
 * Nuvio account's, then the Stremio account's (each account's list kept for 30 minutes). The same add-on from two
 * places is asked once; the ones switched off in "Add-ons to search for sources" are left out.
 */
class AddonLinks(private val accounts: Accounts, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private class Kept(val at: Long, val rows: List<Pair<String, String>>)

    private val kept = HashMap<String, Kept>()

    /** (link, name) from the signed-in accounts whose add-ons are used, in that order. Network (kept 30 min). */
    fun fromAccounts(): List<Pair<String, String>> = byAccount().map { it.first }

    /** (link, name) with the account it comes from ("nuvio" or "stremio"). */
    private fun byAccount(): List<Pair<Pair<String, String>, String>> {
        val out = ArrayList<Pair<Pair<String, String>, String>>()
        for (id in listOf("nuvio", "stremio")) {
            if (accounts.keep["${id}_addons"].ifEmpty { "true" } != "true" || !accounts.signedIn(id)) continue
            val now = clock()
            val old = synchronized(kept) { kept[id] }
            val rows = if (old != null && now - old.at < KEEP_MS) old.rows else {
                val fresh = runCatching { if (id == "nuvio") accounts.nuvio.addons() else accounts.stremio.addons() }.getOrNull()
                if (fresh != null && fresh.isNotEmpty()) synchronized(kept) { kept[id] = Kept(now, fresh) }
                fresh ?: old?.rows.orEmpty()
            }
            rows.forEach { out.add(it to id) }
        }
        return out
    }

    /** Every add-on link to ask for streams. Network the first time in 30 minutes. */
    fun forStreams(): List<String> {
        val links = typed(accounts.keep[TYPED]).toMutableList()
        val seen = links.map { same(it) }.toMutableSet()
        for ((link, _) in fromAccounts()) if (seen.add(same(link))) links.add(link)
        val off = offOf(accounts.keep[OFF])
        return links.filter { it !in off }
    }

    /**
     * Every add-on in use, switched off or not, as (link, name) for "Add-ons to search for sources" (actions.source_addons):
     * the typed links first, named by their host, then the accounts'. Network the first time in 30 minutes.
     */
    fun listed(): List<Pair<String, String>> {
        val out = typed(accounts.keep[TYPED]).map { it to hostOf(it) }.toMutableList()
        val seen = out.map { same(it.first) }.toMutableSet()
        for ((link, name) in fromAccounts()) if (seen.add(same(link))) out.add(link to name.ifBlank { hostOf(link) })
        return out
    }

    /**
     * The accounts' add-ons that the typed links don't already have, each once (Diagnostics; the same ones that
     * "Add-ons to search for sources" lists after the typed links). An add-on in both Nuvio and Stremio counts once.
     */
    fun fromAccountsOnce(): List<Pair<String, String>> = listed().drop(typed(accounts.keep[TYPED]).size)

    /**
     * Every add-on in use, switched off for sources or not, as (link, where it comes from: [TYPED_SOURCE], "Nuvio" or
     * "Stremio"), for Home rows from add-ons (the add-on's addon_rows uses every add-on). Network the first time in 30
     * minutes.
     */
    fun forRows(): List<Pair<String, String>> {
        val out = typed(accounts.keep[TYPED]).map { it to TYPED_SOURCE }.toMutableList()
        val seen = out.map { same(it.first) }.toMutableSet()
        for ((row, id) in byAccount()) if (seen.add(same(row.first))) out.add(row.first to if (id == "nuvio") "Nuvio" else "Stremio")
        return out
    }

    /** The account lists are read again next time (after a sign-in or out, or a change on the Add-ons card). */
    fun forget() = synchronized(kept) { kept.clear() }

    companion object {
        const val TYPED = "addon_links"
        const val OFF = "source_addons_off"
        const val TYPED_SOURCE = "Typed links"
        private const val KEEP_MS = 30 * 60 * 1000L

        /** The links typed in Settings: separated by spaces, commas or bars. */
        fun typed(text: String): List<String> =
            text.split(Regex("[\\s,|]+")).map { it.trim() }.filter { it.startsWith("http") || it.startsWith("stremio") }

        /** A link's host, the name of a typed add-on (its path can hold a key: never shown). */
        fun hostOf(link: String): String = link.substringAfter("://").substringBefore('/').substringAfter('@')

        /** The links switched off, one a line. */
        fun offOf(text: String): Set<String> = text.split('\n').filter { it.isNotBlank() }.toSet()

        /** What makes two manifest links the same add-on, whatever the scheme, the host's case or the ending. */
        fun same(link: String): String {
            var rest = link.trim().substringAfter("://")
            if (rest.endsWith("/manifest.json")) rest = rest.removeSuffix("/manifest.json")
            rest = rest.trimEnd('/')
            val host = rest.substringBefore('/')
            val path = if ('/' in rest) rest.substringAfter('/') else ""
            return host.lowercase() + if (path.isNotEmpty()) "/$path" else ""
        }
    }
}
