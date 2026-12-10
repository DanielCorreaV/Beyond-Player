package org.oxycblt.auxio.dj

import android.content.Context
import java.util.Random
import org.oxycblt.auxio.home.UserName

/** Defaults of the DJ settings, all in one place (change them here). */
object DjDefaults {
    const val TALK_OPEN = true
    const val TALK_MID = true
    const val TALK_END = false
    const val TALK_REACT = true
    const val RATE = 1.1f
    const val PITCH = 1.0f
    /** The voice the DJ starts with (if the phone does not have it, the one of the phone is used). */
    const val VOICE = "es-us-x-esd-local"
    /** Loudness boost in millibels (1500 = +15 dB). */
    const val GAIN = 1500
    /** 0 = Animado, 1 = Tranquilo, 2 = Con humor. */
    const val TONE = 0
    const val USE_NAME = true
}

/** The DJ's personality: how he sounds (rate, pitch), whether he jokes, and whether he uses your name. */
object DjPersonality {
    val NAMES = listOf("Animado", "Tranquilo", "Con humor")

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("beyond_dj", Context.MODE_PRIVATE)

    fun tone(context: Context): Int = prefs(context).getInt("tone", DjDefaults.TONE).coerceIn(0, 2)

    fun setTone(context: Context, t: Int) = prefs(context).edit().putInt("tone", t).apply()

    fun useName(context: Context): Boolean = prefs(context).getBoolean("use_name", DjDefaults.USE_NAME)

    fun setUseName(context: Context, v: Boolean) = prefs(context).edit().putBoolean("use_name", v).apply()

    fun help(t: Int) =
        when (t) {
            1 -> "Más pausado y suave, sin exclamaciones."
            2 -> "Animado, con algún chiste suelto entre canciones."
            else -> "Enérgico, como un locutor de radio."
        }

    /** Multiplier on the speech rate / pitch of the voice. */
    fun rateMul(context: Context) = if (tone(context) == 1) 0.92f else 1f

    fun pitchMul(context: Context) = if (tone(context) == 1) 0.96f else 1f

    private val JOKES =
        listOf(
            "Y no, no me pagan por canción.",
            "Si no te gusta, yo no fui. Fue el algoritmo.",
            "Tranquilo, yo no cobro horas extra.",
            "Prometo no cantar. Nadie lo merece.",
            "Esto lo armé con mucho cariño y poco presupuesto.",
            "Si suena bien, fue idea mía. Si no, del teléfono.",
            "Yo pongo la música, tú pones la cara de que te gusta.",
            "Ya sé que nadie me escucha, pero igual sigo hablando.",
            "Lo mío es hablar poco y poner buena música. Hoy solo cumplo lo segundo.",
        )

    private val NAME_LINES =
        listOf("Oye, %s.", "%s, qué gusto.", "Hola de nuevo, %s.", "Bienvenido, %s.", "A ver, %s.")

    /** Adjusts the written comment to the personality: calmer, with jokes, and sometimes the name. */
    fun apply(context: Context, raw: String, role: String, first: Boolean, rnd: Random): String {
        var s = raw
        val t = tone(context)
        if (t == 1) s = s.replace("!", ".")
        if (t == 2 && role != "react" && rnd.nextDouble() < 0.5) {
            val joke = JOKES[rnd.nextInt(JOKES.size)]
            val m = Regex("[.!?]\\s").find(s)
            s = if (role == "open" && m != null) s.substring(0, m.range.last + 1) + joke + " " + s.substring(m.range.last + 1) else joke + " " + s
        }
        if (role == "open" && first && useName(context) && rnd.nextDouble() < 0.5) {
            val n = UserName.get(context)
            if (n.isNotBlank()) s = String.format(NAME_LINES[rnd.nextInt(NAME_LINES.size)], n) + " " + s
        }
        return s
    }
}
