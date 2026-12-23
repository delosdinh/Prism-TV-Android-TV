package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.invoke
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/**
 * Does a key-only service take its key? (the add-on's status.check_one): one cheap question each. A key is in the
 * link: the link is never logged.
 */
object KeyCheck {
    const val FANART = "fanart_api_key"
    const val OMDB = "omdb_api_key"
    const val MDBLIST = "mdblist_api_key"

    fun fanart(http: Http, key: String): Check {
        if (key.isBlank()) return Check(false, "No key (optional)")
        // any title: a wrong key is refused
        val a = http.get(withQuery("https://webservice.fanart.tv/v3/movies/603", mapOf("api_key" to key.trim())))
        return if (a.ok || a.status == 404) Check(true, "Working") else Check(false, troubleWords(a.status, false))
    }

    fun omdb(http: Http, key: String): Check {
        if (key.isBlank()) return Check(false, "No key (optional)")
        val a = http.get(withQuery("https://www.omdbapi.com/", mapOf("apikey" to key.trim(), "i" to "tt0111161")))
        if (a.status == 0) return Check(false, troubleWords(0, false))
        val ok = (parseJson(a.body) as? JsonObject)("Response").str == "True"
        return if (ok) Check(true, "Working") else Check(false, "Not accepted: check the key")
    }

    fun mdblist(http: Http, key: String): Check {
        if (key.isBlank()) return Check(false, "No key yet")
        val a = http.get(withQuery("https://api.mdblist.com/user", mapOf("apikey" to key.trim())))
        return if (a.ok) Check(true, "Working") else Check(false, troubleWords(a.status, false))
    }
}
