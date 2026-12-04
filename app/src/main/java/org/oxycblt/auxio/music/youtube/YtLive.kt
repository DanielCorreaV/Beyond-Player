package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.util.concurrent.ConcurrentHashMap

/** Live broadcasts ("stations") cannot be played like a song: they are opened in YouTube Music. */
object YtLive {
    private val known = ConcurrentHashMap<String, Boolean>()

    /** True when the video is a live broadcast, false when it is not, null when it could not be found out. Blocking. */
    fun check(videoId: String): Boolean? {
        known[videoId]?.let { return it }
        val live = YtFastResolve.isLive(videoId) ?: return null
        known[videoId] = live
        return live
    }

    /** Tells the person and opens the broadcast in YouTube Music (or the browser). Main thread. */
    fun announce(context: Context, videoId: String) {
        val app = context.applicationContext
        Toast.makeText(app, "Es una transmisión en vivo: se abre en YouTube Music", Toast.LENGTH_LONG).show()
        try {
            app.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/watch?v=" + videoId))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            // No app can open it: the message already said what it is.
        }
    }
}
