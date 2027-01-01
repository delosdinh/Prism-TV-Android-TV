package com.prismtv.core.words

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A language Prism TV's own words can be in: its code, its name in itself, and how it writes a day (the same forms as
 * the Kodi add-on's dates.py since 0.99.162: "Mi. 25. Nov.", "30 de mai. de 1984").
 */
enum class WordLanguage(
    val code: String,
    val own: String,
    internal val full: String,
    internal val short: String,
    internal val named: String,
    // "16 December 2026" and "February 2027" (the Information box's days, Photos' months)
    internal val long: String,
    internal val monthYear: String,
    // "Jan" standing alone (the viewing stats' months; the add-on's month_short since 0.99.163)
    internal val monthShort: String = "MMM",
) {
    ENGLISH("en", "English", "d MMM yyyy", "d MMM", "EEE d MMM", "d MMMM yyyy", "LLLL yyyy"),
    VIETNAMESE("vi", "Tiếng Việt", "d 'thg' M, yyyy", "d 'thg' M", "EEE, d 'thg' M", "d 'tháng' M, yyyy", "'Tháng' M, yyyy", "'Thg' M"),
    GERMAN("de", "Deutsch", "d. MMM yyyy", "d. MMM", "EEE d. MMM", "d. MMMM yyyy", "LLLL yyyy"),
    SPANISH("es", "Español", "d MMM yyyy", "d MMM", "EEE d MMM", "d 'de' MMMM 'de' yyyy", "LLLL 'de' yyyy"),
    FRENCH("fr", "Français", "d MMM yyyy", "d MMM", "EEE d MMM", "d MMMM yyyy", "LLLL yyyy"),
    ITALIAN("it", "Italiano", "d MMM yyyy", "d MMM", "EEE d MMM", "d MMMM yyyy", "LLLL yyyy"),
    PORTUGUESE("pt", "Português (Brasil)", "d 'de' MMM 'de' yyyy", "d 'de' MMM", "EEE, d 'de' MMM", "d 'de' MMMM 'de' yyyy", "LLLL 'de' yyyy"),
    RUSSIAN("ru", "Русский", "d MMM yyyy", "d MMM", "EEE, d MMM", "d MMMM yyyy", "LLLL yyyy"),
    CHINESE("zh", "简体中文", "yyyy年M月d日", "M月d日", "M月d日 EEE", "yyyy年M月d日", "yyyy年M月", "M月"),
    JAPANESE("ja", "日本語", "yyyy年M月d日", "M月d日", "M月d日(EEE)", "yyyy年M月d日", "yyyy年M月", "M月"),
    KOREAN("ko", "한국어", "yyyy년 M월 d일", "M월 d일", "M월 d일 (EEE)", "yyyy년 M월 d일", "yyyy년 M월", "M월"),
    ;

    val locale: Locale get() = if (this == PORTUGUESE) Locale("pt", "BR") else if (this == CHINESE) Locale.SIMPLIFIED_CHINESE else Locale(code)

    companion object {
        /** Settings › Appearance › Language: "" or "auto" is [device]'s own language when it is one of these, else English. */
        fun of(setting: String, device: String): WordLanguage {
            val code = setting.takeUnless { it.isEmpty() || it == AUTO } ?: device
            return entries.firstOrNull { it.code == code.lowercase().substringBefore('-').substringBefore('_') } ?: ENGLISH
        }

        const val AUTO = "auto"

        /** The setting's id. */
        const val ID = "app_language"
    }
}

/**
 * Prism TV's own words in another language (his ask of 29 Dec 2026: "And add translations", then "put in the top like
 * 10 languages"). The English words are the keys, as gettext has them, and they are changed only where they are drawn
 * ([com.prismtv.design.components.PText]), so nothing else in the app knows of it: a word with no translation stays
 * English, and what is not Prism TV's (a film's name, its story, a song) is drawn as it is.
 *
 * A key may hold places: "{0} min left". A place listed in words/numbers.txt ("{0} min left#0") holds a number only, the
 * others anything short. What stands there is looked up too, so "Remove from {0}" with Continue Watching in it is all in
 * one language. A line of parts ("2021  ·  Drama") is looked up part by part, a line in capitals by its words in small
 * ones, a paragraph sentence by sentence (all of it or none), and a day ("30 Sep 1984") is written as the language
 * writes it. A translation in the three forms Russian counts in has them between bars ("серия|серии|серий").
 *
 * The tables are core/src/main/resources/words/<code>.json, one for the Kodi add-on too (the same keys and places).
 */
