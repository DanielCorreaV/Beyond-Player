package org.oxycblt.auxio.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * A horizontal shelf inside a page that scrolls up and down. A touch that starts going more up or down than
 * sideways is left to the page, so a finger that drifts a little does not move the shelf.
 */
class ShelfRecyclerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    RecyclerView(context, attrs) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f
    private var vertical = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x
                y0 = e.y
                vertical = false
            }
            MotionEvent.ACTION_MOVE ->
                if (!vertical) {
                    val dx = abs(e.x - x0)
                    val dy = abs(e.y - y0)
                    if (dy > slop / 2f && dy * 1.2f > dx) vertical = true
                }
        }
        if (vertical) {
            parent?.requestDisallowInterceptTouchEvent(false)
            return false
        }
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (vertical && e.actionMasked == MotionEvent.ACTION_MOVE) return false
        return super.onTouchEvent(e)
    }
}
