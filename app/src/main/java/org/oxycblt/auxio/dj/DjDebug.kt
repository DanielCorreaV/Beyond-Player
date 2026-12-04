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
        val why: String,
        val index: Int,
        val cold: Boolean,
        val seed: String = "",
        val days: Int = 3,
    )

    private class Line(val label: String, val text: String, val info: String)

    private val KINDS =
        listOf(
            Kind("Apertura (cuenta nueva)", "lib", 0, true),
            Kind("Apertura", "lib", 0, false),
            Kind("Tu favorita", "fav", 2, false),
            Kind("Artista de siempre", "top", 3, false),
            Kind("Descubrir: radio", "radio", 4, false, "Bad Bunny"),
            Kind("Descubrir: tus Me gusta", "likes", 5, false),
            Kind("Descubrir: popular", "popular", 6, false),
            Kind("Biblioteca olvidada", "lib", 7, false, "", 40),
            Kind("Primera vez", "lib", 8, false, "", -1),
            Kind("Biblioteca normal", "lib", 3, false),
            Kind("Última del mix", "fav", 9, false),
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
            val cal = Calendar.getInstance()
            val ctx =
                DjScript.Ctx(
                    title = next.first,
                    artist = next.second,
                    why = k.why,
                    seed = k.seed,
                    index = k.index,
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
                )
            // Every other line always mentions the song before, to hear it.
            val raw = DjScript.compose(ctx, rnd, step % 2 == 1)
            return Line(
                k.label,
                DjVoice.plain(raw),
                "Anterior: " + prev.first + " - " + prev.second + "  |  Siguiente: " + next.first + " - " + next.second,
            )
        }

        fun showLine() {
            val l = lines[pos]
            kind.text = "Línea " + (pos + 1) + " de " + lines.size + " - " + l.label
            text.text = l.text
            info.text = l.info
        }

        fun speak() {
            if (pos in lines.indices) DjVoice.speakTest(app, lines[pos].text)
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
                    }
                addView(
                    row2,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }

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
            .setView(column)
            .setNegativeButton("Cerrar", null)
            .setOnDismissListener { DjVoice.stop() }
            .show()
    }
}
