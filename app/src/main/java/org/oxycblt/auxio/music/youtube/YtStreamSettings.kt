package org.oxycblt.auxio.music.youtube

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton

/** The dialog "Streaming y caché": quality, mobile data and the audio cache. */
object YtStreamSettings {
    fun show(context: Context) {
        YtStreamPrefs.init(context)
        val d = context.resources.displayMetrics.density
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val p = (24 * d).toInt()
                setPadding(p, (8 * d).toInt(), p, 0)
            }

        fun title(text: String) {
            root.addView(
                TextView(context).apply {
                    setTextAppearance(
                        com.google.android.material.R.style.TextAppearance_Material3_TitleSmall
                    )
                    this.text = text
                },
                LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                    .apply { topMargin = (16 * d).toInt() },
            )
        }

        fun note(text: String) {
            root.addView(
                TextView(context).apply {
                    setTextAppearance(
                        com.google.android.material.R.style.TextAppearance_Material3_BodySmall
                    )
                    this.text = text
                    alpha = 0.7f
                }
            )
        }

        fun group(options: List<String>, current: Int, onPick: (Int) -> Unit) {
            val group = RadioGroup(context)
            val ids = options.map { View.generateViewId() }
            options.forEachIndexed { i, text ->
                group.addView(
                    MaterialRadioButton(context).apply {
                        id = ids[i]
                        this.text = text
                    }
                )
            }
            group.check(ids[current.coerceIn(0, ids.size - 1)])
            group.setOnCheckedChangeListener { _, checked ->
                val index = ids.indexOf(checked)
                if (index >= 0) onPick(index)
            }
            root.addView(group)
        }

        val usage = TextView(context)
        fun refreshUsage() {
            val mb = YtAudioCache.get(context).cacheSpace / (1024 * 1024)
            usage.text = "En caché ahora: $mb MB"
        }

        title("Calidad del audio por streaming")
        group(listOf("Alta (mejor sonido)", "Media (ahorra datos)", "Baja (ahorra más datos)"), YtStreamPrefs.quality) {
            if (it != YtStreamPrefs.quality) {
                YtStreamPrefs.quality = it
                // Pieces of different quality cannot be mixed in the cache.
                YtAudioCache.clear(context)
                YtStreamResolver.forgetAll()
                refreshUsage()
                Toast.makeText(context, "Calidad cambiada: se vació la caché", Toast.LENGTH_SHORT).show()
            }
        }
        note("Las descargas siempre se guardan en la mejor calidad.")

        title("Con datos móviles")
        group(
            listOf(
                "Permitir todo",
                "No guardar por adelantado las siguientes canciones",
                "No reproducir por streaming (solo lo que ya esté en caché)",
            ),
            YtStreamPrefs.mobile,
        ) {
            YtStreamPrefs.mobile = it
        }

        title("Borrar de la caché lo que no escuches en")
        val stale = YtStreamPrefs.STALE_DAYS
        group(
            listOf("1 semana", "2 semanas", "1 mes", "2 meses", "Nunca"),
            stale.indexOf(YtStreamPrefs.staleDays).let { if (it < 0) 2 else it },
        ) {
            YtStreamPrefs.staleDays = stale[it]
            YtAudioCache.purgeNow(context)
            usage.postDelayed({ refreshUsage() }, 1000)
        }

        title("Tamaño de la caché")
        val sizes = YtStreamPrefs.CACHE_MB
        group(
            sizes.map { if (it >= 1024) "${it / 1024} GB" else "$it MB" },
            sizes.indexOf(YtStreamPrefs.cacheMb).let { if (it < 0) 2 else it },
        ) {
            YtStreamPrefs.cacheMb = sizes[it]
            Toast.makeText(context, "El nuevo tamaño se aplica al reiniciar la app", Toast.LENGTH_SHORT).show()
        }
        note("Las canciones que repites suenan al instante y sin gastar datos.")

        refreshUsage()
        root.addView(
            usage,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (12 * d).toInt() },
        )
        root.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    text = "Vaciar caché"
                    setOnClickListener {
                        YtAudioCache.clear(context)
                        refreshUsage()
                    }
                },
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (8 * d).toInt() },
        )

        val history = TextView(context)
        fun refreshHistory() {
            history.text = "Historial: ${YtHistory.count(context)} canciones registradas"
        }
        refreshHistory()
        root.addView(
            history,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (16 * d).toInt() },
        )
        root.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    text = "Borrar historial"
                    setOnClickListener {
                        YtHistory.clear(context)
                        refreshHistory()
                    }
                },
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (8 * d).toInt() },
        )

        MaterialAlertDialogBuilder(context)
            .setTitle("Streaming y caché")
            .setView(ScrollView(context).apply { addView(root) })
            .setPositiveButton("Cerrar", null)
            .show()
    }
}
