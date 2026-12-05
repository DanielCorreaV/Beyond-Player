package org.oxycblt.auxio.dj

import android.content.Context
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import org.oxycblt.auxio.music.resolve

/**
 * The songs of the mixes that are queued and why each was picked, so the DJ knows what to say about them. A mix has
 * a theme; when it is about to end the next mix is prepared, with the same theme or a new one.
 */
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
        /** Number of the mix, from 1. */
        val mix: Int = 1,
        /** Index of the song where the DJ comments in the middle of the mix. */
        val mid: Int = 5,
        val theme: DjMix.Theme? = null,
        val prevTheme: DjMix.Theme? = null,
        /** The theme goes on from the previous mix. */
        val similar: Boolean = false,
    )

    private val map = ConcurrentHashMap<String, Entry>()
    private val rnd = Random()
    private var mixCount = 0
    private var lastTheme: DjMix.Theme? = null
    private var requested = false

    /** Called (main thread) when the mix is about to end: the next one should be built and queued. */
    var onNeedMore: (() -> Unit)? = null

    private fun keyOf(pick: DjMix.Pick): String =
        when (pick) {
            is DjMix.Pick.Local -> DjMix.keyOf(pick.song)
            is DjMix.Pick.Cloud -> "yt:" + pick.track.videoId
        }

    fun isDiscovery(why: String) = why == "radio" || why == "likes" || why == "popular"

    fun reset() {
        map.clear()
        mixCount = 0
        lastTheme = null
        requested = false
        onNeedMore = null
    }

    fun currentTheme(): DjMix.Theme? = lastTheme

    fun pendingKeys(): Set<String> = map.keys.toSet()

    fun requestFailed() {
        DjVoice.log("no pude armar el siguiente mix")
        requested = false
    }

    /** With the last songs of the latest mix coming up, asks for the next mix (once). */
    fun maybeRequestMore(e: Entry) {
        if (e.mix == mixCount && e.index >= e.total - 4 && !requested) {
            val f = onNeedMore ?: return
            requested = true
            DjVoice.log("pido el siguiente mix")
            f()
        }
    }

    /** A new mix joins the queue. */
    fun add(context: Context, picks: List<DjMix.Pick>, theme: DjMix.Theme, continued: Boolean) {
        val mixNo = ++mixCount
        val prev = lastTheme
        lastTheme = theme
        requested = false
        val nDisc = picks.count { isDiscovery(it.why) }
        val cold = DjTaste.plays(context) < 30
        val mid = (picks.size / 2 - 1 + rnd.nextInt(2)).coerceIn(1, maxOf(1, picks.size - 1))
        val similar = prev != null && continued && (prev.key == theme.key || prev.kind == theme.kind)
        DjVoice.log("mix " + mixNo + " listo: " + picks.size + " canciones, tema: " + theme.label + (if (similar) " (sigue)" else ""))
        picks.forEachIndexed { i, p ->
            var genre = ""
            var year = 0
            var dur = 0L
            try {
                if (p is DjMix.Pick.Local) {
                    genre = p.song.genres.firstOrNull()?.name?.resolve(context).orEmpty()
                    if (genre.lowercase().let { it.contains("desconoc") || it.contains("unknown") }) genre = ""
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
                Entry(
                    p.why,
                    if (p is DjMix.Pick.Cloud) p.seed else "",
                    i,
                    picks.size,
                    picks.size - nDisc,
                    nDisc,
                    cold,
                    genre,
                    year,
                    dur,
                    mixNo,
                    mid,
                    theme,
                    prev,
                    similar,
                )
        }
    }

    /** Looks at an entry without using it up. */
    fun peek(key: String): Entry? = map[key]

    /** What is known of a song of the mix, once: the DJ talks about each song only one time. */
    fun take(key: String): Entry? = map.remove(key)
}
