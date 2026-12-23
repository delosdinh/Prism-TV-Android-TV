package com.prismtv.core.photos

/**
 * Made-up photos for the debug build's pictures and the tests: no source, no pictures of unknown origin. Each one's
 * picture is "sample:<hue>", which the page draws as a soft gradient.
 */
object SamplePhotos {
    private val ALBUMS = listOf("Summer by the sea", "Snow weekend", "Birthday", "The garden", "City lights", "Road trip")

    /** 44 photos over the last six months, newest first. */
    fun library(): List<Photo> = (0 until 44).map { i ->
        val month = 11 - i / 8
        val day = 28 - (i % 8) * 3
        Photo(
            "sample", false, "p$i", "sample:${(i * 37) % 360}", "sample:${(i * 37) % 360}",
            "2026-%02d-%02d".format(month, day), "Photo ${i + 1}",
        )
    }

    fun albums(): List<Photo> = ALBUMS.mapIndexed { i, name -> Photo("sample", true, "a$i", "sample:${(i * 61 + 20) % 360}", "", "", name) }

    fun album(a: Photo): List<Photo> = library().filterIndexed { i, _ -> i % ALBUMS.size == a.id.removePrefix("a").toIntOrNull() }
}