class Words(val language: WordLanguage, table: Map<String, String>, numbers: Set<String> = emptySet()) {
    private class Pattern(val pieces: List<String>, val places: List<Int>, val numbers: List<Boolean>, val to: String) {
        val letters = pieces.sumOf { p -> p.count { it.isLetter() } }
    }

    private val unspaced = language == WordLanguage.CHINESE || language == WordLanguage.JAPANESE
    private val exact = HashMap<String, String>(table.size * 2)
    private val capitals = HashMap<String, String>()
    private val patterns: List<Pattern>

    init {
        val found = ArrayList<Pattern>()
        for ((k, v) in table) {
            if (v.isEmpty()) continue
            if ('{' in k && PLACE.containsMatchIn(k)) found += patternOf(k, v, numbers) else {
                exact[plain(k)] = v
                capitals.putIfAbsent(plain(k).uppercase(Locale.ROOT), v)
            }
        }
        // the most telling first: "{0} of {1} rows shown" before "{0} of {1}"
        patterns = found.sortedByDescending { it.letters }
    }

    /** The patterns in capitals, those with a number in them (a name in capitals is never taken for one). */
    private val shouted: List<Pattern> by lazy {
        patterns.filter { p -> p.numbers.any { it } && p.letters > 2 }.map { p -> Pattern(p.pieces.map { it.uppercase(Locale.ROOT) }, p.places, p.numbers, p.to) }
    }

