package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The most listened streaming songs, saved whole in the phone (folder yt_pinned) so they play
 * without network. They are chosen from [YtHistory] and only downloaded on a free connection.
 */
@OptIn(UnstableApi::class)
object YtPinned {
    private const val STALE_MS = 60L * 86_400_000L
    private const val MIN_PLAYS = 2
    private const val GUESS_BYTES = 4L * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    @Volatile private var app: Context? = null
    @Volatile private var started = false
    @Volatile private var lastSync = 0L

    fun attach(context: Context) {
        app = context.applicationContext
    }

    private fun dir(context: Context) =
        File(context.applicationContext.filesDir, "yt_pinned").also { it.mkdirs() }

    private fun finished(context: Context) =
        (dir(context).listFiles() ?: emptyArray()).filter { !it.name.endsWith(".part") }

    /** The pinned file of a song (by video id), or null. Safe to call from the player thread. */
    fun file(id: String): File? {
        val context = app ?: return null
        return finished(context).firstOrNull { it.name.substringBeforeLast('.') == id }
    }

    /** How many songs are pinned and how many bytes they take. */
    fun usage(context: Context): Pair<Int, Long> {
        val files = finished(context)
        return files.size to files.sumOf { it.length() }
    }

    fun clear(context: Context) {
        (dir(context).listFiles() ?: emptyArray()).forEach { it.delete() }
    }

    /** At app start: a first look, and another one whenever the phone gets onto a free network. */
    fun start(context: Context) {
        attach(context)
        if (started) return
        started = true
        sync(context)
        try {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        val free =
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
                                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        val now = SystemClock.elapsedRealtime()
                        if (free && now - lastSync > 10 * 60_000L) {
                            lastSync = now
                            sync(context)
                        }
                    }
                }
            )
        } catch (e: Exception) {
            // Only at app start then.
        }
    }

    /** Makes the pinned songs match the ranking (in the background, one run at a time). */
    fun sync(context: Context) {
        if (!YtStreamPrefs.pinEnabled) return
        if (!running.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        scope.launch {
            try {
                doSync(appContext)
            } catch (e: Exception) {
                Log.d("YtStream", "YT pinned: sync failed: ${e.message}")
            } finally {
                running.set(false)
            }
        }
    }

    private fun doSync(context: Context) {
        val budget = YtStreamPrefs.pinMb.toLong() * 1024 * 1024
        val now = System.currentTimeMillis()
        val ranked =
            YtHistory.top(context, 200).filter { it.plays >= MIN_PLAYS && now - it.last < STALE_MS }
        val folder = dir(context)
        // Leftovers of a download that was cut.
        (folder.listFiles() ?: emptyArray()).filter { it.name.endsWith(".part") }.forEach { it.delete() }
        val existing = finished(context).associateBy { it.name.substringBeforeLast('.') }
        val average =
            existing.values.map { it.length() }.takeIf { it.isNotEmpty() }?.average()?.toLong()
                ?: GUESS_BYTES
        var used = 0L
        val wanted = LinkedHashSet<String>()
        for (entry in ranked) {
            val size = existing[entry.id]?.length() ?: average
            if (used + size > budget) continue
            used += size
            wanted.add(entry.id)
        }
        for ((id, file) in existing) if (id !in wanted) file.delete()
        for (id in wanted) {
            if (existing.containsKey(id)) continue
            // Only on a free connection, and only while the switch is on.
            if (YtStreamPrefs.isMetered() || !YtStreamPrefs.pinEnabled) break
            download(context, id)
        }
    }

    /** Saves a whole song into the folder. Blocking. */
    private fun download(context: Context, id: String) {
        val tmp = File(dir(context), "$id.audio.part")
        try {
            val url = YtStreamResolver.resolve(id)
            val source = DefaultHttpDataSource.Factory().createDataSource()
            DataSourceInputStream(source, DataSpec(Uri.parse(url))).use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            }
            if (tmp.length() > 0) tmp.renameTo(File(dir(context), "$id.audio")) else tmp.delete()
            Log.d("YtStream", "YT pinned $id saved")
        } catch (e: Exception) {
            tmp.delete()
            Log.d("YtStream", "YT pinned $id not saved: ${e.message}")
        }
    }
}
