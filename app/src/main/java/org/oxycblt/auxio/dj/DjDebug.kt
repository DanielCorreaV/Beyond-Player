package org.oxycblt.auxio.dj

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar
import java.util.Random
import org.oxycblt.auxio.stats.ListenLog

/** TEMPORARY: a dialog to hear the DJ without waiting for it: repeat a line, go to the previous or the next one. */
object DjDebug {
    private class Kind(
        val label: String,
        val role: String,
        val why: String = "lib",
        val mix: Int = 1,
        val similar: Boolean = false,
        val tk: String = "",
        val tl: String = "",
        val ptl: String = "",
        val seed: String = "",
        val days: Int = 3,
        val cold: Boolean = false,
    )

    private class Line(val label: String, var res: DjProsody.Result, val info: String, val plain: String, val keys: List<String>)

    private val KINDS =
        listOf(
            Kind("Primer mix (cuenta nueva, tema: cerca de un artista)", "open", mix = 1, tk = "seed", tl = "cosas cerca de Bad Bunny", cold = true),
            Kind("Primer mix (tema: lo que más pones)", "open", mix = 1, tk = "fav", tl = "lo que más pones"),
            Kind("Cierre + nuevo mix: SIGUE el tema", "open", mix = 2, similar = true, tk = "likes", tl = "tus Me gusta de YouTube Music", ptl = "tus Me gusta de YouTube Music"),
            Kind("Cierre + nuevo mix: tema DISTINTO", "open", mix = 2, tk = "fav", tl = "lo que más pones", ptl = "cosas cerca de Bad Bunny"),
            Kind("Mediados: tu favorita", "mid", why = "fav"),
            Kind("Mediados: descubrir (radio)", "mid", why = "radio", seed = "Bad Bunny"),
            Kind("Mediados: descubrir (tus Me gusta)", "mid", why = "likes"),
            Kind("Mediados: popular", "mid", why = "popular"),
            Kind("Mediados: biblioteca olvidada", "mid", why = "lib", days = 40),
            Kind("Mediados: primera vez", "mid", why = "lib", days = -1),
            Kind("Comentario corto (modo Habladora)", "quip"),
            Kind("Reacción: saltaste varias seguidas", "react"),
        )

    private val META =
        listOf(
            Triple("Rock", 1975, 355000L),
            Triple("Reggaeton", 2020, 200000L),
            Triple("Salsa", 1998, 280000L),
            Triple("Pop", 2012, 140000L),
            Triple("Electrónica", 2018, 330000L),
            Triple("Balada", 2005, 260000L),
            Triple("", 0, 0L),
        )

    private val NEXT =
        listOf(
            "Dákiti" to "Bad Bunny",
            "Bohemian Rhapsody" to "Queen",
            "Sofia" to "Alvaro Soler",
            "Hips Don't Lie" to "Shakira",
            "Blinding Lights" to "The Weeknd",
            "Mi Gente" to "J Balvin",
        )

