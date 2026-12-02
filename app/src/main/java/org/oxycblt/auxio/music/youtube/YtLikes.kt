package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sends the hearts you give in the app to your YouTube Music account. What could not be sent
 * (no signal, signed out) waits in a small list and goes out later; the last change per song wins.
 */
object YtLikes {
    private const val FILE = "beyond_ui"
    private const val QUEUE = "like_queue"
    private const val ENABLED = "sync_likes"
    private val busy = AtomicBoolean(false)
    private val lock = Any()

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply()
    }

    /** A heart was given ([liked] true) or removed on a song. */
    fun push(context: Context, videoId: String, liked: Boolean) {
        if (!enabled(context)) return
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        synchronized(lock) {
            val old = JSONArray(prefs.getString(QUEUE, "[]"))
            val next = JSONArray()
            for (i in 0 until old.length()) {
                val o = old.getJSONObject(i)
                if (o.getString("id") != videoId) next.put(o)
            }
            next.put(JSONObject().put("id", videoId).put("liked", liked))
            prefs.edit().putString(QUEUE, next.toString()).apply()
        }
        flush(context)
    }

    /** Send what is waiting. Safe to call whenever: it does nothing when there is nothing to do. */
    fun flush(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (prefs.getString(QUEUE, "[]") == "[]") return
        if (!busy.compareAndSet(false, true)) return
        thread(name = "yt-likes") {
            try {
                if (YtSession.authHeaders() == null) return@thread
                var sent = false
                while (true) {
                    val first =
                        synchronized(lock) {
                            JSONArray(prefs.getString(QUEUE, "[]")).optJSONObject(0)
                        } ?: break
                    val id = first.getString("id")
                    val liked = first.getBoolean("liked")
                    try {
                        YtExplore.setLike(id, liked)
                    } catch (e: Exception) {
                        Log.d("YtStream", "YT like of $id waits: ${e.message}")
                        break
                    }
                    Log.d("YtStream", "YT like of $id sent (liked=$liked)")
                    sent = true
                    synchronized(lock) {
                        val old = JSONArray(prefs.getString(QUEUE, "[]"))
                        val next = JSONArray()
                        var skipped = false
                        for (i in 0 until old.length()) {
                            val o = old.getJSONObject(i)
                            // Only the one just sent, and only if it was not changed meanwhile.
                            if (!skipped && o.getString("id") == id && o.getBoolean("liked") == liked) {
                                skipped = true
                            } else {
                                next.put(o)
                            }
                        }
                        prefs.edit().putString(QUEUE, next.toString()).apply()
                    }
                }
                // The liked list kept in memory is old now.
                if (sent) YtExplore.clearCache()
            } catch (e: Exception) {
                Log.d("YtStream", "YT likes: ${e.message}")
            } finally {
                busy.set(false)
            }
        }
    }
}
