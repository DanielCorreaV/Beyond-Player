package org.oxycblt.auxio.dj

import android.content.Context
import kotlin.math.roundToInt
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.youtube.ExploreGroup
import org.oxycblt.auxio.music.youtube.ExploreItem
import org.oxycblt.auxio.music.youtube.ExploreKind
import org.oxycblt.auxio.music.youtube.YtAutoContinue
import org.oxycblt.auxio.music.youtube.YtExplore
import org.oxycblt.auxio.music.youtube.YtSession
import org.oxycblt.auxio.music.youtube.YtTrack
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * The DJ's choice of songs. Mostly what you probably like, and some to discover: the share of discovery is
 * high while it knows little about you and goes down to 30% as it learns, never lower.
 */
object DjMix {
    const val MENU_ID = 0x0D1A0001
    private const val DAY = 24L * 60 * 60 * 1000

    /** One song of the mix, with the reason it was picked ([why]: fav, top, lib, likes, radio, popular). */
    sealed class Pick(val why: String) {
        class Local(val song: Song, why: String) : Pick(why)

        class Cloud(val track: YtTrack, why: String, val seed: String = "") : Pick(why)
    }

    /** The key a song has in the statistics: yt:ID for songs from the internet, its id otherwise. */
    fun keyOf(song: Song): String =
        if (song.uri.scheme == "yt") "yt:" + song.uri.toString().removePrefix("yt://")
        else song.uid.toString()

    val SOURCES = listOf("Mixto", "Solo del teléfono", "Solo de internet")

    /** Where the music of the mix comes from: 0 mixed, 1 only the phone, 2 only the internet. */
    fun source(context: Context): Int =
        context.applicationContext.getSharedPreferences("beyond_dj", Context.MODE_PRIVATE).getInt("source", 0).coerceIn(0, 2)

    val SHORT = listOf("Mixto", "Teléfono", "Internet")

    fun setSource(context: Context, value: Int) {
        context.applicationContext.getSharedPreferences("beyond_dj", Context.MODE_PRIVATE).edit().putInt("source", value.coerceIn(0, 2)).apply()
    }

    fun cycleSource(context: Context): String {
        val next = (source(context) + 1) % SOURCES.size
        context.applicationContext.getSharedPreferences("beyond_dj", Context.MODE_PRIVATE).edit().putInt("source", next).apply()
        return SOURCES[next]
    }

    /** True when the phone has a working internet connection (true too when it cannot be known). */
    fun isOnline(context: Context): Boolean =
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (e: Exception) {
            true
        }

    /** Share of discovery (percent) after [plays] listens: 80 at the start, 30 from about 200 on. */
    fun explorePercent(plays: Int): Int =
        (30 + 50 * (1.0 - (plays / 200.0).coerceAtMost(1.0))).roundToInt()

    /** What a mix is about: [kind] (seed, genre, likes, fav, popular, mixed), the [label] that fits "va de ..." and a [key]. */
    class Theme(val kind: String, val label: String, val key: String)

    /** The theme of a mix, from what it is made of. */
    fun themeOf(context: Context, picks: List<Pick>): Theme {
        val radio = picks.filterIsInstance<Pick.Cloud>().filter { it.why == "radio" && it.seed.isNotBlank() }
        val seedTop = radio.groupBy { it.seed }.maxByOrNull { it.value.size }
        if (seedTop != null && seedTop.value.size >= 3) {
            return Theme("seed", "cosas cerca de " + DjScript.speakableArtist(seedTop.key, "tus favoritos"), DjTaste.key(seedTop.key))
        }
        // No genre themes: YouTube Music has no genre and unknown ones all looked the same.

        if (picks.count { it.why == "likes" || it.why == "mylikes" } >= 4) {
            return Theme("likes", "tus Me gusta de YouTube Music", "likes")
        }
        if (picks.count { it.why == "fav" || it.why == "top" } >= 5) return Theme("fav", "lo que más pones", "fav")
        if (picks.count { it.why == "popular" } >= 3) return Theme("popular", "lo que suena ahora", "popular")
        return Theme("mixed", "un poco de todo", "mixed")
    }

    private fun artistOf(context: Context, song: Song) =
        song.artists.firstOrNull()?.name?.resolve(context).orEmpty()

    

    private val likedItem =
        ExploreItem(ExploreKind.PLAYLIST, "Me gusta", "", "", null, browseId = "VLLM")

    private fun likes(): List<YtTrack> =
        try {
            if (YtSession.authHeaders() == null) emptyList()
            else (YtExplore.peekDetail(likedItem) ?: YtExplore.detail(likedItem, null)).tracks
        } catch (e: Exception) {
            L.w("DJ: no likes: " + e.message)
            emptyList()
        }

