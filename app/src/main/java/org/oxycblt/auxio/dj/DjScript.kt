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
        val genre: String = "",
        val year: Int = 0,
        val durMs: Long = 0L,
    )


    private val OPEN = listOf(
        "^¡Atención!| Entra {artist}.",
        "Ahora sí,| {title}.|| Dale.",
        "Esto es {title},| de {artist}.| Escucha el arranque.",
        "_Con calma:| {title}.",
        "Pasamos a {artist}.| Y no es casualidad.",
        "Turno de {artist}.| Con {title}.",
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
        "Tú y yo sabemos que esta es de tus favoritas.",
        "Favorita confirmada.",
        "Esta la tienes en favoritos...| y se nota que no es casualidad.",
        "Mira,| una de tus favoritas.",
        "De las que más pones.",
        "Esta ya la tenías en favoritos."
    )
    private val TOP = listOf(
        "Otra de {artist}.| Se te nota la debilidad.",
        "Con {artist} nunca te equivocas.",
        "Ya me di cuenta:| {artist} es lo tuyo.",
        "Uno de tus artistas de siempre.",
        "{artist} casi nunca falla contigo.",
        "Sabes que {artist} es de los tuyos."
    )
    private val LIB_OLD = listOf(
        "{days} días sin sonar.| Hora de rescatarla.",
        "Estaba olvidada {days} días.| Injusto,| ¿no?",
        "Hace {days} días que no sonaba.",
        "Esta llevaba {days} días guardada.",
        "Ojo,| la habías dejado quieta {days} días."
    )
    private val LIB = listOf(
        "De las que tienes guardadas.",
        "Rescatada de tu biblioteca.",
        "De tu biblioteca.",
        "Sacada de tu biblioteca."
    )
    private val LIKES = listOf(
        "La marcaste con Me gusta en YouTube Music.| Buen ojo.",
        "Una de tus Me gusta.| Te conozco más de lo que crees.",
        "Sale de tus Me gusta de YouTube Music.",
        "Una de tus Me gusta,| de YouTube Music."
    )
    private val RADIO = listOf(
        "Con {seed} en tu lista,| esta te va a encajar.",
        "Esto no lo conoces todavía.| Cerca de {seed}.",
        "^¡Descubrimiento!| Si te gusta {seed},| ahí va.",
        "Esta quizá no la conoces.| Si te gusta {seed},| te puede encajar.",
        "^¡Algo nuevo!| Si te va {seed},| prueba con esta.",
        "Una para descubrir,| cerca de {seed}."
    )
    private val POPULAR = listOf(
        "Está sonando por todas partes.| No podía faltar.",
        "Mejor saber qué se escucha por ahí:| esta es de las grandes.",
        "Algo que está sonando mucho ahora.",
        "De lo más popular del momento.",
        "Una de las que suenan por ahí."
    )
    private val FIRST_TIME = listOf(
        "Primera vez que suena aquí.| Veamos qué tal.",
        "Nunca la habías puesto.| Hoy se estrena.",
        "Esta es la primera vez que suena por aquí.",
        "No la habías puesto antes."
    )
    private val STAT = listOf(
        "{today} canciones ya hoy.| Tú no descansas,| ¿eh?",
        "Ya van {today}.| Me caes bien.",
        "Llevas {today} canciones hoy.",
        "Ya van {today} canciones hoy,| vamos bien."
    )
    private val CLOSE = listOf(
        "^¡Disfrútala!",
        "Sin prisa,| que esta merece atención.",
        "Y ahora,| a escuchar.",
        "_Que suene.",
        "Vamos allá.",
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
        "Eso fue {prevTitle}.| Dime que no estuvo buena.",
        "Terminó {prevTitle}.|| Difícil de superar.| Pero lo intentamos.",
        "{prevArtist},| siempre un acierto.",
        "Eso fue {prevTitle}, de {prevArtist}.",
        "Acabas de oír {prevTitle}.",
        "Y así sonaba {prevArtist}.|",
        "Bien,| {prevTitle}."
    )
    private val BRIDGE = listOf(
        "Cambio de aires:| de {prevArtist} a {artist}.",
        "Dejamos a {prevArtist}| y damos un giro con {artist}.",
        "De {prevArtist} pasamos a {artist}.",
        "Dejamos a {prevArtist}| y nos vamos con {artist}."
    )

    private val BOLD = listOf(
        "Te lo advierto:| esta se pega.",
        "^¡Agárrate!",
        "Si esta no te mueve,| revisa que tengas pulso.",
        "No me mires así,| tú pediste un DJ.",
        "Confía en mí:| no he fallado...| mucho.",
        "Esto lo puse yo,| y estoy muy orgulloso.",
        "Sube el volumen,| que los vecinos también merecen buena música.",
        "_Cierra los ojos un segundo.|| Ahora ábrelos.",
        "Prometo que esta vale la pena.",
        "Apuesto a que la tarareas en dos minutos.",
        "Pausa dramática.|| Ya.",
        "Dicen que el buen gusto no se compra.| Yo lo traigo de fábrica.",
        "Sin presión,| pero esta tiene que gustarte."
    )
    private val G_ROCK = listOf(
        "Guitarras,| batería y actitud.",
        "^¡Rock del bueno!",
        "Para sacudir la cabeza...| con cuidado."
    )
    private val G_URBAN = listOf(
        "Ritmo urbano:| aquí manda el bajo.",
        "Del tipo que no te deja quieto.",
        "^¡Que se mueva todo!"
    )
    private val G_TROPICAL = listOf(
        "Esto se baila,| no se discute.",
        "^¡Ritmo tropical!| Los pies ya lo saben."
    )
    private val G_ELECTRONIC = listOf(
        "Electrónica:| sube el volumen y el bajo hace el resto.",
        "Beats limpios y bien puestos."
    )
    private val G_POP = listOf(
        "Pop de manual:| se pega al primer estribillo.",
        "Un estribillo de esos que no sueltan."
    )
    private val G_JAZZ = listOf(
        "_Jazz y blues:| aquí se escucha con calma.",
        "_Toca disfrutar cada nota."
    )
    private val G_CLASSIC = listOf(
        "_Instrumental:| déjate llevar.",
        "_Música sin letra:| toca imaginar."
    )
    private val G_BALLAD = listOf(
        "_Una balada:| prepara el corazón.",
        "_De las que se cantan bajito."
    )
    private val G_ANY = listOf(
        "Va de {genre}.",
        "{genre},| que no falte."
    )
    private val YEAR_OLD = listOf(
        "Es del {year}.| Y sigue sonando fresca.",
        "{age} años y todavía se escucha así de bien.",
        "Del {year}.| Qué época."
    )
    private val YEAR_NEW = listOf(
        "Salió hace nada,| todavía huele a nueva.",
        "Bien reciente,| del {year}."
    )
    private val LONG = listOf(
        "Dura casi {mins} minutos.| Acomódate.",
        "{mins} minutos de canción.| De las que se disfrutan completas."
    )
    private val SHORT = listOf(
        "Corta y directa:| no pierde el tiempo.",
        "Menos de tres minutos.| Va al grano."
    )
    private val T_LOVE = listOf(
        "Ya el título lo dice:| esto va de amor.",
        "Una de corazón,| a ver cómo te encuentra."
    )
    private val T_DANCE = listOf(
        "El título lo dice:| a bailar.",
        "Con ese título,| no hay excusa para quedarse sentado."
    )
    private val T_NIGHT = listOf(
        "Canción de noche,| de las que piden volumen bajo y luces apagadas."
    )
    private val T_SUN = listOf(
        "Suena a verano,| incluso en diciembre."
    )
    private val T_RAIN = listOf(
        "_Con título de lluvia,| ya sabes cómo va."
    )
    private val T_REMIX = listOf(
        "Ojo,| esta es una versión remix."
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

    /** Something about the song itself, from what is known of it (genre, year, length, words of the title). */
    private fun songRemark(c: Ctx, rnd: Random, vars: Map<String, String>): String? {
        val cats = ArrayList<Pair<String, List<String>>>()
        val g = c.genre.lowercase()
        fun has(vararg ks: String) = ks.any { g.contains(it) }
        when {
            g.isBlank() -> {}
            has("rock", "metal", "punk", "grunge") -> cats.add("GR" to G_ROCK)
            has("reggaet", "urban", "hip", "rap", "trap", "dembow") -> cats.add("GU" to G_URBAN)
            has("salsa", "cumbia", "merengue", "bachata", "vallenato", "tropical", "latin") -> cats.add("GT" to G_TROPICAL)
            has("electr", "house", "techno", "dance", "edm", "trance") -> cats.add("GE" to G_ELECTRONIC)
            has("pop") -> cats.add("GP" to G_POP)
            has("jazz", "blues", "soul") -> cats.add("GJ" to G_JAZZ)
            has("clasic", "classic", "instrumental", "ambient") -> cats.add("GC" to G_CLASSIC)
            has("balad", "bolero") -> cats.add("GB" to G_BALLAD)
            else -> cats.add("GA" to G_ANY)
        }
        if (c.year in 1900..2100) {
            val age = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - c.year
            if (age >= 15) cats.add("YO" to YEAR_OLD) else if (age <= 1) cats.add("YN" to YEAR_NEW)
        }
        if (c.durMs > 300000L) cats.add("DL" to LONG) else if (c.durMs in 1..150000L) cats.add("DS" to SHORT)
        val t = c.title.lowercase()
        fun word(vararg ks: String) = ks.any { t.contains(it) }
        when {
            word("love", "amor", "corazon", "corazón", "heart") -> cats.add("TL" to T_LOVE)
            word("dance", "baila", "fiesta", "party") -> cats.add("TD" to T_DANCE)
            word("night", "noche") -> cats.add("TN" to T_NIGHT)
            word("sun", "sol ", "summer", "verano") -> cats.add("TS" to T_SUN)
            word("rain", "lluvia") -> cats.add("TR" to T_RAIN)
            word("remix") -> cats.add("TX" to T_REMIX)
        }
        if (cats.isEmpty()) return null
        val pickCat = cats[rnd.nextInt(cats.size)]
        return pick(pickCat.first, pickCat.second, rnd, vars)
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
                "genre" to c.genre,
                "year" to c.year.toString(),
                "age" to (if (c.year > 0) java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - c.year else 0).toString(),
                "mins" to ((c.durMs + 30000L) / 60000L).toString(),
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
        if (rnd.nextDouble() < 0.85 || (parts.isEmpty() && remark == null)) parts.add(pick("O", OPEN, rnd, vars))
        if (remark != null && (discovery || rnd.nextDouble() < 0.85)) parts.add(remark)
        // A little about the song itself, and now and then a bold line.
        val fact = songRemark(c, rnd, vars)
        if (fact != null && rnd.nextDouble() < 0.6) parts.add(fact)
        if (rnd.nextDouble() < 0.22) parts.add(pick("BD", BOLD, rnd, vars))
        if (c.today >= 5 && rnd.nextDouble() < 0.15) parts.add(pick("S", STAT, rnd, vars))
        if (rnd.nextDouble() < 0.25) parts.add(pick("C", CLOSE, rnd, vars))
        if (c.index == c.total - 1) parts.add(pick("OU", OUTRO, rnd, vars))
        return if (parts.isEmpty()) pick("O", OPEN, rnd, vars) else parts.joinToString(" ")
    }
}
