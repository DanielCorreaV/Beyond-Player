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
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.ui.AppStyle

/**
 * The first-run tour: pick a style, grant permissions, learn the basics and choose where the music
 * comes from. It is shown once (skippable) and everything it does can also be done from the app.
 */
@AndroidEntryPoint
class OnboardingDialog : DialogFragment() {
    private val musicModel: MusicViewModel by activityViewModels()
    private var step = 0
    private var chosenStyle = -1
    private var body: LinearLayout? = null
    private var footer: LinearLayout? = null
    private var counter: TextView? = null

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
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", step)
        outState.putInt("style", chosenStyle)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the system permission screen.
        render()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = requireContext()
        val d = resources.displayMetrics.density
        val surface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, 0)
        val pad = (24 * d).toInt()

        val scroll = ScrollView(context).apply { isFillViewport = true }
        val bodyLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(
            bodyLayout,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        body = bodyLayout

        val skip = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            text = "Omitir"
            setOnClickListener { finish(null) }
        }
        val count = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(
                MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0)
            )
        }
        counter = count
        val next = MaterialButton(context).apply {
            text = "Siguiente"
            setOnClickListener { advance() }
        }
        val foot = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(skip)
            addView(count, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(next)
        }
        footer = foot

        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(surface)
                setPadding(pad, pad, pad, pad)
                addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(foot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = pad + bars.top, bottom = pad + bars.bottom)
            insets
        }
        render()
        return root
    }

    override fun onDestroyView() {
        body = null
        footer = null
        counter = null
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

    private fun finish(action: String?) {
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

    private fun render() {
        val body = body ?: return
        val context = context ?: return
        val d = resources.displayMetrics.density
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, 0)
        val variant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0)
        body.removeAllViews()

        fun title(t: String) =
            TextView(context).apply {
                text = t
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
                setTextColor(onSurface)
                setPadding(0, (24 * d).toInt(), 0, (8 * d).toInt())
            }
        fun sub(t: String) =
            TextView(context).apply {
                text = t
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setTextColor(variant)
                setPadding(0, 0, 0, (16 * d).toInt())
            }
        fun row(t: String, small: String? = null): TextView =
            TextView(context).apply {
                text = if (small == null) t else "$t\n$small"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setTextColor(onSurface)
                setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            }
        fun big(label: String, filled: Boolean, onClick: () -> Unit) =
            MaterialButton(
                    context,
                    null,
                    if (filled) com.google.android.material.R.attr.materialButtonStyle
                    else com.google.android.material.R.attr.materialButtonOutlinedStyle,
                )
                .apply {
                    text = label
                    minimumHeight = (56 * d).toInt()
                    setOnClickListener { onClick() }
                }
        fun lp(top: Int = 8) =
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = (top * d).toInt() }

        counter?.text = "${step + 1} / $STEPS"
        footer?.visibility = View.VISIBLE
        footer?.getChildAt(0)?.visibility = if (step == STEPS - 1) View.INVISIBLE else View.VISIBLE
        footer?.getChildAt(2)?.visibility = if (step == STEPS - 1) View.GONE else View.VISIBLE

        when (step) {
            0 -> {
                body.addView(title("Bienvenido a Beyond Player"))
                body.addView(sub("Elige cómo quieres que se vea. Puedes cambiarlo cuando quieras en Ajustes."))
                val picked = if (chosenStyle < 0) currentStyle() else chosenStyle
                for (style in AppStyle.values()) {
                    body.addView(
                        big(getString(style.nameRes), style.value == picked) {
                            chosenStyle = style.value
                            render()
                        },
                        lp(),
                    )
                }
            }
            1 -> {
                body.addView(title("Permisos"))
                body.addView(sub("Solo pedimos lo necesario para que la app funcione bien."))
                val audioOk = granted(audioPermission())
                val notifOk = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
                body.addView(
                    row(
                        (if (audioOk) "✓ " else "") + "Leer tu música",
                        "Para encontrar las canciones de tu teléfono.",
                    )
                )
                body.addView(
                    row(
                        (if (notifOk) "✓ " else "") + "Notificaciones",
                        "Controles de reproducción y avance de las descargas.",
                    )
                )
                val missing = buildList {
                    if (!audioOk) add(audioPermission())
                    if (!notifOk) add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (missing.isNotEmpty()) {
                    body.addView(
                        big("Conceder permisos", true) { askPermissions.launch(missing.toTypedArray()) },
                        lp(16),
                    )
                }
            }
            2 -> {
                body.addView(title("Lo básico"))
                body.addView(row("Reproductor", "Toca el mini reproductor para abrir el reproductor completo. Desde ahí puedes subir la tira «Cola» para ver y ordenar lo que viene."))
                body.addView(row("Opciones de una canción", "Usa el menú ⋮ de una canción para reproducirla a continuación, añadirla a la cola o a una lista."))
                body.addView(row("Letras", "El icono de letras del reproductor muestra la letra sincronizada de las canciones que ya están en tu biblioteca."))
                body.addView(row("Favoritos y cuenta", "El corazón guarda tus favoritos y la pestaña de cuenta enlaza YouTube Music."))
            }
            else -> {
                body.addView(title("¿De dónde viene tu música?"))
                body.addView(sub("Puedes empezar por cualquiera y añadir la otra más tarde."))
                body.addView(big("Vincular YouTube Music", true) { finish("account") }, lp())
                body.addView(row("", "Inicia sesión y trae tus listas a la app sin descargar nada. Descargas lo que quieras cuando quieras."))
                body.addView(big("Buscar carpetas en el teléfono", false) { finish("folders") }, lp(16))
                body.addView(row("", "La carpeta Música ya está incluida. Añade otras si guardas canciones en otro sitio."))
                body.addView(
                    MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                        text = "Más tarde"
                        setOnClickListener { finish(null) }
                    },
                    lp(16),
                )
            }
        }
    }

    companion object {
        private const val TAG = "onboarding"
        private const val KEY_DONE = "onboarding_done"
        private const val STEPS = 4
        const val RESULT = "onboarding_result"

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
