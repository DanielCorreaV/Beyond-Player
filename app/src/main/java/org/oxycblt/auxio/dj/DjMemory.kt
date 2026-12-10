/*
 * Copyright (c) 2026 Beyond Player
 * DjMemory.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.dj

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build

/**
 * The DJ and the memory of the phone. When the system says it is running short (a game opens, say) the voice engine is freed (it starts
 * again by itself the next time a comment is needed), and what the app knows about its own memory and about how it last ended is written to the
 * DJ log (logcat tag BeyondDJ), to find out why the system closed it.
 */
object DjMemory {
    @Volatile private var app: Application? = null

    private var logFile: java.io.File? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var beating = false
    private val beat =
        object : Runnable {
            override fun run() {
                if (DjVoice.state != 0) {
                    snapshot("latido")
                    handler.postDelayed(this, 30000L)
                } else {
                    beating = false
                }
            }
        }

    /** While the DJ is on the air, writes the memory state every 30 seconds (it is what is left of the minutes before a closing). */
    fun startBeat() {
        if (beating) return
        beating = true
        handler.postDelayed(beat, 30000L)
    }

    /** Keeps the DJ log in a file, because the system log is flooded (by a game, for instance) and loses it. */
    fun persist(line: String) {
        val f = logFile ?: return
        try {
            synchronized(this) {
                f.appendText(line + "\n")
                if (f.length() > 60000L) f.writeText(f.readLines().takeLast(150).joinToString("\n") + "\n")
            }
        } catch (e: Exception) {
            // Only a log.
        }
    }

    /** The end of the log of the previous run, written again to the system log (what happened before it closed). */
    private fun replayPrevious(f: java.io.File) {
        try {
            if (!f.exists()) return
            val lines = f.readLines().takeLast(40)
            if (lines.isEmpty()) return
            android.util.Log.d("BeyondDJ", "---- antes del cierre (registro de la sesión anterior) ----")
            for (l in lines) android.util.Log.d("BeyondDJ", "  " + l)
            android.util.Log.d("BeyondDJ", "---- fin del registro anterior ----")
        } catch (e: Exception) {
            // Only a log.
        }
    }

    fun install(application: Application) {
        app = application
        val f = java.io.File(application.filesDir, "dj_log.txt")
        replayPrevious(f)
        logFile = f
        logLastExit(application)
    }

    /** The system asks apps to give memory back ([level] of ComponentCallbacks2). */
    fun trim(level: Int) {
        // 10 and 15: the system is short of memory while the app runs (it plays music); 40 and up: the app is in the background.
        // 20 (the screen of the app is hidden) is left alone: it happens all the time while music plays.
        DjVoice.log("el sistema pide memoria: nivel " + level + ", la app es: " + importance() + ", DJ estado " + DjVoice.state)
        if (level == 10 || level == 15 || level >= 40) {
            snapshot("nivel " + level)
            DjVoice.releaseEngine()
        }
    }

    /** How the system sees the app now: foreground service (protected), or cached (the first to be closed). */
    fun importance(): String {
        val i = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(i)
        val name =
            when (i.importance) {
                100 -> "primer plano"
                125 -> "servicio en primer plano"
                150 -> "primer plano dormido"
                200 -> "visible"
                230 -> "perceptible"
                300 -> "servicio"
                400 -> "EN CACHE (desechable)"
                else -> "otra"
            }
        return name + " [" + i.importance + "]"
    }

    /** One line in the DJ log with the memory the app uses and what is free in the system. */
    fun snapshot(why: String) {
        val a = app ?: return
        try {
            val am = a.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val pss = am.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid())).firstOrNull()?.totalPss ?: 0
            val rt = Runtime.getRuntime()
            val java = (rt.totalMemory() - rt.freeMemory()) / 1048576
            DjVoice.log(
                "memoria (" + why + "): app " + pss / 1024 + " MB (java " + java + " MB), libre en el sistema " +
                    info.availMem / 1048576 + " MB" + (if (info.lowMemory) " [BAJA]" else "") + ", el sistema la ve: " + importance()
            )
        } catch (e: Exception) {
            // Only a log line.
        }
    }

    /** Why the app was closed last time (Android 11 and up): low memory, a crash, the user... */
    private fun logLastExit(a: Application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = a.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            for (e in am.getHistoricalProcessExitReasons(null, 0, 3)) {
                val reason =
                    when (e.reason) {
                        1 -> "salió por sí misma"
                        2 -> "señal del sistema"
                        3 -> "POCA MEMORIA (cerrada por el sistema)"
                        4 -> "CRASH"
                        5 -> "CRASH nativo"
                        6 -> "ANR (no respondía)"
                        7 -> "fallo al iniciar"
                        9 -> "uso excesivo de recursos"
                        10 -> "cerrada por el usuario"
                        11 -> "detenida por el usuario"
                        else -> "otra (" + e.reason + ")"
                    }
                val at = java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(e.timestamp))
                DjVoice.log(
                    "último cierre " + at + ": " + reason + ", " + e.description.orEmpty() + ", memoria " + e.pss / 1024 + " MB"
                )
            }
        } catch (ex: Exception) {
            // Only a log line.
        }
    }
}
