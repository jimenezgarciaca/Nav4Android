package io.github.jimenezgarciaca.nav4android.ui.nav

import android.content.Context
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity

/**
 * Hoja de opciones o diálogo en Compose (R4d), dibujado por la actividad encima de la pantalla.
 * Sustituye a DialogFragment y conserva su forma de llamar (arguments, requireActivity, getString,
 * viewLifecycleOwner…): se crea, se le ponen los argumentos y se muestra con show(actividad).
 *
 * No sobrevive al giro ni a que el sistema cierre la app en segundo plano: se cierra, sin más.
 */
@UnstableApi
abstract class Overlay : LifecycleOwner {
    lateinit var main: MainActivity
        private set
    var arguments: Bundle? = null
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    /** Vive mientras se muestra: lo que se observe con él se suelta al cerrar. */
    val viewLifecycleOwner: LifecycleOwner get() = this
    val activity: MainActivity? get() = if (::main.isInitialized && !main.isFinishing) main else null
    val context: Context? get() = activity
    val isAdded: Boolean get() = registry.currentState.isAtLeast(Lifecycle.State.STARTED)

    fun requireArguments(): Bundle = arguments ?: error("Sin argumentos")
    fun requireActivity(): MainActivity = main
    fun requireContext(): Context = main
    fun getString(@StringRes id: Int): String = main.getString(id)
    fun getString(@StringRes id: Int, vararg args: Any?): String = main.getString(id, *args)

    /** false: no se muestra (faltan datos). */
    protected open fun onCreate(): Boolean = true

    /** Ya se muestra: aquí se observan datos con viewLifecycleOwner. */
    protected open fun onShown() {}

    fun show(activity: MainActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        main = activity
        if (!onCreate()) return
        registry.currentState = Lifecycle.State.RESUMED
        activity.overlays.add(this)
        onShown()
    }

    fun dismiss() {
        if (!::main.isInitialized || !main.overlays.remove(this)) return
        registry.currentState = Lifecycle.State.DESTROYED
    }

    @Composable
    abstract fun Content()
}
