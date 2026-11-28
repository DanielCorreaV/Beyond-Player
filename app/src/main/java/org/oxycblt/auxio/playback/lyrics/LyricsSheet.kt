/*
 * Copyright (c) 2026 Beyond Player
 * LyricsSheet.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.playback.lyrics

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BackportBottomSheetDialogFragment
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.music.youtube.YtLibrary
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.musikr.Song

/**
 * The lyrics of the song that is playing. Nothing is looked up until this sheet is opened, and only
 * for songs that are in the library (local ones, or streaming ones that were saved).
 */
@AndroidEntryPoint
class LyricsSheet : BackportBottomSheetDialogFragment() {
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private var start: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = requireContext()
        val d = resources.displayMetrics.density
        val onSurface =
            MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0)
        val variant =
            MaterialColors.getColor(
                context,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                0,
            )
        val pad = (20 * d).toInt()

        val title =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_TitleLarge
                )
                setTextColor(onSurface)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        val artist =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodyMedium
                )
                setTextColor(variant)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        val progress =
            ProgressBar(context).apply {
                isIndeterminate = true
                visibility = View.GONE
            }
        val status =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodyLarge
                )
                setTextColor(variant)
                gravity = Gravity.CENTER
                setPadding(pad, pad, pad, pad)
                visibility = View.GONE
            }
        val body =
            TextView(context).apply {
                textSize = 18f
                setLineSpacing(0f, 1.3f)
                setTextColor(onSurface)
                setTextIsSelectable(true)
                setPadding(pad, (8 * d).toInt(), pad, (8 * d).toInt())
            }
        val credit =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_LabelSmall
                )
                setTextColor(variant)
                setPadding(pad, 0, pad, pad)
            }
        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(body)
                addView(credit)
            }
        val scroll = NestedScrollView(context).apply { addView(column) }
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = (resources.displayMetrics.heightPixels * 0.6f).toInt()
                setPadding(pad, pad, pad, 0)
                addView(title)
                addView(artist)
                addView(progress)
                addView(status)
                addView(
                    scroll,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                        .apply { topMargin = (8 * d).toInt() },
                )
            }

        // Follows the song while the sheet is open; a new song cancels the lookup of the old one.
        start = {
          viewLifecycleOwner.lifecycleScope.launch {
            playbackModel.song.collectLatest { song ->
                body.text = ""
                credit.text = ""
                status.visibility = View.GONE
                progress.visibility = View.GONE
                if (song == null) return@collectLatest
                title.text = song.name.resolve(context)
                artist.text = song.artists.resolveNames(context)
                if (!inLibrary(song)) {
                    status.setText(R.string.lbl_lyrics_save)
                    status.visibility = View.VISIBLE
                    return@collectLatest
                }
                progress.visibility = View.VISIBLE
                val lyrics = LyricsRepository.load(context, queryOf(song))
                progress.visibility = View.GONE
                val text = lyrics?.text()
                when {
                    lyrics == null -> {
                        status.setText(R.string.lbl_lyrics_none)
                        status.visibility = View.VISIBLE
                    }
                    lyrics.instrumental && text == null -> {
                        status.setText(R.string.lbl_lyrics_instrumental)
                        status.visibility = View.VISIBLE
                    }
                    text == null -> {
                        status.setText(R.string.lbl_lyrics_none)
                        status.visibility = View.VISIBLE
                    }
                    else -> {
                        body.text = text
                        credit.text = getString(R.string.lbl_lyrics_source, lyrics.source)
                    }
                }
            }
          }
        }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // The view's lifecycle only exists from here on.
        start?.invoke()
        start = null
    }

    private fun inLibrary(song: Song) =
        song.uri.scheme != "yt" || YtLibrary.contains(song.uri.toString().removePrefix("yt://"))

    private fun queryOf(song: Song): LyricsQuery {
        val context = requireContext()
        val streamed = song.uri.scheme == "yt"
        val artist =
            song.artists.firstOrNull()?.name?.resolve(context) ?: song.artists.resolveNames(context)
        return LyricsQuery(
            title = cleanTitle(song.name.resolve(context)),
            artist = artist.replace(TOPIC, "").trim(),
            // A streamed song's album is only a placeholder, so it would only hurt the match.
            album = if (streamed) null else song.album.name.resolve(context),
            durationSec = (song.durationMs / 1000).toInt(),
        )
    }

    private fun cleanTitle(t: String) = t.replace(NOISE, "").replace(TOPIC, "").trim()

    companion object {
        private val NOISE =
            Regex(
                """\s*[(\[][^)\]]*(official|video|lyric|audio|visualizer|clip|hd|4k|letra)[^)\]]*[)\]]""",
                RegexOption.IGNORE_CASE,
            )
        private val TOPIC = Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE)

        fun show(activity: FragmentActivity) {
            LyricsSheet().show(activity.supportFragmentManager, "lyrics")
        }
    }
}
