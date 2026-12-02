package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The first seconds of the favourite songs, in a store of their own that nothing cleans up. With them
 * a favourite starts playing at once and its stream address is looked up while those seconds play.
 */
@OptIn(UnstableApi::class)
object YtHeads {
    const val HEAD_BYTES = 384L * 1024
    private const val PER_RUN = 60

    @Volatile private var cache: SimpleCache? = null
    @Volatile private var app: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    @Volatile private var local: Set<String> = emptySet()
    @Volatile private var liked: Set<String> = emptySet()

    fun attach(context: Context) {
        app = context.applicationContext
    }

    fun get(context: Context): SimpleCache =
        cache
            ?: synchronized(this) {
                cache
                    ?: SimpleCache(
                            File(context.applicationContext.filesDir, "yt_heads"),
                            NoOpCacheEvictor(),
                            StandaloneDatabaseProvider(context.applicationContext),
                        )
                        .also { cache = it }
            }

    /** True when the first seconds of this song are saved. Safe to call from the player thread. */
    fun has(id: String): Boolean {
        val c = cache ?: app?.let { get(it) } ?: return false
        return c.isCached("yt-$id", 0, HEAD_BYTES)
    }

    /** The favourites of the library that stream (video ids). */
    fun setLocal(context: Context, ids: Set<String>) {
        local = ids
        schedule(context)
    }

    /** The liked songs of the YouTube Music account (video ids). */
    fun setLiked(context: Context, ids: Set<String>) {
        liked = ids
        schedule(context)
    }

    fun clear(context: Context) {
        val c = get(context)
        for (key in c.keys.toList()) {
            try {
                c.removeResource(key)
            } catch (e: Exception) {
                // In use: stays.
            }
        }
        schedule(context)
    }

    private fun schedule(context: Context) {
        if (!running.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        scope.launch {
            try {
                run(appContext)
            } catch (e: Exception) {
                Log.d("YtStream", "YT heads: run failed: ${e.message}")
            } finally {
                running.set(false)
            }
        }
    }

    private fun run(context: Context) {
        val c = get(context)
        val wanted = local + liked
        // Whoever is not a favourite any more loses its seconds.
        if (wanted.isNotEmpty()) {
            for (key in c.keys.toList()) {
                if (key.removePrefix("yt-") !in wanted) {
                    try {
                        c.removeResource(key)
                    } catch (e: Exception) {
                        // In use: stays.
                    }
                }
            }
        }
        var tried = 0
        for (id in wanted) {
            if (tried >= PER_RUN) break
            if (c.isCached("yt-$id", 0, HEAD_BYTES)) continue
            if (YtStreamPrefs.prefillBlocked()) break
            tried++
            fill(c, id)
        }
    }

    private fun fill(c: SimpleCache, id: String) {
        try {
            val url = YtStreamResolver.resolve(id)
            val upstream =
                CacheDataSource.Factory()
                    .setCache(c)
                    .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    .createDataSource()
            val spec =
                DataSpec.Builder()
                    .setUri(Uri.parse(url))
                    .setKey("yt-$id")
                    .setPosition(0)
                    .setLength(HEAD_BYTES)
                    .build()
            CacheWriter(upstream, spec, null, null).cache()
            Log.d("YtStream", "YT head of favourite $id saved")
        } catch (e: Exception) {
            Log.d("YtStream", "YT head of favourite $id not saved: ${e.message}")
        }
    }
}

/**
 * Opens a yt://videoId address late: only when the player really needs the network (the stream address
 * is looked up right then). Everything else passes straight through.
 */
@OptIn(UnstableApi::class)
class YtLazyDataSource(private val upstream: DataSource) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.uri.scheme != "yt") return upstream.open(dataSpec)
        if (YtStreamPrefs.streamBlocked()) {
            throw IOException("Streaming desactivado con datos móviles")
        }
        val id = dataSpec.uri.toString().removePrefix("yt://")
        val url =
            try {
                YtStreamResolver.resolve(id)
            } catch (e: Exception) {
                throw IOException("YouTube: could not open $id (${e.message})", e)
            }
        return upstream.open(dataSpec.buildUpon().setUri(Uri.parse(url)).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() = upstream.close()

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = YtLazyDataSource(upstream.createDataSource())
    }
}
