/*
 * Copyright (c) 2021 Auxio Project
 * MusicViewModel.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.music

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay

import kotlinx.coroutines.withContext

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.ListSettings
import org.oxycblt.auxio.music.youtube.NewPipePlaylistSource
import org.oxycblt.auxio.music.youtube.RemotePlaylistException
import org.oxycblt.auxio.music.youtube.RemotePlaylistSource
import org.oxycblt.auxio.music.youtube.SongMatcher
import org.oxycblt.auxio.music.youtube.YouTubeImportItem
import org.oxycblt.auxio.music.youtube.YouTubeImportResult
import org.oxycblt.auxio.music.youtube.YouTubeLink
import org.oxycblt.auxio.music.youtube.YouTubeLinkStore
import org.oxycblt.auxio.music.youtube.YouTubePlaylistSyncer
import org.oxycblt.auxio.music.youtube.YtLibrary
import org.oxycblt.auxio.music.youtube.YtStreamResolver

import org.oxycblt.auxio.music.youtube.YtTrack

import org.oxycblt.auxio.music.youtube.parsePlaylistId
import org.oxycblt.auxio.util.Event
import org.oxycblt.auxio.util.MutableEvent
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.playlist.ExportConfig
import org.oxycblt.musikr.playlist.ExternalPlaylistManager
import timber.log.Timber as L

/**
 * A [ViewModel] providing data specific to the music loading process.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@HiltViewModel
class MusicViewModel
@Inject
constructor(
    @ApplicationContext context: Context,
    private val listSettings: ListSettings,
    private val musicRepository: MusicRepository,
) : ViewModel(), MusicRepository.UpdateListener, MusicRepository.IndexingListener {
    private val appContext = context
    private val externalPlaylistManager = ExternalPlaylistManager.from(context)

    private val youTubeLinks = YouTubeLinkStore.from(context)
    // Swappable: anything implementing RemotePlaylistSource can replace NewPipe.
    private val youTubeSource: RemotePlaylistSource = NewPipePlaylistSource()
    private val youTubeSyncer = YouTubePlaylistSyncer(musicRepository, youTubeLinks, youTubeSource)
    private var youTubeImportRunning = false

    private val favoritesName = context.getString(R.string.lbl_favorites_playlist)

    /** The [Music.UID]s of the songs in the default "liked songs" playlist. */
    val favoriteUids: StateFlow<Set<Music.UID>>
        field = MutableStateFlow<Set<Music.UID>>(emptySet())

    private val _indexingState = MutableStateFlow<IndexingState?>(null)

    /** The current music loading state, or null if no loading is going on. */
    val indexingState: StateFlow<IndexingState?> = _indexingState

    /** [Statistics] about the last completed music load. */
    val statistics: StateFlow<Statistics?>
        field = MutableStateFlow<Statistics?>(null)

    /**
     * A [PlaylistDecision] command that is awaiting a view capable of responding to it. Null if
     * none currently.
     */
    val playlistDecision: Event<PlaylistDecision>
        field = MutableEvent<PlaylistDecision>()

    val playlistMessage: Event<PlaylistMessage>
        field = MutableEvent<PlaylistMessage>()

    /** Summary of the last YouTube Music import, awaiting a view to show it. */
    val youTubeImportResult: Event<YouTubeImportResult>
        field = MutableEvent<YouTubeImportResult>()

    /** Which link is being read right now (current, total), for the progress dialog. */
    val youTubeProgress: StateFlow<Pair<Int, Int>>
        field = MutableStateFlow(0 to 0)

    /** True while a YouTube Music import is reading from the network. */
    val youTubeImporting: StateFlow<Boolean>
        field = MutableStateFlow(false)

    private var pendingYt: Pair<String, (Song) -> Unit>? = null
    private var pendingYtAt = 0L


    /**
     * Adds a YouTube song to the library (metadata only) and hands it over once the library
     * contains it. If it is not there yet the library is refreshed from its cache first.
     */
    fun addYouTubeSong(track: YtTrack, onReady: (Song) -> Unit) {
        if (track.durationSec >= 0) {
            addYouTubeSongNow(track, onReady)
            return
        }
        // No length yet (Explore cards have none): ask for it first, it comes with the stream lookup.
        queueJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            val raw = YtStreamResolver.durationOf(track.videoId)
            // No length and no direct audio: a live broadcast cannot be played like a song.
            if (raw <= 0 && org.oxycblt.auxio.music.youtube.YtLive.check(track.videoId) == true) {
                withContext(Dispatchers.Main) {
                    org.oxycblt.auxio.music.youtube.YtLive.announce(appContext, track.videoId)
                }
                return@launch
            }
            val seconds = raw.coerceAtLeast(0)
            withContext(Dispatchers.Main) {
                addYouTubeSongNow(track.copy(durationSec = seconds), onReady)
            }
        }
    }

    private fun addYouTubeSongNow(track: YtTrack, onReady: (Song) -> Unit) {
        queueJob?.cancel()

        // Not in the library yet: it joins after 30% of it has been played (see the player).
        YtLibrary.stage(track)
        // Ask YouTube for the stream address right now, while the library refreshes.
        // The song starts at once, so no pre-save of its first seconds: it would compete with
        // the player for the same server connection.
        YtStreamResolver.prefetch(Uri.parse("yt://${track.videoId}"))



        findYouTubeSong(track.videoId)?.let {
            onReady(it)
            // Added before covers existed: fetch it in the background and refresh.
            if (it.cover == null) {
                viewModelScope.launch(Dispatchers.IO) {
                    if (YtLibrary.ensureCovers(appContext)) refreshYouTubeLibrary()
                }
            }
            return
        }
        pendingYt = track.videoId to onReady
        pendingYtAt = android.os.SystemClock.elapsedRealtime()
        viewModelScope.launch(Dispatchers.IO) {
            // 1. Play at once: a one-song library built from what the search already knows, with
            //    the small cover its row already downloaded.
            YtLibrary.adoptCover(appContext, track)
            val quick =
                (YtLibrary.remoteSong(appContext, track.videoId)
                    ?: YtLibrary.stagedRemoteSong(appContext, track.videoId))
                    ?.let { musicRepository.quickSong(it) }
            if (quick != null) {
                pendingYt = null
                L.d("YT tap->quick song: ${android.os.SystemClock.elapsedRealtime() - pendingYtAt} ms")
                withContext(Dispatchers.Main) { onReady(quick) }
                // 2. Let the music start before the heavy part.
                delay(2500)
            }
            // 3. The real library (and the full-size cover); the song keeps playing meanwhile.
            // A song that is only staged is not in the library, nothing to rebuild yet.
            if (YtLibrary.contains(track.videoId)) {
                YtLibrary.ensureCovers(appContext)
                refreshYouTubeLibrary()
            }
        }

    }

    private var queueJob: kotlinx.coroutines.Job? = null

    /**
     * Builds songs for [tracks] (without adding them to the library) and hands them over one by one,
     * in order. Used to queue the search results that follow the tapped one.
     */
    fun queueYouTubeSongs(tracks: List<YtTrack>, onEach: (Song) -> Unit) {
        queueJob?.cancel()
        queueJob =
            viewModelScope.launch(Dispatchers.IO) {
                for (original in tracks) {
                    if (
                        original.durationSec < 0 &&
                            YtStreamResolver.durationOf(original.videoId) <= 0 &&
                            org.oxycblt.auxio.music.youtube.YtLive.check(original.videoId) == true
                    ) {
                        continue
                    }
                    val track =
                        if (original.durationSec >= 0) original
                        else
                            original.copy(
                                durationSec =
                                    YtStreamResolver.durationOf(original.videoId).coerceAtLeast(0)
                            )
                    val song =
                        findYouTubeSong(track.videoId)
                            ?: run {
                                YtLibrary.stage(track)
                                YtLibrary.adoptCover(appContext, track)
                                YtLibrary.stagedRemoteSong(appContext, track.videoId)
                                    ?.let { musicRepository.quickSong(it) }
                            }
                            ?: continue
                    withContext(Dispatchers.Main) { onEach(song) }
                }
            }
    }

    /**
     * Queues for download only the songs of [tracks] that are not on the phone yet (matched like the
     * playlist import does, against local files and downloaded songs, never against streamed ones).
     * [onDone] gets how many were already there and how many were queued, on the main thread.
     */
    fun downloadMissing(tracks: List<YtTrack>, onDone: (have: Int, queued: Int) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val local = musicRepository.library?.songs.orEmpty().filter { it.uri.scheme != "yt" }
            val remote =
                tracks.map {
                    org.oxycblt.auxio.music.youtube.RemoteTrack(
                        it.videoId,
                        it.title,
                        it.artist,
                        it.durationSec,
                    )
                }
            val match = org.oxycblt.auxio.music.youtube.SongMatcher.match(remote, local)
            val missingIds = match.missing.mapNotNull { it.videoId }.toSet()
            val missing = tracks.filter { it.videoId in missingIds }
            if (missing.isNotEmpty()) {
                org.oxycblt.auxio.music.youtube.YtDownloadService.enqueueAll(appContext, missing)
            }
            withContext(Dispatchers.Main) { onDone(tracks.size - missing.size, missing.size) }
        }
    }

    /** Takes a streaming song out of the library; whatever is playing keeps playing. */

    fun removeYouTubeSong(videoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            YtLibrary.remove(appContext, videoId)
            refreshYouTubeLibrary()
        }
    }

    /** Rebuild from the saved cache (fast); a full scan only when there is no cache yet. */

    /**
     * Adds the liked songs of the account to the library (as songs to stream). [onDone] gets how many were new and how many
     * there were.
     */
    fun addLikesToLibrary(tracks: List<YtTrack>, onDone: (added: Int, total: Int) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val onPhone =
                try {
                    val local = musicRepository.library?.songs.orEmpty().filter { it.uri.scheme != "yt" }
                    val remote =
                        tracks.map { org.oxycblt.auxio.music.youtube.RemoteTrack(it.videoId, it.title, it.artist, it.durationSec) }
                    val missingIds = org.oxycblt.auxio.music.youtube.SongMatcher.match(remote, local).missing.mapNotNull { it.videoId }.toSet()
                    tracks.filter { it.videoId !in missingIds }.map { it.videoId }.toSet()
                } catch (e: Exception) {
                    emptySet<String>()
                }
            // Songs already on the phone (same check as the lists) are not brought as cloud copies; the rest skip the ones already saved.
            val added = YtLibrary.addAll(tracks.filter { it.videoId !in onPhone })
            if (added > 0) {
                YtLibrary.ensureCovers(appContext)
                refreshYouTubeLibrary()
            }
            withContext(Dispatchers.Main) { onDone(added, tracks.size) }
        }
    }

    /** Saves a cloud song to the library (not only staged) and hands over the library song once it exists. */
    fun saveYouTubeSong(track: YtTrack, onReady: (Song) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val full =
                if (track.durationSec >= 0) track
                else track.copy(durationSec = YtStreamResolver.durationOf(track.videoId).coerceAtLeast(0))
            YtLibrary.add(full)
            YtLibrary.adoptCover(appContext, full)
            YtLibrary.ensureCovers(appContext)
            refreshYouTubeLibrary()
            // The library is rebuilt in the background: wait a few seconds for the song to show up.
            var song = findYouTubeSong(track.videoId)
            var tries = 0
            while (song == null && tries < 20) {
                delay(300)
                song = findYouTubeSong(track.videoId)
                tries++
            }
            if (song != null) withContext(Dispatchers.Main) { onReady(song) }
        }
    }

    private suspend fun refreshYouTubeLibrary() {
        if (!musicRepository.refreshFromCache()) musicRepository.requestIndex(true)
    }

    /** The DJ's mix: about 10 songs, mostly what you like and some to discover. [say] gets a short message (main thread). */
    fun startDjMix(play: org.oxycblt.auxio.playback.PlaybackViewModel, say: (String) -> Unit) {
        org.oxycblt.auxio.dj.DjSession.reset()
        // When a mix is about to end the next one is built and joins the queue: the DJ keeps going.
        org.oxycblt.auxio.dj.DjSession.onNeedMore = { buildDjMix(play, {}, true) }
        org.oxycblt.auxio.dj.DjVoice.warmUp(appContext)
        org.oxycblt.auxio.dj.DjVoice.setPreparing(true)
        buildDjMix(play, say, false)
    }

    /**
     * "Pedir al DJ": a mix built around [songs] (the first ones, in order), with the rest chosen from what they are like.
     * [now] plays it right away; otherwise the songs and the new mix replace what was waiting in the queue.
     */
    fun djRequest(
        play: org.oxycblt.auxio.playback.PlaybackViewModel,
        songs: List<Song>,
        now: Boolean,
        done: (Boolean) -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val library = musicRepository.library?.songs.orEmpty()
            val noNet = !org.oxycblt.auxio.dj.DjMix.isOnline(appContext)
            val src = org.oxycblt.auxio.dj.DjMix.source(appContext)
            val offline = noNet || src == 1
            val anchors = songs.map { org.oxycblt.auxio.dj.DjMix.Pick.Local(it, "request") }
            val keys = songs.map { org.oxycblt.auxio.dj.DjMix.keyOf(it) }.toSet()
            val rest =
                try {
                    org.oxycblt.auxio.dj.DjMix.build(
                        appContext, library, favoriteUids.value, (10 - anchors.size).coerceAtLeast(6), null, false, offline,
                        System.currentTimeMillis() + 6000, src, anchors,
                    )
                } catch (e: Exception) {
                    L.w("DJ request mix failed: ${e.message}")
                    emptyList()
                }
            val picks: List<org.oxycblt.auxio.dj.DjMix.Pick> =
                anchors + rest.filter { p ->
                    val k =
                        when (p) {
                            is org.oxycblt.auxio.dj.DjMix.Pick.Local -> org.oxycblt.auxio.dj.DjMix.keyOf(p.song)
                            is org.oxycblt.auxio.dj.DjMix.Pick.Cloud -> "yt:" + p.track.videoId
                        }
                    k !in keys
                }
            org.oxycblt.auxio.dj.DjVoice.log("pedido: mix de " + picks.size + " canciones (" + (if (now) "de inmediato" else "siguiente") + ")")
            viewModelScope.launch(Dispatchers.IO) {
                kotlinx.coroutines.coroutineScope {
                    picks.filterIsInstance<org.oxycblt.auxio.dj.DjMix.Pick.Cloud>().forEach { p ->
                        p.track.thumbnailUrl?.let { url ->
                            launch { org.oxycblt.auxio.music.youtube.YtCovers.fetch(appContext, url) }
                        }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                val theme = org.oxycblt.auxio.dj.DjMix.themeOf(appContext, picks)
                org.oxycblt.auxio.dj.DjSession.add(appContext, picks, theme, false)
                for (k in keys) org.oxycblt.auxio.dj.DjRequest.mark(k, if (now) "now" else "next")
                if (now) {
                    playDjPicks(play, picks, false)
                } else {
                    play.clearUpcoming()
                    playDjPicks(play, picks, true)
                }
                done(true)
            }
        }
    }

    private class PreparedDj(val picks: List<org.oxycblt.auxio.dj.DjMix.Pick>, val src: Int, val offline: Boolean, val at: Long)

    @Volatile private var preparedDj: PreparedDj? = null
    @Volatile private var preparingDj = false

    /**
     * Gets the first mix ready in the background (the songs, the cover and the stream address of the first one, the voice
     * engine), so "Empezar" does not wait. Cheap to call again: it does nothing when a fresh mix for this source is ready.
     */
    fun prepareDjMix() {
        val src = org.oxycblt.auxio.dj.DjMix.source(appContext)
        val offline = !org.oxycblt.auxio.dj.DjMix.isOnline(appContext) || src == 1
        val cur = preparedDj
        if (preparingDj) return
        if (cur != null && cur.src == src && cur.offline == offline && System.currentTimeMillis() - cur.at < 30 * 60 * 1000L) return
        preparingDj = true
        org.oxycblt.auxio.dj.DjVoice.warmUp(appContext)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var waited = 0
                while (musicRepository.library == null && waited < 30) {
                    delay(1000)
                    waited++
                }
                val library = musicRepository.library?.songs.orEmpty()
                val t0 = android.os.SystemClock.elapsedRealtime()
            var usedPrepared = false
            val picks =
                    try {
                        org.oxycblt.auxio.dj.DjMix.build(appContext, library, favoriteUids.value, 10, null, false, offline, System.currentTimeMillis() + 6000, src)
                    } catch (e: Exception) {
                        L.w("DJ prepare failed: ${e.message}")
                        emptyList()
                    }
                if (picks.isNotEmpty()) {
                    (picks.first() as? org.oxycblt.auxio.dj.DjMix.Pick.Cloud)?.let { p ->
                        try {
                            p.track.thumbnailUrl?.let { org.oxycblt.auxio.music.youtube.YtCovers.fetch(appContext, it) }
                            YtStreamResolver.prefetch(Uri.parse("yt://" + p.track.videoId))
                        } catch (e: Exception) {
                            // The first song just takes a little longer later.
                        }
                    }
                    preparedDj = PreparedDj(picks, src, offline, System.currentTimeMillis())
                    org.oxycblt.auxio.dj.DjVoice.log(
                        "mix preparado: " + picks.size + " canciones en " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms"
                    )
                }
            } catch (e: Exception) {
                L.w("DJ prepare failed: ${e.message}")
            } finally {
                preparingDj = false
            }
        }
    }

    /** The mix prepared earlier, if it is still good for this source and connection (it is used only once). */
    private fun takePreparedDj(src: Int, offline: Boolean, append: Boolean): List<org.oxycblt.auxio.dj.DjMix.Pick>? {
        if (append) return null
        val p = preparedDj ?: return null
        preparedDj = null
        if (p.src != src || p.offline != offline || System.currentTimeMillis() - p.at > 30 * 60 * 1000L) return null
        return p.picks
    }

    private fun buildDjMix(
        play: org.oxycblt.auxio.playback.PlaybackViewModel,
        say: (String) -> Unit,
        append: Boolean,
    ) {
        // While it works, a word now and then so it does not feel stuck.
        val hint =
            if (append) null
            else
                viewModelScope.launch {
                    kotlinx.coroutines.delay(2500)
                    say("Buscando canciones para ti…")
                    kotlinx.coroutines.delay(3500)
                    say("Ya casi, afinando el mix…")
                }
        viewModelScope.launch(Dispatchers.IO) {
            val library = musicRepository.library?.songs.orEmpty()
            val prev = org.oxycblt.auxio.dj.DjSession.currentTheme()
            // The more it explores, the more it changes the theme; as it learns, it stays on one longer.
            val explore = org.oxycblt.auxio.dj.DjMix.explorePercent(org.oxycblt.auxio.dj.DjTaste.plays(appContext))
            val cont = prev != null && java.util.Random().nextInt(100) >= explore
            val noNet = !org.oxycblt.auxio.dj.DjMix.isOnline(appContext)
            val src = org.oxycblt.auxio.dj.DjMix.source(appContext)
            var usedPrepared = false // build: prepared mix used
            // Only the phone: with the source set to the phone, or when there is no connection.
            val offline = noNet || src == 1
            val t0 = android.os.SystemClock.elapsedRealtime()
            val picks =
                try {
                    takePreparedDj(src, offline, append)?.also { usedPrepared = true }
                        ?: org.oxycblt.auxio.dj.DjMix.build(appContext, library, favoriteUids.value, 10, prev, cont, offline, System.currentTimeMillis() + 6000, src)
                } catch (e: Exception) {
                    L.w("DJ mix failed: ${e.message}")
                    emptyList()
                }
            org.oxycblt.auxio.dj.DjVoice.log(
                "mix: " + picks.size + " canciones en " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms (" +
                    (if (offline) "sin conexión" else "internet") + (if (usedPrepared) ", preparado" else "") + ")"
            )
            // Only the cover of the first song is waited for (briefly); the others load while the music plays.
            val firstCloud = picks.firstOrNull() as? org.oxycblt.auxio.dj.DjMix.Pick.Cloud
            if (firstCloud != null) {
                // The download blocks, so it runs on its own and only the waiting has a limit.
                val first =
                    viewModelScope.async(Dispatchers.IO) {
                        firstCloud.track.thumbnailUrl?.let { url ->
                            org.oxycblt.auxio.music.youtube.YtCovers.fetch(appContext, url)
                        }
                    }
                kotlinx.coroutines.withTimeoutOrNull(1500) { first.await() }
            }
            val restClouds = picks.filterIsInstance<org.oxycblt.auxio.dj.DjMix.Pick.Cloud>().filter { it !== firstCloud }
            viewModelScope.launch(Dispatchers.IO) {
                kotlinx.coroutines.coroutineScope {
                    restClouds.forEach { p ->
                        p.track.thumbnailUrl?.let { url ->
                            launch { org.oxycblt.auxio.music.youtube.YtCovers.fetch(appContext, url) }
                        }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                hint?.cancel()
                if (picks.isEmpty() && !append) org.oxycblt.auxio.dj.DjVoice.setPreparing(false)
                if (picks.isEmpty()) {
                    if (append) org.oxycblt.auxio.dj.DjSession.requestFailed()
                    else say(if (noNet) "Sin conexión y sin música en el teléfono: no hay con qué armar el mix." else if (src == 1) "No hay música en el teléfono para armar el mix. Puedes cambiar el origen en Configuración › DJ." else "No pude armar el mix. Revisa tu conexión o añade música.")
                } else {
                    if (!append) say(if (offline) (if (noNet) "Sin conexión: " else "Solo tu teléfono: ") + (if (picks.size < 10) "hay " + picks.size + " canciones. " else "mix con tu música. ") + "Arrancando…" else if (src == 2) "Solo de internet: " + picks.size + " canciones. Arrancando…" else "Mix listo: " + picks.size + " canciones. Arrancando…")
                    if (!append) org.oxycblt.auxio.dj.DjVoice.goOnAir()
                    val theme = org.oxycblt.auxio.dj.DjMix.themeOf(appContext, picks)
                    org.oxycblt.auxio.dj.DjSession.add(appContext, picks, theme, cont)
                    playDjPicks(play, picks, append)
                    // The mix for the next time gets ready a little later, so it does not slow down what plays now.
                    if (!append) {
                        viewModelScope.launch {
                            delay(25000)
                            prepareDjMix()
                        }
                    }
                }
            }
        }
    }


    /** The first pick starts playing, the others join the queue in order (a pick that is slow is skipped after 5 s). */
    /** A mix that continues: its songs join the end of the queue, one after the other, in order. */
    private fun appendDjPicks(
        play: org.oxycblt.auxio.playback.PlaybackViewModel,
        picks: List<org.oxycblt.auxio.dj.DjMix.Pick>,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            var added = 0
            for (pick in picks) {
                var label = ""
                try {
                    val song: Song? =
                        when (pick) {
                            is org.oxycblt.auxio.dj.DjMix.Pick.Local -> {
                                label = pick.song.name.resolve(appContext)
                                pick.song
                            }
                            is org.oxycblt.auxio.dj.DjMix.Pick.Cloud -> {
                                val original = pick.track
                                label = original.title
                                if (
                                    original.durationSec < 0 &&
                                        YtStreamResolver.durationOf(original.videoId) <= 0 &&
                                        org.oxycblt.auxio.music.youtube.YtLive.check(original.videoId) == true
                                ) {
                                    null
                                } else {
                                    val track =
                                        if (original.durationSec >= 0) original
                                        else
                                            original.copy(
                                                durationSec =
                                                    YtStreamResolver.durationOf(original.videoId).coerceAtLeast(0)
                                            )
                                    findYouTubeSong(track.videoId)
                                        ?: run {
                                            YtLibrary.stage(track)
                                            YtLibrary.adoptCover(appContext, track)
                                            YtLibrary.stagedRemoteSong(appContext, track.videoId)
                                                ?.let { musicRepository.quickSong(it) }
                                        }
                                }
                            }
                        }
                    if (song != null) {
                        withContext(Dispatchers.Main) { play.addToQueue(song) }
                        added++
                    } else {
                        org.oxycblt.auxio.dj.DjVoice.log("cola: no pude preparar " + label)
                    }
                } catch (e: Exception) {
                    org.oxycblt.auxio.dj.DjVoice.log("cola: falló " + label + " (" + e.message + ")")
                }
            }
            org.oxycblt.auxio.dj.DjVoice.log("cola: " + added + " de " + picks.size + " canciones añadidas al final")
        }
    }

    private fun playDjPicks(
        play: org.oxycblt.auxio.playback.PlaybackViewModel,
        picks: List<org.oxycblt.auxio.dj.DjMix.Pick>,
        append: Boolean = false,
    ) {
        // A mix that continues joins the end of the queue by itself, all in one job.
        if (append) {
            appendDjPicks(play, picks)
            return
        }

        var started = append
        val done = BooleanArray(picks.size)
        fun step(i: Int) {
            if (i >= picks.size) return
            val advance: () -> Unit = {
                if (!done[i]) {
                    done[i] = true
                    step(i + 1)
                }
            }
            val handoff: (Song) -> Unit = { song ->
                if (!done[i]) {
                    if (!started) {
                        started = true
                        play.play(song, org.oxycblt.auxio.playback.PlaySong.ByItself)
                    } else {
                        play.addToQueue(song)
                    }
                }
                advance()
            }
            when (val pick = picks[i]) {
                is org.oxycblt.auxio.dj.DjMix.Pick.Local -> handoff(pick.song)
                is org.oxycblt.auxio.dj.DjMix.Pick.Cloud -> {
                    viewModelScope.launch {
                        kotlinx.coroutines.delay(5000)
                        advance()
                    }
                    if (!started) addYouTubeSong(pick.track, handoff)
                    else queueYouTubeSongs(listOf(pick.track)) { handoff(it) }
                }
            }
        }
        step(0)
    }

    /** The songs of the library for (key, title, artist) entries of the statistics; the missing ones are skipped. */
    fun statsSongs(wanted: List<Triple<String, String, String>>): List<Song> {
        val songs = musicRepository.library?.songs ?: return emptyList()
        return wanted
            .mapNotNull { (key, title, artist) ->
                if (key.startsWith("yt:")) {
                    songs.firstOrNull { it.uri.toString() == "yt://" + key.removePrefix("yt:") }
                } else {
                    songs.firstOrNull { it.uid.toString() == key }
                        ?: songs.firstOrNull {
                            it.name.resolve(appContext) == title &&
                                it.artists.firstOrNull()?.name?.resolve(appContext).orEmpty() == artist
                        }
                }
            }
            .distinct()
    }

    private fun findYouTubeSong(videoId: String): Song? =
        musicRepository.library?.songs?.firstOrNull { it.uri.toString() == "yt://$videoId" }

    init {
        musicRepository.addUpdateListener(this)

        musicRepository.addIndexingListener(this)
    }

    override fun onCleared() {
        musicRepository.removeUpdateListener(this)
        musicRepository.removeIndexingListener(this)
    }

    /** Finds the songs with these saved UIDs (see RecentSongs), skipping those that are gone. */
    fun findSongs(uids: List<String>): List<Song> {
        val library = musicRepository.library ?: return emptyList()
        return uids.mapNotNull { Music.UID.fromString(it) }.mapNotNull { library.findSong(it) }
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        musicRepository.library?.let { library ->
            favoriteUids.value =
                library.playlists
                    .firstOrNull { it.name.raw == favoritesName }
                    ?.songs
                    ?.map { it.uid }
                    ?.toSet() ?: emptySet()
            // The first seconds of the favourites that stream are kept, so they start at once.
            // The playlists with streaming songs are kept in the YouTube Music account too.
            if (!musicRepository.isLibraryPartial) {
                org.oxycblt.auxio.music.youtube.YtPush.submit(
                    appContext,
                    library.playlists
                        .filter { it.name.raw != favoritesName }
                        .map { p ->
                            org.oxycblt.auxio.music.youtube.YtPush.Mirror(
                                p.uid.toString(),
                                p.name.raw,
                                p.songs
                                    .filter { it.uri.scheme == "yt" }
                                    .map { it.uri.toString().removePrefix("yt://") }
                                    .distinct(),
                            )
                        },
                )
            }
            org.oxycblt.auxio.music.youtube.YtHeads.setLocal(
                appContext,
                library.playlists
                    .firstOrNull { it.name.raw == favoritesName }
                    ?.songs
                    ?.filter { it.uri.scheme == "yt" }
                    ?.map { it.uri.toString().removePrefix("yt://") }
                    ?.toSet()
                    .orEmpty(),
            )
        }
        if (changes.deviceLibrary && !changes.partial) {
            pendingYt?.let { (id, onReady) ->
                pendingYt = null
                L.d("YT tap->library: ${android.os.SystemClock.elapsedRealtime() - pendingYtAt} ms")

                findYouTubeSong(id)?.let { song ->
                    viewModelScope.launch(Dispatchers.Main) { onReady(song) }
                }
            }
        }
        if (!changes.deviceLibrary || changes.partial) return
        val library = musicRepository.library ?: return

        statistics.value =
            Statistics(
                library.songs.size,
                library.albums.size,
                library.artists.size,
                library.genres.size,
                library.songs.sumOf { it.durationMs },
                library.songs.sumOf { it.size },
            )
        L.d("Updated statistics: ${statistics.value}")
    }

    override fun onIndexingStateChanged() {
        _indexingState.value = musicRepository.indexingState
    }

    /** Requests that the music library should be re-loaded while leveraging the cache. */
    fun refresh() {
        L.d("Refreshing library")
        musicRepository.requestIndex(true)
    }

    /** Requests that the music library be re-loaded without the cache. */
    fun rescan() {
        L.d("Rescanning library")
        musicRepository.requestIndex(false)
    }

    /**
     * Create a new generic [Playlist].
     *
     * @param name The name of the new [Playlist]. If null, the user will be prompted for one.
     * @param songs The [Song]s to be contained in the new playlist.
     * @param reason The reason why a new playlist is being created. For all intensive purposes, you
     *   do not need to specify this.
     */
    fun createPlaylist(
        name: String? = null,
        songs: List<Song> = listOf(),
        reason: PlaylistDecision.New.Reason = PlaylistDecision.New.Reason.NEW,
    ) {
        if (name != null) {
            L.d("Creating $name with ${songs.size} songs]")
            viewModelScope.launch(Dispatchers.IO) {
                musicRepository.createPlaylist(name, songs)
                val message =
                    when (reason) {
                        PlaylistDecision.New.Reason.NEW -> PlaylistMessage.NewPlaylistSuccess
                        PlaylistDecision.New.Reason.ADD -> PlaylistMessage.AddSuccess
                        PlaylistDecision.New.Reason.IMPORT -> PlaylistMessage.ImportSuccess
                    }
                playlistMessage.put(message)
            }
        } else {
            L.d("Launching creation dialog for ${songs.size} songs")
            playlistDecision.put(PlaylistDecision.New(songs, null, reason))
        }
    }

    /**
     * Import a playlist from a file [Uri]. Errors pushed to [playlistMessage].
     *
     * @param uri The [Uri] of the file to import. If null, the user will be prompted with a file
     *   picker.
     * @param target The [Playlist] to import to. If null, a new playlist will be created. Note the
     *   [Playlist] will not be renamed to the name of the imported playlist.
     * @see ExternalPlaylistManager
     */
    fun importPlaylist(uri: Uri? = null, target: Playlist? = null) {
        if (uri != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val importedPlaylist = externalPlaylistManager.import(uri)
                if (importedPlaylist == null) {
                    L.e("Could not import playlist")
                    playlistMessage.put(PlaylistMessage.ImportFailed)
                    return@launch
                }

                val library = musicRepository.library ?: return@launch
                val songs =
                    importedPlaylist.paths.mapNotNull {
                        it.firstNotNullOfOrNull(library::findSongByPath)
                    }

                if (songs.isEmpty()) {
                    L.e("No songs found")
                    playlistMessage.put(PlaylistMessage.ImportFailed)
                    return@launch
                }

                if (target !== null) {
                    if (importedPlaylist.name != null && importedPlaylist.name != target.name.raw) {
                        playlistDecision.put(
                            PlaylistDecision.Rename(
                                target,
                                importedPlaylist.name,
                                songs,
                                PlaylistDecision.Rename.Reason.IMPORT,
                            )
                        )
                    } else {
                        musicRepository.rewritePlaylist(target, songs)
                        playlistMessage.put(PlaylistMessage.ImportSuccess)
                    }
                } else {
                    playlistDecision.put(
                        PlaylistDecision.New(
                            songs,
                            importedPlaylist.name,
                            PlaylistDecision.New.Reason.IMPORT,
                        )
                    )
                }
            }
        } else {
            L.d("Launching import picker")
            playlistDecision.put(PlaylistDecision.Import(target))
        }
    }

    /**
     * Import one or more YouTube Music playlists, matching their tracks against the songs already
     * in the library. Re-importing a link updates the playlist created by the first import instead
     * of creating another one. This is the only code that touches the network, and it only runs
     * when the user asks for it.
     *
     * @param links Text containing one playlist link per line.
     */
    fun importFromYouTube(links: String) {
        runYouTubeImport(links.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct())
    }

    /** Whether [playlist] was created by a YouTube Music import and can be refreshed. */
    fun isYouTubePlaylist(playlist: Playlist) =
        youTubeLinks.getByPlaylist(playlist.uid.toString()) != null

    /** Re-read the YouTube Music playlist [playlist] came from, without pasting the link again. */
    fun refreshYouTubePlaylist(playlist: Playlist) {
        val link = youTubeLinks.getByPlaylist(playlist.uid.toString())
        if (link == null) {
            youTubeImportResult.put(
                YouTubeImportResult(
                    listOf(YouTubeImportItem.Failed(playlist.name.raw, "Not imported from YouTube"))
                )
            )
            return
        }
        runYouTubeImport(listOf(youTubeUrl(link.ytId)))
    }

    /** Re-read every playlist that was imported from YouTube Music. */
    fun refreshAllYouTubePlaylists() {
        val links = youTubeLinks.all()
        if (links.isEmpty()) {
            youTubeImportResult.put(YouTubeImportResult(emptyList()))
            return
        }
        runYouTubeImport(links.map { youTubeUrl(it.ytId) })
    }

    private fun youTubeUrl(ytId: String) = "https://music.youtube.com/playlist?list=$ytId"

    private fun runYouTubeImport(lines: List<String>) {
        if (lines.isEmpty() || youTubeImportRunning) return
        youTubeImportRunning = true
        youTubeImporting.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val items = lines.mapIndexed { index, line ->
                    youTubeProgress.value = (index + 1) to lines.size
                    importNotify(index + 1, lines.size)
                    importOneFromYouTube(line)
                }
                youTubeImportResult.put(YouTubeImportResult(items))
                val done = items.filterIsInstance<YouTubeImportItem.Done>()
                if (done.size == items.size) {
                    importSummary = "${done.size} listas · ${done.sumOf { it.total }} canciones"
                }
            } finally {
                finishImportNote()
                youTubeImportRunning = false
                youTubeImporting.value = false
            }
        }
    }

    /** Progress notification of an import; skipped quietly when notifications are not allowed. */
    private var importSummary: String? = null

    private fun importNotify(current: Int, total: Int) {
        val nm = androidx.core.app.NotificationManagerCompat.from(appContext)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            androidx.core.app.NotificationChannelCompat.Builder(
                    "yt_import",
                    androidx.core.app.NotificationManagerCompat.IMPORTANCE_LOW,
                )
                .setName("Importación de listas")
                .build()
        )
        val note =
            androidx.core.app.NotificationCompat.Builder(appContext, "yt_import")
                .setSmallIcon(org.oxycblt.auxio.R.drawable.ic_download_24)
                .setContentTitle("Trayendo tus listas de YouTube Music")
                .setContentText("$current de $total")
                .setProgress(total, current, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
        try {
            nm.notify(0xA0D1, note)
        } catch (e: SecurityException) {}
    }

    private fun finishImportNote() {
        val nm = androidx.core.app.NotificationManagerCompat.from(appContext)
        val text = importSummary
        importSummary = null
        if (text == null) {
            nm.cancel(0xA0D1)
            return
        }
        if (!nm.areNotificationsEnabled()) return
        val note =
            androidx.core.app.NotificationCompat.Builder(appContext, "yt_import")
                .setSmallIcon(org.oxycblt.auxio.R.drawable.ic_download_24)
                .setContentTitle("Listas traídas")
                .setContentText(text)
                .setAutoCancel(true)
                .setTimeoutAfter(15_000)
                .build()
        try {
            nm.notify(0xA0D1, note)
        } catch (e: SecurityException) {}
    }

    /**
     * Deletes the file of any local [song]. [onDone] (main thread): deleted?, and when the system
     * has to ask the user first (Android 11+, files this app did not create) the sender of that prompt.
     */
    fun deleteFromDevice(song: Song, onDone: (Boolean, android.content.IntentSender?) -> Unit) {
        val uri = song.uri
        viewModelScope.launch(Dispatchers.IO) {
            var sender: android.content.IntentSender? = null
            val isDocument = android.provider.DocumentsContract.isDocumentUri(appContext, uri)
            val deleted =
                try {
                    if (isDocument) {
                        android.provider.DocumentsContract.deleteDocument(
                            appContext.contentResolver,
                            uri,
                        )
                    } else {
                        appContext.contentResolver.delete(uri, null, null) > 0
                    }
                } catch (e: SecurityException) {
                    if (android.os.Build.VERSION.SDK_INT >= 30 && !isDocument) {
                        sender =
                            try {
                                android.provider.MediaStore
                                    .createDeleteRequest(appContext.contentResolver, listOf(uri))
                                    .intentSender
                            } catch (e2: Exception) {
                                null
                            }
                    }
                    false
                } catch (e: Exception) {
                    L.w("Could not delete the song: $e")
                    false
                }
            if (deleted) musicRepository.requestIndex(true)
            withContext(Dispatchers.Main) { onDone(deleted, sender) }
        }
    }

    /**
     * Deletes the downloaded file of [song]. With [keepStreaming] the song stays in the library as a
     * cloud song again; otherwise it is gone. [onDone] runs on the main thread with whether the file
     * could be deleted.
     */
    fun deleteDownload(song: Song, keepStreaming: Boolean, onDone: (Boolean) -> Unit) {
        val title = song.name.resolve(appContext)
        val artist = song.artists.resolveNames(appContext)
        val seconds = song.durationMs / 1000
        val fileName = song.path.name
        val uri = song.uri
        viewModelScope.launch(Dispatchers.IO) {
            // The cover lives inside the file: take it out before the file is gone.
            val embedded: ByteArray? =
                if (!keepStreaming) {
                    null
                } else {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, uri)
                        retriever.embeddedPicture
                    } catch (e: Exception) {
                        null
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            val deleted =
                try {
                    if (android.provider.DocumentsContract.isDocumentUri(appContext, uri)) {
                        android.provider.DocumentsContract.deleteDocument(
                            appContext.contentResolver,
                            uri,
                        )
                    } else {
                        appContext.contentResolver.delete(uri, null, null) > 0
                    }
                } catch (e: Exception) {
                    L.w("Could not delete the download: $e")
                    false
                }
            if (deleted) {
                val videoId =
                    fileName?.let {
                        org.oxycblt.auxio.music.youtube.YtDownloadIndex.videoIdOf(appContext, it)
                    }
                if (videoId != null) {
                    org.oxycblt.auxio.music.youtube.YtDownloadIndex.forget(appContext, videoId)
                    if (keepStreaming) {
                        YtLibrary.add(
                            YtTrack(
                                videoId,
                                title,
                                artist,
                                seconds,
                                if (embedded == null) {
                                    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                                } else {
                                    null
                                },
                            )
                        )
                        embedded?.let { bytes ->
                            runCatching {
                                val target = YtLibrary.coverFile(appContext, videoId)
                                target.parentFile?.mkdirs()
                                target.writeBytes(bytes)
                                java.io.File(target.parentFile, "$videoId.hq").createNewFile()
                            }
                        }
                    }
                }
                musicRepository.requestIndex(true)
            }
            withContext(Dispatchers.Main) { onDone(deleted) }
        }
    }

    private suspend fun importOneFromYouTube(link: String): YouTubeImportItem =
        youTubeSyncer.syncOne(link)

    /**
     * Export a [Playlist] to a file [Uri]. Errors pushed to [playlistMessage].
     *
     * @param playlist The [Playlist] to export.
     * @param uri The [Uri] to export to. If null, the user will be prompted for one.
     */
    fun exportPlaylist(playlist: Playlist, uri: Uri? = null, config: ExportConfig? = null) {
        if (uri != null && config != null) {
            L.d("Exporting playlist to $uri")
            viewModelScope.launch(Dispatchers.IO) {
                if (externalPlaylistManager.export(playlist, uri, config)) {
                    playlistMessage.put(PlaylistMessage.ExportSuccess)
                } else {
                    playlistMessage.put(PlaylistMessage.ExportFailed)
                }
            }
        } else {
            L.d("Launching export dialog")
            playlistDecision.put(PlaylistDecision.Export(playlist))
        }
    }

    /**
     * Rename the given playlist.
     *
     * @param playlist The [Playlist] to rename,
     * @param name The new name of the [Playlist]. If null, the user will be prompted for a name.
     * @param applySongs The songs to apply to the playlist after renaming. If empty, no songs will
     *   be applied. This argument is internal and does not need to be specified in normal use.
     * @param reason The reason why the playlist is being renamed. This argument is internal and
     *   does not need to be specified in normal use.
     */
    fun renamePlaylist(
        playlist: Playlist,
        name: String? = null,
        applySongs: List<Song> = listOf(),
        reason: PlaylistDecision.Rename.Reason = PlaylistDecision.Rename.Reason.ACTION,
    ) {
        if (name != null) {
            L.d("Renaming $playlist to $name")
            viewModelScope.launch(Dispatchers.IO) {
                musicRepository.renamePlaylist(playlist, name)
                if (applySongs.isNotEmpty()) {
                    musicRepository.rewritePlaylist(playlist, applySongs)
                }
                val message =
                    when (reason) {
                        PlaylistDecision.Rename.Reason.ACTION -> PlaylistMessage.RenameSuccess
                        PlaylistDecision.Rename.Reason.IMPORT -> PlaylistMessage.ImportSuccess
                    }
                playlistMessage.put(message)
            }
        } else {
            L.d("Launching rename dialog for $playlist")
            playlistDecision.put(PlaylistDecision.Rename(playlist, null, applySongs, reason))
        }
    }

    /**
     * Delete a [Playlist].
     *
     * @param playlist The playlist to delete.
     * @param rude Whether to immediately delete the playlist or prompt the user first. This should
     *   be false at almost all times. This argument is internal and does not need to be specified
     *   in normal use.
     */
    fun deletePlaylist(playlist: Playlist, rude: Boolean = false) {
        if (rude) {
            L.d("Deleting $playlist")
            viewModelScope.launch(Dispatchers.IO) {
                musicRepository.deletePlaylist(playlist)
                playlistMessage.put(PlaylistMessage.DeleteSuccess)
            }
        } else {
            L.d("Launching deletion dialog for $playlist")
            playlistDecision.put(PlaylistDecision.Delete(playlist))
        }
    }

    /**
     * Add a [Song] to a [Playlist].
     *
     * @param song The [Song] to add to the [Playlist].
     * @param playlist The [Playlist] to add to. If null, the user will be prompted for one.
     */
    fun addToPlaylist(song: Song, playlist: Playlist? = null) {
        L.d("Adding $song to playlist")
        addToPlaylist(listOf(song), playlist)
    }

    /**
     * Add an [Album] to a [Playlist].
     *
     * @param album The [Album] to add to the [Playlist].
     * @param playlist The [Playlist] to add to. If null, the user will be prompted for one.
     */
    fun addToPlaylist(album: Album, playlist: Playlist? = null) {
        L.d("Adding $album to playlist")
        addToPlaylist(listSettings.albumSongSort.songs(album.songs), playlist)
    }

    /**
     * Add an [Artist] to a [Playlist].
     *
     * @param artist The [Artist] to add to the [Playlist].
     * @param playlist The [Playlist] to add to. If null, the user will be prompted for one.
     */
    fun addToPlaylist(artist: Artist, playlist: Playlist? = null) {
        L.d("Adding $artist to playlist")
        addToPlaylist(listSettings.artistSongSort.songs(artist.songs), playlist)
    }

    /**
     * Add a [Genre] to a [Playlist].
     *
     * @param genre The [Genre] to add to the [Playlist].
     * @param playlist The [Playlist] to add to. If null, the user will be prompted for one.
     */
    fun addToPlaylist(genre: Genre, playlist: Playlist? = null) {
        L.d("Adding $genre to playlist")
        addToPlaylist(listSettings.genreSongSort.songs(genre.songs), playlist)
    }

    /**
     * Add or remove a [Song] from the default "liked songs" playlist, creating it when needed.
     *
     * @param song The [Song] to like or un-like.
     */
    fun toggleFavorite(song: Song) {
        viewModelScope.launch(Dispatchers.IO) {
            val library = musicRepository.library ?: return@launch
            val favorites = library.playlists.firstOrNull { it.name.raw == favoritesName }
            // The DJ learns from a new heart.
            if (favorites?.songs?.any { it.uid == song.uid } != true) {
                org.oxycblt.auxio.dj.DjTaste.liked(
                    appContext,
                    song.artists.firstOrNull()?.name?.resolve(appContext).orEmpty(),
                    song.genres.firstOrNull()?.name?.resolve(appContext).orEmpty(),
                )
            }
            // A song that streams: the heart goes to the YouTube Music account too.
            if (song.uri.scheme == "yt") {
                org.oxycblt.auxio.music.youtube.YtLikes.push(
                    appContext,
                    song.uri.toString().removePrefix("yt://"),
                    favorites?.songs?.any { it.uid == song.uid } != true,
                )
            }
            when {
                favorites == null -> {
                    L.d("Creating the liked songs playlist")
                    musicRepository.createPlaylist(favoritesName, listOf(song))
                }
                favorites.songs.any { it.uid == song.uid } -> {
                    L.d("Removing $song from liked songs")
                    musicRepository.rewritePlaylist(
                        favorites,
                        favorites.songs.filter { it.uid != song.uid },
                    )
                }
                else -> {
                    L.d("Adding $song to liked songs")
                    musicRepository.addToPlaylist(listOf(song), favorites)
                }
            }
        }
    }

    /**
     * Add [Song]s to a [Playlist].
     *
     * @param songs The [Song]s to add to the [Playlist].
     * @param playlist The [Playlist] to add to. If null, the user will be prompted for one.
     */
    fun addToPlaylist(songs: List<Song>, playlist: Playlist? = null) {
        if (playlist != null) {
            L.d("Adding ${songs.size} songs to $playlist")
            viewModelScope.launch(Dispatchers.IO) {
                musicRepository.addToPlaylist(songs, playlist)
                playlistMessage.put(PlaylistMessage.AddSuccess)
            }
        } else {
            L.d("Launching addition dialog for songs=${songs.size}")
            playlistDecision.put(PlaylistDecision.Add(songs))
        }
    }

    /**
     * Non-manipulated statistics bound the last successful music load.
     *
     * @param songs The amount of [Song]s that were loaded.
     * @param albums The amount of [Album]s that were created.
     * @param artists The amount of [Artist]s that were created.
     * @param genres The amount of [Genre]s that were created.
     * @param durationMs The total duration of all songs in the library, in milliseconds.
     */
    data class Statistics(
        val songs: Int,
        val albums: Int,
        val artists: Int,
        val genres: Int,
        val durationMs: Long,
        val totalSizeBytes: Long,
    )
}

