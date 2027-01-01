package hk.nextbus.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import hk.nextbus.app.Appearance
import hk.nextbus.app.Look
import hk.nextbus.app.R
import hk.nextbus.app.Tint
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.OperatorId
import hk.nextbus.tokens.NextBusMaterial
import hk.nextbus.tokens.NextBusTokens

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
@ReadOnlyComposable
fun Appearance.isDark() = when (this) {
    Appearance.AUTO -> isSystemInDarkTheme()
    Appearance.LIGHT -> false
    Appearance.DARK -> true
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NextBusTheme(look: Look, content: @Composable () -> Unit) = MaterialExpressiveTheme(
    look.tint.scheme(look.appearance.isDark()),
    MotionScheme.expressive(),
    typography = Type,
    content = content,
)

/** The rider's wallpaper gives the colours unless they choose one of ours. */
@Composable
fun Tint.scheme(dark: Boolean): ColorScheme {
    val ours = when (this) {
        Tint.WALLPAPER -> {
            val context = LocalContext.current
            // Android gives new colours for a new wallpaper with a new configuration.
            val configuration = LocalConfiguration.current
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return remember(context, configuration, dark) {
                    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }
            }
            NextBusMaterial.violet
        }
        Tint.VIOLET -> NextBusMaterial.violet
        Tint.BLUE -> NextBusMaterial.blue
        Tint.TEAL -> NextBusMaterial.teal
        Tint.GREEN -> NextBusMaterial.green
        Tint.PINK -> NextBusMaterial.pink
    }
    return if (dark) ours.dark else ours.light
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
