package org.oxycblt.auxio.dj

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.google.android.material.button.MaterialButton
import org.oxycblt.auxio.settings.FullPage

/** Settings > DJ: how much the DJ talks, how loud, and the voice test. */
object DjSettings {
    fun open(activity: FragmentActivity) = FullPage.show(activity, "DJ") { view(it) }

    fun summary(context: Context): String = "Voz: " + DjVoice.levelName(context) + " · " + DjMix.SOURCES[DjMix.source(context)]

    private fun levelHelp(level: Int) =
        when (level) {
            0 -> "El DJ no habla. Los mixes se arman igual."
            1 -> "Solo un saludo al empezar cada mix."
            2 -> "Saludo al empezar y un comentario a mediados de cada mix."
            else -> "Saludo, comentario a mediados y otro cerca del final de cada mix."
        }

    fun view(activity: FragmentActivity): View {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val column =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(24))
            }
        fun text(t: String, style: Int, alpha: Float = 1f, top: Int = 0) =
            TextView(activity).apply {
                setTextAppearance(style)
                this.text = t
                this.alpha = alpha
                layoutParams =
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(top) }
            }
        val title = com.google.android.material.R.style.TextAppearance_Material3_TitleMedium
        val body = com.google.android.material.R.style.TextAppearance_Material3_BodyMedium
        val small = com.google.android.material.R.style.TextAppearance_Material3_BodySmall
        fun outlined(label: String, click: (MaterialButton) -> Unit) =
            MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                setOnClickListener { click(this) }
            }

        column.addView(text("El DJ arma mixes de 10 canciones y habla entre ellas. Se inicia desde la pestaña Explorar.", body, 0.8f, 8))

        column.addView(text("De dónde sale la música", title, 1f, 24))
        fun sourceHelp(s: Int) =
            when (s) {
                1 -> "Solo canciones de tu teléfono, con o sin internet. Arranca más rápido."
                2 -> "Tus Me gusta de YouTube Music, lo que ya tienes de internet y descubrimientos. Sin conexión usa el teléfono."
                else -> "Tus canciones y descubrimientos de internet, mezclados."
            }
        val sourceInfo = text(sourceHelp(DjMix.source(activity)), small, 0.7f, 4)
        column.addView(
            outlined("Origen: " + DjMix.SOURCES[DjMix.source(activity)]) { b ->
                b.text = "Origen: " + DjMix.cycleSource(activity)
                sourceInfo.text = sourceHelp(DjMix.source(activity))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) },
        )
        column.addView(sourceInfo)

        column.addView(text("Cuánto habla", title, 1f, 24))
        val help = text(levelHelp(DjVoice.level(activity)), small, 0.7f, 4)
        column.addView(
            outlined("Voz del DJ: " + DjVoice.levelName(activity)) { b ->
                DjVoice.cycleLevel(activity)
                b.text = "Voz del DJ: " + DjVoice.levelName(activity)
                help.text = levelHelp(DjVoice.level(activity))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) },
        )
        column.addView(help)

        column.addView(text("Volumen de la voz", title, 1f, 24))
        column.addView(text("Qué tan fuerte suena el DJ frente a las canciones. Si se oye distorsionada, baja un escalón.", small, 0.7f, 4))
        column.addView(
            outlined(DjVoice.gainLabel(activity)) { b -> b.text = DjVoice.stepGain(activity) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) },
        )

        column.addView(text("Probar la voz", title, 1f, 24))
        column.addView(text("Escucha comentarios de ejemplo y ajusta la voz sin esperar a que el DJ hable (herramienta temporal).", small, 0.7f, 4))
        column.addView(
            outlined("Probar voz (temporal)") { DjDebug.show(activity) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) },
        )
        return ScrollView(activity).apply { addView(column) }
    }
}
