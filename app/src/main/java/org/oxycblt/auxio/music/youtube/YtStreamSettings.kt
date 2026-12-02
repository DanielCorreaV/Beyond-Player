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
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * The dialog "Música en línea". Plain words only: the size of the cache, how long things are kept and
 * what is saved for the favourites are managed by the app itself.
 */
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

        fun button(text: String, onClick: () -> Unit) {
            root.addView(
                MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                    .apply {
                        this.text = text
                        setOnClickListener { onClick() }
                    },
                LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                    .apply { topMargin = (8 * d).toInt() },
            )
        }

        title("Calidad del sonido")
        val group = RadioGroup(context)
        val labels = listOf("La mejor", "Normal", "Ahorro de datos")
        val ids = labels.map { View.generateViewId() }
        labels.forEachIndexed { i, text ->
            group.addView(
                MaterialRadioButton(context).apply {
                    id = ids[i]
                    this.text = text
                }
            )
        }
        group.check(ids[YtStreamPrefs.quality.coerceIn(0, 2)])
        group.setOnCheckedChangeListener { _, checked ->
            val index = ids.indexOf(checked)
            if (index >= 0 && index != YtStreamPrefs.quality) {
                YtStreamPrefs.quality = index
                // Saved pieces of another quality cannot be mixed in: start them again quietly.
                YtAudioCache.clear(context)
                YtStreamResolver.forgetAll()
                YtHeads.clear(context)
            }
        }
        root.addView(group)

        title("Datos móviles")
        root.addView(
            MaterialSwitch(context).apply {
                text = "Escuchar con datos móviles"
                isChecked = YtStreamPrefs.mobile != 2
                setOnCheckedChangeListener { _, on -> YtStreamPrefs.mobile = if (on) 0 else 2 }
            }
        )
        note("Si lo apagas, con datos móviles solo suena lo que ya está guardado.")

        title("Siempre a mano")
        root.addView(
            MaterialSwitch(context).apply {
                text = "Tener lista mi música favorita"
                isChecked = YtStreamPrefs.pinEnabled
                setOnCheckedChangeListener { _, on ->
                    YtStreamPrefs.pinEnabled = on
                    if (on) YtPinned.sync(context)
                }
            }
        )
        note("Tus favoritas y lo que más escuchas empiezan al instante, incluso con poca cobertura.")
        if (YtSession.authHeaders() != null) {
            title("Tu cuenta")
            root.addView(
                MaterialSwitch(context).apply {
                    text = "Guardar mis favoritas en YouTube Music"
                    isChecked = YtLikes.enabled(context)
                    setOnCheckedChangeListener { _, on -> YtLikes.setEnabled(context, on) }
                }
            )
            note("Cuando das o quitas un favorito, también se marca en tu cuenta.")
            root.addView(
                MaterialSwitch(context).apply {
                    text = "Guardar mis listas en YouTube Music"
                    isChecked = YtPush.enabled(context)
                    setOnCheckedChangeListener { _, on -> YtPush.setEnabled(context, on) }
                }
            )
            note("Tus listas con canciones de internet aparecen en tu cuenta como listas privadas. Nunca se borra nada de allí.")
        }

        val usage = TextView(context)
        fun refreshUsage() {
            val (_, pinnedBytes) = YtPinned.usage(context)
            val bytes =
                YtAudioCache.get(context).cacheSpace + pinnedBytes + YtHeads.get(context).cacheSpace
            usage.text = "Espacio usado: ${bytes / (1024 * 1024)} MB"
        }
        refreshUsage()
        root.addView(
            usage,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (20 * d).toInt() },
        )
        button("Liberar espacio") {
            YtAudioCache.clear(context)
            YtPinned.clear(context)
            YtHeads.clear(context)
            refreshUsage()
            Toast.makeText(context, "Listo", Toast.LENGTH_SHORT).show()
        }

        val history = TextView(context)
        history.text = "Tu historial se usa para sugerirte música."
        root.addView(
            history,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = (16 * d).toInt() },
        )
        button("Borrar historial") {
            YtHistory.clear(context)
            Toast.makeText(context, "Historial borrado", Toast.LENGTH_SHORT).show()
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Música en línea")
            .setView(ScrollView(context).apply { addView(root) })
            .setPositiveButton("Cerrar", null)
            .show()
    }
}
