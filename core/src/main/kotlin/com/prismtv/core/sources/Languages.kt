package com.prismtv.core.sources

/**
 * Languages (the add-on's languages.py): the settings' choices, and the audio languages a source's name and
 * description name. Kodi-free logic, ported as it is: two-letter codes, as in Settings.
 */
object Languages {
    /** A language: its code, name, ISO 639-2 codes, flag countries, and the words that name its audio in a title. */
    private class Lang(val code: String, val name: String, val iso3: List<String>, val flags: List<String>, val words: List<String>)

    private val LANGS = listOf(
        Lang("en", "English", listOf("eng"), listOf("GB", "US", "AU", "CA", "NZ", "IE"), listOf("english")),
        Lang("vi", "Vietnamese", listOf("vie"), listOf("VN"), listOf("vietnamese", "ti[eế]ng vi[eệ]t", "thuy[eế]t[ ._-]?minh", "l[oồ]ng[ ._-]?ti[eế]ng", "\\bvie\\b")),
        Lang("zh", "Chinese", listOf("chi", "zho", "cmn", "yue"), listOf("CN", "TW", "HK"), listOf("chinese", "mandarin", "cantonese")),
        Lang("ja", "Japanese", listOf("jpn"), listOf("JP"), listOf("japanese", "\\bjpn\\b")),
        Lang("ko", "Korean", listOf("kor"), listOf("KR"), listOf("korean", "\\bkor\\b")),
        Lang("th", "Thai", listOf("tha"), listOf("TH"), listOf("\\bthai\\b")),
        Lang("tl", "Filipino", listOf("fil", "tgl"), listOf("PH"), listOf("tagalog", "filipino")),
        Lang("id", "Indonesian", listOf("ind"), listOf("ID"), listOf("indonesian")),
        Lang("ms", "Malay", listOf("may", "msa"), listOf("MY"), listOf("\\bmalay\\b")),
        Lang("hi", "Hindi", listOf("hin"), listOf("IN"), listOf("\\bhindi\\b")),
        Lang("ta", "Tamil", listOf("tam"), emptyList(), listOf("\\btamil\\b")),
        Lang("te", "Telugu", listOf("tel"), emptyList(), listOf("\\btelugu\\b")),
        Lang("fr", "French", listOf("fre", "fra"), listOf("FR"), listOf("french", "truefrench", "\\bvff\\b", "\\bvfq\\b")),
        Lang("de", "German", listOf("ger", "deu"), listOf("DE", "AT"), listOf("german", "deutsch")),
        Lang("es", "Spanish", listOf("spa"), listOf("ES", "MX", "AR", "CO"), listOf("spanish", "espa[nñ]ol", "castellano", "\\blatino\\b")),
        Lang("it", "Italian", listOf("ita"), listOf("IT"), listOf("italian", "\\bita\\b")),
        Lang("pt", "Portuguese", listOf("por"), listOf("PT", "BR"), listOf("portugu[eê]se?", "dublado")),
        Lang("nl", "Dutch", listOf("dut", "nld"), listOf("NL", "BE"), listOf("\\bdutch\\b")),
        Lang("sv", "Swedish", listOf("swe"), listOf("SE"), listOf("swedish")),
        Lang("da", "Danish", listOf("dan"), listOf("DK"), listOf("danish")),
        Lang("no", "Norwegian", listOf("nor", "nob", "nno"), listOf("NO"), listOf("norwegian")),
        Lang("fi", "Finnish", listOf("fin"), listOf("FI"), listOf("finnish")),
        Lang("pl", "Polish", listOf("pol"), listOf("PL"), listOf("polish")),
        Lang("ru", "Russian", listOf("rus"), listOf("RU"), listOf("russian", "\\brus\\b")),
        Lang("uk", "Ukrainian", listOf("ukr"), listOf("UA"), listOf("ukrainian")),
        Lang("tr", "Turkish", listOf("tur"), listOf("TR"), listOf("turkish")),
        Lang("el", "Greek", listOf("gre", "ell"), listOf("GR"), listOf("\\bgreek\\b")),
        Lang("he", "Hebrew", listOf("heb"), listOf("IL"), listOf("hebrew")),
        Lang("ar", "Arabic", listOf("ara"), listOf("SA", "AE", "EG"), listOf("arabic")),
    )

    val NAMES: Map<String, String> = LANGS.associate { it.code to it.name }
    private val BY_ISO3 = LANGS.flatMap { l -> l.iso3.map { it to l.code } }.toMap()
    private val BY_NAME = LANGS.associate { it.name.lowercase() to it.code }
    private val BY_FLAG = LinkedHashMap<String, String>().also { m -> LANGS.forEach { l -> l.flags.forEach { m.putIfAbsent(it, l.code) } } }

    // Python's re is Unicode-aware for \w, \W and \b: (?U) does the same in Java's. Android's regex (ICU) refuses
    // the U flag (the app closed on the first source list, CI's pictures, 9 Dec 2026), and needs none: its \w, \b
    // and ignore-case are Unicode already.
    private fun rx(p: String) = try {
        Regex("(?iU)$p")
    } catch (e: IllegalArgumentException) {
        Regex("(?i)$p")
    }

