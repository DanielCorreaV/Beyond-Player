/*
 * Copyright (c) 2026 Beyond Player
 * EdgeToEdge.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.home

import android.graphics.drawable.ColorDrawable
import android.view.Window
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

/**
 * Makes a full-screen dialog cover the whole screen, behind the status bar and the system buttons or
 * gesture bar too, painted with [color]. Nothing of the app shows through; the dialog's own
 * content keeps clear of the bars with window insets.
 */
fun Window.edgeToEdge(color: Int) {
    WindowCompat.setDecorFitsSystemWindows(this, false)
    setBackgroundDrawable(ColorDrawable(color))
    @Suppress("DEPRECATION")
    statusBarColor = color
    @Suppress("DEPRECATION")
    navigationBarColor = color
    val light = ColorUtils.calculateLuminance(color) > 0.5
    WindowCompat.getInsetsController(this, decorView).apply {
        isAppearanceLightStatusBars = light
        isAppearanceLightNavigationBars = light
    }
}
