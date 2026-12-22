package io.github.jimenezgarciaca.nav4android.ui.sheet

import android.os.Bundle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import kotlinx.coroutines.launch

/**
 * Hojas de opciones (R3, en ModalBottomSheet desde R4d): cabecera con carátula, título y favorito;
 * tres accesos en cuadro y la lista de opciones. Cada hoja concreta rellena el estado en [setup].
 */
@UnstableApi
abstract class OptionsSheetDialog : Overlay() {
    protected val state = OptionsSheetState()

    /** false si faltan los argumentos: la hoja no se abre. */
    protected abstract fun setup(args: Bundle): Boolean

    override fun onCreate(): Boolean = arguments?.let(::setup) ?: false

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = ::dismiss, sheetState = sheetState) {
            OptionsSheet(state) { action ->
                scope.launch { sheetState.hide() }.invokeOnCompletion { dismiss() }
                action.onClick()
            }
        }
    }
}
