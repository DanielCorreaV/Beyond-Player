package org.oxycblt.auxio.dj

import java.util.Random

/**
 * The DJ's words, built from pieces: an opening, a remark about the song and a closing, each taken from a list
 * and not repeated until 14 others have been used. A remark is only used when what it says is true.
 */
object DjScript {
    class Ctx(
        val title: String,
        val artist: String,
        val why: String,
        val seed: String,
        val index: Int,
        val total: Int,
        val nFam: Int,
        val nDisc: Int,
        val cold: Boolean,
        val hour: Int,
        val minute: Int,
        val weekend: Boolean,
        val today: Int,
        /** Days since this song last played; -1 when never. */
        val days: Int,
        val prevTitle: String = "",
        val prevArtist: String = "",
    )


    private val OPEN = listOf(
        "Vamos con...| {title}. De {artist}.",
        "^¡Esto es {artist}!",
        "Y ahora,| {title}.",
        "Seguimos con {artist}.| Va {title}.",
        "Llega {title}.| Ojo a esta.",
        "_Tranquilos,| que sigue {artist}.",
        "Sigue {artist},| con {title}."
    )
    private val GREET_MORNING = listOf(
        "^¡Buenos días!",
        "Buenos días,| a arrancar con música.",
        "Mañana de música."
    )
    private val GREET_AFTERNOON = listOf(
        "Buenas tardes.",
        "Tarde de música,| sin prisa.",
        "^¡Buenas tardes!"
    )
    private val GREET_EVENING = listOf(
        "Buenas noches.",
        "_Para esta noche.",
        "Noche de música,| vamos con calma."
    )
    private val GREET_LATE = listOf(
        "_A estas horas,| con calma.",
        "Noche larga,| buena música.",
        "_Madrugada de música."
    )
    private val WEEKEND = listOf(
        "^¡Fin de semana!| Se nota.",
        "Es fin de semana:| sin prisa."
    )
    private val FAV = listOf(
        "Mira,| una de tus favoritas.",
        "De las que más pones.",
        "Esta ya la tenías en favoritos."
    )
    private val TOP = listOf(
        "Uno de tus artistas de siempre.",
        "{artist} casi nunca falla contigo.",
        "Sabes que {artist} es de los tuyos."
    )
    private val LIB_OLD = listOf(
        "Hace {days} días que no sonaba.",
        "Esta llevaba {days} días guardada.",
        "Ojo,| la habías dejado quieta {days} días."
    )
    private val LIB = listOf(
        "De tu biblioteca.",
        "Sacada de tu biblioteca."
    )
    private val LIKES = listOf(
        "Sale de tus Me gusta de YouTube Music.",
        "Una de tus Me gusta,| de YouTube Music."
    )
    private val RADIO = listOf(
        "Esta quizá no la conoces.| Si te gusta {seed},| te puede encajar.",
        "^¡Algo nuevo!| Si te va {seed},| prueba con esta.",
        "Una para descubrir,| cerca de {seed}."
    )
    private val POPULAR = listOf(
        "Algo que está sonando mucho ahora.",
        "De lo más popular del momento.",
        "Una de las que suenan por ahí."
    )
    private val FIRST_TIME = listOf(
        "Esta es la primera vez que suena por aquí.",
        "No la habías puesto antes."
    )
    private val STAT = listOf(
        "Llevas {today} canciones hoy.",
        "Ya van {today} canciones hoy,| vamos bien."
    )
    private val CLOSE = listOf(
        "^¡Que la disfrutes!",
        "_Dale volumen.",
        "A disfrutar.",
        "Sigamos."
    )
    private val INTRO = listOf(
        "^¡Listo!| Este es tu mix:| {n} canciones,| {f} de lo que te gusta,| y {d} para descubrir.",
        "Arrancamos.|| {n} canciones:| {f} conocidas| y {d} nuevas.",
        "Mix en marcha:| {f} de las tuyas,| y {d} para descubrir."
    )
    private val INTRO_COLD = listOf(
        "_Todavía te estoy conociendo.|| Si algo no te gusta,| sáltalo,| y aprendo.",
        "Voy aprendiendo de lo que escuchas:| salta lo que no te guste."
    )
    private val OUTRO = listOf(
        "Y esta es la última del mix.|| Cuando quieras,| armamos otro.",
        "Última del mix.|| Después,| tú mandas."
    )

    private val PREV = listOf(
        "Eso fue {prevTitle}, de {prevArtist}.",
        "Acabas de oír {prevTitle}.",
        "Y así sonaba {prevArtist}.|",
        "Bien,| {prevTitle}."
    )
    private val BRIDGE = listOf(
        "De {prevArtist} pasamos a {artist}.",
        "Dejamos a {prevArtist}| y nos vamos con {artist}."
    )

