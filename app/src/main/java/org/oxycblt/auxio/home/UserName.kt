/*
 * Copyright (c) 2026 Beyond Player
 * UserName.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.home

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The name used in the greeting of Home. The one the user typed in the profile wins; else the first name of the linked account (kept
 * after it is read, so it is not asked again); else a friendly generic one, chosen once and remembered.
 */
object UserName {
    private const val FILE = "beyond_ui"
    private val GENERIC = listOf("Crack", "Beyonder", "Melómano", "Máquina", "Estrella")

    /** Counts changes, so the header redraws. */
    val flow = MutableStateFlow(0)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun custom(context: Context): String = prefs(context).getString("name_custom", "").orEmpty()

    fun get(context: Context): String {
        val p = prefs(context)
        val own = p.getString("name_custom", "").orEmpty()
        if (own.isNotBlank()) return own
        val account = p.getString("name_account", "").orEmpty()
        if (account.isNotBlank()) return account
        var generic = p.getString("name_generic", "").orEmpty()
        if (generic.isBlank()) {
            generic = GENERIC[java.util.Random().nextInt(GENERIC.size)]
            p.edit().putString("name_generic", generic).apply()
        }
        return generic
    }

    fun setCustom(context: Context, name: String) {
        prefs(context).edit().putString("name_custom", name.trim()).apply()
        flow.value = flow.value + 1
    }

    /** The linked account's name arrived (or changed): keep its first name. */
    fun onAccount(context: Context, fullName: String?) {
        val first = fullName.orEmpty().trim().split(" ").firstOrNull().orEmpty()
        if (first.isBlank()) return
        val p = prefs(context)
        if (p.getString("name_account", "") == first) return
        p.edit().putString("name_account", first).apply()
        flow.value = flow.value + 1
    }
}
