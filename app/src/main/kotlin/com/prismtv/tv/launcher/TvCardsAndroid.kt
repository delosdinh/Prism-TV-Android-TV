package com.prismtv.tv.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.BasePreviewProgram
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Link
import com.prismtv.core.browse.Title
import com.prismtv.tv.LauncherCards

/**
 * Prism TV's cards for the launcher's widgets and Spotlight (his ask, 9 Dec 2026), and any Android TV home: the
 * launcher reads Android TV's Watch Next (Continue Watching, Up Next) and apps' channels (its Recommended for You).
 * Prism TV puts its Continue Watching and Next Episodes in Watch Next and "Because you watched" in its own channel,
 * Recommended. Each card opens a Prism TV link: play from where it was stopped, or the title's page.
 *
 * Only Prism TV's own rows are read and changed (the provider shows an app its own rows only). A list that is the
 * same as last time is left alone; one that changed is written again in order (the launcher shows them in the order
 * they were written).
 */
class TvCards(private val context: Context) {
    private val helper = PreviewChannelHelper(context)
    private val kept = context.getSharedPreferences("tv_cards", Context.MODE_PRIVATE)

    fun publish(cards: LauncherCards) {
        try {
            watchNext(cards.continuing.take(MOST), cards.next.take(MOST))
        } catch (e: Exception) {
            Log.w(TAG, "Watch Next not written: ${e.javaClass.simpleName}")
        }
        try {
            channel(cards.recommended.take(MOST))
        } catch (e: Exception) {
            Log.w(TAG, "Recommended channel not written: ${e.javaClass.simpleName}")
        }
    }

    // ------------------------------------------------------------------------------------------------ Watch Next

    private fun watchNext(continuing: List<Title>, next: List<Title>) {
        val wanted = continuing.map { it to TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE } +
            next.map { it to TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT }
        val stamp = wanted.joinToString("|") { (t, type) -> "$type:${t.key}:${t.progress}" }
        if (stamp == kept.getString("watch_next", null)) return
        // ours as they stand, gone first, then the new ones in order
        val ours = ArrayList<Long>()
        context.contentResolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val p = WatchNextProgram.fromCursor(c)
                if (p.packageName == null || p.packageName == context.packageName) ours += p.id
            }
        }
        ours.forEach { id -> runCatching { context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) } }
        val now = System.currentTimeMillis()
        wanted.forEachIndexed { i, (t, type) ->
            val link = Link.play(t) ?: return@forEachIndexed
            val b = WatchNextProgram.Builder()
            describe(b, t, link)
            b.setWatchNextType(type)
                // the order: newest first, as the rows have them
                .setLastEngagementTimeUtcMillis(now - i * 60_000L)
            helper.publishWatchNextProgram(b.build())
        }
        kept.edit().putString("watch_next", stamp).apply()
    }

    // ------------------------------------------------------------------------------------------------ the channel

    private fun channel(titles: List<Title>) {
        val stamp = titles.joinToString("|") { it.key }
        val id = channelId() ?: return
        if (stamp == kept.getString("channel", null) && id == kept.getLong("channel_id", -1L)) return
        val old = ArrayList<Long>()
        context.contentResolver.query(TvContractCompat.buildPreviewProgramsUriForChannel(id), PreviewProgram.PROJECTION, null, null, null)?.use { c ->
            while (c.moveToNext()) old += PreviewProgram.fromCursor(c).id
        }
        old.forEach { runCatching { helper.deletePreviewProgram(it) } }
        titles.forEachIndexed { i, t ->
            val link = Link.page(t) ?: return@forEachIndexed
            val b = PreviewProgram.Builder().setChannelId(id)
            describe(b, t, link)
            b.setWeight(titles.size - i)
            helper.publishPreviewProgram(b.build())
        }
        kept.edit().putString("channel", stamp).putLong("channel_id", id).apply()
    }

    /** Prism TV's channel, made the first time (the default channel: Android TV's home shows it without asking). */
    private fun channelId(): Long? {
        helper.allChannels.firstOrNull { it.internalProviderId == CHANNEL }?.let { return it.id }
        val open = context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        val channel = PreviewChannel.Builder()
            .setDisplayName("Recommended")
            .setDescription("Because you watched, from Prism TV")
            .setAppLinkIntent(open)
            .setInternalProviderId(CHANNEL)
            .setLogo(logo())
            .build()
        val id = helper.publishDefaultChannel(channel)
        return id.takeIf { it > 0 }
    }

    /** The app's icon, as the channel's logo. */
    private fun logo(): Bitmap {
        val icon = context.packageManager.getApplicationIcon(context.packageName)
        val size = 160
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(Canvas(bmp))
        return bmp
    }

    // ------------------------------------------------------------------------------------------------ one card

    /** What a card carries: its name, words, pictures (the backdrop, the logo), what opens it, how far it was watched. */
    private fun describe(b: BasePreviewProgram.Builder<*>, t: Title, link: Link) {
        val episode = t.kind == Kind.EPISODE
        val art = t.fanart.ifEmpty { t.landscape }.ifEmpty { t.poster }
        b.setType(if (episode) TvContractCompat.PreviewProgramColumns.TYPE_TV_EPISODE else if (t.kind == Kind.TV) TvContractCompat.PreviewProgramColumns.TYPE_TV_SERIES else TvContractCompat.PreviewProgramColumns.TYPE_MOVIE)
        b.setTitle(if (episode) t.showTitle.ifEmpty { t.title } else t.title)
        if (episode) {
            b.setEpisodeTitle(t.title)
            t.season?.let { b.setSeasonNumber(it) }
            t.episode?.let { b.setEpisodeNumber(it) }
        }
        b.setDescription(t.plot.take(400))
        if (art.isNotEmpty()) {
            b.setPosterArtUri(Uri.parse(art))
            b.setPosterArtAspectRatio(TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_16_9)
            b.setThumbnailUri(Uri.parse(art))
            b.setThumbnailAspectRatio(TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_16_9)
        }
        if (t.logo.isNotEmpty()) b.setLogoUri(Uri.parse(t.logo))
        if (t.genres.isNotEmpty()) b.setGenre(t.genres.take(2).joinToString(", "))
        t.year?.let { b.setReleaseDate(it.toString()) }
        // the IMDb id too: the launcher finds a title's logo by it
        b.setInternalProviderId(listOf(t.imdb, t.key).filter { it.isNotEmpty() }.joinToString(" "))
        b.setContentId(t.key)
        if (t.runtime > 0) {
            val length = t.runtime * 60_000
            b.setDurationMillis(length)
            if (t.progress > 0) b.setLastPlaybackPositionMillis((length.toLong() * t.progress / 100).toInt())
        }
        b.setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link.text)).setPackage(context.packageName))
    }

    companion object {
        private const val TAG = "PrismTvCards"
        private const val CHANNEL = "prismtv-recommended"
        private const val MOST = 20
    }
}
