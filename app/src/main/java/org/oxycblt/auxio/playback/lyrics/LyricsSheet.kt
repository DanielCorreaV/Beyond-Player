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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BackportBottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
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
 * for songs that are in the library (local ones, or streaming ones that were saved). Synced lyrics
 * follow the song: the current line is highlighted and kept in the middle; tapping a line jumps
 * there, and the delay buttons correct a lyric that is out of step with this version of the song.
 */
@AndroidEntryPoint
class LyricsSheet : BackportBottomSheetDialogFragment() {
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private var start: (() -> Unit)? = null
    private var popup: View? = null
    private var floatingBar: View? = null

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
                    com.google.android.material.R.style.TextAppearance_Material3_BodyLarge
                )
                setTextColor(onSurface)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        val artist =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodySmall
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
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            }
        val scroll = NestedScrollView(context).apply { addView(body) }

        // Synced view
        var offsetMs = 0L
        var recompute: () -> Unit = {}
        // Following the song is paused while the user scrolls on their own; the button resumes it.
        var following = true
        val resume =
            MaterialButton(context).apply {
                setText(R.string.lbl_lyrics_sync)
                visibility = View.GONE
            }
        val lineAdapter =
            LineAdapter(onSurface, d) { line ->
                following = true
                resume.visibility = View.GONE
                playbackModel.seekTo(((line.timeMs + offsetMs).coerceAtLeast(0L)) / 100)
            }
        lineAdapter.zoom =
            try {
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean(ZOOM_KEY, true)
            } catch (e: Exception) {
                true
            }
        val lm = LinearLayoutManager(context)
        val lines =
            RecyclerView(context).apply {
                layoutManager = lm
                adapter = lineAdapter
                itemAnimator = null
                // Else the bottom sheet takes part of every programmatic scroll and the list bounces.
                isNestedScrollingEnabled = false
                clipToPadding = false
                overScrollMode = View.OVER_SCROLL_NEVER
                // Room above the first and below the last line, so each one can reach the anchor.
                val h = resources.displayMetrics.heightPixels
                setPadding(0, h / 2, 0, (h * 0.7f).toInt())
                addOnScrollListener(
                    object : RecyclerView.OnScrollListener() {
                        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                            if (newState == RecyclerView.SCROLL_STATE_DRAGGING && following) {
                                following = false
                                resume.visibility = View.VISIBLE
                            }
                        }
                    }
                )
            }
        val linesFrame =
            android.widget.FrameLayout(context).apply {
                visibility = View.GONE
                addView(
                    lines,
                    android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        // Where the TOP of the current line goes, in the list's own coordinates: a fixed point of the
        // screen, so a line of two rows starts where a line of one row does and the eyes do not move.
        fun anchor(): Int {
            val at = IntArray(2)
            lines.getLocationOnScreen(at)
            return (resources.displayMetrics.heightPixels * ANCHOR).toInt() - at[1]
        }
        // Moves the list so the row [idx] starts at the anchor (needs the row to be on screen).
        fun nudge(idx: Int, animate: Boolean) {
            val v = lm.findViewByPosition(idx) ?: return
            val dy = v.top - anchor()
            if (Math.abs(dy) < 2) return
            if (animate) {
                lines.smoothScrollBy(
                    0,
                    dy,
                    EASE,
                    500,
                )
            } else {
                lines.scrollBy(0, dy)
            }
        }
        fun centerOn(idx: Int, allowSmooth: Boolean) {
            if (allowSmooth && lm.findViewByPosition(idx) != null) {
                nudge(idx, true)
                return
            }
            // Far away or first time: jump, then fix the last pixels.
            lm.scrollToPositionWithOffset(idx, anchor() - lines.paddingTop)
            lines.post { nudge(idx, false) }
            // The sheet is still sliding in right after opening, so measure the middle again once it stops.
            lines.postDelayed({ if (following && lineAdapter.current == idx) nudge(idx, true) }, 450)
        }
        val offsetLabel =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_LabelMedium
                )
                setTextColor(variant)
            }
        fun paintOffset() {
            offsetLabel.text =
                getString(
                    R.string.lbl_lyrics_delay,
                    String.format(Locale.getDefault(), "%+.1f", offsetMs / 1000.0),
                )
        }
        fun stepButton(label: String, delta: Long) =
            MaterialButton(
                    context,
                    null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle,
                )
                .apply {
                    text = label
                    setOnClickListener {
                        offsetMs += delta
                        playbackModel.song.value?.let { saveOffset(it, offsetMs) }
                        paintOffset()
                        recompute()
                    }
                }
        val tools =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(offsetLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(stepButton("−0.5", -500L))
                addView(
                    stepButton("+0.5", 500L),
                    LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { marginStart = (8 * d).toInt() },
                )
            }
        val gear =
            android.widget.ImageButton(context).apply {
                setImageResource(R.drawable.ic_lyrics_gear_24)
                setColorFilter(variant)
                contentDescription = context.getString(R.string.lbl_lyrics_settings)
                val tv = android.util.TypedValue()
                context.theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless,
                    tv,
                    true,
                )
                setBackgroundResource(tv.resourceId)
                visibility = View.GONE
            }
        val zoomSwitch =
            com.google.android.material.materialswitch.MaterialSwitch(context).apply {
                setText(R.string.lbl_lyrics_zoom)
                setTextColor(onSurface)
                isChecked = lineAdapter.zoom
                setOnCheckedChangeListener { _, on ->
                    lineAdapter.zoom = on
                    try {
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                            .edit()
                            .putBoolean(ZOOM_KEY, on)
                            .apply()
                    } catch (e: Exception) {}
                    lineAdapter.refresh()
                }
            }
        val panel =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                addView(zoomSwitch)
                addView(tools)
            }
        gear.setOnClickListener {
            panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val awakeButton =
            android.widget.ImageButton(context).apply {
                setImageResource(
                    org.oxycblt.auxio.playback.KeepAwake.iconRes(
                        org.oxycblt.auxio.playback.KeepAwake.mode.value
                    )
                )
                setColorFilter(variant)
                contentDescription = context.getString(R.string.lbl_keep_awake)
                val tv = android.util.TypedValue()
                context.theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless,
                    tv,
                    true,
                )
                setBackgroundResource(tv.resourceId)
                setOnClickListener {
                    val mode = org.oxycblt.auxio.playback.KeepAwake.cycle(context)
                    setImageResource(org.oxycblt.auxio.playback.KeepAwake.iconRes(mode))
                    android.widget.Toast
                        .makeText(
                            context,
                            org.oxycblt.auxio.playback.KeepAwake.messageRes(mode),
                            android.widget.Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            }
        val headerRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(context).apply {
                        setTextAppearance(
                            com.google.android.material.R.style.TextAppearance_Material3_TitleLarge
                        )
                        setTextColor(onSurface)
                        setText(R.string.lbl_lyrics)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(awakeButton, LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt()))
                addView(gear, LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt()))
            }
        val credit =
            TextView(context).apply {
                setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_LabelSmall
                )
                setTextColor(variant)
                setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
            }
        // The mini player: the way back to the big player (tap the title) and the basic controls.
        fun transport(icon: Int, desc: Int, onClick: () -> Unit) =
            android.widget.ImageButton(context).apply {
                setImageResource(icon)
                setColorFilter(onSurface)
                contentDescription = context.getString(desc)
                val tv = android.util.TypedValue()
                context.theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless,
                    tv,
                    true,
                )
                setBackgroundResource(tv.resourceId)
                setOnClickListener { onClick() }
            }
        val prevButton = transport(R.drawable.ic_lyrics_prev_24, R.string.desc_skip_prev) { playbackModel.prev() }
        val playButton =
            transport(R.drawable.ic_lyrics_play_24, R.string.desc_play_pause) {
                playbackModel.togglePlaying()
            }
        val nextButton = transport(R.drawable.ic_lyrics_next_24, R.string.desc_skip_next) { playbackModel.next() }
        // The progress line is also a seek bar: drag it to choose the point of the song.
        var seeking = false
        val miniProgress =
            android.widget.SeekBar(context).apply {
                max = 1
                progressTintList = android.content.res.ColorStateList.valueOf(onSurface)
                thumbTintList = android.content.res.ColorStateList.valueOf(onSurface)
                splitTrack = false
                setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
                setOnSeekBarChangeListener(
                    object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: android.widget.SeekBar, value: Int, fromUser: Boolean) {}

                        override fun onStartTrackingTouch(bar: android.widget.SeekBar) {
                            seeking = true
                        }

                        override fun onStopTrackingTouch(bar: android.widget.SeekBar) {
                            seeking = false
                            playbackModel.seekTo(bar.progress.toLong())
                        }
                    }
                )
            }
        val info =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                isFocusable = true
                setOnClickListener { dismiss() }
                addView(title)
                addView(artist)
            }
        val miniRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val h = (14 * d).toInt()
                setPadding(h, 0, (6 * d).toInt(), (8 * d).toInt())
                addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val size = (48 * d).toInt()
                addView(prevButton, LinearLayout.LayoutParams(size, size))
                addView(playButton, LinearLayout.LayoutParams(size, size))
                addView(nextButton, LinearLayout.LayoutParams(size, size))
            }
        val miniBar =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background =
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 18 * d
                        setColor(
                            MaterialColors.getColor(
                                context,
                                com.google.android.material.R.attr.colorSurfaceContainerHigh,
                                0,
                            )
                        )
                    }
                clipToOutline = true
                addView(
                    miniProgress,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (28 * d).toInt()),
                )
                addView(miniRow)
            }
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = (resources.displayMetrics.heightPixels * 0.7f).toInt()
                setPadding(pad, pad, pad, (104 * d).toInt())
                addView(headerRow)
                addView(panel)
                addView(progress)
                addView(status)
                val fill =
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                        .apply { topMargin = (8 * d).toInt() }
                addView(scroll, fill)
                addView(
                    linesFrame,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
                )
                addView(credit)
                // The mini player is not inside the sheet: it floats over the window (see onViewCreated), so it shows even half open.
                floatingBar = miniBar
            }
        // The sheet reaches under the navigation bar: leave that room below the mini player.
        root.post {
            val nav =
                androidx.core.view.ViewCompat.getRootWindowInsets(root)
                    ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    ?.bottom ?: 0
            root.setPadding(pad, pad, pad, nav + (104 * d).toInt())
        }

        popup = resume
        // Follows the song while the sheet is open; a new song cancels the lookup of the old one.
        start = {
            viewLifecycleOwner.lifecycleScope.launch {
                playbackModel.isPlaying.collect {
                    playButton.setImageResource(
                        if (it) R.drawable.ic_lyrics_pause_24 else R.drawable.ic_lyrics_play_24
                    )
                    playButton.contentDescription = context.getString(R.string.desc_play_pause)
                }
            }
            viewLifecycleOwner.lifecycleScope.launch {
                playbackModel.positionDs.collect { if (!seeking) miniProgress.progress = it.toInt() }
            }
            viewLifecycleOwner.lifecycleScope.launch {
                playbackModel.song.collectLatest { song ->
                    body.text = ""
                    credit.text = ""
                    status.visibility = View.GONE
                    progress.visibility = View.GONE
                    scroll.visibility = View.VISIBLE
                    linesFrame.visibility = View.GONE
                    resume.visibility = View.GONE
                    gear.visibility = View.GONE
                    panel.visibility = View.GONE
                    recompute = {}
                    offsetMs = 0L
                    following = true
                    lineAdapter.setLines(emptyList())
                    if (song == null) return@collectLatest
                    title.text = song.name.resolve(context)
                    artist.text = song.artists.resolveNames(context)
                    offsetMs = savedOffset(song)
                    miniProgress.max = (song.durationMs / 100).toInt().coerceAtLeast(1)
                    if (!inLibrary(song)) {
                        status.setText(R.string.lbl_lyrics_save)
                        status.visibility = View.VISIBLE
                        return@collectLatest
                    }
                    progress.visibility = View.VISIBLE
                    val lyrics = LyricsRepository.load(context, queryOf(song))
                    progress.visibility = View.GONE
                    val text = lyrics?.text()
                    val synced = lyrics?.synced?.takeIf { it.isNotEmpty() }
                    when {
                        lyrics == null -> {
                            status.setText(R.string.lbl_lyrics_none)
                            status.visibility = View.VISIBLE
                        }
                        synced != null -> {
                            credit.text = getString(R.string.lbl_lyrics_source, lyrics.source)
                            scroll.visibility = View.GONE
                            linesFrame.visibility = View.VISIBLE
                            gear.visibility = View.VISIBLE
                            paintOffset()
                            lineAdapter.setLines(synced)
                            var first = true
                            var force = false
                            val follow: () -> Unit = {
                                val idx =
                                    indexFor(
                                        synced,
                                        playbackModel.positionDs.value * 100 - offsetMs,
                                    )
                                val changed = idx != lineAdapter.current
                                if (changed) lineAdapter.setCurrent(idx)
                                if (idx >= 0 && following && (changed || first || force)) {
                                    centerOn(idx, allowSmooth = !first)
                                    first = false
                                    force = false
                                }
                            }
                            resume.setOnClickListener {
                                following = true
                                resume.visibility = View.GONE
                                force = true
                                follow()
                            }
                            recompute = follow
                            lines.post { follow() }
                            playbackModel.positionDs.collect { follow() }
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
        run {
            val decorView = dialog?.window?.decorView as? ViewGroup
            val bar = floatingBar
            if (decorView != null && bar != null && bar.parent == null) {
                val dens = resources.displayMetrics.density
                val side = (20 * dens).toInt()
                bar.elevation = 6 * dens
                decorView.addView(
                    bar,
                    android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM,
                        )
                        .apply {
                            marginStart = side
                            marginEnd = side
                            bottomMargin = (16 * dens).toInt()
                        }
                )
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(bar) { v, insets ->
                    val nav =
                        insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom
                    (v.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
                        it.bottomMargin = nav + (8 * dens).toInt()
                        v.layoutParams = it
                    }
                    insets
                }
                androidx.core.view.ViewCompat.requestApplyInsets(bar)
            }
            // It opens higher than before (a bit under the top), not at the shortest height.
            try {
                (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
                    peekHeight = (resources.displayMetrics.heightPixels * 0.88f).toInt()
                    state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
                }
            } catch (e: Exception) {
                // The default height is used.
            }
        }
        // The "Sincronizar" button floats over the whole window, so it is always on screen.
        val decor = dialog?.window?.decorView as? ViewGroup
        val button = popup
        if (decor != null && button != null && button.parent == null) {
            val d = resources.displayMetrics.density
            button.elevation = 8 * d
            decor.addView(
                button,
                android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                    )
                    .apply { bottomMargin = (72 * d).toInt() },
            )
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(button) { v, insets ->
                val nav =
                    insets
                        .getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                        .bottom
                (v.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
                    it.bottomMargin = nav + (120 * d).toInt()
                    v.layoutParams = it
                }
                insets
            }
            androidx.core.view.ViewCompat.requestApplyInsets(button)
        }
    }

    override fun onDestroyView() {
        (popup?.parent as? ViewGroup)?.removeView(popup)
        (floatingBar?.parent as? ViewGroup)?.removeView(floatingBar)
        floatingBar = null
        popup = null
        super.onDestroyView()
    }

    private fun offsetKey(song: Song) =
        if (song.uri.scheme == "yt") "yt:" + song.uri.toString().removePrefix("yt://")
        else "uid:" + song.uid.toString()

    private fun savedOffset(song: Song): Long =
        try {
            requireContext().getSharedPreferences("lyric_offsets", 0).getLong(offsetKey(song), 0L)
        } catch (e: Exception) {
            0L
        }

    private fun saveOffset(song: Song, ms: Long) {
        try {
            requireContext()
                .getSharedPreferences("lyric_offsets", 0)
                .edit()
                .apply { if (ms == 0L) remove(offsetKey(song)) else putLong(offsetKey(song), ms) }
                .apply()
        } catch (e: Exception) {
            // Not remembered; the lyrics still work.
        }
    }

    private fun inLibrary(song: Song) =
        song.uri.scheme != "yt" ||
            song.uri.toString().removePrefix("yt://").let { YtLibrary.contains(it) || YtLibrary.isStaged(it) }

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

    /** The lines of a synced lyric; the current one is brighter and a little bigger. */
    private class LineAdapter(
        private val color: Int,
        private val density: Float,
        private val onTap: (LyricLine) -> Unit,
    ) : RecyclerView.Adapter<LineAdapter.Holder>() {
        private var lines: List<LyricLine> = emptyList()
        var current = -1
            private set

        /** Whether the current line grows (otherwise it is only brighter). */
        var zoom = true

        class Holder(val text: TextView) : RecyclerView.ViewHolder(text)

        fun setLines(new: List<LyricLine>) {
            lines = new
            current = -1
            notifyDataSetChanged()
        }

        private var recycler: RecyclerView? = null

        override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
            recycler = recyclerView
        }

        override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
            recycler = null
        }

        // The visible rows are repainted directly, without telling the list: a rebind would make it lay
        // out again in the middle of the scroll, and that was the small shake.
        private fun repaint(position: Int) {
            if (position !in lines.indices) return
            (recycler?.findViewHolderForAdapterPosition(position) as? Holder)?.let {
                paint(it.text, position == current, animate = true)
            }
        }

        fun setCurrent(index: Int) {
            val old = current
            current = index
            repaint(old)
            repaint(index)
        }

        /** Repaints the current line after [zoom] changed. */
        fun refresh() = repaint(current)

        override fun getItemCount() = lines.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v =
                TextView(parent.context).apply {
                    textSize = 22f
                    setLineSpacing(0f, 1.15f)
                    gravity = Gravity.CENTER_HORIZONTAL
                    setTextColor(color)
                    val h = (16 * density).toInt()
                    val p = (10 * density).toInt()
                    setPadding(h, p, h, p)
                    // It grows around the middle of its first row, so that row stays where it is.
                    addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> pivot(view as TextView) }
                    layoutParams =
                        RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                }
            return Holder(v)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val line = lines[position]
            holder.text.text = line.text.ifBlank { "♪" }
            paint(holder.text, position == current, animate = false)
            holder.text.setOnClickListener { onTap(line) }
        }

        private fun pivot(v: TextView) {
            val l = v.layout
            v.pivotX = v.width / 2f
            v.pivotY = v.paddingTop + (if (l != null) (l.getLineBottom(0) - l.getLineTop(0)) / 2f else 0f)
        }

        private fun paint(v: TextView, on: Boolean, animate: Boolean) {
            pivot(v)
            val scale = if (on && zoom) 1.1f else 1f
            val alpha = if (on) 1f else 0.5f
            v.animate().cancel()
            if (animate) {
                v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .alpha(alpha)
                    .setDuration(260)
                    .setInterpolator(EASE_STATE)
                    .start()
            } else {
                v.scaleX = scale
                v.scaleY = scale
                v.alpha = alpha
            }
        }

    }

    companion object {
        private val EASE_STATE = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)

        /** Share of the screen height, from the top, where the current line starts. */
        private const val ANCHOR = 0.38f
        private const val ZOOM_KEY = "lyrics_zoom"

        /** Gentle at both ends (Material's standard easing): no jerk when a move starts. */
        private val EASE = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
        private val NOISE =
            Regex(
                """\s*[(\[][^)\]]*(official|video|lyric|audio|visualizer|clip|hd|4k|letra)[^)\]]*[)\]]""",
                RegexOption.IGNORE_CASE,
            )
        private val TOPIC = Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE)

        /** Index of the last line that started at or before [ms], or -1 before the first. */
        internal fun indexFor(lines: List<LyricLine>, ms: Long): Int {
            var lo = 0
            var hi = lines.size - 1
            var found = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (lines[mid].timeMs <= ms) {
                    found = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return found
        }

        fun show(activity: FragmentActivity) {
            LyricsSheet().show(activity.supportFragmentManager, "lyrics")
        }
    }
}
