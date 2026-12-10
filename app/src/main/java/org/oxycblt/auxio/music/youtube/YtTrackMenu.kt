package org.oxycblt.auxio.music.youtube

import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.home.YtCollectionSheet
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel

/** The menu of a streaming song that may not be in the library yet (search, lists, shelves). */
object YtTrackMenu {
    private const val PLAY_NEXT = 1
    private const val QUEUE = 2
    private const val PLAYLIST = 3
    private const val ARTIST = 4
    private const val SAVE = 5
    private const val DOWNLOAD = 6
    private const val DJ_ASK = 7


    fun show(fragment: Fragment, anchor: View, track: YtTrack) {
        val context = anchor.context
        val provider = ViewModelProvider(fragment.requireActivity())
        val music = provider[MusicViewModel::class.java]
        val play = provider[PlaybackViewModel::class.java]
        PopupMenu(context, anchor).apply {
            menu.add(0, PLAY_NEXT, 0, context.getString(R.string.lbl_ytm_play_next))
            menu.add(0, QUEUE, 1, context.getString(R.string.lbl_ytm_queue))
            menu.add(0, PLAYLIST, 2, context.getString(R.string.lbl_ytm_playlist))
            if (track.artist.isNotBlank()) {
                menu.add(0, ARTIST, 3, context.getString(R.string.lbl_ytm_artist))
            }
            menu.add(0, SAVE, 4, context.getString(R.string.lbl_ytm_save))
            menu.add(0, DOWNLOAD, 5, context.getString(R.string.lbl_yt_download))
            if (org.oxycblt.auxio.dj.DjVoice.state != 0) menu.add(0, DJ_ASK, 6, "Pedir al DJ")

            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    PLAY_NEXT ->
                        music.addYouTubeSong(track) { song ->
                            play.playNext(song)
                            Toast.makeText(context, R.string.lbl_ytm_will_play_next, Toast.LENGTH_SHORT)
                                .show()
                        }
                    QUEUE ->
                        music.addYouTubeSong(track) { song ->
                            play.addToQueue(song)
                            Toast.makeText(context, R.string.lbl_ytm_queued, Toast.LENGTH_SHORT).show()
                        }
                    PLAYLIST -> music.saveYouTubeSong(track) { song -> music.addToPlaylist(song) }
                    SAVE ->
                        music.saveYouTubeSong(track) {
                            Toast.makeText(
                                    context,
                                    context.getString(R.string.fmt_ytm_saved, track.title),
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                        }
                    DJ_ASK ->
                        music.addYouTubeSong(track) { song ->
                            org.oxycblt.auxio.dj.DjRequest.choose(fragment.requireActivity(), song)
                        }
                    ARTIST -> openArtist(fragment, track.artist)

                    DOWNLOAD -> {
                        val app = context.applicationContext
                        YtDownloadDialog.askNotificationPermission(context)
                        YtDownloadService.enqueue(app, track)
                        Toast.makeText(
                                context,
                                context.getString(R.string.fmt_yt_queued, track.title),
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                }
                true
            }
            show()
        }
    }

    private fun openArtist(fragment: Fragment, artist: String) {
        // "A, B" or "A & B": the first one is the main artist.
        val name = artist.split(",", "&").first().trim()
        fragment.lifecycleScope.launch {
            val found =
                withContext(Dispatchers.IO) {
                    try {
                        YtArtistLookup.find(name)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
            val context = fragment.context ?: return@launch
            if (found == null) {
                Toast.makeText(context, R.string.lbl_yt_artist_not_found, Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (fragment.isAdded) YtCollectionSheet.open(fragment.childFragmentManager, found)
        }
    }
}