    private val seen = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > KEPT
    }

    /**
     * [text] in this language; [text] itself when there is no word for it. [sense]: which of an English word's meanings
     * is meant, for the few that have two ("Clear" of the night sky is the key "Clear (weather)").
     */
    fun of(text: String, sense: String? = null): String {
        if (exact.isEmpty() || text.length > LONGEST || text.none { it.isLetter() }) return text
        // "May" is a whole month's name too (Upcoming's headings): the viewing stats' months say which they mean
        if (sense == "month") MONTH_ALONE.matchEntire(text)?.let { m -> return shortMonth(m.value) ?: text }
        if (sense != null) exact[plain("$text ($sense)")]?.let { return it }
        synchronized(seen) { seen[text] }?.let { return it }
        val out = look(text, 0) ?: text
        synchronized(seen) { seen[text] = out }
        return out
    }

    private fun look(text: String, depth: Int): String? {
        val t = plain(text)
        exact[t]?.let { return it }
        val bare = t.trim()
        if (bare.isEmpty()) return null
        if (bare.length != t.length) {
            val inner = look(bare, depth) ?: return null
            val at = t.indexOf(bare)
            return t.substring(0, at) + inner + t.substring(at + bare.length)
        }
        if (bare.length > 1 && bare.none { it.isLowerCase() }) capitals[bare]?.let { return it.uppercase(language.locale) }
        day(bare)?.let { return it }
        if (depth > 2) return null
        for (p in patterns) match(p, bare)?.let { args -> return fill(p, args, depth) }
        // "12 EPISODES", "SEASON 2": by the same patterns in capitals
        if (bare.none { it.isLowerCase() } && bare.any { it.isLetter() }) {
            for (p in shouted) match(p, bare)?.let { args -> return fill(p, args, depth).uppercase(language.locale) }
        }
        // a line of parts, each looked up alone; then a paragraph's lines, then its sentences
        return parts(bare, DOT, depth) ?: parts(bare, LINES, depth) ?: parts(bare, SENTENCE, depth, whole = true)
    }

    /** [text] cut at [by], what is known of it changed; null when nothing is ([whole]: or when any of it isn't). */
    private fun parts(text: String, by: Regex, depth: Int, whole: Boolean = false): String? {
        if (!by.containsMatchIn(text)) return null
        val out = StringBuilder()
        var from = 0
        var some = false
        for (m in by.findAll(text) + sequenceOf(null)) {
            val part = text.substring(from, m?.range?.first ?: text.length)
            val got = if (part.isEmpty()) "" else look(part, depth + 1)
            if (got == null && whole && part.any { it.isLetter() }) return null
            if (got != null && part.isNotEmpty()) some = true
            out.append(got ?: part)
            if (m != null) {
                // Chinese and Japanese put no space after a full stop
                if (by !== SENTENCE || !unspaced || out.lastOrNull()?.let { it.code < 0x3000 } != false) out.append(m.value)
                from = m.range.last + 1
            }
        }
        return if (some) out.toString() else null
    }

    private fun match(p: Pattern, text: String): List<String>? {
        val first = p.pieces.first()
        val last = p.pieces.last()
        if (!text.startsWith(first) || !text.endsWith(last) || text.length < first.length + last.length) return null
        val args = ArrayList<String>(p.places.size)
        var at = first.length
        for (i in p.places.indices) {
            val next = p.pieces[i + 1]
            val end = if (i == p.places.size - 1) text.length - last.length else text.indexOf(next, at + 1)
            if (end <= at) return null
            val arg = text.substring(at, end)
            if (p.numbers[i] && !NUMBER.matches(arg)) return null
            // a place holds a name or a few words, never a sentence of a story
            if (arg.length > ARG_MOST) return null
            args += arg
            at = end + next.length
        }
        return args
    }

    private fun fill(p: Pattern, args: List<String>, depth: Int): String {
        val shown = p.places.withIndex().associate { (i, n) -> n to if (p.numbers[i]) args[i] else look(args[i], depth + 1) ?: args[i] }
        val forms = p.to.split('|')
        val to = if (forms.size == 3) {
            val count = args.withIndex().firstOrNull { p.numbers[it.index] }?.value?.filter { it.isDigit() }?.toLongOrNull() ?: 0L
            forms[russian(count)]
        } else p.to
        return PLACE.replace(to) { m -> shown[m.groupValues[1].toInt()].orEmpty() }
    }

    /** "Jan" as this language shortens a month standing alone. */
    private fun shortMonth(name: String): String? = runCatching {
        DateTimeFormatter.ofPattern(language.monthShort, language.locale).format(LocalDate.of(2024, MONTHS.indexOf(name) + 1, 1))
    }.getOrNull()

    /**
     * "30 Sep 1984", "30 Sep", "Sat 19 Dec" or "Saturday 19 December" as this language writes it; also a month's
     * short name alone ("Jan") and a weekday with its day of the month ("Thu 1", "Today 1": Sport's days).
     */
    private fun day(text: String): String? {
        MONTH_ALONE.matchEntire(text)?.let { m -> return shortMonth(m.value) }
        WEEKDAY_NUMBER.matchEntire(text)?.let { m ->
            val (weekday, d) = m.destructured
            val name = if (weekday == "Today") exact["Today"] ?: return null else runCatching {
                // a week in which the 1st is a Monday: the weekday's name as this language shortens it
                DateTimeFormatter.ofPattern("EEE", language.locale).format(LocalDate.of(2024, 1, 1 + WEEK.indexOf(weekday)))
            }.getOrNull() ?: return null
            return "$name $d"
        }
        // "16 December 2026" and "February 2027": the month written out
        LONG_DATE.matchEntire(text)?.let { m ->
            val (d, month, year) = m.destructured
            return runCatching {
                DateTimeFormatter.ofPattern(language.long, language.locale).format(LocalDate.of(year.toInt(), LONG_MONTHS.indexOf(month) + 1, d.toInt()))
            }.getOrNull()
        }
        MONTH_YEAR.matchEntire(text)?.let { m ->
            val (month, year) = m.destructured
            return runCatching {
                DateTimeFormatter.ofPattern(language.monthYear, language.locale).format(LocalDate.of(year.toInt(), LONG_MONTHS.indexOf(month) + 1, 1))
            }.getOrNull()
        }
        val long = LONG_DAY.matchEntire(text)
        val m = long ?: DAY.matchEntire(text) ?: return null
        val (weekday, d, month, year) = m.destructured
        val mon = MONTHS.indexOf(month.take(3)) + 1
        val y = year.toIntOrNull()
        return runCatching {
            // a day with no year: a leap year holds every one of them; a named day finds the year it was that day in
            val date = if (y != null) LocalDate.of(y, mon, d.toInt()) else if (weekday.isEmpty()) LocalDate.of(2024, mon, d.toInt()) else {
                (2020..2048).asSequence().mapNotNull { runCatching { LocalDate.of(it, mon, d.toInt()) }.getOrNull() }
                    .first { it.dayOfWeek.ordinal == WEEK.indexOf(weekday.take(3)) }
            }
            // (a whole day's name keeps German's comma: "Dienstag, 5. Januar", the short one has none: "Mi. 25. Nov.")
            val form = if (y != null) language.full else if (weekday.isEmpty()) language.short else if (long != null) language.named.replace("EEE", "EEEE").replace("MMM", "MMMM").replace("EEEE d.", "EEEE, d.") else language.named
            DateTimeFormatter.ofPattern(form, language.locale).format(date)
        }.getOrNull()
    }

    companion object {
        /** English: every word as it is. */
        val NONE = Words(WordLanguage.ENGLISH, emptyMap())

        private const val KEPT = 3000
        private const val LONGEST = 1200
        private const val ARG_MOST = 90
        private val PLACE = Regex("""\{(\d)\}""")
        private val DOT = Regex("""\s+·\s+""")
        private val LINES = Regex("""\n+""")
        private val SENTENCE = Regex("""(?<=[.!?…])\s+(?=“?\p{Lu})""")
        private val NUMBER = Regex("""[+-]?\d[\d.,:]*""")
        private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        private val WEEK = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        private val DAY = Regex("""(?:(Mon|Tue|Wed|Thu|Fri|Sat|Sun),? )?(\d{1,2}) (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)(?: (\d{4}))?""")
        private val MONTH_ALONE = Regex("Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec")
        private val WEEKDAY_NUMBER = Regex("""(Today|Mon|Tue|Wed|Thu|Fri|Sat|Sun) (\d{1,2})""")

        private val LONG_MONTHS = listOf(
            "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
        )
        // (May is short and long at once: "30 May 1984" is a short day, as most of the app writes days)
        private val LONG_DATE = Regex("""(\d{1,2}) (${(LONG_MONTHS - "May").joinToString("|")}) (\d{4})""")
        private val MONTH_YEAR = Regex("""(${LONG_MONTHS.joinToString("|")}) (\d{4})""")

        private val LONG_DAY = Regex(
            "(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday) (\\d{1,2}) " +
                "(January|February|March|April|May|June|July|August|September|October|November|December)(?: (\\d{4}))?",
        )

        /** The two apostrophes are one to a key. */
        private fun plain(s: String): String = if ('’' in s) s.replace('’', '\'') else s

        private fun patternOf(key: String, to: String, numbered: Set<String>): Pattern {
            val k = plain(key)
            val pieces = ArrayList<String>()
            val places = ArrayList<Int>()
            val numbers = ArrayList<Boolean>()
            var from = 0
            for (m in PLACE.findAll(k)) {
                pieces += k.substring(from, m.range.first)
                numbers += "$key#${m.groupValues[1]}" in numbered
                places += m.groupValues[1].toInt()
                from = m.range.last + 1
            }
            pieces += k.substring(from)
            return Pattern(pieces, places, numbers, to)
        }

        /** Which of Russian's three forms [n] takes: 1 серия, 2 серии, 5 серий. */
        internal fun russian(n: Long): Int = when {
            n % 10 == 1L && n % 100 != 11L -> 0
            n % 10 in 2..4 && n % 100 !in 12..14 -> 1
            else -> 2
        }

        /** The words of [language], read from the app's own files; [NONE] for English or when they cannot be read. */
        fun load(language: WordLanguage): Words {
            if (language == WordLanguage.ENGLISH) return NONE
            val table = table(language) ?: return NONE
            return Words(language, table, read("numbers.txt").orEmpty().lineSequence().filter { it.isNotEmpty() }.toSet())
        }

        /** The table of [language] as it is kept: English to its own. */
        internal fun table(language: WordLanguage): Map<String, String>? {
            val o: JsonObject = runCatching { Json.parseToJsonElement(read("${language.code}.json").orEmpty()).jsonObject }.getOrNull() ?: return null
            return o.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }.toMap()
        }

        private fun read(name: String): String? =
            runCatching { Words::class.java.getResourceAsStream("/words/$name")?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }
}
