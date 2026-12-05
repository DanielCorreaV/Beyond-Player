package org.oxycblt.auxio.dj

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Calendar
import java.util.Locale
import java.util.Random

/**
 * The DJ's voice, as an interlude: when a song of the mix starts, the player is paused, the DJ says its line with the
 * voice of the phone (one single utterance, nothing chopped) and then the song goes on. If the person skips or presses
 * play, the DJ is quiet at once. Nothing is mixed over the music and no audio focus is requested.
 */
object DjVoice {
    private const val FILE = "beyond_dj"
    private const val KEY = "voice_level"
    private const val DAY = 24L * 60 * 60 * 1000
    val LEVELS = listOf("Apagada", "Poca", "Normal", "Habladora")
    private val CHANCE = doubleArrayOf(0.0, 0.25, 0.45, 0.75)
    private val RATES = floatArrayOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
    private val PITCHES = floatArrayOf(0.85f, 0.95f, 1.0f, 1.1f, 1.2f)

    /** What the DJ needs from the player. All calls on the main thread. */
    interface Link {
        /** It is still the song the DJ meant to introduce. */
        fun same(): Boolean

        fun pause()

        fun resume()

        /** Milliseconds left of the song that plays, -1 if unknown. */
        fun remaining(): Long

        /** The key of the next song of the queue, if any. */
        fun nextKey(): String?

        /** Volume factor of the DJ (1 = normal) on top of the others of the player. */
        fun setDuck(f: Float)
    }

    private val rnd = Random()
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lang = "es"
    private val waiting = ArrayList<(TextToSpeech?) -> Unit>()
    private var active: Link? = null
    private var token = 0
    private var skipLeft = 0
    private var watchToken = 0
    private var faded = false
    private const val FADE_MS = 4000L

    /** Songs without comment between two comments: a few more or less, so it is never a fixed rhythm. */
    private fun gapFor(level: Int): Int =
        when (level) {
            1 -> 6 + rnd.nextInt(3)
            3 -> 1 + rnd.nextInt(2)
            else -> 3 + rnd.nextInt(2)
        }
    private var prevTitle = ""
    private var prevArtist = ""

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun level(context: Context): Int = prefs(context).getInt(KEY, 2).coerceIn(0, 3)

    fun levelName(context: Context): String = LEVELS[level(context)]

    /** Switches of the voice: "pron", "pauses", "ssml" (on by default) and "breath" (off by default). */
    fun flag(app: Context, key: String): Boolean =
        prefs(app).getBoolean(key, key != "breath")

    fun toggle(app: Context, key: String): Boolean {
        val v = !flag(app, key)
        prefs(app).edit().putBoolean(key, v).apply()
        return v
    }

    /** Apagada > Poca > Normal > Habladora > Apagada. Returns the new name. */
    fun cycleLevel(context: Context): String {
        val next = (level(context) + 1) % LEVELS.size
        prefs(context).edit().putInt(KEY, next).apply()
        return LEVELS[next]
    }

    /** Marks of the phrases out: the phone reads one plain text, pauses become commas. */
    fun plain(raw: String): String {
        var s = raw.replace("^", "")
        s =
            Regex("([.!?,;:])?[|]+").replace(s) { m ->
                if (m.groupValues[1].isNotEmpty()) m.groupValues[1] + " " else ", "
            }
        s = Regex("(^| )_").replace(s) { m -> m.groupValues[1] }
        return s.replace(Regex("[ ]{2,}"), " ").trim()
    }

    // ---- the engine ----

