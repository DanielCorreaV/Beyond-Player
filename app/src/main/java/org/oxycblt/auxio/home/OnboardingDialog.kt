/*
 * Copyright (c) 2026 Beyond Player
 * OnboardingDialog.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.home

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.activityViewModels
import androidx.preference.PreferenceManager
import com.google.android.material.R as MR
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.ui.AppStyle

/**
 * The first-run tour: pick a style, grant permissions, learn the basics and choose where the music
 * comes from. It is shown once (skippable) and everything it does can also be done from the app.
 *
 * Every step has a picture slot at the top: put an image named onboarding_0 ... onboarding_3
 * (png/webp/jpg) in res/drawable-nodpi and it is used; without it a soft round icon is shown.
 */
@AndroidEntryPoint
class OnboardingDialog : DialogFragment() {
    private val musicModel: MusicViewModel by activityViewModels()
    private var step = 0
    private var shownStep = -1
    private var chosenStyle = -1
    private var chosenMode = 2
    private var dataChoice = -1
    private var body: LinearLayout? = null
    private var dots: LinearLayout? = null
    private var skipButton: View? = null
    private var backButton: View? = null
    private var nextButton: View? = null

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // New access to the audio: look for music right away.
            musicModel.refresh()
            render()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_FRAME, 0)
        isCancelable = false
        step = savedInstanceState?.getInt("step") ?: 0
        chosenStyle = savedInstanceState?.getInt("style") ?: -1
        chosenMode = savedInstanceState?.getInt("mode") ?: 2
        dataChoice = savedInstanceState?.getInt("data") ?: -1
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", step)
        outState.putInt("style", chosenStyle)
        outState.putInt("mode", chosenMode)
        outState.putInt("data", dataChoice)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        dialog?.window?.edgeToEdge(colorOf(MR.attr.colorSurface))
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the system permission screen.
        render()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun colorOf(attr: Int) = MaterialColors.getColor(requireContext(), attr, 0)

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = requireContext()
        val surface = colorOf(MR.attr.colorSurface)
        val side = dp(20)

        val bodyLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply { isFillViewport = true }
        scroll.addView(
            bodyLayout,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        body = bodyLayout

        val skip =
            MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                text = "Omitir"
                setOnClickListener { finish(null) }
            }
        skipButton = skip
        val header =
            LinearLayout(context).apply {
                gravity = Gravity.END
                addView(skip)
            }

        val back =
            MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                text = "Atrás"
                setOnClickListener {
                    if (step > 0) {
                        step--
                        render()
                    }
                }
            }
        backButton = back
        val dotsRow = LinearLayout(context).apply { gravity = Gravity.CENTER }
        dots = dotsRow
        val next =
            MaterialButton(context).apply {
                text = "Siguiente"
                setOnClickListener { advance() }
            }
        nextButton = next
        val foot =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(back)
                addView(
                    dotsRow,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(next)
            }

        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(surface)
                setPadding(side, dp(8), side, dp(12))
                addView(
                    header,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                addView(
                    scroll,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
                )
                addView(
                    foot,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = dp(8) + bars.top, bottom = dp(12) + bars.bottom)
            insets
        }
        shownStep = -1
        render()
        return root
    }

    override fun onDestroyView() {
        body = null
        dots = null
        skipButton = null
        backButton = null
        nextButton = null
        super.onDestroyView()
    }

    private val prefs
        get() = PreferenceManager.getDefaultSharedPreferences(requireContext())

    private fun currentStyle() =
        AppStyle.from(prefs.getInt(getString(R.string.set_key_style), AppStyle.VINYL.value)).value

    private fun advance() {
        if (step == 0) {
            val picked = if (chosenStyle < 0) currentStyle() else chosenStyle
            if (picked != currentStyle()) {
                // A new style needs a new activity; the tour carries on from the next step.
                prefs.edit().putInt(getString(R.string.set_key_style), picked).commit()
                step = 1
                requireActivity().recreate()
                return
            }
        }
        step++
        render()
    }

    /** The choices of the tour that are not a screen of their own: data saving and where to land. */
    private fun applyChoices(action: String?) {
        val context = context ?: return
        try {
            org.oxycblt.auxio.music.youtube.YtStreamPrefs.init(context)
            val data = if (dataChoice < 0) (if (chosenMode == 0) 0 else 2) else dataChoice
            when (data) {
                0 -> {
                    org.oxycblt.auxio.music.youtube.YtStreamPrefs.quality = 1
                    org.oxycblt.auxio.music.youtube.YtStreamPrefs.cacheMb = 1024
                }
                1 -> {
                    org.oxycblt.auxio.music.youtube.YtStreamPrefs.quality = 0
                    org.oxycblt.auxio.music.youtube.YtStreamPrefs.cacheMb = 2048
                }
            }
            // Streaming only: the app opens on Explore (or the account once it is linked).
            if (chosenMode == 0) {
                context.getSharedPreferences("beyond_ui", 0).edit()
                    .putInt("home_page", if (action == "account") 1 else 0).apply()
            }
        } catch (e: Exception) {
            // The tour never breaks the app.
        }
    }

    private fun finish(action: String?) {
        applyChoices(action)
        prefs.edit().putBoolean(KEY_DONE, true).apply()
        if (action != null) {
            parentFragmentManager.setFragmentResult(RESULT, bundleOf("go" to action))
        }
        dismissAllowingStateLoss()
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(requireContext(), permission) ==
            PackageManager.PERMISSION_GRANTED

    private fun audioPermission() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    // --- building blocks ---------------------------------------------------------------------

    private fun text(
        t: String,
        appearance: Int,
        color: Int,
        center: Boolean = false,
    ): TextView =
        TextView(requireContext()).apply {
            text = t
            setTextAppearance(appearance)
            setTextColor(color)
            if (center) gravity = Gravity.CENTER_HORIZONTAL
        }

    private fun lp(top: Int = 0, weight: Float = 0f) =
        LinearLayout.LayoutParams(
                if (weight > 0f) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                weight,
            )
            .apply { topMargin = dp(top) }

    /** A rounded container; [selected] paints it with the accent, [onTap] makes it tappable. */
    private fun card(selected: Boolean = false, onTap: (() -> Unit)? = null): LinearLayout {
        val primary = colorOf(androidx.appcompat.R.attr.colorPrimary)
        val bg =
            GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(
                    if (selected) withAlpha(primary, 0x26)
                    else colorOf(MR.attr.colorSurfaceContainerHigh)
                )
                setStroke(
                    dp(if (selected) 2 else 1),
                    if (selected) primary else colorOf(MR.attr.colorOutlineVariant),
                )
            }
        return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(16), dp(14), dp(16), dp(14))
            if (onTap != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onTap() }
            }
        }
    }

    /** The picture of a step: the supplied image if there is one, else a soft round icon. */
    private fun hero(index: Int, emoji: String): View {
        val context = requireContext()
        val compact = resources.displayMetrics.heightPixels / resources.displayMetrics.density < 640
        val height = dp(if (compact) 120 else 190)
        val id = resources.getIdentifier("onboarding_$index", "drawable", context.packageName)
        val box = LinearLayout(context).apply { gravity = Gravity.CENTER }
        if (id != 0) {
            box.addView(
                ImageView(context).apply {
                    setImageResource(id)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = true
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height),
            )
        } else {
            val size = (height * 0.8f).toInt()
            box.addView(
                TextView(context).apply {
                    text = emoji
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 38f else 56f)
                    background =
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(withAlpha(colorOf(androidx.appcompat.R.attr.colorPrimary), 0x26))
                        }
                },
                LinearLayout.LayoutParams(size, size),
            )
        }
        box.layoutParams =
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply {
                topMargin = dp(8)
            }
        return box
    }

    /** An optional picture from res/drawable-nodpi, or null when it was not supplied. */
    private fun slot(name: String, maxHeightDp: Int): ImageView? {
        val id = resources.getIdentifier(name, "drawable", requireContext().packageName)
        if (id == 0) return null
        return ImageView(requireContext()).apply {
            setImageResource(id)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            maxHeight = dp(maxHeightDp)
        }
    }

    /** Up to three optional pictures side by side: [prefix], [prefix]_b, [prefix]_c. */
    private fun slots(prefix: String, maxHeightDp: Int): View? {
        val views = listOf(prefix, prefix + "_b", prefix + "_c").mapNotNull { slot(it, maxHeightDp) }
        if (views.isEmpty()) return null
        if (views.size == 1) return views[0]
        return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            views.forEachIndexed { i, v ->
                addView(
                    v,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i > 0) marginStart = dp(8)
                    },
                )
            }
        }
    }

    private fun updateDots() {
        val row = dots ?: return
        row.removeAllViews()
        val primary = colorOf(androidx.appcompat.R.attr.colorPrimary)
        val idle = colorOf(MR.attr.colorOutlineVariant)
        for (i in 0 until STEPS) {
            val active = i == step
            val dot =
                View(requireContext()).apply {
                    background =
                        GradientDrawable().apply {
                            cornerRadius = dp(4).toFloat()
                            setColor(if (active) primary else idle)
                        }
                }
            row.addView(
                dot,
                LinearLayout.LayoutParams(dp(if (active) 22 else 8), dp(8)).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                },
            )
        }
    }

    private fun styleBlurb(style: AppStyle) =
        when (style.value) {
            0 -> "📚" to "Limpio y tradicional"
            1 -> "✨" to "Tarjetas con brillo y degradados"
            2 -> "💿" to "Discos que giran, aire retro"
            else -> "🎈" to "Colores fuertes y bordes gruesos"
        }

    private fun render() {
        val body = body ?: return
        val context = context ?: return
        val onSurface = colorOf(MR.attr.colorOnSurface)
        val variant = colorOf(MR.attr.colorOnSurfaceVariant)
        val primary = colorOf(androidx.appcompat.R.attr.colorPrimary)
        val headline = MR.style.TextAppearance_Material3_HeadlineSmall
        val bodyBig = MR.style.TextAppearance_Material3_BodyLarge
        val bodyMid = MR.style.TextAppearance_Material3_BodyMedium
        val titleSmall = MR.style.TextAppearance_Material3_TitleMedium

        body.removeAllViews()
        updateDots()
        backButton?.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        nextButton?.visibility = if (step == STEPS - 1) View.GONE else View.VISIBLE
        skipButton?.visibility = if (step == STEPS - 1) View.INVISIBLE else View.VISIBLE

        fun head(index: Int, emoji: String, title: String, sub: String?) {
            body.addView(hero(index, emoji))
            body.addView(text(title, headline, onSurface, center = true), lp(top = 8))
            if (sub != null) body.addView(text(sub, bodyBig, variant, center = true), lp(top = 6))
        }

        when (step) {
            0 -> {
                head(
                    0,
                    "🎨",
                    "Bienvenido a Beyond Player",
                    "Elige cómo quieres que se vea. Puedes cambiarlo cuando quieras en Ajustes.",
                )
                val picked = if (chosenStyle < 0) currentStyle() else chosenStyle
                val styles = AppStyle.values().toList()
                for (pair in styles.chunked(2)) {
                    val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    for ((i, style) in pair.withIndex()) {
                        val (emoji, blurb) = styleBlurb(style)
                        val c =
                            card(selected = style.value == picked) {
                                chosenStyle = style.value
                                render()
                            }
                        c.addView(
                            slot("onboarding_style_${style.value}", 112) ?: text(emoji, titleSmall, onSurface)
                        )
                        c.addView(text(getString(style.nameRes), titleSmall, onSurface), lp(top = 4))
                        c.addView(text(blurb, bodyMid, variant), lp(top = 2))
                        line.addView(
                            c,
                            lp(weight = 1f).apply { if (i == 1) marginStart = dp(10) },
                        )
                    }
                    body.addView(line, lp(top = 10))
                }
            }
            1 -> {
                head(
                    3,
                    "🎶",
                    "¿Cómo vas a escuchar?",
                    "Así dejamos la app lista para ti. Puedes cambiarlo cuando quieras.",
                )
                fun mode(emoji: String, title: String, why: String, value: Int) {
                    val c =
                        card(selected = chosenMode == value) {
                            chosenMode = value
                            render()
                        }
                    val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                    line.addView(text(emoji, headline, onSurface))
                    val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    words.addView(text(title, titleSmall, onSurface))
                    words.addView(text(why, bodyMid, variant), lp(top = 2))
                    line.addView(words, lp(weight = 1f).apply { marginStart = dp(14) })
                    line.addView(
                        text(if (chosenMode == value) "✓" else "", titleSmall, primary)
                    )
                    c.addView(line)
                    body.addView(c, lp(top = 12))
                }
                mode(
                    "☁️",
                    "Solo por internet",
                    "Streaming con YouTube Music. No pedimos acceso a tus archivos.",
                    0,
                )
                mode("📱", "Música del teléfono", "Tus archivos, sin necesidad de conexión.", 1)
                mode("🎧", "Las dos cosas", "Tu música local y YouTube Music, juntas.", 2)
            }
            2 -> {
                head(
                    1,
                    "🔔",
                    "Permisos",
                    "Solo pedimos lo necesario para que la app funcione bien.",
                )
                val audioOk = granted(audioPermission())
                val notifOk =
                    Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
                fun permission(emoji: String, title: String, why: String, ok: Boolean) {
                    val c = card(selected = ok)
                    val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                    line.addView(text(emoji, headline, onSurface))
                    val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    words.addView(text(title, titleSmall, onSurface))
                    words.addView(text(why, bodyMid, variant), lp(top = 2))
                    line.addView(words, lp(weight = 1f).apply { marginStart = dp(14) })
                    line.addView(
                        text(if (ok) "✓" else "Pendiente", titleSmall, if (ok) primary else variant)
                    )
                    c.addView(line)
                    body.addView(c, lp(top = 10))
                }
                if (chosenMode != 0) permission(
                    "🎵",
                    "Leer tu música",
                    "Para encontrar las canciones de tu teléfono.",
                    audioOk,
                )
                permission(
                    "🔔",
                    "Notificaciones",
                    "Controles de reproducción y avance de las descargas.",
                    notifOk,
                )
                if (chosenMode != 1) {
                    body.addView(text("Datos móviles", titleSmall, onSurface), lp(top = 18))
                    val data = if (dataChoice < 0) (if (chosenMode == 0) 0 else 2) else dataChoice
                    fun dataCard(emoji: String, title: String, why: String, value: Int) {
                        val c =
                            card(selected = data == value) {
                                dataChoice = value
                                render()
                            }
                        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                        line.addView(text(emoji, headline, onSurface))
                        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                        words.addView(text(title, titleSmall, onSurface))
                        words.addView(text(why, bodyMid, variant), lp(top = 2))
                        line.addView(words, lp(weight = 1f).apply { marginStart = dp(14) })
                        line.addView(text(if (data == value) "✓" else "", titleSmall, primary))
                        c.addView(line)
                        body.addView(c, lp(top = 10))
                    }
                    dataCard(
                        "🍃",
                        "Ahorrar datos",
                        "Calidad media y caché de 1 GB: lo que repites no gasta datos.",
                        0,
                    )
                    dataCard("🎼", "Mejor calidad", "Calidad alta y caché de 2 GB.", 1)
                    dataCard(
                        "⚙️",
                        "Dejarlo como está",
                        "Lo ajustas luego en «Streaming y caché» (tu avatar).",
                        2,
                    )
                }
                val missing = buildList {
                    if (!audioOk && chosenMode != 0) add(audioPermission())
                    if (!notifOk) add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (missing.isNotEmpty()) {
                    body.addView(
                        MaterialButton(context).apply {
                            text = "Conceder permisos"
                            minimumHeight = dp(56)
                            setOnClickListener { askPermissions.launch(missing.toTypedArray()) }
                        },
                        lp(top = 16),
                    )
                }
            }
            3 -> {
                head(2, "🎧", "Lo básico", null)
                var tipIndex = 0
                fun tip(emoji: String, title: String, why: String) {
                    val c = card()
                    val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                    line.addView(text(emoji, headline, onSurface))
                    val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    words.addView(text(title, titleSmall, onSurface))
                    words.addView(text(why, bodyMid, variant), lp(top = 2))
                    line.addView(words, lp(weight = 1f).apply { marginStart = dp(14) })
                    c.addView(line)
                    slots("onboarding_tip_${tipIndex++}", 260)?.let { c.addView(it, lp(top = 10)) }
                    body.addView(c, lp(top = 10))
                }
                tip(
                    "▶️",
                    "Reproductor",
                    "Toca el mini reproductor para abrirlo. Arrastra su línea inferior para adelantar la canción y sube la tira «Cola» para ordenar lo que viene.",
                )
                tip(
                    "⋮",
                    "Opciones de una canción",
                    "El menú ⋮ sirve para reproducirla a continuación, añadirla a la cola o a una lista.",
                )
                tip(
                    "📝",
                    "Letras",
                    "El icono de letras muestra la letra sincronizada de las canciones de tu biblioteca.",
                )
                tip(
                    "❤️",
                    "Favoritos y cuenta",
                    "El corazón guarda tus favoritos y la pestaña de cuenta enlaza YouTube Music.",
                )
            }
            else -> {
                head(
                    3,
                    "🎶",
                    "¿De dónde viene tu música?",
                    "Puedes empezar por cualquiera y añadir la otra más tarde.",
                )
                fun choice(emoji: String, title: String, why: String, recommended: Boolean, go: String) {
                    val c = card(selected = recommended) { finish(go) }
                    val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                    line.addView(text(emoji, headline, onSurface))
                    val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    words.addView(text(title, titleSmall, onSurface))
                    words.addView(text(why, bodyMid, variant), lp(top = 2))
                    line.addView(words, lp(weight = 1f).apply { marginStart = dp(14) })
                    line.addView(text("›", headline, if (recommended) primary else variant))
                    c.addView(line)
                    body.addView(c, lp(top = 12))
                }
                choice(
                    "☁️",
                    "Vincular YouTube Music",
                    "Inicia sesión y trae tus listas sin descargar nada. Descargas lo que quieras, cuando quieras.",
                    chosenMode != 1,
                    "account",
                )
                if (chosenMode == 0) {
                    choice(
                        "🧭",
                        "Explorar sin cuenta",
                        "Descubre música en Explorar. Vinculas tu cuenta cuando quieras.",
                        false,
                        "explore",
                    )
                }
                if (chosenMode != 0) choice(
                    "📁",
                    "Carpetas del teléfono",
                    "La carpeta Música ya está incluida. Añade otras si guardas canciones en otro sitio.",
                    chosenMode == 1,
                    "folders",
                )
                body.addView(
                    MaterialButton(
                            context,
                            null,
                            androidx.appcompat.R.attr.borderlessButtonStyle,
                        )
                        .apply {
                            text = "Más tarde, quiero explorar primero"
                            visibility = if (chosenMode == 0) View.GONE else View.VISIBLE
                            setOnClickListener { finish(null) }
                        },
                    lp(top = 12),
                )
            }
        }

        // A short slide-and-fade whenever the step changes (not on every refresh).
        if (shownStep != step) {
            shownStep = step
            body.alpha = 0f
            body.translationX = dp(24).toFloat()
            body.animate().alpha(1f).translationX(0f).setDuration(220).start()
        }
    }

    companion object {
        private const val TAG = "onboarding"
        private const val KEY_DONE = "onboarding_done"
        private const val STEPS = 5
        const val RESULT = "onboarding_result"

        /** Shows the tour again, from Settings. */
        fun replay(activity: FragmentActivity) {
            try {
                val fm = activity.supportFragmentManager
                if (fm.findFragmentByTag(TAG) != null || fm.isStateSaved) return
                OnboardingDialog().show(fm, TAG)
            } catch (e: Exception) {
                // The tour is optional; never let it break the app.
            }
        }

        /** Shows the tour the first time only. */
        fun showIfNeeded(activity: FragmentActivity) {
            try {
                val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
                if (prefs.getBoolean(KEY_DONE, false)) return
                val fm = activity.supportFragmentManager
                if (fm.findFragmentByTag(TAG) != null || fm.isStateSaved) return
                OnboardingDialog().show(fm, TAG)
            } catch (e: Exception) {
                // The tour is optional; never let it break the app.
            }
        }
    }
}
