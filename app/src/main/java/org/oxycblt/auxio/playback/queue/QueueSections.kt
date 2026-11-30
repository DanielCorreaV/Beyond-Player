/*
 * Copyright (c) 2026 Beyond Player
 * QueueSections.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.playback.queue

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import org.oxycblt.auxio.R

/**
 * Draws the look of the queue around its rows: a foldable pill for the songs already played, a
 * soft card behind the current song and small section labels ("SIGUIENTE EN LA COLA" with a
 * "Borrar" pill, "SIGUIENTE DE ..."). It only adds space and draws, the rows keep their positions,
 * so dragging, swiping and tapping work exactly as before.
 */
class QueueSectionDecoration(
    private val context: Context,
    private val index: () -> Int,
    private val nextUp: () -> Int,
    private val parentName: () -> String?,
    private val onClear: () -> Unit,
    private val previousCollapsed: () -> Boolean,
    private val onTogglePrevious: () -> Unit,
) : RecyclerView.ItemDecoration(), RecyclerView.OnItemTouchListener {
    private val metrics = context.resources.displayMetrics
    private fun dp(v: Float) = v * metrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, metrics)

    private val labelHeight = dp(34f).toInt()
    private val pillRowHeight = dp(56f).toInt()
    private val side = dp(16f)

    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val labelPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sp(11f)
            typeface = bold
            letterSpacing = 0.1f
        }
    private val pillPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sp(13f)
            typeface = bold
        }
    private val actionPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sp(12f)
            typeface = bold
        }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
        }
    private val chevron =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2f)
            strokeCap = Paint.Cap.ROUND
        }
    private val rect = RectF()
    private val clearRect = RectF()
    private val toggleRect = RectF()
    private var armed = 0

    private fun sectionOf(position: Int, size: Int): Int {
        val i = index()
        val k = nextUp().coerceAtLeast(0)
        return when {
            position == 0 && i > 0 -> PREVIOUS
            k > 0 && position == i + 1 -> NEXT
            position == i + 1 + k && position < size -> REST
            else -> NONE
        }
    }

    private fun heightOf(section: Int) =
        when (section) {
            PREVIOUS -> pillRowHeight
            NEXT,
            REST -> labelHeight
            else -> 0
        }

    private fun restTitle(): String {
        val name = parentName()
        return if (name != null) context.getString(R.string.lbl_queue_next_from, name)
        else context.getString(R.string.lbl_queue_next_plain)
    }

    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) {
        val pos = parent.getChildAdapterPosition(view)
        if (pos == RecyclerView.NO_POSITION) return
        val size = parent.adapter?.itemCount ?: return
        outRect.top = heightOf(sectionOf(pos, size))
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        clearRect.setEmpty()
        toggleRect.setEmpty()
        val size = parent.adapter?.itemCount ?: return
        val sticky = stickyTop(parent)
        val onSurface = MaterialColors.getColor(parent, MR.attr.colorOnSurface)
        val onSurfaceVariant = MaterialColors.getColor(parent, MR.attr.colorOnSurfaceVariant)
        val primary = MaterialColors.getColor(parent, androidx.appcompat.R.attr.colorPrimary)
        val container = MaterialColors.getColor(parent, MR.attr.colorSurfaceContainerHigh)
        val outline = MaterialColors.getColor(parent, MR.attr.colorOutlineVariant)
        val current = index()

        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            val pos = parent.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION) continue

            // A soft card behind the song that is playing.
            if (pos == current) {
                val top = child.top + child.translationY
                rect.set(dp(8f), top + dp(2f), parent.width - dp(8f), top + child.height - dp(2f))
                fill.color = (primary and 0x00FFFFFF) or (0x24 shl 24)
                c.drawRoundRect(rect, dp(18f), dp(18f), fill)
            }

            val section = sectionOf(pos, size)
            if (section == NONE) continue
            val h = heightOf(section)
            val top = child.top + child.translationY - h
            val cy = top + h * (if (section == PREVIOUS) 0.5f else 0.62f)
            val left = parent.paddingLeft + side

            when (section) {
                PREVIOUS -> if (sticky == null) drawPill(c, parent, cy)
                NEXT -> {
                    val fm = labelPaint.fontMetrics
                    val baseline = cy - (fm.ascent + fm.descent) / 2
                    fill.color = primary
                    rect.set(left, cy - dp(7f), left + dp(3f), cy + dp(7f))
                    c.drawRoundRect(rect, dp(1.5f), dp(1.5f), fill)
                    labelPaint.color = primary
                    c.drawText(
                        context.getString(R.string.lbl_queue_next).uppercase(),
                        left + dp(10f),
                        baseline,
                        labelPaint,
                    )
                    val label = context.getString(R.string.lbl_queue_clear)
                    val tw = actionPaint.measureText(label)
                    val right = parent.width - parent.paddingRight - side
                    val pillH = dp(24f)
                    rect.set(right - tw - dp(20f), cy - pillH / 2, right, cy + pillH / 2)
                    stroke.color = primary
                    c.drawRoundRect(rect, pillH / 2, pillH / 2, stroke)
                    actionPaint.color = primary
                    val afm = actionPaint.fontMetrics
                    c.drawText(label, rect.left + dp(10f), cy - (afm.ascent + afm.descent) / 2, actionPaint)
                    clearRect.set(rect.left - dp(8f), top, parent.width.toFloat(), top + h)
                }
                else -> {
                    val fm = labelPaint.fontMetrics
                    labelPaint.color = onSurfaceVariant
                    c.drawText(
                        restTitle().uppercase(),
                        left,
                        cy - (fm.ascent + fm.descent) / 2,
                        labelPaint,
                    )
                }
            }
        }
    }

    /** The pill, centered, with its middle at [cy]. Also sets the tap zone that folds/unfolds. */
    private fun drawPill(c: Canvas, parent: RecyclerView, cy: Float) {
        val onSurface = MaterialColors.getColor(parent, MR.attr.colorOnSurface)
        val container = MaterialColors.getColor(parent, MR.attr.colorSurfaceContainerHigh)
        val outline = MaterialColors.getColor(parent, MR.attr.colorOutlineVariant)
        val text = context.getString(R.string.lbl_queue_previous) + " \u00B7 " + index()
        val tw = pillPaint.measureText(text)
        val padH = dp(14f)
        val s = dp(4.5f)
        val gap = dp(8f)
        val pillH = dp(36f)
        val pillW = padH + tw + gap + s * 2 + padH
        val left = (parent.width - pillW) / 2f
        rect.set(left, cy - pillH / 2, left + pillW, cy + pillH / 2)
        fill.color = container
        c.drawRoundRect(rect, pillH / 2, pillH / 2, fill)
        stroke.color = outline
        c.drawRoundRect(rect, pillH / 2, pillH / 2, stroke)
        pillPaint.color = onSurface
        val fm = pillPaint.fontMetrics
        c.drawText(text, left + padH, cy - (fm.ascent + fm.descent) / 2, pillPaint)
        // Chevron: down while folded (tap to unfold), up while unfolded.
        val cx = left + padH + tw + gap + s
        val dir = if (previousCollapsed()) 1f else -1f
        chevron.color = onSurface
        c.drawLine(cx - s, cy - s / 2 * dir, cx, cy + s / 2 * dir, chevron)
        c.drawLine(cx, cy + s / 2 * dir, cx + s, cy - s / 2 * dir, chevron)
        toggleRect.set(rect.left - dp(12f), rect.top - dp(6f), rect.right + dp(12f), rect.bottom + dp(6f))
    }

    /**
     * Where the pinned pill goes (its top), or null when it must not be pinned: folded, or its own
     * place is visible, or the list has scrolled past the played songs. While the played songs are
     * unfolded and scrolling through them, the pill stays at the top, and the current song's row
     * pushes it away when it arrives.
     */
    private fun stickyTop(parent: RecyclerView): Float? {
        val current = index()
        if (current <= 0 || previousCollapsed()) return null
        var minPos = Int.MAX_VALUE
        var first: View? = null
        var cur: View? = null
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            val p = parent.getChildAdapterPosition(v)
            if (p == RecyclerView.NO_POSITION) continue
            if (p < minPos) minPos = p
            if (p == 0) first = v
            if (p == current) cur = v
        }
        if (minPos > current) return null
        if (first != null && first.top + first.translationY - pillRowHeight >= 0f) return null
        val curTop = cur?.let { it.top + it.translationY - pillRowHeight }
        return if (curTop == null) 0f else minOf(0f, curTop)
    }

    override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val top = stickyTop(parent) ?: return
        drawPill(c, parent, top + pillRowHeight / 2f)
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!clearRect.isEmpty && clearRect.contains(e.x, e.y)) {
                armed = 1
                return true
            }
            if (!toggleRect.isEmpty && toggleRect.contains(e.x, e.y)) {
                armed = 2
                return true
            }
        }
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_UP -> {
                if (armed == 1 && clearRect.contains(e.x, e.y)) onClear()
                if (armed == 2 && toggleRect.contains(e.x, e.y)) onTogglePrevious()
                armed = 0
            }
            MotionEvent.ACTION_CANCEL -> armed = 0
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    private companion object {
        const val NONE = 0
        const val PREVIOUS = 1
        const val NEXT = 3
        const val REST = 4
    }
}
