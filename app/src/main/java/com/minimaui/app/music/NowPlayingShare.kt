package com.minimaui.app.music

import android.content.Context
import android.content.Intent
import java.io.File

/**
 * What MinimaUI Music is playing, shared with the launcher (which runs in another process): a small file holds the title while
 * a song plays (read when the launcher's status pill appears), and a broadcast to this app only says when it changes.
 */
object NowPlayingShare {
    const val ACTION = "com.minimaui.app.music.NOW_PLAYING"
    const val EXTRA_TITLE = "title"
    private const val FILE = "now_playing"

    /** [title] is playing (null: nothing is). */
    fun publish(context: Context, title: String?) {
        val file = File(context.filesDir, FILE)
        runCatching { if (title != null) file.writeText(title) else file.delete() }
        context.sendBroadcast(Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA_TITLE, title))
    }

    fun read(context: Context): String? = runCatching { File(context.filesDir, FILE).takeIf { it.exists() }?.readText() }.getOrNull()
}