/**
 * Navigation command for when a [Playlist] must have some operation performed on it by the user.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
sealed interface PlaylistDecision {
    /**
     * Navigate to a dialog that allows a user to pick a name for a new [Playlist].
     *
     * @param songs The [Song]s to contain in the new [Playlist].
     * @param template An existing playlist name that should be editable in the opened dialog. If
     *   null, a placeholder should be created and shown as a hint instead.
     * @param reason The reason why a new playlist is being created. For all intensive purposes, you
     *   do not need to specify this.
     */
    data class New(val songs: List<Song>, val template: String?, val reason: Reason) :
        PlaylistDecision {
        enum class Reason {
            NEW,
            ADD,
            IMPORT,
        }
    }

    /**
     * Navigate to a file picker to import a playlist from.
     *
     * @param target The [Playlist] to import to. If null, then the file imported will create a new
     *   playlist.
     */
    data class Import(val target: Playlist?) : PlaylistDecision

    /**
     * Navigate to a dialog that allows a user to rename an existing [Playlist].
     *
     * @param playlist The playlist to act on.
     */
    data class Rename(
        val playlist: Playlist,
        val template: String?,
        val applySongs: List<Song>,
        val reason: Reason,
    ) : PlaylistDecision {
        enum class Reason {
            ACTION,
            IMPORT,
        }
    }

    /**
     * Navigate to a dialog that allows the user to export a [Playlist].
     *
     * @param playlist The [Playlist] to export.
     */
    data class Export(val playlist: Playlist) : PlaylistDecision

    /**
     * Navigate to a dialog that confirms the deletion of an existing [Playlist].
     *
     * @param playlist The playlist to act on.
     */
    data class Delete(val playlist: Playlist) : PlaylistDecision

    /**
     * Navigate to a dialog that allows the user to add [Song]s to a [Playlist].
     *
     * @param songs The [Song]s to add to the chosen [Playlist].
     */
    data class Add(val songs: List<Song>) : PlaylistDecision
}

sealed interface PlaylistMessage {
    val stringRes: Int

    data object NewPlaylistSuccess : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.lng_playlist_created
    }

    data object ImportSuccess : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.lng_playlist_imported
    }

    data object ImportFailed : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.err_import_failed
    }

    data object RenameSuccess : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.lng_playlist_renamed
    }

    data object DeleteSuccess : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.lng_playlist_deleted
    }

    data object AddSuccess : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.lng_playlist_added
    }

    data object ExportSuccess : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.lng_playlist_exported
    }

    data object ExportFailed : PlaylistMessage {
        override val stringRes: Int
            get() = R.string.err_export_failed
    }
}
