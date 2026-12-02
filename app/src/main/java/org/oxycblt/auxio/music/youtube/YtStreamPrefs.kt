package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.net.ConnectivityManager

/** What the user chose for streaming: quality, mobile data and the size of the audio cache. */
object YtStreamPrefs {
    private const val FILE = "beyond_ui"
    @Volatile private var app: Context? = null

    val CACHE_MB = intArrayOf(128, 256, 512, 1024, 2048)

    fun init(context: Context) {
        app = context.applicationContext
        YtPinned.attach(context.applicationContext)
        YtHeads.attach(context.applicationContext)
        YtLikes.flush(context.applicationContext)
    }

    private fun prefs() = app?.getSharedPreferences(FILE, 0)

    private fun getInt(key: String, default: Int) =
        try {
            prefs()?.getInt(key, default) ?: default
        } catch (e: Exception) {
            default
        }

    private fun putInt(key: String, value: Int) {
        try {
            prefs()?.edit()?.putInt(key, value)?.apply()
        } catch (e: Exception) {
            // Not remembered.
        }
    }

    /** 0 high, 1 medium, 2 low. */
    var quality: Int
        get() = getInt("stream_quality", 0)
        set(value) = putInt("stream_quality", value)

    /** 0 allow, 1 no pre-caching on mobile data, 2 no streaming on mobile data. */
    var mobile: Int
        get() = getInt("stream_mobile", 0)
        set(value) = putInt("stream_mobile", value)

    var cacheMb: Int
        get() = getInt("stream_cache_mb", 512)
        set(value) = putInt("stream_cache_mb", value)

    /** Keep the most listened songs on the phone (see [YtPinned]). */
    var pinEnabled: Boolean
        get() = getInt("stream_pin", 1) == 1
        set(value) = putInt("stream_pin", if (value) 1 else 0)

    var pinMb: Int
        get() = getInt("stream_pin_mb", 500)
        set(value) = putInt("stream_pin_mb", value)

    val PIN_MB = intArrayOf(250, 500, 1024, 2048)

    /** Days without playing a song before it leaves the cache (0 = never). */
    var staleDays: Int
        get() = getInt("stream_stale_days", 30)
        set(value) = putInt("stream_stale_days", value)

    val STALE_DAYS = intArrayOf(7, 14, 30, 60, 0)

    fun cacheBytes(context: Context): Long {
        init(context)
        return cacheMb.toLong() * 1024 * 1024
    }

    fun isMetered(): Boolean =
        try {
            (app?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                ?.isActiveNetworkMetered == true
        } catch (e: Exception) {
            false
        }

    /** True when streaming must not use the network now (mobile data and the user said no). */
    fun streamBlocked() = mobile == 2 && isMetered()

    /** True when the background caching of the next songs must wait for a free connection. */
    fun prefillBlocked() = mobile >= 1 && isMetered()

    /**
     * The stream to use from [list] for the chosen quality (the best one when [capped] is false):
     * the best one under the quality's ceiling, or the lowest one when none is under it.
     */
    fun <T> choose(list: List<T>, capped: Boolean, kbps: (T) -> Int): T? {
        if (list.isEmpty()) return null
        val ceiling =
            if (!capped) Int.MAX_VALUE
            else
                when (quality) {
                    1 -> 130
                    2 -> 64
                    else -> Int.MAX_VALUE
                }
        return list.filter { kbps(it) <= ceiling }.maxByOrNull(kbps) ?: list.minByOrNull(kbps)
    }
}
