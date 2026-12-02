package org.oxycblt.auxio.music.youtube

import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What was listened to over streaming: one entry per song with how many times and when. */
object YtHistory {
    data class Entry(
        val id: String,
        val title: String,
        val artist: String,
        val plays: Int,
        val first: Long,
        val last: Long,
    )

    private val entries = LinkedHashMap<String, Entry>()
    private var loaded = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun file(context: Context) = File(context.applicationContext.filesDir, "yt_history.json")

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = file(context)
            if (!f.exists()) return
            val array = JSONArray(f.readText())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val e =
                    Entry(
                        o.getString("id"),
                        o.optString("title"),
                        o.optString("artist"),
                        o.optInt("plays", 1),
                        o.optLong("first", 0),
                        o.optLong("last", 0),
                    )
                entries[e.id] = e
            }
        } catch (e: Exception) {
            // A broken file starts the history over.
        }
    }

    @Synchronized
    fun record(context: Context, id: String, title: String, artist: String) {
        load(context)
        val now = System.currentTimeMillis()
        val old = entries[id]
        entries[id] =
            Entry(
                id,
                title.ifBlank { old?.title.orEmpty() },
                artist.ifBlank { old?.artist.orEmpty() },
                (old?.plays ?: 0) + 1,
                old?.first ?: now,
                now,
            )
        save(context)
    }

    /** The most played songs first (ties: the most recent). */
    @Synchronized
    fun top(context: Context, n: Int): List<Entry> {
        load(context)
        return entries.values.sortedWith(compareByDescending<Entry> { it.plays }.thenByDescending { it.last }).take(n)
    }

    /** The last played songs first. */
    @Synchronized
    fun recent(context: Context, n: Int): List<Entry> {
        load(context)
        return entries.values.sortedByDescending { it.last }.take(n)
    }

    @Synchronized
    fun lastPlayed(context: Context, id: String): Long? {
        load(context)
        return entries[id]?.last
    }

    @Synchronized
    fun count(context: Context): Int {
        load(context)
        return entries.size
    }

    @Synchronized
    fun clear(context: Context) {
        load(context)
        entries.clear()
        save(context)
    }

    private fun save(context: Context) {
        val array = JSONArray()
        for (e in entries.values) {
            array.put(
                JSONObject()
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("artist", e.artist)
                    .put("plays", e.plays)
                    .put("first", e.first)
                    .put("last", e.last)
            )
        }
        val text = array.toString()
        val f = file(context)
        scope.launch {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(text)
                tmp.renameTo(f)
            } catch (e: Exception) {
                // Kept in memory; written with the next play.
            }
        }
    }
}