    private fun radio(videoId: String): List<YtTrack> =
        try {
            YtExplore.detail(
                    ExploreItem(ExploreKind.PLAYLIST, "", "", "", null, playlistId = "RDAMVM" + videoId),
                    null,
                )
                .tracks
        } catch (e: Exception) {
            L.w("DJ: no radio for " + videoId + ": " + e.message)
            emptyList()
        }

    private fun popular(): List<YtTrack> {
        val out = ArrayList<YtTrack>()
        for (group in listOf(ExploreGroup.CHARTS, ExploreGroup.TRENDING)) {
            try {
                for (section in YtExplore.load(group, null)) {
                    for (item in section.items) {
                        if (item.kind == ExploreKind.SONG) item.toTrack()?.let { out.add(it) }
                    }
                }
            } catch (e: Exception) {
                L.w("DJ: no explore: " + e.message)
            }
            if (out.size >= 30) break
        }
        return out
    }

    /** About [count] songs. Blocking: call from a background dispatcher. Empty when nothing could be found. */
    fun build(
        context: Context,
        library: Collection<Song>,
        favorites: Set<Music.UID>,
        count: Int = 10,
        prev: Theme? = null,
        continueTheme: Boolean = false,
        offline: Boolean = false,
        deadline: Long = Long.MAX_VALUE,
        source: Int = 0,
        anchors: List<Pick> = emptyList(),
    ): List<Pick> {
        val rnd = java.util.Random()
        val plays = DjTaste.plays(context)
        val percent = explorePercent(plays)
        val wantDisc = if (offline) 0 else (count * percent / 100.0).roundToInt().coerceIn(3, count)
        val wantFam = count - wantDisc
        val now = System.currentTimeMillis()
        // The theme: it goes on from the last mix (more as it learns) or changes (more while it explores).
        
        val anchorKeys = anchors.filterIsInstance<Pick.Local>().map { keyOf(it.song) }.toSet()
        val focusArtist =
            anchors.filterIsInstance<Pick.Local>().firstOrNull()?.let { DjTaste.key(artistOf(context, it.song)) }
                ?: (if (prev != null && continueTheme && prev.kind == "seed") prev.key else "")
        val avoidKey = if (prev != null && !continueTheme) prev.key else ""

        // 1. What you probably like, from the library.
        class Scored(val song: Song, val score: Double, val artist: String, val fav: Boolean)
        val scored = ArrayList<Scored>()
        val localPool =
            if (offline) library.filter { it.uri.scheme != "yt" }
            else if (source == 2) library.filter { it.uri.scheme == "yt" }
            else library
        for (song in localPool) {
            if (DjSession.peek(keyOf(song)) != null || keyOf(song) in anchorKeys) continue
            val artist = artistOf(context, song)
            val last = DjTaste.lastPlayed(context, keyOf(song))
            if (last != 0L && now - last < 2 * DAY) continue
            val a = DjTaste.artist(context, artist)
            if (a <= -3.0) continue
            val fav = song.uid in favorites
            val score =
                a + (if (fav) 3.0 else 0.0) + rnd.nextDouble() * 1.5 +
                    (if (focusArtist.isNotEmpty() && DjTaste.key(artist) == focusArtist) 3.0 else 0.0) -
                    (if (avoidKey.isNotEmpty() && DjTaste.key(artist) == avoidKey) 3.0 else 0.0)
            scored.add(Scored(song, score, artist, fav))
        }
        scored.sortByDescending { it.score }
        val fam = ArrayList<Pick>()
        val perArtist = HashMap<String, Int>()
        for (c in scored) {
            if (fam.size >= wantFam) break
            val k = DjTaste.key(c.artist)
            if ((perArtist[k] ?: 0) >= 2) continue
            perArtist[k] = (perArtist[k] ?: 0) + 1
            val why = if (c.fav) "fav" else if (DjTaste.artist(context, c.artist) >= 3.0) "top" else "lib"
            fam.add(Pick.Local(c.song, why))
        }

        val have = HashSet<String>()
        for (k in DjSession.pendingKeys()) if (k.startsWith("yt:")) have.add(k.removePrefix("yt:"))
        for (song in library) {
            if (song.uri.scheme == "yt") have.add(song.uri.toString().removePrefix("yt://"))
        }
        val libArtists = HashSet<String>()
        for (song in library) libArtists.add(DjTaste.key(artistOf(context, song)))

        // No internet and few songs: whatever is on the phone fills the mix, rules aside.
        if (offline && fam.size < count) {
            val chosen = HashSet<Song>()
            for (p in fam) if (p is Pick.Local) chosen.add(p.song)
            for (song in localPool.shuffled(rnd)) {
                if (fam.size >= count) break
                if (song in chosen || DjSession.peek(keyOf(song)) != null) continue
                fam.add(Pick.Local(song, "lib"))
            }
        }
        // Little in the library: the Likes of the account fill the familiar part.
        var likedTracks: List<YtTrack>? = null
        if (!offline && fam.size < wantFam) {
            likedTracks = likes().shuffled(rnd)
            for (t in likedTracks) {
                if (fam.size >= wantFam) break
                val last = DjTaste.lastPlayed(context, "yt:" + t.videoId)
                if (last != 0L && now - last < 2 * DAY) continue
                if (have.add(t.videoId)) fam.add(Pick.Cloud(t, "mylikes"))
            }
        }

        // 2. To discover: the radio of songs you like, then the Likes, then the Explore charts.
        val disc = ArrayList<Pick>()
        val discArtists = HashMap<String, Int>()
        fun addDisc(t: YtTrack, why: String, seed: String, onlyNew: Boolean): Boolean {
            if (t.videoId in have) return false
            val k = DjTaste.key(t.artist)
            if (onlyNew && (k in libArtists || k in DjTaste.knownArtists(context))) return false
            if ((discArtists[k] ?: 0) >= 2) return false
            have.add(t.videoId)
            discArtists[k] = (discArtists[k] ?: 0) + 1
            disc.add(Pick.Cloud(t, why, seed))
            return true
        }
        val seeds: List<Pick> = if (offline) emptyList() else if (anchors.isNotEmpty()) anchors.take(2) + fam.take(1) else fam.take(3)
        val radios = ArrayList<Pair<String, List<YtTrack>>>()
        // The radios are asked all at once; one that is slow is left out after 8 seconds.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(maxOf(1, seeds.size))
        try {
            val jobs =
                seeds.map { seed ->
                    val mine = HashSet(have)
                    pool.submit(
                        java.util.concurrent.Callable<Pair<String, List<YtTrack>>> {
                            when (seed) {
                                is Pick.Local ->
                                    artistOf(context, seed.song) to YtAutoContinue.nextTracks(context, seed.song, mine)
                                is Pick.Cloud -> seed.track.artist to radio(seed.track.videoId)
                            }
                        }
                    )
                }
            for (j in jobs) {
                try {
                    radios.add(j.get(maxOf(500L, minOf(8000L, deadline - System.currentTimeMillis())), java.util.concurrent.TimeUnit.MILLISECONDS))
                } catch (e: Exception) {
                    L.w("DJ: radio skipped: " + e.message)
                }
            }
        } finally {
            pool.shutdown()
        }
        for (onlyNew in listOf(true, false)) {
            for ((seedArtist, tracks) in radios) {
                for (t in tracks) {
                    if (disc.size >= wantDisc + 2) break
                    addDisc(t, "radio", seedArtist, onlyNew)
                }
            }
        }
        if (disc.size < wantDisc) {
            for (t in (likedTracks ?: (if (System.currentTimeMillis() < deadline) likes() else emptyList())).shuffled(rnd)) {
                if (disc.size >= wantDisc) break
                addDisc(t, "likes", "", false)
            }
        }
        if (disc.size < wantDisc) {
            for (t in (if (System.currentTimeMillis() < deadline) popular() else emptyList()).shuffled(rnd)) {
                if (disc.size >= wantDisc) break
                addDisc(t, "popular", "", false)
            }
        }

        // 3. Put them together: the discoveries spread out, not one after another.
        val nDisc = minOf(disc.size, maxOf(wantDisc, count - fam.size))
        val nFam = minOf(fam.size, count - nDisc)
        val n = nDisc + nFam
        if (n == 0) return emptyList()
        val slot = BooleanArray(n)
        for (k in 0 until nDisc) {
            var pos = (((k + 0.5) * n) / nDisc).toInt() + rnd.nextInt(3) - 1
            if (pos == 0 && nFam > 0) pos = 1
            pos = pos.coerceIn(0, n - 1)
            while (slot[pos]) pos = (pos + 1) % n
            slot[pos] = true
        }
        val out = ArrayList<Pick>()
        var f = 0
        var d = 0
        for (i in 0 until n) {
            if (slot[i] && d < nDisc) out.add(disc[d++]) else if (f < nFam) out.add(fam[f++])
            else if (d < nDisc) out.add(disc[d++])
        }
        L.d("DJ mix: " + out.size + " songs, " + nDisc + " to discover (" + percent + "% wanted, " + plays + " listens)")
        return out
    }
}
