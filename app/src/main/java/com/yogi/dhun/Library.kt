package com.yogi.dhun

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val dur: Long,
    val folder: String,
    val folderPath: String
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
}

/** What is playing now. Written by PlayerService, read by the screen. */
object Now {
    var queue: List<Song> = emptyList()
    var index = 0
    /** true when music should be sounding (also while a song is still loading) */
    var playing = false
    /** clock time (ms) when the sleep timer stops the music, 0 = off */
    var sleepAt = 0L
    fun cur(): Song? = queue.getOrNull(index)
}

object Library {
    var songs: List<Song> = emptyList()
    var loaded = false

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED

    /** Reads the phone's own music index. Fast, no file scanning. Call off the main thread. */
    @Suppress("DEPRECATION")
    fun load(ctx: Context): List<Song> {
        val out = ArrayList<Song>()
        if (!allowed(ctx)) return out
        try {
            val cols = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA
            )
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                MediaStore.Audio.Media.IS_MUSIC + " != 0", null,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(5) ?: ""
                    val dir = path.substringBeforeLast('/', "")
                    var artist = c.getString(2) ?: ""
                    if (artist.isEmpty() || artist == "<unknown>") artist = "Unknown artist"
                    out.add(
                        Song(
                            c.getLong(0),
                            (c.getString(1) ?: "").ifEmpty { path.substringAfterLast('/') }.ifEmpty { "Song" },
                            artist,
                            c.getString(3) ?: "",
                            c.getLong(4),
                            dir.substringAfterLast('/').ifEmpty { "Music" },
                            dir
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        songs = out
        loaded = true
        return out
    }
}
