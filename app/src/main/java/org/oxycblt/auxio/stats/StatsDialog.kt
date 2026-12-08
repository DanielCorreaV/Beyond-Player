package org.oxycblt.auxio.stats

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread
import org.oxycblt.auxio.music.MusicViewModel

/**
 * Settings > Estadísticas. On top: the year with arrows, "Mes | Año completo", and the twelve months as
 * chips (the ones with nothing listened to are faded). Below: big numbers, the tops and the charts.
 */
object StatsDialog {
    private val WEEK = listOf("D", "L", "M", "X", "J", "V", "S")

    fun monthLabel(year: Int, month: Int): String =
        if (month == 0) "Año $year"
        else
            java.time.Month.of(month)
                .getDisplayName(TextStyle.FULL, Locale.getDefault())
                .replaceFirstChar { it.uppercase() } + " $year"

    private fun shortMonth(month: Int): String =
        java.time.Month.of(month)
            .getDisplayName(TextStyle.SHORT, Locale.getDefault())
            .trimEnd('.')
            .replaceFirstChar { it.uppercase() }

    fun show(activity: FragmentActivity) {
        org.oxycblt.auxio.settings.FullPage.show(activity, "Estadísticas") { view(it) }
    }

    /** The statistics as a view (the page's content). */
    fun view(activity: FragmentActivity): View {
        val context = activity
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val music = ViewModelProvider(activity)[MusicViewModel::class.java]
        val now = Calendar.getInstance()
        val pending = ListenLog.pendingMonth(context)
        var year = pending?.first ?: now.get(Calendar.YEAR)
        var month = pending?.second ?: (now.get(Calendar.MONTH) + 1)
        var wholeYear = false
        var all: List<ListenLog.Play> = emptyList()
        var have: Set<Int> = emptySet()
        val attr = context.resources.getIdentifier("colorPrimary", "attr", context.packageName)
        val color =
            if (attr != 0) {
                com.google.android.material.color.MaterialColors.getColor(
                    context,
                    attr,
                    android.graphics.Color.GRAY,
                )
            } else {
                android.graphics.Color.GRAY
            }
        val title = com.google.android.material.R.style.TextAppearance_Material3_TitleSmall
        val body = com.google.android.material.R.style.TextAppearance_Material3_BodyMedium
        val small = com.google.android.material.R.style.TextAppearance_Material3_BodySmall
        val big = com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall
        val huge = com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium

        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
            }
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val yearLabel =
            TextView(context).apply {
                setTextAppearance(big)
                gravity = Gravity.CENTER
            }
        val heading =
            TextView(context).apply {
                setTextAppearance(huge)
                typeface = Typeface.DEFAULT_BOLD
            }
        val chips = ArrayList<Chip>()

