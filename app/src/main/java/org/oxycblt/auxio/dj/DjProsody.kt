package org.oxycblt.auxio.dj

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Turns the DJ's plain line into something closer to how a person says it: respelled the way it sounds, with
 * irregular micro-pauses before key words, faster filler words, slower key words and a falling tone at the end.
 * With the Google voice the speed and tone go per word through SSML (still ONE utterance, so the voice keeps its
 * own intonation); with other voices only the pauses (as commas) are used. Each part can be switched off.
 */
object DjProsody {
    class Result(val shown: String, val spoken: String, val plain: String, val ssml: Boolean)

    private class Tok(var lead: String, var core: String, var trail: String, val key: Boolean) {
        var pauseAfter = 0
        var energetic = false
        var calm = false
        var warm = false
        var playful = false
        var rate = 100
        var pitch = 0
        var pauseBefore = 0

        fun text() = lead + core + trail
    }

    private val FILLER =
        setOf("y", "pues", "mira", "ojo", "bueno", "oye", "así", "bien", "la", "el", "lo", "de", "que", "a", "en",
            "un", "una", "los", "las", "con", "es", "se", "me", "te", "tu", "mi", "por", "para", "pa")
    private val LINK = setOf("y", "que", "pero", "con", "de", "en", "para", "como", "porque", "sin", "si", "o")
    private val HEY = setOf("mira", "ojo", "oye", "ey", "listo", "vamos", "dale", "atención", "uf", "wow", "ahora")
    private val ENG =
        mapOf("the" to "da", "you" to "yu", "your" to "yor", "my" to "mai", "love" to "lov", "baby" to "beibi",
            "girl" to "guerl", "boy" to "boi", "i" to "ai", "me" to "mi", "night" to "nait", "light" to "lait",
            "lights" to "laits", "heart" to "jart", "time" to "taim", "like" to "laik", "feel" to "fil",
            "know" to "nou", "just" to "yast", "be" to "bi", "we" to "ui", "with" to "uid", "and" to "end",
            "to" to "tu", "all" to "ol", "want" to "uant", "blinding" to "blaindin", "weeknd" to "uikend",
            "queen" to "cuin", "don't" to "dont", "of" to "of", "in" to "in")