    private val recent = ArrayDeque<String>()
    private var lastGreetBucket = ""

    private fun pick(key: String, list: List<String>, rnd: Random, vars: Map<String, String>): String {
        val candidates = list.indices.filter { (key + it) !in recent }.ifEmpty { list.indices.toList() }
        val i = candidates[rnd.nextInt(candidates.size)]
        recent.addLast(key + i)
        while (recent.size > 14) recent.removeFirst()
        var text = list[i]
        for ((k, v) in vars) text = text.replace("{" + k + "}", v)
        return text
    }

    private fun bucket(hour: Int) =
        when {
            hour in 5..11 -> "morning"
            hour in 12..18 -> "afternoon"
            hour in 19..23 -> "evening"
            else -> "late"
        }

    private fun greeting(bucket: String) =
        when (bucket) {
            "morning" -> GREET_MORNING
            "afternoon" -> GREET_AFTERNOON
            "evening" -> GREET_EVENING
            else -> GREET_LATE
        }

    private fun clock(hour: Int, minute: Int): String {
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        val start = if (h12 == 1) "Es la una" else "Son las " + h12
        val minutes = if (minute == 0) " en punto" else " y " + minute
        val part = if (hour in 5..11) " de la mañana" else if (hour in 12..18) " de la tarde" else " de la noche"
        return start + minutes + part + "."
    }

    /** What to say over this song. Never empty. */
    fun compose(c: Ctx, rnd: Random, forcePrev: Boolean = false): String {
        val vars =
            mapOf(
                "title" to c.title,
                "artist" to c.artist,
                "seed" to c.seed,
                "today" to c.today.toString(),
                "days" to c.days.toString(),
                "n" to c.total.toString(),
                "f" to c.nFam.toString(),
                "d" to c.nDisc.toString(),
                "prevTitle" to c.prevTitle,
                "prevArtist" to c.prevArtist,
            )
        val b = bucket(c.hour)
        val parts = ArrayList<String>()
        if (c.index == 0) {
            parts.add(pick("I", INTRO, rnd, vars))
            if (c.cold) parts.add(pick("IC", INTRO_COLD, rnd, vars))
            if (rnd.nextDouble() < 0.5) {
                parts.add(0, pick("G" + b, greeting(b), rnd, vars))
                lastGreetBucket = b
            }
            return parts.joinToString(" ")
        }
        val discovery = DjSession.isDiscovery(c.why)
        val remark: String? =
            when (c.why) {
                "fav" -> pick("F", FAV, rnd, vars)
                "top" -> pick("T", TOP, rnd, vars)
                "mylikes" -> pick("L", LIKES, rnd, vars)
                "likes" -> pick("L", LIKES, rnd, vars)
                "radio" -> if (c.seed.isNotBlank()) pick("R", RADIO, rnd, vars) else null
                "popular" -> pick("P", POPULAR, rnd, vars)
                "lib" ->
                    if (c.days >= 14) pick("LO", LIB_OLD, rnd, vars)
                    else if (c.days == -1) pick("FT", FIRST_TIME, rnd, vars)
                    else null
                else -> null
            }
        // The time: a greeting when the part of the day changes, now and then the clock.
        if (b != lastGreetBucket && rnd.nextDouble() < 0.35) {
            lastGreetBucket = b
            parts.add(
                if (c.weekend && rnd.nextDouble() < 0.4) pick("W", WEEKEND, rnd, vars)
                else pick("G" + b, greeting(b), rnd, vars)
            )
        } else if (rnd.nextDouble() < 0.08) {
            parts.add(clock(c.hour, c.minute))
        }
        if (c.prevTitle.isNotBlank()) {
            val r = rnd.nextDouble()
            if (forcePrev || r < 0.35) parts.add(0, pick("PV", PREV, rnd, vars))
            else if (r < 0.5 && c.prevArtist != c.artist) parts.add(0, pick("BR", BRIDGE, rnd, vars))
        }
        if (rnd.nextDouble() < 0.6 || (parts.isEmpty() && remark == null)) parts.add(pick("O", OPEN, rnd, vars))
        if (remark != null && (discovery || rnd.nextDouble() < 0.6)) parts.add(remark)
        if (c.today >= 5 && rnd.nextDouble() < 0.15) parts.add(pick("S", STAT, rnd, vars))
        if (rnd.nextDouble() < 0.25) parts.add(pick("C", CLOSE, rnd, vars))
        if (c.index == c.total - 1) parts.add(pick("OU", OUTRO, rnd, vars))
        return if (parts.isEmpty()) pick("O", OPEN, rnd, vars) else parts.joinToString(" ")
    }
}
