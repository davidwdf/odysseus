package hk.nextbus.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import hk.nextbus.app.R
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.tokens.NextBusTokens
import hk.nextbus.tokens.NextBusTokens.DarkColor
import hk.nextbus.tokens.NextBusTokens.LightColor

/** The tokens Material has no role for. */
class Palette(
    val raised: Color,
    val subtle: Color,
    val route: Color,
    val routeSoft: Color,
    val due: Color,
    val dueContrast: Color,
    val soon: Color,
    val soonContrast: Color,
)

private val LightPalette = Palette(
    LightColor.surface2, LightColor.textSubtle, LightColor.route, LightColor.routeSoft,
    LightColor.due, LightColor.dueContrast, LightColor.soon, LightColor.soonContrast,
)
private val DarkPalette = Palette(
    DarkColor.surface2, DarkColor.textSubtle, DarkColor.route, DarkColor.routeSoft,
    DarkColor.due, DarkColor.dueContrast, DarkColor.soon, DarkColor.soonContrast,
)

private val LocalPalette = staticCompositionLocalOf { LightPalette }
val palette: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

private val LightScheme = LightColor.run {
    lightColorScheme(
        primary = accent, onPrimary = accentContrast,
        primaryContainer = surface2, onPrimaryContainer = text,
        secondary = accent, onSecondary = accentContrast,
        secondaryContainer = surface2, onSecondaryContainer = text,
        background = bg, onBackground = text,
        surface = bg, onSurface = text,
        surfaceVariant = surface2, onSurfaceVariant = textMuted,
        surfaceContainerLowest = bg, surfaceContainerLow = bg, surfaceContainer = surface,
        surfaceContainerHigh = surface, surfaceContainerHighest = surface2,
        surfaceTint = bg, outline = border, outlineVariant = border, error = danger,
    )
}
private val DarkScheme = DarkColor.run {
    darkColorScheme(
        primary = accent, onPrimary = accentContrast,
        primaryContainer = surface2, onPrimaryContainer = text,
        secondary = accent, onSecondary = accentContrast,
        secondaryContainer = surface2, onSecondaryContainer = text,
        background = bg, onBackground = text,
        surface = bg, onSurface = text,
        surfaceVariant = surface2, onSurfaceVariant = textMuted,
        surfaceContainerLowest = bg, surfaceContainerLow = surface, surfaceContainer = surface,
        surfaceContainerHigh = surface2, surfaceContainerHighest = surface2,
        surfaceTint = bg, outline = border, outlineVariant = border, error = danger,
    )
}

private const val TABULAR = "tnum"

private fun NextBusTokens.TypeScale.Style.text() = TextStyle(
    fontSize = size,
    lineHeight = lineHeight,
    fontFeatureSettings = TABULAR,
    fontWeight = when (cut) {
        "bold" -> FontWeight.Bold
        "semibold" -> FontWeight.SemiBold
        "medium" -> FontWeight.Medium
        else -> FontWeight.Normal
    },
)

private val Type = NextBusTokens.TypeScale.run {
    Typography(
        headlineMedium = h1.text(),
        titleLarge = h2.text(),
        titleMedium = h3.text(),
        bodyLarge = body.text(),
        bodyMedium = label.text().copy(fontWeight = FontWeight.Normal),
        bodySmall = caption.text(),
        labelLarge = label.text(),
        labelMedium = caption.text(),
        labelSmall = caption.text(),
    )
}

@Composable
fun NextBusTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    androidx.compose.runtime.CompositionLocalProvider(
        LocalPalette provides if (dark) DarkPalette else LightPalette,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = Type,
            content = content,
        )
    }
}

class Livery(val fill: Color, val text: Color)

/** The one place an operator's colour is used. An operator we have no colour for gets the accent. */
@Composable
@ReadOnlyComposable
fun livery(operator: OperatorId): Livery {
    val fill = NextBusTokens.OperatorColor
    val text = NextBusTokens.OperatorTextColor
    return when (operator) {
        OperatorId.KMB -> Livery(fill.kmb, text.kmb)
        OperatorId.LWB -> Livery(fill.lwb, text.lwb)
        OperatorId.CTB -> Livery(fill.ctb, text.ctb)
        OperatorId.GMB -> Livery(fill.gmb, text.gmb)
        else -> Livery(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
    }
}

/** The kernel's locale, always the one whose strings are on screen. */
@Composable
@ReadOnlyComposable
fun appLocale(): Locale = Locale(stringResource(R.string.localeTag))
