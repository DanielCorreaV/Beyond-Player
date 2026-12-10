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
        /** "open" (start of a mix; closes the last one), "mid" (opinion + next song) or "quip" (short). */
        val role: String = "mid",
        /** Number of the mix, from 1. */
        val mix: Int = 1,
        val themeKind: String = "",
        val themeLabel: String = "",
        val prevThemeLabel: String = "",
        /** The theme goes on from the previous mix. */
        val similar: Boolean = false,
        /** Where the music comes from: 0 mixed, 1 only the phone, 2 only the internet. */
        val source: Int = 0,
        /** There is no connection right now. */
        val offline: Boolean = false,
        /** Songs skipped one after another (for the "react" comment). */
        val skips: Int = 0,
    )


    private val ASK_NOW = listOf(
        "^¡Marchando!| {title},| de {artist}.",
        "A tus órdenes.| Dejo lo que traía| y voy con {title}.",
        "Entendido.| {artist}| va ya mismo.",
        "~Buen pedido.| {title}.",
        "Cambio de planes,| tú mandas.| {title},| de {artist}.",
    )

    private val ASK_NEXT = listOf(
        "Anotado.| Terminó la anterior,| ahora sí:| {title},| de {artist}.",
        "~Lo pediste| y aquí está.| {title}.",
        "Pedido recibido.| Ahora suena {artist}.",
        "^¡Ahora tu canción!| {title}.",
    )

    private val ASK_ADJUST = listOf(
        "Y lo que sigue lo armo alrededor de esto.",
        "El mix ahora va de {theme}.",
        "Ajusto lo que viene a ese ambiente.",
        "A partir de aquí, el mix gira hacia ahí.",
    )

    private val OPEN = listOf(
        "Y ahora...| prepárate:| {title}.",
        "¡Mira lo que viene!| {title},| de {artist}.",
        "Ahora sí,| agárrate.| {artist}.",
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
        "Jajá,| no me mires así.",
        "Ojo,| que esta la elegí con el corazón.",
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

    private val SELF = listOf(
        "^¡Muy buenas! Soy Beyond,| tu DJ de bolsillo.",
        "Hola,| aquí Beyond.| Hoy el micrófono es mío.",
        "Soy Beyond,| tu DJ.|| No cobro,| no duermo| y no me canso de poner música.",
        "^¡Arrancamos!| Al mando de los platos,| yo:| Beyond.|| O sea,| tu teléfono con ínfulas.",
        "Beyond al habla.| Siéntate,| que vamos a viajar sin salir de casa."
    )
    private val THEME_PRESENT = listOf(
        "Esta tanda va de {theme}.",
        "Hoy toca {theme}.",
        "Para empezar,| {theme}.| Y no es casualidad.",
        "^¡Tema de la tanda:| {theme}!",
        "El plan:| {n} canciones| con {theme} de protagonista.",
        "Voy con {theme},| y me juego el puesto."
    )
    private val FL_SEED = listOf(
        "{theme}:| mismo universo,| otras voces.",
        "Tú pones el rumbo,| yo conozco los atajos.",
        "Si el artista te gusta,| te van a encantar sus vecinos."
    )
    
    private val FL_LIKES = listOf(
        "Todo sale de lo que marcaste con Me gusta.|| Tú pusiste el tema,| yo hago la fiesta.",
        "Tus Me gusta mandan:| yo solo les doy orden."
    )
    private val FL_FAV = listOf(
        "Son las que más pones.| Hoy no hay riesgos...| casi.",
        "Tus clásicos de siempre,| con mi toque."
    )
    private val FL_POPULAR = listOf(
        "Lo que está sonando por ahí.| No queremos quedarnos atrás.",
        "Para estar al día,| sin salir de aquí."
    )
    private val FL_MIXED = listOf(
        "Un poco de todo,| como en las buenas fiestas.",
        "Sin etiquetas:| un poco de lo tuyo y un poco de sorpresa."
    )
    private val COMPOSITION = listOf(
        "{n} canciones:| {f} de lo tuyo| y {d} para descubrir.",
        "De las {n},| {d} son nuevas para ti.| Las demás,| viejas conocidas."
    )
    private val CLOSE_THEME = listOf(
        "Qué bonito rato.| Gracias por escuchar.",
        "Uf,| qué tanda.| Me quedo con ganas de más.",
        "Y así cerramos {prevTheme}.",
        "Se acabó la tanda de {prevTheme}.",
        "Eso fue {prevTheme}.| Buen rato,| ¿no?",
        "Hasta aquí {prevTheme}.",
        "Fin de la tanda de {prevTheme}."
    )
    private val OPINION_THEME = listOf(
        "Jajá,| qué rico quedó eso.",
        "Me gustó cómo quedó.",
        "Yo la volvería a poner.",
        "Confieso que me emocioné un poco.",
        "Para mí,| de lo mejor del día.",
        "Se nota que tienes buen gusto,| eh."
    )
    private val SIMILAR = listOf(
        "Mmm,| es que no me canso.| Seguimos con {theme}.",
        "Como me gustó el rumbo,| seguimos con {theme}.",
        "No cambio de tema:| más de {theme},| pero con sorpresas.",
        "Sigo en la misma onda:| {theme},| con un giro.",
        "Esto sigue por el mismo camino:| {theme},| un poquito más lejos."
    )
    private val OPINION_SIMILAR = listOf(
        "Cuando algo funciona,| no se toca.| Solo se afina.",
        "Misma línea,| otro nivel.",
        "Es que contigo da gusto trabajar."
    )
    private val DIFFERENT = listOf(
        "¡Ay,| qué ganas tenía de cambiar!",
        "Pero toca cambiar:| ahora,| {theme}.",
        "Hora de girar el volante:| nos vamos con {theme}.",
        "Cambio de aires:| de {prevTheme} pasamos a {theme}.",
        "^¡Plot twist!| Ahora,| {theme}."
    )
    private val OPINION_DIFFERENT = listOf(
        "Lo sé,| el giro es grande.| Confía en mí.",
        "Para que no te aburras.",
        "Una de cal y otra de arena.",
        "Si no te convence,| sáltala sin culpa."
    )
    private val SONG_OPINION = listOf(
        "¡Ay,| {prevTitle}!| Se me eriza la piel.",
        "Mmm...| {prevTitle}.| Esa me llega,| no te voy a mentir.",
        "Jajá,| ¿escuchaste eso?| {prevArtist} no perdona.",
        "Uf,| qué temazo.| {prevTitle}.",
        "Se me puso la piel de gallina con {prevTitle}.",
        "Esa de {prevArtist}...| ay,| me desarma.",
        "Qué canción,| {prevTitle}.| De esas que no pasan de moda.",
        "{prevArtist} siempre cumple.",
        "Esa,| {prevTitle},| me puso de buen humor.",
        "Confieso que {prevTitle} es de mis favoritas.",
        "Ahí estuvo {prevArtist},| sin fallar.",
        "Eso fue {prevTitle}.| No sé tú,| pero a mí se me quedó sonando.",
        "Uf,| {prevTitle}.|| Qué manera de sonar.",
        "_Esa,| {prevTitle},| pide un segundo de silencio.|| Ya.",
        "{prevTitle}.| La recomiendo hasta a mis enemigos.",
        "Si {prevTitle} no te gustó,| algo en tu vida necesita revisión."
    )
    private val QUIP = listOf(
        "Sin tanto cuento:| {title}.",
        "Rápido,| que viene {title}.",
        "^¡{artist}!| Sin más.",
        "Un segundo,| que esto es bueno:| {title}."
    )

    // ---- lines that depend on where the music comes from: phone, offline, cloud (internet) or mixed ----
    private val SRC_OPEN = mapOf(
        "phone" to listOf(
            "Hoy,| solo lo tuyo:| música de tu teléfono.| Cero nube,| cero rodeos.",
            "^¡Biblioteca propia,| sin intermediarios!| Todo sale de tu bolsillo.",
            "Nada de internet por hoy:| solo lo que tú elegiste guardar.|| Buen criterio,| por cierto.",
            "Tu teléfono tiene más tesoros de los que crees.| Vamos a desenterrarlos.",
            "~Música de casa,| de la que no depende de ninguna señal."
        ),
        "offline" to listOf(
            "Sin señal,| sin problema.| La música ya está aquí,| en tu teléfono.",
            "^¡Sin internet y con música!| Así me gusta.",
            "Estamos sin conexión,| pero eso no me detiene.| Tengo todo guardado aquí dentro.",
            "~El internet se fue de paseo,| y nosotros nos quedamos con lo tuyo.",
            "Modo local:| lo que hay en tu teléfono,|| y ya es bastante."
        ),
        "cloud" to listOf(
            "Hoy todo viene de la nube.| Directo de internet,| sin tocar tu almacenamiento.",
            "^¡Nube total!| Cero espacio ocupado,| todo el repertorio del mundo.",
            "~Esta tanda es pura nube:| tus Me gusta| y algunas sorpresas.",
            "Dejo a tu teléfono descansar| y me voy a pescar a internet.",
            "Abro el catálogo del mundo entero.|| Agárrate."
        ),
        "mixed" to listOf(
            "Un poco de tu teléfono,| un poco de la nube.|| Lo mejor de los dos mundos.",
            "Mezcla de la casa:| lo que guardas,| y lo que aún no conoces.",
            "Tus canciones de siempre,| y otras que vienen de muy lejos.",
            "^¡Mitad tuyo,| mitad descubrimiento!",
            "~Lo que ya tienes,| y lo que todavía no sabías que querías."
        ),
    )
    private val SRC_NEXT = mapOf(
        "phone" to listOf(
            "Seguimos con lo tuyo:| tu biblioteca todavía guarda sorpresas.",
            "Y el teléfono sigue soltando joyas.",
            "Otra tanda de tu propia colección.",
            "~Cuánta música buena escondes ahí dentro."
        ),
        "offline" to listOf(
            "Sin señal todavía,| pero con música de sobra.",
            "El internet no vuelve,| ni falta que hace.",
            "Seguimos en modo local,| y sin quejas."
        ),
        "cloud" to listOf(
            "Otra tanda directo desde la nube.",
            "Sigo pescando en internet,| que hay mucho por descubrir.",
            "La nube no se acaba,| y yo tampoco."
        ),
        "mixed" to listOf(
            "Otra mezcla de tu teléfono y de la nube.",
            "Vuelvo a revolver lo tuyo con lo nuevo.",
            "Un poquito de aquí,| un poquito de allá."
        ),
    )
    private val SRC_MID = mapOf(
        "phone" to listOf(
            "Esta la tenías guardada.| Qué bien que la rescatamos.",
            "De tu propia colección,| sin pedirle nada a nadie.",
            "Directito de tu teléfono.",
            "~Otra de las tuyas,| de las que ya viven aquí."
        ),
        "offline" to listOf(
            "Y sin gastar ni un dato:| así suena {title}.",
            "Sin conexión,| pero con calidad.",
            "Esto suena sin internet,| y suena bien."
        ),
        "cloud" to listOf(
            "Esta viene de la nube,| sin ocupar espacio.",
            "Directa de internet,| recién traída.",
            "No la tienes guardada,| pero para eso estoy yo.",
            "~De la nube a tus oídos,| sin escalas."
        ),
        "mixed_phone" to listOf(
            "Esta es de tu colección,| de las de casa.",
            "De tu teléfono,| la de siempre."
        ),
        "mixed_cloud" to listOf(
            "Y esta viene de internet:| una visita de afuera.",
            "De la nube,| para variar un poco.",
            "Esta no la tienes guardada,| pero te va a caer bien."
        ),
    )
    private val SRC_QUIP = mapOf(
        "phone" to listOf("De tu teléfono,| así de simple.", "Sin nube,| sin drama."),
        "offline" to listOf("Sin conexión| y sin problema.", "Local,| y sin señal."),
        "cloud" to listOf("Directo de la nube.", "Internet puro."),
        "mixed" to listOf("Del teléfono a la nube| y de vuelta.", "Un poco de aquí,| un poco de allá."),
    )

    // ---- the DJ reacts when you skip songs one after another ----
    private val REACT2 = listOf(
        "Mmm,| esa no te convenció.| Tranquilo,| tengo más.",
        "^¡Siguiente!| Veo que hoy no perdonas.",
        "Entendido:| no era esa.|| A ver con esta.",
        "~Sin dramas,| la cambio.| Y ahora,"
    )
    private val REACT3 = listOf(
        "Tres seguidas.|| Estás buscando algo en concreto,| ¿verdad?",
        "^¡Wow,| qué exigente!| Dame una oportunidad más.",
        "Vale,| vale.| Voy a afinar el oído.| A ver esta."
    )
    private val REACT4 = listOf(
        "Cuatro cambios.|| Me estás probando,| y me gusta el reto.",
        "A este paso no me dejas ni terminar la frase.| Va esta.",
        "^¡Ok!| Me rindo:| elige tú,| yo pongo lo que sea."
    )

    private fun srcKey(c: Ctx) =
        if (c.offline) "offline"
        else when (c.source) {
            1 -> "phone"
            2 -> "cloud"
            else -> "mixed"
        }

    private fun isPhoneSong(why: String) = why == "lib" || why == "fav" || why == "top"

    private val recent = ArrayDeque<String>()
    private var lastGreetBucket = ""

    private fun pick(key: String, list: List<String>, rnd: Random, vars: Map<String, String>, mood: String = ""): String {
        val candidates = list.indices.filter { (key + it) !in recent }.ifEmpty { list.indices.toList() }
        val i = candidates[rnd.nextInt(candidates.size)]
        recent.addLast(key + i)
        while (recent.size > 14) recent.removeFirst()
        var text = list[i]
        for ((k, v) in vars) text = text.replace("{" + k + "}", v)
        // The mood of the phrase (~ warm, * playful), unless it already has its own (^ energetic, _ calm).
        return if (mood.isNotEmpty() && !text.startsWith("^") && !text.startsWith("_")) mood + text else text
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
        return pick(pickCat.first, pickCat.second, rnd, vars, "*")
    }

    /** Text without what is in brackets (credits, versions, "cv: ..."). */
    private fun stripBrackets(s: String): String {
        val sb = StringBuilder()
        var depth = 0
        for (ch in s) {
            if (ch == '(' || ch == '（' || ch == '[' || ch == '【') depth++
            else if (ch == ')' || ch == '）' || ch == ']' || ch == '】') {
                if (depth > 0) depth--
            } else if (depth == 0) sb.append(ch)
        }
        return sb.toString().replace("  ", " ").trim()
    }

    /** How much of the letters are of the alphabets a Spanish voice can read (Latin). */
    private fun latinShare(s: String): Float {
        val letters = s.filter { it.isLetter() }
        if (letters.isEmpty()) return 0f
        return letters.count { it.code < 0x250 }.toFloat() / letters.length
    }

    /** A title the voice can say: no credits, the readable half of "X - Y" titles, or [fallback] if it is not readable. */
    fun speakable(s: String, fallback: String): String {
        var t = stripBrackets(s)
        if (t.contains(" - ")) t = t.split(" - ").maxByOrNull { latinShare(it) } ?: t
        t = t.trim()
        return if (t.isBlank() || latinShare(t) < 0.5f) fallback else t
    }

    /** An artist the voice can say: only the first of a list, no credits. */
    fun speakableArtist(s: String, fallback: String): String {
        var t = stripBrackets(s)
        for (sep in listOf(",", ";", " & ", " feat", " ft.", " x ", " con ")) {
            val i = t.indexOf(sep, ignoreCase = true)
            if (i > 0) t = t.substring(0, i)
        }
        t = t.trim()
        return if (t.isBlank() || latinShare(t) < 0.5f) fallback else t
    }

    private fun flavor(kind: String): List<String> =
        when (kind) {
            "seed" -> FL_SEED
            
            "likes" -> FL_LIKES
            "fav" -> FL_FAV
            "popular" -> FL_POPULAR
            else -> FL_MIXED
        }

    /** What to say before this song. Never empty. */
    fun compose(c: Ctx, rnd: Random, forcePrev: Boolean = false): String {
        val vars =
            mapOf(
                "title" to speakable(c.title, "esta canción"),
                "artist" to speakableArtist(c.artist, "este artista"),
                "seed" to speakableArtist(c.seed, "ese artista"),
                "today" to c.today.toString(),
                "days" to c.days.toString(),
                "n" to c.total.toString(),
                "f" to c.nFam.toString(),
                "d" to c.nDisc.toString(),
                "prevTitle" to speakable(c.prevTitle, "la anterior"),
                "prevArtist" to speakableArtist(c.prevArtist, "ese artista"),
                
                "year" to c.year.toString(),
                "age" to (if (c.year > 0) java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - c.year else 0).toString(),
                "mins" to ((c.durMs + 30000L) / 60000L).toString(),
                "theme" to c.themeLabel,
                "prevTheme" to c.prevThemeLabel,
            )
        val b = bucket(c.hour)
        val sk = srcKey(c)
        val parts = ArrayList<String>()
        when (c.role) {
            "open" -> {
                if (c.mix <= 1) {
                    // The very first: greets, introduces himself, says the theme of the mix.
                    if (rnd.nextDouble() < 0.6) {
                        parts.add(pick("G" + b, greeting(b), rnd, vars))
                        lastGreetBucket = b
                    }
                    parts.add(pick("SELF", SELF, rnd, vars, "*"))
                    if (c.themeLabel.isNotBlank()) parts.add(pick("TH", THEME_PRESENT, rnd, vars, "^"))
                    if (rnd.nextDouble() < 0.8) parts.add(pick("FL" + c.themeKind, flavor(c.themeKind), rnd, vars, "*"))
                    if (rnd.nextDouble() < 0.75) parts.add(pick("XSopen" + sk, SRC_OPEN.getValue(sk), rnd, vars, "*"))
                    if (c.cold) parts.add(pick("IC", INTRO_COLD, rnd, vars))
                    else if (rnd.nextDouble() < 0.4) parts.add(pick("CO", COMPOSITION, rnd, vars))
                } else {
                    // Closes the mix that ended and starts the next one: same theme (an opinion) or a new one.
                    if (c.prevThemeLabel.isNotBlank()) {
                        parts.add(pick("CT", CLOSE_THEME, rnd, vars, "~"))
                        if (rnd.nextDouble() < 0.7) parts.add(pick("OT", OPINION_THEME, rnd, vars, "~"))
                    }
                    if (rnd.nextDouble() < 0.45) parts.add(pick("XSnext" + sk, SRC_NEXT.getValue(sk), rnd, vars, "~"))
                    if (c.similar) {
                        parts.add(pick("SM", SIMILAR, rnd, vars, "^"))
                        if (rnd.nextDouble() < 0.5) parts.add(pick("OS", OPINION_SIMILAR, rnd, vars, "*"))
                    } else {
                        parts.add(pick("DF", DIFFERENT, rnd, vars, "^"))
                        if (rnd.nextDouble() < 0.5) parts.add(pick("OD", OPINION_DIFFERENT, rnd, vars, "*"))
                        if (rnd.nextDouble() < 0.5) parts.add(pick("FL" + c.themeKind, flavor(c.themeKind), rnd, vars, "*"))
                    }
                }
                parts.add(pick("O", OPEN, rnd, vars))
            }
            "ask_now", "ask_next" -> {
                // You asked for this song: a reaction, and the mix goes where it points.
                parts.add(if (c.role == "ask_now") pick("AN", ASK_NOW, rnd, vars, "*") else pick("AX", ASK_NEXT, rnd, vars, "~"))
                if (c.themeLabel.isNotBlank() && rnd.nextDouble() < 0.7) parts.add(pick("AJ", ASK_ADJUST, rnd, vars, "~"))
            }
            "react" -> {

                // The person skipped songs one after another: a comment about it, then the song.
                val l = if (c.skips >= 4) REACT4 else if (c.skips == 3) REACT3 else REACT2
                parts.add(pick("XSreact" + c.skips.coerceAtMost(4), l, rnd, vars, "*"))
                parts.add(pick("O", OPEN, rnd, vars))
            }
            "quip" -> {
                if (c.prevTitle.isNotBlank() && (forcePrev || rnd.nextDouble() < 0.4)) parts.add(pick("PV", PREV, rnd, vars, "~"))
                parts.add(if (rnd.nextDouble() < 0.6) pick("Q", QUIP, rnd, vars, "*") else pick("O", OPEN, rnd, vars))
                if (rnd.nextDouble() < 0.35) parts.add(pick("XSquip" + sk, SRC_QUIP.getValue(sk), rnd, vars, "*"))
                val fact = songRemark(c, rnd, vars)
                if (fact != null && rnd.nextDouble() < 0.5) parts.add(fact)
                if (rnd.nextDouble() < 0.2) parts.add(pick("BD", BOLD, rnd, vars, "*"))
            }
            else -> {
                // The middle: an opinion about the song that just ended, then the next one.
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
                    parts.add(pick("SO", SONG_OPINION, rnd, vars, "~"))
                    if (rnd.nextDouble() < 0.3 && c.prevArtist != c.artist) parts.add(pick("BR", BRIDGE, rnd, vars, "*"))
                }
                parts.add(pick("O", OPEN, rnd, vars))
                val remark: String? =
                    when (c.why) {
                        "fav" -> pick("F", FAV, rnd, vars, "~")
                        "top" -> pick("T", TOP, rnd, vars, "~")
                        "mylikes", "likes" -> pick("L", LIKES, rnd, vars, "~")
                        "radio" -> if (c.seed.isNotBlank()) pick("R", RADIO, rnd, vars, "*") else null
                        "popular" -> pick("P", POPULAR, rnd, vars)
                        "lib" ->
                            if (c.days >= 14) pick("LO", LIB_OLD, rnd, vars, "~")
                            else if (c.days == -1) pick("FT", FIRST_TIME, rnd, vars, "*")
                            else null
                        else -> null
                    }
                if (remark != null && (DjSession.isDiscovery(c.why) || rnd.nextDouble() < 0.7)) parts.add(remark)
                if (rnd.nextDouble() < 0.3) {
                    val mk = if (sk == "mixed") (if (isPhoneSong(c.why)) "mixed_phone" else "mixed_cloud") else sk
                    parts.add(pick("XSmid" + mk, SRC_MID.getValue(mk), rnd, vars, "~"))
                }
                val fact = songRemark(c, rnd, vars)
                if (fact != null && rnd.nextDouble() < 0.6) parts.add(fact)
                if (rnd.nextDouble() < 0.2) parts.add(pick("BD", BOLD, rnd, vars, "*"))
                if (c.today >= 5 && rnd.nextDouble() < 0.12) parts.add(pick("S", STAT, rnd, vars, "*"))
                if (rnd.nextDouble() < 0.2) parts.add(pick("C", CLOSE, rnd, vars, "~"))
            }
        }
        return if (parts.isEmpty()) pick("O", OPEN, rnd, vars) else parts.joinToString(" ")
    }
}
