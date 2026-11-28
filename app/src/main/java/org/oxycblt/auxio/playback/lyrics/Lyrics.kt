/*
 * Copyright (c) 2026 Beyond Player
 * Lyrics.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.playback.lyrics

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber as L

/** One timed line of a synced lyric. */
data class LyricLine(val timeMs: Long, val text: String)

/** The lyrics of a song. [synced] is kept for the highlighted view; [plain] is what is shown. */
data class Lyrics(
    val plain: String?,
    val synced: List<LyricLine>?,
    val instrumental: Boolean,
    val source: String,
) {
    /** The text to show: the plain lyrics, or the synced ones without their times. */
    fun text(): String? =
        plain?.takeIf { it.isNotBlank() }
            ?: synced?.joinToString("\n") { it.text }?.takeIf { it.isNotBlank() }
}

/** What identifies a song for a lyrics search: independent of where the song comes from. */
data class LyricsQuery(
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int,
)

/**
 * A place lyrics can come from. Sources are tried in the order of [LyricsRepository.sources]; to add
 * or drop one only that list changes.
 */
interface LyricsSource {
    val name: String

    /** Blocking. Null when this source has nothing for [query]; throws on network errors. */
    fun fetch(query: LyricsQuery): Lyrics?
}

/** https://lrclib.net: free, no key, plain and synced lyrics by title, artist and duration. */
object LrclibSource : LyricsSource {
    override val name = "LRCLIB"
    private const val BASE = "https://lrclib.net/api"
    private val STAMP = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")

    override fun fetch(query: LyricsQuery): Lyrics? {
        val withAlbum = !query.album.isNullOrBlank()
        var found = get(query, withAlbum)
        if (found == null && withAlbum) found = get(query, false)
        if (found == null) found = search(query)
        return found
    }

    private fun get(q: LyricsQuery, withAlbum: Boolean): Lyrics? {
        val params = StringBuilder("track_name=${enc(q.title)}&artist_name=${enc(q.artist)}")
        if (withAlbum) params.append("&album_name=${enc(q.album.orEmpty())}")
        if (q.durationSec > 0) params.append("&duration=${q.durationSec}")
        val body = request("$BASE/get?$params") ?: return null
        return toLyrics(JSONObject(body))
    }

    private fun search(q: LyricsQuery): Lyrics? {
        val body =
            request("$BASE/search?track_name=${enc(q.title)}&artist_name=${enc(q.artist)}")
                ?: return null
        val all: JSONArray = JSONArray(body)
        var best: JSONObject? = null
        var bestGap = Double.MAX_VALUE
        for (i in 0 until all.length()) {
            val o = all.optJSONObject(i) ?: continue
            if (!hasLyrics(o)) continue
            val gap = if (q.durationSec > 0) Math.abs(o.optDouble("duration", 0.0) - q.durationSec) else 0.0
            if (q.durationSec > 0 && gap > 5.0) continue
            if (gap < bestGap) {
                best = o
                bestGap = gap
            }
        }
        return best?.let(::toLyrics)
    }

    private fun hasLyrics(o: JSONObject) =
        o.optBoolean("instrumental") || str(o, "plainLyrics") != null || str(o, "syncedLyrics") != null

    private fun str(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.getString(key).takeIf { it.isNotBlank() }

    private fun toLyrics(o: JSONObject): Lyrics? {
        val plain = str(o, "plainLyrics")
        val synced = str(o, "syncedLyrics")?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
        val instrumental = o.optBoolean("instrumental")
        if (plain == null && synced == null && !instrumental) return null
        return Lyrics(plain, synced, instrumental, name)
    }

    /** "[01:23.45] text" lines; a line may carry several times. */
    private fun parseLrc(lrc: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (raw in lrc.lines()) {
            val stamps = STAMP.findAll(raw).toList()
            if (stamps.isEmpty()) continue
            val text = raw.substring(stamps.last().range.last + 1).trim()
            for (m in stamps) {
                val ms = (m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000)).toLong()
                out.add(LyricLine(ms, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** The body, or null for a 404 (not found). Short timeouts: lyrics are never worth waiting for. */
    private fun request(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 4_000
            conn.readTimeout = 6_000
            conn.setRequestProperty("User-Agent", "BeyondPlayer/1.0 (personal fork of Auxio)")
            return when (val code = conn.responseCode) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("LRCLIB HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }
}

/** Finds lyrics for a song: memory, then disk, then the sources in order. Only called on demand. */
object LyricsRepository {
    private val sources: List<LyricsSource> = listOf(LrclibSource)
    private const val MISS_TTL_MS = 3L * 24 * 60 * 60 * 1000

    private val memory =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Lyrics>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics>?) =
                    size > 20
            }
        )

    /** The lyrics, or null when no source has them (or they could not be reached). */
    suspend fun load(context: Context, query: LyricsQuery): Lyrics? =
        withContext(Dispatchers.IO) {
            val key = keyOf(query)
            memory[key]?.let {
                return@withContext it
            }
            val file = File(File(context.filesDir, "lyrics"), "$key.json")
            readDisk(file)?.let { cached ->
                if (cached.first == null) return@withContext null
                memory[key] = cached.first!!
                return@withContext cached.first
            }
            var failed = false
            for (source in sources) {
                try {
                    val found = source.fetch(query)
                    if (found != null) {
                        memory[key] = found
                        writeDisk(file, found)
                        return@withContext found
                    }
                } catch (e: Exception) {
                    failed = true
                    L.w("Lyrics: ${source.name} failed: ${e.message}")
                }
            }
            // A clean miss is remembered for a while; a network error is not.
            if (!failed) writeDisk(file, null)
            null
        }

    private fun keyOf(q: LyricsQuery): String {
        val raw = q.title.trim().lowercase() + "\u0000" + q.artist.trim().lowercase()
        return MessageDigest.getInstance("SHA-1").digest(raw.toByteArray()).joinToString("") {
            "%02x".format(it)
        }
    }

    /** Null: nothing usable on disk. Pair(null): a fresh remembered miss. */
    private fun readDisk(file: File): Pair<Lyrics?, Unit>? {
        if (!file.exists()) return null
        return try {
            val o = JSONObject(file.readText())
            if (o.optBoolean("none")) {
                if (System.currentTimeMillis() - o.optLong("t") < MISS_TTL_MS) Pair(null, Unit)
                else null
            } else {
                val synced =
                    o.optJSONArray("s")?.let { a ->
                        List(a.length()) { i ->
                            val p = a.getJSONArray(i)
                            LyricLine(p.getLong(0), p.getString(1))
                        }
                    }
                Pair(
                    Lyrics(
                        if (o.isNull("p")) null else o.getString("p"),
                        synced,
                        o.optBoolean("i"),
                        o.optString("src", "LRCLIB"),
                    ),
                    Unit,
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun writeDisk(file: File, lyrics: Lyrics?) {
        try {
            file.parentFile?.mkdirs()
            val o = JSONObject()
            if (lyrics == null) {
                o.put("none", true)
                o.put("t", System.currentTimeMillis())
            } else {
                o.put("p", lyrics.plain ?: JSONObject.NULL)
                o.put("i", lyrics.instrumental)
                o.put("src", lyrics.source)
                lyrics.synced?.let { list ->
                    o.put(
                        "s",
                        JSONArray().also { a ->
                            list.forEach { a.put(JSONArray().put(it.timeMs).put(it.text)) }
                        },
                    )
                }
            }
            file.writeText(o.toString())
        } catch (e: Exception) {
            L.w("Lyrics: could not cache: ${e.message}")
        }
    }
}
