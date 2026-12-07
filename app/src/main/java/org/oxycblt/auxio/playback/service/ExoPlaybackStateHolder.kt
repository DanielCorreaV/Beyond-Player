/*
 * Copyright (c) 2024 Auxio Project
 * ExoPlaybackStateHolder.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.service

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import org.oxycblt.auxio.music.youtube.StreamLoss
import org.oxycblt.auxio.music.youtube.YtAudioCache

import org.oxycblt.auxio.music.youtube.YtStreamResolver

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Provider
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.oxycblt.auxio.music.resolve
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.oxycblt.auxio.image.ImageSettings
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.equalizer.DynamicsAudioProcessor
import org.oxycblt.auxio.playback.equalizer.EqualizerController
import org.oxycblt.auxio.playback.equalizer.SongFade
import org.oxycblt.auxio.playback.persist.PersistenceRepository
import org.oxycblt.auxio.playback.replaygain.ReplayGainAudioProcessor
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.state.PlaybackStateHolder
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.playback.state.RawQueue
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.state.ShuffleMode
import org.oxycblt.auxio.playback.state.StateAck
import org.oxycblt.auxio.playback.timer.SleepTimer
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/** An ExoPlayer together with the audio processor that follows the ReplayGain of its songs. */
class PlayerBundle(
    val player: ExoPlayer,
    val replayGain: ReplayGainAudioProcessor,
    val dynamics: DynamicsAudioProcessor,
)

private val MUSIC_ATTRIBUTES =
    AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

