package org.oxycblt.auxio.dj

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.ConcurrentHashMap
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.musikr.Song

/**
 * "Pedir al DJ": you ask for a song while the DJ is on the air. "De inmediato": the mix is rebuilt around that song and it plays as
 * soon as the DJ has his comment ready (the current song keeps playing until then). "Siguiente": the song waits; near the end of the
 * current one the DJ looks at everything you asked, puts it in order, plays it and builds the rest of the mix around it.
 */
object DjRequest {
    /** The activity of the menu that was just closed. */
    @Volatile var host: java.lang.ref.WeakReference<FragmentActivity>? = null

    private val main = Handler(Looper.getMainLooper())
    private val marks = ConcurrentHashMap<String, String>()
    private val pending = ArrayList<Song>()
    private var queued: List<Song> = emptyList()
    private var building = false
    private var armed = false
    private var askedAt = 0L
    private var music: MusicViewModel? = null
    private var play: PlaybackViewModel? = null
    private var appContext: Context? = null

    /** Seconds before the end of the current song when the DJ starts looking at what you asked. */
    private const val LEAD_MS = 45_000L

    /** The song [key] was asked for: "now" or "next" (null when it was not). */
    fun take(key: String): String? = marks.remove(key)

    fun has(key: String): Boolean = marks.containsKey(key)

    fun mark(key: String, kind: String) {
        marks[key] = kind
    }

    private fun toast(msg: String) {
        val c = appContext ?: return
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show()
    }

