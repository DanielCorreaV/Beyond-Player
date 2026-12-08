/*
 * Copyright (c) 2026 Beyond Player
 * PlaylistPickerSheet.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.home

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BackportBottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import org.oxycblt.auxio.music.youtube.ExploreItem
import org.oxycblt.auxio.music.youtube.YtCovers

/**
 * A bottom sheet to choose which YouTube Music playlists to bring: cover, name and size of each,
 * a check box per row, "Todas / Ninguna" and one big button that says how many will be brought.
 */
class PlaylistPickerSheet : BackportBottomSheetDialogFragment() {
    private var entries: List<Pair<ExploreItem, String>> = emptyList()
    private var onPick: ((List<String>) -> Unit)? = null
    private val checked = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The data lives in memory only: if the app was recreated, there is nothing to pick from.
        val data = pending
        if (data == null) {
            dismissAllowingStateLoss()
            return
        }
        entries = data.first
        onPick = data.second
        savedInstanceState?.getStringArrayList("checked")?.let { checked.addAll(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("checked", ArrayList(checked))
    }

    override fun onDestroy() {
        if (isRemoving || activity?.isFinishing == true) pending = null
        super.onDestroy()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = requireContext()
        val d = resources.displayMetrics.density
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0)
        val variant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0)
        val cover = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceVariant, 0)
        val pad = (20 * d).toInt()

        val title =
            TextView(context).apply {
                text = "Elige tus listas"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
                setTextColor(onSurface)
            }
        val counter =
            TextView(context).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(variant)
            }
        val toggle =
            MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle)
        val bring = MaterialButton(context).apply { minimumHeight = (52 * d).toInt() }

        lateinit var list: RecyclerView
        fun refresh() {
            val n = checked.size
            counter.text =
                if (n == 0) "${entries.size} listas en tu cuenta" else "$n de ${entries.size} elegidas"
            toggle.text = if (n == entries.size) "Ninguna" else "Todas"
            bring.isEnabled = n > 0
            bring.text =
                when (n) {
                    0 -> "Elige al menos una lista"
                    1 -> "Traer 1 lista"
                    else -> "Traer $n listas"
                }
        }

        val pickAdapter =
            object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = entries.size

                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val image =
                        ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setBackgroundColor(cover)
                            clipToOutline = true
                            outlineProvider =
                                object : android.view.ViewOutlineProvider() {
                                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                                        outline.setRoundRect(0, 0, view.width, view.height, 10 * d)
                                    }
                                }
                        }
                    val name =
                        TextView(context).apply {
                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                            setTextColor(onSurface)
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        }
                    val sub =
                        TextView(context).apply {
                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                            setTextColor(variant)
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        }
                    val box = MaterialCheckBox(context)
                    val texts =
                        LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(name)
                            addView(sub)
                        }
                    val row =
                        LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutParams =
                                RecyclerView.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                )
                            setPadding(pad, (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                            val ripple = android.util.TypedValue()
                            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
                                setBackgroundResource(ripple.resourceId)
                            }
                            addView(image, LinearLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt()))
                            addView(
                                texts,
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                    .apply { marginStart = (14 * d).toInt() },
                            )
                            addView(box)
                        }
                    row.tag = arrayOf(image, name, sub, box)
                    return object : RecyclerView.ViewHolder(row) {}
                }

                @Suppress("UNCHECKED_CAST")
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val (item, id) = entries[position]
                    val parts = holder.itemView.tag as Array<View>
                    val image = parts[0] as ImageView
                    (parts[1] as TextView).text = item.title
                    (parts[2] as TextView).text = item.subtitle
                    val box = parts[3] as MaterialCheckBox
                    box.setOnCheckedChangeListener(null)
                    box.isChecked = id in checked
                    val flip = {
                        if (!checked.remove(id)) checked.add(id)
                        box.isChecked = id in checked
                        refresh()
                    }
                    box.setOnClickListener {
                        // The box already flipped itself: bring the set in line with it.
                        if (box.isChecked) checked.add(id) else checked.remove(id)
                        refresh()
                    }
                    holder.itemView.setOnClickListener { flip() }
                    val url = item.thumbnail
                    image.tag = url
                    image.setImageDrawable(null)
                    if (id == "LM") {
                        // The liked songs have no cover: a heart.
                        val pad = (18 * context.resources.displayMetrics.density).toInt()
                        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
                        image.setPadding(pad, pad, pad, pad)
                        image.setImageResource(org.oxycblt.auxio.R.drawable.ic_beyond_heart)
                        image.setColorFilter(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0))
                    } else {
                        image.scaleType = ImageView.ScaleType.CENTER_CROP
                        image.setPadding(0, 0, 0, 0)
                        image.clearColorFilter()
                    }
                    if (!url.isNullOrBlank()) {
                        val cached = YtCovers.cached(context, url)
                        if (cached != null) {
                            image.setImageURI(Uri.fromFile(cached))
                        } else {
                            YtCovers.load(context, url) { file ->
                                if (image.tag == url) image.setImageURI(Uri.fromFile(file))
                            }
                        }
                    }
                }
            }
        list =
            RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context)
                this.adapter = pickAdapter
                overScrollMode = View.OVER_SCROLL_NEVER
            }

        toggle.setOnClickListener {
            if (checked.size == entries.size) checked.clear() else checked.addAll(entries.map { it.second })
            pickAdapter.notifyDataSetChanged()
            refresh()
        }
        bring.setOnClickListener {
            val ids = entries.map { it.second }.filter { it in checked }
            dismissAllowingStateLoss()
            onPick?.invoke(ids)
        }

        val head =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(pad, pad, (8 * d).toInt(), (8 * d).toInt())
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(title)
                        addView(counter)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(toggle)
            }
        val foot =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, (8 * d).toInt(), pad, pad)
                addView(bring, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        refresh()
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = (resources.displayMetrics.heightPixels * 0.9f).toInt()
                addView(head)
                addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(foot)
            }
        // The big button always sits above the system buttons / gesture bar.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            foot.setPadding(pad, (8 * d).toInt(), pad, pad + maxOf(bars.bottom, ime.bottom))
            insets
        }
        return root
    }

    override fun onStart() {
        super.onStart()
        // Open fully: the button at the bottom must be visible without dragging the sheet up.
        (dialog as? com.google.android.material.bottomsheet.BackportBottomSheetDialog)
            ?.behavior
            ?.let { b ->
                b.setSkipCollapsed(true)
                b.setState(com.google.android.material.bottomsheet.BackportBottomSheetBehavior.STATE_EXPANDED)
            }
    }

    companion object {
        private var pending: Pair<List<Pair<ExploreItem, String>>, (List<String>) -> Unit>? = null

        /** Shows the sheet; [onPick] gets the ids of the playlists the user chose. */
        fun show(
            activity: FragmentActivity,
            entries: List<Pair<ExploreItem, String>>,
            onPick: (List<String>) -> Unit,
        ) {
            pending = entries to onPick
            PlaylistPickerSheet().show(activity.supportFragmentManager, "yt_picker")
        }
    }
}
