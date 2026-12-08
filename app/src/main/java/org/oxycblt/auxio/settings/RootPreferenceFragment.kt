/*
 * Copyright (c) 2021 Auxio Project
 * RootPreferenceFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.transition.MaterialFadeThrough
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.settings.ui.WrappedDialogPreference
import org.oxycblt.auxio.util.navigateSafe
import timber.log.Timber as L

/**
 * The [PreferenceFragmentCompat] that displays the root settings list.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class RootPreferenceFragment : BasePreferenceFragment(R.xml.preferences_root) {
    private val musicModel: MusicViewModel by activityViewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enterTransition = MaterialFadeThrough()
        returnTransition = MaterialFadeThrough()
        exitTransition = MaterialFadeThrough()
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Statistics of what you listen to, by month and by year.
        if (preferenceScreen.findPreference<Preference>("beyond_stats") == null) {
            val ready = org.oxycblt.auxio.stats.ListenLog.pendingMonth(requireContext())
            preferenceScreen.addPreference(
                Preference(requireContext()).apply {
                    key = "beyond_stats"
                    title = "Estadísticas"
                    summary =
                        if (ready != null) {
                            "Tu resumen de " +
                                org.oxycblt.auxio.stats.StatsDialog.monthLabel(ready.first, ready.second) +
                                " está listo"
                        } else {
                            "Lo que escuchas, por mes y por año"
                        }
                    isIconSpaceReserved = false
                    setOnPreferenceClickListener {
                        org.oxycblt.auxio.stats.StatsDialog.show(requireActivity())
                        summary = "Lo que escuchas, por mes y por año"
                        true
                    }
                }
            )
        }
        // DJ: how much it talks, how loud, voice test.
        if (preferenceScreen.findPreference<Preference>("beyond_dj") == null) {
            preferenceScreen.addPreference(
                Preference(requireContext()).apply {
                    key = "beyond_dj"
                    title = "DJ"
                    summary = org.oxycblt.auxio.dj.DjSettings.summary(requireContext())
                    isIconSpaceReserved = false
                    setOnPreferenceClickListener {
                        org.oxycblt.auxio.dj.DjSettings.open(requireActivity())
                        true
                    }
                }
            )
        }
        // The welcome tour can be seen again from here.
        if (preferenceScreen.findPreference<Preference>("beyond_replay_tour") == null) {
            preferenceScreen.addPreference(
                Preference(requireContext()).apply {
                    key = "beyond_replay_tour"
                    title = "Ver la guía otra vez"
                    summary = "Repite el tour de bienvenida"
                    isIconSpaceReserved = false
                    setOnPreferenceClickListener {
                        org.oxycblt.auxio.home.OnboardingDialog.replay(requireActivity())
                        true
                    }
                }
            )
        }
        // Our own entries get their own section at the top, instead of hanging at the end under "Biblioteca".
        if (preferenceScreen.findPreference<Preference>("beyond_cat") == null) {
            val screen = preferenceScreen
            val mine = listOf("beyond_stats", "beyond_dj", "beyond_replay_tour").mapNotNull { screen.findPreference<Preference>(it) }
            val others = (0 until screen.preferenceCount).map { screen.getPreference(it) }.filter { it !in mine }
            screen.removeAll()
            val category =
                androidx.preference.PreferenceCategory(requireContext()).apply {
                    key = "beyond_cat"
                    title = "Beyond Player"
                    isIconSpaceReserved = false
                }
            screen.addPreference(category)
            mine.forEach { category.addPreference(it) }
            others.forEach { screen.addPreference(it) }
        }
    }

    override fun onOpenDialogPreference(preference: WrappedDialogPreference) {
        when (preference.key) {
            getString(R.string.set_key_music_dirs) -> {
                findNavController()
                    .navigateSafe(RootPreferenceFragmentDirections.musicLocationsSettings())
            }
        }
    }

    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        // Hook generic preferences to their specified preferences
        // TODO: These seem like good things to put into a side navigation view, if I choose to
        //  do one.
        when (preference.key) {
            getString(R.string.set_key_ui) -> {
                L.d("Navigating to UI preferences")
                findNavController().navigateSafe(RootPreferenceFragmentDirections.uiPreferences())
            }
            getString(R.string.set_key_personalize) -> {
                L.d("Navigating to personalization preferences")
                findNavController()
                    .navigateSafe(RootPreferenceFragmentDirections.personalizePreferences())
            }
            getString(R.string.set_key_music) -> {
                L.d("Navigating to music preferences")
                findNavController()
                    .navigateSafe(RootPreferenceFragmentDirections.musicPreferences())
            }
            getString(R.string.set_key_audio) -> {
                L.d("Navigating to audio preferences")
                findNavController().navigateSafe(RootPreferenceFragmentDirections.audioPeferences())
            }
            getString(R.string.set_key_reindex) -> musicModel.refresh()
            getString(R.string.set_key_rescan) -> musicModel.rescan()
            else -> return super.onPreferenceTreeClick(preference)
        }

        return true
    }
}
