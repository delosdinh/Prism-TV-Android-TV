package com.prismtv.core.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveReportTest {
    @Test
    fun theReportNamesEachAddOnWithLiveListsAndWhatTheyGave() {
        assertEquals(
            "Read 3 add-ons. AIOStreams: 2 live TV lists, no channels (1 didn't answer). The others have no live TV lists.",
            LiveTv.report(listOf("Cinemeta", "AIOStreams", "Subtitles"), listOf(0, 2, 0), listOf(0, 0, 0), listOf(0, 1, 0)),
        )
        assertEquals("Read 1 add-on. It has no live TV lists.", LiveTv.report(listOf("AIOStreams"), listOf(0), listOf(0), listOf(0)))
        assertEquals("Read 2 add-ons. None has live TV lists.", LiveTv.report(listOf("A", "B"), listOf(0, 0), listOf(0, 0), listOf(0, 0)))
        assertEquals(
            "Read 1 add-on. TV: 1 live TV list, 1 channel.",
            LiveTv.report(listOf("TV"), listOf(1), listOf(1), listOf(0)),
        )
    }

    @Test
    fun aChannelsStreamsCanComeFromItsDetails() {
        val meta = Json.parseToJsonElement(
            """{"id":"x","streams":[{"url":"https://a.example/1.m3u8","name":"One"}],
               "videos":[{"streams":[{"url":"https://a.example/2.m3u8"}, {"ytId":"abc"}]}]}""",
        ) as JsonObject
        val got = LiveTv.metaStreams(meta, "TV")
        assertEquals(listOf("https://a.example/1.m3u8", "https://a.example/2.m3u8"), got.map { it.url })
        assertEquals(listOf("One", "TV"), got.map { it.name })
    }
}
