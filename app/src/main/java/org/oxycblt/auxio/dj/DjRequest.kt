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

    /** The two ways to ask. */
    fun choose(activity: FragmentActivity, song: Song) {
        val name = song.name.resolve(activity)
        MaterialAlertDialogBuilder(activity)
            .setTitle("Pedir al DJ")
            .setMessage("«" + name + "»")
            .setItems(arrayOf("Siguiente (cuando termine esta canción)", "De inmediato")) { _, which -> ask(activity, song, which == 1) }
            .setNegativeButton("Cancelar", null)
            .show()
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
