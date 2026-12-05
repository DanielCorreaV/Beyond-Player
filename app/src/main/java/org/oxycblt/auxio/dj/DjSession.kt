package org.oxycblt.auxio.dj

import android.content.Context
import org.oxycblt.auxio.music.resolve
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
        val genre: String = "",
        val year: Int = 0,
        val durMs: Long = 0L,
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
            var genre = ""
            var year = 0
            var dur = 0L
            try {
                if (p is DjMix.Pick.Local) {
                    genre = p.song.genres.firstOrNull()?.name?.resolve(context).orEmpty()
                    val d = p.song.album.dates?.resolve(context)
                    year = d?.let { Regex("[0-9]{4}").find(it)?.value?.toIntOrNull() } ?: 0
                    dur = p.song.durationMs
                } else if (p is DjMix.Pick.Cloud) {
                    dur = p.track.durationSec * 1000L
                }
            } catch (e: Exception) {
                // Without the details the DJ just says less about the song.
            }
            map[keyOf(p)] =
                Entry(p.why, if (p is DjMix.Pick.Cloud) p.seed else "", i, picks.size, picks.size - nDisc, nDisc, cold, genre, year, dur)
        }
    }

    /** Looks at an entry without using it up. */
    fun peek(key: String): Entry? = map[key]

    /** What is known of a song of the mix, once: the DJ talks about each song only one time. */
    fun take(key: String): Entry? = map.remove(key)
}
