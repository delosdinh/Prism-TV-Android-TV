package com.prismtv.tv.player

import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Segments
import com.prismtv.tv.sources.PlayItem

/**
 * A made-up player for the debug build's pictures of the player screen (CI's emulators have no video to play): it
 * says it plays a 45-minute episode from [atMs], with made-up sound tracks, subtitles and stream info. Every name
 * here is invented. Nothing is drawn behind the controls but the debug build's test picture.
 */
class SampleEngine(private val atMs: Long) : Engine {
    override var listener: Engine.Listener? = null
    override var positionMs: Long = atMs
        private set
    override val durationMs: Long = LENGTH_MS
    override val bufferedMs: Long get() = (positionMs + 42_000).coerceAtMost(LENGTH_MS)
    private var playing = false
    private var audioAt = 0
    private var subtitlesAt: Int? = 0

    override fun open(url: String, headers: Map<String, String>, startMs: Long) {
        positionMs = atMs
        playing = true
        listener?.state(playing = true, buffering = false, ended = false)
    }

    override fun play() {
        playing = true
        listener?.state(true, false, false)
    }

    override fun pause() {
        playing = false
        listener?.state(false, false, false)
    }

    override fun seekTo(ms: Long) {
        positionMs = ms.coerceIn(0, LENGTH_MS)
    }

    override fun stop() {
        playing = false
    }

    override val about: String = "3840×2160 · HEVC · Dolby Vision · E-AC-3 Atmos 7.1"

    private val audio = listOf("English · Dolby Atmos 7.1", "English · Dolby Digital 5.1", "Vietnamese · AAC 2.0")
    private val subtitles = mutableListOf("English", "English · SDH", "Vietnamese · Subtitles add-on")

    override val audioTracks: List<Engine.Track>
        get() = audio.mapIndexed { i, n -> Engine.Track("a$i", n, i == audioAt) }

    override val subtitleTracks: List<Engine.Track>
        get() = subtitles.mapIndexed { i, n -> Engine.Track("s$i", n, i == subtitlesAt) }

    override fun chooseAudio(id: String) {
        audioAt = id.removePrefix("a").toIntOrNull() ?: audioAt
    }

    override fun chooseSubtitles(id: String?) {
        subtitlesAt = id?.removePrefix("s")?.toIntOrNull()
    }

    override fun addSubtitleNow(sub: Engine.OutsideSubtitle): Boolean {
        if (sub.text.isNullOrEmpty()) return false
        subtitles += sub.label
        subtitlesAt = subtitles.size - 1
        return true
    }

    override val details: List<Pair<String, String>> = listOf(
        "Video" to "3840×2160 · HEVC · Dolby Vision profile 8.1",
        "Frame rate" to "23.976 fps",
        "Bit rate" to "38.4 Mb/s",
        "Video decoder" to "Made-up Dolby Vision decoder",
        "Audio" to "Dolby Atmos (E-AC-3 JOC) 7.1 · sent as it is",
        "Loaded ahead" to "42 s",
        "Dropped frames" to "0",
    )

    companion object {
        const val LENGTH_MS = 2_700_000L

        /** The made-up episode the pictures show, and the one after it. */
        val item = PlayItem(
            SampleFeed.title(1).copy(imdb = "tt0000001"), 1, 4, "The Long Night",
            episodePlot = "A storm cuts the town off for a night. Old friends wait it out in the lighthouse, and one of them " +
                "has not told the others why she came back.",
        )
        val next = PlayItem(
            SampleFeed.title(1).copy(imdb = "tt0000001"), 1, 5, "First Light",
            episodePlot = "The morning after the storm, the road out is still under water, and the lighthouse keeper finds " +
                "a boat that should not be there.",
            episodeRuntime = 44, airDate = "2025-03-14",
        )

        /** A made-up intro (1:00 to 2:00) and credits (from 43:00). */
        val segments = mapOf("intro" to listOf(Segments.Span(60.0, 120.0)), "credits" to listOf(Segments.Span(2580.0, null)))

        /**
         * (the end screen's pictures) A made-up film of the same length, and its credits in two stretches with a gap
         * (a mid-credits scene at 41:00) and a scene after them (post-credits at 43:40).
         */
        val film = PlayItem(SampleFeed.title(2).copy(imdb = "tt0000002"))
        val filmSegments = mapOf("credits" to listOf(Segments.Span(2400.0, 2460.0), Segments.Span(2500.0, 2620.0)))

        /** The made-up film's More Like This. */
        val more = (3..10).map { SampleFeed.title(it) }

        /** The made-up times for [p] (the episode's or the film's). */
        fun segmentsOf(p: PlayItem): Map<String, List<Segments.Span>> = if (p == film) filmSegments else segments

        /** Made-up offers for Subtitles › More from my add-ons (no link is real; nothing is downloaded). */
        val offers = listOf("en" to "English", "en" to "English", "fr" to "French", "es" to "Spanish", "vi" to "Vietnamese").mapIndexed { i, (code, n) ->
            Engine.OutsideSubtitle("sample:sub:$i", code, "$n · Made-up subtitles")
        }

        /** A made-up offer "downloaded": a two-line subtitle. */
        fun fetched(o: Engine.OutsideSubtitle): Engine.OutsideSubtitle =
            o.copy(text = "1\n00:00:01,000 --> 00:00:04,000\nMade-up line\n", kind = "srt")
    }
}
