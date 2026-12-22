package io.github.jimenezgarciaca.nav4android.ui.activity

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.content.IntentFilter
import android.os.Bundle
import android.os.Parcel
import android.util.Log
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.graphics.Insets
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.common.util.concurrent.MoreExecutors
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.broadcast.receiver.ConnectivityStatusBroadcastReceiver
import io.github.jimenezgarciaca.nav4android.databinding.ActivityMainBinding
import io.github.jimenezgarciaca.nav4android.navigation.BottomSheetController
import io.github.jimenezgarciaca.nav4android.navigation.BottomSheetHelper
import io.github.jimenezgarciaca.nav4android.navigation.setUpEdgeToEdge
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.ui.activity.base.BaseActivity
import io.github.jimenezgarciaca.nav4android.ui.dialog.ServerUnreachableDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.AlbumCatalogueFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.AlbumListPageFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.AlbumPageFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.ArtistCatalogueFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.ArtistListPageFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.ArtistPageFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.DownloadFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.FavoritesFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.FilterFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.GenreCatalogueFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.HomeTabMusicFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.HomeTabRadioFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.LibraryFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.LoginFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.PlayerBottomSheetFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.PlaylistCatalogueFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.PlaylistPageFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.SearchFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.SettingsFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.SongListPageFragment
import io.github.jimenezgarciaca.nav4android.ui.login.LoginActivity
import io.github.jimenezgarciaca.nav4android.ui.nav.AppNav
import io.github.jimenezgarciaca.nav4android.ui.nav.Page
import io.github.jimenezgarciaca.nav4android.ui.nav.PageHost
import io.github.jimenezgarciaca.nav4android.util.AlbumArtistBackfill
import io.github.jimenezgarciaca.nav4android.util.AssetLinkNavigator
import io.github.jimenezgarciaca.nav4android.util.AssetLinkUtil
import io.github.jimenezgarciaca.nav4android.util.ConnectionUtil
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadRepair
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.MainViewModel

