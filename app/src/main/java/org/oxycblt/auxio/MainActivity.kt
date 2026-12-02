/*
 * Copyright (c) 2021 Auxio Project
 * MainActivity.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.databinding.ActivityMainBinding
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.ui.AppStyle
import org.oxycblt.auxio.ui.BackgroundImage
import org.oxycblt.auxio.ui.FadeImageDrawable
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.util.isNight
import org.oxycblt.auxio.util.systemBarInsetsCompat
import timber.log.Timber as L

/**
 * Auxio's single [AppCompatActivity].
 *
 * @author Alexander Capehart (OxygenCobalt)
 *
 * TODO: Add error screens
 * TODO: Custom language support
 * TODO: Use proper material attributes (Not the weird dimen attributes I currently have)
 * TODO: Migrate to material animation system
 * TODO: Unit testing
 * TODO: Fix UID naming
 * TODO: Leverage FlexibleListAdapter more in dialogs (Disable item anims)
 * TODO: Improve multi-threading support in shared objects
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val playbackModel: PlaybackViewModel by viewModels()
    @Inject lateinit var uiSettings: UISettings
    @Inject lateinit var musicRepository: org.oxycblt.auxio.music.MusicRepository

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // The user allowed deleting a song: look at the library again.
        if (requestCode == 0xDE1 && resultCode == android.app.Activity.RESULT_OK) {
            musicRepository.requestIndex(true)
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        // The layouts are built from fixed blocks: past 1.15x the system font size stops growing here.
        val config = newBase.resources.configuration
        if (config.fontScale > 1.15f) {
            val capped = android.content.res.Configuration(config).apply { fontScale = 1.15f }
            super.attachBaseContext(newBase.createConfigurationContext(capped))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start loading the saved library now, in parallel with everything else.
        musicRepository.preload()
        setupTheme()
        // Inflate the views after setting up the theme so that the theme attributes are applied.
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupEdgeToEdge(binding.root)
        // Crossfade instead of a cut to black when the screen rotates.
        window.attributes =
            window.attributes.also {
                it.rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_CROSSFADE
            }
        setupBackgroundImage()
        org.oxycblt.auxio.playback.KeepAwake.init(this)
        org.oxycblt.auxio.music.youtube.YtPinned.start(this)
        lifecycleScope.launch {
            org.oxycblt.auxio.playback.KeepAwake.mode.collect { mode ->
                if (mode == org.oxycblt.auxio.playback.KeepAwake.OFF) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        val screenOff =
            object : android.content.BroadcastReceiver() {
                override fun onReceive(context: android.content.Context?, intent: Intent?) {
                    org.oxycblt.auxio.playback.KeepAwake.onScreenOff()
                }
            }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            screenOff,
            android.content.IntentFilter(Intent.ACTION_SCREEN_OFF),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lifecycle.addObserver(
            object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                    try {
                        unregisterReceiver(screenOff)
                    } catch (e: Exception) {}
                    if (isFinishing) org.oxycblt.auxio.playback.KeepAwake.onAppClosed()
                }
            }
        )
        L.d("Activity created")
    }

    override fun onResume() {
        super.onResume()

        startService(
            Intent(this, AuxioService::class.java)
                .setAction(AuxioService.ACTION_START)
                .putExtra(AuxioService.INTENT_KEY_START_ID, IntegerTable.START_ID_ACTIVITY)
        )

        if (!startIntentAction(intent)) {
            // No intent action to do, just restore the previously saved state.
            playbackModel.playDeferred(DeferredPlayback.RestoreState(false))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startIntentAction(intent)
    }

    private fun setupTheme() {
        // Apply the theme configuration.
        AppCompatDelegate.setDefaultNightMode(uiSettings.theme)
        // Apply the color scheme. The black theme requires it's own set of themes since
        // it's not possible to modify the themes at run-time.
        val style = uiSettings.style
        if (style != AppStyle.CLASSIC) {
            // A style brings its own colors, with a light and a dark version.
            L.d("Applying style $style")
            setTheme(style.theme)
        } else if (isNight && uiSettings.useBlackTheme) {
            L.d("Applying black theme [accent ${uiSettings.accent}]")
            setTheme(uiSettings.accent.blackTheme)
        } else {
            L.d("Applying normal theme [accent ${uiSettings.accent}]")
            setTheme(uiSettings.accent.theme)
        }

        if (BackgroundImage.exists(this)) {
            // Make the screens transparent so the custom background image shows through.
            theme.applyStyle(R.style.ThemeOverlay_Auxio_CustomBackground, true)
        }
    }

    private fun setupBackgroundImage() {
        // The optional custom image is drawn as the window background, with the screens made
        // transparent so it shows through. It is decoded off the main thread so it never slows
        // down startup.
        if (!BackgroundImage.exists(this)) return
        val file = BackgroundImage.file(this)
        val strength =
            when (uiSettings.backgroundFade) {
                0 -> 0.5f
                2 -> 0.9f
                else -> 0.7f
            }
        val surface = MaterialColors.getColor(this, MR.attr.colorSurface, Color.BLACK)
        val stamp = file.lastModified()
        backgroundCache
            ?.takeIf { it.stamp == stamp }
            ?.let {
                // Already decoded (e.g. the screen was rotated): apply it right away so the
                // window is never blank.
                applyBackground(it.bitmap, strength, surface)
                return
            }
        lifecycleScope.launch {
            val bitmap =
                withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }
                    ?: return@launch
            backgroundCache = CachedBackground(stamp, bitmap)
            applyBackground(bitmap, strength, surface)
        }
    }

    private fun applyBackground(bitmap: Bitmap, strength: Float, surface: Int) {
        window.setBackgroundDrawable(
            LayerDrawable(
                arrayOf<Drawable>(
                    ColorDrawable(surface),
                    FadeImageDrawable(bitmap, strength),
                    ColorDrawable(ColorUtils.setAlphaComponent(surface, 0x80)),
                )
            )
        )
    }

    private fun setupEdgeToEdge(contentView: View) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        contentView.setOnApplyWindowInsetsListener { view, insets ->
            // Automatically inset the view to the left/right, as component support for
            // these insets are highly lacking.
            val bars = insets.systemBarInsetsCompat
            view.updatePadding(left = bars.left, right = bars.right)
            insets
        }
    }

    /**
     * Transform an [Intent] given to [MainActivity] into a [DeferredPlayback] that can be used in
     * the playback system.
     *
     * @param intent The (new) [Intent] given to this [MainActivity], or null if there is no intent.
     * @return true If the analogous [DeferredPlayback] to the given [Intent] was started, false
     *   otherwise.
     */
    private fun startIntentAction(intent: Intent?): Boolean {
        if (intent == null) {
            // Nothing to do.
            L.d("No intent to handle")
            return false
        }

        if (intent.getBooleanExtra(KEY_INTENT_USED, false)) {
            // Don't commit the action, but also return that the intent was applied.
            // This is because onStart can run multiple times, and thus we really don't
            // want to return false and override the original delayed action with a
            // RestoreState action.
            L.d("Already used this intent")
            return true
        }
        intent.putExtra(KEY_INTENT_USED, true)

        val action =
            when (intent.action) {
                Intent.ACTION_VIEW -> DeferredPlayback.Open(intent.data ?: return false)
                Auxio.INTENT_KEY_SHORTCUT_SHUFFLE -> DeferredPlayback.ShuffleAll
                else -> {
                    L.w("Unexpected intent ${intent.action}")
                    return false
                }
            }
        L.d("Translated intent to $action")
        playbackModel.playDeferred(action)
        return true
    }

    private companion object {
        const val KEY_INTENT_USED = BuildConfig.APPLICATION_ID + ".key.FILE_INTENT_USED"

        /** The decoded custom background, kept so rotating the screen can reuse it. */
        @Volatile private var backgroundCache: CachedBackground? = null
    }
}


private class CachedBackground(val stamp: Long, val bitmap: Bitmap)
