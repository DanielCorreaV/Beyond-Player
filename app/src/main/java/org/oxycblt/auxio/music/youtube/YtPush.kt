package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps the playlists of the app, in their streaming songs, also in the YouTube Music account.
 * What was last sent is remembered per playlist, so only the differences go out. Never deletes anything there.
 */
object YtPush {
    private const val FILE = "beyond_ui"
    private const val STATE = "push_state"
    private const val ENABLED = "sync_lists"
    private const val PER_RUN = 12
    private val busy = AtomicBoolean(false)
    @Volatile private var again: Pair<Context, List<Mirror>>? = null

    /** A playlist of the app: its id, name and the video ids of its streaming songs, in order. */
    class Mirror(val uid: String, val name: String, val ids: List<String>)

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply()
    }

    /** The playlists as they are now. Called whenever the library changes; runs later, in the background. */
    fun submit(context: Context, lists: List<Mirror>) {
        if (!enabled(context)) return
        again = context.applicationContext to lists
        if (!busy.compareAndSet(false, true)) return
        thread(name = "yt-push") {
            try {
                // Several changes in a row become one pass.
                Thread.sleep(4000)
                while (true) {
                    val job = again ?: break
                    again = null
                    run(job.first, job.second)
                }
            } catch (e: Exception) {
                Log.d("YtStream", "YT lists: ${e.message}")
            } finally {
                busy.set(false)
            }
            again?.let { submit(it.first, it.second) }
        }
    }

    private fun ids(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }

    private fun run(context: Context, lists: List<Mirror>) {
        if (YtSession.authHeaders() == null) return
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val state = JSONObject(prefs.getString(STATE, "{}"))
        fun save() = prefs.edit().putString(STATE, state.toString()).apply()
        // Lists that no longer exist are forgotten here; the copy in the account stays.
        if (lists.isNotEmpty()) {
            val alive = lists.map { it.uid }.toSet()
            val gone = state.keys().asSequence().filter { it !in alive }.toList()
            if (gone.isNotEmpty()) {
                gone.forEach { state.remove(it) }
                save()
            }
        }
        var work = 0
        for (m in lists) {
            if (work >= PER_RUN) break
            val st = state.optJSONObject(m.uid)
            if (st == null) {
                if (m.ids.isEmpty()) continue
                work++
                val entry = JSONObject().put("name", m.name).put("ids", JSONArray(m.ids)).put("fails", 0)
                val link = YouTubeLinkStore.from(context).getByPlaylist(m.uid)
                try {
                    if (link != null) {
                        // Came from YouTube: it is there already, only follow the changes from now on.
                        entry.put("remote", link.ytId)
                    } else {
                        entry.put("remote", YtExplore.createPlaylist(m.name, m.ids))
                        Log.d("YtStream", "YT list '${m.name}' created in the account")
                    }
                    state.put(m.uid, entry)
                    save()
                } catch (e: Exception) {
                    Log.d("YtStream", "YT list '${m.name}' waits: ${e.message}")
                }
                continue
            }
            if (st.optBoolean("dead")) continue
            val remote = st.getString("remote")
            val pushed = ids(st.optJSONArray("ids"))
            val added = m.ids.filter { it !in pushed }
            // A song that was downloaded is no longer a streaming song of the list, but it is still in it.
            val removed =
                pushed.filter { it !in m.ids && YtDownloadIndex.get(context, it) == null }
            val renamed = m.name != st.optString("name")
            if (added.isEmpty() && removed.isEmpty() && !renamed) continue
            work++
            try {
                val actions = JSONArray()
                if (renamed) {
                    actions.put(
                        JSONObject().put("action", "ACTION_SET_PLAYLIST_NAME").put("playlistName", m.name)
                    )
                }
                for (id in added) {
                    actions.put(
                        JSONObject()
                            .put("action", "ACTION_ADD_VIDEO")
                            .put("addedVideoId", id)
                            .put("dedupeOption", "DEDUPE_OPTION_SKIP")
                    )
                }
                if (removed.isNotEmpty()) {
                    val sets = YtExplore.playlistSetIds(remote)
                    for (id in removed) {
                        val set = sets[id] ?: continue
                        actions.put(
                            JSONObject()
                                .put("action", "ACTION_REMOVE_VIDEO")
                                .put("removedVideoId", id)
                                .put("setVideoId", set)
                        )
                    }
                }
                if (actions.length() > 0) YtExplore.editPlaylist(remote, actions)
                Log.d("YtStream", "YT list '${m.name}': +${added.size} -${removed.size}")
                st.put("name", m.name)
                st.put("ids", JSONArray(m.ids + pushed.filter { it !in m.ids && it !in removed }))
                st.put("fails", 0)
                save()
            } catch (e: Exception) {
                val fails = st.optInt("fails") + 1
                st.put("fails", fails)
                if (fails >= 3) st.put("dead", true)
                save()
                Log.d("YtStream", "YT list '${m.name}' not updated ($fails): ${e.message}")
            }
        }
    }
}
