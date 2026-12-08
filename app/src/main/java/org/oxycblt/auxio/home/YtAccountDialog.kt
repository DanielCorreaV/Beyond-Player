/*
 * Copyright (c) 2026 Beyond Player
 * YtAccountDialog.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.home

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.webkit.CookieManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.youtube.YtCovers
import org.oxycblt.auxio.music.youtube.YtSession

/**
 * The profile window: the photo, name and email of the linked YouTube Music account (arrows to flip between linked accounts),
 * and shortcuts to the Statistics, the DJ, bringing your lists, the online music settings and switching or closing the account.
 * It redraws by itself as the name and photo arrive.
 */
class YtAccountDialog : AppCompatDialogFragment() {
    private var render: (() -> Unit)? = null
    private var focus = -1

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val context = requireContext()
        val d = resources.displayMetrics.density

        fun dp(v: Int) = (v * d).toInt()

        fun col(attr: Int) = MaterialColors.getColor(context, attr, 0)
        val onSurface = col(com.google.android.material.R.attr.colorOnSurface)
        val variant = col(com.google.android.material.R.attr.colorOnSurfaceVariant)
        val surface = col(com.google.android.material.R.attr.colorSurfaceVariant)
        val primary = col(androidx.appcompat.R.attr.colorPrimary)
        val primaryContainer = col(com.google.android.material.R.attr.colorPrimaryContainer)
        val onPrimaryContainer = col(com.google.android.material.R.attr.colorOnPrimaryContainer)
        val error = col(androidx.appcompat.R.attr.colorError)
        val rowColor = ColorUtils.setAlphaComponent(onSurface, 24)
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val match = ViewGroup.LayoutParams.MATCH_PARENT

        fun styled(appearance: Int, color: Int) =
            TextView(context).apply {
                setTextAppearance(appearance)
                setTextColor(color)
                gravity = Gravity.CENTER
            }

