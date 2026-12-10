/*
 * Copyright (c) 2021 Auxio Project
 * HomeFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home

import android.annotation.SuppressLint
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.view.View
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.MenuCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.LifecycleOwner
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.R as MR
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayoutMediator
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentHomeBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.detail.Show
import org.oxycblt.auxio.home.list.AlbumListFragment
import org.oxycblt.auxio.home.list.ArtistListFragment
import org.oxycblt.auxio.home.list.GenreListFragment
import org.oxycblt.auxio.home.list.PlaylistListFragment
import org.oxycblt.auxio.home.list.SongListFragment
import org.oxycblt.auxio.home.tabs.NamedTabStrategy
import org.oxycblt.auxio.home.tabs.Tab
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.SelectionFragment
import org.oxycblt.auxio.list.menu.Menu
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.PlaylistDecision
import org.oxycblt.auxio.music.PlaylistMessage
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.PlaybackDecision
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.ui.DiscSpinner
import org.oxycblt.auxio.ui.AppStyle
import org.oxycblt.auxio.ui.FadingToolbarOffsetListener
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.util.collect
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.dampen
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.IndexingProgress
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.playlist.m3u.M3U
import timber.log.Timber as L

/**
 * The starting [SelectionFragment] of Auxio. Shows the user's music library and enables navigation
 * to other views.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class HomeFragment : SelectionFragment<FragmentHomeBinding>() {
    override val listModel: ListViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    @Inject lateinit var uiSettings: UISettings
    @Inject lateinit var recentSongs: RecentSongs
    @Inject lateinit var musicSettings: org.oxycblt.auxio.music.MusicSettings
    private var discSpinner: DiscSpinner? = null
    private var storagePermissionLauncher: ActivityResultLauncher<String>? = null
    private var getContentLauncher: ActivityResultLauncher<String>? = null
    private var pendingImportTarget: Playlist? = null
    /** The page of the pager the user was on, to go back to it when Home comes back. */
    private var lastPage = 3
    private var pageRestored = false
    private var childTiming = false



    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enterTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true)
        returnTransition = MaterialSharedAxis(MaterialSharedAxis.Z, false)
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true)
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.Z, false)
    }

    override fun onCreateBinding(inflater: LayoutInflater): FragmentHomeBinding {
        val t = android.os.SystemClock.elapsedRealtime()
        val made = FragmentHomeBinding.inflate(inflater)
        L.d("Home inflate: ${android.os.SystemClock.elapsedRealtime() - t} ms")
        return made
    }

    override fun getSelectionToolbar(binding: FragmentHomeBinding) = binding.homeSelectionToolbar

    @SuppressLint("ClickableViewAccessibility")
    override fun onBindingCreated(binding: FragmentHomeBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        val startedAt = android.os.SystemClock.elapsedRealtime()
        var lastLap = startedAt
        val lap = { name: String ->
            val now = android.os.SystemClock.elapsedRealtime()
            L.d("Home lap $name: ${now - lastLap} ms")
            lastLap = now
        }
        lap("super")


        // Have to set up the permission launcher before the view is shown
        storagePermissionLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {
                musicModel.refresh()
            }

        getContentLauncher =
            registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) {
                    L.w("No URI returned from file picker")
                    return@registerForActivityResult
                }

                L.d("Received playlist URI $uri")
                musicModel.importPlaylist(uri, pendingImportTarget)
            }

        lap("launchers")
        // --- UI SETUP ---

        if (uiSettings.style == AppStyle.CLASSIC) {
            binding.homeAppbar.addOnOffsetChangedListener(
                FadingToolbarOffsetListener(binding.homeToolbar, binding.homeContent)
            )
        } else {
            setupStickyHeader(binding)
            setupStatusPlate(binding)
            if (uiSettings.style == AppStyle.NEON || uiSettings.style == AppStyle.POP)
                setupNeonTitle(binding)
            // The header says hello: logo, "HOLA, NAME" and a greeting by the hour (see refreshHello).
            refreshHello(binding)
            viewLifecycleOwner.lifecycleScope.launch { UserName.flow.collect { refreshHello(binding) } }
        }
        lap("header style")
        binding.homeNormalToolbar.apply {
            setOnMenuItemClickListener(this@HomeFragment)
            MenuCompat.setGroupDividerEnabled(menu, true)
            // The overflow button is the account button: Cuenta, Configuración, Acerca de...
            // The overflow button is the account button: Cuenta, Configuración, Acerca de...
            if (menu.findItem(R.id.action_yt_account) == null) {
                menu.add(android.view.Menu.NONE, R.id.action_yt_account, 0, "Perfil")
            }
            // Icons for the profile menu; "Ordenar" now lives here (it was a button beside the search icon).
            menu.findItem(R.id.action_yt_account)?.setIcon(R.drawable.ic_beyond_person)
            menu.findItem(R.id.action_sort)?.apply {
                setIcon(R.drawable.ic_beyond_sort)
                setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            }
            menu.findItem(R.id.action_settings)?.setIcon(R.drawable.ic_beyond_settings)
            menu.findItem(R.id.action_about)?.setIcon(R.drawable.ic_beyond_info)
            // The DJ lives in the Explore tab; its settings are in Configuracion > DJ.
            // (this also rebuilds the buttons, so the new item is in the menu)
            setOverflowIconResource(R.drawable.ic_account_24)
            // The photo of the linked account replaces the icon, and follows account changes.
            val toolbar = this
            viewLifecycleOwner.lifecycleScope.launch {
                org.oxycblt.auxio.music.youtube.YtSession.profiles.collect {
                    showAccountIcon(toolbar)
                    // The name of the account becomes the name in the greeting (and is remembered).
                    val session = org.oxycblt.auxio.music.youtube.YtSession
                    UserName.onAccount(requireContext(), session.accounts().getOrNull(session.activeIndex())?.name)
                }
            }

        }

        lap("toolbar")
        binding.homePager.apply {
            // Update HomeViewModel whenever the user swipes through the ViewPager.
            // This would be implemented in HomeFragment itself, but OnPageChangeCallback
            // is an object for some reason.
            registerOnPageChangeCallback(
                object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageSelected(position: Int) {
                        lastPage = position
                        // Also checked after every page change (the glitch shows up when you land on the page).
                        view?.postDelayed({ if (view != null) checkPageMatches() }, 120)
                        if (pageRestored) {
                            try {
                                requireContext().getSharedPreferences("beyond_ui", 0).edit()
                                    .putInt("home_page", position).apply()
                            } catch (e: Exception) {
                                // Not remembered this time.
                            }
                        }
                        if (position < 3) {
                            // Explore, Account and Favorites are not music tabs: only their scroll view matters.
                            requireBinding().homeAppbar.liftOnScrollTargetViewId =
                                if (position == 0) R.id.home_explore_recycler
                                else if (position == 1) R.id.home_account_recycler
                                else R.id.home_favorites_recycler
                        } else {
                            homeModel.synchronizeTabPosition(position - 3)
                            updateCurrentTab(homeModel.currentTabType.value)
                        }
                    }
                }
            )

            // ViewPager2 will nominally consume window insets, which will then break the window
            // insets applied to the indexing view before API 30. Fix this by overriding the
            // listener with a non-consuming listener.
            setOnApplyWindowInsetsListener { _, insets -> insets }

            // We know that there will only be a fixed amount of tabs, so we manually set this
            // limit to the maximum amount possible. This will prevent the tab ripple from
            // bugging out due to dynamically inflating each fragment, at the cost of slower
            // debug UI performance.
            // Only the page on screen and its neighbours: every page alive made coming back to Home slow.
            offscreenPageLimit = androidx.viewpager2.widget.ViewPager2.OFFSCREEN_PAGE_LIMIT_DEFAULT


            dampen()
        }

        lap("pager callbacks")
        binding.homeNowPlay.setOnClickListener { playbackModel.togglePlaying() }


        // Swiping the tab bar up or down (see tabPivot) opens/closes the top section.
        // A little room under the last row of the top section.
        binding.homeHeaderBody.setPadding(
            binding.homeHeaderBody.paddingLeft,
            binding.homeHeaderBody.paddingTop,
            binding.homeHeaderBody.paddingRight,
            (16 * resources.displayMetrics.density).toInt(),
        )

        // Tapping the tab you are already on opens/closes the top section at once.
        var headerCollapsed = false
        binding.homeAppbar.addOnOffsetChangedListener { bar, offset ->
            headerCollapsed = bar.totalScrollRange > 0 && offset <= -bar.totalScrollRange + 2
        }
        binding.homeTabs.addOnTabSelectedListener(
            object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}

                override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}

                override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {
                    binding.homeAppbar.setExpanded(headerCollapsed, true)
                }
            }
        )
        binding.homeNowContinue.setOnClickListener { playbackModel.togglePlaying() }

        // Further initialization must be done in the function that also handles
        // re-creating the ViewPager.
        lap("listeners")
        setupPager(binding)
        lap("setupPager")

        // --- VIEWMODEL SETUP ---
        collect(homeModel.recreateTabs.flow, ::handleRecreate)
        collect(homeModel.chooseMusicLocations.flow, ::handleChooseFolders)
        collectImmediately(homeModel.currentTabType, ::updateCurrentTab)
        collect(detailModel.toShow.flow, ::handleShow)
        collect(listModel.menu.flow, ::handleMenu)
        collectImmediately(listModel.selected, ::updateSelection)
        collectImmediately(musicModel.indexingState, ::updateIndexerState)
        collect(musicModel.playlistDecision.flow, ::handlePlaylistDecision)
        collectImmediately(musicModel.playlistMessage.flow, ::handlePlaylistMessage)
        collect(playbackModel.playbackDecision.flow, ::handlePlaybackDecision)
        collectImmediately(playbackModel.song, ::updateNowCard)
        collectImmediately(playbackModel.isPlaying, ::updateNowCardPlaying)
        lap("collectors")
        setupNeonDashboard(binding)
        lap("dashboard")
        // First-run tour: its last step asks to open the account tab or the music folders.
        requireActivity().supportFragmentManager.setFragmentResultListener(
            OnboardingDialog.RESULT,
            viewLifecycleOwner,
        ) { _, result ->
            when (result.getString("go")) {
                "account" -> binding.homePager.setCurrentItem(1, true)
                "explore" -> binding.homePager.setCurrentItem(0, true)
                "folders" -> homeModel.startChooseMusicLocations()
            }
        }
        // The account window can ask to bring the YouTube playlists again at any time.
        requireActivity().supportFragmentManager.setFragmentResultListener(
            "yt_import_now",
            viewLifecycleOwner,
        ) { _, _ ->
            importYouTubeLists()
        }
        binding.root.post { if (isAdded) OnboardingDialog.showIfNeeded(requireActivity()) }
        // A finished download batch that the library cannot see: say so.
        viewLifecycleOwner.lifecycleScope.launch {
            org.oxycblt.auxio.music.youtube.YtDownloadService.queueState.collect { s ->
                if (s.done > 0 && s.active.isEmpty() && !downloadsVisible()) warnDownloadFolder()
            }
        }
        // Signing in to YouTube Music: offer to bring the user's saved playlists.
        run {
            var wasLoggedIn = org.oxycblt.auxio.music.youtube.YtSession.isLoggedIn
            viewLifecycleOwner.lifecycleScope.launch {
                org.oxycblt.auxio.music.youtube.YtSession.loggedIn.collect { now ->
                    if (now && !wasLoggedIn) offerYouTubeImport()
                    wasLoggedIn = now
                }
            }
        }
        run {
            val main = android.os.Looper.getMainLooper().thread
            val from = android.os.SystemClock.elapsedRealtime()
            Thread {
                    while (android.os.SystemClock.elapsedRealtime() - from < 0) {
                        Thread.sleep(40)
                        val frames =
                            main.stackTrace
                                .filter {
                                    it.className.startsWith("org.oxycblt") ||
                                        it.className.startsWith("coil") ||
                                        it.className.startsWith("androidx.recyclerview") ||
                                        it.className.startsWith("androidx.viewpager2") ||
                                        it.className.startsWith("com.google.android.material")
                                }
                                .take(7)
                                .joinToString(" < ") {
                                    it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber
                                }
                        val top = main.stackTrace.firstOrNull()
                        android.util.Log.d(
                            "HomeProf",
                            "+${android.os.SystemClock.elapsedRealtime() - from} | ${top?.className?.substringAfterLast('.')}.${top?.methodName} | $frames",
                        )
                    }
                }
                .start()
        }
        if (!childTiming) {
            childTiming = true
            val born = HashMap<androidx.fragment.app.Fragment, Long>()
            childFragmentManager.registerFragmentLifecycleCallbacks(
                object : androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                    override fun onFragmentPreAttached(
                        fm: androidx.fragment.app.FragmentManager,
                        f: androidx.fragment.app.Fragment,
                        context: android.content.Context,
                    ) {
                        born[f] = android.os.SystemClock.elapsedRealtime()
                    }

                    override fun onFragmentViewCreated(
                        fm: androidx.fragment.app.FragmentManager,
                        f: androidx.fragment.app.Fragment,
                        v: android.view.View,
                        savedInstanceState: Bundle?,
                    ) {
                        val t = born[f] ?: return
                        L.d(
                            "Home page ${f.javaClass.simpleName}: view created ${android.os.SystemClock.elapsedRealtime() - t} ms after attach"
                        )
                    }

                    override fun onFragmentResumed(
                        fm: androidx.fragment.app.FragmentManager,
                        f: androidx.fragment.app.Fragment,
                    ) {
                        val t = born[f] ?: return
                        L.d(
                            "Home page ${f.javaClass.simpleName}: resumed ${android.os.SystemClock.elapsedRealtime() - t} ms after attach"
                        )
                    }
                },
                false,
            )
        }

        androidx.core.view.OneShotPreDrawListener.add(binding.root) {
            L.d("Home first frame: ${android.os.SystemClock.elapsedRealtime() - startedAt} ms after the start")
        }
        binding.root.post {
            L.d("Home: view ready in ${android.os.SystemClock.elapsedRealtime() - startedAt} ms")
        }
    }

    private fun refreshHello(binding: FragmentHomeBinding) {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val greeting =
            getString(
                when {
                    hour in 5..11 -> R.string.lbl_greet_morning
                    hour in 12..18 -> R.string.lbl_greet_afternoon
                    else -> R.string.lbl_greet_night
                }
            )
        val name = UserName.get(requireContext())
        binding.homeNormalToolbar.setHello(R.drawable.beyond_logo, "HOLA, " + name.uppercase(), greeting)
    }

    private fun setupNeonTitle(binding: FragmentHomeBinding) {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        // Only "Beyond" (the whole name did not fit), with the logo before it.
        binding.homeNormalToolbar.title = "Beyond"
        binding.homeNormalToolbar.setTitleIcon(R.drawable.beyond_logo)
        binding.homeNormalToolbar.subtitle =
            getString(
                when {
                    hour < 12 -> R.string.lbl_greet_morning
                    hour < 19 -> R.string.lbl_greet_afternoon
                    else -> R.string.lbl_greet_night
                }
            )
    }

    private fun setupStatusPlate(binding: FragmentHomeBinding) {
        val root = binding.root
        val plate =
            android.view.View(requireContext()).apply {
                setBackgroundColor(MaterialColors.getColor(root, MR.attr.colorSurface))
                outlineProvider = null
                elevation = 16f * resources.displayMetrics.density
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams =
                    androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            0,
                        )
                        .apply { gravity = android.view.Gravity.TOP }
            }
        root.addView(plate)
        val fit = {
            val inset =
                androidx.core.view.ViewCompat.getRootWindowInsets(root)
                    ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                    ?.top ?: 0
            // Only the part of the status bar that lies inside this view: on phones where the app
            // starts below the status bar there is nothing to cover.
            val at = IntArray(2)
            root.getLocationOnScreen(at)
            val top = (inset - at[1]).coerceAtLeast(0)
            if (plate.layoutParams.height != top) {
                plate.layoutParams.height = top
                plate.requestLayout()
            }
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        root.post { fit() }
    }

    private fun setupStickyHeader(binding: FragmentHomeBinding) {
        // The now playing card scrolls away; the toolbar (app title) and tabs stay pinned below it,
        // on a translucent plate so the title stands out over the background image.
        val surface = MaterialColors.getColor(binding.root, MR.attr.colorSurface)
        binding.homeToolbar.setBackgroundColor(surface)
        // Also cover the status bar area, so the card never shows behind it.
        binding.homeAppbar.statusBarForeground = ColorDrawable(surface)
        // Cancel the header's scroll for the toolbar so it stays at the top of the screen.
        binding.homeAppbar.addOnOffsetChangedListener { _, offset ->
            binding.homeToolbar.translationY = -offset.toFloat()
        }
    }

    private fun setupPopHero(binding: FragmentHomeBinding) {
        binding.homePopHero.isVisible = true
        val context = requireContext()
        var mode = 0
        var discover: Song? = null
        // Modes: 0 = resume, 1 = discover, 2 = shuffle. Resume/discover are skipped when empty.
        fun resumeSong(): Song? = musicModel.findSongs(recentSongs.load()).firstOrNull()
        fun discoverSong(): Song? {
            if (discover == null) discover = homeModel.songList.value.randomOrNull()
            return discover
        }
        fun available(m: Int) =
            when (m) {
                0 -> resumeSong() != null
                1 -> discoverSong() != null
                else -> true
            }
        lateinit var action: () -> Unit
        fun render() {
            if (!available(mode)) mode = 2
            val card = binding.homePopHeroCard
            val withCover = mode != 2
            binding.homePopBlobA.isVisible = !withCover
            binding.homePopBlobB.isVisible = !withCover
            binding.homePopHeroCover.isVisible = withCover
            binding.homePopHeroSub.isVisible = withCover
            val song =
                when (mode) {
                    0 -> resumeSong()
                    1 -> discoverSong()
                    else -> null
                }
            when (mode) {
                0 -> {
                    card.setCardBackgroundColor(0xFF3DD5F3.toInt())
                    binding.homePopHeroLabel.setText(R.string.lbl_pop_resume_label)
                    binding.homePopPlay.setText(R.string.lbl_pop_resume_play)
                }
                1 -> {
                    card.setCardBackgroundColor(0xFFFF8FB8.toInt())
                    binding.homePopHeroLabel.setText(R.string.lbl_pop_discover_label)
                    binding.homePopPlay.setText(R.string.lbl_pop_discover_play)
                }
                else -> {
                    card.setCardBackgroundColor(0xFFFFD84D.toInt())
                    binding.homePopHeroLabel.setText(R.string.lbl_pop_hero_label)
                    binding.homePopHeroTitle.setText(R.string.lbl_pop_hero_title)
                    binding.homePopPlay.setText(R.string.lbl_pop_hero_play)
                }
            }
            if (song != null) {
                binding.homePopHeroTitle.text = song.name.resolve(context)
                binding.homePopHeroSub.text = song.artists.resolveNames(context)
                binding.homePopHeroCover.bind(song)
            }
            binding.homePopHeroDots.text =
                (0..2).joinToString(" ") { if (it == mode) "\u25CF" else "\u25CB" }
            action = {
                when (mode) {
                    0,
                    1 -> song?.let { playbackModel.play(it, homeModel.playWith) }
                    else -> playbackModel.shuffleAll()
                }
            }
        }
        fun step(delta: Int) {
            var next = mode
            repeat(3) {
                next = (next + delta + 3) % 3
                if (available(next)) {
                    mode = next
                    render()
                    return
                }
            }
        }
        val detector =
            android.view.GestureDetector(
                context,
                object : android.view.GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: android.view.MotionEvent) = true

                    override fun onSingleTapUp(e: android.view.MotionEvent): Boolean {
                        action()
                        return true
                    }

                    override fun onFling(
                        e1: android.view.MotionEvent?,
                        e2: android.view.MotionEvent,
                        velocityX: Float,
                        velocityY: Float,
                    ): Boolean {
                        if (kotlin.math.abs(velocityX) < kotlin.math.abs(velocityY)) return false
                        step(if (velocityX < 0) 1 else -1)
                        return true
                    }
                },
            )
        binding.homePopHeroCard.setOnTouchListener { v, ev ->
            if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
            }
            detector.onTouchEvent(ev)
        }
        binding.homePopPlay.setOnClickListener { action() }
        // Start on "resume" when there is something to resume, otherwise on the shuffle card.
        mode = if (resumeSong() != null) 0 else 1
        render()
    }

    private fun setupNeonDashboard(binding: FragmentHomeBinding) {
        if (uiSettings.style == AppStyle.CLASSIC) return
        binding.homeNeonDash.isVisible = true
        if (uiSettings.style == AppStyle.POP) {
            setupPopHero(binding)
        }
        binding.homeSearchPill.setOnClickListener {
            findNavController().navigateSafe(HomeFragmentDirections.search())
        }
        addSortToPill(binding)
        binding.homeRecents.setRecycledViewPool(
            org.oxycblt.auxio.home.list.HomePools.of(requireActivity(), "recents")
        )
        binding.homeRecents.adapter = NeonRecentAdapter { song ->
            playbackModel.play(song, homeModel.playWith)
        }
        binding.homeLists.setRecycledViewPool(
            org.oxycblt.auxio.home.list.HomePools.of(requireActivity(), "lists")
        )
        binding.homeLists.layoutManager =
            GridLayoutManager(requireContext(), 2, GridLayoutManager.HORIZONTAL, false)
        binding.homeLists.adapter =
            NeonPlaylistAdapter(
                getString(R.string.lbl_favorites_playlist),
                when (uiSettings.style) {
                    AppStyle.VINYL -> VINYL_GRADIENTS
                    AppStyle.POP -> POP_GRADIENTS
                    else -> NEON_GRADIENTS
                },
                { musicModel.createPlaylist() },
            ) { playlist ->
                detailModel.showPlaylist(playlist)
            }
        collectImmediately(homeModel.playlistList, ::updateNeonLists)
        collectImmediately(playbackModel.song, ::updateNeonRecents)
    }

    private fun downloadsVisible(): Boolean {
        if (musicSettings.locationMode != org.oxycblt.auxio.music.locations.LocationMode.SAF) {
            return true
        }
        val target = listOf("Music", "BeyondPlayer")
        return musicSettings.safQuery.source.any { loc ->
            val parts = loc.path.components.components
            parts.size <= target.size && parts.indices.all { parts[it].equals(target[it], true) }
        }
    }

    private fun warnDownloadFolder() {
        val context = context ?: return
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val now = System.currentTimeMillis()
        if (prefs.getBoolean("dl_folder_mute", false)) return
        if (now - prefs.getLong("dl_folder_warned_at", 0L) < 24L * 3600 * 1000) return
        prefs.edit().putLong("dl_folder_warned_at", now).apply()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
            .setTitle("Tus descargas no aparecen en la biblioteca")
            .setMessage(
                "Se guardan en Música/BeyondPlayer, pero esa carpeta no está entre las carpetas de tu " +
                    "biblioteca. Añade la carpeta Música (o BeyondPlayer) para verlas aquí."
            )
            .setPositiveButton("Elegir carpeta") { _, _ -> homeModel.startChooseMusicLocations() }
            .setNegativeButton("Más tarde", null)
            .setNeutralButton("No avisar más") { _, _ ->
                prefs.edit().putBoolean("dl_folder_mute", true).apply()
            }
            .show()
    }

    private fun offerYouTubeImport() {
        val context = context ?: return
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        if (prefs.getBoolean("yt_import_offered", false)) return
        prefs.edit().putBoolean("yt_import_offered", true).apply()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
            .setTitle("¿Traer listas de YouTube Music?")
            .setMessage(
                "Elige cuáles de tus listas guardadas quieres traer. Se escuchan en streaming; no se descarga nada. " +
                    "Después puedes descargar lo que quieras."
            )
            .setPositiveButton("Elegir listas") { _, _ -> importYouTubeLists() }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    private fun importYouTubeLists() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            var failure: Throwable? = null
            val found =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        org.oxycblt.auxio.music.youtube.YtExplore
                            .page(
                                "FEmusic_liked_playlists",
                                java.io.File(context.cacheDir, "yt_explore"),
                                300,
                            )
                            .flatMap { it.items }
                            .filter { it.kind == org.oxycblt.auxio.music.youtube.ExploreKind.PLAYLIST }
                            .mapNotNull { item ->
                                val id = (item.playlistId ?: item.browseId)?.removePrefix("VL")
                                if (id.isNullOrEmpty() || id == "LM") null else item to id
                            }
                            .distinctBy { it.second }
                            .let { rest ->
                                // The liked songs come first: they are a list of the account too.
                                listOf(
                                    org.oxycblt.auxio.music.youtube.ExploreItem(
                                        org.oxycblt.auxio.music.youtube.ExploreKind.PLAYLIST,
                                        "Me gusta de YouTube Music",
                                        "Tus canciones con me gusta",
                                        "",
                                        null,
                                        browseId = "VLLM",
                                    ) to "LM"
                                ) + rest
                            }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        failure = e
                        android.util.Log.e("BeyondYT", "reading the playlists failed", e)
                        null
                    }
                }
            when {
                found == null ->
                    android.widget.Toast.makeText(
                            context,
                            "No se pudieron leer tus listas. Inténtalo más tarde. [" +
                                (failure?.let { it.javaClass.name + ": " + it.message.orEmpty().take(140) } ?: "") +
                                "]",
                            android.widget.Toast.LENGTH_LONG,
                        )
                        .show()
                found.isEmpty() ->
                    android.widget.Toast.makeText(
                            context,
                            "No encontré listas guardadas en tu cuenta.",
                            android.widget.Toast.LENGTH_LONG,
                        )
                        .show()
                else -> chooseYouTubeLists(found)
            }
        }
    }

    /** Lets the user tick which of their YouTube Music playlists to bring. */
    private fun chooseYouTubeLists(
        found: List<Pair<org.oxycblt.auxio.music.youtube.ExploreItem, String>>
    ) {
        val context = context ?: return
        val model = musicModel
        PlaylistPickerSheet.show(requireActivity(), found) { ids ->
            val links = ids.map { "https://music.youtube.com/playlist?list=" + it }
            if (links.isNotEmpty()) model.importFromYouTube(links.joinToString("\n"))
        }
        if (context != null) return
        val names =
            found
                .map { (item, _) ->
                    if (item.subtitle.isBlank()) item.title else item.title + " · " + item.subtitle
                }
                .toTypedArray()
        val checked = BooleanArray(found.size)
        val dialog =
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle("Elige las listas que quieres traer")
                .setMultiChoiceItems(names, checked) { _, index, on -> checked[index] = on }
                .setPositiveButton("Traer") { _, _ ->
                    val links =
                        found
                            .filterIndexed { index, _ -> checked[index] }
                            .map { "https://music.youtube.com/playlist?list=" + it.second }
                    if (links.isNotEmpty()) {
                        musicModel.importFromYouTube(links.joinToString("\n"))
                    }
                }
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Marcar todas", null)
                .create()
        dialog.show()
        // Set after show() so the button toggles the ticks without closing the dialog.
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { btn ->
            val on = checked.any { !it }
            for (index in checked.indices) {
                checked[index] = on
                dialog.listView.setItemChecked(index, on)
            }
            (btn as android.widget.Button).text = if (on) "Ninguna" else "Marcar todas"
        }
    }

    private fun importYouTubeListsAll() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val links =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        org.oxycblt.auxio.music.youtube.YtExplore
                            .page(
                                "FEmusic_liked_playlists",
                                java.io.File(context.cacheDir, "yt_explore"),
                                300,
                            )
                            .flatMap { it.items }
                            .filter { it.kind == org.oxycblt.auxio.music.youtube.ExploreKind.PLAYLIST }
                            .mapNotNull { (it.playlistId ?: it.browseId)?.removePrefix("VL") }
                            .filter { it.isNotEmpty() && it != "LM" }
                            .distinct()
                            .map { "https://music.youtube.com/playlist?list=$it" }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
            when {
                links == null ->
                    android.widget.Toast.makeText(
                            context,
                            "No se pudieron leer tus listas. Inténtalo más tarde.",
                            android.widget.Toast.LENGTH_LONG,
                        )
                        .show()
                links.isEmpty() ->
                    android.widget.Toast.makeText(
                            context,
                            "No encontré listas guardadas en tu cuenta.",
                            android.widget.Toast.LENGTH_LONG,
                        )
                        .show()
                else -> musicModel.importFromYouTube(links.joinToString("\n"))
            }
        }
    }

    private fun updateNeonLists(playlists: List<Playlist>) {
        val binding = requireBinding()
        (binding.homeLists.layoutManager as? GridLayoutManager)?.spanCount =
            (playlists.size + 1).coerceIn(1, 2)
        (binding.homeLists.adapter as? NeonPlaylistAdapter)?.submit(playlists)
        binding.homeListsSection.isVisible = true
        refreshNeonRecents()
    }

    private fun updateNeonRecents(song: Song?) {
        if (song != null) recentSongs.add(song.uid)
        refreshNeonRecents()
    }

    private fun refreshNeonRecents() {
        val binding = requireBinding()
        val songs = musicModel.findSongs(recentSongs.load())
        (binding.homeRecents.adapter as? NeonRecentAdapter)?.submit(songs)
        binding.homeRecentsSection.isVisible = songs.isNotEmpty()
    }

    private fun updateNowCard(song: Song?) {
        val binding = requireBinding()
        if (
            song == null ||
                uiSettings.style == AppStyle.CLASSIC ||
                uiSettings.style == AppStyle.NEON ||
                uiSettings.style == AppStyle.POP
        ) {
            binding.homeNowCard.isVisible = false
            return
        }
        val context = requireContext()
        val hero = uiSettings.style == AppStyle.VINYL
        binding.homeNowCard.isVisible = true
        binding.homeNowHero.isVisible = hero
        binding.homeNowCompact.isVisible = !hero
        binding.homeNowHeroSong.text = song.name.resolve(context)
        binding.homeNowHeroArtist.text = song.artists.resolveNames(context)
        binding.homeNowCover.bind(song)
        binding.homeNowDisc.bind(song)
        if (hero && discSpinner == null) {
            discSpinner =
                DiscSpinner().also {
                    it.attach(binding.homeNowDisc)
                    it.attach(binding.homeNowDiscDecor)
                }
        }
        binding.homeNowSong.text = song.name.resolve(context)
        binding.homeNowArtist.text = song.artists.resolveNames(context)
    }

    private fun updateNowCardPlaying(isPlaying: Boolean) {
        val binding = requireBinding()
        binding.homeNowPlay.isChecked = isPlaying
        discSpinner?.setPlaying(isPlaying)
        binding.homeNowContinue.setText(
            if (isPlaying) R.string.lbl_hero_pause else R.string.lbl_hero_continue
        )
    }

    override fun onDestroyBinding(binding: FragmentHomeBinding) {
        discSpinner?.release()
        discSpinner = null
        super.onDestroyBinding(binding)
        storagePermissionLauncher = null
        binding.homeNormalToolbar.setOnMenuItemClickListener(null)
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        if (super.onMenuItemClick(item)) {
            return true
        }

        return when (item.itemId) {
            // Handle main actions (Search, Settings, About)
            R.id.action_yt_account -> {
                showAccountMenu()
                true
            }
            // (the DJ is not in this menu)
            R.id.action_search -> {
                L.d("Navigating to search")
                findNavController().navigateSafe(HomeFragmentDirections.search())
                true
            }
            R.id.action_settings -> {
                L.d("Navigating to preferences")
                homeModel.showSettings()
                true
            }
            R.id.action_about -> {
                L.d("Navigating to about")
                homeModel.showAbout()
                true
            }

            // Handle sort menu
            R.id.action_sort -> {
                // Junk click event when opening the menu
                val directions =
                    when (homeModel.currentTabType.value) {
                        MusicType.SONGS -> HomeFragmentDirections.sortSongs()
                        MusicType.ALBUMS -> HomeFragmentDirections.sortAlbums()
                        MusicType.ARTISTS -> HomeFragmentDirections.sortArtists()
                        MusicType.GENRES -> HomeFragmentDirections.sortGenres()
                        MusicType.PLAYLISTS -> HomeFragmentDirections.sortPlaylists()
                    }
                findNavController().navigateSafe(directions)
                true
            }
            else -> {
                L.w("Unexpected menu item selected")
                false
            }
        }
    }

    /** Vertical swipes on the tab bar: down shows the top section, up hides it. */
    private fun tabPivot(binding: FragmentHomeBinding): View.OnTouchListener {
        val slop = android.view.ViewConfiguration.get(requireContext()).scaledTouchSlop
        return object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var done = false

            override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX
                        downY = e.rawY
                        done = false
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (done) return true
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (
                            kotlin.math.abs(dy) > slop * 2 &&
                                kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f
                        ) {
                            done = true
                            v.isPressed = false
                            v.cancelLongPress()
                            binding.homeAppbar.setExpanded(dy > 0, true)
                            return true
                        }
                    }
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        if (done) {
                            done = false
                            return true
                        }
                    }
                }
                return false
            }
        }
    }

    private fun setupPager(binding: FragmentHomeBinding) {
        binding.homePager.adapter =
            HomePagerAdapter(homeModel.currentTabTypes, childFragmentManager, viewLifecycleOwner)
        // The app opens on the tab it was left on (the first music tab the very first time).
        if (!pageRestored) {
            lastPage =
                try {
                    requireContext().getSharedPreferences("beyond_ui", 0).getInt("home_page", 3)
                } catch (e: Exception) {
                    3
                }
            pageRestored = true
        }
        binding.homePager.setCurrentItem(
            lastPage.coerceIn(0, (binding.homePager.adapter?.itemCount ?: 1) - 1),
            false,
        )

        val toolbarParams = binding.homeHeader.layoutParams as AppBarLayout.LayoutParams
        if (homeModel.currentTabTypes.size + 1 == 1) {
            // A single tab makes the tab layout redundant, hide it and disable the collapsing
            // behavior.
            L.d("Single tab shown, disabling TabLayout")
            binding.homeTabs.isVisible = false
            binding.homeAppbar.setExpanded(true, false)
            toolbarParams.scrollFlags = 0
        } else {
            binding.homeTabs.isVisible = true
            binding.homeTabs.tabMode = com.google.android.material.tabs.TabLayout.MODE_SCROLLABLE
            if (
                uiSettings.style != AppStyle.CLASSIC &&
                    binding.homeTabs.tabIndicatorGravity ==
                        com.google.android.material.tabs.TabLayout.INDICATOR_GRAVITY_STRETCH
            ) {
                // Pill, icon and text with guaranteed contrast (the theme gave the icon the pill's own color).
                val tabs = binding.homeTabs
                val pill = com.google.android.material.color.MaterialColors.getColor(
                    tabs, androidx.appcompat.R.attr.colorPrimary)
                val onPill = com.google.android.material.color.MaterialColors.getColor(
                    tabs, com.google.android.material.R.attr.colorOnPrimary)
                val idle = com.google.android.material.color.MaterialColors.getColor(
                    tabs, com.google.android.material.R.attr.colorOnSurfaceVariant)
                tabs.setSelectedTabIndicatorColor(pill)
                tabs.setTabTextColors(idle, onPill)
                tabs.tabIconTint =
                    android.content.res.ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                        intArrayOf(onPill, idle),
                    )
            }
            toolbarParams.scrollFlags =
                if (uiSettings.style == AppStyle.CLASSIC) {
                    AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL or
                        AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS
                } else {
                    // Sticky toolbar: only the now playing card scrolls away.
                    AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL or
                        // No "enter always" and no snap: the list never reveals the top section by itself, and
                        // the section can rest half-open (to bring its last row above the mini player).
                        AppBarLayout.LayoutParams.SCROLL_FLAG_EXIT_UNTIL_COLLAPSED
                }
        }

        // Set up the mapping between the ViewPager and TabLayout.
        TabLayoutMediator(
                binding.homeTabs,
                binding.homePager,
                NamedTabStrategy(
                    homeModel.currentTabTypes,
                    getString(R.string.lbl_explore),
                    getString(R.string.lbl_yt_account),
                    getString(R.string.lbl_yt_favorites_tab),
                ),
            )
            .attach()
        // Coming back from a list the pager restores its page: make the tab bar show that same page
        // (they could end up on different ones, and then the tab you tap does nothing).
        val syncTabs = Runnable {
            val page = binding.homePager.currentItem
            binding.homeTabs.getTabAt(page)?.let { if (!it.isSelected) it.select() }
        }
        binding.homePager.post(syncTabs)
        binding.homePager.postDelayed(syncTabs, 300)
        // The Explore tab is only an icon: keep it narrow.
        for (fixed in 0..2) {
            binding.homeTabs.getTabAt(fixed)?.view?.minimumWidth =
                (48 * resources.displayMetrics.density).toInt()
        }
        // Big enough to hit with a big finger.
        val tabDensity = resources.displayMetrics.density
        for (i in 0 until binding.homeTabs.tabCount) {
            binding.homeTabs.getTabAt(i)?.view?.let { view ->
                view.minimumHeight = (52 * tabDensity).toInt()
                view.minimumWidth = ((if (i < 3) 56 else 72) * tabDensity).toInt()
            }
        }
        // Vertical swipes on the tab bar (on the tabs and on the gaps between them).
        val pivot = tabPivot(binding)
        binding.homeTabs.setOnTouchListener(pivot)
        for (i in 0 until binding.homeTabs.tabCount) {
            binding.homeTabs.getTabAt(i)?.view?.setOnTouchListener(pivot)
        }
    }

    override fun onResume() {
        super.onResume()
        val binding = try { requireBinding() } catch (e: Exception) { return }
        binding.homePager.postDelayed({ if (view != null) checkPageMatches() }, 400)
    }

    /**
     * Safety net for a rare glitch seen once: "Canciones" highlighted while the Lists page was showing. It compares the tab with the
     * page and the page with the fragment it should hold; if they disagree it logs (tag BeyondHome) and puts things right.
     */
    private fun checkPageMatches() {
        val binding = try { requireBinding() } catch (e: Exception) { return }
        describePages(binding)

        val page = binding.homePager.currentItem
        val tab = binding.homeTabs.selectedTabPosition
        if (tab >= 0 && tab != page) {
            android.util.Log.w("BeyondHome", "tab " + tab + " selected but page " + page + " shown: aligning the tab")
            binding.homeTabs.getTabAt(page)?.select()
        }
        // Found in the log: after the app was closed, pages of the OLD session (f5, f6, f7) came back from the saved state and one of them
        // (the Lists page) covered the page that was asked for. Pages that are not the current one but show, or a current page that is
        // missing, are cleared and the pager is built again.
        val idle = binding.homePager.scrollState == ViewPager2.SCROLL_STATE_IDLE
        // Still moving: look again in a moment (it was only checked once and the pager had not stopped).
        if (!idle) view?.postDelayed({ if (view != null) checkPageMatches() }, 400)
        if (rebuilds < 3) {
            val current = "f" + page
            val stale =
                childFragmentManager.fragments.filter { f ->
                    val t = f.tag
                    t != null && t.startsWith("f") && f.isVisible &&
                        (t.substring(1).toIntOrNull() ?: -99).let { it < page - 1 || it > page + 1 }
                }
            val missing = idle && childFragmentManager.findFragmentByTag(current) == null
            if (stale.isNotEmpty() || missing) {
                rebuilds++
                android.util.Log.w(
                    "BeyondHome",
                    "page " + page + ": stale=" + stale.map { it.tag } + " missing=" + missing + ": clearing the pages and rebuilding"
                )
                purgeStalePages()
                binding.homePager.adapter = HomePagerAdapter(homeModel.currentTabTypes, childFragmentManager, viewLifecycleOwner)
                binding.homePager.setCurrentItem(page, false)
                return
            }
        }
        if (page < 3) return
        val shown = childFragmentManager.findFragmentByTag("f" + page) ?: return
        val ok =
            when (homeModel.currentTabTypes.getOrNull(page - 3)) {
                MusicType.SONGS -> shown is SongListFragment
                MusicType.ALBUMS -> shown is AlbumListFragment
                MusicType.ARTISTS -> shown is ArtistListFragment
                MusicType.GENRES -> shown is GenreListFragment
                MusicType.PLAYLISTS -> shown is PlaylistListFragment
                null -> true
            }
        if (!ok) {
            android.util.Log.w("BeyondHome", "page " + page + " holds " + shown.javaClass.simpleName + ": rebuilding the pager")
            // The wrong page stays in the fragment manager even with a new adapter (the new one finds it by its tag): remove them all first.
            purgeStalePages()
            binding.homePager.adapter = HomePagerAdapter(homeModel.currentTabTypes, childFragmentManager, viewLifecycleOwner)
            binding.homePager.setCurrentItem(page, false)
        }
    }

    /** Writes in the log (tag BeyondHome, level I) what every tab, page and list holds, to see what the glitch looks like. */
    private fun describePages(binding: FragmentHomeBinding) {
        try {
            val sb = StringBuilder()
            sb.append("tab=").append(binding.homeTabs.selectedTabPosition)
                .append(" (").append(binding.homeTabs.getTabAt(binding.homeTabs.selectedTabPosition)?.text).append(")")
                .append(" page=").append(binding.homePager.currentItem)
                .append(" types=").append(homeModel.currentTabTypes)
                .append(" saved=").append(homeModel.currentTabType.value)
            for (f in childFragmentManager.fragments) {
                sb.append("\n   ").append(f.tag).append(" ").append(f.javaClass.simpleName)
                    .append(" visible=").append(f.isVisible).append(" resumed=").append(f.isResumed)
                val rv = f.view?.let { findRecycler(it) }
                if (rv != null) {
                    sb.append(" list=").append(rv.adapter?.javaClass?.simpleName).append("[").append(rv.adapter?.itemCount).append("]")
                        .append(" shown=").append(rv.isShown)
                }
            }
            android.util.Log.i("BeyondHome", sb.toString())
        } catch (e: Exception) {
            android.util.Log.w("BeyondHome", "describePages: " + e.message)
        }
    }

    private fun findRecycler(v: android.view.View): androidx.recyclerview.widget.RecyclerView? {
        if (v is androidx.recyclerview.widget.RecyclerView) return v
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) findRecycler(v.getChildAt(i))?.let { return it }
        }
        return null
    }

    private var rebuilds = 0

    /** Removes every page fragment of the pager from the fragment manager (the next adapter creates them again). */
    private fun purgeStalePages() {
        try {
            val fm = childFragmentManager
            val tx = fm.beginTransaction()
            for (f in fm.fragments) if (f.tag?.startsWith("f") == true) tx.remove(f)
            tx.commitNowAllowingStateLoss()
        } catch (e: Exception) {
            android.util.Log.w("BeyondHome", "could not clear the pages: " + e.message)
        }
    }

    private fun updateCurrentTab(tabType: MusicType) {
        val binding = requireBinding()

        // Update the scrolling view in AppBarLayout to align with the current tab's
        // scrolling state. This prevents the lift state from being confused as one
        // goes between different tabs.
        binding.homeAppbar.liftOnScrollTargetViewId =
            when (tabType) {
                MusicType.SONGS -> R.id.home_song_recycler
                MusicType.ALBUMS -> R.id.home_album_recycler
                MusicType.ARTISTS -> R.id.home_artist_recycler
                MusicType.GENRES -> R.id.home_genre_recycler
                MusicType.PLAYLISTS -> R.id.home_playlist_recycler
            }
    }

    private fun handleRecreate(recreate: Unit?) {
        if (recreate == null) return
        val binding = requireBinding()
        L.d("Recreating ViewPager")
        // Move back to the first music tab, after the two fixed ones.
        lastPage = 3
        binding.homePager.currentItem = 3


        // Make sure tabs are set up to also follow the new ViewPager configuration.
        setupPager(binding)
        homeModel.recreateTabs.consume()
    }

    private fun handleChooseFolders(unit: Unit?) {
        if (unit == null) {
            return
        }
        findNavController().navigateSafe(HomeFragmentDirections.chooseLocations())
        homeModel.chooseMusicLocations.consume()
    }

    private fun updateIndexerState(state: IndexingState?) {
        val binding = requireBinding()
        when (state) {
            is IndexingState.Completed -> {
                binding.homeIndexingContainer.isInvisible = state.error == null
                binding.homeIndexingProgress.isInvisible = state.error != null
                binding.homeIndexingError.isInvisible = state.error == null
                if (state.error != null) {
                    binding.homeIndexingContainer.setOnClickListener {
                        findNavController()
                            .navigateSafe(HomeFragmentDirections.reportError(state.error))
                    }
                } else {
                    binding.homeIndexingContainer.setOnClickListener(null)
                }
            }
            is IndexingState.Indexing -> {
                binding.homeIndexingContainer.isInvisible = false
                binding.homeIndexingProgress.apply {
                    isInvisible = false
                    when (state.progress) {
                        is IndexingProgress.Songs -> {
                            isIndeterminate = false
                            progress = state.progress.loaded
                            max = state.progress.explored
                        }
                        is IndexingProgress.Indeterminate -> {
                            isIndeterminate = true
                        }
                    }
                }
                binding.homeIndexingError.isInvisible = true
            }
            null -> {
                binding.homeIndexingContainer.isInvisible = true
            }
        }
    }

    private fun handlePlaylistDecision(decision: PlaylistDecision?) {
        if (decision == null) return
        val directions =
            when (decision) {
                is PlaylistDecision.New -> {
                    L.d("Creating new playlist")
                    HomeFragmentDirections.newPlaylist(
                        decision.songs.map { it.uid }.toTypedArray(),
                        decision.template,
                        decision.reason,
                    )
                }
                is PlaylistDecision.Import -> {
                    L.d("Importing playlist")
                    pendingImportTarget = decision.target
                    requireNotNull(getContentLauncher) {
                            "Content picker launcher was not available"
                        }
                        .launch(M3U.MIME_TYPE)
                    musicModel.playlistDecision.consume()
                    return
                }
                is PlaylistDecision.Rename -> {
                    L.d("Renaming ${decision.playlist}")
                    HomeFragmentDirections.renamePlaylist(
                        decision.playlist.uid,
                        decision.template,
                        decision.applySongs.map { it.uid }.toTypedArray(),
                        decision.reason,
                    )
                }
                is PlaylistDecision.Export -> {
                    L.d("Exporting ${decision.playlist}")
                    HomeFragmentDirections.exportPlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Delete -> {
                    L.d("Deleting ${decision.playlist}")
                    HomeFragmentDirections.deletePlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Add -> {
                    L.d("Adding ${decision.songs.size} to a playlist")
                    HomeFragmentDirections.addToPlaylist(
                        decision.songs.map { it.uid }.toTypedArray()
                    )
                }
            }
        findNavController().navigateSafe(directions)
    }

    private fun handlePlaylistMessage(message: PlaylistMessage?) {
        if (message == null) return
        requireContext().showToast(message.stringRes)
        musicModel.playlistMessage.consume()
    }

    private fun handlePlaybackDecision(decision: PlaybackDecision?) {
        when (decision) {
            is PlaybackDecision.PlayFromArtist -> {
                findNavController()
                    .navigateSafe(HomeFragmentDirections.playFromArtist(decision.song.uid))
            }
            is PlaybackDecision.PlayFromGenre -> {
                findNavController()
                    .navigateSafe(HomeFragmentDirections.playFromGenre(decision.song.uid))
            }
            null -> {}
        }
    }

    private fun handleShow(show: Show?) {
        when (show) {
            is Show.SongDetails -> {
                L.d("Navigating to ${show.song}")
                findNavController().navigateSafe(HomeFragmentDirections.showSong(show.song.uid))
            }
            is Show.SongAlbumDetails -> {
                L.d("Navigating to the album of ${show.song}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showAlbum(show.song.album.uid))
            }
            is Show.AlbumDetails -> {
                L.d("Navigating to ${show.album}")
                findNavController().navigateSafe(HomeFragmentDirections.showAlbum(show.album.uid))
            }
            is Show.ArtistDetails -> {
                L.d("Navigating to ${show.artist}")
                findNavController().navigateSafe(HomeFragmentDirections.showArtist(show.artist.uid))
            }
            is Show.SongArtistDecision -> {
                L.d("Navigating to artist choices for ${show.song}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showArtistChoices(show.song.uid))
            }
            is Show.AlbumArtistDecision -> {
                L.d("Navigating to artist choices for ${show.album}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showArtistChoices(show.album.uid))
            }
            is Show.GenreDetails -> {
                L.d("Navigating to ${show.genre}")
                findNavController().navigateSafe(HomeFragmentDirections.showGenre(show.genre.uid))
            }
            is Show.PlaylistDetails -> {
                L.d("Navigating to ${show.playlist}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showPlaylist(show.playlist.uid))
            }
            null -> {}
        }
    }

    /** The account dialog: photo, name, email; link another account, unlink, sign in. */
    /** The sort dialog of the tab on screen (it is in the profile menu, and next to the search bar). */
    private fun openSort() {
        val directions =
            when (homeModel.currentTabType.value) {
                MusicType.SONGS -> HomeFragmentDirections.sortSongs()
                MusicType.ALBUMS -> HomeFragmentDirections.sortAlbums()
                MusicType.ARTISTS -> HomeFragmentDirections.sortArtists()
                MusicType.GENRES -> HomeFragmentDirections.sortGenres()
                MusicType.PLAYLISTS -> HomeFragmentDirections.sortPlaylists()
            }
        findNavController().navigateSafe(directions)
    }

    /** A sort button inside the end of the search bar. */
    private fun addSortToPill(binding: FragmentHomeBinding) {
        val pill: View = binding.homeSearchPill
        if (pill !is android.view.ViewGroup || pill.findViewWithTag<View>("sort_btn") != null) return
        val d = resources.displayMetrics.density
        val ripple = android.util.TypedValue()
        requireContext().theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        val button =
            android.widget.ImageButton(requireContext()).apply {
                tag = "sort_btn"
                setImageResource(R.drawable.ic_beyond_sort)
                setColorFilter(
                    com.google.android.material.color.MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorOnSurfaceVariant,
                    )
                )
                setBackgroundResource(ripple.resourceId)
                contentDescription = "Ordenar"
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                setPadding((9 * d).toInt(), (9 * d).toInt(), (9 * d).toInt(), (9 * d).toInt())
                setOnClickListener { openSort() }
            }
        when (pill) {
            is android.widget.FrameLayout ->
                pill.addView(
                    button,
                    android.widget.FrameLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt(), android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL)
                        .apply { marginEnd = (6 * d).toInt() },
                )
            is android.widget.LinearLayout -> pill.addView(button, android.widget.LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
            else -> {}
        }
    }

    private fun showAccountMenu() {
        YtAccountDialog().show(childFragmentManager, "yt_account")
    }

    /** Photo of the linked account on the top bar button; the person icon when there is none. */
    private fun showAccountIcon(bar: org.oxycblt.auxio.ui.AuxioToolbar) {
        val context = requireContext()
        val session = org.oxycblt.auxio.music.youtube.YtSession
        session.restore(context)
        val photo = session.accounts().getOrNull(session.activeIndex())?.photo
        if (!session.isLoggedIn || photo.isNullOrBlank()) {
            bar.setOverflowIconResource(R.drawable.ic_account_24)
            return
        }
        val covers = org.oxycblt.auxio.music.youtube.YtCovers
        val cached = covers.cached(context, photo)
        if (cached != null) {
            applyAvatar(bar, cached)
        } else {
            bar.setOverflowIconResource(R.drawable.ic_account_24)
            covers.load(context, photo) { file -> if (isAdded && view != null) applyAvatar(bar, file) }
        }
    }

    private fun applyAvatar(bar: org.oxycblt.auxio.ui.AuxioToolbar, file: java.io.File) {
        val bitmap = android.graphics.BitmapFactory.decodeFile(file.path) ?: return
        val round = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(resources, bitmap)
        round.isCircular = true
        bar.setOverflowIconDrawable(round)
    }

    // The account icon is set in AuxioToolbar (setOverflowIconResource).

    private fun handleMenu(menu: Menu?) {
        if (menu == null) return
        val directions =
            when (menu) {
                is Menu.ForSong -> HomeFragmentDirections.openSongMenu(menu.parcel)
                is Menu.ForAlbum -> HomeFragmentDirections.openAlbumMenu(menu.parcel)
                is Menu.ForArtist -> HomeFragmentDirections.openArtistMenu(menu.parcel)
                is Menu.ForGenre -> HomeFragmentDirections.openGenreMenu(menu.parcel)
                is Menu.ForPlaylist -> HomeFragmentDirections.openPlaylistMenu(menu.parcel)
                is Menu.ForSelection -> HomeFragmentDirections.openSelectionMenu(menu.parcel)
            }
        findNavController().navigateSafe(directions)
    }

    private fun updateSelection(selected: List<Music>) {
        val binding = requireBinding()
        if (selected.isNotEmpty()) {
            binding.homeSelectionToolbar.title = getString(R.string.fmt_selected, selected.size)
            if (binding.homeToolbar.setVisible(R.id.home_selection_toolbar)) {
                // New selection started, show the AppBarLayout to indicate the new state.
                L.d("Significant selection occurred, expanding AppBar")
                binding.homeAppbar.expandWithScrollingRecycler()
            }
        } else {
            binding.homeToolbar.setVisible(R.id.home_normal_toolbar)
        }
    }

    /**
     * [FragmentStateAdapter] implementation for the [HomeFragment]'s [ViewPager2] instance.
     *
     * @param tabs The current tab configuration. This will define the [Fragment]s created.
     * @param fragmentManager The [FragmentManager] required by [FragmentStateAdapter].
     * @param lifecycleOwner The [LifecycleOwner], whose Lifecycle is required by
     *   [FragmentStateAdapter].
     */
    private class HomePagerAdapter(
        private val tabs: List<MusicType>,
        fragmentManager: FragmentManager,
        lifecycleOwner: LifecycleOwner,
    ) : FragmentStateAdapter(fragmentManager, lifecycleOwner.lifecycle) {
        override fun getItemCount() = tabs.size + 3

        override fun createFragment(position: Int): Fragment =
            if (position == 0) ExploreFragment()
            else if (position == 1) AccountFragment()
            else if (position == 2) FavoritesFragment()
            else when (tabs[position - 3]) {
                MusicType.SONGS -> SongListFragment()
                MusicType.ALBUMS -> AlbumListFragment()
                MusicType.ARTISTS -> ArtistListFragment()
                MusicType.GENRES -> GenreListFragment()
                MusicType.PLAYLISTS -> PlaylistListFragment()
            }
    }
}
