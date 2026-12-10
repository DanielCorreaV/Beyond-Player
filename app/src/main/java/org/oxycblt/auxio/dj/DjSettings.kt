package org.oxycblt.auxio.dj

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import org.oxycblt.auxio.home.UserName
import org.oxycblt.auxio.settings.FullPage

/** Settings > DJ: when he talks, personality, voice and your name. */
object DjSettings {
    fun open(activity: FragmentActivity) = FullPage.show(activity, "DJ") { view(it) }

    fun summary(context: Context): String = "Voz: " + DjVoice.levelName(context) + " · " + DjMix.SOURCES[DjMix.source(context)]

    fun view(activity: FragmentActivity): View {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val column =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(32))
            }
        val title = com.google.android.material.R.style.TextAppearance_Material3_TitleMedium
        val body = com.google.android.material.R.style.TextAppearance_Material3_BodyMedium
        val small = com.google.android.material.R.style.TextAppearance_Material3_BodySmall
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        fun text(t: String, style: Int, alpha: Float = 1f, top: Int = 0) =
            TextView(activity).apply {
                setTextAppearance(style)
                this.text = t
                this.alpha = alpha
                layoutParams = LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(top) }
            }
        fun section(name: String, help: String) {
            column.addView(text(name, title, 1f, 28))
            if (help.isNotEmpty()) column.addView(text(help, small, 0.7f, 2))
        }
        fun segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
            val group = MaterialButtonToggleGroup(activity)
            group.isSingleSelection = true
            group.isSelectionRequired = true
            val ids = options.map { View.generateViewId() }
            options.forEachIndexed { i, o ->
                val b = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                b.id = ids[i]
                b.text = o
                b.layoutParams = LinearLayout.LayoutParams(0, wrap, 1f)
                group.addView(b)
            }
            group.check(ids[selected.coerceIn(0, options.size - 1)])
            group.addOnButtonCheckedListener { _, id, checked -> if (checked) onPick(ids.indexOf(id)) }
            group.layoutParams = LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) }
            return group
        }
        fun toggle(label: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            val sw = MaterialSwitch(activity)
            sw.text = label
            sw.isChecked = checked
            sw.setOnCheckedChangeListener { _, v -> onChange(v) }
            column.addView(sw, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
            if (help.isNotEmpty()) column.addView(text(help, small, 0.7f, 0))
        }
        fun slider(label: String, from: Int, to: Int, step: Int, value: Int, show: (Int) -> String, onChange: (Int) -> Unit) {
            val shown = text(label + ": " + show(value), body, 1f, 14)
            column.addView(shown)
            val s = Slider(activity)
            s.valueFrom = from.toFloat()
            s.valueTo = to.toFloat()
            s.stepSize = step.toFloat()
            val snapped = (Math.round((value - from).toFloat() / step) * step + from).coerceIn(from, to)
            s.value = snapped.toFloat()
            s.addOnChangeListener { _, v, fromUser ->
                shown.text = label + ": " + show(v.toInt())
                if (fromUser) onChange(v.toInt())
            }
            column.addView(s, LinearLayout.LayoutParams(match, wrap))
        }

        column.addView(text("El DJ arma mixes de 10 canciones y habla entre ellas. Se inicia desde la pestaña Explorar.", body, 0.8f, 8))

        section("De dónde sale la música", "")
        val sourceInfo =
            text("", small, 0.7f, 6).also {
                it.text = sourceHelp(DjMix.source(activity))
            }
        column.addView(segmented(DjMix.SHORT, DjMix.source(activity)) { i ->
            DjMix.setSource(activity, i)
            sourceInfo.text = sourceHelp(i)
        })
        column.addView(sourceInfo)

        section("Cuándo habla", "Elige en qué momentos del mix aparece el DJ. Si apagas todo, los mixes se arman igual pero en silencio.")
        toggle("Al empezar cada mix", "Saludo y presentación.", DjVoice.talk(activity, "open")) { DjVoice.setTalk(activity, "open", it) }
        toggle("A mediados del mix", "Un comentario sobre lo que viene.", DjVoice.talk(activity, "mid")) { DjVoice.setTalk(activity, "mid", it) }
        toggle("Cerca del final", "Un comentario corto antes de cerrar.", DjVoice.talk(activity, "end")) { DjVoice.setTalk(activity, "end", it) }
        toggle("Cuando salto canciones", "Reacciona si saltas varias seguidas.", DjVoice.talk(activity, "react")) { DjVoice.setTalk(activity, "react", it) }

        section("Personalidad", "")
        val toneInfo = text(DjPersonality.help(DjPersonality.tone(activity)), small, 0.7f, 6)
        column.addView(segmented(DjPersonality.NAMES, DjPersonality.tone(activity)) { i ->
            DjPersonality.setTone(activity, i)
            toneInfo.text = DjPersonality.help(i)
        })
        column.addView(toneInfo)

        section("Voz", "Escucha cómo suena con tus ajustes antes de salir a escena.")
        val voiceLabel = text("Voz del teléfono", body, 1f, 10)
        column.addView(voiceLabel)
        DjVoice.voiceLabel(activity) { l -> activity.runOnUiThread { voiceLabel.text = l } }
        val pick =
            MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Elegir otra voz"
                setOnClickListener {
                    DjVoice.voiceChoices(activity) { names, labels, current ->
                        activity.runOnUiThread {
                            if (names.isEmpty()) {
                                Toast.makeText(activity, "No hay otras voces en español instaladas", Toast.LENGTH_SHORT).show()
                                return@runOnUiThread
                            }
                            MaterialAlertDialogBuilder(activity)
                                .setTitle("Elegir voz")
                                .setSingleChoiceItems(labels.toTypedArray(), names.indexOf(current)) { dlg, which ->
                                    DjVoice.setVoice(activity, names[which])
                                    DjVoice.voiceLabel(activity) { l -> activity.runOnUiThread { voiceLabel.text = l } }
                                    DjVoice.speakSample(activity)
                                    dlg.dismiss()
                                }
                                .setNegativeButton("Cancelar", null)
                                .show()
                        }
                    }
                }
            }
        column.addView(pick, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(6) })
        slider("Ritmo", 60, 150, 5, Math.round(DjVoice.rate(activity) * 100), { "$it%" }) { DjVoice.setRate(activity, it / 100f) }
        slider("Tono", 60, 140, 5, Math.round(DjVoice.pitch(activity) * 100), { "$it%" }) { DjVoice.setPitch(activity, it / 100f) }
        slider("Volumen", 0, 3000, 250, DjVoice.gain(activity), { if (it == 0) "normal" else "+" + (it / 100.0) + " dB" }) { DjVoice.setGain(activity, it) }
        column.addView(
            MaterialButton(activity).apply {
                text = "Escuchar"
                setOnClickListener { DjVoice.speakSample(activity) }
            },
            LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(10) },
        )

        section("Tu nombre", "Así te llama el DJ.")
        val nameText = text(UserName.get(activity), body, 1f, 8)
        column.addView(nameText)
        column.addView(
            MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Cambiar nombre"
                setOnClickListener {
                    val input =
                        EditText(activity).apply {
                            setText(UserName.custom(activity))
                            hint = "Tu nombre"
                            setSingleLine()
                        }
                    val box = LinearLayout(activity).apply { setPadding(dp(24), dp(8), dp(24), 0) }
                    box.addView(input, LinearLayout.LayoutParams(match, wrap))
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("Tu nombre")
                        .setView(box)
                        .setPositiveButton("Guardar") { _, _ ->
                            UserName.setCustom(activity, input.text.toString())
                            nameText.text = UserName.get(activity)
                        }
                        .setNeutralButton("Automático") { _, _ ->
                            UserName.setCustom(activity, "")
                            nameText.text = UserName.get(activity)
                        }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            },
            LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(6) },
        )
        toggle("Que el DJ me llame por mi nombre", "Lo dice a veces al saludar.", DjPersonality.useName(activity)) { DjPersonality.setUseName(activity, it) }

        column.addView(
            MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Volver a lo predeterminado"
                setOnClickListener {
                    DjVoice.resetSettings(activity)
                    Toast.makeText(activity, "Listo", Toast.LENGTH_SHORT).show()
                    (activity.supportFragmentManager.findFragmentByTag("beyond_page") as? DialogFragment)?.dismissAllowingStateLoss()
                    open(activity)
                }
            },
            LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(36) },
        )
        return ScrollView(activity).apply { addView(column) }
    }

    private fun sourceHelp(s: Int) =
        when (s) {
            1 -> "Solo canciones de tu teléfono, con o sin internet. Arranca más rápido."
            2 -> "Tus Me gusta de YouTube Music, lo que ya tienes de internet y descubrimientos. Sin conexión usa el teléfono."
            else -> "Tus canciones y descubrimientos de internet, mezclados."
        }
}