    fun show(context: Context) {
        val app = context.applicationContext
        val d = context.resources.displayMetrics.density
        val rnd = Random()
        val lines = ArrayList<Line>()
        var pos = -1
        var kindIdx = 0
        var step = 0
        var prev = "Canción anterior" to "Artista anterior"
        val main = Handler(Looper.getMainLooper())

        val kind = TextView(context).apply { alpha = 0.7f }
        val text = TextView(context).apply { textSize = 18f; setTextIsSelectable(true) }
        val info = TextView(context).apply { alpha = 0.7f; textSize = 12f }
        val voiceInfo = TextView(context).apply { alpha = 0.7f; textSize = 12f }

        fun gen(): Line {
            val k = KINDS[kindIdx % KINDS.size]
            kindIdx++
            step++
            val next = NEXT[rnd.nextInt(NEXT.size)]
            val sm = META[rnd.nextInt(META.size)]
            val cal = Calendar.getInstance()
            val ctx =
                DjScript.Ctx(
                    title = next.first,
                    artist = next.second,
                    why = k.why,
                    seed = k.seed,
                    index = if (k.role == "open") 0 else 5,
                    total = 10,
                    nFam = 7,
                    nDisc = 3,
                    cold = k.cold,
                    hour = cal.get(Calendar.HOUR_OF_DAY),
                    minute = cal.get(Calendar.MINUTE),
                    weekend = false,
                    today = 3 + rnd.nextInt(8),
                    days = k.days,
                    prevTitle = prev.first,
                    prevArtist = prev.second,
                    
                    year = sm.second,
                    durMs = sm.third,
                    role = k.role,
                    mix = k.mix,
                    themeKind = k.tk,
                    themeLabel = k.tl,
                    prevThemeLabel = k.ptl,
                    similar = k.similar,
                    source = org.oxycblt.auxio.dj.DjMix.source(context),
                    skips = if (k.role == "react") 2 + rnd.nextInt(3) else 0,
                    offline = !org.oxycblt.auxio.dj.DjMix.isOnline(context),
                )
            // Every other line always mentions the song before, to hear it.
            val raw = DjScript.compose(ctx, rnd, step % 2 == 1)
            val plain = raw
            val keys = listOf(next.first, next.second, prev.first, prev.second)
            return Line(
                k.label,
                DjProsody.build(app, plain, keys, rnd),
                "Anterior: " + prev.first + " - " + prev.second + "  |  Siguiente: " + next.first + " - " + next.second,
                plain,
                keys,
            )
        }

        fun showLine() {
            val l = lines[pos]
            kind.text = "Línea " + (pos + 1) + " de " + lines.size + " - " + l.label
            text.text = l.res.shown
            info.text = l.info + (if (l.res.ssml) "  |  SSML" else "  |  texto plano")
        }

        fun speak() {
            if (pos in lines.indices) DjVoice.speakTest(app, lines[pos].res)
        }

        fun vary() {
            if (pos !in lines.indices) return
            val l = lines[pos]
            l.res = DjProsody.build(app, l.plain, l.keys, rnd)
            showLine()
            speak()
        }

        fun go(delta: Int) {
            val np = pos + delta
            if (np < 0) return
            if (np >= lines.size) lines.add(gen())
            pos = np
            showLine()
            speak()
        }

        fun outlined(label: String, onClick: (MaterialButton) -> Unit) =
            MaterialButton(
                    context,
                    null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle,
                )
                .apply {
                    this.text = label
                    setOnClickListener { onClick(this) }
                }

        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val p = (20 * d).toInt()
                setPadding(p, (8 * d).toInt(), p, 0)
                addView(kind)
                addView(
                    text,
                    LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { topMargin = (8 * d).toInt(); bottomMargin = (8 * d).toInt() },
                )
                addView(info)
                val row =
                    LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(outlined("Anterior") { go(-1) }, lp)
                        addView(outlined("Repetir") { speak() }, lp)
                        addView(outlined("Siguiente") { go(1) }, lp)
                    }
                addView(
                    row,
                    LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { topMargin = (12 * d).toInt() },
                )
                addView(
                    outlined("Detener") { DjVoice.stop() },
                    LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { topMargin = (4 * d).toInt() },
                )
                addView(
                    outlined("Variar esta línea (pausas y tonos nuevos)") { vary() },
                    LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { topMargin = (4 * d).toInt() },
                )
                addView(
                    voiceInfo,
                    LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { topMargin = (12 * d).toInt() },
                )
                val row2 =
                    LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(
                            outlined("Cambiar voz") { DjVoice.nextVoice(app) { voiceInfo.text = "Voz: " + it } },
                            lp,
                        )
                        addView(outlined(DjVoice.rateLabel(app)) { b -> b.text = DjVoice.stepRate(app) }, lp)
                        addView(outlined(DjVoice.pitchLabel(app)) { b -> b.text = DjVoice.stepPitch(app) }, lp)
                        addView(outlined(DjVoice.gainLabel(app)) { b -> b.text = DjVoice.stepGain(app) }, lp)
                    }
                addView(
                    row2,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                fun flagLabel(name: String, key: String) = name + ": " + (if (DjVoice.flag(app, key)) "sí" else "no")
                fun flagButton(name: String, key: String) =
                    outlined(flagLabel(name, key)) { b ->
                        DjVoice.toggle(app, key)
                        b.text = flagLabel(name, key)
                        vary()
                    }
                for (pair in listOf(
                    listOf("Pronunciación" to "pron", "Pausas" to "pauses"),
                    listOf("SSML (tono y ritmo)" to "ssml", "Respiración" to "breath"),
                )) {
                    val r =
                        LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            for (f in pair) addView(flagButton(f.first, f.second), lp)
                        }
                    addView(
                        r,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ),
                    )
                }
            }

        val logView =
            TextView(context).apply {
                textSize = 11f
                typeface = android.graphics.Typeface.MONOSPACE
                alpha = 0.8f
                this.text = DjVoice.eventLog()
            }
        column.addView(
            outlined("Actualizar registro del DJ") { logView.text = DjVoice.eventLog() },
            LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (12 * d).toInt() },
        )
        column.addView(
            outlined("Copiar registro") {
                val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("DJ", DjVoice.eventLog()))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        column.addView(logView)
        DjVoice.voiceLabel(app) { voiceInfo.text = "Voz: " + it }
        // The song before: the last one listened to, if there is one.
        Thread {
                val last =
                    try {
                        ListenLog.loadAll(app).maxByOrNull { it.t }
                    } catch (e: Exception) {
                        null
                    }
                main.post {
                    if (last != null && last.title.isNotBlank()) prev = last.title to last.artist
                    lines.add(gen())
                    pos = 0
                    showLine()
                }
            }
            .start()
        kind.text = "Preparando..."

        MaterialAlertDialogBuilder(context)
            .setTitle("Probar voz del DJ (temporal)")
            .setView(android.widget.ScrollView(context).apply { addView(column) })
            .setNegativeButton("Cerrar", null)
            .setOnDismissListener { DjVoice.stop() }
            .show()
    }
}