        val caption =
            styled(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge, variant)
                .apply {
                    text = "PERFIL"
                    letterSpacing = 0.14f
                }
        val avatar =
            ImageView(context).apply {
                setBackgroundColor(Color.argb(40, 128, 128, 128))
                clipToOutline = true
                outlineProvider =
                    object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setOval(0, 0, view.width, view.height)
                        }
                    }
            }
        fun arrow(symbol: String, step: Int) =
            TextView(context).apply {
                text = symbol
                textSize = 34f
                setTextColor(onSurface)
                gravity = Gravity.CENTER
                setPadding(dp(10), 0, dp(10), dp(6))
                setOnClickListener {
                    val n = YtSession.accounts().size
                    if (n > 1) {
                        focus = (focus + step + n) % n
                        render?.invoke()
                    }
                }
            }
        val previous = arrow("‹", -1)
        val next = arrow("›", 1)
        val ring =
            FrameLayout(context).apply {
                setPadding(dp(5), dp(5), dp(5), dp(5))
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(3), primary)
                    }
                addView(avatar, FrameLayout.LayoutParams(dp(104), dp(104)))
            }
        val avatarRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(previous)
                addView(ring, LinearLayout.LayoutParams(wrap, wrap))
                addView(next)
            }
        val name =
            styled(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall, onSurface)
                .apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }
        val email =
            styled(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, variant)
        val status =
            styled(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge, onPrimaryContainer)
                .apply {
                    setText(R.string.lbl_yt_logged_in)
                    setPadding(dp(14), dp(5), dp(14), dp(5))
                    background =
                        GradientDrawable().apply {
                            cornerRadius = 50 * d
                            setColor(primaryContainer)
                        }
                }

        val renameLink =
            TextView(context).apply {
                text = "✎  Cambiar mi nombre"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium)
                setTextColor(variant)
                setPadding(dp(12), dp(8), dp(12), dp(2))
                setOnClickListener { askName() }
            }
        val selectButton =
            com.google.android.material.button.MaterialButton(context).apply {
                setText("Usar esta cuenta")
                isAllCaps = false
                cornerRadius = dp(20)
                visibility = View.GONE
                // The arrows only look at the other accounts; the switch (and its requests) happens here.
                setOnClickListener { YtSession.switchTo(focus) }
            }
        val header =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(24), dp(22), dp(24), dp(18))
                background =
                    GradientDrawable(
                            GradientDrawable.Orientation.TOP_BOTTOM,
                            intArrayOf(ColorUtils.setAlphaComponent(primary, 70), Color.TRANSPARENT),
                        )
                        .apply { cornerRadii = floatArrayOf(28 * d, 28 * d, 28 * d, 28 * d, 0f, 0f, 0f, 0f) }
                addView(caption)
                addView(avatarRow, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(14) })
                addView(name, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) })
                addView(email, LinearLayout.LayoutParams(match, wrap))
                addView(status, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(10) })
                addView(selectButton, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(10) })
                addView(renameLink, LinearLayout.LayoutParams(wrap, wrap))
            }

        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }

        fun row(title: String, subtitle: String, onClick: () -> Unit): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(rowColor) }
                foreground = androidx.core.content.ContextCompat.getDrawable(context, ripple.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(
                            TextView(context).apply {
                                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
                                setTextColor(onSurface)
                                text = title
                            }
                        )
                        addView(
                            TextView(context).apply {
                                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                                setTextColor(variant)
                                text = subtitle
                            }
                        )
                    },
                    LinearLayout.LayoutParams(0, wrap, 1f),
                )
                addView(
                    TextView(context).apply {
                        text = "›"
                        textSize = 24f
                        setTextColor(variant)
                    }
                )
            }

        val activity = requireActivity()

        fun tile(icon: Int, title: String, subtitle: String, onClick: () -> Unit): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(14), dp(8), dp(12))
                background = GradientDrawable().apply { cornerRadius = 20 * d; setColor(rowColor) }
                foreground = androidx.core.content.ContextCompat.getDrawable(context, ripple.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
                addView(
                    FrameLayout(context).apply {
                        background =
                            GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(ColorUtils.setAlphaComponent(primary, 48))
                            }
                        addView(
                            ImageView(context).apply {
                                setImageResource(icon)
                                setColorFilter(primary)
                            },
                            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER),
                        )
                    },
                    LinearLayout.LayoutParams(dp(46), dp(46)),
                )

                addView(
                    TextView(context).apply {
                        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
                        setTextColor(onSurface)
                        gravity = Gravity.CENTER
                        text = title
                    },
                    LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(8) },
                )
                addView(
                    TextView(context).apply {
                        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                        setTextColor(variant)
                        gravity = Gravity.CENTER
                        maxLines = 2
                        text = subtitle
                    },
                    LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(2) },
                )
            }

        val statsRow = tile(R.drawable.ic_beyond_stats, "Estadísticas", "Lo que escuchas") {
            dismissAllowingStateLoss()
            org.oxycblt.auxio.stats.StatsDialog.show(activity)
        }
        val djRow = tile(R.drawable.ic_beyond_dj, "DJ", "Voz y fuente") {
            dismissAllowingStateLoss()
            org.oxycblt.auxio.dj.DjSettings.open(activity)
        }
        val importRow = tile(R.drawable.ic_beyond_lists, "Traer listas", "Listas y Me gusta") {
            requireActivity().supportFragmentManager.setFragmentResult("yt_import_now", android.os.Bundle())
            dismissAllowingStateLoss()
        }
        val streamRow = tile(R.drawable.ic_beyond_cloud, "En línea", "Calidad y datos") {
            org.oxycblt.auxio.music.youtube.YtStreamSettings.show(requireContext())
        }

        fun pair(a: View, b: View) =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(a, LinearLayout.LayoutParams(0, match, 1f).apply { marginEnd = dp(5) })
                addView(b, LinearLayout.LayoutParams(0, match, 1f).apply { marginStart = dp(5) })
            }
        val rows =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(4), dp(16), dp(4))
                addView(pair(statsRow, djRow), LinearLayout.LayoutParams(match, wrap))
                addView(pair(importRow, streamRow), LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) })
            }

        // "Agregar cuenta": same shape as the sign out button, with the color of the app as border.
        val switchLink =
            com.google.android.material.button.MaterialButton(
                    context,
                    null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle,
                )
                .apply {
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    strokeColor = android.content.res.ColorStateList.valueOf(primary)
                    strokeWidth = dp(2)
                    cornerRadius = dp(16)
                    setOnClickListener { startLogin() }
                }
        // "Cerrar sesión": a button with a red border and white letters, apart from the close X, so the two are not confused.
        val logout =
            com.google.android.material.button.MaterialButton(
                    context,
                    null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle,
                )
                .apply {
                    setText("Cerrar esta sesión")
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    strokeColor = android.content.res.ColorStateList.valueOf(error)
                    strokeWidth = dp(2)
                    cornerRadius = dp(16)
                    setOnClickListener { YtSession.logoutAt(requireContext(), focus) }
                }
        val footer =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(14), dp(16), 0)
                addView(switchLink, LinearLayout.LayoutParams(match, wrap))
                addView(logout, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
            }
        val privacy =
            styled(com.google.android.material.R.style.TextAppearance_Material3_BodySmall, variant)
                .apply {
                    text = "Sesión cifrada en este teléfono · solo lectura"
                    alpha = 0.7f
                    setPadding(dp(24), dp(4), dp(24), dp(16))
                }

        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(rows)
                addView(footer)
                addView(privacy)
            }
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply { cornerRadius = 28 * d; setColor(surface) }
                addView(
                    FrameLayout(context).apply {
                        addView(header)
                        // A way to close the panel without tapping outside it.
                        addView(
                            FrameLayout(context).apply {
                                background =
                                    GradientDrawable().apply {
                                        shape = GradientDrawable.OVAL
                                        setColor(ColorUtils.setAlphaComponent(onSurface, 36))
                                    }
                                isClickable = true
                                contentDescription = "Cerrar"
                                setOnClickListener { dismissAllowingStateLoss() }
                                addView(
                                    ImageView(context).apply {
                                        setImageResource(R.drawable.ic_beyond_close)
                                        setColorFilter(onSurface)
                                    },
                                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
                                )
                            },
                            FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP or Gravity.END)
                                .apply { topMargin = dp(12); marginEnd = dp(12) },
                        )
                    }
                )
                addView(ScrollView(context).apply { addView(body) }, LinearLayout.LayoutParams(match, wrap))
            }

        render = {
            val accounts = YtSession.accounts()
            if (focus !in accounts.indices) focus = YtSession.activeIndex().coerceIn(0, (accounts.size - 1).coerceAtLeast(0))
            val account = accounts.getOrNull(focus)
            val logged = YtSession.isLoggedIn
            name.text =
                if (!logged) UserName.get(context)
                else account?.name?.ifEmpty { null } ?: (if (focus == YtSession.activeIndex()) getString(R.string.lbl_yt_acc_loading) else "Cuenta " + (focus + 1))
            val mail = account?.email.orEmpty()
            email.text = mail
            email.visibility = if (logged && mail.isNotEmpty()) View.VISIBLE else View.GONE
            val isActive = focus == YtSession.activeIndex()
            status.visibility = if (logged && isActive) View.VISIBLE else View.GONE
            selectButton.visibility = if (logged && !isActive) View.VISIBLE else View.GONE
            caption.text = if (accounts.size > 1) "PERFIL  ·  " + (focus + 1) + " DE " + accounts.size else "PERFIL"
            logout.visibility = if (logged) View.VISIBLE else View.GONE
            importRow.visibility = if (logged) View.VISIBLE else View.INVISIBLE
            switchLink.text = if (logged) "Agregar cuenta" else "Iniciar sesión"
            val several = accounts.size > 1
            previous.visibility = if (several) View.VISIBLE else View.INVISIBLE
            next.visibility = if (several) View.VISIBLE else View.INVISIBLE

            val photo = account?.photo
            avatar.tag = photo
            if (photo.isNullOrBlank()) {
                avatar.scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = dp(26)
                avatar.setPadding(pad, pad, pad, pad)
                avatar.setImageResource(R.drawable.ic_account_24)
            } else {
                avatar.scaleType = ImageView.ScaleType.CENTER_CROP
                avatar.setPadding(0, 0, 0, 0)
                val cached = YtCovers.cached(context, photo)
                if (cached != null) {
                    avatar.setImageURI(Uri.fromFile(cached))
                } else {
                    avatar.setImageDrawable(null)
                    YtCovers.load(context, photo) { file ->
                        if (avatar.tag == photo) avatar.setImageURI(Uri.fromFile(file))
                    }
                }
            }
        }
        render?.invoke()
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch { YtSession.profiles.collect { render?.invoke() } }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        render = null
    }

    /** Asks how to call the user in the greeting of Home (empty = back to the account name or the generic one). */
    private fun askName() {
        val ctx = requireContext()
        val dens = resources.displayMetrics.density
        val input =
            android.widget.EditText(ctx).apply {
                setText(UserName.custom(ctx))
                hint = UserName.get(ctx)
                setSingleLine()
                filters = arrayOf(android.text.InputFilter.LengthFilter(20))
            }
        val box = FrameLayout(ctx).apply {
            val p = (20 * dens).toInt()
            setPadding(p, (8 * dens).toInt(), p, 0)
            addView(input)
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("¿Cómo te llamo?")
            .setMessage("Es el nombre que sale en el saludo de la pantalla de inicio.")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                UserName.setCustom(ctx, input.text.toString())
                render?.invoke()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Link (another) account: the web login is cleared so Google asks for the account again. */
    private fun startLogin() {
        val manager = parentFragmentManager
        val linked = YtSession.isLoggedIn
        dismissAllowingStateLoss()
        val show = { YtLoginSheet().show(manager, "yt_login") }
        if (linked) {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies { show() }
            cookies.flush()
        } else {
            show()
        }
    }
}
