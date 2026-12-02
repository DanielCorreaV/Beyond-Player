package org.oxycblt.auxio.playback

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.oxycblt.auxio.R

/**
 * Keeping the screen on while the app is on screen, in three modes:
 * [OFF], [SESSION] (until the screen is turned off or the app is closed) and [ALWAYS] (whenever the
 * app is open, remembered between runs).
 */
object KeepAwake {
    const val OFF = 0
    const val SESSION = 1
    const val ALWAYS = 2

    private const val PREFS = "beyond_ui"
    private const val KEY = "keep_awake_always"

    private val state = MutableStateFlow(OFF)
    private var loaded = false

    val mode: StateFlow<Int>
        get() = state

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        try {
            if (context.getSharedPreferences(PREFS, 0).getBoolean(KEY, false)) state.value = ALWAYS
        } catch (e: Exception) {
            // Starts off.
        }
    }

    /** Goes to the next mode and returns it. */
    fun cycle(context: Context): Int {
        init(context)
        val next =
            when (state.value) {
                OFF -> SESSION
                SESSION -> ALWAYS
                else -> OFF
            }
        state.value = next
        try {
            context.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY, next == ALWAYS).apply()
        } catch (e: Exception) {
            // Not remembered.
        }
        return next
    }

    /** The screen was turned off: the temporary mode ends. */
    fun onScreenOff() {
        if (state.value == SESSION) state.value = OFF
    }

    /** The app was closed: the temporary mode ends. */
    fun onAppClosed() = onScreenOff()

    fun iconRes(mode: Int) =
        when (mode) {
            SESSION -> R.drawable.ic_keep_awake_on_24
            ALWAYS -> R.drawable.ic_keep_awake_always_24
            else -> R.drawable.ic_keep_awake_off_24
        }

    fun messageRes(mode: Int) =
        when (mode) {
            SESSION -> R.string.msg_keep_awake_session
            ALWAYS -> R.string.msg_keep_awake_always
            else -> R.string.msg_keep_awake_off
        }
}
