package com.prismtv.tv.files

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.provider.MediaStore
import com.prismtv.core.files.BoxFiles
import com.prismtv.core.files.BoxPicture
import com.prismtv.core.files.BoxSong

/**
 * The music and photos in Android's own list of the box's files (MediaStore), the box's storage and every USB drive
 * or card plugged in (the "external" volume covers them all). Read only, never changed; nothing in it is logged. Empty
 * until Android gives leave ([permission]: Android 13 and later ask for music and photos apart).
 */
class BoxFilesAndroid(context: Context) : BoxFiles {
    private val app = context.applicationContext
    private val resolver: ContentResolver = app.contentResolver

    override fun allowed(music: Boolean): Boolean =
        app.checkSelfPermission(permission(music)) == PackageManager.PERMISSION_GRANTED

    override fun songs(): List<BoxSong> {
        if (!allowed(true)) return emptyList()
        val places = places()
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM_ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.VOLUME_NAME, MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.GENRE,
        )
        val out = ArrayList<BoxSong>()
        query(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), columns,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", arrayOf(MediaStore.Audio.Media.DATE_ADDED), BoxFiles.MOST_SONGS,
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST)
            val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val track = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val year = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val added = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val volume = c.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME)
            val mime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val genre = c.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE)
            while (c.moveToNext()) {
                val songId = c.getLong(id)
                val vol = c.text(volume)
                val albumNo = c.getLong(albumId)
                // Android keeps the disc in the thousands: 2003 is disc 2, song 3
                val n = if (c.isNull(track)) 0 else c.getInt(track)
                out += BoxSong(
                    id = songId,
                    title = c.text(title),
                    artist = c.text(artist).takeUnless { it == UNKNOWN }.orEmpty(),
                    albumArtist = c.text(albumArtist).takeUnless { it == UNKNOWN }.orEmpty(),
                    album = c.text(album),
                    albumId = albumNo,
                    durationMs = if (c.isNull(duration)) 0 else c.getLong(duration),
                    number = n % 1000,
                    disc = n / 1000,
                    year = if (c.isNull(year)) 0 else c.getInt(year),
                    addedS = if (c.isNull(added)) 0 else c.getLong(added),
                    place = places[vol] ?: USB,
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(vol.ifBlank { MediaStore.VOLUME_EXTERNAL }), songId).toString(),
                    art = ContentUris.withAppendedId(MediaStore.Audio.Albums.getContentUri(vol.ifBlank { MediaStore.VOLUME_EXTERNAL }), albumNo).toString(),
                    mime = c.text(mime),
                    genre = c.text(genre),
                )
            }
        }
        return out
    }

    override fun pictures(): List<BoxPicture> {
        if (!allowed(false)) return emptyList()
        val places = places()
        val columns = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.VOLUME_NAME,
        )
        val out = ArrayList<BoxPicture>()
        query(
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, null,
            arrayOf(MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED), BoxFiles.MOST_PICTURES,
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val name = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val taken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val added = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val bucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val folder = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val volume = c.getColumnIndexOrThrow(MediaStore.Images.Media.VOLUME_NAME)
            while (c.moveToNext()) {
                val photoId = c.getLong(id)
                val vol = c.text(volume)
                out += BoxPicture(
                    id = photoId,
                    name = c.text(name).substringBeforeLast('.'),
                    takenMs = if (c.isNull(taken)) 0 else c.getLong(taken),
                    addedS = if (c.isNull(added)) 0 else c.getLong(added),
                    folder = c.text(folder),
                    folderId = "$vol/${c.text(bucket)}",
                    place = places[vol] ?: USB,
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(vol.ifBlank { MediaStore.VOLUME_EXTERNAL }), photoId).toString(),
                )
            }
        }
        // newest first by when it was taken, else when the box first listed it
        return out.sortedByDescending { it.takenMs.takeIf { t -> t > 0 } ?: (it.addedS * 1000) }
    }

    /** Newest first ([sortBy], falling), at most [limit] (Android 11 and later take the limit only this way). */
    private fun query(uri: Uri, columns: Array<String>, where: String?, sortBy: Array<String>, limit: Int): Cursor? {
        val args = Bundle().apply {
            if (where != null) putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, sortBy)
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        // a drive pulled out while it is read, or a box whose list answers oddly: nothing shown, never a crash
        return runCatching { resolver.query(uri, columns, args, null) }.getOrNull()
    }

    /**
     * Each storage's words: the box's own is "This box", a drive its own name as Android gives it ("SanDisk USB drive"),
     * else "USB drive".
     */
    private fun places(): Map<String, String> = runCatching {
        val storage = app.getSystemService(StorageManager::class.java)
        storage.storageVolumes.mapNotNull { v ->
            val name = v.mediaStoreVolumeName ?: return@mapNotNull null
            name to (if (v.isPrimary) BOX else v.getDescription(app)?.takeIf { it.isNotBlank() } ?: USB)
        }.toMap() + (MediaStore.VOLUME_EXTERNAL_PRIMARY to BOX)
    }.getOrDefault(mapOf(MediaStore.VOLUME_EXTERNAL_PRIMARY to BOX))

    private fun Cursor.text(i: Int): String = if (isNull(i)) "" else getString(i).orEmpty()

    companion object {
        const val BOX = "This box"
        const val USB = "USB drive"

        /** What Android writes where a song's tags have no artist. */
        private const val UNKNOWN = "<unknown>"

        /** The leave that reads the box's music ([music]) or photos: apart from Android 13 on, one before. */
        fun permission(music: Boolean): String = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                if (music) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_MEDIA_IMAGES
            else -> Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
}
