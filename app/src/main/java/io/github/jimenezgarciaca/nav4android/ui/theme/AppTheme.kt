package io.github.jimenezgarciaca.nav4android.ui.theme

import androidx.annotation.AttrRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.Preferences
import com.google.android.material.color.MaterialColors
import androidx.appcompat.R as AR
import com.google.android.material.R as MR

/**
 * Tema de Compose sacado del tema XML de la actividad. El tema XML es la única definición de
 * colores: ya incluye el color dinámico, el color semilla elegido y la capa de negro puro, así
 * que Compose solo lo lee. Antes, la cola montaba su propio esquema y cualquier cambio de
 * paleta había que hacerlo dos veces.
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = rememberAppColorScheme(),
        typography = AppTypography,
        content = content
    )
}

val InterFamily = FontFamily(
    Font(R.font.inter_light, FontWeight.Light),
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semi_bold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

val AppTypography: Typography = Typography().let { base ->
    fun TextStyle.inter() = copy(fontFamily = InterFamily)
    Typography(
        displayLarge = base.displayLarge.inter(),
        displayMedium = base.displayMedium.inter(),
        displaySmall = base.displaySmall.inter(),
        headlineLarge = base.headlineLarge.inter(),
        headlineMedium = base.headlineMedium.inter(),
        headlineSmall = base.headlineSmall.inter(),
        titleLarge = base.titleLarge.inter(),
        titleMedium = base.titleMedium.inter(),
        titleSmall = base.titleSmall.inter(),
        bodyLarge = base.bodyLarge.inter(),
        bodyMedium = base.bodyMedium.inter(),
        bodySmall = base.bodySmall.inter(),
        labelLarge = base.labelLarge.inter(),
        labelMedium = base.labelMedium.inter(),
        labelSmall = base.labelSmall.inter()
    )
}

@Composable
fun rememberAppColorScheme(): ColorScheme {
    val context = LocalContext.current
    val isDark = isAppInDarkTheme()
    val signature = remember { Preferences.getColorAccent() + Preferences.isDynamicColorAccent() }

    return remember(context, isDark, signature) {
        val fallback = if (isDark) darkColorScheme() else lightColorScheme()

        // MaterialColors resuelve referencias y listas de colores; leer TypedValue.data a mano
        // devuelve transparente en esos casos.
        fun c(@AttrRes attr: Int, default: Color): Color {
            val resolved = Color(MaterialColors.getColor(context, attr, default.toArgb()))
            return if (resolved.alpha == 0f) default else resolved
        }

        // copy() con nombres: no depende del orden ni del número de parámetros del constructor.
        fallback.copy(
            primary = c(AR.attr.colorPrimary, fallback.primary),
            onPrimary = c(MR.attr.colorOnPrimary, fallback.onPrimary),
            primaryContainer = c(MR.attr.colorPrimaryContainer, fallback.primaryContainer),
            onPrimaryContainer = c(MR.attr.colorOnPrimaryContainer, fallback.onPrimaryContainer),
            inversePrimary = c(MR.attr.colorPrimaryInverse, fallback.inversePrimary),
            secondary = c(MR.attr.colorSecondary, fallback.secondary),
            onSecondary = c(MR.attr.colorOnSecondary, fallback.onSecondary),
            secondaryContainer = c(MR.attr.colorSecondaryContainer, fallback.secondaryContainer),
            onSecondaryContainer = c(MR.attr.colorOnSecondaryContainer, fallback.onSecondaryContainer),
            tertiary = c(MR.attr.colorTertiary, fallback.tertiary),
            onTertiary = c(MR.attr.colorOnTertiary, fallback.onTertiary),
            tertiaryContainer = c(MR.attr.colorTertiaryContainer, fallback.tertiaryContainer),
            onTertiaryContainer = c(MR.attr.colorOnTertiaryContainer, fallback.onTertiaryContainer),
            background = c(android.R.attr.colorBackground, fallback.background),
            onBackground = c(MR.attr.colorOnBackground, fallback.onBackground),
            surface = c(MR.attr.colorSurface, fallback.surface),
            onSurface = c(MR.attr.colorOnSurface, fallback.onSurface),
            surfaceVariant = c(MR.attr.colorSurfaceVariant, fallback.surfaceVariant),
            onSurfaceVariant = c(MR.attr.colorOnSurfaceVariant, fallback.onSurfaceVariant),
            surfaceTint = c(AR.attr.colorPrimary, fallback.surfaceTint),
            inverseSurface = c(MR.attr.colorSurfaceInverse, fallback.inverseSurface),
            inverseOnSurface = c(MR.attr.colorOnSurfaceInverse, fallback.inverseOnSurface),
            error = c(AR.attr.colorError, fallback.error),
            onError = c(MR.attr.colorOnError, fallback.onError),
            errorContainer = c(MR.attr.colorErrorContainer, fallback.errorContainer),
            onErrorContainer = c(MR.attr.colorOnErrorContainer, fallback.onErrorContainer),
            outline = c(MR.attr.colorOutline, fallback.outline),
            outlineVariant = c(MR.attr.colorOutlineVariant, fallback.outlineVariant),
            surfaceBright = c(MR.attr.colorSurfaceBright, fallback.surfaceBright),
            surfaceContainer = c(MR.attr.colorSurfaceContainer, fallback.surfaceContainer),
            surfaceContainerHigh = c(MR.attr.colorSurfaceContainerHigh, fallback.surfaceContainerHigh),
            surfaceContainerHighest = c(MR.attr.colorSurfaceContainerHighest, fallback.surfaceContainerHighest),
            surfaceContainerLow = c(MR.attr.colorSurfaceContainerLow, fallback.surfaceContainerLow),
            surfaceContainerLowest = c(MR.attr.colorSurfaceContainerLowest, fallback.surfaceContainerLowest),
            surfaceDim = c(MR.attr.colorSurfaceDim, fallback.surfaceDim)
        )
    }
}

/** Claro u oscuro según la preferencia de la app (no solo la del sistema). */
@Composable
fun isAppInDarkTheme(): Boolean {
    val system = androidx.compose.foundation.isSystemInDarkTheme()
    return when (Preferences.getTheme()) {
        "light" -> false
        "dark" -> true
        else -> system
    }
}

@Composable
fun isAppAmoled(): Boolean = isAppInDarkTheme() && Preferences.isDarkThemeBlack()

/**
 * Tema para una pantalla en Compose alojada en un fragmento de vistas (R3). Sin un Surface, el
 * color de texto por defecto de Compose es negro: aquí se fija el de la superficie del tema. El
 * fondo se deja transparente para que siga el de la actividad.
 */
@Composable
fun ScreenTheme(content: @Composable () -> Unit) {
    AppTheme {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            content = content,
        )
    }
}
