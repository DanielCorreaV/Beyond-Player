package org.oxycblt.auxio.dj

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/** The songs of the mix that is playing and why each was picked, so the DJ knows what to say about them. */
object DjSession {
    class Entry(
        val why: String,
        val seed: String,
        val index: Int,
        val total: Int,
        val nFam: Int,
        val nDisc: Int,
        val cold: Boolean,
    )

    private val map = ConcurrentHashMap<String, Entry>()

    private fun keyOf(pick: DjMix.Pick): String =
        when (pick) {
            is DjMix.Pick.Local -> DjMix.keyOf(pick.song)
            is DjMix.Pick.Cloud -> "yt:" + pick.track.videoId
        }

    fun isDiscovery(why: String) = why == "radio" || why == "likes" || why == "popular"

    fun start(context: Context, picks: List<DjMix.Pick>) {
        map.clear()
        val nDisc = picks.count { isDiscovery(it.why) }
        val cold = DjTaste.plays(context) < 30
        picks.forEachIndexed { i, p ->
            map[keyOf(p)] = Entry(p.why, if (p is DjMix.Pick.Cloud) p.seed else "", i, picks.size, picks.size - nDisc, nDisc, cold)
        }
    }

    /** What is known of a song of the mix, once: the DJ talks about each song only one time. */
    fun take(key: String): Entry? = map.remove(key)
}
