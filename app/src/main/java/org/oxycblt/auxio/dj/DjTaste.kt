package org.oxycblt.auxio.dj

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.oxycblt.auxio.stats.ListenLog

/**
 * What the DJ knows about your taste: a score per artist and per genre, and when each song was last played.
 * Listening raises the scores, a heart raises them more, skipping a song early lowers them. Stays on the phone.
 */
object DjTaste {
    private const val FILE = "beyond_dj"
    private const val KEY = "taste_v1"
    private const val DAY = 24L * 60 * 60 * 1000

    private class Data {
        val artists = HashMap<String, Double>()
        val genres = HashMap<String, Double>()
        val cool = HashMap<String, Long>()
        var plays = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    @Volatile private var data: Data? = null

    fun key(name: String) = name.trim().lowercase()

    private fun get(context: Context): Data =
        data ?: synchronized(lock) { data ?: read(context.applicationContext).also { data = it } }

    private fun read(context: Context): Data {
        val d = Data()
        val text = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
        if (text != null) {
            try {
                val o = JSONObject(text)
                d.plays = o.optInt("plays")
                fun fill(name: String, into: HashMap<String, Double>) {
                    val m = o.optJSONObject(name) ?: return
                    for (k in m.keys()) into[k] = m.getDouble(k)
                }
                fill("artists", d.artists)
                fill("genres", d.genres)
                val c = o.optJSONObject("cool")
                if (c != null) for (k in c.keys()) d.cool[k] = c.getLong(k)
            } catch (e: Exception) {
                // A damaged profile starts again from the statistics below.
                d.artists.clear()
                d.genres.clear()
                d.cool.clear()
                d.plays = 0
            }
            return d
        }
        // First time: learn from what the statistics already hold.
        for (p in ListenLog.loadAll(context)) {
            bump(d.artists, key(p.artist), 1.0)
            bump(d.genres, key(p.genre), 0.5)
            d.cool[p.key] = p.t
            d.plays++
        }
        return d
    }

    private fun bump(map: HashMap<String, Double>, k: String, by: Double) {
        if (k.isEmpty()) return
        map[k] = ((map[k] ?: 0.0) + by).coerceIn(-10.0, 60.0)
    }

    private fun save(context: Context, d: Data) {
        val o = JSONObject()
        o.put("plays", d.plays)
        o.put("artists", JSONObject(d.artists as Map<*, *>))
        o.put("genres", JSONObject(d.genres as Map<*, *>))
        o.put("cool", JSONObject(d.cool as Map<*, *>))
        context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, o.toString())
            .apply()
    }

    private fun change(context: Context, block: (Data) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            try {
                val d = get(app)
                synchronized(lock) {
                    block(d)
                    // Old rests are forgotten.
                    if (d.cool.size > 3000) {
                        val limit = System.currentTimeMillis() - 30 * DAY
                        d.cool.entries.removeAll { it.value < limit }
                    }
                    save(app, d)
                }
            } catch (e: Exception) {
                // One change lost.
            }
        }
    }

    /** A song counted as listened to (30 s). */
    fun played(context: Context, songKey: String, artist: String, genre: String) =
        change(context) { d ->
            bump(d.artists, key(artist), 1.0)
            bump(d.genres, key(genre), 0.5)
            d.cool[songKey] = System.currentTimeMillis()
            d.plays++
        }

    /** A song the person cut short. */
    fun skipped(context: Context, songKey: String, artist: String, genre: String) =
        change(context) { d ->
            bump(d.artists, key(artist), -1.5)
            bump(d.genres, key(genre), -0.5)
            d.cool[songKey] = System.currentTimeMillis()
        }

    /** A heart (or an "Otra así"). */
    fun liked(context: Context, artist: String, genre: String) =
        change(context) { d ->
            bump(d.artists, key(artist), 3.0)
            bump(d.genres, key(genre), 1.0)
        }

    fun plays(context: Context): Int = get(context).plays

    /** Songs listened to since midnight. */
    fun listensToday(context: Context): Int {
        val c = java.util.Calendar.getInstance()
        c.set(java.util.Calendar.HOUR_OF_DAY, 0)
        c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0)
        c.set(java.util.Calendar.MILLISECOND, 0)
        val start = c.timeInMillis
        return get(context).cool.values.count { it >= start }
    }

    fun artist(context: Context, name: String): Double = get(context).artists[key(name)] ?: 0.0

    fun genre(context: Context, name: String): Double = get(context).genres[key(name)] ?: 0.0

    fun lastPlayed(context: Context, songKey: String): Long = get(context).cool[songKey] ?: 0L

    /** Artists with a score (lower case): the ones the DJ has already learnt something about. */
    fun knownArtists(context: Context): Set<String> =
        get(context).artists.filter { it.value != 0.0 }.keys.toSet()
}
