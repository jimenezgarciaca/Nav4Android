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
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.core.graphics.Insets
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.common.util.concurrent.MoreExecutors
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.broadcast.receiver.ConnectivityStatusBroadcastReceiver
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
import io.github.jimenezgarciaca.nav4android.ui.fragment.PlaylistCatalogueFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.PlaylistPageFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.SearchFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.SettingsFragment
import io.github.jimenezgarciaca.nav4android.ui.fragment.SongListPageFragment
import io.github.jimenezgarciaca.nav4android.ui.login.ServerEditorPage
import io.github.jimenezgarciaca.nav4android.ui.dialog.BatteryOptimizationDialog
import io.github.jimenezgarciaca.nav4android.ui.nav.AppNav
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.ui.nav.Page
import io.github.jimenezgarciaca.nav4android.ui.nav.PageHost
import io.github.jimenezgarciaca.nav4android.ui.player.PlayerController
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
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
    private lateinit var mainViewModel: MainViewModel
    /** Navegación en Compose con la forma de llamar del NavController de antes. */
    val navController = AppNav(this)
    private lateinit var player: PlayerController
    /** Hojas de opciones y diálogos abiertos, encima de todo (R4d). */
    val overlays = mutableStateListOf<Overlay>()
    // Lo que antes eran visibilidades de vistas: la barra inferior, la del reproductor y el aviso sin conexión.
    private var navBarVisible by mutableStateOf(false)
    private var playerBarAllowed by mutableStateOf(true)
    private var offline by mutableStateOf(false)
    private var currentSection by mutableStateOf(R.id.homeFragment)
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

        mainViewModel = ViewModelProvider(this)[MainViewModel::class.java]
        assetLinkNavigator = AssetLinkNavigator(this)
        connectivityStatusBroadcastReceiver = ConnectivityStatusBroadcastReceiver(this)
        registerReceiver(connectivityStatusBroadcastReceiver, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION))
        player = PlayerController(this)
        // AppCompatActivity no deja en la vista el dueño de los eventos de navegación que pide el
        // NavHost (la app se cerraba al arrancar en la build 228): se le da aquí la propia actividad.
        setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides this@MainActivity) { Screen() }
        }
        DownloadRepair.repairIfNeeded(this)
        AlbumArtistBackfill.backfillIfNeeded()
        maybeSchedulePlaybackIntent(intent)
        setupLoginShortcut()
    }

    override fun onStart() {
        super.onStart()
        pingServer()
        MediaManager.check(mediaBrowserListenableFuture)
        player.start()
        consumePendingNowPlayingIntent()
    }

    override fun onStop() {
        player.stop()
        super.onStop()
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
        if (consumeLoginExtra(intent)) goToLogin()
        maybeSchedulePlaybackIntent(intent)
        consumePendingNowPlayingIntent()
    }

    // NAVEGACIÓN

    private val isUserAuthenticated: Boolean
        get() = Preferences.getPassword() != null || (Preferences.getToken() != null && Preferences.getSalt() != null)

    /** Pantalla, debajo la barra del reproductor y la de secciones; encima, el reproductor desplegado. */
    @Composable
    private fun Screen() {
        ScreenTheme {
            val savedQueue by player.savedQueue.observeAsState()
            val showPlayerBar = playerBarAllowed && (player.ui.hasMedia || !savedQueue.isNullOrEmpty())
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxSize()) {
                    if (offline) Text(stringResource(R.string.activity_info_offline_mode), Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer).padding(2.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 11.sp, textAlign = TextAlign.Center)
                    Box(Modifier.weight(1f)) { AppNavHost() }
                    if (showPlayerBar) Surface(tonalElevation = 2.dp) { player.MiniBar() }
                    if (navBarVisible) SectionBar()
                    else Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
                }
                AnimatedVisibility(player.expanded, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) { player.Expanded() }
                }
            }
            // Después del NavHost: su callback de «Atrás» se registra antes y este tiene prioridad
            // (la cola, dentro del reproductor, se registra después y va antes).
            BackHandler(enabled = player.expanded) { player.collapse() }
            player.ProgressTicker()
            overlays.toList().forEach { overlay -> key(overlay) { overlay.Content() } }
        }
    }

    @Composable
    private fun SectionBar() {
        NavigationBar {
            SECTION_ITEMS.forEach { (id, icon, label) ->
                NavigationBarItem(
                    selected = currentSection == id,
                    onClick = { onSectionClick(id) },
                    icon = { Icon(painterResource(icon), contentDescription = null) },
                    label = { Text(stringResource(label)) },
                )
            }
        }
    }

    private fun onSectionClick(id: Int) {
        if (currentSection != id) {
            currentSection = id
            navController.navigateToSection(id)
            return
        }
        // Volver a pulsar la sección actual lleva a su raíz.
        val current = navController.currentDestinationId
        if (current != null && current != id && !navController.popBackStack(id, false)) navController.navigateToSection(id)
    }

    @Composable
    private fun AppNavHost() {
        val controller = rememberNavController()
        navController.controller = controller
        val start = if (isUserAuthenticated) route(R.id.homeFragment) else route(R.id.loginFragment)
        NavHost(controller, startDestination = start) {
            page(R.id.loginFragment) { LoginFragment() }
            page(R.id.serverEditorFragment) { ServerEditorPage() }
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
        LaunchedEffect(controller) {
            controller.addOnDestinationChangedListener { _, destination, _ -> onDestinationChanged(destination.route) }
            if (isUserAuthenticated && !loginRequested) goFromLogin() else goToLogin()
            loginRequested = false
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

    private fun onDestinationChanged(route: String?) {
        val id = route?.let(navController::idOf) ?: return
        // La barra inferior marca la sección a la que pertenece la pantalla.
        if (id in SECTIONS) currentSection = id
        // Pulsar una sección con el reproductor abierto lo pliega.
        if (id in COLLAPSE_PLAYER && player.expanded) player.collapse()
        if (id == R.id.homeFragment && !restoredLastSection) {
            restoredLastSection = true
            // Se lee antes de guardar: si no, se sobrescribe con «home» y nunca se recupera.
            val target = sectionId(Preferences.getLastSection())
            if (target != R.id.homeFragment) {
                window.decorView.post { onSectionClick(target) }
                return
            }
        }
        sectionKey(id)?.let(Preferences::setLastSection)
    }

    // REPRODUCTOR

    /** Pedir la barra del reproductor pliega el desplegado (al poner algo a sonar desde una pantalla). */
    fun setBottomSheetInPeek(isVisible: Boolean) {
        if (isVisible && player.expanded) player.collapse()
    }
    fun setBottomSheetVisibility(visibility: Boolean) {
        playerBarAllowed = visibility
    }
    fun collapseBottomSheetDelayed() = player.collapse()
    fun isBottomSheetExpanded(): Boolean = ::player.isInitialized && player.expanded

    fun expandBottomSheet() {
        if (isFinishing || isDestroyed) return
        player.expanded = true
    }

    fun setBottomNavigationBarVisibility(visibility: Boolean) {
        navBarVisible = visibility
    }

    /** Antes alternaba barras según la orientación; la app ya solo usa la disposición vertical. */
    fun toggleBottomNavigationBarVisibilityOnOrientationChange() = setBottomNavigationBarVisibility(true)

    fun setOfflineMode(isOffline: Boolean) {
        offline = isOffline
    }

    // SESIÓN

    private fun goToLogin() {
        player.collapse()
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
        setBottomSheetVisibility(true)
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
        if (!Preferences.showServerUnreachableDialog() || overlays.any { it is ServerUnreachableDialog }) return
        ServerUnreachableDialog().show(this)
    }

    override fun showBatteryOptimizationDialog() = BatteryOptimizationDialog().show(this)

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
        expandBottomSheet()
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

    /** Atajo «Iniciar sesión» del icono: abre la lista de servidores aunque haya sesión. */
    private var loginRequested = false

    private fun consumeLoginExtra(intent: Intent?): Boolean {
        if (intent?.getStringExtra(LOGIN_EXTRA) != LOGIN_EXTRA_OPEN) return false
        intent.removeExtra(LOGIN_EXTRA)
        return true
    }

    private fun setupLoginShortcut() {
        loginRequested = consumeLoginExtra(intent)
        Thread {
            val shortcutManager = getSystemService(ShortcutManager::class.java) ?: return@Thread
            val shortcut = ShortcutInfo.Builder(this, "login_activity_shortcut")
                .setShortLabel(getString(R.string.la_shortcut_label))
                .setLongLabel(getString(R.string.la_shortcut_label))
                .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                .setIntents(arrayOf(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(LOGIN_EXTRA, LOGIN_EXTRA_OPEN)))
                .build()
            shortcutManager.dynamicShortcuts = listOf(shortcut)
        }.start()
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val MAX_SAVED_STATE_BYTES = 400 * 1024
        private const val LOGIN_EXTRA = "LOGIN_ACTIVITY_INTENT"
        private const val LOGIN_EXTRA_OPEN = "open_legacy_login_fragment"
        private val SECTION_ITEMS = listOf(
            Triple(R.id.homeFragment, R.drawable.ic_home, R.string.menu_home_label),
            Triple(R.id.searchFragment, R.drawable.ic_search, R.string.menu_search_button),
            Triple(R.id.libraryFragment, R.drawable.ic_library, R.string.menu_library_label),
            Triple(R.id.radioFragment, R.drawable.ic_radio, R.string.menu_radio_label),
        )
        private val SECTIONS = SECTION_ITEMS.map { it.first }.toSet()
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