    /** Three-letter tags ("VIE", "ITA") also tag subtitle tracks, so they count only next to an audio cue. */
    private val WEAK = setOf("\\bvie\\b", "\\bjpn\\b", "\\bkor\\b", "\\bita\\b", "\\brus\\b")
    private val WORDS = LANGS.map { l -> l.code to rx(l.words.filter { it !in WEAK }.joinToString("|")) }
    private val WEAK_WORDS = LANGS.filter { l -> l.words.any { it in WEAK } }.map { l -> l.code to rx(l.words.filter { it in WEAK }.joinToString("|")) }
    private val FLAG = Regex("([\\x{1F1E6}-\\x{1F1FF}])([\\x{1F1E6}-\\x{1F1FF}])")
    private val AUDIO_LINE = rx(
        "(\\baudio\\b|\\bdub(bed)?\\b|\\bdual\\b|\\bmulti\\b|\\bvoice\\b|\\x{1F5E3}|\\x{1F50A}|\\x{1F3A7}|" +
            "\\x{1F509}|\\x{1F508}|\\x{1F3A4}|thuy[eế]t[ ._-]?minh|l[oồ]ng[ ._-]?ti[eế]ng)",
    )
    private val SUB_PHRASE = rx("\\b[\\wÀ-ỹ]+[ ._-]?(subs?|subtitles?|subbed)\\b|vietsub")
    private val CLAUSE = Regex("[|\\u2022\\u00b7;\\u2502\\u2014]|/{2,}")
    private const val PHU_DE = "ph[uụ][ ._-]?[dđ][eềêé]"
    private val SUB_HEAD = rx("^\\W*(?:[\\w\\x{00C0}-\\x{1EF9}]+[ ._-]?)?(subs?|subtitles?|subbed|cc|vietsub|$PHU_DE)(?![\\w\\x{00C0}-\\x{1EF9}])|^\\W*\\x{1F4AC}")
    private val SUB_ONLY = rx("^\\W*(?:[\\w\\x{00C0}-\\x{1EF9}]+[ ._-]?)?(?:subs?|subtitles?|$PHU_DE)?\\W*$|^\\W*\\x{1F4AC}\\W*$")
    private val SUB_TAIL = rx("(?:[\\w\\x{00C0}-\\x{1EF9}]+[ ._-]?)?(?:\\bsubs?\\b|subtitles?|subbed|vietsub|\\bcc\\b|\\x{1F4AC}|$PHU_DE).*$")

    /** AIOStreams marks subtitles with a memo (or letters) sign after the audio: what follows it lists subtitles. */
    private val SUB_SIGN = Regex("[\\x{1F4DD}\\x{1F524}\\x{1F520}\\x{1F4C4}][^\\n\\x{1F300}-\\x{1FAFF}\\x{2600}-\\x{27BF}]*")

    /** The settings' language choices: English and Vietnamese first, then the rest by name. */
    fun choices(withNone: Boolean = false): List<Pair<String, String>> {
        val first = listOf("en", "vi").map { it to NAMES.getValue(it) }
        val rest = NAMES.filterKeys { it !in setOf("en", "vi") }.toList().sortedBy { it.second }
        return (if (withNone) listOf("none" to "None") else emptyList()) + first + rest
    }

    /**
     * (Kodi 0.99.146, languages.spoken) A tag that names no language of its own: none, "und" (undetermined), "mul"
     * (several), "zxx" (no words), "mis", the private qaa..qtz, "unknown". Audio tagged so is no foreign language (his
     * test: "subtitles seems to be on by default when watching WandaVision even though it's not forced subtitles").
     */
    fun noLanguage(tag: String?): Boolean {
        val t = tag.orEmpty().trim().lowercase().split('-', '_').first()
        return t.isEmpty() || t in NO_LANGUAGE || (t.length == 3 && t[0] == 'q' && t[1] in 'a'..'t')
    }

    private val NO_LANGUAGE = setOf("und", "mul", "zxx", "mis", "unknown", "unk", "none")

    /** "en", "eng", "en-AU", "English" -> "en"; unknown: the tag's first part, lower-case (or ""). */
    fun code(tag: String?): String {
        val t = tag.orEmpty().trim().lowercase()
        if (t.isEmpty()) return ""
        BY_NAME[t]?.let { return it }
        val head = t.split('-', '_').first()
        return if (head.length == 3) BY_ISO3[head] ?: head else head
    }

    private fun country(m: MatchResult): String {
        val a = m.groupValues[1].codePointAt(0) - 0x1F1E6 + 65
        val b = m.groupValues[2].codePointAt(0) - 0x1F1E6 + 65
        return String(Character.toChars(a)) + String(Character.toChars(b))
    }

    /**
     * The audio languages a source's name and description name, in the order found. Language names and dub words
     * count; flags and three-letter tags only in a clause about audio (Audio, Dub, Dual, Multi, a speaker). A clause
     * that starts with or runs into subtitles never counts from there on. Only as good as what the add-on writes.
     */
    fun audioIn(vararg texts: String): List<String> {
        val found = mutableListOf<String>()
        for (raw in texts) {
            var underSubs = false
            val text = SUB_SIGN.replace(raw, " ")
            for (line in text.replace('_', ' ').lines()) {
                if (line.isBlank() || AUDIO_LINE.containsMatchIn(line)) underSubs = false
                if (underSubs) continue
                for (part in line.split(CLAUSE)) {
                    if (SUB_HEAD.containsMatchIn(part)) {
                        if (SUB_ONLY.containsMatchIn(part) && part.isNotBlank()) underSubs = true
                        continue
                    }
                    val audioLine = AUDIO_LINE.containsMatchIn(part)
                    val clause = SUB_PHRASE.replace(SUB_TAIL.replace(part, " "), " ")
                    val hits = mutableListOf<Pair<Int, String?>>()
                    if (audioLine) {
                        FLAG.findAll(clause).forEach { hits += it.range.first to BY_FLAG[country(it)] }
                        for ((lang, r) in WEAK_WORDS) r.find(clause)?.let { hits += it.range.first to lang }
                    }
                    for ((lang, r) in WORDS) r.find(clause)?.let { hits += it.range.first to lang }
                    for ((_, lang) in hits.sortedBy { it.first }) {
                        if (lang != null && lang !in found) found += lang
                    }
                }
            }
        }
        return found
    }
}
