package org.oxycblt.auxio.settings

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors

/**
 * A full-screen page with its own top bar and a back arrow (not a pop-up). The content is built by [build] each time the
 * page is created (also after a rotation).
 */
object FullPage {
    internal var builder: ((FragmentActivity) -> View)? = null
    internal var title: String = ""

    fun show(activity: FragmentActivity, title: String, build: (FragmentActivity) -> View) {
        this.builder = build
        this.title = title
        FullPageFragment().show(activity.supportFragmentManager, "beyond_page")
    }
}

class FullPageFragment : DialogFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, 0)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val build = FullPage.builder
        val activity = requireActivity()
        if (build == null) {
            dismissAllowingStateLoss()
            return null
        }
        val surface = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val root =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(surface)
            }
        val bar =
            MaterialToolbar(activity).apply {
                title = FullPage.title
                navigationIcon = ContextCompat.getDrawable(activity, androidx.appcompat.R.drawable.abc_ic_ab_back_material)
                navigationContentDescription = "Atrás"
                setNavigationOnClickListener { dismissAllowingStateLoss() }
            }
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(build(activity), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        return root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(MaterialColors.getColor(requireActivity(), com.google.android.material.R.attr.colorSurface, Color.WHITE)))
        }
    }
}
