package hk.nextbus.app

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.core.content.getSystemService
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class Appearance { AUTO, LIGHT, DARK }

enum class Tint {
    WALLPAPER, VIOLET, BLUE, TEAL, GREEN, PINK;

    companion object {
        /** Android 11 has no wallpaper colours to give. */
        val offered = entries.filter { it != WALLPAPER || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    }
}

/** How the rider wants the app to look. */
data class Look(val appearance: Appearance = Appearance.AUTO, val tint: Tint = Tint.offered.first())

class LookStore(private val context: Context, scope: CoroutineScope) {
    private val data = context.preferences

    /** Null until it has been read, which is before the first screen is drawn. */
    val look: StateFlow<Look?> = data.data.map { saved ->
        Look(
            saved.choice(APPEARANCE, Appearance.entries) ?: Appearance.AUTO,
            saved.choice(TINT, Tint.offered) ?: Tint.offered.first(),
        )
    }.stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun set(appearance: Appearance) {
        data.edit { it[APPEARANCE] = appearance.name }
        // Android keeps this one too, so that the splash screen agrees.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        context.getSystemService<UiModeManager>()?.setApplicationNightMode(
            when (appearance) {
                Appearance.AUTO -> UiModeManager.MODE_NIGHT_AUTO
                Appearance.LIGHT -> UiModeManager.MODE_NIGHT_NO
                Appearance.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    suspend fun set(tint: Tint) {
        data.edit { it[TINT] = tint.name }
    }

    private fun <T : Enum<T>> Preferences.choice(key: Preferences.Key<String>, from: List<T>) =
        this[key]?.let { name -> from.find { it.name == name } }

    private companion object {
        val APPEARANCE = stringPreferencesKey("appearance")
        val TINT = stringPreferencesKey("tint")
    }
}
