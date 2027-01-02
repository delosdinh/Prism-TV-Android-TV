package com.prismtv.core.live

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title

/**
 * Home's row of channels watched lately (the add-on's live_recent row, iptv.row; Trung's pick E17 of 1 Jan 2027): the
 * Live TV page's Recently Watched, newest first, each card a channel with what is on now and next.
 */
object LiveRows {
    /**
     * A channel's card (iptv._item): its name, its picture (its logo is drawn whole in the middle when it has none),
     * its category, and "Now: … · Next: …" from the guide.
     */
    fun card(ch: Channel, guide: Guide?, nowS: Long): Title {
        val (on, next) = guide?.nowNext(ch.tvgId, nowS) ?: (null to null)
        val line = listOfNotNull(on?.let { "Now: ${it.title}" }, next?.let { "Next: ${it.title}" }).joinToString("  ·  ")
        // "Provider · News" is shown as its provider's part, as the add-on does (iptv._item's meta)
        val parts = ch.group.split(" \u00b7 ")
        val group = if (parts.size > 1) parts.dropLast(1).joinToString(" \u00b7 ") else ch.group
        return Title(
            // now and next under the card (the add-on's subtitle) and under the name over the rows; the channel's own
            // description as its story (the line again there read twice on Home)
            Kind.FOLDER, title = ch.name, plot = ch.description, subtitle = line,
            landscape = ch.art, fanart = ch.art, logo = logoOf(ch), genres = listOfNotNull(group.ifBlank { null }), channel = ch.id,
        )
    }

    /**
     * The logo drawn over a channel's picture: none when the picture is the logo itself (an add-on's channel with only
     * a poster gives it as both; box test of preview 509: the logo showed twice, on the card and on the loading page).
     */
    fun logoOf(ch: Channel): String = ch.logo.takeIf { it != ch.art }.orEmpty()

    /** The cards of the channels with [ids] (newest first) that the sources still have. */
    fun recent(channels: List<Channel>, guide: Guide?, ids: List<String>, nowS: Long): List<Title> {
        if (ids.isEmpty()) return emptyList()
        val byId = channels.associateBy { it.id }
        return ids.mapNotNull { byId[it] }.map { card(it, guide, nowS) }
    }
}