@OptIn(UnstableApi::class)
class ExoPlaybackStateHolder(
    private val context: Context,
    initialBundle: PlayerBundle,
    private val newBundle: () -> PlayerBundle,
    private val playbackManager: PlaybackStateManager,
    private val persistenceRepository: PersistenceRepository,
    private val playbackSettings: PlaybackSettings,
    private val commandFactory: PlaybackCommand.Factory,
    private val musicRepository: MusicRepository,
    private val imageSettings: ImageSettings,
    private val equalizer: EqualizerController,
    private val sleepTimer: SleepTimer,
    private val songFade: SongFade,
) :
    PlaybackStateHolder,
    SleepTimer.Host,
    Player.Listener,
    MusicRepository.UpdateListener,
    PlaybackSettings.Listener,
    ImageSettings.Listener {
    // The main player can change during a crossfade, see CrossfadeEngine.
    private var bundle = initialBundle
    private val player: ExoPlayer
        get() = bundle.player

    private val saveJob = Job()
    private val saveScope = CoroutineScope(Dispatchers.IO + saveJob)
    private val restoreScope = CoroutineScope(Dispatchers.IO + saveJob)
    private var currentSaveJob: Job? = null
    private var openAudioEffectSession = false
    private val timerJob = Job()
    private val timerScope = CoroutineScope(Dispatchers.Main + timerJob)
    private var fadeJob: Job? = null
    // The player volume is the product of the crossfade and the sleep timer fade.
    private var songFadeFactor = 1f
    private var timerFadeFactor = 1f
    private var djFadeFactor = 1f

    /** The DJ will talk before the next song: no crossfade out of this one. */
    @Volatile private var djHoldCrossfade = false
    private var crossfadeJob: Job? = null
    private var boosted = false
    private var boostJob: Job? = null
    private val crossfade =
        CrossfadeEngine(
            main = { player },
            canCrossfade = { !sleepTimer.pauseAtEndRequested },
            buildIncoming = { buildIncoming() },
            signatureOf = { queueSignature(player) },
            swap = { incoming, outgoing -> swapPlayers(incoming, outgoing) },
            onMainFactor = {
                songFadeFactor = it
                applyVolume()
            },
        )

    var sessionOngoing = false
        private set

    fun attach() {
        playbackManager.registerStateHolder(this)
        musicRepository.addUpdateListener(this)
        // The library may already be there (preloaded); act on anything that was waiting for it.
        if (musicRepository.library?.takeIf { !it.empty() } != null) {
            playbackManager.requestAction(this)
        }
        player.addListener(this)
        bundle.replayGain.attach()
        equalizer.attach(player.audioSessionId)
        sleepTimer.attachHost(this)
        timerScope.launch { songFade.ms.collect { updateCrossfade() } }
        playbackSettings.registerListener(this)
        imageSettings.registerListener(this)
    }

    fun release() {
        saveJob.cancel()
        playbackManager.unregisterStateHolder(this)
        musicRepository.removeUpdateListener(this)
        player.removeListener(this)
        bundle.replayGain.release()
        equalizer.release()
        sleepTimer.detachHost(this)
        crossfadeJob?.cancel()
        crossfade.release()
        timerJob.cancel()
        imageSettings.unregisterListener(this)
        playbackSettings.unregisterListener(this)
        player.release()
    }

    override var parent: MusicParent? = null
        private set

    override val progression: Progression
        get() {
            val mediaItem = player.currentMediaItem ?: return Progression.nil()
            val duration = mediaItem.mediaMetadata.extras?.getLong("durationMs") ?: Long.MAX_VALUE
            val clampedPosition = player.currentPosition.coerceAtLeast(0).coerceAtMost(duration)
            return Progression.from(player.playWhenReady, player.isPlaying, clampedPosition)
        }

    override val repeatMode
        get() =
            when (val repeatMode = player.repeatMode) {
                Player.REPEAT_MODE_OFF -> RepeatMode.NONE
                Player.REPEAT_MODE_ONE -> RepeatMode.TRACK
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                else -> throw IllegalStateException("Unknown repeat mode: $repeatMode")
            }

    override val audioSessionId: Int
        get() = player.audioSessionId

    override fun resolveQueue(): RawQueue {
        if (musicRepository.library == null) {
            // No library, cannot do anything.
            return RawQueue(emptyList(), emptyList(), 0)
        }
        val heap = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        val shuffledMapping =
            if (player.shuffleModeEnabled) {
                player.unscrambleQueueIndices()
            } else {
                emptyList()
            }
        return RawQueue(heap.mapNotNull { it.song }, shuffledMapping, player.currentMediaItemIndex)
    }

    override fun handleDeferred(action: DeferredPlayback): Boolean {
        val library =
            musicRepository.library?.takeIf { !it.empty() && !musicRepository.isLibraryPartial }
                // No (complete) library, cannot do anything.
                ?: return false

        when (action) {
            // Restore state -> Start a new restoreState job
            is DeferredPlayback.RestoreState -> {
                L.d("Restoring playback state")
                restoreScope.launch {
                    val state = persistenceRepository.readState()
                    withContext(Dispatchers.Main) {
                        if (state != null) {
                            // Apply the saved state on the main thread to prevent code expecting
                            // state updates on the main thread from crashing.
                            playbackManager.applySavedState(state, false)
                            if (action.play) {
                                playbackManager.playing(true)
                            }
                        } else if (action.fallback != null) {
                            playbackManager.playDeferred(action.fallback)
                        }
                    }
                }
            }
            // Shuffle all -> Start new playback from all songs
            is DeferredPlayback.ShuffleAll -> {
                L.d("Shuffling all tracks")
                playbackManager.play(
                    requireNotNull(commandFactory.all(ShuffleMode.ON)) {
                        "Invalid playback parameters"
                    }
                )
            }
            // Open -> Try to find the Song for the given file and then play it from all songs
            is DeferredPlayback.Open -> {
                L.d("Opening specified file")
                context.applicationContext.contentResolver
                    .query(
                        action.uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )
                    ?.use { cursor ->
                        val displayNameIndex =
                            cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            val displayName = cursor.getString(displayNameIndex)
                            val size = cursor.getLong(sizeIndex)
                            val song =
                                library.songs.find {
                                    it.path.name == displayName && it.size == size
                                }
                            if (song != null) {
                                val command =
                                    requireNotNull(
                                        commandFactory.songFromAll(song, ShuffleMode.IMPLICIT)
                                    ) {
                                        "Invalid playback command"
                                    }
                                playbackManager.play(command)
                            }
                        }
                    }
            }
        }

        return true
    }

    override fun playing(playing: Boolean) {
        // After a lost connection the player sits idle: pressing play tries the stream again.
        if (playing && player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
            player.prepare()
        }
        player.playWhenReady = playing

    }

    override fun boost(on: Boolean) {
        if (boosted == on) return
        boosted = on
        applySpeed()
        boostJob?.cancel()
        boostJob = null
        if (on) {
            // The seek bar moves at normal speed on its own, so remind it where we really are.
            boostJob = timerScope.launch {
                while (true) {
                    delay(BOOST_SYNC_MS)
                    playbackManager.ack(this@ExoPlaybackStateHolder, StateAck.ProgressionChanged)
                }
            }
        } else {
            playbackManager.ack(this, StateAck.ProgressionChanged)
        }
    }

    private fun applySpeed() {
        player.playbackParameters = PlaybackParameters(if (boosted) 2f else 1f)
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        deferSave()
        // Ack handled w/ExoPlayer events
    }

    override fun repeatMode(repeatMode: RepeatMode) {
        player.repeatMode =
            when (repeatMode) {
                RepeatMode.NONE -> Player.REPEAT_MODE_OFF
                RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                RepeatMode.TRACK -> Player.REPEAT_MODE_ONE
            }
        updatePauseOnRepeat()
        playbackManager.ack(this, StateAck.RepeatModeChanged)
        deferSave()
    }

    override fun newPlayback(command: PlaybackCommand) {
        crossfade.stop("new playback")
        parent = command.parent
        player.shuffleModeEnabled = command.shuffled
        player.setMediaItems(command.queue.map { it.buildMediaItem() })
        val startIndex =
            command.song
                ?.let { command.queue.indexOf(it) }
                .also { check(it != -1) { "Start song not in queue" } }
        if (command.shuffled) {
            player.setShuffleOrder(BetterShuffleOrder(command.queue.size, startIndex ?: -1))
        }
        val target = startIndex ?: player.currentTimeline.getFirstWindowIndex(command.shuffled)
        player.seekTo(target, C.TIME_UNSET)
        player.prepare()
        player.play()
        playbackManager.ack(this, StateAck.NewPlayback)
        deferSave()
    }

    override fun shuffled(shuffled: Boolean) {
        player.setShuffleModeEnabled(shuffled)
        if (player.shuffleModeEnabled) {
            // Have to manually refresh the shuffle seed and anchor it to the new current songs
            player.setShuffleOrder(
                BetterShuffleOrder(player.mediaItemCount, player.currentMediaItemIndex)
            )
        }
        playbackManager.ack(this, StateAck.QueueReordered)
        deferSave()
    }

    override fun next() {
        // Replicate the old pseudo-circular queue behavior when no repeat option is implemented.
        // Basically, you can't skip back and wrap around the queue, but you can skip forward and
        // wrap around the queue, albeit playback will be paused.
        if (player.repeatMode == Player.REPEAT_MODE_ALL || player.hasNextMediaItem()) {
            player.seekToNext()
            if (!playbackSettings.rememberPause) {
                player.play()
            }
        } else {
            player.seekTo(
                player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled),
                C.TIME_UNSET,
            )
            // TODO: Dislike the UX implications of this, I feel should I bite the bullet
            //  and switch to dynamic skip enable/disable?
            if (!playbackSettings.rememberPause) {
                player.pause()
            }
        }
        playbackManager.ack(this, StateAck.IndexMoved)
        deferSave()
    }

    override fun prev() {
        if (playbackSettings.rewindWithPrev) {
            player.seekToPrevious()
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0)
        }
        if (!playbackSettings.rememberPause) {
            player.play()
        }
        playbackManager.ack(this, StateAck.IndexMoved)
        deferSave()
    }

    override fun goto(index: Int) {
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) {
            return
        }

        val trueIndex = indices[index]
        player.seekTo(trueIndex, C.TIME_UNSET) // Handles remaining custom logic
        if (!playbackSettings.rememberPause) {
            player.play()
        }
        playbackManager.ack(this, StateAck.IndexMoved)
        deferSave()
    }

    override fun playNext(songs: List<Song>, ack: StateAck.PlayNext) {
        val currTimeline = player.currentTimeline
        val nextIndex =
            if (currTimeline.isEmpty) {
                C.INDEX_UNSET
            } else {
                // Insert before the song that is shown at position ack.at (the one right after the
                // current song, or after the songs waiting there); past the end means append.
                val order = player.unscrambleQueueIndices()
                if (ack.at in order.indices) order[ack.at] else C.INDEX_UNSET
            }

        val orderBefore = if (currTimeline.isEmpty) emptyList() else player.unscrambleQueueIndices()
        val countBefore = player.mediaItemCount
        if (nextIndex == C.INDEX_UNSET) {
            player.addMediaItems(songs.map { it.buildMediaItem() })
        } else {
            player.addMediaItems(nextIndex, songs.map { it.buildMediaItem() })
        }
        if (player.shuffleModeEnabled && countBefore > 0 && orderBefore.size == countBefore) {
            // ExoPlayer would scatter the new songs in its shuffle order. Put them exactly where
            // the queue shows them: at position ack.at, in the order they were given.
            val insertedAt = if (nextIndex == C.INDEX_UNSET) countBefore else nextIndex
            val count = songs.size
            val shifted = orderBefore.map { if (it >= insertedAt) it + count else it }
            val pos = ack.at.coerceIn(0, shifted.size)
            val newOrder =
                shifted.take(pos) + (insertedAt until insertedAt + count).toList() + shifted.drop(pos)
            player.setShuffleOrder(BetterShuffleOrder(newOrder.toIntArray()))
        }
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun addToQueue(songs: List<Song>, ack: StateAck.AddToQueue) {
        player.addMediaItems(songs.map { it.buildMediaItem() })
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun move(from: Int, to: Int, ack: StateAck.Move) {
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) {
            return
        }

        val trueFrom = indices[from]
        val trueTo = indices[to]
        // ExoPlayer does not actually update it's ShuffleOrder when moving items. Retain a
        // semblance of "normalcy" by doing a weird no-op swap that actually moves the item.
        when {
            trueFrom > trueTo -> {
                player.moveMediaItem(trueFrom, trueTo)
                player.moveMediaItem(trueTo + 1, trueFrom)
            }
            trueTo > trueFrom -> {
                player.moveMediaItem(trueFrom, trueTo)
                player.moveMediaItem(trueTo - 1, trueFrom)
            }
        }
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun remove(at: Int, ack: StateAck.Remove) {
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) {
            return
        }

        val trueIndex = indices[at]
        val songWillChange = player.currentMediaItemIndex == trueIndex
        player.removeMediaItem(trueIndex)
        if (songWillChange && !playbackSettings.rememberPause) {
            player.play()
        }
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun applySavedState(
        parent: MusicParent?,
        rawQueue: RawQueue,
        positionMs: Long,
        repeatMode: RepeatMode,
        ack: StateAck.NewPlayback?,
    ) {
        var sendNewPlaybackEvent = false
        var shouldSeek = false
        if (this.parent != parent) {
            this.parent = parent
            sendNewPlaybackEvent = true
        }
        if (rawQueue != resolveQueue()) {
            crossfade.stop("restored state")
            player.setMediaItems(rawQueue.heap.map { it.buildMediaItem() })
            if (rawQueue.isShuffled) {
                player.shuffleModeEnabled = true
                player.setShuffleOrder(BetterShuffleOrder(rawQueue.shuffledMapping.toIntArray()))
            } else {
                player.shuffleModeEnabled = false
            }
            player.seekTo(rawQueue.heapIndex, C.TIME_UNSET)
            player.prepare()
            player.pause()
            sendNewPlaybackEvent = true
            shouldSeek = true
        }

        repeatMode(repeatMode)
        // See if we differ by more than a second. This allows us to avoid a meaningless seek
        // in the case of a "tight restore" (i.e music was reloaded).
        // In the case that this is a false positive, it's not very percievable (at least compared
        // to skipping when updating the library).
        // TODO: Introduce a better state management system rather than do something finicky like
        // this.
        if (shouldSeek || abs(player.currentPosition - positionMs) > 1000L) {
            player.seekTo(positionMs)
        }

        if (sendNewPlaybackEvent) {
            ack?.let { playbackManager.ack(this, it) }
        }
    }

    override fun endSession() {
        // This session has ended, so we need to reset this flag for when the next
        // session starts.
        playbackManager.playing(false)
        save {
            // User could feasibly start playing again if they were fast enough, so
            // we need to avoid stopping the foreground state if that's the case.
            if (!playbackManager.progression.isPlaying) {
                sessionOngoing = false
                playbackManager.ack(this, StateAck.SessionEnded)
            }
        }
    }

    override fun reset(ack: StateAck.NewPlayback) {
        crossfade.stop("reset")
        player.setMediaItems(listOf())
        playbackManager.ack(this, ack)
        deferSave()
    }

    // --- PLAYER OVERRIDES ---

    private var countJob: kotlinx.coroutines.Job? = null

    /** Counts a play once the song has been playing for 30 s in a row (or half of a short one). */
    private fun scheduleCount() {
        countJob?.cancel()
        countJob = null
        if (!player.isPlaying) return
        val song = player.currentMediaItem?.song ?: return
        val wait = minOf(30_000L, song.durationMs / 2).coerceAtLeast(5_000L)
        countJob =
            timerScope.launch {
                kotlinx.coroutines.delay(wait)
                org.oxycblt.auxio.music.PlayStats.record(song.uid.toString())
            }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        super.onIsPlayingChanged(isPlaying)
        scheduleCount()

        updateCrossfade()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        super.onPlayWhenReadyChanged(playWhenReady, reason)
        // Play pressed while the DJ talks: the DJ goes quiet.
        if (playWhenReady) org.oxycblt.auxio.dj.DjVoice.interrupt()
        updateStreamBuffering()

        updateCrossfade()

        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
            sleepTimer.onPausedAtSongEnd()
        }

        if (player.playWhenReady) {
            // Mark that we have started playing so that the notification can now be posted.
            L.d("Player has started playing")
            sessionOngoing = true
            if (!openAudioEffectSession) {
                // Convention to start an audioeffect session on play/pause rather than
                // start/stop
                L.d("Opening audio effect session")
                broadcastAudioEffectAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                openAudioEffectSession = true
            }
        } else if (openAudioEffectSession) {
            // Make sure to close the audio session when we stop playback.
            L.d("Closing audio effect session")
            broadcastAudioEffectAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            openAudioEffectSession = false
        }
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        super.onAudioSessionIdChanged(audioSessionId)
        // The equalizer effect lives on one audio session, so follow the player's.
        equalizer.attach(audioSessionId)
    }

    private fun updateStreamBuffering() {
        val streaming = player.currentMediaItem?.localConfiguration?.uri?.scheme == "yt"
        org.oxycblt.auxio.music.youtube.StreamBuffering.set(
            streaming && player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        )
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        super.onPlaybackStateChanged(playbackState)
        updateStreamBuffering()

        if (playbackState == Player.STATE_READY) {
            retriedStream = null
            if (transitionAtMs != 0L) {
                if (player.currentMediaItem?.localConfiguration?.uri?.scheme == "yt") {
                    android.util.Log.d(
                        "YtStream",
                        "YT play: ready ${android.os.SystemClock.elapsedRealtime() - transitionAtMs} ms after the song was selected",
                    )
                }
                transitionAtMs = 0L
            }
            fillStreams()
        }



        if (playbackState == Player.STATE_ENDED && player.repeatMode == Player.REPEAT_MODE_OFF) {
            goto(0)
            player.pause()
            sleepTimer.onPausedAtSongEnd()
        }
    }

    /** A streaming song joins the library once 30% of it has been played (30 s when its length is unknown). */
    private fun schedulePromotion(song: Song) {
        val id = song.uri.toString().removePrefix("yt://")
        if (!org.oxycblt.auxio.music.youtube.YtLibrary.isStaged(id)) return
        val at = if (song.durationMs > 0) song.durationMs * 3 / 10 else 30_000L
        player
            .createMessage { _, _ ->
                // Only if that very song is still the one playing when it gets there.
                if (player.currentMediaItem?.song?.uri == song.uri) promoteQueuedYtSong(song)
            }
            .setLooper(android.os.Looper.getMainLooper())
            .setPosition(player.currentMediaItemIndex, at)
            .setDeleteAfterDelivery(true)
            .send()
    }

    /** Every song (local or streaming) is noted for the statistics after 30 s of it (or 30% when it is short). */
    private fun scheduleStats(song: Song) {
        val at = if (song.durationMs > 0) minOf(song.durationMs * 3 / 10, 30_000L) else 30_000L
        player
            .createMessage { _, _ ->
                if (player.currentMediaItem?.song?.uri == song.uri) {
                    djCounted = true
                    val cloud = song.uri.scheme == "yt"
                    org.oxycblt.auxio.stats.ListenLog.record(
                        context,
                        if (cloud) "yt:" + song.uri.toString().removePrefix("yt://") else song.uid.toString(),
                        song.name.resolve(context),
                        song.artists.firstOrNull()?.name?.resolve(context).orEmpty(),
                        song.album.name.resolve(context),
                        song.genres.firstOrNull()?.name?.resolve(context).orEmpty(),
                        song.durationMs,
                        cloud,
                    )
                }
            }
            .setLooper(android.os.Looper.getMainLooper())
            .setPosition(player.currentMediaItemIndex, at)
            .setDeleteAfterDelivery(true)
            .send()
    }

    /** A streamed song goes to the history after 30 s of it (or 30% when it is short). */
    private fun scheduleHistory(song: Song) {
        val at = if (song.durationMs > 0) minOf(song.durationMs * 3 / 10, 30_000L) else 30_000L
        player
            .createMessage { _, _ ->
                if (player.currentMediaItem?.song?.uri == song.uri) {
                    org.oxycblt.auxio.music.youtube.YtHistory.record(
                        context,
                        song.uri.toString().removePrefix("yt://"),
                        song.name.resolve(context),
                        song.artists.firstOrNull()?.name?.resolve(context).orEmpty(),
                    )
                }
            }
            .setLooper(android.os.Looper.getMainLooper())
            .setPosition(player.currentMediaItemIndex, at)
            .setDeleteAfterDelivery(true)
            .send()
    }

    private fun promoteQueuedYtSong(song: Song) {
        val id = song.uri.toString().removePrefix("yt://")
        if (!org.oxycblt.auxio.music.youtube.YtLibrary.promote(id)) return
        restoreScope.launch {
            // Let the song start first: the cover download and the rebuild can wait a moment.
            kotlinx.coroutines.delay(3000)
            org.oxycblt.auxio.music.youtube.YtLibrary.ensureCovers(context)
            if (!musicRepository.refreshFromCache()) musicRepository.requestIndex(true)
        }
    }

    private var continuing = false

    /**
     * When the song that just started is the last of the queue, asks YouTube Music for what comes
     * after it and adds that to the queue, so the music does not stop (like YouTube's own "continue
     * listening").
     */
    private fun continueWithYouTube() {
        if (continuing || player.repeatMode != Player.REPEAT_MODE_OFF) return
        val song = player.currentMediaItem?.song ?: return
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return
        val hasNext =
            timeline.getNextWindowIndex(
                player.currentMediaItemIndex,
                Player.REPEAT_MODE_OFF,
                player.shuffleModeEnabled,
            ) != C.INDEX_UNSET
        if (hasNext || !org.oxycblt.auxio.music.youtube.YtAutoContinue.enabled(context)) return
        continuing = true
        val queued =
            playbackManager.queue.map { it.uri.toString().removePrefix("yt://") }.toHashSet()
        restoreScope.launch {
            try {
                val tracks =
                    org.oxycblt.auxio.music.youtube.YtAutoContinue.nextTracks(context, song, queued)
                // Their small covers first, all at once, so the queue and the player show them.
                kotlinx.coroutines.coroutineScope {
                    tracks.forEach { t ->
                        t.thumbnailUrl?.let { url ->
                            launch { org.oxycblt.auxio.music.youtube.YtCovers.fetch(context, url) }
                        }
                    }
                }
                val songs =
                    tracks.mapNotNull { track ->
                        org.oxycblt.auxio.music.youtube.YtLibrary.stage(track)
                        org.oxycblt.auxio.music.youtube.YtLibrary.adoptCover(context, track)
                        org.oxycblt.auxio.music.youtube.YtLibrary.stagedRemoteSong(
                                context,
                                track.videoId,
                            )
                            ?.let { musicRepository.quickSong(it) }
                    }
                if (songs.isNotEmpty()) {
                    withContext(Dispatchers.Main) { playbackManager.addToQueue(songs) }
                }
            } finally {
                continuing = false
            }
        }
    }

    /** Tells the DJ that [mediaItem] started (a normal transition, or the player swap of the crossfade). */
    private fun djAnnounce(mediaItem: MediaItem?, skipped: Boolean = false) {
        org.oxycblt.auxio.dj.DjVoice.noteSkip(skipped)
        mediaItem?.song?.let { s ->
            org.oxycblt.auxio.dj.DjVoice.onSong(
                context,
                org.oxycblt.auxio.dj.DjMix.keyOf(s),
                s.name.resolve(context),
                s.artists.firstOrNull()?.name?.resolve(context).orEmpty(),
                player.playWhenReady,
                object : org.oxycblt.auxio.dj.DjVoice.Link {
                    override fun same(): Boolean = player.currentMediaItem?.song?.uri == s.uri

                    override fun pause() {
                        player.playWhenReady = false
                    }

                    override fun resume() {
                        player.playWhenReady = true
                    }

                    override fun remaining(): Long {
                        val d = player.duration
                        return if (d == C.TIME_UNSET || d <= 0L) -1L else d - player.currentPosition
                    }

                    override fun nextKey(): String? {
                        val i = player.nextMediaItemIndex
                        return if (i < 0) null
                        else player.getMediaItemAt(i).song?.let { org.oxycblt.auxio.dj.DjMix.keyOf(it) }
                    }

                    override fun holdCrossfade(hold: Boolean) {
                        djHoldCrossfade = hold
                    }

                    override fun setDuck(f: Float) {
                        djFadeFactor = f
                        applyVolume()
                    }
                },
            )
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {


        super.onMediaItemTransition(mediaItem, reason)
        org.oxycblt.auxio.dj.DjVoice.log(
            "transición (motivo " + reason + "): " + (mediaItem?.song?.let { it.name.resolve(context) } ?: "sin canción")
        )
        // A new song: drop any lost-connection countdown and get the next YouTube song ready.
        StreamLoss.clear()
        updateStreamBuffering()
        scheduleCount()

        transitionAtMs = android.os.SystemClock.elapsedRealtime()

        prefetchNextStream()
        // A streaming song that was only queued joins the library once it plays.
        mediaItem?.song?.takeIf { it.uri.scheme == "yt" }?.let {
            schedulePromotion(it)
            scheduleHistory(it)
        }
        // The DJ: a song cut short by the person (next / another song of the queue) counts against its artist.
        djSong?.let { prev ->
            if (
                !djCounted &&
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                    android.os.SystemClock.elapsedRealtime() - djStartedAt >= 800L
            ) {
                org.oxycblt.auxio.dj.DjTaste.skipped(
                    context,
                    org.oxycblt.auxio.dj.DjMix.keyOf(prev),
                    prev.artists.firstOrNull()?.name?.resolve(context).orEmpty(),
                    prev.genres.firstOrNull()?.name?.resolve(context).orEmpty(),
                )
            }
        }
        djSong = mediaItem?.song
        djStartedAt = android.os.SystemClock.elapsedRealtime()
        djCounted = false
        djAnnounce(mediaItem, reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

        mediaItem?.song?.let { scheduleStats(it) }
        continueWithYouTube()





                crossfade.onTransition()
        bundle.dynamics.onSongChanged()


        // A new queue replacing the old one is not "another song" for the sleep timer.
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
            sleepTimer.onSongStarted()
        }

        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            playbackManager.ack(this, StateAck.IndexMoved)
            deferSave()
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        super.onEvents(player, events)

        // So many actions trigger progression changes that it becomes easier just to handle it
        // in an ExoPlayer callback anyway. This doesn't really cause issues anywhere.
        if (
            events.containsAny(
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
            )
        ) {
            L.d("Player state changed, must synchronize state")
            playbackManager.ack(this, StateAck.ProgressionChanged)
        }
    }

    private fun streamUris(): List<android.net.Uri> = buildList {
        // The current and the next songs of the queue.
        player.currentMediaItem?.localConfiguration?.uri?.let { add(it) }
        val next = player.nextMediaItemIndex
        if (next >= 0) player.getMediaItemAt(next).localConfiguration?.uri?.let { add(it) }
    }

    private fun prefetchNextStream() {
        // Stream address ready early for the current and the next YouTube songs.
        // Index 1 is the next song: its first seconds are saved too.
        streamUris().forEachIndexed { i, uri -> YtStreamResolver.prefetch(uri, head = i == 1) }
    }

    /** Called once the song is playing, so saving it in full never slows down its own start. */
    private fun fillStreams() {
        YtAudioCache.keepFilled(context, streamUris())
    }

    private var transitionAtMs = 0L
    // The DJ: the song playing, when it began, and whether it already counted as listened to.
    private var djSong: Song? = null
    private var djStartedAt = 0L
    private var djCounted = false

    private var retriedStream: android.net.Uri? = null

    override fun onPlayerError(error: PlaybackException) {
        L.e("Player error occurred")
        L.e(error.stackTraceToString())
        val uri = player.currentMediaItem?.localConfiguration?.uri
        if (uri != null && uri.scheme == "yt") {
            // The stream address of a YouTube song expires: after a long pause, get a new one once.
            if (
                error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                    retriedStream != uri
            ) {
                retriedStream = uri
                YtStreamResolver.invalidate(uri)
                player.prepare()
                return
            }
            // Connection lost: warn and count down instead of skipping silently. If the song was
            // paused anyway there is nothing to skip; pressing play tries again.
            if (player.playWhenReady) {
                StreamLoss.start(
                    timerScope,
                    3,
                    onTimeout = {
                        player.prepare()
                        playbackManager.next()
                    },
                    onCancel = { player.playWhenReady = false },
                )
            }
            return
        }
        // If there's any issue with a local song, just go to the next one.
        player.prepare()
        playbackManager.next()
    }

    private fun broadcastAudioEffectAction(event: String) {
        L.d("Broadcasting AudioEffect event: $event")
        context.sendBroadcast(
            Intent(event)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        )
    }

    // --- MUSICREPOSITORY METHODS ---

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.partial) return
        if (
            !changes.partial &&
            changes.deviceLibrary &&
            musicRepository.library?.takeIf { !it.empty() } != null
        ) {
            // We now have a library, see if we have anything we need to do.
            L.d("Library obtained, requesting action")
            playbackManager.requestAction(this)
        }
    }

    // --- PLAYBACKSETTINGS OVERRIDES ---

    override fun onPauseOnRepeatChanged() {
        super.onPauseOnRepeatChanged()
        updatePauseOnRepeat()
    }

    private fun updatePauseOnRepeat() {
        player.pauseAtEndOfMediaItems =
            (player.repeatMode == Player.REPEAT_MODE_ONE && playbackSettings.pauseOnRepeat) ||
                sleepTimer.pauseAtEndRequested
    }

    // --- SLEEP TIMER HOST ---

    override val isPlayingNow: Boolean
        get() = player.isPlaying

    override fun refreshPauseAtEnd() = updatePauseOnRepeat()

    override fun fadeOutAndPause() {
        fadeJob?.cancel()
        fadeJob = timerScope.launch {
            for (step in FADE_STEPS downTo 1) {
                timerFadeFactor = step / FADE_STEPS.toFloat()
                applyVolume()
                delay(FADE_MS / FADE_STEPS)
            }
            player.pause()
            timerFadeFactor = 1f
            applyVolume()
        }
    }

    override fun cancelFade() {
        fadeJob?.cancel()
        fadeJob = null
        timerFadeFactor = 1f
        applyVolume()
    }

    private fun applyVolume() {
        player.volume = songFadeFactor * timerFadeFactor * djFadeFactor
    }

    /**
     * Build the player that will take over for a crossfade: same queue, same order, sitting on the
     * next song, silent and paused.
     */
    private fun buildIncoming(): Incoming? {
        val old = player
        val timeline = old.currentTimeline
        if (timeline.isEmpty) return null
        val nextIndex =
            timeline.getNextWindowIndex(
                old.currentMediaItemIndex,
                old.repeatMode,
                old.shuffleModeEnabled,
            )
        if (nextIndex == C.INDEX_UNSET) return null
        val signature = queueSignature(old)
        val shuffleOrder = if (old.shuffleModeEnabled) old.unscrambleQueueIndices() else null

        val incoming = newBundle()
        val p = incoming.player
        try {
            // Own audio session: sound effects work on everything an audio session plays, so a
            // shared one would make the two players affect each other during the fade.
            p.volume = 0f
            p.setMediaItems((0 until old.mediaItemCount).map { old.getMediaItemAt(it) })
            if (shuffleOrder != null) {
                p.shuffleModeEnabled = true
                p.setShuffleOrder(BetterShuffleOrder(shuffleOrder.toIntArray()))
            }
            p.repeatMode = old.repeatMode
            p.seekTo(nextIndex, 0L)
            p.playWhenReady = false
            // The song gain must be right before any audio goes through the processor.
            incoming.replayGain.applyFor(p.getMediaItemAt(nextIndex).song)
            p.prepare()
        } catch (e: Exception) {
            p.release()
            throw e
        }
        pendingBundle = incoming
        return Incoming(p, signature)
    }

    private var pendingBundle: PlayerBundle? = null

    private fun queueSignature(p: ExoPlayer): Any =
        listOf(
            (0 until p.mediaItemCount).map { p.getMediaItemAt(it).localConfiguration?.tag },
            p.unscrambleQueueIndices(),
            p.shuffleModeEnabled,
        )

    /** Make [incoming] the main player. [outgoing] keeps playing, but the app lets go of it. */
    private fun swapPlayers(incoming: Incoming, outgoing: ExoPlayer) {
        val newBundle = checkNotNull(pendingBundle) { "No prepared player" }
        pendingBundle = null
        check(newBundle.player === incoming.player)

        // Let go of the old player without touching its sound.
        outgoing.removeListener(this)
        bundle.replayGain.release()
        // Only one player may hold audio focus, the new one asks for it.
        outgoing.setAudioAttributes(MUSIC_ATTRIBUTES, false)
        outgoing.pauseAtEndOfMediaItems = true
        outgoing.repeatMode = Player.REPEAT_MODE_OFF

        if (openAudioEffectSession) {
            broadcastAudioEffectAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        bundle = newBundle
        val p = newBundle.player
        // The equalizer follows the main player to its own session.
        equalizer.attach(p.audioSessionId)
        if (openAudioEffectSession) {
            broadcastAudioEffectAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
        }
        p.addListener(this)
        updatePauseOnRepeat()
        applySpeed()
        // Starts silent, the crossfade raises it.
        songFadeFactor = 0f
        applyVolume()
        p.playWhenReady = true
        // The crossfade swap has no "song changed" event: the DJ is told here.
        org.oxycblt.auxio.dj.DjVoice.log("cambio de reproductor (crossfade)")
        djAnnounce(p.currentMediaItem)


        sleepTimer.onSongStarted()
        playbackManager.ack(this, StateAck.IndexMoved)
        // Only now does the gain follow the playback state, which already holds this song.
        newBundle.replayGain.attach()
        deferSave()
    }

    /** Start or stop following the song position so the crossfade can run. */
    private fun updateCrossfade() {
        // A running fade finishes by itself.
        if (crossfade.isFading) return
        crossfadeJob?.cancel()
        crossfadeJob = null
        val fadeMs = songFade.ms.value
        // The user's intent decides, not isPlaying, which briefly drops while buffering.
        if (fadeMs <= 0 || !player.playWhenReady) {
            crossfade.stop()
            return
        }
        crossfadeJob = timerScope.launch {
            while (true) {
                val requested = songFade.ms.value
                if (!crossfade.isFading && (requested <= 0 || !player.playWhenReady)) {
                    crossfade.stop()
                    break
                }
                if (!crossfade.isFading && djHoldCrossfade) {
                    // The DJ talks next: the song ends by itself and the DJ comes in.
                    crossfade.stop("the DJ talks next")
                } else {
                    crossfade.tick(requested)
                }
                delay(if (crossfade.isFading) CROSSFADE_FADING_TICK_MS else CROSSFADE_TICK_MS)
            }
        }
    }

    private fun save(cb: () -> Unit) {
        saveJob {
            if (sessionOngoing) {
                persistenceRepository.saveState(playbackManager.toSavedState())
            }
            withContext(Dispatchers.Main) { cb() }
        }
    }

    private fun deferSave() {
        saveJob {
            L.d("Waiting for save buffer")
            delay(SAVE_BUFFER.milliseconds)
            yield()
            L.d("Committing saved state")
            if (sessionOngoing) {
                persistenceRepository.saveState(playbackManager.toSavedState())
            }
        }
    }

    private fun saveJob(block: suspend () -> Unit) {
        currentSaveJob?.let {
            L.d("Discarding prior save job")
            it.cancel()
        }
        currentSaveJob = saveScope.launch { block() }
    }

    private fun Song.buildMediaItem() = MediaItem.Builder().setUri(uri).setTag(this).build()

    private val MediaItem.song: Song?
        get() = this.localConfiguration?.tag as? Song?

    private fun Player.unscrambleQueueIndices(): List<Int> {
        val timeline = currentTimeline
        if (timeline.isEmpty) {
            return emptyList()
        }
        val queue = mutableListOf<Int>()

        // Add the active queue item.
        val currentMediaItemIndex = currentMediaItemIndex
        queue.add(currentMediaItemIndex)

        // Fill queue alternating with next and/or previous queue items.
        var firstMediaItemIndex = currentMediaItemIndex
        var lastMediaItemIndex = currentMediaItemIndex
        val shuffleModeEnabled = shuffleModeEnabled
        while ((firstMediaItemIndex != C.INDEX_UNSET || lastMediaItemIndex != C.INDEX_UNSET)) {
            // Begin with next to have a longer tail than head if an even sized queue needs to be
            // trimmed.
            if (lastMediaItemIndex != C.INDEX_UNSET) {
                lastMediaItemIndex =
                    timeline.getNextWindowIndex(
                        lastMediaItemIndex,
                        Player.REPEAT_MODE_OFF,
                        shuffleModeEnabled,
                    )
                if (lastMediaItemIndex != C.INDEX_UNSET) {
                    queue.add(lastMediaItemIndex)
                }
            }
            if (firstMediaItemIndex != C.INDEX_UNSET) {
                firstMediaItemIndex =
                    timeline.getPreviousWindowIndex(
                        firstMediaItemIndex,
                        Player.REPEAT_MODE_OFF,
                        shuffleModeEnabled,
                    )
                if (firstMediaItemIndex != C.INDEX_UNSET) {
                    queue.add(0, firstMediaItemIndex)
                }
            }
        }

        return queue
    }

    class Factory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val playbackManager: PlaybackStateManager,
        private val persistenceRepository: PersistenceRepository,
        private val playbackSettings: PlaybackSettings,
        private val commandFactory: PlaybackCommand.Factory,
        private val mediaSourceFactory: MediaSource.Factory,
        private val replayGainProvider: Provider<ReplayGainAudioProcessor>,
        private val musicRepository: MusicRepository,
        private val imageSettings: ImageSettings,
        private val equalizer: EqualizerController,
        private val dynamicsProvider: Provider<DynamicsAudioProcessor>,
        private val sleepTimer: SleepTimer,
        private val songFade: SongFade,
    ) {
        fun create(): ExoPlaybackStateHolder {
            return ExoPlaybackStateHolder(
                context,
                newBundle(),
                ::newBundle,
                playbackManager,
                persistenceRepository,
                playbackSettings,
                commandFactory,
                musicRepository,
                imageSettings,
                equalizer,
                sleepTimer,
                songFade,
            )
        }

        /**
         * Build a player with its own audio processors. They keep state about the stream they are
         * on, so two players playing at once (a crossfade) cannot share them.
         */
        private fun newBundle(): PlayerBundle {
            val replayGainProcessor = replayGainProvider.get()
            val dynamicsProcessor = dynamicsProvider.get()
            // Since Auxio is a music player, only specify an audio renderer to save
            // battery/apk size/cache size]
            val audioRenderer = RenderersFactory { handler, _, audioListener, _, _ ->
                arrayOf<BaseRenderer>(
                    FfmpegAudioRenderer(
                        handler,
                        audioListener,
                        replayGainProcessor,
                        dynamicsProcessor,
                    ),
                    MediaCodecAudioRenderer(
                        context,
                        MediaCodecSelector.DEFAULT,
                        handler,
                        audioListener,
                        DefaultAudioSink.Builder(context)
                            .setAudioProcessors(
                                arrayOf<AudioProcessor>(replayGainProcessor, dynamicsProcessor)
                            )
                            .build(),
                    ),
                )
            }

            val exoPlayer =
                ExoPlayer.Builder(context, audioRenderer)
                    .setMediaSourceFactory(mediaSourceFactory)
                    // Start with half a second buffered (default 2.5 s) so songs begin sooner.
                    .setLoadControl(
                        androidx.media3.exoplayer.DefaultLoadControl.Builder()
                            .setBufferDurationsMs(50_000, 50_000, 500, 1_500)
                            .build()
                    )

                    // Enable automatic WakeLock support
                    .setWakeMode(C.WAKE_MODE_LOCAL)
                    // Signal that we are a music player.
                    .setAudioAttributes(MUSIC_ATTRIBUTES, true)
                    .build()

            return PlayerBundle(exoPlayer, replayGainProcessor, dynamicsProcessor)
        }
    }

    private companion object {
        const val SAVE_BUFFER = 5000L
        const val FADE_MS = 4000L
        const val FADE_STEPS = 40
        const val CROSSFADE_TICK_MS = 150L
        const val BOOST_SYNC_MS = 500L
        const val CROSSFADE_FADING_TICK_MS = 40L
    }
}
