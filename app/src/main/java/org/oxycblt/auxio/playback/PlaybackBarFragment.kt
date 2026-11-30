/*
 * Copyright (c) 2022 Auxio Project
 * PlaybackBarFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import org.oxycblt.auxio.music.youtube.showStreamingCloud


import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import android.view.LayoutInflater
import androidx.fragment.app.activityViewModels
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentPlaybackBarBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.ui.AppStyle
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingFragment] that shows the current playback state in a compact manner.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class PlaybackBarFragment : ViewBindingFragment<FragmentPlaybackBarBinding>() {
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    @Inject lateinit var uiSettings: UISettings

    /** True while a finger drags the progress line of the bar. */
    private var scrubbing = false

    private fun setupNeonBar(binding: FragmentPlaybackBarBinding) {
        if (uiSettings.style == AppStyle.CLASSIC) return
        val d = resources.displayMetrics.density
        val card =
            GradientDrawable().apply {
                cornerRadius = 22 * d
                setColor(MaterialColors.getColor(binding.root, MR.attr.colorSurfaceContainerHigh))
                setStroke(
                    ((if (uiSettings.style == AppStyle.POP) 2 else 1) * d).toInt(),
                    MaterialColors.getColor(
                        binding.root,
                        if (uiSettings.style == AppStyle.POP) MR.attr.colorOnSurface
                        else MR.attr.colorOutlineVariant,
                    ),
                )
            }
        // A card inset from the edges: drawn as an inset background, content padded to match.
        binding.root.background =
            InsetDrawable(
                card,
                (10 * d).toInt(),
                (6 * d).toInt(),
                (10 * d).toInt(),
                (2 * d).toInt(),
            )
        binding.root.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentPlaybackBarBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentPlaybackBarBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)
        setupNeonBar(binding)

        // --- UI SETUP ---
        binding.root.apply {
            setOnClickListener { playbackModel.openPlayback() }
            setOnLongClickListener {
                playbackModel.song.value?.let(detailModel::showAlbum)
                true
            }
        }

        // Dragging along the thin line at the bottom of the bar seeks.
        val stripPx = 28 * resources.displayMetrics.density
        val bar = binding.playbackProgressBar
        binding.root.setOnTouchListener { v, e ->
            val fraction = (e.x / v.width.toFloat()).coerceIn(0f, 1f)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN ->
                    if (e.y >= v.height - stripPx && bar.max > 0 && !bar.isIndeterminate) {
                        scrubbing = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        bar.progress = (fraction * bar.max).toInt()
                        true
                    } else {
                        false
                    }
                android.view.MotionEvent.ACTION_MOVE ->
                    if (scrubbing) {
                        bar.progress = (fraction * bar.max).toInt()
                        true
                    } else {
                        false
                    }
                android.view.MotionEvent.ACTION_UP ->
                    if (scrubbing) {
                        scrubbing = false
                        playbackModel.seekTo((fraction * bar.max).toLong())
                        true
                    } else {
                        false
                    }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    scrubbing = false
                    false
                }
                else -> false
            }
        }

        // Set up marquee on song information
        binding.playbackSong.isSelected = true
        binding.playbackInfo.isSelected = true

        // Set up actions
        binding.playbackPlayPause.setOnClickListener { playbackModel.togglePlaying() }
        // "Previous", in front of pause and in the same button group.
        if (binding.playbackControlsContainer.findViewById<android.view.View>(R.id.playback_prev_action) == null) {
            val prev =
                LayoutInflater.from(requireContext())
                    .inflate(R.layout.view_bar_prev, binding.playbackControlsContainer, false)
            prev.setOnClickListener { playbackModel.prev() }
            binding.playbackControlsContainer.addView(prev, 0)
        }

        // -- VIEWMODEL SETUP ---
        collectImmediately(playbackModel.song, ::updateSong)
        collectImmediately(playbackModel.isPlaying, ::updatePlaying)
        collectImmediately(
            org.oxycblt.auxio.music.youtube.StreamBuffering.loading,
            ::updateLoading,
        )

        collectImmediately(playbackModel.positionDs, ::updatePosition)
        collectImmediately(
            playbackModel.currentBarAction,
            playbackModel.repeatMode,
            playbackModel.isShuffled,
            ::updateBarAction,
        )
    }

    override fun onDestroyBinding(binding: FragmentPlaybackBarBinding) {
        super.onDestroyBinding(binding)
        binding.playbackSecondaryAction.clearPendingIcon()
        // Marquee elements leak if they are not disabled when the views are destroyed.
        binding.playbackSong.isSelected = false
        binding.playbackInfo.isSelected = false
    }

    private fun updateSong(song: Song?) {
        if (song == null) {
            // Nothing to do.
            return
        }

        val context = requireContext()
        val binding = requireBinding()
        binding.playbackCover.bind(song)
        binding.playbackSong.text = song.name.resolve(context)
        binding.playbackSong.showStreamingCloud(song)

        binding.playbackInfo.text = song.artists.resolveNames(context)
        binding.playbackProgressBar.max = song.durationMs.msToDs().toInt()
    }

    /** The thin line of the mini player runs while a streaming song waits for its first audio. */
    private fun updateLoading(loading: Boolean) {
        val bar = requireBinding().playbackProgressBar
        if (bar.isIndeterminate != loading) bar.isIndeterminate = loading
    }

    private fun updatePlaying(isPlaying: Boolean) {

        requireBinding().playbackPlayPause.isChecked = isPlaying
    }

    private fun updatePosition(positionDs: Long) {
        if (!scrubbing) {
            requireBinding().playbackProgressBar.progress = positionDs.toInt()
        }
    }

    private fun updateBarAction(
        actionMode: ActionMode,
        repeatMode: RepeatMode,
        isShuffled: Boolean,
    ) {
        val binding = requireBinding()
        when (actionMode) {
            ActionMode.NEXT -> {
                L.d("Using skip next action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setIconResource(R.drawable.ic_skip_next_24)
                        contentDescription = getString(R.string.desc_skip_next)
                        setOnClickListener { playbackModel.next() }
                        isChecked = false
                        tag = actionMode
                    }
                }
            }
            ActionMode.REPEAT -> {
                L.d("Using repeat mode action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        contentDescription = getString(R.string.desc_change_repeat)
                        setOnClickListener { playbackModel.toggleRepeatMode() }
                        tag = actionMode
                    }
                    setIconResource(repeatMode.icon)
                    isChecked = repeatMode != RepeatMode.NONE
                }
            }
            ActionMode.SHUFFLE -> {
                L.d("Using shuffle action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setIconResource(R.drawable.sel_shuffle_state_24)
                        contentDescription = getString(R.string.desc_shuffle)
                        setOnClickListener { playbackModel.toggleShuffled() }
                        tag = actionMode
                    }
                    isChecked = isShuffled
                }
            }
        }
    }
}
