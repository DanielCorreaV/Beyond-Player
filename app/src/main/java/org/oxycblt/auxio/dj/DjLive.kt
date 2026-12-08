package org.oxycblt.auxio.dj

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import kotlin.math.PI
import kotlin.math.sin

/** Little equalizer: still when the DJ is off, a slow wave when preparing, lively when on the air, fast while he talks. */
class DjEqView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var mode = 0
    private var t = 0f
    private val shape = floatArrayOf(0.7f, 1f, 0.8f, 0.95f, 0.75f)
    private val still = floatArrayOf(0.30f, 0.50f, 0.40f, 0.60f, 0.35f)
    private val anim =
        ValueAnimator.ofFloat(0f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
        }

    var color: Int = Color.WHITE

    /** 0 off, 1 preparing, 2 talking, 3 on the air. */
    fun setMode(m: Int) {
        mode = m
        anim.duration =
            when (m) {
                2 -> 550L
                1 -> 1100L
                else -> 1500L
            }
        if (m == 0) anim.cancel() else if (isAttachedToWindow && !anim.isStarted) anim.start()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (mode != 0 && !anim.isStarted) anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val n = 5
        val w = width.toFloat()
        val h = height.toFloat()
        val bw = w / (n * 1.8f)
        val gap = (w - n * bw) / (n - 1)
        val amp =
            when (mode) {
                2 -> 1f
                1 -> 0.55f
                3 -> 0.75f
                else -> 0f
            }
        paint.color = color
        paint.alpha = if (mode == 0) 130 else 255
        for (i in 0 until n) {
            val frac =
                if (mode == 0) still[i]
                else 0.22f + 0.78f * amp * shape[i] * (0.5f + 0.5f * sin(2.0 * PI * (t + i * 0.21f)).toFloat())
            val bh = (h * frac).coerceAtLeast(bw)
            val x = i * (bw + gap)
            rect.set(x, (h - bh) / 2f, x + bw, (h + bh) / 2f)
            canvas.drawRoundRect(rect, bw / 2f, bw / 2f, paint)
        }
    }
}

/** The DJ card of the Explore tab: alive (state, equalizer, greetings by hour), with Start / New mix, Stop and the source. */
object DjLive {
    private val MORNING = listOf(
        "Buenos días. Yo ya estoy despierto: ¿arrancamos?",
        "Café en una mano, mix en la otra.",
        "La mañana pide música. Yo la pido por ti.",
    )
    private val AFTERNOON = listOf(
        "Buenas tardes. ¿Un mix para la tarde?",
        "La tarde está floja. Eso se arregla.",
        "A esta hora todo suena mejor con un DJ.",
    )
    private val EVENING = listOf(
        "Buenas noches. Yo pongo la música, tú pones el ánimo.",
        "La noche es mía. Dame diez canciones.",
        "¿Cerramos el día con buena música?",
    )
    private val LATE = listOf(
        "¿Todavía despierto? Eso se arregla con música.",
        "Madrugada: hora de las canciones honestas.",
        "Si no duermes, al menos que suene bien.",
    )

    private fun greeting(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val l = when (h) {
            in 5..11 -> MORNING
            in 12..18 -> AFTERNOON
            in 19..23 -> EVENING
            else -> LATE
        }
        return l[java.util.Random().nextInt(l.size)]
    }

    private fun describe(source: Int) =
        when (source) {
            1 -> "10 canciones de tu teléfono, tal como las tienes."
            2 -> "10 canciones desde la nube: tus Me gusta y descubrimientos."
            else -> "10 canciones: lo que te gusta y algo nuevo por descubrir."
        }

    fun card(context: Context, d: Float, onStart: () -> Unit, onSource: () -> Unit): MaterialCardView {
        fun color(attr: Int, def: Int) = MaterialColors.getColor(context, attr, def)
        val bg = color(com.google.android.material.R.attr.colorSecondaryContainer, Color.LTGRAY)
        val fg = color(com.google.android.material.R.attr.colorOnSecondaryContainer, Color.BLACK)
        val accent = color(androidx.appcompat.R.attr.colorPrimary, Color.BLACK)
        fun dp(v: Int) = (v * d).toInt()

        val card = MaterialCardView(context)
        card.radius = 20 * d
        card.cardElevation = 0f
        card.strokeWidth = 0
        card.setCardBackgroundColor(bg)
        card.layoutParams =
            RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(16), dp(8), dp(16), dp(4))
            }

        val eq = DjEqView(context).apply { this.color = accent }
        val badge =
            FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                addView(eq, FrameLayout.LayoutParams(dp(30), dp(28), Gravity.CENTER))
            }
        val name =
            TextView(context).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
                setTextColor(fg)
                text = "Beyond · tu DJ"
            }
        val status =
            TextView(context).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(fg)
                alpha = 0.85f
            }
        val head =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(badge, LinearLayout.LayoutParams(dp(56), dp(56)))
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(name)
                        addView(status)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) },
                )
            }
        val desc =
            TextView(context).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(fg)
                alpha = 0.7f
            }
        val start = MaterialButton(context).apply { setOnClickListener { onStart() } }
        val stop =
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Parar DJ"
                setTextColor(fg)
                setOnClickListener { DjVoice.goOffAir() }
            }
        // Source: three chips side by side (the chosen one filled), so no menu and no empty corner.
        val chips = ArrayList<MaterialButton>()
        fun paintChips() {
            val cur = DjMix.source(context)
            chips.forEachIndexed { i, b ->
                val on = i == cur
                b.setTextColor(if (on) bg else fg)
                b.backgroundTintList = android.content.res.ColorStateList.valueOf(if (on) fg else Color.TRANSPARENT)
                b.strokeColor = android.content.res.ColorStateList.valueOf(Color.argb(if (on) 255 else 90, Color.red(fg), Color.green(fg), Color.blue(fg)))
            }
        }
        val sources =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                DjMix.SHORT.forEachIndexed { i, n ->
                    val chip =
                        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                            text = n
                            isAllCaps = false
                            maxLines = 1
                            textSize = 13f
                            insetTop = 0
                            insetBottom = 0
                            minHeight = dp(36)
                            cornerRadius = dp(18)
                            setOnClickListener {
                                DjMix.setSource(context, i)
                                desc.text = describe(i)
                                paintChips()
                                onSource()
                            }
                        }
                    chips.add(chip)
                    addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(6) })
                }
            }
        val row1 =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(start, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(stop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            }
        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(18), dp(18), dp(16))
                addView(head)
                addView(desc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
                addView(sources, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
                addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
            }

        card.addView(column)

        var hello = greeting()
        fun render(state: Int) {
            eq.setMode(state)
            val src = DjMix.source(context)
            status.text =
                when (state) {
                    1 -> "Armando tu mix…"
                    2 -> "Hablando… presta atención"
                    3 -> "En el aire · " + DjMix.SHORT[src]
                    else -> hello
                }
            start.text = if (state >= 2) "Nuevo mix" else "Empezar"
            start.isEnabled = state != 1
            stop.visibility = if (state >= 2) View.VISIBLE else View.GONE
            paintChips()

            desc.text = describe(src)
        }
        val listener: (Int) -> Unit = { s -> render(s) }
        card.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    hello = greeting()
                    DjVoice.addStateListener(listener)
                    render(DjVoice.state)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    DjVoice.removeStateListener(listener)
                }
            }
        )
        card.setOnClickListener { if (DjVoice.state != 1) onStart() }
        render(DjVoice.state)
        return card
    }
}
