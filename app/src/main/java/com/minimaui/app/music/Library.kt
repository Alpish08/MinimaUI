package com.minimaui.app.music

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Song(
    val id: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    /** The folder the file is directly in (e.g. "Rock" for Music/Rock/song.mp3). */
    val folder: String = "Music",
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val mediaId: String get() = id.toString()

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()
        )
        .build()
}

/** The songs in the Music folder (not the UI sounds and ringtones elsewhere on the device), by title. */
fun loadSongs(context: Context): List<Song> {
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.RELATIVE_PATH,
    )
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 30000 AND " +
        "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE 'Music/%'"
    val songs = mutableListOf<Song>()
    context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, null,
        "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE"
    )?.use { c ->
        while (c.moveToNext()) {
            val artist = c.getString(2)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }
            val folder = c.getString(5)?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Music"
            songs += Song(c.getLong(0), c.getString(1) ?: "Unknown", artist, c.getString(3), c.getLong(4), folder)
        }
    }
    return songs
}

private val covers = object : LruCache<Long, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 4
}
private val noCover = HashSet<Long>()

/** The song's embedded artwork, decoded off the main thread at about 480 px; null while loading or if it has none. */
@Composable
fun rememberSongCover(song: Song?): ImageBitmap? {
    val context = LocalContext.current
    val cover by produceState(song?.let { covers.get(it.id) }, song?.id) {
        if (song == null) { value = null; return@produceState }
        value = covers.get(song.id) ?: if (song.id in noCover) null else withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(song.uri, Size(480, 480), null).asImageBitmap() }.getOrNull()
        }.also { if (it != null) covers.put(song.id, it) else noCover += song.id }
    }
    return cover
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
