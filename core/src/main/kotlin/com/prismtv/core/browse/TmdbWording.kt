package com.prismtv.core.browse

import com.prismtv.core.net.str
import com.prismtv.core.words.WordLanguage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * TMDb's wording in the menus' language (Trung's pick D2 of 1 Jan 2027; the rules are the Kodi add-on's 0.99.161, as
 * read on his box). Every request still goes out in English, and everything the app works with stays that answer: ids,
 * pictures, trailers, cast and crew, status, what sources and accounts are looked up by. For one of the ten languages
 * Prism TV speaks, a second, lighter request asks for the same thing in that language, and only the WORDS are laid over
 * the English answer ([overlay]): a title or name, a synopsis, a tagline, a biography, a genre's, season's, episode's
 * and collection's name, on every card of a list too. The English title stays beside it as title_en / name_en.
 *
 * Why not one request in the language: where nobody translated a title TMDb hands out the film's own title (a Finnish
 * film reads Finnish in German) and an empty synopsis, an episode nobody named comes back as "Folge 3", a language's
 * posters differ, and its list of videos holds only that language's videos.
 */
object TmdbWording {
    /** TMDb's code for each language Prism TV's own words come in; English has none (one request, as before). */
    val SHOW: Map<WordLanguage, String> = mapOf(
        WordLanguage.VIETNAMESE to "vi-VN", WordLanguage.GERMAN to "de-DE", WordLanguage.SPANISH to "es-ES",
        WordLanguage.FRENCH to "fr-FR", WordLanguage.ITALIAN to "it-IT", WordLanguage.PORTUGUESE to "pt-BR",
        WordLanguage.RUSSIAN to "ru-RU", WordLanguage.CHINESE to "zh-CN", WordLanguage.JAPANESE to "ja-JP",
        WordLanguage.KOREAN to "ko-KR",
    )

    /** The code TMDb's wording is asked in for the menus in [language]; "" for English. */
    fun codeFor(language: WordLanguage): String = SHOW[language].orEmpty()

    private val WORDS = listOf("title", "name", "overview", "tagline", "biography")
    private val KEPT_EN = setOf("title", "name")
    private val INSIDE = listOf("belongs_to_collection", "last_episode_to_air", "next_episode_to_air", "recommendations", "combined_credits")
    private val LISTS = listOf("results", "genres", "seasons", "episodes", "parts", "items", "known_for")

    /** Inside combined_credits only: a person's titles (elsewhere cast and crew are people, not wording). */
    private val CREDITS = listOf("cast", "crew")

    /** Answers that hold no wording: asked once, in English. */
    private val NO_WORDS = listOf("/videos", "/images", "/external_ids", "/credits", "/watch/providers")

    /** The only extras the second request asks for again. */
    private val LIGHT = setOf("recommendations", "combined_credits")

    /** "Season 1", "Episode 3", "Specials": the app's own words (its tables put them into the language). */
    private val PLAIN = Regex("""(?i)^(season|episode|series|part|volume|chapter)\s*\d+$|^specials?$""")

    /** Whether an answer to [path] holds wording worth asking for in another language. */
    fun worded(path: String): Boolean = NO_WORDS.none { it in path } && !path.startsWith("/find/")

    /**
     * The second request's questions: the first's, without the extras that hold no wording (credits, pictures, release
     * dates, videos: they would be fetched twice for nothing).
     */
    fun light(params: Map<String, Any?>): Map<String, Any?> {
        val query = LinkedHashMap(params)
        query.remove("include_image_language")
        val extras = query.remove("append_to_response")?.toString().orEmpty().split(',').filter { it in LIGHT }
        if (extras.isNotEmpty()) query["append_to_response"] = extras.joinToString(",")
        return query
    }

    /**
     * True when [text] is only a word and this number ("Folge 1", "Tập 1", "第 1 集", "エピソード1"): what TMDb hands out
     * for an episode or a season nobody has named in that language.
     */
    fun numbered(text: String, number: Int?): Boolean =
        number != null && Regex("""\D{0,14}?0*$number\D{0,3}""").matches(text.trim())

    private fun text(o: JsonObject, key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun number(o: JsonObject, key: String): Int? = (o[key] as? JsonPrimitive)?.content?.toIntOrNull()

    /** The words to show for [key], or null to keep the English ones. */
    private fun said(key: String, en: JsonObject, local: JsonObject, lang: String): String? {
        val said = text(local, key)
        val had = text(en, key)
        if (said.isNullOrBlank() || had == null || said == had) return null
        if (key in KEPT_EN) {
            val number = if ("episode_number" in en) number(en, "episode_number") else number(en, "season_number")
            if (PLAIN.matches(had.trim())) return null
            // named in English, not in this language: the name, not "Folge 3"
            if (numbered(said, number) && !numbered(had, number)) return null
            // no translation: TMDb hands out the title in the film's own language
            val first = text(en, "original_title").orEmpty().ifEmpty { text(en, "original_name").orEmpty() }
            if (first.isNotEmpty() && said == first && en["original_language"].str != lang.take(2).lowercase()) return null
        }
        return said
    }

    private fun mark(e: JsonObject): Triple<String?, String?, String?> =
        Triple(e["credit_id"]?.toString(), e["media_type"]?.toString(), e["id"]?.toString())

    private fun hasId(e: JsonObject) = e["id"].let { it != null && it !is JsonNull }

    /** [en] with the wording of [local] laid over it (a new object; neither is changed). */
    fun overlay(en: JsonObject, local: JsonObject, lang: String, lists: List<String> = LISTS): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(en)
        for (key in WORDS) {
            val said = said(key, en, local, lang) ?: continue
            out[key] = JsonPrimitive(said)
            if (key in KEPT_EN) out[key + "_en"] = en.getValue(key)
        }
        for (key in INSIDE) {
            val ours = en[key] as? JsonObject ?: continue
            val theirs = local[key] as? JsonObject ?: continue
            out[key] = overlay(ours, theirs, lang, if (key == "combined_credits") CREDITS else LISTS)
        }
        for (key in lists) {
            val ours = en[key] as? JsonArray ?: continue
            val theirs = local[key] as? JsonArray ?: continue
            val byMark = theirs.mapNotNull { it as? JsonObject }.filter(::hasId).associateBy(::mark)
            out[key] = JsonArray(ours.map { x -> if (x is JsonObject) byMark[mark(x)]?.let { overlay(x, it, lang) } ?: x else x })
        }
        return JsonObject(out)
    }

    /**
     * A search's answer. TMDb finds a title typed in the language far better when asked in it ("Der Pate": first in
     * German, third in English), so the results come in the order of the language's answer, each with the English
     * answer's data under its words where the English search found it too; then what only the English search found.
     */
    fun found(en: JsonObject, local: JsonObject, lang: String): JsonObject {
        val ours = (en["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.associateBy(::mark)
        val out = ArrayList<JsonElement>()
        val seen = HashSet<Triple<String?, String?, String?>>()
        for (entry in (local["results"] as? JsonArray).orEmpty()) {
            if (entry !is JsonObject) continue
            seen += mark(entry)
            out += ours[mark(entry)]?.let { overlay(it, entry, lang) } ?: entry
        }
        (en["results"] as? JsonArray).orEmpty().forEach { if (it is JsonObject && mark(it) !in seen) out += it }
        return JsonObject(LinkedHashMap<String, JsonElement>(en).apply { put("results", JsonArray(out)) })
    }
}