    /** The two ways to ask: two cards in a dialog, with the look of the lists of the app (orange icon square, soft card). */
    fun choose(activity: FragmentActivity, song: Song) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        var dialog: androidx.appcompat.app.AlertDialog? = null
        val ink = com.google.android.material.color.MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnSurface, 0)
        val accent = com.google.android.material.color.MaterialColors.getColor(activity, androidx.appcompat.R.attr.colorPrimary, 0)
        val onAccent = com.google.android.material.color.MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnPrimary, 0)
        val wrap = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        val match = android.view.ViewGroup.LayoutParams.MATCH_PARENT
        val column = android.widget.LinearLayout(activity)
        column.orientation = android.widget.LinearLayout.VERTICAL
        column.setPadding(dp(20), dp(24), dp(20), dp(4))

        fun label(t: String, style: Int, alpha: Float) =
            android.widget.TextView(activity).apply {
                setTextAppearance(style)
                this.text = t
                this.alpha = alpha
            }
        fun square(icon: Int, size: Int, radius: Int): android.view.View {
            val box = android.widget.FrameLayout(activity)
            box.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(radius).toFloat()
            }
            val img = android.widget.ImageView(activity)
            img.setImageResource(icon)
            img.setColorFilter(onAccent)
            box.addView(img, android.widget.FrameLayout.LayoutParams(dp(size / 2), dp(size / 2), android.view.Gravity.CENTER))
            box.layoutParams = android.widget.LinearLayout.LayoutParams(dp(size), dp(size))
            return box
        }

        // Head: the DJ, the title and the song.
        val head = android.widget.LinearLayout(activity)
        head.gravity = android.view.Gravity.CENTER_VERTICAL
        head.addView(square(org.oxycblt.auxio.R.drawable.ic_beyond_dj, 48, 24))
        val headText = android.widget.LinearLayout(activity)
        headText.orientation = android.widget.LinearLayout.VERTICAL
        headText.setPadding(dp(14), 0, 0, 0)
        headText.addView(label("Pedir al DJ", com.google.android.material.R.style.TextAppearance_Material3_TitleLarge, 1f))
        headText.addView(
            label(song.name.resolve(activity), com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, 0.7f).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        )
        head.addView(headText, android.widget.LinearLayout.LayoutParams(0, wrap, 1f))
        column.addView(head, android.widget.LinearLayout.LayoutParams(match, wrap).apply { bottomMargin = dp(18) })

        fun card(icon: Int, title: String, help: String, now: Boolean) {
            val r = android.widget.LinearLayout(activity)
            r.orientation = android.widget.LinearLayout.HORIZONTAL
            r.gravity = android.view.Gravity.CENTER_VERTICAL
            r.setPadding(dp(14), dp(14), dp(16), dp(14))
            val shape = android.graphics.drawable.GradientDrawable().apply {
                setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 22))
                cornerRadius = dp(20).toFloat()
            }
            r.background =
                android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 40)),
                    shape,
                    null,
                )
            r.isClickable = true
            r.addView(square(icon, 44, 14))
            val text = android.widget.LinearLayout(activity)
            text.orientation = android.widget.LinearLayout.VERTICAL
            text.setPadding(dp(14), 0, 0, 0)
            text.addView(label(title, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium, 1f))
            text.addView(label(help, com.google.android.material.R.style.TextAppearance_Material3_BodySmall, 0.7f))
            r.addView(text, android.widget.LinearLayout.LayoutParams(0, wrap, 1f))
            r.setOnClickListener {
                dialog?.dismiss()
                ask(activity, song, now)
            }
            column.addView(r, android.widget.LinearLayout.LayoutParams(match, wrap).apply { bottomMargin = dp(10) })
        }
        card(org.oxycblt.auxio.R.drawable.ic_skip_next_24, "Siguiente", "Suena al terminar esta canción. Puedes pedir más.", false)
        card(org.oxycblt.auxio.R.drawable.ic_play_24, "De inmediato", "El DJ cambia el mix ahora, alrededor de esta canción.", true)
        dialog = MaterialAlertDialogBuilder(activity).setView(column).setNegativeButton("Cancelar", null).show()
    }

    fun ask(activity: FragmentActivity, song: Song, now: Boolean) {
        val provider = ViewModelProvider(activity)
        val m = provider[MusicViewModel::class.java]
        val p = provider[PlaybackViewModel::class.java]
        music = m
        play = p
        appContext = activity.applicationContext
        DjVoice.log("pedido al DJ (" + (if (now) "de inmediato" else "siguiente") + "): " + song.name.resolve(activity))
        if (now) {
            toast("El DJ está revisando tu solicitud…")
            main.postDelayed({ if (building) toast("El DJ está pensando…") }, 4000L)
            building = true
            m.djRequest(p, listOf(song), true) { ok ->
                building = false
                if (!ok) toast("El DJ no pudo con ese pedido.")
            }
        } else {
            if (pending.none { it.uri == song.uri }) pending.add(song)
            askedAt = SystemClock.elapsedRealtime()
            toast("Anotada. Cuando termine esta canción, el DJ la revisa. Puedes pedir más.")
            arm()
        }
    }

    private val tick =
        object : Runnable {
            override fun run() {
                if (pending.isEmpty()) {
                    armed = false
                    return
                }
                val rem = DjVoice.currentRemaining()
                val waited = SystemClock.elapsedRealtime() - askedAt
                if (!building && ((rem in 0..LEAD_MS) || (rem < 0 && waited > 20_000L))) fire()
                main.postDelayed(this, 2000L)
            }
        }

    private fun arm() {
        if (armed) return
        armed = true
        main.postDelayed(tick, 2000L)
    }

    private fun fire() {
        val m = music ?: return
        val p = play ?: return
        // What was asked before and has not played yet goes first, then the new ones, in the order they were asked.
        val keep = queued.filter { marks.containsKey(DjMix.keyOf(it)) }
        val songs = keep + pending.filter { s -> keep.none { it.uri == s.uri } }
        pending.clear()
        building = true
        toast("El DJ está pensando…")
        main.postDelayed({ if (building) toast("El DJ está revisando tu solicitud…") }, 5000L)
        m.djRequest(p, songs, false) { ok ->
            building = false
            if (ok) queued = songs else toast("El DJ no pudo con ese pedido.")
        }
    }
}
