package io.github.jimenezgarciaca.nav4android.ui.nav

import android.os.Bundle
import androidx.annotation.IdRes
import androidx.fragment.app.DialogFragment
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog.AlbumBottomSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog.ArtistBottomSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog.DownloadedBottomSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog.PlaylistBottomSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog.PlaylistRowBottomSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog.SongBottomSheetDialog

/**
 * Navegación de la app sobre Navigation Compose (R4c). Conserva la forma de llamar del NavController
 * de fragmentos (navigate con un id y un Bundle) para no tocar cada pantalla. Cada destino se
 * identifica por el nombre de su id; los argumentos viajan en el SavedStateHandle de la entrada,
 * así sobreviven al giro y a que el sistema cierre la app en segundo plano.
 *
 * Las hojas de opciones siguen siendo DialogFragment hasta R4d: se muestran sin entrar en la pila.
 */
class AppNav(private val activity: MainActivity) {
    lateinit var controller: NavHostController
        internal set

    val isReady: Boolean get() = ::controller.isInitialized

    fun navigate(@IdRes id: Int) = navigate(id, null)

    fun navigate(@IdRes id: Int, args: Bundle?) {
        dialogFor(id)?.let { dialog ->
            val fm = activity.supportFragmentManager
            if (fm.isStateSaved) return
            dialog.arguments = args
            dialog.show(fm, null)
            return
        }
        if (!isReady) return
        controller.navigate(route(id))
        controller.currentBackStackEntry?.savedStateHandle?.set(ARGS, args)
    }

    /** Una sección de la barra inferior: guarda la pila de la que se deja y recupera la de esta. */
    fun navigateToSection(@IdRes id: Int) {
        if (!isReady) return
        controller.navigate(route(id)) {
            popUpTo(controller.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /** Vacía la pila y deja solo el destino indicado (inicio de sesión, o Inicio tras entrar). */
    fun resetTo(@IdRes id: Int) {
        if (!isReady) return
        controller.navigate(route(id)) {
            popUpTo(0) { inclusive = true }
            launchSingleTop = true
        }
    }

    fun navigateUp(): Boolean = isReady && controller.navigateUp()

    fun popBackStack(@IdRes id: Int, inclusive: Boolean): Boolean =
        isReady && controller.popBackStack(route(id), inclusive)

    val currentDestination: NavDestination? get() = if (isReady) controller.currentDestination else null

    @get:IdRes
    val currentDestinationId: Int? get() = currentDestination?.route?.let(::idOf)

    fun route(@IdRes id: Int): String = activity.resources.getResourceEntryName(id)

    fun idOf(route: String): Int? = activity.resources.getIdentifier(route, "id", activity.packageName).takeIf { it != 0 }

    private fun dialogFor(@IdRes id: Int): DialogFragment? = when (id) {
        R.id.songBottomSheetDialog -> SongBottomSheetDialog()
        R.id.playlistBottomSheetDialog -> PlaylistBottomSheetDialog()
        R.id.playlistRowBottomSheetDialog -> PlaylistRowBottomSheetDialog()
        R.id.artistBottomSheetDialog -> ArtistBottomSheetDialog()
        R.id.albumBottomSheetDialog -> AlbumBottomSheetDialog()
        R.id.downloadBottomSheetDialog -> DownloadedBottomSheetDialog()
        else -> null
    }

    companion object {
        const val ARGS = "args"
    }
}
