package io.github.jimenezgarciaca.nav4android.ui.nav

import android.content.Context
import android.content.res.Resources
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavBackStackEntry
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme

/**
 * Una pantalla de la navegación en Compose (R4c). Sustituye a los fragmentos: conserva los nombres
 * que usaban (requireContext, arguments, viewLifecycleOwner, onStart…) para que el código de cada
 * pantalla cambie lo mínimo. Su ciclo de vida es el de su entrada en la pila de navegación.
 */
abstract class Page {
    private lateinit var host: MainActivity
    private lateinit var entry: NavBackStackEntry

    var arguments: Bundle? = null
        internal set

    /** Verdadero mientras la pantalla está en la pila (entre su creación y su salida). */
    var isAdded = false
        private set

    /**
     * Como el de la vista de un fragmento: nace cada vez que la pantalla se muestra y muere al
     * dejar de mostrarse, para que los observadores de onViewCreated no se acumulen al volver.
     */
    val viewLifecycleOwner: LifecycleOwner get() = viewOwner
    private var viewOwner = ViewOwner()
    val lifecycle: Lifecycle get() = entry.lifecycle
    val lifecycleScope get() = entry.lifecycleScope
    /** Dueño de los ViewModel propios de la pantalla (antes, el fragmento). */
    val viewModelStoreOwner: ViewModelStoreOwner get() = entry
    val activity: MainActivity get() = host
    val context: Context? get() = if (isAdded) host else null
    val resources: Resources get() = host.resources
    val parentFragmentManager: FragmentManager get() = host.supportFragmentManager
    val childFragmentManager: FragmentManager get() = host.supportFragmentManager

    fun requireContext(): Context = host
    fun requireActivity(): MainActivity = host
    fun requireArguments(): Bundle = arguments ?: Bundle()
    fun getString(@StringRes id: Int): String = host.getString(id)
    fun getString(@StringRes id: Int, vararg args: Any?): String = host.getString(id, *args)

    open fun onCreate() {}
    open fun onViewCreated() {}
    open fun onStart() {}
    open fun onResume() {}
    open fun onPause() {}
    open fun onStop() {}
    open fun onDestroyView() {}

    @Composable
    abstract fun Content()

    private var created = false

    /** Como un fragmento: onCreate una vez por entrada; onViewCreated cada vez que se vuelve a mostrar. */
    internal fun attach(host: MainActivity, entry: NavBackStackEntry, arguments: Bundle?) {
        this.host = host
        this.entry = entry
        this.arguments = arguments
        isAdded = true
        viewOwner = ViewOwner().also { it.follow(entry.lifecycle) }
        if (!created) {
            created = true
            onCreate()
        }
        onViewCreated()
    }

    internal fun detach() {
        onDestroyView()
        viewOwner.destroy()
        isAdded = false
    }

    private class ViewOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
        private var source: Lifecycle? = null
        private val observer = LifecycleEventObserver { _, event ->
            if (registry.currentState != Lifecycle.State.DESTROYED && event != Lifecycle.Event.ON_DESTROY) registry.handleLifecycleEvent(event)
        }

        fun follow(lifecycle: Lifecycle) {
            source = lifecycle
            lifecycle.addObserver(observer)
        }

        fun destroy() {
            source?.removeObserver(observer)
            // Sin llegar a CREATED no hay nada que cerrar (y el registro no admite pasar a DESTROYED).
            if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
        }
    }
}

/** Muestra una Page en su entrada de la pila y le pasa los eventos del ciclo de vida. */
/** Guarda la Page de una entrada mientras la entrada siga en la pila, también al girar. */
class PageHolder : ViewModel() {
    var page: Page? = null
}

@Composable
fun PageHost(host: MainActivity, entry: NavBackStackEntry, arguments: Bundle?, factory: () -> Page) {
    val page = remember(entry) {
        val holder = ViewModelProvider(entry)[PageHolder::class.java]
        (holder.page ?: factory().also { holder.page = it }).also { it.attach(host, entry, arguments) }
    }
    DisposableEffect(page) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> page.onStart()
                Lifecycle.Event.ON_RESUME -> page.onResume()
                Lifecycle.Event.ON_PAUSE -> page.onPause()
                Lifecycle.Event.ON_STOP -> page.onStop()
                else -> Unit
            }
        }
        entry.lifecycle.addObserver(observer)
        onDispose {
            entry.lifecycle.removeObserver(observer)
            // Al salir con la pantalla aún en marcha, se cierra como lo hacía el fragmento.
            if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) page.onPause()
            if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) page.onStop()
            page.detach()
        }
    }
    ScreenTheme { page.Content() }
}