    private fun split(w: String): Triple<String, String, String> {
        var a = 0
        var b = w.length
        while (a < b && !w[a].isLetterOrDigit()) a++
        while (b > a && !w[b - 1].isLetterOrDigit()) b--
        return Triple(w.substring(0, a), w.substring(a, b), w.substring(b))
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private const val VOWELS = "aeiouáéíóúü"

    /** Spanish spelling -> how it sounds (Latin American): silent h, qu/c/k = k, ce/ci/z = s, v = b, ll = y, x = ks... */
    private fun respell(w: String): String {
        if (w.isEmpty() || w.any { !it.isLetter() }) return w
        when (w) {
            "méxico" -> return "méjico"
            "mexico" -> return "mejico"
        }
        val sb = StringBuilder()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val n = if (i + 1 < w.length) w[i + 1] else ' '
            val n2 = if (i + 2 < w.length) w[i + 2] else ' '
            when {
                c == 'h' -> {
                    // "ch" keeps its h; any other h is silent.
                    if (sb.isNotEmpty() && sb.last() == 'c') sb.append('h')
                    i++
                }
                c == 'c' && n == 'h' -> {
                    sb.append("ch")
                    i += 2
                }
                c == 'c' && n == 'c' && n2 in "eiéí" -> {
                    sb.append("ks")
                    i += 2
                }
                c == 'c' -> {
                    sb.append(if (n in "eiéí") 's' else 'k')
                    i++
                }
                c == 'q' -> {
                    sb.append('k')
                    i += if (n == 'u') 2 else 1
                }
                c == 'z' -> {
                    sb.append('s')
                    i++
                }
                c == 'v' -> {
                    sb.append('b')
                    i++
                }
                c == 'l' && n == 'l' -> {
                    sb.append('y')
                    i += 2
                }
                c == 'w' -> {
                    sb.append('u')
                    i++
                }
                c == 'x' -> {
                    sb.append(if (i == 0) "s" else "ks")
                    i++
                }
                c == 'ü' -> {
                    sb.append('u')
                    i++
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    /** A question ends stretched: the last vowel is doubled. */
    private fun stretch(t: Tok) {
        if (t.core.isNotEmpty() && VOWELS.indexOf(t.core.last()) >= 0) t.core = t.core + t.core.last()
    }

    private fun eng(low: String): String {
        ENG[low]?.let { return it }
        var s = low
        if (s.endsWith("ing") && s.length > 4) s = s.substring(0, s.length - 1)
        return s.replace("ight", "ait")
    }

    private fun googleEngine(app: Context): Boolean =
        try {
            android.provider.Settings.Secure.getString(app.contentResolver, "tts_default_synth")
                ?.contains("google", true) == true
        } catch (e: Exception) {
            false
        }

    /** [keys]: titles and artists in the line (the "core" of the message). */
    fun build(app: Context, text: String, keys: List<String>, rnd: Random): Result {
        val pron = DjVoice.flag(app, "pron")
        val pauses = DjVoice.flag(app, "pauses")
        val ssmlOn = DjVoice.flag(app, "ssml") && googleEngine(app)
        val keySet = HashSet<String>()
        for (k in keys) for (w in k.split(" ")) {
            val c = split(w).second.lowercase()
            if (c.length > 1) keySet.add(c)
        }
        val english = keySet.any { ENG.containsKey(it) }
        val toks = ArrayList<Tok>()
        for (w in text.split(" ")) {
            if (w.isBlank()) continue
            val p = split(w)
            toks.add(Tok(p.first, p.second, p.third, keySet.contains(p.second.lowercase())))
        }
        if (toks.isEmpty()) return Result(text, text, text, false)
        // Marks written in the phrases: "^" energetic sentence, "_" calm sentence, "|" short and "||" long pause.
        for (t in toks) {
            if (t.lead.contains("^")) t.energetic = true
            if (t.lead.contains("_")) t.calm = true
            if (t.lead.contains("~")) t.warm = true
            if (t.lead.contains("*")) t.playful = true
            if (t.trail.contains("||")) t.pauseAfter = 300 else if (t.trail.contains("|")) t.pauseAfter = 150
            t.lead = t.lead.replace("^", "").replace("_", "").replace("~", "").replace("*", "")
            t.trail = t.trail.replace("|", "")
            // Spoken, a comma is not a stop: most are skipped (one in five stays, as a light breath).
            if (pauses && (t.trail.contains(",") || t.trail.contains(";") || t.trail.contains(":")) && rnd.nextDouble() < 0.8) {
                t.trail = t.trail.replace(",", "").replace(";", "").replace(":", "")
            }
        }
        if (pron) {
            for (t in toks) {
                val low = t.core.lowercase()
                t.core = if (t.key && english) eng(low) else respell(low)
            }
        }
        for ((i, t) in toks.withIndex()) {
            val low = t.core.lowercase()
            t.rate = 100 + rnd.nextInt(5) - 2
            t.pitch = rnd.nextInt(5) - 2
            if (t.key) {
                t.rate = 92 + rnd.nextInt(4)
                t.pitch = 8 + rnd.nextInt(5)
            } else if (HEY.contains(low)) {
                t.rate = 104
                t.pitch = 8 + rnd.nextInt(4)
            } else if (FILLER.contains(low)) {
                t.rate = 106 + rnd.nextInt(5)
                t.pitch = rnd.nextInt(3) - 3
            }
            if (pauses && i > 0 && toks[i - 1].pauseAfter > 0) {
                t.pauseBefore = toks[i - 1].pauseAfter + rnd.nextInt(40) - 20
            }
            if (pauses && i > 0 && t.pauseBefore == 0) {
                val prev = toks[i - 1]
                if (prev.trail.isEmpty()) {
                    if (t.key && !prev.key && rnd.nextDouble() < 0.25) t.pauseBefore = 50 + rnd.nextInt(60)
                    else if (!t.key && t.core.length >= 8 && rnd.nextDouble() < 0.08) t.pauseBefore = 40 + rnd.nextInt(40)
                }
            }
        }
        // Sentence ends: energetic sentences (^ or !) go higher and faster, calm ones (_) lower and slower; a question
        // rises (high, stretched, slower); a statement falls.
        var sentStart = 0
        val sents = ArrayList<IntRange>()
        for ((i, t) in toks.withIndex()) {
            val q = t.trail.contains("?")
            val ex = t.trail.contains("!")
            val end = q || ex || t.trail.contains(".") || i == toks.size - 1
            if (!end) continue
            val range = sentStart..i
            val energetic = ex || range.any { toks[it].energetic }
            val calm = !energetic && range.any { toks[it].calm }
            val warm = !energetic && !calm && range.any { toks[it].warm }
            val playful = range.any { toks[it].playful }
            if (energetic) {
                for (j in range) {
                    toks[j].pitch += 6
                    toks[j].rate += 6
                }
                toks[sentStart].pitch += 6
            } else if (calm) {
                for (j in range) {
                    toks[j].pitch -= 4
                    toks[j].rate -= 6
                }
            } else if (warm) {
                // Warm: a bit lower and slower, smooth.
                for (j in range) {
                    toks[j].pitch -= 2
                    toks[j].rate -= 4
                }
            }
            if (playful) {
                // Playful: brighter and a little quicker, with more melody.
                for (j in range) {
                    toks[j].pitch += 3
                    toks[j].rate += 2
                }
                // A small pause before the punchline (the last two words).
                val pj = range.last - 1
                if (pauses && pj > range.first + 2 && toks[pj].pauseBefore == 0) toks[pj].pauseBefore = 90 + rnd.nextInt(70)
            }
            // Pitch contour of the sentence: a high start that settles, slow subtle ups and downs around a baseline
            // that drifts down, and (below) a nearly dry fall at the end.
            val n = range.last - range.first + 1
            val peak = (maxOf(6, 12 - 2 * sents.size) * (if (warm) 0.6f else 1f)).toInt()
            val amp = if (playful) 6f else if (warm) 2.5f else 4f
            var wander = 0f
            for (j in range) {
                val k = j - range.first
                val start = when (k) {
                    0 -> peak.toFloat()
                    1 -> peak * 0.6f
                    2 -> peak * 0.3f
                    else -> 0f
                }
                val drift = if (n > 1) 3f - 7f * k / (n - 1) else 0f
                wander = wander * 0.7f + (rnd.nextFloat() - 0.5f) * amp
                toks[j].pitch += (start + drift + wander).toInt()
            }
            if (q) {
                t.rate = 78
                t.pitch = 14
                if (i - 1 >= sentStart) {
                    toks[i - 1].rate = 92
                    toks[i - 1].pitch = 5
                }
                if (pron) stretch(t)
            } else if (ex) {
                t.pitch += 2
                t.rate = 96
            } else {
                // The end falls over the last three words, softly: not a cut (warm ones fall the least).
                if (i - 2 >= sentStart) toks[i - 2].pitch -= 1
                if (i - 1 >= sentStart) {
                    toks[i - 1].pitch -= 3
                    toks[i - 1].rate = 97
                }
                t.pitch = if (energetic) -2 else if (calm) -9 else if (warm) -4 else -6
                t.rate = if (warm) 92 else 95
            }
            sents.add(range)
            sentStart = i + 1
        }
        // Each sentence has its own tempo around the tempo of the whole line: short ones a bit slower, long ones
        // quicker; and a breath only where an idea ends (the full stop), never in the middle.
        val lineTempo = rnd.nextInt(9) - 4
        for ((si, r) in sents.withIndex()) {
            val len = r.last - r.first + 1
            val sf = lineTempo + rnd.nextInt(11) - 5 + (if (len >= 9) 4 else if (len <= 3) -3 else 0)
            var rw = 0f
            for (j in r) {
                rw = rw * 0.7f + (rnd.nextFloat() - 0.5f) * 3f
                toks[j].rate += sf + rw.toInt()
            }
            if (pauses && si < sents.size - 1 && r.last + 1 < toks.size) {
                val nt = toks[r.last + 1]
                nt.pauseBefore = maxOf(nt.pauseBefore, 220 + rnd.nextInt(160))
            }
        }
        // Neighbouring words never jump in speed: soften the changes.
        val rs = IntArray(toks.size) { toks[it].rate }
        for (j in 1 until toks.size - 1) toks[j].rate = (rs[j - 1] + 2 * rs[j] + rs[j + 1]) / 4
        for (t in toks) {
            t.pitch = t.pitch.coerceIn(-20, 20)
            t.rate = (t.rate - 7).coerceIn(70, 114)
        }
        // Strategic pauses, by breath groups: a person says about 5 to 8 words and then a small pause, at a natural
        // place (before a linking word), and sets the title/artist apart with a light pause before them.
        if (pauses) {
            var since = 0
            for (i in toks.indices) {
                val t = toks[i]
                if (i > 0) {
                    val pr = toks[i - 1]
                    val stop = pr.trail.contains(".") || pr.trail.contains("!") || pr.trail.contains("?") ||
                        pr.trail.contains(",") || pr.trail.contains(";") || pr.trail.contains(":")
                    if (t.pauseBefore > 0 || stop) since = 0
                    if (t.pauseBefore == 0 && !stop && i < toks.size - 2) {
                        val link = LINK.contains(t.core.lowercase())
                        if ((since >= 6 && link) || since >= 9) {
                            t.pauseBefore = 120 + rnd.nextInt(90)
                            since = 0
                        } else if (t.key && !pr.key && since >= 3 && rnd.nextDouble() < 0.6) {
                            t.pauseBefore = 90 + rnd.nextInt(80)
                            since = 0
                        }
                    }
                }
                since++
            }
        }
        // Plain version: a pause of 150 ms or more becomes a comma.
        val pl = ArrayList<String>()
        val shown = StringBuilder()
        for (t in toks) {
            if (t.pauseBefore >= 150 && pl.isNotEmpty() && pl.last().last().isLetterOrDigit()) pl[pl.size - 1] = pl.last() + ","
            pl.add(t.text())
            if (t.pauseBefore > 0) shown.append("(").append(t.pauseBefore).append("ms) ")
            shown.append(t.text()).append(' ')
        }
        val plainOut = pl.joinToString(" ")
        if (!ssmlOn) return Result(shown.toString().trim(), plainOut, plainOut, false)
        val ss = StringBuilder("<speak>")
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            if (t.pauseBefore > 0) ss.append("<break time='").append(t.pauseBefore).append("ms'/>")
            val r = t.rate / 2 * 2
            val p = t.pitch / 2 * 2
            var j = i
            val run = StringBuilder()
            while (j < toks.size && toks[j].rate / 2 * 2 == r && toks[j].pitch / 2 * 2 == p &&
                (j == i || toks[j].pauseBefore == 0)
            ) {
                if (j > i) run.append(' ')
                run.append(esc(toks[j].text()))
                j++
            }
            if (r == 100 && p == 0) {
                ss.append(run)
            } else {
                ss.append("<prosody rate='").append(r).append("%' pitch='")
                    .append(if (p >= 0) "+" + p else p.toString()).append("%'>").append(run).append("</prosody>")
            }
            ss.append(' ')
            i = j
        }
        ss.append("</speak>")
        return Result(shown.toString().trim(), ss.toString(), plainOut, true)
    }

    /** A short soft breath (filtered noise with a swelling envelope). Returns how long it lasts in ms. */
    fun breath(app: Context): Long {
        try {
            val sr = 22050
            val n = sr * 260 / 1000
            val buf = ShortArray(n)
            val rnd = Random()
            var lp = 0f
            for (i in 0 until n) {
                lp += 0.25f * ((rnd.nextFloat() * 2f - 1f) - lp)
                val t = i.toFloat() / n
                val env =
                    if (t < 0.4f) sin(t / 0.4f * (PI / 2).toFloat()).let { it * it }
                    else cos((t - 0.4f) / 0.6f * (PI / 2).toFloat()).let { it * it }
                buf[i] = (lp * env * 9000f).toInt().toShort()
            }
            val track =
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(n * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            track.write(buf, 0, n)
            track.play()
            Handler(Looper.getMainLooper()).postDelayed({ track.release() }, 700)
            return 260L
        } catch (e: Exception) {
            return 0L
        }
    }
}
