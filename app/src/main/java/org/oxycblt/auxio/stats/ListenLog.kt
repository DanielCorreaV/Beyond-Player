package org.oxycblt.auxio.stats

import android.content.Context
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Every song listened to, one line per play, in one file per month. Stays on the phone. */
object ListenLog {
    class Play(
        val t: Long,
        val key: String,
        val title: String,
        val artist: String,
        val album: String,
        val genre: String,
        val durMs: Long,
        val cloud: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "stats")

    fun monthName(t: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
    }

    fun record(
        context: Context,
        key: String,
        title: String,
        artist: String,
        album: String,
        genre: String,
        durMs: Long,
        cloud: Boolean,
    ) {
        val now = System.currentTimeMillis()
        val line =
            JSONObject()
                .put("t", now)
                .put("k", key)
                .put("n", title)
                .put("a", artist)
                .put("al", album)
                .put("g", genre)
                .put("d", durMs)
                .put("c", cloud)
                .toString() + "\n"
        // The DJ learns from every counted listen.
        org.oxycblt.auxio.dj.DjTaste.played(context, key, artist, genre)
        val folder = dir(context)
        scope.launch {
            try {
                synchronized(lock) {
                    folder.mkdirs()
                    File(folder, monthName(now) + ".jsonl").appendText(line)
                }
            } catch (e: Exception) {
                // One play lost; the next one is written normally.
            }
        }
    }

    /** All plays, oldest first. */
    fun loadAll(context: Context): List<Play> {
        val out = ArrayList<Play>()
        synchronized(lock) {
            val files = dir(context).listFiles { f -> f.name.endsWith(".jsonl") } ?: return out
            for (f in files.sortedBy { it.name }) {
                try {
                    f.forEachLine { line ->
                        if (line.isNotBlank()) {
                            try {
                                val o = JSONObject(line)
                                out.add(
                                    Play(
                                        o.getLong("t"),
                                        o.getString("k"),
                                        o.optString("n"),
                                        o.optString("a"),
                                        o.optString("al"),
                                        o.optString("g"),
                                        o.optLong("d"),
                                        o.optBoolean("c"),
                                    )
                                )
                            } catch (e: Exception) {
                                // A broken line is skipped.
                            }
                        }
                    }
                } catch (e: Exception) {
                    // A file that cannot be read is skipped.
                }
            }
        }
        out.sortBy { it.t }
        return out
    }

    private fun seenPrefs(context: Context) =
        context.applicationContext.getSharedPreferences("beyond_ui", Context.MODE_PRIVATE)

    /** The month that just ended, when it has listening in it and you have not opened it yet: (year, month). */
    fun pendingMonth(context: Context): Pair<Int, Int>? {
        val c = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }
        val name = monthName(c.timeInMillis)
        if (!File(dir(context), "$name.jsonl").exists()) return null
        if (seenPrefs(context).getString("stats_seen", "") == name) return null
        return c.get(Calendar.YEAR) to c.get(Calendar.MONTH) + 1
    }

    fun markSeen(context: Context, year: Int, month: Int) {
        seenPrefs(context).edit().putString("stats_seen", "%04d-%02d".format(year, month)).apply()
    }

    fun clear(context: Context) {
        synchronized(lock) { dir(context).deleteRecursively() }
    }
}

/** The numbers of one month (or of a whole year when month is 0). */
object Stats {
    class Top(val key: String, val title: String, val artist: String, val count: Int)

    class Report(
        val plays: Int,
        val minutes: Long,
        val unique: Int,
        val days: Int,
        val streak: Int,
        val cloudPct: Int,
        val newSongs: Int,
        val songs: List<Top>,
        val artists: List<Pair<String, Int>>,
        val albums: List<Pair<String, Int>>,
        val genres: List<Pair<String, Int>>,
        val byHour: IntArray,
        val byWeekday: IntArray,
        val bestDay: Pair<String, Int>?,
    )

    private fun inPeriod(c: Calendar, year: Int, month: Int) =
        c.get(Calendar.YEAR) == year && (month == 0 || c.get(Calendar.MONTH) + 1 == month)

    private fun counts(values: List<String>, n: Int): List<Pair<String, Int>> =
        values
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(n)
            .map { it.key to it.value }

    fun build(all: List<ListenLog.Play>, year: Int, month: Int): Report {
        val cal = Calendar.getInstance()
        val mine = all.filter { cal.timeInMillis = it.t; inPeriod(cal, year, month) }
        val byHour = IntArray(24)
        val byWeekday = IntArray(7)
        val perDay = HashMap<Long, Int>()
        val zone = TimeZone.getDefault()
        for (p in mine) {
            cal.timeInMillis = p.t
            byHour[cal.get(Calendar.HOUR_OF_DAY)]++
            byWeekday[cal.get(Calendar.DAY_OF_WEEK) - 1]++
            val day = (p.t + zone.getOffset(p.t)) / 86_400_000L
            perDay[day] = (perDay[day] ?: 0) + 1
        }
        // Longest run of days in a row with something listened to.
        var streak = 0
        var run = 0
        var previous = Long.MIN_VALUE
        for (day in perDay.keys.sorted()) {
            run = if (day == previous + 1) run + 1 else 1
            if (run > streak) streak = run
            previous = day
        }
        var best: Pair<String, Int>? = null
        perDay.entries.maxByOrNull { it.value }?.let { e ->
            val c = Calendar.getInstance().apply { timeInMillis = e.key * 86_400_000L + 43_200_000L }
            best = "%d/%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1) to e.value
        }
        val groups = mine.groupBy { it.key }
        val songs =
            groups.values
                .map { g -> Top(g.last().key, g.last().title, g.last().artist, g.size) }
                .sortedByDescending { it.count }
                .take(25)
        // New songs: first heard in this period (not shown when the log itself starts here).
        var newSongs = -1
        val firstEver = all.firstOrNull()
        if (firstEver != null) {
            cal.timeInMillis = firstEver.t
            if (!inPeriod(cal, year, month)) {
                val firstSeen = HashMap<String, Long>()
                for (p in all) if (p.key !in firstSeen) firstSeen[p.key] = p.t
                newSongs =
                    groups.keys.count { k ->
                        cal.timeInMillis = firstSeen[k] ?: 0L
                        inPeriod(cal, year, month)
                    }
            }
        }
        return Report(
            plays = mine.size,
            minutes = mine.sumOf { it.durMs } / 60_000L,
            unique = groups.size,
            days = perDay.size,
            streak = streak,
            cloudPct = if (mine.isEmpty()) 0 else mine.count { it.cloud } * 100 / mine.size,
            newSongs = newSongs,
            songs = songs,
            artists = counts(mine.map { it.artist }, 10),
            albums = counts(mine.map { it.album }, 5),
            genres = counts(mine.map { it.genre }, 5),
            byHour = byHour,
            byWeekday = byWeekday,
            bestDay = best,
        )
    }
}
