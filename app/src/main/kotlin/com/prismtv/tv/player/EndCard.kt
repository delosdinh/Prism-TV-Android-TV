package com.prismtv.tv.player

import com.prismtv.core.browse.Title
import com.prismtv.tv.Nav
import com.prismtv.tv.sources.PlayItem

/** Where the focus is on the end screen: the buttons under the synopsis, the buttons above the corner, More Like This. */
enum class EndArea { TOP, CORNER, ROW }

/**
 * The end screen of a film or an episode (the add-on's 0.99.128 to 0.99.132, windows.EndScreen; his pick of 27 Dec
 * 2026 from the sample pictures: "Build it like this"). The video goes on in the bottom right corner; the screen
 * around it is one of two kinds:
 * - [next]: an episode with a next one out: its picture over the whole screen, the show's logo, "S2 E5 · Its Name", its
 *   facts and synopsis, and under them Next Episode with its countdown ([endsAt], with autoplay). [spoilers] (Settings ›
 *   Spoilers, an episode not yet watched): "blur" blurs the picture, "hide" blurs it and shows only the numbers.
 * - otherwise More Like This ([more]): a film, or the last episode there is of a show. The focused title's picture,
 *   logo, facts and synopsis fill the screen, with Play and More Info under the synopsis.
 * Above the corner while the video plays ([ended] false), centred on it and never wider: "Continue Watching" over
 * Watch Credits on a row of its own, then "Scenes" over a button per scene in or after the credits ([scenes]), in
 * [rows] (indices into [labels]; EndScreens.cornerRows). Once the video has run out the corner shows [watched]'s
 * picture and those buttons go.
 */
data class EndCard(
    val watched: PlayItem,
    val next: PlayItem? = null,
    val more: List<Title> = emptyList(),
    val heading: String = MORE_LIKE_THIS,
    val scenes: List<Pair<Double, String>> = emptyList(),
    val rows: List<List<Int>> = listOf(listOf(0)),
    val endsAt: Long = 0L,
    val autoplay: Boolean = false,
    val ended: Boolean = false,
    val spoilers: String = "show",
    val area: EndArea = EndArea.TOP,
    val topAt: Int = 0,
    val rowAt: Int = 0,
    val cornerRow: Int = 0,
    val cornerCol: Int = 0,
) {
    /** The words above the corner: Watch Credits, then the scenes. */
    val labels: List<String> get() = listOf(WATCH_CREDITS) + scenes.map { it.second }

    /** How many buttons sit under the synopsis: Next Episode, or Play and More Info (none with no title to show). */
    val topCount: Int get() = if (next != null) 1 else if (more.isNotEmpty()) 2 else 0

    /** The buttons above the corner show (while the video plays). */
    val corner: Boolean get() = !ended

    /** The title of More Like This in focus, whose picture and words fill the screen. */
    val chosen: Title? get() = more.getOrNull(rowAt)

    /** The index into [labels] of the corner's button in focus. */
    val cornerIndex: Int get() = rows.getOrNull(cornerRow)?.getOrNull(cornerCol) ?: 0

    /** Seconds left of the countdown to the next episode (0 without autoplay). */
    fun left(now: Long): Int = if (!autoplay || endsAt <= 0) 0 else ((endsAt - now + 999) / 1000).toInt().coerceAtLeast(0)

    /** The next episode's button: "Next Episode in 12", or "Play Next Episode" when it won't play by itself. */
    fun nextLabel(now: Long): String = left(now).let { if (autoplay && it > 0) "Next Episode in $it" else "Play Next Episode" }

    /** Where the focus goes first: the next episode's button; More Like This; else the first scene, or Watch Credits. */
    fun firstFocus(): EndCard = when {
        next != null -> copy(area = EndArea.TOP, topAt = 0)
        more.isNotEmpty() -> copy(area = EndArea.ROW, rowAt = 0)
        else -> copy(area = EndArea.CORNER, cornerRow = if (rows.size > 1 && corner) 1 else 0, cornerCol = 0)
    }

    /**
     * The video has run out under the screen: the corner's buttons go, and the focus leaves them for the buttons under
     * the synopsis, else the row.
     */
    fun endedNow(): EndCard {
        val c = copy(ended = true)
        if (area != EndArea.CORNER) return c
        return when {
            c.topCount > 0 -> c.copy(area = EndArea.TOP, topAt = 0)
            more.isNotEmpty() -> c.copy(area = EndArea.ROW)
            else -> c
        }
    }

    /**
     * Up, Down, Left and Right (the add-on's page: Right from the last button under the synopsis goes to Watch Credits,
     * Down from it to the scenes, then to More Like This; Left from the corner goes back to Play's row; the row stops
     * at its ends, Right past its last card goes to the corner, Up from it to Play).
     */
    fun move(k: Nav): EndCard {
        val hasRow = more.isNotEmpty()
        return when (area) {
            EndArea.TOP -> when (k) {
                Nav.LEFT -> if (topAt > 0) copy(topAt = topAt - 1) else this
                Nav.RIGHT -> when {
                    topAt < topCount - 1 -> copy(topAt = topAt + 1)
                    corner -> copy(area = EndArea.CORNER, cornerRow = 0, cornerCol = 0)
                    else -> this
                }
                Nav.DOWN -> if (hasRow) copy(area = EndArea.ROW) else this
                else -> this
            }
            EndArea.ROW -> when (k) {
                Nav.LEFT -> if (rowAt > 0) copy(rowAt = rowAt - 1) else this
                Nav.RIGHT -> when {
                    rowAt < more.size - 1 -> copy(rowAt = rowAt + 1)
                    corner -> copy(area = EndArea.CORNER, cornerRow = rows.size - 1, cornerCol = 0)
                    else -> this
                }
                Nav.UP -> if (topCount > 0) copy(area = EndArea.TOP, topAt = 0) else this
                else -> this
            }
            EndArea.CORNER -> {
                val row = rows.getOrElse(cornerRow) { listOf(0) }
                when (k) {
                    Nav.LEFT -> when {
                        cornerCol > 0 -> copy(cornerCol = cornerCol - 1)
                        topCount > 0 -> copy(area = EndArea.TOP, topAt = topCount - 1)
                        else -> this
                    }
                    Nav.RIGHT -> if (cornerCol < row.size - 1) copy(cornerCol = cornerCol + 1) else this
                    Nav.UP -> if (cornerRow > 0) {
                        copy(cornerRow = cornerRow - 1, cornerCol = cornerCol.coerceAtMost(rows[cornerRow - 1].size - 1))
                    } else {
                        this
                    }
                    Nav.DOWN -> when {
                        cornerRow < rows.size - 1 -> copy(cornerRow = cornerRow + 1, cornerCol = cornerCol.coerceAtMost(rows[cornerRow + 1].size - 1))
                        hasRow -> copy(area = EndArea.ROW)
                        else -> this
                    }
                    else -> this
                }
            }
        }
    }

    companion object {
        const val WATCH_CREDITS = "Watch Credits"
        const val MORE_LIKE_THIS = "More Like This"
    }
}