    private fun withTts(app: Context, block: (TextToSpeech?) -> Unit) {
        val t = tts
        if (t != null && ready) {
            block(t)
            return
        }
        waiting.add(block)
        if (t != null) return
        tts =
            TextToSpeech(app) { status ->
                main.post {
                    val engine = tts
                    var ok = false
                    if (status == TextToSpeech.SUCCESS && engine != null) {
                        var r = engine.setLanguage(Locale.getDefault())
                        lang = Locale.getDefault().language
                        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                            r = engine.setLanguage(Locale("es"))
                            lang = "es"
                        }
                        ok = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                    }
                    ready = ok
                    val list = ArrayList(waiting)
                    waiting.clear()
                    if (!ok) {
                        try {
                            engine?.shutdown()
                        } catch (e: Exception) {
                            // Nothing to do.
                        }
                        tts = null
                    }
                    for (b in list) b(if (ok) engine else null)
                }
            }
    }

    private fun configure(t: TextToSpeech, app: Context) {
        val p = prefs(app)
        val name = p.getString("voice_name", null)
        if (name != null) {
            try {
                t.voices?.firstOrNull { it.name == name }?.let { t.voice = it }
            } catch (e: Exception) {
                // The default voice stays.
            }
        }
        t.setSpeechRate(p.getFloat("rate", 1.0f))
        t.setPitch(p.getFloat("pitch", 1.0f))
        t.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
    }

    /** Says the line (one utterance) and calls [onEnd] when it ends or fails. A newer speech cancels this one. */
    private fun say(app: Context, res: DjProsody.Result, my: Int, onEnd: () -> Unit) {
        withTts(app) { t ->
            if (my != token) return@withTts
            if (t == null) {
                onEnd()
                return@withTts
            }
            configure(t, app)
            val id = "dj" + my
            var retried = false
            fun speakIt(txt: String): Boolean = t.speak(txt, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
            fun fail() {
                // The voice did not take the SSML: once more as plain text.
                if (!retried && res.ssml) {
                    retried = true
                    if (!speakIt(res.plain)) onEnd()
                } else {
                    onEnd()
                }
            }
            t.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == id) main.post { if (my == token) onEnd() }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == id) main.post { if (my == token) fail() }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == id) main.post { if (my == token) fail() }
                    }
                }
            )
            val go = {
                if (my == token && !speakIt(res.spoken)) fail()
            }
            if (flag(app, "breath")) {
                val d = DjProsody.breath(app)
                main.postDelayed({ go() }, d + 60L)
            } else {
                go()
            }
        }
    }

    /** Quiet now, whatever was being said. */
    fun stop() {
        token++
        try {
            tts?.stop()
        } catch (e: Exception) {
            // Nothing to do.
        }
    }

    /** The person pressed play while the DJ was talking: the DJ stops, the song is already going. */
    fun interrupt() {
        val a = active
        if (a != null) {
            active = null
            stop()
            a.setDuck(1f)
        }
    }

    private fun finish(my: Int) {
        if (my != token) return
        val a = active ?: return
        active = null
        stop()
        if (a.same()) {
            // The song comes in softly after the DJ.
            a.setDuck(0f)
            a.resume()
            watch(a)
            fadeIn(a, 1, watchToken)
        } else {
            a.setDuck(1f)
        }
    }

    private fun fadeIn(a: Link, step: Int, w: Int) {
        if (w != watchToken) return
        if (step > 6) {
            a.setDuck(1f)
            return
        }
        a.setDuck(step / 6f)
        main.postDelayed({ fadeIn(a, step + 1, w) }, 100L)
    }

    /**
     * While a song plays: if the next one is going to have a DJ comment, the volume goes down progressively during
     * the last 4 seconds, so the DJ comes in at the end of the song, not over it.
     */
    private fun watch(link: Link) {
        val first = link.nextKey()
        if (first == null || DjSession.peek(first) == null) return
        val my = ++watchToken
        fun tick() {
            if (my != watchToken) return
            val nk = link.nextKey()
            val e = if (nk == null) null else DjSession.peek(nk)
            val rem = link.remaining()
            val will = e != null && (skipLeft <= 0 || e.index == e.total - 1)
            if (will && rem in 0..FADE_MS) {
                faded = true
                link.setDuck(rem.toFloat() / FADE_MS)
            } else if (faded) {
                faded = false
                link.setDuck(1f)
            }
            main.postDelayed({ tick() }, 150L)
        }
        main.postDelayed({ tick() }, 800L)
    }

    // ---- the interlude ----

    /**
     * A new song started (main thread). The DJ talks before songs of its mix: every 4 or 5 songs in "Normal" (7-9 in
     * "Poca", 2-3 in "Habladora"), always at the start and at the last one. The song before fades out during its last
     * seconds, the DJ talks in the silence, and the song comes in softly.
     */
    fun onSong(context: Context, key: String, title: String, artist: String, playing: Boolean, link: Link) {
        val app = context.applicationContext
        val wasTalking = active != null
        active = null
        stop()
        watchToken++
        faded = false
        val pt = prevTitle
        val pa = prevArtist
        prevTitle = title
        prevArtist = artist
        val level = level(context)
        if (level == 0 || !(playing || wasTalking)) {
            link.setDuck(1f)
            return
        }
        fun quiet() {
            // No comment for this song (or the previous one was cut by a skip): it plays normally.
            link.setDuck(1f)
            if (wasTalking) link.resume()
            watch(link)
        }
        val entry = DjSession.take(key)
        if (entry == null) {
            quiet()
            return
        }
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audio.mode != AudioManager.MODE_NORMAL) {
            quiet()
            return
        }
        val forced = entry.index == 0 || entry.index == entry.total - 1
        if (!forced && skipLeft > 0) {
            skipLeft--
            quiet()
            return
        }
        skipLeft = gapFor(level)
        val now = System.currentTimeMillis()
        val last = DjTaste.lastPlayed(context, key)
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val ctx =
            DjScript.Ctx(
                title = title,
                artist = artist,
                why = entry.why,
                seed = entry.seed,
                index = entry.index,
                total = entry.total,
                nFam = entry.nFam,
                nDisc = entry.nDisc,
                cold = entry.cold,
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                weekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY,
                today = DjTaste.listensToday(context),
                days = if (last == 0L) -1 else ((now - last) / DAY).toInt(),
                prevTitle = pt,
                prevArtist = pa,
                genre = entry.genre,
                year = entry.year,
                durMs = entry.durMs,
            )
        val res = DjProsody.build(app, DjScript.compose(ctx, rnd), listOf(title, artist, pt, pa), rnd)
        // The song waits (it keeps loading) until the DJ ends.
        active = link
        link.pause()
        val my = ++token
        say(app, res, my) { finish(my) }
        main.postDelayed({ finish(my) }, 45_000L)
    }

    // ---- for the temporary test dialog ----

    /** Says a line right now, no player involved. */
    fun speakTest(app: Context, res: DjProsody.Result) {
        val my = ++token
        try {
            tts?.stop()
        } catch (e: Exception) {
            // Nothing to do.
        }
        say(app, res, my) {}
    }

    private fun describe(v: android.speech.tts.Voice?): String {
        if (v == null) return "voz por defecto"
        val net = if (v.isNetworkConnectionRequired) " · red" else " · local"
        return v.name + " (calidad " + v.quality + net + ")"
    }

    fun voiceLabel(app: Context, cb: (String) -> Unit) {
        withTts(app) { t ->
            if (t == null) {
                cb("sin voz disponible")
                return@withTts
            }
            configure(t, app)
            cb(describe(t.voice))
        }
    }

    fun nextVoice(app: Context, cb: (String) -> Unit) {
        withTts(app) { t ->
            if (t == null) {
                cb("sin voz disponible")
                return@withTts
            }
            try {
                val list =
                    (t.voices ?: emptySet())
                        .filter { it.locale.language == lang && it.features?.contains("notInstalled") != true }
                        .sortedBy { it.name }
                if (list.isNotEmpty()) {
                    val cur = prefs(app).getString("voice_name", null) ?: t.voice?.name
                    val i = list.indexOfFirst { it.name == cur }
                    val next = list[(i + 1) % list.size]
                    prefs(app).edit().putString("voice_name", next.name).apply()
                    t.voice = next
                }
            } catch (e: Exception) {
                // The voice stays.
            }
            cb(describe(t.voice))
        }
    }

    private fun step(app: Context, key: String, values: FloatArray): Float {
        val cur = prefs(app).getFloat(key, 1.0f)
        val i = values.indexOfFirst { it == cur }
        val next = values[(i + 1) % values.size]
        prefs(app).edit().putFloat(key, next).apply()
        return next
    }

    fun stepRate(app: Context): String = "Ritmo " + step(app, "rate", RATES)

    fun stepPitch(app: Context): String = "Tono " + step(app, "pitch", PITCHES)

    fun rateLabel(app: Context): String = "Ritmo " + prefs(app).getFloat("rate", 1.0f)

    fun pitchLabel(app: Context): String = "Tono " + prefs(app).getFloat("pitch", 1.0f)
}
