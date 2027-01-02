package com.prismtv.core.music

import com.prismtv.core.net.Http
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** What translates on the box itself: Prism TV's own small library (native/translate). Blocking. */
interface LyricsEngine {
    /** The language [text] is in, by the models' names ("en", "vi", "zh-Hans"); "" when it can't be told for certain. */
    fun languageOf(text: String): String

    /** Whether [text], the lines in the Latin alphabet of a song in another script, is English, as it nearly always is. */
    fun isEnglish(text: String): Boolean

    /** Each of [lines] by the model in the folder [model], as many as were asked; null when that failed. */
    fun translate(model: File, lines: List<String>): List<String>?
}

/**
 * The lyrics translated on the box itself (Trung's question of 29 Dec 2026, once Google's free translator had begun to
 * refuse everyone): Firefox's translation models (Mozilla, MPL-2.0), so no account, no key, and the words stay on the
 * box. A model turns one language into English or English into one, so a Korean song in Vietnamese takes two. Each is
 * fetched once, the first time a song needs it (some 25 MB, from Prism TV's own release page), checked against the
 * SHA-256 Mozilla gives for it, and kept in [folder]; the [KEEP] used last stay.
 */
class BoxTranslator(
    private val http: Http,
    /** Asked for the first time a song is; null: a build without its library. */
    engineOf: () -> LyricsEngine?,
    private val folder: File,
    /** Where the models' files are ("https://…/lyrics-models"). */
    private val address: String,
    private val models: Map<String, Model> = LISTED,
    /** A model is about to be fetched: so many megabytes. */
    private val fetching: (Int) -> Unit = {},
    /** What went wrong or how long it took, for the log: never a word of a song. */
    private val log: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) : Translator {
    private val engine by lazy(engineOf)

    /** [megabytes]: its file's, to fetch; [files]: the SHA-256 of each file in it. */
    data class Model(val pair: String, val version: String, val megabytes: Int, val files: Map<String, String>) {
        val file get() = "$pair-$version"
    }

    /** One song at a time: the next song's is asked for while this one's model may still be on its way. */
    @Synchronized
    override fun translate(lines: List<String>, to: String): Translator.Said? {
        val engine = engine ?: return null.also { log("Lyrics translation: this build has no library for it") }
        val target = nameOf(to)
        val (plain, other) = lines.partition(::latin)
        // the script most of the song is in is the song's; English lines in a Korean song are the usual other one (and a
        // Korean, Japanese or Chinese sign says as much as two or three letters)
        val mostPlain = letters(plain) >= letters(other) * 2
        val from = engine.languageOf((if (mostPlain) plain else other).joinToString("\n"))
        // not certain of the language: no translation is better than nonsense (Japanese in Roman letters was Slovenian)
        if (from.isEmpty()) log("Lyrics translation: ${lines.size} lines, language not certain, left as they are")
        if (from.isEmpty() || from == target || from.startsWith("zh") && target.startsWith("zh")) return Translator.Said(lines, codeOf(from))
        val otherwise = when {
            mostPlain -> if (other.isEmpty()) "" else engine.languageOf(other.joinToString("\n"))
            engine.isEnglish(plain.joinToString("\n")) -> "en"
            // the romaji some lyrics have under each Japanese line
            else -> ""
        }
        val ofEach = lines.map { if (latin(it) == mostPlain) from else otherwise }

        val ways = ofEach.toSet().associateWith { way(it, target) }
        val needed = ways.values.filterNotNull().flatten().distinct()
        if (needed.isEmpty()) return Translator.Said(lines, codeOf(from))
        val missing = needed.filter { !kept(it).isDirectory }
        if (missing.isNotEmpty()) {
            fetching(missing.sumOf { it.megabytes })
            for (m in missing) if (!fetch(m)) return null
        }

        val began = clock()
        val out = lines.toTypedArray()
        for ((language, way) in ways) {
            val at = lines.indices.filter { ofEach[it] == language }
            var words = at.map { lines[it] }
            for (m in way ?: continue) {
                val dir = kept(m)
                words = engine.translate(dir, words)?.takeIf { it.size == at.size } ?: run {
                    log("Lyrics translation: ${m.file} failed")
                    return null
                }
                dir.setLastModified(clock())
            }
            at.zip(words).forEach { (i, w) -> out[i] = w }
        }
        log("Lyrics translation: ${lines.size} lines, ${needed.joinToString(" + ") { it.file }}, ${clock() - began} ms")
        tidy(needed)
        return Translator.Said(out.toList(), codeOf(from))
    }

    /** The models from one language to another, through English where neither is; null: none, or nothing to do. */
    private fun way(from: String, to: String): List<Model>? = when {
        from.isEmpty() || from == to -> null
        from == "en" -> models["en-$to"]?.let { listOf(it) }
        to == "en" -> models["$from-en"]?.let { listOf(it) }
        else -> models["$from-en"]?.let { a -> models["en-$to"]?.let { b -> listOf(a, b) } }
    }

    private fun kept(m: Model) = File(folder, m.file)

    /** [m] fetched, checked and put in its place, all of it or nothing. */
    private fun fetch(m: Model): Boolean {
        val part = File(folder, m.file + PART)
        part.deleteRecursively()
        if (!part.mkdirs() || folder.usableSpace < (m.megabytes * 3L + SPARE_MB) * 1_000_000) {
            part.deleteRecursively()
            log("Lyrics translation: no room for ${m.file}")
            return false
        }
        val began = clock()
        val trouble = try {
            http.open("$address/${m.file}.zip")?.use { unpack(it, m, part) } ?: "no answer"
        } catch (e: IOException) {
            e.javaClass.simpleName
        }
        if (trouble.isEmpty() && part.renameTo(kept(m))) {
            log("Lyrics translation: ${m.file} fetched in ${clock() - began} ms")
            return true
        }
        part.deleteRecursively()
        log("Lyrics translation: ${m.file} not fetched ($trouble)")
        return false
    }

    /** The files of [m] in the zip [from], into [to]; what was wrong, or "". */
    private fun unpack(from: java.io.InputStream, m: Model, to: File): String {
        val left = m.files.toMutableMap()
        val zip = ZipInputStream(from.buffered())
        while (true) {
            val name = zip.nextEntry?.name ?: break
            // only the names in the list, so a file can't land anywhere else
            val want = left.remove(name) ?: continue
            val sum = MessageDigest.getInstance("SHA-256")
            var size = 0L
            File(to, name).outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    size += n
                    if (size > MOST_BYTES) return "too big"
                    sum.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
            if (sum.digest().joinToString("") { "%02x".format(it) } != want) return "not the file it should be"
        }
        return if (left.isEmpty()) "" else "incomplete"
    }

    /** The [KEEP] models used last stay ([now]'s always); older versions and fetches cut short go. */
    private fun tidy(now: List<Model>) {
        val here = folder.listFiles().orEmpty().filter { it.isDirectory }
        val known = models.values.map { it.file }.toSet()
        val (good, old) = here.partition { it.name in known }
        val spare = good.filter { d -> now.none { it.file == d.name } }.sortedByDescending { it.lastModified() }.drop((KEEP - now.size).coerceAtLeast(0))
        (old + spare).forEach { it.deleteRecursively() }
    }

    companion object {
        const val KEEP = 5
        private const val PART = ".part"
        private const val SPARE_MB = 150
        private const val MOST_BYTES = 200_000_000L

        /** The models there are, by pair ("en-vi"): lyrics/models.txt, made by scripts/lyrics-models.py. */
        val LISTED: Map<String, Model> by lazy {
            BoxTranslator::class.java.getResourceAsStream("/lyrics/models.txt")?.bufferedReader()?.use { read(it.readText()) }.orEmpty()
        }

        fun read(text: String): Map<String, Model> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { l ->
            val w = l.split(' ')
            w[0] to Model(w[0], w[1], w[2].toInt(), w.drop(3).associate { it.substringBefore('=') to it.substringAfter('=') })
        }

        /** The models call Simplified Chinese "zh-Hans", the setting "zh-CN" (and the answer's language is told so). */
        private fun nameOf(to: String) = if (to == "zh-CN") "zh-Hans" else to
        private fun codeOf(from: String) = if (from == "zh-Hans") "zh-CN" else from

        /** Whether most of a line's letters are the Latin alphabet's. */
        private fun latin(line: String): Boolean {
            val letters = line.filter { it.isLetter() }
            return letters.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } * 2 >= letters.length
        }

        private fun letters(lines: List<String>) = lines.sumOf { l -> l.count { it.isLetter() } }
    }
}