@UnstableApi
class MainActivity : BaseActivity() {
    lateinit var bind: ActivityMainBinding
    private lateinit var mainViewModel: MainViewModel
    /** Navegación en Compose con la forma de llamar del NavController de antes. */
    val navController = AppNav(this)
    private lateinit var bottomSheetController: BottomSheetController
    lateinit var bottomSheetBehavior: BottomSheetBehavior<View>
    private lateinit var assetLinkNavigator: AssetLinkNavigator
    private var pendingAssetLink: AssetLinkUtil.AssetLink? = null
    private lateinit var connectivityStatusBroadcastReceiver: ConnectivityStatusBroadcastReceiver
    private var pendingOpenNowPlaying = false
    private var pingInFlight = false
    // La última sección solo se recupera al abrir desde el lanzador (ver onCreate).
    private var restoredLastSection = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // #688: con mucha navegación el estado guardado puede pasar del límite del sistema y la app
        // se cerraba al ir a segundo plano. Si es demasiado grande se vacía: en el peor caso la app
        // vuelve a abrir en su primera pantalla.
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(outState)
            if (parcel.dataSize() > MAX_SAVED_STATE_BYTES) {
                Log.w(TAG, "Estado guardado de ${parcel.dataSize()} bytes; se vacía (#688)")
                outState.clear()
            }
        } finally {
            parcel.recycle()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        setUpEdgeToEdge()
        fixUpEdgeToEdge()
        super.onCreate(savedInstanceState)
        val launch = intent
        val launcherStart = launch != null && Intent.ACTION_MAIN == launch.action &&
            launch.hasCategory(Intent.CATEGORY_LAUNCHER) && launch.data == null
        val hasRestoredState = savedInstanceState != null && !savedInstanceState.isEmpty
        restoredLastSection = hasRestoredState || !launcherStart

        bind = ActivityMainBinding.inflate(layoutInflater)
        setContentView(bind.root)
        mainViewModel = ViewModelProvider(this)[MainViewModel::class.java]
        assetLinkNavigator = AssetLinkNavigator(this)
        connectivityStatusBroadcastReceiver = ConnectivityStatusBroadcastReceiver(this)
        registerReceiver(connectivityStatusBroadcastReceiver, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION))
        initBottomSheet()
        initBackPressed()
        initBottomNavigation()
        bind.navHostCompose.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // AppCompatActivity no deja en la vista el dueño de los eventos de navegación que pide el
        // NavHost (la app se cerraba al arrancar en la build 228): se le da aquí la propia actividad.
        bind.navHostCompose.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides this@MainActivity) { AppNavHost() }
        }
        DownloadRepair.repairIfNeeded(this)
        AlbumArtistBackfill.backfillIfNeeded()
        maybeSchedulePlaybackIntent(intent)
        setupLoginShortcut()
    }

    override fun onStart() {
        super.onStart()
        pingServer()
        initService()
        consumePendingNowPlayingIntent()
    }

    override fun onResume() {
        super.onResume()
        pingServer()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        val wasOpen = isLocalNetworkRequestOpen()
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // En Android 17, una petición denegada para siempre se contesta sin preguntar, tras onResume.
        if (wasOpen && !isLocalNetworkRequestOpen() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) pingServer()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(connectivityStatusBroadcastReceiver)
        if (isFinishing) PlaylistRepository.resetKeptSync()
        if (!isChangingConfigurations) ConnectionUtil.expirePingDeferral()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        maybeSchedulePlaybackIntent(intent)
        consumePendingNowPlayingIntent()
    }

    // NAVEGACIÓN

    private val isUserAuthenticated: Boolean
        get() = Preferences.getPassword() != null || (Preferences.getToken() != null && Preferences.getSalt() != null)

    @Composable
    private fun AppNavHost() {
        val controller = rememberNavController()
        navController.controller = controller
        val start = if (isUserAuthenticated) route(R.id.homeFragment) else route(R.id.loginFragment)
        NavHost(controller, startDestination = start) {
            page(R.id.loginFragment) { LoginFragment() }
            page(R.id.homeFragment) { HomeTabMusicFragment() }
            page(R.id.radioFragment, Bundle().apply { putString(Constants.HOME_SECTION, Constants.HOME_SECTION_RADIO) }) { HomeTabRadioFragment() }
            page(R.id.libraryFragment) { LibraryFragment() }
            page(R.id.downloadFragment) { DownloadFragment() }
            page(R.id.settingsFragment) { SettingsFragment() }
            page(R.id.searchFragment) { SearchFragment() }
            page(R.id.filterFragment) { FilterFragment() }
            page(R.id.artistCatalogueFragment) { ArtistCatalogueFragment() }
            page(R.id.albumCatalogueFragment) { AlbumCatalogueFragment() }
            page(R.id.genreCatalogueFragment) { GenreCatalogueFragment() }
            page(R.id.playlistCatalogueFragment, Bundle().apply { putString("playlist_all", "ALL") }) { PlaylistCatalogueFragment() }
            page(R.id.artistPageFragment) { ArtistPageFragment() }
            page(R.id.albumPageFragment) { AlbumPageFragment() }
            page(R.id.songListPageFragment) { SongListPageFragment() }
            page(R.id.albumListPageFragment) { AlbumListPageFragment() }
            page(R.id.artistListPageFragment) { ArtistListPageFragment() }
            page(R.id.playlistPageFragment) { PlaylistPageFragment() }
            page(R.id.favoritesFragment) { FavoritesFragment() }
            page(R.id.randomSongsFragment, Bundle().apply { putString(Constants.MEDIA_RANDOM, Constants.MEDIA_RANDOM) }) { SongListPageFragment() }
        }
        // Después del NavHost: su callback de «Atrás» se registra antes y este tiene prioridad.
        BackHandler(enabled = playerExpanded) { collapseBottomSheetDelayed() }
        LaunchedEffect(controller) {
            controller.addOnDestinationChangedListener { _, destination, _ -> onDestinationChanged(destination.route) }
            if (isUserAuthenticated) goFromLogin() else goToLogin()
        }
    }

    private fun route(id: Int) = navController.route(id)

    private fun androidx.navigation.NavGraphBuilder.page(id: Int, defaults: Bundle? = null, factory: () -> Page) {
        composable(route(id)) { entry: NavBackStackEntry ->
            val args = Bundle()
            defaults?.let { args.putAll(it) }
            entry.savedStateHandle.get<Bundle>(AppNav.ARGS)?.let { args.putAll(it) }
            PageHost(this@MainActivity, entry, args, factory)
        }
    }

    private fun initBottomNavigation() {
        bind.bottomNavigation.setOnItemSelectedListener { item ->
            navController.navigateToSection(item.itemId)
            true
        }
        // Volver a pulsar la sección actual lleva a su raíz.
        bind.bottomNavigation.setOnItemReselectedListener { item ->
            val current = navController.currentDestinationId
            if (current != null && current != item.itemId && !navController.popBackStack(item.itemId, false)) {
                navController.navigateToSection(item.itemId)
            }
        }
    }

    private fun onDestinationChanged(route: String?) {
        val id = route?.let(navController::idOf) ?: return
        // La barra inferior marca la sección a la que pertenece la pantalla.
        if (id in SECTIONS && bind.bottomNavigation.selectedItemId != id) {
            bind.bottomNavigation.menu.findItem(id)?.isChecked = true
        }
        // Pulsar una sección con el reproductor abierto lo pliega.
        if (id in COLLAPSE_PLAYER && bottomSheetBehavior.state == BottomSheetBehavior.STATE_EXPANDED) {
            bottomSheetBehavior.state = BottomSheetBehavior.STATE_COLLAPSED
        }
        if (id == R.id.homeFragment && !restoredLastSection) {
            restoredLastSection = true
            // Se lee antes de guardar: si no, se sobrescribe con «home» y nunca se recupera.
            val target = sectionId(Preferences.getLastSection())
            if (target != R.id.homeFragment) {
                bind.bottomNavigation.post { bind.bottomNavigation.selectedItemId = target }
                return
            }
        }
        sectionKey(id)?.let(Preferences::setLastSection)
    }

    // REPRODUCTOR (aún en vistas)

    private fun initBottomSheet() {
        val bottomSheetView = bind.playerBottomSheet
        bottomSheetBehavior = BottomSheetBehavior.from(bottomSheetView)
        bottomSheetController = BottomSheetController(BottomSheetHelper(bottomSheetBehavior, bottomSheetView, supportFragmentManager))
        bottomSheetController.addCallback(bottomSheetCallback)
        bottomSheetController.replaceFragment(R.id.player_bottom_sheet)
        bottomSheetController.checkAfterStateChanged(mainViewModel)
        bottomSheetController.setPeekHeight(136, resources.displayMetrics.density)
    }

    /** Reproductor desplegado: «Atrás» lo pliega antes de volver de pantalla (BackHandler tras el NavHost). */
    private var playerExpanded by mutableStateOf(false)

    private fun initBackPressed() {
        playerExpanded = bottomSheetBehavior.state == BottomSheetBehavior.STATE_EXPANDED
        bottomSheetBehavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                playerExpanded = newState == BottomSheetBehavior.STATE_EXPANDED
            }
            override fun onSlide(bottomSheet: View, slideOffset: Float) {}
        })
    }

    fun setBottomSheetInPeek(isVisible: Boolean) = bottomSheetController.setStateInPeek(isVisible)
    fun setBottomSheetVisibility(visibility: Boolean) = bottomSheetController.setVisibility(visibility)
    fun collapseBottomSheetDelayed() = bottomSheetController.collapseDelayed()
    fun isBottomSheetExpanded(): Boolean = ::bottomSheetController.isInitialized && bottomSheetController.isExpanded
    fun setBottomSheetDraggableState(isDraggable: Boolean) = bottomSheetController.setDraggable(isDraggable)

    fun expandBottomSheet() {
        if (isFinishing || isDestroyed) return
        bottomSheetController.expand()
    }

    val snackbarAnchor: View?
        get() {
            val state = bottomSheetBehavior.state
            if (bind.playerBottomSheet.visibility == View.VISIBLE && state == BottomSheetBehavior.STATE_COLLAPSED) return bind.playerBottomSheet
            if (state != BottomSheetBehavior.STATE_EXPANDED && bind.bottomNavigation.visibility == View.VISIBLE) return bind.bottomNavigation
            return null
        }

    private val bottomSheetCallback = object : BottomSheetBehavior.BottomSheetCallback() {
        override fun onStateChanged(view: View, state: Int) {
            val player = supportFragmentManager.findFragmentByTag("PlayerBottomSheet") as? PlayerBottomSheetFragment
            when (state) {
                BottomSheetBehavior.STATE_HIDDEN -> MediaManager.reset(mediaBrowserListenableFuture)
                BottomSheetBehavior.STATE_COLLAPSED -> {
                    animate(0f)
                    player?.goBackToFirstPage()
                }
                BottomSheetBehavior.STATE_EXPANDED -> animate(1f)
                else -> Unit
            }
        }

        override fun onSlide(view: View, slideOffset: Float) = animate(slideOffset)
    }

    private fun animate(slideOffset: Float) {
        bottomSheetController.animate(slideOffset)
        if (slideOffset < 0) return
        val height = bind.bottomNavigation.height
        bind.bottomNavigation.translationY = height * slideOffset
    }

    fun setBottomNavigationBarVisibility(visibility: Boolean) {
        bind.bottomNavigation.visibility = if (visibility) View.VISIBLE else View.GONE
    }

    /** Antes alternaba barras según la orientación; la app ya solo usa la disposición vertical. */
    fun toggleBottomNavigationBarVisibilityOnOrientationChange() = setBottomNavigationBarVisibility(true)

    private fun initService() {
        MediaManager.check(mediaBrowserListenableFuture)
        mediaBrowserListenableFuture.addListener({
            try {
                val browser = mediaBrowserListenableFuture.get()
                browser.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying && bottomSheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN) setBottomSheetInPeek(true)
                    }
                })
                // Con una sesión ya activa al reconectar (una emisora que sigue sonando) se muestra la barra.
                if (browser.currentMediaItem != null && bottomSheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN) setBottomSheetInPeek(true)
            } catch (e: Exception) {
                Log.w(TAG, "Sin conexión con el reproductor", e)
            }
        }, MoreExecutors.directExecutor())
    }

    // SESIÓN

    private fun goToLogin() {
        bottomSheetBehavior.state = BottomSheetBehavior.STATE_HIDDEN
        setBottomNavigationBarVisibility(false)
        setBottomSheetVisibility(false)
        if (navController.currentDestinationId == R.id.loginFragment) return
        // Se vacía toda la pila: ni pantallas de la sesión cerrada detrás ni salida sin entrar.
        navController.resetTo(R.id.loginFragment)
    }

    private fun goToHome() {
        setBottomNavigationBarVisibility(true)
        if (navController.currentDestinationId == R.id.loginFragment) navController.resetTo(R.id.homeFragment)
    }

    fun goFromLogin() {
        getOpenSubsonicExtensions()
        setBottomSheetInPeek(mainViewModel.isQueueLoaded)
        PlaylistRepository().syncKeptPlaylists(applicationContext)
        goToHome()
        consumePendingAssetLink()
        consumePendingNowPlayingIntent()
    }

    @JvmOverloads
    fun openAssetLink(assetLink: AssetLinkUtil.AssetLink, collapsePlayer: Boolean = true) {
        if (!isUserAuthenticated) {
            pendingAssetLink = assetLink
            return
        }
        if (collapsePlayer) setBottomSheetInPeek(true)
        assetLinkNavigator.open(assetLink)
    }

    fun quit() {
        App.signOut()
        // Ajustes que dependen de la cuenta.
        Preferences.setSkipSilenceMode(false)
        Preferences.setDataSavingMode(false)
        Preferences.setStarredSyncEnabled(false)
        Preferences.setStarredAlbumsSyncEnabled(false)
        MediaManager.reset(mediaBrowserListenableFuture)
        viewModelStore.clear()
        goToLogin()
    }

    private fun pingServer() {
        if (Preferences.getToken() == null && Preferences.getPassword() == null) return
        if (isLocalNetworkRequestOpen()) {
            ConnectionUtil.deferPing()
            return
        }
        // onStart y onResume llegan seguidos: con un ping en curso no se lanza otro.
        if (pingInFlight) return
        pingInFlight = true
        ConnectionUtil.markPingIssued()
        ConnectionUtil.endPingDeferral()
        mainViewModel.ping().observe(this) { response ->
            pingInFlight = false
            ConnectionUtil.markPingAnswered()
            if (response == null) showServerUnreachableDialog()
            else Preferences.setOpenSubsonic(response.openSubsonic == true)
        }
    }

    private fun showServerUnreachableDialog() {
        if (!Preferences.showServerUnreachableDialog()) return
        val fm = supportFragmentManager
        if (fm.isStateSaved || fm.findFragmentByTag(ServerUnreachableDialog.TAG) != null) return
        ServerUnreachableDialog().show(fm, ServerUnreachableDialog.TAG)
    }

    private fun getOpenSubsonicExtensions() {
        if (Preferences.getToken() == null && Preferences.getPassword() == null) return
        mainViewModel.openSubsonicExtensions.observe(this) { extensions ->
            if (extensions != null) {
                Preferences.setOpenSubsonicExtensions(extensions)
                // Solo un servidor OpenSubsonic las da: sin esto no se usarían hasta el próximo ping.
                Preferences.setOpenSubsonic(true)
            }
        }
    }

    private fun maybeSchedulePlaybackIntent(intent: Intent?) {
        intent ?: return
        if (Constants.ACTION_OPEN_NOW_PLAYING == intent.action) {
            pendingOpenNowPlaying = true
            intent.action = null
        }
        // Ni enlaces externos ni direcciones de descarga desde fuera: la actividad está exportada.
    }

    private fun consumePendingNowPlayingIntent() {
        if (!pendingOpenNowPlaying || !isUserAuthenticated) return
        pendingOpenNowPlaying = false
        if (navController.currentDestinationId == R.id.settingsFragment) navController.popBackStack(R.id.settingsFragment, true)
        val sheet = bind.playerBottomSheet
        if (!sheet.isLaidOut) sheet.post(::expandBottomSheet) else expandBottomSheet()
    }

    private fun consumePendingAssetLink() {
        val link = pendingAssetLink ?: return
        pendingAssetLink = null
        assetLinkNavigator.open(link)
    }

    private fun fixUpEdgeToEdge() {
        val rootView = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            v.setPadding(systemBars.left, maxOf(systemBars.top, cutout.top), systemBars.right, 0)
            WindowInsetsCompat.Builder(insets)
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(systemBars.left, 0, systemBars.right, systemBars.bottom))
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.NONE)
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(cutout.left, 0, cutout.right, cutout.bottom))
                .build()
        }
    }

    private fun setupLoginShortcut() {
        if (intent.getStringExtra("LOGIN_ACTIVITY_INTENT") == "open_legacy_login_fragment") goToLogin()
        Thread {
            val shortcutManager = getSystemService(ShortcutManager::class.java) ?: return@Thread
            val shortcut = ShortcutInfo.Builder(this, "login_activity_shortcut")
                .setShortLabel(getString(R.string.la_shortcut_label))
                .setLongLabel(getString(R.string.la_shortcut_label))
                .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                .setIntents(arrayOf(Intent(this, LoginActivity::class.java).setAction(Intent.ACTION_VIEW)))
                .build()
            shortcutManager.dynamicShortcuts = listOf(shortcut)
        }.start()
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val MAX_SAVED_STATE_BYTES = 400 * 1024
        private val SECTIONS = setOf(R.id.homeFragment, R.id.searchFragment, R.id.libraryFragment, R.id.radioFragment)
        private val COLLAPSE_PLAYER = SECTIONS + setOf(R.id.downloadFragment, R.id.albumCatalogueFragment,
            R.id.artistCatalogueFragment, R.id.genreCatalogueFragment, R.id.playlistCatalogueFragment)

        private fun sectionKey(id: Int): String? = when (id) {
            R.id.homeFragment -> "home"
            R.id.searchFragment -> "search"
            R.id.libraryFragment -> "library"
            R.id.radioFragment -> "radio"
            else -> null
        }

        private fun sectionId(key: String?): Int = when (key) {
            "library" -> R.id.libraryFragment
            "radio" -> R.id.radioFragment
            else -> R.id.homeFragment
        }
    }
}
