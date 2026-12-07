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

        /** True while the next song has a DJ comment: the player must not crossfade out of this song. */
        fun holdCrossfade(hold: Boolean)
    }

    private val rnd = Random()
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lang = "es"
    private val waiting = ArrayList<(TextToSpeech?) -> Unit>()
    private var active: Link? = null
        set(v) {
            field = v
            refreshState()
        }

    // ---- state shown on the DJ card: 0 off, 1 preparing, 2 talking, 3 on the air ----
    @Volatile var state = 0
        private set
    private var airOn = false
    private var preparing = false
    private val stateListeners = ArrayList<(Int) -> Unit>()

    fun addStateListener(l: (Int) -> Unit) {
        stateListeners.add(l)
    }

    fun removeStateListener(l: (Int) -> Unit) {
        stateListeners.remove(l)
    }

    private fun refreshState() {
        main.post {
            val s = if (preparing) 1 else if (active != null) 2 else if (airOn) 3 else 0
            if (s != state) {
                state = s
                for (l in ArrayList(stateListeners)) l(s)
            }
        }
    }

    fun setPreparing(v: Boolean) {
        preparing = v
        refreshState()
    }

    /** A mix started: the DJ is on the air. */
    fun goOnAir() {
        airOn = true
        preparing = false
        refreshState()
    }

    /** The person stops the DJ: no more comments or mixes; the song that plays goes on. */
    fun goOffAir() {
        airOn = false
        preparing = false
        DjSession.reset()
        val a = active
        active = null
        stop()
        watchToken++
        if (a != null && a.same()) {
            a.setDuck(1f)
            a.resume()
        }
        refreshState()
    }

    // ---- skips of the person ----
    private var pendingSkip = false
    private var songStartedAt = 0L
    private var skipStreak = 0
    private var lastReactAt = 0L

    /** The player says whether the next song comes from the person skipping (called just before onSong). */
    fun noteSkip(skipped: Boolean) {
        pendingSkip = skipped
    }
    private var token = 0
    private var lastLevel = 0
    private var talkStartedAt = 0L
    private var lastKey = ""
    private var lastAt = 0L
    private val events = ArrayDeque<String>()

    /** A short record of what the DJ decides (shown in the test dialog), to see why it speaks or not. */
    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date())
        synchronized(events) {
            events.addLast(t + " " + msg)
            android.util.Log.d("BeyondDJ", msg)
            while (events.size > 60) events.removeFirst()
        }
    }

    fun eventLog(): String =
        synchronized(events) { if (events.isEmpty()) "(sin eventos todavía)" else events.reversed().joinToString("\n") }
    private var watchToken = 0
    private var faded = false
    private const val FADE_MS = 4000L

    /** What the DJ does before this song: "open" (start of a mix), "mid", "quip" or null (nothing). */
    private fun roleOf(level: Int, e: DjSession.Entry): String? =
        when {
            level == 0 -> null
            e.index == 0 -> "open"
            level >= 2 && e.index == e.mid -> "mid"
            level == 3 && e.total >= 8 && e.index == e.total - 2 -> "quip"
            else -> null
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

    /** Starts the voice engine ahead of time, so the first comment does not wait for it. */
    fun warmUp(app: Context) {
        withTts(app.applicationContext) { }
    }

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
                log("la voz del teléfono no está disponible")
                onEnd()
                return@withTts
            }
            configure(t, app)
            val id = "dj" + my
            var spokeAt = 0L
            val params = android.os.Bundle()
            releaseGain()
            val gain = prefs(app).getInt("gain", 1500)
            if (gain > 0) {
                try {
                    val sid = (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).generateAudioSessionId()
                    params.putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, sid)
                    val e = android.media.audiofx.LoudnessEnhancer(sid)
                    e.setTargetGain(gain)
                    e.enabled = true
                    enhancer = e
                    log("volumen +" + gain / 100 + " dB")
                } catch (ex: Exception) {
                    log("sin refuerzo de volumen: " + ex.message)
                }
            }
            var retried = false
            fun speakIt(txt: String): Boolean = t.speak(txt, TextToSpeech.QUEUE_FLUSH, params, id) == TextToSpeech.SUCCESS
            fun fail() {
                // The voice did not take the SSML: once more as plain text.
                log("la voz falló" + (if (!retried && res.ssml) ": reintento en texto plano" else ""))
                if (!retried && res.ssml) {
                    retried = true
                    if (!speakIt(res.plain)) onEnd()
                } else {
                    onEnd()
                }
            }
            t.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == id) {
                            log("la voz empezó tras " + (android.os.SystemClock.elapsedRealtime() - spokeAt) + " ms")
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == id) main.post { releaseGain(); if (my == token) onEnd() }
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
                spokeAt = android.os.SystemClock.elapsedRealtime()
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
        releaseGain()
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
            // A "play" right at the start is the player starting the mix, not the person: keep waiting.
            if (android.os.SystemClock.elapsedRealtime() - talkStartedAt < 2500L) {
                a.pause()
                log("play al empezar: lo ignoro")
                return
            }
            active = null
            stop()
            a.setDuck(1f)
            log("interrumpido: pulsaste play")
        }
    }

    private fun finish(my: Int) {
        if (my != token) return
        val a = active ?: return
        stop()
        // A breath of silence after the DJ, then the song comes in softly (about a second): no cut.
        main.postDelayed(
            {
                if (active === a) {
                    active = null
                    log("terminó: la canción sigue")
                    if (a.same()) {
                        a.setDuck(0f)
                        a.resume()
                        watch(a)
                        fadeIn(a, 1, watchToken)
                    } else {
                        a.setDuck(1f)
                    }
                }
            },
            250L,
        )
    }

    private fun fadeIn(a: Link, step: Int, w: Int) {
        if (w != watchToken) return
        if (step > 8) {
            a.setDuck(1f)
            return
        }
        a.setDuck(step / 8f)
        main.postDelayed({ fadeIn(a, step + 1, w) }, 120L)
    }

    /**
     * While a song plays: if the next one is going to have a DJ comment, the volume goes down progressively during
     * the last 4 seconds, so the DJ comes in at the end of the song, not over it.
     */
    private fun watch(link: Link) {
        val first = link.nextKey()
        if (first == null || DjSession.peek(first) == null) return
        val my = ++watchToken
        var held = false
        fun tick() {
            if (my != watchToken) return
            val nk = link.nextKey()
            val e = if (nk == null) null else DjSession.peek(nk)
            val rem = link.remaining()
            val will = e != null && roleOf(lastLevel, e) != null
            if (will != held) {
                held = will
                link.holdCrossfade(will)
            }
            if (will && rem in 0..FADE_MS) {
                faded = true
                link.setDuck(rem.toFloat() / FADE_MS)
            } else if (faded && rem > FADE_MS + 1500) {
                // Far from the end again (the bar was moved back): normal volume. An unknown moment changes nothing.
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
        // The last songs of a mix: the next mix is prepared (it joins the queue before this one ends).
        DjSession.peek(key)?.let { DjSession.maybeRequestMore(it) }
        // The same song reported twice in a row (the player re-announces it) must not cancel the DJ talking about it.
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val skipped = pendingSkip
        pendingSkip = false
        if (key == lastKey && (active != null || nowMs - lastAt < 3000L)) {
            log("repetido: " + title + " (ignoro)")
            return
        }
        lastKey = key
        lastAt = nowMs
        // Skipping songs one after another (each heard less than 25 seconds) is counted.
        if (skipped && nowMs - songStartedAt < 25_000L) skipStreak++ else skipStreak = 0
        songStartedAt = nowMs
        val wasTalking = active != null
        active = null
        stop()
        watchToken++
        faded = false
        link.holdCrossfade(false)
        val pt = prevTitle
        val pa = prevArtist
        prevTitle = title
        prevArtist = artist
        val level = level(context)
        lastLevel = level
        val entry0 = DjSession.peek(key)
        // The first song of a mix may start before the player says it is playing.
        val firstOfMix = entry0 != null && entry0.mix == 1 && entry0.index == 0
        log(
            "suena: " + title + " | " + LEVELS[level] + " | play=" + playing +
                (if (entry0 != null) " | mix " + entry0.mix + " pos " + entry0.index else " | fuera del mix")
        )
        if (level == 0 || !(playing || wasTalking || firstOfMix)) {
            log("sin comentario: " + (if (level == 0) "voz apagada" else "en pausa"))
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
            log("sin comentario: no está en el mix")
            quiet()
            return
        }
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audio.mode != AudioManager.MODE_NORMAL) {
            quiet()
            return
        }
        val scheduled = roleOf(level, entry)
        val react = scheduled == null && skipStreak >= 2 && level >= 1 && nowMs - lastReactAt > 120_000L
        if (react) lastReactAt = nowMs
        val role = if (react) "react" else scheduled
        if (role == null) {
            log("sin comentario: nada previsto en la posición " + entry.index)
            quiet()
            return
        }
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
                
                year = entry.year,
                durMs = entry.durMs,
                role = role,
                mix = entry.mix,
                themeKind = entry.theme?.kind.orEmpty(),
                themeLabel = entry.theme?.label.orEmpty(),
                prevThemeLabel = entry.prevTheme?.label.orEmpty(),
                similar = entry.similar,
                source = DjMix.source(context),
                skips = skipStreak,
                offline = !DjMix.isOnline(context),
            )
        val res = DjProsody.build(app, DjScript.compose(ctx, rnd), listOf(DjScript.speakable(title, ""), DjScript.speakableArtist(artist, ""), DjScript.speakable(pt, ""), DjScript.speakableArtist(pa, "")), rnd)
        // The song waits (it keeps loading) until the DJ ends.
        log("habla (" + role + "): " + res.plain)
        talkStartedAt = android.os.SystemClock.elapsedRealtime()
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

    private val GAINS = intArrayOf(0, 1000, 1500, 2000, 2500)
    private var enhancer: android.media.audiofx.LoudnessEnhancer? = null

    private fun releaseGain() {
        try {
            enhancer?.release()
        } catch (e: Exception) {
            // Nothing to do.
        }
        enhancer = null
    }

    fun gainLabel(app: Context): String = "Volumen +" + prefs(app).getInt("gain", 1500) / 100 + " dB"

    fun stepGain(app: Context): String {
        val cur = prefs(app).getInt("gain", 1500)
        val next = GAINS[(GAINS.indexOf(cur).let { if (it < 0) 0 else it } + 1) % GAINS.size]
        prefs(app).edit().putInt("gain", next).apply()
        return gainLabel(app)
    }

    fun stepRate(app: Context): String = "Ritmo " + step(app, "rate", RATES)

    fun stepPitch(app: Context): String = "Tono " + step(app, "pitch", PITCHES)

    fun rateLabel(app: Context): String = "Ritmo " + prefs(app).getFloat("rate", 1.0f)

    fun pitchLabel(app: Context): String = "Tono " + prefs(app).getFloat("pitch", 1.0f)
}