        fun label(t: String, style: Int, alpha: Float = 1f, top: Int = 0): TextView =
            TextView(context).apply {
                setTextAppearance(style)
                text = t
                this.alpha = alpha
                layoutParams =
                    LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        )
                        .apply { topMargin = dp(top) }
            }

        fun section(t: String) = content.addView(label(t, title, 1f, 22))

        fun tile(number: String, caption: String): View =
            MaterialCardView(context).apply {
                cardElevation = 0f
                strokeWidth = dp(1)
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(8), dp(14), dp(8), dp(14))
                        addView(
                            TextView(context).apply {
                                setTextAppearance(big)
                                typeface = Typeface.DEFAULT_BOLD
                                text = number
                                gravity = Gravity.CENTER
                            }
                        )
                        addView(
                            TextView(context).apply {
                                setTextAppearance(small)
                                text = caption
                                alpha = 0.7f
                                gravity = Gravity.CENTER
                            }
                        )
                    }
                )
            }

        fun fact(name: String, value: String) {
            content.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(6), 0, dp(6))
                    addView(
                        TextView(context).apply {
                            setTextAppearance(body)
                            text = name
                            alpha = 0.8f
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(
                        TextView(context).apply {
                            setTextAppearance(body)
                            typeface = Typeface.DEFAULT_BOLD
                            text = value
                        }
                    )
                }
            )
        }

        fun ranked(position: Int, first: String, second: String?, count: Int) {
            content.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                    addView(
                        TextView(context).apply {
                            setTextAppearance(title)
                            text = position.toString()
                            gravity = Gravity.CENTER
                            setTextColor(color)
                        },
                        LinearLayout.LayoutParams(dp(30), LinearLayout.LayoutParams.WRAP_CONTENT),
                    )
                    addView(
                        LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(
                                TextView(context).apply {
                                    setTextAppearance(body)
                                    text = first
                                    maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                }
                            )
                            if (!second.isNullOrBlank()) {
                                addView(
                                    TextView(context).apply {
                                        setTextAppearance(small)
                                        text = second
                                        alpha = 0.7f
                                        maxLines = 1
                                        ellipsize = android.text.TextUtils.TruncateAt.END
                                    }
                                )
                            }
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(
                        TextView(context).apply {
                            setTextAppearance(small)
                            text = if (count == 1) "1 vez" else "$count veces"
                            alpha = 0.7f
                        }
                    )
                }
            )
        }

        fun bars(values: IntArray, labels: List<String>?) {
            val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
            val row =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM
                }
            for (v in values) {
                row.addView(
                    View(context).apply { setBackgroundColor(color) },
                    LinearLayout.LayoutParams(0, ((2 + 62f * v / max) * d).toInt(), 1f).apply {
                        marginStart = dp(1)
                        marginEnd = dp(1)
                    },
                )
            }
            content.addView(
                row,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(68))
                    .apply { topMargin = dp(10) },
            )
            if (labels != null) {
                val names = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                for (l in labels) {
                    names.addView(
                        TextView(context).apply {
                            text = l
                            gravity = Gravity.CENTER
                            alpha = 0.7f
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                }
                content.addView(names)
            }
        }

        fun render(r: Stats.Report, before: Stats.Report?) {
            content.removeAllViews()
            val name = monthLabel(year, if (wholeYear) 0 else month)
            if (r.plays == 0) {
                content.addView(
                    label(
                        "Aquí todavía no hay escuchas. Cuentan las canciones que oyes más de 30 segundos, locales o de internet.",
                        body,
                        0.8f,
                        24,
                    )
                )
                return
            }
            val tiles = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val hours = r.minutes / 60
            val time = if (hours > 0) "$hours h" else "${r.minutes} min"
            for ((n, c) in listOf(r.plays.toString() to "canciones", time to "escuchadas", r.days.toString() to "días con música")) {
                tiles.addView(
                    tile(n, c),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        marginStart = dp(4)
                        marginEnd = dp(4)
                    },
                )
            }
            content.addView(
                tiles,
                LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                    .apply { topMargin = dp(8) },
            )
            content.addView(label("", small, 1f, 8))
            fact("Canciones distintas", r.unique.toString())
            fact("Racha más larga", if (r.streak == 1) "1 día" else "${r.streak} días seguidos")
            fact("Desde internet", "${r.cloudPct}%")
            fact("Desde tus archivos", "${100 - r.cloudPct}%")
            if (r.newSongs >= 0) fact("Canciones nuevas para ti", r.newSongs.toString())
            r.bestDay?.let { fact("Tu día más intenso", "${it.first} · ${it.second} canciones") }

            if (before != null && before.plays > 0) {
                val then = monthLabel(year - 1, if (wholeYear) 0 else month)
                fun change(now: Long, old: Long): String {
                    if (old <= 0L) return "—"
                    val p = ((now - old) * 100 / old).toInt()
                    return (if (p >= 0) "+" else "") + p + "%"
                }
                section("Comparado con " + then)
                fact("Canciones escuchadas", "${r.plays} (antes ${before.plays}, ${change(r.plays.toLong(), before.plays.toLong())})")
                fact("Tiempo escuchado", change(r.minutes, before.minutes))
                before.songs.firstOrNull()?.let { fact("Lo que más sonaba entonces", it.title) }
            }
            section("Lo más escuchado")
            r.songs.take(10).forEachIndexed { i, s -> ranked(i + 1, s.title, s.artist, s.count) }
            content.addView(
                MaterialButton(context).apply {
                    text = "Guardar como lista"
                    setOnClickListener {
                        val songs = music.statsSongs(r.songs.map { Triple(it.key, it.title, it.artist) })
                        if (songs.isEmpty()) {
                            Toast.makeText(context, "No encontré esas canciones en tu biblioteca", Toast.LENGTH_SHORT).show()
                        } else {
                            val listName = if (wholeYear) "Lo mejor de $year" else "Lo más escuchado · $name"
                            music.createPlaylist(listName, songs)
                            Toast.makeText(context, "Lista guardada: $listName", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                    .apply { topMargin = dp(10) },
            )
            if (r.artists.isNotEmpty()) {
                section("Artistas")
                r.artists.take(5).forEachIndexed { i, a -> ranked(i + 1, a.first, null, a.second) }
            }
            if (r.albums.isNotEmpty()) {
                section("Álbumes")
                r.albums.take(5).forEachIndexed { i, a -> ranked(i + 1, a.first, null, a.second) }
            }
            if (r.genres.isNotEmpty()) {
                section("Géneros")
                r.genres.take(5).forEachIndexed { i, a -> ranked(i + 1, a.first, null, a.second) }
            }
            section("A qué horas escuchas")
            bars(r.byHour, null)
            content.addView(label("0 h  ·  6 h  ·  12 h  ·  18 h  ·  23 h", small, 0.7f, 2))
            section("Qué días de la semana")
            bars(r.byWeekday, WEEK)
        }

        fun refresh() {
            yearLabel.text = year.toString()
            heading.text = monthLabel(year, if (wholeYear) 0 else month)
            chips.forEachIndexed { i, chip ->
                chip.isChecked = !wholeYear && month == i + 1
                chip.alpha = if (all.isEmpty() || have.contains(year * 100 + i + 1) || month == i + 1) 1f else 0.4f
            }
            content.removeAllViews()
            content.addView(label("Calculando…", body, 0.7f, 16))
            val y = year
            val m = if (wholeYear) 0 else month
            val snapshot = all
            thread(name = "stats") {
                val report = Stats.build(snapshot, y, m)
                val before = Stats.build(snapshot, y - 1, m)
                content.post {
                    // Another period was chosen meanwhile: that one draws itself.
                    if (y == year && m == (if (wholeYear) 0 else month)) render(report, before)
                }
            }
            if (!wholeYear) ListenLog.markSeen(context, year, month)
        }

        // Year: arrows around it.
        val yearRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        yearRow.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    text = "‹"
                    setOnClickListener {
                        year--
                        refresh()
                    }
                }
        )
        yearRow.addView(yearLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        yearRow.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    text = "›"
                    setOnClickListener {
                        year++
                        refresh()
                    }
                }
        )
        root.addView(yearRow)

        // Month | whole year.
        val modeGroup =
            MaterialButtonToggleGroup(context).apply {
                isSingleSelection = true
                isSelectionRequired = true
            }
        val monthButton =
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    id = View.generateViewId()
                    text = "Por mes"
                }
        val yearButton =
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    id = View.generateViewId()
                    text = "Año completo"
                }
        modeGroup.addView(monthButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        modeGroup.addView(yearButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        modeGroup.check(monthButton.id)
        root.addView(
            modeGroup,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = dp(8) },
        )

        // The twelve months.
        val monthRow = ChipGroup(context).apply { isSingleLine = true; isSingleSelection = true }
        for (m in 1..12) {
            monthRow.addView(
                Chip(context).apply {
                    text = shortMonth(m)
                    isCheckable = true
                    chips.add(this)
                    setOnClickListener {
                        month = m
                        wholeYear = false
                        modeGroup.check(monthButton.id)
                        refresh()
                    }
                }
            )
        }
        val monthScroll =
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(monthRow)
            }
        root.addView(
            monthScroll,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = dp(8) },
        )
        // A hint that the months slide sideways (until they are slid once), and a small peek when the page opens.
        var slid = false
        var peeking = true
        val slideHint =
            TextView(context).apply {
                text = "Desliza para ver los demás meses  ›"
                textSize = 12f
                alpha = 0.65f
                gravity = android.view.Gravity.END
                visibility = View.GONE
            }
        root.addView(
            slideHint,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = dp(2) },
        )
        monthScroll.setOnScrollChangeListener { _, x, _, _, _ ->
            if (!peeking && x > dp(6)) {
                slid = true
                slideHint.visibility = View.GONE
            }
        }
        monthScroll.post {
            if (monthRow.width > monthScroll.width && !wholeYear) {
                slideHint.visibility = View.VISIBLE
                monthScroll.smoothScrollBy(dp(70), 0)
                monthScroll.postDelayed({ monthScroll.smoothScrollBy(-dp(70), 0) }, 650)
            }
            monthScroll.postDelayed({ peeking = false }, 1500)
        }
        modeGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val whole = id == yearButton.id
            if (whole != wholeYear) {
                wholeYear = whole
                monthScroll.visibility = if (whole) View.GONE else View.VISIBLE
                slideHint.visibility = if (whole || slid) View.GONE else View.VISIBLE
                refresh()
            }
        }

        root.addView(
            heading,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = dp(18) },
        )
        root.addView(content)
        root.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    text = "Borrar estadísticas"
                    setOnClickListener {
                        MaterialAlertDialogBuilder(context)
                            .setTitle("¿Borrar todas las estadísticas?")
                            .setMessage("Se borra lo que se ha anotado de tus escuchas. Tu música y tus listas no cambian.")
                            .setPositiveButton("Borrar") { _, _ ->
                                ListenLog.clear(context)
                                all = emptyList()
                                have = emptySet()
                                refresh()
                            }
                            .setNegativeButton("Cancelar", null)
                            .show()
                    }
                },
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                .apply { topMargin = dp(28) },
        )

        val page = ScrollView(context).apply { addView(root) }
        refresh()
        // Which months have something: loaded once, then the months without it fade.
        thread(name = "stats-load") {
            val loaded = ListenLog.loadAll(context)
            val cal = Calendar.getInstance()
            val months = HashSet<Int>()
            for (p in loaded) {
                cal.timeInMillis = p.t
                months.add(cal.get(Calendar.YEAR) * 100 + cal.get(Calendar.MONTH) + 1)
            }
            content.post {
                all = loaded
                have = months
                refresh()
            }
        }
        return page
    }
}
